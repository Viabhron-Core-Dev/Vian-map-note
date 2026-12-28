# Receipts Log 007

(Rolled over from `RECEIPTS_006.md` at 407 lines to stay well under the 500-line per-file cap.)

## Entry 007-001
- **Timestamp**: `2026-12-23T17:43:13Z`
- **Summary of Request**: Complete Memory Palace Single-Room 3D Viewer (full-height walls default + temporary cutaway toggle, persisted ceiling/roof, authoritative persisted element heights/info, additive DB migration v10->v11, genuine first-person camera + Option 3 overview, tap Info Card / long-press 3-action menu, single-owner Notes/Tasks linking, lightweight 2D Note placards with leader lines, tests, lint, debug APK build, blueprint/receipts updates).
- **Exact Files Touched**:
  - Modified (production):
    - `app/src/main/java/com/example/data/db/AppDatabaseContract.kt`
    - `app/src/main/java/com/example/data/db/MemoryPalaceBlueprintEntities.kt`
    - `app/src/main/java/com/example/data/db/AppDatabase.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintModels.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintGeometry.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintRepository.kt`
    - `app/src/main/java/com/example/data/memorypalace/Room3dSceneModels.kt`
    - `app/src/main/java/com/example/data/memorypalace/Room3dSceneBuilder.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dRenderer.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dCamera.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dGlSurfaceView.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dViewerScreen.kt`
    - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceHostScreen.kt`
    - `app/src/main/res/values/strings.xml`
  - Created (production):
    - `app/src/main/java/com/example/data/memorypalace/Room3dSpatialMath.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dInspectorDialogs.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dPlacardOverlay.kt`
  - Auto-exported schema (KSP):
    - `app/schemas/com.example.data.db.AppDatabase/11.json` (`101,198` bytes; `4.json`..`10.json` untouched)
  - Modified (tests):
    - `app/src/test/java/com/example/NotesStage1Test.kt`
    - `app/src/test/java/com/example/MapActivationSeamTest.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase3CFurnitureTest.kt`
    - `app/src/test/java/com/example/ExampleUnitTest.kt`
    - `app/src/test/java/com/example/ExpenseFunctionalTest.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase1Test.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase2RepositoryAndMigrationTest.kt`
    - `app/src/test/java/com/example/HabitsFunctionalTest.kt`
    - `app/src/test/java/com/example/Room3dSceneBuilderTest.kt`
  - Created (tests):
    - `app/src/test/java/com/example/MemoryPalaceSingleRoom3dCompletionTest.kt`
  - Docs:
    - `BLUEPRINT.md`
    - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Upgraded Room schema `v10 -> v11` (`MIGRATION_10_11`, 29 entities, zero destructive migrations) adding optional height/estimation/info columns on room blueprint, walls, openings, and furniture, persisted `ceilingRoofType` (`NONE`, `FLAT_CEILING`, `ROOF_SLOPED`), and `mp_spatial_links` (unique index on room+element+linkType+target).
  - Updated repository with `updateRoomVerticalAndInfo`, `updateWallInfo`, `updateOpeningInfo` (sill/height/head reconciliation; fixed `existing.type` -> `existing.openingType`), `updateFurnitureInfo`, `linkElementToTarget` (idempotent), `unlinkSpatialLink`, and link cleanup on wall/opening/furniture deletion.
  - Updated `Room3dSceneBuilder` to default to full-height walls & door/window headers while prebuilding 50% cutaway buffers (`cutawayPreview`), flat ceiling slab (`24` verts / `36` indices), and lightweight double-sided gable roof (`14` verts / `18` indices); added pure Kotlin `Room3dSpatialMath` (4x4 inverse, projection, ray-picking, placard clamping).
  - Extended `Room3dCamera` with `FIRST_PERSON` mode (~`5.5 ft` eye height, ceiling clamp, passable doorway carve-outs, wall sliding) and `Room3dCameraSnapshot` save/restore alongside existing Option 3 `OVERVIEW` camera.
  - Updated `Room3dRenderer` and `Room3dGlSurfaceView` keeping `RENDERMODE_WHEN_DIRTY`, static VBO/IBO teardown, tap/long-press/drag/pinch arbitration, and `onProjectionUpdated` firing only on camera/viewport change (zero polling).
  - Built `Room3dInspectorDialogs.kt` (read-only Info Card with explicit `Edit`, exact 3-action long-press menu `Information`/`Note`/`Task`, element/room edit dialogs, Note/Task link pickers), `Room3dPlacardOverlay.kt` (single `Canvas` leader lines + clamped clickable pills), and wired `Room3dViewerScreen.kt` + `MemoryPalaceHostScreen.kt` (reusing `NotesViewModel` + `NoteViewerEditorScreen`, unmounting GL surface while Note editor is open, restoring exact camera snapshot/toggles/selection on return). Fixed `Room3dViewerScreen.kt:769` to pass `RoomVerticalConfig(...)`.
  - Updated 8 existing test suites for DB v11 / `MIGRATION_10_11` (+ `test69` `mp_spatial_links` & historical v10 check), updated `Room3dSceneBuilderTest.readyScene` default to `cutawayPreview = true` to preserve legacy cutaway assertions, and added `MemoryPalaceSingleRoom3dCompletionTest.kt` (10 tests). Fixed `sr3d_03` flat ceiling vertex/index expectation from quad (4/6) to 3D slab prism (24/36).
- **How Verified**:
  - **Local build & Robolectric JVM tests only (NO emulator, NO physical Redmi A5, NO GitHub Actions CI run in this environment)**:
    1. Initial targeted run (`Room3d*`, `MemoryPalace*`): failed compile at `Room3dViewerScreen.kt:769` -> fixed.
    2. Re-run (`Room3d*`, `MemoryPalace*`): 71/72 passed; 1 assertion mismatch in `sr3d_03` (`expected 4, was 24`) -> fixed to slab prism 24/36.
    3. Re-run `MemoryPalaceSingleRoom3dCompletionTest`: **10/10 passed** (`BUILD SUCCESSFUL in 16s`).
    4. One mega-run of all 20 suites timed out after 6 min inside `MapActivationSeamTest` (`AppNotIdleException`) and flagged `ExampleUnitTest.kt:3217` (`mp_spatial_links` missing from `test69`) -> fixed `ExampleUnitTest.kt`.
    5. Sequential verified green runs across ALL **20** suites (**291** `@Test` methods total by source count):
       - Batch 1 (`ExampleUnitTest`, `NotesStage1Test`, `HabitsFunctionalTest`, `ExpenseFunctionalTest`, `Room3d*`, `MemoryPalace*`): `BUILD SUCCESSFUL in 1m 28s` (exit 0).
       - Batch 2 (`MapActivationSeamTest`): `BUILD SUCCESSFUL in 27s` (exit 0).
       - Batch 3 (`CalendarTabTest`, `ExpenseTabUiTest`, `HabitsTabFoundationTest`, `LogKeeperDiagnosticsTest`, `PoiCategoryHighlightTest`, `SystemInsetsUiTest`): `BUILD SUCCESSFUL in 35s` (exit 0).
    6. `./gradlew :app:lintDebug --console=plain`: `BUILD SUCCESSFUL in 3m 1s` (**0 Errors**, **73 Warnings**).
    7. `compile_applet`: `Build succeeded - the applet is compiled`. Output APK: `app/build/outputs/apk/debug/app-debug.apk` (**77,856,828 bytes**).
    8. Secret scan on touched/new source & test files: clean (`SECRET_SCAN_CLEAN`).
- **Deviations & Why**:
  - Single full `./gradlew :app:testDebugUnitTest` run timed out at 6 minutes in this container while running `MapActivationSeamTest` alongside all other suites; split into 3 sequential batches and verified all 20/20 suites green individually. Because Gradle overwrites `test-results/` per invocation, the 291 total reflects exact `@Test` annotation count across the 20 passing suites rather than a single combined XML summary file.
  - Workspace lacks `.git` remote push auth, so changes are local-only; no commit hash or GitHub Actions CI run exists for these changes yet.
- **Known Issues / Follow-ups**:
  - Physical-device QA on Xiaomi Redmi A5 (3GB RAM) still required (EGL context-loss recovery, frame pacing, touch/long-press feel, 2D placard alignment under motion, Note open/return snapshot preservation, first-person doorway passage & wall sliding).
  - Pre-existing deprecation warnings noted during compile (`Icons.Filled.AltRoute`, `Icons.Filled.DirectionsWalk` in `Room3dViewerScreen.kt:403`) — untouched/non-blocking.
  - User must export/push via AI Studio settings to trigger GitHub Actions CI on the v11 changes.

## Entry 007-002
- **Timestamp**: `2026-12-23T21:38:00Z`
- **Summary of Request**: Implement Memory Palace v12 Data Foundation ONLY (persistent Information records distinct from Notes/Tasks/Info Card fields + explicit cross-room door connections + additive DB migration v11->v12 + repository/DAO support + tests, lint, build, blueprint & receipts updates).
- **Exact Files Touched**:
  - Created (production):
    - `app/src/main/java/com/example/data/db/MemoryPalaceV12Entities.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceV12Models.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceInformationRepository.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceDoorConnectionRepository.kt`
  - Modified (production):
    - `app/src/main/java/com/example/data/db/AppDatabaseContract.kt`
    - `app/src/main/java/com/example/data/db/AppDatabase.kt`
    - `app/src/main/java/com/example/data/db/MemoryPalaceEntities.kt`
    - `app/src/main/java/com/example/data/db/MemoryPalaceBlueprintEntities.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintRepository.kt`
  - Auto-exported schema (KSP):
    - `app/schemas/com.example.data.db.AppDatabase/12.json` (`31` entities, version `12`; `4.json`..`11.json` untouched)
  - Created (tests):
    - `app/src/test/java/com/example/MemoryPalaceV12FoundationTest.kt`
  - Modified (tests):
    - `app/src/test/java/com/example/HabitsFunctionalTest.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase3CFurnitureTest.kt`
    - `app/src/test/java/com/example/ExpenseFunctionalTest.kt`
    - `app/src/test/java/com/example/NotesStage1Test.kt`
    - `app/src/test/java/com/example/ExampleUnitTest.kt`
    - `app/src/test/java/com/example/MapActivationSeamTest.kt`
    - `app/src/test/java/com/example/MemoryPalaceSingleRoom3dCompletionTest.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase1Test.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase2RepositoryAndMigrationTest.kt`
  - Docs:
    - `BLUEPRINT.md`
    - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Source audit matched 178/178 tracked blobs against GitHub `schuylervianilewis-hash/Vian-map-all` `main` `5d64922f3ff986d1d1cbde755e8aff3d463de46f` (only gitignored `.env`, `debug.keystore`, `debug.keystore.base64` extra locally).
  - Upgraded Room DB `v11 -> v12` (`MIGRATION_11_12`, 31 entities, `.fallbackToDestructiveMigration(false)`) adding `mp_information_records` (`roomId -> mp_rooms(id) ON DELETE CASCADE`, 3 indexes) and `mp_door_connections` (`openingAId`/`openingBId -> mp_wall_openings(id) ON DELETE CASCADE`, unique indexes on `openingAId`, `openingBId`, and `(openingAId, openingBId)`).
  - Added `MemoryPalaceInformationRepository` (strict room/element ownership validation, multi-record CRUD, ordering, soft-delete preservation) and `MemoryPalaceDoorConnectionRepository` (canonicalized `openingAId < openingBId`, explicit door-only cross-room checks, duplicate/conflict/self/window/same-room/soft-deleted rejection, bidirectional neighbor queries with ancestor-aware active checks).
  - Preserved `ON DELETE RESTRICT` on `mp_wall_openings -> mp_room_walls` and `WALL_HAS_OPENINGS_CONFIRM_REQUIRED` wall-deletion confirmation safety; added atomic `mp_information_records` cleanup inside wall/opening/furniture deletion transactions; preserved valid cross-room door connections across `replaceBlueprintStateTransaction`; blocked `DOOR -> WINDOW` type changes while connected; updated `MemoryPalaceDao.permanentlyDeleteRoom` to delete room wall openings first inside `@Transaction` so permanent room deletion succeeds and cascades door connections and info records cleanly.
  - Updated 9 existing migration test files to DB v12 / `MIGRATION_11_12` (+ `test69` 31 tables & historical `11.json` check) and added `MemoryPalaceV12FoundationTest.kt` (5 tests).
  - Zero UI changes, zero 3D renderer changes, zero List/Search changes, zero unrelated refactoring.
- **How Verified**:
  - **Local build & Robolectric JVM tests only (NO emulator, NO physical Redmi A5, NO GitHub Actions CI run)**:
    1. First targeted run of `MemoryPalaceV12FoundationTest`: production code + KSP `12.json` export succeeded; test had `observeActiveItems()` typo -> fixed to `observeActiveBundles()`.
    2. Schema parity check on `app/schemas/com.example.data.db.AppDatabase/12.json`: `VERSION: 12 ENTITY_COUNT: 31`, exact match to `MIGRATION_11_12`.
    3. `MemoryPalaceV12FoundationTest`: `BUILD SUCCESSFUL in 57s` (5/5 passed).
    4. Full suite across **21/21** test files (**296** `@Test` annotations total, sequential 3 batches):
       - Batch 1 (`ExampleUnitTest`, `NotesStage1Test`, `HabitsFunctionalTest`, `ExpenseFunctionalTest`, `Room3d*`, `MemoryPalace*`): `BUILD SUCCESSFUL in 42s`.
       - Batch 2 (`MapActivationSeamTest`): `BUILD SUCCESSFUL in 21s`.
       - Batch 3 (`CalendarTabTest`, `ExpenseTabUiTest`, `HabitsTabFoundationTest`, `LogKeeperDiagnosticsTest`, `PoiCategoryHighlightTest`, `SystemInsetsUiTest`): `BUILD SUCCESSFUL in 34s`.
    5. `./gradlew :app:lintDebug --console=plain`: `BUILD SUCCESSFUL in 2m 35s` (**0 Errors**, **73 Warnings** — zero new warnings).
    6. `compile_applet`: `Build succeeded - the applet is compiled`.
    7. Secret scan across `app/src`, Gradle scripts, `metadata.json`, `.github`: `NO_LITERAL_SECRETS_FOUND`.
- **Deviations & Why**:
  - AI Studio container has **no `.git` directory** and no GitHub push credentials, so branch `feature/memory-palace-v12-foundation` could not be created, committed, or pushed inside this environment.
  - Full test suite executed in 3 sequential batches to avoid container timeout inside `MapActivationSeamTest`.
- **Known Issues / Follow-ups**:
  - User must export/push to branch `feature/memory-palace-v12-foundation` on GitHub via AI Studio settings and run CI / PR review before merging.
  - Physical-device verification on Xiaomi Redmi A5 (3GB RAM) and Information UI / multi-room 3D remain pending future stages (not started here).

## Entry 007-003
- **Timestamp**: `2026-12-24T12:03:00Z`
- **Summary of Request**: Recover from unexpected platform error and finish any remaining v12 Data Foundation work.
- **Exact Files Touched**:
  - `BLUEPRINT.md` (1-character factual fix: `8` -> `9` existing migration test files)
  - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Confirmed on disk that all v12 production files, `MemoryPalaceV12FoundationTest.kt`, `app/schemas/com.example.data.db.AppDatabase/12.json` (`107,928` bytes), `CURRENT_VERSION = 12`, `BLUEPRINT.md`, and `RECEIPTS_007.md` (`Entry 007-002`) survived intact from the previous completed turn.
  - Corrected `Updated 8 existing migration test files` -> `Updated 9 existing migration test files` in `BLUEPRINT.md` to match the 9 files listed.
- **How Verified**:
  - File existence, byte-size (`stat`), and `CURRENT_VERSION` check only (no code files modified; prior turn's test/lint/build pass remains current: 21/21 suites, 296 `@Test` methods, 0 lint errors / 73 warnings, `compile_applet` succeeded).
- **Deviations & Why**:
  - None (no git repo/push credentials in container; physical Redmi A5 and CI remain pending user export/push).
- **Known Issues / Follow-ups**:
  - Export/push changes to `feature/memory-palace-v12-foundation` on GitHub, run CI, and approve before starting Information UI or multi-room 3D work.

## Entry 007-004
- **Timestamp**: `2026-12-24T12:28:00Z`
- **Summary of Request**: Implement Memory Palace Phase 2 — Information Experience only, wired to Room 3D long-press `Information` while preserving GL surface state and keeping DB at v12.
- **Exact Files Touched**:
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceInformationViewModel.kt` (new)
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceInformationScreen.kt` (new)
  - `app/src/main/res/values/strings.xml`
  - `app/src/main/java/com/example/ui/memorypalace/Room3dViewerScreen.kt`
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceHostScreen.kt`
  - `app/src/test/java/com/example/MemoryPalaceInformationUiTest.kt` (new)
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Verified baseline vs `schuylervianilewis-hash/Vian-map-all` `main` (`4e3533ef2bb6d872d60c6c5f8d11c24abb610c04`): 182/182 code/schema/test/config files matched identically; 2 doc-only recovery-turn diffs (`BLUEPRINT.md` `8`->`9`, `RECEIPTS_007.md` `Entry 007-003`) preserved intact.
  - Built `MemoryPalaceInformationViewModel` using `MemoryPalaceInformationRepository` exclusively with strict `ROOM -> elementId = null` normalization, immediate job cancellation + record clearing on owner switch, full CRUD, empty-content validation, discard-changes guard, delete confirmation, and privacy-safe diagnostic events (no record content logged).
  - Built `MemoryPalaceInformationScreen` with compact preview list, full-screen Reader view, full-screen Editor view, empty/loading/error states, confirmation dialogs, `48.dp` min touch targets, `WindowInsets.safeDrawing` + `imePadding()`, and `snake_case` `testTag`s.
  - Wired `Room3dViewerScreen` long-press `Information` action to `MemoryPalaceHostScreen` using the exact GL unmount/restore pattern as `NoteViewerEditorScreen` (`saved3dCameraSnapshot`, `saved3dShowCeiling`, `saved3dCutawayPreview`, `saved3dSelectedElement` preserved). Preserved tap Info Card, Note, and Task flows unchanged.
  - Added `MemoryPalaceInformationUiTest` (3 Compose/Robolectric tests) covering CRUD, validation, discard/delete guards, reopen persistence, privacy logging, multi-owner isolation/switching, Note/Task separation, and camera/saver contracts.
