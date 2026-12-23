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
