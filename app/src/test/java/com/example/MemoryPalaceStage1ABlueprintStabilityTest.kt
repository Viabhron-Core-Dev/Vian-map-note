package com.example

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import com.example.data.db.MemoryPalaceBlueprintDao
import com.example.data.db.MemoryPalaceDao
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintRoomDimensions
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.ui.memorypalace.RoomBlueprintViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MemoryPalaceStage1ABlueprintStabilityTest {

    private val composeRule = createComposeRule()
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: MemoryPalaceBlueprintRepository

    private val dbRule = object : ExternalResource() {
        override fun before() {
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

        override fun after() {
            if (::db.isInitialized) {
                runCatching { db.close() }
            }
        }
    }

    @get:Rule
    val ruleChain: RuleChain = RuleChain.outerRule(dbRule).around(composeRule)

    private fun awaitCondition(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val shadowLooper = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            shadowLooper.idle()
            if (condition()) return
            Thread.sleep(10)
        }
        shadowLooper.idle()
        assertTrue("Condition was not satisfied within ${timeoutMs}ms", condition())
    }

    private fun wrapBlueprintDao(
        delegate: MemoryPalaceBlueprintDao,
        observeStartCounts: ConcurrentHashMap<String, AtomicInteger>,
        observeActiveCounts: ConcurrentHashMap<String, AtomicInteger>,
        loadGates: Map<String, CompletableDeferred<Unit>> = emptyMap(),
        loadCallCounts: ConcurrentHashMap<String, AtomicInteger> = ConcurrentHashMap(),
        failOnceRooms: MutableSet<String> = mutableSetOf()
    ): MemoryPalaceBlueprintDao {
        return Proxy.newProxyInstance(
            MemoryPalaceBlueprintDao::class.java.classLoader,
            arrayOf(MemoryPalaceBlueprintDao::class.java)
        ) { _, method, args ->
            when (method.name) {
                "observeBlueprintByRoomId" -> {
                    val roomId = args[0] as String
                    @Suppress("UNCHECKED_CAST")
                    val upstream = method.invoke(delegate, *args) as Flow<Any?>
                    upstream
                        .onStart {
                            observeStartCounts.getOrPut(roomId) { AtomicInteger(0) }.incrementAndGet()
                            observeActiveCounts.getOrPut(roomId) { AtomicInteger(0) }.incrementAndGet()
                        }
                        .onCompletion {
                            observeActiveCounts.getOrPut(roomId) { AtomicInteger(0) }.decrementAndGet()
                        }
                }
                "getBlueprintByRoomId" -> {
                    val roomId = args[0] as String
                    loadCallCounts.getOrPut(roomId) { AtomicInteger(0) }.incrementAndGet()
                    if (failOnceRooms.remove(roomId)) {
                        throw IllegalStateException("Injected load failure for $roomId")
                    }
                    val gate = loadGates[roomId]
                    if (gate != null && !gate.isCompleted) {
                        val cont = args.lastOrNull()
                        if (cont is kotlin.coroutines.Continuation<*>) {
                            return@newProxyInstance kotlinx.coroutines.runBlocking {
                                gate.await()
                                method.invoke(delegate, *args)
                            }
                        }
                    }
                    method.invoke(delegate, *args)
                }
                else -> method.invoke(delegate, *(args ?: emptyArray()))
            }
        } as MemoryPalaceBlueprintDao
    }

    private fun wrapMemoryPalaceDao(
        delegate: MemoryPalaceDao,
        roomGates: Map<String, CompletableDeferred<Unit>>,
        roomLoadCounts: ConcurrentHashMap<String, AtomicInteger>,
        failNextRooms: ConcurrentHashMap<String, AtomicInteger> = ConcurrentHashMap()
    ): MemoryPalaceDao {
        return Proxy.newProxyInstance(
            MemoryPalaceDao::class.java.classLoader,
            arrayOf(MemoryPalaceDao::class.java)
        ) { _, method, args ->
            if (method.name == "getActiveRoomById") {
                val roomId = args[0] as String
                roomLoadCounts.getOrPut(roomId) { AtomicInteger(0) }.incrementAndGet()
                val remainingFailures = failNextRooms[roomId]
                if (remainingFailures != null && remainingFailures.getAndDecrement() > 0) {
                    throw IllegalStateException("Simulated transient DB failure for $roomId")
                }
                val gate = roomGates[roomId]
                if (gate != null && !gate.isCompleted) {
                    return@newProxyInstance kotlinx.coroutines.runBlocking {
                        gate.await()
                        method.invoke(delegate, *args)
                    }
                }
            }
            method.invoke(delegate, *(args ?: emptyArray()))
        } as MemoryPalaceDao
    }

    // -------------------------------------------------------------------------
    // VIEWPORT PAN BOUNDS TESTS
    // -------------------------------------------------------------------------

    @Test
    fun viewport_01_boundsAtMinNormalAndMaxZoomKeepRoomAccessible() {
        val dims = BlueprintRoomDimensions(12, 10)
        val width = 360f
        val height = 640f
        val pad = 36f

        val minBounds = MemoryPalaceBlueprintGeometry.computeViewportPanBounds(
            canvasWidthPx = width,
            canvasHeightPx = height,
            canvasPaddingPx = pad,
            dimensions = dims,
            viewportZoom = RoomBlueprintViewModel.MIN_VIEWPORT_ZOOM
        )
        val normalBounds = MemoryPalaceBlueprintGeometry.computeViewportPanBounds(
            canvasWidthPx = width,
            canvasHeightPx = height,
            canvasPaddingPx = pad,
            dimensions = dims,
            viewportZoom = 1.0f
        )
        val maxBounds = MemoryPalaceBlueprintGeometry.computeViewportPanBounds(
            canvasWidthPx = width,
            canvasHeightPx = height,
            canvasPaddingPx = pad,
            dimensions = dims,
            viewportZoom = RoomBlueprintViewModel.MAX_VIEWPORT_ZOOM
        )

        // Min & normal zoom keep compact room near center within padding margin (36 px)
        assertEquals(36f, minBounds.maxPanX, 1e-3f)
        assertEquals(-36f, minBounds.minPanX, 1e-3f)
        assertEquals(36f, minBounds.maxPanY, 1e-3f)
        assertEquals(36f, normalBounds.maxPanX, 1e-3f)
        assertEquals(36f, normalBounds.maxPanY, 1e-3f)

        // Max zoom (5x) expands pan range strictly to match room overflow beyond padded viewport
        assertTrue(maxBounds.maxPanX > normalBounds.maxPanX)
        assertTrue(maxBounds.maxPanY > normalBounds.maxPanY)
        val leftMostTransform = MemoryPalaceBlueprintGeometry.computeViewportTransform(
            canvasWidthPx = width,
            canvasHeightPx = height,
            canvasPaddingPx = pad,
            dimensions = dims,
            viewportZoom = RoomBlueprintViewModel.MAX_VIEWPORT_ZOOM,
            viewportPanX = maxBounds.maxPanX,
            viewportPanY = maxBounds.maxPanY
        )
        val (leftEdgeX, topEdgeY) = MemoryPalaceBlueprintGeometry.worldToScreen(0.0, 0.0, leftMostTransform)
        assertEquals(pad, leftEdgeX, 1e-2f)
        assertEquals(pad, topEdgeY, 1e-2f)

        val rightMostTransform = MemoryPalaceBlueprintGeometry.computeViewportTransform(
            canvasWidthPx = width,
            canvasHeightPx = height,
            canvasPaddingPx = pad,
            dimensions = dims,
            viewportZoom = RoomBlueprintViewModel.MAX_VIEWPORT_ZOOM,
            viewportPanX = minBounds.minPanX.coerceAtMost(maxBounds.minPanX),
            viewportPanY = maxBounds.minPanY
        )
        val (rightEdgeX, bottomEdgeY) = MemoryPalaceBlueprintGeometry.worldToScreen(
            dims.widthGridUnits.toDouble(),
            dims.heightGridUnits.toDouble(),
            rightMostTransform
        )
        assertEquals(width - pad, rightEdgeX, 1e-2f)
        assertEquals(height - pad, bottomEdgeY, 1e-2f)
    }

    @Test
    fun viewport_02_roomLargerThanViewportAllowsFullEdgeInspectionOnly() {
        // 100x80 ft hits PPU floor (4.0f) -> 400x320 px on a 320x240 canvas (pad 24 -> avail 272x192)
        val dims = BlueprintRoomDimensions(100, 80)
        val width = 320f
        val height = 240f
        val pad = 24f

        val bounds = MemoryPalaceBlueprintGeometry.computeViewportPanBounds(
            canvasWidthPx = width,
            canvasHeightPx = height,
            canvasPaddingPx = pad,
            dimensions = dims,
            viewportZoom = 1.0f
        )
        assertEquals((400f - 272f) / 2f, bounds.maxPanX, 1e-3f)
        assertEquals((320f - 192f) / 2f, bounds.maxPanY, 1e-3f)

        // Extreme pan clamps strictly onto the outer padding margin
        val (clampedX, clampedY) = bounds.clamp(50_000f, -50_000f)
        assertEquals(bounds.maxPanX, clampedX, 1e-3f)
        assertEquals(bounds.minPanY, clampedY, 1e-3f)

        val transform = MemoryPalaceBlueprintGeometry.computeViewportTransform(
            width, height, pad, dims, 1.0f, clampedX, clampedY
        )
        val (originX, _) = MemoryPalaceBlueprintGeometry.worldToScreen(0.0, 0.0, transform)
        val (_, bottomY) = MemoryPalaceBlueprintGeometry.worldToScreen(0.0, 80.0, transform)
        assertEquals(pad, originX, 1e-2f)
        assertEquals(height - pad, bottomY, 1e-2f)
    }

    @Test
    fun viewport_03_smallRoomStaysSensiblyCenteredWithinViewportMargin() {
        val dims = BlueprintRoomDimensions(4, 4)
        val width = 1080f
        val height = 1920f
        val pad = 36f

        val bounds = MemoryPalaceBlueprintGeometry.computeViewportPanBounds(
            canvasWidthPx = width,
            canvasHeightPx = height,
            canvasPaddingPx = pad,
            dimensions = dims,
            viewportZoom = 0.5f
        )
        // Small room cannot be shoved into screen corners even on a large tablet viewport
        assertEquals(pad, bounds.maxPanX, 1e-3f)
        assertEquals(pad, bounds.maxPanY, 1e-3f)
        val (cx, cy) = bounds.clamp(9_000f, -9_000f)
        val transform = MemoryPalaceBlueprintGeometry.computeViewportTransform(
            width, height, pad, dims, 0.5f, cx, cy
        )
        val (roomLeft, roomTop) = MemoryPalaceBlueprintGeometry.worldToScreen(0.0, 0.0, transform)
        val (roomRight, roomBottom) = MemoryPalaceBlueprintGeometry.worldToScreen(4.0, 4.0, transform)
        assertTrue("Small room left edge must stay well inside canvas: $roomLeft", roomLeft > 150f)
        assertTrue("Small room right edge must stay well inside canvas: $roomRight", roomRight < width - 150f)
        assertTrue("Small room top edge must stay well inside canvas: $roomTop", roomTop > 500f)
        assertTrue("Small room bottom edge must stay well inside canvas: $roomBottom", roomBottom < height - 500f)
    }

    @Test
    fun viewport_04_resizingAndRepeatedPanZoomNeverLoseRoom() = runBlocking {
        val created = repository.createRoomWithBlueprint("Gallery", 12, 10).getOrThrow()
        val vm = RoomBlueprintViewModel(repository, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(created.roomId)
        awaitCondition { vm.uiState.value.blueprint != null }

        vm.updateViewportMetrics(widthPx = 400f, heightPx = 600f, paddingPx = 36f)
        // Zoom in to max and pan far beyond allowed bounds repeatedly
        vm.updateViewport(zoom = 5.0f, panX = 10_000f, panY = -10_000f)
        val bounds5x = MemoryPalaceBlueprintGeometry.computeViewportPanBounds(
            400f, 600f, 36f, BlueprintRoomDimensions(12, 10), 5.0f
        )
        assertEquals(bounds5x.maxPanX, vm.uiState.value.viewportPanX, 1e-2f)
        assertEquals(bounds5x.minPanY, vm.uiState.value.viewportPanY, 1e-2f)

        // Repeated zoom-out via zoomBy re-clamps pan so room never stays off-screen
        repeat(12) {
            vm.zoomBy(0.8f)
        }
        assertEquals(RoomBlueprintViewModel.MIN_VIEWPORT_ZOOM, vm.uiState.value.viewportZoom, 1e-4f)
        val boundsMin = MemoryPalaceBlueprintGeometry.computeViewportPanBounds(
            400f, 600f, 36f, BlueprintRoomDimensions(12, 10), RoomBlueprintViewModel.MIN_VIEWPORT_ZOOM
        )
        assertTrue(vm.uiState.value.viewportPanX in boundsMin.minPanX..boundsMin.maxPanX)
        assertTrue(vm.uiState.value.viewportPanY in boundsMin.minPanY..boundsMin.maxPanY)

        // Zoom in on tall viewport (maxPanX = 432.0), pan to edge, then resize to wide viewport (maxPanX = 423.2)
        // so X must clamp tightly while in-range Y (12f) stays untouched without jumping.
        vm.updateViewportMetrics(widthPx = 360f, heightPx = 640f, paddingPx = 36f)
        val tallBounds = MemoryPalaceBlueprintGeometry.computeViewportPanBounds(
            360f, 640f, 36f, BlueprintRoomDimensions(12, 10), 4.0f
        )
        vm.updateViewport(zoom = 4.0f, panX = tallBounds.maxPanX, panY = 12f)
        assertEquals(tallBounds.maxPanX, vm.uiState.value.viewportPanX, 1e-2f)
        assertEquals(12f, vm.uiState.value.viewportPanY, 1e-2f)

        vm.updateViewportMetrics(widthPx = 800f, heightPx = 400f, paddingPx = 36f)
        val wideBounds = MemoryPalaceBlueprintGeometry.computeViewportPanBounds(
            800f, 400f, 36f, BlueprintRoomDimensions(12, 10), 4.0f
        )
        assertTrue("Expected wide maxPanX < tall maxPanX", wideBounds.maxPanX < tallBounds.maxPanX)
        assertEquals(wideBounds.maxPanX, vm.uiState.value.viewportPanX, 1e-2f)
        // In-range pan value (12f) must not jump unexpectedly during resize
        assertEquals(12f, vm.uiState.value.viewportPanY, 1e-2f)
        // Non-finite inputs must be ignored safely
        vm.updateViewport(zoom = Float.NaN, panX = 0f, panY = 0f)
        assertEquals(4.0f, vm.uiState.value.viewportZoom, 1e-4f)
    }

    // -------------------------------------------------------------------------
    // IDEMPOTENT ROOM LOADING TESTS
    // -------------------------------------------------------------------------

    @Test
    fun load_01_repeatedLoadOfSameRoomPreservesViewportUndoRedoAndSingleObserver() = runBlocking {
        val observeStarts = ConcurrentHashMap<String, AtomicInteger>()
        val observeActive = ConcurrentHashMap<String, AtomicInteger>()
        val roomLoads = ConcurrentHashMap<String, AtomicInteger>()
        val repo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = wrapMemoryPalaceDao(db.memoryPalaceDao(), emptyMap(), roomLoads),
            blueprintDao = wrapBlueprintDao(db.memoryPalaceBlueprintDao(), observeStarts, observeActive),
            clock = { 100_000L }
        )

        val room = repo.createRoomWithBlueprint("Study", 12, 10).getOrThrow()
        val vm = RoomBlueprintViewModel(repo, ioDispatcher = Dispatchers.Unconfined)

        vm.loadRoom(room.roomId)
        awaitCondition { vm.uiState.value.blueprint?.roomId == room.roomId && !vm.uiState.value.isLoading }
        awaitCondition { (observeStarts[room.roomId]?.get() ?: 0) == 1 }

        vm.updateViewportMetrics(360f, 640f, 36f)
        vm.updateViewport(zoom = 2.5f, panX = 48f, panY = -30f)
        vm.createWall(BlueprintGridPoint(0, 0), BlueprintGridPoint(6, 0))
        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.canUndo }
        vm.createWall(BlueprintGridPoint(6, 0), BlueprintGridPoint(6, 6))
        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.walls?.size == 2 }
        vm.undo()
        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.canUndo && vm.uiState.value.canRedo }

        val loadsBefore = roomLoads[room.roomId]?.get() ?: 0
        val startsBefore = observeStarts[room.roomId]?.get() ?: 0

        // Re-entering with same roomId (including whitespace-padded variant) must be a no-op
        vm.loadRoom(room.roomId)
        vm.loadRoom("  ${room.roomId}  ")
        awaitCondition { !vm.uiState.value.isLoading && !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.walls?.size == 1 }

        assertEquals(loadsBefore, roomLoads[room.roomId]?.get() ?: 0)
        assertEquals(startsBefore, observeStarts[room.roomId]?.get() ?: 0)
        assertEquals(2.5f, vm.uiState.value.viewportZoom, 1e-4f)
        assertEquals(48f, vm.uiState.value.viewportPanX, 1e-4f)
        assertEquals(-30f, vm.uiState.value.viewportPanY, 1e-4f)
        assertTrue(vm.uiState.value.canUndo)
        assertTrue(vm.uiState.value.canRedo)

        // Verify preserved redo actually restores wall #2
        vm.redo()
        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.blueprint?.walls?.size == 2 }
    }

    @Test
    fun load_02_repeatedCallsDuringInFlightLoadDoNotDuplicateJobsOrObservers() = runBlocking {
        val observeStarts = ConcurrentHashMap<String, AtomicInteger>()
        val observeActive = ConcurrentHashMap<String, AtomicInteger>()
        val roomLoads = ConcurrentHashMap<String, AtomicInteger>()
        val roomGate = CompletableDeferred<Unit>()

        val room = repository.createRoomWithBlueprint("Vault", 12, 10).getOrThrow()
        val repo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = wrapMemoryPalaceDao(
                db.memoryPalaceDao(),
                mapOf(room.roomId to roomGate),
                roomLoads
            ),
            blueprintDao = wrapBlueprintDao(db.memoryPalaceBlueprintDao(), observeStarts, observeActive),
            clock = { 100_000L }
        )

        val vm = RoomBlueprintViewModel(repo, ioDispatcher = Dispatchers.Default)
        vm.loadRoom(room.roomId)
        awaitCondition { (roomLoads[room.roomId]?.get() ?: 0) == 1 }

        // Repeated calls while initial load is still paused must not spawn extra loads or observers
        vm.loadRoom(room.roomId)
        vm.loadRoom(room.roomId)
        assertTrue(vm.uiState.value.isLoading)
        assertEquals(1, roomLoads[room.roomId]?.get() ?: 0)

        roomGate.complete(Unit)
        awaitCondition { vm.uiState.value.blueprint?.roomId == room.roomId && !vm.uiState.value.isLoading }
        awaitCondition { (observeStarts[room.roomId]?.get() ?: 0) == 1 }
        assertEquals(1, roomLoads[room.roomId]?.get() ?: 0)
        assertEquals(1, observeStarts[room.roomId]?.get() ?: 0)
    }

    @Test
    fun load_03_switchingRoomsResetsStateAndCancelsPriorObserver() = runBlocking {
        val observeStarts = ConcurrentHashMap<String, AtomicInteger>()
        val observeActive = ConcurrentHashMap<String, AtomicInteger>()
        val roomLoads = ConcurrentHashMap<String, AtomicInteger>()
        val repo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = wrapMemoryPalaceDao(db.memoryPalaceDao(), emptyMap(), roomLoads),
            blueprintDao = wrapBlueprintDao(db.memoryPalaceBlueprintDao(), observeStarts, observeActive),
            clock = { 100_000L }
        )

        val roomA = repo.createRoomWithBlueprint("Alpha", 12, 10).getOrThrow()
        val roomB = repo.createRoomWithBlueprint("Beta", 14, 12).getOrThrow()
        val vm = RoomBlueprintViewModel(repo, ioDispatcher = Dispatchers.Unconfined)

        vm.loadRoom(roomA.roomId)
        awaitCondition { vm.uiState.value.blueprint?.roomId == roomA.roomId && !vm.uiState.value.isLoading }
        vm.updateViewportMetrics(360f, 640f, 36f)
        vm.updateViewport(zoom = 2.0f, panX = 30f, panY = -20f)
        vm.createWall(BlueprintGridPoint(0, 0), BlueprintGridPoint(5, 0))
        awaitCondition { !vm.uiState.value.isSaving && vm.uiState.value.canUndo }

        vm.loadRoom(roomB.roomId)
        awaitCondition { vm.uiState.value.blueprint?.roomId == roomB.roomId && !vm.uiState.value.isLoading }
        awaitCondition { (observeActive[roomA.roomId]?.get() ?: 0) == 0 }

        assertEquals(1f, vm.uiState.value.viewportZoom, 1e-4f)
        assertEquals(0f, vm.uiState.value.viewportPanX, 1e-4f)
        assertEquals(0f, vm.uiState.value.viewportPanY, 1e-4f)
        assertFalse(vm.uiState.value.canUndo)
        assertFalse(vm.uiState.value.canRedo)
        assertNull(vm.uiState.value.selectedWallId)
        assertEquals("Beta", vm.uiState.value.blueprint?.roomName)
    }

    @Test
    fun load_04_explicitRetryWorksAfterFailureAndOnLoadedRoom() = runBlocking {
        val observeStarts = ConcurrentHashMap<String, AtomicInteger>()
        val observeActive = ConcurrentHashMap<String, AtomicInteger>()
        val roomLoads = ConcurrentHashMap<String, AtomicInteger>()
        val failNext = ConcurrentHashMap<String, AtomicInteger>()
        val room = repository.createRoomWithBlueprint("RetryHall", 10, 10).getOrThrow()
        failNext[room.roomId] = AtomicInteger(1)

        val repo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = wrapMemoryPalaceDao(db.memoryPalaceDao(), emptyMap(), roomLoads, failNext),
            blueprintDao = wrapBlueprintDao(db.memoryPalaceBlueprintDao(), observeStarts, observeActive),
            clock = { 100_000L }
        )

        val vm = RoomBlueprintViewModel(repo, ioDispatcher = Dispatchers.Unconfined)
        vm.loadRoom(room.roomId)
        awaitCondition { !vm.uiState.value.isLoading && vm.uiState.value.loadError != null }
        assertNull(vm.uiState.value.blueprint)

        // Explicit retry after failure recovers cleanly
        vm.retryLoad()
        awaitCondition { !vm.uiState.value.isLoading && vm.uiState.value.blueprint?.roomId == room.roomId }
        assertNull(vm.uiState.value.loadError)
        val loadsAfterFirstSuccess = roomLoads[room.roomId]?.get() ?: 0

        // Explicit retry on already-loaded room must NOT become a no-op
        vm.retryLoad()
        awaitCondition { (roomLoads[room.roomId]?.get() ?: 0) > loadsAfterFirstSuccess && !vm.uiState.value.isLoading }
        assertNotNull(vm.uiState.value.blueprint)
        assertEquals(room.roomId, vm.uiState.value.blueprint?.roomId)
    }

    @Test
    fun load_05_rapidRoomSwitchPreventsOlderLoadFromOverwritingNewerSelection() = runBlocking {
        val observeStarts = ConcurrentHashMap<String, AtomicInteger>()
        val observeActive = ConcurrentHashMap<String, AtomicInteger>()
        val roomLoads = ConcurrentHashMap<String, AtomicInteger>()
        val roomAGate = CompletableDeferred<Unit>()

        val roomA = repository.createRoomWithBlueprint("SlowRoomA", 12, 10).getOrThrow()
        val roomB = repository.createRoomWithBlueprint("FastRoomB", 16, 14).getOrThrow()
        val repo = MemoryPalaceBlueprintRepository(
            memoryPalaceDao = wrapMemoryPalaceDao(
                db.memoryPalaceDao(),
                mapOf(roomA.roomId to roomAGate),
                roomLoads
            ),
            blueprintDao = wrapBlueprintDao(db.memoryPalaceBlueprintDao(), observeStarts, observeActive),
            clock = { 100_000L }
        )

        val vm = RoomBlueprintViewModel(repo, ioDispatcher = Dispatchers.Default)
        // Start slow load for A, then rapidly switch to B before A finishes
        vm.loadRoom(roomA.roomId)
        awaitCondition { (roomLoads[roomA.roomId]?.get() ?: 0) == 1 }

        vm.loadRoom(roomB.roomId)
        assertEquals(roomB.roomId, vm.uiState.value.roomId)
        assertTrue(vm.uiState.value.isLoading)

        // Release stale A load (which holds repository writeMutex until released) and confirm B wins cleanly
        roomAGate.complete(Unit)
        awaitCondition { vm.uiState.value.blueprint?.roomId == roomB.roomId && !vm.uiState.value.isLoading }
        Thread.sleep(50)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertEquals(roomB.roomId, vm.uiState.value.roomId)
        assertEquals(roomB.roomId, vm.uiState.value.blueprint?.roomId)
        assertEquals("FastRoomB", vm.uiState.value.blueprint?.roomName)
        assertEquals(0, observeStarts[roomA.roomId]?.get() ?: 0)
        assertEquals(1, observeStarts[roomB.roomId]?.get() ?: 0)
    }
}
