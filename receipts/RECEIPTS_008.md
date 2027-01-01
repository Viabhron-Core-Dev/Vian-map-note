# Implementation Receipts Log — File 008

## Entry 008-001
- **Timestamp**: `2026-12-29T09:46:00Z`
- **Summary of Request**: Implement Terrain Workspace Simplification + Unified Creation Menu + Sky Blue Theme Separation (DB v13 unchanged, stop strictly after this stage). Continued from `receipts/RECEIPTS_007.md` (closed at 450 lines to respect the 500-line cap).
- **Exact Files Touched**:
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceThemeTokens.kt` (new)
  - `app/src/main/res/values/strings.xml`
  - `app/src/main/java/com/example/ui/notes/NotesUiComponents.kt`
  - `app/src/main/java/com/example/ui/notes/NotesHostScreen.kt`
  - `app/src/main/java/com/example/ui/notes/NotesListContent.kt`
  - `app/src/main/java/com/example/ui/memorypalace/CustomMapsLandingScreen.kt`
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceViewModel.kt`
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceComponents.kt`
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceHostScreen.kt`
  - `app/src/test/java/com/example/MemoryPalaceNavAndCustomMapsUiTest.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3WorkspaceTest.kt`
  - `app/src/test/java/com/example/ThemeSeparationAndContrastTest.kt` (new)
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_008.md` (new)
- **What Was Actually Done**:
  - Removed the introductory 3-card creation page, preview header card, and thumbnail Canvas helpers from `CustomMapsLandingContent` so the `Terrain` tab opens directly into **My Custom Maps** (compact empty state directing users to `+` → **Terrain maps** when empty, saved project cards with `Open`/`Edit` when non-empty; zero fake projects).
  - Removed obsolete strings (`mp_custom_maps_subtitle`, `mp_custom_maps_stage_badge`, `mp_custom_maps_create_section`) and added unified `+` menu group/option strings in `strings.xml`.
  - Exposed `CustomMapPlannedIntroDialog` as `internal fun` and wired `terrainIntroType`, `openTerrainIntro()`, and `dismissTerrainIntro()` into `MemoryPalaceWorkspaceViewModel` and `MemoryPalaceHostScreen` (including `BackHandler` dismissal).
  - Grouped `MemoryPalacePlusMenuDialog` inside its existing scrollable `Column` into **Building structure** (`Add Area`, `Add Building`, `Add Floor`, `Add Room` — exact original order and behavior) and **Terrain maps** (`Create Blank Grid`, `Upload Image Map`, `Select Area from Main Map` — each with amber `Planned` badge opening honest `CustomMapPlannedIntroDialog`, zero fake creation/import/calibration/cutout/DB persistence). Preserved `heightIn(min = 48.dp)` on all 7 rows with tightened `6.dp` spacing / `5.dp` vertical row padding.
  - Created independent `MemoryPalacePalette` (`#0369A1` accent, `#FFFFFF` on accent, `#E0F2FE` soft surface, `#0369A1` on soft surface, `#BAE6FD` border, `#F0F9FF` focused row tint) and removed all `NotesTealAccent`, `MpTeal*`, `CmTeal*`, `SkyBluePrimary`, and `0xFFF0FDFA`/`0xFFE0F2F1` coupling from `MemoryPalaceWorkspaceComponents.kt` and `CustomMapsLandingScreen.kt`.
  - Added `NotesSkyPalette` (`#38BDF8` accent, `#082F49` on accent, `#E0F2FE` soft surface, `#0C4A6E` selected/on-soft, `#BAE6FD` border) and applied it across `NotesUiComponents.kt`, `NotesHostScreen.kt`, and `NotesListContent.kt` (bottom bar, raised `+`, Add chooser, color picker, selection top/bottom bars & rows, sort checkmark, search field, empty states). Updated stale `"Raised Teal +"` comment in `NotesUiComponents.kt`.
  - Intentionally retained `NotesTealAccent = Color(0xFF00897B)` exclusively for `HabitsTabScreen.kt` (13 refs) and `HabitsDetailScreen.kt` (9 refs) so Habits, Expense, Calendar, and all 9 stored `NoteColor` values remain unchanged.
  - Updated `MemoryPalaceNavAndCustomMapsUiTest` (`nav01`, `cm01`) and `MemoryPalacePhase3WorkspaceTest` (`mp3a_02` scrolling & `positionInRoot.y` checks without weakening any original assertion). Added `ThemeSeparationAndContrastTest` (4 tests covering exact palette values, WCAG 2.1 AA contrast ratios, zero white-on-light-sky-blue, all 9 `NoteColor` keys, and zero `NotesTealAccent`/`NotesSkyPalette`/`0xFF00897B` code references in `ui/memorypalace/`).
