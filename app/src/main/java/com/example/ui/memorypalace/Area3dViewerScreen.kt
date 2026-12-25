package com.example.ui.memorypalace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.data.memorypalace.Area3dPickTarget
import com.example.data.memorypalace.Area3dScene
import com.example.data.memorypalace.Area3dSceneBuilder
import com.example.data.memorypalace.AreaOverlaySnapshot
import com.example.data.memorypalace.AreaPath
import com.example.data.memorypalace.AreaPathDraft
import com.example.data.memorypalace.AreaPathType
import com.example.data.memorypalace.AreaPathVertexInput
import com.example.data.memorypalace.AreaPoint
import com.example.data.memorypalace.AreaPointCategory
import com.example.data.memorypalace.AreaPointDraft
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationException
import com.example.data.memorypalace.MemoryPalaceArea
import com.example.data.memorypalace.MemoryPalaceAreaNode
import com.example.data.memorypalace.MemoryPalaceAreaOverlayRepository
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceBuilding
import com.example.data.memorypalace.MemoryPalaceBuildingNode
import com.example.data.memorypalace.MemoryPalaceFloorNode
import com.example.data.memorypalace.MemoryPalaceLocalPlacement2D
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Area3dInteractionMode {
    INSPECT,
    ADD_POINT,
    DRAW_PATH
}

private sealed interface Area3dPendingGroundOp {
    val promptText: String

    data class MovePoint(val point: AreaPoint) : Area3dPendingGroundOp {
        override val promptText: String = "Tap ground to move '${point.name}'"
    }

    data class AppendPathVertex(val path: AreaPath) : Area3dPendingGroundOp {
        override val promptText: String = "Tap ground (or a Point) to append vertex to '${path.name}'"
    }

    data class InsertAfterVertex(val path: AreaPath, val afterIndex: Int) : Area3dPendingGroundOp {
        override val promptText: String = "Tap ground to insert vertex after #${afterIndex + 1} on '${path.name}'"
    }

    data class MoveVertex(val path: AreaPath, val vertexIndex: Int) : Area3dPendingGroundOp {
        override val promptText: String = "Tap ground to move Vertex #${vertexIndex + 1} on '${path.name}'"
    }
}

private sealed interface Area3dLoadState {
    data object Loading : Area3dLoadState
    data object GlesUnavailable : Area3dLoadState
    data class NotFound(val reason: String) : Area3dLoadState
    data class Error(val message: String) : Area3dLoadState
    data class Loaded(
        val areaNode: MemoryPalaceAreaNode,
        val blueprintsByRoomId: Map<String, RoomBlueprint>
    ) : Area3dLoadState
}

