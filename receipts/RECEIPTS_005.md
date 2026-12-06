# Vian Maps Implementation Receipts (005)

> Continuation of `receipts/RECEIPTS_004.md`. Strict 500-line cap enforced per file.

---

### Entry 2026-12-05T14:00:00-08:00 — Calendar Tab Shell Implementation & Verification
* **Summary**: Replace the `NotesBottomTab.CALENDAR` placeholder with a visual-only native Jetpack Compose Calendar tab shell supporting Sunday-first alignment, 28/29/30/31-day & leap-year 4/5/6-row grids, live resume-refreshed Today highlight, and vertical swipe month navigation without altering Notes, Habits, Expense, Map, DB schema, or Log Keeper.
* **Exact files touched**:
  - Created:
    * `app/src/main/java/com/example/ui/notes/CalendarTabScreen.kt` (API-24-compatible calendar models & date math [`CalendarLocalDate`, `CalendarYearMonth`, `CalendarGridCell`, `CalendarMonthGrid`, `isGregorianLeapYear`, `daysInGregorianMonth`, `firstDayColumnSundayZero`, `currentLocalCalendarDate`, `buildCalendarMonthGrid`, `formatCalendarMonthYear`, `resolveVerticalMonthSwipeDelta`] plus Material 3 `CalendarTabScreen` composable with Sunday–Saturday fixed columns, filled circular Today indicator refreshed on `Lifecycle.Event.ON_RESUME`, compact adaptive row height for small viewports, and pointer-tracked vertical swipe month navigation)
    * `app/src/test/java/com/example/CalendarTabTest.kt` (10 deterministic unit & Compose UI tests `calendar_01`–`calendar_10` covering Sunday-first alignment under Monday-first locale, weekday leading blanks & 6-row layout, 28/29/30/31-day months & leap-year rules, Dec<->Jan transitions, timezone-aware local date extraction, Today highlight & `ON_RESUME` midnight refresh, swipe up/down single-step transitions, horizontal/short/diagonal rejection, and `NotesHostScreen` tab isolation on 320x560 viewport)
    * `receipts/RECEIPTS_005.md` (created sequential receipts file after `RECEIPTS_004.md` reached 444 lines)
  - Modified:
    * `app/src/main/java/com/example/ui/notes/NotesHostScreen.kt` (replaced only `NotesStage2PlaceholderContent` inside `NotesBottomTab.CALENDAR` branch with `CalendarTabScreen(modifier = Modifier.weight(1f))`)
    * `app/src/main/res/values/strings.xml` (added `calendar_today_cd`)
    * `app/src/test/java/com/example/NotesStage1Test.kt` (updated Calendar navigation assertions in `notes_15` and `notes_19` from `notes_stage2_placeholder_calendar` to `calendar_tab_root`)
    * `app/src/test/java/com/example/HabitsTabFoundationTest.kt` (updated Calendar navigation assertion in `habits_09` from `notes_stage2_placeholder_calendar` to `calendar_tab_root`)
    * `BLUEPRINT.md` (added `Phase Calendar-1` in Section 4 and 2026-12-05 ledger entry in Section 5)
  - Security hygiene cleanup (contents never read or logged):
    * Deleted preview-regenerated `debug.keystore`, `debug.keystore.base64`, and `.build-outputs/app-debug.apk`; restored `+x` execute permission on `gradlew`.
* **What was actually done**:
  - Verified byte-for-byte parity between the local AI Studio workspace and GitHub `main` commit `b9cb828e23a903d1926a50b15bc7bd80853e55fb` (`0` diffs across all tracked blobs) and confirmed `.git` is absent in this container.
  - Built `CalendarTabScreen` under `com.example.ui.notes` keeping `NotesStage2PlaceholderContent` in `NotesUiComponents.kt` intact and keeping `NotesHostScreen` top bar, 5-slot bottom bar, central `+` behavior, insets, Notes, Habits, Expense, Map, Memory Palace, Room DB v7 schema, and OG Log Keeper completely untouched.
  - Used `GregorianCalendar` / `Calendar` (`minSdk = 24`, no `java.time` and no new dependencies) with fixed `Sun · Mon · Tue · Wed · Thu · Fri · Sat` columns ignoring locale Monday-first preferences.
  - Refreshed local current date on `Lifecycle.Event.ON_RESUME` inside `CalendarTabScreen` and tracked pointer completion in `awaitEachGesture` requiring `>= 56.dp` vertical displacement and `>= 2x` vertical-over-horizontal dominance for single-month vertical swipe transitions (up = next month, down = previous month; zero horizontal paging).
