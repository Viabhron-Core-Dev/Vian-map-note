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
