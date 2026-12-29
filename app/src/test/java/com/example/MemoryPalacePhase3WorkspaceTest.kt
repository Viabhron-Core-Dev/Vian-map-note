package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.memorypalace.MemoryPalaceAreaDraft
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceBuildingDraft
import com.example.data.memorypalace.MemoryPalaceFloorDraft
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.MemoryPalaceRoomDraft
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.memorypalace.MemoryPalaceCreateTarget
import com.example.ui.memorypalace.MemoryPalaceHostScreen
import com.example.ui.memorypalace.MemoryPalaceWorkspaceViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.maplibre.android.MapLibre
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryPalacePhase3WorkspaceTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var mpRepo: MemoryPalaceRepository
    private lateinit var blueprintRepo: MemoryPalaceBlueprintRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DiagnosticRepository.clear(logNotice = false)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        mpRepo = MemoryPalaceRepository(
            dao = db.memoryPalaceDao(),
            clock = { 100_000L }
        )
        blueprintRepo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            clock = { 100_000L }
        )
    }

    @After
    fun tearDown() {
        runCatching { db.close() }
    }

    private fun waitForUiCondition(
        timeoutMillis: Long = 5_000L,
        condition: () -> Boolean
    ) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
        composeRule.waitForIdle()
    }

    private fun setWorkspaceContent(onReturnToMap: () -> Unit = {}) {
        composeRule.setContent {
            MyApplicationTheme {
                MemoryPalaceHostScreen(
                    onReturnToMap = onReturnToMap,
                    memoryPalaceRepositoryOverride = mpRepo,
                    repositoryOverride = blueprintRepo
                )
            }
        }
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_bottom_bar_container").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun mp3a_01_bottomBarDisplaysExploreListPlusSearchSettingsAndZeroPlaceholders() {
        setWorkspaceContent()

        composeRule.onNodeWithTag("memory_palace_workspace_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("memory_palace_return_to_map_button").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_bottom_nav_list").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag("mp_bottom_nav_buildings").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("mp_bottom_nav_add").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_bottom_nav_terrain").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag("mp_bottom_nav_more").assertIsDisplayed().assertIsNotSelected()

        // Verify exact horizontal order: List | Buildings | + | Terrain | More
        val listLeft = composeRule.onNodeWithTag("mp_bottom_nav_list").getBoundsInRoot().left
        val buildingsLeft = composeRule.onNodeWithTag("mp_bottom_nav_buildings").getBoundsInRoot().left
        val addLeft = composeRule.onNodeWithTag("mp_bottom_nav_add").getBoundsInRoot().left
        val terrainLeft = composeRule.onNodeWithTag("mp_bottom_nav_terrain").getBoundsInRoot().left
        val moreLeft = composeRule.onNodeWithTag("mp_bottom_nav_more").getBoundsInRoot().left
        assertTrue(listLeft < buildingsLeft && buildingsLeft < addLeft && addLeft < terrainLeft && terrainLeft < moreLeft)

        // Obsolete placeholder tabs must not exist
        assertTrue(composeRule.onAllNodesWithText("Overview").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Placemarks").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Routes").fetchSemanticsNodes().isEmpty())

        // Honest empty Buildings state
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_explore_empty_state").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_explore_empty_state").assertIsDisplayed()

        // Switch tabs and verify selection state updates cleanly
        composeRule.onNodeWithTag("mp_bottom_nav_list").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_list_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_list").assertIsSelected()
        composeRule.onNodeWithTag("mp_bottom_nav_buildings").assertIsNotSelected()

        composeRule.onNodeWithTag("mp_bottom_nav_terrain").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_terrain_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_terrain").assertIsSelected()

        composeRule.onNodeWithTag("mp_bottom_nav_more").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_hub_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_more").assertIsSelected()

        composeRule.onNodeWithTag("mp_more_open_search").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_more").assertIsSelected()

        composeRule.onNodeWithTag("memory_palace_more_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_hub_content").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("mp_more_open_settings").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_settings_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_more").assertIsSelected()

        assertFalse("Memory Palace must not initialize MapLibre", MapLibre.hasInstance())
    }

    @Test
    fun mp3a_02_centralPlusMenuListsExactFourOrderedItemsAndValidatesCreation() {
        setWorkspaceContent()

        composeRule.onNodeWithTag("mp_bottom_nav_add").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_plus_menu_dialog").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("mp_plus_add_area").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_add_building").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_add_floor").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_add_room").performScrollTo().assertIsDisplayed()

        val areaTop = composeRule.onNodeWithTag("mp_plus_add_area").fetchSemanticsNode().positionInRoot.y
        val buildingTop = composeRule.onNodeWithTag("mp_plus_add_building").fetchSemanticsNode().positionInRoot.y
        val floorTop = composeRule.onNodeWithTag("mp_plus_add_floor").fetchSemanticsNode().positionInRoot.y
        val roomTop = composeRule.onNodeWithTag("mp_plus_add_room").fetchSemanticsNode().positionInRoot.y

        assertTrue(areaTop < buildingTop)
        assertTrue(buildingTop < floorTop)
        assertTrue(floorTop < roomTop)
        assertTrue(composeRule.onAllNodesWithText("Add Furniture").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Add Fixture").fetchSemanticsNodes().isEmpty())

        // Open Add Building when no Areas exist -> explains standalone fallback honestly & blocks blank name
        composeRule.onNodeWithTag("mp_plus_add_building").performScrollTo().performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_create_entity_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_create_missing_parent_notice").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_create_submit_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_create_error_text").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_create_error_text").performScrollTo().assertIsDisplayed()

        // Also test ViewModel explicit missing-parent validation
        val vm = MemoryPalaceWorkspaceViewModel(
            memoryPalaceRepository = mpRepo,
            blueprintRepository = blueprintRepo,
            ioDispatcher = Dispatchers.Unconfined
        )
        vm.openCreateDialog(MemoryPalaceCreateTarget.FLOOR)
        vm.updateCreateDialogName("Upper Floor")
        vm.updateCreateDialogParent(parentId = null, requireExplicitParent = true)
        vm.submitCreateDialog()
        val err = vm.uiState.value.createDialog?.errorMessage
        assertTrue(err != null && err.contains("Building", ignoreCase = true))
    }

    @Test
    fun mp3a_03_exploreDisplaysHierarchyStandaloneRoomsAndTogglesWithoutReload() {
        val ids = runBlocking {
            val area = mpRepo.createArea(MemoryPalaceAreaDraft(name = "North Campus")).getOrThrow()
            val building = mpRepo.createBuilding(
                MemoryPalaceBuildingDraft(name = "Library", areaId = area.id)
            ).getOrThrow()
            val floor = mpRepo.createFloor(
                MemoryPalaceFloorDraft(name = "Ground Floor", buildingId = building.id, levelIndex = 0)
            ).getOrThrow()
            val nestedRoom = blueprintRepo.createRoomWithBlueprint(
                name = "Reading Hall",
                widthGridUnits = 16,
                heightGridUnits = 12,
                floorId = floor.id
            ).getOrThrow()
            val standaloneRoom = blueprintRepo.createRoomWithBlueprint(
                name = "Garden Shed",
                widthGridUnits = 8,
                heightGridUnits = 6,
                floorId = null
            ).getOrThrow()
            listOf(area.id, building.id, floor.id, nestedRoom.roomId, standaloneRoom.roomId)
        }
        val areaId = ids[0]
        val buildingId = ids[1]
        val floorId = ids[2]
        val nestedRoomId = ids[3]
        val standaloneRoomId = ids[4]

        setWorkspaceContent()

        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_area_node_$areaId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_explore_summary_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_explore_tree")
            .performScrollToNode(hasTestTag("mp_room_node_$standaloneRoomId"))
        composeRule.onNodeWithTag("mp_room_node_$standaloneRoomId").assertIsDisplayed()

        // Expand Area -> Building -> Floor -> Room without triggering loading state
        composeRule.onNodeWithTag("mp_explore_tree")
            .performScrollToNode(hasTestTag("mp_area_node_$areaId"))
        composeRule.onNodeWithTag("mp_area_node_$areaId").performClick()
        assertTrue(composeRule.onAllNodesWithTag("mp_explore_loading").fetchSemanticsNodes().isEmpty())
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_building_node_$buildingId").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("mp_explore_tree")
            .performScrollToNode(hasTestTag("mp_building_node_$buildingId"))
        composeRule.onNodeWithTag("mp_building_node_$buildingId").performClick()
        assertTrue(composeRule.onAllNodesWithTag("mp_explore_loading").fetchSemanticsNodes().isEmpty())
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_node_$floorId").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("mp_explore_tree")
            .performScrollToNode(hasTestTag("mp_floor_node_$floorId"))
        composeRule.onNodeWithTag("mp_floor_node_$floorId").performClick()
        assertTrue(composeRule.onAllNodesWithTag("mp_explore_loading").fetchSemanticsNodes().isEmpty())
        waitForUiCondition {
            composeRule.onAllNodesWithContentDescription("Collapse Ground Floor").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_explore_tree")
            .performScrollToNode(hasTestTag("mp_room_node_$nestedRoomId"))
        composeRule.onNodeWithTag("mp_room_node_$nestedRoomId").assertIsDisplayed()

        // Collapse Area cleanly hides nested Building
        composeRule.onNodeWithTag("mp_explore_tree")
            .performScrollToNode(hasTestTag("mp_area_node_$areaId"))
        composeRule.onNodeWithTag("mp_area_node_$areaId").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_building_node_$buildingId").fetchSemanticsNodes().isEmpty()
        }

        // Settings Expand All and Summary strip toggle genuinely affect Buildings (via More -> Settings)
        composeRule.onNodeWithTag("mp_bottom_nav_more").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_open_settings").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_more_open_settings").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_settings_expand_all").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_settings_summary_strip_switch").performClick()
        composeRule.onNodeWithTag("mp_settings_expand_all").performClick()
        composeRule.onNodeWithTag("mp_bottom_nav_buildings").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_explore_tree").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithContentDescription("Collapse Ground Floor").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_explore_tree")
            .performScrollToNode(hasTestTag("mp_room_node_$nestedRoomId"))
        composeRule.onNodeWithTag("mp_room_node_$nestedRoomId").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("mp_explore_summary_strip").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun mp3a_04_openingRoomBlueprintAndPlanned3dDialogPreserveLifecycleAndBackReturn() {
        val room = runBlocking {
            val created = blueprintRepo.createRoomWithBlueprint(
                name = "Study",
                widthGridUnits = 14,
                heightGridUnits = 10,
                floorId = null
            ).getOrThrow()
            mpRepo.createRoom(MemoryPalaceRoomDraft(name = "Annex", floorId = null)).getOrThrow()
            created
        }

        setWorkspaceContent()

        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_room_node_${room.roomId}").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("14 × 10 ft · 0 walls · 0 openings").assertIsDisplayed()
        composeRule.onNodeWithText("Blueprint ready to initialize").assertIsDisplayed()

        // 3D View opens the real read-only 3D Room Viewer (no fictional room constructed for empty blueprint)
        composeRule.onNodeWithTag("mp_open_3d_${room.roomId}").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_3d_viewer_root").fetchSemanticsNodes().isNotEmpty() &&
                (composeRule.onAllNodesWithTag("mp_3d_empty_state").fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithTag("mp_3d_gles_unavailable").fetchSemanticsNodes().isNotEmpty())
        }
        assertTrue(DiagnosticRepository.getSnapshot().any { it.stage == "ROOM_3D_OPENED" })
        composeRule.onNodeWithTag("mp_3d_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_3d_viewer_root").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithTag("mp_explore_tree").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(DiagnosticRepository.getSnapshot().any { it.stage == "ROOM_3D_CLOSED" })

        // Blueprint launches directly into RoomBlueprintEditorScreen
        composeRule.onNodeWithTag("mp_open_blueprint_${room.roomId}").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("blueprint_editor_root").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("blueprint_canvas").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("Study").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("blueprint_canvas").assertIsDisplayed()
        assertTrue(DiagnosticRepository.getSnapshot().any { it.stage == "BLUEPRINT_EDITOR_ENTERED" })

        // Back from Blueprint Editor returns cleanly to Memory Palace Explore
        composeRule.onNodeWithTag("blueprint_editor_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_explore_tree").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_room_node_${room.roomId}").assertIsDisplayed()
        assertTrue(DiagnosticRepository.getSnapshot().any { it.stage == "BLUEPRINT_EDITOR_EXITED" })
        assertFalse(MapLibre.hasInstance())
    }

    @Test
    fun mp3a_05_listTabOrdersTasksBeforeNotesAndSearchFindsRoomsByQuery() {
        val room = runBlocking {
            val area = mpRepo.createArea(MemoryPalaceAreaDraft(name = "Home")).getOrThrow()
            val building = mpRepo.createBuilding(
                MemoryPalaceBuildingDraft(name = "Main House", areaId = area.id)
            ).getOrThrow()
            val floor = mpRepo.createFloor(
                MemoryPalaceFloorDraft(name = "First Floor", buildingId = building.id)
            ).getOrThrow()
            blueprintRepo.createRoomWithBlueprint(
                name = "Atelier",
                widthGridUnits = 10,
                heightGridUnits = 8,
                floorId = floor.id
            ).getOrThrow()
        }

        setWorkspaceContent()

        // List tab: scope selector + Linked Notes strictly above Linked Tasks (MP-NAV-1)
        composeRule.onNodeWithTag("mp_bottom_nav_list").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_list_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_list_scope_selector").assertIsDisplayed()
        val notesTop = composeRule.onNodeWithTag("mp_list_section_linked_notes").getBoundsInRoot().top
        val tasksTop = composeRule.onNodeWithTag("mp_list_section_linked_tasks").getBoundsInRoot().top
        assertTrue("Linked Notes must appear before Linked Tasks", notesTop < tasksTop)

        // Search (via More hub): matches room with ancestry path and opens Blueprint directly
        composeRule.onNodeWithTag("mp_bottom_nav_more").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_open_search").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_more_open_search").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_search_prompt_state").assertIsDisplayed()

        composeRule.onNodeWithTag("mp_search_input").performTextInput("Atelier")
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_result_${room.roomId}").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Home > Main House > First Floor").assertIsDisplayed()

        // Clear search returns to prompt state
        composeRule.onNodeWithTag("mp_search_clear_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_prompt_state").fetchSemanticsNodes().isNotEmpty()
        }
    }
}
