package com.example

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.notes.NotesRepository
import com.example.ui.habits.HabitPreviewStatus
import com.example.ui.habits.HabitsDesignPreviewFixtures
import com.example.ui.habits.HabitsPlannedAddTarget
import com.example.ui.habits.HabitsSection
import com.example.ui.habits.HabitsTabScreen
import com.example.ui.habits.TaskPreviewStatus
import com.example.ui.notes.NotesBottomTab
import com.example.ui.notes.NotesHostScreen
import com.example.ui.notes.NotesViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Focused unit and Compose UI tests for the Habits Tab UI Foundation.
 * Verifies Habits/Tasks switching, distinct visual/state semantics, empty states,
 * isolated design-only preview toggling, honest planned Add dialogs, navigation preservation
 * (Notes / Expense / Calendar / Bottom Bar), and small-screen scroll/touch-target safety.
 */
@RunWith(RobolectricTestRunner::class)
class HabitsTabFoundationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: NotesRepository
    private val trackedViewModels = mutableListOf<NotesViewModel>()

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        context = app
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = NotesRepository(db.notesDao())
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

    @Test
    fun habits_01_switchingBetweenHabitsAndTasksUpdatesHeadingOverviewAndEmptyStates() {
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Navigate to Habits tab via unchanged 5-slot bottom bar
        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("habits_tab_root").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_switch_tab_habits").assertIsSelected()
        composeTestRule.onNodeWithTag("habits_switch_tab_tasks").assertIsNotSelected()
        composeTestRule.onNodeWithText("Recurring Habits").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_daily_overview_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habits_empty_state"))
        composeTestRule.onNodeWithTag("habits_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habits_add_habit_button"))
        composeTestRule.onNodeWithTag("habits_add_habit_button").assertIsDisplayed()

        // Switch to Tasks section
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habits_switch_tab_tasks"))
        composeTestRule.onNodeWithTag("habits_switch_tab_tasks").performClick()
        composeTestRule.waitForIdle()

        assertEquals(HabitsSection.TASKS, vm.uiState.value.habitsSection)
        composeTestRule.onNodeWithTag("habits_switch_tab_tasks").assertIsSelected()
        composeTestRule.onNodeWithTag("habits_switch_tab_habits").assertIsNotSelected()
        composeTestRule.onNodeWithText("Finite Tasks").assertIsDisplayed()
        composeTestRule.onNodeWithTag("tasks_quota_overview_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("tasks_empty_state"))
        composeTestRule.onNodeWithTag("tasks_empty_state").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("tasks_add_task_button"))
        composeTestRule.onNodeWithTag("tasks_add_task_button").assertIsDisplayed()

        // Switch back to Habits section
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habits_switch_tab_habits"))
        composeTestRule.onNodeWithTag("habits_switch_tab_habits").performClick()
        composeTestRule.waitForIdle()
        assertEquals(HabitsSection.HABITS, vm.uiState.value.habitsSection)
        composeTestRule.onNodeWithTag("habits_daily_overview_card").assertIsDisplayed()
    }

    @Test
    fun habits_02_designPreviewShowsDistinctHabitStatesAndTogglesCleanlyWithoutSavingUserData() {
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        composeTestRule.waitForIdle()

        // Fixtures cover Completed, Incomplete, and Paused states distinctly
        val statuses = HabitsDesignPreviewFixtures.sampleHabits.map { it.status }.toSet()
        assertTrue(statuses.contains(HabitPreviewStatus.COMPLETED))
        assertTrue(statuses.contains(HabitPreviewStatus.INCOMPLETE))
        assertTrue(statuses.contains(HabitPreviewStatus.PAUSED))

        // Scroll through isolated preview cards inside the Habits LazyColumn
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habit_preview_card_preview_habit_completed"))
        composeTestRule.onNodeWithTag("habit_preview_status_preview_habit_completed").assertIsDisplayed()

        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habit_preview_card_preview_habit_paused"))
        composeTestRule.onNodeWithTag("habit_preview_status_preview_habit_paused").assertIsDisplayed()

        // Toggle Layout Preview OFF -> representative preview cards disappear while real empty state stays
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habits_toggle_preview_button"))
        composeTestRule.onNodeWithTag("habits_toggle_preview_button").performClick()
        composeTestRule.waitForIdle()

        assertEquals(false, vm.uiState.value.showHabitsLayoutPreview)
        assertEquals(
            0,
            composeTestRule.onAllNodesWithTag("habit_preview_card_preview_habit_completed")
                .fetchSemanticsNodes().size
        )
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habits_empty_state"))
        composeTestRule.onNodeWithTag("habits_empty_state").assertIsDisplayed()

        // Real Notes database was never polluted by preview fixtures
        assertTrue(vm.uiState.value.allActiveNotes.isEmpty())
    }

    @Test
    fun habits_03_tasksPreviewDisplaysTotalQuotaAndDeadlineDistinctFromHabits() {
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        composeTestRule.onNodeWithTag("habits_switch_tab_tasks").performClick()
        composeTestRule.waitForIdle()

        // Verify fixture quota math and completion states
        val taskFixtures = HabitsDesignPreviewFixtures.sampleTasks
        assertTrue(taskFixtures.any { it.status == TaskPreviewStatus.IN_PROGRESS && it.progressPercent in 1..99 })
        assertTrue(taskFixtures.any { it.status == TaskPreviewStatus.COMPLETED && it.progressPercent == 100 })

        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("task_preview_card_preview_task_reading"))
        composeTestRule.onNodeWithText("Read 12 Chapters").assertIsDisplayed()
        composeTestRule.onNodeWithText("7 / 12 chapters").assertIsDisplayed()
        composeTestRule.onNodeWithText("Due in 9 days").assertIsDisplayed()

        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("task_preview_card_preview_task_exercises"))
        composeTestRule.onNodeWithTag("task_preview_percent_preview_task_exercises").assertIsDisplayed()
    }

    @Test
    fun habits_04_addEntryPointsAndCenterFabShowHonestPlannedDialogWithoutPretendingToSave() {
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        composeTestRule.waitForIdle()

        // 1. In-screen Add Habit button opens honest planned notice
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habits_add_habit_button"))
        composeTestRule.onNodeWithTag("habits_add_habit_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(HabitsPlannedAddTarget.HABIT, vm.uiState.value.habitsPlannedAddDialogTarget)
        composeTestRule.onNodeWithTag("habits_planned_add_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Add Habit — Next Stage").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_planned_add_dismiss").performClick()
        composeTestRule.waitForIdle()
        assertNull(vm.uiState.value.habitsPlannedAddDialogTarget)

        // 2. Switch to Tasks -> Add Task button opens honest planned notice
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habits_switch_tab_tasks"))
        composeTestRule.onNodeWithTag("habits_switch_tab_tasks").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("tasks_add_task_button"))
        composeTestRule.onNodeWithTag("tasks_add_task_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(HabitsPlannedAddTarget.TASK, vm.uiState.value.habitsPlannedAddDialogTarget)
        composeTestRule.onNodeWithText("Add Task — Next Stage").assertIsDisplayed()
        composeTestRule.onNodeWithTag("habits_planned_add_dismiss").performClick()
        composeTestRule.waitForIdle()

        // 3. Central + button while on Habits tab opens honest Habits & Tasks chooser notice (not New Note)
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        assertEquals(HabitsPlannedAddTarget.CHOOSE_MODE, vm.uiState.value.habitsPlannedAddDialogTarget)
        composeTestRule.onNodeWithTag("habits_planned_add_dialog").assertIsDisplayed()
        assertEquals(0, composeTestRule.onAllNodesWithTag("notes_add_chooser_dialog").fetchSemanticsNodes().size)
        composeTestRule.onNodeWithTag("habits_planned_add_dismiss").performClick()
        composeTestRule.waitForIdle()

        // 4. Returning to Notes restores standard NoteAddChooserDialog on central +
        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").performClick()
        composeTestRule.onNodeWithTag("notes_bottom_nav_add").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("notes_add_chooser_dialog").assertIsDisplayed()
    }

    @Test
    fun habits_05_navigationToExpenseCalendarAndNotesRemainsIntact() {
        val vm = createViewModel()
        composeTestRule.setContent {
            MyApplicationTheme {
                NotesHostScreen(onReturnToMap = {}, notesViewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        composeTestRule.onNodeWithTag("habits_switch_tab_tasks").performClick()
        assertEquals(NotesBottomTab.HABITS, vm.uiState.value.activeTab)
        assertEquals(HabitsSection.TASKS, vm.uiState.value.habitsSection)

        // Expense & Calendar placeholders remain completely unchanged
        composeTestRule.onNodeWithTag("notes_bottom_nav_expense").performClick()
        composeTestRule.onNodeWithTag("notes_stage2_placeholder_expense").assertIsDisplayed()

        composeTestRule.onNodeWithTag("notes_bottom_nav_calendar").performClick()
        composeTestRule.onNodeWithTag("notes_stage2_placeholder_calendar").assertIsDisplayed()

        // Return to Notes displays Notes empty state (not Habits)
        composeTestRule.onNodeWithTag("notes_bottom_nav_notes").performClick()
        composeTestRule.onNodeWithTag("notes_empty_state").assertIsDisplayed()

        // Returning to Habits preserves last chosen sub-section (Tasks)
        composeTestRule.onNodeWithTag("notes_bottom_nav_habits").performClick()
        composeTestRule.onNodeWithTag("habits_switch_tab_tasks").assertIsSelected()
    }

    @Test
    fun habits_06_smallScreenLargeFontLayoutHasAccessibleTouchTargetsAndNoHorizontalOverlap() {
        composeTestRule.setContent {
            MyApplicationTheme {
                val baseDensity = LocalDensity.current
                CompositionLocalProvider(
                    LocalDensity provides Density(density = baseDensity.density, fontScale = 1.3f)
                ) {
                    Box(
                        modifier = Modifier
                            .width(320.dp)
                            .height(580.dp)
                    ) {
                        HabitsTabScreen(
                            selectedSection = HabitsSection.HABITS,
                            showLayoutPreview = true,
                            onSelectSection = {},
                            onToggleLayoutPreview = {},
                            onRequestAddHabit = {},
                            onRequestAddTask = {}
                        )
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        val habitsTabBounds = composeTestRule.onNodeWithTag("habits_switch_tab_habits").getUnclippedBoundsInRoot()
        val tasksTabBounds = composeTestRule.onNodeWithTag("habits_switch_tab_tasks").getUnclippedBoundsInRoot()

        assertTrue("Habits and Tasks switcher pills must not overlap", habitsTabBounds.right <= tasksTabBounds.left)
        assertTrue("Habits pill height must be >= 48dp", (habitsTabBounds.bottom - habitsTabBounds.top) >= 48.dp)
        assertTrue("Tasks pill height must be >= 48dp", (tasksTabBounds.bottom - tasksTabBounds.top) >= 48.dp)

        // Scroll to bottom planned roadmap card to ensure vertical scrolling works cleanly on 320x580
        composeTestRule.onNodeWithTag("habits_tab_root")
            .performScrollToNode(hasTestTag("habits_planned_capabilities_card"))
        composeTestRule.onNodeWithTag("habits_planned_capabilities_card").assertIsDisplayed()
    }
}