/**
 * Lightweight Overview-only OpenGL ES 2.0 3D viewer for a Memory Palace [MemoryPalaceArea].
 *
 * Supports:
 * - Placed Buildings + honest Unplaced Building reporting (+ opt-in non-persisted preview)
 * - Explicit placement modes (`Inspect`, `Add Point`, `Draw Path`) so camera gestures never create geometry
 * - Full CRUD for Area Points & Area Paths / Roads backed by DB v13
 * - Drilldown into [Building3dViewerScreen]
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Area3dViewerScreen(
    areaId: String,
    initialAreaName: String,
    memoryPalaceRepository: MemoryPalaceRepository,
    blueprintRepository: MemoryPalaceBlueprintRepository,
    areaOverlayRepository: MemoryPalaceAreaOverlayRepository,
    onNavigateBack: () -> Unit,
    onOpenBuilding3d: (buildingId: String, buildingName: String) -> Unit,
    modifier: Modifier = Modifier,
    initialCameraSnapshot: Hierarchy3dCameraSnapshot? = null,
    onPersistCameraSnapshot: (Hierarchy3dCameraSnapshot?) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val glesSupported = remember(context) { Room3dGlSupport.isGles20Supported(context) }

    var retryNonce by remember { mutableIntStateOf(0) }
    var hierarchyReloadNonce by remember { mutableIntStateOf(0) }
    var renderVersion by remember { mutableIntStateOf(1) }
    var loadState by remember(areaId) { mutableStateOf<Area3dLoadState>(Area3dLoadState.Loading) }
    var hasFirstFrame by remember(areaId, retryNonce) { mutableStateOf(false) }
    var activeGlView by remember { mutableStateOf<Hierarchy3dGlSurfaceView?>(null) }

    var cameraSnapshot by remember(areaId) { mutableStateOf(initialCameraSnapshot) }
    var mode by remember(areaId) { mutableStateOf(Area3dInteractionMode.INSPECT) }
    var previewUnplaced by remember(areaId) { mutableStateOf(false) }
    var pendingGroundOp by remember(areaId) { mutableStateOf<Area3dPendingGroundOp?>(null) }
    var draftPathVertices by remember(areaId) { mutableStateOf<List<AreaPathVertexInput>>(emptyList()) }
    var selectedTargetKey by remember(areaId) { mutableStateOf<String?>(null) }

    var pendingNewPointCoords by remember { mutableStateOf<MemoryPalaceLocalPlacement2D?>(null) }
    var editingPoint by remember { mutableStateOf<AreaPoint?>(null) }
    var deletePointTarget by remember { mutableStateOf<Pair<AreaPoint, Int>?>(null) }

    var showCreatePathDialog by remember { mutableStateOf(false) }
    var editingPath by remember { mutableStateOf<AreaPath?>(null) }
    var deletePathTarget by remember { mutableStateOf<AreaPath?>(null) }
    var placingBuilding by remember { mutableStateOf<MemoryPalaceBuilding?>(null) }
    var showManagerDialog by remember { mutableStateOf(false) }

    var vpMatrixState by remember { mutableStateOf<FloatArray?>(null) }
    var viewportWidthPx by remember { mutableIntStateOf(0) }
    var viewportHeightPx by remember { mutableIntStateOf(0) }

    val overlaySnapshot by areaOverlayRepository.observeAreaOverlays(areaId)
        .collectAsState(initial = AreaOverlaySnapshot(areaId, emptyList(), emptyList()))

    fun publishSnapshotNow() {
        val snap = activeGlView?.getCameraSnapshot() ?: cameraSnapshot
        cameraSnapshot = snap
        onPersistCameraSnapshot(snap)
    }

    BackHandler {
        when {
            showManagerDialog -> showManagerDialog = false
            pendingNewPointCoords != null -> pendingNewPointCoords = null
            editingPoint != null -> editingPoint = null
            deletePointTarget != null -> deletePointTarget = null
            showCreatePathDialog -> showCreatePathDialog = false
            editingPath != null -> editingPath = null
            deletePathTarget != null -> deletePathTarget = null
            placingBuilding != null -> placingBuilding = null
            pendingGroundOp != null -> pendingGroundOp = null
            mode == Area3dInteractionMode.DRAW_PATH && draftPathVertices.isNotEmpty() -> {
                draftPathVertices = emptyList()
                mode = Area3dInteractionMode.INSPECT
            }
            mode != Area3dInteractionMode.INSPECT -> mode = Area3dInteractionMode.INSPECT
            selectedTargetKey != null -> selectedTargetKey = null
            else -> onNavigateBack()
        }
    }

    DisposableEffect(areaId) {
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "Area3dViewer",
            description = "Entered 3D Area Viewer (areaId=$areaId, gles20Supported=$glesSupported)",
            stage = "AREA_3D_OPENED"
        )
        onDispose {
            publishSnapshotNow()
            activeGlView?.beginTeardown()
            activeGlView = null
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "Area3dViewer",
                description = "Exited 3D Area Viewer (areaId=$areaId)",
                stage = "AREA_3D_CLOSED"
            )
        }
    }

    LaunchedEffect(areaId, glesSupported, retryNonce, hierarchyReloadNonce) {
        hasFirstFrame = false
        if (!glesSupported) {
            loadState = Area3dLoadState.GlesUnavailable
            return@LaunchedEffect
        }
        if (loadState !is Area3dLoadState.Loaded) {
            loadState = Area3dLoadState.Loading
        }
        val next = try {
            val loaded = withContext(Dispatchers.IO) {
                val area = memoryPalaceRepository.getActiveAreaById(areaId) ?: return@withContext null
                val buildings = memoryPalaceRepository.observeActiveBuildingsInArea(areaId).first()
                val blueprints = linkedMapOf<String, RoomBlueprint>()
                val buildingNodes = buildings.map { b ->
                    val floors = memoryPalaceRepository.observeActiveFloorsInBuilding(b.id).first()
                    val floorNodes = floors.map { f ->
                        val rooms = memoryPalaceRepository.observeActiveRoomsInFloor(f.id).first()
                        for (r in rooms) {
                            if (!r.isPlaced) continue
                            val bpRes = blueprintRepository.loadBlueprint(r.id)
                            val bp = bpRes.getOrNull()
                            if (bp != null) {
                                blueprints[r.id] = bp
                            } else {
                                val err = bpRes.exceptionOrNull()
                                if (err != null && (err !is BlueprintValidationException || err.code != BlueprintValidationErrorCode.ROOM_NOT_FOUND)) {
                                    throw err
                                }
                            }
                        }
                        MemoryPalaceFloorNode(floor = f, rooms = rooms)
                    }
                    MemoryPalaceBuildingNode(building = b, floors = floorNodes)
                }
                MemoryPalaceAreaNode(area = area, buildings = buildingNodes) to blueprints
            }
            if (loaded == null) {
                Area3dLoadState.NotFound("This area is missing or has been deleted.")
            } else {
                Area3dLoadState.Loaded(loaded.first, loaded.second)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "Area3dViewer",
                description = "Area 3D load failed (areaId=$areaId, type=${t::class.java.simpleName})",
                stage = "AREA_3D_LOAD_FAILED",
                throwable = t
            )
            Area3dLoadState.Error(t.message ?: "Unable to load 3D area overview.")
        }
        loadState = next
    }

    val loadedData = loadState as? Area3dLoadState.Loaded
    val areaScene: Area3dScene? = remember(loadedData, overlaySnapshot, previewUnplaced, draftPathVertices) {
        loadedData?.let { data ->
            Area3dSceneBuilder.buildAreaScene(
                areaNode = data.areaNode,
                blueprintsByRoomId = data.blueprintsByRoomId,
                points = overlaySnapshot.points,
                paths = overlaySnapshot.paths,
                includeUnplacedPreview = previewUnplaced,
                draftPathVerticesInches = draftPathVertices.map {
                    MemoryPalaceLocalPlacement2D(it.localXInches, it.localYInches)
                }
            )
        }
    }

    val resolvedSelection: Area3dPickTarget? = remember(areaScene, selectedTargetKey) {
        val key = selectedTargetKey ?: return@remember null
        val s = areaScene ?: return@remember null
        when {
            key.startsWith("BUILDING:") -> {
                val id = key.removePrefix("BUILDING:")
                s.renderedBuildings.firstOrNull { it.building.id == id }?.let { Area3dPickTarget.Building(it) }
            }
            key.startsWith("POINT:") -> {
                val id = key.removePrefix("POINT:")
                s.points.firstOrNull { it.id == id }?.let { Area3dPickTarget.Point(it) }
            }
            key.startsWith("PATH:") -> {
                val id = key.removePrefix("PATH:")
                s.paths.firstOrNull { it.id == id }?.let { Area3dPickTarget.Path(it) }
            }
            key.startsWith("VERTEX:") -> {
                val rest = key.removePrefix("VERTEX:")
                val idx = rest.lastIndexOf(':')
                if (idx > 0) {
                    val pId = rest.substring(0, idx)
                    val vOrder = rest.substring(idx + 1).toIntOrNull()
                    val path = s.paths.firstOrNull { it.id == pId }
                    val vertex = path?.vertices?.firstOrNull { it.orderIndex == vOrder }
                    if (path != null && vertex != null) Area3dPickTarget.PathVertex(path, vertex) else null
                } else null
            }
            else -> null
        }
    }

    LaunchedEffect(areaScene, resolvedSelection) {
        if (areaScene != null) {
            val hl = areaScene.buildSelectionHighlightLines(resolvedSelection)
            renderVersion += 1
            activeGlView?.updateScene(
                bounds = areaScene.bounds,
                data = Hierarchy3dRenderData(
                    version = renderVersion,
                    backgroundColor = Room3dDisplayDefaults.BACKGROUND_COLOR,
                    opaqueMesh = areaScene.opaqueMesh,
                    translucentMesh = areaScene.translucentMesh,
                    lineBuffer = areaScene.lineBuffer,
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

    val titleText = areaScene?.area?.name ?: initialAreaName

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("mp_area_3d_screen"),
        containerColor = SurfaceOffWhite,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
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
                        val subtitle = when {
                            areaScene != null -> "${areaScene.renderedBuildings.count { it.isPlacedInArea }} buildings · ${areaScene.points.size} pts · ${areaScene.paths.size} paths"
                            loadState is Area3dLoadState.GlesUnavailable -> "OpenGL ES 2.0 unavailable"
                            loadState is Area3dLoadState.Error -> "3D viewer error"
                            loadState is Area3dLoadState.NotFound -> "Area unavailable"
                            else -> "Loading Area 3D..."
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
                        modifier = Modifier.testTag("mp_area_3d_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextDarkPrimary)
                    }
                },
                actions = {
                    if (areaScene != null) {
                        IconButton(
                            onClick = { showManagerDialog = true },
                            modifier = Modifier.testTag("mp_area_3d_manage_button")
                        ) {
                            Icon(Icons.Filled.Layers, contentDescription = "Manage Area points, paths & buildings", tint = TextDarkPrimary)
                        }
                        IconButton(
                            onClick = { activeGlView?.resetCamera() },
                            modifier = Modifier.testTag("mp_area_3d_reset_button")
                        ) {
                            Icon(Icons.Filled.CenterFocusWeak, contentDescription = "Reset 3D camera", tint = TextDarkPrimary)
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
            when (val state = loadState) {
                Area3dLoadState.Loading -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Loading 3D area overview...", style = MaterialTheme.typography.bodyMedium, color = TextDarkSecondary)
                    }
                }

                Area3dLoadState.GlesUnavailable -> {
                    Area3dStatusCard(
                        tag = "mp_area_3d_gles_unavailable",
                        title = "OpenGL ES 2.0 Not Available",
                        message = "This environment does not support OpenGL ES 2.0 for 3D area rendering.",
                        buttonLabel = "Go Back",
                        onButtonClick = onNavigateBack,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                is Area3dLoadState.NotFound -> {
                    Area3dStatusCard(
                        tag = "mp_area_3d_empty_state",
                        title = "Area Unavailable",
                        message = state.reason,
                        buttonLabel = "Back to Explore",
                        onButtonClick = onNavigateBack,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                is Area3dLoadState.Error -> {
                    Area3dStatusCard(
                        tag = "mp_area_3d_error_state",
                        title = "3D Area Error",
                        message = state.message,
                        buttonLabel = "Retry",
                        onButtonClick = { retryNonce += 1 },
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                is Area3dLoadState.Loaded -> {
                    val scene = areaScene ?: return@Box
                    key(areaId, retryNonce) {
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("mp_area_3d_gl_surface"),
                            factory = { ctx ->
                                val initHighlight = scene.buildSelectionHighlightLines(resolvedSelection)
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
                                                source = "Area3dViewer",
                                                description = "Rendered first Area 3D frame (areaId=$areaId, buildings=${scene.renderedBuildings.size}, points=${scene.points.size}, paths=${scene.paths.size})",
                                                stage = "AREA_3D_FIRST_FRAME"
                                            )
                                        }
                                    },
                                    onRenderError = { err ->
                                        DiagnosticRepository.log(
                                            severity = LogSeverity.ERROR,
                                            source = "Area3dViewer",
                                            description = "Area 3D render error (areaId=$areaId, type=${err::class.java.simpleName})",
                                            stage = "AREA_3D_RENDER_ERROR",
                                            throwable = err
                                        )
                                        loadState = Area3dLoadState.Error(err.message ?: "GLES error")
                                    },
                                    onProjectionUpdated = { vp, w, h ->
                                        vpMatrixState = vp
                                        viewportWidthPx = w
                                        viewportHeightPx = h
                                    },
                                    onTapRay = { ray, groundInches ->
                                        val activeOp = pendingGroundOp
                                        if (activeOp != null) {
                                            val hitPoint = (scene.pickTarget(ray) as? Area3dPickTarget.Point)?.point
                                            val coords = if (hitPoint != null) {
                                                MemoryPalaceLocalPlacement2D(hitPoint.localXInches, hitPoint.localYInches)
                                            } else groundInches
                                            if (coords == null) {
                                                scope.launch { snackbarHostState.showSnackbar("Tap closer to the ground grid.") }
                                            } else {
                                                scope.launch {
                                                    when (activeOp) {
                                                        is Area3dPendingGroundOp.MovePoint -> {
                                                            areaOverlayRepository.updatePoint(
                                                                pointId = activeOp.point.id,
                                                                localXInches = coords.xInches,
                                                                localYInches = coords.yInches
                                                            ).onSuccess {
                                                                DiagnosticRepository.log(
                                                                    LogSeverity.INFO,
                                                                    "Area3dViewer",
                                                                    "Moved Area Point (areaId=$areaId, pointId=${activeOp.point.id})",
                                                                    stage = "AREA_POINT_UPDATED"
                                                                )
                                                            }
                                                        }
                                                        is Area3dPendingGroundOp.AppendPathVertex -> {
                                                            areaOverlayRepository.appendPathVertex(
                                                                pathId = activeOp.path.id,
                                                                input = AreaPathVertexInput(coords.xInches, coords.yInches, hitPoint?.id)
                                                            ).onSuccess { updated ->
                                                                DiagnosticRepository.log(
                                                                    LogSeverity.INFO,
                                                                    "Area3dViewer",
                                                                    "Appended vertex (areaId=$areaId, pathId=${updated.id}, vertices=${updated.vertices.size})",
                                                                    stage = "AREA_PATH_VERTEX_CHANGED"
                                                                )
                                                            }
                                                        }
                                                        is Area3dPendingGroundOp.InsertAfterVertex -> {
                                                            areaOverlayRepository.insertPathVertexAfter(
                                                                pathId = activeOp.path.id,
                                                                afterIndex = activeOp.afterIndex,
                                                                input = AreaPathVertexInput(coords.xInches, coords.yInches, hitPoint?.id)
                                                            ).onSuccess { updated ->
                                                                DiagnosticRepository.log(
                                                                    LogSeverity.INFO,
                                                                    "Area3dViewer",
                                                                    "Inserted vertex (areaId=$areaId, pathId=${updated.id}, vertices=${updated.vertices.size})",
                                                                    stage = "AREA_PATH_VERTEX_CHANGED"
                                                                )
                                                            }
                                                        }
                                                        is Area3dPendingGroundOp.MoveVertex -> {
                                                            val targetVertex = activeOp.path.vertices.getOrNull(activeOp.vertexIndex)
                                                            if (targetVertex != null) {
                                                                areaOverlayRepository.movePathVertex(
                                                                    pathId = activeOp.path.id,
                                                                    vertexId = targetVertex.id,
                                                                    localXInches = coords.xInches,
                                                                    localYInches = coords.yInches,
                                                                    pointId = hitPoint?.id,
                                                                    updatePointLink = true
                                                                ).onSuccess { updated ->
                                                                    DiagnosticRepository.log(
                                                                        LogSeverity.INFO,
                                                                        "Area3dViewer",
                                                                        "Moved vertex (areaId=$areaId, pathId=${updated.id})",
                                                                        stage = "AREA_PATH_VERTEX_CHANGED"
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                    pendingGroundOp = null
                                                }
                                            }
                                        } else {
                                            when (mode) {
                                                Area3dInteractionMode.INSPECT -> {
                                                    val picked = scene.pickTarget(ray)
                                                    selectedTargetKey = picked?.targetKey
                                                }
                                                Area3dInteractionMode.ADD_POINT -> {
                                                    if (groundInches == null) {
                                                        scope.launch { snackbarHostState.showSnackbar("Tap the Area ground surface to place a point.") }
                                                    } else {
                                                        pendingNewPointCoords = groundInches
                                                    }
                                                }
                                                Area3dInteractionMode.DRAW_PATH -> {
                                                    val snappedPt = (scene.pickTarget(ray) as? Area3dPickTarget.Point)?.point
                                                    val nextVertex = when {
                                                        snappedPt != null -> AreaPathVertexInput(
                                                            localXInches = snappedPt.localXInches,
                                                            localYInches = snappedPt.localYInches,
                                                            pointId = snappedPt.id
                                                        )
                                                        groundInches != null -> AreaPathVertexInput(
                                                            localXInches = groundInches.xInches,
                                                            localYInches = groundInches.yInches,
                                                            pointId = null
                                                        )
                                                        else -> null
                                                    }
                                                    if (nextVertex == null) {
                                                        scope.launch { snackbarHostState.showSnackbar("Tap the Area ground to place path vertices.") }
                                                    } else {
                                                        draftPathVertices = draftPathVertices + nextVertex
                                                    }
                                                }
                                            }
                                        }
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
                        selectedKey = selectedTargetKey,
                        onSelectAnchor = { anchor ->
                            if (mode == Area3dInteractionMode.INSPECT && pendingGroundOp == null) {
                                selectedTargetKey = anchor.targetKey
                            }
                        }
                    )

                    // Top controls: explicit mode bar + Draw Path bar + Unplaced buildings notice
                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = mode == Area3dInteractionMode.INSPECT && pendingGroundOp == null,
                                onClick = {
                                    pendingGroundOp = null
                                    mode = Area3dInteractionMode.INSPECT
                                },
                                leadingIcon = { Icon(Icons.Filled.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Inspect") },
                                modifier = Modifier.testTag("mp_area_3d_mode_inspect")
                            )
                            FilterChip(
                                selected = mode == Area3dInteractionMode.ADD_POINT,
                                onClick = {
                                    pendingGroundOp = null
                                    selectedTargetKey = null
                                    mode = Area3dInteractionMode.ADD_POINT
                                },
                                leadingIcon = { Icon(Icons.Filled.AddLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Add Point") },
                                modifier = Modifier.testTag("mp_area_3d_mode_add_point")
                            )
                            FilterChip(
                                selected = mode == Area3dInteractionMode.DRAW_PATH,
                                onClick = {
                                    pendingGroundOp = null
                                    selectedTargetKey = null
                                    mode = Area3dInteractionMode.DRAW_PATH
                                },
                                leadingIcon = { Icon(Icons.Filled.Timeline, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Draw Path") },
                                modifier = Modifier.testTag("mp_area_3d_mode_draw_path")
                            )
                            if (scene.unplacedBuildings.isNotEmpty()) {
                                FilterChip(
                                    selected = previewUnplaced,
                                    onClick = { previewUnplaced = !previewUnplaced },
                                    leadingIcon = { Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("Preview Unplaced (${scene.unplacedBuildings.size})") },
                                    modifier = Modifier.testTag("mp_area_3d_preview_unplaced_chip")
                                )
                            }
                        }

                        if (pendingGroundOp != null) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.96f),
                                border = BorderStroke(1.dp, SurfaceBorderLight)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = pendingGroundOp!!.promptText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextDarkPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = { pendingGroundOp = null }) { Text("Cancel") }
                                }
                            }
                        } else if (mode == Area3dInteractionMode.ADD_POINT) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.95f)
                            ) {
                                Text(
                                    text = "Tap ground to create an Area Point. Drag or pinch moves the camera without adding points.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextDarkPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        } else if (mode == Area3dInteractionMode.DRAW_PATH) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.96f),
                                border = BorderStroke(1.dp, SurfaceBorderLight),
                                modifier = Modifier.testTag("mp_area_3d_draw_path_bar")
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Vertices: ${draftPathVertices.size}",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = TextDarkPrimary
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        TextButton(
                                            onClick = { draftPathVertices = draftPathVertices.dropLast(1) },
                                            enabled = draftPathVertices.isNotEmpty(),
                                            modifier = Modifier.testTag("mp_area_3d_draw_undo_button")
                                        ) { Text("Undo") }
                                        TextButton(
                                            onClick = {
                                                draftPathVertices = emptyList()
                                                mode = Area3dInteractionMode.INSPECT
                                            },
                                            modifier = Modifier.testTag("mp_area_3d_draw_cancel_button")
                                        ) { Text("Cancel") }
                                        Button(
                                            onClick = { showCreatePathDialog = true },
                                            enabled = draftPathVertices.size >= 2,
                                            modifier = Modifier.testTag("mp_area_3d_draw_finish_button")
                                        ) { Text("Finish") }
                                    }
                                }
                            }
                        } else if (scene.renderedBuildings.isEmpty() && scene.points.isEmpty() && scene.paths.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                border = BorderStroke(1.dp, SurfaceBorderLight),
                                modifier = Modifier.testTag("mp_area_3d_empty_ground_hint")
                            ) {
                                Text(
                                    text = if (scene.unplacedBuildings.isNotEmpty()) {
                                        "${scene.unplacedBuildings.size} unplaced building(s). Use Manage Layers to set placement, or toggle Preview Unplaced."
                                    } else {
                                        "Area ground ready. Add Points, Draw Paths, or place Buildings from Manage Layers."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextDarkSecondary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    val activeSelection = resolvedSelection
                    if (activeSelection != null && pendingGroundOp == null && mode == Area3dInteractionMode.INSPECT) {
                        val pointsById = remember(scene.points) { scene.points.associateBy { it.id } }
                        Area3dSelectionCard(
                            target = activeSelection,
                            pointsById = pointsById,
                            onDismiss = { selectedTargetKey = null },
                            onOpenBuilding3d = { b ->
                                publishSnapshotNow()
                                onOpenBuilding3d(b.id, b.name)
                            },
                            onEditBuildingPlacement = { b -> placingBuilding = b },
                            onEditPoint = { pt -> editingPoint = pt },
                            onStartMovePoint = { pt ->
                                pendingGroundOp = Area3dPendingGroundOp.MovePoint(pt)
                            },
                            onRequestDeletePoint = { pt ->
                                scope.launch {
                                    val refs = withContext(Dispatchers.IO) {
                                        areaOverlayRepository.countPathsReferencingPoint(pt.id)
                                    }
                                    deletePointTarget = pt to refs
                                }
                            },
                            onEditPath = { path -> editingPath = path },
                            onStartAppendPathVertex = { path ->
                                pendingGroundOp = Area3dPendingGroundOp.AppendPathVertex(path)
                            },
                            onRequestDeletePath = { path -> deletePathTarget = path },
                            onStartMoveVertex = { path, idx ->
                                pendingGroundOp = Area3dPendingGroundOp.MoveVertex(path, idx)
                            },
                            onStartInsertAfterVertex = { path, idx ->
                                pendingGroundOp = Area3dPendingGroundOp.InsertAfterVertex(path, idx)
                            },
                            onDeleteVertex = { path, vId ->
                                scope.launch {
                                    areaOverlayRepository.deletePathVertex(path.id, vId)
                                        .onSuccess { updated ->
                                            selectedTargetKey = "PATH:${updated.id}"
                                            DiagnosticRepository.log(
                                                LogSeverity.INFO,
                                                "Area3dViewer",
                                                "Deleted vertex (areaId=$areaId, pathId=${updated.id}, vertices=${updated.vertices.size})",
                                                stage = "AREA_PATH_VERTEX_CHANGED"
                                            )
                                        }
                                        .onFailure { err ->
                                            snackbarHostState.showSnackbar(err.message ?: "Unable to remove vertex.")
                                        }
                                }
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

    // Create Area Point Dialog
    pendingNewPointCoords?.let { coords ->
        AreaPointEditorDialog(
            title = "Create Area Point",
            initialName = "",
            initialCategory = AreaPointCategory.LANDMARK,
            initialXInches = coords.xInches,
            initialYInches = coords.yInches,
            confirmLabel = "Create Point",
            onDismiss = { pendingNewPointCoords = null },
            onConfirm = { name, category, xIn, yIn ->
                scope.launch {
                    areaOverlayRepository.createPoint(
                        AreaPointDraft(
                            areaId = areaId,
                            name = name,
                            category = category,
                            localXInches = xIn,
                            localYInches = yIn
                        )
                    ).onSuccess { created ->
                        pendingNewPointCoords = null
                        mode = Area3dInteractionMode.INSPECT
                        selectedTargetKey = "POINT:${created.id}"
                        DiagnosticRepository.log(
                            LogSeverity.INFO,
                            "Area3dViewer",
                            "Created Area Point (areaId=$areaId, pointId=${created.id}, category=${created.category.name})",
                            stage = "AREA_POINT_CREATED"
                        )
                    }.onFailure { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Unable to create Area Point.")
                    }
                }
            }
        )
    }

    // Edit Area Point Dialog
    editingPoint?.let { pt ->
        AreaPointEditorDialog(
            title = "Edit Area Point",
            initialName = pt.name,
            initialCategory = pt.category,
            initialXInches = pt.localXInches,
            initialYInches = pt.localYInches,
            confirmLabel = "Save",
            onDismiss = { editingPoint = null },
            onConfirm = { name, category, xIn, yIn ->
                scope.launch {
                    areaOverlayRepository.updatePoint(
                        pointId = pt.id,
                        name = name,
                        category = category,
                        localXInches = xIn,
                        localYInches = yIn
                    ).onSuccess { updated ->
                        editingPoint = null
                        DiagnosticRepository.log(
                            LogSeverity.INFO,
                            "Area3dViewer",
                            "Updated Area Point (areaId=$areaId, pointId=${updated.id}, category=${updated.category.name})",
                            stage = "AREA_POINT_UPDATED"
                        )
                    }.onFailure { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Unable to update Area Point.")
                    }
                }
            }
        )
    }

    // Delete Area Point Confirmation
    deletePointTarget?.let { (pt, refCount) ->
        AlertDialog(
            onDismissRequest = { deletePointTarget = null },
            modifier = Modifier.testTag("mp_area_3d_delete_point_confirm_dialog"),
            title = { Text("Delete Area Point?") },
            text = {
                val msg = if (refCount > 0) {
                    "Delete '${pt.name}'? Warning: $refCount ${if (refCount == 1) "path references" else "paths reference"} this point. Existing paths will keep their coordinates, but their snap link to this point will be cleared."
                } else {
                    "Delete '${pt.name}' permanently?"
                }
                Text(msg)
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            areaOverlayRepository.deletePoint(pt.id).onSuccess {
                                if (selectedTargetKey == "POINT:${pt.id}") selectedTargetKey = null
                                deletePointTarget = null
                                DiagnosticRepository.log(
                                    LogSeverity.INFO,
                                    "Area3dViewer",
                                    "Deleted Area Point (areaId=$areaId, pointId=${pt.id}, unlinkedPaths=$refCount)",
                                    stage = "AREA_POINT_DELETED"
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete Point") }
            },
            dismissButton = {
                TextButton(onClick = { deletePointTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Create Area Path Dialog
    if (showCreatePathDialog && draftPathVertices.size >= 2) {
        AreaPathEditorDialog(
            title = "Save Area Path (${draftPathVertices.size} vertices)",
            initialName = "",
            initialType = AreaPathType.FOOTPATH,
            initialWidthInches = null,
            confirmLabel = "Create Path",
            onDismiss = { showCreatePathDialog = false },
            onConfirm = { name, type, widthIn ->
                scope.launch {
                    areaOverlayRepository.createPath(
                        AreaPathDraft(
                            areaId = areaId,
                            name = name,
                            pathType = type,
                            widthInches = widthIn,
                            vertices = draftPathVertices
                        )
                    ).onSuccess { created ->
                        showCreatePathDialog = false
                        draftPathVertices = emptyList()
                        mode = Area3dInteractionMode.INSPECT
                        selectedTargetKey = "PATH:${created.id}"
                        DiagnosticRepository.log(
                            LogSeverity.INFO,
                            "Area3dViewer",
                            "Created Area Path (areaId=$areaId, pathId=${created.id}, type=${created.pathType.name}, vertices=${created.vertices.size})",
                            stage = "AREA_PATH_CREATED"
                        )
                    }.onFailure { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Unable to create Area Path.")
                    }
                }
            }
        )
    }

    // Edit Area Path Dialog
    editingPath?.let { path ->
        AreaPathEditorDialog(
            title = "Edit Area Path",
            initialName = path.name,
            initialType = path.pathType,
            initialWidthInches = path.widthInches,
            confirmLabel = "Save",
            onDismiss = { editingPath = null },
            onConfirm = { name, type, widthIn ->
                scope.launch {
                    areaOverlayRepository.updatePathMetadata(
                        pathId = path.id,
                        name = name,
                        pathType = type,
                        widthInches = widthIn,
                        updateWidth = true
                    ).onSuccess { updated ->
                        editingPath = null
                        DiagnosticRepository.log(
                            LogSeverity.INFO,
                            "Area3dViewer",
                            "Updated Area Path (areaId=$areaId, pathId=${updated.id}, type=${updated.pathType.name})",
                            stage = "AREA_PATH_UPDATED"
                        )
                    }.onFailure { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Unable to update Area Path.")
                    }
                }
            }
        )
    }

    // Delete Area Path Confirmation
    deletePathTarget?.let { path ->
        AlertDialog(
            onDismissRequest = { deletePathTarget = null },
            modifier = Modifier.testTag("mp_area_3d_delete_path_confirm_dialog"),
            title = { Text("Delete Area Path?") },
            text = { Text("Delete '${path.name}' (${path.vertices.size} vertices) permanently?") },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            areaOverlayRepository.deletePath(path.id).onSuccess {
                                if (selectedTargetKey == "PATH:${path.id}" || selectedTargetKey?.startsWith("VERTEX:${path.id}:") == true) {
                                    selectedTargetKey = null
                                }
                                deletePathTarget = null
                                DiagnosticRepository.log(
                                    LogSeverity.INFO,
                                    "Area3dViewer",
                                    "Deleted Area Path (areaId=$areaId, pathId=${path.id})",
                                    stage = "AREA_PATH_DELETED"
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete Path") }
            },
            dismissButton = {
                TextButton(onClick = { deletePathTarget = null }) { Text("Cancel") }
            }
        )
    }

    // Explicit Building Placement Dialog
    placingBuilding?.let { b ->
        BuildingPlacementDialog(
            building = b,
            onDismiss = { placingBuilding = null },
            onConfirmPlacement = { xIn, yIn, rotDeg ->
                scope.launch {
                    memoryPalaceRepository.updateBuilding(
                        buildingId = b.id,
                        localXInches = xIn,
                        localYInches = yIn,
                        updatePlacement = true,
                        rotationDegrees = rotDeg
                    ).onSuccess { updated ->
                        placingBuilding = null
                        hierarchyReloadNonce += 1
                        if (updated.isPlaced) {
                            selectedTargetKey = "BUILDING:${updated.id}"
                        } else if (selectedTargetKey == "BUILDING:${updated.id}") {
                            selectedTargetKey = null
                        }
                        DiagnosticRepository.log(
                            LogSeverity.INFO,
                            "Area3dViewer",
                            "Saved explicit Building placement in Area (areaId=$areaId, buildingId=${updated.id}, placed=${updated.isPlaced})",
                            stage = "AREA_BUILDING_PLACEMENT_SAVED"
                        )
                    }.onFailure { err ->
                        snackbarHostState.showSnackbar(err.message ?: "Unable to save building placement.")
                    }
                }
            }
        )
    }

    // Area Manager Dialog
    if (showManagerDialog && areaScene != null) {
        AreaOverlaysManagerDialog(
            scene = areaScene,
            onDismiss = { showManagerDialog = false },
            onAddPointManual = {
                showManagerDialog = false
                pendingNewPointCoords = MemoryPalaceLocalPlacement2D(0.0, 0.0)
            },
            onSelectBuilding = { b ->
                showManagerDialog = false
                mode = Area3dInteractionMode.INSPECT
                selectedTargetKey = "BUILDING:${b.id}"
            },
            onPlaceBuilding = { b ->
                showManagerDialog = false
                placingBuilding = b
            },
            onSelectPoint = { pt ->
                showManagerDialog = false
                mode = Area3dInteractionMode.INSPECT
                selectedTargetKey = "POINT:${pt.id}"
            },
            onSelectPath = { path ->
                showManagerDialog = false
                mode = Area3dInteractionMode.INSPECT
                selectedTargetKey = "PATH:${path.id}"
            }
        )
    }
}

@Composable
private fun Area3dStatusCard(
    tag: String,
    title: String,
    message: String,
    buttonLabel: String,
    onButtonClick: () -> Unit,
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
            Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
            Spacer(modifier = Modifier.height(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = TextDarkPrimary, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(6.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = TextDarkSecondary, textAlign = TextAlign.Center)
            Spacer(modifier = Modifier.height(16.dp))
            OutlinedButton(onClick = onButtonClick) { Text(buttonLabel) }
        }
    }
}
