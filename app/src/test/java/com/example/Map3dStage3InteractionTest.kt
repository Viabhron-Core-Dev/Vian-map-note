package com.example

import android.app.Application
import android.graphics.PointF
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.OsmPoiRecord
import com.example.data.db.UserPlaceEntity
import com.example.data.osm.CategoryHighlightedPoi
import com.example.data.osm.PoiCategoryHighlightDefaults
import com.example.data.osm.PoiHighlightCategory
import com.example.data.places.RoutePoint
import com.example.data.places.SavedRouteModel
import com.example.diagnostics.DiagnosticRepository
import com.example.map.engine.GeographicCameraSnapshot
import com.example.map.engine.Map3dCameraAdapter
import com.example.map.engine.Map3dCameraDefaults
import com.example.map.engine.Map3dFloatingCardAnchor
import com.example.map.engine.Map3dLayerDescriptor
import com.example.map.engine.Map3dLayerKind
import com.example.map.engine.Map3dRoadEligibility
import com.example.map.engine.Map3dSavedFeatureColors
import com.example.map.engine.Map3dSelectedRoad
import com.example.map.engine.Map3dSelection
import com.example.map.engine.Map3dSelectionQueryAdapter
import com.example.map.engine.Map3dSourceKind
import com.example.map.engine.Map3dStyleAdapter
import com.example.map.engine.Map3dStylePropertyValue
import com.example.map.engine.Map3dTapPriority
import com.example.map.engine.Map3dTapQueryHits
import com.example.map.engine.Map3dTapResolution
import com.example.map.engine.MapEngineController
import com.example.map.engine.BuildingExtrusionLayerSnapshot
import com.example.map.engine.BuildingFillLayerSnapshot
import com.example.map.engine.RoadLineLayerSnapshot
import com.example.ui.components.Map3dPoiSelectionCard
import com.example.ui.components.Map3dRoadSelectionCard
import com.example.ui.components.parseRealPoiTags
import com.example.ui.screens.MapViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

