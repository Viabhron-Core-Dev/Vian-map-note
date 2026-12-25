package com.example.ui.memorypalace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apartment
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationException
import com.example.data.memorypalace.Building3dFloorSummary
import com.example.data.memorypalace.Building3dScene
import com.example.data.memorypalace.Building3dSceneBuilder
import com.example.data.memorypalace.Building3dSceneResult
import com.example.data.memorypalace.Hierarchy3dColoredLines
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceBuilding
import com.example.data.memorypalace.MemoryPalaceBuildingNode
import com.example.data.memorypalace.MemoryPalaceFloorNode
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.RoomBlueprint
import com.example.data.memorypalace.Room3dDisplayDefaults
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.Locale

private sealed interface Building3dViewerState {
    data object Loading : Building3dViewerState
    data object GlesUnavailable : Building3dViewerState
    data class EmptyOrInvalid(val building: MemoryPalaceBuilding?, val reason: String) : Building3dViewerState
    data class Error(val message: String) : Building3dViewerState
    data class Ready(val scene: Building3dScene) : Building3dViewerState
}

/**
 * Lightweight Overview-only OpenGL ES 2.0 3D viewer for a single [MemoryPalaceBuilding].
 * Shows stacked floor slabs/volumes, projected floor labels, floor selection, and
 * direct drilldown to [Floor3dViewerScreen]. Never auto-writes DB geometry or enables First-Person.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Building3dViewerScreen(
    buildingId: String,
    initialBuildingName: String,
    memoryPalaceRepository: MemoryPalaceRepository,
    blueprintRepository: MemoryPalaceBlueprintRepository,
    onNavigateBack: () -> Unit,
    onOpenFloor3d: (floorId: String, floorName: String) -> Unit,
    modifier: Modifier = Modifier,
    initialCameraSnapshot: Hierarchy3dCameraSnapshot? = null,
    onPersistCameraSnapshot: (Hierarchy3dCameraSnapshot?) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val glesSupported = remember(context) { Room3dGlSupport.isGles20Supported(context) }

    var retryNonce by remember { mutableIntStateOf(0) }
    var renderVersion by remember { mutableIntStateOf(1) }
    var viewerState by remember(buildingId) { mutableStateOf<Building3dViewerState>(Building3dViewerState.Loading) }
    var hasFirstFrame by remember(buildingId, retryNonce) { mutableStateOf(false) }
    var activeGlView by remember { mutableStateOf<Hierarchy3dGlSurfaceView?>(null) }

    var cameraSnapshot by remember(buildingId) { mutableStateOf(initialCameraSnapshot) }
    var selectedFloorId by remember(buildingId) { mutableStateOf<String?>(null) }
    var showFloorsDialog by remember { mutableStateOf(false) }
    var vpMatrixState by remember { mutableStateOf<FloatArray?>(null) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }

    fun publishSnapshotNow() {
        val snap = activeGlView?.getCameraSnapshot() ?: cameraSnapshot
        cameraSnapshot = snap
        onPersistCameraSnapshot(snap)
    }

    BackHandler {
        when {
            showFloorsDialog -> showFloorsDialog = false
            selectedFloorId != null -> selectedFloorId = null
            else -> onNavigateBack()
        }
    }

    DisposableEffect(buildingId) {
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "Building3dViewer",
            description = "Entered 3D Building Viewer (buildingId=$buildingId, gles20Supported=$glesSupported)",
            stage = "BUILDING_3D_OPENED"
        )
        onDispose {
            publishSnapshotNow()
            activeGlView?.beginTeardown()
            activeGlView = null
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "Building3dViewer",
                description = "Exited 3D Building Viewer (buildingId=$buildingId)",
                stage = "BUILDING_3D_CLOSED"
            )
        }
    }

    LaunchedEffect(buildingId, glesSupported, retryNonce) {
        hasFirstFrame = false
        if (!glesSupported) {
            viewerState = Building3dViewerState.GlesUnavailable
            return@LaunchedEffect
        }
        viewerState = Building3dViewerState.Loading
        val nextState = try {
            val loaded = withContext(Dispatchers.IO) {
                val building = memoryPalaceRepository.getActiveBuildingById(buildingId)
                    ?: return@withContext null
                val floors = memoryPalaceRepository.observeActiveFloorsInBuilding(buildingId).first()
                val floorNodes = mutableListOf<MemoryPalaceFloorNode>()
                val blueprints = linkedMapOf<String, RoomBlueprint>()
                for (floor in floors) {
                    val rooms = memoryPalaceRepository.observeActiveRoomsInFloor(floor.id).first()
                    floorNodes.add(MemoryPalaceFloorNode(floor = floor, rooms = rooms))
                    for (room in rooms) {
                        if (!room.isPlaced) continue
                        val bpResult = blueprintRepository.loadBlueprint(room.id)
                        val bp = bpResult.getOrNull()
                        if (bp != null) {
                            blueprints[room.id] = bp
                        } else {
                            val err = bpResult.exceptionOrNull()
                            if (err != null && (err !is BlueprintValidationException || err.code != BlueprintValidationErrorCode.ROOM_NOT_FOUND)) {
                                throw err
                            }
                        }
                    }
                }
                MemoryPalaceBuildingNode(building = building, floors = floorNodes) to blueprints
            }
            if (loaded == null) {
                Building3dViewerState.EmptyOrInvalid(
                    building = null,
                    reason = "This building is missing or has been deleted."
                )
            } else {
                val (bNode, blueprints) = loaded
                when (val built = withContext(Dispatchers.Default) { Building3dSceneBuilder.buildBuildingScene(bNode, blueprints) }) {
                    is Building3dSceneResult.Ready -> Building3dViewerState.Ready(built.scene)
                    is Building3dSceneResult.EmptyOrInvalid -> Building3dViewerState.EmptyOrInvalid(built.building, built.reason)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "Building3dViewer",
                description = "Building 3D load failed (buildingId=$buildingId, type=${t::class.java.simpleName})",
                stage = "BUILDING_3D_LOAD_FAILED",
                throwable = t
            )
            Building3dViewerState.Error(t.message ?: "Unable to build 3D building overview.")
        }
        viewerState = nextState
    }

    val readyScene = (viewerState as? Building3dViewerState.Ready)?.scene
    LaunchedEffect(readyScene, selectedFloorId) {
        if (readyScene != null) {
            val hl = readyScene.buildSelectionHighlightLines(selectedFloorId)
            renderVersion += 1
            activeGlView?.updateScene(
                bounds = readyScene.bounds,
                data = Hierarchy3dRenderData(
                    version = renderVersion,
                    backgroundColor = Room3dDisplayDefaults.BACKGROUND_COLOR,
                    opaqueMesh = readyScene.opaqueMesh,
                    translucentMesh = readyScene.translucentMesh,
                    lineBuffer = readyScene.lineBuffer,
                    highlightLines = hl
                )
            )
        }
    }

    DisposableEffect(lifecycleOwner, activeGlView) {
        val view = activeGlView ?: return@DisposableEffect onDispose { }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> view.handleHostResume()
                Lifecycle.Event.ON_PAUSE -> view.handleHostPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val titleText = readyScene?.building?.name
        ?: (viewerState as? Building3dViewerState.EmptyOrInvalid)?.building?.name
        ?: initialBuildingName

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("mp_building_3d_screen"),
        containerColor = SurfaceOffWhite,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = TextDarkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = when (val s = viewerState) {
                            is Building3dViewerState.Ready -> {
                                val fCount = s.scene.floors.size
                                val suffix = if (s.scene.schematicFloorCount > 0 || s.scene.estimatedElevationCount > 0) {
                                    "Overview · Schematic/Estimated"
                                } else {
                                    "Overview"
                                }
                                "$fCount ${if (fCount == 1) "floor" else "floors"} · $suffix"
                            }
                            is Building3dViewerState.EmptyOrInvalid -> "No 3D floors"
                            is Building3dViewerState.GlesUnavailable -> "OpenGL ES 2.0 unavailable"
                            is Building3dViewerState.Error -> "3D viewer error"
                            Building3dViewerState.Loading -> "Loading Building 3D..."
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextDarkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("mp_building_3d_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = TextDarkPrimary
                        )
                    }
                },
                actions = {
                    if (readyScene != null) {
                        IconButton(
                            onClick = { showFloorsDialog = true },
                            modifier = Modifier.testTag("mp_building_3d_floors_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Layers,
                                contentDescription = "View stacked floors list",
                                tint = TextDarkPrimary
                            )
                        }
                        IconButton(
                            onClick = { activeGlView?.resetCamera() },
                            modifier = Modifier.testTag("mp_building_3d_reset_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CenterFocusWeak,
                                contentDescription = "Reset 3D camera",
                                tint = TextDarkPrimary
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceOffWhite)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .background(SurfaceOffWhite)
        ) {
            when (val state = viewerState) {
                Building3dViewerState.Loading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Loading 3D building overview...", style = MaterialTheme.typography.bodyMedium, color = TextDarkSecondary)
                    }
                }

                Building3dViewerState.GlesUnavailable -> {
                    Building3dStatusCard(
                        tag = "mp_building_3d_gles_unavailable",
                        title = "OpenGL ES 2.0 Not Available",
                        message = "This device or environment does not support OpenGL ES 2.0 for 3D building preview.",
                        primaryLabel = "Go Back",
                        onPrimaryClick = onNavigateBack,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                is Building3dViewerState.EmptyOrInvalid -> {
                    Building3dStatusCard(
                        tag = "mp_building_3d_empty_state",
                        title = "Building Not Ready for 3D",
                        message = state.reason,
                        primaryLabel = "Back to Explore",
                        onPrimaryClick = onNavigateBack,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                is Building3dViewerState.Error -> {
                    Building3dStatusCard(
                        tag = "mp_building_3d_error_state",
                        title = "3D Renderer Issue",
                        message = state.message,
                        primaryLabel = "Retry",
                        onPrimaryClick = { retryNonce += 1 },
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                is Building3dViewerState.Ready -> {
                    val scene = state.scene
                    key(buildingId, retryNonce) {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("mp_building_3d_gl_surface"),
                            factory = { ctx ->
                                val initHighlight = scene.buildSelectionHighlightLines(selectedFloorId)
                                val initData = Hierarchy3dRenderData(
                                    version = renderVersion,
                                    backgroundColor = Room3dDisplayDefaults.BACKGROUND_COLOR,
                                    opaqueMesh = scene.opaqueMesh,
                                    translucentMesh = scene.translucentMesh,
                                    lineBuffer = scene.lineBuffer,
                                    highlightLines = initHighlight
                                )
                                Hierarchy3dGlSurfaceView(
                                    context = ctx,
                                    initialBounds = scene.bounds,
                                    initialData = initData,
                                    initialCameraSnapshot = cameraSnapshot,
                                    onFirstFrameRendered = {
                                        if (!hasFirstFrame) {
                                            hasFirstFrame = true
                                            DiagnosticRepository.log(
                                                severity = LogSeverity.INFO,
                                                source = "Building3dViewer",
                                                description = "Rendered first Building 3D frame (buildingId=$buildingId, floors=${scene.floors.size})",
                                                stage = "BUILDING_3D_FIRST_FRAME"
                                            )
                                        }
                                    },
                                    onRenderError = { err ->
                                        DiagnosticRepository.log(
                                            severity = LogSeverity.ERROR,
                                            source = "Building3dViewer",
                                            description = "Building 3D render error (buildingId=$buildingId, type=${err::class.java.simpleName})",
                                            stage = "BUILDING_3D_RENDER_ERROR",
                                            throwable = err
                                        )
                                        viewerState = Building3dViewerState.Error(err.message ?: "GLES error")
                                    },
                                    onProjectionUpdated = { vp, w, h ->
                                        vpMatrixState = vp
                                        viewportWidthPx = w
                                        viewportHeightPx = h
                                    },
                                    onTapRay = { ray, _ ->
                                        val picked = scene.pickFloor(ray)
                                        selectedFloorId = picked?.floorId
                                    },
                                    onCameraChanged = { snap -> cameraSnapshot = snap }
                                ).also { activeGlView = it }
                            }
                        )
                    }

                    Hierarchy3dLabelOverlay(
                        anchors = scene.labelAnchors,
                        vpMatrix = vpMatrixState,
                        viewportWidthPx = viewportWidthPx,
                        viewportHeightPx = viewportHeightPx,
                        selectedKey = selectedFloorId?.let { "FLOOR:$it" },
                        onSelectAnchor = { anchor ->
                            selectedFloorId = anchor.targetKey.removePrefix("FLOOR:")
                        }
                    )

                    // Top subtle status pill
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, SurfaceBorderLight),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 10.dp)
                            .testTag("mp_building_3d_status_pill")
                    ) {
                        val totalRooms = scene.floors.sumOf { it.roomCount }
                        val note = buildString {
                            append("${scene.floors.size} ${if (scene.floors.size == 1) "floor" else "floors"} · $totalRooms rooms")
                            if (scene.schematicFloorCount > 0) append(" · ${scene.schematicFloorCount} schematic")
                        }
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextDarkSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                    val selectedSummary = scene.floorById(selectedFloorId)
                    if (selectedSummary != null) {
                        BuildingFloorSelectionCard(
                            summary = selectedSummary,
                            onDismiss = { selectedFloorId = null },
                            onOpenFloor3d = {
                                publishSnapshotNow()
                                onOpenFloor3d(selectedSummary.floor.id, selectedSummary.floor.name)
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                        )
                    }
                }
            }
        }
    }

    if (showFloorsDialog && readyScene != null) {
        AlertDialog(
            onDismissRequest = { showFloorsDialog = false },
            modifier = Modifier.testTag("mp_building_3d_floors_dialog"),
            title = { Text("Stacked Floors (${readyScene.floors.size})") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    readyScene.floors.sortedByDescending { it.levelIndex }.forEach { f ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (f.floor.id == selectedFloorId) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, SurfaceBorderLight),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = f.floor.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = TextDarkPrimary
                                    )
                                    val elevStr = if (f.isEstimatedElevation) {
                                        "Est. ${String.format(Locale.US, "%.1f", f.elevationFeet)} ft"
                                    } else {
                                        MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(f.floor.elevationInches)
                                    }
                                    Text(
                                        text = "Level ${f.levelIndex} · ${f.roomCount} rooms · $elevStr",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextDarkSecondary
                                    )
                                    if (f.isSchematicFootprint) {
                                        Text(
                                            text = "Schematic footprint (unplaced or empty rooms)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                TextButton(
                                    onClick = {
                                        selectedFloorId = f.floor.id
                                        showFloorsDialog = false
                                    }
                                ) {
                                    Text("Select")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFloorsDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun BuildingFloorSelectionCard(
    summary: Building3dFloorSummary,
    onDismiss: () -> Unit,
    onOpenFloor3d: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, SurfaceBorderLight),
        shadowElevation = 6.dp,
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 540.dp)
            .testTag("mp_building_3d_selection_card")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Icon(
                        imageVector = Icons.Filled.Apartment,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = summary.floor.name,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = TextDarkPrimary
                        )
                        Text(
                            text = "Level ${summary.levelIndex} · ${summary.roomCount} ${if (summary.roomCount == 1) "room" else "rooms"} (${summary.placedRoomCount} placed)",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextDarkSecondary
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Clear floor selection",
                        tint = TextDarkSecondary
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            HorizontalDivider(color = SurfaceBorderLight)
            Spacer(modifier = Modifier.height(8.dp))
            val footMode = if (summary.isSchematicFootprint) "Schematic (no placed 2D rooms)" else "Derived from placed rooms"
            val elevMode = if (summary.isEstimatedElevation) {
                "Estimated (${String.format(Locale.US, "%.1f", summary.elevationFeet)} ft)"
            } else {
                MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(summary.floor.elevationInches)
            }
            Text(
                text = "Footprint: ${String.format(Locale.US, "%.1f × %.1f ft", summary.widthFeet, summary.depthFeet)} ($footMode)",
                style = MaterialTheme.typography.bodySmall,
                color = TextDarkPrimary
            )
            Text(
                text = "Elevation: $elevMode",
                style = MaterialTheme.typography.bodySmall,
                color = TextDarkSecondary
            )
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = onOpenFloor3d,
                    modifier = Modifier.testTag("mp_building_3d_open_floor_button")
                ) {
                    Icon(imageVector = Icons.Filled.ViewInAr, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Open Floor 3D")
                }
            }
        }
    }
}

@Composable
private fun Building3dStatusCard(
    tag: String,
    title: String,
    message: String,
    primaryLabel: String,
    onPrimaryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, SurfaceBorderLight),
        modifier = modifier
            .padding(24.dp)
            .widthIn(max = 420.dp)
            .testTag(tag)
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = TextDarkPrimary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = TextDarkSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(onClick = onPrimaryClick) {
                Text(primaryLabel)
            }
        }
    }
}