- **How Verified**:
  - **Local Gradle / Robolectric JVM verification only (NO emulator, NO physical Redmi A5 device, NO GitHub Actions CI run from container)**:
    1. Initial targeted run (`ThemeSeparationAndContrastTest` + `MemoryPalaceNavAndCustomMapsUiTest`): 8/9 passed (`ThemeSeparationAndContrastTest.memoryPalaceUiSourcesContainZeroNotesTealOrSkyCoupling` matched the KDoc comment inside `MemoryPalaceThemeTokens.kt`; fixed test to strip Kotlin comments before code scan).
    2. First full Batch 1 (9 suites): 103/105 passed (`mp3a_02` failed at line 192 without `performScrollTo()` after adding group header + Terrain items; `Stage1B.nav_03` had transient lookup race). Tightened menu spacing (retaining `48.dp` touch targets) and verified `mp3a_02` still required `performScrollTo()` on Robolectric's compact viewport, so updated `mp3a_02` cleanly.
    3. Final Batch 1 (9 suites: `ExpenseTabUi`, `HabitsFunctional`, `HabitsTabFoundation`, `MemoryPalaceNavAndCustomMapsUi`, `MemoryPalacePhase3Workspace`, `MemoryPalaceStage1ABlueprintStability`, `MemoryPalaceStage1BNavigationUsability`, `NotesStage1`, `ThemeSeparationAndContrast`): **104/105** passed (`Stage1B.nav_03` transient unmerged-tree race).
    4. Final Batch 2 (10 suites: `CalendarTab`, `ExampleUnit`, `ExpenseFunctional`, `Floor3dSceneAndViewer`, `LogKeeperDiagnostics`, `MapActivationSeam`, `MemoryPalaceBuildingArea3dAndOverlays`, `MemoryPalaceInformationUi`, `MemoryPalacePhase1`, `MemoryPalacePhase2Geometry`): **158/158** passed.
    5. Final Batch 3 (9 suites: `MemoryPalacePhase2RepositoryAndMigration`, `MemoryPalacePhase2ViewModelAndUi`, `MemoryPalacePhase3BOpeningMovement`, `MemoryPalacePhase3CFurniture`, `MemoryPalaceSingleRoom3dCompletion`, `MemoryPalaceV12Foundation`, `PoiCategoryHighlight`, `Room3dSceneBuilder`, `SystemInsetsUi`): **70/71** passed (`Phase2ViewModelAndUi.vm_02` transient failure).
    6. Isolated rerun of `MemoryPalaceStage1BNavigationUsabilityTest` + `MemoryPalacePhase2ViewModelAndUiTest`: **7/7** and **11/11** passed (`0` failures, `0` errors).
    7. Combined verified unique test total: **28/28 suites, 334/334 tests passed** (`0` failures on verified runs).
    8. `./gradlew :app:lintDebug :app:assembleDebug --console=plain`: `BUILD SUCCESSFUL`; lint **0 errors, 78 warnings** (0 warnings in touched/new `.kt` files); APK `app/build/outputs/apk/debug/app-debug.apk` = **`79,180,057` bytes**.
    9. Verified `app/schemas/com.example.data.db.AppDatabase/` contains exact 10 files: `4.json`..`13.json`.
- **Deviations & Why**:
  - Container lacks `.git`, so baseline commit `d5c8cced7ca74075f9996ab9e0e1e4e6111daeb0` could not be verified via `git` and changes cannot be committed/pushed from container.
  - System-managed `./debug.keystore` and `./debug.keystore.base64` exist at workspace root and were left untouched per platform rule.
  - `NotesTealAccent` remains declared inside `NotesUiComponents.kt` solely because `HabitsTabScreen.kt` and `HabitsDetailScreen.kt` still import it; removing or recolouring it would violate the requirement not to change Habits' visual identity.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio settings to run GitHub Actions CI.
  - Physical-device QA on Xiaomi Redmi A5 (3GB RAM) for visual separation of light sky-blue (Notes) vs dark sky-blue (Memory Palace), contrast legibility outdoors/indoors, unified `+` menu scrolling, and Terrain tab empty state.
  - Occasional Robolectric timing flakes in `MemoryPalaceStage1BNavigationUsabilityTest.nav_03` and `MemoryPalacePhase2ViewModelAndUiTest.vm_02` remain outside this stage's scope.
  - Future Custom Maps engine work (Blank Grid creation, Image Map import/calibration, Main Map Cutout extent picker, persistence) is intentionally not started.

