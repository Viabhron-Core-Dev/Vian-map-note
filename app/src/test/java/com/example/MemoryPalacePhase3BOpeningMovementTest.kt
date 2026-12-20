package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.memorypalace.BlueprintDoorOpening
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationResult
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWindowOpening
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.RoomBlueprint
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.memorypalace.RoomBlueprintEditorScreen
import com.example.ui.memorypalace.RoomBlueprintUiState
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
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryPalacePhase3BOpeningMovementTest {

    val composeRule = createComposeRule()

    private val dbCleanupRule = object : ExternalResource() {
        override fun after() {
            if (::db.isInitialized) {
                runCatching { db.close() }
            }
            extraDbs.forEach { runCatching { it.close() } }
            extraDbs.clear()
            tempDbFiles.forEach { file ->
                runCatching { file.delete() }
                runCatching { File("${file.path}-wal").delete() }
                runCatching { File("${file.path}-shm").delete() }
                runCatching { File("${file.path}-journal").delete() }
            }
            tempDbFiles.clear()
        }
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(dbCleanupRule).around(composeRule)

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: MemoryPalaceBlueprintRepository
    private val extraDbs = mutableListOf<AppDatabase>()
    private val tempDbFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        DiagnosticRepository.clear(logNotice = false)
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
        // Handled by dbCleanupRule outside composeRule so Compose disposes before Room closes.
    }

    private fun awaitCondition(
        timeoutMs: Long = 5_000L,
        label: String = "condition",
        details: (() -> String)? = null,
        condition: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val mainLooperShadow = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            mainLooperShadow.idle()
            if (condition()) return
            Thread.sleep(15)
        }
        mainLooperShadow.idle()
        val extra = details?.let { " | state=${it()}" } ?: ""
        assertTrue("Condition [$label] was not satisfied within ${timeoutMs}ms$extra", condition())
    }

    private fun formatViewportDiagnostics(vm: RoomBlueprintViewModel, density: Density): String {
        val s = vm.uiState.value
        val dims = s.blueprint?.dimensions
        val canvasNode = runCatching { composeRule.onNodeWithTag("blueprint_canvas").fetchSemanticsNode() }.getOrNull()
        val sizeStr = canvasNode?.let { "${it.size.width}x${it.size.height}" } ?: "n/a"
        val ppu = if (canvasNode != null && dims != null) {
            MemoryPalaceBlueprintGeometry.computeViewportTransform(
                canvasWidthPx = canvasNode.size.width.toFloat().coerceAtLeast(1f),
                canvasHeightPx = canvasNode.size.height.toFloat().coerceAtLeast(1f),
                canvasPaddingPx = with(density) { 36.dp.toPx() },
                dimensions = dims,
                viewportZoom = s.viewportZoom,
                viewportPanX = s.viewportPanX,
                viewportPanY = s.viewportPanY
            ).pixelsPerGridUnit
        } else {
            -1f
        }
        val openings = s.blueprint?.openings?.joinToString(",") { "${it.type.storageKey}@${it.offsetInches}(w=${it.widthInches})" } ?: "none"
        return "canvas=$sizeStr,ppu=$ppu,zoom=${s.viewportZoom},pan=(${s.viewportPanX},${s.viewportPanY})," +
            "sel=${s.selectedOpeningId},preview=${s.openingDragPreview?.candidateOffsetInches}," +
            "saving=${s.isSaving},openings=[$openings],err=${s.errorMessage}"
    }

    private fun canvasOffsetForWorld(
        worldX: Double,
        worldY: Double,
        uiState: RoomBlueprintUiState,
        density: Density
    ): Offset {
        val canvasNode = composeRule.onNodeWithTag("blueprint_canvas").fetchSemanticsNode()
        val canvasWidthPx = canvasNode.size.width.toFloat().coerceAtLeast(1f)
        val canvasHeightPx = canvasNode.size.height.toFloat().coerceAtLeast(1f)
        val canvasPaddingPx = with(density) { 36.dp.toPx() }
        val dims = uiState.blueprint!!.dimensions
        val transform = MemoryPalaceBlueprintGeometry.computeViewportTransform(
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
            canvasPaddingPx = canvasPaddingPx,
            dimensions = dims,
            viewportZoom = uiState.viewportZoom,
            viewportPanX = uiState.viewportPanX,
            viewportPanY = uiState.viewportPanY
        )
        val (sx, sy) = MemoryPalaceBlueprintGeometry.worldToScreen(worldX, worldY, transform)
        return Offset(sx, sy)
    }

    @Test
    fun mp3b1_01_geometrySnappingBoundariesDiagonalWallAndSiblingValidation() {
        // 1. Whole-inch deterministic snapping
        assertEquals(0, MemoryPalaceBlueprintGeometry.snapOffsetToWholeInches(0.0))
        assertEquals(0, MemoryPalaceBlueprintGeometry.snapOffsetToWholeInches(0.49))
        assertEquals(1, MemoryPalaceBlueprintGeometry.snapOffsetToWholeInches(0.5))
        assertEquals(12, MemoryPalaceBlueprintGeometry.snapOffsetToWholeInches(11.6))
        assertEquals(-1, MemoryPalaceBlueprintGeometry.snapOffsetToWholeInches(-0.6))

        val horizontalWall = BlueprintWall(
            id = "w_h",
            roomId = "r1",
            start = BlueprintGridPoint(1, 5),
            end = BlueprintGridPoint(11, 5), // 10 ft = 120 in
            createdAt = 1L,
            modifiedAt = 1L
        )
        val verticalWall = BlueprintWall(
            id = "w_v",
            roomId = "r1",
            start = BlueprintGridPoint(2, 1),
            end = BlueprintGridPoint(2, 9), // 8 ft = 96 in
            createdAt = 1L,
            modifiedAt = 1L
        )
        val diagonalWall = BlueprintWall(
            id = "w_d",
            roomId = "r1",
            start = BlueprintGridPoint(0, 0),
            end = BlueprintGridPoint(3, 4), // 3-4-5 = 5 ft = 60 in
            createdAt = 1L,
            modifiedAt = 1L
        )

        // 2. Unclamped wall projection detects past-start and past-end instead of silently clamping
        assertTrue(MemoryPalaceBlueprintGeometry.projectPointOntoWallInchesUnclamped(0.0, 5.0, horizontalWall) < 0.0)
        assertTrue(MemoryPalaceBlueprintGeometry.projectPointOntoWallInchesUnclamped(12.0, 5.0, horizontalWall) > horizontalWall.lengthInches)

        // Orthogonal pointer motion projects strictly onto the owning diagonal wall's axis
        val startDiagProj = MemoryPalaceBlueprintGeometry.projectPointOntoWallInchesUnclamped(0.6, 0.8, diagonalWall)
        val offAxisDiagProj = MemoryPalaceBlueprintGeometry.projectPointOntoWallInchesUnclamped(1.8 + 1.6, 2.4 - 1.2, diagonalWall)
        assertEquals(12.0, startDiagProj, 1e-6)
        assertEquals(36.0, offAxisDiagProj, 1e-6)
        assertEquals(
            36,
            MemoryPalaceBlueprintGeometry.computeMovedOpeningOffsetInches(
                initialOffsetInches = 12,
                dragStartProjectionInches = startDiagProj,
                currentProjectionInches = offAxisDiagProj
            )
        )

        // 3. Valid moves including exact flush 0 and maxLen - width boundaries
        val door = BlueprintDoorOpening("d1", "w_h", offsetInches = 12, widthInches = 24, createdAt = 1L, modifiedAt = 1L)
        val siblingWindow = BlueprintWindowOpening("win1", "w_h", offsetInches = 72, widthInches = 36, createdAt = 1L, modifiedAt = 1L)
        val vertWindow = BlueprintWindowOpening("win_v", "w_v", offsetInches = 12, widthInches = 36, createdAt = 1L, modifiedAt = 1L)
        val diagDoor = BlueprintDoorOpening("d_diag", "w_d", offsetInches = 12, widthInches = 24, createdAt = 1L, modifiedAt = 1L)

        assertTrue(MemoryPalaceBlueprintGeometry.validateOpeningMove(horizontalWall, door, 0, listOf(door, siblingWindow)).isValid)
        assertTrue(MemoryPalaceBlueprintGeometry.validateOpeningMove(horizontalWall, door, 48, listOf(door, siblingWindow)).isValid)
        assertTrue(MemoryPalaceBlueprintGeometry.validateOpeningMove(verticalWall, vertWindow, 60, listOf(vertWindow)).isValid)
        assertTrue(MemoryPalaceBlueprintGeometry.validateOpeningMove(diagonalWall, diagDoor, 36, listOf(diagDoor)).isValid)

        // 4. Rejections: past start, past end, sibling overlap, wrong wall, insufficient wall length
        val pastStart = MemoryPalaceBlueprintGeometry.validateOpeningMove(
            horizontalWall, door, -1, listOf(door, siblingWindow)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS, pastStart.code)

        val pastEnd = MemoryPalaceBlueprintGeometry.validateOpeningMove(
            diagonalWall, diagDoor, 37, listOf(diagDoor)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS, pastEnd.code)

        val siblingOverlap = MemoryPalaceBlueprintGeometry.validateOpeningMove(
            horizontalWall, door, 49, listOf(door, siblingWindow)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.OVERLAPPING_OPENING, siblingOverlap.code)

        val wrongWall = MemoryPalaceBlueprintGeometry.validateOpeningMove(
            verticalWall, door, 12, listOf(vertWindow)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.WALL_NOT_FOUND, wrongWall.code)

        val shortWall = BlueprintWall("w_short", "r1", BlueprintGridPoint(0, 0), BlueprintGridPoint(1, 0), createdAt = 1L, modifiedAt = 1L)
        val shortDoor = BlueprintDoorOpening("d_short", "w_short", offsetInches = 0, widthInches = 24, createdAt = 1L, modifiedAt = 1L)
        val tooShort = MemoryPalaceBlueprintGeometry.validateOpeningMove(
            shortWall, shortDoor, 0, listOf(shortDoor)
        ) as BlueprintValidationResult.Invalid
        assertEquals(BlueprintValidationErrorCode.INVALID_OPENING_BOUNDS, tooShort.code)

        // 5. Drag start gate only triggers when touching the CURRENTLY selected opening
        val bp = RoomBlueprint(
            roomId = "r1",
            roomName = "Lab",
            dimensions = BlueprintRoomDimensions(12, 10),
            walls = listOf(horizontalWall),
            openings = listOf(door, siblingWindow),
            createdAt = 1L,
            modifiedAt = 1L
        )
        assertTrue(MemoryPalaceBlueprintGeometry.canStartDraggingSelectedOpening(2.0, 5.0, bp, door.id, 0.5))
        assertFalse(MemoryPalaceBlueprintGeometry.canStartDraggingSelectedOpening(2.0, 2.0, bp, door.id, 0.5))
        assertFalse(MemoryPalaceBlueprintGeometry.canStartDraggingSelectedOpening(8.5, 5.0, bp, door.id, 0.5))
        assertFalse(MemoryPalaceBlueprintGeometry.canStartDraggingSelectedOpening(2.0, 5.0, bp, null, 0.5))

        // 6. Canvas hit threshold stays bounded across high zoom and compact/zoomed-out viewports
        assertEquals(0.45, MemoryPalaceBlueprintGeometry.computeCanvasHitThresholdGridUnits(26f, 80f), 1e-6)
        assertEquals(26.0 / 35.0, MemoryPalaceBlueprintGeometry.computeCanvasHitThresholdGridUnits(26f, 35f), 1e-6)
        val lowScaleThreshold = MemoryPalaceBlueprintGeometry.computeCanvasHitThresholdGridUnits(26f, 6f)
        assertEquals(0.95, lowScaleThreshold, 1e-6)
        assertFalse(MemoryPalaceBlueprintGeometry.canStartDraggingSelectedOpening(6.0, 2.0, bp, door.id, lowScaleThreshold))
        assertTrue(MemoryPalaceBlueprintGeometry.canStartDraggingSelectedOpening(2.0, 5.0, bp, door.id, lowScaleThreshold))
    }

    @Test
    fun mp3b1_02_composeSelectAndDragOpeningMovesWithoutPanningAndPreservesPanPinchArbitration() = runBlocking {
        val room = repository.createRoomWithBlueprint("Gallery", 12, 10).getOrThrow()
        val wall = repository.addWall(room.roomId, BlueprintGridPoint(1, 5), BlueprintGridPoint(11, 5)).getOrThrow()
        val door = repository.addOpening(wall.id, BlueprintOpeningType.DOOR, offsetInches = 12, widthInches = 24).getOrThrow()
        val window = repository.addOpening(wall.id, BlueprintOpeningType.WINDOW, offsetInches = 72, widthInches = 36).getOrThrow()

        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition { vm.uiState.value.blueprint?.openings?.size == 2 }

        lateinit var canvasDensity: Density
        composeRule.setContent {
            canvasDensity = LocalDensity.current
            MyApplicationTheme {
                RoomBlueprintEditorScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Step 1: Tap Door at (3.0, 5.0) to select it
        val doorTapOffset = canvasOffsetForWorld(3.0, 5.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, doorTapOffset)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "select_door_tap", details = { formatViewportDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.selectedOpeningId == door.id
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_selected_opening_summary")
            .assertTextContains("Door · Width 24 in (2 tiles) · Offset 12 in", substring = true)

        // Step 2: Drag selected Door rightward by +24 in (from center 3.0 to 5.0 -> offset 12 -> 36 in)
        val doorStart = canvasOffsetForWorld(3.0, 5.0, vm.uiState.value, canvasDensity)
        val doorMid = canvasOffsetForWorld(4.0, 5.0, vm.uiState.value, canvasDensity)
        val doorEnd = canvasOffsetForWorld(5.0, 5.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, doorStart)
            advanceEventTime(16L)
            moveTo(0, doorMid)
            advanceEventTime(16L)
            moveTo(0, doorEnd)
            advanceEventTime(16L)
            up(0)
        }

        awaitCondition(label = "drag_door_to_36in", details = { formatViewportDiagnostics(vm, canvasDensity) }) {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.openingById(door.id)?.offsetInches == 36
        }
        composeRule.waitForIdle()
        val movedDoor = vm.uiState.value.blueprint!!.openingById(door.id)!!
        assertEquals(36, movedDoor.offsetInches)
        assertEquals(24, movedDoor.widthInches)
        assertEquals(wall.id, movedDoor.wallId)
        assertEquals(0f, vm.uiState.value.viewportPanX, 1e-3f)
        assertEquals(0f, vm.uiState.value.viewportPanY, 1e-3f)
        assertNull(vm.uiState.value.openingDragPreview)
        composeRule.onNodeWithTag("blueprint_selected_opening_summary")
            .assertTextContains("Offset 36 in", substring = true)

        // Step 3: While Door is still selected, dragging empty canvas pans viewport without moving Door
        val panStart = canvasOffsetForWorld(6.0, 2.0, vm.uiState.value, canvasDensity)
        val panEnd = canvasOffsetForWorld(7.5, 3.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, panStart)
            advanceEventTime(16L)
            moveTo(0, panEnd)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "pan_empty_canvas_with_door_selected", details = { formatViewportDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.viewportPanX > 5f
        }
        assertEquals(36, vm.uiState.value.blueprint!!.openingById(door.id)!!.offsetInches)

        // Step 4: Reset viewport, select Window (8.5, 5.0), and drag Window leftward by -12 in (72 -> 60)
        composeRule.runOnIdle { vm.resetViewport() }
        composeRule.waitForIdle()
        val winTap = canvasOffsetForWorld(8.5, 5.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, winTap)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "select_window_tap", details = { formatViewportDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.selectedOpeningId == window.id
        }
        composeRule.waitForIdle()

        // Dragging unselected Door while Window is selected pans canvas instead of moving Door or Window
        val unselectedDoorDragStart = canvasOffsetForWorld(5.0, 5.0, vm.uiState.value, canvasDensity)
        val unselectedDoorDragMid = canvasOffsetForWorld(6.0, 5.5, vm.uiState.value, canvasDensity)
        val unselectedDoorDragEnd = canvasOffsetForWorld(7.0, 6.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, unselectedDoorDragStart)
            advanceEventTime(16L)
            moveTo(0, unselectedDoorDragMid)
            advanceEventTime(16L)
            moveTo(0, unselectedDoorDragEnd)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "pan_on_unselected_door", details = { formatViewportDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.viewportPanX > 5f
        }
        assertEquals(36, vm.uiState.value.blueprint!!.openingById(door.id)!!.offsetInches)
        assertEquals(72, vm.uiState.value.blueprint!!.openingById(window.id)!!.offsetInches)

        // Reset viewport and verify Window drag + pinch cancellation arbitration
        composeRule.runOnIdle { vm.resetViewport() }
        composeRule.waitForIdle()
        val winStart = canvasOffsetForWorld(8.5, 5.0, vm.uiState.value, canvasDensity)
        val winEnd = canvasOffsetForWorld(7.5, 5.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, winStart)
            advanceEventTime(16L)
            moveTo(0, winEnd)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition(label = "drag_window_to_60in", details = { formatViewportDiagnostics(vm, canvasDensity) }) {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.openingById(window.id)?.offsetInches == 60
        }

        // Two-finger pinch cancels active drag if second finger lands and zooms viewport without moving Window
        val f0Start = canvasOffsetForWorld(7.5, 5.0, vm.uiState.value, canvasDensity)
        val f0Step = canvasOffsetForWorld(6.5, 5.0, vm.uiState.value, canvasDensity)
        val f1Start = canvasOffsetForWorld(9.0, 3.0, vm.uiState.value, canvasDensity)
        val f0PinchEnd = canvasOffsetForWorld(5.0, 5.0, vm.uiState.value, canvasDensity)
        val f1PinchEnd = canvasOffsetForWorld(10.5, 3.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, f0Start)
            advanceEventTime(16L)
            moveTo(0, f0Step)
            advanceEventTime(16L)
            down(1, f1Start)
            advanceEventTime(16L)
            moveTo(0, f0PinchEnd)
            moveTo(1, f1PinchEnd)
            advanceEventTime(16L)
            up(0)
            up(1)
        }
        awaitCondition(label = "pinch_zoom_after_opening_drag", details = { formatViewportDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.viewportZoom > 1.05f
        }
        assertNull(vm.uiState.value.openingDragPreview)
        assertEquals(60, vm.uiState.value.blueprint!!.openingById(window.id)!!.offsetInches)
    }

    @Test
    fun mp3b1_03_invalidDragRejectionRestoresValidPositionWithoutUndoAndPreservesWallDrawing() = runBlocking {
        val room = repository.createRoomWithBlueprint("Atrium", 12, 10).getOrThrow()
        val wall = repository.addWall(room.roomId, BlueprintGridPoint(1, 5), BlueprintGridPoint(11, 5)).getOrThrow()
        val door = repository.addOpening(wall.id, BlueprintOpeningType.DOOR, offsetInches = 24, widthInches = 24).getOrThrow()
        repository.addOpening(wall.id, BlueprintOpeningType.WINDOW, offsetInches = 72, widthInches = 36).getOrThrow()

        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition { vm.uiState.value.blueprint?.openings?.size == 2 }

        lateinit var canvasDensity: Density
        composeRule.setContent {
            canvasDensity = LocalDensity.current
            MyApplicationTheme {
                RoomBlueprintEditorScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }
        composeRule.runOnIdle { vm.selectOpening(door.id) }
        composeRule.waitForIdle()
        assertFalse(vm.uiState.value.canUndo)

        // Attempt invalid drag overlapping sibling Window (door center 4.0 -> 7.0 = +36 in => offset 60 in overlaps 72..108)
        val overlapStart = canvasOffsetForWorld(4.0, 5.0, vm.uiState.value, canvasDensity)
        val overlapEnd = canvasOffsetForWorld(7.0, 5.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, overlapStart)
            advanceEventTime(16L)
            moveTo(0, overlapEnd)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition { vm.uiState.value.errorMessage != null }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_error_banner").assertIsDisplayed()
        assertNull(vm.uiState.value.openingDragPreview)
        assertEquals(24, vm.uiState.value.blueprint!!.openingById(door.id)!!.offsetInches)
        assertEquals(24, repository.loadBlueprint(room.roomId).getOrThrow().openingById(door.id)!!.offsetInches)
        assertFalse(vm.uiState.value.canUndo)

        // Attempt invalid drag past wall start (door center 4.0 -> 0.5 = -42 in => offset -18 in)
        composeRule.runOnIdle { vm.dismissError() }
        val pastStartStart = canvasOffsetForWorld(4.0, 5.0, vm.uiState.value, canvasDensity)
        val pastStartEnd = canvasOffsetForWorld(0.5, 5.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, pastStartStart)
            advanceEventTime(16L)
            moveTo(0, pastStartEnd)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition { vm.uiState.value.errorMessage != null }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_error_banner").assertIsDisplayed()
        assertEquals(24, vm.uiState.value.blueprint!!.openingById(door.id)!!.offsetInches)
        assertEquals(24, repository.loadBlueprint(room.roomId).getOrThrow().openingById(door.id)!!.offsetInches)
        assertFalse(vm.uiState.value.canUndo)

        // Existing Wall two-tap and drag-to-draw modes remain unaffected
        composeRule.onNodeWithTag("blueprint_tool_wall").performClick()
        composeRule.waitForIdle()
        val tapWallStart = canvasOffsetForWorld(1.0, 2.0, vm.uiState.value, canvasDensity)
        val tapWallEnd = canvasOffsetForWorld(6.0, 2.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, tapWallStart)
            advanceEventTime(16L)
            up(0)
        }
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, tapWallEnd)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.walls?.size == 2 }

        val dragWallStart = canvasOffsetForWorld(6.0, 2.0, vm.uiState.value, canvasDensity)
        val dragWallEnd = canvasOffsetForWorld(6.0, 4.0, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, dragWallStart)
            advanceEventTime(16L)
            moveTo(0, dragWallEnd)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.walls?.size == 3 }
    }

    @Test
    fun mp3b1_04_openingMovePersistsAcrossDatabaseReopenAndCreatesSingleUndoRedoStep() = runBlocking {
        val dbName = "mp_phase3b1_persist_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()
        tempDbFiles.add(dbFile)

        val diskDb1 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
            .also { extraDbs.add(it) }
        val repo1 = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = diskDb1.memoryPalaceDao(),
            blueprintDao = diskDb1.memoryPalaceBlueprintDao(),
            clock = { 200_000L }
        )

        val room = repo1.createRoomWithBlueprint("Conservatory", 10, 10).getOrThrow()
        val wall = repo1.addWall(room.roomId, BlueprintGridPoint(2, 1), BlueprintGridPoint(2, 9)).getOrThrow() // 96 in
        val window = repo1.addOpening(wall.id, BlueprintOpeningType.WINDOW, offsetInches = 12, widthInches = 36).getOrThrow()

        val vm = RoomBlueprintViewModel(repo1, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition { vm.uiState.value.blueprint?.openings?.size == 1 }

        lateinit var canvasDensity: Density
        composeRule.setContent {
            canvasDensity = LocalDensity.current
            MyApplicationTheme {
                RoomBlueprintEditorScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }

        // Select vertical Window (center = 12 + 18 = 30 in = 2.5 grid units from y=1 -> world (2.0, 3.5))
        val winTap = canvasOffsetForWorld(2.0, 3.5, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, winTap)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition { vm.uiState.value.selectedOpeningId == window.id }
        composeRule.waitForIdle()

        // Multi-step drag along vertical wall down +24 in (worldY 3.5 -> 4.3 -> 4.9 -> 5.5) -> offset 12 -> 36 in
        val p0 = canvasOffsetForWorld(2.0, 3.5, vm.uiState.value, canvasDensity)
        val p1 = canvasOffsetForWorld(2.0, 4.3, vm.uiState.value, canvasDensity)
        val p2 = canvasOffsetForWorld(2.0, 4.9, vm.uiState.value, canvasDensity)
        val p3 = canvasOffsetForWorld(2.0, 5.5, vm.uiState.value, canvasDensity)
        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, p0)
            advanceEventTime(16L)
            moveTo(0, p1)
            advanceEventTime(16L)
            moveTo(0, p2)
            advanceEventTime(16L)
            moveTo(0, p3)
            advanceEventTime(16L)
            up(0)
        }
        awaitCondition {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.openingById(window.id)?.offsetInches == 36
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_action_undo").assertIsEnabled()

        // Exactly ONE logical undo step restores original offset 12 in and empties Undo stack
        composeRule.onNodeWithTag("blueprint_action_undo").performClick()
        awaitCondition {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.openingById(window.id)?.offsetInches == 12
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_action_undo").assertIsNotEnabled()
        composeRule.onNodeWithTag("blueprint_action_redo").assertIsEnabled()
        assertEquals(12, repo1.loadBlueprint(room.roomId).getOrThrow().openingById(window.id)!!.offsetInches)

        // Single Redo restores offset 36 in
        composeRule.onNodeWithTag("blueprint_action_redo").performClick()
        awaitCondition {
            !vm.uiState.value.isSaving &&
                vm.uiState.value.blueprint?.openingById(window.id)?.offsetInches == 36
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("blueprint_action_undo").assertIsEnabled()
        composeRule.onNodeWithTag("blueprint_action_redo").assertIsNotEnabled()

        // Close and reopen Room database from disk to verify persisted coordinates, type, width, and wall attachment
        diskDb1.close()
        extraDbs.remove(diskDb1)

        val diskDb2 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
            .also { extraDbs.add(it) }
        val repo2 = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = diskDb2.memoryPalaceDao(),
            blueprintDao = diskDb2.memoryPalaceBlueprintDao(),
            clock = { 201_000L }
        )
        val reloaded = repo2.loadBlueprint(room.roomId).getOrThrow()
        val persistedWindow = reloaded.openingById(window.id)
        assertNotNull(persistedWindow)
        assertEquals(BlueprintOpeningType.WINDOW, persistedWindow!!.type)
        assertEquals(wall.id, persistedWindow.wallId)
        assertEquals(36, persistedWindow.offsetInches)
        assertEquals(36, persistedWindow.widthInches)

        val stages = DiagnosticRepository.getSnapshot().mapNotNull { it.stage }.toSet()
        assertTrue(stages.contains("OPENING_MOVED"))
        assertTrue(stages.contains("BLUEPRINT_UNDO"))
        assertTrue(stages.contains("BLUEPRINT_REDO"))
        assertTrue(stages.contains("BLUEPRINT_SAVE_SUCCESS"))
    }

    @Test
    fun mp3b1_05_activeOpeningDragTransitionsToTwoFingerPinchAndPanWithoutCommittingMove() = runBlocking {
        val room = repository.createRoomWithBlueprint("PinchLab", 12, 10).getOrThrow()
        val wall = repository.addWall(room.roomId, BlueprintGridPoint(1, 5), BlueprintGridPoint(11, 5)).getOrThrow()
        repository.addOpening(wall.id, BlueprintOpeningType.DOOR, offsetInches = 12, widthInches = 24).getOrThrow()
        val window = repository.addOpening(wall.id, BlueprintOpeningType.WINDOW, offsetInches = 72, widthInches = 36).getOrThrow()

        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition(label = "load_pinchlab_room") { vm.uiState.value.blueprint?.openings?.size == 2 }

        lateinit var canvasDensity: Density
        composeRule.setContent {
            canvasDensity = LocalDensity.current
            MyApplicationTheme {
                RoomBlueprintEditorScreen(
                    viewModel = vm,
                    onNavigateBack = {}
                )
            }
        }
        composeRule.runOnIdle { vm.selectOpening(window.id) }
        composeRule.waitForIdle()
        assertFalse(vm.uiState.value.canUndo)

        // Start a real one-finger opening drag, verify preview is active, then drop second finger and spread+pan
        val f0Start = canvasOffsetForWorld(8.5, 5.0, vm.uiState.value, canvasDensity)
        val f0Step = canvasOffsetForWorld(7.25, 5.0, vm.uiState.value, canvasDensity)
        val f1Start = canvasOffsetForWorld(9.5, 3.0, vm.uiState.value, canvasDensity)
        val f0End = canvasOffsetForWorld(5.0, 5.0, vm.uiState.value, canvasDensity)
        val f1End = canvasOffsetForWorld(11.0, 2.5, vm.uiState.value, canvasDensity)

        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, f0Start)
            advanceEventTime(16L)
            moveTo(0, f0Step)
            advanceEventTime(16L)
            assertNotNull(
                "Expected active OPENING_DRAG preview before second finger lands | sel=${vm.uiState.value.selectedOpeningId}, zoom=${vm.uiState.value.viewportZoom}, pan=(${vm.uiState.value.viewportPanX},${vm.uiState.value.viewportPanY})",
                vm.uiState.value.openingDragPreview
            )
            down(1, f1Start)
            advanceEventTime(16L)
            assertNull(
                "Second finger must cancel active OPENING_DRAG preview | preview=${vm.uiState.value.openingDragPreview?.candidateOffsetInches}, zoom=${vm.uiState.value.viewportZoom}, pan=(${vm.uiState.value.viewportPanX},${vm.uiState.value.viewportPanY})",
                vm.uiState.value.openingDragPreview
            )
            updatePointerTo(0, f0End)
            updatePointerTo(1, f1End)
            move()
            advanceEventTime(16L)
            up(0)
            up(1)
        }

        awaitCondition(label = "simultaneous_pinch_and_pan", details = { formatViewportDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.viewportZoom > 1.2f &&
                (kotlin.math.abs(vm.uiState.value.viewportPanX) > 1f || kotlin.math.abs(vm.uiState.value.viewportPanY) > 1f)
        }
        assertNull(vm.uiState.value.openingDragPreview)
        assertEquals(72, vm.uiState.value.blueprint!!.openingById(window.id)!!.offsetInches)
        assertEquals(72, repository.loadBlueprint(room.roomId).getOrThrow().openingById(window.id)!!.offsetInches)
        assertFalse(vm.uiState.value.canUndo)

        // Reset viewport and verify back-to-back sequential multi-touch moves compound zoom without overwriting prior delta
        composeRule.runOnIdle { vm.resetViewport() }
        composeRule.waitForIdle()
        val s0Start = canvasOffsetForWorld(5.0, 5.0, vm.uiState.value, canvasDensity)
        val s1Start = canvasOffsetForWorld(7.0, 5.0, vm.uiState.value, canvasDensity)
        val s0End = canvasOffsetForWorld(4.0, 5.0, vm.uiState.value, canvasDensity)
        val s1End = canvasOffsetForWorld(8.0, 5.0, vm.uiState.value, canvasDensity)

        composeRule.onNodeWithTag("blueprint_canvas").performTouchInput {
            down(0, s0Start)
            advanceEventTime(16L)
            down(1, s1Start)
            advanceEventTime(16L)
            moveTo(0, s0End)
            moveTo(1, s1End)
            advanceEventTime(16L)
            up(0)
            up(1)
        }

        awaitCondition(label = "sequential_pinch_compounds_zoom", details = { formatViewportDiagnostics(vm, canvasDensity) }) {
            vm.uiState.value.viewportZoom >= 1.8f
        }
        assertNull(vm.uiState.value.openingDragPreview)
        assertEquals(72, vm.uiState.value.blueprint!!.openingById(window.id)!!.offsetInches)
        assertFalse(vm.uiState.value.canUndo)
    }
}
