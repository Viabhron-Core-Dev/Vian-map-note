# Vian Maps Implementation Receipts (006)

> Continuation of `receipts/RECEIPTS_005.md` (capped at 464 lines to stay strictly under the 500-line limit). Strict 500-line cap enforced per file.

---

### Entry — 2026-12-16T22:59:30-08:00 (Stage 3A — Targeted Kotlin Compilation Fix & Audit)
* **Timestamp**: 2026-12-16T22:59:30-08:00
* **Requested**: Fix the Stage 3A Kotlin compilation error reported by GitHub Actions Run `#23` (`49985207689`) on `Viabhron-Core-Dev/Vian-map-note` `main` (`c6f626d3115ae10c34811d8ce9b3b36ca78cbb9d`) at `MemoryPalaceWorkspaceComponents.kt:1120` (`widthGridUnits`/`heightGridUnits` on `RoomBlueprintSummary`), audit all Stage 3A code/tests/wiring without expanding into Stage 3B/3C, verify compilation/tests/lint/APK build if possible, and report exact environment limits honestly.
* **Exact files touched**:
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceComponents.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3WorkspaceTest.kt`
  - `receipts/RECEIPTS_006.md` (created after `receipts/RECEIPTS_005.md` reached 464 lines)
* **What was actually done**:
  - Verified live GitHub `main` HEAD is `c6f626d3115ae10c34811d8ce9b3b36ca78cbb9d`; verified all 160 tracked blobs matched locally except `receipts/RECEIPTS_005.md` (local had only the preserved 10-line `2026-12-16T21:42:00-08:00` diagnostic entry); verified Room schema remained strictly at **v9** (`4.json`..`9.json` untouched).
  - Fixed `ExploreRoomRow` in `MemoryPalaceWorkspaceComponents.kt:1119-1124`: replaced invalid `summary.widthGridUnits` / `summary.heightGridUnits` with nullable `val dimensions = summary?.dimensions` guarded by `summary != null && summary.hasBlueprint && dimensions != null`, preserving wall/opening counts, layout/styling, `RoomBlueprintSummary`, and displaying `"Blueprint ready to initialize"` without inventing dimensions when uninitialized.
  - Audited all Stage 3A production files (`MemoryPalaceWorkspaceComponents.kt`, `MemoryPalaceWorkspaceViewModel.kt`, `MemoryPalaceHostScreen.kt`, `AppModalManager.kt`, `AppHostShell.kt`, `strings.xml`, `MemoryPalaceBlueprintModels.kt`, `MemoryPalaceBlueprintRepository.kt`, `MemoryPalaceRepository.kt`, `MemoryPalaceEntities.kt`, `MemoryPalaceBlueprintEntities.kt`) and tests (`MemoryPalacePhase3WorkspaceTest.kt`, `MapActivationSeamTest.kt`, `MemoryPalacePhase2ViewModelAndUiTest.kt`). Found and fixed a second genuine Stage 3A defect in `MemoryPalacePhase3WorkspaceTest.kt` (`mp3a_04`): test referenced non-existent tag `"blueprint_editor_canvas"` instead of `RoomBlueprintEditorScreen`'s actual `"blueprint_canvas"` tag (`RoomBlueprintEditorScreen.kt:722`), and added explicit assertions in `mp3a_04` verifying both `"14 × 10 ft · 0 walls · 0 openings"` (initialized room) and `"Blueprint ready to initialize"` (Phase 1 room without blueprint).
  - Left `BLUEPRINT.md` at the verified Phase 2 baseline (did not mark Stage 3A as verified; did not touch Stage 3B/3C, DB schema v9, Notes, Map, or Log Keeper).
* **How it was verified**:
  - **Not compiled / not unit tested / not linted / APK not assembled in this container**: Executed `env -u JAVA_TOOL_OPTIONS ./gradlew :app:compileDebugKotlin --console=plain` -> exited with `1` (`ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH`). Container is running `GOOGLE_RUNTIME=nodejs22` with no JDK or Android SDK, and no `.git` metadata / GitHub push credentials.
  - Workspace security scan confirmed zero `.keystore*`, `.jks`, `.p12`, `.env`, `.apk`, or `.aab` files outside `app/build/` and `.gradle/`.
* **Deviations from request**:
  - Could not execute `./gradlew :app:compileDebugKotlin`, `MemoryPalacePhase3WorkspaceTest`, `:app:testDebugUnitTest`, `:app:lintDebug`, or `:app:assembleDebug` locally due to absent JDK and Android SDK in this `nodejs22` container runtime; could not push to GitHub directly because `.git` and GitHub push auth are absent.
* **Known issues / follow-up**:
  - Export/push this updated workspace to GitHub via AI Studio settings to trigger GitHub Actions (`ubuntu-latest`, JDK 21) and confirm `:app:compileDebugKotlin`, `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebug` pass before running on-device QA or starting Stage 3B.

---

### Entry — 2026-12-17T05:30:25-08:00 — Dev Server Notice Diagnostic Check
* **Timestamp**: 2026-12-17T05:30:25-08:00
* **Requested**: Investigate `"The dev server didn't start, please fix it"`.
* **Exact files touched**: `receipts/RECEIPTS_006.md` (this log entry only; zero application, build, or config files modified).
* **What was actually done**: Checked running processes, environment variables (`GOOGLE_RUNTIME=nodejs22`, `DEFAULT_APP_PORT=3000`), and root workspace files. Confirmed this is a native Android Kotlin/Compose project (`app/build.gradle.kts`, no `package.json` or web server on port `3000`), while `control-plane-api` expects `--default-app-port=3000` inside the `nodejs22` container. Did not add a dummy web server and did not alter any Android source/Stage 3A files.
* **How it was verified**: Process/environment inspection (`ps aux`, `env`, `ls -la`) and security scan confirming zero `.keystore*`, `.jks`, `.p12`, `.env`, or stray `.apk`/`.aab` files outside `app/build/` and `.gradle/`. No Gradle build or tests run because JDK/Android SDK are absent in `nodejs22`.
* **Deviations from request**: None — no web dev server exists in a native Android project.
* **Known issues / follow-up**: Stage 3A fixes (`MemoryPalaceWorkspaceComponents.kt`, `MemoryPalacePhase3WorkspaceTest.kt`) remain in place and ready to export/push to GitHub for GitHub Actions CI verification.

---

### Entry — 2026-12-17T05:50:00-08:00 (Stage 3A — Diagnose and Fix Two CI Test Failures)
* **Timestamp**: 2026-12-17T05:50:00-08:00
* **Requested**: Diagnose and fix the two Stage 3A unit test failures (`mp3a_02_centralPlusMenuListsExactFourOrderedItemsAndValidatesCreation` at line 169 and `mp3a_03_exploreDisplaysHierarchyStandaloneRoomsAndTogglesWithoutReload` at line 259) reported by GitHub Actions Run `#24` (`50020880159`) on `Viabhron-Core-Dev/Vian-map-note` `main` (`24cbfd59c77b856adf4ee60988ba10181dea8096`) without weakening coverage, changing intended functionality, or starting Stage 3B/3C. Note: `receipts/RECEIPTS_005.md` remained capped at 464 lines under the strict 500-line cap and rolled over to `receipts/RECEIPTS_006.md`.
* **Exact files touched**:
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceComponents.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3WorkspaceTest.kt`
  - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - Verified live GitHub `main` HEAD `24cbfd59c77b856adf4ee60988ba10181dea8096` matched all 161 tracked blobs locally with only the pre-existing `2026-12-17T05:30:25-08:00` diagnostic entry in `receipts/RECEIPTS_006.md` (preserved). Verified Room schema remained strictly at **v9** (`4.json`..`9.json` untouched).
  - Diagnosed `mp3a_02`: Under Robolectric's default `320dp × 470dp` viewport, `MemoryPalacePlusMenuDialog`'s `AlertDialog` wrapped `"Add to Memory Palace"` to 2 lines and each 2-line subtitle card expanded to ~`80dp` (`~350–366dp` total inside a non-scrollable `Column`) inside a ~`222dp` `text` slot, clipping `mp_plus_add_room` past the dialog bottom (`boundsInRoot()` returning `Rect.Zero` -> `roomTop == 0f`, failing `floorTop < roomTop`). Fixed `MemoryPalacePlusMenuDialog` in `MemoryPalaceWorkspaceComponents.kt` by keeping the strict 4-item order (`AREA`, `BUILDING`, `FLOOR`, `ROOM`), adding `Modifier.verticalScroll(rememberScrollState())`, using a single-line `18.sp` title, `48.dp` minimum card height with compact padding (`horizontal = 12.dp, vertical = 7.dp`), and single-line `11.sp` subtitles (`216.dp` total card stack, fitting unclipped inside compact dialogs). Strengthened `mp3a_02` with explicit `.assertIsDisplayed()` checks on all four menu cards alongside strict top-to-bottom assertions and `.performScrollTo()` on `mp_create_error_text`.
  - Diagnosed `mp3a_03`: `MemoryPalaceExploreContent` wrapped an entire Area subtree (`Area` + all `Building`s + `Floor`s + `Room`s) inside a single `LazyColumn` `item(key = "area_...")`, while `HierarchyContainerRow` and `ExploreRoomRow` applied `.padding(top = 10.dp, bottom = 10.dp)` before `.heightIn(min = 52.dp / 58.dp)` (inflating rows to `>= 72dp–78dp` and pushing the expanded nested Room below the `LazyColumn` viewport without scrolling). Flattened `Explore` hierarchy rendering into individual `LazyListScope` items (`exploreAreaItems`, `exploreBuildingItems`, `exploreFloorItems`, `exploreRoomRow`), fixed `.heightIn(min = ...)` before `.padding(...)` and tightened tree indent to `12.dp` per level while keeping all `testTag`s and visual cues intact, and updated `mp3a_03` to scroll `mp_explore_tree` via `performScrollToNode` to newly revealed Building/Floor/Room rows before `assertIsDisplayed()`.
  - Left `BLUEPRINT.md` at the verified Phase 2 baseline (did not mark Stage 3A verified; did not touch Stage 3B/3C, DB schema v9, Notes, Map, or Log Keeper).
* **How it was verified**:
  - **Not compiled / not unit tested / not linted / APK not assembled locally**: Attempted `env -u JAVA_TOOL_OPTIONS ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --tests com.example.MemoryPalacePhase3WorkspaceTest --console=plain` -> exited `1` (`ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH`; container runtime `GOOGLE_RUNTIME=nodejs22` lacks JDK and Android SDK, and lacks `.git` / GitHub push auth).
  - Workspace security scan confirmed zero `.keystore*`, `.jks`, `.p12`, `.env`, or stray `.apk`/`.aab` files outside `app/build/` and `.gradle/`.
* **Deviations from request**:
  - Recorded receipt in `receipts/RECEIPTS_006.md` rather than `receipts/RECEIPTS_005.md` because `RECEIPTS_005.md` was already capped at 464 lines under the 500-line receipt limit. Could not run `:app:compileDebugKotlin`, `:app:testDebugUnitTest`, `:app:lintDebug`, or `:app:assembleDebug` locally due to absent JDK/Android SDK in the `nodejs22` container runtime.
* **Known issues / follow-up**:
  - Push/export updated files (`MemoryPalaceWorkspaceComponents.kt`, `MemoryPalacePhase3WorkspaceTest.kt`, `receipts/RECEIPTS_006.md`) to `Viabhron-Core-Dev/Vian-map-note` `main` to trigger GitHub Actions and verify `:app:compileDebugKotlin`, `:app:testDebugUnitTest` (all 257+ tests passing), `:app:lintDebug`, and `:app:assembleDebug` APK generation before marking Stage 3A complete or beginning Stage 3B.

---

### Entry — 2026-12-17T08:59:30-08:00 — Dev Server Notice Diagnostic Check
* **Timestamp**: 2026-12-17T08:59:30-08:00
* **Requested**: Fix `"The dev server didn't start, please fix it"`.
* **Exact files touched**: `receipts/RECEIPTS_006.md` (this log entry only; zero application, build, or config files modified).
* **What was actually done**: Verified running processes (`control-plane-api --default-app-port=3000`, `nginx`, `GOOGLE_RUNTIME=nodejs22`) and root workspace structure (`app/build.gradle.kts`, no `package.json`). Confirmed no Node web dev server exists in this native Android Kotlin/Compose project and left source/build files untouched rather than adding a dummy port-3000 web server.
* **How it was verified**: Process, environment, directory, and security inspection confirming zero `.keystore*`, `.jks`, `.p12`, `.env`, or stray `.apk`/`.aab` files outside `app/build/` and `.gradle/`. No Gradle tasks executed because JDK/Android SDK are absent in `nodejs22`.
* **Deviations from request**: None — no web dev server belongs in a native Android project.
* **Known issues / follow-up**: Stage 3A CI fixes (`MemoryPalaceWorkspaceComponents.kt`, `MemoryPalacePhase3WorkspaceTest.kt`, `receipts/RECEIPTS_006.md`) remain ready to export/push to `Viabhron-Core-Dev/Vian-map-note` `main` for GitHub Actions CI verification.

---

### Entry — 2026-12-17T09:12:00-08:00 (Stage 3A — Fix Explore Room LazyColumn Semantics Lookup in `mp3a_03` / Run #25)
* **Timestamp**: 2026-12-17T09:12:00-08:00
* **Requested**: Diagnose and fix the single remaining Stage 3A unit test failure (`mp3a_03_exploreDisplaysHierarchyStandaloneRoomsAndTogglesWithoutReload` failing at test line 266 waiting for `mp_room_node_$nestedRoomId`) reported by GitHub Actions Run `#25` (`50107470889`) on `Viabhron-Core-Dev/Vian-map-note` `main` (`5e4e79ce3a65ae7f1b439b5744c29e89b6274791` / current HEAD `f95e3e11bd211a25bf31404bd6db5ed913d486f1`), run the full required verification sequence if possible, preserve `mp3a_02` and all Stage 3A functionality without Stage 3B/3C or DB changes, and report honestly. Note: logged in `receipts/RECEIPTS_006.md` rather than `receipts/RECEIPTS_005.md` because `RECEIPTS_005.md` is already capped at 464 lines under the 500-line per-file limit.
* **Exact files touched**:
  - `app/src/test/java/com/example/MemoryPalacePhase3WorkspaceTest.kt`
  - `receipts/RECEIPTS_006.md`
