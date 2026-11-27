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
