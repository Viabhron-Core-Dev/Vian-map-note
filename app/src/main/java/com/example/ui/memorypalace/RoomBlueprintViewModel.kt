package com.example.ui.memorypalace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.memorypalace.BlueprintCoordinateConvention
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintValidationResult
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWallOpening
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.RoomBlueprint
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

enum class BlueprintEditorTool(val label: String) {
    SELECT("Select"),
    WALL("Wall"),
    DOOR("Door"),
    WINDOW("Window")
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
}

/**
 * Dedicated ViewModel for the Memory Palace Phase 2 2D Room Blueprint Editor.
 *
 * Manages room blueprint loading/observation, tool modes, snapped wall previews,
 * selection, explicit wall-with-openings deletion confirmation, dialog validation,
 * zoom/pan viewport state, and operation-level persisted Undo/Redo without performing
 * database writes during pointer drag gestures.
 */
class RoomBlueprintViewModel(
    private val repository: MemoryPalaceBlueprintRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private val _uiState = MutableStateFlow(RoomBlueprintUiState())
    val uiState: StateFlow<RoomBlueprintUiState> = _uiState.asStateFlow()

    private val operationMutex = Mutex()
    private val undoStack = ArrayDeque<RoomBlueprint>()
    private val redoStack = ArrayDeque<RoomBlueprint>()
    private var observeJob: Job? = null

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

    fun loadRoom(roomId: String) {
        val trimmedId = roomId.trim()
        if (trimmedId.isEmpty()) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    loadError = "Room ID must not be blank."
                )
            }
            return
        }

        observeJob?.cancel()
        undoStack.clear()
        redoStack.clear()
        _uiState.value = RoomBlueprintUiState(
            roomId = trimmedId,
            isLoading = true
        )

        viewModelScope.launch {
            val initResult = withContext(ioDispatcher) {
                repository.ensureBlueprintForRoom(trimmedId)
            }
            initResult.fold(
                onSuccess = { loaded ->
                    _uiState.update { state ->
                        state.copy(
                            roomId = trimmedId,
                            blueprint = loaded,
                            isLoading = false,
                            loadError = null,
                            canUndo = false,
                            canRedo = false
                        )
                    }
                    startObservingBlueprint(trimmedId)
                },
                onFailure = { error ->
                    _uiState.update { state ->
                        state.copy(
                            isLoading = false,
                            loadError = error.message ?: "Unable to load room blueprint."
                        )
                    }
                }
            )
        }
    }

    fun retryLoad() {
        val currentRoomId = _uiState.value.roomId ?: return
        loadRoom(currentRoomId)
    }

    private fun startObservingBlueprint(roomId: String) {
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            repository.observeBlueprint(roomId)
                .catch { error ->
                    _uiState.update { state ->
                        state.copy(
                            errorMessage = error.message ?: "Error observing blueprint updates."
                        )
                    }
                }
                .collect { updated ->
                    if (updated != null) {
                        _uiState.update { state ->
                            val validSelectedWall = state.selectedWallId?.takeIf { id ->
                                updated.wallById(id) != null
                            }
                            val validSelectedOpening = state.selectedOpeningId?.takeIf { id ->
                                updated.openingById(id) != null
                            }
                            state.copy(
                                blueprint = updated,
                                isLoading = false,
                                loadError = null,
                                selectedWallId = validSelectedWall,
                                selectedOpeningId = validSelectedOpening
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
        _uiState.update { state ->
            state.copy(
                activeTool = tool,
                pendingWallStart = if (tool == BlueprintEditorTool.WALL) state.pendingWallStart else null,
                previewWallEnd = if (tool == BlueprintEditorTool.WALL) state.previewWallEnd else null,
                previewWallValidation = if (tool == BlueprintEditorTool.WALL) state.previewWallValidation else null,
                errorMessage = null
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

    fun updateViewport(zoom: Float, panX: Float, panY: Float) {
        if (!zoom.isFinite() || !panX.isFinite() || !panY.isFinite()) return
        _uiState.update {
            it.copy(
                viewportZoom = zoom.coerceIn(MIN_VIEWPORT_ZOOM, MAX_VIEWPORT_ZOOM),
                viewportPanX = panX,
                viewportPanY = panY
            )
        }
    }

    fun zoomBy(factor: Float) {
        if (!factor.isFinite() || factor <= 0f) return
        _uiState.update {
            it.copy(
                viewportZoom = (it.viewportZoom * factor).coerceIn(MIN_VIEWPORT_ZOOM, MAX_VIEWPORT_ZOOM)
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

    fun clearSelection() {
        _uiState.update {
            it.copy(
                selectedWallId = null,
                selectedOpeningId = null
            )
        }
    }

    fun selectWall(wallId: String?) {
        _uiState.update {
            it.copy(
                selectedWallId = wallId,
                selectedOpeningId = null,
                errorMessage = null
            )
        }
    }

    fun selectOpening(openingId: String?) {
        _uiState.update {
            it.copy(
                selectedOpeningId = openingId,
                selectedWallId = null,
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
                existingWalls = bp.walls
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
                val hitOpening = MemoryPalaceBlueprintGeometry.findNearestOpeningAtWorldPoint(
                    worldX = worldX,
                    worldY = worldY,
                    blueprint = bp,
                    maxDistanceGridUnits = hitThresholdGridUnits
                )
                if (hitOpening != null) {
                    selectOpening(hitOpening.id)
                    return
                }
                val hitWall = MemoryPalaceBlueprintGeometry.findNearestWallAtWorldPoint(
                    worldX = worldX,
                    worldY = worldY,
                    walls = bp.walls,
                    maxDistanceGridUnits = hitThresholdGridUnits
                )
                if (hitWall != null) {
                    selectWall(hitWall.id)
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
        runPersistedMutation(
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
        runPersistedMutation(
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
        runPersistedMutation(
            statusOnSuccess = { opening ->
                "${opening.type.displayLabel} placed (${opening.widthInches} in)."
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
        runPersistedMutation(
            statusOnSuccess = { opening ->
                "${opening.type.displayLabel} updated (${opening.widthInches} in)."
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

    fun deleteOpening(openingId: String) {
        runPersistedMutation(
            statusOnSuccess = { "Opening deleted." },
            action = { repository.deleteOpening(openingId) },
            onSuccessState = { state, _ ->
                state.copy(
                    selectedOpeningId = if (state.selectedOpeningId == openingId) null else state.selectedOpeningId
                )
            }
        )
    }

    fun updateDimensions(widthGridUnits: Int, heightGridUnits: Int) {
        val bp = _uiState.value.blueprint ?: return
        runPersistedMutation(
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
        val initialWidth = type.defaultWidthInches.coerceAtMost(maxLen)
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
                val current = _uiState.value.blueprint ?: return@withLock
                val target = undoStack.removeLastOrNull() ?: return@withLock
                _uiState.update { it.copy(isSaving = true, errorMessage = null) }

                val result = withContext(ioDispatcher) {
                    repository.restoreBlueprintSnapshot(target)
                }
                result.fold(
                    onSuccess = { restored ->
                        pushBounded(redoStack, current)
                        _uiState.update { state ->
                            state.copy(
                                blueprint = restored,
                                isSaving = false,
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty(),
                                pendingWallStart = null,
                                previewWallEnd = null,
                                previewWallValidation = null,
                                selectedWallId = state.selectedWallId?.takeIf { restored.wallById(it) != null },
                                selectedOpeningId = state.selectedOpeningId?.takeIf { restored.openingById(it) != null },
                                statusMessage = "Undid last blueprint change."
                            )
                        }
                    },
                    onFailure = { error ->
                        pushBounded(undoStack, target)
                        _uiState.update { state ->
                            state.copy(
                                isSaving = false,
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty(),
                                errorMessage = error.message ?: "Failed to undo change."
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
                val current = _uiState.value.blueprint ?: return@withLock
                val target = redoStack.removeLastOrNull() ?: return@withLock
                _uiState.update { it.copy(isSaving = true, errorMessage = null) }

                val result = withContext(ioDispatcher) {
                    repository.restoreBlueprintSnapshot(target)
                }
                result.fold(
                    onSuccess = { restored ->
                        pushBounded(undoStack, current)
                        _uiState.update { state ->
                            state.copy(
                                blueprint = restored,
                                isSaving = false,
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty(),
                                pendingWallStart = null,
                                previewWallEnd = null,
                                previewWallValidation = null,
                                selectedWallId = state.selectedWallId?.takeIf { restored.wallById(it) != null },
                                selectedOpeningId = state.selectedOpeningId?.takeIf { restored.openingById(it) != null },
                                statusMessage = "Redid blueprint change."
                            )
                        }
                    },
                    onFailure = { error ->
                        pushBounded(redoStack, target)
                        _uiState.update { state ->
                            state.copy(
                                isSaving = false,
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty(),
                                errorMessage = error.message ?: "Failed to redo change."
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
        statusOnSuccess: (T) -> String,
        action: suspend () -> Result<T>,
        onSuccessState: (RoomBlueprintUiState, T) -> RoomBlueprintUiState = { state, _ -> state },
        onFailureState: (RoomBlueprintUiState, String) -> RoomBlueprintUiState = { state, message ->
            state.copy(errorMessage = message)
        }
    ) {
        viewModelScope.launch {
            operationMutex.withLock {
                val beforeSnapshot = _uiState.value.blueprint ?: return@withLock
                _uiState.update { it.copy(isSaving = true, errorMessage = null, statusMessage = null) }

                val result = withContext(ioDispatcher) { action() }
                result.fold(
                    onSuccess = { value ->
                        val refreshed = withContext(ioDispatcher) {
                            repository.loadBlueprint(beforeSnapshot.roomId).getOrNull()
                        }
                        pushBounded(undoStack, beforeSnapshot)
                        redoStack.clear()
                        _uiState.update { state ->
                            val base = state.copy(
                                blueprint = refreshed ?: state.blueprint,
                                isSaving = false,
                                errorMessage = null,
                                statusMessage = statusOnSuccess(value),
                                canUndo = undoStack.isNotEmpty(),
                                canRedo = redoStack.isNotEmpty()
                            )
                            onSuccessState(base, value)
                        }
                    },
                    onFailure = { error ->
                        val message = error.message ?: "Unable to save blueprint change."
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