* **Why the previous implementation failed (Root Cause)**:
  - Audited the full data and UI path (`MemoryPalaceBlueprintRepository.createRoomWithBlueprint` -> `MemoryPalaceEntities` DAOs -> `MemoryPalaceRepository.observeActiveHierarchy` -> `MemoryPalaceWorkspaceViewModel.toggleFloorExpanded` -> `MemoryPalaceHostScreen` -> `MemoryPalaceExploreContent` -> `exploreFloorItems` -> `ExploreRoomRow`). Confirmed Room **v9** schema, repositories, ViewModel, and `LazyColumn` item emission/keys are sound (`Room` is properly under `FloorNode.rooms` and `floor.id` enters `expandedFloorIds`).
  - Under Robolectric's default `320dp × 470dp` (`@Config(sdk = [36])`) viewport with `Scaffold(contentWindowInsets = WindowInsets.safeDrawing)`, `TopAppBar`, `MemoryPalaceFiveSlotBottomBar`, and Material 3 `TextButton("Focus")` (`48.dp` min interactive height + `8.dp` top/bottom row padding = `64.75.dp` per `HierarchyContainerRow`), `explore_summary_strip` (`~58.5.dp`) + `Area` (`64.75.dp`) + `Building` (`64.75.dp`) + `Floor` (`64.75.dp`) total `~252.75.dp`, exceeding the `~250.dp` `LazyColumn` viewport.
  - Before `5e4e79c` (`24cbfd5`), `ExploreAreaBranch` wrapped the whole subtree inside one `LazyColumn` `item`, so `mp_room_node_$nestedRoomId` was eagerly composed off-screen (semantics existed, `assertIsDisplayed()` failed). After `5e4e79c` flattened `Explore` into individual virtualized `LazyListScope` items (`exploreFloorItems` emitting `items(floorNode.rooms, key = { "room_${it.id}" })`), `LazyColumn` properly deferred composing `room_$nestedRoomId` because it fell below the `~250.dp` viewport after Floor expansion. `mp3a_03` line 266 then called `waitForUiCondition { onAllNodesWithTag("mp_room_node_$nestedRoomId").fetchSemanticsNodes().isNotEmpty() }` **before** calling `performScrollToNode(...)`, causing a catch-22 timeout because a virtualized off-screen `LazyColumn` item does not enter the semantics tree until scrolled into view.