/**
 * Verifies Geographic 3D Stage 3:
 * Interactive POIs, selectable grey roads, sky-blue saved features, exact 3D tap priority,
 * floating-card clamping/projection, style-reload safety, and exact 2D restoration.
 *
 * Note: JVM/Robolectric tests do not verify physical OpenGL ES rendering smoothness,
 * real vector-tile provider metadata richness, or touch feel on Xiaomi Redmi A5 hardware.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Map3dStage3InteractionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application

    private class FakeCameraAdapter(
        var camera: GeographicCameraSnapshot = GeographicCameraSnapshot(
            latitude = 47.6062,
            longitude = -122.3321,
            zoom = 13.0,
            bearing = 18.0,
            tilt = 0.0
        ),
        var currentMinZoom: Double = 2.0,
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

    private class FakeStyleAdapter(
        private val layers: List<Map3dLayerDescriptor>,
        private val roadColors: MutableMap<String, String> = mutableMapOf()
    ) : Map3dStyleAdapter {
        override fun getLayers(): List<Map3dLayerDescriptor> = layers
        override fun hasLayer(layerId: String): Boolean = layers.any { it.id == layerId }
        override fun getSourceKind(sourceId: String): Map3dSourceKind = Map3dSourceKind.VECTOR
        override fun removeLayer(layerId: String): Boolean = false
        override fun readExtrusionSnapshot(layerId: String): BuildingExtrusionLayerSnapshot? = null
        override fun applyExtrusionStyle(
            layerId: String,
            color: Map3dStylePropertyValue?,
            opacity: Map3dStylePropertyValue?,
            height: Map3dStylePropertyValue?,
            base: Map3dStylePropertyValue?,
            verticalGradient: Map3dStylePropertyValue?,
            visibility: Map3dStylePropertyValue?
        ) = Unit
        override fun readBuildingFillSnapshot(layerId: String): BuildingFillLayerSnapshot? = null
        override fun applyBuildingFillStyle(
            layerId: String,
            fillColor: Map3dStylePropertyValue?,
            fillOutlineColor: Map3dStylePropertyValue?,
            fillOpacity: Map3dStylePropertyValue?,
            visibility: Map3dStylePropertyValue?
        ) = Unit
        override fun readRoadLineSnapshot(layerId: String): RoadLineLayerSnapshot {
            return RoadLineLayerSnapshot(
                layerId = layerId,
                lineColor = Map3dStylePropertyValue.Text(roadColors[layerId] ?: "#F59E0B"),
                lineOpacity = Map3dStylePropertyValue.Number(1f),
                visibility = Map3dStylePropertyValue.Text("visible")
            )
        }
        override fun applyRoadLineStyle(
            layerId: String,
            lineColor: Map3dStylePropertyValue?,
            lineOpacity: Map3dStylePropertyValue?,
            visibility: Map3dStylePropertyValue?
        ) {
            if (lineColor is Map3dStylePropertyValue.Text) {
                roadColors[layerId] = lineColor.value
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
        ): Boolean = false
        fun roadColorOf(layerId: String): String? = roadColors[layerId]
    }

    private class FakeSelectionQueryAdapter(
        private val descriptors: List<Map3dLayerDescriptor>,
        var nextHits: Map3dTapQueryHits = Map3dTapQueryHits()
    ) : Map3dSelectionQueryAdapter {
        var queryCount: Int = 0
        var lastEligibleLayers: List<String> = emptyList()
        var activeHighlightGeoJson: String? = null
        var clearCount: Int = 0

        override fun getLayerDescriptors(): List<Map3dLayerDescriptor> = descriptors
        override fun queryAtTap(
            screenX: Float,
            screenY: Float,
            tapLat: Double,
            tapLng: Double,
            eligibleRoadLayerIds: List<String>,
            styleGeneration: Long
        ): Map3dTapQueryHits {
            queryCount++
            lastEligibleLayers = eligibleRoadLayerIds
            return nextHits
        }
        override fun setSelectedRoadHighlight(geometryGeoJson: String?) {
            activeHighlightGeoJson = geometryGeoJson
        }
        override fun clearSelectedRoadHighlight() {
            activeHighlightGeoJson = null
            clearCount++
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DiagnosticRepository.clear()
    }

    @After
    fun tearDown() {
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    private fun newController(): MapEngineController {
        return MapEngineController(
            context = app,
            initialLat = 47.6062,
            initialLng = -122.3321,
            initialZoom = 13.0,
            initialBearing = 18.0,
            onCameraMoved = { _, _, _, _ -> }
        )
    }

    private fun sampleRoad(
        layerId: String = "road_primary",
        styleGeneration: Long = 0L,
        geoJson: String? = """{"type":"LineString","coordinates":[[-122.332,47.606],[-122.330,47.607]]}"""
    ): Map3dSelectedRoad = Map3dSelectedRoad.extractFromProperties(
        layerId = layerId,
        sourceLayer = "transportation",
        properties = mapOf(
            "name" to "Pine Street",
            "ref" to "WA-99",
            "class" to "primary",
            "surface" to "asphalt",
            "bridge" to 1
        ),
        anchorLat = 47.6065,
        anchorLng = -122.331,
        geometryGeoJson = geoJson,
        styleGeneration = styleGeneration
    )

    private fun samplePoi(
        osmId: Long = 9001L,
        name: String = "Central Library",
        category: String = "amenity",
        subCategory: String? = "library",
        tagsJson: String = """{"wheelchair":"yes","note":"Quiet floor"}"""
    ) = OsmPoiRecord(
        osmId = osmId,
        name = name,
        category = category,
        subCategory = subCategory,
        latitude = 47.6067,
        longitude = -122.3325,
        sourceTileZ = 14,
        sourceTileX = 2624,
        sourceTileY = 5723,
        tagsJson = tagsJson,
        layerName = "poi"
    )

    // 1. 3D tap dispatch and exact selection priority
    @Test
    fun stage3_01_tapPriority_enforcesExactOrder() {
        val road = sampleRoad()
        assertEquals(
            Map3dTapResolution.Placemark("p1"),
            Map3dTapPriority.resolve3dTap(
                hitPlaceId = "p1",
                hitRouteId = "r1",
                hitWaypointId = "wp1",
                hitCategoryPoiOsmId = 100L,
                hitSelectedPoiOsmId = 200L,
                hitRoad = road
            )
        )
        assertEquals(
            Map3dTapResolution.Route("r1", "wp1"),
            Map3dTapPriority.resolve3dTap(
                hitPlaceId = null,
                hitRouteId = "r1",
                hitWaypointId = "wp1",
                hitCategoryPoiOsmId = 100L,
                hitSelectedPoiOsmId = 200L,
                hitRoad = road
            )
        )
        assertEquals(
            Map3dTapResolution.Poi(200L, isFromSelectedHighlight = true),
            Map3dTapPriority.resolve3dTap(
                hitCategoryPoiOsmId = 100L,
                hitSelectedPoiOsmId = 200L,
                hitRoad = road
            )
        )
        assertEquals(
            Map3dTapResolution.Poi(100L, isFromSelectedHighlight = false),
            Map3dTapPriority.resolve3dTap(
                hitCategoryPoiOsmId = 100L,
                hitRoad = road
            )
        )
        assertEquals(
            Map3dTapResolution.Road(road),
            Map3dTapPriority.resolve3dTap(hitRoad = road)
        )
        assertEquals(
            Map3dTapResolution.Empty,
            Map3dTapPriority.resolve3dTap()
        )
    }

    // 2. Existing 2D tap and long-press behavior unchanged; long-press disabled in 3D
    @Test
    fun stage3_02_2dTapAndLongPressUnchanged_longPressDisabledIn3d() {
        val controller = newController()
        val cam = FakeCameraAdapter()
        controller.set3dCameraAdapterForTesting(cam)

        var tappedPlace: String? = null
        var tappedRoute: String? = null
        var tappedPoi = false
        var emptyTapCount = 0
        var longPressCount = 0
        var tap3dCount = 0

        controller.onPlacemarkTapped = { tappedPlace = it }
        controller.onRouteTapped = { tappedRoute = it }
        controller.onHighlightedPoiTapped = { tappedPoi = true }
        controller.onEmptyMapSingleTap = { _, _ -> emptyTapCount++ }
        controller.onMapLongPress = { _, _ -> longPressCount++ }
        controller.on3dTapResolved = { _, _, _ -> tap3dCount++ }

        // 2D mode: all 2D paths work identically
        assertTrue(controller.dispatchMapTap(1.0, 2.0, hitPlacemarkId = "pl_1", nowMs = 1000L))
        assertEquals("pl_1", tappedPlace)
        assertTrue(controller.dispatchMapTap(1.0, 2.0, hitRouteId = "rt_1", nowMs = 2000L))
        assertEquals("rt_1", tappedRoute)
        assertTrue(controller.dispatchMapTap(1.0, 2.0, hitHighlightedPoi = true, nowMs = 3000L))
        assertTrue(tappedPoi)
        assertTrue(controller.dispatchMapTap(1.0, 2.0, nowMs = 4000L))
        assertEquals(1, emptyTapCount)
        controller.dispatchMapLongPress(1.0, 2.0, nowMs = 5000L)
        assertEquals(1, longPressCount)
        assertFalse(controller.dispatch3dMapTap(1.0, 2.0, hitPlaceId = "pl_1"))
        assertEquals(0, tap3dCount)

        // 3D mode: 2D tap & long-press suppressed; dedicated 3D tap active
        controller.enter3dMode()
        assertFalse(controller.dispatchMapTap(1.0, 2.0, hitPlacemarkId = "pl_2", nowMs = 9000L))
        controller.dispatchMapLongPress(1.0, 2.0, nowMs = 10000L)
        assertEquals(1, longPressCount) // unchanged!
        assertTrue(controller.dispatch3dMapTap(1.0, 2.0, hitPlaceId = "pl_2"))
        assertEquals(1, tap3dCount)
        controller.release()
    }

    // 3. POI rendered-feature resolution to exact local OsmPoiRecord
    @Test
    fun stage3_03_poiFeatureResolution_hydratesExactLocalRecord() = runBlocking {
        val db = AppDatabase.getInstance(app)
        val storedPoi = samplePoi(osmId = 777001L, name = "Harbor Bakery", category = "shop", subCategory = "bakery")
        db.osmPoiDao().insertPois(listOf(storedPoi))

        val vm = MapViewModel(app)
        val controller = newController()
        controller.set3dCameraAdapterForTesting(FakeCameraAdapter())
        controller.setProjectionOverrideForTesting { lat, lng ->
            PointF((lng * 100).toFloat(), (lat * 100).toFloat())
        }
        vm.enter3dMode(controller)

        // Category-highlight or selected-highlight osmId resolves exact Room record
        vm.on3dTapResolved(
            resolution = Map3dTapResolution.Poi(osmId = 777001L, isFromSelectedHighlight = false),
            tapLat = storedPoi.latitude,
            tapLng = storedPoi.longitude,
            controller = controller
        )
        // Allow coroutine Room lookup to complete
        val deadline = System.currentTimeMillis() + 3000L
        while (vm.uiState.value.map3dSelection !is Map3dSelection.Poi && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        val sel = vm.uiState.value.map3dSelection
        assertTrue("Expected Poi selection hydrated from Room, got $sel", sel is Map3dSelection.Poi)
        assertEquals(777001L, (sel as Map3dSelection.Poi).poi.osmId)
        assertEquals("Harbor Bakery", sel.poi.name)
        assertEquals("bakery", sel.poi.subCategory)
        assertNotNull(vm.uiState.value.map3dSelectionScreenX)
        controller.release()
    }

    // 4. Missing POI metadata and unknown feature properties handled gracefully
    @Test
    fun stage3_04_missingPoiMetadataAndUnknownTags_handledWithoutFabrication() {
        val unnamedPoi = samplePoi(osmId = 42L, name = "", category = "amenity", subCategory = null, tagsJson = "{not-json")
        assertTrue(parseRealPoiTags(unnamedPoi.tagsJson).isEmpty())
        assertTrue(parseRealPoiTags("""{"empty":"","nullVal":null,"valid":"yes"}""").let { it.size == 1 && it[0] == ("valid" to "yes") })

        composeRule.setContent {
            MyApplicationTheme {
                Map3dPoiSelectionCard(
                    poi = unnamedPoi,
                    categoryLabel = null,
                    markerColorHex = "not-a-color",
                    isOffScreen = false,
                    onOpenDetails = {},
                    onCenter = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithText("Unnamed POI").assertIsDisplayed()
        composeRule.onNodeWithText("Local OSM POI").assertIsDisplayed()
        // Touch targets >= 48.dp
        val dismissBounds = composeRule.onNodeWithTag("map_3d_card_dismiss_button").getBoundsInRoot()
        assertTrue("Dismiss touch target width must be >= 48.dp", dismissBounds.width >= 48.dp)
        assertTrue("Dismiss touch target height must be >= 48.dp", dismissBounds.height >= 48.dp)
        val centerBounds = composeRule.onNodeWithTag("map_3d_card_center_button").getBoundsInRoot()
        assertTrue("Center touch target height must be >= 48.dp", centerBounds.height >= 48.dp)
    }

    // 5. Floating-card projection updates during camera move without querying features
    @Test
    fun stage3_05_floatingCardProjectionUpdatesOnCameraMove_zeroFeatureQueries() {
        val vm = MapViewModel(app)
        val controller = newController()
        val descriptors = listOf(
            Map3dLayerDescriptor(id = "road-main", kind = Map3dLayerKind.LINE, sourceLayer = "transportation")
        )
        val queryAdapter = FakeSelectionQueryAdapter(descriptors)
        controller.set3dCameraAdapterForTesting(FakeCameraAdapter())
        controller.set3dSelectionQueryAdapterForTesting(queryAdapter)

        var currentProjected = PointF(200f, 300f)
        controller.setProjectionOverrideForTesting { _, _ -> currentProjected }
        controller.on3dCameraMoved = { vm.update3dSelectionScreenAnchor(controller) }

        vm.enter3dMode(controller)
        val road = sampleRoad(layerId = "road-main", styleGeneration = controller.getStyleGenerationForTesting())
        vm.on3dTapResolved(Map3dTapResolution.Road(road), road.anchorLat, road.anchorLng, controller)
        assertEquals(200f, vm.uiState.value.map3dSelectionScreenX)
        assertEquals(300f, vm.uiState.value.map3dSelectionScreenY)
        assertEquals(0, queryAdapter.queryCount)

        // Simulate multiple camera move frames
        currentProjected = PointF(420f, 510f)
        controller.on3dCameraMoved?.invoke()
        assertEquals(420f, vm.uiState.value.map3dSelectionScreenX)
        assertEquals(510f, vm.uiState.value.map3dSelectionScreenY)
        assertEquals(0, queryAdapter.queryCount) // zero feature queries during move!

        currentProjected = PointF(512f, 260f)
        controller.on3dCameraMoved?.invoke()
        assertEquals(512f, vm.uiState.value.map3dSelectionScreenX)
        assertEquals(260f, vm.uiState.value.map3dSelectionScreenY)
        assertEquals(0, queryAdapter.queryCount)
        controller.release()
    }

    // 6. Card clamping and off-screen handling
    @Test
    fun stage3_06_cardClampingAndOffScreenHandling() {
        // Near top-left corner: flips below marker and clamps X to margin
        val topLeft = Map3dFloatingCardAnchor.computeClampedCardPosition(
            anchorX = 10f,
            anchorY = 30f,
            cardWidthPx = 280f,
            cardHeightPx = 120f,
            viewportWidthPx = 720f,
            viewportHeightPx = 1600f,
            marginPx = 16f,
            topInsetPx = 80f,
            bottomInsetPx = 48f
        )
        assertFalse(topLeft.isOffScreen)
        assertEquals(16f, topLeft.xPx, 0.5f)
        assertTrue("Expected card below top reserve", topLeft.yPx >= 96f)

        // Beyond right/bottom bounds: marked off-screen and safely clamped inside viewport
        val offRightBottom = Map3dFloatingCardAnchor.computeClampedCardPosition(
            anchorX = 1200f,
            anchorY = 2000f,
            cardWidthPx = 280f,
            cardHeightPx = 120f,
            viewportWidthPx = 720f,
            viewportHeightPx = 1600f,
            marginPx = 16f,
            topInsetPx = 80f,
            bottomInsetPx = 48f
        )
        assertTrue(offRightBottom.isOffScreen)
        assertTrue(offRightBottom.xPx <= 720f - 280f - 16f)
        assertTrue(offRightBottom.yPx <= 1600f - 48f - 120f - 16f)

        // Non-finite projection handled cleanly without crash
        val invalid = Map3dFloatingCardAnchor.computeClampedCardPosition(
            anchorX = Float.NaN,
            anchorY = Float.POSITIVE_INFINITY,
            cardWidthPx = 280f,
            cardHeightPx = 120f,
            viewportWidthPx = 720f,
            viewportHeightPx = 1600f
        )
        assertTrue(invalid.isOffScreen)
        assertTrue(invalid.xPx.isFinite())
        assertTrue(invalid.yPx.isFinite())
    }

    // 7. Card dismiss and recenter behavior
    @Test
    fun stage3_07_cardDismissAndRecenterBehavior() {
        val vm = MapViewModel(app)
        val controller = newController()
        val descriptors = listOf(
            Map3dLayerDescriptor(id = "road-main", kind = Map3dLayerKind.LINE, sourceLayer = "transportation")
        )
        val queryAdapter = FakeSelectionQueryAdapter(descriptors)
        controller.set3dCameraAdapterForTesting(FakeCameraAdapter())
        controller.set3dSelectionQueryAdapterForTesting(queryAdapter)
        controller.setProjectionOverrideForTesting { _, _ -> PointF(300f, 500f) }

        vm.enter3dMode(controller)
        val road = sampleRoad(layerId = "road-main", styleGeneration = controller.getStyleGenerationForTesting())
        controller.dispatch3dMapTap(road.anchorLat, road.anchorLng, hitRoad = road)
        vm.on3dTapResolved(Map3dTapResolution.Road(road), road.anchorLat, road.anchorLng, controller)
        assertNotNull(controller.currentSelected3dRoadGeoJson)

        vm.recenterOn3dSelection(controller)
        assertEquals(Pair(road.anchorLat, road.anchorLng), controller.lastCameraFocusTarget)

        vm.dismiss3dSelection(controller)
        assertEquals(Map3dSelection.None, vm.uiState.value.map3dSelection)
        assertNull(vm.uiState.value.map3dSelectionScreenX)
        assertNull(controller.currentSelected3dRoadGeoJson)
        assertNull(queryAdapter.activeHighlightGeoJson)
        controller.release()
    }

    // 8. Dynamic road-layer eligibility using actual style descriptors
    @Test
    fun stage3_08_dynamicRoadLayerEligibility_multipleProvidersNoHardcodedNames() {
        val openMapTilesStyle = listOf(
            Map3dLayerDescriptor("highway_motorway", Map3dLayerKind.LINE, sourceLayer = "transportation"),
            Map3dLayerDescriptor("highway_minor_casing", Map3dLayerKind.LINE, sourceLayer = "transportation"),
            Map3dLayerDescriptor("vian-user-routes-line", Map3dLayerKind.LINE, sourceLayer = null),
            Map3dLayerDescriptor("boundary_country", Map3dLayerKind.LINE, sourceLayer = "boundary"),
            Map3dLayerDescriptor("waterway_river", Map3dLayerKind.LINE, sourceLayer = "waterway"),
            Map3dLayerDescriptor("building_3d", Map3dLayerKind.FILL_EXTRUSION, sourceLayer = "building"),
            Map3dLayerDescriptor("road_label", Map3dLayerKind.SYMBOL, sourceLayer = "transportation_name"),
            Map3dLayerDescriptor("rail_dash", Map3dLayerKind.LINE, sourceLayer = "transportation", hasLinePattern = true)
        )
        assertEquals(
            listOf("highway_motorway", "highway_minor_casing"),
            Map3dRoadEligibility.eligibleRoadLayerIds(openMapTilesStyle)
        )

        val altProviderStyle = listOf(
            Map3dLayerDescriptor("streets_layer_a", Map3dLayerKind.LINE, sourceLayer = "roads", filterJson = """["==","highway","residential"]"""),
            Map3dLayerDescriptor("transit_rail_b", Map3dLayerKind.LINE, sourceLayer = "rail"),
            Map3dLayerDescriptor("park_outline", Map3dLayerKind.LINE, sourceLayer = "landuse"),
            Map3dLayerDescriptor("contour_index", Map3dLayerKind.LINE, sourceLayer = "contour")
        )
        assertEquals(
            listOf("streets_layer_a", "transit_rail_b"),
            Map3dRoadEligibility.eligibleRoadLayerIds(altProviderStyle)
        )
    }

    // 9. Road feature selection with available and missing properties
    @Test
    fun stage3_09_roadPropertyExtraction_omitsMissingFieldsAndNeverFabricates() {
        val full = sampleRoad()
        assertEquals("Pine Street", full.displayTitle)
        assertTrue(full.isTileLocal)
        assertTrue(full.hasHighlightGeometry)
        assertTrue(full.metadataRows.contains("Ref" to "WA-99"))
        assertTrue(full.metadataRows.contains("Class" to "Primary"))
        assertTrue(full.metadataRows.contains("Surface" to "Asphalt"))
        assertTrue(full.metadataRows.contains("Structure" to "Bridge"))

        val sparse = Map3dSelectedRoad.extractFromProperties(
            layerId = "road-x",
            sourceLayer = "transportation",
            properties = mapOf("name" to "   ", "class" to null, "surface" to "undefined"),
            anchorLat = 47.0,
            anchorLng = -122.0,
            geometryGeoJson = null,
            styleGeneration = 0L
        )
        assertEquals("Road Segment", sparse.displayTitle)
        assertTrue(sparse.metadataRows.isEmpty())
        assertFalse(sparse.hasHighlightGeometry)

        composeRule.setContent {
            MyApplicationTheme {
                Map3dRoadSelectionCard(
                    road = sparse,
                    isOffScreen = false,
                    onCenter = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.onNodeWithText("Road Segment").assertIsDisplayed()
        composeRule.onNodeWithText("Map style feature · Tile-local · Not routable").assertIsDisplayed()
        composeRule.onNodeWithText("No extra road properties available in this style.").assertIsDisplayed()
        composeRule.onNodeWithText("Geometry unavailable for highlight in this style.").assertIsDisplayed()
    }

    // 10. Empty road query results and temporary road highlight cleanup
    @Test
    fun stage3_10_emptyRoadQueryAndHighlightCleanup() {
        val controller = newController()
        val descriptors = listOf(
            Map3dLayerDescriptor("roads_main", Map3dLayerKind.LINE, sourceLayer = "transportation")
        )
        val adapter = FakeSelectionQueryAdapter(descriptors)
        controller.set3dCameraAdapterForTesting(FakeCameraAdapter())
        controller.set3dSelectionQueryAdapterForTesting(adapter)
        var lastResolution: Map3dTapResolution? = null
        controller.on3dTapResolved = { res, _, _ -> lastResolution = res }

        controller.enter3dMode()
        val road = sampleRoad(layerId = "roads_main", styleGeneration = controller.getStyleGenerationForTesting())
        adapter.nextHits = Map3dTapQueryHits(hitRoad = road)
        assertTrue(controller.dispatch3dTapFromQueryAdapter(100f, 100f, road.anchorLat, road.anchorLng))
        assertEquals(listOf("roads_main"), adapter.lastEligibleLayers)
        assertNotNull(adapter.activeHighlightGeoJson)

        // Empty query clears road highlight
        adapter.nextHits = Map3dTapQueryHits()
        assertTrue(controller.dispatch3dTapFromQueryAdapter(200f, 200f, 47.61, -122.34))
        assertEquals(Map3dTapResolution.Empty, lastResolution)
        assertNull(adapter.activeHighlightGeoJson)

        // Exit 3D clears road highlight
        adapter.nextHits = Map3dTapQueryHits(hitRoad = road)
        controller.dispatch3dTapFromQueryAdapter(100f, 100f, road.anchorLat, road.anchorLng)
        assertNotNull(controller.currentSelected3dRoadGeoJson)
        controller.exit3dMode()
        assertNull(controller.currentSelected3dRoadGeoJson)
        assertNull(adapter.activeHighlightGeoJson)
        controller.release()
    }

    // 11. Sky-blue placemark, selected halo, saved route, and waypoint styling
    @Test
    fun stage3_11_skyBlueSavedFeatureColors_verifiedInConstantsAndSource() {
        assertEquals("#0284C7", Map3dSavedFeatureColors.PLACEMARK_COLOR)
        assertEquals("#380284C7", Map3dSavedFeatureColors.PLACEMARK_HALO_FILL_COLOR)
        assertEquals("#0284C7", Map3dSavedFeatureColors.PLACEMARK_HALO_STROKE_COLOR)
        assertEquals("#0284C7", Map3dSavedFeatureColors.ROUTE_LINE_COLOR)
        assertEquals("#FFFFFF", Map3dSavedFeatureColors.ROUTE_CASING_COLOR)
        assertEquals("#0369A1", Map3dSavedFeatureColors.WAYPOINT_COLOR)

        val controllerSource = File("src/main/java/com/example/map/engine/MapEngineController.kt").readText()
        assertTrue(controllerSource.contains("Map3dSavedFeatureColors.PLACEMARK_COLOR"))
        assertTrue(controllerSource.contains("Map3dSavedFeatureColors.PLACEMARK_HALO_FILL_COLOR"))
        assertTrue(controllerSource.contains("Map3dSavedFeatureColors.ROUTE_LINE_COLOR"))
        assertTrue(controllerSource.contains("Map3dSavedFeatureColors.WAYPOINT_COLOR"))
        assertFalse("Old amber placemark color must be replaced", controllerSource.contains("circleColor(\"#D97706\")"))
        assertFalse("Old emerald route line color must be replaced", controllerSource.contains("lineColor(\"#059669\")"))
        assertFalse("Old emerald waypoint color must be replaced", controllerSource.contains("circleColor(\"#047857\")"))

        val overlaysSource = File("src/main/java/com/example/ui/components/PlacesMapOverlays.kt").readText()
        assertTrue(overlaysSource.contains("selected_placemark_banner"))
        assertTrue(overlaysSource.contains("SkyBlueLight"))
        assertTrue(overlaysSource.contains("SkyBlueBorder"))
    }

    // 12. Draft route remains rose (#E11D48)
    @Test
    fun stage3_12_draftRouteRemainsRose() {
        assertEquals("#E11D48", Map3dSavedFeatureColors.DRAFT_ROUTE_COLOR)
        val controllerSource = File("src/main/java/com/example/map/engine/MapEngineController.kt").readText()
        assertTrue(controllerSource.contains("PropertyFactory.lineColor(\"#E11D48\")"))
        assertTrue(controllerSource.contains("PropertyFactory.circleColor(\"#E11D48\")"))
    }

    // 13. POI category colors remain unchanged
    @Test
    fun stage3_13_poiCategoryColorsUnchanged() {
        val colors = PoiHighlightCategory.entries.map { it.markerColorHex }
        assertTrue("Distinct POI category colors must remain intact", colors.toSet().size >= 3)
        assertTrue(colors.none { it.equals("#0284C7", ignoreCase = true) && PoiHighlightCategory.entries.all { c -> c.markerColorHex == it } })
        val controllerSource = File("src/main/java/com/example/map/engine/MapEngineController.kt").readText()
        assertTrue(controllerSource.contains("Expression.get(\"markerColor\")"))
        val catItem = CategoryHighlightedPoi(
            poi = samplePoi(),
            primaryCategory = PoiHighlightCategory.entries.first(),
            matchedCategoryIds = listOf(PoiHighlightCategory.entries.first().id)
        )
        assertEquals(PoiHighlightCategory.entries.first().markerColorHex, catItem.markerColorHex)
        assertEquals("#64748B", PoiCategoryHighlightDefaults.ALL_POIS_MARKER_COLOR_HEX)
    }

    // 14. Style reload clears transient road selection while preserving stable POI selection
    @Test
    fun stage3_14_styleReloadClearsRoadAndPreservesStablePoiSelection() {
        val vm = MapViewModel(app)
        val controller = newController()
        val styleA = FakeStyleAdapter(listOf(Map3dLayerDescriptor("road_a", Map3dLayerKind.LINE, sourceLayer = "transportation")))
        val styleB = FakeStyleAdapter(listOf(Map3dLayerDescriptor("road_b", Map3dLayerKind.LINE, sourceLayer = "transportation")))
        controller.set3dCameraAdapterForTesting(FakeCameraAdapter())
        controller.set3dStyleAdapterForTesting(styleA)
        controller.setProjectionOverrideForTesting { _, _ -> PointF(250f, 350f) }
        controller.on3dStyleReloaded = { vm.handle3dStyleReloaded(controller) }

        vm.enter3dMode(controller)
        val road = sampleRoad(layerId = "road_a", styleGeneration = controller.getStyleGenerationForTesting())
        controller.setSelected3dRoadHighlight(road)
        vm.on3dTapResolved(Map3dTapResolution.Road(road), road.anchorLat, road.anchorLng, controller)
        assertTrue(vm.uiState.value.map3dSelection is Map3dSelection.Road)
        assertNotNull(controller.currentSelected3dRoadGeoJson)

        // Style reload invalidates tile-local road selection & highlight
        controller.notifyStyleReloadedForTesting(adapter = styleB)
        assertEquals(Map3dSelection.None, vm.uiState.value.map3dSelection)
        assertNull(controller.currentSelected3dRoadGeoJson)

        // Stale style-generation road must be rejected
        controller.setSelected3dRoadHighlight(road)
        assertNull(controller.currentSelected3dRoadGeoJson)

        // Stable Room-backed POI selection survives style reload
        val poi = samplePoi(osmId = 8888L, name = "Observatory")
        vm.selectSearchResult(poi, controller)
        vm.on3dTapResolved(Map3dTapResolution.Poi(osmId = 8888L, isFromSelectedHighlight = true), poi.latitude, poi.longitude, controller)
        assertTrue(vm.uiState.value.map3dSelection is Map3dSelection.Poi)
        controller.notifyStyleReloadedForTesting(adapter = styleA)
        assertTrue(vm.uiState.value.map3dSelection is Map3dSelection.Poi)
        assertEquals(8888L, (vm.uiState.value.map3dSelection as Map3dSelection.Poi).poi.osmId)
        controller.release()
    }

    // 15. Exact 2D camera, constraints, gestures, and style restoration after 3D exit
    @Test
    fun stage3_15_exact2dRestorationAfter3dExit_and2dCameraNeverOverwritten() {
        val original2d = GeographicCameraSnapshot(
            latitude = 47.6062,
            longitude = -122.3321,
            zoom = 11.25,
            bearing = 34.0,
            tilt = 0.0
        )
        val camAdapter = FakeCameraAdapter(
            camera = original2d,
            currentMinZoom = 3.5,
            currentMaxPitch = 55.0,
            tiltEnabled = false,
            rotateEnabled = true
        )
        val styleAdapter = FakeStyleAdapter(
            layers = listOf(Map3dLayerDescriptor("highway_primary", Map3dLayerKind.LINE, sourceLayer = "transportation")),
            roadColors = mutableMapOf("highway_primary" to "#F59E0B")
        )
        val vm = MapViewModel(app)
        val controller = newController()
        controller.set3dCameraAdapterForTesting(camAdapter)
        controller.set3dStyleAdapterForTesting(styleAdapter)

        vm.enter3dMode(controller)
        assertTrue(controller.is3dModeActive)
        assertTrue(camAdapter.tiltEnabled)
        assertEquals(Map3dCameraDefaults.MIN_3D_ZOOM, camAdapter.currentMinZoom, 0.001)
        assertTrue("Road should be greyed in 3D", styleAdapter.roadColorOf("highway_primary") != "#F59E0B")

        // Attempting to overwrite 2D camera while in 3D is ignored
        val before2d = vm.uiState.value.camera
        vm.onCameraMoved(0.0, 0.0, 5.0, 180.0)
        assertEquals(before2d, vm.uiState.value.camera)

        // Exit 3D restores exact camera, constraints, gestures, and original 2D road color
        vm.exit3dMode(controller)
        assertFalse(controller.is3dModeActive)
        assertEquals(original2d.latitude, camAdapter.camera.latitude, 0.0001)
        assertEquals(original2d.longitude, camAdapter.camera.longitude, 0.0001)
        assertEquals(original2d.zoom, camAdapter.camera.zoom, 0.0001)
        assertEquals(original2d.bearing, camAdapter.camera.bearing, 0.0001)
        assertEquals(0.0, camAdapter.camera.tilt, 0.0001)
        assertEquals(3.5, camAdapter.currentMinZoom, 0.0001)
        assertEquals(55.0, camAdapter.currentMaxPitch, 0.0001)
        assertFalse(camAdapter.tiltEnabled)
        assertTrue(camAdapter.rotateEnabled)
        assertEquals("#F59E0B", styleAdapter.roadColorOf("highway_primary"))
        controller.release()
    }
}