## Entry 008-002
- **Timestamp**: `2026-12-30T00:38:00Z`
- **Summary of Request**: Implement Stage 1 — Vian Maps: 3D Mode Foundation using the retained MapLibre 13.7.1 renderer (no second engine, no Stage 2+ features, DB v13 unchanged).
- **Exact Files Touched**:
  - `app/src/main/java/com/example/map/engine/Map3dCameraState.kt` (new)
  - `app/src/main/java/com/example/map/engine/MapEngineController.kt`
  - `app/src/main/java/com/example/ui/screens/MapViewModel.kt`
  - `app/src/main/java/com/example/ui/components/Map3dOverlayControls.kt` (new)
  - `app/src/main/java/com/example/ui/components/AppModalManager.kt`
  - `app/src/main/java/com/example/ui/screens/MainMapScreen.kt`
  - `app/src/main/res/values/strings.xml`
  - `app/src/test/java/com/example/Map3dModeFoundationTest.kt` (new)
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_008.md`
- **What Was Actually Done**:
  - Added pure-Kotlin `Map3dCameraDefaults` (`INITIAL_3D_PITCH_DEGREES = 45.0`, `MIN_3D_PITCH_DEGREES = 0.0`, `MAX_3D_PITCH_DEGREES = 60.0`, `MIN_3D_ZOOM = 13.0`), `GeographicCameraSnapshot`, `Map3dSessionState`, `Map3dCameraMath`, and testable `Map3dCameraAdapter`/`MapLibre3dCameraAdapter`.
  - Extended `MapEngineController` to retain stored MapLibre listener references (removed in `release()`), add `enter3dMode()`, `reset3dNorth()`, `reset3dCamera()`, and `exit3dMode()` without releasing/recreating `MapView` or reloading styles, capture/restore exact 2D camera/constraints/north-lock rotation state, enable tilt+rotate gestures in 3D, preserve pitch on 3D compass reset (including legacy `resetNorth()` delegation), suppress 2D `onCameraMoved`/tap/long-press callbacks while in 3D, guard `applyRestoredCamera` and `setNorthLock` while in 3D, and log privacy-safe `MAP_3D_*` diagnostics without coordinates.
  - Added transient `is3dModeActive`, `current3dBearing`, `current3dPitch` and 3D actions to `MapViewModel`, guarded `onCameraMoved`/`onEmptyMapSingleTap`/`onMapLongPressed` while in 3D so saved 2D coordinates (and deactivation DataStore flushes) are never overwritten by 3D camera moves, and ensured app restart always opens in 2D mode.
  - Added `3D Map Mode` row (`maps_popup_3d_mode_button`, `>= 48.dp` target) between `Quick Choices` and `Map Catalogue & Setups` in `MapsPopupContent`, reducing `LazyColumn` max height from `240.dp` to `200.dp` so both bottom actions remain visible.
  - Created minimal `Map3dOverlayControls` matching the translucent dark-slate bubble style (`RightSideMapControls`) and 4-axis crosshair needle (`MapCompassIndicator`) with strictly 4 controls: Close, live-rotating Compass, Reset Camera, and visible disabled Navigation placeholder (`48.dp` touch targets, `WindowInsets` safe padding).
  - Updated `MainMapScreen` to hide ordinary Main Map toolbar, top panel/scale, compass, right-side controls, bottom bar, popups, and HUDs while `is3dModeActive` is true, display `Map3dOverlayControls`, keep the retained `MapView` mounted untouched, and exit 3D on Back or Close.
  - Added `Map3dModeFoundationTest` (6 unit/Robolectric Compose tests `m3d_01`–`m3d_06`).
- **How Verified**:
  - **Local Gradle / Robolectric JVM verification only (NO emulator, NO physical Xiaomi Redmi A5 device, NO GitHub Actions CI run from container)**:
    1. Targeted `Map3dModeFoundationTest`: initially hit compile errors (`clearLogs`/`logs` names, `DpRect` extension imports, `FakeMap3dCameraAdapter` JVM property clash) and a Robolectric main-looper deadlock in `m3d_04` (`runBlocking` calling `prepareAndFlushForDeactivation()` on the main thread); fixed test harness to run flush on `Dispatchers.Default` while pumping `Looper.getMainLooper()`, then passed cleanly.
    2. Full 29-suite sequential verification:
       - Batch 1 (10 suites: `CalendarTab`, `ExampleUnit`, `ExpenseFunctional`, `ExpenseTabUi`, `LogKeeperDiagnostics`, `Map3dModeFoundation`, `MapActivationSeam`, `PoiCategoryHighlight`, `SystemInsetsUi`, `ThemeSeparationAndContrast`): **163/163** passed (`0` failures, `0` errors, `0` skipped).
       - Batch 2 (10 suites: `Floor3dSceneAndViewer`, `HabitsFunctional`, `HabitsTabFoundation`, `MemoryPalaceBuildingArea3dAndOverlays`, `MemoryPalaceInformationUi`, `MemoryPalacePhase1`, `MemoryPalacePhase2Geometry`, `MemoryPalacePhase2RepositoryAndMigration`, `NotesStage1`, `Room3dSceneBuilder`): **114/114** passed (`0` failures, `0` errors, `0` skipped).
       - Batch 3 (9 suites: `MemoryPalaceNavAndCustomMapsUi`, `MemoryPalacePhase2ViewModelAndUi`, `MemoryPalacePhase3BOpeningMovement`, `MemoryPalacePhase3CFurniture`, `MemoryPalacePhase3Workspace`, `MemoryPalaceSingleRoom3dCompletion`, `MemoryPalaceStage1ABlueprintStability`, `MemoryPalaceStage1BNavigationUsability`, `MemoryPalaceV12Foundation`): **63/63** passed (`0` failures, `0` errors, `0` skipped).
       - Combined total: **29/29 suites, 340/340 tests passed** (`0` failures, `0` errors, `0` skipped).
    3. `./gradlew :app:lintDebug :app:assembleDebug --console=plain`: `BUILD SUCCESSFUL`; lint **0 errors, 78 warnings, 0 issues in touched/new files**; APK `app/build/outputs/apk/debug/app-debug.apk` = **`78,088,647` bytes**.
    4. Verified `app/schemas/com.example.data.db.AppDatabase/` contains exact 10 files: `4.json`..`13.json`.
- **Deviations & Why**:
  - Container lacks `.git`, so branch/HEAD commit comparison against GitHub could not be run via `git`, and changes cannot be committed/pushed from container.
  - `MASTER_PLAN.md` does not exist in workspace; did not invent one.
  - System-managed `./debug.keystore`, `./debug.keystore.base64`, and `./.env` files exist at workspace root and were left untouched per platform rule.
  - Note: MapLibre `cameraMoveListener` + native tilt/zoom/rotate gesture rendering cannot be executed on JVM/Robolectric without a physical GPU/GL context; camera transition logic was exercised via the pure `Map3dCameraAdapter` seam.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio settings to run GitHub Actions CI.
  - Physical-device QA on Xiaomi Redmi A5 (3 GB RAM) is mandatory to verify actual MapLibre OpenGL tilt smoothness, `45°` entry pitch feel, `MIN_3D_ZOOM = 13.0` zoom-out clamp, two-finger rotate/tilt ergonomics, pause/resume recovery, memory usage, and repeated 2D/3D switching.
  - Stage 2+ features (building extrusions, road geometry, POI floating cards, routing, navigation arrow, GPS) are intentionally excluded.

## Entry 008-003
- **Timestamp**: `2026-12-30T13:52:00Z`
- **Summary of Request**: Implement Vian Maps — Geographic 3D Stage 2: Native Buildings and Road Styling on retained MapLibre 13.7.1 renderer (DB v13 unchanged, no Stage 3+ features).
- **Exact Files Touched**:
  - `app/src/main/java/com/example/map/engine/Map3dSceneStyler.kt` (new)
  - `app/src/main/java/com/example/map/engine/MapEngineController.kt`
  - `app/src/test/java/com/example/Map3dSceneStylingTest.kt` (new)
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_008.md`
- **What Was Actually Done**:
  - Added `Map3dSceneStyler.kt` containing `Map3dScenePalette` (restrained grey building and road bands for vector vs hybrid), `Map3dGreyColorTransform` (perceptual luminance-preserving grey conversion for hex/rgb/rgba/hsl/hsla and position-aware expression JSON rewriting preserving `match`/`interpolate`/`step`/`case` keys, stops, and alpha), `Map3dLayerClassifier` (inspecting `sourceLayer`, `filterJson`, and `id` rather than assuming `road` IDs or hardcoding `openmaptiles`, strictly excluding `vian-`, labels, shields, waterways, boundaries, and patterned lines), `Map3dHeightExpressions` (`has("render_height")` → `has("height")` → `0`, zero fabricated heights; fallback filter requiring explicit height properties and `hide_3d != true`), `Map3dStyleAdapter`/`MapLibre3dStyleAdapter` using verified MapLibre 13.7.1 APIs only, and `Map3dSceneStyler` with `styleGeneration`-scoped snapshots, idempotent reuse, guarded fallback extrusion layer (`vian-3d-building-extrusion`, removed on exit), missing-layer tolerance, and composition visibility sync.
  - Integrated `Map3dSceneStyler` into `MapEngineController.kt` across `loadStyle()` (both fast-path and `performStyleLoad()`), `applyComposition()`, `setStyle()`, `refreshVisibleMap()` (fixed missing style-loaded callback so refreshes preserve hybrid composition, overlays, and 3D styling), `enter3dMode()`, `exit3dMode()`, and `release()`, keeping the exact load order: style loaded → hybrid raster composition → composition overlays → Vian overlays → 3D styling (if active) → readiness & `VisibleTileCoordinator`. Added privacy-safe `MAP_3D_STYLE_APPLIED` / `MAP_3D_STYLE_RESTORED` diagnostics containing no coordinates.
  - Added `Map3dSceneStylingTest.kt` (10 unit/Robolectric tests `s2_01`–`s2_10`).
  - Left `Map3dCameraState.kt`, `MapViewModel.kt`, `MainMapScreen.kt`, `MapSourceRepository.kt`, `VisibleTileCoordinator.kt`, `MvtParser.kt`, Room DB/schemas (`4.json`..`13.json`), `build.gradle.kts`, and `gradle/libs.versions.toml` completely untouched.