* **Fix details**:
  - Preserved `MemoryPalaceWorkspaceComponents.kt` untouched (preserving both the passing `mp3a_02` Plus menu fix and flattened `LazyColumn` hierarchy virtualization/keys).
  - Updated `mp3a_03` in `app/src/test/java/com/example/MemoryPalacePhase3WorkspaceTest.kt` to wait for `"Collapse Ground Floor"` content description (confirming Floor expansion recomposition without arbitrary sleeps) before calling `composeRule.onNodeWithTag("mp_explore_tree").performScrollToNode(hasTestTag("mp_room_node_$nestedRoomId"))` and `assertIsDisplayed()`, and applied the same `LazyColumn`-safe wait+scroll+`assertIsDisplayed()` sequence after Settings `Expand All` -> Explore.
* **Tests & commands executed / How it was verified**:
  - **Not compiled / not unit tested / not linted / APK not assembled locally**: Attempted the required Gradle sequence (`:app:testDebugUnitTest --tests com.example.MemoryPalacePhase3WorkspaceTest.mp3a_03_exploreDisplaysHierarchyStandaloneRoomsAndTogglesWithoutReload`, `MemoryPalacePhase3WorkspaceTest`, `MapActivationSeamTest`, `NotesStage1Test`, `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug`) -> exited with `ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH` because this container runs `GOOGLE_RUNTIME=nodejs22` with no JDK, Android SDK, `.git`, or GitHub push credentials.
  - Workspace security scan confirmed zero `.keystore*`, `.jks`, `.p12`, `.env`, or stray `.apk`/`.aab` files outside `app/build/` and `.gradle/`.
