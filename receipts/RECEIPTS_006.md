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

---

### Entry — 2026-12-19T12:00:30-08:00 (Stage 3B.1 — Run #29 CI Repair; Held Before Stage 3B.2)
* **Timestamp**: 2026-12-19T12:00:30-08:00
* **Requested**: Repair the single remaining Stage 3B.1 CI failure in GitHub Actions Run `#29` (retried attempt 2, run ID `50376832268`) on `Viabhron-Core-Dev/Vian-map-note` `main` (`0f871b5cf475ad1c9a6d45985319c3e7428a84fd`) in `MemoryPalacePhase3BOpeningMovementTest.mp3b1_02_composeSelectAndDragOpeningMovesWithoutPanningAndPreservesPanPinchArbitration`, without starting Stage 3B.2 or Stage 3C, without weakening assertions/timeouts, and without updating `BLUEPRINT.md` until CI passes.
* **Exact files touched**:
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintEditorScreen.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3BOpeningMovementTest.kt`
  - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - **Preflight & Discrepancy Resolved**: Confirmed live GitHub `main` HEAD `0f871b5cf475ad1c9a6d45985319c3e7428a84fd` matched all 162 tracked workspace blobs identically. Extracted Run `#29` CI HTML failure report (temporary `/tmp/run29_reports` and `/tmp/run29_reports.zip` deleted before completion). Confirmed `261` tests executed, `260` passed, `1` failed (`ui_06` teardown crash from Run `#28` is resolved). **Discrepancy noted**: the prompt stated line `375` was the pinch await (`vm.uiState.value.viewportZoom > 1.05f`), whereas the actual Run `#29` Gradle report and `0f871b5` source confirm line `375` was **Step 4c (`drag_window_to_60in`, `winStart (8.5, 5.0) -> winEnd (7.5, 5.0)`)**, while `viewportZoom > 1.05f` sat at line `399` (now line `438` after diagnostics).
  - **Root Cause 1 — Compact Viewport Canvas Compression (`RoomBlueprintEditorScreen.kt`)**: `Type.kt` sets `bodyLarge` to `lineHeight = 24.sp, letterSpacing = 0.5.sp`, so `11.sp`/`12.sp` texts in `TopAppBar`, `BlueprintToolbarStrip`, and `BlueprintBottomInspectorBar` without explicit `lineHeight`/`letterSpacing` inflated to `24.sp` per line. On Robolectric's `320dp × 470dp` viewport, chrome squeezed `blueprint_canvas` height to `~118–142dp` (`ppu ≈ 4.8–7.0 px/gridUnit` for a `12 × 10` room), making the `1.0` grid-unit drag in Step 4c (and `f0Start -> f0Step` in the pinch block) `<= 8.dp` `touchSlopPx` so `gestureMode` stayed `UNDECIDED`. Fixed by adding explicit compact `lineHeight` and `letterSpacing = 0.sp` to `TopAppBar` title/subtitle (`20.sp`/`14.sp`), `BlueprintToolbarStrip` hint/saving/status (`14.sp`), and `BlueprintBottomInspectorBar` summaries/hints/footer (`16.sp`/`14.sp`).
  - **Root Cause 2 — Multi-Touch / Pan Viewport Baseline & Centroid Guards (`RoomBlueprintEditorScreen.kt`)**: Added gesture-scoped `hasViewportBaseline`, `gestureZoom`, `gesturePanX`, and `gesturePanY` inside `awaitEachGesture` so back-to-back `MULTI_TOUCH` and `CANVAS_PAN` events compound instead of overwriting prior deltas with a stale `latestUiState` snapshot before recomposition. Reset `hasViewportBaseline = false` when entering `MULTI_TOUCH` (including from `OPENING_DRAG` after `onOpeningDragCancel()`). Added finite checks (`zoomChange.isFinite()`, `panChange.x/y.isFinite()`, `centroid != Offset.Unspecified && centroid.x/y.isFinite()`) to prevent `NaN` pan propagation.
  - **Regression Tests & Diagnostics (`MemoryPalacePhase3BOpeningMovementTest.kt`)**: Added `label` and `details` diagnostics to `awaitCondition` (keeping the exact `5_000L` timeout and assertions unchanged) plus `formatViewportDiagnostics`, annotated all `mp3b1_02` awaits with stage labels, and added `mp3b1_05_activeOpeningDragTransitionsToTwoFingerPinchAndPanWithoutCommittingMove` covering mid-drag cancellation by a second finger, simultaneous spread+pan without DB write or Undo entry, and back-to-back sequential multi-touch move compounding (`viewportZoom >= 1.8f`). Removed eager `fetchSemanticsNode()` calls inside `performTouchInput` assertion messages in `mp3b1_05` to avoid mid-gesture semantics queries (replaced with direct `vm.uiState.value` fields).
  - **Scope Discipline**: Did not start Stage 3B.2 or Stage 3C; did not modify Stage 3A Home UI, Room DB schema v9, or `BLUEPRINT.md`.
* **How it was verified**:
  - **Not compiled / not unit tested / not linted / APK not assembled locally**: Executed `env -u JAVA_TOOL_OPTIONS ./gradlew :app:testDebugUnitTest --tests "com.example.MemoryPalacePhase3BOpeningMovementTest" --console=plain` -> exited with `ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH.` (container has no JDK, Android SDK, `.git`, or GitHub push credentials).
  - Temporary files `/tmp/run29_reports` and `/tmp/run29_reports.zip` confirmed deleted.
  - Security scan confirmed clean (only `./.env.example` matched outside `.gradle`, `app/build`, `build`, and `node_modules`; zero `.keystore`, `.jks`, `.p12`, `.env`, `local.properties`, `.apk`, or `.aab` files). Confirmed `NO_GIT` (no `.git` directory or push credentials in container).
