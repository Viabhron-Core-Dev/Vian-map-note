package com.example.map.engine

import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import org.json.JSONArray
import org.json.JSONTokener
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.VectorSource
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Architectural grey palette & luminance mapping constants for Stage 2 geographic 3D mode.
 */
object Map3dScenePalette {
    const val FALLBACK_BUILDING_EXTRUSION_LAYER_ID = "vian-3d-building-extrusion"

    /** Restrained neutral grey fill for 3D buildings on pure vector styles (e.g. Liberty, Bright). */
    const val VECTOR_BUILDING_EXTRUSION_COLOR = "#B6BCC4"
    const val VECTOR_BUILDING_EXTRUSION_OPACITY = 0.90f
    const val VECTOR_BUILDING_FLAT_COLOR = "#C8CDD4"
    const val VECTOR_BUILDING_FLAT_OUTLINE_COLOR = "#AEB5BF"

    /** Slightly cooler architectural grey on satellite hybrid imagery to separate roofs from dark terrain. */
    const val HYBRID_BUILDING_EXTRUSION_COLOR = "#AAB2BD"
    const val HYBRID_BUILDING_EXTRUSION_OPACITY = 0.88f
    const val HYBRID_BUILDING_FLAT_COLOR = "#9AA3AF"
    const val HYBRID_BUILDING_FLAT_OUTLINE_COLOR = "#7D8794"

    /** Tunnel opacity scale preserves visual distinction beneath surface roads. */
    const val TUNNEL_OPACITY_SCALE = 0.72f
}

/**
 * Reports how Stage 2 handled 3D buildings for the currently loaded style.
 */
enum class Map3dBuildingsMode {
    REUSED_EXTRUSION,
    ADDED_FALLBACK_EXTRUSION,
    UNSUPPORTED_FLAT
}

/**
 * Result summary of applying Stage 2 3D scene styling. Contains no coordinates or PII.
 */
data class Map3dStyleApplyResult(
    val styleGeneration: Long,
    val buildingsMode: Map3dBuildingsMode,
    val buildingExtrusionLayerIds: List<String>,
    val flatBuildingLayerIds: List<String>,
    val styledRoadLayerCount: Int,
    val addedFallbackLayerId: String? = null
)

/**
 * Exact type-safe snapshot of a MapLibre paint/layout property so 2D appearance is restored
 * faithfully on exit (including data-driven expressions and explicit unset states).
 */
sealed interface Map3dStylePropertyValue {
    data object Unset : Map3dStylePropertyValue
    data class Text(val value: String) : Map3dStylePropertyValue
    data class Number(val value: Float) : Map3dStylePropertyValue
    data class Flag(val value: Boolean) : Map3dStylePropertyValue
    data class Expr(val expressionJson: String) : Map3dStylePropertyValue
}

enum class Map3dLayerKind {
    FILL_EXTRUSION,
    FILL,
    LINE,
    SYMBOL,
    OTHER
}

enum class Map3dSourceKind {
    VECTOR,
    RASTER,
    GEOJSON,
    OTHER,
    MISSING
}

/**
 * Pure metadata view of a style layer, decoupled from MapLibre native pointers so classification
 * and restoration logic can be tested exhaustively on the JVM.
 */
data class Map3dLayerDescriptor(
    val id: String,
    val kind: Map3dLayerKind,
    val sourceId: String? = null,
    val sourceLayer: String? = null,
    val filterJson: String? = null,
    val visibility: Map3dStylePropertyValue = Map3dStylePropertyValue.Unset,
    val minZoom: Float = 0f,
    val maxZoom: Float = 24f,
    val hasLinePattern: Boolean = false
)

enum class Map3dRoadLayerRole {
    FILL,
    CASING,
    RAIL,
    TUNNEL_FILL,
    TUNNEL_CASING,
    BRIDGE_FILL,
    BRIDGE_CASING
}

/**
 * Pure luminance-preserving grey color conversion helpers for roads and expressions.
 * Keeps road hierarchy, casing contrast, bridge/tunnel/rail cues, and alpha intact.
 */
object Map3dGreyColorTransform {

    private val HEX_REGEX = Regex("^#([0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")
    private val RGB_REGEX = Regex("^rgba?\\(\\s*([^,]+)\\s*,\\s*([^,]+)\\s*,\\s*([^,)]+)\\s*(?:,\\s*([^)]+))?\\s*\\)$", RegexOption.IGNORE_CASE)
    private val HSL_REGEX = Regex("^hsla?\\(\\s*([^,]+)\\s*,\\s*([^,%]+)%\\s*,\\s*([^,%]+)%\\s*(?:,\\s*([^)]+))?\\s*\\)$", RegexOption.IGNORE_CASE)

    /**
     * Converts a recognized color string into a neutral architectural grey string while
     * preserving alpha and mapping perceptual luminance into the role's grey band.
     * Non-color strings are returned unchanged.
     */
    fun toGreyColor(raw: String, role: Map3dRoadLayerRole, isHybrid: Boolean): String {
        val parsed = parseColorRgba(raw.trim()) ?: return raw
        val (r, g, b, a) = parsed
        val luminance = (0.299 * r + 0.587 * g + 0.114 * b).coerceIn(0.0, 255.0) / 255.0
        val mapped = mapLuminanceToGrey(luminance, role, isHybrid)
        val grey = (mapped * 255.0).roundToInt().coerceIn(0, 255)
        // Slight cool slate bias (<= 6 channels) keeps roads harmonious with grey architectural buildings.
        val coolR = (grey - 2).coerceIn(0, 255)
        val coolG = grey
        val coolB = (grey + 3).coerceIn(0, 255)
        return if (a >= 0.999) {
            String.format(Locale.US, "#%02X%02X%02X", coolR, coolG, coolB)
        } else {
            val alphaFmt = String.format(Locale.US, "%.3f", a.coerceIn(0.0, 1.0))
                .trimEnd('0')
                .trimEnd('.')
                .ifEmpty { "0" }
            "rgba($coolR, $coolG, $coolB, $alphaFmt)"
        }
    }

    /**
     * Checks whether a string matches an unambiguous CSS/MapLibre color literal.
     */
    fun isColorLiteral(raw: String): Boolean = parseColorRgba(raw.trim()) != null

    /**
     * Walks a serialized MapLibre expression JSON array and converts ONLY output color literals
     * to grey, never mutating operator names, property names, match keys, or numeric stops.
     */
    fun transformColorExpressionJson(
        expressionJson: String,
        role: Map3dRoadLayerRole,
        isHybrid: Boolean
    ): String {
        return try {
            val parsed = JSONTokener(expressionJson).nextValue()
            val transformed = transformValue(parsed, isOutputPosition = true, role = role, isHybrid = isHybrid)
            when (transformed) {
                is JSONArray -> transformed.toString()
                is String -> transformed
                else -> expressionJson
            }
        } catch (_: Throwable) {
            expressionJson
        }
    }

