package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.diagnostics.DiagnosticRepository
import com.example.map.engine.BuildingExtrusionLayerSnapshot
import com.example.map.engine.BuildingFillLayerSnapshot
import com.example.map.engine.GeographicCameraSnapshot
import com.example.map.engine.Map3dBuildingsMode
import com.example.map.engine.Map3dCameraAdapter
import com.example.map.engine.Map3dCameraDefaults
import com.example.map.engine.Map3dGreyColorTransform
import com.example.map.engine.Map3dHeightExpressions
import com.example.map.engine.Map3dLayerClassifier
import com.example.map.engine.Map3dLayerDescriptor
import com.example.map.engine.Map3dLayerKind
import com.example.map.engine.Map3dRoadLayerRole
import com.example.map.engine.Map3dScenePalette
import com.example.map.engine.Map3dSceneStyler
import com.example.map.engine.Map3dSourceKind
import com.example.map.engine.Map3dStyleAdapter
import com.example.map.engine.Map3dStylePropertyValue
import com.example.map.engine.MapEngineController
import com.example.map.engine.RoadLineLayerSnapshot
import com.example.map.source.MapSourceRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.style.layers.Property
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Verifies Stage 2 — Vian Maps: Native Buildings and Road Styling.
 *
 * Note: JVM/Robolectric tests exercise classification, luminance-preserving grey color conversion,
 * non-fabricating height expressions, fallback insertion guards, style reload recovery, exact 2D
 * property restoration, and Stage 1 integration via a fake style adapter.
 * Actual MapLibre OpenGL extrusion rendering, visual contrast, and Redmi A5 GPU/memory behavior
 * still require physical-device QA.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Map3dSceneStylingTest {

    private lateinit var app: Application

    private class FakeCameraAdapter(
        var camera: GeographicCameraSnapshot = GeographicCameraSnapshot(37.7749, -122.4194, 14.5, 20.0, 0.0),
        var currentMinZoom: Double = 0.0,
        var currentMaxPitch: Double = 60.0,
        var tiltEnabled: Boolean = false,
        var rotateEnabled: Boolean = true
    ) : Map3dCameraAdapter {
        override fun getCameraSnapshot(): GeographicCameraSnapshot = camera
        override fun getMinZoomLevel(): Double = currentMinZoom
        override fun getMaxPitch(): Double = currentMaxPitch
        override fun setMinZoomPreference(minZoom: Double) { currentMinZoom = minZoom }
        override fun setMaxPitchPreference(maxPitch: Double) { currentMaxPitch = maxPitch }
        override fun setTiltGesturesEnabled(enabled: Boolean) { tiltEnabled = enabled }
        override fun setRotateGesturesEnabled(enabled: Boolean) { rotateEnabled = enabled }
        override fun moveCamera(snapshot: GeographicCameraSnapshot) { camera = snapshot }
        override fun animateCamera(snapshot: GeographicCameraSnapshot, durationMs: Int) { camera = snapshot }
    }

    private class MutableFakeLayer(
        var descriptor: Map3dLayerDescriptor,
        var extrusion: BuildingExtrusionLayerSnapshot? = null,
        var fill: BuildingFillLayerSnapshot? = null,
        var road: RoadLineLayerSnapshot? = null
    )

    private class FakeMap3dStyleAdapter(
        private val sources: Map<String, Map3dSourceKind>,
        initialLayers: List<MutableFakeLayer>
    ) : Map3dStyleAdapter {
        val layerItems = initialLayers.toMutableList()
        var addFallbackCalls = 0
        var lastAddedFilterJson: String? = null
        var lastAddedAboveId: String? = null
        var lastAddedBelowId: String? = null
        var lastAddedSourceId: String? = null
        var lastAddedSourceLayer: String? = null
        var lastAddedHeightJson: String? = null
        var lastAddedBaseJson: String? = null

        fun find(id: String): MutableFakeLayer? = layerItems.firstOrNull { it.descriptor.id == id }

        override fun getLayers(): List<Map3dLayerDescriptor> = layerItems.map { it.descriptor }

        override fun getSourceKind(sourceId: String): Map3dSourceKind =
            sources[sourceId] ?: Map3dSourceKind.MISSING

        override fun hasLayer(layerId: String): Boolean = find(layerId) != null

        override fun removeLayer(layerId: String): Boolean = layerItems.removeAll { it.descriptor.id == layerId }

        override fun readExtrusionSnapshot(layerId: String): BuildingExtrusionLayerSnapshot? =
            find(layerId)?.extrusion

        override fun applyExtrusionStyle(
            layerId: String,
            color: Map3dStylePropertyValue?,
            opacity: Map3dStylePropertyValue?,
            height: Map3dStylePropertyValue?,
            base: Map3dStylePropertyValue?,
            verticalGradient: Map3dStylePropertyValue?,
            visibility: Map3dStylePropertyValue?
        ) {
            val layer = find(layerId) ?: return
            val cur = layer.extrusion ?: return
            val nextVis = visibility ?: cur.visibility
            layer.extrusion = cur.copy(
                color = color ?: cur.color,
                opacity = opacity ?: cur.opacity,
                height = height ?: cur.height,
                base = base ?: cur.base,
                verticalGradient = verticalGradient ?: cur.verticalGradient,
                visibility = nextVis
            )
            layer.descriptor = layer.descriptor.copy(visibility = nextVis)
        }

        override fun readBuildingFillSnapshot(layerId: String): BuildingFillLayerSnapshot? =
            find(layerId)?.fill

        override fun applyBuildingFillStyle(
            layerId: String,
            fillColor: Map3dStylePropertyValue?,
            fillOutlineColor: Map3dStylePropertyValue?,
            fillOpacity: Map3dStylePropertyValue?,
            visibility: Map3dStylePropertyValue?
        ) {
            val layer = find(layerId) ?: return
            val cur = layer.fill ?: return
            val nextVis = visibility ?: cur.visibility
            layer.fill = cur.copy(
                fillColor = fillColor ?: cur.fillColor,
                fillOutlineColor = fillOutlineColor ?: cur.fillOutlineColor,
                fillOpacity = fillOpacity ?: cur.fillOpacity,
                visibility = nextVis
            )
            layer.descriptor = layer.descriptor.copy(visibility = nextVis)
        }

        override fun readRoadLineSnapshot(layerId: String): RoadLineLayerSnapshot? =
            find(layerId)?.road

        override fun applyRoadLineStyle(
            layerId: String,
            lineColor: Map3dStylePropertyValue?,
            lineOpacity: Map3dStylePropertyValue?,
            visibility: Map3dStylePropertyValue?
        ) {
            val layer = find(layerId) ?: return
            val cur = layer.road ?: return
            val nextVis = visibility ?: cur.visibility
            layer.road = cur.copy(
                lineColor = lineColor ?: cur.lineColor,
                lineOpacity = lineOpacity ?: cur.lineOpacity,
                visibility = nextVis
            )
            layer.descriptor = layer.descriptor.copy(visibility = nextVis)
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
            if (hasLayer(layerId)) return true
            addFallbackCalls++
            lastAddedSourceId = sourceId
            lastAddedSourceLayer = sourceLayer
            lastAddedFilterJson = filterJson
            lastAddedAboveId = aboveLayerId
            lastAddedBelowId = belowLayerId
            lastAddedHeightJson = heightExpressionJson
            lastAddedBaseJson = baseExpressionJson

            val newLayer = MutableFakeLayer(
                descriptor = Map3dLayerDescriptor(
                    id = layerId,
                    kind = Map3dLayerKind.FILL_EXTRUSION,
                    sourceId = sourceId,
                    sourceLayer = sourceLayer,
                    filterJson = filterJson,
                    visibility = Map3dStylePropertyValue.Text(visibility),
                    minZoom = minZoom,
                    maxZoom = maxZoom
                ),
                extrusion = BuildingExtrusionLayerSnapshot(
                    layerId = layerId,
                    color = Map3dStylePropertyValue.Text(color),
                    opacity = Map3dStylePropertyValue.Number(opacity),
                    height = Map3dStylePropertyValue.Expr(heightExpressionJson),
                    base = Map3dStylePropertyValue.Expr(baseExpressionJson),
                    verticalGradient = Map3dStylePropertyValue.Flag(true),
                    visibility = Map3dStylePropertyValue.Text(visibility)
                )
            )
            val belowIdx = belowLayerId?.let { id -> layerItems.indexOfFirst { it.descriptor.id == id } } ?: -1
            val aboveIdx = aboveLayerId?.let { id -> layerItems.indexOfFirst { it.descriptor.id == id } } ?: -1
            when {
                belowIdx >= 0 -> layerItems.add(belowIdx, newLayer)
                aboveIdx >= 0 -> layerItems.add(aboveIdx + 1, newLayer)
                else -> layerItems.add(newLayer)
            }
            return true
        }
    }

    private fun buildLibertyStyle(isHybrid: Boolean): FakeMap3dStyleAdapter {
        val sources = buildMap {
            put("openmaptiles", Map3dSourceKind.VECTOR)
            if (isHybrid) put("satellite-raster-source", Map3dSourceKind.RASTER)
        }
        val buildingOpacity = if (isHybrid) 0.25f else 1.0f
        val layers = mutableListOf<MutableFakeLayer>()
        if (isHybrid) {
            layers.add(
                MutableFakeLayer(
                    Map3dLayerDescriptor(
                        id = "satellite-raster-layer",
                        kind = Map3dLayerKind.OTHER,
                        sourceId = "satellite-raster-source",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                )
            )
        }
        layers.addAll(
            listOf(
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "building",
                        kind = Map3dLayerKind.FILL,
                        sourceId = "openmaptiles",
                        sourceLayer = "building",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    fill = BuildingFillLayerSnapshot(
                        layerId = "building",
                        fillColor = Map3dStylePropertyValue.Text("rgba(216, 208, 200, 1)"),
                        fillOutlineColor = Map3dStylePropertyValue.Text("#BFA995"),
                        fillOpacity = Map3dStylePropertyValue.Number(buildingOpacity),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "building-3d",
                        kind = Map3dLayerKind.FILL_EXTRUSION,
                        sourceId = "openmaptiles",
                        sourceLayer = "building",
                        filterJson = """["!=",["get","hide_3d"],true]""",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    extrusion = BuildingExtrusionLayerSnapshot(
                        layerId = "building-3d",
                        color = Map3dStylePropertyValue.Text("#DDD5C8"),
                        opacity = Map3dStylePropertyValue.Number(0.8f),
                        height = Map3dStylePropertyValue.Expr("""["get","render_height"]"""),
                        base = Map3dStylePropertyValue.Expr("""["get","render_min_height"]"""),
                        verticalGradient = Map3dStylePropertyValue.Flag(false),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                // Non-"road" ID detected via sourceLayer = "transportation" and filter
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "motorway_casing",
                        kind = Map3dLayerKind.LINE,
                        sourceId = "openmaptiles",
                        sourceLayer = "transportation",
                        filterJson = """["==","class","motorway"]""",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    road = RoadLineLayerSnapshot(
                        layerId = "motorway_casing",
                        lineColor = Map3dStylePropertyValue.Text("#CF6A7A"),
                        lineOpacity = Map3dStylePropertyValue.Number(1.0f),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "highway_fill_expr",
                        kind = Map3dLayerKind.LINE,
                        sourceId = "openmaptiles",
                        sourceLayer = "transportation",
                        filterJson = """["in","class","motorway","primary","residential"]""",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    road = RoadLineLayerSnapshot(
                        layerId = "highway_fill_expr",
                        lineColor = Map3dStylePropertyValue.Expr(
                            """["match",["get","class"],"motorway","#E892A2","primary","#FCD6A4","residential","#FFFFFF","#D8D8D8"]"""
                        ),
                        lineOpacity = Map3dStylePropertyValue.Number(1.0f),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "tunnel_minor",
                        kind = Map3dLayerKind.LINE,
                        sourceId = "openmaptiles",
                        sourceLayer = "transportation",
                        filterJson = """["all",["==","brunnel","tunnel"],["==","class","minor"]]""",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    road = RoadLineLayerSnapshot(
                        layerId = "tunnel_minor",
                        lineColor = Map3dStylePropertyValue.Text("#F2E4C9"),
                        lineOpacity = Map3dStylePropertyValue.Number(0.85f),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "bridge_major",
                        kind = Map3dLayerKind.LINE,
                        sourceId = "openmaptiles",
                        sourceLayer = "transportation",
                        filterJson = """["all",["==","brunnel","bridge"],["==","class","primary"]]""",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    road = RoadLineLayerSnapshot(
                        layerId = "bridge_major",
                        lineColor = Map3dStylePropertyValue.Text("#F9B29C"),
                        lineOpacity = Map3dStylePropertyValue.Number(1.0f),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "transit_rail_track",
                        kind = Map3dLayerKind.LINE,
                        sourceId = "openmaptiles",
                        sourceLayer = "transportation",
                        filterJson = """["==","class","rail"]""",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    road = RoadLineLayerSnapshot(
                        layerId = "transit_rail_track",
                        lineColor = Map3dStylePropertyValue.Text("#8B5CF6"),
                        lineOpacity = Map3dStylePropertyValue.Number(0.9f),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                // Labels / shields / Vian overlays / waterways must NEVER be modified
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "road_shield",
                        kind = Map3dLayerKind.SYMBOL,
                        sourceId = "openmaptiles",
                        sourceLayer = "transportation_name",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "vian-user-routes-line",
                        kind = Map3dLayerKind.LINE,
                        sourceId = "vian-user-routes-source",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    road = RoadLineLayerSnapshot(
                        layerId = "vian-user-routes-line",
                        lineColor = Map3dStylePropertyValue.Text("#059669"),
                        lineOpacity = Map3dStylePropertyValue.Number(1.0f),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "waterway",
                        kind = Map3dLayerKind.LINE,
                        sourceId = "openmaptiles",
                        sourceLayer = "waterway",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    road = RoadLineLayerSnapshot(
                        layerId = "waterway",
                        lineColor = Map3dStylePropertyValue.Text("#A0C8F0"),
                        lineOpacity = Map3dStylePropertyValue.Number(1.0f),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                )
            )
        )
        return FakeMap3dStyleAdapter(sources, layers)
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DiagnosticRepository.clear()
    }

    @Test
    fun s2_01_reusesExistingExtrusionLayerWithoutDuplicationAndPreservesDataDrivenHeights() {
        val adapter = buildLibertyStyle(isHybrid = false)
        val initialCount = adapter.layerItems.size
        val styler = Map3dSceneStyler()

        val result = styler.apply(
            adapter = adapter,
            styleGeneration = 1L,
            isHybrid = false,
            showBuildings = true,
            showRoads = true
        )

        assertEquals(Map3dBuildingsMode.REUSED_EXTRUSION, result.buildingsMode)
        assertEquals(listOf("building-3d"), result.buildingExtrusionLayerIds)
        assertNull(result.addedFallbackLayerId)
        assertEquals(0, adapter.addFallbackCalls)
        assertEquals(initialCount, adapter.layerItems.size)

        val building3d = adapter.find("building-3d")!!
        assertEquals(
            Map3dStylePropertyValue.Text(Map3dScenePalette.VECTOR_BUILDING_EXTRUSION_COLOR),
            building3d.extrusion!!.color
        )
        assertEquals(
            Map3dStylePropertyValue.Number(Map3dScenePalette.VECTOR_BUILDING_EXTRUSION_OPACITY),
            building3d.extrusion!!.opacity
        )
        assertEquals(
            Map3dStylePropertyValue.Expr("""["get","render_height"]"""),
            building3d.extrusion!!.height
        )
        assertEquals(
            Map3dStylePropertyValue.Expr("""["get","render_min_height"]"""),
            building3d.extrusion!!.base
        )
        assertEquals("""["!=",["get","hide_3d"],true]""", building3d.descriptor.filterJson)
        assertEquals("openmaptiles", building3d.descriptor.sourceId)
        assertEquals("building", building3d.descriptor.sourceLayer)
    }

    @Test
    fun s2_02_compatibleStyleWithoutExtrusionAddsSingleFallbackLayerBelowLabels() {
        val adapter = FakeMap3dStyleAdapter(
            sources = mapOf("custom_vec" to Map3dSourceKind.VECTOR),
            initialLayers = listOf(
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "structures",
                        kind = Map3dLayerKind.FILL,
                        sourceId = "custom_vec",
                        sourceLayer = "building",
                        minZoom = 11f,
                        maxZoom = 22f,
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    fill = BuildingFillLayerSnapshot(
                        layerId = "structures",
                        fillColor = Map3dStylePropertyValue.Text("#E0D6CC"),
                        fillOutlineColor = Map3dStylePropertyValue.Text("#C0B0A0"),
                        fillOpacity = Map3dStylePropertyValue.Number(1.0f),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                ),
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "street_labels",
                        kind = Map3dLayerKind.SYMBOL,
                        sourceId = "custom_vec",
                        sourceLayer = "transportation_name",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                )
            )
        )
        val styler = Map3dSceneStyler()

        val result = styler.apply(adapter, styleGeneration = 1L, isHybrid = false, showBuildings = true, showRoads = true)
        assertEquals(Map3dBuildingsMode.ADDED_FALLBACK_EXTRUSION, result.buildingsMode)
        assertEquals(Map3dScenePalette.FALLBACK_BUILDING_EXTRUSION_LAYER_ID, result.addedFallbackLayerId)
        assertEquals(1, adapter.addFallbackCalls)
        assertEquals("custom_vec", adapter.lastAddedSourceId)
        assertEquals("building", adapter.lastAddedSourceLayer)
        assertEquals("street_labels", adapter.lastAddedBelowId)
        assertTrue(adapter.layerItems.indexOfFirst { it.descriptor.id == Map3dScenePalette.FALLBACK_BUILDING_EXTRUSION_LAYER_ID } <
            adapter.layerItems.indexOfFirst { it.descriptor.id == "street_labels" })

        // Re-applying on same generation does NOT add a second layer
        styler.apply(adapter, styleGeneration = 1L, isHybrid = false, showBuildings = true, showRoads = true)
        assertEquals(1, adapter.addFallbackCalls)
        assertEquals(3, adapter.layerItems.size)
    }

    @Test
    fun s2_03_incompatibleRasterAndDemoStylesStayFlatAndNeverCrash() {
        val rasterAdapter = FakeMap3dStyleAdapter(
            sources = mapOf("osm-raster-source" to Map3dSourceKind.RASTER),
            initialLayers = listOf(
                MutableFakeLayer(
                    Map3dLayerDescriptor(
                        id = "osm-raster-layer",
                        kind = Map3dLayerKind.OTHER,
                        sourceId = "osm-raster-source",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                )
            )
        )
        val demoAdapter = FakeMap3dStyleAdapter(
            sources = mapOf("maplibre" to Map3dSourceKind.VECTOR),
            initialLayers = listOf(
                MutableFakeLayer(
                    Map3dLayerDescriptor(
                        id = "countries-fill",
                        kind = Map3dLayerKind.FILL,
                        sourceId = "maplibre",
                        sourceLayer = "countries",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                )
            )
        )

        val styler = Map3dSceneStyler()
        val rasterResult = styler.apply(rasterAdapter, 1L, isHybrid = false, showBuildings = true, showRoads = true)
        assertEquals(Map3dBuildingsMode.UNSUPPORTED_FLAT, rasterResult.buildingsMode)
        assertEquals(0, rasterResult.styledRoadLayerCount)
        assertEquals(0, rasterAdapter.addFallbackCalls)
        assertEquals(1, rasterAdapter.layerItems.size)

        styler.onStyleReloaded()
        val demoResult = styler.apply(demoAdapter, 2L, isHybrid = false, showBuildings = true, showRoads = true)
        assertEquals(Map3dBuildingsMode.UNSUPPORTED_FLAT, demoResult.buildingsMode)
        assertEquals(0, demoResult.styledRoadLayerCount)
        assertEquals(0, demoAdapter.addFallbackCalls)
        assertEquals(1, demoAdapter.layerItems.size)
    }

    @Test
    fun s2_04_heightExpressionsNeverFabricateHeightsForMissingData() {
        val h = Map3dHeightExpressions.HEIGHT_EXPRESSION_JSON
        val b = Map3dHeightExpressions.BASE_EXPRESSION_JSON
        val f = Map3dHeightExpressions.FALLBACK_EXTRUSION_FILTER_JSON

        assertTrue(h.contains(""""has","render_height""""))
        assertTrue(h.contains(""""has","height""""))
        assertTrue(h.endsWith(",0]"))
        assertTrue(b.contains(""""has","render_min_height""""))
        assertTrue(b.contains(""""has","min_height""""))
        assertTrue(b.endsWith(",0]"))
        assertTrue(f.contains(""""has","render_height""""))
        assertTrue(f.contains(""""has","height""""))
        assertTrue(f.contains("hide_3d"))

        // Existing extrusion layer with null/missing height uses the non-fabricating expression
        val adapter = FakeMap3dStyleAdapter(
            sources = mapOf("vec" to Map3dSourceKind.VECTOR),
            initialLayers = listOf(
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "building-3d",
                        kind = Map3dLayerKind.FILL_EXTRUSION,
                        sourceId = "vec",
                        sourceLayer = "building"
                    ),
                    extrusion = BuildingExtrusionLayerSnapshot(
                        layerId = "building-3d",
                        color = Map3dStylePropertyValue.Text("#CCC"),
                        opacity = Map3dStylePropertyValue.Number(0.8f),
                        height = Map3dStylePropertyValue.Unset,
                        base = Map3dStylePropertyValue.Unset,
                        verticalGradient = Map3dStylePropertyValue.Unset,
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                )
            )
        )
        val styler = Map3dSceneStyler()
        styler.apply(adapter, 1L, isHybrid = false, showBuildings = true, showRoads = true)
        assertEquals(
            Map3dStylePropertyValue.Expr(h),
            adapter.find("building-3d")!!.extrusion!!.height
        )
        assertEquals(
            Map3dStylePropertyValue.Expr(b),
            adapter.find("building-3d")!!.extrusion!!.base
        )
    }

    @Test
    fun s2_05_greyRoadStylingPreservesHierarchyMatchKeysTunnelOpacityAndExcludesOverlays() {
        val adapter = buildLibertyStyle(isHybrid = false)
        val styler = Map3dSceneStyler()
        val result = styler.apply(adapter, 1L, isHybrid = false, showBuildings = true, showRoads = true)

        assertEquals(5, result.styledRoadLayerCount)

        // Match expression keeps class keys untouched and converts only color outputs to grey
        val exprText = (adapter.find("highway_fill_expr")!!.road!!.lineColor as Map3dStylePropertyValue.Expr).expressionJson
        assertTrue(exprText.contains(""""motorway""""))
        assertTrue(exprText.contains(""""primary""""))
        assertTrue(exprText.contains(""""residential""""))
        assertFalse(exprText.contains("#E892A2"))
        assertFalse(exprText.contains("#FCD6A4"))

        // Road casing stays darker than road fill, tunnel retains reduced opacity
        val casingHex = (adapter.find("motorway_casing")!!.road!!.lineColor as Map3dStylePropertyValue.Text).value
        val bridgeHex = (adapter.find("bridge_major")!!.road!!.lineColor as Map3dStylePropertyValue.Text).value
        assertTrue("Expected casing ($casingHex) darker than bridge fill ($bridgeHex)", hexLuminance(casingHex) < hexLuminance(bridgeHex))

        val tunnelOpacity = (adapter.find("tunnel_minor")!!.road!!.lineOpacity as Map3dStylePropertyValue.Number).value
        assertEquals(0.85f * Map3dScenePalette.TUNNEL_OPACITY_SCALE, tunnelOpacity, 1e-4f)

        // Non-road layers (waterway, vian route overlay, shields) untouched
        assertEquals(Map3dStylePropertyValue.Text("#059669"), adapter.find("vian-user-routes-line")!!.road!!.lineColor)
        assertEquals(Map3dStylePropertyValue.Text("#A0C8F0"), adapter.find("waterway")!!.road!!.lineColor)
        assertEquals(Map3dRoadLayerRole.RAIL, Map3dLayerClassifier.classifyRoadRole(adapter.find("transit_rail_track")!!.descriptor))

        // Hybrid road fill vs casing contrast
        val hybridFill = Map3dGreyColorTransform.toGreyColor("#E892A2", Map3dRoadLayerRole.FILL, isHybrid = true)
        val hybridCasing = Map3dGreyColorTransform.toGreyColor("#CF6A7A", Map3dRoadLayerRole.CASING, isHybrid = true)
        assertTrue(hexLuminance(hybridCasing) < hexLuminance(hybridFill))
    }

    @Test
    fun s2_06_exitRestoresExact2dPropertiesIncludingExpressionsAndHybridOpacity() {
        val adapter = buildLibertyStyle(isHybrid = true)
        val originalBuildingFill = adapter.find("building")!!.fill
        val originalExtrusion = adapter.find("building-3d")!!.extrusion
        val originalMotorwayCasing = adapter.find("motorway_casing")!!.road
        val originalHighwayExpr = adapter.find("highway_fill_expr")!!.road
        val originalTunnel = adapter.find("tunnel_minor")!!.road
        val originalRail = adapter.find("transit_rail_track")!!.road

        val styler = Map3dSceneStyler()
        styler.apply(adapter, 1L, isHybrid = true, showBuildings = true, showRoads = true)

        // Hybrid 0.25f opacity stays preserved even during 3D
        assertEquals(Map3dStylePropertyValue.Number(0.25f), adapter.find("building")!!.fill!!.fillOpacity)
        assertNotEquals(originalExtrusion!!.color, adapter.find("building-3d")!!.extrusion!!.color)

        val restored = styler.restore(adapter, 1L)
        assertTrue(restored)
        assertEquals(originalBuildingFill, adapter.find("building")!!.fill)
        assertEquals(originalExtrusion, adapter.find("building-3d")!!.extrusion)
        assertEquals(originalMotorwayCasing, adapter.find("motorway_casing")!!.road)
        assertEquals(originalHighwayExpr, adapter.find("highway_fill_expr")!!.road)
        assertEquals(originalTunnel, adapter.find("tunnel_minor")!!.road)
        assertEquals(originalRail, adapter.find("transit_rail_track")!!.road)
    }

    @Test
    fun s2_07_repeatedEnterExitCyclesAndFallbackRemovalLeaveZeroLeftoverLayers() {
        val cameraAdapter = FakeCameraAdapter()
        val styleAdapter = buildLibertyStyle(isHybrid = false)
        val initialCount = styleAdapter.layerItems.size
        val originalExtrusionColor = styleAdapter.find("building-3d")!!.extrusion!!.color

        val controller = MapEngineController(
            context = app,
            initialLat = 37.7749,
            initialLng = -122.4194,
            initialZoom = 14.5,
            initialBearing = 20.0,
            onCameraMoved = { _, _, _, _ -> }
        )
        controller.set3dCameraAdapterForTesting(cameraAdapter)
        controller.set3dStyleAdapterForTesting(styleAdapter)

        repeat(5) {
            controller.enter3dMode()
            assertTrue(controller.is3dModeActive)
            assertEquals(Map3dCameraDefaults.INITIAL_3D_PITCH_DEGREES, cameraAdapter.camera.tilt, 1e-6)
            assertEquals(initialCount, styleAdapter.layerItems.size)
            assertEquals(
                Map3dStylePropertyValue.Text(Map3dScenePalette.VECTOR_BUILDING_EXTRUSION_COLOR),
                styleAdapter.find("building-3d")!!.extrusion!!.color
            )
            controller.exit3dMode()
            assertFalse(controller.is3dModeActive)
            assertEquals(0.0, cameraAdapter.camera.tilt, 1e-6)
            assertEquals(originalExtrusionColor, styleAdapter.find("building-3d")!!.extrusion!!.color)
            assertEquals(initialCount, styleAdapter.layerItems.size)
        }

        // Fallback style also removes added layer cleanly on every exit
        val fallbackStyle = FakeMap3dStyleAdapter(
            sources = mapOf("vec" to Map3dSourceKind.VECTOR),
            initialLayers = listOf(
                MutableFakeLayer(
                    descriptor = Map3dLayerDescriptor(
                        id = "building",
                        kind = Map3dLayerKind.FILL,
                        sourceId = "vec",
                        sourceLayer = "building",
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    ),
                    fill = BuildingFillLayerSnapshot(
                        layerId = "building",
                        fillColor = Map3dStylePropertyValue.Text("#D8D0C8"),
                        fillOutlineColor = Map3dStylePropertyValue.Text("#BFA995"),
                        fillOpacity = Map3dStylePropertyValue.Number(1.0f),
                        visibility = Map3dStylePropertyValue.Text(Property.VISIBLE)
                    )
                )
            )
        )
        controller.set3dStyleAdapterForTesting(fallbackStyle)
        repeat(3) {
            controller.enter3dMode()
            assertTrue(fallbackStyle.hasLayer(Map3dScenePalette.FALLBACK_BUILDING_EXTRUSION_LAYER_ID))
            controller.exit3dMode()
            assertFalse(fallbackStyle.hasLayer(Map3dScenePalette.FALLBACK_BUILDING_EXTRUSION_LAYER_ID))
            assertEquals(Map3dStylePropertyValue.Text("#D8D0C8"), fallbackStyle.find("building")!!.fill!!.fillColor)
        }

        controller.release()
    }

    @Test
    fun s2_08_styleReloadDuring3dReappliesStylingAndExitRestoresNewStyleWithoutStaleSnapshot() {
        val cameraAdapter = FakeCameraAdapter()
        val hybridAdapter = buildLibertyStyle(isHybrid = true)
        val controller = MapEngineController(
            context = app,
            initialLat = 37.7749,
            initialLng = -122.4194,
            initialZoom = 15.0,
            initialBearing = 0.0,
            onCameraMoved = { _, _, _, _ -> }
        )
        controller.set3dCameraAdapterForTesting(cameraAdapter)
        controller.notifyStyleReloadedForTesting(
            newStyleDef = MapSourceRepository.HYBRID_SATELLITE_OSM,
            adapter = hybridAdapter
        )
        controller.enter3dMode()

        assertEquals(Map3dStylePropertyValue.Number(0.25f), hybridAdapter.find("building")!!.fill!!.fillOpacity)
        assertEquals(
            Map3dStylePropertyValue.Text(Map3dScenePalette.HYBRID_BUILDING_EXTRUSION_COLOR),
            hybridAdapter.find("building-3d")!!.extrusion!!.color
        )

        // Simulate style reload switching from Hybrid (0.25f opacity) to Pure Vector Liberty (1.0f opacity)
        val vectorAdapter = buildLibertyStyle(isHybrid = false)
        controller.notifyStyleReloadedForTesting(
            newStyleDef = MapSourceRepository.OPEN_FREE_MAP_LIBERTY,
            adapter = vectorAdapter
        )
        assertEquals(
            Map3dStylePropertyValue.Text(Map3dScenePalette.VECTOR_BUILDING_EXTRUSION_COLOR),
            vectorAdapter.find("building-3d")!!.extrusion!!.color
        )
        assertEquals(Map3dStylePropertyValue.Number(1.0f), vectorAdapter.find("building")!!.fill!!.fillOpacity)

        // Exiting after reload restores Pure Vector's 1.0f opacity and original color (NOT Hybrid's 0.25f!)
        controller.exit3dMode()
        assertEquals(Map3dStylePropertyValue.Number(1.0f), vectorAdapter.find("building")!!.fill!!.fillOpacity)
        assertEquals(Map3dStylePropertyValue.Text("#DDD5C8"), vectorAdapter.find("building-3d")!!.extrusion!!.color)
        assertEquals(Map3dStylePropertyValue.Text("rgba(216, 208, 200, 1)"), vectorAdapter.find("building")!!.fill!!.fillColor)

        // Stale snapshot test: switching to incompatible raster style after entering 3D and exiting stays safe
        controller.enter3dMode()
        val rasterAdapter = FakeMap3dStyleAdapter(
            sources = mapOf("osm-raster-source" to Map3dSourceKind.RASTER),
            initialLayers = listOf(
                MutableFakeLayer(
                    Map3dLayerDescriptor("osm-raster-layer", Map3dLayerKind.OTHER, sourceId = "osm-raster-source")
                )
            )
        )
        controller.notifyStyleReloadedForTesting(MapSourceRepository.OSM_RASTER_DEV, rasterAdapter)
        assertEquals(Map3dBuildingsMode.UNSUPPORTED_FLAT, controller.get3dStyleApplyResultForTesting()?.buildingsMode)
        controller.exit3dMode()
        assertEquals(1, rasterAdapter.layerItems.size)
        controller.release()
    }

    @Test
    fun s2_09_restoreHandlesRemovedLayersAndRespectsCompositionVisibilityChanges() {
        val adapter = buildLibertyStyle(isHybrid = false)
        val styler = Map3dSceneStyler()
        styler.apply(adapter, 1L, isHybrid = false, showBuildings = true, showRoads = true)

        // Simulate user hiding buildings via MapComposition while in 3D mode
        styler.updateBaseVisibilityForComposition("building", Property.NONE)
        styler.updateBaseVisibilityForComposition("building-3d", Property.NONE)

        // Simulate a layer disappearing before restore
        adapter.removeLayer("tunnel_minor")

        assertTrue(styler.restore(adapter, 1L))
        assertEquals(Map3dStylePropertyValue.Text(Property.NONE), adapter.find("building")!!.fill!!.visibility)
        assertEquals(Map3dStylePropertyValue.Text(Property.NONE), adapter.find("building-3d")!!.extrusion!!.visibility)
        assertEquals(Map3dStylePropertyValue.Text(Property.VISIBLE), adapter.find("motorway_casing")!!.road!!.visibility)

        // Mismatched generation never restores stale snapshot onto new style
        styler.apply(adapter, 2L, isHybrid = false, showBuildings = true, showRoads = true)
        assertFalse(styler.restore(adapter, 99L))
        assertNull(styler.activeSnapshot)
    }

    @Test
    fun s2_10_visibleTileCoordinatorLimitsRemainUnchangedAndDiagnosticsContainNoCoordinates() {
        val projectRoot = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/java/com/example/map/acquisition/VisibleTileCoordinator.kt").exists() }
        assertNotNull(projectRoot)
        val coordinatorSrc = File(projectRoot!!, "app/src/main/java/com/example/map/acquisition/VisibleTileCoordinator.kt").readText()
        assertTrue(coordinatorSrc.contains("Semaphore(4)"))
        assertTrue(coordinatorSrc.contains("delay(750)"))
        assertTrue(coordinatorSrc.contains("coerceIn(0, 14)"))
        assertTrue(coordinatorSrc.contains("tiles.take(24)"))
        assertTrue(coordinatorSrc.contains("3000"))

        val cameraAdapter = FakeCameraAdapter()
        val styleAdapter = buildLibertyStyle(isHybrid = false)
        val controller = MapEngineController(
            context = app,
            initialLat = 38.4237,
            initialLng = 27.1428,
            initialZoom = 15.0,
            initialBearing = 0.0,
            onCameraMoved = { _, _, _, _ -> }
        )
        controller.set3dCameraAdapterForTesting(cameraAdapter)
        controller.set3dStyleAdapterForTesting(styleAdapter)
        controller.enter3dMode()
        controller.exit3dMode()

        val logs = DiagnosticRepository.eventsFlow.value.filter { it.stage?.startsWith("MAP_3D_STYLE_") == true }
        assertTrue(logs.any { it.stage == "MAP_3D_STYLE_APPLIED" })
        assertTrue(logs.any { it.stage == "MAP_3D_STYLE_RESTORED" })
        logs.forEach { entry ->
            assertFalse(entry.description.contains("38.4237"))
            assertFalse(entry.description.contains("27.1428"))
        }
        controller.release()
    }

    private fun hexLuminance(hex: String): Double {
        val clean = hex.removePrefix("#")
        val r = clean.substring(0, 2).toInt(16)
        val g = clean.substring(2, 4).toInt(16)
        val b = clean.substring(4, 6).toInt(16)
        return 0.299 * r + 0.587 * g + 0.114 * b
    }
}