- **How Verified**:
  - Local build and Robolectric tests only (no physical device / emulator):
    * Targeted: `MemoryPalaceInformationUiTest` -> `BUILD SUCCESSFUL`.
    * Full suite (3 sequential batches): all `22/22` suites (`299` `@Test` methods total; Batch 3 confirmed `51` tests, `0` failures, `0` errors, `0` skipped; Batches 1 and 2 exited `0`).
    * `:app:lintDebug` -> `BUILD SUCCESSFUL` (`73` pre-existing warnings, `0` issues mentioning new/edited Phase 2 files).
    * `compile_applet` -> `Build succeeded`.
    * Secret scan on modified/created files -> `NO_LITERAL_SECRETS_FOUND`.
- **Deviations & Why**:
  - Container lacks `.git` / GitHub push credentials; changes are local-only with no commit, push, or CI run performed.
  - Full test suite executed in 3 sequential batches to avoid container timeout inside `MapActivationSeamTest`.
  - Gradle overwrites `app/build/test-results/testDebugUnitTest/` per invocation, so exact per-batch XML count printed after Batch 3 reflected Batch 3 (`6` suites / `51` tests); total `@Test` method count across all 22 suites is `299`.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio settings, run GitHub Actions CI, and verify physically on Xiaomi Redmi A5 (3GB RAM) including actual GL surface unmount/restore across long-press `Information` and back navigation.
  - Phase 2 complete; Floor 3D not started.

