package com.example.ui.memorypalace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.memorypalace.BlueprintCoordinateConvention
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintFurnitureItem
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationResult
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWallOpening
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.RoomBlueprint
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.floor

enum class BlueprintEditorTool(val label: String) {
    SELECT("Select"),
    WALL("Wall"),
    DOOR("Door"),
    WINDOW("Window"),
    FURNITURE("Furniture")
}

data class WallDeleteConfirmationState(
    val wallId: String,
    val wallLabel: String,
    val doorCount: Int,
    val windowCount: Int
) {
    val totalOpeningCount: Int
        get() = doorCount + windowCount
}

data class WallEditDialogState(
    val wallId: String,
    val startX: Int,
    val startY: Int,
    val endX: Int,
    val endY: Int,
    val thicknessInches: Double = BlueprintCoordinateConvention.DEFAULT_WALL_THICKNESS_INCHES,
    val errorMessage: String? = null
)

data class OpeningEditDialogState(
    val wallId: String,
    val openingId: String?,
    val wallLengthInches: Int,
    val type: BlueprintOpeningType,
    val offsetInches: Int,
    val widthInches: Int,
    val errorMessage: String? = null
) {
    val isEditing: Boolean
        get() = openingId != null
}

data class OpeningDragPreviewState(
    val openingId: String,
    val wallId: String,
    val openingType: BlueprintOpeningType,
    val originalOffsetInches: Int,
    val candidateOffsetInches: Int,
    val widthInches: Int,
    val validation: BlueprintValidationResult
)

data class FurnitureDraftState(
    val editingFurnitureId: String?,
    val category: BlueprintFurnitureCategory,
    val cells: List<BlueprintGridPoint>,
    val initialCells: List<BlueprintGridPoint> = emptyList(),
    val validation: BlueprintValidationResult,
    val isLiveDragPreview: Boolean = false
) {
    val isEditingExisting: Boolean
        get() = editingFurnitureId != null
}

data class RoomBlueprintUiState(
    val roomId: String? = null,
    val blueprint: RoomBlueprint? = null,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val loadError: String? = null,
    val activeTool: BlueprintEditorTool = BlueprintEditorTool.SELECT,
    val pendingWallStart: BlueprintGridPoint? = null,
    val previewWallEnd: BlueprintGridPoint? = null,
    val previewWallValidation: BlueprintValidationResult? = null,
    val selectedWallId: String? = null,
    val selectedOpeningId: String? = null,
    val selectedFurnitureCategory: BlueprintFurnitureCategory = BlueprintFurnitureCategory.CHAIR_STOOL,
    val selectedFurnitureId: String? = null,
    val furnitureDraft: FurnitureDraftState? = null,
    val openingDragPreview: OpeningDragPreviewState? = null,
    val pendingWallDeleteConfirmation: WallDeleteConfirmationState? = null,
    val showDimensionsDialog: Boolean = false,
    val dimensionsDialogError: String? = null,
    val wallEditDialog: WallEditDialogState? = null,
    val openingDialog: OpeningEditDialogState? = null,
    val errorMessage: String? = null,
    val statusMessage: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val viewportZoom: Float = 1f,
    val viewportPanX: Float = 0f,
    val viewportPanY: Float = 0f
) {
    val selectedWall: BlueprintWall?
        get() = selectedWallId?.let { id -> blueprint?.wallById(id) }

    val selectedOpening: BlueprintWallOpening?
        get() = selectedOpeningId?.let { id -> blueprint?.openingById(id) }

    val selectedFurniture: BlueprintFurnitureItem?
        get() = selectedFurnitureId?.let { id -> blueprint?.furnitureById(id) }
}

/**
 * Dedicated ViewModel for the Memory Palace Phase 2 2D Room Blueprint Editor.
 *
 * Manages room blueprint loading/observation, tool modes, snapped wall previews,
 * selection, furniture placement/shape drafting, explicit wall-with-openings deletion confirmation,
 * dialog validation, zoom/pan viewport state, and operation-level persisted Undo/Redo without
 * performing database writes during pointer drag gestures.
 */