* **Deviations from request**:
  - Addressed the actual Run `#29` line `375` failure (`drag_window_to_60in`) alongside the real multi-touch/pinch compounding and centroid finiteness defects. Could not run Gradle compilation/tests/lint/APK assembly or `git push` directly from this container.
* **Known issues / follow-up**:
  - Export/push the workspace to `Viabhron-Core-Dev/Vian-map-note` `main` and check GitHub Actions separately for focused tests (`MemoryPalacePhase3BOpeningMovementTest`), full `:app:testDebugUnitTest`, `:app:compileDebugKotlin`, `:app:lintDebug`, `:app:assembleDebug`, and debug APK artifact upload. Keep Stage 3B.2 held until CI passes.

---

### Entry — 2026-12-20T10:47:00-08:00 (Stage 3B.1 — Run #30 Repair: Scale-Aware Selected-Opening Slop & Pointer Continuity; Held Pending CI)
* **Timestamp**: 2026-12-20T10:47:00-08:00
* **Requested**: Implement the approved Stage 3B.1 repair plan for the two Run `#30` (`50589518765`) CI failures on `Viabhron-Core-Dev/Vian-map-note` `main` (`11c2bd31a6b347cd8e976d9fb51e358670014fe8`): Failure A (`mp3b1_02_composeSelectAndDragOpeningMovesWithoutPanningAndPreservesPanPinchArbitration` at `drag_window_to_60in`, `canvas=320x150, ppu=7.8`) and Failure B (`mp3b1_05_activeOpeningDragTransitionsToTwoFingerPinchAndPanWithoutCommittingMove` line `690`), without responsive canvas padding changes, without modifying `WALL_DRAG` multi-touch handling, without starting Stage 3B.2/3C, and without updating `BLUEPRINT.md` until GitHub Actions passes.
* **Exact files touched**:
  - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintGeometry.kt`
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintEditorScreen.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3BOpeningMovementTest.kt`
  - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - **Geometry (`MemoryPalaceBlueprintGeometry.kt`)**: Added constants `MIN_OPENING_DRAG_SUPPORTED_PPU = 4.0f`, `OPENING_DRAG_FALLBACK_BASE_TOUCH_SLOP_PX = 8.0f`, `OPENING_DRAG_MIN_SLOP_PX = 2.0f`, and `OPENING_DRAG_GRID_SLOP_FRACTION = 0.6f`, plus `computeOpeningDragTouchSlopPx(baseTouchSlopPx, pixelsPerGridUnit)`. Guarantees 1-ft drags clear `totalDist > slop` across all supported scales down to `4.0 px/gridUnit` (including `7.8 px/gridUnit` -> `4.68 px` and `4.0 px/gridUnit` -> `2.4 px`), reaches full `24 px` on `xxhdpi` at `ppu >= 40.0` (`12.0 px` at `ppu = 20.0`), and handles invalid `baseTouchSlopPx` (`NaN`, `Infinity`, `<= 0` -> `8.0f` fallback base, never `0f`) and invalid `pixelsPerGridUnit` (`NaN`, `Infinity`, `<= 0` -> sanitized base) independently with finite `> 0f` output.
  - **Canvas Gesture Handler (`RoomBlueprintEditorScreen.kt`)**: Wired `LocalViewConfiguration.current.touchSlop` with density (`8.dp.toPx()`) and `OPENING_DRAG_FALLBACK_BASE_TOUCH_SLOP_PX` fallbacks inside `BlueprintInteractiveCanvas`, and applied `computeOpeningDragTouchSlopPx` strictly when `activeCandidateOpeningId != null` (`SELECT` mode on the already-selected opening) alongside finiteness guards (`totalDist.isFinite() && effectiveTouchSlopPx.isFinite()`). Empty-canvas pans, unselected-opening pans, wall drags, and all taps continue using `baseTouchSlopPx`.
  - **Tests (`MemoryPalacePhase3BOpeningMovementTest.kt`)**:
    - Expanded `mp3b1_01` Section `7` with valid scale assertions (`mdpi` and `xxhdpi`, including `ppu = 20.0 -> 12.0f` and `40.0 -> 24.0f`), invalid base slop (`NaN`, `Float.POSITIVE_INFINITY`, `0f`, `-5f`), invalid PPU (`NaN`, `Float.POSITIVE_INFINITY`, `0f`, `-3f`), and combined invalid inputs.
    - Updated `mp3b1_05` to three consecutive pointer-continuous `performTouchInput` blocks (`down(0)+moveTo(0)` -> flush & await `openingDragPreview != null` -> `down(1)` with pointer `0` held -> flush & await `openingDragPreview == null` -> simultaneous spread+pan+`up(0)+up(1)` -> assert zoom, pan, unchanged offset `72`, `!canUndo`, plus sequential pinch compounding).
    - Added `mp3b1_06_openingDragThresholdRespectsJitterAndSupportsOneFootDragAcrossScales` testing sub-threshold jitter (`UNDECIDED`) vs 1-ft drags at normal (`zoom = 2.0f`, `ppu ~ 15.6`), compact (`zoom = 1.0f`, `ppu ~ 7.8`), and extreme minimum supported (`20x20` room, `zoom = 1.0f`, `ppu = 4.0f`) scales.
  - **Scope Discipline**: Left `mp3b1_02` assertions/timeout untouched; did not change canvas padding, `WALL_DRAG` multi-touch behavior, Stage 3B.2, Stage 3C, DB schema v9, or `BLUEPRINT.md`.