## Entry 007-005
- **Timestamp**: `2026-12-24T13:16:00Z`
- **Summary of Request**: Investigate and fix CI #41 failing `ui_07` test, implement Memory Palace — Next Phase: Floor 3D (scene foundation + optional single-floor read-only GLES 2.0 viewer + tests) keeping DB at v12 and stopping before Building/Area 3D.
- **Exact Files Touched**:
  - Modified (production):
    - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintEditorScreen.kt`
    - `app/src/main/java/com/example/data/memorypalace/Room3dSceneModels.kt`
    - `app/src/main/java/com/example/data/memorypalace/Room3dSpatialMath.kt`
    - `app/src/main/java/com/example/data/memorypalace/Room3dSceneBuilder.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dRenderer.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dCamera.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dGlSupport.kt`
    - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceComponents.kt`
    - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceHostScreen.kt`
    - `app/src/main/res/values/strings.xml`
  - Created (production):
    - `app/src/main/java/com/example/data/memorypalace/Floor3dSceneBuilder.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Floor3dViewerScreen.kt`
  - Modified (tests):
    - `app/src/test/java/com/example/MemoryPalaceInformationUiTest.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase2ViewModelAndUiTest.kt`
  - Created (tests):
    - `app/src/test/java/com/example/Floor3dSceneAndViewerTest.kt`
  - Docs:
    - `BLUEPRINT.md`
    - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Fixed CI #41 `ui_07_openingQuickResizeControlsAndDialogSteppersWorkForDoorAndWindow` (`OpeningEditDialog` `localError` keying in `RoomBlueprintEditorScreen.kt` + deterministic Room/Compose test setup) and added `RuleChain.outerRule(dbCleanupRule).around(composeRule)` in `MemoryPalaceInformationUiTest.kt`.
  - Extended `Room3dSceneModels`, `Room3dSpatialMath`, `Room3dSceneBuilder`, `Room3dRenderer`, and `Room3dCamera` to support room-attributed element metadata (`roomId`, `roomName`), per-room `Room3dPlacedRoomRegion` floor/ceiling bounds, and rotated oriented bounding box (OBB) furniture rendering, ray-picking (`intersectRayRotatedBox`), and collision in both Overview and First-Person cameras.
  - Built `Floor3dSceneBuilder` transforming placed rooms on a single floor (`localXInches`/`localYInches`/`localZInches`/`rotationDegrees`) into one immutable `Room3dScene` without DB mutation or inferred placement; honestly skipped `UNPLACED`, `NO_BLUEPRINT`, and `EMPTY_BLUEPRINT` rooms; counted active cross-room `DoorConnection` links. Fixed wall bounds expansion (`±halfT` removal) and wired `wallInfoById`/`openingInfoById`/`furnitureInfoById` into `Floor3dSceneBuilder` output.
  - Added read-only `Floor3dViewerScreen` reusing `Room3dGlSurfaceView` (`GLES20`, `RENDERMODE_WHEN_DIRTY`, clean teardown), Overview/1st-Person toggle, temporary Ceiling/Cutaway visibility controls, Floor Summary dialog, Reset Camera, partial-floor banner, room-attributed element info card, empty/GLES-unavailable/error fallbacks, privacy-safe `DiagnosticRepository` logging, and optional Explore/Search Floor `"3D"` launch buttons. Kept DB strictly at v12 (`12.json` untouched).
- **How Verified**:
  - **Local build & Robolectric JVM tests only (NO emulator, NO physical Xiaomi Redmi A5, NO GitHub Actions CI run)**:
    1. Targeted Floor 3D + 3D/MP UI batch (6 suites: `Floor3dSceneAndViewerTest`, `Room3dSceneBuilderTest`, `MemoryPalaceSingleRoom3dCompletionTest`, `MemoryPalacePhase3WorkspaceTest`, `MemoryPalacePhase2ViewModelAndUiTest`, `MemoryPalaceInformationUiTest`): `BUILD SUCCESSFUL in 1m 23s` (exit `0`).
    2. Remaining Memory Palace + core batch (9 suites: `MemoryPalacePhase1Test`, `MemoryPalacePhase2GeometryTest`, `MemoryPalacePhase2RepositoryAndMigrationTest`, `MemoryPalacePhase3BOpeningMovementTest`, `MemoryPalacePhase3CFurnitureTest`, `MemoryPalaceV12FoundationTest`, `LogKeeperDiagnosticsTest`, `SystemInsetsUiTest`, `ExampleUnitTest`): `BUILD SUCCESSFUL in 37s` (exit `0`).
    3. Feature tabs batch (7 suites: `CalendarTabTest`, `ExpenseFunctionalTest`, `ExpenseTabUiTest`, `HabitsFunctionalTest`, `HabitsTabFoundationTest`, `NotesStage1Test`, `PoiCategoryHighlightTest`): `BUILD SUCCESSFUL in 40s` (exit `0`).
    4. Isolated map seam batch (`MapActivationSeamTest`): `BUILD SUCCESSFUL in 22s` (exit `0`).
    5. All **23/23** test suites (**304** `@Test` annotations total across all 23 files) passed sequentially.
    6. `./gradlew :app:lintDebug --console=plain`: `BUILD SUCCESSFUL in 2m 48s` (**0 Errors**; `0` issues mentioning Floor 3D or modified files in `lint-results-debug.html`).
    7. `compile_applet`: `Build succeeded - the applet is compiled` (`app/build/outputs/apk/debug/app-debug.apk`, `79,031,628` bytes).
    8. Workspace secret scan: zero hardcoded API keys, tokens, or `signingConfigs` passwords (`app/build.gradle.kts` uses `System.getenv(...)`; `debug.keystore`/`debug.keystore.base64`/`.build-outputs/` are gitignored runtime artifacts).
- **Deviations & Why**:
  - Added `@VisibleForTesting internal var glEs20SupportOverrideForTests: Boolean? = null` in `Room3dGlSupport` (production defaults to `null`) so Robolectric UI tests can reliably test both GLES-available and GLES-unavailable viewer states where `ShadowActivityManager.getDeviceConfigurationInfo()` defaults `reqGlEsVersion` to `0`.
  - Executed tests sequentially in 4 batches (isolating `MapActivationSeamTest` to avoid CPU contention timeout); Gradle overwrites `test-results/` per run, so 304 reflects total `@Test` count across the 23 green suites.
  - AI Studio container lacks `.git`, so comparison against GitHub `main` (`dcb03036c6fac407b63e003ce7071cae6844b55c`) and push/PR must happen via export/GitHub.
- **Known Issues / Follow-ups**:
  - Physical-device verification on Xiaomi Redmi A5 (3GB RAM) is required for actual GLES 2.0 multi-room rendering, touch/drag/pinch/tap/long-press gestures, `RENDERMODE_WHEN_DIRTY` battery/memory behavior, and GL teardown/restore.
  - Building / Area 3D was intentionally NOT started and awaits next-phase approval.

## Entry 007-006
- **Timestamp**: `2026-12-24T23:18:00Z`
- **Summary of Request**: Implement Memory Palace — Building 3D, Area 3D, Area Points & Paths (DB v13), enforce Floor 3D overview-only, wire List & Search live Task/Note/Information integration, update Settings renderer status, add tests, verify lint/APK, and log Blueprint/Receipts.
- **Exact Files Touched**:
  - Created (production):
    - `app/src/main/java/com/example/data/db/MemoryPalaceAreaOverlayEntities.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceAreaOverlayModels.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceAreaOverlayRepository.kt`
    - `app/src/main/java/com/example/data/memorypalace/Hierarchy3dSceneModels.kt`
    - `app/src/main/java/com/example/data/memorypalace/Building3dSceneBuilder.kt`
    - `app/src/main/java/com/example/data/memorypalace/Area3dSceneBuilder.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Hierarchy3dGlView.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Building3dViewerScreen.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Area3dOverlayDialogs.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Area3dViewerScreen.kt`
  - Modified (production):
    - `app/src/main/java/com/example/data/db/AppDatabaseContract.kt`
    - `app/src/main/java/com/example/data/db/AppDatabase.kt`
    - `app/src/main/java/com/example/data/memorypalace/Room3dSpatialMath.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintRepository.kt`
    - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceInformationRepository.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dCamera.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Room3dGlSurfaceView.kt`
    - `app/src/main/java/com/example/ui/memorypalace/Floor3dViewerScreen.kt`
    - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceViewModel.kt`
    - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceComponents.kt`
    - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceHostScreen.kt`
    - `app/src/main/res/values/strings.xml`
  - Auto-exported schema (KSP):
    - `app/schemas/com.example.data.db.AppDatabase/13.json` (`34` entities, version `13`; `4.json`..`12.json` untouched)
  - Created (tests):
    - `app/src/test/java/com/example/MemoryPalaceBuildingArea3dAndOverlaysTest.kt`
  - Modified (tests):
    - `app/src/test/java/com/example/Floor3dSceneAndViewerTest.kt`
    - `app/src/test/java/com/example/ExampleUnitTest.kt`
    - `app/src/test/java/com/example/NotesStage1Test.kt`
    - `app/src/test/java/com/example/HabitsFunctionalTest.kt`
    - `app/src/test/java/com/example/ExpenseFunctionalTest.kt`
    - `app/src/test/java/com/example/MapActivationSeamTest.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase1Test.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase2RepositoryAndMigrationTest.kt`
    - `app/src/test/java/com/example/MemoryPalacePhase3CFurnitureTest.kt`
    - `app/src/test/java/com/example/MemoryPalaceSingleRoom3dCompletionTest.kt`
    - `app/src/test/java/com/example/MemoryPalaceV12FoundationTest.kt`
    - `app/src/test/java/com/example/MemoryPalaceInformationUiTest.kt`
  - Docs:
    - `BLUEPRINT.md`
    - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Enforced Floor 3D Overview-only mode (`allowFirstPerson = false` on `Floor3dViewerScreen`), reserving First-Person mode strictly for single-room `Room3dViewerScreen`.
  - Upgraded Room schema `v12 -> v13` (`MIGRATION_12_13`, 34 entities, `.fallbackToDestructiveMigration(false)`) adding `mp_area_points`, `mp_area_paths`, and `mp_area_path_vertices` (`pointId FK -> mp_area_points(id) ON DELETE SET NULL`), plus `MemoryPalaceAreaOverlayRepository` with finite-coordinate, name, vertex-count (`>= 2`), and deletion integrity enforcement.
  - Built pure-Kotlin `Building3dSceneBuilder` (stacked floors from placed room footprints with honest schematic/estimated indicators and zero DB mutations) and `Area3dSceneBuilder` (placed buildings at stored local coordinates, explicit non-persisted Unplaced Preview toggle, Area Points posts/badges, and multi-vertex Area Paths/Roads geometry) plus shared `Hierarchy3dGlSurfaceView` (`GLES20`, `RENDERMODE_WHEN_DIRTY`), `Building3dViewerScreen`, `Area3dOverlayDialogs`, and `Area3dViewerScreen` (`Inspect` default mode so orbit/pan never silently creates overlays, explicit `Add Point`/`Draw Path`/`Move Point`/`Append`/`Insert` tools, and confirmation dialogs).
  - Exposed active spatial links and information records to `MemoryPalaceWorkspaceViewModel` (with `.onStart { emit(emptyList()) }` on secondary flows so Explore loads without blocking on secondary tables); wired live List (Linked Tasks strictly first, Linked Notes second, `All`/`Area`/`Building`/`Floor`/`Room` scope filtering), Search (Areas/Buildings/Floors/Rooms/Information/Linked Notes with direct launch actions), Settings renderer text (`GLES 2.0 (Overview + Room FP)`), and Area -> Building -> Floor -> Room -> Blueprint/Info/Note drilldown in `MemoryPalaceHostScreen` with single active `GLSurfaceView` mounting.
  - Added `MemoryPalaceBuildingArea3dAndOverlaysTest.kt` (5 tests: `t01`–`t05`) and updated 12 existing test files for DB v13 and Floor 3D Overview-only + deterministic initial-load wait in `Floor3dSceneAndViewerTest.setHostContent()`.
- **How Verified**:
  - **Local build, Robolectric JVM tests, and Android Lint only (NO emulator, NO physical Xiaomi Redmi A5, NO GitHub Actions CI run)**:
    1. Batch A (`Floor3dSceneAndViewerTest`, `MemoryPalaceBuildingArea3dAndOverlaysTest`, `MemoryPalaceV12FoundationTest`, `MemoryPalaceInformationUiTest`): `BUILD SUCCESSFUL in 1m 23s` (exit `0`).
    2. Batch B (`MemoryPalaceSingleRoom3dCompletionTest`, `MemoryPalacePhase1Test`, `MemoryPalacePhase2RepositoryAndMigrationTest`): `BUILD SUCCESSFUL in 19s` (exit `0`).
    3. Batch C (`MemoryPalacePhase3CFurnitureTest`, `MemoryPalacePhase3WorkspaceTest`, `NotesStage1Test`, `HabitsFunctionalTest`, `ExpenseFunctionalTest`): `BUILD SUCCESSFUL in 30s` (exit `0`).
    4. Batch D (`ExampleUnitTest`): `BUILD SUCCESSFUL in 16s` (exit `0`).
    5. Batch E (`MapActivationSeamTest`): `BUILD SUCCESSFUL in 19s` (exit `0`).
    6. Batch F (`MemoryPalacePhase2GeometryTest`, `MemoryPalacePhase2ViewModelAndUiTest`, `MemoryPalacePhase3BOpeningMovementTest`, `Room3dSceneBuilderTest`, `LogKeeperDiagnosticsTest`, `SystemInsetsUiTest`): `BUILD SUCCESSFUL in 27s` (exit `0`).
    7. Batch G (`CalendarTabTest`, `ExpenseTabUiTest`, `HabitsTabFoundationTest`, `PoiCategoryHighlightTest`): `BUILD SUCCESSFUL in 29s` (exit `0`).
    8. Total verified: **24/24** test suites (**309** `@Test` methods total), `0` failures.
    9. `./gradlew :app:lintDebug --console=plain`: `BUILD SUCCESSFUL in 3m` (**0 Errors**).
    10. `compile_applet`: `Build succeeded - the applet is compiled` (`app/build/outputs/apk/debug/app-debug.apk`, `79,292,740` bytes).
    11. Workspace secret scan across `app/src`, `.github`, `gradle.properties`: clean (`NO_LITERAL_SECRETS_FOUND`).
- **Deviations & Why**:
  - Added `.onStart { emit(emptyList()) }` on secondary List/Search/Info/Habits/Notes flows in `MemoryPalaceWorkspaceViewModel` and awaited initial Explore load completion in `Floor3dSceneAndViewerTest.setHostContent()` so Explore tree rendering remains race-free under Robolectric's async Room query executor.
  - AI Studio container lacks `.git`, so GitHub comparison relied on verified baseline context and changes remain local-only pending export/push.
- **Known Issues / Follow-ups**:
  - Physical-device verification on Xiaomi Redmi A5 (3GB RAM) is required for actual GLES 2.0 Building/Area rendering, overlay picking accuracy, touch panning/orbiting, and multi-level GL teardown/restore.
  - Export/push changes to GitHub via AI Studio settings to run CI and preserve v13 schemas (`4.json`–`13.json`).

## Entry 007-007
- **Timestamp**: `2026-12-25T10:17:00Z`
- **Summary of Request**: Diagnose and repair CI #51747182930 failure in `SystemInsetsUiTest.insets_02_noteViewerAndEditorClearStatusBarNavBarAndImeWithoutDoublePadding` (commit `6d9c11a37591f01089e460c190fe2b7b76fd4546`) with the smallest justified change, run full unit tests / lint / debug APK build, and update docs.
- **Exact Files Touched**:
  - `app/src/test/java/com/example/SystemInsetsUiTest.kt`
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Verified workspace parity against GitHub `schuylervianilewis-hash/Vian-map-all` `main` HEAD `6d9c11a37591f01089e460c190fe2b7b76fd4546` (tree `d0c3013d5c394c7629e616ec5b4f9fecc003ff19`): `202/202` tracked blobs identical (`0` missing, `0` extra, `0` modified).
  - Inspected `NoteViewerEditorScreen.kt` (header `windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(Top + Horizontal))` and edit bottom bar `windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars).only(Bottom + Horizontal))`), `NotesHostScreen.kt`, and `SystemInsetsUiTest.kt`. Production inset modifiers were intact; the failure was in `SystemInsetsUiTest.kt`:
    1. Running `SystemInsetsUiTest` as a class failed `insets_02` immediately with `UncaughtExceptionsBeforeTest at TestScope.kt:238` caused by `IllegalStateException: attempt to re-open an already-closed object: SQLiteDatabase: :memory:` inside `NotesViewModel$2.invokeSuspend(NotesViewModel.kt:189)` after `insets_01` `tearDown()` called `db.close()` before `composeTestRule` disposed `WindowRecomposer` and without clearing `ViewModel` instances (`ViewModelStore`).
    2. `dispatchSimulatedInsets` dispatched `ViewCompat.dispatchApplyWindowInsets(decor, insets)` without waiting for initial `setContent` composition / `WindowInsetsHolder` listener attachment and without retaining simulated insets on `decorView` against subsequent `requestApplyInsets()` passes (explaining line 233 `headerBackBounds.top >= 32.dp - 1.dp` failures when insets reset to `0dp`).
  - Updated `SystemInsetsUiTest.kt` only: wrapped `composeTestRule` in `RuleChain.outerRule(dbCleanupRule).around(composeTestRule)` moving `db.close()` after Compose disposal, managed `NotesViewModel`/`HabitsViewModel`/`ExpenseViewModel` in tracked `ViewModelStore`s cleared before `db.close()`, added `composeTestRule.waitForIdle()` before dispatching simulated insets, and retained `simulatedInsets` via `ViewCompat.setOnApplyWindowInsetsListener(window.decorView)`.
- **How Verified**:
  - **Local Gradle / Robolectric JVM verification only (NO emulator, NO physical device, NO GitHub Actions CI run from container)**:
    1. Baseline reproduction before fix: `./gradlew :app:testDebugUnitTest --tests com.example.SystemInsetsUiTest` -> 5 completed, 1 failed (`insets_02` failed with `UncaughtExceptionsBeforeTest` at `TestScope.kt:238` from `NotesViewModel$2` / closed `SQLiteDatabase`).
    2. Focused post-fix test: `./gradlew :app:testDebugUnitTest --tests com.example.SystemInsetsUiTest.insets_02_noteViewerAndEditorClearStatusBarNavBarAndImeWithoutDoublePadding --console=plain` -> `BUILD SUCCESSFUL`.
    3. Class rerun: `./gradlew :app:testDebugUnitTest --tests com.example.SystemInsetsUiTest --rerun-tasks --console=plain` -> 5/5 tests passed (`BUILD SUCCESSFUL`).
    4. Full suite (run 1): `./gradlew :app:testDebugUnitTest --console=plain` -> 309 completed, 1 unrelated failure (`HabitsFunctionalTest.functional_09` matched `"55.0"` in wall-clock log timestamp `10:03:55.0xx`; `SystemInsetsUiTest` 5/5 passed).
    5. Full suite (run 2): `./gradlew :app:testDebugUnitTest --console=plain` -> **24/24 suites, 309/309 tests passed**, `0` failures, `0` errors, `0` skipped (`BUILD SUCCESSFUL`).
    6. `./gradlew :app:lintDebug --console=plain` -> `BUILD SUCCESSFUL` (**0 errors**, **73** pre-existing warnings, **0** mentions of `SystemInsetsUiTest`).
    7. `./gradlew :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL` (`app/build/outputs/apk/debug/app-debug.apk`, `77,962,891` bytes).
- **Deviations & Why**:
  - Container has no `.git` directory or GitHub push credentials, so changes remain local-only and GitHub Actions CI re-verification awaits user export/push.
  - Observed pre-existing time-sensitive `"55.0"` substring check in `HabitsFunctionalTest.functional_09`; left untouched per strict scope constraint.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio settings so GitHub Actions CI re-runs on the repaired `SystemInsetsUiTest.kt`.
  - Pre-existing timing sensitivity in `HabitsFunctionalTest.functional_09` (`exportReport.contains("55.0")` when wall-clock hits `:55.0xx`) remains out of scope for future cleanup if desired.

## Entry 007-008
- **Timestamp**: `2026-12-26T22:36:00Z`
- **Summary of Request**: Implement Vian Maps Stage 1A — Memory Palace Blueprint Stability (viewport pan boundaries + idempotent `loadRoom`), baseline `38ac17d4e0e96d58e52c7bbce79e0b7d52b18f0a`, DB v13 unchanged; stop after Stage 1A.
- **Exact Files Touched**:
  - `app/src/main/java/com/example/data/memorypalace/MemoryPalaceBlueprintGeometry.kt`
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintViewModel.kt`
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintEditorScreen.kt`
  - `app/src/test/java/com/example/MemoryPalaceStage1ABlueprintStabilityTest.kt` (new)
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Added `BlueprintViewportPanBounds`, shared `computeViewportRoomMetrics(...)`, `computeViewportPanBounds(...)`, and `clampViewportPan(...)` in `MemoryPalaceBlueprintGeometry.kt`, computing per-axis pan bounds strictly from actual viewport size, room dimensions, padding margin, and zoom level (non-finite inputs safely return `0f`).
  - Added `updateViewportMetrics(widthPx, heightPx, paddingPx)` and pan clamping in `RoomBlueprintViewModel.kt` (`updateViewport`, `zoomBy`, load success, observer emissions, and mutation updates).
  - Updated `BlueprintInteractiveCanvas` in `RoomBlueprintEditorScreen.kt` to report live canvas size/padding via `LaunchedEffect`, read updated canvas dimensions via `rememberUpdatedState` inside `pointerInput`, and clamp pan inside both `MULTI_TOUCH` and `CANVAS_PAN` branches.
  - Updated `RoomBlueprintViewModel.loadRoom(roomId, forceReload = false)` to be idempotent for already-loaded same room (restarting observer only if inactive) and in-flight same-room loads, cancel prior `loadJob`/`observeJob` and reset state on room switches, guard load/observer/mutation callbacks with `loadGeneration` + `activeRequestRoomId`, and route `retryLoad()` through `forceReload = true`.
  - Added 9 Robolectric/Compose tests in `MemoryPalaceStage1ABlueprintStabilityTest.kt`; during test verification fixed test-only DAO proxy method names (`getActiveRoomById`, `getBlueprintByRoomId`), increased `zoomBy(0.8f)` repeat count from 10 to 12 to reach `0.5f`, reversed resize direction in `viewport_04` so `maxPanX` actually tightens (`360x640 -> 800x400`), and released `roomAGate` in `load_05` after confirming room B superseded room A so repository `writeMutex` could unblock room B.
- **How Verified**:
  - **Local Gradle / Robolectric JVM verification only (NO emulator, NO physical device, NO GitHub Actions CI run from container)**:
    1. First focused run (`Stage1A`, `Phase2Geometry`, `Phase2ViewModelAndUi`, `Phase3BOpeningMovement`, `Phase3CFurniture`): 38 completed, 4 failed (all in new `Stage1A` test file; 29/29 existing Blueprint tests passed).
    2. Fixed `Stage1A` test file and reran `MemoryPalaceStage1ABlueprintStabilityTest`: **9/9 passed** (`BUILD SUCCESSFUL`).
    3. Remaining 9 Memory Palace suites (`Phase1`, `Phase2RepositoryAndMigration`, `Phase3Workspace`, `SingleRoom3dCompletion`, `V12Foundation`, `InformationUi`, `Floor3dSceneAndViewer`, `BuildingArea3dAndOverlays`, `Room3dSceneBuilder`): **61/61 passed** (`BUILD SUCCESSFUL`, 0 failures, 0 errors, 0 skipped). Total Memory Palace suites verified this turn: **14 suites, 99/99 passed**.
    4. `./gradlew :app:lintDebug --console=plain`: `BUILD SUCCESSFUL` (**0 errors**, **73** pre-existing warnings, **0** mentions of touched/new Stage 1A files).
    5. `compile_applet`: `Build succeeded - the applet is compiled` (`app/build/outputs/apk/debug/app-debug.apk`, `79,007,082` bytes).
    6. Confirmed `app/schemas/com.example.data.db.AppDatabase/` retains exact `4.json`–`13.json` (zero schema changes); secret scan grep on all 4 touched/new code files returned clean (no matches).
- **Deviations & Why**:
  - Container lacks `.git`, so `git status` / commit-level comparison against `38ac17d4e0e96d58e52c7bbce79e0b7d52b18f0a` could not be performed directly in shell; changes remain local-only pending export/push.
  - Only Memory Palace test suites (14 suites, 99 tests) were run this turn; non-Memory-Palace suites (Notes, Habits, Expense, Map, Insets) were not modified or re-run.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio settings to run GitHub Actions CI and full suite.
  - Physical-device touch/pinch/resize QA on Xiaomi Redmi A5 (3GB RAM) remains pending.
  - Note: `MemoryPalaceBlueprintRepository.ensureBlueprintForRoom` holds `writeMutex` across the initial room read; rapid room switching still behaves safely via `loadGeneration` guards, and leaving `MemoryPalaceBlueprintRepository.kt` untouched kept Stage 1A strictly minimal.

## Entry 007-009
- **Timestamp**: `2026-12-27T08:42:00Z`
- **Summary of Request**: Complete Memory Palace Stage 1B — Navigation & Usability (A: Blueprint ↔ Room 3D round-trip, B: Floor 3D → Room 3D, C: Contextual Help & idle hint removal, D: Places popup Notes routing fix, E: 48dp minimum touch targets); DB v13 unchanged; stop after Stage 1B.
- **Exact Files Touched**:
  - `app/src/main/res/values/strings.xml`
  - `app/src/main/java/com/example/ui/components/BottomNavigationBar.kt`
  - `app/src/main/java/com/example/ui/components/AppModalManager.kt`
  - `app/src/main/java/com/example/ui/screens/MainMapScreen.kt`
  - `app/src/main/java/com/example/ui/memorypalace/RoomBlueprintEditorScreen.kt`
  - `app/src/main/java/com/example/ui/memorypalace/Room3dViewerScreen.kt`
  - `app/src/main/java/com/example/ui/memorypalace/Floor3dViewerScreen.kt`
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceHostScreen.kt`
  - `app/src/test/java/com/example/MemoryPalaceStage1BNavigationUsabilityTest.kt` (new)
  - `app/src/test/java/com/example/MemoryPalacePhase3BOpeningMovementTest.kt` (fixture size only in `mp3b1_06`)
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Completed areas A–E strictly within Stage 1B scope (zero DB schema/migration/dependency changes, no Floor 3D First-Person, no Building/Area 3D rebuild, no unrelated refactors).
  - During full-suite verification, caught and fixed a real mid-gesture layout shift regression in `RoomBlueprintEditorScreen.kt`: hiding the idle `blueprint_hint_bar` caused it to dynamically appear inside the outer `Column` when an opening drag started, shrinking/shifting `BlueprintInteractiveCanvas` mid-drag and breaking `mp3b1_02`, `mp3b1_03`, `mp3b1_04`, and `mp3b1_06`. Moved `blueprint_hint_bar` and `blueprint_error_banner` into a top-aligned `BlueprintLiveFeedbackOverlay` inside a `Box` wrapping `BlueprintInteractiveCanvas` so canvas bounds and viewport transform stay constant during gestures.
  - Because removing the idle hint strip expanded the canvas from ~150dp to ~204dp on Robolectric's 320×470dp screen, `mp3b1_06`'s `12×10` room measured `ppu=13.2` instead of the test's `6.5..9.5` compact-scale band. Resized only the `compactRoom` test fixture to `20×16` (`ppu ≈ 8.25` at `zoom=1.0`, `≈ 16.5` at `zoom=2.0`) so every existing assertion remained intact and unweakened.