class RoomBlueprintViewModel(
    private val repository: MemoryPalaceBlueprintRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(RoomBlueprintUiState())
    val uiState: StateFlow<RoomBlueprintUiState> = _uiState.asStateFlow()

    private data class ActiveOpeningDragSession(
        val openingId: String,
        val wallId: String,
        val openingType: BlueprintOpeningType,
        val initialOffsetInches: Int,
        val widthInches: Int,
        val startProjectionInches: Double
    )

    private data class ActiveFurniturePaintStroke(
        val hadDraftBeforeStroke: Boolean,
        val preStrokeCells: List<BlueprintGridPoint>,
        val editingFurnitureId: String?,
        val category: BlueprintFurnitureCategory,
        val initialCells: List<BlueprintGridPoint>,
        val isAdding: Boolean,
        val visitedCells: MutableSet<BlueprintGridPoint> = mutableSetOf()
    )

    private data class ViewportMetrics(
        val widthPx: Float,
        val heightPx: Float,
        val paddingPx: Float
    )

    private val operationMutex = Mutex()
    private val undoStack = ArrayDeque<RoomBlueprint>()
    private val redoStack = ArrayDeque<RoomBlueprint>()
    private var loadJob: Job? = null
    private var observeJob: Job? = null
    private var activeRequestRoomId: String? = null
    private var loadGeneration: Long = 0L
    private var viewportMetrics: ViewportMetrics? = null
    private var activeOpeningDrag: ActiveOpeningDragSession? = null
    private var activeFurniturePaintStroke: ActiveFurniturePaintStroke? = null

    companion object {
        const val MAX_UNDO_DEPTH = 30
        const val MIN_VIEWPORT_ZOOM = 0.5f
        const val MAX_VIEWPORT_ZOOM = 5.0f

        fun provideFactory(
            repository: MemoryPalaceBlueprintRepository,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(RoomBlueprintViewModel::class.java)) {
                    return RoomBlueprintViewModel(repository, ioDispatcher) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }

    // -------------------------------------------------------------------------
    // LOADING & OBSERVATION
    // -------------------------------------------------------------------------

    fun loadRoom(roomId: String, forceReload: Boolean = false) {
        val trimmedId = roomId.trim()
        if (trimmedId.isEmpty()) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "BlueprintEditor",
                description = "Room load rejected: blank roomId",
                stage = "ROOM_LOAD_FAILED"
            )
            _uiState.update {
                it.copy(
                    isLoading = false,
                    loadError = "Room ID must not be blank."
                )
            }
            return
        }

        val currentState = _uiState.value
        if (!forceReload) {
            val alreadyLoadedSameRoom = currentState.roomId == trimmedId &&
                currentState.blueprint != null &&
                currentState.loadError == null &&
                !currentState.isLoading
            if (alreadyLoadedSameRoom) {
                if (observeJob?.isActive != true) {
                    startObservingBlueprint(trimmedId, loadGeneration)
                }
                return
            }
            val alreadyLoadingSameRoom = activeRequestRoomId == trimmedId &&
                loadJob?.isActive == true
            if (alreadyLoadingSameRoom) {
                return
            }
        }

        loadJob?.cancel()
        observeJob?.cancel()
        activeOpeningDrag = null
        activeFurniturePaintStroke = null
        undoStack.clear()
        redoStack.clear()
        val requestGeneration = ++loadGeneration
        activeRequestRoomId = trimmedId
        _uiState.value = RoomBlueprintUiState(
            roomId = trimmedId,
            isLoading = true
        )

        loadJob = viewModelScope.launch {
            val initResult = withContext(ioDispatcher) {
                repository.ensureBlueprintForRoom(trimmedId)
            }
            if (requestGeneration != loadGeneration || activeRequestRoomId != trimmedId) {
                return@launch
            }
            initResult.fold(
                onSuccess = { loaded ->
                    DiagnosticRepository.log(
                        severity = LogSeverity.INFO,
                        source = "BlueprintEditor",
                        description = "Loaded room blueprint (roomId=$trimmedId, size=${loaded.dimensions.widthGridUnits}x${loaded.dimensions.heightGridUnits}ft, walls=${loaded.walls.size}, openings=${loaded.openings.size}, furniture=${loaded.furniture.size})",
                        stage = "ROOM_LOADED"
                    )
                    _uiState.update { state ->
                        if (requestGeneration != loadGeneration || activeRequestRoomId != trimmedId) {
                            return@update state
                        }
                        val (clampedPanX, clampedPanY) = clampPanForState(
                            panX = state.viewportPanX,
                            panY = state.viewportPanY,
                            zoom = state.viewportZoom,
                            blueprint = loaded
                        )
                        state.copy(
                            roomId = trimmedId,
                            blueprint = loaded,
                            isLoading = false,
                            loadError = null,
                            canUndo = false,
                            canRedo = false,
                            viewportPanX = clampedPanX,
                            viewportPanY = clampedPanY
                        )
                    }
                    startObservingBlueprint(trimmedId, requestGeneration)
                },
                onFailure = { error ->
                    val message = error.message ?: "Unable to load room blueprint."
                    DiagnosticRepository.log(
                        severity = LogSeverity.ERROR,
                        source = "BlueprintEditor",
                        description = "Room load failed (roomId=$trimmedId): $message",
                        stage = "ROOM_LOAD_FAILED",
                        throwable = error
                    )
                    _uiState.update { state ->
                        if (requestGeneration != loadGeneration || activeRequestRoomId != trimmedId) {
                            return@update state
                        }
                        state.copy(
                            isLoading = false,
                            loadError = message
                        )
                    }
                }
            )
        }
    }

    fun retryLoad() {
        val currentRoomId = _uiState.value.roomId ?: activeRequestRoomId ?: return
        loadRoom(currentRoomId, forceReload = true)
    }

    private fun startObservingBlueprint(roomId: String, requestGeneration: Long) {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            repository.observeBlueprint(roomId)
                .catch { error ->
                    if (requestGeneration != loadGeneration || activeRequestRoomId != roomId) {
                        return@catch
                    }
                    _uiState.update { state ->
                        state.copy(
                            errorMessage = error.message ?: "Error observing blueprint updates."
                        )
                    }
                }
                .collect { updated ->
                    if (requestGeneration != loadGeneration || activeRequestRoomId != roomId) {
                        return@collect
                    }
                    if (updated != null) {
                        _uiState.update { state ->
                            if (requestGeneration != loadGeneration || activeRequestRoomId != roomId) {
                                return@update state
                            }
                            val validSelectedWall = state.selectedWallId?.takeIf { id ->
                                updated.wallById(id) != null
                            }
                            val validSelectedOpening = state.selectedOpeningId?.takeIf { id ->
                                updated.openingById(id) != null
                            }
                            val validSelectedFurniture = state.selectedFurnitureId?.takeIf { id ->
                                updated.furnitureById(id) != null
                            }
                            val refreshedDraft = state.furnitureDraft?.let { draft ->
                                if (draft.editingFurnitureId != null && updated.furnitureById(draft.editingFurnitureId) == null) {
                                    null
                                } else {
                                    draft.copy(
                                        validation = MemoryPalaceBlueprintGeometry.validateFurniture(
                                            category = draft.category,
                                            cells = draft.cells,
                                            dimensions = updated.dimensions,
                                            existingWalls = updated.walls,
                                            existingFurniture = updated.furniture,
                                            ignoreFurnitureId = draft.editingFurnitureId
                                        )
                                    )
                                }
                            }
                            val (clampedPanX, clampedPanY) = clampPanForState(
                                panX = state.viewportPanX,
                                panY = state.viewportPanY,
                                zoom = state.viewportZoom,
                                blueprint = updated
                            )
                            state.copy(
                                blueprint = updated,
                                isLoading = false,
                                loadError = null,
                                selectedWallId = validSelectedWall,
                                selectedOpeningId = validSelectedOpening,
                                selectedFurnitureId = validSelectedFurniture,
                                furnitureDraft = refreshedDraft,
                                viewportPanX = clampedPanX,
                                viewportPanY = clampedPanY
                            )
                        }
                    }
                }
        }
    }

    // -------------------------------------------------------------------------
    // TOOL & VIEWPORT CONTROLS (IN-MEMORY ONLY; NO DB WRITES)
    // -------------------------------------------------------------------------

    fun selectTool(tool: BlueprintEditorTool) {
        activeOpeningDrag = null
        activeFurniturePaintStroke = null
        _uiState.update { state ->
            state.copy(
                activeTool = tool,
                pendingWallStart = if (tool == BlueprintEditorTool.WALL) state.pendingWallStart else null,
                previewWallEnd = if (tool == BlueprintEditorTool.WALL) state.previewWallEnd else null,
                previewWallValidation = if (tool == BlueprintEditorTool.WALL) state.previewWallValidation else null,
                furnitureDraft = if (tool == BlueprintEditorTool.FURNITURE) state.furnitureDraft else null,
                openingDragPreview = null,
                errorMessage = null
            )
        }
    }

    fun selectFurnitureCategory(category: BlueprintFurnitureCategory) {
        activeOpeningDrag = null
        activeFurniturePaintStroke = null
        _uiState.update { state ->
            state.copy(
                activeTool = BlueprintEditorTool.FURNITURE,
                selectedFurnitureCategory = category,
                furnitureDraft = null,
                selectedWallId = null,
                selectedOpeningId = null,
                errorMessage = null,
                statusMessage = null
            )
        }
    }

    fun cancelPendingWall() {
        _uiState.update {
            it.copy(
                pendingWallStart = null,
                previewWallEnd = null,
                previewWallValidation = null
            )
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun dismissStatus() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun updateViewportMetrics(widthPx: Float, heightPx: Float, paddingPx: Float) {
        if (!widthPx.isFinite() || !heightPx.isFinite() || !paddingPx.isFinite()) return
        if (widthPx <= 0f || heightPx <= 0f || paddingPx < 0f) return
        val next = ViewportMetrics(widthPx = widthPx, heightPx = heightPx, paddingPx = paddingPx)
        if (viewportMetrics == next) return
        viewportMetrics = next
        _uiState.update { state ->
            val (clampedPanX, clampedPanY) = clampPanForState(
                panX = state.viewportPanX,
                panY = state.viewportPanY,
                zoom = state.viewportZoom,
                blueprint = state.blueprint
            )
            if (clampedPanX == state.viewportPanX && clampedPanY == state.viewportPanY) {
                state
            } else {
                state.copy(
                    viewportPanX = clampedPanX,
                    viewportPanY = clampedPanY
                )
            }
        }
    }

    fun updateViewport(zoom: Float, panX: Float, panY: Float) {
        if (!zoom.isFinite() || !panX.isFinite() || !panY.isFinite()) return
        val clampedZoom = zoom.coerceIn(MIN_VIEWPORT_ZOOM, MAX_VIEWPORT_ZOOM)
        _uiState.update { state ->
            val (clampedPanX, clampedPanY) = clampPanForState(
                panX = panX,
                panY = panY,
                zoom = clampedZoom,
                blueprint = state.blueprint
            )
            state.copy(
                viewportZoom = clampedZoom,
                viewportPanX = clampedPanX,
                viewportPanY = clampedPanY
            )
        }
    }

    fun zoomBy(factor: Float) {
        if (!factor.isFinite() || factor <= 0f) return
        _uiState.update { state ->
            val nextZoom = (state.viewportZoom * factor).coerceIn(MIN_VIEWPORT_ZOOM, MAX_VIEWPORT_ZOOM)
            val (clampedPanX, clampedPanY) = clampPanForState(
                panX = state.viewportPanX,
                panY = state.viewportPanY,
                zoom = nextZoom,
                blueprint = state.blueprint
            )
            state.copy(
                viewportZoom = nextZoom,
                viewportPanX = clampedPanX,
                viewportPanY = clampedPanY
            )
        }
    }

    fun resetViewport() {
        _uiState.update {
            it.copy(
                viewportZoom = 1f,
                viewportPanX = 0f,
                viewportPanY = 0f
            )
        }
    }

    private fun clampPanForState(
        panX: Float,
        panY: Float,
        zoom: Float,
        blueprint: RoomBlueprint?
    ): Pair<Float, Float> {
        val metrics = viewportMetrics ?: return panX to panY
        val dims = blueprint?.dimensions ?: return panX to panY
        return MemoryPalaceBlueprintGeometry.clampViewportPan(
            panX = panX,
            panY = panY,
            canvasWidthPx = metrics.widthPx,
            canvasHeightPx = metrics.heightPx,
            canvasPaddingPx = metrics.paddingPx,
            dimensions = dims,
            viewportZoom = zoom
        )
    }

    fun clearSelection() {
        activeOpeningDrag = null
        _uiState.update {
            it.copy(
                selectedWallId = null,
                selectedOpeningId = null,
                selectedFurnitureId = null,
                openingDragPreview = null
            )
        }
    }

    fun selectWall(wallId: String?) {
        activeOpeningDrag = null
        _uiState.update {
            it.copy(
                selectedWallId = wallId,
                selectedOpeningId = null,
                selectedFurnitureId = null,
                openingDragPreview = null,
                errorMessage = null
            )
        }
    }

    fun selectOpening(openingId: String?) {
        activeOpeningDrag = null
        _uiState.update {
            it.copy(
                selectedOpeningId = openingId,
                selectedWallId = null,
                selectedFurnitureId = null,
                openingDragPreview = null,
                errorMessage = null
            )
        }
    }

    fun selectFurniture(furnitureId: String?) {
        activeOpeningDrag = null
        _uiState.update {
            it.copy(
                selectedFurnitureId = furnitureId,
                selectedWallId = null,
                selectedOpeningId = null,
                openingDragPreview = null,
                errorMessage = null
            )
        }
    }

    // -------------------------------------------------------------------------
    // INTERACTIVE CANVAS GESTURES (PREVIEW IN MEMORY, PERSIST ON COMMIT ONLY)
    // -------------------------------------------------------------------------

    fun onWallDragStart(startPoint: BlueprintGridPoint) {
        val bp = _uiState.value.blueprint ?: return
        if (!MemoryPalaceBlueprintGeometry.isPointWithinBounds(startPoint, bp.dimensions)) {
            _uiState.update {
                it.copy(errorMessage = "Wall start point must be within room boundaries.")
            }
            return
        }
        _uiState.update {
            it.copy(
                pendingWallStart = startPoint,
                previewWallEnd = startPoint,
                previewWallValidation = null,
                errorMessage = null
            )
        }
    }

    fun onWallDragMove(currentPoint: BlueprintGridPoint) {
        val state = _uiState.value
        val bp = state.blueprint ?: return
        val start = state.pendingWallStart ?: return
        val validation = if (currentPoint == start) {
            null
        } else {
            MemoryPalaceBlueprintGeometry.validateWall(
                start = start,
                end = currentPoint,
                thicknessInches = BlueprintCoordinateConvention.DEFAULT_WALL_THICKNESS_INCHES,
                dimensions = bp.dimensions,
                existingWalls = bp.walls,
                existingFurniture = bp.furniture
            )
        }
        _uiState.update {
            it.copy(
                previewWallEnd = currentPoint,
                previewWallValidation = validation
            )
        }
    }

    fun onWallDragEnd(endPoint: BlueprintGridPoint) {
        val state = _uiState.value
        val start = state.pendingWallStart ?: return
        if (endPoint == start) {
            // Keep start anchor active so tap-start + tap-end also works smoothly
            _uiState.update { it.copy(previewWallEnd = start, previewWallValidation = null) }
            return
        }
        _uiState.update {
            it.copy(
                pendingWallStart = null,
                previewWallEnd = null,
                previewWallValidation = null
            )
        }
        createWall(start, endPoint)
    }

    fun onOpeningDragStart(openingId: String, downWorldX: Double, downWorldY: Double) {
        val state = _uiState.value
        if (state.isSaving) return
        val bp = state.blueprint ?: return
        val existing = bp.openingById(openingId) ?: return
        val wall = bp.wallById(existing.wallId) ?: return
        val startProj = MemoryPalaceBlueprintGeometry.projectPointOntoWallInchesUnclamped(
            worldX = downWorldX,
            worldY = downWorldY,
            wall = wall
        )
        activeOpeningDrag = ActiveOpeningDragSession(
            openingId = existing.id,
            wallId = wall.id,
            openingType = existing.type,
            initialOffsetInches = existing.offsetInches,
            widthInches = existing.widthInches,
            startProjectionInches = startProj
        )
        _uiState.update {
            it.copy(
                selectedOpeningId = existing.id,
                selectedWallId = null,
                openingDragPreview = OpeningDragPreviewState(
                    openingId = existing.id,
                    wallId = wall.id,
                    openingType = existing.type,
                    originalOffsetInches = existing.offsetInches,
                    candidateOffsetInches = existing.offsetInches,
                    widthInches = existing.widthInches,
                    validation = BlueprintValidationResult.Valid
                ),
                errorMessage = null,
                statusMessage = null
            )
        }
    }

    fun onOpeningDragMove(currentWorldX: Double, currentWorldY: Double) {
        val session = activeOpeningDrag ?: return
        val bp = _uiState.value.blueprint ?: run {
            onOpeningDragCancel()
            return
        }
        val existing = bp.openingById(session.openingId)
        val wall = bp.wallById(session.wallId)
        if (existing == null || wall == null || existing.wallId != wall.id) {
            onOpeningDragCancel()
            return
        }
        val currentProj = MemoryPalaceBlueprintGeometry.projectPointOntoWallInchesUnclamped(
            worldX = currentWorldX,
            worldY = currentWorldY,
            wall = wall
        )
        val candidateOffset = MemoryPalaceBlueprintGeometry.computeMovedOpeningOffsetInches(
            initialOffsetInches = session.initialOffsetInches,
            dragStartProjectionInches = session.startProjectionInches,
            currentProjectionInches = currentProj
        )
        val validation = MemoryPalaceBlueprintGeometry.validateOpeningMove(
            wall = wall,
            opening = existing,
            newOffsetInches = candidateOffset,
            existingOpeningsOnWall = bp.openingsForWall(wall.id)
        )
        _uiState.update {
            it.copy(
                openingDragPreview = OpeningDragPreviewState(
                    openingId = existing.id,
                    wallId = wall.id,
                    openingType = existing.type,
                    originalOffsetInches = session.initialOffsetInches,
                    candidateOffsetInches = candidateOffset,
                    widthInches = existing.widthInches,
                    validation = validation
                )
            )
        }
    }

    fun onOpeningDragEnd(finalWorldX: Double, finalWorldY: Double) {
        val session = activeOpeningDrag ?: return
        activeOpeningDrag = null
        val bp = _uiState.value.blueprint
        if (bp == null) {
            _uiState.update { it.copy(openingDragPreview = null) }
            return
        }
        val existing = bp.openingById(session.openingId)
        val wall = bp.wallById(session.wallId)
        if (existing == null || wall == null) {
            _uiState.update { it.copy(openingDragPreview = null) }
            return
        }
        val finalProj = MemoryPalaceBlueprintGeometry.projectPointOntoWallInchesUnclamped(
            worldX = finalWorldX,
            worldY = finalWorldY,
            wall = wall
        )
        val finalOffset = MemoryPalaceBlueprintGeometry.computeMovedOpeningOffsetInches(
            initialOffsetInches = session.initialOffsetInches,
            dragStartProjectionInches = session.startProjectionInches,
            currentProjectionInches = finalProj
        )
        _uiState.update { it.copy(openingDragPreview = null) }
        moveOpening(openingId = existing.id, newOffsetInches = finalOffset)
    }

    fun onOpeningDragCancel() {
        activeOpeningDrag = null
        _uiState.update { it.copy(openingDragPreview = null) }
    }

    fun onFurniturePaintStart(worldX: Double, worldY: Double) {
        val state = _uiState.value
        if (state.isSaving) return
        val bp = state.blueprint ?: return
        val existingDraft = state.furnitureDraft
        val category = existingDraft?.category ?: state.selectedFurnitureCategory
        val editingId = existingDraft?.editingFurnitureId
        val initialCells = existingDraft?.initialCells ?: emptyList()

        if (category.isSingleTileFixed) {
            val cell = rawWorldTilePoint(worldX, worldY) ?: return
            val cells = listOf(cell)
            val validation = MemoryPalaceBlueprintGeometry.validateFurniture(
                category = category,
                cells = cells,
                dimensions = bp.dimensions,
                existingWalls = bp.walls,
                existingFurniture = bp.furniture,
                ignoreFurnitureId = editingId
            )
            activeFurniturePaintStroke = ActiveFurniturePaintStroke(
                hadDraftBeforeStroke = existingDraft != null,
                preStrokeCells = existingDraft?.cells ?: emptyList(),
                editingFurnitureId = editingId,
                category = category,
                initialCells = initialCells,
                isAdding = true
            )
            _uiState.update {
                it.copy(
                    furnitureDraft = FurnitureDraftState(
                        editingFurnitureId = editingId,
                        category = category,
                        cells = cells,
                        initialCells = initialCells,
                        validation = validation,
                        isLiveDragPreview = true
                    ),
                    errorMessage = null,
                    statusMessage = null
                )
            }
            return
        }

        val preStrokeCells = existingDraft?.cells ?: emptyList()
        val hitCell = MemoryPalaceBlueprintGeometry.worldToRoomTileCell(worldX, worldY, bp.dimensions)
        val isAdding = hitCell == null || hitCell !in preStrokeCells
        val stroke = ActiveFurniturePaintStroke(
            hadDraftBeforeStroke = existingDraft != null,
            preStrokeCells = preStrokeCells,
            editingFurnitureId = editingId,
            category = category,
            initialCells = initialCells,
            isAdding = isAdding
        )
        activeFurniturePaintStroke = stroke

        val nextCells = if (hitCell != null) {
            stroke.visitedCells.add(hitCell)
            if (isAdding) {
                MemoryPalaceBlueprintGeometry.normalizeFurnitureCells(preStrokeCells + hitCell)
            } else {
                MemoryPalaceBlueprintGeometry.normalizeFurnitureCells(preStrokeCells - hitCell)
            }
        } else {
            preStrokeCells
        }
        val validation = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = category,
            cells = nextCells,
            dimensions = bp.dimensions,
            existingWalls = bp.walls,
            existingFurniture = bp.furniture,
            ignoreFurnitureId = editingId
        )
        _uiState.update {
            it.copy(
                furnitureDraft = FurnitureDraftState(
                    editingFurnitureId = editingId,
                    category = category,
                    cells = nextCells,
                    initialCells = initialCells,
                    validation = validation,
                    isLiveDragPreview = false
                ),
                errorMessage = if (hitCell == null) {
                    "${category.displayLabel} must remain inside the room boundary (0..${bp.dimensions.widthGridUnits - 1} × 0..${bp.dimensions.heightGridUnits - 1})."
                } else {
                    null
                },
                statusMessage = null
            )
        }
    }

    fun onFurniturePaintMove(worldX: Double, worldY: Double) {
        val stroke = activeFurniturePaintStroke ?: return
        val bp = _uiState.value.blueprint ?: return

        if (stroke.category.isSingleTileFixed) {
            val cell = rawWorldTilePoint(worldX, worldY) ?: return
            val cells = listOf(cell)
            val validation = MemoryPalaceBlueprintGeometry.validateFurniture(
                category = stroke.category,
                cells = cells,
                dimensions = bp.dimensions,
                existingWalls = bp.walls,
                existingFurniture = bp.furniture,
                ignoreFurnitureId = stroke.editingFurnitureId
            )
            _uiState.update {
                it.copy(
                    furnitureDraft = FurnitureDraftState(
                        editingFurnitureId = stroke.editingFurnitureId,
                        category = stroke.category,
                        cells = cells,
                        initialCells = stroke.initialCells,
                        validation = validation,
                        isLiveDragPreview = true
                    )
                )
            }
            return
        }

        val hitCell = MemoryPalaceBlueprintGeometry.worldToRoomTileCell(worldX, worldY, bp.dimensions)
            ?: return
        if (!stroke.visitedCells.add(hitCell)) return

        val currentCells = _uiState.value.furnitureDraft?.cells ?: stroke.preStrokeCells
        val nextCells = if (stroke.isAdding) {
            MemoryPalaceBlueprintGeometry.normalizeFurnitureCells(currentCells + hitCell)
        } else {
            MemoryPalaceBlueprintGeometry.normalizeFurnitureCells(currentCells - hitCell)
        }
        val validation = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = stroke.category,
            cells = nextCells,
            dimensions = bp.dimensions,
            existingWalls = bp.walls,
            existingFurniture = bp.furniture,
            ignoreFurnitureId = stroke.editingFurnitureId
        )
        _uiState.update {
            it.copy(
                furnitureDraft = FurnitureDraftState(
                    editingFurnitureId = stroke.editingFurnitureId,
                    category = stroke.category,
                    cells = nextCells,
                    initialCells = stroke.initialCells,
                    validation = validation,
                    isLiveDragPreview = false
                ),
                errorMessage = null
            )
        }
    }

    fun onFurniturePaintEnd(finalWorldX: Double, finalWorldY: Double) {
        val stroke = activeFurniturePaintStroke ?: return
        activeFurniturePaintStroke = null
        val bp = _uiState.value.blueprint ?: return

        if (stroke.category.isSingleTileFixed) {
            val cell = MemoryPalaceBlueprintGeometry.worldToRoomTileCell(finalWorldX, finalWorldY, bp.dimensions)
            if (cell == null) {
                val msg = "${stroke.category.displayLabel} must remain inside the room boundary " +
                    "(0..${bp.dimensions.widthGridUnits - 1} × 0..${bp.dimensions.heightGridUnits - 1})."
                restorePreStrokeDraftOnFailure(stroke, bp, msg)
                return
            }
            commitSingleTileFurniture(
                category = stroke.category,
                cell = cell,
                editingFurnitureId = stroke.editingFurnitureId,
                fallbackStroke = stroke
            )
        }
    }

    fun onFurniturePaintCancel() {
        val stroke = activeFurniturePaintStroke ?: return
        activeFurniturePaintStroke = null
        val bp = _uiState.value.blueprint
        val restoredDraft = if (stroke.hadDraftBeforeStroke && bp != null) {
            FurnitureDraftState(
                editingFurnitureId = stroke.editingFurnitureId,
                category = stroke.category,
                cells = stroke.preStrokeCells,
                initialCells = stroke.initialCells,
                validation = MemoryPalaceBlueprintGeometry.validateFurniture(
                    category = stroke.category,
                    cells = stroke.preStrokeCells,
                    dimensions = bp.dimensions,
                    existingWalls = bp.walls,
                    existingFurniture = bp.furniture,
                    ignoreFurnitureId = stroke.editingFurnitureId
                ),
                isLiveDragPreview = false
            )
        } else {
            null
        }
        _uiState.update { it.copy(furnitureDraft = restoredDraft) }
    }

    fun onCanvasTap(
        worldX: Double,
        worldY: Double,
        snappedGridPoint: BlueprintGridPoint,
        hitThresholdGridUnits: Double = 0.55
    ) {
        val state = _uiState.value
        val bp = state.blueprint ?: return

        when (state.activeTool) {
            BlueprintEditorTool.SELECT -> {
                val hitFurniture = MemoryPalaceBlueprintGeometry.findFurnitureAtWorldPoint(
                    worldX = worldX,
                    worldY = worldY,
                    dimensions = bp.dimensions,
                    furniture = bp.furniture
                )
                val boundaryPriorityThreshold = if (hitFurniture != null) {
                    minOf(hitThresholdGridUnits, 0.28)
                } else {
                    hitThresholdGridUnits
                }
                val hitOpening = MemoryPalaceBlueprintGeometry.findNearestOpeningAtWorldPoint(
                    worldX = worldX,
                    worldY = worldY,
                    blueprint = bp,
                    maxDistanceGridUnits = boundaryPriorityThreshold
                )
                if (hitOpening != null) {
                    selectOpening(hitOpening.id)
                    return
                }
                val hitWall = MemoryPalaceBlueprintGeometry.findNearestWallAtWorldPoint(
                    worldX = worldX,
                    worldY = worldY,
                    walls = bp.walls,
                    maxDistanceGridUnits = boundaryPriorityThreshold
                )
                if (hitWall != null) {
                    selectWall(hitWall.id)
                    return
                }
                if (hitFurniture != null) {
                    selectFurniture(hitFurniture.id)
                } else {
                    clearSelection()
                }
            }

            BlueprintEditorTool.WALL -> {
                val existingStart = state.pendingWallStart
                if (existingStart == null) {
                    if (!MemoryPalaceBlueprintGeometry.isPointWithinBounds(snappedGridPoint, bp.dimensions)) {
                        _uiState.update {
                            it.copy(errorMessage = "Tap inside the room grid to start a wall.")
                        }
                        return
                    }
                    _uiState.update {
                        it.copy(
                            pendingWallStart = snappedGridPoint,
                            previewWallEnd = snappedGridPoint,
                            previewWallValidation = null,
                            errorMessage = null,
                            statusMessage = "Start set at (${snappedGridPoint.x}, ${snappedGridPoint.y}). Tap another intersection to finish."
                        )
                    }
                } else if (existingStart == snappedGridPoint) {
                    cancelPendingWall()
                    _uiState.update {
                        it.copy(errorMessage = "Wall endpoints cannot be identical; select a different grid intersection.")
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            pendingWallStart = null,
                            previewWallEnd = null,
                            previewWallValidation = null
                        )
                    }
                    createWall(existingStart, snappedGridPoint)
                }
            }

            BlueprintEditorTool.DOOR,
            BlueprintEditorTool.WINDOW -> {
                val openingType = if (state.activeTool == BlueprintEditorTool.DOOR) {
                    BlueprintOpeningType.DOOR
                } else {
                    BlueprintOpeningType.WINDOW
                }
                val hitWall = MemoryPalaceBlueprintGeometry.findNearestWallAtWorldPoint(
                    worldX = worldX,
                    worldY = worldY,
                    walls = bp.walls,
                    maxDistanceGridUnits = hitThresholdGridUnits
                )
                if (hitWall == null) {
                    _uiState.update {
                        it.copy(
                            errorMessage = "Tap an existing wall to place a ${openingType.displayLabel.lowercase()}."
                        )
                    }
                    return
                }
                val preferredCenterInches = MemoryPalaceBlueprintGeometry.projectPointOntoWallInches(
                    worldX = worldX,
                    worldY = worldY,
                    wall = hitWall
                )
                val existingOpenings = bp.openingsForWall(hitWall.id)
                val defaultWidth = openingType.defaultWidthInches
                val bestOffset = MemoryPalaceBlueprintGeometry.findBestOpeningOffsetInches(
                    wall = hitWall,
                    openingType = openingType,
                    widthInches = defaultWidth,
                    existingOpeningsOnWall = existingOpenings,
                    preferredCenterInches = preferredCenterInches
                )
                if (bestOffset == null) {
                    val maxLen = MemoryPalaceBlueprintGeometry.maxUsableWallLengthInches(hitWall.start, hitWall.end)
                    val reason = if (defaultWidth > maxLen) {
                        "${openingType.displayLabel} default width ($defaultWidth in) exceeds wall length ($maxLen in). Select the wall to place a narrower opening."
                    } else {
                        "No non-overlapping space available on this wall for a $defaultWidth in ${openingType.displayLabel.lowercase()}."
                    }
                    _uiState.update { it.copy(errorMessage = reason) }
                    return
                }
                createOpening(
                    wallId = hitWall.id,
                    type = openingType,
                    offsetInches = bestOffset,
                    widthInches = defaultWidth
                )
            }

            BlueprintEditorTool.FURNITURE -> {
                val existingDraft = state.furnitureDraft
                val category = existingDraft?.category ?: state.selectedFurnitureCategory
                val editingId = existingDraft?.editingFurnitureId
                val cell = MemoryPalaceBlueprintGeometry.worldToRoomTileCell(worldX, worldY, bp.dimensions)
                if (cell == null) {
                    val msg = "${category.displayLabel} must remain inside the room boundary " +
                        "(0..${bp.dimensions.widthGridUnits - 1} × 0..${bp.dimensions.heightGridUnits - 1})."
                    DiagnosticRepository.log(
                        severity = LogSeverity.WARNING,
                        source = "BlueprintEditor",
                        description = "Furniture tap rejected (roomId=${bp.roomId}, category=${category.storageKey}, outOfBounds): $msg",
                        stage = "BLUEPRINT_SAVE_FAILED"
                    )
                    _uiState.update { it.copy(errorMessage = msg, statusMessage = null) }
                    return
                }

                if (category.isSingleTileFixed) {
                    commitSingleTileFurniture(
                        category = category,
                        cell = cell,
                        editingFurnitureId = editingId,
                        fallbackStroke = null
                    )
                } else {
                    val currentCells = existingDraft?.cells ?: emptyList()
                    val toggled = if (cell in currentCells) currentCells - cell else currentCells + cell
                    val normalized = MemoryPalaceBlueprintGeometry.normalizeFurnitureCells(toggled)
                    val validation = MemoryPalaceBlueprintGeometry.validateFurniture(
                        category = category,
                        cells = normalized,
                        dimensions = bp.dimensions,
                        existingWalls = bp.walls,
                        existingFurniture = bp.furniture,
                        ignoreFurnitureId = editingId
                    )
                    _uiState.update {
                        it.copy(
                            furnitureDraft = FurnitureDraftState(
                                editingFurnitureId = editingId,
                                category = category,
                                cells = normalized,
                                initialCells = existingDraft?.initialCells ?: emptyList(),
                                validation = validation,
                                isLiveDragPreview = false
                            ),
                            errorMessage = null,
                            statusMessage = null
                        )
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // PERSISTED BLUEPRINT MUTATIONS (WITH SAFE UNDO/REDO TRACKING)
    // -------------------------------------------------------------------------

    fun createWall(
        start: BlueprintGridPoint,
        end: BlueprintGridPoint,
        thicknessInches: Double = BlueprintCoordinateConvention.DEFAULT_WALL_THICKNESS_INCHES
    ) {
        val bp = _uiState.value.blueprint ?: return
        runPersistedMutation(
            operationName = "WALL_CREATE",
            successStage = "WALL_CREATED",
            successLogDetail = { wall ->
                "roomId=${bp.roomId}, wallId=${wall.id}, start=(${wall.start.x},${wall.start.y}), end=(${wall.end.x},${wall.end.y}), length=${MemoryPalaceBlueprintGeometry.formatLengthFeet(wall.lengthFeet)}"
            },
            statusOnSuccess = { wall ->
                "Wall added (${MemoryPalaceBlueprintGeometry.formatLengthFeet(wall.lengthFeet)})."
            },
            action = {
                repository.addWall(
                    roomId = bp.roomId,
                    start = start,
                    end = end,
                    thicknessInches = thicknessInches
                )
            },
            onSuccessState = { state, wall ->
                state.copy(
                    selectedWallId = wall.id,
                    selectedOpeningId = null
                )
            }
        )
    }

    fun updateWall(
        wallId: String,
        start: BlueprintGridPoint,
        end: BlueprintGridPoint,
        thicknessInches: Double? = null
    ) {
        val roomId = _uiState.value.blueprint?.roomId ?: "unknown"
        runPersistedMutation(
            operationName = "WALL_EDIT",
            successStage = "WALL_EDITED",
            successLogDetail = { wall ->
                "roomId=$roomId, wallId=${wall.id}, start=(${wall.start.x},${wall.start.y}), end=(${wall.end.x},${wall.end.y}), thickness=${MemoryPalaceBlueprintGeometry.formatThicknessInches(wall.thicknessInches)}"
            },
            statusOnSuccess = { wall ->
                "Wall updated (${MemoryPalaceBlueprintGeometry.formatLengthFeet(wall.lengthFeet)})."
            },
            action = {
                repository.updateWall(
                    wallId = wallId,
                    start = start,
                    end = end,
                    thicknessInches = thicknessInches
                )
            },
            onSuccessState = { state, wall ->
                state.copy(
                    selectedWallId = wall.id,
                    selectedOpeningId = null,
                    wallEditDialog = null
                )
            },
            onFailureState = { state, message ->
                state.copy(
                    wallEditDialog = state.wallEditDialog?.copy(errorMessage = message),
                    errorMessage = message
                )
            }
        )
    }

    /**
     * Initiates wall deletion. If the wall has attached openings, opens an explicit confirmation
     * prompt detailing consequences instead of deleting immediately.
     */
    fun requestDeleteWall(wallId: String) {
        val bp = _uiState.value.blueprint ?: return
        val wall = bp.wallById(wallId) ?: return
        val openings = bp.openingsForWall(wallId)
        if (openings.isNotEmpty()) {
            val doorCount = openings.count { it.type == BlueprintOpeningType.DOOR }
            val windowCount = openings.count { it.type == BlueprintOpeningType.WINDOW }
            _uiState.update {
                it.copy(
                    pendingWallDeleteConfirmation = WallDeleteConfirmationState(
                        wallId = wallId,
                        wallLabel = "(${wall.start.x}, ${wall.start.y}) → (${wall.end.x}, ${wall.end.y})",
                        doorCount = doorCount,
                        windowCount = windowCount
                    ),
                    errorMessage = null
                )
            }
            return
        }
        executeDeleteWall(wallId = wallId, confirmDeleteOpenings = false)
    }

    fun confirmDeleteWallWithOpenings() {
        val pending = _uiState.value.pendingWallDeleteConfirmation ?: return
        _uiState.update { it.copy(pendingWallDeleteConfirmation = null) }
        executeDeleteWall(wallId = pending.wallId, confirmDeleteOpenings = true)
    }

    fun dismissWallDeleteConfirmation() {
        _uiState.update { it.copy(pendingWallDeleteConfirmation = null) }
    }

    private fun executeDeleteWall(wallId: String, confirmDeleteOpenings: Boolean) {
        val roomId = _uiState.value.blueprint?.roomId ?: "unknown"
        runPersistedMutation(
            operationName = "WALL_DELETE",
            successStage = "WALL_DELETED",
            successLogDetail = { outcome ->
                "roomId=$roomId, wallId=${outcome.deletedWallId}, deletedOpenings=${outcome.deletedOpeningCount}"
            },
            statusOnSuccess = { outcome ->
                if (outcome.deletedOpeningCount > 0) {
                    "Wall and ${outcome.deletedOpeningCount} opening(s) deleted."
                } else {
                    "Wall deleted."
                }
            },
            action = {
                repository.deleteWall(
                    wallId = wallId,
                    confirmDeleteOpenings = confirmDeleteOpenings
                )
            },
            onSuccessState = { state, _ ->
                state.copy(
                    selectedWallId = if (state.selectedWallId == wallId) null else state.selectedWallId,
                    pendingWallDeleteConfirmation = null
                )
            }
        )
    }

    fun createOpening(
        wallId: String,
        type: BlueprintOpeningType,
        offsetInches: Int,
        widthInches: Int
    ) {
        val roomId = _uiState.value.blueprint?.roomId ?: "unknown"
        runPersistedMutation(
            operationName = "OPENING_PLACE",
            successStage = "OPENING_PLACED",
            successLogDetail = { opening ->
                "roomId=$roomId, wallId=${opening.wallId}, openingId=${opening.id}, type=${opening.type.storageKey}, offsetIn=${opening.offsetInches}, widthIn=${opening.widthInches}"
            },
            statusOnSuccess = { opening ->
                "${opening.type.displayLabel} placed (${MemoryPalaceBlueprintGeometry.formatOpeningWidthSummary(opening.widthInches)})."
            },
            action = {
                repository.addOpening(
                    wallId = wallId,
                    type = type,
                    offsetInches = offsetInches,
                    widthInches = widthInches
                )
            },
            onSuccessState = { state, opening ->
                state.copy(
                    selectedOpeningId = opening.id,
                    selectedWallId = null,
                    openingDialog = null
                )
            },
            onFailureState = { state, message ->
                state.copy(
                    openingDialog = state.openingDialog?.copy(errorMessage = message),
                    errorMessage = message
                )
            }
        )
    }

    fun updateOpening(
        openingId: String,
        type: BlueprintOpeningType,
        offsetInches: Int,
        widthInches: Int
    ) {
        val bp = _uiState.value.blueprint ?: return
        val existing = bp.openingById(openingId)
        val wall = existing?.let { bp.wallById(it.wallId) }
        val isWidthChanged = existing == null || existing.widthInches != widthInches

        if (isWidthChanged && wall != null) {
            val validation = MemoryPalaceBlueprintGeometry.validateOpeningResize(
                wall = wall,
                openingType = type,
                offsetInches = offsetInches,
                newWidthInches = widthInches,
                existingOpeningsOnWall = bp.openingsForWall(wall.id),
                ignoreOpeningId = openingId
            )
            if (validation is BlueprintValidationResult.Invalid) {
                DiagnosticRepository.log(
                    severity = LogSeverity.WARNING,
                    source = "BlueprintEditor",
                    description = "Opening resize rejected (roomId=${bp.roomId}, openingId=$openingId, widthIn=$widthInches, code=${validation.code}): ${validation.message}",
                    stage = "BLUEPRINT_SAVE_FAILED"
                )
                _uiState.update { state ->
                    state.copy(
                        openingDialog = state.openingDialog?.copy(errorMessage = validation.message),
                        errorMessage = validation.message
                    )
                }
                return
            }
        }

        val previousWidth = existing?.widthInches
        val opName = if (isWidthChanged) "OPENING_RESIZE" else "OPENING_EDIT"
        val stage = if (isWidthChanged) "OPENING_RESIZED" else "OPENING_UPDATED"
        runPersistedMutation(
            operationName = opName,
            successStage = stage,
            successLogDetail = { opening ->
                "roomId=${bp.roomId}, wallId=${opening.wallId}, openingId=${opening.id}, type=${opening.type.storageKey}, prevWidthIn=${previousWidth ?: -1}, newWidthIn=${opening.widthInches}, offsetIn=${opening.offsetInches}"
            },
            statusOnSuccess = { opening ->
                if (isWidthChanged) {
                    "${opening.type.displayLabel} resized to ${MemoryPalaceBlueprintGeometry.formatOpeningWidthSummary(opening.widthInches)}."
                } else {
                    "${opening.type.displayLabel} updated (${MemoryPalaceBlueprintGeometry.formatOpeningWidthSummary(opening.widthInches)})."
                }
            },
            action = {
                repository.updateOpening(
                    openingId = openingId,
                    type = type,
                    offsetInches = offsetInches,
                    widthInches = widthInches
                )
            },
            onSuccessState = { state, opening ->
                state.copy(
                    selectedOpeningId = opening.id,
                    selectedWallId = null,
                    openingDialog = null
                )
            },
            onFailureState = { state, message ->
                state.copy(
                    openingDialog = state.openingDialog?.copy(errorMessage = message),
                    errorMessage = message
                )
            }
        )
    }

    /**
     * Resizes an existing Door or Window by a signed multiple of 12 inches (1 grid tile),
     * validating minimum width, wall boundaries, and sibling opening non-overlap before saving.
     */
    fun resizeOpeningByDelta(openingId: String, deltaInches: Int) {
        val bp = _uiState.value.blueprint ?: return
        val existing = bp.openingById(openingId) ?: return
        val increment = BlueprintCoordinateConvention.OPENING_WIDTH_INCREMENT_INCHES
        if (deltaInches == 0 || deltaInches % increment != 0) {
            val msg = "Opening resize step must be a multiple of $increment inches (1 tile)."
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "BlueprintEditor",
                description = "Opening resize rejected (roomId=${bp.roomId}, openingId=$openingId, deltaIn=$deltaInches): $msg",
                stage = "BLUEPRINT_SAVE_FAILED"
            )
            _uiState.update { it.copy(errorMessage = msg) }
            return
        }
        resizeOpening(openingId = openingId, newWidthInches = existing.widthInches + deltaInches)
    }

    /**
     * Resizes an existing Door or Window to [newWidthInches] in 12-inch (1-tile) increments,
     * persisting cleanly and preserving Undo/Redo history.
     */
    fun resizeOpening(openingId: String, newWidthInches: Int) {
        val bp = _uiState.value.blueprint ?: return
        val existing = bp.openingById(openingId) ?: return
        updateOpening(
            openingId = existing.id,
            type = existing.type,
            offsetInches = existing.offsetInches,
            widthInches = newWidthInches
        )
    }

    /**
     * Moves an existing Door or Window along its owning wall to [newOffsetInches] while
     * preserving width and wall attachment. Invalid moves are rejected cleanly without
     * persisting geometry or creating an undo entry.
     */
    fun moveOpening(openingId: String, newOffsetInches: Int) {
        val bp = _uiState.value.blueprint ?: return
        val existing = bp.openingById(openingId)
        val wall = existing?.let { bp.wallById(it.wallId) }
        if (existing == null || wall == null) {
            val msg = "Opening or owning wall could not be found."
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "BlueprintEditor",
                description = "Opening move rejected (roomId=${bp.roomId}, openingId=$openingId): $msg",
                stage = "BLUEPRINT_SAVE_FAILED"
            )
            _uiState.update { it.copy(openingDragPreview = null, errorMessage = msg) }
            return
        }

        val validation = MemoryPalaceBlueprintGeometry.validateOpeningMove(
            wall = wall,
            opening = existing,
            newOffsetInches = newOffsetInches,
            existingOpeningsOnWall = bp.openingsForWall(wall.id)
        )
        if (validation is BlueprintValidationResult.Invalid) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "BlueprintEditor",
                description = "Opening move rejected (roomId=${bp.roomId}, openingId=$openingId, targetOffsetIn=$newOffsetInches, code=${validation.code}): ${validation.message}",
                stage = "BLUEPRINT_SAVE_FAILED"
            )
            _uiState.update {
                it.copy(
                    openingDragPreview = null,
                    errorMessage = validation.message,
                    statusMessage = null
                )
            }
            return
        }

        if (newOffsetInches == existing.offsetInches) {
            _uiState.update { it.copy(openingDragPreview = null, errorMessage = null) }
            return
        }

        val previousOffset = existing.offsetInches
        runPersistedMutation(
            operationName = "OPENING_MOVE",
            successStage = "OPENING_MOVED",
            successLogDetail = { moved ->
                "roomId=${bp.roomId}, wallId=${moved.wallId}, openingId=${moved.id}, type=${moved.type.storageKey}, prevOffsetIn=$previousOffset, newOffsetIn=${moved.offsetInches}, widthIn=${moved.widthInches}"
            },
            statusOnSuccess = { moved ->
                "${moved.type.displayLabel} moved to offset ${moved.offsetInches} in."
            },
            action = {
                repository.updateOpening(
                    openingId = existing.id,
                    type = existing.type,
                    offsetInches = newOffsetInches,
                    widthInches = existing.widthInches
                )
            },
            onSuccessState = { state, moved ->
                state.copy(
                    selectedOpeningId = moved.id,
                    selectedWallId = null,
                    openingDragPreview = null,
                    openingDialog = null
                )
            },
            onFailureState = { state, message ->
                state.copy(
                    openingDragPreview = null,
                    errorMessage = message
                )
            }
        )
    }

    fun deleteOpening(openingId: String) {
        val bp = _uiState.value.blueprint
        val existing = bp?.openingById(openingId)
        val roomId = bp?.roomId ?: "unknown"
        runPersistedMutation(
            operationName = "OPENING_DELETE",
            successStage = "OPENING_DELETED",
            successLogDetail = {
                "roomId=$roomId, openingId=$openingId, type=${existing?.type?.storageKey ?: "UNKNOWN"}"
            },
            statusOnSuccess = { "Opening deleted." },
            action = { repository.deleteOpening(openingId) },
            onSuccessState = { state, _ ->
                state.copy(
                    selectedOpeningId = if (state.selectedOpeningId == openingId) null else state.selectedOpeningId
                )
            }
        )
    }

    fun startEditingSelectedFurniture() {
        val furnitureId = _uiState.value.selectedFurnitureId ?: return
        startEditingFurniture(furnitureId)
    }

    fun startEditingFurniture(furnitureId: String) {
        val bp = _uiState.value.blueprint ?: return
        val item = bp.furnitureById(furnitureId) ?: return
        activeOpeningDrag = null
        activeFurniturePaintStroke = null
        val validation = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = item.category,
            cells = item.cells,
            dimensions = bp.dimensions,
            existingWalls = bp.walls,
            existingFurniture = bp.furniture,
            ignoreFurnitureId = item.id
        )
        _uiState.update {
            it.copy(
                activeTool = BlueprintEditorTool.FURNITURE,
                selectedFurnitureCategory = item.category,
                selectedFurnitureId = item.id,
                selectedWallId = null,
                selectedOpeningId = null,
                furnitureDraft = FurnitureDraftState(
                    editingFurnitureId = item.id,
                    category = item.category,
                    cells = item.cells,
                    initialCells = item.cells,
                    validation = validation,
                    isLiveDragPreview = false
                ),
                errorMessage = null,
                statusMessage = if (item.category.isSingleTileFixed) {
                    "Tap or drag to move ${item.category.displayLabel}."
                } else {
                    "Tap or drag tiles to reshape ${item.category.displayLabel}, then Save."
                }
            )
        }
    }

    fun cancelFurnitureDraft() {
        activeFurniturePaintStroke = null
        _uiState.update {
            it.copy(
                furnitureDraft = null,
                errorMessage = null,
                statusMessage = null
            )
        }
    }

    fun saveFurnitureDraft() {
        val state = _uiState.value
        val bp = state.blueprint ?: return
        val draft = state.furnitureDraft ?: return
        val normalized = MemoryPalaceBlueprintGeometry.normalizeFurnitureCells(draft.cells)
        val validation = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = draft.category,
            cells = normalized,
            dimensions = bp.dimensions,
            existingWalls = bp.walls,
            existingFurniture = bp.furniture,
            ignoreFurnitureId = draft.editingFurnitureId
        )
        if (validation is BlueprintValidationResult.Invalid) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "BlueprintEditor",
                description = "Furniture draft save rejected (roomId=${bp.roomId}, category=${draft.category.storageKey}, code=${validation.code}): ${validation.message}",
                stage = "BLUEPRINT_SAVE_FAILED"
            )
            _uiState.update {
                it.copy(
                    furnitureDraft = draft.copy(validation = validation),
                    errorMessage = validation.message
                )
            }
            return
        }

        val editingId = draft.editingFurnitureId
        if (editingId == null) {
            runPersistedMutation(
                operationName = "FURNITURE_PLACE",
                successStage = "FURNITURE_PLACED",
                successLogDetail = { item ->
                    "roomId=${bp.roomId}, furnitureId=${item.id}, category=${item.category.storageKey}, tiles=${item.tileCount}"
                },
                statusOnSuccess = { item ->
                    "${item.category.displayLabel} placed (${item.tileCount} tile${if (item.tileCount == 1) "" else "s"})."
                },
                action = {
                    repository.addFurniture(
                        roomId = bp.roomId,
                        category = draft.category,
                        cells = normalized
                    )
                },
                onSuccessState = { s, item ->
                    s.copy(
                        selectedFurnitureId = item.id,
                        selectedFurnitureCategory = item.category,
                        selectedWallId = null,
                        selectedOpeningId = null,
                        furnitureDraft = null
                    )
                }
            )
        } else {
            val existing = bp.furnitureById(editingId)
            if (existing != null && existing.cells == normalized) {
                _uiState.update { it.copy(furnitureDraft = null, errorMessage = null) }
                return
            }
            runPersistedMutation(
                operationName = "FURNITURE_EDIT",
                successStage = "FURNITURE_EDITED",
                successLogDetail = { item ->
                    "roomId=${bp.roomId}, furnitureId=${item.id}, category=${item.category.storageKey}, tiles=${item.tileCount}"
                },
                statusOnSuccess = { item ->
                    "${item.category.displayLabel} updated (${item.tileCount} tile${if (item.tileCount == 1) "" else "s"})."
                },
                action = {
                    repository.updateFurnitureFootprint(
                        furnitureId = editingId,
                        cells = normalized
                    )
                },
                onSuccessState = { s, item ->
                    s.copy(
                        selectedFurnitureId = item.id,
                        selectedFurnitureCategory = item.category,
                        selectedWallId = null,
                        selectedOpeningId = null,
                        furnitureDraft = null
                    )
                }
            )
        }
    }

    fun deleteFurniture(furnitureId: String) {
        val bp = _uiState.value.blueprint
        val existing = bp?.furnitureById(furnitureId)
        val roomId = bp?.roomId ?: "unknown"
        runPersistedMutation(
            operationName = "FURNITURE_DELETE",
            successStage = "FURNITURE_DELETED",
            successLogDetail = {
                "roomId=$roomId, furnitureId=$furnitureId, category=${existing?.category?.storageKey ?: "UNKNOWN"}"
            },
            statusOnSuccess = {
                "${existing?.category?.displayLabel ?: "Furniture"} deleted."
            },
            action = { repository.deleteFurniture(furnitureId) },
            onSuccessState = { state, _ ->
                state.copy(
                    selectedFurnitureId = if (state.selectedFurnitureId == furnitureId) null else state.selectedFurnitureId,
                    furnitureDraft = if (state.furnitureDraft?.editingFurnitureId == furnitureId) null else state.furnitureDraft
                )
            }
        )
    }

    private fun commitSingleTileFurniture(
        category: BlueprintFurnitureCategory,
        cell: BlueprintGridPoint,
        editingFurnitureId: String?,
        fallbackStroke: ActiveFurniturePaintStroke?
    ) {
        val bp = _uiState.value.blueprint ?: return
        val candidateCells = listOf(cell)
        val validation = MemoryPalaceBlueprintGeometry.validateFurniture(
            category = category,
            cells = candidateCells,
            dimensions = bp.dimensions,
            existingWalls = bp.walls,
            existingFurniture = bp.furniture,
            ignoreFurnitureId = editingFurnitureId
        )
        if (validation is BlueprintValidationResult.Invalid) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "BlueprintEditor",
                description = "Single-tile furniture placement rejected (roomId=${bp.roomId}, category=${category.storageKey}, code=${validation.code}): ${validation.message}",
                stage = "BLUEPRINT_SAVE_FAILED"
            )
            if (fallbackStroke != null) {
                restorePreStrokeDraftOnFailure(fallbackStroke, bp, validation.message)
            } else {
                _uiState.update { it.copy(errorMessage = validation.message, statusMessage = null) }
            }
            return
        }

        if (editingFurnitureId == null) {
            runPersistedMutation(
                operationName = "FURNITURE_PLACE",
                successStage = "FURNITURE_PLACED",
                successLogDetail = { item ->
                    "roomId=${bp.roomId}, furnitureId=${item.id}, category=${item.category.storageKey}, cell=(${cell.x},${cell.y})"
                },
                statusOnSuccess = { item ->
                    "${item.category.displayLabel} placed at (${cell.x}, ${cell.y})."
                },
                action = {
                    repository.addFurniture(
                        roomId = bp.roomId,
                        category = category,
                        cells = candidateCells
                    )
                },
                onSuccessState = { state, item ->
                    state.copy(
                        selectedFurnitureId = item.id,
                        selectedWallId = null,
                        selectedOpeningId = null,
                        furnitureDraft = null
                    )
                },
                onFailureState = { state, message ->
                    state.copy(furnitureDraft = null, errorMessage = message)
                }
            )
        } else {
            val existing = bp.furnitureById(editingFurnitureId)
            if (existing != null && existing.cells == candidateCells) {
                _uiState.update { it.copy(furnitureDraft = null, errorMessage = null) }
                return
            }
            runPersistedMutation(
                operationName = "FURNITURE_EDIT",
                successStage = "FURNITURE_EDITED",
                successLogDetail = { item ->
                    "roomId=${bp.roomId}, furnitureId=${item.id}, category=${item.category.storageKey}, cell=(${cell.x},${cell.y})"
                },
                statusOnSuccess = { item ->
                    "${item.category.displayLabel} moved to (${cell.x}, ${cell.y})."
                },
                action = {
                    repository.updateFurnitureFootprint(
                        furnitureId = editingFurnitureId,
                        cells = candidateCells
                    )
                },
                onSuccessState = { state, item ->
                    state.copy(
                        selectedFurnitureId = item.id,
                        selectedWallId = null,
                        selectedOpeningId = null,
                        furnitureDraft = null
                    )
                },
                onFailureState = { state, message ->
                    state.copy(furnitureDraft = null, errorMessage = message)
                }
            )
        }
    }

    private fun restorePreStrokeDraftOnFailure(
        stroke: ActiveFurniturePaintStroke,
        bp: RoomBlueprint,
        errorMessage: String
    ) {
        val restoredDraft = if (stroke.hadDraftBeforeStroke) {
            FurnitureDraftState(
                editingFurnitureId = stroke.editingFurnitureId,
                category = stroke.category,
                cells = stroke.preStrokeCells,
                initialCells = stroke.initialCells,
                validation = MemoryPalaceBlueprintGeometry.validateFurniture(
                    category = stroke.category,
                    cells = stroke.preStrokeCells,
                    dimensions = bp.dimensions,
                    existingWalls = bp.walls,
                    existingFurniture = bp.furniture,
                    ignoreFurnitureId = stroke.editingFurnitureId
                ),
                isLiveDragPreview = false
            )
        } else {
            null
        }
        _uiState.update {
            it.copy(
                furnitureDraft = restoredDraft,
                errorMessage = errorMessage,
                statusMessage = null
            )
        }
    }

    private fun rawWorldTilePoint(worldX: Double, worldY: Double): BlueprintGridPoint? {
        if (!worldX.isFinite() || !worldY.isFinite()) return null
        return BlueprintGridPoint(floor(worldX).toInt(), floor(worldY).toInt())
    }

    fun updateDimensions(widthGridUnits: Int, heightGridUnits: Int) {
        val bp = _uiState.value.blueprint ?: return
        runPersistedMutation(
            operationName = "DIMENSIONS_UPDATE",
            successStage = "DIMENSIONS_UPDATED",
            successLogDetail = { updated ->
                "roomId=${bp.roomId}, size=${updated.dimensions.widthGridUnits}x${updated.dimensions.heightGridUnits}ft"
            },
            statusOnSuccess = { updated ->
                "Room resized to ${updated.dimensions.widthGridUnits}×${updated.dimensions.heightGridUnits} ft."
            },
            action = {
                repository.updateDimensions(
                    roomId = bp.roomId,
                    widthGridUnits = widthGridUnits,
                    heightGridUnits = heightGridUnits
                )
            },
            onSuccessState = { state, _ ->
                state.copy(
                    showDimensionsDialog = false,
                    dimensionsDialogError = null
                )
            },
            onFailureState = { state, message ->
                state.copy(
                    dimensionsDialogError = message,
                    errorMessage = message
                )
            }
        )
    }

    // -------------------------------------------------------------------------
    // DIALOG CONTROLS
    // -------------------------------------------------------------------------

    fun openDimensionsDialog() {
        _uiState.update {
            it.copy(
                showDimensionsDialog = true,
                dimensionsDialogError = null
            )
        }
    }

    fun dismissDimensionsDialog() {
        _uiState.update {
            it.copy(
                showDimensionsDialog = false,
                dimensionsDialogError = null
            )
        }
    }

    fun openEditWallDialog(wallId: String) {
        val wall = _uiState.value.blueprint?.wallById(wallId) ?: return
        _uiState.update {
            it.copy(
                wallEditDialog = WallEditDialogState(
                    wallId = wall.id,
                    startX = wall.start.x,
                    startY = wall.start.y,
                    endX = wall.end.x,
                    endY = wall.end.y,
                    thicknessInches = wall.thicknessInches
                ),
                errorMessage = null
            )
        }
    }

    fun dismissWallEditDialog() {
        _uiState.update { it.copy(wallEditDialog = null) }
    }

    fun openAddOpeningDialog(wallId: String, type: BlueprintOpeningType) {
        val bp = _uiState.value.blueprint ?: return
        val wall = bp.wallById(wallId) ?: return
        val maxLen = MemoryPalaceBlueprintGeometry.maxUsableWallLengthInches(wall.start, wall.end)
        val step = BlueprintCoordinateConvention.OPENING_WIDTH_INCREMENT_INCHES
        val maxSnappedWidth = (maxLen / step) * step
        val initialWidth = type.defaultWidthInches
            .coerceAtMost(maxSnappedWidth)
            .coerceAtLeast(BlueprintCoordinateConvention.MIN_OPENING_WIDTH_INCHES)
        val existingOpenings = bp.openingsForWall(wallId)
        val suggestedOffset = MemoryPalaceBlueprintGeometry.findBestOpeningOffsetInches(
            wall = wall,
            openingType = type,
            widthInches = initialWidth,
            existingOpeningsOnWall = existingOpenings,
            preferredCenterInches = wall.lengthInches / 2.0
        ) ?: 0
        _uiState.update {
            it.copy(
                openingDialog = OpeningEditDialogState(
                    wallId = wallId,
                    openingId = null,
                    wallLengthInches = maxLen,
                    type = type,
                    offsetInches = suggestedOffset,
                    widthInches = initialWidth
                ),
                errorMessage = null
            )
        }
    }

    fun openEditOpeningDialog(openingId: String) {
        val bp = _uiState.value.blueprint ?: return
        val opening = bp.openingById(openingId) ?: return
        val wall = bp.wallById(opening.wallId) ?: return
        val maxLen = MemoryPalaceBlueprintGeometry.maxUsableWallLengthInches(wall.start, wall.end)
        _uiState.update {
            it.copy(
                openingDialog = OpeningEditDialogState(
                    wallId = wall.id,
                    openingId = opening.id,
                    wallLengthInches = maxLen,
                    type = opening.type,
                    offsetInches = opening.offsetInches,
                    widthInches = opening.widthInches
                ),
                errorMessage = null
            )
        }
    }

    fun dismissOpeningDialog() {
        _uiState.update { it.copy(openingDialog = null) }
    }

    // -------------------------------------------------------------------------
    // SAFE PERSISTED UNDO / REDO
    // -------------------------------------------------------------------------

    fun undo() {
        viewModelScope.launch {
            operationMutex.withLock {
                activeOpeningDrag = null
                activeFurniturePaintStroke = null
                val current = _uiState.value.blueprint ?: return@withLock
                val target = undoStack.removeLastOrNull() ?: return@withLock
                _uiState.update {
                    it.copy(
                        isSaving = true,
                        errorMessage = null,
                        openingDragPreview = null,
                        furnitureDraft = null
                    )
                }

                val result = withContext(ioDispatcher) {
                    repository.restoreBlueprintSnapshot(target)
                }
                result.fold(
                    onSuccess = { restored ->
                        pushBounded(redoStack, current)
                        DiagnosticRepository.log(
                            severity = LogSeverity.INFO,
                            source = "BlueprintEditor",
                            description = "Undo applied (roomId=${current.roomId}, walls=${restored.walls.size}, openings=${restored.openings.size}, furniture=${restored.furniture.size})",
                            stage = "BLUEPRINT_UNDO"
                        )
                        _uiState.update { state ->
                            state.copy(
                                blueprint = restored,
                                isSaving = false,
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty(),
                                pendingWallStart = null,
                                previewWallEnd = null,
                                previewWallValidation = null,
                                openingDragPreview = null,
                                furnitureDraft = null,
                                selectedWallId = state.selectedWallId?.takeIf { restored.wallById(it) != null },
                                selectedOpeningId = state.selectedOpeningId?.takeIf { restored.openingById(it) != null },
                                selectedFurnitureId = state.selectedFurnitureId?.takeIf { restored.furnitureById(it) != null },
                                statusMessage = "Undid last blueprint change."
                            )
                        }
                    },
                    onFailure = { error ->
                        pushBounded(undoStack, target)
                        val message = error.message ?: "Failed to undo change."
                        DiagnosticRepository.log(
                            severity = LogSeverity.ERROR,
                            source = "BlueprintEditor",
                            description = "Undo failed (roomId=${current.roomId}): $message",
                            stage = "BLUEPRINT_SAVE_FAILED",
                            throwable = error
                        )
                        _uiState.update { state ->
                            state.copy(
                                isSaving = false,
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty(),
                                errorMessage = message
                            )
                        }
                    }
                )
            }
        }
    }

    fun redo() {
        viewModelScope.launch {
            operationMutex.withLock {
                activeOpeningDrag = null
                activeFurniturePaintStroke = null
                val current = _uiState.value.blueprint ?: return@withLock
                val target = redoStack.removeLastOrNull() ?: return@withLock
                _uiState.update {
                    it.copy(
                        isSaving = true,
                        errorMessage = null,
                        openingDragPreview = null,
                        furnitureDraft = null
                    )
                }

                val result = withContext(ioDispatcher) {
                    repository.restoreBlueprintSnapshot(target)
                }
                result.fold(
                    onSuccess = { restored ->
                        pushBounded(undoStack, current)
                        DiagnosticRepository.log(
                            severity = LogSeverity.INFO,
                            source = "BlueprintEditor",
                            description = "Redo applied (roomId=${current.roomId}, walls=${restored.walls.size}, openings=${restored.openings.size}, furniture=${restored.furniture.size})",
                            stage = "BLUEPRINT_REDO"
                        )
                        _uiState.update { state ->
                            state.copy(
                                blueprint = restored,
                                isSaving = false,
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty(),
                                pendingWallStart = null,
                                previewWallEnd = null,
                                previewWallValidation = null,
                                openingDragPreview = null,
                                furnitureDraft = null,
                                selectedWallId = state.selectedWallId?.takeIf { restored.wallById(it) != null },
                                selectedOpeningId = state.selectedOpeningId?.takeIf { restored.openingById(it) != null },
                                selectedFurnitureId = state.selectedFurnitureId?.takeIf { restored.furnitureById(it) != null },
                                statusMessage = "Redid blueprint change."
                            )
                        }
                    },
                    onFailure = { error ->
                        pushBounded(redoStack, target)
                        val message = error.message ?: "Failed to redo change."
                        DiagnosticRepository.log(
                            severity = LogSeverity.ERROR,
                            source = "BlueprintEditor",
                            description = "Redo failed (roomId=${current.roomId}): $message",
                            stage = "BLUEPRINT_SAVE_FAILED",
                            throwable = error
                        )
                        _uiState.update { state ->
                            state.copy(
                                isSaving = false,
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty(),
                                errorMessage = message
                            )
                        }
                    }
                )
            }
        }
    }

    // -------------------------------------------------------------------------
    // INTERNAL EXECUTION HELPER
    // -------------------------------------------------------------------------

    private fun <T> runPersistedMutation(
        operationName: String,
        successStage: String,
        successLogDetail: (T) -> String,
        statusOnSuccess: (T) -> String,
        action: suspend () -> Result<T>,
        onSuccessState: (RoomBlueprintUiState, T) -> RoomBlueprintUiState = { state, _ -> state },
        onFailureState: (RoomBlueprintUiState, String) -> RoomBlueprintUiState = { state, message ->
            state.copy(errorMessage = message)
        }
    ) {
        viewModelScope.launch {
            operationMutex.withLock {
                val requestGeneration = loadGeneration
                val beforeSnapshot = _uiState.value.blueprint ?: return@withLock
                _uiState.update { it.copy(isSaving = true, errorMessage = null, statusMessage = null) }

                val result = withContext(ioDispatcher) { action() }
                if (requestGeneration != loadGeneration || activeRequestRoomId != beforeSnapshot.roomId) {
                    return@withLock
                }
                result.fold(
                    onSuccess = { value ->
                        val refreshed = withContext(ioDispatcher) {
                            repository.loadBlueprint(beforeSnapshot.roomId).getOrNull()
                        }
                        if (requestGeneration != loadGeneration || activeRequestRoomId != beforeSnapshot.roomId) {
                            return@withLock
                        }
                        pushBounded(undoStack, beforeSnapshot)
                        redoStack.clear()
                        val detail = successLogDetail(value)
                        DiagnosticRepository.log(
                            severity = LogSeverity.INFO,
                            source = "BlueprintEditor",
                            description = "$operationName succeeded ($detail)",
                            stage = successStage
                        )
                        DiagnosticRepository.log(
                            severity = LogSeverity.DEBUG,
                            source = "BlueprintEditor",
                            description = "Blueprint save committed (roomId=${beforeSnapshot.roomId}, op=$operationName)",
                            stage = "BLUEPRINT_SAVE_SUCCESS"
                        )
                        _uiState.update { state ->
                            val nextBlueprint = refreshed ?: state.blueprint
                            val (clampedPanX, clampedPanY) = clampPanForState(
                                panX = state.viewportPanX,
                                panY = state.viewportPanY,
                                zoom = state.viewportZoom,
                                blueprint = nextBlueprint
                            )
                            val base = state.copy(
                                blueprint = nextBlueprint,
                                isSaving = false,
                                errorMessage = null,
                                statusMessage = statusOnSuccess(value),
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty(),
                                viewportPanX = clampedPanX,
                                viewportPanY = clampedPanY
                            )
                            onSuccessState(base, value)
                        }
                    },
                    onFailure = { error ->
                        val message = error.message ?: "Unable to save blueprint change."
                        DiagnosticRepository.log(
                            severity = LogSeverity.WARNING,
                            source = "BlueprintEditor",
                            description = "Blueprint save failed (roomId=${beforeSnapshot.roomId}, op=$operationName): $message",
                            stage = "BLUEPRINT_SAVE_FAILED",
                            throwable = error
                        )
                        _uiState.update { state ->
                            onFailureState(state.copy(isSaving = false), message)
                        }
                    }
                )
            }
        }
    }

    private fun pushBounded(stack: ArrayDeque<RoomBlueprint>, snapshot: RoomBlueprint) {
        stack.addLast(snapshot)
        while (stack.size > MAX_UNDO_DEPTH) {
            stack.removeFirst()
        }
    }
}
