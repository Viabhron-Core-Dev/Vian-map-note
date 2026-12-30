package com.example

import android.app.Application
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.example.data.preferences.AppPreferencesRepository
import com.example.data.preferences.AppUserPreferences
import com.example.data.preferences.MapCameraState
import com.example.diagnostics.DiagnosticRepository
import com.example.map.engine.GeographicCameraSnapshot
import com.example.map.engine.Map3dCameraAdapter
import com.example.map.engine.Map3dCameraDefaults
import com.example.map.engine.Map3dCameraMath
import com.example.map.engine.MapEngineController
import com.example.ui.components.Map3dOverlayControls
import com.example.ui.components.MapsPopupContent
import com.example.ui.screens.ActiveModal
import com.example.ui.screens.MapUiState
import com.example.ui.screens.MapViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

/**
 * Verifies Stage 1 — Vian Maps: 3D Mode Foundation using the retained MapLibre renderer pattern.
 * Note: JVM/Robolectric tests validate camera math, state preservation, gestures, constraints,
 * popup/overlay UI, touch targets, deactivation flush, and privacy-safe diagnostics.
 * Physical OpenGL ES rendering smoothness and touch feel still require Xiaomi Redmi A5 QA.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Map3dModeFoundationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var app: Application

    private class FakeMap3dCameraAdapter(
        var camera: GeographicCameraSnapshot = GeographicCameraSnapshot(
            latitude = 37.7749,
            longitude = -122.4194,
            zoom = 10.5,
            bearing = 27.5,
            tilt = 0.0
        ),
        var currentMinZoom: Double = 0.0,
        var currentMaxPitch: Double = 60.0,
        var tiltEnabled: Boolean = false,
        var rotateEnabled: Boolean = true
    ) : Map3dCameraAdapter {
        val moveCalls = mutableListOf<GeographicCameraSnapshot>()
        val animateCalls = mutableListOf<GeographicCameraSnapshot>()
        val minZoomHistory = mutableListOf<Double>()
        val maxPitchHistory = mutableListOf<Double>()

        override fun getCameraSnapshot(): GeographicCameraSnapshot = camera
        override fun getMinZoomLevel(): Double = currentMinZoom
        override fun getMaxPitch(): Double = currentMaxPitch
        override fun setMinZoomPreference(minZoom: Double) {
            currentMinZoom = minZoom
            minZoomHistory.add(minZoom)
        }
        override fun setMaxPitchPreference(maxPitch: Double) {
            currentMaxPitch = maxPitch
            maxPitchHistory.add(maxPitch)
        }
        override fun setTiltGesturesEnabled(enabled: Boolean) {
            tiltEnabled = enabled
        }
        override fun setRotateGesturesEnabled(enabled: Boolean) {
            rotateEnabled = enabled
        }
        override fun moveCamera(snapshot: GeographicCameraSnapshot) {
            camera = snapshot
            moveCalls.add(snapshot)
        }
        override fun animateCamera(snapshot: GeographicCameraSnapshot, durationMs: Int) {
            camera = snapshot
            animateCalls.add(snapshot)
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        DiagnosticRepository.clear()
    }

    @After
    fun tearDown() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun m3d_01_cameraMathPreservesCenterZoomsInOnlyWhenBelowMinAndNorthResetKeepsPitch() {
        val farOut2d = GeographicCameraSnapshot(
            latitude = 38.4237,
            longitude = 27.1428,
            zoom = 9.25,
            bearing = 42.0,
            tilt = 0.0
        )
        val enteredFromFarOut = Map3dCameraMath.computeInitial3dCamera(farOut2d)
        assertEquals(38.4237, enteredFromFarOut.latitude, 1e-6)
        assertEquals(27.1428, enteredFromFarOut.longitude, 1e-6)
        assertEquals(Map3dCameraDefaults.MIN_3D_ZOOM, enteredFromFarOut.zoom, 1e-6)
        assertEquals(42.0, enteredFromFarOut.bearing, 1e-6)
        assertEquals(Map3dCameraDefaults.INITIAL_3D_PITCH_DEGREES, enteredFromFarOut.tilt, 1e-6)

        val close2d = GeographicCameraSnapshot(
            latitude = 38.4237,
            longitude = 27.1428,
            zoom = 16.4,
            bearing = -15.0,
            tilt = 0.0
        )
        val enteredFromClose = Map3dCameraMath.computeInitial3dCamera(close2d)
        assertEquals(16.4, enteredFromClose.zoom, 1e-6)
        assertEquals(345.0, enteredFromClose.bearing, 1e-6)
        assertEquals(Map3dCameraDefaults.INITIAL_3D_PITCH_DEGREES, enteredFromClose.tilt, 1e-6)

        val tiltedRotated3d = GeographicCameraSnapshot(
            latitude = 38.4250,
            longitude = 27.1490,
            zoom = 15.2,
            bearing = 132.0,
            tilt = 54.0
        )
        val northReset = Map3dCameraMath.compute3dNorthReset(tiltedRotated3d)
        assertEquals(38.4250, northReset.latitude, 1e-6)
        assertEquals(27.1490, northReset.longitude, 1e-6)
        assertEquals(15.2, northReset.zoom, 1e-6)
        assertEquals(0.0, northReset.bearing, 1e-6)
        assertEquals(54.0, northReset.tilt, 1e-6)
    }

    @Test
    fun m3d_02_controllerEnterOrbitResetNorthResetCameraAndExitRestoreExact2dState() {
        val adapter = FakeMap3dCameraAdapter(
            camera = GeographicCameraSnapshot(
                latitude = 40.7128,
                longitude = -74.0060,
                zoom = 11.2,
                bearing = 18.5,
                tilt = 0.0
            ),
            currentMinZoom = 1.5,
            currentMaxPitch = 60.0,
            tiltEnabled = false,
            rotateEnabled = false
        )
        val saved2dMoves = mutableListOf<Double>()
        val controller = MapEngineController(
            context = app,
            initialLat = 40.7128,
            initialLng = -74.0060,
            initialZoom = 11.2,
            initialBearing = 18.5,
            onCameraMoved = { _, _, zoom, _ -> saved2dMoves.add(zoom) }
        )
        controller.isNorthLocked = true
        controller.set3dCameraAdapterForTesting(adapter)

        val session = controller.enter3dMode()
        assertTrue(controller.is3dModeActive)
        assertTrue(session.isActive)
        assertTrue(adapter.tiltEnabled)
        assertTrue(adapter.rotateEnabled)
        assertEquals(Map3dCameraDefaults.MIN_3D_ZOOM, adapter.currentMinZoom, 1e-6)
        assertEquals(Map3dCameraDefaults.MAX_3D_PITCH_DEGREES, adapter.currentMaxPitch, 1e-6)
        assertEquals(40.7128, adapter.camera.latitude, 1e-6)
        assertEquals(-74.0060, adapter.camera.longitude, 1e-6)
        assertEquals(Map3dCameraDefaults.MIN_3D_ZOOM, adapter.camera.zoom, 1e-6)
        assertEquals(18.5, adapter.camera.bearing, 1e-6)
        assertEquals(Map3dCameraDefaults.INITIAL_3D_PITCH_DEGREES, adapter.camera.tilt, 1e-6)
        assertEquals(0, saved2dMoves.size)

        // Idempotent second enter does not overwrite saved 2D snapshot
        adapter.camera = GeographicCameraSnapshot(41.0, -73.0, 15.8, 95.0, 56.0)
        controller.enter3dMode()
        assertEquals(40.7128, controller.map3dSession.saved2dCamera?.latitude ?: 0.0, 1e-6)
        assertEquals(11.2, controller.map3dSession.saved2dCamera?.zoom ?: 0.0, 1e-6)

        // Compass / resetNorth in 3D preserves active pitch (56°) instead of flattening to 0°
        val afterNorthReset = controller.reset3dNorth()
        assertNotNull(afterNorthReset)
        assertEquals(0.0, afterNorthReset!!.bearing, 1e-6)
        assertEquals(56.0, afterNorthReset.tilt, 1e-6)
        assertEquals(15.8, afterNorthReset.zoom, 1e-6)

        // Legacy resetNorth() also delegates safely while in 3D
        adapter.camera = adapter.camera.copy(bearing = 215.0, tilt = 52.0)
        controller.resetNorth()
        assertEquals(0.0, adapter.camera.bearing, 1e-6)
        assertEquals(52.0, adapter.camera.tilt, 1e-6)

        // Tap / long-press handlers stay suppressed in 3D
        var tapFired = false
        var longPressFired = false
        controller.onEmptyMapSingleTap = { _, _ -> tapFired = true }
        controller.onMapLongPress = { _, _ -> longPressFired = true }
        assertFalse(controller.dispatchMapTap(40.7, -74.0))
        controller.dispatchMapLongPress(40.7, -74.0)
        assertFalse(tapFired)
        assertFalse(longPressFired)

        // applyRestoredCamera does not flatten or overwrite live 3D camera
        val beforeRestoreCall = adapter.camera
        controller.applyRestoredCamera(10.0, 10.0, 5.0, 0.0)
        assertEquals(beforeRestoreCall, adapter.camera)

        // Reset camera restores exact entry 3D snapshot
        val resetCamera = controller.reset3dCamera()
        assertEquals(controller.map3dSession.initial3dCamera, resetCamera)
        assertEquals(40.7128, adapter.camera.latitude, 1e-6)
        assertEquals(-74.0060, adapter.camera.longitude, 1e-6)
        assertEquals(Map3dCameraDefaults.MIN_3D_ZOOM, adapter.camera.zoom, 1e-6)
        assertEquals(18.5, adapter.camera.bearing, 1e-6)
        assertEquals(Map3dCameraDefaults.INITIAL_3D_PITCH_DEGREES, adapter.camera.tilt, 1e-6)

        // Exit restores exact 2D camera, gestures, North Lock rotation state, and constraints
        val restored = controller.exit3dMode()
        assertFalse(controller.is3dModeActive)
        assertFalse(controller.isReleased)
        assertNull(controller.map3dSession.saved2dCamera)
        assertNull(controller.map3dSession.initial3dCamera)
        assertEquals(40.7128, restored!!.latitude, 1e-6)
        assertEquals(-74.0060, restored.longitude, 1e-6)
        assertEquals(11.2, restored.zoom, 1e-6)
        assertEquals(18.5, restored.bearing, 1e-6)
        assertEquals(0.0, restored.tilt, 1e-6)
        assertFalse(adapter.tiltEnabled)
        assertFalse(adapter.rotateEnabled)
        assertEquals(1.5, adapter.currentMinZoom, 1e-6)
        assertEquals(60.0, adapter.currentMaxPitch, 1e-6)

        // Verify privacy-safe diagnostics contain no coordinates
        val logs = DiagnosticRepository.eventsFlow.value
        assertTrue(logs.any { it.stage == "MAP_3D_ENTER" })
        assertTrue(logs.any { it.stage == "MAP_3D_RESET_NORTH" })
        assertTrue(logs.any { it.stage == "MAP_3D_RESET_CAMERA" })
        assertTrue(logs.any { it.stage == "MAP_3D_EXIT" })
        logs.filter { it.stage?.startsWith("MAP_3D_") == true }.forEach { entry ->
            assertFalse("Coordinate leaked in log: ${entry.description}", entry.description.contains("40.7128"))
            assertFalse("Coordinate leaked in log: ${entry.description}", entry.description.contains("-74.0060"))
        }

        controller.release()
    }

    @Test
    fun m3d_03_repeatedEnterExitCyclesKeepControllerAliveWithoutStateDrift() {
        val adapter = FakeMap3dCameraAdapter(
            camera = GeographicCameraSnapshot(51.5074, -0.1278, 14.2, 65.0, 0.0),
            currentMinZoom = 2.0,
            currentMaxPitch = 60.0,
            tiltEnabled = false,
            rotateEnabled = true
        )
        val controller = MapEngineController(
            context = app,
            initialLat = 51.5074,
            initialLng = -0.1278,
            initialZoom = 14.2,
            initialBearing = 65.0,
            onCameraMoved = { _, _, _, _ -> }
        )
        controller.set3dCameraAdapterForTesting(adapter)

        repeat(5) { cycle ->
            controller.enter3dMode()
            assertTrue(controller.is3dModeActive)
            assertEquals(14.2, adapter.camera.zoom, 1e-6)
            assertEquals(45.0, adapter.camera.tilt, 1e-6)
            adapter.camera = GeographicCameraSnapshot(51.6 + cycle * 0.01, -0.2, 16.5, 180.0, 58.0)
            controller.exit3dMode()
            assertFalse(controller.is3dModeActive)
            assertFalse(controller.isReleased)
            assertEquals(51.5074, adapter.camera.latitude, 1e-6)
            assertEquals(-0.1278, adapter.camera.longitude, 1e-6)
            assertEquals(14.2, adapter.camera.zoom, 1e-6)
            assertEquals(65.0, adapter.camera.bearing, 1e-6)
            assertEquals(0.0, adapter.camera.tilt, 1e-6)
            assertEquals(2.0, adapter.currentMinZoom, 1e-6)
            assertFalse(adapter.tiltEnabled)
            assertTrue(adapter.rotateEnabled)
        }
        controller.release()
    }

    @Test
    fun m3d_04_viewModelGuards2dCameraPersistenceFlushes2dOnDeactivationAndDoesNotPersist3dMode() {
        val prefs = AppPreferencesRepository(app)
        runBlocking {
            prefs.saveCameraState(35.6762, 139.6503, 12.0, 12.0)
        }

        val vm = MapViewModel(app)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val adapter = FakeMap3dCameraAdapter(
            camera = GeographicCameraSnapshot(35.6762, 139.6503, 12.0, 12.0, 0.0),
            currentMinZoom = 0.0,
            currentMaxPitch = 60.0
        )
        val controller = vm.createMapEngineController(35.6762, 139.6503, 12.0, 12.0) { lat, lng, zoom, bearing ->
            vm.onCameraMoved(lat, lng, zoom, bearing)
        }
        controller.set3dCameraAdapterForTesting(adapter)

        // Move in 2D first so there is a genuine dirty 2D snapshot
        vm.onCameraMoved(35.6800, 139.7000, 12.5, 22.0)
        adapter.camera = GeographicCameraSnapshot(35.6800, 139.7000, 12.5, 22.0, 0.0)
        vm.openModal(ActiveModal.MapsPopup)

        // Enter 3D mode
        vm.enter3dMode(controller)
        assertTrue(vm.uiState.value.is3dModeActive)
        assertNull(vm.uiState.value.activeModal)

        // Simulate 3D camera moves and stray tap/long-press
        vm.onCameraMoved(48.8566, 2.3522, 17.5, 199.0)
        vm.on3dCameraChanged(bearing = 140.0, tilt = 55.0)
        vm.onEmptyMapSingleTap(48.8566, 2.3522, controller)
        vm.onMapLongPressed(48.8566, 2.3522, controller)

        // Saved 2D camera state must remain untouched; no hidden popups opened
        assertEquals(35.6800, vm.uiState.value.camera.latitude, 1e-6)
        assertEquals(139.7000, vm.uiState.value.camera.longitude, 1e-6)
        assertEquals(12.5, vm.uiState.value.camera.zoom, 1e-6)
        assertEquals(22.0, vm.uiState.value.camera.bearing, 1e-6)
        assertNull(vm.uiState.value.areaDetailsState)
        assertNull(vm.uiState.value.mapContextMenuState)
        assertEquals(140.0, vm.uiState.value.current3dBearing, 1e-6)
        assertEquals(55.0, vm.uiState.value.current3dPitch, 1e-6)

        // Deactivation flush while in 3D must persist saved 2D coordinates, NOT temp 3D coordinates
        val flushDeferred = CompletableDeferred<Result<Unit>>()
        val flushScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            flushScope.launch {
                flushDeferred.complete(vm.prepareAndFlushForDeactivation())
            }
            val deadline = System.currentTimeMillis() + 5_000L
            while (!flushDeferred.isCompleted && System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(10L)
            }
            assertTrue("Timed out waiting for deactivation flush", flushDeferred.isCompleted)
            val flushResult = runBlocking { flushDeferred.await() }
            assertTrue(flushResult.isSuccess)
        } finally {
            flushScope.cancel()
        }
        val savedPrefs: AppUserPreferences = runBlocking { prefs.userPreferencesFlow.first() }
        assertEquals(35.6800, savedPrefs.cameraState.latitude, 1e-6)
        assertEquals(139.7000, savedPrefs.cameraState.longitude, 1e-6)
        assertEquals(12.5, savedPrefs.cameraState.zoom, 1e-6)
        assertEquals(22.0, savedPrefs.cameraState.bearing, 1e-6)

        // Simulate app restart with a fresh ViewModel -> must open in 2D mode
        val restartedVm = MapViewModel(app)
        assertFalse(restartedVm.uiState.value.is3dModeActive)

        // Exiting 3D restores state cleanly
        vm.exit3dMode(controller)
        assertFalse(vm.uiState.value.is3dModeActive)
        assertFalse(controller.is3dModeActive)
        controller.release()
    }

    @Test
    fun m3d_05_mapsPopupShows3dMapModeBetweenQuickChoicesAndCatalogue() {
        var entered3dCount = 0
        var openedCatalogueCount = 0
        composeRule.setContent {
            MyApplicationTheme {
                MapsPopupContent(
                    uiState = MapUiState(camera = MapCameraState()),
                    onSelectComposition = {},
                    onEnter3dMapMode = { entered3dCount++ },
                    onOpenMapCatalogue = { openedCatalogueCount++ },
                    onClose = {}
                )
            }
        }

        val headerBounds = composeRule.onNodeWithText("Map Setups").assertIsDisplayed().getBoundsInRoot()
        val quickChoicesBounds = composeRule.onNodeWithText("Quick Choices").assertIsDisplayed().getBoundsInRoot()
        val mode3dNode = composeRule.onNodeWithTag("maps_popup_3d_mode_button").assertIsDisplayed()
        val mode3dBounds = mode3dNode.getBoundsInRoot()
        val catalogueBounds = composeRule.onNodeWithText("Map Catalogue & Setups").assertIsDisplayed().getBoundsInRoot()

        assertTrue(headerBounds.top < quickChoicesBounds.top)
        assertTrue(quickChoicesBounds.top < mode3dBounds.top)
        assertTrue(mode3dBounds.top < catalogueBounds.top)
        assertTrue("3D Map Mode touch target must be >= 48dp", mode3dBounds.height >= 48.dp)

        mode3dNode.performClick()
        assertEquals(1, entered3dCount)
        assertEquals(0, openedCatalogueCount)
    }

    @Test
    fun m3d_06_fullScreen3dOverlayExposesExactlyApprovedFourControlsWith48dpTargets() {
        var closedCount = 0
        var compassCount = 0
        var resetCameraCount = 0
        composeRule.setContent {
            MyApplicationTheme {
                Map3dOverlayControls(
                    bearing = 45.0,
                    onClose = { closedCount++ },
                    onResetNorth = { compassCount++ },
                    onResetCamera = { resetCameraCount++ }
                )
            }
        }

        val closeNode = composeRule.onNodeWithTag("map_3d_close_button").assertIsDisplayed().assertIsEnabled()
        val compassNode = composeRule.onNodeWithTag("map_3d_compass_button").assertIsDisplayed().assertIsEnabled()
        val resetNode = composeRule.onNodeWithTag("map_3d_reset_camera_button").assertIsDisplayed().assertIsEnabled()
        val navNode = composeRule.onNodeWithTag("map_3d_navigation_placeholder_button").assertIsDisplayed().assertIsNotEnabled()

        assertTrue(closeNode.getBoundsInRoot().height >= 48.dp)
        assertTrue(closeNode.getBoundsInRoot().width >= 48.dp)
        assertTrue(compassNode.getBoundsInRoot().height >= 48.dp)
        assertTrue(compassNode.getBoundsInRoot().width >= 48.dp)
        assertTrue(resetNode.getBoundsInRoot().height >= 48.dp)
        assertTrue(resetNode.getBoundsInRoot().width >= 48.dp)
        assertTrue(navNode.getBoundsInRoot().height >= 48.dp)
        assertTrue(navNode.getBoundsInRoot().width >= 48.dp)

        closeNode.performClick()
        compassNode.performClick()
        resetNode.performClick()
        assertEquals(1, closedCount)
        assertEquals(1, compassCount)
        assertEquals(1, resetCameraCount)
    }
}
