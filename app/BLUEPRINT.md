

## GPS Modes & Privacy-Safe Foreground Location (Completed — Local JVM / Lint / APK Verified)
- **Baseline note**: Container lacks `.git`, so GitHub `Viabhron-Core-Dev/Vian-map-note` (`main` @ `32e6ede74a4e33d395072f2f864b85daa161de8d`) could not be diffed via `git`.
- **Shared App Internet OFF Enforcement** (`AppNetworkPolicy.kt`, `VisibleTileCoordinator.kt`, `AreaRemoteLookupGateway.kt`, `MapActivationSeam.kt`):
  - Added `AppNetworkBlockedException`, `policyInterceptor` (prepended at index `0` so no interceptor runs before the policy gate), `applyPolicy(builder)`, `registerClient(client)`, `wrapCallFactory(delegate)` (active call tracking + immediate cancellation), and `policyListeners`.
  - Wired `VisibleTileCoordinator.httpClient`, `HttpAreaRemoteLookupGateway.defaultOkHttpClient()` + `executeGet()`, and MapLibre's HTTP stack via `HttpRequestUtil.setOkHttpClient(...)` alongside `MapLibre.setConnected(enabled)`.
  - Preserved all `VisibleTileCoordinator` limits (`Semaphore(4)`, `delay(750)`, `coerceIn(0, 14)`, `tiles.take(24)`, `3000` / 50 MB).
- **Three Distinct Foreground Location Modes** (`app/src/main/java/com/example/map/location/{LocationModels,LocationProviders,MapLocationController}.kt` [new]):
  - `NO_GPS` (fresh install default; no requests, no puck, no retained coordinates).
  - `PRIVATE_OFFLINE_GPS` (`LocationManager.GPS_PROVIDER` only; requires `ACCESS_FINE_LOCATION`; stays active with app Internet OFF; honest disclosure that OS-level A-GPS cannot be disabled by this app).
  - `ONLINE_ASSISTED` (`play-services-location:21.3.0` `FusedLocationProviderClient` when available, or explicitly labelled `Android System Assisted (Fallback)` when unavailable — never silently falling back to Private Offline GPS; requires app Internet ON; pauses on Internet OFF and requires explicit Resume; coarse allowed with `APPROXIMATE` status).
  - Truthful 10-state `LocationStatusState`, privacy-redacted `LocationFix.toString()` / `LocationUiState.toString()`, privacy-safe diagnostics (no lat/lng/addresses/raw `Location`), one-time recenter per explicit activation only, stale-fix detection, and old-provider stop before new-provider start.
- **Persistence, Permissions, Puck & UI** (`AndroidManifest.xml`, `app/build.gradle.kts`, `AppPreferencesRepository.kt`, `MapEngineController.kt`, `MapViewModel.kt`, `MainMapScreen.kt`, `RightSideMapControls.kt`, `LocationModeSelectorDialog.kt` [new], `strings.xml`):
  - Declared `ACCESS_COARSE_LOCATION` alongside `ACCESS_FINE_LOCATION` (NO `ACCESS_BACKGROUND_LOCATION`, NO foreground service). Enabled cached `play-services-location:21.3.0`.
  - Persisted `pref_location_mode` in DataStore (default `NO_GPS`); restores selection without auto-starting tracking; Room remains v13 (`4.json`–`13.json`).
  - Integrated MapLibre 13.7.1 `LocationComponent` with `useDefaultLocationEngine(false)`, `CameraMode.NONE`, `RenderMode.NORMAL`, style-reload safety, explicit permission checks / `SecurityException` guards, and a `LocationPuckSink` test seam.
  - Replaced boolean GPS toggle behavior with deliberate `LocationModeSelectorDialog`, `RequestMultiplePermissions()`, foreground `ON_STOP`/`ON_DESTROY`/disposal stop hooks, and Settings recovery actions.
- **Verification**:
  - `LocationModesAndNetworkPolicyTest` (18/18 passed), `Map3dModeFoundationTest` (6/6), `Map3dSceneStylingTest` (10/10), `PoiCategoryHighlightTest` (passed), `ExampleUnitTest` + `MapActivationSeamTest` (107/107 after resetting `AppNetworkPolicy` in `ExampleUnitTest.setUp()` because `test10` previously leaked `OFF` state into `test55`/`test62` once `HttpAreaRemoteLookupGateway` enforced policy).
  - `:app:lintDebug`: **0 errors, 78 warnings** (only pre-existing `AndroidManifest.xml:22 RedundantLabel` in touched files; fixed 2 new `MissingPermission` errors on `isLocationComponentEnabled`).
  - `:app:assembleDebug`: `app/build/outputs/apk/debug/app-debug.apk` (**82,631,400 bytes**).
  - Physical Xiaomi Redmi A5 QA pending.
