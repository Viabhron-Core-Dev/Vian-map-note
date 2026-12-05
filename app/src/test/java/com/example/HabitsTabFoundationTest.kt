package com.example

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.habits.HabitDraft
import com.example.data.habits.HabitLocalCalendar
import com.example.data.habits.HabitMeasurableConfig
import com.example.data.habits.HabitScheduleConfig
import com.example.data.habits.HabitScheduleType
import com.example.data.habits.HabitsRepository
import com.example.data.habits.SubHabitDraft
import com.example.data.habits.TaskDraft
import com.example.data.notes.NotesRepository
import com.example.ui.habits.HabitDayCellState
import com.example.ui.habits.HabitGridItem
import com.example.ui.habits.HabitKind
import com.example.ui.habits.HabitTargetComparison
import com.example.ui.habits.HabitsDateColumn
import com.example.ui.habits.HabitsTabScreen
import com.example.ui.habits.HabitsViewModel
import com.example.ui.habits.SubHabitGridRow
import com.example.ui.habits.TaskQuotaStatus
import com.example.ui.habits.buildRecentHabitDateColumns
import com.example.ui.habits.resolveHabitDayCellState
import com.example.ui.notes.NotesBottomTab
import com.example.ui.notes.NotesHostScreen
import com.example.ui.notes.NotesViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/**
 * Focused unit and Compose UI tests for the redesigned unified Habits & Tasks PWA Grid.
 */
