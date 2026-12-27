package com.example.ui.memorypalace

import android.graphics.Paint
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Bed
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Chair
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HorizontalRule
import androidx.compose.material.icons.filled.LocalFlorist
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.TableRestaurant
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.material.icons.filled.Window
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import com.example.R
import com.example.data.memorypalace.BlueprintCoordinateConvention
import com.example.data.memorypalace.BlueprintDoorOpening
import com.example.data.memorypalace.BlueprintFurnitureCategory
import com.example.data.memorypalace.BlueprintFurnitureItem
import com.example.data.memorypalace.BlueprintGridPoint
import com.example.data.memorypalace.BlueprintOpeningType
import com.example.data.memorypalace.BlueprintValidationResult
import com.example.data.memorypalace.BlueprintViewportTransform
import com.example.data.memorypalace.BlueprintWall
import com.example.data.memorypalace.BlueprintWallOpening
import com.example.data.memorypalace.BlueprintWindowOpening
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.RoomBlueprint
import com.example.ui.theme.IndicatorAlert
import com.example.ui.theme.SkyBlueBorder
import com.example.ui.theme.SkyBlueDim
import com.example.ui.theme.SkyBlueLight
import com.example.ui.theme.SkyBluePrimary
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.SurfaceWhite
import com.example.ui.theme.TextDarkMuted
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private val BlueprintDoorColor = Color(0xFFB45309)      // Warm architectural amber/bronze for Doors
private val BlueprintDoorTint = Color(0x33F59E0B)
private val BlueprintWindowColor = Color(0xFF0284C7)    // Crisp sky blue glass panes for Windows
private val BlueprintWindowTint = Color(0x260284C7)
private val BlueprintGridMinorColor = Color(0xFFE2E8F0)
private val BlueprintGridMajorColor = Color(0xFFCBD5E1)
private val BlueprintGridDotColor = Color(0xFF94A3B8)
private val BlueprintFurnitureChairColor = Color(0xFFD97706)
private val BlueprintFurnitureVaseColor = Color(0xFF0D9488)
private val BlueprintFurnitureSofaColor = Color(0xFF4F46E5)
private val BlueprintFurnitureBedColor = Color(0xFF7C3AED)
private val BlueprintFurnitureTableColor = Color(0xFF0369A1)

private fun furnitureCategoryColor(category: BlueprintFurnitureCategory): Color = when (category) {
    BlueprintFurnitureCategory.CHAIR_STOOL -> BlueprintFurnitureChairColor
    BlueprintFurnitureCategory.VASE -> BlueprintFurnitureVaseColor
    BlueprintFurnitureCategory.SOFA -> BlueprintFurnitureSofaColor
    BlueprintFurnitureCategory.BED -> BlueprintFurnitureBedColor
    BlueprintFurnitureCategory.TABLE -> BlueprintFurnitureTableColor
}

private fun furnitureCategoryShortCode(category: BlueprintFurnitureCategory): String = when (category) {
    BlueprintFurnitureCategory.CHAIR_STOOL -> "CH"
    BlueprintFurnitureCategory.VASE -> "VS"
    BlueprintFurnitureCategory.SOFA -> "SF"
    BlueprintFurnitureCategory.BED -> "BD"
    BlueprintFurnitureCategory.TABLE -> "TB"
}

private fun furnitureCategoryShortLabel(category: BlueprintFurnitureCategory): String = when (category) {
    BlueprintFurnitureCategory.CHAIR_STOOL -> "Chair"
    BlueprintFurnitureCategory.VASE -> "Vase"
    BlueprintFurnitureCategory.SOFA -> "Sofa"
    BlueprintFurnitureCategory.BED -> "Bed"
    BlueprintFurnitureCategory.TABLE -> "Table"
}

private fun furnitureCategoryIcon(category: BlueprintFurnitureCategory): ImageVector = when (category) {
    BlueprintFurnitureCategory.CHAIR_STOOL -> Icons.Filled.Chair
    BlueprintFurnitureCategory.VASE -> Icons.Filled.LocalFlorist
    BlueprintFurnitureCategory.SOFA -> Icons.Filled.Weekend
    BlueprintFurnitureCategory.BED -> Icons.Filled.Bed
    BlueprintFurnitureCategory.TABLE -> Icons.Filled.TableRestaurant
}