* **How it was verified**:
  - Local Gradle build & fresh unit/UI tests (offline Robolectric):
    * `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --rerun-tasks --console=plain` -> `BUILD SUCCESSFUL`:
      - `CalendarTabTest`: 10/10 passed (`calendar_01`..`calendar_10`)
      - `ExampleUnitTest`: 69/69 passed
      - `ExpenseFunctionalTest`: 9/9 passed
      - `ExpenseTabUiTest`: 9/9 passed
      - `HabitsFunctionalTest`: 13/13 passed
      - `HabitsTabFoundationTest`: 14/14 passed
      - `MapActivationSeamTest`: 34/34 passed
      - `NotesStage1Test`: 32/32 passed
      - `PoiCategoryHighlightTest`: 8/8 passed
      - `SystemInsetsUiTest`: 3/3 passed
      - **Total: 201/201 passed, 0 failed, 0 errors, 0 skipped.**
    * `./gradlew :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL`:
      - `:app:lintDebug`: **0 errors**, 70 pre-existing non-blocking warnings across legacy XML/Manifest/strings files (**0 issues** in `CalendarTabScreen.kt`, `NotesHostScreen.kt`, and `CalendarTabTest.kt`).
      - `:app:assembleDebug`: built `app/build/outputs/apk/debug/app-debug.apk` (`77,047,632` bytes).
  - **Not tested in this container**: Physical Android device / emulator visual verification, real finger swipe feel across gesture/3-button navigation, and live OS midnight resume transition on device.
* **Deviations from request**:
  - Updated existing test assertions (`notes_15`, `notes_19`, `habits_09`) from `notes_stage2_placeholder_calendar` to `calendar_tab_root` because `NotesBottomTab.CALENDAR` now renders `CalendarTabScreen` instead of the Stage-2 placeholder.
* **Known issues / follow-up**:
  - Export/push workspace changes to GitHub via AI Studio settings, confirm GitHub Actions CI passes on the pushed commit, and execute the On-Device Verification Guide for the Calendar tab shell on physical Android hardware.

---

### Entry 2026-12-06T05:30:00-08:00 — Navigation, Expense Dialog, Calendar & ColorNote-Inspired Notes Polish
* **Summary**: Implement the 10-part polish pass covering icon-only 5-slot bottom bar, compact/IME-safe Expense Add Product dialog, full-area Calendar grid + List mode switch, checklist list DD/MM/YYYY fallback & icon removal, Edit-mode checklist drag reorder, 200-char item limit, View/Edit Back navigation priority, ColorNote typography, and drift-free continuous ruled paper lines (keeping attachments deferred and Map/Memory Palace/Habits/Log Keeper/Room DB v7 untouched).
* **Exact files touched**:
  - Modified:
    * `app/src/main/java/com/example/ui/notes/NotesUiComponents.kt` (removed tab labels under `Notes | Habits | Expense | Calendar` tabs while vertically centering icons inside `>= 48.dp` targets; preserved `+` FAB, cradle, semantics, and `navigationBarsPadding()`)
    * `app/src/main/java/com/example/ui/expense/ExpenseDialogs.kt` (configured `ExpenseAddProductDialog` `DialogWindowProvider` window insets/adjustResize, added `hostSafeDrawingInsets` union, and bounded dialog `Surface` height via `BoxWithConstraints`)
    * `app/src/main/java/com/example/ui/notes/NotesHostScreen.kt` (passed Activity `hostSafeDrawingInsets` to `ExpenseAddProductDialog`, unified `BackHandler` to `notesViewModel.onEditorBackPressed()`, wired `onReorderChecklistItems`)
    * `app/src/main/java/com/example/ui/notes/CalendarTabScreen.kt` (expanded month grid card and week rows with `weight(1f)` + dynamic Today circle sizing, added `CalendarDisplayMode` `Calendar | List` segmented switch preserving `displayedMonth`, added static empty `calendar_list_empty_state`, scoped vertical swipe strictly to Calendar mode)
    * `app/src/main/java/com/example/data/notes/NotesModels.kt` (added `MAX_CHECKLIST_ITEM_LENGTH = 200`, `clampChecklistItemInput`, `formatDateDdMmYyyy`, explicit `timeZone` on `formatDateYyyyMmDd`, and display-only `dd/MM/yyyy` fallback for blank-titled checklists)
    * `app/src/main/java/com/example/ui/notes/NotesListContent.kt` (removed `note_row_checklist_icon_*` from list rows; updated row typography to `17.sp` title / `13.sp` date / `70.dp` min height)
    * `app/src/main/java/com/example/data/notes/NotesRepository.kt` (enforced `clampChecklistItemInput` in `addChecklistItem` [200] and `updateChecklistItemText` [respecting legacy `>200`-char item length for shortening])
    * `app/src/main/java/com/example/ui/notes/NotesViewModel.kt` (added `reorderChecklistItems` with Undo/Redo and queue-backed `NotesRepository.reorderChecklistItems` detection via `lastPersistedNoteBySession`, enforced 200-char clamp & `ChecklistItemDialogState.maxLength`, implemented `finishEditingToViewMode()` + `editorTransitionJob` race guard + `onEditorBackPressed()` priority)
    * `app/src/main/java/com/example/ui/notes/NoteViewerEditorScreen.kt` (added Edit-mode-only `checklist_drag_handle_<id>` separated from `checklist_edit_item_<id>` clickable box with window-coordinate/slot-offset drag tracking, bumped typography [`20.sp`/`18.sp`/`17.sp`], added `checklist_item_dialog_counter`, updated `computeRuledLinePositions` and `TextNotePaperBody` baseline/snugDescent alignment)
    * `app/src/main/res/values/strings.xml` (added `calendar_mode_calendar`, `calendar_mode_list`, `calendar_list_empty_title`, `calendar_list_empty_subtitle`, `notes_checklist_reorder_item_cd`)
    * `app/src/test/java/com/example/NotesStage1Test.kt` (updated `notes_05` and `notes_06` for new Edit->View Back and `dd/MM/yyyy` behaviors; added `notes_33`–`notes_38`)
    * `app/src/test/java/com/example/CalendarTabTest.kt` (added `calendar_11` verifying full-area grid expansion and Calendar/List mode switch preserving displayed month)
    * `app/src/test/java/com/example/SystemInsetsUiTest.kt` (added `insets_04` verifying compact `320x560` Expense Add Product dialog reachability with navBar + IME)
    * `BLUEPRINT.md` (added `Phase Notes-1.3` in Section 4 and `2026-12-06` ledger entry in Section 5)
    * `receipts/RECEIPTS_005.md` (appended this entry)
  - Security hygiene cleanup (contents never read or logged):
    * Checked for and scrubbed any container-generated `debug.keystore`, `debug.keystore.base64`, `.env`, or `.build-outputs/app-debug.apk`.