* **Deviations from request**:
  - Could not execute the Gradle test/lint/APK sequence or `git commit`/`git push` directly from this `nodejs22` container (no JDK, Android SDK, `.git`, or push auth). Logged receipt in `receipts/RECEIPTS_006.md` instead of `receipts/RECEIPTS_005.md` to obey the strict 500-line per-file cap.
* **Known issues / follow-up**:
  - Stage 3A remains **BLOCKED** until `app/src/test/java/com/example/MemoryPalacePhase3WorkspaceTest.kt` and `receipts/RECEIPTS_006.md` are exported/pushed to `Viabhron-Core-Dev/Vian-map-note` `main` and GitHub Actions verifies all tests (`mp3a_01`–`mp3a_05`, `MapActivationSeamTest`, `NotesStage1Test`, full `:app:testDebugUnitTest`), `:app:lintDebug`, `:app:assembleDebug`, and debug APK artifact upload.

---

### Entry — 2026-12-17T12:14:01-08:00 — Dev Server Notice Diagnostic Check
* **Timestamp**: 2026-12-17T12:14:01-08:00
* **Requested**: Fix `"The dev server didn't start, please fix it"`.
* **Exact files touched**: `receipts/RECEIPTS_006.md` (this log entry only; zero application, build, or config files modified).
* **What was actually done**: Verified running container processes (`control-plane-api --default-app-port=3000`, `nginx`, `GOOGLE_RUNTIME=nodejs22`) and root workspace structure (`app/build.gradle.kts`, `settings.gradle.kts`, `gradlew`, no `package.json`). Confirmed this is a native Android Kotlin/Compose project that builds APKs via GitHub Actions rather than running a Node web dev server on port `3000`; left all Stage 3A source/test/build files untouched rather than introducing a dummy web server.
* **How it was verified**: Process, environment, directory, and security inspection confirming zero `.keystore*`, `.jks`, `.p12`, `.env`, or stray `.apk`/`.aab` files outside `app/build/` and `.gradle/`. No Gradle tasks executed because JDK/Android SDK are absent in `nodejs22`.
* **Deviations from request**: None — no web dev server exists in a native Android project.
* **Known issues / follow-up**: Unpushed Stage 3A Run #25 fix (`app/src/test/java/com/example/MemoryPalacePhase3WorkspaceTest.kt` and `receipts/RECEIPTS_006.md`) remains ready in the workspace to export/push to `Viabhron-Core-Dev/Vian-map-note` `main` for GitHub Actions CI verification.



