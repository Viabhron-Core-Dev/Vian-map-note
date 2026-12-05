# Vian Maps Implementation Receipts (004)

> Continuation of `receipts/RECEIPTS_003.md`. Strict 500-line cap enforced per file.

---

### Entry 2026-11-27T13:55:00-08:00 — Engineering Hardening & Reliability Fixes (7 Audit Areas)
* **Summary**: Investigate and fix the 7 repository-audit reliability, privacy, backup, Room schema, CI, Gradle wrapper, and hygiene findings without redesigning UI, inventing historical schemas/fake wrappers, or committing/pushing Git changes.
* **Exact files touched**:
  - `app/src/main/java/com/example/ui/notes/NotesViewModel.kt` (added per-session `sessionId`, `PendingNoteSave`, `persistenceScope = CoroutineScope(SupervisorJob() + persistenceDispatcher)`, `persistenceLock`-synchronized atomic handoff, `persistedRevisionBySession`, `tombstonedNoteIds`, `flushPendingSaveAsync()`, guarded background exception handling with privacy-safe diagnostics, safe non-blocking drain in `onCleared()` under `saveMutex` + `NonCancellable` followed by `persistenceScope.cancel()`, and `internal suspend fun awaitPendingPersistenceForTesting()`)
  - `app/src/main/java/com/example/ui/notes/NotesHostScreen.kt` (added `DisposableEffect` `LifecycleEventObserver` calling `notesViewModel.flushPendingSaveAsync()` on `Lifecycle.Event.ON_STOP` and flushed before `"Return to Map"`)
  - `app/src/main/java/com/example/data/places/PlacesAndRoutesRepository.kt` (removed user-authored placemark/route names, coordinates, and record IDs from all 5 `DiagnosticRepository.log(...)` calls while retaining operational event summaries)
  - `app/src/main/java/com/example/data/area/AreaDetailsRepository.kt` (removed area names and record IDs from `saveAreaSnapshot` and `deleteSavedArea` diagnostic logs)
  - `app/src/main/java/com/example/ui/screens/MapViewModel.kt` (removed user-authored custom `composition.name` from `selectComposition` diagnostic log)
  - `app/src/main/java/com/example/map/engine/MapEngineController.kt` (removed user-authored `composition.name` from `applyCompositionToStyle` log and removed `poi.name` + raw coordinates from `highlightPoi` log)
  - `app/src/main/java/com/example/diagnostics/DiagnosticRepository.kt` (strengthened `sanitize()` to redact `Bearer` tokens, `lat|lng|lon|gscoord=` query params, and decimal coordinate pairs with 2+ decimal digits; sanitized `lastError` inside `exportDiagnosticReport()`)
  - `app/src/main/res/xml/backup_rules.xml` (excluded `root`, `file`, `database`, `sharedpref`, and `external` from legacy API 24–30 cloud Auto Backup)
  - `app/src/main/res/xml/data_extraction_rules.xml` (excluded all domains in `<cloud-backup>`, and configured `<device-transfer>` allowlist for `map_app_master.db`, `-wal`, `-shm`, `-journal`, and `file` `datastore`, excluding disposable tile/routing caches)
  - `app/src/main/java/com/example/data/db/AppDatabase.kt` (enabled `exportSchema = true`)
  - `app/build.gradle.kts` (added `ksp { arg("room.schemaLocation", "$projectDir/schemas") }`)
  - `app/schemas/com.example.data.db.AppDatabase/4.json` (generated genuine Room v4 exported schema JSON via KSP; did NOT invent historical `1.json`–`3.json`)
  - `app/src/main/res/drawable/ic_launcher_background.xml` (fixed pre-existing Android Lint `ExtraText` error by switching `<color>#161B22</color>` to `<color android:color="#161B22" />`)
  - `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar` (generated genuine Gradle `9.3.1` wrapper via `gradle wrapper --gradle-version 9.3.1 --distribution-type bin`; `gradle/wrapper/gradle-wrapper.properties` preserved at `9.3.1`)
  - `.github/workflows/build-debug-apk.yml` (updated triggers to `push`/`pull_request` on `main` + `workflow_dispatch`, switched runner to Temurin JDK 21 for Robolectric SDK 36 compatibility, adopted `./gradlew` + `gradle/actions/setup-gradle@v4`, added distinct compile, unit test, Android Lint, and assembleDebug steps, preserved `app-debug` APK artifact upload, and added failure report upload)
  - `.gitignore` (added `app/build/`, `.build-outputs/`, `.env.*`, `!.env.example`, `*.apk`, `*.aab`)
  - `app/src/test/java/com/example/NotesStage1Test.kt` (added `notes_21`–`notes_26` regression tests for Notes autosave lifecycle durability and tracked test ViewModel persistence drain in `tearDown()`)
  - `app/src/test/java/com/example/ExampleUnitTest.kt` (added `test67` diagnostic privacy, `test68` backup/data-extraction rules, and `test69` Room v4 schema verification)
  - `BLUEPRINT.md`, `receipts/RECEIPTS_004.md` (updated ledger and created sequential receipt without modifying `RECEIPTS_001`–`003`)
* **What was actually done**:
  - **1. Notes Autosave Reliability**: Confirmed real data-loss risk on `onCleared()` canceling the 350ms debounced `autosaveJob` and identified a cross-note revision contamination bug from scalar `lastPersistedRevision`. Replaced with per-session revision tracking, atomic `PendingNoteSave` handoff onto a dedicated `persistenceScope`, synchronous tombstone tracking on delete/discard, `ON_STOP` + `"Return to Map"` flushing, and a safe non-blocking drain in `onCleared()` that persists the final dirty snapshot under `saveMutex` + `NonCancellable` before canceling `persistenceScope`. Caught and guarded an uncaught background DB exception path discovered during test execution.
  - **2. Diagnostic Logging Privacy**: Audited every `DiagnosticRepository.log(...)` site across `app/src/main`. Stripped user-authored names, IDs, and coordinates from `PlacesAndRoutesRepository`, `AreaDetailsRepository`, `MapViewModel`, and `MapEngineController`, and hardened `DiagnosticRepository.sanitize()` and `exportDiagnosticReport()`.
  - **3. Backup & Data-Extraction Rules**: Replaced placeholder/commented XML templates with explicit cloud-backup exclusions on both API 24–30 and API 31+, while preserving direct Android 12+ Device-to-Device transfer for `map_app_master.db` (and SQLite WAL/SHM/journal files) and `files/datastore`, automatically excluding `files/retained_tiles`, `files/routing_graph`, and MapLibre offline cache DBs.
  - **4. Room Schema Export**: Enabled `exportSchema = true` and KSP `room.schemaLocation`, generated authentic `app/schemas/com.example.data.db.AppDatabase/4.json` (12 tables), confirmed non-destructive migration coverage (`1->4`, `2->4`, `3->4`) and `.fallbackToDestructiveMigration(false)`, and verified via `test69`.
  - **5. CI Reliability**: Updated `.github/workflows/build-debug-apk.yml` to run `./gradlew :app:compileDebugKotlin`, `:app:testDebugUnitTest`, `:app:lintDebug`, and `:app:assembleDebug` on JDK 21 (confirmed via bytecode inspection that Robolectric Android 16 SDK 36 jar contains classfile major version `65` / Java 21, which would fail under JDK 17). Fixed the single pre-existing Android Lint error (`ic_launcher_background.xml` `[ExtraText]`) so `:app:lintDebug` passes with 0 errors without suppressing warnings.
  - **6. Gradle Wrapper**: Generated authentic Gradle `9.3.1` wrapper scripts and JAR and verified `./gradlew --version` executes cleanly.
  - **7. Repository Hygiene**: Hardened `.gitignore`; inspected `remix-vian-helper.zip` (9.56 MB Vite/React web prototype with zero secrets, unreferenced by Android build) and preserved it per prior explicit user instruction ("keep this") while documenting its contents clearly for user decision; cleaned up container-generated `debug.keystore`, `debug.keystore.base64`, and `.build-outputs/` after `compile_applet`.
* **How it was verified**:
  - `./gradlew --version --console=plain` -> Gradle `9.3.1` on Temurin JDK `21.0.13`, exit code `0`.
  - `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL`:
    * `ExampleUnitTest`: 69/69 passed (`0` failures, `0` errors, `0` skipped)
    * `MapActivationSeamTest`: 34/34 passed (`0` failures, `0` errors, `0` skipped)
    * `NotesStage1Test`: 26/26 passed (`0` failures, `0` errors, `0` skipped)
    * `PoiCategoryHighlightTest`: 8/8 passed (`0` failures, `0` errors, `0` skipped)
    * Total: **137/137 unit tests passed**.
    * `:app:lintDebug`: `0` errors (57 pre-existing non-blocking warnings remain; 0 errors/warnings on modified files).
    * `:app:assembleDebug`: built `app/build/outputs/apk/debug/app-debug.apk` (73 MB).
  - Container applet compilation (`compile_applet`): Executed after final edits, followed by cleanup of container-generated `debug.keystore`, `debug.keystore.base64`, and `.build-outputs/` plus a full workspace security scan.
  - **Not verified in this container**: Physical Android device / emulator manual QA, live GitHub Actions workflow execution on `ubuntu-latest`, live Android Backup Manager / D2D transfer restoration (`adb shell bmgr`), and Git CLI diff/status (`.git` directory is absent in this container).