/**
 * Full-screen 2D Room Blueprint Editor for Memory Palace Phase 2.
 *
 * Uses a room-local 1 ft = 12 in square grid (strict 1:1 aspect ratio), integer grid-intersection
 * snapping, pan/zoom gestures, distinct door/window rendering interrupting walls, explicit
 * wall-with-openings deletion confirmation, and direct persisted Undo/Redo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomBlueprintEditorScreen(
    viewModel: RoomBlueprintViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpen3dView: (() -> Unit)? = null
) {
    val uiState by viewModel.uiState.collectAsState()
    var showHelpDialog by remember { mutableStateOf(false) }

    BackHandler {
        if (showHelpDialog) {
            showHelpDialog = false
        } else {
            onNavigateBack()
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("blueprint_editor_root"),
        containerColor = SurfaceOffWhite,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = SurfaceWhite,
                    titleContentColor = TextDarkPrimary,
                    navigationIconContentColor = TextDarkPrimary,
                    actionIconContentColor = TextDarkPrimary
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("blueprint_editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.blueprint_editor_back_cd)
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = uiState.blueprint?.roomName?.ifBlank { "Untitled Room" }
                                ?: stringResource(R.string.blueprint_editor_title_fallback),
                            fontSize = 16.sp,
                            lineHeight = 20.sp,
                            letterSpacing = 0.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextDarkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("blueprint_editor_room_title")
                        )
                        val dims = uiState.blueprint?.dimensions
                        if (dims != null) {
                            Text(
                                text = "${dims.widthGridUnits} × ${dims.heightGridUnits} ft · 1 ft (12 in) grid",
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                letterSpacing = 0.sp,
                                color = TextDarkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("blueprint_editor_dimensions_subtitle")
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.undo() },
                        enabled = uiState.canUndo && !uiState.isSaving,
                        modifier = Modifier.testTag("blueprint_action_undo")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.blueprint_action_undo_cd)
                        )
                    }
                    IconButton(
                        onClick = { viewModel.redo() },
                        enabled = uiState.canRedo && !uiState.isSaving,
                        modifier = Modifier.testTag("blueprint_action_redo")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = stringResource(R.string.blueprint_action_redo_cd)
                        )
                    }
                    IconButton(
                        onClick = { viewModel.resetViewport() },
                        enabled = uiState.blueprint != null,
                        modifier = Modifier.testTag("blueprint_action_reset_view")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CenterFocusStrong,
                            contentDescription = stringResource(R.string.blueprint_action_reset_view_cd)
                        )
                    }
                    IconButton(
                        onClick = { viewModel.openDimensionsDialog() },
                        enabled = uiState.blueprint != null && !uiState.isSaving,
                        modifier = Modifier.testTag("blueprint_action_dimensions")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AspectRatio,
                            contentDescription = stringResource(R.string.blueprint_action_dimensions_cd)
                        )
                    }
                }
            )
        },
        bottomBar = {
            val bp = uiState.blueprint
            if (bp != null) {
                BlueprintBottomInspectorBar(
                    blueprint = bp,
                    selectedWall = uiState.selectedWall,
                    selectedOpening = uiState.selectedOpening,
                    selectedFurniture = uiState.selectedFurniture,
                    openingDragPreview = uiState.openingDragPreview,
                    isSaving = uiState.isSaving,
                    onEditWall = { viewModel.openEditWallDialog(it.id) },
                    onAddDoorToWall = { viewModel.openAddOpeningDialog(it.id, BlueprintOpeningType.DOOR) },
                    onAddWindowToWall = { viewModel.openAddOpeningDialog(it.id, BlueprintOpeningType.WINDOW) },
                    onDeleteWall = { viewModel.requestDeleteWall(it.id) },
                    onResizeOpening = { opening, deltaInches ->
                        viewModel.resizeOpeningByDelta(opening.id, deltaInches)
                    },
                    onEditOpening = { viewModel.openEditOpeningDialog(it.id) },
                    onDeleteOpening = { viewModel.deleteOpening(it.id) },
                    onEditFurniture = { viewModel.startEditingFurniture(it.id) },
                    onDeleteFurniture = { viewModel.deleteFurniture(it.id) }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            when {
                uiState.isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("blueprint_loading_state"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = SkyBluePrimary)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.blueprint_loading_label),
                                fontSize = 14.sp,
                                color = TextDarkSecondary
                            )
                        }
                    }
                }

                uiState.loadError != null && uiState.blueprint == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                            .testTag("blueprint_load_error_state"),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = stringResource(R.string.blueprint_load_error_title),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextDarkPrimary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = uiState.loadError ?: "",
                                fontSize = 13.sp,
                                color = TextDarkSecondary
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { viewModel.retryLoad() },
                                colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary)
                            ) {
                                Text(stringResource(R.string.blueprint_action_retry))
                            }
                        }
                    }
                }

                uiState.blueprint != null -> {
                    val blueprint = uiState.blueprint!!
                    BlueprintToolbarStrip(
                        activeTool = uiState.activeTool,
                        selectedFurnitureCategory = uiState.selectedFurnitureCategory,
                        furnitureDraft = uiState.furnitureDraft,
                        pendingWallStart = uiState.pendingWallStart,
                        isSaving = uiState.isSaving,
                        onSelectTool = { viewModel.selectTool(it) },
                        onSelectFurnitureCategory = { viewModel.selectFurnitureCategory(it) },
                        onSaveFurnitureDraft = { viewModel.saveFurnitureDraft() },
                        onCancelFurnitureDraft = { viewModel.cancelFurnitureDraft() },
                        onCancelPendingWall = { viewModel.cancelPendingWall() },
                        onOpen3dView = onOpen3dView,
                        onOpenHelp = { showHelpDialog = true }
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        BlueprintInteractiveCanvas(
                            blueprint = blueprint,
                            uiState = uiState,
                            onCanvasTap = { wx, wy, snapped, threshold ->
                                viewModel.onCanvasTap(wx, wy, snapped, threshold)
                            },
                            onWallDragStart = { viewModel.onWallDragStart(it) },
                            onWallDragMove = { viewModel.onWallDragMove(it) },
                            onWallDragEnd = { viewModel.onWallDragEnd(it) },
                            onOpeningDragStart = { openingId, downWx, downWy ->
                                viewModel.onOpeningDragStart(openingId, downWx, downWy)
                            },
                            onOpeningDragMove = { wx, wy ->
                                viewModel.onOpeningDragMove(wx, wy)
                            },
                            onOpeningDragEnd = { wx, wy ->
                                viewModel.onOpeningDragEnd(wx, wy)
                            },
                            onOpeningDragCancel = {
                                viewModel.onOpeningDragCancel()
                            },
                            onFurniturePaintStart = { wx, wy ->
                                viewModel.onFurniturePaintStart(wx, wy)
                            },
                            onFurniturePaintMove = { wx, wy ->
                                viewModel.onFurniturePaintMove(wx, wy)
                            },
                            onFurniturePaintEnd = { wx, wy ->
                                viewModel.onFurniturePaintEnd(wx, wy)
                            },
                            onFurniturePaintCancel = {
                                viewModel.onFurniturePaintCancel()
                            },
                            onViewportChange = { zoom, panX, panY ->
                                viewModel.updateViewport(zoom, panX, panY)
                            },
                            onViewportMetricsChange = { widthPx, heightPx, paddingPx ->
                                viewModel.updateViewportMetrics(widthPx, heightPx, paddingPx)
                            },
                            onZoomIn = { viewModel.zoomBy(1.25f) },
                            onZoomOut = { viewModel.zoomBy(0.8f) },
                            modifier = Modifier.fillMaxSize()
                        )

                        BlueprintLiveFeedbackOverlay(
                            furnitureDraft = uiState.furnitureDraft,
                            openingDragPreview = uiState.openingDragPreview,
                            pendingWallStart = uiState.pendingWallStart,
                            previewWallEnd = uiState.previewWallEnd,
                            previewValidation = uiState.previewWallValidation,
                            isSaving = uiState.isSaving,
                            errorMessage = uiState.errorMessage,
                            statusMessage = uiState.statusMessage,
                            onDismissError = { viewModel.dismissError() },
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // DIALOGS
    // -------------------------------------------------------------------------

    val blueprintForDialogs = uiState.blueprint
    if (uiState.showDimensionsDialog && blueprintForDialogs != null) {
        RoomDimensionsDialog(
            currentWidth = blueprintForDialogs.dimensions.widthGridUnits,
            currentHeight = blueprintForDialogs.dimensions.heightGridUnits,
            errorMessage = uiState.dimensionsDialogError,
            onDismiss = { viewModel.dismissDimensionsDialog() },
            onConfirm = { width, height -> viewModel.updateDimensions(width, height) }
        )
    }

    val wallEditState = uiState.wallEditDialog
    if (wallEditState != null && blueprintForDialogs != null) {
        WallEditDialog(
            state = wallEditState,
            dimensions = blueprintForDialogs.dimensions,
            onDismiss = { viewModel.dismissWallEditDialog() },
            onConfirm = { start, end, thicknessInches ->
                viewModel.updateWall(wallEditState.wallId, start, end, thicknessInches)
            }
        )
    }

    val openingDialogState = uiState.openingDialog
    if (openingDialogState != null) {
        OpeningEditDialog(
            state = openingDialogState,
            onDismiss = { viewModel.dismissOpeningDialog() },
            onConfirm = { type, offsetInches, widthInches ->
                if (openingDialogState.openingId != null) {
                    viewModel.updateOpening(
                        openingId = openingDialogState.openingId,
                        type = type,
                        offsetInches = offsetInches,
                        widthInches = widthInches
                    )
                } else {
                    viewModel.createOpening(
                        wallId = openingDialogState.wallId,
                        type = type,
                        offsetInches = offsetInches,
                        widthInches = widthInches
                    )
                }
            }
        )
    }

    val deleteConfirmState = uiState.pendingWallDeleteConfirmation
    if (deleteConfirmState != null) {
        WallDeleteConfirmDialog(
            state = deleteConfirmState,
            onDismiss = { viewModel.dismissWallDeleteConfirmation() },
            onConfirm = { viewModel.confirmDeleteWallWithOpenings() }
        )
    }

    if (showHelpDialog) {
        BlueprintHelpDialog(onDismiss = { showHelpDialog = false })
    }
}

@Composable
private fun BlueprintToolbarStrip(
    activeTool: BlueprintEditorTool,
    selectedFurnitureCategory: BlueprintFurnitureCategory,
    furnitureDraft: FurnitureDraftState?,
    pendingWallStart: BlueprintGridPoint?,
    isSaving: Boolean,
    onSelectTool: (BlueprintEditorTool) -> Unit,
    onSelectFurnitureCategory: (BlueprintFurnitureCategory) -> Unit,
    onSaveFurnitureDraft: () -> Unit,
    onCancelFurnitureDraft: () -> Unit,
    onCancelPendingWall: () -> Unit,
    onOpen3dView: (() -> Unit)? = null,
    onOpenHelp: () -> Unit = {}
) {
    Surface(
        color = SurfaceWhite,
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("blueprint_toolbar")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ToolModeChip(
                        label = BlueprintEditorTool.SELECT.label,
                        icon = Icons.Filled.NearMe,
                        selected = activeTool == BlueprintEditorTool.SELECT,
                        tag = "blueprint_tool_select",
                        onClick = { onSelectTool(BlueprintEditorTool.SELECT) }
                    )
                    ToolModeChip(
                        label = BlueprintEditorTool.WALL.label,
                        icon = Icons.Filled.HorizontalRule,
                        selected = activeTool == BlueprintEditorTool.WALL,
                        tag = "blueprint_tool_wall",
                        onClick = { onSelectTool(BlueprintEditorTool.WALL) }
                    )
                    ToolModeChip(
                        label = BlueprintEditorTool.DOOR.label,
                        icon = Icons.Filled.DoorFront,
                        selected = activeTool == BlueprintEditorTool.DOOR,
                        tag = "blueprint_tool_door",
                        onClick = { onSelectTool(BlueprintEditorTool.DOOR) }
                    )
                    ToolModeChip(
                        label = BlueprintEditorTool.WINDOW.label,
                        icon = Icons.Filled.Window,
                        selected = activeTool == BlueprintEditorTool.WINDOW,
                        tag = "blueprint_tool_window",
                        onClick = { onSelectTool(BlueprintEditorTool.WINDOW) }
                    )
                    ToolModeChip(
                        label = BlueprintEditorTool.FURNITURE.label,
                        icon = Icons.Filled.Weekend,
                        selected = activeTool == BlueprintEditorTool.FURNITURE,
                        tag = "blueprint_tool_furniture",
                        onClick = { onSelectTool(BlueprintEditorTool.FURNITURE) }
                    )
                    if (pendingWallStart != null) {
                        TextButton(
                            onClick = onCancelPendingWall,
                            modifier = Modifier
                                .testTag("blueprint_cancel_pending_wall")
                                .heightIn(min = 48.dp)
                                .widthIn(min = 48.dp)
                        ) {
                            Text("Cancel Wall", fontSize = 12.sp, color = TextDarkSecondary)
                        }
                    }
                }
                VerticalDivider(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .height(28.dp),
                    color = SurfaceBorderLight
                )
                if (onOpen3dView != null) {
                    OutlinedButton(
                        onClick = onOpen3dView,
                        enabled = !isSaving,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        border = BorderStroke(1.dp, SkyBlueBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SkyBlueDim),
                        modifier = Modifier
                            .testTag("blueprint_action_open_3d")
                            .widthIn(min = 48.dp)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ViewInAr,
                            contentDescription = stringResource(R.string.blueprint_action_open_3d_cd),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = stringResource(R.string.blueprint_action_open_3d),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                IconButton(
                    onClick = onOpenHelp,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("blueprint_action_help")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = stringResource(R.string.blueprint_action_help_cd),
                        tint = TextDarkSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (activeTool == BlueprintEditorTool.FURNITURE || furnitureDraft != null) {
                val activeCategory = furnitureDraft?.category ?: selectedFurnitureCategory
                val showMultiTileDraftControls = furnitureDraft != null && !furnitureDraft.category.isSingleTileFixed
                val showSingleTileEditCancel = furnitureDraft != null &&
                    furnitureDraft.category.isSingleTileFixed &&
                    furnitureDraft.isEditingExisting &&
                    !furnitureDraft.isLiveDragPreview

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceWhite)
                        .padding(horizontal = 12.dp, vertical = 3.dp)
                        .testTag("blueprint_furniture_bar"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BlueprintFurnitureCategory.entries.forEach { category ->
                            val isCatSelected = activeCategory == category
                            val catColor = furnitureCategoryColor(category)
                            FilterChip(
                                selected = isCatSelected,
                                onClick = { onSelectFurnitureCategory(category) },
                                modifier = Modifier
                                    .testTag("blueprint_furniture_cat_${category.storageKey.lowercase()}")
                                    .widthIn(min = 48.dp)
                                    .heightIn(min = 48.dp)
                                    .semantics { this.selected = isCatSelected },
                                label = {
                                    Text(
                                        text = category.displayLabel,
                                        fontSize = 11.sp,
                                        fontWeight = if (isCatSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = furnitureCategoryIcon(category),
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = catColor.copy(alpha = 0.14f),
                                    selectedLabelColor = TextDarkPrimary,
                                    selectedLeadingIconColor = catColor,
                                    containerColor = SurfaceOffWhite,
                                    labelColor = TextDarkPrimary,
                                    iconColor = catColor
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = isCatSelected,
                                    borderColor = SurfaceBorderLight,
                                    selectedBorderColor = catColor
                                )
                            )
                        }
                    }

                    if (showMultiTileDraftControls || showSingleTileEditCancel) {
                        OutlinedButton(
                            onClick = onCancelFurnitureDraft,
                            enabled = !isSaving,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier
                                .testTag("blueprint_furniture_cancel")
                                .widthIn(min = 48.dp)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Cancel", fontSize = 11.sp, maxLines = 1)
                        }
                    }
                    if (showMultiTileDraftControls && furnitureDraft != null) {
                        Button(
                            onClick = onSaveFurnitureDraft,
                            enabled = furnitureDraft.validation.isValid && !isSaving,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                            modifier = Modifier
                                .testTag("blueprint_furniture_save")
                                .widthIn(min = 48.dp)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text("Save", fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
            }

            HorizontalDivider(color = SurfaceBorderLight)
        }
    }
}

@Composable
private fun BlueprintLiveFeedbackOverlay(
    furnitureDraft: FurnitureDraftState?,
    openingDragPreview: OpeningDragPreviewState?,
    pendingWallStart: BlueprintGridPoint?,
    previewWallEnd: BlueprintGridPoint?,
    previewValidation: BlueprintValidationResult?,
    isSaving: Boolean,
    errorMessage: String?,
    statusMessage: String?,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Live preview length, opening move, furniture feedback, saving & status strip (idle hints moved to Help)
    // Rendered as an overlay inside the canvas Box so starting a drag/preview never shifts canvas coordinates.
    val furnitureInvalid = furnitureDraft?.validation as? BlueprintValidationResult.Invalid
    val isInvalidHint = previewValidation is BlueprintValidationResult.Invalid ||
        openingDragPreview?.validation is BlueprintValidationResult.Invalid ||
        furnitureInvalid != null
    val liveFeedbackText: String? = when {
        furnitureDraft != null -> {
            val cat = furnitureDraft.category
            if (cat.isSingleTileFixed) {
                when {
                    furnitureInvalid != null -> "Cannot place ${cat.displayLabel}: ${furnitureInvalid.message}"
                    furnitureDraft.cells.isNotEmpty() -> {
                        val cell = furnitureDraft.cells.first()
                        "${cat.displayLabel} at (${cell.x}, ${cell.y}) — release to place"
                    }
                    else -> "Tap or drag a 1×1 tile to place ${cat.displayLabel}."
                }
            } else {
                when {
                    furnitureInvalid != null -> "${cat.displayLabel} (${furnitureDraft.cells.size} tile(s)) · ${furnitureInvalid.message}"
                    else -> "${cat.displayLabel}: ${furnitureDraft.cells.size} connected tile(s) ready — tap Save"
                }
            }
        }
        openingDragPreview != null -> {
            val dragInvalid = openingDragPreview.validation as? BlueprintValidationResult.Invalid
            if (dragInvalid != null) {
                "Invalid move (${openingDragPreview.candidateOffsetInches} in) · ${dragInvalid.message}"
            } else {
                "Moving ${openingDragPreview.openingType.displayLabel} · Offset ${openingDragPreview.candidateOffsetInches} in (was ${openingDragPreview.originalOffsetInches} in)"
            }
        }
        pendingWallStart != null && previewWallEnd != null && pendingWallStart != previewWallEnd -> {
            val len = MemoryPalaceBlueprintGeometry.wallLengthFeet(pendingWallStart, previewWallEnd)
            val lenLabel = MemoryPalaceBlueprintGeometry.formatLengthFeet(len)
            val invalidSuffix = (previewValidation as? BlueprintValidationResult.Invalid)?.let {
                " · Invalid: ${it.message}"
            } ?: ""
            "Preview (${pendingWallStart.x},${pendingWallStart.y}) → (${previewWallEnd.x},${previewWallEnd.y}) · $lenLabel$invalidSuffix"
        }
        pendingWallStart != null -> {
            "Wall start (${pendingWallStart.x}, ${pendingWallStart.y}) — tap or drag to another grid intersection"
        }
        else -> null
    }
    val showStatusRow = liveFeedbackText != null || isSaving || (statusMessage != null && errorMessage == null)
    if (!showStatusRow && errorMessage == null) return

    Column(modifier = modifier.fillMaxWidth()) {
        if (showStatusRow) {
            Surface(
                color = SurfaceWhite.copy(alpha = 0.92f),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("blueprint_hint_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (liveFeedbackText != null) {
                        Text(
                            text = liveFeedbackText,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.sp,
                            color = if (isInvalidHint) IndicatorAlert else TextDarkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    if (isSaving) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Saving…",
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = SkyBluePrimary,
                            modifier = Modifier.testTag("blueprint_saving_indicator")
                        )
                    } else if (statusMessage != null && errorMessage == null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = statusMessage,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.sp,
                            fontWeight = FontWeight.Medium,
                            color = SkyBlueDim,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("blueprint_status_banner")
                        )
                    }
                }
            }
        }

        if (errorMessage != null) {
            Surface(
                color = Color(0xFFFFF1F2).copy(alpha = 0.96f),
                border = BorderStroke(1.dp, Color(0xFFFDA4AF)),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("blueprint_error_banner"),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = errorMessage,
                        fontSize = 12.sp,
                        color = Color(0xFF9F1239),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismissError,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("blueprint_dismiss_error")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.blueprint_dismiss_error_cd),
                            tint = Color(0xFF9F1239),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolModeChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = Modifier
            .testTag(tag)
            .widthIn(min = 48.dp)
            .heightIn(min = 48.dp)
            .semantics { this.selected = selected },
        label = {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = SkyBlueLight,
            selectedLabelColor = SkyBlueDim,
            selectedLeadingIconColor = SkyBluePrimary,
            containerColor = SurfaceOffWhite,
            labelColor = TextDarkPrimary,
            iconColor = TextDarkSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = SurfaceBorderLight,
            selectedBorderColor = SkyBluePrimary
        )
    )
}

private enum class BlueprintPointerGestureMode {
    UNDECIDED,
    OPENING_DRAG,
    WALL_DRAG,
    FURNITURE_PAINT,
    CANVAS_PAN,
    IGNORED_DRAG,
    MULTI_TOUCH
}

@Composable
private fun BlueprintInteractiveCanvas(
    blueprint: RoomBlueprint,
    uiState: RoomBlueprintUiState,
    onCanvasTap: (worldX: Double, worldY: Double, snapped: BlueprintGridPoint, hitThresholdGridUnits: Double) -> Unit,
    onWallDragStart: (BlueprintGridPoint) -> Unit,
    onWallDragMove: (BlueprintGridPoint) -> Unit,
    onWallDragEnd: (BlueprintGridPoint) -> Unit,
    onOpeningDragStart: (openingId: String, downWorldX: Double, downWorldY: Double) -> Unit,
    onOpeningDragMove: (worldX: Double, worldY: Double) -> Unit,
    onOpeningDragEnd: (worldX: Double, worldY: Double) -> Unit,
    onOpeningDragCancel: () -> Unit,
    onFurniturePaintStart: (worldX: Double, worldY: Double) -> Unit,
    onFurniturePaintMove: (worldX: Double, worldY: Double) -> Unit,
    onFurniturePaintEnd: (worldX: Double, worldY: Double) -> Unit,
    onFurniturePaintCancel: () -> Unit,
    onViewportChange: (zoom: Float, panX: Float, panY: Float) -> Unit,
    onViewportMetricsChange: (widthPx: Float, heightPx: Float, paddingPx: Float) -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val canvasPaddingPx = with(density) { 36.dp.toPx() }
    val densityTouchSlopPx = with(density) { 8.dp.toPx() }
    val baseTouchSlopPx = if (densityTouchSlopPx.isFinite() && densityTouchSlopPx > 0f) {
        densityTouchSlopPx
    } else {
        MemoryPalaceBlueprintGeometry.OPENING_DRAG_FALLBACK_BASE_TOUCH_SLOP_PX
    }
    val hitTargetPx = with(density) { 26.dp.toPx() }
    val labelTextSizePx = with(density) { 11.sp.toPx() }
    val wallLengthTextSizePx = with(density) { 12.sp.toPx() }

    val labelPaint = remember(labelTextSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TextDarkSecondary.toArgb()
            textSize = labelTextSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }
    val wallLengthPaint = remember(wallLengthTextSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = SkyBlueDim.toArgb()
            textSize = wallLengthTextSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }
    val furnitureLabelPaint = remember(labelTextSizePx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TextDarkPrimary.toArgb()
            textSize = labelTextSizePx
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .background(SurfaceOffWhite)
    ) {
        val canvasWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val canvasHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        LaunchedEffect(canvasWidthPx, canvasHeightPx, canvasPaddingPx) {
            onViewportMetricsChange(canvasWidthPx, canvasHeightPx, canvasPaddingPx)
        }

        val dims = blueprint.dimensions
        val transform = MemoryPalaceBlueprintGeometry.computeViewportTransform(
            canvasWidthPx = canvasWidthPx,
            canvasHeightPx = canvasHeightPx,
            canvasPaddingPx = canvasPaddingPx,
            dimensions = dims,
            viewportZoom = uiState.viewportZoom,
            viewportPanX = uiState.viewportPanX,
            viewportPanY = uiState.viewportPanY
        )

        val latestBlueprint by rememberUpdatedState(blueprint)
        val latestTransform by rememberUpdatedState(transform)
        val latestUiState by rememberUpdatedState(uiState)
        val latestDims by rememberUpdatedState(dims)
        val latestBaseTouchSlopPx by rememberUpdatedState(baseTouchSlopPx)
        val latestCanvasWidthPx by rememberUpdatedState(canvasWidthPx)
        val latestCanvasHeightPx by rememberUpdatedState(canvasHeightPx)

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("blueprint_canvas")
                .pointerInput(blueprint.roomId) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val downPos = firstDown.position
                        var lastPos = downPos
                        var gestureMode = BlueprintPointerGestureMode.UNDECIDED

                        val startTransform = latestTransform
                        val startUiState = latestUiState
                        val startBlueprint = latestBlueprint
                        val startDims = latestDims
                        val startSnap = MemoryPalaceBlueprintGeometry.snapScreenToClampedGridIntersection(
                            screenX = downPos.x,
                            screenY = downPos.y,
                            transform = startTransform,
                            dimensions = startDims
                        )
                        val (downWorldX, downWorldY) = MemoryPalaceBlueprintGeometry.screenToWorld(
                            screenX = downPos.x,
                            screenY = downPos.y,
                            transform = startTransform
                        )
                        val hitThresholdGridAtDown = MemoryPalaceBlueprintGeometry.computeCanvasHitThresholdGridUnits(
                            hitTargetPx = hitTargetPx,
                            pixelsPerGridUnit = startTransform.pixelsPerGridUnit
                        )
                        val candidateOpeningId = if (startUiState.activeTool == BlueprintEditorTool.SELECT && !startUiState.isSaving) {
                            startUiState.selectedOpeningId?.takeIf { selectedId ->
                                MemoryPalaceBlueprintGeometry.canStartDraggingSelectedOpening(
                                    worldX = downWorldX,
                                    worldY = downWorldY,
                                    blueprint = startBlueprint,
                                    selectedOpeningId = selectedId,
                                    maxDistanceGridUnits = hitThresholdGridAtDown
                                )
                            }
                        } else {
                            null
                        }

                        var hasViewportBaseline = false
                        var gestureZoom = startUiState.viewportZoom
                        var gesturePanX = startUiState.viewportPanX
                        var gesturePanY = startUiState.viewportPanY

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressedChanges = event.changes.filter { it.pressed }
                            if (pressedChanges.isEmpty()) {
                                val releasePos = event.changes.firstOrNull { it.id == firstDown.id }?.position ?: lastPos
                                lastPos = releasePos
                                break
                            }

                            if (pressedChanges.size >= 2) {
                                if (gestureMode == BlueprintPointerGestureMode.OPENING_DRAG) {
                                    onOpeningDragCancel()
                                } else if (gestureMode == BlueprintPointerGestureMode.FURNITURE_PAINT) {
                                    onFurniturePaintCancel()
                                }
                                if (gestureMode != BlueprintPointerGestureMode.MULTI_TOUCH) {
                                    hasViewportBaseline = false
                                }
                                gestureMode = BlueprintPointerGestureMode.MULTI_TOUCH
                                val zoomChange = event.calculateZoom()
                                val panChange = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = true)
                                if ((zoomChange != 1f || panChange != Offset.Zero) &&
                                    zoomChange.isFinite() &&
                                    panChange.x.isFinite() &&
                                    panChange.y.isFinite() &&
                                    centroid != Offset.Unspecified &&
                                    centroid.x.isFinite() &&
                                    centroid.y.isFinite()
                                ) {
                                    if (!hasViewportBaseline) {
                                        val stateNow = latestUiState
                                        gestureZoom = stateNow.viewportZoom
                                        gesturePanX = stateNow.viewportPanX
                                        gesturePanY = stateNow.viewportPanY
                                        hasViewportBaseline = true
                                    }
                                    val nextZoom = (gestureZoom * zoomChange).coerceIn(
                                        RoomBlueprintViewModel.MIN_VIEWPORT_ZOOM,
                                        RoomBlueprintViewModel.MAX_VIEWPORT_ZOOM
                                    )
                                    val appliedFactor = if (gestureZoom > 0f) {
                                        nextZoom / gestureZoom
                                    } else {
                                        1f
                                    }
                                    val centerOffsetX = centroid.x - latestCanvasWidthPx / 2f
                                    val centerOffsetY = centroid.y - latestCanvasHeightPx / 2f
                                    val rawPanX = (gesturePanX - centerOffsetX) * appliedFactor +
                                        centerOffsetX + panChange.x
                                    val rawPanY = (gesturePanY - centerOffsetY) * appliedFactor +
                                        centerOffsetY + panChange.y
                                    val (nextPanX, nextPanY) = MemoryPalaceBlueprintGeometry.clampViewportPan(
                                        panX = rawPanX,
                                        panY = rawPanY,
                                        canvasWidthPx = latestCanvasWidthPx,
                                        canvasHeightPx = latestCanvasHeightPx,
                                        canvasPaddingPx = canvasPaddingPx,
                                        dimensions = latestDims,
                                        viewportZoom = nextZoom
                                    )
                                    gestureZoom = nextZoom
                                    gesturePanX = nextPanX
                                    gesturePanY = nextPanY
                                    onViewportChange(nextZoom, nextPanX, nextPanY)
                                }
                                pressedChanges.forEach { it.consume() }
                            } else if (gestureMode != BlueprintPointerGestureMode.MULTI_TOUCH) {
                                val change = pressedChanges.firstOrNull { it.id == firstDown.id } ?: pressedChanges.first()
                                val delta = change.position - lastPos
                                lastPos = change.position
                                val totalDist = hypot(
                                    (change.position.x - downPos.x).toDouble(),
                                    (change.position.y - downPos.y).toDouble()
                                )
                                val activeCandidateOpeningId = if (latestUiState.activeTool == BlueprintEditorTool.SELECT) {
                                    candidateOpeningId
                                } else {
                                    null
                                }
                                val isFurnitureMode = latestUiState.activeTool == BlueprintEditorTool.FURNITURE &&
                                    !latestUiState.isSaving
                                val effectiveTouchSlopPx = if (activeCandidateOpeningId != null || isFurnitureMode) {
                                    MemoryPalaceBlueprintGeometry.computeOpeningDragTouchSlopPx(
                                        baseTouchSlopPx = latestBaseTouchSlopPx,
                                        pixelsPerGridUnit = startTransform.pixelsPerGridUnit
                                    )
                                } else {
                                    latestBaseTouchSlopPx
                                }
                                if (gestureMode == BlueprintPointerGestureMode.UNDECIDED &&
                                    totalDist.isFinite() &&
                                    effectiveTouchSlopPx.isFinite() &&
                                    totalDist > effectiveTouchSlopPx.toDouble()
                                ) {
                                    gestureMode = when {
                                        activeCandidateOpeningId != null -> {
                                            onOpeningDragStart(activeCandidateOpeningId, downWorldX, downWorldY)
                                            BlueprintPointerGestureMode.OPENING_DRAG
                                        }
                                        latestUiState.activeTool == BlueprintEditorTool.WALL -> {
                                            onWallDragStart(startSnap)
                                            BlueprintPointerGestureMode.WALL_DRAG
                                        }
                                        isFurnitureMode -> {
                                            onFurniturePaintStart(downWorldX, downWorldY)
                                            BlueprintPointerGestureMode.FURNITURE_PAINT
                                        }
                                        latestUiState.activeTool == BlueprintEditorTool.SELECT -> {
                                            BlueprintPointerGestureMode.CANVAS_PAN
                                        }
                                        else -> BlueprintPointerGestureMode.IGNORED_DRAG
                                    }
                                }

                                when (gestureMode) {
                                    BlueprintPointerGestureMode.OPENING_DRAG -> {
                                        val (wx, wy) = MemoryPalaceBlueprintGeometry.screenToWorld(
                                            screenX = change.position.x,
                                            screenY = change.position.y,
                                            transform = latestTransform
                                        )
                                        onOpeningDragMove(wx, wy)
                                        change.consume()
                                    }
                                    BlueprintPointerGestureMode.FURNITURE_PAINT -> {
                                        val (wx, wy) = MemoryPalaceBlueprintGeometry.screenToWorld(
                                            screenX = change.position.x,
                                            screenY = change.position.y,
                                            transform = latestTransform
                                        )
                                        onFurniturePaintMove(wx, wy)
                                        change.consume()
                                    }
                                    BlueprintPointerGestureMode.CANVAS_PAN -> {
                                        if (!hasViewportBaseline) {
                                            val stateNow = latestUiState
                                            gestureZoom = stateNow.viewportZoom
                                            gesturePanX = stateNow.viewportPanX
                                            gesturePanY = stateNow.viewportPanY
                                            hasViewportBaseline = true
                                        }
                                        val (nextPanX, nextPanY) = MemoryPalaceBlueprintGeometry.clampViewportPan(
                                            panX = gesturePanX + delta.x,
                                            panY = gesturePanY + delta.y,
                                            canvasWidthPx = latestCanvasWidthPx,
                                            canvasHeightPx = latestCanvasHeightPx,
                                            canvasPaddingPx = canvasPaddingPx,
                                            dimensions = latestDims,
                                            viewportZoom = gestureZoom
                                        )
                                        gesturePanX = nextPanX
                                        gesturePanY = nextPanY
                                        onViewportChange(gestureZoom, nextPanX, nextPanY)
                                        change.consume()
                                    }
                                    BlueprintPointerGestureMode.WALL_DRAG -> {
                                        val currentSnap = MemoryPalaceBlueprintGeometry.snapScreenToClampedGridIntersection(
                                            screenX = change.position.x,
                                            screenY = change.position.y,
                                            transform = latestTransform,
                                            dimensions = latestDims
                                        )
                                        onWallDragMove(currentSnap)
                                        change.consume()
                                    }
                                    BlueprintPointerGestureMode.UNDECIDED,
                                    BlueprintPointerGestureMode.IGNORED_DRAG,
                                    BlueprintPointerGestureMode.MULTI_TOUCH -> Unit
                                }
                            }
                        }

                        val currentTransform = latestTransform
                        when (gestureMode) {
                            BlueprintPointerGestureMode.OPENING_DRAG -> {
                                val (finalWorldX, finalWorldY) = MemoryPalaceBlueprintGeometry.screenToWorld(
                                    screenX = lastPos.x,
                                    screenY = lastPos.y,
                                    transform = currentTransform
                                )
                                onOpeningDragEnd(finalWorldX, finalWorldY)
                            }
                            BlueprintPointerGestureMode.FURNITURE_PAINT -> {
                                val (finalWorldX, finalWorldY) = MemoryPalaceBlueprintGeometry.screenToWorld(
                                    screenX = lastPos.x,
                                    screenY = lastPos.y,
                                    transform = currentTransform
                                )
                                onFurniturePaintEnd(finalWorldX, finalWorldY)
                            }
                            BlueprintPointerGestureMode.WALL_DRAG -> {
                                if (latestUiState.activeTool == BlueprintEditorTool.WALL) {
                                    val endSnap = MemoryPalaceBlueprintGeometry.snapScreenToClampedGridIntersection(
                                        screenX = lastPos.x,
                                        screenY = lastPos.y,
                                        transform = currentTransform,
                                        dimensions = latestDims
                                    )
                                    onWallDragEnd(endSnap)
                                }
                            }
                            BlueprintPointerGestureMode.UNDECIDED -> {
                                val (wx, wy) = MemoryPalaceBlueprintGeometry.screenToWorld(
                                    screenX = downPos.x,
                                    screenY = downPos.y,
                                    transform = currentTransform
                                )
                                val snapped = MemoryPalaceBlueprintGeometry.snapScreenToClampedGridIntersection(
                                    screenX = downPos.x,
                                    screenY = downPos.y,
                                    transform = currentTransform,
                                    dimensions = latestDims
                                )
                                val thresholdGrid = MemoryPalaceBlueprintGeometry.computeCanvasHitThresholdGridUnits(
                                    hitTargetPx = hitTargetPx,
                                    pixelsPerGridUnit = currentTransform.pixelsPerGridUnit
                                )
                                onCanvasTap(wx, wy, snapped, thresholdGrid)
                            }
                            BlueprintPointerGestureMode.CANVAS_PAN,
                            BlueprintPointerGestureMode.IGNORED_DRAG,
                            BlueprintPointerGestureMode.MULTI_TOUCH -> Unit
                        }
                    }
                }
        ) {
            drawBlueprintScene(
                blueprint = blueprint,
                uiState = uiState,
                transform = transform,
                labelPaint = labelPaint,
                wallLengthPaint = wallLengthPaint,
                furnitureLabelPaint = furnitureLabelPaint
            )
        }

        // Compact floating zoom controls for accessible / one-handed zoom
        Surface(
            color = SurfaceWhite.copy(alpha = 0.95f),
            shape = RoundedCornerShape(12.dp),
            shadowElevation = 3.dp,
            border = BorderStroke(1.dp, SurfaceBorderLight),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(12.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onZoomIn,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("blueprint_zoom_in")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.blueprint_zoom_in_cd),
                        tint = TextDarkPrimary
                    )
                }
                HorizontalDivider(modifier = Modifier.width(28.dp), color = SurfaceBorderLight)
                IconButton(
                    onClick = onZoomOut,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("blueprint_zoom_out")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Remove,
                        contentDescription = stringResource(R.string.blueprint_zoom_out_cd),
                        tint = TextDarkPrimary
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawBlueprintScene(
    blueprint: RoomBlueprint,
    uiState: RoomBlueprintUiState,
    transform: BlueprintViewportTransform,
    labelPaint: Paint,
    wallLengthPaint: Paint,
    furnitureLabelPaint: Paint
) {
    val dims = blueprint.dimensions
    val ppu = transform.pixelsPerGridUnit
    val topLeft = Offset(transform.originScreenX, transform.originScreenY)
    val roomSize = Size(dims.widthGridUnits * ppu, dims.heightGridUnits * ppu)

    // 1. Room paper background
    drawRect(
        color = SurfaceWhite,
        topLeft = topLeft,
        size = roomSize
    )

    // 2. Adaptive square grid lines (1 grid unit = 1 ft = 12 in)
    val gridStep = when {
        ppu >= 12f -> 1
        ppu >= 6f -> 2
        else -> 5
    }

    for (x in 0..dims.widthGridUnits step gridStep) {
        val sx = transform.originScreenX + x * ppu
        val isMajor = x % 5 == 0
        drawLine(
            color = if (isMajor) BlueprintGridMajorColor else BlueprintGridMinorColor,
            start = Offset(sx, topLeft.y),
            end = Offset(sx, topLeft.y + roomSize.height),
            strokeWidth = if (isMajor) 1.5f else 1f
        )
    }
    for (y in 0..dims.heightGridUnits step gridStep) {
        val sy = transform.originScreenY + y * ppu
        val isMajor = y % 5 == 0
        drawLine(
            color = if (isMajor) BlueprintGridMajorColor else BlueprintGridMinorColor,
            start = Offset(topLeft.x, sy),
            end = Offset(topLeft.x + roomSize.width, sy),
            strokeWidth = if (isMajor) 1.5f else 1f
        )
    }

    // Subtle intersection dots when zoomed in for clear snapping targets
    if (ppu >= 18f) {
        val dotRadius = (ppu * 0.06f).coerceIn(1.5f, 3f)
        for (x in 0..dims.widthGridUnits) {
            val sx = transform.originScreenX + x * ppu
            for (y in 0..dims.heightGridUnits) {
                val sy = transform.originScreenY + y * ppu
                drawCircle(
                    color = BlueprintGridDotColor.copy(alpha = 0.45f),
                    radius = dotRadius,
                    center = Offset(sx, sy)
                )
            }
        }
    }

    // Room outer boundary border
    drawRect(
        color = SkyBlueBorder,
        topLeft = topLeft,
        size = roomSize,
        style = Stroke(width = 2.5f)
    )

    // Origin (0,0) marker + room edge dimension labels
    drawCircle(
        color = SkyBluePrimary,
        radius = 4.5f,
        center = topLeft
    )
    drawContext.canvas.nativeCanvas.apply {
        drawText(
            "${dims.widthGridUnits} ft",
            topLeft.x + roomSize.width / 2f,
            topLeft.y - 10f,
            labelPaint
        )
        drawText(
            "${dims.heightGridUnits} ft",
            topLeft.x - 18f,
            topLeft.y + roomSize.height / 2f,
            labelPaint
        )
    }

    // 2b. Draw Furniture footprints under walls & openings
    val editingFurnitureId = uiState.furnitureDraft?.editingFurnitureId
    for (item in blueprint.furniture) {
        if (item.id == editingFurnitureId) continue
        drawFurnitureFootprint(
            cells = item.cells,
            category = item.category,
            isSelected = item.id == uiState.selectedFurnitureId,
            isDraft = false,
            isValid = true,
            transform = transform,
            furnitureLabelPaint = furnitureLabelPaint
        )
    }

    val activeDraft = uiState.furnitureDraft
    if (activeDraft != null && activeDraft.cells.isNotEmpty()) {
        drawFurnitureFootprint(
            cells = activeDraft.cells,
            category = activeDraft.category,
            isSelected = false,
            isDraft = true,
            isValid = activeDraft.validation.isValid,
            transform = transform,
            furnitureLabelPaint = furnitureLabelPaint
        )
    }

    // 3. Draw Walls (visibly interrupted by Doors & Windows)
    val baseWallStrokePx = (ppu * 0.22f).coerceIn(4f, 12f)
    for (wall in blueprint.walls) {
        val isWallSelected = wall.id == uiState.selectedWallId
        val openings = blueprint.openingsForWall(wall.id)
        val previewForWall = uiState.openingDragPreview?.takeIf { it.wallId == wall.id }
        drawWallWithOpenings(
            wall = wall,
            openings = openings,
            isWallSelected = isWallSelected,
            selectedOpeningId = uiState.selectedOpeningId,
            openingDragPreview = previewForWall,
            transform = transform,
            wallStrokePx = baseWallStrokePx,
            wallLengthPaint = wallLengthPaint
        )
    }

    // 4. Draw pending wall start & live preview segment
    val pendingStart = uiState.pendingWallStart
    if (pendingStart != null) {
        val (sx1, sy1) = MemoryPalaceBlueprintGeometry.worldToScreen(
            pendingStart.x.toDouble(),
            pendingStart.y.toDouble(),
            transform
        )
        val previewEnd = uiState.previewWallEnd
        val isInvalidPreview = uiState.previewWallValidation is BlueprintValidationResult.Invalid
        val previewColor = if (isInvalidPreview) IndicatorAlert else SkyBluePrimary

        if (previewEnd != null && previewEnd != pendingStart) {
            val (sx2, sy2) = MemoryPalaceBlueprintGeometry.worldToScreen(
                previewEnd.x.toDouble(),
                previewEnd.y.toDouble(),
                transform
            )
            drawLine(
                color = previewColor,
                start = Offset(sx1, sy1),
                end = Offset(sx2, sy2),
                strokeWidth = baseWallStrokePx * 0.85f,
                cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
            )
            drawCircle(
                color = previewColor,
                radius = 7f,
                center = Offset(sx2, sy2)
            )
            val lengthLabel = MemoryPalaceBlueprintGeometry.formatLengthFeet(
                MemoryPalaceBlueprintGeometry.wallLengthFeet(pendingStart, previewEnd)
            )
            drawContext.canvas.nativeCanvas.drawText(
                lengthLabel,
                (sx1 + sx2) / 2f,
                (sy1 + sy2) / 2f - 12f,
                wallLengthPaint.apply { color = previewColor.toArgb() }
            )
        }

        drawCircle(
            color = previewColor.copy(alpha = 0.22f),
            radius = 12f,
            center = Offset(sx1, sy1)
        )
        drawCircle(
            color = previewColor,
            radius = 6f,
            center = Offset(sx1, sy1)
        )
    }
}

private fun DrawScope.drawFurnitureFootprint(
    cells: List<BlueprintGridPoint>,
    category: BlueprintFurnitureCategory,
    isSelected: Boolean,
    isDraft: Boolean,
    isValid: Boolean,
    transform: BlueprintViewportTransform,
    furnitureLabelPaint: Paint
) {
    if (cells.isEmpty()) return
    val ppu = transform.pixelsPerGridUnit
    val cellSet = cells.toSet()
    val baseColor = when {
        isDraft && !isValid -> IndicatorAlert
        isDraft -> SkyBluePrimary
        else -> furnitureCategoryColor(category)
    }
    val fillAlpha = when {
        isDraft -> 0.30f
        isSelected -> 0.36f
        else -> 0.22f
    }
    val outlineColor = when {
        isSelected -> SkyBluePrimary
        isDraft && !isValid -> IndicatorAlert
        isDraft -> SkyBlueDim
        else -> baseColor
    }
    val outerStrokeWidth = if (isSelected) 3.5f else 2.2f
    val draftDash = if (isDraft) PathEffect.dashPathEffect(floatArrayOf(8f, 5f), 0f) else null

    for (cell in cellSet) {
        val left = transform.originScreenX + cell.x * ppu
        val top = transform.originScreenY + cell.y * ppu
        val right = left + ppu
        val bottom = top + ppu
        drawRect(
            color = baseColor.copy(alpha = fillAlpha),
            topLeft = Offset(left, top),
            size = Size(ppu, ppu)
        )

        val topExposed = BlueprintGridPoint(cell.x, cell.y - 1) !in cellSet
        val bottomExposed = BlueprintGridPoint(cell.x, cell.y + 1) !in cellSet
        val leftExposed = BlueprintGridPoint(cell.x - 1, cell.y) !in cellSet
        val rightExposed = BlueprintGridPoint(cell.x + 1, cell.y) !in cellSet

        drawLine(
            color = if (topExposed) outlineColor else baseColor.copy(alpha = 0.25f),
            start = Offset(left, top),
            end = Offset(right, top),
            strokeWidth = if (topExposed) outerStrokeWidth else 1f,
            pathEffect = if (topExposed) draftDash else null
        )
        drawLine(
            color = if (bottomExposed) outlineColor else baseColor.copy(alpha = 0.25f),
            start = Offset(left, bottom),
            end = Offset(right, bottom),
            strokeWidth = if (bottomExposed) outerStrokeWidth else 1f,
            pathEffect = if (bottomExposed) draftDash else null
        )
        drawLine(
            color = if (leftExposed) outlineColor else baseColor.copy(alpha = 0.25f),
            start = Offset(left, top),
            end = Offset(left, bottom),
            strokeWidth = if (leftExposed) outerStrokeWidth else 1f,
            pathEffect = if (leftExposed) draftDash else null
        )
        drawLine(
            color = if (rightExposed) outlineColor else baseColor.copy(alpha = 0.25f),
            start = Offset(right, top),
            end = Offset(right, bottom),
            strokeWidth = if (rightExposed) outerStrokeWidth else 1f,
            pathEffect = if (rightExposed) draftDash else null
        )
    }

    if (ppu >= 9f) {
        val avgX = cellSet.sumOf { it.x }.toDouble() / cellSet.size
        val avgY = cellSet.sumOf { it.y }.toDouble() / cellSet.size
        val anchorCell = cellSet.minWithOrNull(
            compareBy<BlueprintGridPoint> {
                val dx = it.x - avgX
                val dy = it.y - avgY
                dx * dx + dy * dy
            }.thenBy { abs(it.y) }.thenBy { abs(it.x) }
        ) ?: return
        val label = if (ppu >= 28f) {
            furnitureCategoryShortLabel(category)
        } else {
            furnitureCategoryShortCode(category)
        }
        val textSizePx = (ppu * 0.42f).coerceIn(8f, 24f)
        furnitureLabelPaint.color = if (isDraft && !isValid) IndicatorAlert.toArgb() else TextDarkPrimary.toArgb()
        furnitureLabelPaint.textSize = textSizePx
        val centerX = transform.originScreenX + (anchorCell.x + 0.5f) * ppu
        val centerY = transform.originScreenY + (anchorCell.y + 0.5f) * ppu + textSizePx * 0.35f
        drawContext.canvas.nativeCanvas.drawText(label, centerX, centerY, furnitureLabelPaint)
    }
}

private fun DrawScope.drawWallWithOpenings(
    wall: BlueprintWall,
    openings: List<BlueprintWallOpening>,
    isWallSelected: Boolean,
    selectedOpeningId: String?,
    openingDragPreview: OpeningDragPreviewState?,
    transform: BlueprintViewportTransform,
    wallStrokePx: Float,
    wallLengthPaint: Paint
) {
    val (sx1, sy1) = MemoryPalaceBlueprintGeometry.worldToScreen(wall.start.x.toDouble(), wall.start.y.toDouble(), transform)
    val (sx2, sy2) = MemoryPalaceBlueprintGeometry.worldToScreen(wall.end.x.toDouble(), wall.end.y.toDouble(), transform)
    val startOffset = Offset(sx1, sy1)
    val endOffset = Offset(sx2, sy2)
    val totalInches = wall.lengthInches
    if (totalInches <= 1e-6) return

    val dx = sx2 - sx1
    val dy = sy2 - sy1
    val screenLength = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
    val ux = dx / screenLength
    val uy = dy / screenLength
    val nx = -uy
    val ny = ux

    val wallColor = if (isWallSelected) SkyBluePrimary else TextDarkPrimary

    // Subtle selection halo behind wall
    if (isWallSelected) {
        drawLine(
            color = SkyBluePrimary.copy(alpha = 0.22f),
            start = startOffset,
            end = endOffset,
            strokeWidth = wallStrokePx + 10f,
            cap = StrokeCap.Round
        )
    }

    val effectiveOpenings = if (openingDragPreview != null && openingDragPreview.validation.isValid) {
        openings.map { opening ->
            if (opening.id == openingDragPreview.openingId) {
                when (opening) {
                    is BlueprintDoorOpening ->
                        opening.copy(offsetInches = openingDragPreview.candidateOffsetInches)
                    is BlueprintWindowOpening ->
                        opening.copy(offsetInches = openingDragPreview.candidateOffsetInches)
                }
            } else {
                opening
            }
        }
    } else {
        openings
    }

    // Build solid wall intervals split around openings so openings visibly interrupt the wall line
    val sortedOpenings = effectiveOpenings.sortedBy { it.offsetInches }
    var cursorInches = 0.0
    for (opening in sortedOpenings) {
        val openStart = opening.offsetInches.toDouble().coerceIn(0.0, totalInches)
        val openEnd = opening.endOffsetInches.toDouble().coerceIn(openStart, totalInches)
        if (openStart > cursorInches + 1e-4) {
            val t0 = (cursorInches / totalInches).toFloat()
            val t1 = (openStart / totalInches).toFloat()
            drawLine(
                color = wallColor,
                start = Offset(sx1 + dx * t0, sy1 + dy * t0),
                end = Offset(sx1 + dx * t1, sy1 + dy * t1),
                strokeWidth = wallStrokePx,
                cap = StrokeCap.Butt
            )
        }
        cursorInches = openEnd
    }
    if (totalInches > cursorInches + 1e-4) {
        val t0 = (cursorInches / totalInches).toFloat()
        drawLine(
            color = wallColor,
            start = Offset(sx1 + dx * t0, sy1 + dy * t0),
            end = endOffset,
            strokeWidth = wallStrokePx,
            cap = StrokeCap.Butt
        )
    }

    // Endpoint joint caps so corners and connected walls meet cleanly
    val jointRadius = wallStrokePx * 0.52f
    drawCircle(color = wallColor, radius = jointRadius, center = startOffset)
    drawCircle(color = wallColor, radius = jointRadius, center = endOffset)

    // Draw each opening with clear Door vs Window architectural iconography
    for (opening in sortedOpenings) {
        val isOpeningSelected = opening.id == selectedOpeningId
        val tStart = (opening.offsetInches / totalInches).toFloat().coerceIn(0f, 1f)
        val tEnd = (opening.endOffsetInches / totalInches).toFloat().coerceIn(tStart, 1f)
        val p1 = Offset(sx1 + dx * tStart, sy1 + dy * tStart)
        val p2 = Offset(sx1 + dx * tEnd, sy1 + dy * tEnd)
        val gapSpanPx = hypot((p2.x - p1.x).toDouble(), (p2.y - p1.y).toDouble()).toFloat()

        // Clear white gap mask interrupting any wall halo
        drawLine(
            color = SurfaceWhite,
            start = p1,
            end = p2,
            strokeWidth = wallStrokePx + 2f,
            cap = StrokeCap.Butt
        )

        val jambHalf = wallStrokePx * 0.72f
        val openingColor = when {
            isOpeningSelected -> SkyBlueDim
            opening.type == BlueprintOpeningType.DOOR -> BlueprintDoorColor
            else -> BlueprintWindowColor
        }

        if (isOpeningSelected) {
            drawLine(
                color = SkyBluePrimary.copy(alpha = 0.28f),
                start = p1,
                end = p2,
                strokeWidth = wallStrokePx + 12f,
                cap = StrokeCap.Round
            )
        }

        // Jamb ticks at opening boundaries
        drawLine(
            color = openingColor,
            start = Offset(p1.x - nx * jambHalf, p1.y - ny * jambHalf),
            end = Offset(p1.x + nx * jambHalf, p1.y + ny * jambHalf),
            strokeWidth = 2.5f
        )
        drawLine(
            color = openingColor,
            start = Offset(p2.x - nx * jambHalf, p2.y - ny * jambHalf),
            end = Offset(p2.x + nx * jambHalf, p2.y + ny * jambHalf),
            strokeWidth = 2.5f
        )

        when (opening.type) {
            BlueprintOpeningType.DOOR -> {
                // Distinct Door symbol: leaf line hinged at p1 + quarter-circle swing arc
                val leafEnd = Offset(p1.x + nx * gapSpanPx, p1.y + ny * gapSpanPx)
                drawLine(
                    color = openingColor,
                    start = p1,
                    end = leafEnd,
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
                val wallAngleDeg = Math.toDegrees(atan2(uy.toDouble(), ux.toDouble())).toFloat()
                drawArc(
                    color = openingColor.copy(alpha = 0.75f),
                    startAngle = wallAngleDeg,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(p1.x - gapSpanPx, p1.y - gapSpanPx),
                    size = Size(gapSpanPx * 2f, gapSpanPx * 2f),
                    style = Stroke(
                        width = 1.8f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f), 0f)
                    )
                )
            }

            BlueprintOpeningType.WINDOW -> {
                // Distinct Window symbol: double parallel glass panes + soft blue tint
                val paneOffset = (wallStrokePx * 0.34f).coerceAtLeast(2.2f)
                drawLine(
                    color = BlueprintWindowTint,
                    start = p1,
                    end = p2,
                    strokeWidth = wallStrokePx * 0.9f,
                    cap = StrokeCap.Butt
                )
                drawLine(
                    color = openingColor,
                    start = Offset(p1.x + nx * paneOffset, p1.y + ny * paneOffset),
                    end = Offset(p2.x + nx * paneOffset, p2.y + ny * paneOffset),
                    strokeWidth = 2.2f
                )
                drawLine(
                    color = openingColor,
                    start = Offset(p1.x - nx * paneOffset, p1.y - ny * paneOffset),
                    end = Offset(p2.x - nx * paneOffset, p2.y - ny * paneOffset),
                    strokeWidth = 2.2f
                )
            }
        }
    }

    if (openingDragPreview != null && openingDragPreview.validation is BlueprintValidationResult.Invalid) {
        val candStartT = (openingDragPreview.candidateOffsetInches / totalInches).toFloat()
        val candEndT = ((openingDragPreview.candidateOffsetInches + openingDragPreview.widthInches) / totalInches).toFloat()
        val cp1 = Offset(sx1 + dx * candStartT, sy1 + dy * candStartT)
        val cp2 = Offset(sx1 + dx * candEndT, sy1 + dy * candEndT)
        val jambHalf = wallStrokePx * 0.72f
        drawLine(
            color = IndicatorAlert.copy(alpha = 0.22f),
            start = cp1,
            end = cp2,
            strokeWidth = wallStrokePx + 10f,
            cap = StrokeCap.Round
        )
        drawLine(
            color = IndicatorAlert,
            start = cp1,
            end = cp2,
            strokeWidth = 2.8f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        )
        drawLine(
            color = IndicatorAlert,
            start = Offset(cp1.x - nx * jambHalf, cp1.y - ny * jambHalf),
            end = Offset(cp1.x + nx * jambHalf, cp1.y + ny * jambHalf),
            strokeWidth = 2.2f
        )
        drawLine(
            color = IndicatorAlert,
            start = Offset(cp2.x - nx * jambHalf, cp2.y - ny * jambHalf),
            end = Offset(cp2.x + nx * jambHalf, cp2.y + ny * jambHalf),
            strokeWidth = 2.2f
        )
    }

    // Readable length label for selected wall
    if (isWallSelected) {
        val midX = (sx1 + sx2) / 2f + nx * (wallStrokePx + 14f)
        val midY = (sy1 + sy2) / 2f + ny * (wallStrokePx + 14f)
        val lenLabel = MemoryPalaceBlueprintGeometry.formatLengthFeet(wall.lengthFeet)
        drawContext.canvas.nativeCanvas.drawText(
            lenLabel,
            midX,
            midY,
            wallLengthPaint.apply { color = SkyBlueDim.toArgb() }
        )
    }
}

@Composable
private fun BlueprintBottomInspectorBar(
    blueprint: RoomBlueprint,
    selectedWall: BlueprintWall?,
    selectedOpening: BlueprintWallOpening?,
    selectedFurniture: BlueprintFurnitureItem?,
    openingDragPreview: OpeningDragPreviewState?,
    isSaving: Boolean,
    onEditWall: (BlueprintWall) -> Unit,
    onAddDoorToWall: (BlueprintWall) -> Unit,
    onAddWindowToWall: (BlueprintWall) -> Unit,
    onDeleteWall: (BlueprintWall) -> Unit,
    onResizeOpening: (BlueprintWallOpening, Int) -> Unit,
    onEditOpening: (BlueprintWallOpening) -> Unit,
    onDeleteOpening: (BlueprintWallOpening) -> Unit,
    onEditFurniture: (BlueprintFurnitureItem) -> Unit,
    onDeleteFurniture: (BlueprintFurnitureItem) -> Unit
) {
    Surface(
        color = SurfaceWhite,
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("blueprint_selection_bar")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.navigationBars
                        .union(WindowInsets.ime)
                        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                )
        ) {
            HorizontalDivider(color = SurfaceBorderLight)
            when {
                selectedWall != null -> {
                    val openingsCount = blueprint.openingsForWall(selectedWall.id).size
                    val lengthLabel = MemoryPalaceBlueprintGeometry.formatLengthFeet(selectedWall.lengthFeet)
                    val thicknessLabel = MemoryPalaceBlueprintGeometry.formatThicknessInches(selectedWall.thicknessInches)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "Wall (${selectedWall.start.x}, ${selectedWall.start.y}) → (${selectedWall.end.x}, ${selectedWall.end.y}) · $lengthLabel · $thicknessLabel thick · $openingsCount opening(s)",
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextDarkPrimary,
                            modifier = Modifier.testTag("blueprint_selected_wall_summary")
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onEditWall(selectedWall) },
                                enabled = !isSaving,
                                modifier = Modifier
                                    .testTag("blueprint_selected_wall_edit")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Edit", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { onAddDoorToWall(selectedWall) },
                                enabled = !isSaving,
                                modifier = Modifier
                                    .testTag("blueprint_selected_wall_add_door")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.DoorFront, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("+ Door", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { onAddWindowToWall(selectedWall) },
                                enabled = !isSaving,
                                modifier = Modifier
                                    .testTag("blueprint_selected_wall_add_window")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Window, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("+ Window", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { onDeleteWall(selectedWall) },
                                enabled = !isSaving,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = IndicatorAlert),
                                border = BorderStroke(1.dp, IndicatorAlert.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .testTag("blueprint_selected_wall_delete")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete", fontSize = 12.sp)
                            }
                        }
                    }
                }

                selectedOpening != null -> {
                    val step = BlueprintCoordinateConvention.OPENING_WIDTH_INCREMENT_INCHES
                    val widthLabel = MemoryPalaceBlueprintGeometry.formatOpeningWidthSummary(selectedOpening.widthInches)
                    val activePreview = openingDragPreview?.takeIf { it.openingId == selectedOpening.id }
                    val displayedOffset = activePreview?.candidateOffsetInches ?: selectedOpening.offsetInches
                    val moveHintText = when {
                        activePreview != null && activePreview.validation is BlueprintValidationResult.Invalid ->
                            activePreview.validation.message
                        activePreview != null ->
                            "Dragging along wall → Offset ${activePreview.candidateOffsetInches} in (release to save)"
                        else ->
                            "Drag along wall to move (1 in snap) · or tap Edit for exact offset"
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "${selectedOpening.type.displayLabel} · Width $widthLabel · Offset $displayedOffset in",
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextDarkPrimary,
                            modifier = Modifier.testTag("blueprint_selected_opening_summary")
                        )
                        Text(
                            text = moveHintText,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.sp,
                            color = if (activePreview?.validation is BlueprintValidationResult.Invalid) IndicatorAlert else TextDarkSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .testTag("blueprint_selected_opening_move_hint")
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onResizeOpening(selectedOpening, -step) },
                                enabled = !isSaving && selectedOpening.widthInches > BlueprintCoordinateConvention.MIN_OPENING_WIDTH_INCHES,
                                modifier = Modifier
                                    .testTag("blueprint_selected_opening_shrink")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("$step in", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { onResizeOpening(selectedOpening, step) },
                                enabled = !isSaving,
                                modifier = Modifier
                                    .testTag("blueprint_selected_opening_grow")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("$step in", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { onEditOpening(selectedOpening) },
                                enabled = !isSaving,
                                modifier = Modifier
                                    .testTag("blueprint_selected_opening_edit")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Edit", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { onDeleteOpening(selectedOpening) },
                                enabled = !isSaving,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = IndicatorAlert),
                                border = BorderStroke(1.dp, IndicatorAlert.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .testTag("blueprint_selected_opening_delete")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete", fontSize = 12.sp)
                            }
                        }
                    }
                }

                selectedFurniture != null -> {
                    val tilesLabel = "${selectedFurniture.tileCount} tile${if (selectedFurniture.tileCount == 1) "" else "s"}"
                    val actionLabel = if (selectedFurniture.category.isSingleTileFixed) "Move" else "Edit Shape"
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = "${selectedFurniture.category.displayLabel} · $tilesLabel",
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextDarkPrimary,
                            modifier = Modifier.testTag("blueprint_selected_furniture_summary")
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onEditFurniture(selectedFurniture) },
                                enabled = !isSaving,
                                modifier = Modifier
                                    .testTag("blueprint_selected_furniture_edit")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(actionLabel, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { onDeleteFurniture(selectedFurniture) },
                                enabled = !isSaving,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = IndicatorAlert),
                                border = BorderStroke(1.dp, IndicatorAlert.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .testTag("blueprint_selected_furniture_delete")
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Delete", fontSize = 12.sp)
                            }
                        }
                    }
                }

                else -> {
                    val doorCount = blueprint.openings.count { it.type == BlueprintOpeningType.DOOR }
                    val windowCount = blueprint.openings.count { it.type == BlueprintOpeningType.WINDOW }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .semantics(mergeDescendants = true) {}
                            .testTag("blueprint_summary_footer"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Walls: ${blueprint.walls.size} · Doors: $doorCount · Windows: $windowCount · Furniture: ${blueprint.furniture.size}",
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextDarkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        Text(
                            text = "1 sq = 1 ft (12 in)",
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            letterSpacing = 0.sp,
                            color = TextDarkMuted
                        )
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// DIALOGS
// -----------------------------------------------------------------------------

@Composable
private fun RoomDimensionsDialog(
    currentWidth: Int,
    currentHeight: Int,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onConfirm: (widthGridUnits: Int, heightGridUnits: Int) -> Unit
) {
    var widthInput by remember(currentWidth) { mutableStateOf(currentWidth.toString()) }
    var heightInput by remember(currentHeight) { mutableStateOf(currentHeight.toString()) }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        modifier = Modifier.testTag("blueprint_dimensions_dialog"),
        onDismissRequest = onDismiss,
        containerColor = SurfaceWhite,
        title = {
            Text("Room Dimensions", fontWeight = FontWeight.Bold, color = TextDarkPrimary)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Set positive whole grid units (1 grid unit = 1 ft = 12 in). Shrinking below existing walls or furniture is blocked to prevent data loss.",
                    fontSize = 12.sp,
                    color = TextDarkSecondary
                )
                OutlinedTextField(
                    value = widthInput,
                    onValueChange = {
                        widthInput = it.filter { ch -> ch.isDigit() }
                        localError = null
                    },
                    label = { Text("Width (ft / grid units)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("blueprint_dimensions_width_input")
                )
                OutlinedTextField(
                    value = heightInput,
                    onValueChange = {
                        heightInput = it.filter { ch -> ch.isDigit() }
                        localError = null
                    },
                    label = { Text("Height (ft / grid units)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("blueprint_dimensions_height_input")
                )
                val displayError = localError ?: errorMessage
                if (displayError != null) {
                    Text(
                        text = displayError,
                        fontSize = 12.sp,
                        color = IndicatorAlert,
                        modifier = Modifier.testTag("blueprint_dimensions_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val w = widthInput.toIntOrNull()
                    val h = heightInput.toIntOrNull()
                    if (w == null || h == null || w <= 0 || h <= 0) {
                        localError = "Enter positive whole numbers for width and height."
                    } else {
                        onConfirm(w, h)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                modifier = Modifier.testTag("blueprint_dimensions_save")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun WallEditDialog(
    state: WallEditDialogState,
    dimensions: com.example.data.memorypalace.BlueprintRoomDimensions,
    onDismiss: () -> Unit,
    onConfirm: (start: BlueprintGridPoint, end: BlueprintGridPoint, thicknessInches: Double) -> Unit
) {
    var startX by remember(state.wallId) { mutableStateOf(state.startX.toString()) }
    var startY by remember(state.wallId) { mutableStateOf(state.startY.toString()) }
    var endX by remember(state.wallId) { mutableStateOf(state.endX.toString()) }
    var endY by remember(state.wallId) { mutableStateOf(state.endY.toString()) }
    var thicknessInput by remember(state.wallId) {
        mutableStateOf(
            if (state.thicknessInches == state.thicknessInches.toInt().toDouble()) {
                state.thicknessInches.toInt().toString()
            } else {
                state.thicknessInches.toString()
            }
        )
    }
    var localError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        modifier = Modifier.testTag("blueprint_wall_edit_dialog"),
        onDismissRequest = onDismiss,
        containerColor = SurfaceWhite,
        title = { Text("Edit Wall", fontWeight = FontWeight.Bold, color = TextDarkPrimary) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Valid bounds: X in 0..${dimensions.widthGridUnits}, Y in 0..${dimensions.heightGridUnits}. Thickness: ${BlueprintCoordinateConvention.MIN_WALL_THICKNESS_INCHES.toInt()}..${BlueprintCoordinateConvention.MAX_WALL_THICKNESS_INCHES.toInt()} in.",
                    fontSize = 12.sp,
                    color = TextDarkSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startX,
                        onValueChange = { startX = it.filter { c -> c.isDigit() || c == '-' }; localError = null },
                        label = { Text("Start X") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("blueprint_wall_start_x")
                    )
                    OutlinedTextField(
                        value = startY,
                        onValueChange = { startY = it.filter { c -> c.isDigit() || c == '-' }; localError = null },
                        label = { Text("Start Y") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("blueprint_wall_start_y")
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = endX,
                        onValueChange = { endX = it.filter { c -> c.isDigit() || c == '-' }; localError = null },
                        label = { Text("End X") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("blueprint_wall_end_x")
                    )
                    OutlinedTextField(
                        value = endY,
                        onValueChange = { endY = it.filter { c -> c.isDigit() || c == '-' }; localError = null },
                        label = { Text("End Y") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f).testTag("blueprint_wall_end_y")
                    )
                }
                OutlinedTextField(
                    value = thicknessInput,
                    onValueChange = { raw ->
                        val filtered = buildString {
                            var seenDot = false
                            for (c in raw) {
                                if (c.isDigit()) {
                                    append(c)
                                } else if (c == '.' && !seenDot) {
                                    seenDot = true
                                    append(c)
                                }
                            }
                        }
                        thicknessInput = filtered
                        localError = null
                    },
                    label = { Text("Thickness (inches)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth().testTag("blueprint_wall_thickness_input")
                )
                val displayError = localError ?: state.errorMessage
                if (displayError != null) {
                    Text(
                        text = displayError,
                        fontSize = 12.sp,
                        color = IndicatorAlert,
                        modifier = Modifier.testTag("blueprint_wall_edit_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val sx = startX.toIntOrNull()
                    val sy = startY.toIntOrNull()
                    val ex = endX.toIntOrNull()
                    val ey = endY.toIntOrNull()
                    val thick = thicknessInput.toDoubleOrNull()
                    when {
                        sx == null || sy == null || ex == null || ey == null -> {
                            localError = "Enter whole numbers for all wall coordinates."
                        }
                        thick == null || !thick.isFinite() -> {
                            localError = "Enter a valid number in inches for wall thickness."
                        }
                        else -> onConfirm(BlueprintGridPoint(sx, sy), BlueprintGridPoint(ex, ey), thick)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                modifier = Modifier.testTag("blueprint_wall_edit_save")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun OpeningEditDialog(
    state: OpeningEditDialogState,
    onDismiss: () -> Unit,
    onConfirm: (type: BlueprintOpeningType, offsetInches: Int, widthInches: Int) -> Unit
) {
    val step = BlueprintCoordinateConvention.OPENING_WIDTH_INCREMENT_INCHES
    val minWidth = BlueprintCoordinateConvention.MIN_OPENING_WIDTH_INCHES
    var selectedType by remember(state.wallId, state.openingId) { mutableStateOf(state.type) }
    var offsetInput by remember(state.wallId, state.openingId) { mutableStateOf(state.offsetInches.toString()) }
    var widthInput by remember(state.wallId, state.openingId) { mutableStateOf(state.widthInches.toString()) }
    var localError by remember(state.wallId, state.openingId) { mutableStateOf<String?>(null) }

    val parsedWidth = widthInput.toIntOrNull()

    AlertDialog(
        modifier = Modifier.testTag("blueprint_opening_dialog"),
        onDismissRequest = onDismiss,
        containerColor = SurfaceWhite,
        title = {
            Text(
                text = if (state.isEditing) "Edit Opening" else "Place ${selectedType.displayLabel}",
                fontWeight = FontWeight.Bold,
                color = TextDarkPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Owning wall length: ${MemoryPalaceBlueprintGeometry.formatInchesReadable(state.wallLengthInches)}. " +
                        "Width adjusts in $step-inch (1-tile) steps (min $minWidth in).",
                    fontSize = 12.sp,
                    color = TextDarkSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BlueprintOpeningType.entries.forEach { option ->
                        FilterChip(
                            selected = selectedType == option,
                            onClick = {
                                selectedType = option
                                if (!state.isEditing) {
                                    val maxSnapped = (state.wallLengthInches / step) * step
                                    val nextDefault = option.defaultWidthInches
                                        .coerceAtMost(maxSnapped)
                                        .coerceAtLeast(minWidth)
                                    widthInput = nextDefault.toString()
                                }
                                localError = null
                            },
                            label = { Text(option.displayLabel, fontSize = 12.sp) },
                            modifier = Modifier.testTag("blueprint_opening_type_${option.storageKey.lowercase()}")
                        )
                    }
                }
                OutlinedTextField(
                    value = offsetInput,
                    onValueChange = { offsetInput = it.filter { ch -> ch.isDigit() }; localError = null },
                    label = { Text("Offset from wall start (inches)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("blueprint_opening_offset_input")
                )
                OutlinedTextField(
                    value = widthInput,
                    onValueChange = { widthInput = it.filter { ch -> ch.isDigit() }; localError = null },
                    label = { Text("Opening width (12 in / 1-tile steps)") },
                    supportingText = {
                        if (parsedWidth != null) {
                            Text(
                                text = MemoryPalaceBlueprintGeometry.formatOpeningWidthSummary(parsedWidth),
                                fontSize = 11.sp
                            )
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("blueprint_opening_width_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            val current = widthInput.toIntOrNull() ?: state.widthInches
                            val next = (current - step).coerceAtLeast(minWidth)
                            widthInput = next.toString()
                            localError = null
                        },
                        enabled = (parsedWidth ?: state.widthInches) > minWidth,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("blueprint_opening_width_decrease")
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Remove, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("$step in (-1 tile)", fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = {
                            val current = widthInput.toIntOrNull() ?: state.widthInches
                            val next = current + step
                            widthInput = next.toString()
                            localError = null
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("blueprint_opening_width_increase")
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("$step in (+1 tile)", fontSize = 11.sp)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(12, 24, 36, 48, 60).forEach { preset ->
                        OutlinedButton(
                            onClick = { widthInput = preset.toString(); localError = null },
                            contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("blueprint_opening_width_preset_$preset")
                                .heightIn(min = 48.dp)
                        ) {
                            Text("${preset}\"", fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
                val displayError = localError ?: state.errorMessage
                if (displayError != null) {
                    Text(
                        text = displayError,
                        fontSize = 12.sp,
                        color = IndicatorAlert,
                        modifier = Modifier.testTag("blueprint_opening_dialog_error")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val off = offsetInput.toIntOrNull()
                    val wid = widthInput.toIntOrNull()
                    val unchangedLegacyWidth = state.isEditing && wid == state.widthInches
                    when {
                        off == null || wid == null -> {
                            localError = "Enter whole numbers in inches for offset and width."
                        }
                        wid < minWidth -> {
                            localError = "${selectedType.displayLabel} width must be at least $minWidth inches (1 tile)."
                        }
                        !unchangedLegacyWidth && wid % step != 0 -> {
                            localError = "${selectedType.displayLabel} width must be in $step-inch (1-tile) increments."
                        }
                        else -> {
                            onConfirm(selectedType, off, wid)
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = SkyBluePrimary),
                modifier = Modifier.testTag("blueprint_opening_dialog_save")
            ) {
                Text(if (state.isEditing) "Save" else "Place")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun WallDeleteConfirmDialog(
    state: WallDeleteConfirmationState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val breakdown = buildList {
        if (state.doorCount > 0) add("${state.doorCount} door(s)")
        if (state.windowCount > 0) add("${state.windowCount} window(s)")
    }.joinToString(" and ")

    AlertDialog(
        modifier = Modifier.testTag("blueprint_wall_delete_confirm_dialog"),
        onDismissRequest = onDismiss,
        containerColor = SurfaceWhite,
        title = {
            Text("Delete Wall with Openings?", fontWeight = FontWeight.Bold, color = TextDarkPrimary)
        },
        text = {
            Text(
                text = "Wall ${state.wallLabel} contains $breakdown. Deleting this wall will also permanently remove its associated openings. Connected neighboring walls will not be deleted.",
                fontSize = 13.sp,
                color = TextDarkSecondary
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = IndicatorAlert),
                modifier = Modifier.testTag("blueprint_wall_delete_confirm_action")
            ) {
                Text("Delete Wall & Openings")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("blueprint_wall_delete_cancel_action")
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun BlueprintHelpDialog(
    onDismiss: () -> Unit
) {
    AlertDialog(
        modifier = Modifier.testTag("blueprint_help_dialog"),
        onDismissRequest = onDismiss,
        containerColor = SurfaceWhite,
        title = {
            Text(
                text = stringResource(R.string.blueprint_help_title),
                fontWeight = FontWeight.Bold,
                color = TextDarkPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.blueprint_help_tools_heading),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextDarkPrimary
                )
                Text(
                    text = stringResource(R.string.blueprint_help_tools_body),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = TextDarkSecondary
                )
                HorizontalDivider(color = SurfaceBorderLight)
                Text(
                    text = stringResource(R.string.blueprint_help_gestures_heading),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextDarkPrimary
                )
                Text(
                    text = stringResource(R.string.blueprint_help_gestures_body),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = TextDarkSecondary
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("blueprint_help_dismiss")
            ) {
                Text(stringResource(R.string.blueprint_help_close))
            }
        }
    )
}