* **How it was verified**:
  - **Not compiled / not unit tested / not linted / APK not assembled locally**: Executed `env -u JAVA_TOOL_OPTIONS ./gradlew :app:testDebugUnitTest --tests "com.example.MemoryPalacePhase3BOpeningMovementTest" --console=plain` -> exited `1` (`ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH.` in this `nodejs22` container).
  - Security scan confirmed clean (only `./.env.example` matched outside `.gradle`, `app/build`, `build`, and `node_modules`; zero `.keystore`, `.jks`, `.p12`, `.env`, `local.properties`, `.apk`, or `.aab` files) and confirmed `NO_GIT` (cannot push from container).
* **Deviations from request**:
  - None — exact approved plan implemented across the 3 targeted files plus `receipts/RECEIPTS_006.md`. Local Gradle build/test and Git push require user export/push to GitHub Actions because JDK, Android SDK, and `.git` push credentials are absent in the container.
* **Known issues / follow-up**:
  - **Pending CI verification (required before completion):** Export/push this workspace to `Viabhron-Core-Dev/Vian-map-note` `main` and confirm GitHub Actions passes `MemoryPalacePhase3BOpeningMovementTest` (`mp3b1_01`–`mp3b1_06`), full `:app:testDebugUnitTest`, `:app:compileDebugKotlin`, `:app:lintDebug`, and `:app:assembleDebug` + APK upload.
  - **Separate recorded follow-up (untouched here):** `WALL_DRAG` does not clear `pendingWallStart` / `previewWallEnd` / `previewWallValidation` when a second finger switches `gestureMode` to `MULTI_TOUCH` (`RoomBlueprintEditorScreen.kt`).

---

### Entry — 2026-12-20T12:59:00-08:00 (Stage 3B.1 — Run #31 Targeted Repair: `mp3b1_02` & `mp3b1_06`; Held Pending CI)
* **Timestamp**: 2026-12-20T12:59:00-08:00
* **Requested**: Investigate and repair the two Run `#31` (`50674761360`) CI unit-test failures on `Viabhron-Core-Dev/Vian-map-note` `main` (`6f8332734521a4debe7c3fb19774ad9a676c5963`, `263` tests run, `261` passed, `2` failed: `mp3b1_02` and `mp3b1_06`; `mp3b1_01`, `mp3b1_03`, `mp3b1_04`, `mp3b1_05` passed) within strict Stage 3B.1 scope without weakening assertions, modifying `WALL_DRAG` multi-touch behavior, changing canvas padding, or starting Stage 3B.2/3C.
* **Exact files touched**:
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintEditorScreen.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3BOpeningMovementTest.kt`
  - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - **Preflight**: Confirmed live GitHub `main` HEAD is `6f8332734521a4debe7c3fb19774ad9a676c5963` (`feat(memorypalace): add scale-aware touch slop for opening drags`) and matched all 162 workspace blobs (`0` prior local diffs). Downloaded and inspected Run `#31` CI failure report HTMLs (`mp3b1_02` timeout at line `398` with `canvas=320x242, ppu=17.0, pan=(0.0,0.0), sel=null`; `mp3b1_06` `AssertionError: expected:<4.0> but was:<8.5>` at line `912`).
  - **Root Cause A (`mp3b1_02` Step 3 — `RoomBlueprintEditorScreen.kt`)**: Commit `6f83327` replaced `with(density) { 8.dp.toPx() }` (`8.0f px` at mdpi) with `LocalViewConfiguration.current.touchSlop`. On Robolectric (`ShadowViewConfiguration`), `ViewConfiguration.scaledTouchSlop` defaults to `16 px` (`TOUCH_SLOP = 16`), so while Door remained selected (`canvas=320x150`, `ppu=7.8`), Step 3's empty-canvas pan `(6.0, 2.0) -> (7.5, 3.0)` (`14.06 px`) fell below `16.0f` for non-opening gestures, kept `gestureMode == UNDECIDED`, and on `up(0)` triggered `onCanvasTap(6.0, 2.0)` -> `clearSelection()` (`sel = null`), collapsing the inspector bar so `canvas` expanded to `320x242` (`ppu = 17.0`) with `pan = (0,0)`. **Fix**: Restored `with(density) { 8.dp.toPx() }` as `baseTouchSlopPx` (keeping the positive/finite fallback to `OPENING_DRAG_FALLBACK_BASE_TOUCH_SLOP_PX = 8.0f`), removed unused `LocalViewConfiguration` import, and kept `computeOpeningDragTouchSlopPx` active only for `activeCandidateOpeningId != null` (`SELECT` mode).
  - **Root Cause B (`mp3b1_06` — `MemoryPalacePhase3BOpeningMovementTest.kt`)**: `mp3b1_06` measured `extremePpu` on a `20×20` room *before* selecting the opening (when `canvas = 320×242` yielded `170 / 20 = 8.5f`, whereas `4.0f` only occurs on `320×150` or a larger room). **Fix**: Added `measureRenderedCanvasPpu(...)`, measured real rendered PPU at normal (`>= 13.5f`) and compact (`6.5f..9.5f`) scales, changed `extremeRoom` to `45×45` (wall `(10,22) -> (34,22)`, Window at `offset = 120 in`, center `(21.5, 22.0)`), tapped to select `extremeWindow` *first* so the inspector bar matches real drag layout, then measured `extremePpu` (`== 4.0f` on both `320×242` and `320×150`), and verified `1.5 px` jitter stays `UNDECIDED` while 1-ft drag (`120 -> 108 in`) commits with zero pan and `canUndo == true`.
  - **Preserved Coverage & Scope**: `mp3b1_01`, `mp3b1_02`, `mp3b1_03`, `mp3b1_04`, and `mp3b1_05` remain completely intact; `WALL_DRAG` multi-touch cancellation remains untouched as a separate follow-up; Stage 3B.2, Stage 3C, and `BLUEPRINT.md` were not modified.
