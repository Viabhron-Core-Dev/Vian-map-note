package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.ui.memorypalace.BlueprintEditorTool
import com.example.ui.memorypalace.MemoryPalaceBlueprintPickerHost
import com.example.ui.memorypalace.RoomBlueprintEditorScreen
import com.example.ui.memorypalace.RoomBlueprintViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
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

@RunWith(RobolectricTestRunner::class)
class MemoryPalacePhase2ViewModelAndUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: MemoryPalaceBlueprintRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            clock = { 100_000L }
        )
    }

    @After
    fun tearDown() {
        runCatching { db.close() }
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val mainLooperShadow = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            mainLooperShadow.idle()
            if (condition()) return
            Thread.sleep(15)
        }
        mainLooperShadow.idle()
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    // -------------------------------------------------------------------------
    // VIEWMODEL TESTS
    // -------------------------------------------------------------------------

    @Test
    fun vm_01_initialSuccessAndFailureLoadingStatesAndRetry() = runBlocking {
        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)

        // Loading a non-existent room reports honest loadError
        vm.loadRoom("missing_room_id")
        awaitCondition { !vm.uiState.value.isLoading && vm.uiState.value.loadError != null }
        assertNull(vm.uiState.value.blueprint)
        assertTrue(vm.uiState.value.loadError!!.contains("not found", ignoreCase = true))

        // Loading a valid created room succeeds cleanly
        val created = repository.createRoomWithBlueprint("Observatory", 12, 10).getOrThrow()
        vm.loadRoom(created.roomId)
        awaitCondition { vm.uiState.value.blueprint?.roomId == created.roomId && !vm.uiState.value.isLoading }
        assertNull(vm.uiState.value.loadError)
        assertEquals("Observatory", vm.uiState.value.blueprint?.roomName)
        assertEquals(BlueprintRoomDimensions(12, 10), vm.uiState.value.blueprint?.dimensions)
    }

    @Test
    fun vm_02_validAndInvalidEditsSaveFeedbackAndWallWithOpeningsConfirmationGate() = runBlocking {
        val created = repository.createRoomWithBlueprint("Library", 12, 10).getOrThrow()
        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(created.roomId)
        awaitCondition { vm.uiState.value.blueprint != null }

        // Valid wall creation via tap-start -> tap-end in WALL tool
        vm.selectTool(BlueprintEditorTool.WALL)
        vm.onCanvasTap(0.0, 0.0, BlueprintGridPoint(0, 0))
        assertEquals(BlueprintGridPoint(0, 0), vm.uiState.value.pendingWallStart)
        vm.onCanvasTap(8.0, 0.0, BlueprintGridPoint(8, 0))
        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.walls?.size == 1 }
        val wallId = vm.uiState.value.blueprint!!.walls.single().id
        assertNotNull(vm.uiState.value.statusMessage)
        assertNull(vm.uiState.value.errorMessage)

        // Invalid duplicate wall is rejected cleanly with errorMessage
        vm.createWall(BlueprintGridPoint(8, 0), BlueprintGridPoint(0, 0))
        awaitCondition { vm.uiState.value.errorMessage != null }
        assertEquals(1, vm.uiState.value.blueprint!!.walls.size)
        assertTrue(vm.uiState.value.errorMessage!!.contains("already exists", ignoreCase = true))

        // Place a Door on the wall via DOOR tool tap
        vm.selectTool(BlueprintEditorTool.DOOR)
        vm.onCanvasTap(4.0, 0.0, BlueprintGridPoint(4, 0))
        awaitCondition { vm.uiState.value.blueprint?.openings?.size == 1 }

        // Invalid Door tap in empty space is rejected
        vm.onCanvasTap(4.0, 7.0, BlueprintGridPoint(4, 7))
        assertNotNull(vm.uiState.value.errorMessage)
        assertTrue(vm.uiState.value.errorMessage!!.contains("existing wall", ignoreCase = true))
        assertEquals(1, vm.uiState.value.blueprint!!.openings.size)

        // Requesting deletion of wall with attached door opens confirmation gate without deleting!
        vm.requestDeleteWall(wallId)
        val confirm = vm.uiState.value.pendingWallDeleteConfirmation
        assertNotNull(confirm)
        assertEquals(1, confirm!!.doorCount)
        assertEquals(0, confirm.windowCount)
        assertEquals(1, vm.uiState.value.blueprint!!.walls.size)
        assertEquals(1, vm.uiState.value.blueprint!!.openings.size)

        // Dismissing keeps wall and door intact
        vm.dismissWallDeleteConfirmation()
        assertNull(vm.uiState.value.pendingWallDeleteConfirmation)
        assertEquals(1, vm.uiState.value.blueprint!!.walls.size)

        // Re-request and confirm deletes both wall and door cleanly
        vm.requestDeleteWall(wallId)
        vm.confirmDeleteWallWithOpenings()
        awaitCondition { vm.uiState.value.blueprint?.walls?.isEmpty() == true }
        assertTrue(vm.uiState.value.blueprint!!.openings.isEmpty())
    }

    @Test
    fun vm_03_persistedUndoAndRedoTransitionsRestoreExactGeometry() = runBlocking {
        val created = repository.createRoomWithBlueprint("Atelier", 12, 10).getOrThrow()
        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(created.roomId)
        awaitCondition { vm.uiState.value.blueprint != null }

        assertFalse(vm.uiState.value.canUndo)
        assertFalse(vm.uiState.value.canRedo)

        // Op 1: Create wall
        vm.createWall(BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0))
        awaitCondition { vm.uiState.value.blueprint?.walls?.size == 1 && vm.uiState.value.canUndo }
        val wallId = vm.uiState.value.blueprint!!.walls.single().id

        // Op 2: Add window
        vm.createOpening(wallId, BlueprintOpeningType.WINDOW, offsetInches = 18, widthInches = 36)
        awaitCondition { vm.uiState.value.blueprint?.openings?.size == 1 }

        // Undo removes window while keeping wall (and persisted in Room!)
        vm.undo()
        awaitCondition { vm.uiState.value.blueprint?.openings?.isEmpty() == true && vm.uiState.value.canRedo }
        assertEquals(1, repository.loadBlueprint(created.roomId).getOrThrow().walls.size)
        assertTrue(repository.loadBlueprint(created.roomId).getOrThrow().openings.isEmpty())

        // Second Undo removes wall cleanly
        vm.undo()
        awaitCondition { vm.uiState.value.blueprint?.walls?.isEmpty() == true && !vm.uiState.value.canUndo }
        assertTrue(repository.loadBlueprint(created.roomId).getOrThrow().walls.isEmpty())

        // Redo twice restores wall and window in Room!
        vm.redo()
        awaitCondition { vm.uiState.value.blueprint?.walls?.size == 1 }
        vm.redo()
        awaitCondition { vm.uiState.value.blueprint?.openings?.size == 1 && !vm.uiState.value.canRedo }
        val persisted = repository.loadBlueprint(created.roomId).getOrThrow()
        assertEquals(1, persisted.walls.size)
        assertEquals(1, persisted.openings.size)
        assertEquals(BlueprintOpeningType.WINDOW, persisted.openings.single().type)
    }

    // -------------------------------------------------------------------------
    // COMPOSE UI TESTS
    // -------------------------------------------------------------------------

    @Test
    fun ui_01_pickerCreatesRoomOpensEditorAndDisplaysRoomAndTools() {
        var closed = false
        composeRule.setContent {
            MyApplicationTheme {
                MemoryPalaceBlueprintPickerHost(
                    onClose = { closed = true },
                    repositoryOverride = repository
                )
            }
        }

        // Empty picker shown initially
        composeRule.onNodeWithTag("blueprint_picker_empty").assertIsDisplayed()
        composeRule.onNodeWithTag("blueprint_picker_create_button").performClick()

        // Create Room Blueprint dialog
        composeRule.onNodeWithTag("blueprint_create_room_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("blueprint_create_room_name_input").performTextInput("Reading Room")
        composeRule.onNodeWithTag("blueprint_create_room_width_input").performTextClearance()
        composeRule.onNodeWithTag("blueprint_create_room_width_input").performTextInput("14")
        composeRule.onNodeWithTag("blueprint_create_room_height_input").performTextClearance()
        composeRule.onNodeWithTag("blueprint_create_room_height_input").performTextInput("10")
        composeRule.onNodeWithTag("blueprint_create_room_confirm").performClick()

        // Full-screen 2D blueprint editor opens with room name, dimensions, tools, and canvas
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("blueprint_editor_root").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("blueprint_editor_room_title").assertTextContains("Reading Room", substring = true)
        composeRule.onNodeWithTag("blueprint_editor_dimensions_subtitle").assertTextContains("14 × 10 ft", substring = true)
        composeRule.onNodeWithTag("blueprint_tool_select").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("blueprint_tool_wall").assertIsDisplayed()
        composeRule.onNodeWithTag("blueprint_tool_door").assertIsDisplayed()
        composeRule.onNodeWithTag("blueprint_tool_window").assertIsDisplayed()
        composeRule.onNodeWithTag("blueprint_canvas").assertIsDisplayed()
        composeRule.onNodeWithTag("blueprint_action_undo").assertIsNotEnabled()
        assertFalse(closed)
    }

    @Test
    fun ui_02_toolSelectionWallCreationWallSelectionAndDoorWindowPlacement(): Unit = runBlocking {
        val room = repository.createRoomWithBlueprint("Studio", 12, 10).getOrThrow()
        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition { vm.uiState.value.blueprint != null }

        composeRule.setContent {
            MyApplicationTheme {
                RoomBlueprintEditorScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }

        // Switch tool to Wall
        composeRule.onNodeWithTag("blueprint_tool_wall").performClick()
        composeRule.onNodeWithTag("blueprint_tool_wall").assertIsSelected()

        // Draw a wall via ViewModel snapped grid taps (deterministic across Robolectric viewport sizes)
        composeRule.runOnIdle {
            vm.onCanvasTap(0.0, 0.0, BlueprintGridPoint(0, 0))
            vm.onCanvasTap(10.0, 0.0, BlueprintGridPoint(10, 0))
        }
        awaitCondition { vm.uiState.value.blueprint?.walls?.size == 1 }
        composeRule.waitForIdle()

        // Newly created wall is selected and displays summary & actions in bottom bar
        composeRule.onNodeWithTag("blueprint_selected_wall_summary").assertTextContains("10 ft", substring = true)
        composeRule.onNodeWithTag("blueprint_action_undo").assertIsEnabled()

        // Place a Door via "+ Door" dialog action on the selected wall
        composeRule.onNodeWithTag("blueprint_selected_wall_add_door").performClick()
        composeRule.onNodeWithTag("blueprint_opening_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("blueprint_opening_dialog_save").performClick()

        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.openings?.size == 1 }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_selected_opening_summary").assertTextContains("Door", substring = true)

        // Switch to Window tool and verify selection state
        composeRule.onNodeWithTag("blueprint_tool_window").performClick()
        composeRule.onNodeWithTag("blueprint_tool_window").assertIsSelected()
    }

    @Test
    fun ui_03_invalidOpeningPlacementPreventedAndWallWithOpeningsConfirmationDialog() = runBlocking {
        val room = repository.createRoomWithBlueprint("Foyer", 10, 8).getOrThrow()
        val wall = repository.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(8, 0)).getOrThrow()
        repository.addOpening(wall.id, BlueprintOpeningType.DOOR, offsetInches = 24, widthInches = 36).getOrThrow()

        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition { vm.uiState.value.blueprint?.openings?.size == 1 }

        composeRule.setContent {
            MyApplicationTheme {
                RoomBlueprintEditorScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }

        // Invalid Door placement outside walls triggers error banner without adding opening
        composeRule.onNodeWithTag("blueprint_tool_door").performClick()
        composeRule.runOnIdle {
            vm.onCanvasTap(5.0, 6.0, BlueprintGridPoint(5, 6))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_error_banner").assertIsDisplayed()
        assertEquals(1, vm.uiState.value.blueprint!!.openings.size)

        // Select wall and attempt Delete -> confirmation dialog appears explaining opening consequences
        composeRule.runOnIdle { vm.selectWall(wall.id) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_selected_wall_delete").performClick()
        composeRule.onNodeWithTag("blueprint_wall_delete_confirm_dialog").assertIsDisplayed()
        composeRule.onNodeWithText("1 door(s)", substring = true).assertIsDisplayed()

        // Confirm deletion removes wall and opening cleanly
        composeRule.onNodeWithTag("blueprint_wall_delete_confirm_action").performClick()
        awaitCondition { vm.uiState.value.blueprint?.walls?.isEmpty() == true }
        assertTrue(vm.uiState.value.blueprint!!.openings.isEmpty())
    }

    @Test
    fun ui_04_backNavigationAndPersistenceAfterReopeningRoomBlueprint(): Unit = runBlocking {
        val room = repository.createRoomWithBlueprint("Vault", 12, 10).getOrThrow()
        val wall = repository.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0)).getOrThrow()
        repository.addOpening(wall.id, BlueprintOpeningType.WINDOW, offsetInches = 18, widthInches = 36).getOrThrow()

        composeRule.setContent {
            MyApplicationTheme {
                MemoryPalaceBlueprintPickerHost(
                    onClose = {},
                    repositoryOverride = repository
                )
            }
        }

        // Picker displays saved room summary with 1 wall and 1 opening
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("blueprint_picker_item_${room.roomId}").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithText("1 wall(s) · 1 opening(s)", substring = true).assertIsDisplayed()

        // Open editor
        composeRule.onNodeWithTag("blueprint_picker_item_${room.roomId}").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("blueprint_editor_root").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeRule.onNodeWithTag("blueprint_summary_footer").assertTextContains("Walls: 1 · Doors: 0 · Windows: 1", substring = true)

        // Navigate back to picker
        composeRule.onNodeWithTag("blueprint_editor_back_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("blueprint_picker_root").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // Reopen the same room and verify persisted wall & window remain intact
        composeRule.onNodeWithTag("blueprint_picker_item_${room.roomId}").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            runCatching {
                composeRule.onNodeWithTag("blueprint_summary_footer").assertTextContains("Walls: 1 · Doors: 0 · Windows: 1", substring = true)
                true
            }.getOrDefault(false)
        }
    }

    @Test
    fun ui_05_wallEditDialogPersistsEndpointsAndThicknessAndRejectsInvalidEdit(): Unit = runBlocking {
        val room = repository.createRoomWithBlueprint("Workshop", 12, 10).getOrThrow()
        val wall = repository.addWall(room.roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(8, 0), thicknessInches = 6.0).getOrThrow()

        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition { vm.uiState.value.blueprint?.walls?.size == 1 }

        composeRule.setContent {
            MyApplicationTheme {
                RoomBlueprintEditorScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }

        // Select wall and verify default thickness is displayed in summary
        composeRule.runOnIdle { vm.selectWall(wall.id) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_selected_wall_summary").assertTextContains("6 in thick", substring = true)

        // Open Edit Wall dialog and submit invalid thickness (0) -> rejected without changing geometry
        composeRule.onNodeWithTag("blueprint_selected_wall_edit").performClick()
        composeRule.onNodeWithTag("blueprint_wall_edit_dialog").assertIsDisplayed()
        composeRule.onNodeWithTag("blueprint_wall_thickness_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("blueprint_wall_thickness_input").performTextInput("0")
        composeRule.onNodeWithTag("blueprint_wall_edit_save").performClick()
        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.wallEditDialog?.errorMessage != null }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_wall_edit_error").performScrollTo().assertIsDisplayed()
        assertEquals(6.0, repository.loadBlueprint(room.roomId).getOrThrow().walls.single().thicknessInches, 1e-6)

        // Enter valid updated endpoint (10, 0) and thickness (8.5) -> saved and reflected in UI & DB
        composeRule.onNodeWithTag("blueprint_wall_end_x").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("blueprint_wall_end_x").performTextInput("10")
        composeRule.onNodeWithTag("blueprint_wall_thickness_input").performScrollTo().performTextClearance()
        composeRule.onNodeWithTag("blueprint_wall_thickness_input").performTextInput("8.5")
        composeRule.onNodeWithTag("blueprint_wall_edit_save").performClick()

        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.wallEditDialog == null }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_selected_wall_summary").assertTextContains("10 ft", substring = true)
        composeRule.onNodeWithTag("blueprint_selected_wall_summary").assertTextContains("8.5 in thick", substring = true)

        val persisted = repository.loadBlueprint(room.roomId).getOrThrow().walls.single()
        assertEquals(BlueprintGridPoint(10, 0), persisted.end)
        assertEquals(8.5, persisted.thicknessInches, 1e-6)
    }
}
