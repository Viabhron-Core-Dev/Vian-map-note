package com.example.map.engine

import com.example.data.db.OsmPoiRecord
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Semantic Sky Blue overlay palette for saved map features (Stage 3C),
 * alongside temporary 3D selected-road highlight constants (Stage 3B).
 *
 * Unsaved draft routes remain rose (#E11D48).
 * Category-specific POI marker colors are intentionally excluded and preserved unchanged.
 */
object Map3dSavedFeatureColors {
    const val PLACEMARK_COLOR = "#0284C7"
    const val PLACEMARK_HALO_FILL_COLOR = "#380284C7"
    const val PLACEMARK_HALO_STROKE_COLOR = "#0284C7"

    const val ROUTE_LINE_COLOR = "#0284C7"
    const val ROUTE_CASING_COLOR = "#FFFFFF"
    const val WAYPOINT_COLOR = "#0369A1"

    const val DRAFT_ROUTE_COLOR = "#E11D48"

    const val SELECTED_ROAD_SOURCE_ID = "vian-3d-selected-road-source"
    const val SELECTED_ROAD_CASING_LAYER_ID = "vian-3d-selected-road-casing"
    const val SELECTED_ROAD_LINE_LAYER_ID = "vian-3d-selected-road-line"
    const val SELECTED_ROAD_LINE_COLOR = "#0EA5E9"
    const val SELECTED_ROAD_CASING_COLOR = "#FFFFFF"
}

/**
 * Transient metadata for a tapped road segment read directly from the active map style's
 * rendered vector feature. Tile-local only — NOT a durable OSM way ID, NOT routable,
 * and NOT guaranteed to be available offline.
 */
data class Map3dSelectedRoad(
    val layerId: String,
    val sourceLayer: String? = null,
    val name: String? = null,
    val ref: String? = null,
    val roadClass: String? = null,
    val subclass: String? = null,
    val surface: String? = null,
    val access: String? = null,
    val brunnel: String? = null,
    val anchorLat: Double,
    val anchorLng: Double,
    val geometryGeoJson: String? = null,
    val styleGeneration: Long = 0L,
    val isTileLocal: Boolean = true
) {
    /**
     * Best honest title derived solely from real properties present on the tapped feature.
     */
    val displayTitle: String
        get() = when {
            !name.isNullOrBlank() -> name.trim()
            !ref.isNullOrBlank() -> ref.trim()
            !roadClass.isNullOrBlank() -> formatRoadToken(roadClass)
            !subclass.isNullOrBlank() -> formatRoadToken(subclass)
            else -> "Road Segment"
        }

    /**
     * Key/value rows strictly limited to non-blank properties exposed by this feature.
     * Absent properties are omitted rather than guessed or fabricated.
     */
    val metadataRows: List<Pair<String, String>>
        get() = buildList {
            ref?.trim()?.takeIf { it.isNotEmpty() && it != displayTitle }?.let { add("Ref" to it) }
            roadClass?.trim()?.takeIf { it.isNotEmpty() }?.let { add("Class" to formatRoadToken(it)) }
            subclass?.trim()?.takeIf { it.isNotEmpty() && !it.equals(roadClass, ignoreCase = true) }?.let {
                add("Type" to formatRoadToken(it))
            }
            surface?.trim()?.takeIf { it.isNotEmpty() }?.let { add("Surface" to formatRoadToken(it)) }
            access?.trim()?.takeIf { it.isNotEmpty() }?.let { add("Access" to formatRoadToken(it)) }
            brunnel?.trim()?.takeIf { it.isNotEmpty() }?.let { add("Structure" to formatRoadToken(it)) }
        }

    val hasHighlightGeometry: Boolean
        get() = !geometryGeoJson.isNullOrBlank()

    companion object {
        private fun formatRoadToken(raw: String): String {
            return raw.trim()
                .replace('_', ' ')
                .replace('-', ' ')
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .joinToString(" ") { token ->
                    token.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
                    }
                }
        }

        private fun cleanString(value: Any?): String? {
            if (value == null) return null
            val text = when (value) {
                is String -> value.trim()
                is Number -> value.toString().trim()
                is Boolean -> null
                else -> value.toString().trim()
            }
            return text?.takeIf {
                it.isNotEmpty() &&
                    !it.equals("null", ignoreCase = true) &&
                    !it.equals("undefined", ignoreCase = true)
            }
        }

        private fun firstPresent(props: Map<String, Any?>, keys: List<String>): String? {
            for (key in keys) {
                cleanString(props[key])?.let { return it }
            }
            return null
        }

        private fun isTruthyFlag(value: Any?): Boolean = when (value) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            is String -> {
                val lower = value.trim().lowercase(Locale.US)
                lower == "1" || lower == "true" || lower == "yes"
            }
            else -> false
        }

        /**
         * Safely builds a [Map3dSelectedRoad] using ONLY properties present in [properties].
         * Never invents missing metadata or claims routability/offline availability.
         */
        fun extractFromProperties(
            layerId: String,
            sourceLayer: String?,
            properties: Map<String, Any?>,
            anchorLat: Double,
            anchorLng: Double,
            geometryGeoJson: String? = null,
            styleGeneration: Long = 0L
        ): Map3dSelectedRoad {
            val name = firstPresent(properties, listOf("name", "name:en", "name_en", "official_name"))
            val ref = firstPresent(properties, listOf("ref", "shield", "route_ref"))
            val roadClass = firstPresent(properties, listOf("class", "highway", "road_class", "kind"))
            val subclass = firstPresent(properties, listOf("subclass", "kind_detail", "type", "sub_class"))
            val surface = firstPresent(properties, listOf("surface"))
            val access = firstPresent(properties, listOf("access"))
            val explicitBrunnel = firstPresent(properties, listOf("brunnel"))?.lowercase(Locale.US)
            val brunnel = when {
                explicitBrunnel == "bridge" || explicitBrunnel == "tunnel" || explicitBrunnel == "ford" -> explicitBrunnel
                isTruthyFlag(properties["bridge"]) -> "bridge"
                isTruthyFlag(properties["tunnel"]) -> "tunnel"
                else -> null
            }
            val safeGeoJson = geometryGeoJson?.takeIf {
                val trimmed = it.trim()
                trimmed.startsWith("{") && (trimmed.contains("LineString"))
            }
            return Map3dSelectedRoad(
                layerId = layerId,
                sourceLayer = sourceLayer?.takeIf { it.isNotBlank() },
                name = name,
                ref = ref,
                roadClass = roadClass,
                subclass = subclass,
                surface = surface,
                access = access,
                brunnel = brunnel,
                anchorLat = anchorLat,
                anchorLng = anchorLng,
                geometryGeoJson = safeGeoJson,
                styleGeneration = styleGeneration,
                isTileLocal = true
            )
        }
    }
}