* **How it was verified**:
  - **Not compiled / not unit tested / not linted / APK not assembled locally**: Executed `env -u JAVA_TOOL_OPTIONS ./gradlew :app:testDebugUnitTest --tests "com.example.MemoryPalacePhase3BOpeningMovementTest" --console=plain` -> exited `1` (`ERROR: JAVA_HOME is not set and no 'java' command could be found in your PATH.` — JDK and Android SDK are absent in this `nodejs22` container).
  - Diff against `6f8332734521a4debe7c3fb19774ad9a676c5963` verified only `RoomBlueprintEditorScreen.kt`, `MemoryPalacePhase3BOpeningMovementTest.kt`, and `receipts/RECEIPTS_006.md` changed; security scan confirmed zero `.keystore`, `.jks`, `.p12`, `.env`, `local.properties`, `.apk`, or `.aab` files; container has `NO_GIT` / no push auth.
* **Deviations from request**:
  - Could not execute focused/full Gradle tests, `:app:lintDebug`, `:app:assembleDebug`, or `git commit`/`git push` directly from this container due to absent JDK, Android SDK, and `.git`/push credentials.
* **Known issues / follow-up**:
  - **Pending CI & Physical-Device QA:** Export/push workspace to `Viabhron-Core-Dev/Vian-map-note` `main`, confirm GitHub Actions passes `MemoryPalacePhase3BOpeningMovementTest` (`mp3b1_01`–`mp3b1_06`), full `:app:testDebugUnitTest` (`263` tests), `:app:compileDebugKotlin`, `:app:lintDebug`, `:app:assembleDebug`, and APK upload, then complete on-device QA before accepting Stage 3B.1 or starting Stage 3B.2.
  - **Separate recorded follow-up (untouched):** `WALL_DRAG` does not clear `pendingWallStart` / `previewWallEnd` / `previewWallValidation` when a second finger switches `gestureMode` to `MULTI_TOUCH` (`RoomBlueprintEditorScreen.kt`).

---

### Entry — 2026-12-20T13:45:00-08:00 — Dev Server Notice Diagnostic Check
* **Timestamp**: 2026-12-20T13:45:00-08:00
* **Requested**: Fix `"The dev server didn't start, please fix it"`.
* **Exact files touched**: `receipts/RECEIPTS_006.md` (this log entry only; zero application, build, or config files modified).
* **What was actually done**: Verified running container processes (`control-plane-api --default-app-port=3000`, `nginx`, `GOOGLE_RUNTIME=nodejs22`) and root workspace structure (`app/build.gradle.kts`, `settings.gradle.kts`, `gradlew`, no `package.json`). Confirmed this is a native Android Kotlin/Compose project that compiles and builds APKs via GitHub Actions rather than running a Node web dev server on port `3000`; left all pending Stage 3B.1 Run `#31` repair files (`RoomBlueprintEditorScreen.kt`, `MemoryPalacePhase3BOpeningMovementTest.kt`) untouched rather than adding a dummy web server.
* **How it was verified**: Process, environment, directory, and security inspection confirming zero `.keystore*`, `.jks`, `.p12`, `.env`, `local.properties`, `.gradle`, or `.apk`/`.aab` files in the workspace. No Gradle tasks executed because JDK/Android SDK are absent in `nodejs22`.
* **Deviations from request**: None — no web dev server exists in a native Android project.
* **Known issues / follow-up**: Unpushed Stage 3B.1 Run `#31` repair (`RoomBlueprintEditorScreen.kt`, `MemoryPalacePhase3BOpeningMovementTest.kt`, `receipts/RECEIPTS_006.md`) remains ready to export/push to `Viabhron-Core-Dev/Vian-map-note` `main` for GitHub Actions CI verification.

---