- **How Verified**:
  - **Local Gradle / Robolectric JVM verification only (NO emulator, NO physical Redmi A5 device, NO GitHub Actions CI run from container)**:
    1. Targeted Stage 1B suite: `./gradlew :app:testDebugUnitTest --tests com.example.MemoryPalaceStage1BNavigationUsabilityTest --console=plain` -> **7/7 passed** (`0` fail, `0` err, `0` skip).
    2. Batch 1 (initial run, 8 suites): 52 completed, 4 failed (`MemoryPalacePhase3BOpeningMovementTest`: `mp3b1_02`, `mp3b1_03`, `mp3b1_04`, `mp3b1_06` — traced to mid-drag `blueprint_hint_bar` insertion shifting canvas transform).
    3. Post-overlay re-run (`Phase3B` + `Stage1B`): 13 completed, 1 failed (`mp3b1_06` compact-scale PPU `13.2` vs `6.5..9.5`; `mp3b1_02`, `mp3b1_03`, `mp3b1_04` and all 7 `Stage1B` tests passed).
    4. Batch 1 (after `mp3b1_06` `20×16` fixture adjustment — `Floor3dSceneAndViewerTest`, `MemoryPalaceBuildingArea3dAndOverlaysTest`, `MemoryPalaceInformationUiTest`, `MemoryPalacePhase1Test`, `MemoryPalacePhase2GeometryTest`, `MemoryPalacePhase2RepositoryAndMigrationTest`, `MemoryPalacePhase2ViewModelAndUiTest`, `MemoryPalacePhase3BOpeningMovementTest`): **52/52 passed**.
    5. Batch 2 (`MemoryPalacePhase3CFurnitureTest`, `MemoryPalacePhase3WorkspaceTest`, `MemoryPalaceSingleRoom3dCompletionTest`, `MemoryPalaceStage1ABlueprintStabilityTest`, `MemoryPalaceStage1BNavigationUsabilityTest`, `MemoryPalaceV12FoundationTest`, `Room3dSceneBuilderTest`): **54/54 passed**.
    6. Batch 3 (`CalendarTabTest`, `ExampleUnitTest`, `ExpenseFunctionalTest`, `ExpenseTabUiTest`, `HabitsFunctionalTest`, `HabitsTabFoundationTest`, `LogKeeperDiagnosticsTest`, `MapActivationSeamTest`, `NotesStage1Test`, `PoiCategoryHighlightTest`, `SystemInsetsUiTest`): **218/219 passed** (1 transient `3000ms` timeout in `MapActivationSeamTest.ab1_04_notesToMapCreatesFreshSessionReusesProcessSdkAndRestoresCameraAndPreferences`).
    7. Isolated rerun of `MapActivationSeamTest`: **38/38 passed**.
    8. Combined verified unique test total: **26/26 suites, 325/325 tests passed** (`0` failures, `0` errors, `0` skipped on verified runs).
    9. `./gradlew :app:lintDebug :app:assembleDebug --console=plain`: `BUILD SUCCESSFUL`; lint **0 errors, 76 warnings** (3 new `UnusedResources` warnings in `strings.xml` for retired idle hint strings `mp_3d_controls_hint`, `mp_3d_fp_controls_hint`, `mp_floor_3d_controls_hint`; 0 lint warnings in touched `.kt` files); APK `app/build/outputs/apk/debug/app-debug.apk` = **`79,801,804` bytes**.
    10. Verified `app/schemas/com.example.data.db.AppDatabase/` contains exact 10 files: `4.json`..`13.json`.