/**
 * Transient selection state displayed inside geographic 3D mode.
 * Never persisted to Room or DataStore.
 */
sealed interface Map3dSelection {
    data object None : Map3dSelection
    data class Placemark(val placeId: String) : Map3dSelection
    data class Route(val routeId: String, val waypointId: String? = null) : Map3dSelection
    data class Poi(
        val poi: OsmPoiRecord,
        val categoryLabel: String? = null,
        val markerColorHex: String? = null
    ) : Map3dSelection
    data class Road(val road: Map3dSelectedRoad) : Map3dSelection
}

/**
 * Resolved hit outcome of a single 3D map tap before record hydration in [com.example.ui.screens.MapViewModel].
 */
sealed interface Map3dTapResolution {
    data object Empty : Map3dTapResolution
    data class Placemark(val placeId: String) : Map3dTapResolution
    data class Route(val routeId: String, val waypointId: String? = null) : Map3dTapResolution
    data class Poi(val osmId: Long, val isFromSelectedHighlight: Boolean) : Map3dTapResolution
    data class Road(val road: Map3dSelectedRoad) : Map3dTapResolution
}

/**
 * Enforces Stage 3D's exact 3D tap selection priority:
 * 1. Saved placemark
 * 2. Saved route / waypoint
 * 3. POI (selected highlight or category highlight marker)
 * 4. Selectable road segment
 * 5. Empty map (clears active transient selection)
 */
object Map3dTapPriority {
    fun resolve3dTap(
        hitPlaceId: String? = null,
        hitRouteId: String? = null,
        hitWaypointId: String? = null,
        hitCategoryPoiOsmId: Long? = null,
        hitSelectedPoiOsmId: Long? = null,
        hitRoad: Map3dSelectedRoad? = null
    ): Map3dTapResolution {
        val cleanPlaceId = hitPlaceId?.takeIf { it.isNotBlank() }
        if (cleanPlaceId != null) {
            return Map3dTapResolution.Placemark(cleanPlaceId)
        }
        val cleanRouteId = hitRouteId?.takeIf { it.isNotBlank() }
        if (cleanRouteId != null) {
            return Map3dTapResolution.Route(
                routeId = cleanRouteId,
                waypointId = hitWaypointId?.takeIf { it.isNotBlank() }
            )
        }
        if (hitSelectedPoiOsmId != null) {
            return Map3dTapResolution.Poi(osmId = hitSelectedPoiOsmId, isFromSelectedHighlight = true)
        }
        if (hitCategoryPoiOsmId != null) {
            return Map3dTapResolution.Poi(osmId = hitCategoryPoiOsmId, isFromSelectedHighlight = false)
        }
        if (hitRoad != null) {
            return Map3dTapResolution.Road(hitRoad)
        }
        return Map3dTapResolution.Empty
    }
}