    private fun transformValue(
        node: Any?,
        isOutputPosition: Boolean,
        role: Map3dRoadLayerRole,
        isHybrid: Boolean
    ): Any? {
        if (node == null) return null
        return when (node) {
            is String -> if (isOutputPosition && isColorLiteral(node)) {
                toGreyColor(node, role, isHybrid)
            } else {
                node
            }
            is JSONArray -> transformArray(node, role, isHybrid)
            else -> node
        }
    }

    private fun transformArray(
        arr: JSONArray,
        role: Map3dRoadLayerRole,
        isHybrid: Boolean
    ): JSONArray {
        val out = JSONArray()
        if (arr.length() == 0) return out
        val op = arr.optString(0, "")
        out.put(arr.get(0))

        when (op) {
            "match" -> {
                // ["match", input, label1, output1, label2, output2, ..., fallback]
                if (arr.length() >= 2) {
                    out.put(transformValue(arr.get(1), isOutputPosition = false, role = role, isHybrid = isHybrid))
                }
                val lastIndex = arr.length() - 1
                var i = 2
                while (i < arr.length()) {
                    val isFallback = (i == lastIndex && (arr.length() % 2 == 1))
                    val isOutput = isFallback || ((i - 2) % 2 == 1)
                    out.put(transformValue(arr.get(i), isOutputPosition = isOutput, role = role, isHybrid = isHybrid))
                    i++
                }
            }
            "interpolate", "interpolate-hcl", "interpolate-lab" -> {
                // ["interpolate", interpolator, input, stop1, out1, stop2, out2, ...]
                for (i in 1 until arr.length()) {
                    val isOutput = i >= 4 && ((i - 3) % 2 == 1)
                    out.put(transformValue(arr.get(i), isOutputPosition = isOutput, role = role, isHybrid = isHybrid))
                }
            }
            "step" -> {
                // ["step", input, defaultOut, stop1, out1, ...]
                for (i in 1 until arr.length()) {
                    val isOutput = i == 2 || (i >= 4 && ((i - 2) % 2 == 0))
                    out.put(transformValue(arr.get(i), isOutputPosition = isOutput, role = role, isHybrid = isHybrid))
                }
            }
            "case" -> {
                // ["case", cond1, out1, cond2, out2, ..., fallback]
                val lastIndex = arr.length() - 1
                for (i in 1 until arr.length()) {
                    val isFallback = (i == lastIndex && (arr.length() % 2 == 0))
                    val isOutput = isFallback || (i % 2 == 0)
                    out.put(transformValue(arr.get(i), isOutputPosition = isOutput, role = role, isHybrid = isHybrid))
                }
            }
            "coalesce", "literal" -> {
                for (i in 1 until arr.length()) {
                    out.put(transformValue(arr.get(i), isOutputPosition = true, role = role, isHybrid = isHybrid))
                }
            }
            "rgb", "rgba" -> {
                // Rebuild literal rgb/rgba expression directly as a grey rgba string when arguments are numeric.
                val r = arr.optDouble(1, Double.NaN)
                val g = arr.optDouble(2, Double.NaN)
                val b = arr.optDouble(3, Double.NaN)
                val a = if (op == "rgba" && arr.length() >= 5) arr.optDouble(4, 1.0) else 1.0
                if (r.isFinite() && g.isFinite() && b.isFinite() && a.isFinite()) {
                    val lum = (0.299 * r + 0.587 * g + 0.114 * b).coerceIn(0.0, 255.0) / 255.0
                    val grey = (mapLuminanceToGrey(lum, role, isHybrid) * 255.0).roundToInt().coerceIn(0, 255)
                    val outArr = JSONArray()
                    outArr.put(op)
                    outArr.put((grey - 2).coerceIn(0, 255))
                    outArr.put(grey)
                    outArr.put((grey + 3).coerceIn(0, 255))
                    if (op == "rgba") outArr.put(a.coerceIn(0.0, 1.0))
                    return outArr
                }
                for (i in 1 until arr.length()) {
                    out.put(arr.get(i))
                }
            }
            else -> {
                for (i in 1 until arr.length()) {
                    out.put(transformValue(arr.get(i), isOutputPosition = false, role = role, isHybrid = isHybrid))
                }
            }
        }
        return out
    }

    private fun mapLuminanceToGrey(lum: Double, role: Map3dRoadLayerRole, isHybrid: Boolean): Double {
        val (minGrey, maxGrey) = when {
            isHybrid -> when (role) {
                Map3dRoadLayerRole.CASING, Map3dRoadLayerRole.BRIDGE_CASING -> 0.18 to 0.34
                Map3dRoadLayerRole.TUNNEL_CASING -> 0.24 to 0.38
                Map3dRoadLayerRole.RAIL -> 0.42 to 0.62
                Map3dRoadLayerRole.TUNNEL_FILL -> 0.54 to 0.72
                Map3dRoadLayerRole.BRIDGE_FILL -> 0.66 to 0.86
                Map3dRoadLayerRole.FILL -> 0.60 to 0.84
            }
            else -> when (role) {
                Map3dRoadLayerRole.CASING, Map3dRoadLayerRole.BRIDGE_CASING -> 0.36 to 0.54
                Map3dRoadLayerRole.TUNNEL_CASING -> 0.46 to 0.60
                Map3dRoadLayerRole.RAIL -> 0.42 to 0.60
                Map3dRoadLayerRole.TUNNEL_FILL -> 0.62 to 0.78
                Map3dRoadLayerRole.BRIDGE_FILL -> 0.64 to 0.88
                Map3dRoadLayerRole.FILL -> 0.56 to 0.85
            }
        }
        // Blend direct luminance with mapped band so strong ordering differences between road classes remain crisp.
        return (minGrey + lum * (maxGrey - minGrey)).coerceIn(0.10, 0.92)
    }

    private data class Rgba(val r: Double, val g: Double, val b: Double, val a: Double)