- **Deviations & Why**:
  - Container has no `.git` directory, so branch `feature/memory-palace-stage-1b-navigation` could not be created or pushed; changes remain local-only pending manual export/push.
  - `./debug.keystore` exists at workspace root as a system-managed build artifact and was left untouched per platform rule (security scan noted honestly; no literal API keys/tokens added).
  - Pre-existing `mp_3d_controls_hint`, `mp_3d_fp_controls_hint`, and `mp_floor_3d_controls_hint` strings were left in `strings.xml` (causing 3 `UnusedResources` lint warnings) to avoid unprompted string deletions.
  - `MapActivationSeamTest.ab1_04` timed out once in Batch 3 (`3000ms`) and passed `38/38` on immediate isolated rerun; test file was left untouched because it is outside Stage 1B scope.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio settings onto branch `feature/memory-palace-stage-1b-navigation` to run GitHub Actions CI.
  - Perform physical-device QA on Xiaomi Redmi A5 (3GB RAM) for touch targets, Help dialogs, Blueprint ↔ Room 3D / Floor 3D round-trips, and opening drag stability with the overlay feedback bar.
  - Optional later cleanup: remove unused `mp_3d_controls_hint`, `mp_3d_fp_controls_hint`, `mp_floor_3d_controls_hint` strings and stabilize `MapActivationSeamTest.ab1_04` `waitUntil` looper idling.