---

### Entry — 2026-12-17T14:12:30-08:00 (Stage 3B.1 — Opening Movement Along Owning Walls; Held at Verification Gate Before 3B.2)
* **Timestamp**: 2026-12-17T14:12:30-08:00
* **Requested**: Implement **Memory Palace Phase 3B — Stage 3B.1 (Opening Movement along owning walls)** on `Viabhron-Core-Dev/Vian-map-note` `main` (verified baseline `09d3152fb8e17266d809766ba13d3a6ff99eadc8`) without starting Stage 3B.2 until Stage 3B.1 passes its focused tests, without starting Stage 3C or altering Stage 3A Home UI / Room DB schema v9 / unrelated subsystems.
* **Exact files touched**:
  - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintGeometry.kt`
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintViewModel.kt`
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintEditorScreen.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3BOpeningMovementTest.kt` (new)
  - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - **Preflight**: Verified live GitHub `main` HEAD is `09d3152fb8e17266d809766ba13d3a6ff99eadc8`; verified all tracked source, test, schema (`4.json`..`9.json` at DB v9), and config files matched `09d3152` identically except preserved local diagnostic entries in `receipts/RECEIPTS_006.md`.
  - **Geometry & Validation (`MemoryPalaceBlueprintGeometry.kt`)**: Added `computeViewportTransform(...)` (shared by `BlueprintInteractiveCanvas` and tests); added `projectPointOntoWallInchesUnclamped(...)` (refactored `projectPointOntoWallInches` to coerce it) so out-of-bounds drags are detected and rejected instead of silently clamped; added `snapOffsetToWholeInches(...)` (`floor(raw + 0.5).toInt()`), `computeMovedOpeningOffsetInches(...)` preserving pointer grab point, `canStartDraggingSelectedOpening(...)` requiring the nearest hit opening to equal `selectedOpeningId`, and `validateOpeningMove(...)` enforcing owning wall attachment, wall bounds `[0, maxUsableWallLengthInches - widthInches]`, preserved width, and non-overlap with sibling doors/windows.
  - **ViewModel (`RoomBlueprintViewModel.kt`)**: Added `OpeningDragPreviewState` and `RoomBlueprintUiState.openingDragPreview`; added private `ActiveOpeningDragSession` cleared across `loadRoom`, `selectTool`, `clearSelection`, `selectWall`, `selectOpening`, `undo`, `redo`, drag end, and drag cancel; implemented `onOpeningDragStart`, `onOpeningDragMove` (in-memory preview + live validation with zero DB writes during drag), `onOpeningDragEnd`, `onOpeningDragCancel`, and `moveOpening(openingId, newOffsetInches)` (validates, logs `BLUEPRINT_SAVE_FAILED` and surfaces `errorMessage` without DB write or Undo entry on rejection, skips unchanged offsets as no-op, commits valid moves as a single persisted `OPENING_MOVE` / `OPENING_MOVED` operation with one Undo/Redo snapshot).
  - **Canvas, Gesture Arbitration & UI (`RoomBlueprintEditorScreen.kt`)**: Wired drag callbacks and `openingDragPreview` into `RoomBlueprintEditorScreen`, `BlueprintToolbarStrip`, `BlueprintInteractiveCanvas`, `drawWallWithOpenings`, and `BlueprintBottomInspectorBar`. Implemented `BlueprintPointerGestureMode` (`UNDECIDED`, `OPENING_DRAG`, `WALL_DRAG`, `CANVAS_PAN`, `IGNORED_DRAG`, `MULTI_TOUCH`) in `awaitEachGesture` so single-finger drags touching the already-selected opening move it along its wall without panning the canvas, touching empty canvas or unselected openings pans in Select mode, multi-touch pinch cancels any active drag and zooms cleanly, and Wall/Door/Window tools keep existing behavior. Updated `drawWallWithOpenings` to render valid drag previews seamlessly splitting the wall and to keep invalid targets at the opening's original valid position while rendering an `IndicatorAlert` dashed preview overlay. Preserved all existing inspector buttons/tags and added `blueprint_selected_opening_move_hint`.
  - **Focused Stage 3B.1 Tests (`MemoryPalacePhase3BOpeningMovementTest.kt`)**: Added 4 test suites (`mp3b1_01`–`mp3b1_04`) covering geometry snapping, horizontal/vertical/diagonal wall bounds, orthogonal projection, sibling overlap & short-wall rejection, `canStartDraggingSelectedOpening`, Compose UI tap-select + drag movement + canvas pan/pinch arbitration + drag-to-pinch cancellation, invalid drag error banner & unchanged DB/Undo preservation + wall tap/drag regression check, and multi-step drag -> single-step Undo/Redo + Room disk DB close/reopen persistence + diagnostic stages.
  - **Strict Gate Compliance**: Intentionally did **not** start Stage 3B.2 (continuous wall drawing), Stage 3C, or mark `BLUEPRINT.md` verified.
* **How it was verified**:
  - **Not compiled / not unit tested / not linted / APK not assembled locally**: Executed `env -u JAVA_TOOL_OPTIONS ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --tests "com.example.MemoryPalacePhase3BOpeningMovementTest" --console=plain` -> exited `1` (`ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH`). Container runs `GOOGLE_RUNTIME=nodejs22` without JDK, Android SDK, `.git`, or GitHub push auth.
  - Security scan confirmed zero `.keystore*`, `.jks`, `.p12`, `.env`, or stray `.apk`/`.aab` files outside `app/build/` and `.gradle/`, and zero hardcoded signing passwords or credentials in modified files or `.env.example`.
* **Deviations from request**:
  - Could not execute Stage 3B.1 unit tests or Gradle compilation locally because JDK/Android SDK are absent in this container; per the mandatory Stage 3B.1 verification gate (*"Only proceed to 3B.2 after 3B.1 passes its focused tests"*), execution paused after Stage 3B.1 pending GitHub Actions verification.
* **Known issues / follow-up**:
  - Export/push this workspace to `Viabhron-Core-Dev/Vian-map-note` `main` via AI Studio settings to run GitHub Actions (`.github/workflows/build-debug-apk.yml`) and verify `:app:compileDebugKotlin`, `MemoryPalacePhase3BOpeningMovementTest`, full `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebug` pass before beginning Stage 3B.2.

---

### Entry — 2026-12-18T05:54:30-08:00 (Stage 3B.1 — CI Failure Repair for Run #28; Still Held Before Stage 3B.2)
* **Timestamp**: 2026-12-18T05:54:30-08:00
* **Requested**: Investigate and repair the two CI failures reported by GitHub Actions Run `#28` (`50174328560`) on `Viabhron-Core-Dev/Vian-map-note` `main` (`757241d3d6fa0cd18b4189f1d0877a3d87f1ffb0`): Failure A (`MemoryPalacePhase3BOpeningMovementTest.mp3b1_02_composeSelectAndDragOpeningMovesWithoutPanningAndPreservesPanPinchArbitration` timeout at line `311`) and Failure B (`MemoryPalacePhase2ViewModelAndUiTest.ui_06_pickerLogsBlueprintEditorEnteredAndExitedDiagnostics` Room closed connection pool exception in `tearDown()`), without starting Stage 3B.2, without weakening tests/assertions, and without updating `BLUEPRINT.md` to claim verification until CI passes.
* **Exact files touched**:
  - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintGeometry.kt`
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintEditorScreen.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3BOpeningMovementTest.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase2ViewModelAndUiTest.kt`
  - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - **Preflight & CI Artifact Inspection**: Confirmed live GitHub `main` HEAD `757241d3d6fa0cd18b4189f1d0877a3d87f1ffb0` matched all tracked local blobs identically (`0` local drifts). Downloaded and extracted Run `#28` CI failure reports to `/tmp/run28_reports/` (deleted before completion) to inspect exact stack traces for both failures (`261` tests run, `2` failed, `0` skipped; `:app:compileDebugKotlin` passed; lint/APK skipped).
  - **Failure A Root Cause & Fix (`mp3b1_02` line `311`)**: `RoomBlueprintEditorScreen.kt` (`hitThresholdGridAtDown` and `thresholdGrid`) computed `max(0.45, (26.dp.toPx() / pixelsPerGridUnit).toDouble())` with no upper cap. On compact viewports (Robolectric `320dp × 470dp` `@Config(sdk = [36])` with top bar + toolbar + two-line opening inspector bar shrinking `canvasHeightPx` / `pixelsPerGridUnit`), zoomed-out viewports (`0.5x`), or larger rooms, the world-space hit threshold ballooned past `3.0` grid units, causing empty-canvas pan at `(6.0, 2.0)` to falsely match the selected Door at `(4..6, 5.0)` and enter `OPENING_DRAG` instead of `CANVAS_PAN` (where dragging `+18 in` overlapped the sibling Window `72..108 in`, got rejected, and left `viewportPanX == 0f`). Added `MemoryPalaceBlueprintGeometry.computeCanvasHitThresholdGridUnits(hitTargetPx, pixelsPerGridUnit, minGridUnits = 0.45, maxGridUnits = 0.95)`, wired both hit-test sites in `RoomBlueprintEditorScreen.kt` to it (removing unused `kotlin.math.max`), set `touchSlopPx` to standard Android `8.dp.toPx()` (down from `10.dp.toPx()`), and added low-scale/high-zoom regression assertions in `mp3b1_01` while keeping all `mp3b1_02`..`mp3b1_04` assertions intact.
  - **Failure B Root Cause & Fix (`ui_06` teardown crash)**: In `MemoryPalacePhase2ViewModelAndUiTest`, JUnit `@After tearDown()` ran *inside* `AndroidComposeTestRule`'s `withDisposableContent` / `withTestCoroutines` before Compose disposed `MemoryPalaceBlueprintPickerHost`. In `ui_06`, pressing `blueprint_editor_back_button` flipped `activeRoomId = null`, restarting `repository.observeRoomBlueprintSummaries().collectAsState(initial = emptyList())`, and `ui_06` returned as soon as `blueprint_picker_root` rendered (`emptyList()` frame) while `observeActiveRoomBlueprintSummaries$lambda$6` was still running on Room's query executor; `@After` then called `db.close()`, triggering `IllegalStateException: Cannot perform this operation because the connection pool has been closed.` inside `withTestCoroutines`. Fixed by wrapping `composeRule` in JUnit `RuleChain.outerRule(dbCleanupRule).around(composeRule)` (so `db.close()` runs strictly *after* Compose disposes active Flow collectors and exits `withTestCoroutines`) in both `MemoryPalacePhase2ViewModelAndUiTest` and `MemoryPalacePhase3BOpeningMovementTest`, and updating `ui_06` to wait until both `blueprint_picker_root` and `blueprint_picker_item_${room.roomId}` are displayed before finishing.
  - **Scope & Blueprint Discipline**: Left `BLUEPRINT.md` unchanged (not marking Stage 3B.1 verified yet) and did **not** start Stage 3B.2.