    private fun parseColorRgba(raw: String): Rgba? {
        HEX_REGEX.matchEntire(raw)?.let { m ->
            val hex = m.groupValues[1]
            return when (hex.length) {
                3 -> Rgba(
                    r = hex[0].toString().repeat(2).toInt(16).toDouble(),
                    g = hex[1].toString().repeat(2).toInt(16).toDouble(),
                    b = hex[2].toString().repeat(2).toInt(16).toDouble(),
                    a = 1.0
                )
                4 -> Rgba(
                    r = hex[0].toString().repeat(2).toInt(16).toDouble(),
                    g = hex[1].toString().repeat(2).toInt(16).toDouble(),
                    b = hex[2].toString().repeat(2).toInt(16).toDouble(),
                    a = hex[3].toString().repeat(2).toInt(16).toDouble() / 255.0
                )
                6 -> Rgba(
                    r = hex.substring(0, 2).toInt(16).toDouble(),
                    g = hex.substring(2, 4).toInt(16).toDouble(),
                    b = hex.substring(4, 6).toInt(16).toDouble(),
                    a = 1.0
                )
                8 -> Rgba(
                    r = hex.substring(0, 2).toInt(16).toDouble(),
                    g = hex.substring(2, 4).toInt(16).toDouble(),
                    b = hex.substring(4, 6).toInt(16).toDouble(),
                    a = hex.substring(6, 8).toInt(16).toDouble() / 255.0
                )
                else -> null
            }
        }
        RGB_REGEX.matchEntire(raw)?.let { m ->
            val r = m.groupValues[1].toDoubleOrNull()?.coerceIn(0.0, 255.0) ?: return null
            val g = m.groupValues[2].toDoubleOrNull()?.coerceIn(0.0, 255.0) ?: return null
            val b = m.groupValues[3].toDoubleOrNull()?.coerceIn(0.0, 255.0) ?: return null
            val a = m.groupValues[4].takeIf { it.isNotBlank() }?.toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: 1.0
            return Rgba(r, g, b, a)
        }
        HSL_REGEX.matchEntire(raw)?.let { m ->
            val h = ((m.groupValues[1].toDoubleOrNull() ?: return null) % 360.0 + 360.0) % 360.0
            val s = (m.groupValues[2].toDoubleOrNull() ?: return null).coerceIn(0.0, 100.0) / 100.0
            val l = (m.groupValues[3].toDoubleOrNull() ?: return null).coerceIn(0.0, 100.0) / 100.0
            val a = m.groupValues[4].takeIf { it.isNotBlank() }?.toDoubleOrNull()?.coerceIn(0.0, 1.0) ?: 1.0
            val c = (1.0 - abs(2.0 * l - 1.0)) * s
            val x = c * (1.0 - abs((h / 60.0) % 2.0 - 1.0))
            val mVal = l - c / 2.0
            val (r1, g1, b1) = when {
                h < 60.0 -> Triple(c, x, 0.0)
                h < 120.0 -> Triple(x, c, 0.0)
                h < 180.0 -> Triple(0.0, c, x)
                h < 240.0 -> Triple(0.0, x, c)
                h < 300.0 -> Triple(x, 0.0, c)
                else -> Triple(c, 0.0, x)
            }
            return Rgba(
                r = (r1 + mVal) * 255.0,
                g = (g1 + mVal) * 255.0,
                b = (b1 + mVal) * 255.0,
                a = a
            )
        }
        return null
    }
}

/**
 * Pure layer classifier inspecting actual style metadata (`kind`, `sourceLayer`, `filterJson`, `id`)
 * rather than assuming layer IDs contain "road" or hardcoding source IDs like "openmaptiles".
 */
object Map3dLayerClassifier {

    private val TRANSPORT_SOURCE_LAYERS = setOf(
        "transportation",
        "road",
        "roads",
        "street",
        "streets",
        "highway",
        "highways",
        "transit",
        "rail",
        "railway",
        "bridge",
        "tunnel"
    )

    private val NON_ROAD_EXCLUSIONS = listOf(
        "vian-",
        "boundary",
        "admin",
        "waterway",
        "water",
        "contour",
        "building",
        "landuse",
        "landcover",
        "park",
        "shield",
        "label"
    )

    private val TRANSPORT_FILTER_TOKENS = listOf(
        "motorway",
        "trunk",
        "primary",
        "secondary",
        "tertiary",
        "residential",
        "unclassified",
        "service",
        "minor",
        "track",
        "path",
        "footway",
        "cycleway",
        "pedestrian",
        "brunnel",
        "railway",
        "transit",
        "\"rail\""
    )

    private val TRANSPORT_ID_TOKENS = listOf(
        "road",
        "highway",
        "motorway",
        "trunk",
        "primary",
        "secondary",
        "tertiary",
        "street",
        "residential",
        "service",
        "track",
        "path",
        "footway",
        "cycleway",
        "pedestrian",
        "bridge",
        "tunnel",
        "rail",
        "railway",
        "transportation",
        "transit",
        "ferry"
    )

    fun isVianOwnedLayer(id: String): Boolean = id.startsWith("vian-", ignoreCase = true)

    fun isBuildingExtrusionLayer(layer: Map3dLayerDescriptor): Boolean {
        if (isVianOwnedLayer(layer.id) || layer.kind != Map3dLayerKind.FILL_EXTRUSION) return false
        val id = layer.id.lowercase(Locale.US)
        val sourceLayer = layer.sourceLayer.orEmpty().lowercase(Locale.US)
        val filter = layer.filterJson.orEmpty().lowercase(Locale.US)
        return sourceLayer.contains("building") ||
            id.contains("building") ||
            filter.contains("render_height") ||
            filter.contains("hide_3d")
    }

    fun isFlatBuildingFillLayer(layer: Map3dLayerDescriptor): Boolean {
        if (isVianOwnedLayer(layer.id) || layer.kind != Map3dLayerKind.FILL) return false
        val id = layer.id.lowercase(Locale.US)
        val sourceLayer = layer.sourceLayer.orEmpty().lowercase(Locale.US)
        return sourceLayer == "building" ||
            sourceLayer.contains("building") ||
            id == "building" ||
            id.contains("building")
    }

    fun isTransportationLineLayer(layer: Map3dLayerDescriptor): Boolean {
        if (isVianOwnedLayer(layer.id) || layer.kind != Map3dLayerKind.LINE) return false
        if (layer.hasLinePattern) return false
        val id = layer.id.lowercase(Locale.US)
        val sourceLayer = layer.sourceLayer.orEmpty().lowercase(Locale.US)
        val filter = layer.filterJson.orEmpty().lowercase(Locale.US)

        if (sourceLayer.endsWith("_name") || sourceLayer.endsWith("_label") || sourceLayer.endsWith("_shield")) {
            return false
        }
        if (NON_ROAD_EXCLUSIONS.any { id.contains(it) }) return false

        if (sourceLayer in TRANSPORT_SOURCE_LAYERS) return true
        if (sourceLayer.contains("transport") || sourceLayer.contains("road") || sourceLayer.contains("rail")) {
            return true
        }
        if (TRANSPORT_FILTER_TOKENS.any { filter.contains(it) }) return true
        return TRANSPORT_ID_TOKENS.any { id.contains(it) }
    }

    fun classifyRoadRole(layer: Map3dLayerDescriptor): Map3dRoadLayerRole {
        val id = layer.id.lowercase(Locale.US)
        val sourceLayer = layer.sourceLayer.orEmpty().lowercase(Locale.US)
        val filter = layer.filterJson.orEmpty().lowercase(Locale.US)
        val isCasing = id.contains("casing") || id.contains("outline") || id.contains("border")
        val isTunnel = id.contains("tunnel") || sourceLayer.contains("tunnel") || filter.contains("\"tunnel\"")
        val isBridge = id.contains("bridge") || sourceLayer.contains("bridge") || filter.contains("\"bridge\"")
        val isRail = id.contains("rail") || id.contains("tram") || id.contains("subway") ||
            sourceLayer.contains("rail") || filter.contains("\"rail\"") || filter.contains("transit")

        return when {
            isRail -> Map3dRoadLayerRole.RAIL
            isTunnel && isCasing -> Map3dRoadLayerRole.TUNNEL_CASING
            isTunnel -> Map3dRoadLayerRole.TUNNEL_FILL
            isBridge && isCasing -> Map3dRoadLayerRole.BRIDGE_CASING
            isBridge -> Map3dRoadLayerRole.BRIDGE_FILL
            isCasing -> Map3dRoadLayerRole.CASING
            else -> Map3dRoadLayerRole.FILL
        }
    }
}