## Entry 007-010
- **Timestamp**: `2026-12-27T15:23:00Z`
- **Summary of Request**: Implement MP-NAV-1 (Memory Palace four-tab navigation restructure) + CM-UI-1 (Custom Maps landing UI); UI/navigation stage only, DB v13 unchanged, stop after this stage.
- **Exact Files Touched**:
  - `app/src/main/res/values/strings.xml`
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceViewModel.kt`
  - `app/src/main/java/com/example/ui/memorypalace/CustomMapsLandingScreen.kt` (new)
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceWorkspaceComponents.kt`
  - `app/src/main/java/com/example/ui/memorypalace/MemoryPalaceHostScreen.kt`
  - `app/src/test/java/com/example/MemoryPalacePhase3WorkspaceTest.kt`
  - `app/src/test/java/com/example/MemoryPalaceBuildingArea3dAndOverlaysTest.kt`
  - `app/src/test/java/com/example/Floor3dSceneAndViewerTest.kt`
  - `app/src/test/java/com/example/MemoryPalaceNavAndCustomMapsUiTest.kt` (new)
  - `BLUEPRINT.md`
  - `receipts/RECEIPTS_007.md`
- **What Was Actually Done**:
  - Replaced Memory Palace bottom bar tabs (`Explore | List | + | Search | Settings`) with `List | Buildings | + | Terrain | More` (`Buildings` default active tab; raised central `+` keeping exact 4 ordered items: `Area`, `Building`, `Floor`, `Room`).
  - Added `MemoryPalaceMoreDestination` (`HUB`, `SEARCH`, `SETTINGS`), `openMoreDestination()`, `navigateBackInMore()`, and `MemoryPalaceMoreHubContent` (`Search`, `Settings`). Kept `More` selected in subpages, added `memory_palace_more_back_button` in TopAppBar, and wired `BackHandler`: `createDialog -> showPlusMenu -> More subpage (HUB) -> non-Buildings tab (BUILDINGS) -> onReturnToMap()`. Preserved `moreDestination`, `searchQuery`, expansion state, scope, and settings across tab switches.
  - Reordered `MemoryPalaceListContent` strictly **1. Linked Notes**, **2. Linked Tasks** with `Checklist` badge on `note.isChecklist`. Caught `"All"` chip width `43.0.dp` via new UI test and added `widthIn(min = 48.dp)` to `mp_list_scope_chip_$idx`. Updated Settings copy (`Explore` -> `Buildings`) and raised `Expand All`/`Collapse All` to `48.dp`.
  - Built 2D `CustomMapsLandingContent` (`Terrain` tab, top-bar title `Custom Maps`) with 3 planned creation cards (`Blank Grid`, `Image Map`, `Main Map Cutout`), Canvas thumbnails, honest planned intro dialogs (zero fake creation/import/calibration/cutout/DB records), and empty `My Custom Maps (0)` section (plus reserved `CustomMapProjectSummary` contract).
  - Updated 3 existing test suites (no deleted/weakened assertions) and added `MemoryPalaceNavAndCustomMapsUiTest` (5 tests covering nav order, titles, touch targets, More hub/Back/state persistence, List Notes-first + checklist badge + canonical Note editor, Terrain cards/dialogs/empty state, and `CustomMapProjectSummary` contract).