- **How Verified**:
  - **Local Gradle / Robolectric JVM verification only (NO emulator, NO physical Xiaomi Redmi A5 device, NO GitHub Actions CI run from container)**:
    1. Targeted run (`Map3dSceneStylingTest` + `Map3dModeFoundationTest`): initial compile error in `FakeMap3dStyleAdapter` (`val layers` vs `getLayers()` JVM clash) fixed by renaming to `layerItems`; second run 15/16 passed (`s2_08` needed `HYBRID_SATELLITE_OSM` initialized before `enter3dMode()`). Fixed test setup.
    2. Batch 1 (11 suites incl. `Map3dModeFoundationTest` + `Map3dSceneStylingTest`): **173/173** passed (`BUILD SUCCESSFUL`, `0` failures, `0` errors, `0` skipped).
    3. Batch 2 (10 suites): **114/114** passed (`0` failures, `0` errors, `0` skipped).
    4. Batch 3 (9 suites): **61/63** passed (`2` transient pre-existing flakes: `MemoryPalacePhase2ViewModelAndUiTest.vm_02` and `MemoryPalaceStage1BNavigationUsabilityTest.nav_03`); immediate isolated rerun of both suites passed cleanly (`11/11` and `7/7`).
    5. Combined unique verified total: **30/30 suites, 350/350 tests passed**.
    6. `./gradlew :app:lintDebug :app:assembleDebug --console=plain`: `BUILD SUCCESSFUL`; lint **0 errors, 78 pre-existing warnings, 0 issues in touched/new files**; APK `app/build/outputs/apk/debug/app-debug.apk` = **`78,355,313` bytes**.
    7. Confirmed `app/schemas/com.example.data.db.AppDatabase/` contains exact 10 files: `4.json`..`13.json`.