/**
 * Safe MapLibre height/base expressions that NEVER fabricate heights for buildings missing
 * reliable height metadata (missing or non-positive values evaluate to 0m = flat).
 */
object Map3dHeightExpressions {
    /**
     * JSON representation of the height expression checking `render_height` then `height`.
     * Uses explicit `has(...)` guards because MapLibre `to-number(null)` evaluates to `0` and
     * would otherwise mask `height` inside a `coalesce`.
     */
    const val HEIGHT_EXPRESSION_JSON: String =
        """["case",["all",["has","render_height"],[">",["to-number",["get","render_height"]],0]],["to-number",["get","render_height"]],["all",["has","height"],[">",["to-number",["get","height"]],0]],["to-number",["get","height"]],0]"""

    const val BASE_EXPRESSION_JSON: String =
        """["case",["all",["has","render_min_height"],[">",["to-number",["get","render_min_height"]],0]],["to-number",["get","render_min_height"]],["all",["has","min_height"],[">",["to-number",["get","min_height"]],0]],["to-number",["get","min_height"]],0]"""

    /**
     * Fallback extrusion filter ensures only features declaring a height attribute (and not marked
     * `hide_3d`) are extruded. Buildings without height data remain flat on their footprint layer.
     */
    const val FALLBACK_EXTRUSION_FILTER_JSON: String =
        """["all",["any",["has","render_height"],["has","height"]],["!=",["get","hide_3d"],true]]"""

    fun buildHeightExpression(): Expression = Expression.raw(HEIGHT_EXPRESSION_JSON)
    fun buildBaseExpression(): Expression = Expression.raw(BASE_EXPRESSION_JSON)
    fun buildFallbackExtrusionFilter(): Expression = Expression.raw(FALLBACK_EXTRUSION_FILTER_JSON)
}

/**
 * Snapshot of original 2D layer properties modified by Stage 2 so exit restores the style exactly.
 */
data class BuildingExtrusionLayerSnapshot(
    val layerId: String,
    val color: Map3dStylePropertyValue,
    val opacity: Map3dStylePropertyValue,
    val height: Map3dStylePropertyValue,
    val base: Map3dStylePropertyValue,
    val verticalGradient: Map3dStylePropertyValue,
    val visibility: Map3dStylePropertyValue
)

data class BuildingFillLayerSnapshot(
    val layerId: String,
    val fillColor: Map3dStylePropertyValue,
    val fillOutlineColor: Map3dStylePropertyValue,
    val fillOpacity: Map3dStylePropertyValue,
    val visibility: Map3dStylePropertyValue
)

data class RoadLineLayerSnapshot(
    val layerId: String,
    val lineColor: Map3dStylePropertyValue,
    val lineOpacity: Map3dStylePropertyValue,
    val visibility: Map3dStylePropertyValue
)

data class Map3dStyleSnapshot(
    val styleGeneration: Long,
    val buildingsMode: Map3dBuildingsMode,
    val addedFallbackLayerId: String? = null,
    val buildingExtrusions: LinkedHashMap<String, BuildingExtrusionLayerSnapshot> = LinkedHashMap(),
    val buildingFills: LinkedHashMap<String, BuildingFillLayerSnapshot> = LinkedHashMap(),
    val roadLines: LinkedHashMap<String, RoadLineLayerSnapshot> = LinkedHashMap()
)

/**
 * Minimal adapter over MapLibre 13.7.1 `Style` and layer APIs so Stage 2 scene styling,
 * fallback insertion, style reload safety, and exact restoration are unit-testable on the JVM.
 */
internal interface Map3dStyleAdapter {
    fun getLayers(): List<Map3dLayerDescriptor>
    fun getSourceKind(sourceId: String): Map3dSourceKind
    fun hasLayer(layerId: String): Boolean
    fun removeLayer(layerId: String): Boolean

    fun readExtrusionSnapshot(layerId: String): BuildingExtrusionLayerSnapshot?
    fun applyExtrusionStyle(
        layerId: String,
        color: Map3dStylePropertyValue?,
        opacity: Map3dStylePropertyValue?,
        height: Map3dStylePropertyValue?,
        base: Map3dStylePropertyValue?,
        verticalGradient: Map3dStylePropertyValue?,
        visibility: Map3dStylePropertyValue?
    )

    fun readBuildingFillSnapshot(layerId: String): BuildingFillLayerSnapshot?
    fun applyBuildingFillStyle(
        layerId: String,
        fillColor: Map3dStylePropertyValue?,
        fillOutlineColor: Map3dStylePropertyValue?,
        fillOpacity: Map3dStylePropertyValue?,
        visibility: Map3dStylePropertyValue?
    )

    fun readRoadLineSnapshot(layerId: String): RoadLineLayerSnapshot?
    fun applyRoadLineStyle(
        layerId: String,
        lineColor: Map3dStylePropertyValue?,
        lineOpacity: Map3dStylePropertyValue?,
        visibility: Map3dStylePropertyValue?
    )

    fun addFallbackExtrusionLayer(
        layerId: String,
        sourceId: String,
        sourceLayer: String,
        filterJson: String,
        aboveLayerId: String?,
        belowLayerId: String?,
        minZoom: Float,
        maxZoom: Float,
        color: String,
        opacity: Float,
        heightExpressionJson: String,
        baseExpressionJson: String,
        visibility: String
    ): Boolean
}