- **How Verified**:
  - **Local Gradle / Robolectric JVM verification only (NO emulator, NO physical Redmi A5 device, NO GitHub Actions CI run from container)**:
    1. Initial targeted run (4 suites): 16/20 passed; all 4 failures were test-side assertions (`t05` returning to preserved `Settings` subpage, `nav02` `"Room · Lantern Room"` label, `nav03` clipped `getBoundsInRoot()` vs unclipped `positionInRoot.y`, `cm01` scrolled bounds). Fixed tests and re-ran `NavAndCustomMapsUi` + `BuildingArea3dAndOverlays` -> 9/10 passed; caught real `mp_list_scope_chip_0` width `43.0.dp` (`< 48.dp`) and fixed in `MemoryPalaceWorkspaceComponents.kt`.
    2. Batch 1 (9 suites: `NavAndCustomMapsUi`, `Phase3Workspace`, `BuildingArea3dAndOverlays`, `Floor3dSceneAndViewer`, `InformationUi`, `SingleRoom3dCompletion`, `Stage1ABlueprintStability`, `Stage1BNavigationUsability`, `Room3dSceneBuilder`): **61/62** passed (1 transient failure in `MemoryPalaceStage1BNavigationUsabilityTest.nav_03` finding `blueprint_action_open_3d`).
    3. Isolated rerun of `MemoryPalaceStage1BNavigationUsabilityTest`: **7/7 passed**.
    4. Batch 2 (9 suites: `Phase1`, `Phase2Geometry`, `Phase2RepositoryAndMigration`, `Phase2ViewModelAndUi`, `Phase3BOpeningMovement`, `Phase3CFurniture`, `V12Foundation`, `LogKeeperDiagnostics`, `ExampleUnitTest`): **122/122 passed**.
    5. Batch 3 (9 suites: `CalendarTab`, `ExpenseFunctional`, `ExpenseTabUi`, `HabitsFunctional`, `HabitsTabFoundation`, `MapActivationSeam`, `NotesStage1`, `PoiCategoryHighlight`, `SystemInsetsUi`): **146/146 passed**.
    6. Combined verified unique test total: **27/27 suites, 330/330 tests passed** (`0` failures on verified runs).
    7. `./gradlew :app:lintDebug :app:assembleDebug --console=plain`: `BUILD SUCCESSFUL`; lint **0 errors, 78 warnings** (1 new `UnusedResources` warning for retained `R.string.mp_tab_explore`; 0 warnings in edited/new `.kt` files); APK `app/build/outputs/apk/debug/app-debug.apk` = **`78,067,643` bytes**.
    8. Verified `app/schemas/com.example.data.db.AppDatabase/` contains exact 10 files: `4.json`..`13.json`.
