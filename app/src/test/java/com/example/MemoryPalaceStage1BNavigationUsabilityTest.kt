package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.habits.HabitsRepository
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.MemoryPalaceAreaOverlayRepository
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceDoorConnectionRepository
import com.example.data.memorypalace.MemoryPalaceFloorDraft
import com.example.data.memorypalace.MemoryPalaceInformationRepository
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.MemoryPalaceRoomDraft
import com.example.data.memorypalace.SpatialElementType
import com.example.data.notes.NotesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.components.BottomNavigationBar
import com.example.ui.components.PlacesPopupContent
import com.example.ui.memorypalace.BlueprintEditorTool
import com.example.ui.memorypalace.Floor3dViewerScreen
import com.example.ui.memorypalace.MemoryPalaceHostScreen
import com.example.ui.memorypalace.Room3dCamera
import com.example.ui.memorypalace.Room3dCameraSnapshot
import com.example.ui.memorypalace.Room3dGlSupport
import com.example.ui.memorypalace.Room3dViewerScreen
import com.example.ui.memorypalace.RoomBlueprintEditorScreen
import com.example.ui.memorypalace.RoomBlueprintViewModel
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryPalaceStage1BNavigationUsabilityTest {

    private val composeRule = createComposeRule()
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var mpRepo: MemoryPalaceRepository
    private lateinit var blueprintRepo: MemoryPalaceBlueprintRepository
    private lateinit var notesRepo: NotesRepository
    private lateinit var habitsRepo: HabitsRepository
    private lateinit var infoRepo: MemoryPalaceInformationRepository
    private lateinit var doorRepo: MemoryPalaceDoorConnectionRepository
    private lateinit var overlayRepo: MemoryPalaceAreaOverlayRepository

    private val dbRule = object : ExternalResource() {
        override fun before() {
            context = ApplicationProvider.getApplicationContext()
            DiagnosticRepository.clear(logNotice = false)
            Room3dGlSupport.glEs20SupportOverrideForTests = true
            db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            mpRepo = MemoryPalaceRepository(db.memoryPalaceDao())
            blueprintRepo = MemoryPalaceBlueprintRepository(
                memoryPalaceDao = db.memoryPalaceDao(),
                blueprintDao = db.memoryPalaceBlueprintDao(),
                clock = { 200_000L }
            )
            notesRepo = NotesRepository(db.notesDao())
            habitsRepo = HabitsRepository(db.habitsDao())
            infoRepo = MemoryPalaceInformationRepository(
                memoryPalaceDao = db.memoryPalaceDao(),
                blueprintDao = db.memoryPalaceBlueprintDao(),
                informationDao = db.memoryPalaceInformationDao()
            )
            doorRepo = MemoryPalaceDoorConnectionRepository(
                memoryPalaceDao = db.memoryPalaceDao(),
                blueprintDao = db.memoryPalaceBlueprintDao(),
                doorConnectionDao = db.memoryPalaceDoorConnectionDao()
            )
            overlayRepo = MemoryPalaceAreaOverlayRepository(
                memoryPalaceDao = db.memoryPalaceDao(),
                overlayDao = db.memoryPalaceAreaOverlayDao()
            )
        }

        override fun after() {
            Room3dGlSupport.glEs20SupportOverrideForTests = null
            if (::db.isInitialized) {
                runCatching { db.close() }
            }
        }
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(dbRule).around(composeRule)

    private fun awaitCondition(timeoutMs: Long = 8_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val shadowLooper = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            shadowLooper.idle()
            composeRule.waitForIdle()
            if (condition()) return
            Thread.sleep(15)
        }
        shadowLooper.idle()
        composeRule.waitForIdle()
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    private fun makeCameraSnapshot(
        mode: Room3dCamera.CameraViewMode = Room3dCamera.CameraViewMode.OVERVIEW,
        yaw: Float = 132f,
        pitch: Float = 41f,
        distance: Float = 22f,
        targetX: Float = 4.5f,
        targetY: Float = 3.0f,
        targetZ: Float = 5.5f,
        hasFirstPersonState: Boolean = mode == Room3dCamera.CameraViewMode.FIRST_PERSON
    ) = Room3dCameraSnapshot(
        viewMode = mode,
        overviewYawDegrees = yaw,
        overviewPitchDegrees = pitch,
        overviewDistanceFeet = distance,
        overviewTargetX = targetX,
        overviewTargetY = targetY,
        overviewTargetZ = targetZ,
        hasFirstPersonState = hasFirstPersonState,
        fpEyeX = 5f,
        fpEyeY = 5.5f,
        fpEyeZ = 4f,
        fpYawDegrees = 0f,
        fpPitchDegrees = 0f
    )

    private fun setHostContent() {
        composeRule.setContent {
            MyApplicationTheme {
                MemoryPalaceHostScreen(
                    onReturnToMap = {},
                    memoryPalaceRepositoryOverride = mpRepo,
                    repositoryOverride = blueprintRepo,
                    notesRepositoryOverride = notesRepo,
                    habitsRepositoryOverride = habitsRepo,
                    informationRepositoryOverride = infoRepo,
                    doorConnectionRepositoryOverride = doorRepo,
                    areaOverlayRepositoryOverride = overlayRepo
                )
            }
        }
    }

    private fun seedFloorWithTwoRooms(): Triple<String, String, String> = runBlocking {
        val floor = mpRepo.createFloor(
            MemoryPalaceFloorDraft(name = "West Wing", buildingId = null, levelIndex = 0)
        ).getOrThrow()
        val roomA = mpRepo.createRoom(
            MemoryPalaceRoomDraft(
                floorId = floor.id,
                name = "Study",
                localXInches = 0.0,
                localYInches = 0.0,
                rotationDegrees = 0.0
            )
        ).getOrThrow()
        val roomB = mpRepo.createRoom(
            MemoryPalaceRoomDraft(
                floorId = floor.id,
                name = "Gallery",
                localXInches = 144.0,
                localYInches = 0.0,
                rotationDegrees = 0.0
            )
        ).getOrThrow()
        blueprintRepo.ensureBlueprintForRoom(roomA.id, 10, 8).getOrThrow()
        blueprintRepo.addWall(roomA.id, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()
        blueprintRepo.ensureBlueprintForRoom(roomB.id, 10, 8).getOrThrow()
        blueprintRepo.addWall(roomB.id, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()
        Triple(floor.id, roomA.id, roomB.id)
    }

    @Test
    fun nav_01_blueprintToRoom3dAndBackPreservesBlueprintState() {
        val (floorId, roomAId, _) = seedFloorWithTwoRooms()
        setHostContent()

        awaitCondition { composeRule.onAllNodesWithTag("mp_floor_node_$floorId").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("mp_floor_node_$floorId").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_open_blueprint_$roomAId").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("mp_open_blueprint_$roomAId").performClick()

        awaitCondition { composeRule.onAllNodesWithTag("blueprint_editor_root").fetchSemanticsNodes().isNotEmpty() }
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_action_open_3d").fetchSemanticsNodes().isNotEmpty() }

        // Modify Blueprint editor state: switch tool to Wall and zoom in
        composeRule.onNodeWithTag("blueprint_tool_wall").performClick()
        composeRule.onNodeWithTag("blueprint_zoom_in").performClick()
        composeRule.waitForIdle()

        // Navigate Blueprint -> Room 3D for the exact same room
        composeRule.onNodeWithTag("blueprint_action_open_3d").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_viewer_root").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Study").assertIsDisplayed()

        // Back from Room 3D returns to Blueprint with Wall tool still active
        composeRule.onNodeWithTag("mp_3d_back_button").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_editor_root").fetchSemanticsNodes().isNotEmpty() }
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_tool_wall").fetchSemanticsNodes().isNotEmpty() }
        val wallSelected = composeRule.onNodeWithTag("blueprint_tool_wall")
            .fetchSemanticsNode()
            .config[SemanticsProperties.Selected]
        assertTrue("Expected Wall tool selection to be preserved across Room 3D round-trip", wallSelected)
    }

    @Test
    fun nav_02_room3dToBlueprintAndBackPreservesCameraVisibilityAndSelection() {
        val roomId = runBlocking {
            val room = mpRepo.createRoom(MemoryPalaceRoomDraft(name = "Library")).getOrThrow()
            blueprintRepo.ensureBlueprintForRoom(room.id, 12, 10).getOrThrow()
            blueprintRepo.addWall(room.id, BlueprintGridPoint(0, 0), BlueprintGridPoint(12, 0)).getOrThrow()
            room.id
        }
        val customCamera = makeCameraSnapshot(hasFirstPersonState = true)
        var persistedCam: Room3dCameraSnapshot? = customCamera
        var persistedCeiling = false
        var persistedCutaway = true
        var persistedSelected: Pair<SpatialElementType, String>? = SpatialElementType.ROOM to roomId
        var showBlueprint by mutableStateOf(false)

        composeRule.setContent {
            MyApplicationTheme {
                if (showBlueprint) {
                    val vm = RoomBlueprintViewModel(blueprintRepo)
                    RoomBlueprintEditorScreen(
                        viewModel = vm,
                        onNavigateBack = { showBlueprint = false },
                        onOpen3dView = { showBlueprint = false }
                    )
                } else {
                    Room3dViewerScreen(
                        roomId = roomId,
                        initialRoomName = "Library",
                        blueprintRepository = blueprintRepo,
                        notesRepository = notesRepo,
                        habitsRepository = habitsRepo,
                        initialCameraSnapshot = persistedCam,
                        initialShowCeilingRoof = persistedCeiling,
                        initialCutawayPreview = persistedCutaway,
                        initialSelectedElement = persistedSelected,
                        onPersistViewerState = { cam, ceiling, cutaway, selected ->
                            persistedCam = cam
                            persistedCeiling = ceiling
                            persistedCutaway = cutaway
                            persistedSelected = selected
                        },
                        onOpenBlueprint = { showBlueprint = true },
                        onNavigateBack = {}
                    )
                }
            }
        }

        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_open_blueprint_button").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("mp_3d_open_blueprint_button").performClick()

        awaitCondition { composeRule.onAllNodesWithTag("blueprint_editor_root").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(customCamera, persistedCam)
        assertFalse(persistedCeiling)
        assertTrue(persistedCutaway)
        assertEquals(SpatialElementType.ROOM to roomId, persistedSelected)

        // Return to Room 3D via Back
        composeRule.onNodeWithTag("blueprint_editor_back_button").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_viewer_root").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(customCamera, persistedCam)
        assertFalse(persistedCeiling)
        assertTrue(persistedCutaway)
        assertEquals(SpatialElementType.ROOM to roomId, persistedSelected)
    }

    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun nav_03_floor3dOpensSelectedRoom3dAndRestoresFloorStateOnBackIncludingNestedBlueprint() {
        val (floorId, _, roomBId) = seedFloorWithTwoRooms()
        setHostContent()

        awaitCondition { composeRule.onAllNodesWithTag("mp_open_floor_3d_$floorId").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("mp_open_floor_3d_$floorId").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_floor_3d_info_button").fetchSemanticsNodes().isNotEmpty() }

        // Toggle cutaway option before opening child room
        composeRule.onNodeWithTag("mp_floor_3d_visibility_button").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_floor_3d_toggle_cutaway").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("mp_floor_3d_toggle_cutaway").performClick()
        composeRule.onNodeWithTag("mp_floor_3d_toggle_cutaway").performKeyInput { pressKey(Key.Escape) }
        composeRule.waitForIdle()

        // Open Floor summary dialog & choose Gallery (roomBId)
        composeRule.onNodeWithTag("mp_floor_3d_info_button").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_floor_3d_choose_room_$roomBId").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("mp_floor_3d_choose_room_$roomBId").performClick()

        // Exact selected child room opens in detailed Room 3D viewer
        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_viewer_root").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Gallery").assertIsDisplayed()

        // Nested: Room 3D -> Blueprint -> 3D button -> Back returns to Floor 3D
        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_open_blueprint_button").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("mp_3d_open_blueprint_button").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_editor_root").fetchSemanticsNodes().isNotEmpty() }
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_action_open_3d").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("blueprint_action_open_3d").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_viewer_root").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Gallery").assertIsDisplayed()

        // Back from Room 3D returns to Floor 3D (not Workspace or Blueprint!)
        composeRule.onNodeWithTag("mp_3d_back_button").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_floor_3d_viewer_root").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("West Wing").assertIsDisplayed()
    }

    @Test
    fun help_04_contextualHelpDialogsAndIdleHintRemovalAcrossAllThreeScreens() {
        val (floorId, roomAId, _) = seedFloorWithTwoRooms()
        val blueprintVm = RoomBlueprintViewModel(blueprintRepo)
        blueprintVm.loadRoom(roomAId)

        var screen by mutableStateOf("blueprint")
        var initialRoom3dCam by mutableStateOf<Room3dCameraSnapshot?>(null)

        composeRule.setContent {
            MyApplicationTheme {
                when (screen) {
                    "blueprint" -> RoomBlueprintEditorScreen(
                        viewModel = blueprintVm,
                        onNavigateBack = {},
                        onOpen3dView = {}
                    )
                    "room3d" -> Room3dViewerScreen(
                        roomId = roomAId,
                        initialRoomName = "Study",
                        blueprintRepository = blueprintRepo,
                        notesRepository = notesRepo,
                        habitsRepository = habitsRepo,
                        initialCameraSnapshot = initialRoom3dCam,
                        onOpenBlueprint = {},
                        onNavigateBack = {}
                    )
                    "floor3d" -> Floor3dViewerScreen(
                        floorId = floorId,
                        initialFloorName = "West Wing",
                        memoryPalaceRepository = mpRepo,
                        blueprintRepository = blueprintRepo,
                        doorConnectionRepository = doorRepo,
                        onOpenRoom3d = { _, _ -> },
                        onNavigateBack = {}
                    )
                }
            }
        }

        // 1. Blueprint: idle hint bar hidden; Help dialog opens/dismisses; live feedback still shown!
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_action_help").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(composeRule.onAllNodesWithTag("blueprint_hint_bar").fetchSemanticsNodes().isEmpty())

        composeRule.onNodeWithTag("blueprint_action_help").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_help_dialog").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Blueprint Editor Help").assertIsDisplayed()
        composeRule.onNodeWithTag("blueprint_help_dismiss").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_help_dialog").fetchSemanticsNodes().isEmpty() }

        // Live pending wall feedback still renders blueprint_hint_bar
        blueprintVm.selectTool(BlueprintEditorTool.WALL)
        blueprintVm.onWallDragStart(BlueprintGridPoint(0, 0))
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_hint_bar").fetchSemanticsNodes().isNotEmpty() }

        // 2. Room 3D Overview: idle hint pill absent, Help shows Overview text
        composeRule.runOnIdle {
            initialRoom3dCam = makeCameraSnapshot(mode = Room3dCamera.CameraViewMode.OVERVIEW)
            screen = "room3d"
        }
        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_help_button").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(composeRule.onAllNodesWithTag("mp_3d_controls_hint").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("mp_3d_help_button").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_help_dialog").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Room 3D Help — Overview").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_3d_help_dismiss").performClick()

        // 3. Floor 3D Overview: idle hint pill absent, Help shows Overview-only text
        composeRule.runOnIdle { screen = "floor3d" }
        awaitCondition { composeRule.onAllNodesWithTag("mp_floor_3d_help_button").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(composeRule.onAllNodesWithTag("mp_floor_3d_controls_hint").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("mp_floor_3d_help_button").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_floor_3d_help_dialog").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Floor 3D Help — Overview").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_floor_3d_help_dismiss").performClick()
    }

    @Test
    fun help_05_room3dHelpReflectsFirstPersonMode() {
        val (_, roomAId, _) = seedFloorWithTwoRooms()
        val fpSnapshot = makeCameraSnapshot(mode = Room3dCamera.CameraViewMode.FIRST_PERSON)

        composeRule.setContent {
            MyApplicationTheme {
                Room3dViewerScreen(
                    roomId = roomAId,
                    initialRoomName = "Study",
                    blueprintRepository = blueprintRepo,
                    notesRepository = notesRepo,
                    habitsRepository = habitsRepo,
                    initialCameraSnapshot = fpSnapshot,
                    onOpenBlueprint = {},
                    onNavigateBack = {}
                )
            }
        }

        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_help_button").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("mp_3d_help_button").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("mp_3d_help_dialog").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Room 3D Help — First-Person").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_3d_help_dismiss").performClick()
    }

    @Test
    fun places_06_notesRowRoutesToNotesAndMemoryPalaceButtonRoutesToMemoryPalace() {
        var notesClicks = 0
        var memoryPalaceClicks = 0

        composeRule.setContent {
            MyApplicationTheme {
                PlacesPopupContent(
                    placemarkCount = 2,
                    routeCount = 1,
                    savedAreaCount = 0,
                    onOpenPlacemarks = {},
                    onOpenRoutes = {},
                    onOpenSavedAreas = {},
                    onOpenMemoryPalace = { memoryPalaceClicks++ },
                    onOpenNotes = { notesClicks++ },
                    onClose = {}
                )
            }
        }

        composeRule.onNodeWithText("Notes").performClick()
        assertEquals(1, notesClicks)
        assertEquals(0, memoryPalaceClicks)

        composeRule.onNodeWithTag("places_open_memory_palace_button").performClick()
        assertEquals(1, notesClicks)
        assertEquals(1, memoryPalaceClicks)
    }

    @Test
    fun a11y_07_minimum48dpTouchTargetsForBottomBarAndBlueprintControls() {
        val roomId = runBlocking {
            val room = mpRepo.createRoom(MemoryPalaceRoomDraft(name = "Studio")).getOrThrow()
            blueprintRepo.ensureBlueprintForRoom(room.id, 12, 10).getOrThrow()
            val wall = blueprintRepo.addWall(room.id, BlueprintGridPoint(0, 0), BlueprintGridPoint(12, 0)).getOrThrow()
            blueprintRepo.addOpening(wall.id, BlueprintOpeningType.DOOR, offsetInches = 24, widthInches = 24).getOrThrow()
            blueprintRepo.addFurniture(
                room.id,
                BlueprintFurnitureCategory.SOFA,
                listOf(BlueprintGridPoint(2, 2), BlueprintGridPoint(3, 2))
            ).getOrThrow()
            room.id
        }
        val blueprintVm = RoomBlueprintViewModel(blueprintRepo)
        blueprintVm.loadRoom(roomId)

        var showBottomBar by mutableStateOf(true)
        composeRule.setContent {
            MyApplicationTheme {
                if (showBottomBar) {
                    BottomNavigationBar(
                        isNorthLocked = false,
                        onSettingsClick = {},
                        onSettingsLongClick = {},
                        onMapsClick = {},
                        onPlacesClick = {},
                        onPlacesLongClick = {},
                        onCompassToggleClick = {},
                        onToolsLongClick = {}
                    )
                } else {
                    RoomBlueprintEditorScreen(
                        viewModel = blueprintVm,
                        onNavigateBack = {},
                        onOpen3dView = {}
                    )
                }
            }
        }

        // BottomNavigationBar buttons must all be >= 48dp x 48dp
        listOf(
            "nav_button_settings",
            "nav_button_maps",
            "nav_button_places",
            "nav_button_compass_tools"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag)
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }

        // Switch to Blueprint Editor
        composeRule.runOnIdle { showBottomBar = false }
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_tool_select").fetchSemanticsNodes().isNotEmpty() }

        listOf(
            "blueprint_tool_select",
            "blueprint_tool_wall",
            "blueprint_tool_door",
            "blueprint_tool_window",
            "blueprint_tool_furniture",
            "blueprint_action_open_3d",
            "blueprint_action_help",
            "blueprint_zoom_in",
            "blueprint_zoom_out"
        ).forEach { tag ->
            val node = composeRule.onNodeWithTag(tag)
            if (tag.startsWith("blueprint_tool_")) {
                runCatching { node.performScrollTo() }
            }
            node.assertHeightIsAtLeast(48.dp)
            node.assertWidthIsAtLeast(48.dp)
        }

        // Furniture category chips + Save/Cancel draft controls
        composeRule.onNodeWithTag("blueprint_tool_furniture").performClick()
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_furniture_bar").fetchSemanticsNodes().isNotEmpty() }
        BlueprintFurnitureCategory.entries.forEach { cat ->
            val tag = "blueprint_furniture_cat_${cat.storageKey.lowercase()}"
            val node = composeRule.onNodeWithTag(tag)
            runCatching { node.performScrollTo() }
            node.assertHeightIsAtLeast(48.dp)
        }
        blueprintVm.selectFurnitureCategory(BlueprintFurnitureCategory.SOFA)
        blueprintVm.onFurniturePaintStart(5.5, 5.5)
        blueprintVm.onFurniturePaintMove(6.5, 5.5)
        blueprintVm.onFurniturePaintEnd(6.5, 5.5)
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_furniture_save").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("blueprint_furniture_cancel").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("blueprint_furniture_save").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("blueprint_furniture_cancel").performClick()

        // Selected Wall inspector buttons
        assertNotNull(blueprintVm.uiState.value.blueprint?.walls?.firstOrNull()?.id)
        blueprintVm.selectTool(BlueprintEditorTool.SELECT)
        blueprintVm.onCanvasTap(6.0, 0.0, BlueprintGridPoint(6, 0), 0.5)
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_selected_wall_edit").fetchSemanticsNodes().isNotEmpty() }
        listOf(
            "blueprint_selected_wall_edit",
            "blueprint_selected_wall_add_door",
            "blueprint_selected_wall_add_window",
            "blueprint_selected_wall_delete"
        ).forEach { tag ->
            composeRule.onNodeWithTag(tag).performScrollTo().assertHeightIsAtLeast(48.dp)
        }

        // OpeningEditDialog steppers & presets
        blueprintVm.openEditOpeningDialog(blueprintVm.uiState.value.blueprint!!.openings.first().id)
        awaitCondition { composeRule.onAllNodesWithTag("blueprint_opening_width_decrease").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("blueprint_opening_width_decrease").assertHeightIsAtLeast(48.dp)
        composeRule.onNodeWithTag("blueprint_opening_width_increase").assertHeightIsAtLeast(48.dp)
        listOf(12, 24, 36, 48, 60).forEach { preset ->
            composeRule.onNodeWithTag("blueprint_opening_width_preset_$preset").assertHeightIsAtLeast(48.dp)
        }
    }
}