### Entry — 2026-12-21T12:40:00-08:00 (Memory Palace — Stage 3C Furniture Placement Implementation; Pending CI & On-Device QA)
* **Timestamp**: 2026-12-21T12:40:00-08:00
* **Requested**: Implement **Memory Palace — Stage 3C (2D Room Blueprint Furniture Placement)** on `Viabhron-Core-Dev/Vian-map-note` `main` from verified commit `f5ebe30e93670b36dc7201eb9d6d97e8535d7f29` covering 5 furniture categories (`Chair / Stool` & `Vase` 1×1 fixed; `Sofa`, `Bed`, `Table` >= 2 4-neighbor edge-connected tiles, arbitrary shapes, no rotation/3D/GPS), symmetric Option A wall/furniture interior crossing rules, live 1×1 tap/drag + staged multi-tile tap/drag-paint `Save`/`Cancel` + `Move`/`Edit Shape`, Room v9->v10 migration, two-finger pinch/pan arbitration, Undo/Redo, Log Keeper events, `BLUEPRINT.md`, and Receipts.
* **Exact files touched**:
  - `app/src/main/java/com/example/data/db/AppDatabaseContract.kt`
  - `app/src/main/java/com/example/data/db/AppDatabase.kt`
  - `app/src/main/java/com/example/data/db/MemoryPalaceBlueprintEntities.kt`
  - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintModels.kt`
  - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintGeometry.kt`
  - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintRepository.kt`
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintViewModel.kt`
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintEditorScreen.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3CFurnitureTest.kt` (new)
  - `app/src/test/java/com/example/MemoryPalacePhase1Test.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase2RepositoryAndMigrationTest.kt`
  - `app/src/test/java/com/example/MapActivationSeamTest.kt`
  - `app/src/test/java/com/example/HabitsFunctionalTest.kt`
  - `app/src/test/java/com/example/NotesStage1Test.kt`
  - `app/src/test/java/com/example/ExpenseFunctionalTest.kt`
  - `app/src/test/java/com/example/ExampleUnitTest.kt`
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - Upgraded `AppDatabaseContract.CURRENT_VERSION` from `9` to `10` with `MIGRATION_9_10` adding `mp_room_furniture` and `mp_furniture_cells` (composite FK `(furnitureId, roomId) -> mp_room_furniture(id, roomId) ON DELETE CASCADE`, unique `(roomId, cellX, cellY)` index); kept `4.json`..`9.json` untouched without hand-authoring `10.json` (KSP generates `10.json` during CI `:app:compileDebugKotlin`).
  - Added `BlueprintFurnitureCategory`, `BlueprintFurnitureItem`, furniture counts on `ActiveRoomBlueprintRow`/`RoomBlueprintSummary`, and `RoomBlueprint.furniture` + mappers in `MemoryPalaceBlueprintModels.kt`.
  - Added pure 2D furniture geometry/validation in `MemoryPalaceBlueprintGeometry.kt` (strict floor `worldToRoomTileCell`, bounds check, 4-neighbor BFS `areFurnitureCellsEdgeConnected`, exact 64-bit `Long` Liang–Barsky `wallSegmentCrossesCellInterior`, `findFurnitureAtWorldPoint`, `validateFurniture`) and symmetric Option A wall/dimension guards (`WALL_CROSSES_FURNITURE`, `DIMENSION_REDUCTION_BLOCKED`) allowing flush wall contacts while rejecting diagonal interior crossings.
  - Added `writeMutex`-serialized `addFurniture`, `updateFurnitureFootprint`, `deleteFurniture`, `replaceFurnitureCellsTransaction` (deleting old cells before re-insert), and snapshot Undo/Redo furniture persistence in `MemoryPalaceBlueprintRepository.kt`, plus symmetric wall/dimension validation.
  - Updated `RoomBlueprintViewModel.kt` and `RoomBlueprintEditorScreen.kt` with `BlueprintEditorTool.FURNITURE`, compact 5-category selector strip (`blueprint_furniture_bar`), pinned `Save`/`Cancel` on staged multi-tile/move drafts, live 1×1 tap/drag placement & `id`-preserving `Move`, `Edit Shape`, `FURNITURE_PAINT` pointer mode with scale-aware touch slop & `MULTI_TOUCH` cancellation (`onFurniturePaintCancel`), flush-wall-safe `SELECT` tap priority (`minOf(hitThresholdGridUnits, 0.28)` on furniture hit), pre-wall canvas furniture rendering with centroid label, inspector controls, footer count, and privacy-safe Log Keeper stages (`FURNITURE_PLACED`, `FURNITURE_EDITED`, `FURNITURE_DELETED`).
  - Added `MemoryPalacePhase3CFurnitureTest.kt` (`furn01`–`furn05`) and updated existing Room DB v10 migration/version assertions across the 7 existing test suites. Stage 3A Home UI, Notes, Habits, Expense, Calendar, and Map remain untouched.
* **How it was verified**:
  - **Not compiled / not unit tested / not linted / APK not assembled locally** (`not tested (static check only)`): this `nodejs22` container lacks JDK, Android SDK, `.git`, and push credentials. Ran cross-file static audit (matching `MIGRATION_9_10` DDL to `@Entity`/`@Index` annotations, `RoomBlueprint` constructors, `testTag` parity between UI and `MemoryPalacePhase3CFurnitureTest`, `AppDatabase` version `10`, and zero GPS/3D/rotation/TODOs) and workspace security scan (zero `.keystore`, `.jks`, `.p12`, `.pem`, `.apk`, `.aab`, `.env`, `local.properties`, or literal secrets; only CI `System.getenv(...)` in `app/build.gradle.kts`).
* **Deviations from request**:
  - `app/schemas/com.example.data.db.AppDatabase/10.json` could not be exported locally because KSP cannot run without JDK/Android SDK; it will be generated during `:app:compileDebugKotlin` in GitHub Actions CI. Note: export/commit `10.json` after CI/KSP generates it if keeping schema artifacts synced in repo.
* **Known issues / follow-up**:
  - Export/push workspace to `Viabhron-Core-Dev/Vian-map-note` `main` to run GitHub Actions (`:app:compileDebugKotlin`, `:app:prepareRobolectricDependencies`, `:app:testDebugUnitTest`, `:app:lintDebug`, `:app:assembleDebug`). Physical-device QA for Stage 3B and Stage 3C remains pending after CI passes.

---

### Entry — 2026-12-21T14:30:00-08:00 (Option B: Restore `.env.example`, Fix Run `#34` Unit-Test Compile Errors & Run Full Local Verification)
* **Timestamp**: 2026-12-21T14:30:00-08:00
* **Requested**: Execute Option B: restore `/.env.example` to match GitHub `main` (`8609a88b1c`), fix the two `:app:compileDebugUnitTestKotlin` compile errors blocking Run `#34`, run `:app:testDebugUnitTest`, `:app:lintDebug`, and `compile_applet` (`assembleDebug`), keep KSP-generated `app/schemas/com.example.data.db.AppDatabase/10.json`, and log results.
* **Exact files touched**:
  - `.env.example`
  - `app/src/test/java/com/example/MemoryPalacePhase2RepositoryAndMigrationTest.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3CFurnitureTest.kt`
  - `receipts/RECEIPTS_006.md`
  - *(Generated earlier by KSP during `compile_applet`)* `app/schemas/com.example.data.db.AppDatabase/10.json`
