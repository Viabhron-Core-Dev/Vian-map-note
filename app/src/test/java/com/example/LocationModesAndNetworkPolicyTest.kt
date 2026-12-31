package com.example

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.example.data.area.HttpAreaRemoteLookupGateway
import com.example.data.preferences.AppPreferencesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.map.engine.MapEngineController
import com.example.map.location.LocationAcquisitionMode
import com.example.map.location.LocationEnvironmentChecker
import com.example.map.location.LocationFix
import com.example.map.location.LocationFixListener
import com.example.map.location.LocationPermissionState
import com.example.map.location.LocationProviderFactory
import com.example.map.location.LocationStatusState
import com.example.map.location.MapLocationController
import com.example.map.location.VianLocationProvider
import com.example.network.AppNetworkBlockedException
import com.example.network.AppNetworkPolicy
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.maps.Style
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocationModesAndNetworkPolicyTest {

    private lateinit var app: Application
    private val events = mutableListOf<String>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        events.clear()
        AppNetworkPolicy.resetForTestingOnly()
        DiagnosticRepository.clear()
    }

    @After
    fun tearDown() {
        AppNetworkPolicy.resetForTestingOnly()
    }

    private class FakeEnv(
        var permission: LocationPermissionState = LocationPermissionState.PRECISE,
        var servicesEnabled: Boolean = true,
        var gnssAvailable: Boolean = true,
        var playServicesAvailable: Boolean = true,
        var systemAssistedAvailable: Boolean = true,
        var appInternetEnabled: Boolean = true
    ) : LocationEnvironmentChecker {
        override fun getPermissionState(): LocationPermissionState = permission
        override fun isDeviceLocationServicesEnabled(): Boolean = servicesEnabled
        override fun isGnssProviderAvailable(): Boolean = gnssAvailable
        override fun isPlayServicesAvailable(): Boolean = playServicesAvailable
        override fun isSystemAssistedProviderAvailable(): Boolean = systemAssistedAvailable
        override fun isAppInternetEnabled(): Boolean = appInternetEnabled
    }

    private class FakeProvider(
        override val providerLabel: String,
        override val isFallbackProvider: Boolean,
        private val eventsLog: MutableList<String>,
        private val tag: String
    ) : VianLocationProvider {
        var startCount = 0
        var stopCount = 0
        var lastListener: LocationFixListener? = null
        var isRunning = false

        override fun start(permissionState: LocationPermissionState, listener: LocationFixListener) {
            startCount++
            isRunning = true
            lastListener = listener
            eventsLog.add("START:$tag")
        }

        override fun stop() {
            stopCount++
            isRunning = false
            lastListener = null
            eventsLog.add("STOP:$tag")
        }
    }

    private class FakeFactory(
        private val env: FakeEnv,
        private val eventsLog: MutableList<String>
    ) : LocationProviderFactory {
        val gnss = FakeProvider("Device GNSS (GPS only)", false, eventsLog, "GNSS")
        val fused = FakeProvider("Google Play Services Fused", false, eventsLog, "FUSED")
        val fallback = FakeProvider("Android System Assisted (Fallback)", true, eventsLog, "FALLBACK")
        val none = FakeProvider("Off", false, eventsLog, "NONE")

        override fun createProvider(mode: LocationAcquisitionMode): VianLocationProvider {
            return when (mode) {
                LocationAcquisitionMode.NO_GPS -> none
                LocationAcquisitionMode.PRIVATE_OFFLINE_GPS -> gnss
                LocationAcquisitionMode.ONLINE_ASSISTED -> if (env.playServicesAvailable) fused else fallback
            }
        }
    }

    private fun sampleFix(
        provider: String = "Device GNSS (GPS only)",
        lat: Double = 38.42371,
        lng: Double = 27.14284,
        accuracy: Float = 9.4f,
        timeMs: Long = 10_000L,
        isApprox: Boolean = false,
        isFallback: Boolean = false
    ) = LocationFix(
        latitude = lat,
        longitude = lng,
        horizontalAccuracyMeters = accuracy,
        bearing = 42f,
        timestampMs = timeMs,
        elapsedRealtimeNanos = 1_000_000L,
        providerLabel = provider,
        isApproximate = isApprox,
        isFallbackProvider = isFallback
    )

    // 1. Fresh install defaults to NO_GPS: no provider start, no puck, no fix.
    @Test
    fun t01_freshInstallDefaultsToNoGps() = runTest {
        val env = FakeEnv()
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), autoRegisterNetworkPolicyListener = false)

        val state = controller.state.value
        assertEquals(LocationAcquisitionMode.NO_GPS, state.selectedMode)
        assertFalse(state.isSessionActive)
        assertEquals(LocationStatusState.OFF, state.statusState)
        assertNull(state.currentFix)
        assertFalse(state.isPuckVisible)
        assertEquals(0, factory.gnss.startCount)
        assertEquals(0, factory.fused.startCount)
        assertEquals(0, factory.fallback.startCount)
        controller.release()
    }

    // 2. Switching to NO_GPS stops active provider, clears fix, and hides puck.
    @Test
    fun t02_noGpsStopsActiveProviderAndClearsFix() = runTest {
        val env = FakeEnv()
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), clockMs = { 12_000L }, autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        factory.gnss.lastListener?.onLocationFix(sampleFix())
        assertTrue(controller.state.value.isPuckVisible)

        controller.selectAndActivateMode(LocationAcquisitionMode.NO_GPS)
        assertFalse(factory.gnss.isRunning)
        assertEquals(LocationAcquisitionMode.NO_GPS, controller.state.value.selectedMode)
        assertFalse(controller.state.value.isSessionActive)
        assertNull(controller.state.value.currentFix)
        assertFalse(controller.state.value.isPuckVisible)
        controller.release()
    }

    // 3. Private Offline GPS uses GNSS-only provider and keeps working when app Internet is OFF.
    @Test
    fun t03_privateOfflineGpsUsesGnssOnlyAndWorksWithInternetOff() = runTest {
        val env = FakeEnv(appInternetEnabled = false)
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), clockMs = { 11_000L }, autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        assertTrue(factory.gnss.isRunning)
        assertEquals(0, factory.fused.startCount)
        assertEquals(0, factory.fallback.startCount)

        factory.gnss.lastListener?.onLocationFix(sampleFix())
        assertEquals(LocationStatusState.LOCATED, controller.state.value.statusState)
        assertTrue(controller.state.value.isPuckVisible)
        assertTrue(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS.privacySummary.contains("A-GPS"))
        controller.release()
    }

    // 4. Private Offline GPS rejects approximate-only permission honestly.
    @Test
    fun t04_privateOfflineGpsRequiresPrecisePermission() = runTest {
        val env = FakeEnv(permission = LocationPermissionState.APPROXIMATE)
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        assertEquals(0, factory.gnss.startCount)
        assertFalse(controller.state.value.isSessionActive)
        assertEquals(LocationStatusState.PERMISSION_REQUIRED, controller.state.value.statusState)
        assertTrue(controller.state.value.statusMessage.contains("Precise", ignoreCase = true))
        controller.release()
    }

    // 5. Online Assisted uses Play Services when available, labelled fallback when unavailable (never silent offline GNSS).
    @Test
    fun t05_onlineAssistedUsesFusedOrLabelledFallbackNeverOfflineGnss() = runTest {
        val env = FakeEnv(playServicesAvailable = true)
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), clockMs = { 12_000L }, autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.ONLINE_ASSISTED)
        assertTrue(factory.fused.isRunning)
        assertFalse(controller.state.value.isFallbackProvider)
        assertEquals(0, factory.gnss.startCount)

        // Now simulate Play Services unavailable -> explicit fallback
        env.playServicesAvailable = false
        controller.selectAndActivateMode(LocationAcquisitionMode.ONLINE_ASSISTED)
        assertFalse(factory.fused.isRunning)
        assertTrue(factory.fallback.isRunning)
        assertTrue(controller.state.value.isFallbackProvider)
        assertTrue(controller.state.value.activeProviderLabel!!.contains("Fallback"))
        assertEquals(0, factory.gnss.startCount)
        controller.release()
    }

    // 6. Online Assisted allows approximate permission and reports APPROXIMATE status.
    @Test
    fun t06_onlineAssistedAllowsApproximatePermissionWithNotice() = runTest {
        val env = FakeEnv(permission = LocationPermissionState.APPROXIMATE)
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), clockMs = { 12_000L }, autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.ONLINE_ASSISTED)
        assertTrue(factory.fused.isRunning)
        factory.fused.lastListener?.onLocationFix(sampleFix(provider = "Google Play Services Fused", isApprox = true, accuracy = 85f))

        assertEquals(LocationStatusState.APPROXIMATE, controller.state.value.statusState)
        assertTrue(controller.state.value.statusMessage.contains("Approximate", ignoreCase = true))
        assertTrue(controller.state.value.isPuckVisible)
        controller.release()
    }

    // 7. Online Assisted pauses when app Internet turns OFF and does NOT auto-resume when ON.
    @Test
    fun t07_onlineAssistedPausesOnInternetOffAndRequiresExplicitResume() = runTest {
        val env = FakeEnv(appInternetEnabled = true)
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), clockMs = { 12_000L }, autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.ONLINE_ASSISTED)
        assertTrue(factory.fused.isRunning)

        env.appInternetEnabled = false
        controller.onAppInternetChanged(false)
        assertFalse(factory.fused.isRunning)
        assertEquals(LocationAcquisitionMode.ONLINE_ASSISTED, controller.state.value.selectedMode)
        assertEquals(LocationStatusState.PAUSED_APP_INTERNET_OFF, controller.state.value.statusState)
        assertTrue(controller.state.value.isPausedByInternetOff)
        assertFalse(controller.state.value.isPuckVisible)

        // Turning Internet back ON must NOT auto-restart tracking
        env.appInternetEnabled = true
        controller.onAppInternetChanged(true)
        assertFalse(factory.fused.isRunning)
        assertEquals(1, factory.fused.startCount)
        assertTrue(controller.state.value.canExplicitlyResume)

        // Explicit Resume restarts tracking
        controller.resumeSelectedMode()
        assertTrue(factory.fused.isRunning)
        assertEquals(2, factory.fused.startCount)
        controller.release()
    }

    // 8. Private Offline GPS is NOT paused when app Internet turns OFF/ON.
    @Test
    fun t08_privateOfflineGpsSurvivesAppInternetOffToggle() = runTest {
        val env = FakeEnv(appInternetEnabled = true)
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), clockMs = { 12_000L }, autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        factory.gnss.lastListener?.onLocationFix(sampleFix())
        assertTrue(factory.gnss.isRunning)

        env.appInternetEnabled = false
        controller.onAppInternetChanged(false)
        assertTrue(factory.gnss.isRunning)
        assertEquals(LocationStatusState.LOCATED, controller.state.value.statusState)
        assertTrue(controller.state.value.isPuckVisible)
        controller.release()
    }

    // 9. Permission denied, permanently denied, and runtime revocation handled cleanly.
    @Test
    fun t09_permissionDeniedAndRevokedHandledGracefully() = runTest {
        val env = FakeEnv(permission = LocationPermissionState.DENIED)
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        assertEquals(LocationStatusState.PERMISSION_DENIED, controller.state.value.statusState)
        assertEquals(0, factory.gnss.startCount)

        env.permission = LocationPermissionState.PRECISE
        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        assertTrue(factory.gnss.isRunning)

        // Simulate SecurityException / permission revocation while active
        factory.gnss.lastListener?.onPermissionRevoked()
        assertFalse(factory.gnss.isRunning)
        assertEquals(LocationStatusState.PERMISSION_DENIED, controller.state.value.statusState)
        assertFalse(controller.state.value.isPuckVisible)
        controller.release()
    }

    // 10. Device location services disabled and provider unavailable states.
    @Test
    fun t10_locationServicesDisabledAndProviderUnavailable() = runTest {
        val env = FakeEnv(servicesEnabled = false)
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        assertEquals(LocationStatusState.LOCATION_SERVICES_DISABLED, controller.state.value.statusState)
        assertEquals(0, factory.gnss.startCount)

        env.servicesEnabled = true
        env.gnssAvailable = false
        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        assertEquals(LocationStatusState.PROVIDER_UNAVAILABLE, controller.state.value.statusState)

        env.playServicesAvailable = false
        env.systemAssistedAvailable = false
        controller.selectAndActivateMode(LocationAcquisitionMode.ONLINE_ASSISTED)
        assertEquals(LocationStatusState.PROVIDER_UNAVAILABLE, controller.state.value.statusState)
        controller.release()
    }

    // 11. Valid fix exposes accuracy and age; stale fix transitions to STALE_OR_UNAVAILABLE.
    @Test
    fun t11_accuracyAgeAndStaleFixDetection() = runTest {
        var nowMs = 15_000L
        val env = FakeEnv()
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(
            envChecker = env,
            providerFactory = factory,
            scope = TestScope(StandardTestDispatcher(testScheduler)),
            clockMs = { nowMs },
            staleAfterMs = 30_000L,
            autoRegisterNetworkPolicyListener = false
        )

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        factory.gnss.lastListener?.onLocationFix(sampleFix(timeMs = 10_000L, accuracy = 7.2f))

        assertEquals(LocationStatusState.LOCATED, controller.state.value.statusState)
        assertEquals(7.2f, controller.state.value.accuracyMeters)
        assertEquals(5L, controller.state.value.fixAgeSeconds)

        nowMs = 45_000L
        controller.evaluateStaleness()
        assertEquals(LocationStatusState.STALE_OR_UNAVAILABLE, controller.state.value.statusState)
        assertEquals(35L, controller.state.value.fixAgeSeconds)
        controller.release()
    }

    // 12. One-time recenter triggers once per explicit activation only.
    @Test
    fun t12_oneTimeRecenterFiresOnlyOncePerActivation() = runTest {
        val env = FakeEnv()
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), clockMs = { 12_000L }, autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        factory.gnss.lastListener?.onLocationFix(sampleFix())
        val firstRecenterId = controller.state.value.recenterRequestId
        assertEquals(1L, firstRecenterId)

        // Second fix must NOT bump recenterRequestId (never overrides manual pan/zoom)
        factory.gnss.lastListener?.onLocationFix(sampleFix(lat = 38.425, lng = 27.145))
        assertEquals(firstRecenterId, controller.state.value.recenterRequestId)

        // Explicit re-activation triggers a new one-time recenter
        controller.selectAndActivateMode(LocationAcquisitionMode.ONLINE_ASSISTED)
        factory.fused.lastListener?.onLocationFix(sampleFix(provider = "Google Play Services Fused"))
        assertEquals(2L, controller.state.value.recenterRequestId)
        controller.release()
    }

    // 13. Mode switch stops old provider BEFORE starting new provider.
    @Test
    fun t13_switchingModesStopsOldProviderBeforeStartingNewOne() = runTest {
        val env = FakeEnv()
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        events.clear()

        controller.selectAndActivateMode(LocationAcquisitionMode.ONLINE_ASSISTED)
        assertEquals(listOf("STOP:GNSS", "START:FUSED"), events)
        controller.release()
    }

    // 14. Persisted mode restores without auto-starting tracking and stores no coordinates.
    @Test
    fun t14_persistedModeRestoresWithoutAutoStartingOrStoringCoords() = runTest {
        val storeFile = File.createTempFile("vian_loc_prefs_", ".preferences_pb").apply {
            delete()
            deleteOnExit()
        }
        val dataStore = PreferenceDataStoreFactory.create(produceFile = { storeFile })
        val repo = AppPreferencesRepository(app, dataStore)

        // Default fresh preference is NO_GPS
        assertEquals("NO_GPS", repo.userPreferencesFlow.first().locationModeId)

        repo.saveLocationModeId(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS.id)
        val restored = repo.userPreferencesFlow.first()
        assertEquals("PRIVATE_OFFLINE_GPS", restored.locationModeId)

        val env = FakeEnv()
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), autoRegisterNetworkPolicyListener = false)
        controller.restoreSavedMode(LocationAcquisitionMode.fromId(restored.locationModeId))

        assertEquals(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS, controller.state.value.selectedMode)
        assertFalse(controller.state.value.isSessionActive)
        assertEquals(LocationStatusState.OFF, controller.state.value.statusState)
        assertTrue(controller.state.value.canExplicitlyResume)
        assertEquals(0, factory.gnss.startCount)
        controller.release()
    }

    // 15. Foreground lifecycle stops active updates on inactive screen without losing selected mode.
    @Test
    fun t15_stopForInactiveScreenReleasesProviderAndKeepsSelectedMode() = runTest {
        val env = FakeEnv()
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher(testScheduler)), clockMs = { 12_000L }, autoRegisterNetworkPolicyListener = false)

        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        assertTrue(factory.gnss.isRunning)

        controller.stopForInactiveScreen()
        assertFalse(factory.gnss.isRunning)
        assertEquals(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS, controller.state.value.selectedMode)
        assertFalse(controller.state.value.isSessionActive)
        assertTrue(controller.state.value.canExplicitlyResume)
        controller.release()
    }

    // 16. Style reload preserves active puck cleanly without duplicating listeners.
    @Test
    fun t16_styleReloadPreservesLocationPuckWithoutDuplication() {
        var showCalls = 0
        var reloadCalls = 0
        var lastReloadFix: LocationFix? = null
        var hiddenCalls = 0
        var releasedCalls = 0

        val engine = MapEngineController(
            context = app,
            initialLat = 38.42,
            initialLng = 27.14,
            initialZoom = 14.0,
            initialBearing = 0.0,
            onCameraMoved = { _, _, _, _ -> }
        )
        engine.setLocationPuckSinkForTesting(object : MapEngineController.LocationPuckSink {
            override fun showOrUpdate(style: Style?, fix: LocationFix) {
                showCalls++
            }
            override fun hide() {
                hiddenCalls++
            }
            override fun onStyleReloaded(style: Style?, activeFix: LocationFix?) {
                reloadCalls++
                lastReloadFix = activeFix
            }
            override fun release() {
                releasedCalls++
            }
        })

        val fix = sampleFix()
        engine.updateLocationPuck(fix)
        assertEquals(1, showCalls)

        engine.simulateStyleReloadedForTesting(null)
        assertEquals(1, reloadCalls)
        assertEquals(fix, lastReloadFix)

        engine.clearLocationPuck()
        assertEquals(1, hiddenCalls)
        engine.simulateStyleReloadedForTesting(null)
        assertNull(lastReloadFix)

        engine.release()
        assertEquals(1, releasedCalls)
    }

    // 17. AppNetworkPolicy blocks new/queued requests and cancels in-flight calls immediately on OFF.
    @Test
    fun t17_appNetworkPolicyBlocksAndCancelsAllClientsAndGateway() {
        val networkHits = AtomicInteger(0)
        val client = AppNetworkPolicy.applyPolicy(
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    networkHits.incrementAndGet()
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("{}".toResponseBody())
                        .build()
                }
        )

        // When Internet is ON, request passes
        AppNetworkPolicy.setInternetEnabled(true)
        client.newCall(Request.Builder().url("https://example.invalid/on").build()).execute().close()
        assertEquals(1, networkHits.get())

        // When Internet is OFF, interceptor blocks immediately BEFORE network execution
        AppNetworkPolicy.setInternetEnabled(false)
        var blockedThrown = false
        try {
            client.newCall(Request.Builder().url("https://example.invalid/off").build()).execute().close()
        } catch (_: AppNetworkBlockedException) {
            blockedThrown = true
        }
        assertTrue(blockedThrown)
        assertEquals(1, networkHits.get())

        // Verify wrapped Call.Factory cancels an active in-flight call immediately
        AppNetworkPolicy.setInternetEnabled(true)
        val cancelCalled = AtomicBoolean(false)
        val startedLatch = CountDownLatch(1)
        val fakeCallFactory = AppNetworkPolicy.wrapCallFactory(Call.Factory { req ->
            object : Call {
                override fun request(): Request = req
                override fun execute(): Response = throw IOException("not used")
                override fun enqueue(responseCallback: Callback) {
                    startedLatch.countDown()
                }
                override fun cancel() {
                    cancelCalled.set(true)
                }
                override fun isExecuted(): Boolean = false
                override fun isCanceled(): Boolean = cancelCalled.get()
                override fun timeout(): Timeout = Timeout.NONE
                override fun clone(): Call = this
            }
        })

        val call = fakeCallFactory.newCall(Request.Builder().url("https://example.invalid/inflight").build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) = Unit
        })
        assertTrue(startedLatch.await(1, TimeUnit.SECONDS))

        AppNetworkPolicy.setInternetEnabled(false)
        assertTrue(cancelCalled.get())

        // Verify HttpAreaRemoteLookupGateway.defaultOkHttpClient() includes AppNetworkPolicy interceptor
        val gatewayClient = HttpAreaRemoteLookupGateway.defaultOkHttpClient()
        assertTrue(gatewayClient.interceptors.any { it === AppNetworkPolicy.policyInterceptor })
    }

    // 18. Privacy & Manifest check: no coordinates in logs/toString, COARSE+FINE declared, NO BACKGROUND location.
    @Test
    fun t18_privacyRedactionAndManifestPermissions() {
        val fix = sampleFix(lat = 41.01513, lng = 28.97953)
        val fixStr = fix.toString()
        assertFalse(fixStr.contains("41.01513"))
        assertFalse(fixStr.contains("28.97953"))
        assertTrue(fixStr.contains("redacted"))

        val env = FakeEnv()
        val factory = FakeFactory(env, events)
        val controller = MapLocationController(env, factory, TestScope(StandardTestDispatcher()), clockMs = { 12_000L }, autoRegisterNetworkPolicyListener = false)
        controller.selectAndActivateMode(LocationAcquisitionMode.PRIVATE_OFFLINE_GPS)
        factory.gnss.lastListener?.onLocationFix(fix)
        assertFalse(controller.state.value.toString().contains("41.01513"))
        assertFalse(controller.state.value.toString().contains("28.97953"))
        val logs = DiagnosticRepository.getSnapshot().filter { it.source == "MapLocationController" }
        assertTrue(logs.isNotEmpty())
        assertTrue(logs.none { it.description.contains("41.01513") || it.description.contains("28.97953") })
        controller.release()

        val projectRoot = generateSequence(File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { File(it, "app/src/main/AndroidManifest.xml").exists() }
        assertNotNull(projectRoot)
        val manifest = File(projectRoot!!, "app/src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.ACCESS_COARSE_LOCATION"))
        assertTrue(manifest.contains("android.permission.ACCESS_FINE_LOCATION"))
        assertFalse(manifest.contains("android.permission.ACCESS_BACKGROUND_LOCATION"))
        assertFalse(manifest.contains("FOREGROUND_SERVICE_LOCATION"))
        assertFalse(manifest.contains("<service"))
    }
}
