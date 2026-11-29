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
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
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
                status = TaskQuotaStatus.IN_PROGRESS
            ),
            HabitGridItem.TaskRow(
                id = "t_lessons",
                name = "Complete 5 Lessons",
                completedUnits = 0,
                totalQuota = 5,
                unitLabel = "lessons",
                deadlineLabel = "Due Dec 15",
                status = TaskQuotaStatus.NOT_STARTED
            ),
            HabitGridItem.TaskRow(
                id = "t_exercises",
                name = "Finish 20 Exercises",
                completedUnits = 20,
                totalQuota = 20,
                unitLabel = "exercises",
                deadlineLabel = "Quota reached",
                status = TaskQuotaStatus.COMPLETED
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

        composeTestRule.onNodeWithText("20 / 20 exercises · Quota reached").assertIsDisplayed()
        composeTestRule.onNodeWithText("Completed").assertIsDisplayed()

        // Task right quota zone aligns with the 4 date columns' outer boundaries
        val firstHeader = composeTestRule.onNodeWithTag("habits_date_header_0").getUnclippedBoundsInRoot()
        val lastHeader = composeTestRule.onNodeWithTag("habits_date_header_3").getUnclippedBoundsInRoot()
        val taskQuotaZone = composeTestRule.onNodeWithTag("task_quota_zone_t_chapters").getUnclippedBoundsInRoot()
        assertTrue(abs((firstHeader.left - taskQuotaZone.left).value) <= 1f)
        assertTrue(abs((lastHeader.right - taskQuotaZone.right).value) <= 1f)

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
        composeTestRule.onNodeWithTag("notes_stage2_placeholder_expense").assertIsDisplayed()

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

        // 2. Tap Measurable cell -> opens MeasurableInputDialog -> save 1 cup -> target met (At most)
        composeTestRule.onNodeWithTag("habit_cell_${measurableId}_0").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("measurable_input_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("measurable_value_input").performTextInput("1")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("measurable_save_button").performClick()
        awaitCondition {
            habitsVm.uiState.value.measurablePrompt == null &&
                habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.HabitRow>()
                    .firstOrNull { it.id == measurableId }
                    ?.dayCells?.firstOrNull() is HabitDayCellState.MeasurableValue
        }
        composeTestRule.onNodeWithTag("habit_cell_${measurableId}_0")
            .assertContentDescriptionContains("target met (At most)", substring = true)

        // 3. Tap Task quota zone -> opens TaskProgressDialog -> tap +2 -> save -> updates to 2/10
        composeTestRule.onNodeWithTag("task_quota_zone_$taskId").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_progress_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("task_progress_quick_2").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("task_progress_save_button").performClick()
        awaitCondition {
            habitsVm.uiState.value.taskProgressPrompt == null &&
                habitsVm.uiState.value.gridItems.filterIsInstance<HabitGridItem.TaskRow>()
                    .firstOrNull { it.id == taskId }?.completedUnits == 2
        }

        // 4. Open Habit Detail -> verifies stats KPIs & native charts, then Back to grid
        composeTestRule.onNodeWithText("Meditate").performClick()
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
        composeTestRule.onNodeWithText("Finish Exercises").performClick()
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
}