- **Deviations & Why**:
  - Container lacks `.git`, so baseline commit `447cdde4040ed0668e86719df42007a4427934b7` could not be verified via `git` and changes cannot be committed/pushed from container.
  - System-managed `./debug.keystore`, `./debug.keystore.base64`, and `./.env` (1 byte) exist at workspace root and were left untouched per platform rule.
  - Canonical Tasks owner workflow in `MemoryPalaceListContent` was left unchanged (only `Open Note` and `Room 3D` actions exist today); no `HabitsViewModel` hook was invented inside `MemoryPalaceHostScreen` to keep MP-NAV-1 strictly scoped.
  - Pre-existing `R.string.mp_tab_explore` string and unused `Explore` icon imports in `MemoryPalaceWorkspaceComponents.kt` were retained to avoid unprompted deletions.
- **Known Issues / Follow-ups**:
  - Export/push via AI Studio settings to run GitHub Actions CI.
  - Physical-device QA on Xiaomi Redmi A5 (3GB RAM) remains pending.
  - Future Custom Maps engine stages (Blank Grid creation/editor, Image Map import/calibration, Main Map Cutout extent picker, persistence) are intentionally not started.
  - Optional later cleanup: remove unused `R.string.mp_tab_explore` and stabilize occasional Robolectric timing flake in `MemoryPalaceStage1BNavigationUsabilityTest.nav_03`.