* **How it was verified**:
  - **Not compiled / not unit tested / not linted / APK not assembled locally**: Executed `env -u JAVA_TOOL_OPTIONS ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --tests "com.example.MemoryPalacePhase3BOpeningMovementTest" --tests "com.example.MemoryPalacePhase2ViewModelAndUiTest" --console=plain` -> exited `1` (`ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH`). Container runs `GOOGLE_RUNTIME=nodejs22` with no JDK, Android SDK, `.git`, or GitHub push credentials.
  - Workspace security scan passed cleanly (zero `.keystore*`, `.jks`, `.p12`, `.env`, `local.properties`, or stray `.apk`/`.aab` files outside `.gradle/` and `app/build/`); `/tmp/run28_reports` temporary download removed.
* **Deviations from request**:
  - Could not execute `:app:compileDebugKotlin`, `MemoryPalacePhase3BOpeningMovementTest`, `MemoryPalacePhase2ViewModelAndUiTest`, full `:app:testDebugUnitTest`, `:app:lintDebug`, or `:app:assembleDebug` locally because JDK/Android SDK are absent in this container; could not push directly to GitHub because `.git` and push auth are absent.
* **Known issues / follow-up**:
  - Export/push this updated workspace to `Viabhron-Core-Dev/Vian-map-note` `main` via AI Studio settings to trigger GitHub Actions and verify `:app:compileDebugKotlin`, `MemoryPalacePhase3BOpeningMovementTest`, `MemoryPalacePhase2ViewModelAndUiTest`, full `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebug` all pass before updating `BLUEPRINT.md` or starting Stage 3B.2.