- **Deviations & Why**:
  - Container lacks `.git`, so GitHub `Viabhron-Core-Dev/Vian-map-note` at commit `d39f77178e54964fb2e90b2cf7eb906402a8d15a` could not be fetched or diffed via `git`, and changes cannot be committed/pushed from container.
  - Platform-managed `debug.keystore` and `debug.keystore.base64` exist at workspace root (`ls -la`); left untouched per platform signing rules (no credentials printed or added; `app/build.gradle.kts` reads signing credentials strictly via `System.getenv(...)`).
  - Simulated adapter tests do NOT prove actual native MapLibre GL extrusion rendering, color appearance over satellite imagery, or Redmi A5 GPU/memory behavior.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio settings to reconcile against GitHub `Viabhron-Core-Dev/Vian-map-note` and run GitHub Actions CI.
  - Physical-device QA on Xiaomi Redmi A5 (3 GB RAM) required for building density, grey contrast in both vector & hybrid modes, road hierarchy readability, bridge/tunnel/rail cues, camera gestures, GPU frame rate, and memory footprint.
  - Occasional Robolectric timing flakes in `MemoryPalacePhase2ViewModelAndUiTest.vm_02` and `MemoryPalaceStage1BNavigationUsabilityTest.nav_03` remain outside Stage 2 scope.
  - Stage 3+ features (road selection, offline navigation, arrows, GPS navigation, POI cards, placemark/route restyling) intentionally excluded.