* **What was actually done**:
  - Executed all 10 agreed polish items without altering Map, Memory Palace, Habits, Log Keeper, or Room DB v7 (`CURRENT_VERSION = 7`), without adding dependencies, and without implementing Note attachments or fake Calendar events.
  - Resolved Robolectric test failures discovered during verification: used `useUnmergedTree = true` for child semantics (`checklist_item_dialog_counter`, `note_row_strip_*`), used `awaitCondition` with `Looper.getMainLooper().idle()` in `notes_38`, separated `checklist_drag_handle_<id>` from `checklist_edit_item_<id>` clickable area so handle taps cannot open item editing, and tracked drag reorder via `LayoutCoordinates.localToWindow` + `currentSlotOffset` invariant math so `graphicsLayer` translation and `LazyColumn` anchoring never drop swap deltas.
* **How it was verified**:
  - Local Gradle build & fresh unit/UI tests (offline Robolectric):
    * `JAVA_TOOL_OPTIONS="-Drobolectric.offline=true -Drobolectric.dependency.dir=/home/appuser/.m2/repository/org/robolectric/android-all-instrumented/16-robolectric-13921718-i7" ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest --rerun-tasks --console=plain` -> `BUILD SUCCESSFUL`:
      - `CalendarTabTest`: 11/11 passed
      - `ExampleUnitTest`: 69/69 passed
      - `ExpenseFunctionalTest`: 9/9 passed
      - `ExpenseTabUiTest`: 9/9 passed
      - `HabitsFunctionalTest`: 13/13 passed
      - `HabitsTabFoundationTest`: 14/14 passed
      - `MapActivationSeamTest`: 34/34 passed
      - `NotesStage1Test`: 38/38 passed
      - `PoiCategoryHighlightTest`: 8/8 passed
      - `SystemInsetsUiTest`: 4/4 passed
      - **Total: 209/209 passed, 0 failed, 0 errors, 0 skipped.**
    * `./gradlew :app:lintDebug :app:assembleDebug --console=plain` -> `BUILD SUCCESSFUL`:
      - `:app:lintDebug`: **0 errors**, 70 pre-existing non-blocking warnings across `strings.xml`/legacy XML/manifest files (**0 lint issues** in any modified Kotlin file).
      - `:app:assembleDebug`: built `app/build/outputs/apk/debug/app-debug.apk` (`77,082,956` bytes).
  - **Not tested in this container**: Physical Android device / emulator visual inspection (IME animation, gesture vs 3-button nav bar, live finger drag reorder feel, continuous ruled-paper glyph alignment across long multi-line notes, and hardware Back button).
* **Deviations from request**:
  - Updated existing `notes_05` and `notes_06` assertions in `NotesStage1Test.kt` because Edit-mode Back now transitions to View mode before returning to the Notes list and blank-titled checklists now render `dd/MM/yyyy` creation date instead of `"Checklist"` / first item text.
* **Known issues / follow-up**:
  - Export/push workspace changes to GitHub via AI Studio settings, verify GitHub Actions CI passes on the pushed commit, and run the On-Device Verification Guide on physical Android hardware.