* **Deviations from request**:
  - Also fixed the single pre-existing Android Lint error in `app/src/main/res/drawable/ic_launcher_background.xml` (`<color>#161B22</color>` -> `<color android:color="#161B22" />`) so CI can enforce real `:app:lintDebug` without disabling or suppressing lint.
  - Upgraded GitHub Actions JDK from `17` to `21` because Robolectric Android 16 (`@Config(sdk = [36])`) ships Java 21 bytecode (`classfile v65`), which fails under JDK 17.
  - Preserved `remix-vian-helper.zip` untouched per prior user instruction and audit rule 7.2 ("Do not delete it without understanding its purpose").
* **Known issues / follow-up**:
  - `remix-vian-helper.zip` (9.56 MB unrelated Vite/React web prototype) remains in workspace root; remove manually or instruct deletion if you no longer want it tracked in the Android repo.
  - Historical Room schemas `1.json`–`3.json` do not exist (intentionally not fabricated); future Room schema changes (`v5+`) should keep `exportSchema = true` and add `MigrationTestHelper` tests against `4.json`+.
  - After pushing to GitHub, confirm the first GitHub Actions workflow run passes cleanly on `ubuntu-latest` and run on-device QA on the built `app-debug.apk`.

---

### Entry 2026-11-28T00:40:00-08:00 — Habits Tab UI Foundation Verification, Test Fix & Build/Preview Recovery
* **Summary**: Resolve preview/build startup issue (`./gradlew` missing execute permission + container restart cleanup), verify the Habits Tab UI Foundation (`HabitsTabModels.kt`, `HabitsTabScreen.kt`, `NotesViewModel.kt`, `NotesHostScreen.kt`, `strings.xml`, `NotesStage1Test.kt`, `HabitsTabFoundationTest.kt`), fix two compact-viewport scroll assertions in `HabitsTabFoundationTest.kt`, remove container-regenerated keystore/env files, and complete full Gradle compile/test/lint/APK + `compile_applet` verification.
* **Exact files touched**:
  - `app/src/main/java/com/example/ui/habits/HabitsTabModels.kt` (created earlier, verified in this turn: UI-only enums, preview models, and isolated `HabitsDesignPreviewFixtures`)
  - `app/src/main/java/com/example/ui/habits/HabitsTabScreen.kt` (created earlier, verified in this turn: native Compose Habits/Tasks UI foundation with switcher, Sky Blue vs Amber overview cards, honest empty states, collapsible isolated layout preview, `HabitsPlannedCreationDialog`, and `@Preview` composables)
  - `app/src/main/java/com/example/ui/notes/NotesViewModel.kt` (modified earlier, verified in this turn: added UI-only `habitsSection`, `showHabitsLayoutPreview`, `habitsPlannedAddDialogTarget`, and state handlers)
  - `app/src/main/java/com/example/ui/notes/NotesHostScreen.kt` (modified earlier, verified in this turn: wired `NotesBottomTab.HABITS` to `HabitsTabScreen`, routed central `+` on Habits to `HabitsPlannedCreationDialog(CHOOSE_MODE)`, and updated `BackHandler`)
  - `app/src/main/res/values/strings.xml` (modified earlier, verified in this turn: added Habits/Tasks UI foundation string resources)
  - `app/src/test/java/com/example/NotesStage1Test.kt` (modified earlier, verified in this turn: updated `notes_15` and `notes_19` to assert `habits_tab_root`)
  - `app/src/test/java/com/example/HabitsTabFoundationTest.kt` (created earlier; updated `habits_01` and `habits_04` in this turn to call `performScrollToNode` on `habits_tab_root` `LazyColumn` for off-fold empty state cards, planned add buttons, and top switcher tabs in Robolectric's compact viewport)
  - `gradlew` (restored `+x` execute permission lost across container restart)
  - `BLUEPRINT.md`, `receipts/RECEIPTS_004.md` (updated phase status, ledger, and audit receipt)
  - Deleted container-regenerated `./debug.keystore`, `./debug.keystore.base64`, and `./.env` (zero credential values read or logged)
* **What was actually done**:
  - Diagnosed `./gradlew` `Permission denied` (`-rw-r--r--` after container restart) and restored executable bit (`chmod +x gradlew`).
  - Removed container-regenerated `./debug.keystore`, `./debug.keystore.base64`, and `./.env` per Credential Immunity & Security Scan rules.
  - Executed full offline Robolectric unit test suite + Android Lint + Debug APK assembly; diagnosed 2 compact-viewport `LazyColumn` scroll failures in `HabitsTabFoundationTest.kt` (`habits_01` line 115 and `habits_04` line 229), added `performScrollToNode` calls without weakening any assertions, and re-ran the complete verification suite to green.
  - Confirmed Room DB v4, Notes tab, Expense/Calendar placeholders, 5-slot concave bottom bar, Map/AB-1 activation boundary, and Memory Palace remain completely intact.
* **How it was verified**:
  - `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL`:
    * `ExampleUnitTest`: 69/69 passed (`0` failures, `0` errors, `0` skipped)
    * `HabitsTabFoundationTest`: 6/6 passed (`0` failures, `0` errors, `0` skipped)
    * `MapActivationSeamTest`: 34/34 passed (`0` failures, `0` errors, `0` skipped)
    * `NotesStage1Test`: 26/26 passed (`0` failures, `0` errors, `0` skipped)
    * `PoiCategoryHighlightTest`: 8/8 passed (`0` failures, `0` errors, `0` skipped)
    * Total: **143/143 unit tests passed**.
    * `:app:lintDebug`: `0` errors (57 pre-existing non-blocking warnings; `0` new warnings in Habits files).
    * `:app:assembleDebug`: built `app/build/outputs/apk/debug/app-debug.apk` (73 MB).
  - Container applet compilation (`compile_applet`): Executed after all edits, followed by a post-build workspace security scan confirming zero `.keystore`, `.base64`, `.jks`, `.p12`, `.env`, or hardcoded signing credentials remain.
  - **Not verified in this container**: Physical Android device / emulator visual & touch QA (320dp/font-scale visual check, live screen transitions) and live GitHub Actions workflow run.
* **Deviations from request**:
  - In addition to restoring `./gradlew` execute permissions and verifying `compile_applet` for the preview/dev server, completed the pending Habits Tab UI Foundation verification (`HabitsTabFoundationTest.kt` scroll fix, full Gradle test/lint/APK run, security cleanup, and Blueprint/Receipts sync) that had been interrupted by the earlier container crash.
* **Known issues / follow-up**:
  - `HabitsTabScreen.kt` (1,352 lines) should be split into focused card/dialog/preview files in `com.example.ui.habits` when Stage 2 (real persistence/forms/scheduling) begins.
  - Perform on-device visual/touch QA on the built `app-debug.apk` and confirm the next GitHub Actions run passes on `ubuntu-latest`.

---

### Entry 2026-11-28T12:35:00-08:00 — Habits & Tasks Unified PWA Grid Redesign
* **Summary**: Redesign the Habits tab inside the Notes workspace into a compact Loop-Habit / Vian Helper PWA-inspired unified 4-day grid combining recurring Habits and finite Tasks in one scrolling list, remove obsolete switcher/overview/preview/roadmap cards, keep Room DB v4 and unrelated tabs untouched, clean sensitive regenerated files, and verify compile, tests, lint, and APK build.
* **Exact files touched**:
  - `app/src/main/java/com/example/ui/habits/HabitsTabModels.kt` (replaced switcher/preview models with `HabitsDateColumn`, `buildRecentHabitDateColumns`, `HabitKind`, `HabitTargetComparison` [`AT_LEAST`/`AT_MOST`/`EXACTLY`], `HabitDayCellState`, `resolveHabitDayCellState`, `TaskQuotaStatus`, `SubHabitGridRow`, `HabitGridItem.HabitRow`, `HabitGridItem.TaskRow`, and `HabitsAddDialogStep`)
  - `app/src/main/java/com/example/ui/habits/HabitsTabScreen.kt` (redesigned into pinned 4-day date header + compact unified `LazyColumn` grid inside a shared horizontal-scroll container for `< 360dp` screens; flat rows with circular progress rings, non-color-only day states, inline Combination sub-habit expansion aligned column-for-column with parent rows, Amber finite quota/deadline Task rows without recurring missed-day crosses, compact unified empty state, honest `HabitsAddChooserDialog`, and strictly private `@Preview` fixtures)
  - `app/src/main/java/com/example/ui/notes/NotesViewModel.kt` (removed obsolete `habitsSection`/`showHabitsLayoutPreview`; added `habitGridItems`, `expandedCombinationHabitIds`, `habitsAddDialogStep`, and handlers)
  - `app/src/main/java/com/example/ui/notes/NotesHostScreen.kt` (wired `NotesBottomTab.HABITS` to redesigned `HabitsTabScreen`, routed central `+` on Habits to `openHabitsAddChooser()`, rendered `HabitsAddChooserDialog`, and updated `BackHandler`; left Notes, Expense, Calendar, TopAppBar, and 5-slot bottom bar untouched)
  - `app/src/main/res/values/strings.xml` (removed obsolete Habits switcher/overview/preview/roadmap strings; added unified grid & honest Add chooser strings)
  - `app/src/test/java/com/example/HabitsTabFoundationTest.kt` (updated and expanded from 6 to 9 unit & Compose UI tests covering all 13 redesign verification criteria)
  - `gradlew` (restored `+x` execute permission after container restart)
  - `BLUEPRINT.md`, `receipts/RECEIPTS_004.md` (updated phase status, ledger, and receipts log)
  - Removed container-regenerated `./debug.keystore`, `./debug.keystore.base64`, and `./.env` without reading or printing contents; preserved `./.gradle/` local cache (excluded by `.gitignore`)
* **What was actually done**:
  - Completed mandatory repository/security preflight against GitHub `Viabhron-Core-Dev/Vian-map-note` `main` (`5724c5ff10f354eb26439e5e1cb87bc5ea49897b`), removed sensitive regenerated files, confirmed `.gitignore` excludes `.gradle`, `.env`, `debug.keystore`, `debug.keystore.base64`, and confirmed `app/build.gradle.kts` reads signing credentials strictly from environment variables.
  - Replaced the card/switcher Habits UI with the compact unified 4-day PWA-style native Compose grid supporting Yes/No, Measurable (`At least`/`At most`/`Exactly`), inline Combination sub-habit expansion, and Amber finite-quota Tasks in one list, with an honest empty state and honest `New Habit`/`New Task` chooser dialog (no fake saves, no Room/schema/migration changes).
  - Caught and fixed two `assertContentDescriptionContains(..., substring = true)` Compose test assertions during verification and re-ran the full test/lint/APK suite cleanly.
* **How it was verified**:
  - `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL`:
    * `ExampleUnitTest`: 69/69 passed (`0` failures, `0` errors, `0` skipped)
    * `HabitsTabFoundationTest`: 9/9 passed (`0` failures, `0` errors, `0` skipped)
    * `MapActivationSeamTest`: 34/34 passed (`0` failures, `0` errors, `0` skipped)
    * `NotesStage1Test`: 26/26 passed (`0` failures, `0` errors, `0` skipped)
    * `PoiCategoryHighlightTest`: 8/8 passed (`0` failures, `0` errors, `0` skipped)
    * Total: **146/146 unit & Compose UI tests passed**.
    * `:app:lintDebug`: `0` errors (57 pre-existing warnings; `0` issues in modified Habits/Notes files).
    * `:app:assembleDebug`: `app/build/outputs/apk/debug/app-debug.apk` (73 MB).
  - Container applet compilation (`compile_applet`): Executed after final edits, followed by post-build security scan confirming zero `.keystore`, `.base64`, `.jks`, `.p12`, or `.env` files remain on disk.
  - **Not verified in this container**: Local Git branch/commit creation (`.git` directory is absent in this AI Studio container), physical Android device visual/touch QA, and live GitHub Actions workflow execution.
* **Deviations from request**:
  - Could not create a local Git feature branch or run `git status` inside the container because `.git` does not exist in Google AI Studio's workspace container; export via AI Studio GitHub settings to a feature branch instead of pushing directly to `main`.
* **Known issues / follow-up**:
  - Habit/Task creation, Room persistence, scheduling engine, detail views, and cell check-in persistence remain deliberately unimplemented (next stage).
  - Perform physical-device QA on `app-debug.apk` (narrow screens, large font scale, pinned date header, empty state, and bottom-bar tab transitions).

---

### Entry 2026-11-28T12:47:00-08:00 — Post-Preview Security Artifact Cleanup
* **Summary**: Delete AI Studio preview-regenerated `./debug.keystore` and `./.build-outputs/app-debug.apk` without reading contents, preserve `./.gradle/`, verify removal and `.gitignore` exclusions, and make no code changes.
* **Exact files touched**:
  - `debug.keystore` (deleted without reading)
  - `.build-outputs/app-debug.apk` (deleted)
  - `receipts/RECEIPTS_004.md` (appended this entry)
* **What was actually done**:
  - Removed `./debug.keystore` and `./.build-outputs/app-debug.apk` via `rm -f` without inspecting keystore contents.
  - Verified both paths no longer exist (`No such file or directory`), confirmed zero `.keystore`, `.jks`, `.p12`, `.base64`, `.env`, or `local.properties` files remain on disk, confirmed `./.gradle/` remains intact, and verified `.gitignore` excludes `.gradle`, `.build-outputs/`, `.env`, `.env.*`, `debug.keystore`, `debug.keystore.base64`, `*.keystore`, and `*.apk`.
  - Made zero source-code, resource, Gradle, or build changes.
* **How it was verified**: Local filesystem scan and `.gitignore` inspection only (no build or test run executed, per instruction not to make code changes and to avoid regenerating `debug.keystore`).
* **Deviations from request**: None (only appended this mandatory Receipts log entry).
* **Known issues / follow-up**: Triggering AI Studio's preview/dev-server launcher or `compile_applet` again will regenerate `./debug.keystore` and `./.build-outputs/app-debug.apk`; re-verify they are absent before exporting to GitHub.

---

### Entry 2026-11-29T13:02:00-08:00 — Habits & Tasks Functional Implementation (Persistence, Tracking, History & Statistics)
* **Summary**: Implement full Room v5 persistence, scheduling, revision-aware history, native creation/edit/management flows, live 4-day grid tracking, and native Compose Canvas detail/statistics/charts behind the approved Habits & Tasks unified 4-day grid without redesigning the grid or altering unrelated modules.
* **Exact files touched**:
  - Created:
    * `app/src/main/java/com/example/data/db/HabitsEntities.kt` (5 Room entities: `HabitItemEntity`, `HabitSubItemEntity`, `HabitConfigRevisionEntity`, `HabitRecordEntity`, `TaskProgressLogEntity`, `HabitBundleRelation`, and `HabitsDao` using `@Upsert` for mutable rows and `@Insert(onConflict = OnConflictStrategy.ABORT)` for append-only revisions/logs)
    * `app/src/main/java/com/example/data/habits/HabitsDomainModels.kt` (domain models, `HabitLocalCalendar` ISO Mon–Sun week & timezone utilities, input validation, and JSON codecs)
    * `app/src/main/java/com/example/data/habits/HabitsAnalyticsEngine.kt` (revision-aware schedule/target evaluation, Weekly Target non-missed semantics, daily/weekly streak & completion-rate engine with `"Insufficient history"` guard, Combination rollup, finite Task quota/progress analytics without habit streaks, and grid-row projection)
    * `app/src/main/java/com/example/data/habits/HabitsRepository.kt` (observable Room flows, CRUD, atomic append-only config revisions, check-ins, measurable entries, task progress increments, pause/resume, archive/restore, soft-delete preserving history, reorder, and privacy-safe diagnostics)
    * `app/src/main/java/com/example/ui/habits/HabitsViewModel.kt` (focused Habits state holder, in-flight check-in race guard, editor/prompt/archive/reorder/delete/detail state and events)
    * `app/src/main/java/com/example/ui/habits/HabitsEditorDialogs.kt` (`HabitEditorDialog`, `TaskEditorDialog`, `MeasurableInputDialog`, `TaskProgressDialog`, `HabitsArchivedDialog`, `HabitsReorderDialog`, `HabitDeleteConfirmDialog`)
    * `app/src/main/java/com/example/ui/habits/HabitsDetailScreen.kt` (native Compose `Canvas` Habit & Task detail, history, sub-habit breakdown, period selector, KPI cards, daily/weekly/measurable/cumulative task charts)
    * `app/schemas/com.example.data.db.AppDatabase/5.json` (genuine KSP-generated Room v5 schema, 56,519 bytes, 17 tables; `4.json` untouched at 33,396 bytes)
    * `app/src/test/java/com/example/HabitsFunctionalTest.kt` (9 comprehensive tests covering v4->v5 migration, `ON DELETE RESTRICT`, reopen persistence, revision-aware history, archive/restore, soft-delete, combination rollup & removed children, race safety, reorder, weekly Mon–Sun target & week streaks, custom weekdays/specific dates/timezones/future guard, paused windows & `"Insufficient history"`, measurable comparisons & task quota lifecycle, and Log Keeper privacy canary)
  - Modified:
    * `app/src/main/java/com/example/data/db/AppDatabaseContract.kt` (`CURRENT_VERSION = 5`)
    * `app/src/main/java/com/example/data/db/AppDatabase.kt` (registered 5 Habits entities, exposed `habitsDao()`, added explicit non-destructive `MIGRATION_4_5`, preserved `.fallbackToDestructiveMigration(false)` and `MIGRATION_1_2`/`2_3`/`3_4`)
    * `app/src/main/java/com/example/ui/habits/HabitsTabModels.kt` (added `HabitDayCellState.WeeklyOpen`, optional `isArchived` flag, and helper formatting updates)
    * `app/src/main/java/com/example/ui/habits/HabitsTabScreen.kt` (wired live cell clicks, task progress zone clicks, item detail clicks, loading/error states, and `WeeklyOpen` rendering while keeping approved 4-day grid layout intact)
    * `app/src/main/java/com/example/ui/notes/NotesViewModel.kt` (removed temporary UI-only placeholder Habits grid/chooser state so `HabitsViewModel` owns Habits logic)
    * `app/src/main/java/com/example/ui/notes/NotesHostScreen.kt` (integrated `HabitsViewModel`, `HabitsDetailScreen`, `HabitsFunctionalOverlays`, Habits overflow menu Archive/Reorder actions, `ON_RESUME` date refresh, `BackHandler` delegation, and stale snackbar dismissal when opening detail)
    * `app/src/main/res/values/strings.xml` (added native Habits editor, tracking, management, detail, and chart string resources)
    * `app/src/test/java/com/example/ExampleUnitTest.kt` (updated v1->v5, v2->v5 migration tests and `test69` exported `5.json` 17-table verification)
    * `app/src/test/java/com/example/NotesStage1Test.kt` (updated v3->v5 migration test)
    * `app/src/test/java/com/example/MapActivationSeamTest.kt` (aligned constructor/DB version expectations where needed)
    * `app/src/test/java/com/example/HabitsTabFoundationTest.kt` (updated tests for live `HabitsViewModel`/`HabitsRepository` and added `habits_10` end-to-end check-in, measurable dialog, task progress, Habit Detail, and Task Detail UI flow)
    * `BLUEPRINT.md`, `receipts/RECEIPTS_004.md` (updated Phase Habits-2 status, ledger, and audit receipt)
  - Deleted (post-build security hygiene, zero contents read/logged):
    * `debug.keystore`, `debug.keystore.base64`, `.env`, `.build-outputs/app-debug.apk` (container-regenerated artifacts removed; `.gradle/` preserved intact)
* **What was actually done**:
  - Audited existing Room v4 schema, Notes/Habits UI foundation, and `/remix-vian-helper.zip` behavioral reference without copying PWA architecture or its weekly-treated-as-daily bug.
  - Built normalized Room v5 schema with `MIGRATION_4_5`, `ON DELETE RESTRICT` foreign keys, `@Upsert` in-place updates (fixing an initial SQLite `ON DELETE RESTRICT` constraint conflict encountered when `@Insert(REPLACE)` attempted row replacement), and append-only `habit_config_revisions` so edits/pauses/archives never mutate or distort historical records.
  - Implemented `HabitsAnalyticsEngine` and `HabitsRepository` supporting Yes/No, Measurable (`At least`/`At most`/`Exactly`), Combination (ordered children + derived parent progress + removed-child history), finite Tasks (quota, optional deadline, dated progress increments, zero habit streaks), and all 4 schedule types (Daily, Weekly Target ISO Mon–Sun with `WEEKLY_OPEN` non-missed unselected days, Custom Weekdays, Specific Dates).
  - Connected `HabitsViewModel` to the approved 4-day unified grid in `HabitsTabScreen` and `NotesHostScreen`, built all native creation/edit/check-in/archive/reorder/delete dialogs plus native Compose `Canvas` Detail/History/Charts screen, and fixed a stale-snackbar/viewport click interception in `NotesHostScreen` + `habits_10`.
* **How it was verified**:
  - Local Gradle build, unit/UI tests, Android Lint, and Debug APK assembly (offline Robolectric):
    `chmod +x gradlew && JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL` (4m 22s):
    * `ExampleUnitTest`: 69 passed, 0 failed, 0 errors, 0 skipped (includes v1->v5, v2->v5 migrations & `5.json` 17-table verification)
    * `HabitsFunctionalTest`: 9 passed, 0 failed, 0 errors, 0 skipped (includes v4->v5 migration preserving Map + Notes data, `ON DELETE RESTRICT`, persistence, scheduling, analytics, and privacy canary)
    * `HabitsTabFoundationTest`: 10 passed, 0 failed, 0 errors, 0 skipped
    * `MapActivationSeamTest`: 34 passed, 0 failed, 0 errors, 0 skipped
    * `NotesStage1Test`: 26 passed, 0 failed, 0 errors, 0 skipped (includes v3->v5 migration)
    * `PoiCategoryHighlightTest`: 8 passed, 0 failed, 0 errors, 0 skipped
    * Total: **156/156 passed**, 0 failures, 0 errors, 0 skipped.
    * `:app:lintDebug`: **0 errors**, 59 total warnings across repo (**0 warnings** in any Habits Kotlin file; 2 non-blocking warnings in newly added `strings.xml` lines 130 `TypographyDashes` and 157 `PluralsCandidate`).
    * `:app:assembleDebug`: produced `app/build/outputs/apk/debug/app-debug.apk` (76,364,462 bytes / 72.83 MiB).
  - Applet compilation (`compile_applet`): `Build succeeded - the applet is compiled`.
  - Security scan: confirmed zero `.keystore`, `.jks`, `.p12`, `.base64`, `.env`, `local.properties`, stray `.apk`/`.aab` outside `app/build/`, or hardcoded secrets; `.gitignore` exclusions and env-only `signingConfigs` verified; `.gradle/` intact.
  - **Not tested / unverified in this container**: Physical Android device or emulator visual/touch QA, real OS process death/restart restoration, system clock/timezone/midnight rollover on live device, and Git CLI status/branching (`.git` directory is absent in container).
* **Deviations from request**:
  - Reminders/notifications remain explicitly deferred per Section 1 scope boundary.
  - Local Git diff/branching could not run because `.git` is absent in the AI Studio workspace container.
* **Known issues / follow-up**:
  - 2 minor non-blocking Lint warnings in `strings.xml` (line 130 `TypographyDashes`, line 157 `PluralsCandidate`) can be tidied in a future polish pass if desired.
  - Physical-device manual QA on `app-debug.apk` and GitHub export/CI run on `ubuntu-latest` remain pending.

---

### Entry 2026-11-30T11:30:00-08:00 — Room v5 Schema Export Generation & Workspace Preservation
* **Summary**: Clean container-regenerated security artifacts, freshly generate the genuine Room v5 exported schema (`app/schemas/com.example.data.db.AppDatabase/5.json`) via Room's KSP processor without manual authoring, register it in the AI Studio workspace without altering any bytes, verify `4.json` remains unchanged, and run compile and schema/migration unit tests.
* **Exact files touched**:
  - `app/schemas/com.example.data.db.AppDatabase/5.json` (deleted stale file, freshly regenerated by Room/KSP via `:app:kspDebugKotlin --rerun-tasks`, then registered byte-identically into the AI Studio workspace; `56,519` bytes, SHA-256 `8c1c0c7892107c89d682a4737545093b2ff71849077dd170f64cebd91e0b532b`, `database.version = 5`, `identityHash = b9fcc7edbc5eabfe976a10f4ff4f21be`, 17 entities)
  - `receipts/RECEIPTS_004.md` (appended this entry)
  - Deleted container-regenerated `debug.keystore`, `debug.keystore.base64`, and `.build-outputs/app-debug.apk` without reading contents (`.gradle/` preserved intact)
  - Untouched: `app/schemas/com.example.data.db.AppDatabase/4.json` (`33,396` bytes, SHA-256 `7c1c0709135a8e486aa2c507c878e488aa7f7ea8f1fd1bc432e1deec3a4c6ddb`), all Kotlin/Gradle/UI/database/migration/test source files
* **What was actually done**:
  - Removed container-regenerated `debug.keystore`, `debug.keystore.base64`, and `.build-outputs/app-debug.apk` per security protocol.
  - Inspected `AppDatabase.kt`, `AppDatabaseContract.kt` (`CURRENT_VERSION = 5`), `HabitsEntities.kt`, `NotesEntities.kt`, `app/build.gradle.kts` (`arg("room.schemaLocation", "$projectDir/schemas")`), and `ExampleUnitTest.kt` (`test69_exportedRoomV4SchemaMatchesCurrentDatabaseEntities`, which already validates `schemas/com.example.data.db.AppDatabase/5.json`, `database.version == 5`, and all 17 tables).
  - Removed prior `5.json` and executed `./gradlew :app:kspDebugKotlin --rerun-tasks --console=plain` to generate `5.json` directly from the Room KSP compiler.
  - Verified JSON validity, `formatVersion = 1`, `database.version = 5`, genuine `identityHash = b9fcc7edbc5eabfe976a10f4ff4f21be`, `setupQueries`, all 17 entities (including `habits`, `habit_sub_habits`, `habit_config_revisions`, `habit_records`, `task_progress_logs`), all `ON DELETE RESTRICT` foreign keys and indices, untouched `4.json`, and zero fabricated `1.json`–`3.json`.
  - Registered `5.json` via AI Studio's workspace file tool with zero diff and verified identical SHA-256 (`8c1c0c7892107c89d682a4737545093b2ff71849077dd170f64cebd91e0b532b`) afterward.
  - **Status Distinction**:
    * Schema generated and verified locally: **Yes** (`:app:kspDebugKotlin --rerun-tasks` + JSON/SHA-256 inspection + 156/156 unit tests).
    * Schema included in the AI Studio project workspace: **Yes** (present at `/app/schemas/com.example.data.db.AppDatabase/5.json` and registered through the workspace file layer).
    * Schema actually present in GitHub after manual push: **NOT YET VERIFIED** (no Git/GitHub operation was attempted; user will push and verify independently on GitHub).
* **How it was verified**:
  - `./gradlew :app:kspDebugKotlin --rerun-tasks --console=plain` -> `BUILD SUCCESSFUL in 17s` (2 actionable tasks: 2 executed).
  - `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --console=plain` -> `BUILD SUCCESSFUL in 1m 15s`:
    * `ExampleUnitTest`: 69 passed, 0 failed, 0 errors, 0 skipped (includes `test69` v5 schema export check + v1->v5 & v2->v5 migrations)
    * `HabitsFunctionalTest`: 9 passed, 0 failed, 0 errors, 0 skipped (includes v4->v5 migration + `ON DELETE RESTRICT`)
    * `HabitsTabFoundationTest`: 10 passed, 0 failed, 0 errors, 0 skipped
    * `MapActivationSeamTest`: 34 passed, 0 failed, 0 errors, 0 skipped
    * `NotesStage1Test`: 26 passed, 0 failed, 0 errors, 0 skipped (includes v3->v5 migration)
    * `PoiCategoryHighlightTest`: 8 passed, 0 failed, 0 errors, 0 skipped
    * Total: **156/156 passed**, 0 failures, 0 errors, 0 skipped.
  - Post-run security scan confirmed zero `.keystore`, `.jks`, `.p12`, `.base64`, `.env`, `local.properties`, or stray `.apk`/`.aab` outside `app/build/`; `.gradle/` intact.
  - Not verified: GitHub presence after user's manual push, physical-device execution, and local `git status` (`.git` absent in container).
* **Deviations from request**: None. Left `ExampleUnitTest.test69_exportedRoomV4SchemaMatchesCurrentDatabaseEntities` method name unchanged to avoid unnecessary code diffs since it already validates `CURRENT_VERSION` (`5.json`) and all 17 tables.
* **Known issues / follow-up**: Confirm `app/schemas/com.example.data.db.AppDatabase/5.json` appears in the GitHub diff/commit after manual push from AI Studio and that GitHub Actions passes on `main`.

---

### Entry 2026-11-30T11:51:00-08:00 — Post-Preview Keystore Cleanup (Pre-Export Hygiene)
* **Summary**: Delete AI Studio preview-regenerated `/debug.keystore` (and any companion preview artifacts) without reading contents, preserve `.gradle/` and Room schemas, and leave codebase untouched for manual GitHub export.
* **Exact files touched**:
  - `debug.keystore` (deleted without reading; also ran cleanup for `debug.keystore.base64`, `.env`, `.build-outputs/app-debug.apk`)
  - `receipts/RECEIPTS_004.md` (appended this entry)
* **What was actually done**:
  - Removed `/debug.keystore` and confirmed zero `.keystore`, `.jks`, `.p12`, `.base64`, `.env`, `local.properties`, or stray `.apk`/`.aab` files remain outside `app/build/`.
  - Confirmed `.gradle/` remains intact, `.gitignore` excludes all sensitive/build artifact patterns, and both `app/schemas/com.example.data.db.AppDatabase/4.json` (SHA-256 `7c1c0709...c6ddb`) and `5.json` (SHA-256 `8c1c0c78...532b`) remain intact.
  - Made zero code, Gradle, schema, or build modifications and attempted no GitHub operations.
* **How it was verified**: Local filesystem scan, `.gitignore` inspection, and `sha256sum` check only (no build executed so `debug.keystore` is not regenerated).
* **Deviations from request**: None.
* **Known issues / follow-up**: Export to GitHub directly before triggering the AI Studio preview launcher again (which regenerates `debug.keystore`), and verify `5.json` is included on GitHub after pushing.



---

### Entry 2026-12-01T10:48:00-08:00 — Habits & Tasks Date-Cell Gestures, Daily Notes (Room v6), Multi-Select & uHabits Card Polish
* **Summary**: Remove exposed `.env`/preview keystore artifacts, implement Habits & Tasks date-cell tap/long-press gestures (Yes/No daily notes, atomic Measurable `+1`/dialog, 4-column date-scoped Task cells), Room v6 migration + genuine KSP `6.json` export, top-level Multi-Select mode (bulk Archive & confirmed bulk soft-Delete with partial-failure reporting), and uHabits-inspired rounded card layout without altering unrelated tabs or scheduling semantics.
* **Exact files touched**:
  - Data & Room v6:
    * `app/src/main/java/com/example/data/db/HabitsEntities.kt` (added `@ColumnInfo(defaultValue = "") val note: String = ""` to `HabitRecordEntity`)
    * `app/src/main/java/com/example/data/db/AppDatabaseContract.kt` (`CURRENT_VERSION = 6`)
    * `app/src/main/java/com/example/data/db/AppDatabase.kt` (added and registered non-destructive `MIGRATION_5_6`, preserved `MIGRATION_1_2`–`4_5` and `.fallbackToDestructiveMigration(false)`)
    * `app/schemas/com.example.data.db.AppDatabase/6.json` (generated genuinely via `:app:kspDebugKotlin --rerun-tasks` and registered byte-identically into AI Studio workspace; `56,738` bytes, SHA-256 `c0efe36446104f8c3b515182c7acf5f45eb03af65362c30fa634fe2fae8fc7e9`, `version = 6`, `identityHash = 9ee0a5b2377a0955adccb7a45c30841d`, 17 entities; `4.json` and `5.json` untouched)
    * `app/src/main/java/com/example/data/habits/HabitsDomainModels.kt` (added `HabitRecordModel.note`, `BulkHabitActionResult`, `HabitsValidator.MAX_DAILY_NOTE_LENGTH = 500` & `validateDailyNote`)
    * `app/src/main/java/com/example/data/habits/HabitsRepository.kt` (preserved `note` across check-in/measurable/clear operations; added atomic `incrementMeasurableValue` using `BigDecimal` under `writeMutex`, `saveHabitDailyNote` with privacy-safe diagnostics, `archiveItems`, and `softDeleteItems`)
    * `app/src/main/java/com/example/data/habits/HabitsAnalyticsEngine.kt` (added `EvaluatedHabitDay.dailyNote`, `hasLogValue` isolation so note-only records never count as completed or affect streaks/rates/weekly counts, and projected `dayHasNotes` + `TaskRow.dailyUnits`)
  - UI, ViewModel & Resources:
    * `app/src/main/java/com/example/ui/habits/HabitsTabModels.kt` (added `dayHasNotes` on `HabitRow`/`SubHabitGridRow`, `dailyUnits` on `TaskRow`)
    * `app/src/main/java/com/example/ui/habits/HabitsViewModel.kt` (added `DailyNotePromptState`, `TaskProgressPromptState.dateIso`, multi-select & bulk archive/delete state/actions with active-ID pruning and honest partial-failure reporting, non-dropping Measurable/Task `+1` handlers, and `handleBackPress()` selection exit)
    * `app/src/main/java/com/example/ui/habits/HabitsTabScreen.kt` (refactored rows into uHabits-inspired `12.dp` rounded `Surface` cards with `8.dp` spacing and `8.dp` inset aligned with `HabitsDateHeaderRow`; grouped Combination sub-habits inside parent cards; replaced Task single right quota zone with 4 aligned `TaskDayCell`s; wired `combinedClickable` tap/long-press on cells & info areas; added note indicator dot and multi-select visual styling)
    * `app/src/main/java/com/example/ui/habits/HabitsEditorDialogs.kt` (added date subtitle to `TaskProgressDialog`, added `HabitDailyNoteDialog` and `HabitsBulkDeleteConfirmDialog`)
    * `app/src/main/java/com/example/ui/habits/HabitsDetailScreen.kt` (displayed saved daily notes and edit-note button in `HabitHistoryRow`)
    * `app/src/main/java/com/example/ui/notes/NotesHostScreen.kt` (added `habits_selection_topbar`, cleared selection on tab change/add, wired new callbacks and dialogs)
    * `app/src/main/res/values/strings.xml` (added daily note, task date cell, and multi-select string resources)
  - Tests, Docs & Hygiene:
    * `app/src/test/java/com/example/ExampleUnitTest.kt`, `NotesStage1Test.kt`, `MapActivationSeamTest.kt` (updated migration chains with `MIGRATION_5_6`, `CURRENT_VERSION = 6`, and verified `4.json`/`5.json`/`6.json` + `habit_records.note`)
    * `app/src/test/java/com/example/HabitsFunctionalTest.kt` (added `functional_10`–`functional_13`: authentic `5.json`-seeded v5->v6 migration, concurrent `+1` measurable increments & decimal preservation, daily-note analytics isolation & privacy canary, task date-scoped logs, and bulk partial failures)
    * `app/src/test/java/com/example/HabitsTabFoundationTest.kt` (updated `habits_06` & `habits_10`, added `habits_11`–`habits_13` for daily notes, multi-select & sub-habit isolation, and uHabits card layout)
    * `BLUEPRINT.md`, `receipts/RECEIPTS_004.md` (updated Phase Habits-2.1 status, ledger, and audit receipt)
    * Deleted `.env`, `debug.keystore`, `debug.keystore.base64`, `.build-outputs/app-debug.apk` without reading contents (`.env.example`, `.gitignore`, `.gradle/` intact)
* **What was actually done**:
  - Audited existing Habits entities, repository, analytics engine, ViewModel, Compose UI, Room schemas, and tests before modifying code.
  - Implemented Room v6 `habit_records.note` with `MIGRATION_5_6`, KSP-exported `6.json`, atomic `writeMutex` + `BigDecimal` Measurable `+1` increments, date-scoped 4-column Task cells, Yes/No daily notes isolated from completion/streaks/Log Keeper, top-level Multi-Select with bulk Archive and confirmed bulk soft-Delete, and uHabits-inspired card styling with 0.0 dp header-to-column alignment.
  - Resolved compile/test issues found during verification (missing `onOpenHabitDailyNote` parameter in `HabitDetailContent`, missing `remember` import in `HabitsEditorDialogs.kt`, canonical `recordKey` and authentic `5.json` seeding in `functional_10`, and Compose merged-semantics/viewport scrolling assertions in `habits_06`, `habits_11`, `habits_12`).
* **How it was verified**:
  - Local build & fresh tests (offline Robolectric):
    `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --rerun :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL`:
    * `ExampleUnitTest`: 69 passed, 0 failed, 0 skipped
    * `HabitsFunctionalTest`: 13 passed, 0 failed, 0 skipped
    * `HabitsTabFoundationTest`: 13 passed, 0 failed, 0 skipped
    * `MapActivationSeamTest`: 34 passed, 0 failed, 0 skipped
    * `NotesStage1Test`: 26 passed, 0 failed, 0 skipped
    * `PoiCategoryHighlightTest`: 8 passed, 0 failed, 0 skipped
    * Total: **163/163 passed** (`0` failed, `0` skipped; executed freshly with `--rerun`).
    * `:app:lintDebug`: **0 errors** (63 pre-existing/non-blocking warnings across repo; 0 Kotlin warnings in Habits files).
    * `:app:assembleDebug`: built `app/build/outputs/apk/debug/app-debug.apk` (76,808,360 bytes / 73.25 MiB).
  - Room v6 schema verified locally via `:app:kspDebugKotlin --rerun-tasks`, JSON/SHA-256 inspection, and workspace registration; GitHub presence after manual push is **not yet verified**.
  - Post-build security scan confirmed zero `.keystore`, `.jks`, `.p12`, `.base64`, `.env`, `local.properties`, or stray `.apk`/`.aab` files outside `app/build/`.
  - **Not tested in this container**: Physical Android device / emulator touch feel, gesture timing, real upgrade from a v5 install, visual card spacing, and GitHub push/CI execution.
* **Deviations from request**: None (intentionally skipped running `compile_applet` after final cleanup because AI Studio's preview wrapper regenerates `debug.keystore` and `.build-outputs/app-debug.apk`; full Gradle compile, fresh unit/UI tests, Android Lint, and Debug APK assembly all passed directly via `./gradlew`).
* **Known issues / follow-up**:
  - Perform physical-device QA on the built APK (gestures, daily notes, v5->v6 upgrade, multi-select, narrow screens, and 1.3x font scale) and verify `app/schemas/com.example.data.db.AppDatabase/6.json` is included on GitHub after manual export/push.


---

### Entry 2026-12-02T13:20:00-08:00 — Expense v1 CI Repair & Completion (Currency Validation Fix, UI Semantics & Test Suite Repair, Security Cleanup)
* **Summary**: Preflight-verify workspace parity against GitHub commit `123dbab08a5211d0e53c00e012bf093055d390bf`, fix `ExpenseRepository.setDefaultCurrencyCode()` fallback-before-validation bug with regression tests, repair all 7 failing `ExpenseTabUiTest` tests and minimal production semantics, remove generated keystore/APK artifacts, run full compile/test/lint/APK verification, and update Blueprint & Receipts.
* **Exact files touched**:
  - Production code:
    * `app/src/main/java/com/example/data/expense/ExpenseRepository.kt` (trimmed and uppercased raw `code` with `Locale.US` and validated via `ExpenseCurrencyCatalog.isSupportedCode()` before persisting, removing premature `normalizeCode()` fallback to `INR`)
    * `app/src/main/java/com/example/ui/expense/ExpenseTabScreen.kt` (moved `combinedClickable(onClick, onLongClick)` from inner `Row` to outer `ExpenseOutingCard` `Surface` and removed redundant nested handler; added `Modifier.semantics(mergeDescendants = true) {}` to expanded outing `Column` and `ExpenseExpandedLineItemRow` to retain semantic boundaries)
    * `app/src/main/java/com/example/ui/expense/ExpenseComposerScreen.kt` (moved `testTag("expense_composer_currency_badge")` from badge `Surface` onto currency-code `Text`)
    * `app/src/main/java/com/example/ui/expense/ExpenseDialogs.kt` (added `testTag("expense_currency_options_list")` to `LazyColumn` in `ExpenseCurrencyPickerDialog`)
  - Tests:
    * `app/src/test/java/com/example/ExpenseFunctionalTest.kt` (added `expense_09_setDefaultCurrencyCodeValidationAndPersistenceRegression` covering valid, lowercase, whitespace-padded, unsupported, blank, and malformed currency inputs and verifying unchanged persisted preference on rejection)
    * `app/src/test/java/com/example/ExpenseTabUiTest.kt` (aligned production tags across Tests 01–07, added `substring = true` for formatted currency/amount assertions, seeded valid `Pharmacy`/`Medicine` category in Test 03, used `performScrollToNode(hasTestTag(...))` on `expense_currency_options_list` and `expense_outings_list`, added viewport scrolling + state waits in Tests 02 and 04, and added historical-currency immutability assertions in Test 06)
  - Docs & Security Cleanup:
    * `BLUEPRINT.md` (updated Section 4 and Section 5 with Phase Expense-1 completion and CI repair ledger; note actual workspace file is root `/BLUEPRINT.md`, no `blueprint/` subdirectory exists)
    * `receipts/RECEIPTS_004.md` (appended this entry)
    * Removed generated container artifacts without reading contents: `/debug.keystore`, `/debug.keystore.base64`, `/.build-outputs/app-debug.apk`
* **What was actually done**:
  - Verified byte-for-byte SHA-1 parity across all 22 files of GitHub commit `123dbab08a5211d0e53c00e012bf093055d390bf` before editing (`0` diffs; workspace has no `.git` directory).
  - Fixed `ExpenseRepository.setDefaultCurrencyCode()` so blank, unsupported, or malformed currency codes return `Result.failure(IllegalArgumentException)` and leave the stored preference intact instead of silently normalizing to `INR`.
  - Repaired UI semantics (`ExpenseOutingCard` full-card click/long-press, `expense_composer_currency_badge` on currency-code `Text`, `expense_currency_options_list` on currency picker `LazyColumn`) and fixed all 7 `ExpenseTabUiTest` failures.
  - Diagnosed Test 04 empirically: `ExpenseDeleteItemConfirmDialog` functioned properly in production; failure occurred because expanded line items and footer actions sat beneath the compact Robolectric viewport / bottom navigation bar, requiring list scrolling before tapping `expense_delete_item_*` and `expense_delete_outing_*`, plus state synchronization via `waitUntil`.
  - Preserved Room v7, `MIGRATION_1_2`..`6_7`, authentic `4.json`..`7.json`, backup rules, and unrelated Notes/Habits/Map/Calendar modules untouched; intentionally did NOT refactor `ExpenseItemEntity` item-level `isArchived`/`archivedAt`/`deletedWithOuting` (documented separately as a design deviation).
* **How it was verified**:
  - Local Gradle build & fresh unit/UI tests (offline Robolectric):
    * `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --rerun-tasks --console=plain` -> `BUILD SUCCESSFUL`:
      - `com.example.ExampleUnitTest`: 69 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.ExpenseFunctionalTest`: 9 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.ExpenseTabUiTest`: 7 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.HabitsFunctionalTest`: 13 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.HabitsTabFoundationTest`: 13 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.MapActivationSeamTest`: 34 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.NotesStage1Test`: 26 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.PoiCategoryHighlightTest`: 8 passed, 0 failed, 0 errors, 0 skipped
      - **Total: 179/179 passed, 0 failed, 0 errors, 0 skipped.**
    * `./gradlew :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL`:
      - `:app:lintDebug`: **0 errors**, 66 warnings (`app/build/reports/lint-results-debug.xml`)
      - `:app:assembleDebug`: built `app/build/outputs/apk/debug/app-debug.apk` (`76,324,447` bytes)
  - Workspace security scan confirmed `/debug.keystore`, `/debug.keystore.base64`, `/.build-outputs/app-debug.apk`, `/.env`, and `/local.properties` do not exist, zero stray `.keystore`/`.jks`/`.p12`/`.apk`/`.aab` files exist outside `app/build/`, and `app/build.gradle.kts` reads signing credentials strictly from `System.getenv(...)`.
  - **Not tested in this container**: Physical Android device / emulator manual QA, live GitHub Actions CI run after push, and real Room v6 -> v7 upgrade on physical hardware. Changes are **NOT pushed to GitHub** (no `.git` directory in container).
* **Deviations from request**:
  - Updated `/BLUEPRINT.md` (the project's actual blueprint path) because no `blueprint/` subdirectory exists in the repository.
  - Ran the 4 required Gradle tasks across two consecutive invocations (`:app:compileDebugKotlin :app:testDebugUnitTest --rerun-tasks` followed by `:app:lintDebug :app:assembleDebug`) after a combined single invocation hit the container tool's 6-minute HTTP stream timeout.
  - Preserved `ExpenseItemEntity`'s item-level `isArchived`/`archivedAt`/`deletedWithOuting` columns/behavior per instructions rather than refactoring Room v7 mid-repair; reported separately for owner decision.
* **Known issues / follow-up**:
  - Export/push workspace changes to GitHub via AI Studio settings and confirm GitHub Actions CI passes on the pushed commit.
  - Decide whether to keep or remove `ExpenseItemEntity` item-level `isArchived`/`archivedAt`/`deletedWithOuting` in a future schema pass.
  - Execute the On-Device Verification Guide on physical Android hardware.

---

### Entry 2026-12-04T12:45:00-08:00 — Notes Undo/Redo Persistence Race Fix (Serialized Revision-Ordered Queue & Deterministic Regression Tests)
* **Summary**: Investigate and fix the Notes Undo/Redo persistence ordering race reported in GitHub Actions run `47161022021` (`NotesStage1Test.notes_11_undoRedoCoversTitleBodyColorAndChecklistChanges` failing at line 605 with `"Start Title"` instead of `"Edited Title"`), add deterministic controlled-scheduling regression tests, run full compile/test/lint/APK verification, and update Blueprint & Receipts.
* **Exact files touched**:
  - Production code:
    * `app/src/main/java/com/example/ui/notes/NotesViewModel.kt` (replaced concurrent `activePersistenceJobs` coroutines with a single serialized FIFO worker `workerJob` draining `persistenceQueue: ArrayDeque<PersistenceOp>` with `SaveSnapshot` in-place per-session coalescing and `CustomWork` barriers; added `latestRecordedRevisionBySession`, `shouldSkipSnapshotLocked`, `hasQueuedSaveNewerThanLocked`, `removeQueuedSavesForNotesLocked`, `enqueueFlushBarrierIfActiveLocked`, `dispatchPendingSaveOrBarrier`, `openNoteJob` cancellation, atomic `_uiState.update { ... }` on IO completions, non-blocking `onCleared()` queue drain via `clearDrainJob`, and narrow internal test seams `onBeforeRepositorySaveForTesting` / `tryPersistStaleSnapshotForTesting`)
  - Tests:
    * `app/src/test/java/com/example/NotesStage1Test.kt` (added optional `persistenceDispatcher` parameter on VM helpers; added `runBlocking { vm.awaitPendingPersistenceForTesting() }` right after `awaitCondition` in `notes_11` while keeping its full intent and final `"Edited Title"` DB assertion intact; added 6 deterministic `CompletableDeferred` regression tests `notes_27`–`notes_32` with bounded `withTimeout(5_000L)` waits and zero sleeps)
  - Docs & Security Cleanup:
    * `BLUEPRINT.md` (updated Section 5 Ledger of Changes with serialized persistence queue architecture and 185/185 test verification)
    * `receipts/RECEIPTS_004.md` (appended this entry)
    * Removed container-regenerated artifacts without reading contents: `/debug.keystore`, `/debug.keystore.base64`, `/.build-outputs/app-debug.apk`
* **What was actually done**:
  - Verified byte-for-byte SHA-1 parity across all 8 files of baseline GitHub commit `3fad428b5276dd6006be404253e4f3070cb81355` before editing (`0` diffs; workspace has no `.git` directory).
  - Confirmed root cause: `dispatchPendingSaveToPersistenceScope()` previously launched independent concurrent coroutines on multi-threaded `Dispatchers.IO` competing for `saveMutex` in arbitrary scheduling order, and `persistSnapshotLocked()` neither coalesced nor skipped snapshots superseded by a newer queued revision—allowing an undo snapshot (`"Start Title"`, rev 8) to acquire `saveMutex` and overwrite SQLite after earlier `"Edited Title"` writes while redo (`"Edited Title"`, rev 9) was still pending.
  - Serialized all note saves, deletes, discards, and restores onto a single FIFO queue with monotonic per-session revision enforcement and in-place coalescing, preserving session isolation, tombstone protection, note-switching barrier waits, error propagation on explicit `flushPendingEditorSave()`, privacy-safe `DiagnosticRepository` error logging on background failures, and non-blocking `onCleared()` flushing.
  - Added `notes_27`–`notes_32` proving all 6 required invariants under deterministic `CompletableDeferred` scheduling without sleeps or timing workarounds.
  - Left Expense, Habits, Map, Calendar, Room v7 schema/migrations, and unrelated Notes UI completely untouched.
* **How it was verified**:
  - Local Gradle build & fresh unit/UI tests (offline Robolectric):
    * `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --rerun-tasks --console=plain` -> `BUILD SUCCESSFUL`:
      - `com.example.ExampleUnitTest`: 69 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.ExpenseFunctionalTest`: 9 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.ExpenseTabUiTest`: 7 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.HabitsFunctionalTest`: 13 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.HabitsTabFoundationTest`: 13 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.MapActivationSeamTest`: 34 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.NotesStage1Test`: 32 passed, 0 failed, 0 errors, 0 skipped
      - `com.example.PoiCategoryHighlightTest`: 8 passed, 0 failed, 0 errors, 0 skipped
      - **Total: 185/185 passed, 0 failed, 0 errors, 0 skipped.**
    * `./gradlew :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL`:
      - `:app:lintDebug`: **0 errors**, 66 pre-existing warnings (`0` issues in `NotesViewModel.kt` or `NotesStage1Test.kt`)
      - `:app:assembleDebug`: built `app/build/outputs/apk/debug/app-debug.apk` (`76,557,341` bytes)
  - Post-cleanup workspace security scan confirmed `/debug.keystore`, `/debug.keystore.base64`, `/.build-outputs/app-debug.apk`, `/.env`, and `/local.properties` do not exist, and zero stray `.keystore`/`.jks`/`.p12`/`.apk`/`.aab` files exist outside `app/build/`.
  - **Not tested in this container**: Physical Android device / emulator manual QA and live GitHub Actions CI run after push. Changes are **NOT pushed to GitHub** (no `.git` directory in container).
* **Deviations from request**:
  - Ran the 4 verification Gradle tasks across two consecutive invocations (`:app:compileDebugKotlin :app:testDebugUnitTest --rerun-tasks` followed by `:app:lintDebug :app:assembleDebug`) to stay within the container tool's 6-minute stream timeout.
* **Known issues / follow-up**:
  - Export/push workspace changes to GitHub via AI Studio settings and confirm GitHub Actions CI passes all 185 unit tests, Lint, and Debug APK assembly.
  - Execute the On-Device Verification Guide on physical Android hardware.

---

### Entry 2026-12-05T04:05:00-08:00 — Habits Compact Padding, Expense Composer/Dialog Simplification & App-Wide Android System Insets
* **Summary**: Reduce Habits grid vertical text-area padding, simplify Expense outing composer (single Add Product action) and Add Product dialog, audit and fix Android system bar/cutout/IME WindowInsets across all app surfaces without altering data models/Room v7/repositories/navigation, add automated UI tests, verify build/tests/lint/APK, and clean security artifacts.
* **Exact files touched**:
  - Production code & resources:
    * `app/src/main/AndroidManifest.xml` (added `android:windowSoftInputMode="adjustResize"` on `.MainActivity`)
    * `app/src/main/java/com/example/MainActivity.kt` (added explicit transparent `navigationBarStyle` alongside `statusBarStyle` in `enableEdgeToEdge(...)`)
    * `app/src/main/java/com/example/ui/habits/HabitsTabScreen.kt` (reduced text-area vertical padding: `HabitGridRowItem` `8.dp -> 4.dp` & `heightIn(min = 58.dp -> 48.dp)`, `SubHabitGridRowItem` `6.dp -> 3.dp`, `TaskGridRowItem` `8.dp -> 4.dp` & `heightIn(min = 64.dp -> 48.dp)`)
    * `app/src/main/java/com/example/ui/expense/ExpenseComposerScreen.kt` (simplified composer layout with responsive Date + Shop side-by-side `>= 340.dp` / stacked `< 340.dp`, compact single-row Currency + optional Linked Saved Place strip, clean Products section, and ONE pinned `Add Product` button in `Scaffold.bottomBar` using `ime.union(navigationBars)` insets; removed duplicate FAB, empty-state button, and inline "Add Another Product" button)
    * `app/src/main/java/com/example/ui/expense/ExpenseDialogs.kt` (simplified `ExpenseAddProductDialog` with `decorFitsSystemWindows = false`, `WindowInsets.safeDrawing`, scrollable form body, responsive Category/Subcategory selectors, and pinned Cancel + `Add Product` footer above IME while preserving all fields, suggestions, validation, and callbacks)
    * `app/src/main/res/values/strings.xml` (updated `expense_receipt_empty_title`, `expense_receipt_empty_subtitle`, and `expense_product_done_action`)
    * `app/src/main/java/com/example/ui/notes/NoteViewerEditorScreen.kt` (added missing View-mode bottom navigation inset on `TextNotePaperBody` & `ChecklistNoteBody`; eliminated Edit-mode IME + navBar double-padding by moving `ime.union(navigationBars)` to edit toolbar; added `statusBars.union(displayCutout)` on header)
    * `app/src/main/java/com/example/ui/notes/NotesHostScreen.kt` (added `.consumeWindowInsets(innerPadding).imePadding()` on `Scaffold` body `Column`)
    * `app/src/main/java/com/example/ui/notes/NotesListContent.kt` (added `contentPadding = PaddingValues(bottom = 16.dp)` on `notes_list`)
    * `app/src/main/java/com/example/ui/habits/HabitsDetailScreen.kt` (added `contentWindowInsets = WindowInsets.safeDrawing` and `.consumeWindowInsets(innerPadding)` on `TaskDetailContent` and `HabitDetailContent`)
    * `app/src/main/java/com/example/ui/components/AppModalManager.kt` (updated `FloatingPopupDialog` and `FullScreenModal` to apply `statusBars.union(displayCutout)` top+horizontal and `ime.union(navigationBars)` bottom+horizontal without double-padding)
    * `app/src/main/java/com/example/ui/components/AreaDetailsPopup.kt` (clamped anchored popup bounds against live `statusBars.union(displayCutout)` and `navigationBars` pixel insets)
    * `app/src/main/java/com/example/ui/components/MapContextMenu.kt` (clamped anchored context menu bounds against live `statusBars.union(displayCutout)` and `navigationBars` pixel insets)
    * `app/src/main/java/com/example/ui/screens/MainMapScreen.kt` (added `.navigationBarsPadding().padding(bottom = 58.dp)` on map `SnackbarHost` without altering full-bleed `MapView` or map gestures)
  - Tests:
    * `app/src/test/java/com/example/HabitsTabFoundationTest.kt` (added `habits_14_compactVerticalTextPaddingPreservesReadabilityAlignmentAndTouchTargets`)
    * `app/src/test/java/com/example/ExpenseTabUiTest.kt` (updated Add Product button clicks to `expense_composer_add_product_button`, added viewport-resilient `performScrollToNode` in `expenseUi_02`/`expenseUi_03`, added `expenseUi_08` and `expenseUi_09`)
    * `app/src/test/java/com/example/SystemInsetsUiTest.kt` (new file: `insets_01`–`insets_03` verifying status bar, navigation bar, and IME clearance without double-padding)
  - Docs & Security Cleanup:
    * `BLUEPRINT.md`, `receipts/RECEIPTS_004.md` (updated ledger and appended this receipt; verified OG Log Keeper `DiagnosticRepository`/`LogKeeperScreenContent` untouched)
    * Deleted container-regenerated `/debug.keystore` (and verified absence of `debug.keystore.base64`, `.env`, `local.properties`, `.build-outputs/app-debug.apk`) without reading contents
* **What was actually done**:
  - Verified byte-for-byte workspace parity with GitHub `main` (`745d146b209e74264b3e6709a4d10856639e256c`) before editing (`0` diffs; no `.git` directory in container; no `MASTER_PLAN.md` present).
  - Applied restrained Habits text-area vertical padding adjustments (`8dp -> 4dp` on Habits/Tasks, `6dp -> 3dp` on Sub-habits) preserving `>= 48dp` touch targets and 4-column date alignment.
  - Simplified `ExpenseComposerScreen` and `ExpenseAddProductDialog` with clear hierarchy, responsive wide/narrow Date+Shop layout, single pinned `Add Product` action in `Scaffold.bottomBar`, and keyboard-safe scrollable dialog + pinned footer, removing all 3 duplicate Add Product entry points (`expense_composer_fab_add_product`, `expense_composer_empty_add_product`, `expense_composer_inline_add_product`).
  - Audited every Android screen, tab, toolbar, list, modal, floating popup, map overlay, and dialog for `WindowInsets` under edge-to-edge (API 24–36) and fixed every status-bar/cutout, navigation-bar, and IME overlap or double-padding issue without modifying data models, Room v7 schema/migrations, repository behavior, or map engine lifecycle.
* **How it was verified**:
  - Local Gradle build & fresh unit/UI tests (offline Robolectric):
    * `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --rerun-tasks --console=plain` -> `BUILD SUCCESSFUL`:
      - `ExampleUnitTest`: 69/69, `ExpenseFunctionalTest`: 9/9, `ExpenseTabUiTest`: 9/9, `HabitsFunctionalTest`: 13/13, `HabitsTabFoundationTest`: 14/14, `MapActivationSeamTest`: 34/34, `NotesStage1Test`: 32/32, `PoiCategoryHighlightTest`: 8/8, `SystemInsetsUiTest`: 3/3.
      - **Total: 191/191 passed, 0 failed, 0 errors, 0 skipped.**
    * `./gradlew :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL`:
      - `:app:lintDebug`: **0 errors**, 70 non-blocking warnings across repo (`0` Kotlin warnings in modified files; 4 non-blocking `UnusedResources` in `strings.xml` from removed duplicate Expense labels).
      - `:app:assembleDebug`: built `app/build/outputs/apk/debug/app-debug.apk` (`77,030,800` bytes / `73.46 MiB`).
  - **Not tested in this container**: Physical Android device / emulator visual, gesture-bar vs 3-button nav bar, display cutout, real soft-keyboard (IME) transitions, and live GitHub Actions CI run after export/push.
* **Deviations from request**:
  - Kept `ExpenseTabScreen.kt` `LazyColumn` bottom `contentPadding` at its original `96.dp` so expanded outing cards and delete controls comfortably clear transient snackbars above the bottom bar without altering `ExpenseTabScreen.kt`.
  - Left 4 now-unused legacy Expense composer strings in `strings.xml` rather than deleting unrelated string IDs (`0` lint errors; non-blocking `UnusedResources` warnings only).
* **Known issues / follow-up**:
  - Next receipt entry MUST roll over to `receipts/RECEIPTS_005.md` to stay under the 500-line per-file cap.
  - Export/push workspace changes to GitHub via AI Studio settings, confirm GitHub Actions CI passes, and run the On-Device Verification Guide across gesture navigation, 3-button navigation, display cutouts, and soft keyboard states.