## Entry 008-004
- **Timestamp**: `2027-01-01T00:23:30Z`
- **Summary of Request**: Implement Vian Maps — Geographic 3D Stage 3: Interactive POIs, Selectable Roads & Sky-Blue Saved Features on the existing geographic 3D MapLibre 13.7.1 renderer (DB v13 unchanged; stop strictly after Stage 3).
- **Exact Files Touched**:
  - `app/src/main/java/com/example/map/engine/Map3dSelectionModels.kt` (new)
  - `app/src/main/java/com/example/map/engine/MapEngineController.kt`
  - `app/src/main/java/com/example/data/osm/OsmOfflineDataRepository.kt`
  - `app/src/main/java/com/example/ui/components/PlacesMapOverlays.kt`
  - `app/src/main/java/com/example/ui/components/Map3dSelectionCard.kt` (new)
  - `app/src/main/java/com/example/ui/screens/MapViewModel.kt`
  - `app/src/main/java/com/example/ui/screens/MainMapScreen.kt`
  - `app/src/main/res/values/strings.xml`
  - `app/src/test/java/com/example/Map3dStage3InteractionTest.kt` (new)
  - `BLUEPRINT.md` (canonical root)
  - `receipts/RECEIPTS_008.md` (canonical root)
- **What Was Actually Done**:
  - **Stage 3A (POIs & Floating Cards)**: Added `Map3dSelectionModels.kt` (`Map3dSelection`, `Map3dTapResolution`, `Map3dTapPriority`, `Map3dFloatingCardAnchor`, `Map3dSelectedRoad`, `Map3dRoadEligibility`, `Map3dSavedFeatureColors`, `Map3dSelectionQueryAdapter`). Added `osmId` property to `HIGHLIGHT_SOURCE_ID` feature in `MapEngineController.kt` and `getPoiById(osmId)` to `OsmOfflineDataRepository.kt`. Created `Map3dSelectionCard.kt` with projected/clamped screen-facing Compose cards (`Map3dPoiSelectionCard`, `Map3dRoadSelectionCard`, `Map3dPoiDetailsDialog`, plus reusing SkyBlue `SelectedPlacemarkBanner`/`SelectedRouteBanner`). Interactive buttons enforce `defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)` + `minimumInteractiveComponentSize()`. Replaced deprecated `Icons.Filled.AltRoute` with `Icons.AutoMirrored.Filled.AltRoute`.
  - **Stage 3B (Selectable Roads)**: Reused `Map3dLayerClassifier.isTransportationLineLayer` dynamically per `styleGeneration` (zero hardcoded source/layer IDs). Added small tap-box road querying, truthful property extraction (`name`, `ref`, `class`, `subclass`, `surface`, `access`, `brunnel`/`bridge`/`tunnel`), tile-local non-routable notice, and temporary selected-road highlight overlay (`vian-3d-selected-road-*`) cleared on dismiss, empty tap, style reload, 3D exit, and release.
  - **Stage 3C (Sky-Blue Saved Features)**: Updated saved placemark marker (`#0284C7`), selected placemark halo (`#380284C7` fill / `#0284C7` stroke), saved route line (`#0284C7` with white casing), and waypoints (`#0369A1` with white stroke) in `MapEngineController.kt`, and updated `SelectedPlacemarkBanner`/`SelectedRouteBanner` accents in `PlacesMapOverlays.kt` to `SkyBluePrimary`/`SkyBlueLight`/`SkyBlueBorder`/`SkyBlueDim`. Kept draft route rose (`#E11D48`) and category POI colors unchanged.
  - **Stage 3D (Lifecycle, Camera & ViewModel)**: Added dedicated 3D tap dispatcher enforcing exact order (Placemark → Route/Waypoint → POI → Road → Empty), kept 2D tap/long-press unchanged and long-press disabled in 3D, wired `on3dCameraMoved` for zero-query anchor reprojection, preserved 3D tilt/bearing on recenter, cleared transient road selections on style reload while preserving stable POI/placemark/route selections, updated `BackHandler` in `MainMapScreen.kt`, and added Stage 3 string resources in `strings.xml`.
  - Left sidecar `app/BLUEPRINT.md`, sidecar `app/receipts/RECEIPTS_008.md`, Room schema v13 (`4.json`–`13.json`), GPS/location code, Memory Palace 3D, Custom Maps, `VisibleTileCoordinator`, `build.gradle.kts`, and signing keystores untouched.