* **What was actually done**:
  - Restored `.env.example` to the exact commented 7-line template on `Viabhron-Core-Dev/Vian-map-note` `main` (`# GEMINI_API_KEY=MY_GEMINI_API_KEY`) so no dummy API key is packaged into `BuildConfig`.
  - Added the 3 missing Stage 3C imports (`MemoryPalaceFurnitureEntity`, `MemoryPalaceFurnitureCellEntity`, `BlueprintFurnitureItem`) in `MemoryPalacePhase2RepositoryAndMigrationTest.kt`.
  - Replaced `outing?.totalAmountMinor` with `outing?.totalMinorUnits` at `MemoryPalacePhase3CFurnitureTest.kt:559`.
  - Left `BLUEPRINT.md` Stage 3C status unchecked (`[ ]`) because 1 unit test failed at runtime.
* **How it was verified**:
  - Local `./gradlew :app:testDebugUnitTest --console=plain --no-daemon`: `:app:compileDebugKotlin` and `:app:compileDebugUnitTestKotlin` succeeded; **268 tests completed, 267 passed, 1 failed** (`MemoryPalacePhase3CFurnitureTest.furn03_authenticV9ToV10MigrationConstraintsAndReopenPersistence` failed at line 589: `Expected SQLiteConstraintException for duplicate (roomId, cellX, cellY)`).
  - Local `./gradlew :app:lintDebug --console=plain --no-daemon`: `BUILD SUCCESSFUL`.
  - Local `compile_applet` (`assembleDebug`): `Build succeeded - the applet is compiled`.
* **Deviations from request**:
  - Halted before modifying `app/src/main/java/com/example/data/db/MemoryPalaceBlueprintEntities.kt` (secondary production file not approved in Option B) to fix the `furn03` `@Upsert` failure.
* **Known issues / follow-up**:
  - **Root cause of `furn03` failure**: `MemoryPalaceBlueprintDao.upsertFurnitureCells` (`MemoryPalaceBlueprintEntities.kt:530`) is annotated with `@Upsert`. Room 2.7.0's `EntityUpsertAdapter` catches `SQLiteConstraintException` (`2067` `SQLITE_CONSTRAINT_UNIQUE` on `index_mp_furniture_cells_roomId_cellX_cellY`) and silently attempts an `UPDATE WHERE furnitureId=? AND cellX=? AND cellY=?` (affecting 0 rows) without throwing — which both fails `furn03` line 589 and could silently drop conflicting cell inserts in production instead of aborting the transaction. Requires user permission to change `@Upsert` on `upsertFurnitureCells` to `@Insert(onConflict = OnConflictStrategy.ABORT)`.

---

### Entry — 2026-12-22T02:27:00-08:00 (Stage 3C — Fix `upsertFurnitureCells` `@Upsert` Conflict-Swallow Defect & Verify Full Suite)
* **Timestamp**: 2026-12-22T02:27:00-08:00
* **Requested**: Implement the approved fix in `app/src/main/java/com/example/data/db/MemoryPalaceBlueprintEntities.kt` (`@Upsert` -> `@Insert(onConflict = OnConflictStrategy.ABORT)` on `upsertFurnitureCells`), verify tests, lint, and APK build thoroughly, and update `BLUEPRINT.md` and `receipts/RECEIPTS_006.md`.
* **Exact files touched**:
  - `app/src/main/java/com/example/data/db/MemoryPalaceBlueprintEntities.kt`
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - Audited all 3 production callers (`insertFurnitureWithCellsTransaction`, `replaceFurnitureCellsTransaction`, `replaceBlueprintStateTransaction`) and repository callers (`addFurniture`, `updateFurnitureFootprint`, `restoreBlueprintSnapshot`) confirming every call inserts either fresh UUID cells or post-delete normalized cells inside `@Transaction`.
  - Added `androidx.room.Insert` and `androidx.room.OnConflictStrategy` imports (retained `androidx.room.Upsert` for other DAO methods), kept method name `upsertFurnitureCells`, replaced `@Upsert` with `@Insert(onConflict = OnConflictStrategy.ABORT)`, and added a concise rationale comment.
  - Updated `BLUEPRINT.md` Stage 3C status to `[x]` (verified locally; pending GitHub Actions CI re-run and physical-device QA) and appended the 2026-12-22 ledger entry.
* **How it was verified**:
  - **Local Gradle unit tests**: `./gradlew :app:testDebugUnitTest --console=plain --no-daemon` hit an RPC stream disconnect after writing all 18 JUnit XML reports (`Dec 22 10:19:20Z`–`10:20:13Z`); parsed every XML report directly -> **268 tests run, 268 passed, 0 failures, 0 errors, 0 skipped** (`MemoryPalacePhase3CFurnitureTest`: 5/5, `MemoryPalacePhase2RepositoryAndMigrationTest`: 8/8).
  - **Local Android Lint**: `./gradlew :app:lintDebug --console=plain` -> `BUILD SUCCESSFUL` (`lint-results-debug.xml`: `0` errors, `73` pre-existing warnings, `0` issues in touched files).
  - **Local Debug APK build**: `compile_applet` (`assembleDebug`) -> `Build succeeded - the applet is compiled` (`app/build/outputs/apk/debug/app-debug.apk`, `77,048,863` bytes).
  - **Not tested on physical device / not pushed to GitHub Actions CI**.
* **Deviations from request**:
  - None — surgical single-file production change (`MemoryPalaceBlueprintEntities.kt`) plus blueprint/receipt updates.
* **Known issues / follow-up**:
  - Export/push workspace to `Viabhron-Core-Dev/Vian-map-note` `main` (including `app/schemas/com.example.data.db.AppDatabase/10.json`) to confirm green GitHub Actions CI run, then perform physical-device QA for Stage 3B and Stage 3C.

---