/**
 * Dynamically identifies eligible road layers from the currently active style descriptors
 * by reusing Stage 2's [Map3dLayerClassifier.isTransportationLineLayer].
 * Never hardcodes provider source IDs or assumed layer names.
 */
object Map3dRoadEligibility {
    fun eligibleRoadLayerIds(descriptors: List<Map3dLayerDescriptor>): List<String> {
        return descriptors
            .asSequence()
            .filter { Map3dLayerClassifier.isTransportationLineLayer(it) }
            .map { it.id }
            .distinct()
            .toList()
    }
}

/**
 * Result of computing a safe, clamped screen-space position for a floating 3D info card.
 */
data class Map3dScreenAnchor(
    val xPx: Float,
    val yPx: Float,
    val isOffScreen: Boolean
)

/**
 * Pure layout math for positioning a screen-facing floating Compose card projected from a
 * geographic anchor coordinate in 3D mode. Handles viewport clamping, system-bar insets,
 * and off-screen anchors cleanly without crashing or leaving bounds.
 */
object Map3dFloatingCardAnchor {
    fun computeClampedCardPosition(
        anchorX: Float,
        anchorY: Float,
        cardWidthPx: Float,
        cardHeightPx: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        marginPx: Float = 24f,
        topInsetPx: Float = 0f,
        bottomInsetPx: Float = 0f,
        verticalGapPx: Float = 22f
    ): Map3dScreenAnchor {
        val safeW = viewportWidthPx.coerceAtLeast(1f)
        val safeH = viewportHeightPx.coerceAtLeast(1f)
        val minX = marginPx.coerceAtLeast(0f)
        val maxX = (safeW - cardWidthPx - marginPx).coerceAtLeast(minX)
        val minY = (topInsetPx + marginPx).coerceAtLeast(0f)
        val maxY = (safeH - bottomInsetPx - cardHeightPx - marginPx).coerceAtLeast(minY)

        val validAnchor = anchorX.isFinite() && anchorY.isFinite()
        val isOffScreen = !validAnchor ||
            anchorX < 0f || anchorX > safeW ||
            anchorY < 0f || anchorY > safeH

        if (!validAnchor) {
            return Map3dScreenAnchor(
                xPx = ((minX + maxX) / 2f).roundToInt().toFloat(),
                yPx = maxY.roundToInt().toFloat(),
                isOffScreen = true
            )
        }

        val desiredX = anchorX - (cardWidthPx / 2f)
        val clampedX = desiredX.coerceIn(minX, maxX)

        // Prefer above the marker; flip below if above would clip into the top safe inset.
        val aboveY = anchorY - cardHeightPx - verticalGapPx
        val belowY = anchorY + verticalGapPx
        val desiredY = if (aboveY >= minY) aboveY else belowY
        val clampedY = desiredY.coerceIn(minY, maxY)

        return Map3dScreenAnchor(
            xPx = clampedX.roundToInt().toFloat(),
            yPx = clampedY.roundToInt().toFloat(),
            isOffScreen = isOffScreen
        )
    }
}

/**
 * Pure JVM-testable seam representing a tap query executed on the active map surface in 3D mode.
 */
data class Map3dTapQueryHits(
    val hitPlaceId: String? = null,
    val hitRouteId: String? = null,
    val hitWaypointId: String? = null,
    val hitCategoryPoiOsmId: Long? = null,
    val hitSelectedPoiOsmId: Long? = null,
    val hitRoad: Map3dSelectedRoad? = null
)

interface Map3dSelectionQueryAdapter {
    fun getLayerDescriptors(): List<Map3dLayerDescriptor>
    fun queryAtTap(
        screenX: Float,
        screenY: Float,
        tapLat: Double,
        tapLng: Double,
        eligibleRoadLayerIds: List<String>,
        styleGeneration: Long
    ): Map3dTapQueryHits
    fun setSelectedRoadHighlight(geometryGeoJson: String?)
    fun clearSelectedRoadHighlight()
}