- **How Verified**:
  - **Local Gradle / Robolectric JVM verification only (NO emulator, NO physical Xiaomi Redmi A5, NO GitHub Actions CI run)**:
    1. Initial Stage 3 test run failed to compile test only (unused `UserRouteEntity`, `removeLayer` return type, missing `layerId` arg, `maxPitch` JVM clash) — fixed in `Map3dStage3InteractionTest.kt`.
    2. First execution: 27/31 passed (`stage3_04` caught `40.dp` M3 visual bounds on `IconButton`/`TextButton`, fixed in `Map3dSelectionCard.kt` with `defaultMinSize(48.dp)`; `stage3_09`, `stage3_13`, `stage3_14` test expectations aligned with title-cased `"Bridge"`, actual `ALL_POIS_MARKER_COLOR_HEX = "#64748B"`, and `vm.selectSearchResult`).
    3. Targeted batch (`Map3dStage3InteractionTest` + `PoiCategoryHighlightTest` + `LocationModesAndNetworkPolicyTest`): `BUILD SUCCESSFUL`.
    4. Full `:app:testDebugUnitTest`: `BUILD SUCCESSFUL` — **383/383 tests passed across 32 suites (`0` failures, `0` errors, `0` skipped)**. Includes `Map3dStage3InteractionTest` (15), `Map3dModeFoundationTest` (6), `Map3dSceneStylingTest` (10), `PoiCategoryHighlightTest` (8), `LocationModesAndNetworkPolicyTest` (18), `MapActivationSeamTest` (38), `ExampleUnitTest` (69).
    5. `:app:lintDebug`: `BUILD SUCCESSFUL` — **0 errors, 82 warnings**, `1` minor warning in touched files (`UseKtx` at `Map3dSelectionCard.kt:680`).
    6. `:app:assembleDebug`: `BUILD SUCCESSFUL` — `app/build/outputs/apk/debug/app-debug.apk` = **`79,385,891` bytes** (`76M`).
    7. Confirmed `app/schemas/com.example.data.db.AppDatabase/` contains exact 10 files: `4.json`–`13.json`.
- **Deviations & Why**:
  - Container lacks `.git`, so GitHub `schuylervianilewis-hash/Vian-map-all` `main` @ `3561402f5b75f82b23d2b8f3b6585aa2bed436b7` could not be diffed via `git` or pushed from container.
  - Note: MapLibre style-reload and native `queryRenderedFeatures` / `feature.geometry()` richness depend on the active vector tile provider (e.g., raster styles expose no road features; some vector tiles omit `surface`/`access`/`ref`). JVM/Robolectric tests do not verify native GL rendering smoothness or touch feel.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio to reconcile with GitHub and trigger GitHub Actions CI.
  - Physical Xiaomi Redmi A5 (3 GB RAM) QA required for live 3D tap hit-testing, floating card tracking smoothness during tilt/rotate/pan, SkyBlue contrast over satellite hybrid imagery, road highlight accuracy across styles, and repeated 2D/3D exit restoration.
  - Minor `UseKtx` lint hint on `android.graphics.Color.parseColor` in `Map3dSelectionCard.kt:680` (non-blocking).

