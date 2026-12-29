package com.example

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.habits.HabitsRepository
import com.example.data.habits.TaskDraft
import com.example.data.memorypalace.MemoryPalaceAreaDraft
import com.example.data.memorypalace.MemoryPalaceBuildingDraft
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceFloorDraft
import com.example.data.memorypalace.MemoryPalaceInformationRepository
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.SpatialElementType
import com.example.data.memorypalace.SpatialLinkType
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.memorypalace.CustomMapCreationType
import com.example.ui.memorypalace.CustomMapProjectSummary
import com.example.ui.memorypalace.CustomMapsLandingContent
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.memorypalace.MemoryPalaceHostScreen
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

/**
 * Targeted Robolectric Compose UI verification for MP-NAV-1 (four-tab Memory Palace navigation
 * restructure) and CM-UI-1 (Custom Maps 2D landing screen).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryPalaceNavAndCustomMapsUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var mpRepo: MemoryPalaceRepository
    private lateinit var blueprintRepo: MemoryPalaceBlueprintRepository
    private lateinit var infoRepo: MemoryPalaceInformationRepository
    private lateinit var notesRepo: NotesRepository
    private lateinit var habitsRepo: HabitsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DiagnosticRepository.clear(logNotice = false)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        mpRepo = MemoryPalaceRepository(dao = db.memoryPalaceDao(), clock = { 100_000L })
        blueprintRepo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            clock = { 100_000L }
        )
        infoRepo = MemoryPalaceInformationRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            informationDao = db.memoryPalaceInformationDao(),
            clock = { 100_000L }
        )
        notesRepo = NotesRepository(db.notesDao())
        habitsRepo = HabitsRepository(db.habitsDao())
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

    private fun setHostContent(onReturnToMap: () -> Unit = {}) {
        composeRule.setContent {
            MyApplicationTheme {
                MemoryPalaceHostScreen(
                    onReturnToMap = onReturnToMap,
                    memoryPalaceRepositoryOverride = mpRepo,
                    repositoryOverride = blueprintRepo,
                    notesRepositoryOverride = notesRepo,
                    habitsRepositoryOverride = habitsRepo,
                    informationRepositoryOverride = infoRepo
                )
            }
        }
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_bottom_bar_container").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun pressSystemBack() {
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
    }

    private fun assertMinTouchTarget48dp(tag: String) {
        val node = composeRule.onNodeWithTag(tag).fetchSemanticsNode()
        val widthDp = with(composeRule.density) { node.size.width.toDp() }
        val heightDp = with(composeRule.density) { node.size.height.toDp() }
        assertTrue("Expected $tag width >= 48.dp, got $widthDp", widthDp >= 47.5.dp)
        assertTrue("Expected $tag height >= 48.dp, got $heightDp", heightDp >= 47.5.dp)
    }

    @Test
    fun nav01_defaultBuildingsTabExactFourTabOrderTitlesAndTouchTargets() {
        setHostContent()

        // Default tab is Buildings with matching top-bar title
        composeRule.onNodeWithTag("mp_bottom_nav_buildings").assertIsDisplayed().assertIsSelected()
        composeRule.onNodeWithTag("mp_bottom_nav_list").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag("mp_bottom_nav_add").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_bottom_nav_terrain").assertIsDisplayed().assertIsNotSelected()
        composeRule.onNodeWithTag("mp_bottom_nav_more").assertIsDisplayed().assertIsNotSelected()
        assertTrue(composeRule.onAllNodesWithText("Explore").fetchSemanticsNodes().isEmpty())

        // Exact horizontal order: List | Buildings | + | Terrain | More
        val listLeft = composeRule.onNodeWithTag("mp_bottom_nav_list").getBoundsInRoot().left
        val buildingsLeft = composeRule.onNodeWithTag("mp_bottom_nav_buildings").getBoundsInRoot().left
        val addLeft = composeRule.onNodeWithTag("mp_bottom_nav_add").getBoundsInRoot().left
        val terrainLeft = composeRule.onNodeWithTag("mp_bottom_nav_terrain").getBoundsInRoot().left
        val moreLeft = composeRule.onNodeWithTag("mp_bottom_nav_more").getBoundsInRoot().left
        assertTrue(listLeft < buildingsLeft)
        assertTrue(buildingsLeft < addLeft)
        assertTrue(addLeft < terrainLeft)
        assertTrue(terrainLeft < moreLeft)

        // All interactive bar targets >= 48.dp
        listOf(
            "mp_bottom_nav_list",
            "mp_bottom_nav_buildings",
            "mp_bottom_nav_add",
            "mp_bottom_nav_terrain",
            "mp_bottom_nav_more",
            "memory_palace_return_to_map_button"
        ).forEach(::assertMinTouchTarget48dp)

        // Top-bar title tracks each destination honestly (Terrain -> Custom Maps)
        composeRule.onNodeWithTag("mp_bottom_nav_list").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_list_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_terrain").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_terrain_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_terrain").assertIsSelected()
        // Both TopAppBar title and landing header show "Custom Maps"
        assertTrue(composeRule.onAllNodesWithText("Custom Maps").fetchSemanticsNodes().isNotEmpty())

        // Central + menu preserves exact 4 structural options followed by 3 Terrain map options
        composeRule.onNodeWithTag("mp_bottom_nav_add").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_plus_menu_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_plus_group_building_structure").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_add_area").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_add_building").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_add_floor").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_add_room").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_group_terrain_maps").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_terrain_blank_grid").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_terrain_image_map").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("mp_plus_terrain_cutout").performScrollTo().assertIsDisplayed()
        assertFalse(MapLibre.hasInstance())
    }

    @Test
    fun nav02_moreHubRoutingBackHierarchyAndStatePreservation() {
        var returnedToMapCount = 0
        val ids = runBlocking {
            val area = mpRepo.createArea(MemoryPalaceAreaDraft("Harbor")).getOrThrow()
            val building = mpRepo.createBuilding(
                MemoryPalaceBuildingDraft("Lighthouse", areaId = area.id)
            ).getOrThrow()
            val floor = mpRepo.createFloor(
                MemoryPalaceFloorDraft("Deck", buildingId = building.id, levelIndex = 0)
            ).getOrThrow()
            val room = blueprintRepo.createRoomWithBlueprint("Lantern Room", 10, 10, floorId = floor.id).getOrThrow()
            listOf(area.id, building.id, floor.id, room.roomId)
        }
        val areaId = ids[0]
        val buildingId = ids[1]

        setHostContent(onReturnToMap = { returnedToMapCount++ })

        // Expand Area in Buildings tab
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_area_node_$areaId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_area_node_$areaId").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_building_node_$buildingId").fetchSemanticsNodes().isNotEmpty()
        }

        // More hub shows exact 2 cards with >= 48dp targets
        composeRule.onNodeWithTag("mp_bottom_nav_more").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_hub_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_more_open_search").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_more_open_settings").assertIsDisplayed()
        assertMinTouchTarget48dp("mp_more_open_search")
        assertMinTouchTarget48dp("mp_more_open_settings")

        // Open Search from More -> More stays selected -> enter query -> switch tabs -> return preserves query & subpage
        composeRule.onNodeWithTag("mp_more_open_search").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_more").assertIsSelected()
        assertMinTouchTarget48dp("memory_palace_more_back_button")
        composeRule.onNodeWithTag("mp_search_input").performTextInput("Lantern")
        waitForUiCondition {
            composeRule.onAllNodesWithText("Room · Lantern Room").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("mp_bottom_nav_list").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_list_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_more").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Room · Lantern Room").assertIsDisplayed()

        // Explicit top-bar Back from Search returns to More hub
        composeRule.onNodeWithTag("memory_palace_more_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_hub_content").fetchSemanticsNodes().isNotEmpty()
        }

        // Open Settings -> toggle summary strip -> System Back -> More hub -> System Back -> Buildings
        composeRule.onNodeWithTag("mp_more_open_settings").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_settings_summary_strip_switch").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_bottom_nav_more").assertIsSelected()
        composeRule.onNodeWithTag("mp_settings_summary_strip_switch").performClick()

        pressSystemBack()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_hub_content").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, returnedToMapCount)

        pressSystemBack()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_explore_tree").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, returnedToMapCount)
        composeRule.onNodeWithTag("mp_bottom_nav_buildings").assertIsSelected()
        // Hierarchy expansion preserved and summary strip preference applied
        composeRule.onNodeWithTag("mp_building_node_$buildingId").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("mp_explore_summary_strip").fetchSemanticsNodes().isEmpty())

        // Terrain -> System Back -> Buildings -> System Back -> Map
        composeRule.onNodeWithTag("mp_bottom_nav_terrain").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_terrain_tab_content").fetchSemanticsNodes().isNotEmpty()
        }
        pressSystemBack()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_explore_tree").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, returnedToMapCount)

        pressSystemBack()
        composeRule.waitForIdle()
        assertEquals(1, returnedToMapCount)
    }

    @Test
    fun nav03_listTabPlacesLinkedNotesFirstShowsChecklistBadgeAndOpensCanonicalNote() {
        val (noteId, noteLinkId, taskLinkId) = runBlocking {
            val room = blueprintRepo.createRoomWithBlueprint("Kitchen", 12, 10, floorId = null).getOrThrow()
            val checklistNote = notesRepo.createNote(
                type = NoteType.CHECKLIST,
                title = "Grocery List",
                body = "Milk and eggs"
            )
            val task = habitsRepo.createTask(
                TaskDraft(name = "Wipe Counters", totalQuota = 1, unit = "done")
            ).getOrThrow()
            val noteLink = blueprintRepo.linkElementToTarget(
                room.roomId, SpatialElementType.ROOM, room.roomId, SpatialLinkType.NOTE, checklistNote.id
            ).getOrThrow()
            val taskLink = blueprintRepo.linkElementToTarget(
                room.roomId, SpatialElementType.ROOM, room.roomId, SpatialLinkType.TASK, task.id
            ).getOrThrow()
            Triple(checklistNote.id, noteLink.id, taskLink.id)
        }

        setHostContent()
        composeRule.onNodeWithTag("mp_bottom_nav_list").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_list_note_item_$noteLinkId").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithTag("mp_list_task_item_$taskLinkId").fetchSemanticsNodes().isNotEmpty()
        }

        // 1. Linked Notes strictly above 2. Linked Tasks (unclipped layout positions)
        val notesTop = composeRule.onNodeWithTag("mp_list_section_linked_notes").fetchSemanticsNode().positionInRoot.y
        val tasksTop = composeRule.onNodeWithTag("mp_list_section_linked_tasks").fetchSemanticsNode().positionInRoot.y
        assertTrue("Expected Linked Notes ($notesTop) above Linked Tasks ($tasksTop)", notesTop < tasksTop)

        // Checklist indicator renders honestly for checklist notes
        composeRule.onNodeWithTag("mp_list_note_checklist_badge_$noteLinkId").assertIsDisplayed()

        // Canonical Notes editor opens cleanly and returns back to List
        composeRule.onNodeWithTag("mp_list_open_note_$noteId").performScrollTo().performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_linked_note_editor_screen").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Grocery List").assertIsDisplayed()
        composeRule.onNodeWithTag("note_editor_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_list_tab_content").fetchSemanticsNodes().isNotEmpty()
        }

        // Existing Room 3D jump stays available
        assertTrue(composeRule.onAllNodesWithTag("mp_list_note_room_3d_$noteLinkId").fetchSemanticsNodes().isNotEmpty())
        assertMinTouchTarget48dp("mp_list_open_note_$noteId")
        assertMinTouchTarget48dp("mp_list_scope_chip_0")
    }

    @Test
    fun cm01_terrainShowsMyCustomMapsDirectlyAndUnifiedPlusMenuHostsTerrainOptions() {
        setHostContent()

        composeRule.onNodeWithTag("mp_bottom_nav_terrain").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_terrain_tab_content").fetchSemanticsNodes().isNotEmpty()
        }

        // Old three-card landing page and preview header are removed from Terrain tab
        assertTrue(composeRule.onAllNodesWithTag("mp_custom_maps_header").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("mp_custom_map_create_blank_grid").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("mp_custom_map_create_image_map").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("mp_custom_map_create_cutout").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Start a Custom Map").fetchSemanticsNodes().isEmpty())

        // My Custom Maps shows compact empty state (0) and zero fake project cards
        composeRule.onNodeWithTag("mp_custom_maps_empty_state").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("My Custom Maps (0)").performScrollTo().assertIsDisplayed()

        // Unified central + menu lists Building structure (4) then Terrain maps (3) in exact order
        val structTags = listOf(
            "mp_plus_add_area",
            "mp_plus_add_building",
            "mp_plus_add_floor",
            "mp_plus_add_room"
        )
        val terrainTags = listOf(
            "mp_plus_terrain_blank_grid",
            "mp_plus_terrain_image_map",
            "mp_plus_terrain_cutout"
        )

        composeRule.onNodeWithTag("mp_bottom_nav_add").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_plus_menu_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_plus_group_building_structure").performScrollTo().assertIsDisplayed()
        structTags.forEach { tag ->
            composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            assertMinTouchTarget48dp(tag)
        }
        composeRule.onNodeWithTag("mp_plus_group_terrain_maps").performScrollTo().assertIsDisplayed()
        terrainTags.forEach { tag ->
            composeRule.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            assertMinTouchTarget48dp(tag)
        }

        val orderedPositions = (
            listOf("mp_plus_group_building_structure") +
                structTags +
                listOf("mp_plus_group_terrain_maps") +
                terrainTags
            ).map { tag ->
            composeRule.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot.y
        }
        for (i in 0 until orderedPositions.lastIndex) {
            assertTrue(
                "Expected menu item $i (${orderedPositions[i]}) above ${i + 1} (${orderedPositions[i + 1]})",
                orderedPositions[i] < orderedPositions[i + 1]
            )
        }
        composeRule.onNodeWithText("Cancel").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_plus_menu_dialog").fetchSemanticsNodes().isEmpty()
        }

        // Each Terrain menu option opens an honest Planned dialog without creating fake projects
        terrainTags.forEach { tag ->
            composeRule.onNodeWithTag("mp_bottom_nav_add").performClick()
            waitForUiCondition {
                composeRule.onAllNodesWithTag("mp_plus_menu_dialog").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithTag(tag).performScrollTo().performClick()
            waitForUiCondition {
                composeRule.onAllNodesWithTag("mp_custom_map_intro_dialog").fetchSemanticsNodes().isNotEmpty()
            }
            assertMinTouchTarget48dp("mp_custom_map_intro_dismiss")
            composeRule.onNodeWithText("Not implemented yet", substring = true).assertIsDisplayed()
            composeRule.onNodeWithTag("mp_custom_map_intro_dismiss").performClick()
            waitForUiCondition {
                composeRule.onAllNodesWithTag("mp_custom_map_intro_dialog").fetchSemanticsNodes().isEmpty()
            }
        }

        // System Back also dismisses an open planned Terrain dialog cleanly
        composeRule.onNodeWithTag("mp_bottom_nav_add").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_plus_menu_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_plus_terrain_blank_grid").performScrollTo().performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_custom_map_intro_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        pressSystemBack()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_custom_map_intro_dialog").fetchSemanticsNodes().isEmpty()
        }

        // Original structural option (Add Room) still opens its real entity creation dialog
        composeRule.onNodeWithTag("mp_bottom_nav_add").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_plus_menu_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_plus_add_room").performScrollTo().performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_create_entity_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("New Room").assertIsDisplayed()
        pressSystemBack()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_create_entity_dialog").fetchSemanticsNodes().isEmpty()
        }

        // Still zero fake custom maps and MapLibre never instantiated
        composeRule.onNodeWithText("My Custom Maps (0)").performScrollTo().assertIsDisplayed()
        assertFalse(MapLibre.hasInstance())
    }

    @Test
    fun cm02_customMapsLandingContractRendersRealSummariesWithAccessibleActions() {
        var openedId: String? = null
        var editedId: String? = null
        val sampleContractItem = CustomMapProjectSummary(
            id = "proj-1",
            name = "Campus Sketch",
            type = CustomMapCreationType.BLANK_GRID,
            lastEditedLabel = "Today"
        )

        composeRule.setContent {
            MyApplicationTheme {
                CustomMapsLandingContent(
                    savedProjects = listOf(sampleContractItem),
                    onOpenProject = { openedId = it.id },
                    onEditProject = { editedId = it.id }
                )
            }
        }
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_custom_map_project_proj-1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("My Custom Maps (1)").performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("mp_custom_maps_empty_state").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Open").performScrollTo().performClick()
        composeRule.onNodeWithText("Edit").performScrollTo().performClick()
        assertEquals("proj-1", openedId)
        assertEquals("proj-1", editedId)
    }
}