@RunWith(RobolectricTestRunner::class)
class HabitsTabFoundationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: NotesRepository
    private lateinit var habitsRepository: HabitsRepository
    private val trackedViewModels = mutableListOf<NotesViewModel>()

    private val testTimeZone: TimeZone = TimeZone.getTimeZone("UTC")
    private val fixedReferenceMillis: Long =
        requireNotNull(HabitLocalCalendar.parseIsoToLocalNoonCalendar("2026-11-28", testTimeZone)).timeInMillis

    private val testDates = listOf(
        HabitsDateColumn("2026-11-28", "SAT", "28", isToday = true, isFuture = false),
        HabitsDateColumn("2026-11-27", "FRI", "27", isToday = false, isFuture = false),
        HabitsDateColumn("2026-11-26", "THU", "26", isToday = false, isFuture = false),
        HabitsDateColumn("2026-11-25", "WED", "25", isToday = false, isFuture = false)
    )

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = NotesRepository(db.notesDao())
        habitsRepository = HabitsRepository(
            dao = db.habitsDao(),
            clock = { fixedReferenceMillis },
            timeZoneProvider = { testTimeZone }
        )
        trackedViewModels.clear()
    }

    @After
    fun tearDown() {
        runBlocking {
            trackedViewModels.forEach { vm ->
                vm.flushPendingSaveAsync()
                vm.awaitPendingPersistenceForTesting()
            }
        }
        trackedViewModels.clear()
        db.close()
    }

    private fun createViewModel(): NotesViewModel = NotesViewModel(
        application = app,
        repository = repository,
        autosaveDebounceMs = 50L
    ).also { trackedViewModels.add(it) }

    private fun createHabitsViewModel(): HabitsViewModel = HabitsViewModel(
        application = app,
        repository = habitsRepository,
        clock = { fixedReferenceMillis },
        timeZoneProvider = { testTimeZone }
    )

    private fun awaitCondition(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val mainLooperShadow = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            mainLooperShadow.idle()
            composeTestRule.waitForIdle()
            if (condition()) return
            mainLooperShadow.idleFor(25L, TimeUnit.MILLISECONDS)
            Thread.sleep(15L)
        }
        mainLooperShadow.idle()
        composeTestRule.waitForIdle()
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    @Test
    fun habits_01_liveEmptyStateRendersUnifiedGridHeaderWithoutOldSwitcherOrFakeSamples() {
        val vm = createViewModel()
        val habitsVm = createHabitsViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = vm,
                    habitsViewModel = habitsVm
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        awaitCondition { !habitsVm.uiState.value.isLoading }

        composeTestRule.onNodeWithTag("habits_tab_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_date_header_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_date_header_0").assertIsSelected()
        composeTestRule.onNodeWithTag("habits_date_header_1").assertIsNotSelected()
        composeTestRule.onNodeWithTag("habits_date_header_2").assertIsNotSelected()
        composeTestRule.onNodeWithTag("habits_date_header_3").assertIsNotSelected()

        // Compact unified empty state is visible when zero items are saved
        composeTestRule.onNodeWithTag("habits_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_empty_add_button").assertIsDisplayed()

        // Obsolete switcher, overview cards, preview banner, and roadmap card are gone
        assertEquals(0, composeTestRule.onAllNodesWithTag("habits_mode_switcher").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("habits_switch_tab_habits").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("habits_switch_tab_tasks").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("habits_daily_overview_card").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("tasks_quota_overview_card").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("habits_layout_preview_banner").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("habits_planned_capabilities_card").fetchSemanticsNodes().size)

        // No sample items were injected into real user state
        assertTrue(habitsVm.uiState.value.gridItems.isEmpty())
        assertTrue(vm.uiState.value.allActiveNotes.isEmpty())
    }

    @Test
    fun habits_02_recentDateColumnsOrderTodayThroughThreeDaysAgo() {
        val cal = Calendar.getInstance(Locale.US).apply {
            set(2026, Calendar.NOVEMBER, 28, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val columns = buildRecentHabitDateColumns(cal.timeInMillis, Locale.US)

        assertEquals(4, columns.size)
        assertEquals(listOf("2026-11-28", "2026-11-27", "2026-11-26", "2026-11-25"), columns.map { it.dateIso })
        assertEquals(listOf("28", "27", "26", "25"), columns.map { it.dayNumber })
        assertTrue(columns[0].isToday)
        assertFalse(columns[1].isToday)
        assertFalse(columns[2].isToday)
        assertFalse(columns[3].isToday)
    }

    @Test
    fun habits_03_cellStateResolverDistinguishesMissedFromFutureInactivePausedAndAllMeasurableModes() {
        // Scheduled past uncompleted -> MissedPast
        assertEquals(
            HabitDayCellState.MissedPast,
            resolveHabitDayCellState(
                kind = HabitKind.YES_NO,
                isScheduledOnDate = true,
                isPaused = false,
                isToday = false,
                isFuture = false,
                isCompleted = false
            )
        )

        // Uncompleted today -> PendingToday (never MissedPast)
        assertEquals(
            HabitDayCellState.PendingToday,
            resolveHabitDayCellState(
                kind = HabitKind.YES_NO,
                isScheduledOnDate = true,
                isPaused = false,
                isToday = true,
                isFuture = false,
                isCompleted = false
            )
        )

        // Future, inactive/unscheduled, and paused -> NEVER MissedPast
        assertEquals(
            HabitDayCellState.FutureDay,
            resolveHabitDayCellState(
                kind = HabitKind.YES_NO,
                isScheduledOnDate = true,
                isPaused = false,
                isToday = false,
                isFuture = true,
                isCompleted = false
            )
        )
        assertEquals(
            HabitDayCellState.InactiveScheduled,
            resolveHabitDayCellState(
                kind = HabitKind.YES_NO,
                isScheduledOnDate = false,
                isPaused = false,
                isToday = false,
                isFuture = false,
                isCompleted = false
            )
        )
        assertEquals(
            HabitDayCellState.InactiveScheduled,
            resolveHabitDayCellState(
                kind = HabitKind.YES_NO,
                isScheduledOnDate = true,
                isPaused = true,
                isToday = false,
                isFuture = false,
                isCompleted = false
            )
        )

        // Measurable AT_LEAST: 8 >= 8 met, 5 >= 8 not met
        val atLeastMet = resolveHabitDayCellState(
            kind = HabitKind.MEASURABLE,
            isScheduledOnDate = true,
            isPaused = false,
            isToday = false,
            isFuture = false,
            recordedValue = 8.0,
            targetValue = 8.0,
            targetComparison = HabitTargetComparison.AT_LEAST
        ) as HabitDayCellState.MeasurableValue
        assertTrue(atLeastMet.meetsTarget)

        val atLeastUnmet = resolveHabitDayCellState(
            kind = HabitKind.MEASURABLE,
            isScheduledOnDate = true,
            isPaused = false,
            isToday = false,
            isFuture = false,
            recordedValue = 5.0,
            targetValue = 8.0,
            targetComparison = HabitTargetComparison.AT_LEAST
        ) as HabitDayCellState.MeasurableValue
        assertFalse(atLeastUnmet.meetsTarget)

        // Measurable AT_MOST: 1 <= 2 met, 4 <= 2 NOT met
        val atMostMet = resolveHabitDayCellState(
            kind = HabitKind.MEASURABLE,
            isScheduledOnDate = true,
            isPaused = false,
            isToday = false,
            isFuture = false,
            recordedValue = 1.0,
            targetValue = 2.0,
            targetComparison = HabitTargetComparison.AT_MOST
        ) as HabitDayCellState.MeasurableValue
        assertTrue(atMostMet.meetsTarget)

        val atMostUnmet = resolveHabitDayCellState(
            kind = HabitKind.MEASURABLE,
            isScheduledOnDate = true,
            isPaused = false,
            isToday = false,
            isFuture = false,
            recordedValue = 4.0,
            targetValue = 2.0,
            targetComparison = HabitTargetComparison.AT_MOST
        ) as HabitDayCellState.MeasurableValue
        assertFalse(atMostUnmet.meetsTarget)

        // Measurable EXACTLY: 30 == 30 met, 25 != 30 and 35 != 30 NOT met
        val exactMet = resolveHabitDayCellState(
            kind = HabitKind.MEASURABLE,
            isScheduledOnDate = true,
            isPaused = false,
            isToday = false,
            isFuture = false,
            recordedValue = 30.0,
            targetValue = 30.0,
            targetComparison = HabitTargetComparison.EXACTLY
        ) as HabitDayCellState.MeasurableValue
        assertTrue(exactMet.meetsTarget)

        val exactOver = resolveHabitDayCellState(
            kind = HabitKind.MEASURABLE,
            isScheduledOnDate = true,
            isPaused = false,
            isToday = false,
            isFuture = false,
            recordedValue = 35.0,
            targetValue = 30.0,
            targetComparison = HabitTargetComparison.EXACTLY
        ) as HabitDayCellState.MeasurableValue
        assertFalse(exactOver.meetsTarget)
    }

    @Test
    fun habits_04_unifiedGridAlignsHeaderHabitCellsAndRendersDistinctStatesAndMeasurableModes() {
        val datesWithFuture = listOf(
            HabitsDateColumn("2026-11-29", "SUN", "29", isToday = false, isFuture = true),
            HabitsDateColumn("2026-11-28", "SAT", "28", isToday = true, isFuture = false),
            HabitsDateColumn("2026-11-27", "FRI", "27", isToday = false, isFuture = false),
            HabitsDateColumn("2026-11-26", "THU", "26", isToday = false, isFuture = false)
        )

        val items: List<HabitGridItem> = listOf(
            HabitGridItem.HabitRow(
                id = "h_yesno",
                name = "Morning Walk",
                icon = "🚶",
                kind = HabitKind.YES_NO,
                scheduleSummary = "Daily",
                tags = listOf("health"),
                progressFraction = 0.5f,
                dayCells = listOf(
                    HabitDayCellState.FutureDay,
                    HabitDayCellState.CompletedCheck,
                    HabitDayCellState.MissedPast,
                    HabitDayCellState.InactiveScheduled
                )
            ),
            HabitGridItem.HabitRow(
                id = "h_at_most",
                name = "Caffeine Limit",
                kind = HabitKind.MEASURABLE,
                scheduleSummary = "Daily",
                targetSummary = HabitTargetComparison.AT_MOST.formatCompactRule(2.0, "cups"),
                targetComparison = HabitTargetComparison.AT_MOST,
                progressFraction = 0.75f,
                dayCells = listOf(
                    HabitDayCellState.FutureDay,
                    HabitDayCellState.MeasurableValue(1.0, "1", true, HabitTargetComparison.AT_MOST),
                    HabitDayCellState.MeasurableValue(4.0, "4", false, HabitTargetComparison.AT_MOST),
                    HabitDayCellState.MissedPast
                )
            ),
            HabitGridItem.HabitRow(
                id = "h_exact",
                name = "Piano Practice",
                kind = HabitKind.MEASURABLE,
                scheduleSummary = "Daily",
                targetSummary = HabitTargetComparison.EXACTLY.formatCompactRule(30.0, "min"),
                targetComparison = HabitTargetComparison.EXACTLY,
                progressFraction = 1f,
                dayCells = listOf(
                    HabitDayCellState.FutureDay,
                    HabitDayCellState.MeasurableValue(30.0, "30", true, HabitTargetComparison.EXACTLY),
                    HabitDayCellState.MeasurableValue(40.0, "40", false, HabitTargetComparison.EXACTLY),
                    HabitDayCellState.InactiveScheduled
                )
            ),
            HabitGridItem.HabitRow(
                id = "h_paused",
                name = "Long Run",
                kind = HabitKind.YES_NO,
                scheduleSummary = "Weekly",
                isPaused = true,
                dayCells = listOf(
                    HabitDayCellState.FutureDay,
                    HabitDayCellState.InactiveScheduled,
                    HabitDayCellState.MissedPast, // Guarded in UI so paused never renders Missed
                    HabitDayCellState.InactiveScheduled
                )
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(400.dp).height(640.dp)) {
                    HabitsTabScreen(
                        items = items,
                        dateColumns = datesWithFuture
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Column alignment: header 0..3 left/right matches habit cells 0..3 within 1dp
        for (i in 0 until 4) {
            val headerBounds = composeTestRule.onNodeWithTag("habits_date_header_$i").getUnclippedBoundsInRoot()
            val cellBounds = composeTestRule.onNodeWithTag("habit_cell_h_yesno_$i").getUnclippedBoundsInRoot()
            assertTrue(
                "Column $i left misaligned: header=${headerBounds.left}, cell=${cellBounds.left}",
                abs((headerBounds.left - cellBounds.left).value) <= 1f
            )
            assertTrue(
                "Column $i right misaligned: header=${headerBounds.right}, cell=${cellBounds.right}",
                abs((headerBounds.right - cellBounds.right).value) <= 1f
            )
        }

        // Non-color-only state semantics distinguish Future, Completed, Missed, Inactive
        composeTestRule.onNodeWithTag("habit_cell_h_yesno_0")
            .assertContentDescriptionContains("Future day", substring = true)
        composeTestRule.onNodeWithTag("habit_cell_h_yesno_1")
            .assertContentDescriptionContains("Completed", substring = true)
        composeTestRule.onNodeWithTag("habit_cell_h_yesno_2")
            .assertContentDescriptionContains("Missed", substring = true)
        composeTestRule.onNodeWithTag("habit_cell_h_yesno_3")
            .assertContentDescriptionContains("Inactive or paused", substring = true)

        // Measurable AT_MOST and EXACTLY display distinct met vs not-met semantics
        composeTestRule.onNodeWithTag("habit_cell_h_at_most_1")
            .assertContentDescriptionContains("target met (At most)", substring = true)
        composeTestRule.onNodeWithTag("habit_cell_h_at_most_2")
            .assertContentDescriptionContains("target not met (At most)", substring = true)
        composeTestRule.onNodeWithTag("habit_cell_h_exact_1")
            .assertContentDescriptionContains("target met (Exactly)", substring = true)
        composeTestRule.onNodeWithTag("habit_cell_h_exact_2")
            .assertContentDescriptionContains("target not met (Exactly)", substring = true)

        // Paused habit displays Paused badge and never marks past days missed
        composeTestRule.onNodeWithTag("habit_paused_badge_h_paused").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habit_cell_h_paused_2")
            .assertContentDescriptionContains("Inactive or paused", substring = true)
    }

    @Test
    fun habits_05_combinationHabitExpandsInlineWithExactSubRowColumnAlignmentAndCollapses() {
        val combo = HabitGridItem.HabitRow(
            id = "h_combo",
            name = "Evening Routine",
            kind = HabitKind.COMBINATION,
            scheduleSummary = "Daily",
            progressFraction = 0.5f,
            dayCells = listOf(
                HabitDayCellState.CombinationPartial(50),
                HabitDayCellState.CompletedCheck,
                HabitDayCellState.MissedPast,
                HabitDayCellState.CompletedCheck
            ),
            subHabits = listOf(
                SubHabitGridRow(
                    id = "s_read",
                    name = "Read 20 min",
                    kind = HabitKind.MEASURABLE,
                    targetLabel = "≥ 20 min",
                    progressFraction = 1f,
                    dayCells = listOf(
                        HabitDayCellState.MeasurableValue(25.0, "25", true, HabitTargetComparison.AT_LEAST),
                        HabitDayCellState.MeasurableValue(20.0, "20", true, HabitTargetComparison.AT_LEAST),
                        HabitDayCellState.MissedPast,
                        HabitDayCellState.MeasurableValue(22.0, "22", true, HabitTargetComparison.AT_LEAST)
                    )
                ),
                SubHabitGridRow(
                    id = "s_stretch",
                    name = "Stretch",
                    kind = HabitKind.YES_NO,
                    progressFraction = 0f,
                    dayCells = listOf(
                        HabitDayCellState.PendingToday,
                        HabitDayCellState.CompletedCheck,
                        HabitDayCellState.MissedPast,
                        HabitDayCellState.CompletedCheck
                    )
                )
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                var expandedIds by remember { mutableStateOf(emptySet<String>()) }
                Box(modifier = Modifier.width(400.dp).height(640.dp)) {
                    HabitsTabScreen(
                        items = listOf(combo),
                        dateColumns = testDates,
                        expandedCombinationIds = expandedIds,
                        onToggleCombinationExpanded = { id ->
                            expandedIds = if (id in expandedIds) expandedIds - id else expandedIds + id
                        }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        // Initially collapsed
        assertEquals(0, composeTestRule.onAllNodesWithTag("subhabit_row_h_combo_s_read").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("habit_combo_toggle_h_combo")
            .assertContentDescriptionContains("Expand sub-habits", substring = true)

        // Tap expand control -> sub-habits render inline
        composeTestRule.onNodeWithTag("habit_combo_toggle_h_combo").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("habit_combo_toggle_h_combo")
            .assertContentDescriptionContains("Collapse sub-habits", substring = true)
        composeTestRule.onNodeWithTag("subhabit_row_h_combo_s_read").assertIsDisplayed()
        composeTestRule.onNodeWithTag("subhabit_row_h_combo_s_stretch").assertIsDisplayed()
        composeTestRule.onNodeWithTag("subhabit_cell_h_combo_s_read_0")
            .assertContentDescriptionContains("target met (At least)", substring = true)

        // Sub-habit cells 0..3 align pixel-for-pixel with parent habit cells & date headers
        for (i in 0 until 4) {
            val headerBounds = composeTestRule.onNodeWithTag("habits_date_header_$i").getUnclippedBoundsInRoot()
            val parentBounds = composeTestRule.onNodeWithTag("habit_cell_h_combo_$i").getUnclippedBoundsInRoot()
            val subBounds = composeTestRule.onNodeWithTag("subhabit_cell_h_combo_s_read_$i").getUnclippedBoundsInRoot()

            assertTrue(abs((headerBounds.left - subBounds.left).value) <= 1f)
            assertTrue(abs((headerBounds.right - subBounds.right).value) <= 1f)
            assertTrue(abs((parentBounds.left - subBounds.left).value) <= 1f)
            assertTrue(abs((parentBounds.right - subBounds.right).value) <= 1f)
        }

        // Collapse again
        composeTestRule.onNodeWithTag("habit_combo_toggle_h_combo").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0, composeTestRule.onAllNodesWithTag("subhabit_row_h_combo_s_read").fetchSemanticsNodes().size)
    }

    @Test
    fun habits_06_tasksAppearInSameUnifiedGridWithFiniteQuotaAndNoRecurringMissedIndicators() {
        val items: List<HabitGridItem> = listOf(
            HabitGridItem.HabitRow(
                id = "h_water",
                name = "Drink Water",
                kind = HabitKind.YES_NO,
                scheduleSummary = "Daily",
                progressFraction = 1f,
                dayCells = List(4) { HabitDayCellState.CompletedCheck }
            ),
            HabitGridItem.TaskRow(
                id = "t_chapters",
                name = "Read 12 Chapters",
                completedUnits = 7,
                totalQuota = 12,
                unitLabel = "chapters",
                deadlineLabel = "Due in 9 days",
                status = TaskQuotaStatus.IN_PROGRESS,
                dailyUnits = listOf(2, 0, 3, 2)
            ),
            HabitGridItem.TaskRow(
                id = "t_lessons",
                name = "Complete 5 Lessons",
                completedUnits = 0,
                totalQuota = 5,
                unitLabel = "lessons",
                deadlineLabel = "Due Dec 15",
                status = TaskQuotaStatus.NOT_STARTED,
                dailyUnits = listOf(0, 0, 0, 0)
            ),
            HabitGridItem.TaskRow(
                id = "t_exercises",
                name = "Finish 20 Exercises",
                completedUnits = 20,
                totalQuota = 20,
                unitLabel = "exercises",
                deadlineLabel = "Quota reached",
                status = TaskQuotaStatus.COMPLETED,
                dailyUnits = listOf(4, 6, 5, 5)
            )
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(400.dp).height(640.dp)) {
                    HabitsTabScreen(items = items, dateColumns = testDates)
                }
            }
        }
        composeTestRule.waitForIdle()

        // Both Habit and Tasks are rendered in the same unified list
        composeTestRule.onNodeWithTag("habit_row_h_water").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_row_t_chapters").assertIsDisplayed()
        composeTestRule.onNodeWithText("7 / 12 chapters · Due in 9 days").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_status_t_chapters").assertIsDisplayed()
        composeTestRule.onNodeWithText("In progress").assertIsDisplayed()

        composeTestRule.onNodeWithText("0 / 5 lessons · Due Dec 15").assertIsDisplayed()
        composeTestRule.onNodeWithText("Not started").assertIsDisplayed()

        composeTestRule.onNodeWithTag("habits_grid_list")
            .performScrollToNode(hasTestTag("task_card_t_exercises"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("20 / 20 exercises · Quota reached").assertIsDisplayed()
        composeTestRule.onNodeWithText("Completed").assertIsDisplayed()

        composeTestRule.onNodeWithTag("habits_grid_list")
            .performScrollToNode(hasTestTag("task_card_t_chapters"))
        composeTestRule.waitForIdle()

        // Task renders 4 date cells aligned pixel-for-pixel with the 4 date header columns
        for (i in 0 until 4) {
            val headerBounds = composeTestRule.onNodeWithTag("habits_date_header_$i").getUnclippedBoundsInRoot()
            val taskCellBounds = composeTestRule.onNodeWithTag("task_cell_t_chapters_$i").getUnclippedBoundsInRoot()
            assertTrue(
                "Task column $i left misaligned: header=${headerBounds.left}, cell=${taskCellBounds.left}",
                abs((headerBounds.left - taskCellBounds.left).value) <= 1f
            )
            assertTrue(
                "Task column $i right misaligned: header=${headerBounds.right}, cell=${taskCellBounds.right}",
                abs((headerBounds.right - taskCellBounds.right).value) <= 1f
            )
        }
        composeTestRule.onNodeWithTag("task_cell_t_chapters_0")
            .assertContentDescriptionContains("+2 logged", substring = true)
        composeTestRule.onNodeWithTag("task_cell_t_chapters_1")
            .assertContentDescriptionContains("no progress logged", substring = true)

        // Tasks do NOT render recurring daily habit cells or missed-day crosses
        assertEquals(0, composeTestRule.onAllNodesWithTag("habit_cell_t_chapters_0").fetchSemanticsNodes().size)
        assertEquals(0, composeTestRule.onAllNodesWithTag("habit_cell_t_chapters_1").fetchSemanticsNodes().size)
    }

    @Test
    fun habits_07_addChooserOpensRealHabitAndTaskFormsAndPersistsCreatedItems() {
        val vm = createViewModel()
        val habitsVm = createHabitsViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = vm,
                    habitsViewModel = habitsVm
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        awaitCondition { !habitsVm.uiState.value.isLoading }

        // 1. Empty-state Add button opens chooser with New Habit & New Task
        composeTestRule.onNodeWithTag("habits_empty_add_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(habitsVm.uiState.value.showAddChooser)
        composeTestRule.onNodeWithTag("habits_add_chooser_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_choose_new_habit").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_choose_new_task").assertIsDisplayed()

        // 2. Selecting New Habit opens real HabitEditorDialog and saves persistently
        composeTestRule.onNodeWithTag("habits_choose_new_habit").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habit_editor_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habit_form_name_input").performTextInput("Evening Stretch")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habit_form_save_button").performClick()
        awaitCondition {
            habitsVm.uiState.value.habitEditor == null && habitsVm.uiState.value.gridItems.size == 1
        }
        composeTestRule.onNodeWithText("Evening Stretch").assertIsDisplayed()

        // 3. Central + FAB while on Habits opens Habits chooser -> New Task opens TaskEditorDialog
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habits_add_chooser_dialog").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("notes_add_chooser_dialog").fetchSemanticsNodes().size)

        composeTestRule.onNodeWithTag("habits_choose_new_task").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_editor_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_form_name_input").performTextInput("Read Kotlin Book")
        composeTestRule.onNodeWithTag("task_form_quota_input").performTextClearance()
        composeTestRule.onNodeWithTag("task_form_quota_input").performTextInput("12")
        composeTestRule.onNodeWithTag("task_form_unit_input").performTextInput("chapters")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_form_save_button").performClick()
        awaitCondition {
            habitsVm.uiState.value.taskEditor == null && habitsVm.uiState.value.gridItems.size == 2
        }
        composeTestRule.onNodeWithText("Read Kotlin Book").assertIsDisplayed()

        // 4. Switching to Notes restores standard NoteAddChooserDialog on central +
        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").performClick()
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_add_chooser_dialog").assertIsDisplayed()
    }

    @Test
    fun habits_08_narrowScreenLargeFontPreservesTouchTargetsHeaderSeparationAndScrolling() {
        val manyItems: List<HabitGridItem> = (1..12).map { index ->
            if (index % 3 == 0) {
                HabitGridItem.TaskRow(
                    id = "task_$index",
                    name = "Long Finite Task Title Number $index For Wrapping Verification",
                    completedUnits = index,
                    totalQuota = 20,
                    unitLabel = "chapters",
                    deadlineLabel = "Due in $index days",
                    status = TaskQuotaStatus.IN_PROGRESS
                )
            } else {
                HabitGridItem.HabitRow(
                    id = "habit_$index",
                    name = "Long Recurring Habit Name Number $index",
                    kind = if (index == 1) HabitKind.COMBINATION else HabitKind.YES_NO,
                    scheduleSummary = "Daily",
                    progressFraction = 0.75f,
                    dayCells = listOf(
                        HabitDayCellState.CompletedCheck,
                        HabitDayCellState.CompletedCheck,
                        HabitDayCellState.MissedPast,
                        HabitDayCellState.CompletedCheck
                    ),
                    subHabits = if (index == 1) {
                        listOf(
                            SubHabitGridRow(
                                id = "sub_1",
                                name = "Sub step",
                                dayCells = List(4) { HabitDayCellState.CompletedCheck }
                            )
                        )
                    } else {
                        emptyList()
                    }
                )
            }
        }

        composeTestRule.setContent {
            MyApplicationTheme {
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
                ) {
                    Box(modifier = Modifier.width(320.dp).height(560.dp)) {
                        HabitsTabScreen(
                            items = manyItems,
                            dateColumns = testDates
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        // Pinned header does not cover first row
        val headerBounds = composeTestRule.onNodeWithTag("habits_date_header_row").getUnclippedBoundsInRoot()
        val firstRowBounds = composeTestRule.onNodeWithTag("habit_row_habit_1").getUnclippedBoundsInRoot()
        assertTrue(
            "Pinned date header must not overlap first row (headerBottom=${headerBounds.bottom}, firstRowTop=${firstRowBounds.top})",
            headerBounds.bottom <= firstRowBounds.top + 2.dp
        )

        // Interactive cells and combination expand button meet >= 48dp accessible touch target
        val cell0Bounds = composeTestRule.onNodeWithTag("habit_cell_habit_1_0").getUnclippedBoundsInRoot()
        assertTrue("Date cell width >= 48dp", (cell0Bounds.right - cell0Bounds.left) >= 48.dp)
        assertTrue("Date cell height >= 48dp", (cell0Bounds.bottom - cell0Bounds.top) >= 48.dp)

        val toggleBounds = composeTestRule.onNodeWithTag("habit_combo_toggle_habit_1").getUnclippedBoundsInRoot()
        assertTrue("Combo toggle height >= 48dp", (toggleBounds.bottom - toggleBounds.top) >= 48.dp)
        assertTrue("Combo toggle width >= 48dp", (toggleBounds.right - toggleBounds.left) >= 48.dp)

        // Vertical scrolling works to reach bottom row on narrow 320x560 viewport
        composeTestRule.onNodeWithTag("habits_grid_list")
            .performScrollToNode(hasTestTag("task_row_task_12"))
        composeTestRule.onNodeWithTag("task_row_task_12").assertIsDisplayed()
    }

    @Test
    fun habits_09_navigationAcrossNotesHabitsExpenseAndCalendarRemainsIntact() {
        val vm = createViewModel()
        val habitsVm = createHabitsViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(
                    onReturnToMap = {},
                    notesViewModel = vm,
                    habitsViewModel = habitsVm
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        assertEquals(NotesBottomTab.HABITS, vm.uiState.value.activeTab)
        composeTestRule.onNodeWithTag("habits_tab_root").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_expense").performClick()
        assertEquals(NotesBottomTab.EXPENSE, vm.uiState.value.activeTab)
        composeTestRule.onNodeWithTag("expense_tab_root").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").performClick()
        assertEquals(NotesBottomTab.CALENDAR, vm.uiState.value.activeTab)
        composeTestRule.onNodeWithTag("notes_stage2_placeholder_calendar").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").performClick()
        assertEquals(NotesBottomTab.NOTES, vm.uiState.value.activeTab)
        composeTestRule.onNodeWithTag("notes_empty_state").assertIsDisplayed()
    }

    @Test
    fun habits_10_gridCheckInMeasurableDialogTaskProgressAndDetailViewsWorkEndToEnd() {
        val yesNoId: String
        val measurableId: String
        val taskId: String
        runBlocking {
            yesNoId = habitsRepository.createHabit(
                HabitDraft(
                    name = "Meditate",
                    kind = HabitKind.YES_NO,
                    schedule = HabitScheduleConfig(HabitScheduleType.DAILY)
                )
            ).getOrThrow().id
            measurableId = habitsRepository.createHabit(
                HabitDraft(
                    name = "Coffee Cap",
                    kind = HabitKind.MEASURABLE,
                    schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                    measurable = HabitMeasurableConfig(
                        comparison = HabitTargetComparison.AT_MOST,
                        targetValue = 2.0,
                        unit = "cups"
                    )
                )
            ).getOrThrow().id
            taskId = habitsRepository.createTask(
                TaskDraft(
                    name = "Finish Exercises",
                    totalQuota = 10,
                    unit = "sets"
                )
            ).getOrThrow().id
        }

        val vm = createViewModel()
        val habitsVm = createHabitsViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(400.dp).height(640.dp)) {
                    NotesHostScreen(
                        onReturnToMap = {},
                        notesViewModel = vm,
                        habitsViewModel = habitsVm
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        awaitCondition { habitsVm.uiState.value.gridItems.size == 3 }

        // 1. Toggle Yes/No habit today cell -> Completed
        composeTestRule.onNodeWithTag("habit_cell_${yesNoId}_0").performClick()
        awaitCondition {
            val row = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>()
                .firstOrNull { it.id == yesNoId }
            row?.dayCells?.firstOrNull() == HabitDayCellState.CompletedCheck
        }
        composeTestRule.onNodeWithTag("habit_cell_${yesNoId}_0")
            .assertContentDescriptionContains("Completed", substring = true)

        // 2. Tap Measurable cell -> atomic +1 (1 cup, target met); long-press -> opens MeasurableInputDialog -> set 3 (not met)
        composeTestRule.onNodeWithTag("habit_cell_${measurableId}_0").performClick()
        awaitCondition {
            val cell = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>()
                .firstOrNull { it.id == measurableId }
                ?.dayCells?.firstOrNull() as? HabitDayCellState.MeasurableValue
            cell?.value == 1.0 && cell.meetsTarget
        }
        composeTestRule.onNodeWithTag("habit_cell_${measurableId}_0")
            .assertContentDescriptionContains("target met (At most)", substring = true)

        composeTestRule.onNodeWithTag("habit_cell_${measurableId}_0").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("measurable_input_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("measurable_value_input").performTextClearance()
        composeTestRule.onNodeWithTag("measurable_value_input").performTextInput("3")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("measurable_save_button").performClick()
        awaitCondition {
            val cell = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>()
                .firstOrNull { it.id == measurableId }
                ?.dayCells?.firstOrNull() as? HabitDayCellState.MeasurableValue
            habitsVm.uiState.value.measurablePrompt == null && cell?.value == 3.0 && !cell.meetsTarget
        }
        composeTestRule.onNodeWithTag("habit_cell_${measurableId}_0")
            .assertContentDescriptionContains("target not met (At most)", substring = true)

        // 3. Tap Task today cell -> +1; long-press yesterday cell -> TaskProgressDialog scoped to 2026-11-27 -> +2 -> total 3/10
        composeTestRule.onNodeWithTag("task_cell_${taskId}_0").performClick()
        awaitCondition {
            val row = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.TaskRow>()
                .firstOrNull { it.id == taskId }
            row?.completedUnits == 1 && row.dailyUnits == listOf(1, 0, 0, 0)
        }
        composeTestRule.onNodeWithTag("task_cell_${taskId}_1").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_progress_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_progress_date_label").assertIsDisplayed()
        assertEquals("2026-11-27", habitsVm.uiState.value.taskProgressPrompt?.dateIso)
        composeTestRule.onNodeWithTag("task_progress_quick_2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_progress_save_button").performClick()
        awaitCondition {
            val row = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.TaskRow>()
                .firstOrNull { it.id == taskId }
            habitsVm.uiState.value.taskProgressPrompt == null &&
                row?.completedUnits == 3 &&
                row.dailyUnits == listOf(1, 2, 0, 0)
        }

        // 4. Open Habit Detail -> verifies stats KPIs & native charts, then Back to grid
        composeTestRule.onNodeWithTag("habit_info_$yesNoId").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habits_detail_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habit_stat_current_streak").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habit_stat_completion_rate").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habit_detail_list")
            .performScrollToNode(hasTestTag("habit_daily_trend_chart"))
        composeTestRule.onNodeWithTag("habit_daily_trend_chart").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_detail_back_button").performClick()
        composeTestRule.waitForIdle()
        assertNull(habitsVm.uiState.value.openedDetailItemId)

        // 5. Open Task Detail -> verifies remaining quota & cumulative progress chart, NO habit streaks
        composeTestRule.onNodeWithTag("task_info_$taskId").performClick()
        composeTestRule.waitForIdle()
        assertEquals(taskId, habitsVm.uiState.value.openedDetailItemId)
        composeTestRule.onNodeWithTag("habits_detail_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_detail_quota_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_stat_remaining").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("habit_stat_current_streak").fetchSemanticsNodes().size)
        assertNotNull(habitsVm.uiState.value.openedTaskAnalytics)
        composeTestRule.onNodeWithTag("task_detail_list")
            .performScrollToNode(hasTestTag("task_progress_chart"))
        composeTestRule.onNodeWithTag("task_progress_chart").assertIsDisplayed()
    }

    @Test
    fun habits_11_yesNoLongPressDailyNoteDialogDoesNotToggleCompletionAndShowsInDetail() {
        val habitId: String
        runBlocking {
            habitId = habitsRepository.createHabit(
                HabitDraft(
                    name = "Morning Stretch",
                    kind = HabitKind.YES_NO,
                    schedule = HabitScheduleConfig(HabitScheduleType.DAILY)
                )
            ).getOrThrow().id
        }

        val vm = createViewModel()
        val habitsVm = createHabitsViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(400.dp).height(640.dp)) {
                    NotesHostScreen(
                        onReturnToMap = {},
                        notesViewModel = vm,
                        habitsViewModel = habitsVm
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        awaitCondition { habitsVm.uiState.value.gridItems.size == 1 }

        // Long-press Yes/No today cell -> opens Daily Note Dialog without completing habit
        composeTestRule.onNodeWithTag("habit_cell_${habitId}_0").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habit_daily_note_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_note_date_label").assertIsDisplayed()
        composeTestRule.onNodeWithTag("daily_note_input").performTextInput("Tight hamstrings today")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_note_save_button").performClick()

        awaitCondition {
            val row = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>()
                .firstOrNull { it.id == habitId }
            habitsVm.uiState.value.dailyNotePrompt == null &&
                row?.dayHasNotes?.firstOrNull() == true
        }

        // Habit remains uncompleted (PendingToday), displays subtle note dot and Has note semantics
        val rowAfterNote = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>().single()
        assertEquals(HabitDayCellState.PendingToday, rowAfterNote.dayCells.first())
        composeTestRule.onNodeWithTag("habit_cell_${habitId}_0_note_dot", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("habit_cell_${habitId}_0")
            .assertContentDescriptionContains("Has note", substring = true)

        // Open Habit Detail -> saved daily note appears in history row
        composeTestRule.onNodeWithTag("habit_info_$habitId").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habit_detail_list")
            .performScrollToNode(hasTestTag("habit_history_row_2026-11-28"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habit_history_note_2026-11-28", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Tight hamstrings today", useUnmergedTree = true).assertIsDisplayed()

        // Return to grid, complete via short tap, then verify daily note persists
        composeTestRule.onNodeWithTag("habits_detail_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habit_cell_${habitId}_0").performClick()
        awaitCondition {
            val row = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>().single()
            row.dayCells.first() == HabitDayCellState.CompletedCheck && row.dayHasNotes.first()
        }

        // Long-press again -> Clear note -> habit stays Completed!
        composeTestRule.onNodeWithTag("habit_cell_${habitId}_0").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("daily_note_clear_button").performClick()
        awaitCondition {
            val row = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>().single()
            habitsVm.uiState.value.dailyNotePrompt == null && !row.dayHasNotes.first()
        }
        val finalRow = habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>().single()
        assertEquals(HabitDayCellState.CompletedCheck, finalRow.dayCells.first())
        assertEquals(0, composeTestRule.onAllNodesWithTag("habit_cell_${habitId}_0_note_dot", useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun habits_12_multiSelectModeBulkArchiveBulkDeleteAndSubHabitIsolation() {
        val h1Id: String
        val comboId: String
        val taskId: String
        runBlocking {
            h1Id = habitsRepository.createHabit(
                HabitDraft(name = "Daily Walk", kind = HabitKind.YES_NO, schedule = HabitScheduleConfig(HabitScheduleType.DAILY))
            ).getOrThrow().id
            habitsRepository.toggleYesNoCheckIn(h1Id, "2026-11-28").getOrThrow()

            comboId = habitsRepository.createHabit(
                HabitDraft(
                    name = "Evening Stack",
                    kind = HabitKind.COMBINATION,
                    schedule = HabitScheduleConfig(HabitScheduleType.DAILY),
                    subHabits = listOf(
                        SubHabitDraft(name = "Sub Read", kind = HabitKind.YES_NO, schedule = HabitScheduleConfig(HabitScheduleType.DAILY))
                    )
                )
            ).getOrThrow().id

            taskId = habitsRepository.createTask(
                TaskDraft(name = "Finish Slides", totalQuota = 5, unit = "slides")
            ).getOrThrow().id
            habitsRepository.logTaskProgressIncrement(taskId, 2, dateIso = "2026-11-28").getOrThrow()
        }

        val vm = createViewModel()
        val habitsVm = createHabitsViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(400.dp).height(700.dp)) {
                    NotesHostScreen(
                        onReturnToMap = {},
                        notesViewModel = vm,
                        habitsViewModel = habitsVm
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        awaitCondition { habitsVm.uiState.value.gridItems.size == 3 }

        // Expand Combination first so sub-habit row is visible
        composeTestRule.onNodeWithTag("habit_combo_toggle_$comboId").performClick()
        composeTestRule.waitForIdle()
        val subId = (habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>()
            .first { it.id == comboId }).subHabits.single().id
        composeTestRule.onNodeWithTag("subhabit_row_${comboId}_$subId").assertIsDisplayed()

        // Long-press top-level habit info -> enters multi-select mode with 1 selected
        composeTestRule.onNodeWithTag("habit_info_$h1Id").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habits_selection_topbar").assertIsDisplayed()
        composeTestRule.onNodeWithText("1 selected").assertIsDisplayed()
        assertEquals(setOf(h1Id), habitsVm.uiState.value.selectedItemIds)

        // Tapping a date cell in selection mode toggles selection instead of mutating task progress!
        composeTestRule.onNodeWithTag("habits_grid_list")
            .performScrollToNode(hasTestTag("task_card_$taskId"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_cell_${taskId}_0").performClick()
        composeTestRule.waitForIdle()
        assertEquals(setOf(h1Id, taskId), habitsVm.uiState.value.selectedItemIds)
        composeTestRule.onNodeWithText("2 selected").assertIsDisplayed()
        assertEquals(2, (habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.TaskRow>().single()).completedUnits)

        // Tapping a Combination sub-habit row in selection mode toggles the parent Combination (NOT the sub-habit ID)
        composeTestRule.onNodeWithTag("habits_grid_list")
            .performScrollToNode(hasTestTag("habit_card_$comboId"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("subhabit_row_${comboId}_$subId").performClick()
        composeTestRule.waitForIdle()
        assertTrue(comboId in habitsVm.uiState.value.selectedItemIds)
        assertFalse(subId in habitsVm.uiState.value.selectedItemIds)
        composeTestRule.onNodeWithText("3 selected").assertIsDisplayed()

        // Cancel button exits selection mode cleanly
        composeTestRule.onNodeWithTag("habits_selection_cancel").performClick()
        composeTestRule.waitForIdle()
        assertFalse(habitsVm.uiState.value.isSelectionMode)
        assertEquals(0, composeTestRule.onAllNodesWithTag("habits_selection_topbar").fetchSemanticsNodes().size)

        // Re-enter selection mode on h1 -> Bulk Archive -> preserves history in DB
        composeTestRule.onNodeWithTag("habits_grid_list")
            .performScrollToNode(hasTestTag("habit_card_$h1Id"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habit_info_$h1Id").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habits_selection_archive").performClick()
        awaitCondition {
            !habitsVm.uiState.value.isSelectionMode &&
                habitsVm.uiState.value.gridItems.size == 2 &&
                habitsVm.uiState.value.archivedItems.size == 1
        }
        runBlocking {
            assertEquals(1, db.habitsDao().getRecordsForHabit(h1Id).size)
        }

        // Select remaining task -> Bulk Delete -> confirmation dialog -> soft delete preserving task logs
        composeTestRule.onNodeWithTag("habits_grid_list")
            .performScrollToNode(hasTestTag("task_card_$taskId"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_info_$taskId").performTouchInput { longClick() }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habits_selection_delete").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habits_bulk_delete_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_bulk_delete_confirm_button").performClick()
        awaitCondition {
            !habitsVm.uiState.value.isSelectionMode &&
                habitsVm.uiState.value.bulkDeleteConfirmIds.isEmpty() &&
                habitsVm.uiState.value.gridItems.size == 1
        }
        runBlocking {
            assertEquals(1, db.habitsDao().getTaskProgressLogsForHabit(taskId).size)
        }
    }

    @Test
    fun habits_13_uHabitsCardLayoutGroupsCombinationSubHabitsInsideParentCard() {
        val combo = HabitGridItem.HabitRow(
            id = "h_card_combo",
            name = "Morning Stack",
            kind = HabitKind.COMBINATION,
            scheduleSummary = "Daily",
            dayCells = List(4) { HabitDayCellState.CombinationPartial(50) },
            subHabits = listOf(
                SubHabitGridRow(
                    id = "s_one",
                    name = "Drink Water",
                    dayCells = List(4) { HabitDayCellState.CompletedCheck }
                )
            )
        )
        val task = HabitGridItem.TaskRow(
            id = "t_card_task",
            name = "Write Tests",
            completedUnits = 1,
            totalQuota = 4,
            unitLabel = "tests",
            deadlineLabel = "No deadline",
            status = TaskQuotaStatus.IN_PROGRESS,
            dailyUnits = listOf(1, 0, 0, 0)
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                Box(modifier = Modifier.width(400.dp).height(640.dp)) {
                    HabitsTabScreen(
                        items = listOf(combo, task),
                        dateColumns = testDates,
                        expandedCombinationIds = setOf("h_card_combo")
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        val comboCardBounds = composeTestRule.onNodeWithTag("habit_card_h_card_combo").getUnclippedBoundsInRoot()
        val subRowBounds = composeTestRule.onNodeWithTag("subhabit_row_h_card_combo_s_one").getUnclippedBoundsInRoot()
        val taskCardBounds = composeTestRule.onNodeWithTag("task_card_t_card_task").getUnclippedBoundsInRoot()

        // Sub-habit row is visually grouped inside its parent Combination card
        assertTrue(subRowBounds.top >= comboCardBounds.top)
        assertTrue(subRowBounds.bottom <= comboCardBounds.bottom + 1.dp)
        // Top-level cards have crisp vertical separation (uHabits card spacing)
        assertTrue(
            "Expected visible separation between cards (comboBottom=${comboCardBounds.bottom}, taskTop=${taskCardBounds.top})",
            taskCardBounds.top >= comboCardBounds.bottom + 6.dp
        )
    }

    @Test
    @Config(qualifiers = "w420dp-h800dp")
    fun habits_14_compactVerticalTextPaddingPreservesReadabilityAlignmentAndTouchTargets() {
        val simpleHabit = HabitGridItem.HabitRow(
            id = "h_compact_yesno",
            name = "Hydrate",
            kind = HabitKind.YES_NO,
            scheduleSummary = "Daily",
            progressFraction = 0.75f,
            dayCells = List(4) { HabitDayCellState.CompletedCheck }
        )
        val comboHabit = HabitGridItem.HabitRow(
            id = "h_compact_combo",
            name = "Night Wind Down",
            kind = HabitKind.COMBINATION,
            scheduleSummary = "Daily",
            progressFraction = 0.5f,
            dayCells = List(4) { HabitDayCellState.CombinationPartial(50) },
            subHabits = listOf(
                SubHabitGridRow(
                    id = "s_compact",
                    name = "Journal",
                    dayCells = List(4) { HabitDayCellState.CompletedCheck }
                ),
                SubHabitGridRow(
                    id = "s_compact_meta",
                    name = "Stretch",
                    targetLabel = "10 min",
                    dayCells = List(4) { HabitDayCellState.CompletedCheck }
                )
            )
        )
        val task = HabitGridItem.TaskRow(
            id = "t_compact",
            name = "Ship Release",
            completedUnits = 3,
            totalQuota = 5,
            unitLabel = "steps",
            deadlineLabel = "Due tomorrow",
            status = TaskQuotaStatus.IN_PROGRESS,
            dailyUnits = listOf(1, 1, 1, 0)
        )

        composeTestRule.setContent {
            MyApplicationTheme {
                HabitsTabScreen(
                    items = listOf(simpleHabit, comboHabit, task),
                    dateColumns = testDates,
                    expandedCombinationIds = setOf("h_compact_combo")
                )
            }
        }
        composeTestRule.waitForIdle()

        // Text labels remain visible and unclipped
        composeTestRule.onNodeWithText("Hydrate").assertIsDisplayed()
        composeTestRule.onNodeWithText("Night Wind Down").assertIsDisplayed()
        composeTestRule.onNodeWithText("Journal").assertIsDisplayed()
        composeTestRule.onNodeWithText("Stretch").assertIsDisplayed()
        composeTestRule.onNodeWithText("Ship Release").assertIsDisplayed()

        // Habit row: exact 4dp vertical text-area padding and >= 48dp touch target
        val habitRowBounds = composeTestRule.onNodeWithTag("habit_row_h_compact_yesno").getUnclippedBoundsInRoot()
        val habitTitleBounds = composeTestRule.onNodeWithText("Hydrate").getUnclippedBoundsInRoot()
        val habitRowHeight = habitRowBounds.bottom - habitRowBounds.top
        val habitTopPad = habitTitleBounds.top - habitRowBounds.top
        assertTrue("Expected habit row >= 48dp, was $habitRowHeight", habitRowHeight >= 48.dp)
        assertTrue("Expected compact habit top text padding ~4dp, was $habitTopPad", habitTopPad in 3.5.dp..4.5.dp)

        // Sub-habit rows: single-line keeps >= 48dp min touch target; multi-line shows exact 3dp vertical padding
        val subRowBounds = composeTestRule.onNodeWithTag("subhabit_row_h_compact_combo_s_compact").getUnclippedBoundsInRoot()
        val subRowHeight = subRowBounds.bottom - subRowBounds.top
        assertTrue("Expected sub-habit row >= 48dp, was $subRowHeight", subRowHeight >= 48.dp)

        val subMetaRowBounds = composeTestRule.onNodeWithTag("subhabit_row_h_compact_combo_s_compact_meta").getUnclippedBoundsInRoot()
        val subMetaTitleBounds = composeTestRule.onNodeWithText("Stretch").getUnclippedBoundsInRoot()
        val subMetaSubtitleBounds = composeTestRule.onNodeWithText("10 min").getUnclippedBoundsInRoot()
        val subTopPad = subMetaTitleBounds.top - subMetaRowBounds.top
        val subBottomPad = subMetaRowBounds.bottom - subMetaSubtitleBounds.bottom
        assertTrue("Expected compact sub-habit top text padding ~3dp, was $subTopPad", subTopPad in 2.5.dp..3.5.dp)
        assertTrue("Expected compact sub-habit bottom text padding ~3dp, was $subBottomPad", subBottomPad in 2.5.dp..3.5.dp)

        // Task row: exact 4dp top text-area padding and >= 48dp touch target
        val taskRowBounds = composeTestRule.onNodeWithTag("task_row_t_compact").getUnclippedBoundsInRoot()
        val taskTitleBounds = composeTestRule.onNodeWithText("Ship Release").getUnclippedBoundsInRoot()
        val taskRowHeight = taskRowBounds.bottom - taskRowBounds.top
        val taskTopPad = taskTitleBounds.top - taskRowBounds.top
        assertTrue("Expected task row >= 48dp, was $taskRowHeight", taskRowHeight >= 48.dp)
        assertTrue("Expected compact task top text padding ~4dp, was $taskTopPad", taskTopPad in 3.5.dp..4.5.dp)

        // All interactive cells and toggle targets stay >= 48dp and stay aligned to date headers
        val comboToggleBounds = composeTestRule.onNodeWithTag("habit_combo_toggle_h_compact_combo").getUnclippedBoundsInRoot()
        assertTrue((comboToggleBounds.right - comboToggleBounds.left) >= 48.dp)
        assertTrue((comboToggleBounds.bottom - comboToggleBounds.top) >= 48.dp)

        for (i in 0 until 4) {
            val header = composeTestRule.onNodeWithTag("habits_date_header_$i").getUnclippedBoundsInRoot()
            val habitCell = composeTestRule.onNodeWithTag("habit_cell_h_compact_yesno_$i").getUnclippedBoundsInRoot()
            val subCell = composeTestRule.onNodeWithTag("subhabit_cell_h_compact_combo_s_compact_$i").getUnclippedBoundsInRoot()
            val taskCell = composeTestRule.onNodeWithTag("task_cell_t_compact_$i").getUnclippedBoundsInRoot()

            assertTrue((habitCell.bottom - habitCell.top) >= 48.dp)
            assertTrue((subCell.bottom - subCell.top) >= 48.dp)
            assertTrue((taskCell.bottom - taskCell.top) >= 48.dp)
            assertTrue(abs((header.left - habitCell.left).value) <= 1f)
            assertTrue(abs((header.left - subCell.left).value) <= 1f)
            assertTrue(abs((header.left - taskCell.left).value) <= 1f)
        }
    }
}