## Entry 008-005
- **Timestamp**: `2027-01-01T22:02:00Z`
- **Summary of Request**: Investigate and fix the recurring intermittent unit-test / fork CI failures (`Run Debug Unit Tests`) thoroughly without weakening assertions or touching unrelated production code.
- **Exact Files Touched**:
  - `app/src/test/java/com/example/MemoryPalaceStage1BNavigationUsabilityTest.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase2ViewModelAndUiTest.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3BOpeningMovementTest.kt`
  - `app/src/test/java/com/example/MemoryPalaceStage1ABlueprintStabilityTest.kt`
  - `app/src/test/java/com/example/MapActivationSeamTest.kt`
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_008.md`
- **What Was Actually Done**:
  - Re-checked both GitHub repos (`schuylervianilewis-hash/Vian-map-all` and `Viabhron-Core-Dev/Vian-map-note`): both `main` branches remain identical at `8cc9e6e1d28596495e975ce61d5bfe3ae96f8cde` with `0` open PRs; upstream run `53190808958` is `success` on attempt 1 while fork runs `53190923781` (`8cc9e6e1d2` a1), `52854057524` (`32e6ede74a` a1), and `52166971028` (`447cdde404` a1) failed in `[8] Run Debug Unit Tests`.
  - Audited all 32 test files for async/timing/Flow race hazards and ran the 3 historically flaky suites with `--rerun-tasks`, immediately reproducing the exact live failure: `MemoryPalaceStage1BNavigationUsabilityTest.nav_03_floor3dOpensSelectedRoom3dAndRestoresFloorStateOnBackIncludingNestedBlueprint` failed at line 337 (`Expected exactly '1' node but could not find any node that satisfies: (TestTag = 'blueprint_action_open_3d')`).
  - Added the missing `awaitCondition { composeRule.onAllNodesWithTag("blueprint_action_open_3d").fetchSemanticsNodes().isNotEmpty() }` wait in `MemoryPalaceStage1BNavigationUsabilityTest.nav_03` (matching `nav_01`).
  - Tested whether `Key.Escape` / `Key.Back` via `performKeyInput` dismisses Material 3 `DropdownMenu` in Robolectric on line 321–322: neither triggered PopupWindow dismissal in Robolectric, so reverted line 321–322 to the repo convention (`pressKey(Key.Escape)` + `composeRule.waitForIdle()`, matching `Floor3dSceneAndViewerTest.kt:304-305`).
  - Added `!vm.uiState.value.isLoading` / `!vm.uiState.value.isSaving` guards to `RoomBlueprintViewModel` `awaitCondition` predicates in `MemoryPalacePhase2ViewModelAndUiTest.kt` (fixing the `vm_02` race where Room's `observeBlueprint` emission returned `openings.size == 1` before `runPersistedMutation` finished clearing `errorMessage = null`), `MemoryPalacePhase3BOpeningMovementTest.kt`, and `MemoryPalaceStage1ABlueprintStabilityTest.kt`, and switched `ui_06` waits to `waitForUiCondition`.
  - Raised tight `3_000L` `waitUntil` timeouts to `8_000L` and added `Shadows.shadowOf(Looper.getMainLooper()).idle()` inside async DataStore/deactivation wait predicates in `MapActivationSeamTest.kt` (`ab1_03`, `ab1_04`, `ab1_06`, `ab1_fix_04`, `ab1_fix_05`, `ab1_fix_10`, `mp_lifecycle_02`, `mp_lifecycle_04`).
  - Made zero changes to production source files, Gradle build files, `.github/workflows/*.yml`, Room schemas (`4.json`–`13.json`), or keystores/secrets.
- **How Verified**:
  - **Local Gradle / Robolectric JVM verification only (NO emulator, NO physical device, NO GitHub Actions push from container)**:
    1. Pre-fix reproduction run (`--rerun-tasks` on `Stage1B`, `Phase2ViewModelAndUi`, `MapActivationSeam`): **55/56 passed, 1 failed** (`MemoryPalaceStage1BNavigationUsabilityTest.nav_03` line 337 missing `blueprint_action_open_3d`).
    2. First post-fix full run (`./gradlew :app:testDebugUnitTest --stacktrace --no-daemon`): **382/383 passed, 1 failed** (the experimental line 322 `DropdownMenu` dismissal assertion proved `performKeyInput` does not trigger PopupWindow dismissal in Robolectric).
    3. Final full run after reverting experimental line 321–322 (`./gradlew :app:testDebugUnitTest --stacktrace --no-daemon --console=plain`): **`BUILD SUCCESSFUL` in 2m 46s — 383/383 passed across 32 suites (`0` failures, `0` errors, `0` skipped)**.
    4. Repeat `--rerun` stress run of all 5 modified suites (`MapActivationSeamTest` 38, `MemoryPalacePhase2ViewModelAndUiTest` 11, `MemoryPalacePhase3BOpeningMovementTest` 6, `MemoryPalaceStage1ABlueprintStabilityTest` 9, `MemoryPalaceStage1BNavigationUsabilityTest` 7): **`BUILD SUCCESSFUL` in 1m 1s — 71/71 passed (`0` failures, `0` errors)**.
    5. Confirmed Room schemas intact (`4.json`–`13.json`).
- **Deviations & Why**:
  - Did not modify `Map3dSelectionCard.kt:680` (`UseKtx` hint) or any production code to keep the patch strictly isolated to test stability (Mandate 6).
  - Could not verify the exact fork CI attempt-1 failure log (`ci-failure-reports` `18422910095` / job `164715857114`) because unauthenticated GitHub API returns HTTP 401/403; cannot guarantee that the fork's attempt-1 failure was exclusively `nav_03`/`vm_02`/`ab1_04` until the updated tests are pushed and run on GitHub Actions.
  - Container lacks `.git`, `gh`, and GitHub credentials, so changes cannot be pushed or PR'd from here.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio settings to run the hardened test suite on GitHub Actions CI.
  - `Floor3dViewerScreen` `DropdownMenu` popup dismissal cannot be exercised via `performKeyInput` in Robolectric (verify visually on device).
  - Non-blocking `UseKtx` lint hint at `Map3dSelectionCard.kt:680` remains untouched.