internal class MapLibre3dStyleAdapter(
    private val style: Style
) : Map3dStyleAdapter {

    override fun getLayers(): List<Map3dLayerDescriptor> {
        return try {
            style.layers.map { layer ->
                when (layer) {
                    is FillExtrusionLayer -> Map3dLayerDescriptor(
                        id = layer.id,
                        kind = Map3dLayerKind.FILL_EXTRUSION,
                        sourceId = safeStr { layer.sourceId },
                        sourceLayer = safeStr { layer.sourceLayer },
                        filterJson = safeStr { layer.filter?.toString() },
                        visibility = captureProperty(safeGet { layer.visibility }),
                        minZoom = safeFloat { layer.minZoom } ?: 0f,
                        maxZoom = safeFloat { layer.maxZoom } ?: 24f
                    )
                    is FillLayer -> Map3dLayerDescriptor(
                        id = layer.id,
                        kind = Map3dLayerKind.FILL,
                        sourceId = safeStr { layer.sourceId },
                        sourceLayer = safeStr { layer.sourceLayer },
                        filterJson = safeStr { layer.filter?.toString() },
                        visibility = captureProperty(safeGet { layer.visibility }),
                        minZoom = safeFloat { layer.minZoom } ?: 0f,
                        maxZoom = safeFloat { layer.maxZoom } ?: 24f
                    )
                    is LineLayer -> Map3dLayerDescriptor(
                        id = layer.id,
                        kind = Map3dLayerKind.LINE,
                        sourceId = safeStr { layer.sourceId },
                        sourceLayer = safeStr { layer.sourceLayer },
                        filterJson = safeStr { layer.filter?.toString() },
                        visibility = captureProperty(safeGet { layer.visibility }),
                        minZoom = safeFloat { layer.minZoom } ?: 0f,
                        maxZoom = safeFloat { layer.maxZoom } ?: 24f,
                        hasLinePattern = safeGet { layer.linePattern }?.let { !it.isNull } == true
                    )
                    is SymbolLayer -> Map3dLayerDescriptor(
                        id = layer.id,
                        kind = Map3dLayerKind.SYMBOL,
                        sourceId = safeStr { layer.sourceId },
                        sourceLayer = safeStr { layer.sourceLayer },
                        visibility = captureProperty(safeGet { layer.visibility }),
                        minZoom = safeFloat { layer.minZoom } ?: 0f,
                        maxZoom = safeFloat { layer.maxZoom } ?: 24f
                    )
                    else -> Map3dLayerDescriptor(
                        id = layer.id,
                        kind = Map3dLayerKind.OTHER,
                        visibility = captureProperty(safeGet { layer.visibility }),
                        minZoom = safeFloat { layer.minZoom } ?: 0f,
                        maxZoom = safeFloat { layer.maxZoom } ?: 24f
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override fun getSourceKind(sourceId: String): Map3dSourceKind {
        val source = try {
            style.getSource(sourceId)
        } catch (_: Throwable) {
            null
        } ?: return Map3dSourceKind.MISSING
        return when (source) {
            is VectorSource -> Map3dSourceKind.VECTOR
            is org.maplibre.android.style.sources.RasterSource -> Map3dSourceKind.RASTER
            is org.maplibre.android.style.sources.GeoJsonSource -> Map3dSourceKind.GEOJSON
            else -> Map3dSourceKind.OTHER
        }
    }

    override fun hasLayer(layerId: String): Boolean = try {
        style.getLayer(layerId) != null
    } catch (_: Throwable) {
        false
    }

    override fun removeLayer(layerId: String): Boolean = try {
        style.removeLayer(layerId)
    } catch (_: Throwable) {
        false
    }

    override fun readExtrusionSnapshot(layerId: String): BuildingExtrusionLayerSnapshot? {
        val layer = style.getLayerAs<FillExtrusionLayer>(layerId) ?: return null
        return BuildingExtrusionLayerSnapshot(
            layerId = layerId,
            color = captureProperty(safeGet { layer.fillExtrusionColor }),
            opacity = captureProperty(safeGet { layer.fillExtrusionOpacity }),
            height = captureProperty(safeGet { layer.fillExtrusionHeight }),
            base = captureProperty(safeGet { layer.fillExtrusionBase }),
            verticalGradient = captureProperty(safeGet { layer.fillExtrusionVerticalGradient }),
            visibility = captureProperty(safeGet { layer.visibility })
        )
    }

    override fun applyExtrusionStyle(
        layerId: String,
        color: Map3dStylePropertyValue?,
        opacity: Map3dStylePropertyValue?,
        height: Map3dStylePropertyValue?,
        base: Map3dStylePropertyValue?,
        verticalGradient: Map3dStylePropertyValue?,
        visibility: Map3dStylePropertyValue?
    ) {
        val layer = try {
            style.getLayerAs<FillExtrusionLayer>(layerId)
        } catch (_: Throwable) {
            null
        } ?: return
        val props = mutableListOf<PropertyValue<*>>()
        color?.let { props.add(toColorProperty(it, "fill-extrusion-color")) }
        opacity?.let { props.add(toFloatProperty(it, "fill-extrusion-opacity")) }
        height?.let { props.add(toFloatProperty(it, "fill-extrusion-height")) }
        base?.let { props.add(toFloatProperty(it, "fill-extrusion-base")) }
        verticalGradient?.let { props.add(toBoolProperty(it)) }
        visibility?.let { props.add(toVisibilityProperty(it)) }
        if (props.isNotEmpty()) {
            layer.setProperties(*props.toTypedArray())
        }
    }

    override fun readBuildingFillSnapshot(layerId: String): BuildingFillLayerSnapshot? {
        val layer = style.getLayerAs<FillLayer>(layerId) ?: return null
        return BuildingFillLayerSnapshot(
            layerId = layerId,
            fillColor = captureProperty(safeGet { layer.fillColor }),
            fillOutlineColor = captureProperty(safeGet { layer.fillOutlineColor }),
            fillOpacity = captureProperty(safeGet { layer.fillOpacity }),
            visibility = captureProperty(safeGet { layer.visibility })
        )
    }

    override fun applyBuildingFillStyle(
        layerId: String,
        fillColor: Map3dStylePropertyValue?,
        fillOutlineColor: Map3dStylePropertyValue?,
        fillOpacity: Map3dStylePropertyValue?,
        visibility: Map3dStylePropertyValue?
    ) {
        val layer = try {
            style.getLayerAs<FillLayer>(layerId)
        } catch (_: Throwable) {
            null
        } ?: return
        val props = mutableListOf<PropertyValue<*>>()
        fillColor?.let { props.add(toColorProperty(it, "fill-color")) }
        fillOutlineColor?.let { props.add(toColorProperty(it, "fill-outline-color")) }
        fillOpacity?.let { props.add(toFloatProperty(it, "fill-opacity")) }
        visibility?.let { props.add(toVisibilityProperty(it)) }
        if (props.isNotEmpty()) {
            layer.setProperties(*props.toTypedArray())
        }
    }

    override fun readRoadLineSnapshot(layerId: String): RoadLineLayerSnapshot? {
        val layer = style.getLayerAs<LineLayer>(layerId) ?: return null
        return RoadLineLayerSnapshot(
            layerId = layerId,
            lineColor = captureProperty(safeGet { layer.lineColor }),
            lineOpacity = captureProperty(safeGet { layer.lineOpacity }),
            visibility = captureProperty(safeGet { layer.visibility })
        )
    }

    override fun applyRoadLineStyle(
        layerId: String,
        lineColor: Map3dStylePropertyValue?,
        lineOpacity: Map3dStylePropertyValue?,
        visibility: Map3dStylePropertyValue?
    ) {
        val layer = try {
            style.getLayerAs<LineLayer>(layerId)
        } catch (_: Throwable) {
            null
        } ?: return
        val props = mutableListOf<PropertyValue<*>>()
        lineColor?.let { props.add(toColorProperty(it, "line-color")) }
        lineOpacity?.let { props.add(toFloatProperty(it, "line-opacity")) }
        visibility?.let { props.add(toVisibilityProperty(it)) }
        if (props.isNotEmpty()) {
            layer.setProperties(*props.toTypedArray())
        }
    }

    override fun addFallbackExtrusionLayer(
        layerId: String,
        sourceId: String,
        sourceLayer: String,
        filterJson: String,
        aboveLayerId: String?,
        belowLayerId: String?,
        minZoom: Float,
        maxZoom: Float,
        color: String,
        opacity: Float,
        heightExpressionJson: String,
        baseExpressionJson: String,
        visibility: String
    ): Boolean {
        return try {
            if (style.getLayer(layerId) != null) return true
            val extrusion = FillExtrusionLayer(layerId, sourceId).apply {
                this.sourceLayer = sourceLayer
                this.setFilter(Expression.raw(filterJson))
                this.minZoom = minZoom
                this.maxZoom = maxZoom
                withProperties(
                    PropertyFactory.fillExtrusionColor(color),
                    PropertyFactory.fillExtrusionOpacity(opacity),
                    PropertyFactory.fillExtrusionHeight(Expression.raw(heightExpressionJson)),
                    PropertyFactory.fillExtrusionBase(Expression.raw(baseExpressionJson)),
                    PropertyFactory.fillExtrusionVerticalGradient(true),
                    PropertyFactory.visibility(visibility)
                )
            }
            when {
                !belowLayerId.isNullOrBlank() && style.getLayer(belowLayerId) != null ->
                    style.addLayerBelow(extrusion, belowLayerId)
                !aboveLayerId.isNullOrBlank() && style.getLayer(aboveLayerId) != null ->
                    style.addLayerAbove(extrusion, aboveLayerId)
                else -> style.addLayer(extrusion)
            }
            true
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "Map3dSceneStyler",
                description = "Skipped fallback building extrusion layer: ${t.message}",
                stage = "MAP_3D_FALLBACK_SKIPPED",
                throwable = t
            )
            false
        }
    }

    private fun captureProperty(pv: PropertyValue<*>?): Map3dStylePropertyValue {
        if (pv == null || pv.isNull) return Map3dStylePropertyValue.Unset
        return try {
            if (pv.isExpression) {
                val json = pv.expression?.toString()
                if (!json.isNullOrBlank()) Map3dStylePropertyValue.Expr(json) else Map3dStylePropertyValue.Unset
            } else {
                when (val v = pv.value) {
                    is String -> Map3dStylePropertyValue.Text(v)
                    is Number -> Map3dStylePropertyValue.Number(v.toFloat())
                    is Boolean -> Map3dStylePropertyValue.Flag(v)
                    else -> Map3dStylePropertyValue.Unset
                }
            }
        } catch (_: Throwable) {
            Map3dStylePropertyValue.Unset
        }
    }

    private fun toColorProperty(
        value: Map3dStylePropertyValue,
        propertyName: String
    ): PropertyValue<*> = when (value) {
        is Map3dStylePropertyValue.Expr -> {
            val expr = Expression.raw(value.expressionJson)
            when (propertyName) {
                "fill-extrusion-color" -> PropertyFactory.fillExtrusionColor(expr)
                "fill-color" -> PropertyFactory.fillColor(expr)
                "fill-outline-color" -> PropertyFactory.fillOutlineColor(expr)
                else -> PropertyFactory.lineColor(expr)
            }
        }
        is Map3dStylePropertyValue.Text -> when (propertyName) {
            "fill-extrusion-color" -> PropertyFactory.fillExtrusionColor(value.value)
            "fill-color" -> PropertyFactory.fillColor(value.value)
            "fill-outline-color" -> PropertyFactory.fillOutlineColor(value.value)
            else -> PropertyFactory.lineColor(value.value)
        }
        else -> when (propertyName) {
            "fill-extrusion-color" -> PropertyFactory.fillExtrusionColor(null as String?)
            "fill-color" -> PropertyFactory.fillColor(null as String?)
            "fill-outline-color" -> PropertyFactory.fillOutlineColor(null as String?)
            else -> PropertyFactory.lineColor(null as String?)
        }
    }

    private fun toFloatProperty(
        value: Map3dStylePropertyValue,
        propertyName: String
    ): PropertyValue<*> = when (value) {
        is Map3dStylePropertyValue.Expr -> {
            val expr = Expression.raw(value.expressionJson)
            when (propertyName) {
                "fill-extrusion-opacity" -> PropertyFactory.fillExtrusionOpacity(expr)
                "fill-extrusion-height" -> PropertyFactory.fillExtrusionHeight(expr)
                "fill-extrusion-base" -> PropertyFactory.fillExtrusionBase(expr)
                "fill-opacity" -> PropertyFactory.fillOpacity(expr)
                else -> PropertyFactory.lineOpacity(expr)
            }
        }
        is Map3dStylePropertyValue.Number -> when (propertyName) {
            "fill-extrusion-opacity" -> PropertyFactory.fillExtrusionOpacity(value.value)
            "fill-extrusion-height" -> PropertyFactory.fillExtrusionHeight(value.value)
            "fill-extrusion-base" -> PropertyFactory.fillExtrusionBase(value.value)
            "fill-opacity" -> PropertyFactory.fillOpacity(value.value)
            else -> PropertyFactory.lineOpacity(value.value)
        }
        else -> when (propertyName) {
            "fill-extrusion-opacity" -> PropertyFactory.fillExtrusionOpacity(null as Float?)
            "fill-extrusion-height" -> PropertyFactory.fillExtrusionHeight(null as Float?)
            "fill-extrusion-base" -> PropertyFactory.fillExtrusionBase(null as Float?)
            "fill-opacity" -> PropertyFactory.fillOpacity(null as Float?)
            else -> PropertyFactory.lineOpacity(null as Float?)
        }
    }

    private fun toBoolProperty(
        value: Map3dStylePropertyValue
    ): PropertyValue<*> = when (value) {
        is Map3dStylePropertyValue.Expr -> PropertyFactory.fillExtrusionVerticalGradient(Expression.raw(value.expressionJson))
        is Map3dStylePropertyValue.Flag -> PropertyFactory.fillExtrusionVerticalGradient(value.value)
        else -> PropertyFactory.fillExtrusionVerticalGradient(null as Boolean?)
    }

    private fun toVisibilityProperty(value: Map3dStylePropertyValue): PropertyValue<*> = when (value) {
        is Map3dStylePropertyValue.Text -> PropertyFactory.visibility(value.value)
        is Map3dStylePropertyValue.Expr -> PropertyFactory.visibility(Expression.raw(value.expressionJson))
        else -> PropertyFactory.visibility(Property.VISIBLE)
    }

    private inline fun <T> safeGet(block: () -> T): T? = try {
        block()
    } catch (_: Throwable) {
        null
    }

    private inline fun safeStr(block: () -> String?): String? = try {
        block()
    } catch (_: Throwable) {
        null
    }

    private inline fun safeFloat(block: () -> Float): Float? = try {
        block()
    } catch (_: Throwable) {
        null
    }
}

/**
 * Coordinates Stage 2 building extrusion & grey road styling on top of the active MapLibre style,
 * guaranteeing exact 2D restoration, idempotent re-application, and style-reload safety.
 */
internal class Map3dSceneStyler {

    var activeSnapshot: Map3dStyleSnapshot? = null
        private set

    var lastApplyResult: Map3dStyleApplyResult? = null
        private set

    fun onStyleReloaded() {
        // Style instance was replaced; never retain or apply snapshots belonging to a prior style.
        activeSnapshot = null
        lastApplyResult = null
    }

    fun clear() {
        activeSnapshot = null
        lastApplyResult = null
    }

    /**
     * Keeps saved 2D visibility synchronized if the user changes MapComposition toggles
     * while 3D mode is active so exiting 3D respects the newly chosen composition.
     */
    fun updateBaseVisibilityForComposition(layerId: String, visibilityValue: String) {
        val snap = activeSnapshot ?: return
        val visProp = Map3dStylePropertyValue.Text(visibilityValue)
        snap.buildingExtrusions[layerId]?.let { existing ->
            snap.buildingExtrusions[layerId] = existing.copy(visibility = visProp)
        }
        snap.buildingFills[layerId]?.let { existing ->
            snap.buildingFills[layerId] = existing.copy(visibility = visProp)
        }
        snap.roadLines[layerId]?.let { existing ->
            snap.roadLines[layerId] = existing.copy(visibility = visProp)
        }
    }

    fun apply(
        adapter: Map3dStyleAdapter,
        styleGeneration: Long,
        isHybrid: Boolean,
        showBuildings: Boolean,
        showRoads: Boolean
    ): Map3dStyleApplyResult {
        // Discard any stale snapshot belonging to a previous style generation.
        val existing = activeSnapshot?.takeIf { it.styleGeneration == styleGeneration }
        val layers = adapter.getLayers()

        val existingExtrusions = layers.filter {
            Map3dLayerClassifier.isBuildingExtrusionLayer(it) &&
                it.id != Map3dScenePalette.FALLBACK_BUILDING_EXTRUSION_LAYER_ID &&
                it.sourceId?.let { sid -> adapter.getSourceKind(sid) != Map3dSourceKind.MISSING } == true
        }
        val flatBuildingFills = layers.filter { Map3dLayerClassifier.isFlatBuildingFillLayer(it) }
        val roadLines = layers.filter { Map3dLayerClassifier.isTransportationLineLayer(it) }

        val snapshot = existing ?: Map3dStyleSnapshot(
            styleGeneration = styleGeneration,
            buildingsMode = Map3dBuildingsMode.UNSUPPORTED_FLAT
        )

        val extrusionColor = if (isHybrid) {
            Map3dScenePalette.HYBRID_BUILDING_EXTRUSION_COLOR
        } else {
            Map3dScenePalette.VECTOR_BUILDING_EXTRUSION_COLOR
        }
        val extrusionOpacity = if (isHybrid) {
            Map3dScenePalette.HYBRID_BUILDING_EXTRUSION_OPACITY
        } else {
            Map3dScenePalette.VECTOR_BUILDING_EXTRUSION_OPACITY
        }
        val flatBuildingColor = if (isHybrid) {
            Map3dScenePalette.HYBRID_BUILDING_FLAT_COLOR
        } else {
            Map3dScenePalette.VECTOR_BUILDING_FLAT_COLOR
        }
        val flatBuildingOutline = if (isHybrid) {
            Map3dScenePalette.HYBRID_BUILDING_FLAT_OUTLINE_COLOR
        } else {
            Map3dScenePalette.VECTOR_BUILDING_FLAT_OUTLINE_COLOR
        }

        val buildingExtrusionIds = mutableListOf<String>()
        val flatBuildingIds = mutableListOf<String>()
        var addedFallbackLayerId: String? = snapshot.addedFallbackLayerId
        val buildingsMode: Map3dBuildingsMode

        // 1. Style flat building footprint layers (so buildings without height stay cohesive in grey).
        for (fill in flatBuildingFills) {
            if (!snapshot.buildingFills.containsKey(fill.id)) {
                val captured = adapter.readBuildingFillSnapshot(fill.id) ?: continue
                snapshot.buildingFills[fill.id] = captured
            }
            adapter.applyBuildingFillStyle(
                layerId = fill.id,
                fillColor = Map3dStylePropertyValue.Text(flatBuildingColor),
                fillOutlineColor = Map3dStylePropertyValue.Text(flatBuildingOutline),
                fillOpacity = null, // Preserve original (including Hybrid's 0.25f roof translucency)
                visibility = Map3dStylePropertyValue.Text(if (showBuildings) Property.VISIBLE else Property.NONE)
            )
            flatBuildingIds.add(fill.id)
        }

        // 2. Reuse existing extrusion layers when available; only add fallback if strictly compatible.
        if (existingExtrusions.isNotEmpty()) {
            buildingsMode = Map3dBuildingsMode.REUSED_EXTRUSION
            for (ext in existingExtrusions) {
                val saved = snapshot.buildingExtrusions.getOrPut(ext.id) {
                    adapter.readExtrusionSnapshot(ext.id) ?: continue
                }
                val heightOverride = when (saved.height) {
                    is Map3dStylePropertyValue.Expr -> null // Keep existing style's data-driven height expression
                    is Map3dStylePropertyValue.Number -> if (saved.height.value > 0f) null else Map3dStylePropertyValue.Expr(Map3dHeightExpressions.HEIGHT_EXPRESSION_JSON)
                    else -> Map3dStylePropertyValue.Expr(Map3dHeightExpressions.HEIGHT_EXPRESSION_JSON)
                }
                val baseOverride = when (saved.base) {
                    is Map3dStylePropertyValue.Expr -> null // Keep existing style's data-driven base expression
                    is Map3dStylePropertyValue.Number -> if (saved.base.value >= 0f) null else Map3dStylePropertyValue.Expr(Map3dHeightExpressions.BASE_EXPRESSION_JSON)
                    else -> Map3dStylePropertyValue.Expr(Map3dHeightExpressions.BASE_EXPRESSION_JSON)
                }
                adapter.applyExtrusionStyle(
                    layerId = ext.id,
                    color = Map3dStylePropertyValue.Text(extrusionColor),
                    opacity = Map3dStylePropertyValue.Number(extrusionOpacity),
                    height = heightOverride,
                    base = baseOverride,
                    verticalGradient = Map3dStylePropertyValue.Flag(true),
                    visibility = Map3dStylePropertyValue.Text(if (showBuildings) Property.VISIBLE else Property.NONE)
                )
                buildingExtrusionIds.add(ext.id)
            }
        } else {
            val compatibleFill = flatBuildingFills.firstOrNull { fill ->
                val sid = fill.sourceId
                val slayer = fill.sourceLayer
                !sid.isNullOrBlank() &&
                    !slayer.isNullOrBlank() &&
                    adapter.getSourceKind(sid) == Map3dSourceKind.VECTOR
            }
            if (compatibleFill != null) {
                val fallbackId = Map3dScenePalette.FALLBACK_BUILDING_EXTRUSION_LAYER_ID
                val visibilityValue = if (showBuildings) Property.VISIBLE else Property.NONE
                if (adapter.hasLayer(fallbackId)) {
                    adapter.applyExtrusionStyle(
                        layerId = fallbackId,
                        color = Map3dStylePropertyValue.Text(extrusionColor),
                        opacity = Map3dStylePropertyValue.Number(extrusionOpacity),
                        height = null,
                        base = null,
                        verticalGradient = Map3dStylePropertyValue.Flag(true),
                        visibility = Map3dStylePropertyValue.Text(visibilityValue)
                    )
                    addedFallbackLayerId = fallbackId
                    buildingExtrusionIds.add(fallbackId)
                    buildingsMode = Map3dBuildingsMode.ADDED_FALLBACK_EXTRUSION
                } else {
                    val fillIdx = layers.indexOfFirst { it.id == compatibleFill.id }
                    val firstSymbolAbove = layers.drop(fillIdx + 1).firstOrNull {
                        it.kind == Map3dLayerKind.SYMBOL && !Map3dLayerClassifier.isVianOwnedLayer(it.id)
                    }
                    val added = adapter.addFallbackExtrusionLayer(
                        layerId = fallbackId,
                        sourceId = compatibleFill.sourceId!!,
                        sourceLayer = compatibleFill.sourceLayer!!,
                        filterJson = Map3dHeightExpressions.FALLBACK_EXTRUSION_FILTER_JSON,
                        aboveLayerId = compatibleFill.id,
                        belowLayerId = firstSymbolAbove?.id,
                        minZoom = compatibleFill.minZoom.coerceAtLeast(13f),
                        maxZoom = compatibleFill.maxZoom.coerceAtLeast(22f),
                        color = extrusionColor,
                        opacity = extrusionOpacity,
                        heightExpressionJson = Map3dHeightExpressions.HEIGHT_EXPRESSION_JSON,
                        baseExpressionJson = Map3dHeightExpressions.BASE_EXPRESSION_JSON,
                        visibility = visibilityValue
                    )
                    if (added) {
                        addedFallbackLayerId = fallbackId
                        buildingExtrusionIds.add(fallbackId)
                        buildingsMode = Map3dBuildingsMode.ADDED_FALLBACK_EXTRUSION
                    } else {
                        buildingsMode = Map3dBuildingsMode.UNSUPPORTED_FLAT
                    }
                }
            } else {
                buildingsMode = Map3dBuildingsMode.UNSUPPORTED_FLAT
            }
        }

        // 3. Apply luminance-preserving grey road treatment across transportation LineLayers.
        var styledRoadCount = 0
        for (road in roadLines) {
            val saved = snapshot.roadLines.getOrPut(road.id) {
                adapter.readRoadLineSnapshot(road.id) ?: continue
            }
            val role = Map3dLayerClassifier.classifyRoadRole(road)
            val newColor = when (val origColor = saved.lineColor) {
                is Map3dStylePropertyValue.Text -> Map3dStylePropertyValue.Text(
                    Map3dGreyColorTransform.toGreyColor(origColor.value, role, isHybrid)
                )
                is Map3dStylePropertyValue.Expr -> Map3dStylePropertyValue.Expr(
                    Map3dGreyColorTransform.transformColorExpressionJson(origColor.expressionJson, role, isHybrid)
                )
                else -> null
            }
            val newOpacity = if (role == Map3dRoadLayerRole.TUNNEL_FILL || role == Map3dRoadLayerRole.TUNNEL_CASING) {
                when (val origOp = saved.lineOpacity) {
                    is Map3dStylePropertyValue.Number -> Map3dStylePropertyValue.Number(
                        (origOp.value * Map3dScenePalette.TUNNEL_OPACITY_SCALE).coerceIn(0.25f, 1.0f)
                    )
                    else -> null
                }
            } else {
                null
            }
            if (newColor != null || newOpacity != null) {
                adapter.applyRoadLineStyle(
                    layerId = road.id,
                    lineColor = newColor,
                    lineOpacity = newOpacity,
                    visibility = Map3dStylePropertyValue.Text(if (showRoads) Property.VISIBLE else Property.NONE)
                )
                styledRoadCount++
            }
        }

        val updatedSnapshot = snapshot.copy(
            buildingsMode = buildingsMode,
            addedFallbackLayerId = addedFallbackLayerId
        )
        activeSnapshot = updatedSnapshot

        val result = Map3dStyleApplyResult(
            styleGeneration = styleGeneration,
            buildingsMode = buildingsMode,
            buildingExtrusionLayerIds = buildingExtrusionIds,
            flatBuildingLayerIds = flatBuildingIds,
            styledRoadLayerCount = styledRoadCount,
            addedFallbackLayerId = addedFallbackLayerId
        )
        lastApplyResult = result
        return result
    }

    /**
     * Restores exact captured 2D layer properties and removes any fallback extrusion layer added
     * for this session. Safely ignores stale snapshots from earlier styles and missing layers.
     */
    fun restore(adapter: Map3dStyleAdapter?, styleGeneration: Long): Boolean {
        val snapshot = activeSnapshot ?: return false
        activeSnapshot = null
        lastApplyResult = null

        if (adapter == null || snapshot.styleGeneration != styleGeneration) {
            // Stale snapshot from a prior style generation: never apply to the new style.
            return false
        }

        snapshot.addedFallbackLayerId?.let { fallbackId ->
            if (adapter.hasLayer(fallbackId)) {
                adapter.removeLayer(fallbackId)
            }
        }

        for ((layerId, saved) in snapshot.buildingExtrusions) {
            if (!adapter.hasLayer(layerId)) continue
            adapter.applyExtrusionStyle(
                layerId = layerId,
                color = saved.color,
                opacity = saved.opacity,
                height = saved.height,
                base = saved.base,
                verticalGradient = saved.verticalGradient,
                visibility = saved.visibility
            )
        }

        for ((layerId, saved) in snapshot.buildingFills) {
            if (!adapter.hasLayer(layerId)) continue
            adapter.applyBuildingFillStyle(
                layerId = layerId,
                fillColor = saved.fillColor,
                fillOutlineColor = saved.fillOutlineColor,
                fillOpacity = saved.fillOpacity,
                visibility = saved.visibility
            )
        }

        for ((layerId, saved) in snapshot.roadLines) {
            if (!adapter.hasLayer(layerId)) continue
            adapter.applyRoadLineStyle(
                layerId = layerId,
                lineColor = saved.lineColor,
                lineOpacity = saved.lineOpacity,
                visibility = saved.visibility
            )
        }

        return true
    }
}
