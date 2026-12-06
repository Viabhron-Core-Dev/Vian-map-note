package com.example

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.expense.ExpenseCurrencyCatalog
import com.example.data.expense.ExpenseRepository
import com.example.data.habits.HabitsRepository
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.data.preferences.AppPreferencesRepository
import com.example.ui.expense.ExpenseViewModel
import com.example.ui.habits.HabitsViewModel
import com.example.ui.notes.CALENDAR_WEEKDAY_LABELS
import com.example.ui.notes.CalendarGridCell
import com.example.ui.notes.CalendarLocalDate
import com.example.ui.notes.CalendarTabScreen
import com.example.ui.notes.CalendarYearMonth
import com.example.ui.notes.NotesBottomTab
import com.example.ui.notes.NotesHostScreen
import com.example.ui.notes.NotesViewModel
import com.example.ui.notes.buildCalendarMonthGrid
import com.example.ui.notes.currentLocalCalendarDate
import com.example.ui.notes.daysInGregorianMonth
import com.example.ui.notes.firstDayColumnSundayZero
import com.example.ui.notes.formatCalendarMonthYear
import com.example.ui.notes.isGregorianLeapYear
import com.example.ui.notes.resolveVerticalMonthSwipeDelta
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
class CalendarTabTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var db: AppDatabase
    private lateinit var notesRepository: NotesRepository
    private lateinit var habitsRepository: HabitsRepository
    private lateinit var preferencesRepository: AppPreferencesRepository
    private lateinit var expenseRepository: ExpenseRepository
    private val trackedNotesViewModels = mutableListOf<NotesViewModel>()

    @Before
    fun setUp() = runBlocking {
        app = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        notesRepository = NotesRepository(db.notesDao())
        habitsRepository = HabitsRepository(
            dao = db.habitsDao(),
            timeZoneProvider = { TimeZone.getTimeZone("UTC") }
        )
        preferencesRepository = AppPreferencesRepository(app)
        preferencesRepository.saveExpenseDefaultCurrencyCode(ExpenseCurrencyCatalog.DEFAULT_CODE)
        expenseRepository = ExpenseRepository(
            expenseDao = db.expenseDao(),
            userPlaceDao = db.userPlaceDao(),
            preferencesRepository = preferencesRepository
        )
        trackedNotesViewModels.clear()
    }

    @After
    fun tearDown() = runBlocking {
        trackedNotesViewModels.forEach { vm ->
            vm.flushPendingSaveAsync()
            vm.awaitPendingPersistenceForTesting()
        }
        trackedNotesViewModels.clear()
        preferencesRepository.saveExpenseDefaultCurrencyCode(ExpenseCurrencyCatalog.DEFAULT_CODE)
        db.close()
    }

    private fun createNotesHostDependencies(): Triple<NotesViewModel, HabitsViewModel, ExpenseViewModel> {
        val notesVm = NotesViewModel(app, notesRepository, autosaveDebounceMs = 40L)
            .also { trackedNotesViewModels.add(it) }
        val habitsVm = HabitsViewModel(app, habitsRepository, timeZoneProvider = { TimeZone.getTimeZone("UTC") })
        val expenseVm = ExpenseViewModel(
            application = app,
            repository = expenseRepository,
            todayIsoProvider = { "2026-12-05" }
        )
        return Triple(notesVm, habitsVm, expenseVm)
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val looper = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            looper.idle()
            composeTestRule.waitForIdle()
            if (condition()) return
            looper.idleFor(25L, TimeUnit.MILLISECONDS)
            Thread.sleep(15L)
        }
        looper.idle()
        composeTestRule.waitForIdle()
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    @Test
    fun calendar_01_sundayFirstAlignmentWhenMonthStartsOnSundayEvenUnderMondayFirstLocale() {
        val originalLocale = Locale.getDefault()
        try {
            // France defaults to Monday as firstDayOfWeek; our grid must ignore that and remain Sun..Sat.
            Locale.setDefault(Locale.FRANCE)

            // February 2026 begins on Sunday -> 0 leading blanks, 28 days, 4 rows
            val feb2026 = buildCalendarMonthGrid(
                yearMonth = CalendarYearMonth(2026, 2),
                today = CalendarLocalDate(2026, 12, 5)
            )
            assertEquals(0, feb2026.leadingBlankCount)
            assertEquals(28, feb2026.daysInMonth)
            assertEquals(4, feb2026.weeks.size)

            val firstCell = feb2026.weeks[0][0] as CalendarGridCell.Day
            assertEquals(1, firstCell.dayOfMonth)
            assertEquals(0, firstCell.columnIndex)

            val lastCell = feb2026.weeks[3][6] as CalendarGridCell.Day
            assertEquals(28, lastCell.dayOfMonth)
            assertEquals(6, lastCell.columnIndex)

            // November 2026 also begins on Sunday (30 days -> 5 rows)
            val nov2026 = buildCalendarMonthGrid(
                yearMonth = CalendarYearMonth(2026, 11),
                today = CalendarLocalDate(2026, 12, 5)
            )
            assertEquals(0, nov2026.leadingBlankCount)
            assertEquals(5, nov2026.weeks.size)
            assertEquals(1, (nov2026.weeks[0][0] as CalendarGridCell.Day).dayOfMonth)

            assertEquals(listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"), CALENDAR_WEEKDAY_LABELS)
        } finally {
            Locale.setDefault(originalLocale)
        }
    }

    @Test
    fun calendar_02_leadingBlankCellsMatchEveryWeekdayStartIncludingSixRowMonths() {
        // 2026 weekday starts: Mon(Jun), Tue(Dec), Wed(Apr), Thu(Jan), Fri(May), Sat(Aug)
        assertEquals(0, firstDayColumnSundayZero(2026, 2)) // Feb 1, 2026 = Sun
        assertEquals(1, firstDayColumnSundayZero(2026, 6)) // Jun 1, 2026 = Mon
        assertEquals(2, firstDayColumnSundayZero(2026, 12)) // Dec 1, 2026 = Tue
        assertEquals(3, firstDayColumnSundayZero(2026, 4)) // Apr 1, 2026 = Wed
        assertEquals(4, firstDayColumnSundayZero(2026, 1)) // Jan 1, 2026 = Thu
        assertEquals(5, firstDayColumnSundayZero(2026, 5)) // May 1, 2026 = Fri
        assertEquals(6, firstDayColumnSundayZero(2026, 8)) // Aug 1, 2026 = Sat

        // Dec 2026: 2 leading blanks (Sun, Mon), Day 1 in column 2 (Tue)
        val dec2026 = buildCalendarMonthGrid(
            yearMonth = CalendarYearMonth(2026, 12),
            today = CalendarLocalDate(2026, 12, 5)
        )
        assertEquals(2, dec2026.leadingBlankCount)
        assertEquals(5, dec2026.weeks.size)
        assertTrue(dec2026.weeks[0][0] is CalendarGridCell.Blank)
        assertTrue(dec2026.weeks[0][1] is CalendarGridCell.Blank)
        val dec1 = dec2026.weeks[0][2] as CalendarGridCell.Day
        assertEquals(1, dec1.dayOfMonth)
        assertEquals(2, dec1.columnIndex)

        // Aug 2026: 6 leading blanks + 31 days = 37 cells -> 6 rows with 5 trailing blanks
        val aug2026 = buildCalendarMonthGrid(
            yearMonth = CalendarYearMonth(2026, 8),
            today = CalendarLocalDate(2026, 12, 5)
        )
        assertEquals(6, aug2026.leadingBlankCount)
        assertEquals(6, aug2026.weeks.size)
        for (col in 0..5) {
            assertTrue(aug2026.weeks[0][col] is CalendarGridCell.Blank)
        }
        assertEquals(1, (aug2026.weeks[0][6] as CalendarGridCell.Day).dayOfMonth)
        assertEquals(31, (aug2026.weeks[5][1] as CalendarGridCell.Day).dayOfMonth)
        for (col in 2..6) {
            assertTrue(aug2026.weeks[5][col] is CalendarGridCell.Blank)
        }
    }

    @Test
    fun calendar_03_monthLengths28_29_30_and_31AndLeapYearsAreAccurate() {
        // 31-day months
        listOf(1, 3, 5, 7, 8, 10, 12).forEach { m ->
            assertEquals(31, daysInGregorianMonth(2026, m))
        }
        // 30-day months
        listOf(4, 6, 9, 11).forEach { m ->
            assertEquals(30, daysInGregorianMonth(2026, m))
        }
        // February leap vs non-leap rules (4 / 100 / 400)
        assertTrue(isGregorianLeapYear(2024))
        assertTrue(isGregorianLeapYear(2000))
        assertFalse(isGregorianLeapYear(2025))
        assertFalse(isGregorianLeapYear(2026))
        assertFalse(isGregorianLeapYear(1900))

        assertEquals(29, daysInGregorianMonth(2024, 2))
        assertEquals(29, daysInGregorianMonth(2000, 2))
        assertEquals(28, daysInGregorianMonth(2025, 2))
        assertEquals(28, daysInGregorianMonth(2026, 2))
        assertEquals(28, daysInGregorianMonth(1900, 2))

        val leapFebGrid = buildCalendarMonthGrid(
            yearMonth = CalendarYearMonth(2024, 2),
            today = CalendarLocalDate(2024, 2, 29)
        )
        val leapDays = leapFebGrid.weeks.flatten().filterIsInstance<CalendarGridCell.Day>()
        assertEquals(29, leapDays.size)
        assertEquals((1..29).toList(), leapDays.map { it.dayOfMonth })
        assertTrue(leapDays.last().isToday)
    }

    @Test
    fun calendar_04_yearBoundaryTransitionsDecToJanAndJanToDec() {
        val dec2026 = CalendarYearMonth(2026, 12)
        val jan2027 = dec2026.plusMonths(1)
        assertEquals(CalendarYearMonth(2027, 1), jan2027)
        assertEquals("January 2027", formatCalendarMonthYear(jan2027))

        val backToDec2026 = jan2027.minusMonths(1)
        assertEquals(dec2026, backToDec2026)

        val jan2026 = CalendarYearMonth(2026, 1)
        val dec2025 = jan2026.minusMonths(1)
        assertEquals(CalendarYearMonth(2025, 12), dec2025)
        assertEquals("December 2025", formatCalendarMonthYear(dec2025))
        assertEquals(jan2026, dec2025.plusMonths(1))
    }

    @Test
    fun calendar_05_localTimezoneCurrentDateExtractionRespectsDeviceTimezone() {
        // UTC 2026-12-05T23:30:00Z is Dec 5 in UTC, but Dec 6 in Asia/Kolkata (+05:30)
        val cal = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(2026, Calendar.DECEMBER, 5, 23, 30, 0)
        }
        val millis = cal.timeInMillis
        assertEquals(
            CalendarLocalDate(2026, 12, 5),
            currentLocalCalendarDate(nowMillis = millis, timeZone = TimeZone.getTimeZone("UTC"))
        )
        assertEquals(
            CalendarLocalDate(2026, 12, 6),
            currentLocalCalendarDate(nowMillis = millis, timeZone = TimeZone.getTimeZone("Asia/Kolkata"))
        )
    }

    @Test
    @Config(qualifiers = "w420dp-h800dp")
    fun calendar_06_todayHighlightOnlyInCurrentMonthAndRefreshesOnResume() {
        var fakeToday = CalendarLocalDate(2026, 12, 5)
        val lifecycleOwner = object : LifecycleOwner {
            val registry = LifecycleRegistry(this).apply {
                currentState = Lifecycle.State.RESUMED
            }
            override val lifecycle: Lifecycle get() = registry
        }

        composeTestRule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                MyApplicationTheme {
                    CalendarTabScreen(todayProvider = { fakeToday })
                }
            }
        }
        composeTestRule.waitForIdle()

        // Dec 2026 highlights only Dec 5
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("December 2026")
        composeTestRule.onAllNodesWithTag("calendar_today_indicator").assertCountEquals(1)
        composeTestRule.onNode(
            hasTestTag("calendar_today_indicator") and
                hasAnyAncestor(hasTestTag("calendar_day_cell_2026_12_5"))
        ).assertIsDisplayed()

        // Weekday sequence is strictly Sun .. Sat
        CALENDAR_WEEKDAY_LABELS.forEachIndexed { idx, expected ->
            composeTestRule.onNodeWithTag("calendar_weekday_$idx").assertTextEquals(expected)
        }
        // Aligns weekday 2 (Tue) to Dec 1 column
        val tueBounds = composeTestRule.onNodeWithTag("calendar_weekday_2").getUnclippedBoundsInRoot()
        val dec1Bounds = composeTestRule.onNodeWithTag("calendar_day_cell_2026_12_1").getUnclippedBoundsInRoot()
        assertTrue(abs((tueBounds.left - dec1Bounds.left).value) <= 1f)

        // Swipe up -> January 2027 has NO today highlight (Jan 5 is NOT highlighted)
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("January 2027")
        composeTestRule.onAllNodesWithTag("calendar_today_indicator").assertCountEquals(0)

        // Swipe down twice -> November 2026 also has NO today highlight
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeDown() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeDown() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("November 2026")
        composeTestRule.onAllNodesWithTag("calendar_today_indicator").assertCountEquals(0)

        // Return to December 2026 -> highlight reappears on Dec 5
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("December 2026")
        composeTestRule.onAllNodesWithTag("calendar_today_indicator").assertCountEquals(1)
        composeTestRule.onNode(
            hasTestTag("calendar_today_indicator") and
                hasAnyAncestor(hasTestTag("calendar_day_cell_2026_12_5"))
        ).assertIsDisplayed()

        // Cross midnight while backgrounded, then resume -> today indicator moves cleanly to Dec 6
        fakeToday = CalendarLocalDate(2026, 12, 6)
        composeTestRule.runOnUiThread {
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleOwner.registry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("calendar_today_indicator").assertCountEquals(1)
        composeTestRule.onNode(
            hasTestTag("calendar_today_indicator") and
                hasAnyAncestor(hasTestTag("calendar_day_cell_2026_12_6"))
        ).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w420dp-h800dp")
    fun calendar_07_verticalSwipeUpAndDownNavigateSingleMonthAcrossYearBoundaries() {
        composeTestRule.setContent {
            MyApplicationTheme {
                CalendarTabScreen(todayProvider = { CalendarLocalDate(2026, 12, 10) })
            }
        }
        composeTestRule.waitForIdle()

        // Swipe up across Dec 2026 -> Jan 2027 (single step per swipe)
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("December 2026")
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("January 2027")
        composeTestRule.onNodeWithTag("calendar_day_cell_2027_1_31").assertIsDisplayed()

        // Swipe down back to Dec 2026
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeDown() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("December 2026")
    }

    @Test
    fun calendar_08_swipeThresholdRejectsShortHorizontalAndDiagonalGestures() {
        // Pure helper checks
        assertEquals(1, resolveVerticalMonthSwipeDelta(totalDxPx = 0f, totalDyPx = -120f, minDistancePx = 80f))
        assertEquals(-1, resolveVerticalMonthSwipeDelta(totalDxPx = 10f, totalDyPx = 120f, minDistancePx = 80f))
        // Sub-threshold rejected
        assertEquals(0, resolveVerticalMonthSwipeDelta(totalDxPx = 0f, totalDyPx = -79f, minDistancePx = 80f))
        // Pure horizontal rejected
        assertEquals(0, resolveVerticalMonthSwipeDelta(totalDxPx = 240f, totalDyPx = 0f, minDistancePx = 80f))
        // 45-degree diagonal rejected (vertical does not dominate 2x)
        assertEquals(0, resolveVerticalMonthSwipeDelta(totalDxPx = 180f, totalDyPx = -180f, minDistancePx = 80f))
    }

    @Test
    @Config(qualifiers = "w420dp-h800dp")
    fun calendar_09_horizontalShortAndDiagonalTouchGesturesDoNotChangeMonthInUi() {
        composeTestRule.setContent {
            MyApplicationTheme {
                CalendarTabScreen(todayProvider = { CalendarLocalDate(2026, 8, 15) })
            }
        }
        composeTestRule.waitForIdle()

        // Aug 2026 is a 6-row month starting Saturday (column 6)
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("August 2026")
        composeTestRule.onNodeWithTag("calendar_week_row_5").assertIsDisplayed()
        composeTestRule.onNodeWithTag("calendar_day_cell_2026_8_31").assertIsDisplayed()

        // Horizontal left & right swipes do not page months
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeLeft() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("August 2026")

        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeRight() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("August 2026")

        // 45-degree diagonal swipe does not change month
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput {
            swipe(
                start = Offset(40f, visibleSize.height * 0.7f),
                end = Offset(40f + 220f, visibleSize.height * 0.7f - 220f),
                durationMillis = 200L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("August 2026")

        // Short insufficient vertical move (~25px < 56dp) does not change month
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput {
            swipe(
                start = Offset(visibleSize.width / 2f, visibleSize.height * 0.5f),
                end = Offset(visibleSize.width / 2f, visibleSize.height * 0.5f - 25f),
                durationMillis = 150L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("August 2026")
    }

    @Test
    @Config(qualifiers = "w320dp-h560dp")
    fun calendar_10_notesHostCalendarTabRendersCompactlyWithoutAffectingOtherTabs() {
        runBlocking {
            notesRepository.createNote(type = NoteType.TEXT, title = "Saved Note", body = "Preserved")
        }
        val (notesVm, habitsVm, expenseVm) = createNotesHostDependencies()

        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = notesVm,
                    habitsViewModel = habitsVm,
                    expenseViewModel = expenseVm
                )
            }
        }
        awaitCondition { !notesVm.uiState.value.isLoading && notesVm.uiState.value.visibleNotes.size == 1 }

        // Open Calendar tab inside NotesHostScreen
        composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").assertIsSelected()
        composeTestRule.onNodeWithTag("calendar_tab_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertIsDisplayed()
        composeTestRule.onNodeWithTag("calendar_weekday_header_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("calendar_month_grid").assertIsDisplayed()

        // Verify calendar card stays cleanly above the concave bottom bar surface (even on narrow 320x560 viewport)
        val cardBounds = composeTestRule.onNodeWithTag("calendar_month_card").getUnclippedBoundsInRoot()
        val bottomBarAddBounds = composeTestRule.onNodeWithTag("notes_bottom_nav_add").getUnclippedBoundsInRoot()
        assertTrue(
            "Calendar card bottom (${cardBounds.bottom}) must clear bottom bar (${bottomBarAddBounds.top})",
            cardBounds.bottom <= bottomBarAddBounds.top + 1.dp
        )

        // Switching back to Notes, Habits, Expense leaves them completely unchanged
        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Saved Note").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habits_tab_root").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_expense").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("expense_tab_root").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w420dp-h800dp")
    fun calendar_11_fullAreaGridAndCalendarListModeSwitchPreservesDisplayedMonth() {
        var fakeToday = CalendarLocalDate(2026, 12, 5)
        composeTestRule.setContent {
            MyApplicationTheme {
                CalendarTabScreen(todayProvider = { fakeToday })
            }
        }
        composeTestRule.waitForIdle()

        // Month card fills nearly the full available height
        val rootBounds = composeTestRule.onNodeWithTag("calendar_tab_root").getUnclippedBoundsInRoot()
        val cardBounds = composeTestRule.onNodeWithTag("calendar_month_card").getUnclippedBoundsInRoot()
        val gridBounds = composeTestRule.onNodeWithTag("calendar_month_grid").getUnclippedBoundsInRoot()
        assertTrue(
            "Month card height (${cardBounds.bottom - cardBounds.top}) should expand across available area (root=${rootBounds.bottom - rootBounds.top})",
            (cardBounds.bottom - cardBounds.top) >= (rootBounds.bottom - rootBounds.top) * 0.75f
        )
        assertTrue(
            "Grid should fill card proportionally (grid=${gridBounds.bottom - gridBounds.top})",
            (gridBounds.bottom - gridBounds.top) >= 300.dp
        )

        // Swipe up -> January 2027, then toggle List mode -> honest empty state, then back to Calendar -> still January 2027
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("January 2027")

        composeTestRule.onNodeWithTag("calendar_mode_list").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_mode_list").assertIsSelected()
        composeTestRule.onNodeWithTag("calendar_list_empty_state").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("calendar_month_card").assertCountEquals(0)

        composeTestRule.onNodeWithTag("calendar_mode_calendar").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_mode_calendar").assertIsSelected()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("January 2027")

        // Navigate up to Feb 2027 (4-row Feb) -> all rows fit cleanly without clipping
        composeTestRule.onNodeWithTag("calendar_tab_root").performTouchInput { swipeUp() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("calendar_month_year_heading").assertTextEquals("February 2027")
        composeTestRule.onNodeWithTag("calendar_day_cell_2027_2_28").assertIsDisplayed()
    }
}
