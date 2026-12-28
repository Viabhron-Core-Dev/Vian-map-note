package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.memorypalace.BlueprintDoorOpening
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintFurnitureItem
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWindowOpening
import com.example.data.memorypalace.CeilingRoofType
import com.example.data.memorypalace.DoorConnection
import com.example.data.memorypalace.Floor3dRoomInput
import com.example.data.memorypalace.Floor3dRoomSkipReason
import com.example.data.memorypalace.Floor3dSceneBuilder
import com.example.data.memorypalace.Floor3dSceneResult
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceDoorConnectionRepository
import com.example.data.memorypalace.MemoryPalaceFloor
import com.example.data.memorypalace.MemoryPalaceFloorDraft
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.MemoryPalaceRoom
import com.example.data.memorypalace.MemoryPalaceRoomDraft
import com.example.data.memorypalace.Room3dDisplayDefaults
import com.example.data.memorypalace.Room3dRay
import com.example.data.memorypalace.Room3dSceneBuilder
import com.example.data.memorypalace.Room3dSceneResult
import com.example.data.memorypalace.Room3dSpatialMath
import com.example.data.memorypalace.RoomBlueprint
import com.example.data.memorypalace.RoomVerticalConfig
import com.example.data.memorypalace.SpatialElementType
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.memorypalace.MemoryPalaceHostScreen
import com.example.ui.memorypalace.Room3dCamera
import com.example.ui.theme.MyApplicationTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.sqrt

@OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Floor3dSceneAndViewerTest {

    val composeRule = createComposeRule()

    private val dbCleanupRule = object : ExternalResource() {
        override fun after() {
            if (::db.isInitialized) {
                runCatching { db.close() }
            }
        }
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(dbCleanupRule).around(composeRule)

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var mpRepo: MemoryPalaceRepository
    private lateinit var blueprintRepo: MemoryPalaceBlueprintRepository
    private lateinit var doorConnectionRepo: MemoryPalaceDoorConnectionRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        com.example.ui.memorypalace.Room3dGlSupport.glEs20SupportOverrideForTests = true
        DiagnosticRepository.clear(logNotice = false)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        mpRepo = MemoryPalaceRepository(
            dao = db.memoryPalaceDao(),
            clock = { 200_000L }
        )
        blueprintRepo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            clock = { 200_000L }
        )
        doorConnectionRepo = MemoryPalaceDoorConnectionRepository(
            memoryPalaceDao = db.memoryPalaceDao(),
            blueprintDao = db.memoryPalaceBlueprintDao(),
            doorConnectionDao = db.memoryPalaceDoorConnectionDao(),
            clock = { 200_000L }
        )
    }

    @After
    fun tearDown() {
        com.example.ui.memorypalace.Room3dGlSupport.glEs20SupportOverrideForTests = null
        // Closed safely by dbCleanupRule outside composeRule.
    }

    private fun waitForUiCondition(
        timeoutMillis: Long = 6_000L,
        condition: () -> Boolean
    ) {
        composeRule.waitUntil(timeoutMillis = timeoutMillis) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            runCatching(condition).getOrDefault(false)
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
                    doorConnectionRepositoryOverride = doorConnectionRepo
                )
            }
        }
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_bottom_bar_container").fetchSemanticsNodes().isNotEmpty() &&
                (
                    composeRule.onAllNodesWithTag("mp_explore_tree").fetchSemanticsNodes().isNotEmpty() ||
                        composeRule.onAllNodesWithTag("mp_explore_empty_state").fetchSemanticsNodes().isNotEmpty()
                    )
        }
    }

    private fun makeFloor(id: String = "fl-1", name: String = "Ground Floor") = MemoryPalaceFloor(
        id = id,
        buildingId = null,
        name = name,
        levelIndex = 0,
        sortOrder = 0,
        createdAt = 1L,
        modifiedAt = 1L
    )

    private fun makeRoom(
        id: String,
        name: String,
        floorId: String = "fl-1",
        localXInches: Double? = null,
        localYInches: Double? = null,
        localZInches: Double? = null,
        rotationDegrees: Double = 0.0,
        sortOrder: Int = 0
    ) = MemoryPalaceRoom(
        id = id,
        floorId = floorId,
        name = name,
        localXInches = localXInches,
        localYInches = localYInches,
        localZInches = localZInches,
        rotationDegrees = rotationDegrees,
        sortOrder = sortOrder,
        createdAt = 1L,
        modifiedAt = 1L
    )

    private fun closedBoxBlueprint(
        roomId: String,
        roomName: String,
        width: Int,
        depth: Int,
        includeDoorOnEast: Boolean = false,
        includeWindowOnNorth: Boolean = false,
        furniture: List<BlueprintFurnitureItem> = emptyList(),
        ceilingRoofType: CeilingRoofType = CeilingRoofType.FLAT_CEILING,
        ceilingHeightInches: Double? = 96.0
    ): RoomBlueprint {
        val walls = listOf(
            BlueprintWall("w-$roomId-n", roomId, BlueprintGridPoint(0, 0), BlueprintGridPoint(width, 0), 6.0, 0, 1L, 1L),
            BlueprintWall("w-$roomId-e", roomId, BlueprintGridPoint(width, 0), BlueprintGridPoint(width, depth), 6.0, 1, 1L, 1L),
            BlueprintWall("w-$roomId-s", roomId, BlueprintGridPoint(width, depth), BlueprintGridPoint(0, depth), 6.0, 2, 1L, 1L),
            BlueprintWall("w-$roomId-w", roomId, BlueprintGridPoint(0, depth), BlueprintGridPoint(0, 0), 6.0, 3, 1L, 1L)
        )
        val openings = buildList {
            if (includeDoorOnEast) {
                add(
                    BlueprintDoorOpening(
                        id = "door-$roomId",
                        wallId = "w-$roomId-e",
                        offsetInches = 24,
                        widthInches = 36,
                        sortOrder = 0,
                        createdAt = 1L,
                        modifiedAt = 1L,
                        heightInches = 84.0
                    )
                )
            }
            if (includeWindowOnNorth) {
                add(
                    BlueprintWindowOpening(
                        id = "win-$roomId",
                        wallId = "w-$roomId-n",
                        offsetInches = 24,
                        widthInches = 36,
                        sortOrder = 1,
                        createdAt = 1L,
                        modifiedAt = 1L
                    )
                )
            }
        }
        return RoomBlueprint(
            roomId = roomId,
            roomName = roomName,
            dimensions = BlueprintRoomDimensions(width, depth),
            walls = walls,
            openings = openings,
            createdAt = 1L,
            modifiedAt = 1L,
            furniture = furniture,
            verticalConfig = RoomVerticalConfig(
                wallHeightInches = 96.0,
                ceilingRoofType = ceilingRoofType,
                ceilingHeightInches = ceilingHeightInches
            )
        )
    }

    // -------------------------------------------------------------------------
    // 1. OPTIONAL FLOOR 3D SELECTION & NAVIGATION (EXPLORE + SEARCH)
    // -------------------------------------------------------------------------

    @Test
    fun fl3d_01_optionalFloor3dEntryFromExploreAndSearchPreservesExistingWorkspaceFlows() {
        val ids = runBlocking {
            val floor = mpRepo.createFloor(
                MemoryPalaceFloorDraft(name = "Main Wing", buildingId = null, levelIndex = 0)
            ).getOrThrow()
            val room = mpRepo.createRoom(
                MemoryPalaceRoomDraft(
                    floorId = floor.id,
                    name = "Atrium",
                    localXInches = 0.0,
                    localYInches = 0.0,
                    rotationDegrees = 0.0
                )
            ).getOrThrow()
            blueprintRepo.ensureBlueprintForRoom(room.id, 10, 8).getOrThrow()
            blueprintRepo.addWall(room.id, BlueprintGridPoint(0, 0), BlueprintGridPoint(10, 0)).getOrThrow()
            floor.id to room.id
        }
        val (floorId, roomId) = ids

        setHostContent()

        // Existing room 2D & 3D actions remain accessible and optional
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_open_floor_3d_$floorId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_open_floor_3d_$floorId").performClick()

        // Floor 3D Viewer opens cleanly without requiring building/area wrappers
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_3d_viewer_root").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_floor_3d_viewer_root").assertIsDisplayed()
        composeRule.onNodeWithText("Main Wing").assertIsDisplayed()

        // GL surface created and overview-only top bar tools accessible (First-Person strictly excluded)
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_3d_gl_surface").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(composeRule.onAllNodesWithTag("mp_floor_3d_camera_mode_button").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("mp_floor_3d_fp_move_pad").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("mp_floor_3d_visibility_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_3d_toggle_ceiling").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_floor_3d_toggle_cutaway").performClick()
        composeRule.onNodeWithTag("mp_floor_3d_toggle_ceiling").performClick()
        composeRule.onNodeWithTag("mp_floor_3d_toggle_ceiling").performKeyInput { pressKey(Key.Escape) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("mp_floor_3d_info_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_3d_info_dialog").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_floor_3d_info_dialog").assertIsDisplayed()

        // Back exits dialog first, then returns cleanly to workspace
        composeRule.onNodeWithText("Close").performClick()
        composeRule.onNodeWithTag("mp_floor_3d_reset_camera_button").performClick()
        composeRule.onNodeWithTag("mp_floor_3d_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_open_floor_3d_$floorId").fetchSemanticsNodes().isNotEmpty()
        }

        // Floor 3D can also be launched from Search (via More hub) while Room 2D/3D buttons remain intact
        composeRule.onNodeWithTag("mp_bottom_nav_more").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_more_open_search").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_more_open_search").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_search_input").performTextReplacement("Main Wing")
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_open_floor_3d_$floorId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_search_open_floor_3d_$floorId").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_3d_viewer_root").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_floor_3d_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_search_tab_content").fetchSemanticsNodes().isNotEmpty()
        }

        // Switch back to Buildings, expand the Floor node, and confirm single-room 3D + Blueprint actions still exist
        composeRule.onNodeWithTag("mp_bottom_nav_buildings").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_node_$floorId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_floor_node_$floorId").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_open_3d_$roomId").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_open_blueprint_$roomId").assertIsDisplayed()

        // Log Keeper recorded Floor 3D lifecycle cleanly with zero PII
        val events = DiagnosticRepository.eventsFlow.value
        assertTrue(events.any { it.stage == "FLOOR_3D_OPENED" })
        assertTrue(events.any { it.stage == "FLOOR_3D_CLOSED" })
        assertFalse(events.any { it.description.contains("Atrium") })
    }

    @Test
    fun fl3d_05_glesUnavailableFallbackDisplaysSafelyWithoutCrash() {
        val floorId = runBlocking {
            mpRepo.createFloor(MemoryPalaceFloorDraft("Legacy Device Floor", levelIndex = 0)).getOrThrow().id
        }
        com.example.ui.memorypalace.Room3dGlSupport.glEs20SupportOverrideForTests = false

        setHostContent()
        composeRule.onNodeWithTag("mp_open_floor_3d_$floorId").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_3d_gles_unavailable").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_floor_3d_gles_unavailable").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_floor_3d_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_bottom_bar_container").fetchSemanticsNodes().isNotEmpty()
        }
    }

    // -------------------------------------------------------------------------
    // 2. MULTI-ROOM FLOOR GEOMETRY, DOORS/WINDOWS & ROTATED/ELEVATED PLACEMENT
    // -------------------------------------------------------------------------

    @Test
    fun fl3d_02_multiRoomCompositionTransformsWallsOpeningsCeilingsAndRotatedFurniture() {
        val floor = makeFloor("fl-main", "First Floor")
        val r1 = makeRoom("r1", "Lobby", floor.id, localXInches = 0.0, localYInches = 0.0, localZInches = 0.0, rotationDegrees = 0.0, sortOrder = 0)
        // r2 placed 12 ft east (144 in), 2 ft north offset (24 in), elevated 3 ft (36 in), rotated 90 deg clockwise!
        val r2 = makeRoom("r2", "Study", floor.id, localXInches = 144.0, localYInches = 24.0, localZInches = 36.0, rotationDegrees = 90.0, sortOrder = 1)

        val sofa1 = BlueprintFurnitureItem(
            id = "f-lobby-sofa",
            roomId = "r1",
            category = BlueprintFurnitureCategory.SOFA,
            cells = listOf(BlueprintGridPoint(2, 4), BlueprintGridPoint(3, 4)),
            createdAt = 1L,
            modifiedAt = 1L
        )
        // Table at local (2, 1) inside 8x6 Study rotated 90 deg around Study origin (12, 3, 2)
        // Local cell center = (2.5, 1.5) -> rotated 90 deg: wx = 12 - 1.5 = 10.5, wz = 2 + 2.5 = 4.5, wy = 3 + ..
        val table2 = BlueprintFurnitureItem(
            id = "f-study-table",
            roomId = "r2",
            category = BlueprintFurnitureCategory.TABLE,
            cells = listOf(BlueprintGridPoint(2, 1)),
            createdAt = 1L,
            modifiedAt = 1L,
            heightInches = 30.0
        )

        val bp1 = closedBoxBlueprint("r1", "Lobby", 12, 10, includeDoorOnEast = true, includeWindowOnNorth = true, furniture = listOf(sofa1))
        val bp2 = closedBoxBlueprint("r2", "Study", 8, 6, includeDoorOnEast = true, includeWindowOnNorth = true, furniture = listOf(table2))

        val conn = DoorConnection(
            id = "dc-1",
            openingAId = "door-r1",
            openingBId = "door-r2",
            createdAt = 1L,
            modifiedAt = 1L
        )

        val res = Floor3dSceneBuilder.buildFloorScene(
            floor = floor,
            roomInputs = listOf(Floor3dRoomInput(r1, bp1), Floor3dRoomInput(r2, bp2)),
            doorConnections = listOf(conn),
            cutawayPreview = false
        )
        assertTrue("Expected Ready result, got $res", res is Floor3dSceneResult.Ready)
        val ready = res as Floor3dSceneResult.Ready
        val scene = ready.scene

        assertEquals(2, ready.renderedRooms.size)
        assertTrue(ready.skippedRooms.isEmpty())
        assertEquals(1, ready.doorConnectionsCount)
        assertEquals(2, scene.placedRoomRegions.size)

        // Merged bounds cover r1 [0..12] x [0..10] and r2 [6..12] x [2..10] with height up to 3 + 8 = 11 ft.
        assertEquals(0f, scene.bounds.minX, 1e-3f)
        assertEquals(12f, scene.bounds.maxX, 1e-3f)
        assertEquals(0f, scene.bounds.minZ, 1e-3f)
        assertEquals(10f, scene.bounds.maxZ, 1e-3f)
        assertTrue(scene.bounds.maxY >= 11.0f - 1e-3f)

        // Elevated r2 adds a local raised floor quad in addition to the base ground quad (2 quads = 8 verts, 12 indices).
        assertEquals(8, scene.floorMesh.vertexCount)
        assertEquals(12, scene.floorMesh.indexCount)

        // Both rooms' windows and doors are rendered (4 openings total, 2 * 4 = 8 window rails = 192 verts).
        assertEquals(4, scene.openingGaps.size)
        assertEquals(4, scene.collisionGeometry.openingBarriers.size)
        assertEquals(2 * 4 * 24, scene.windowFrameMesh.vertexCount)
        assertEquals(8, scene.wallInfoById.size)
        assertFalse(scene.ceilingRoofMesh.isEmpty)

        // Transformed opening & furniture info retain owning room attribution and exact world coordinates.
        assertEquals("Lobby", scene.openingInfoById["door-r1"]?.roomName)
        assertEquals("Study", scene.openingInfoById["door-r2"]?.roomName)
        val transformedTable = scene.furnitureBoxes.single { it.furnitureId == "f-study-table" }
        assertEquals("r2", transformedTable.roomId)
        assertEquals(90f, transformedTable.rotationYDegrees, 1e-3f)
        assertEquals(10.5f, transformedTable.centerX, 1e-3f)
        assertEquals(4.5f, transformedTable.centerZ, 1e-3f)
        assertEquals(3.0f, transformedTable.minY, 1e-3f)
        assertEquals(5.5f, transformedTable.maxY, 1e-3f)

        // Cutaway mode lowers visible walls without modifying collision heights or source objects.
        val cutawayRes = Floor3dSceneBuilder.buildFloorScene(
            floor = floor,
            roomInputs = listOf(Floor3dRoomInput(r1, bp1), Floor3dRoomInput(r2, bp2)),
            cutawayPreview = true
        ) as Floor3dSceneResult.Ready
        assertTrue(cutawayRes.scene.wallHeightFeet < cutawayRes.scene.fullWallHeightFeet)
        assertEquals(
            scene.collisionGeometry.wallColliders.size,
            cutawayRes.scene.collisionGeometry.wallColliders.size
        )
        assertEquals(8.0f, scene.wallInfoById["w-r2-n"]!!.resolvedHeightFeet, 1e-3f)
        assertEquals(144.0, r2.localXInches!!, 1e-6)
        assertEquals(90.0, r2.rotationDegrees, 1e-6)
    }

    // -------------------------------------------------------------------------
    // 3. HONEST EMPTY / UNPLACED / MISSING BLUEPRINT / MIXED PARTIAL FLOORS
    // -------------------------------------------------------------------------

    @Test
    fun fl3d_03_emptyUnplacedAndMixedPartialFloorsBehaveHonestlyWithZeroDbWrites() {
        val (emptyFloor, unplacedRoom, bpUnplaced) = runBlocking {
            val emptyFloor = mpRepo.createFloor(MemoryPalaceFloorDraft("Empty Floor", levelIndex = 1)).getOrThrow()
            val emptyRes = Floor3dSceneBuilder.buildFloorScene(emptyFloor, emptyList())
            assertTrue(emptyRes is Floor3dSceneResult.EmptyOrInvalid)

            val unplacedRoom = mpRepo.createRoom(MemoryPalaceRoomDraft(floorId = emptyFloor.id, name = "Floating Room")).getOrThrow()
            blueprintRepo.ensureBlueprintForRoom(unplacedRoom.id, 10, 8).getOrThrow()
            val bpUnplaced = blueprintRepo.loadBlueprint(unplacedRoom.id).getOrThrow()
            val allUnplacedRes = Floor3dSceneBuilder.buildFloorScene(emptyFloor, listOf(Floor3dRoomInput(unplacedRoom, bpUnplaced)))
            assertTrue(allUnplacedRes is Floor3dSceneResult.EmptyOrInvalid)
            val unplacedInvalid = allUnplacedRes as Floor3dSceneResult.EmptyOrInvalid
            assertEquals(Floor3dRoomSkipReason.UNPLACED, unplacedInvalid.skippedRooms.single().reason)
            // Verify Floor 3D never auto-placed the unplaced room in DB.
            val reloadedUnplaced = mpRepo.getActiveRoomById(unplacedRoom.id)!!
            assertEquals(null, reloadedUnplaced.localXInches)
            assertEquals(null, reloadedUnplaced.localYInches)
            Triple(emptyFloor, unplacedRoom, bpUnplaced)
        }

        // UI empty state for unplaced floor shows clear explanation and returns via back button.
        setHostContent()
        composeRule.onNodeWithTag("mp_open_floor_3d_${emptyFloor.id}").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_floor_3d_empty_state").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("mp_floor_3d_empty_state").assertIsDisplayed()
        composeRule.onNodeWithTag("mp_floor_3d_empty_back_button").performClick()
        waitForUiCondition {
            composeRule.onAllNodesWithTag("mp_bottom_bar_container").fetchSemanticsNodes().isNotEmpty()
        }

        // Mixed floor: 1 placed valid + 1 unplaced + 1 placed empty-blueprint -> renders 1, reports 2 skipped.
        val placedEmpty = makeRoom("r-empty", "Blank Annex", emptyFloor.id, localXInches = 240.0, localYInches = 0.0)
        val validPlaced = makeRoom("r-ok", "Archive", emptyFloor.id, localXInches = 0.0, localYInches = 0.0)
        val mixedRes = Floor3dSceneBuilder.buildFloorScene(
            floor = emptyFloor,
            roomInputs = listOf(
                Floor3dRoomInput(validPlaced, closedBoxBlueprint("r-ok", "Archive", 10, 8)),
                Floor3dRoomInput(unplacedRoom, bpUnplaced),
                Floor3dRoomInput(placedEmpty, RoomBlueprint("r-empty", "Blank Annex", BlueprintRoomDimensions(8, 8), emptyList(), emptyList(), 1L, 1L))
            )
        )
        assertTrue(mixedRes is Floor3dSceneResult.Ready)
        val mixedReady = mixedRes as Floor3dSceneResult.Ready
        assertEquals(1, mixedReady.renderedRooms.size)
        assertEquals(2, mixedReady.skippedRooms.size)
        assertTrue(mixedReady.skippedRooms.any { it.roomId == unplacedRoom.id && it.reason == Floor3dRoomSkipReason.UNPLACED })
        assertTrue(mixedReady.skippedRooms.any { it.roomId == "r-empty" && it.reason == Floor3dRoomSkipReason.EMPTY_BLUEPRINT })
    }

    // -------------------------------------------------------------------------
    // 4. CAMERA SAFETY, ROTATED OBB FURNITURE COLLISION, DOOR PASSAGE & RAY-PICKING
    // -------------------------------------------------------------------------

    @Test
    fun fl3d_04_cameraCutawaySafetyRotatedObbCollisionAndPerRoomRayPicking() {
        val floor = makeFloor("fl-safe", "East Floor")
        // Place room at (10 ft, 0, 5 ft) rotated 45 degrees!
        // Include a 4x2 sofa at local (3..6, 4..5) and a passable doorway on East wall.
        val rA = makeRoom("rA", "Studio", floor.id, localXInches = 120.0, localYInches = 60.0, rotationDegrees = 45.0)
        val sofaA = BlueprintFurnitureItem(
            id = "sofaA",
            roomId = "rA",
            category = BlueprintFurnitureCategory.SOFA,
            cells = listOf(
                BlueprintGridPoint(3, 4),
                BlueprintGridPoint(4, 4),
                BlueprintGridPoint(5, 4)
            ),
            createdAt = 1L,
            modifiedAt = 1L
        )
        val bpA = closedBoxBlueprint("rA", "Studio", 12, 10, includeDoorOnEast = true, furniture = listOf(sofaA))

        // Second room placed unrotated adjacent at (-14 ft, 0 ft) with a passable east door bridging at x=-2..0
        val rB = makeRoom("rB", "Entry", floor.id, localXInches = -168.0, localYInches = 0.0, rotationDegrees = 0.0)
        val bpB = closedBoxBlueprint("rB", "Entry", 12, 10, includeDoorOnEast = true)

        val ready = Floor3dSceneBuilder.buildFloorScene(
            floor = floor,
            roomInputs = listOf(Floor3dRoomInput(rA, bpA), Floor3dRoomInput(rB, bpB))
        ) as Floor3dSceneResult.Ready
        val scene = ready.scene

        // Overview-only Floor 3D camera strictly rejects First-Person switching & snapshot restoration.
        val cam = Room3dCamera(scene.bounds, scene.collisionGeometry, allowFirstPerson = false)
        cam.fitToViewport(720, 1280)
        assertEquals(Room3dCamera.CameraMode.ELEVATED_EXTERIOR, cam.currentMode)
        assertFalse(cam.setViewMode(Room3dCamera.CameraViewMode.FIRST_PERSON))
        assertEquals(Room3dCamera.CameraViewMode.OVERVIEW, cam.viewMode)
        cam.restoreSnapshot(
            cam.snapshot().copy(
                viewMode = Room3dCamera.CameraViewMode.FIRST_PERSON,
                hasFirstPersonState = true
            )
        )
        assertEquals(Room3dCamera.CameraViewMode.OVERVIEW, cam.viewMode)

        repeat(16) {
            cam.orbit(deltaXPx = 65f, deltaYPx = if (it % 2 == 0) -15f else 10f)
            cam.pan(deltaXPx = 40f, deltaYPx = -25f, viewportHeightPx = 1280)
            val eye = cam.computeEyePosition()
            assertTrue(eye.x.isFinite() && eye.y.isFinite() && eye.z.isFinite())
            assertTrue(eye.y >= Room3dCamera.MIN_EYE_HEIGHT_FEET)
        }

        // Reset camera restores elevated framing cleanly
        cam.fitToViewport(720, 1280)
        assertEquals(Room3dCamera.INITIAL_PITCH_DEGREES, cam.pitchDegrees, 1e-3f)

        // Rotated OBB furniture collider continues blocking when a camera permits First-Person mode.
        val fpCapableCam = Room3dCamera(scene.bounds, scene.collisionGeometry, allowFirstPerson = true)
        assertTrue(fpCapableCam.setViewMode(Room3dCamera.CameraViewMode.FIRST_PERSON))
        val sofaBox = scene.furnitureBoxes.first { it.cellX == 4 && it.cellY == 4 }
        // Place camera 1.8 ft outside the rotated sofa center along its local -Z normal and walk toward it.
        val rad45 = Math.toRadians(45.0)
        val cos45 = kotlin.math.cos(rad45).toFloat()
        val sin45 = kotlin.math.sin(rad45).toFloat()
        val normalX = -sin45
        val normalZ = cos45
        val startX = sofaBox.centerX - normalX * 1.8f
        val startZ = sofaBox.centerZ - normalZ * 1.8f
        // Yaw pointing toward +normal direction: forward = (-sin(yaw), -cos(yaw)) = (normalX, normalZ) -> yaw = -atan2(normalX, -normalZ) = +135 deg
        val snapToSofa = fpCapableCam.snapshot().copy(
            hasFirstPersonState = true,
            fpEyeX = startX,
            fpEyeY = Room3dDisplayDefaults.FIRST_PERSON_EYE_HEIGHT_FEET,
            fpEyeZ = startZ,
            fpYawDegrees = 135f,
            fpPitchDegrees = 0f
        )
        fpCapableCam.restoreSnapshot(snapToSofa)
        repeat(8) { fpCapableCam.moveFirstPerson(forwardFeet = 0.5f, rightFeet = 0f) }
        val distToSofaCenter = sqrt(
            (fpCapableCam.fpEyeX - sofaBox.centerX) * (fpCapableCam.fpEyeX - sofaBox.centerX) +
                (fpCapableCam.fpEyeZ - sofaBox.centerZ) * (fpCapableCam.fpEyeZ - sofaBox.centerZ)
        )
        assertTrue(
            "Camera must stay outside 45°-rotated sofa collider (dist=$distToSofaCenter)",
            distToSofaCenter >= 0.5f + Room3dCamera.FP_BODY_CLEARANCE_FEET - 0.1f
        )

        // Ray-picking attributes rotated sofa to Studio (rA) and unrotated floor tap to Entry (rB)
        val hitSofa = Room3dSpatialMath.pickElementAlongRay(
            ray = Room3dRay(sofaBox.centerX, 12f, sofaBox.centerZ, 0f, -1f, 0f),
            scene = scene,
            cutawayPreview = false,
            showCeilingRoof = false
        )
        assertEquals(SpatialElementType.FURNITURE, hitSofa?.elementType)
        assertEquals("sofaA", hitSofa?.elementId)
        assertEquals("rA", scene.furnitureInfoById["sofaA"]?.roomId)

        val hitEntryFloor = Room3dSpatialMath.pickElementAlongRay(
            ray = Room3dRay(-8.0f, 6f, 5.0f, 0f, -1f, 0f),
            scene = scene,
            cutawayPreview = false,
            showCeilingRoof = false
        )
        assertEquals(SpatialElementType.ROOM, hitEntryFloor?.elementType)
        assertEquals("rB", hitEntryFloor?.elementId)

        // Regression check: Single-room Room3dSceneBuilder remains independent and unaffected.
        val singleRes = Room3dSceneBuilder.buildScene(bpB, cutawayPreview = false)
        assertTrue(singleRes is Room3dSceneResult.Ready)
        val singleScene = (singleRes as Room3dSceneResult.Ready).scene
        assertTrue(singleScene.placedRoomRegions.isEmpty())
        assertEquals(0f, singleScene.bounds.minX, 1e-4f)
        assertEquals(12f, singleScene.bounds.maxX, 1e-4f)
    }
}