### Entry — 2026-12-22T11:12:00-08:00 (Memory Palace — First Read-Only GLES 2.0 3D Room Viewer)
* **Timestamp**: 2026-12-22T11:12:00-08:00
* **Requested**: Perform source audit against `Viabhron-Core-Dev/Vian-map-note` `main` and implement the first usable, read-only OpenGL ES 2.0 3D Room Viewer for Memory Palace targeting Xiaomi Redmi A5 (3GB RAM), replacing the planned-3D placeholder route without altering DB schema, dependencies, or the 2D editor.
* **Exact files touched**:
  - Added:
    - `app/src/main/java/com/example/data/memorypalace/Room3dSceneModels.kt`
    - `app/src/main/java/com/example/data/memorypalace/Room3dSceneBuilder.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dCamera.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dGlSupport.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dRenderer.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dGlSurfaceView.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dViewerScreen.kt`
    - `app/src/test/java/com/example/Room3dSceneBuilderTest.kt`
  - Modified:
    - `app/src/main/AndroidManifest.xml`
    - `app/src/main/res/values/strings.xml`
    - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceComponents.kt`
    - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceViewModel.kt`
    - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceHostScreen.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase3WorkspaceTest.kt`
    - `BLUEPRINT.md`
    - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - Confirmed 164/164 remote tracked blobs matched local workspace at HEAD `8bf9f251b921659131003e3b41446d43f5ae217d` prior to edits (only gitignored `.env`, `debug.keystore`, `debug.keystore.base64` differed locally).
  - Implemented immutable pure-Kotlin `Room3dSceneBuilder` preserving blueprint dimensions, wall endpoints/thickness (diagonal & incomplete walls unclosed), genuine door/window opening gaps, exact 1x1 furniture cells, floor slab/grid, and shared `[0..1]^3` unit cube meshes using display-only vertical defaults.
  - Implemented `Room3dCamera` (clamped pitch `14..82` deg, clamped distance and pan, 1-finger orbit, 2-finger pan, pinch zoom).
  - Implemented GLES 2.0 `Room3dGlSupport`, `Room3dRenderer` (`onSurfaceCreated` rebuild on context loss, zero per-frame allocations, opaque pass then back-to-front sorted translucent furniture pass with restored depth write/blend, idempotent `releaseGpuResources`/`clearReferences`), `Room3dGlSurfaceView` (`RENDERMODE_WHEN_DIRTY`, `preserveEGLContextOnPause = false`, 8-8-8-8/16-bit EGL config, non-blocking `beginTeardown`), and `Room3dViewerScreen` (`ContextCompat.getMainExecutor` for minSdk 24, `Dispatchers.IO` load via `MemoryPalaceBlueprintRepository.loadBlueprint`, `Dispatchers.Default` scene build, runtime GLES 2.0 gate, loading/empty/error/unavailable states, `DiagnosticRepository` logging).
  - Replaced `MemoryPalace3dPlannedDialog` and `onOpenPlanned3dView` with `(roomId, roomName)` `onOpen3dView` routing in `MemoryPalaceHostScreen` / `MemoryPalaceWorkspaceComponents` / `MemoryPalaceWorkspaceViewModel`.
  - Declared `<uses-feature android:glEsVersion="0x00020000" android:required="false" />` in `AndroidManifest.xml` and replaced placeholder 3D strings in `strings.xml`.
  - Added 5 unit tests in `Room3dSceneBuilderTest.kt` and updated `MemoryPalacePhase3WorkspaceTest.mp3a_04`.
  - Secret scan found `0` hardcoded API keys or literal signing passwords in source/config files.
* **How it was verified**:
  - Local `./gradlew :app:testDebugUnitTest :app:lintDebug --console=plain`: `BUILD SUCCESSFUL`; JUnit XMLs parsed -> **19 suites, 273 tests, 0 failures, 0 errors, 0 skipped**.
  - Local Lint (`app/build/reports/lint-results-debug.xml`): **0 errors, 73 warnings** (unchanged pre-existing baseline), **0 issues** in any `Room3d*` file.
  - Local `compile_applet` (`assembleDebug`): `Build succeeded - the applet is compiled` (`app/build/outputs/apk/debug/app-debug.apk`, `77,779,396` bytes).
  - **Not tested on physical Xiaomi Redmi A5 (3GB RAM) hardware** (actual GLES 2.0 visual output, frame rate, gestures, EGL context-loss recovery, and RAM behavior require on-device QA).
* **Deviations from request**:
  - None. Fixed two intermediate issues caught during verification: `loadBlueprint` returns `Result<RoomBlueprint>`, `MpTealAccent` is private (used `MaterialTheme.colorScheme.primary`), `Room3dSceneBuilderTest` zoom-out spike filter expectation, and `viewContext.mainExecutor` replaced with `ContextCompat.getMainExecutor(viewContext)` for `minSdk 24`.
* **Known issues / follow-up**:
  - Push/export changes to GitHub (`Viabhron-Core-Dev/Vian-map-note` `main`) to confirm green CI run and execute physical-device QA on Xiaomi Redmi A5 (3GB RAM).
  - Read-only initial viewer uses display-only vertical heights (no stored wall/door/window/furniture heights) and per-cell unit cuboids for multi-tile furniture (no merged outer shell optimization yet).

---

### Entry — 2026-12-22T14:26:45-08:00 (Stage 1 — Memory Palace 3D Cutaway, Extended Floor & Option 3 Camera Safety)
* **Timestamp**: 2026-12-22T14:26:45-08:00
* **Requested**: Implement **Vian Maps — Stage 1: Memory Palace 3D Cutaway, Floor & Camera Safety** on `schuylervianilewis-hash/Vian-map-all` `main` (`36d749fb4c25b3a370dda27352146bbf3b2b793a`) with user-approved **Option 3 (elevation-split interior/exterior camera + solid camera-only barriers across all doorways and windows)**, targeting Xiaomi Redmi A5 (3GB RAM) with GLES 2.0 and zero DB/schema/2D-editor changes.
* **Exact files touched**:
  - `app/src/main/java/com/example/data/memorypalace/Room3dSceneModels.kt`
  - `app/src/main/java/com/example/data/memorypalace/Room3dSceneBuilder.kt`
  - `app/src/main/java/com/example/ui/memorypalace/Room3dCamera.kt`
  - `app/src/main/java/com/example/ui/memorypalace/Room3dGlSurfaceView.kt`
  - `app/src/main/java/com/example/ui/memorypalace/Room3dRenderer.kt`
  - `app/src/test/java/com/example/Room3dSceneBuilderTest.kt`
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_006.md`
* **What was actually done**:
  - Preflight audit verified 172/172 tracked GitHub blobs matched workspace byte-for-byte at `36d749fb4c25b3a370dda27352146bbf3b2b793a` (only gitignored `debug.keystore` and `debug.keystore.base64` existed locally and were left untouched).
  - Implemented 50% visual-only wall cutaway (`4.0 ft` of `8.0 ft` logical height), omitted visual door/window headers above `4.0 ft`, preserved open doorways visually and original `openingGaps` vertical bounds (`0..6.75 ft` door, `3.0..6.5 ft` window), and added separate 4-rail `windowFrameMesh`/`windowFrameEdgeLines` at exact `3.0..6.5 ft` on horizontal, vertical, and diagonal walls.
  - Replaced room-sized floor slab with single-quad extended floor (`4` vertices, `6` indices, `y = -0.02f`, margin `48..120 ft`) plus distinct `roomBoundaryLines` (`8` vertices, exact `[0..W] x [0..D]`, `y = 0.012f`) and interior 1-ft `floorGridLines` (`y = 0.004f`).
  - Added immutable precomputed camera-only `Room3dCollisionGeometry` with full-height (`0..8.0 ft`) `Room3dWallCollider`s, solid `Room3dOpeningBarrier`s across every doorway and window, and `Room3dBoxCollider`s per furniture cell.
  - Implemented Option 3 elevation-split `Room3dCamera` (`INTERIOR` / `ELEVATED_EXTERIOR`), removed `PAN_MARGIN_FEET` (pan target clamped strictly inside room footprint), enforced `MIN_EYE_HEIGHT_FEET = 0.85f` and `NEAR_PLANE = 0.35f`, widened smoothstep transition band to `8.45..14.0 ft` with `0.5 ft` hysteresis, computed `interiorWallHoriz` from actual wall/barrier inner faces shrunk by clearance so descending from elevated view clears perimeter wall tops before dropping below `8.45 ft`, derived `CameraMode` from final post-sweep resolved eye coordinates, and stopped `updateResolvedEyePosition()`/`computeEyePosition()` from bypassing gesture sweep clamps or repeating per-frame math.
  - Updated `Room3dGlSurfaceView` to pass `scene.collisionGeometry` to `Room3dCamera`, and updated `Room3dRenderer` with `roomBoundaryVbo`, `windowFrameVbo`/`windowFrameIbo`/`windowFrameEdgeVbo` (upload, draw, cleanup, reset), `glPolygonOffset(1.0f, 2.0f)`, and zero-allocation eye reads.
  - Updated and expanded `Room3dSceneBuilderTest.kt` from 5 to 13 tests covering all Stage 1 requirements. Fixed two genuine bugs caught by the new tests (wall-inner-face raycast + post-sweep mode evaluation + smoothstep band width in `Room3dCamera.kt`).
* **How it was verified**:
  - Local `./gradlew :app:testDebugUnitTest --tests com.example.Room3dSceneBuilderTest --console=plain`: `BUILD SUCCESSFUL` (**13/13 passed**).
  - Local `./gradlew :app:testDebugUnitTest --console=plain && ./gradlew :app:lintDebug --console=plain`: `BUILD SUCCESSFUL`; JUnit XMLs parsed -> **19 suites, 281 tests, 0 failures, 0 errors, 0 skipped**. (Note: one earlier parallel `:app:testDebugUnitTest :app:lintDebug` run hit a transient timeout in `MapActivationSeamTest.ab1_04`; standalone rerun and full sequential run both passed 100%.)
  - Local Lint (`app/build/reports/lint-results-debug.xml`): **0 errors, 73 warnings** (unchanged pre-existing baseline), **0 issues** in any `Room3d*` file.
  - Local `compile_applet` (`assembleDebug`): `Build succeeded - the applet is compiled` (`app/build/outputs/apk/debug/app-debug.apk`, `77,779,396` bytes, timestamp `2026-12-22 22:26:16 UTC`).
  - Secret scan clean (`0` hardcoded API keys or literal signing passwords in source/config files).
  - **Not tested on physical Xiaomi Redmi A5 (3GB RAM) hardware** (actual GLES 2.0 visuals, gestures, frame pacing, idle stop, EGL context-loss recovery, and RAM usage require on-device QA).
* **Deviations from request**:
  - Transition band top offset widened from `3.0 ft` (`8.45..11.0 ft`) to `6.0 ft` (`8.45..14.0 ft`) to satisfy continuity without jump spikes during zoom/pitch transitions while preserving `100%` exterior blend at portrait fit distances (`> 26 ft`).
* **Known issues / follow-up**:
  - Changes are **local-only** in the AI Studio workspace (no `.git` directory or push auth here); user must export/push to `schuylervianilewis-hash/Vian-map-all` `main` to commit and run GitHub Actions CI.
  - Physical Xiaomi Redmi A5 (3GB RAM) on-device QA pending.
  - Minor architectural notes: `windowFramePieces` reuses `Room3dWallPieceRole` enum values purely inside the separate `windowFrameMesh` (never mixed into `wallPieces`); furniture uses per-cell unit cuboids.

