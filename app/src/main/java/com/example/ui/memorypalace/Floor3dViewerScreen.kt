package com.example.ui.memorypalace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationException
import com.example.data.memorypalace.Floor3dRenderedRoomSummary
import com.example.data.memorypalace.Floor3dRoomInput
import com.example.data.memorypalace.Floor3dRoomSkipReason
import com.example.data.memorypalace.Floor3dSceneBuilder
import com.example.data.memorypalace.Floor3dSceneResult
import com.example.data.memorypalace.Floor3dSkippedRoom
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceDoorConnectionRepository
import com.example.data.memorypalace.MemoryPalaceFloor
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.Room3dPickTarget
import com.example.data.memorypalace.Room3dScene
import com.example.data.memorypalace.SpatialElementType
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

private sealed interface Floor3dViewerState {
    data object Loading : Floor3dViewerState
    data object GlesUnavailable : Floor3dViewerState
    data class EmptyOrInvalid(
        val floor: MemoryPalaceFloor?,
        val reason: String,
        val skippedRooms: List<Floor3dSkippedRoom>
    ) : Floor3dViewerState

    data class Error(val message: String) : Floor3dViewerState
    data class Ready(
        val floor: MemoryPalaceFloor,
        val scene: Room3dScene,
        val renderedRooms: List<Floor3dRenderedRoomSummary>,
        val skippedRooms: List<Floor3dSkippedRoom>,
        val doorConnectionsCount: Int
    ) : Floor3dViewerState
}

/**
 * Optional read-only Single-Floor OpenGL ES 2.0 3D Viewer for Memory Palace.
 *
 * Composes active child rooms belonging to [floorId] at their persisted local coordinates
 * (`localXInches`, `localYInches`, `localZInches`, `rotationDegrees`) using their saved
 * 2D blueprints, reusing [Room3dGlSurfaceView], `Option 3` Overview + First-Person cameras,
 * and temporary 50% wall cutaway / ceiling toggles without ever mutating DB records.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Floor3dViewerScreen(
    floorId: String,
    initialFloorName: String,
    memoryPalaceRepository: MemoryPalaceRepository,
    blueprintRepository: MemoryPalaceBlueprintRepository,
    doorConnectionRepository: MemoryPalaceDoorConnectionRepository? = null,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialCameraSnapshot: Room3dCameraSnapshot? = null,
    initialShowCeilingRoof: Boolean = true,
    initialCutawayPreview: Boolean = false,
    onPersistViewerState: (
        camera: Room3dCameraSnapshot?,
        showCeiling: Boolean,
        cutawayPreview: Boolean
    ) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val glesSupported = remember(context) { Room3dGlSupport.isGles20Supported(context) }

    var retryNonce by remember { mutableIntStateOf(0) }
    var viewerState by remember(floorId) { mutableStateOf<Floor3dViewerState>(Floor3dViewerState.Loading) }
    var hasFirstFrame by remember(floorId, retryNonce) { mutableStateOf(false) }
    var activeGlView by remember { mutableStateOf<Room3dGlSurfaceView?>(null) }

    var cameraSnapshot by remember(floorId) { mutableStateOf(initialCameraSnapshot) }
    var showCeilingRoof by remember(floorId) { mutableStateOf(initialShowCeilingRoof) }
    var cutawayPreview by remember(floorId) { mutableStateOf(initialCutawayPreview) }
    var showVisibilityMenu by remember { mutableStateOf(false) }
    var showFloorInfoDialog by remember { mutableStateOf(false) }
    var selectedTarget by remember(floorId) { mutableStateOf<Room3dPickTarget?>(null) }

    val activeViewMode = cameraSnapshot?.viewMode ?: Room3dCamera.CameraViewMode.OVERVIEW

    fun publishStateNow() {
        val snap = activeGlView?.getCameraSnapshot() ?: cameraSnapshot
        cameraSnapshot = snap
        onPersistViewerState(snap, showCeilingRoof, cutawayPreview)
    }

    BackHandler {
        when {
            showFloorInfoDialog -> showFloorInfoDialog = false
            selectedTarget != null -> {
                selectedTarget = null
                activeGlView?.setSelectedElement(null, null)
            }
            else -> onNavigateBack()
        }
    }

    DisposableEffect(floorId) {
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "Floor3dViewer",
            description = "Entered 3D Floor Viewer (floorId=$floorId, gles20Supported=$glesSupported)",
            stage = "FLOOR_3D_OPENED"
        )
        onDispose {
            publishStateNow()
            activeGlView?.beginTeardown()
            activeGlView = null
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "Floor3dViewer",
                description = "Exited 3D Floor Viewer (floorId=$floorId)",
                stage = "FLOOR_3D_CLOSED"
            )
        }
    }

    LaunchedEffect(floorId, glesSupported, retryNonce) {
        hasFirstFrame = false
        if (!glesSupported) {
            viewerState = Floor3dViewerState.GlesUnavailable
            return@LaunchedEffect
        }
        viewerState = Floor3dViewerState.Loading
        val nextState = try {
            val loaded = withContext(Dispatchers.IO) {
                val floor = memoryPalaceRepository.getActiveFloorById(floorId) ?: return@withContext null
                val childRooms = memoryPalaceRepository.observeActiveRoomsInFloor(floorId).first()
                val roomInputs = childRooms.map { room ->
                    if (!room.isPlaced) {
                        Floor3dRoomInput(room = room, blueprint = null)
                    } else {
                        val bpResult = blueprintRepository.loadBlueprint(room.id)
                        val bp = bpResult.getOrNull()
                        if (bp == null) {
                            val err = bpResult.exceptionOrNull()
                            if (err != null && (err !is BlueprintValidationException || err.code != BlueprintValidationErrorCode.ROOM_NOT_FOUND)) {
                                throw err
                            }
                        }
                        Floor3dRoomInput(room = room, blueprint = bp)
                    }
                }
                val connections = doorConnectionRepository?.getAllConnectionsOnce().orEmpty()
                Triple(floor, roomInputs, connections)
            }
            if (loaded == null) {
                Floor3dViewerState.EmptyOrInvalid(
                    floor = null,
                    reason = context.getString(R.string.mp_floor_3d_not_found),
                    skippedRooms = emptyList()
                )
            } else {
                val (floor, roomInputs, connections) = loaded
                when (
                    val built = withContext(Dispatchers.Default) {
                        Floor3dSceneBuilder.buildFloorScene(floor, roomInputs, connections, cutawayPreview = false)
                    }
                ) {
                    is Floor3dSceneResult.Ready -> Floor3dViewerState.Ready(
                        floor = built.floor,
                        scene = built.scene,
                        renderedRooms = built.renderedRooms,
                        skippedRooms = built.skippedRooms,
                        doorConnectionsCount = built.doorConnectionsCount
                    )
                    is Floor3dSceneResult.EmptyOrInvalid -> Floor3dViewerState.EmptyOrInvalid(
                        floor = built.floor,
                        reason = built.reason,
                        skippedRooms = built.skippedRooms
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "Floor3dViewer",
                description = "Failed loading 3D floor scene (floorId=$floorId): ${t.message ?: t.javaClass.simpleName}",
                stage = "FLOOR_3D_LOAD_FAILED",
                throwable = t
            )
            Floor3dViewerState.Error(t.message ?: context.getString(R.string.mp_floor_3d_load_error_fallback))
        }
        viewerState = nextState
    }

    DisposableEffect(lifecycleOwner, activeGlView) {
        val glView = activeGlView ?: return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> glView.pauseForLifecycle()
                Lifecycle.Event.ON_RESUME -> glView.resumeForLifecycle()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val ready = viewerState as? Floor3dViewerState.Ready
    val titleText = ready?.floor?.name?.ifBlank { initialFloorName }
        ?: (viewerState as? Floor3dViewerState.EmptyOrInvalid)?.floor?.name?.ifBlank { initialFloorName }
        ?: initialFloorName
    val subtitleText = ready?.let { r ->
        val modeTag = if (activeViewMode == Room3dCamera.CameraViewMode.FIRST_PERSON) "1st-Person" else "Overview"
        "$modeTag · ${r.renderedRooms.size} room(s) · ${r.scene.wallInfoById.size} w · ${r.scene.openingInfoById.size} o · ${r.scene.furnitureInfoById.size} f"
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("mp_floor_3d_viewer_root"),
        containerColor = SurfaceOffWhite,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("mp_floor_3d_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.mp_3d_back_cd)
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = titleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (subtitleText != null) {
                            Text(
                                text = subtitleText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 11.sp,
                                color = TextDarkSecondary
                            )
                        }
                    }
                },
                actions = {
                    if (ready != null) {
                        IconButton(
                            onClick = {
                                val nextMode = if (activeViewMode == Room3dCamera.CameraViewMode.FIRST_PERSON) {
                                    Room3dCamera.CameraViewMode.OVERVIEW
                                } else {
                                    Room3dCamera.CameraViewMode.FIRST_PERSON
                                }
                                activeGlView?.setViewMode(nextMode)
                                publishStateNow()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("mp_floor_3d_camera_mode_button")
                        ) {
                            Icon(
                                imageVector = if (activeViewMode == Room3dCamera.CameraViewMode.FIRST_PERSON) {
                                    Icons.Filled.Public
                                } else {
                                    Icons.AutoMirrored.Filled.DirectionsWalk
                                },
                                contentDescription = stringResource(
                                    if (activeViewMode == Room3dCamera.CameraViewMode.FIRST_PERSON) {
                                        R.string.mp_3d_switch_to_overview_cd
                                    } else {
                                        R.string.mp_3d_switch_to_fp_cd
                                    }
                                ),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        Box {
                            IconButton(
                                onClick = { showVisibilityMenu = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("mp_floor_3d_visibility_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Layers,
                                    contentDescription = stringResource(id = R.string.mp_3d_visibility_cd),
                                    tint = TextDarkPrimary
                                )
                            }
                            DropdownMenu(
                                expanded = showVisibilityMenu,
                                onDismissRequest = { showVisibilityMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = showCeilingRoof, onCheckedChange = null)
                                            Text(stringResource(id = R.string.mp_3d_toggle_ceiling))
                                        }
                                    },
                                    modifier = Modifier.testTag("mp_floor_3d_toggle_ceiling"),
                                    onClick = {
                                        showCeilingRoof = !showCeilingRoof
                                        activeGlView?.setCeilingVisible(showCeilingRoof)
                                        publishStateNow()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(checked = cutawayPreview, onCheckedChange = null)
                                            Text(stringResource(id = R.string.mp_3d_toggle_cutaway))
                                        }
                                    },
                                    modifier = Modifier.testTag("mp_floor_3d_toggle_cutaway"),
                                    onClick = {
                                        cutawayPreview = !cutawayPreview
                                        activeGlView?.setCutawayPreview(cutawayPreview)
                                        publishStateNow()
                                    }
                                )
                            }
                        }

                        IconButton(
                            onClick = { showFloorInfoDialog = true },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("mp_floor_3d_info_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = stringResource(id = R.string.mp_floor_3d_info_cd),
                                tint = TextDarkPrimary
                            )
                        }

                        IconButton(
                            onClick = {
                                activeGlView?.resetCamera()
                                publishStateNow()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("mp_floor_3d_reset_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CenterFocusWeak,
                                contentDescription = stringResource(id = R.string.mp_3d_reset_camera_cd),
                                tint = TextDarkPrimary
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            when (val state = viewerState) {
                is Floor3dViewerState.Loading -> Floor3dLoadingContent()
                is Floor3dViewerState.GlesUnavailable -> {
                    Floor3dStatusContent(
                        tag = "mp_floor_3d_gles_unavailable",
                        icon = Icons.Filled.ErrorOutline,
                        title = stringResource(id = R.string.mp_3d_unavailable_title),
                        body = stringResource(id = R.string.mp_3d_unavailable_body),
                        primaryActionLabel = stringResource(id = R.string.mp_3d_back_action),
                        onPrimaryAction = onNavigateBack
                    )
                }
                is Floor3dViewerState.EmptyOrInvalid -> {
                    Floor3dEmptyStateContent(
                        reason = state.reason,
                        skippedRooms = state.skippedRooms,
                        onBack = onNavigateBack
                    )
                }
                is Floor3dViewerState.Error -> {
                    Floor3dStatusContent(
                        tag = "mp_floor_3d_error_state",
                        icon = Icons.Filled.ErrorOutline,
                        title = stringResource(id = R.string.mp_floor_3d_error_title),
                        body = state.message,
                        primaryActionLabel = stringResource(id = R.string.blueprint_action_retry),
                        onPrimaryAction = { retryNonce++ },
                        secondaryActionLabel = stringResource(id = R.string.mp_3d_back_action),
                        onSecondaryAction = onNavigateBack
                    )
                }
                is Floor3dViewerState.Ready -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        key(floorId, retryNonce) {
                            AndroidView(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("mp_floor_3d_gl_surface"),
                                factory = { viewContext ->
                                    Room3dGlSurfaceView(
                                        context = viewContext,
                                        scene = state.scene,
                                        initialCameraSnapshot = cameraSnapshot,
                                        initialShowCeilingRoof = showCeilingRoof,
                                        initialCutawayPreview = cutawayPreview,
                                        onFirstFrameRendered = {
                                            ContextCompat.getMainExecutor(viewContext).execute {
                                                if (!hasFirstFrame) {
                                                    hasFirstFrame = true
                                                    DiagnosticRepository.log(
                                                        severity = LogSeverity.INFO,
                                                        source = "Floor3dViewer",
                                                        description = "Rendered first 3D floor frame (floorId=$floorId, rooms=${state.renderedRooms.size})",
                                                        stage = "FLOOR_3D_FIRST_FRAME"
                                                    )
                                                }
                                            }
                                        },
                                        onRenderError = { error ->
                                            DiagnosticRepository.log(
                                                severity = LogSeverity.ERROR,
                                                source = "Floor3dViewer",
                                                description = "GLES20 floor render error (floorId=$floorId): ${error.message ?: error.javaClass.simpleName}",
                                                stage = "FLOOR_3D_RENDER_ERROR",
                                                throwable = error
                                            )
                                            ContextCompat.getMainExecutor(viewContext).execute {
                                                viewerState = Floor3dViewerState.Error(
                                                    error.message ?: viewContext.getString(R.string.mp_floor_3d_render_error_fallback)
                                                )
                                            }
                                        },
                                        onProjectionUpdated = { _, _, _ -> },
                                        onElementTap = { hit ->
                                            selectedTarget = hit
                                            activeGlView?.setSelectedElement(hit?.elementType, hit?.elementId)
                                        },
                                        onElementLongPress = { hit ->
                                            if (hit != null) {
                                                selectedTarget = hit
                                                activeGlView?.setSelectedElement(hit.elementType, hit.elementId)
                                            } else {
                                                showFloorInfoDialog = true
                                            }
                                        },
                                        onCameraStateChanged = { snap ->
                                            cameraSnapshot = snap
                                            onPersistViewerState(snap, showCeilingRoof, cutawayPreview)
                                        }
                                    ).also { created ->
                                        activeGlView = created
                                    }
                                },
                                onRelease = { view ->
                                    if (activeGlView === view) activeGlView = null
                                    view.beginTeardown()
                                }
                            )
                        }

                        if (!hasFirstFrame) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(SurfaceOffWhite.copy(alpha = 0.92f))
                                    .testTag("mp_floor_3d_first_frame_loading"),
                                contentAlignment = Alignment.Center
                            ) {
                                Floor3dLoadingContent()
                            }
                        } else {
                            if (state.skippedRooms.isNotEmpty()) {
                                val unplacedCount = state.skippedRooms.count { it.reason == Floor3dRoomSkipReason.UNPLACED }
                                val missingBpCount = state.skippedRooms.size - unplacedCount
                                val summaryParts = buildList {
                                    add("${state.renderedRooms.size} of ${state.renderedRooms.size + state.skippedRooms.size} rooms shown")
                                    if (unplacedCount > 0) add("$unplacedCount unplaced")
                                    if (missingBpCount > 0) add("$missingBpCount empty blueprint")
                                }
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.TopCenter)
                                        .padding(top = 10.dp, start = 16.dp, end = 16.dp)
                                        .heightIn(min = 48.dp)
                                        .clickable { showFloorInfoDialog = true }
                                        .testTag("mp_floor_3d_partial_banner"),
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                    tonalElevation = 2.dp,
                                    border = BorderStroke(0.75.dp, SurfaceBorderLight)
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${summaryParts.joinToString(" · ")} · Tap for details",
                                            fontSize = 12.sp,
                                            color = TextDarkSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (activeViewMode == Room3dCamera.CameraViewMode.FIRST_PERSON && selectedTarget == null) {
                                FloorFirstPersonMovePad(
                                    onMove = { fwd, right -> activeGlView?.moveFirstPerson(fwd, right) },
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(start = 12.dp, bottom = 56.dp)
                                )
                            }

                            val sel = selectedTarget
                            if (sel != null) {
                                Floor3dElementReadOnlyCard(
                                    scene = state.scene,
                                    target = sel,
                                    onDismiss = {
                                        selectedTarget = null
                                        activeGlView?.setSelectedElement(null, null)
                                    },
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                            } else {
                                Surface(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                        .widthIn(max = 460.dp)
                                        .testTag("mp_floor_3d_controls_hint"),
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    tonalElevation = 2.dp,
                                    shadowElevation = 2.dp,
                                    border = BorderStroke(0.75.dp, SurfaceBorderLight)
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (activeViewMode == Room3dCamera.CameraViewMode.FIRST_PERSON) {
                                                R.string.mp_floor_3d_fp_controls_hint
                                            } else {
                                                R.string.mp_floor_3d_controls_hint
                                            }
                                        ),
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        fontSize = 12.sp,
                                        color = TextDarkSecondary,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    if (showFloorInfoDialog) {
                        Floor3dSummaryDialog(
                            ready = state,
                            onDismiss = { showFloorInfoDialog = false }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Floor3dElementReadOnlyCard(
    scene: Room3dScene,
    target: Room3dPickTarget,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ownerRoomName = remember(scene, target) {
        when (target.elementType) {
            SpatialElementType.ROOM -> scene.placedRoomRegions.firstOrNull { it.roomId == target.elementId }?.roomName.orEmpty()
            SpatialElementType.WALL -> scene.wallInfoById[target.elementId]?.roomName.orEmpty()
            SpatialElementType.OPENING -> scene.openingInfoById[target.elementId]?.roomName.orEmpty()
            SpatialElementType.FURNITURE -> scene.furnitureInfoById[target.elementId]?.roomName.orEmpty()
        }
    }
    val elementTitle = remember(scene, target, ownerRoomName) {
        if (target.elementType == SpatialElementType.ROOM) {
            ownerRoomName.ifBlank { "Room" }
        } else {
            val base = formatElementTitle(scene, target.elementType, target.elementId)
            if (ownerRoomName.isNotBlank()) "$base · $ownerRoomName" else base
        }
    }
    val detailLines = remember(scene, target) {
        when (target.elementType) {
            SpatialElementType.ROOM -> {
                val region = scene.placedRoomRegions.firstOrNull { it.roomId == target.elementId }
                if (region == null) {
                    listOf("Placed room")
                } else {
                    listOf(
                        "Footprint: ${region.widthFeet.toInt()} × ${region.depthFeet.toInt()} ft",
                        String.format(
                            Locale.US,
                            "Placement: X %.1f ft · Y %.1f ft · Z %.1f ft · %.0f°",
                            region.originXFeet, region.originZFeet, region.originYFeet, region.rotationDegrees
                        )
                    )
                }
            }
            SpatialElementType.WALL -> {
                val info = scene.wallInfoById[target.elementId]
                if (info == null) emptyList() else listOfNotNull(
                    "Length: ${MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(info.lengthFeet * 12.0)} · Thickness: ${MemoryPalaceBlueprintGeometry.formatThicknessInches(info.thicknessFeet * 12.0)}",
                    "Height: ${MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(info.resolvedHeightFeet * 12.0)} (${info.heightSource.displayLabel})",
                    info.material.takeIf { it.isNotBlank() }?.let { "Material: $it" }
                )
            }
            SpatialElementType.OPENING -> {
                val info = scene.openingInfoById[target.elementId]
                if (info == null) emptyList() else listOfNotNull(
                    "Width: ${info.widthInches} in · Sill ${MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(info.resolvedSillFeet * 12.0)} to Head ${MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(info.resolvedHeadFeet * 12.0)}",
                    "Height source: ${info.heightSource.displayLabel}",
                    info.propertiesText.takeIf { it.isNotBlank() }
                )
            }
            SpatialElementType.FURNITURE -> {
                val info = scene.furnitureInfoById[target.elementId]
                if (info == null) emptyList() else listOfNotNull(
                    "Category: ${info.category.displayLabel} · ${info.tileCount} tile(s)",
                    "Height: ${MemoryPalaceBlueprintGeometry.formatHeightInchesReadable(info.resolvedHeightFeet * 12.0)} (${info.heightSource.displayLabel})",
                    info.propertiesText.takeIf { it.isNotBlank() }
                )
            }
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("mp_floor_3d_element_card"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(0.75.dp, SurfaceBorderLight)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = target.elementType.displayLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = elementTitle,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextDarkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("mp_floor_3d_element_close")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = stringResource(id = R.string.mp_3d_close_cd),
                        tint = TextDarkSecondary
                    )
                }
            }
            detailLines.forEach { line ->
                Text(
                    text = line,
                    fontSize = 12.sp,
                    color = TextDarkSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun Floor3dSummaryDialog(
    ready: Floor3dViewerState.Ready,
    onDismiss: () -> Unit
) {
    AlertDialog(
        modifier = Modifier.testTag("mp_floor_3d_info_dialog"),
        onDismissRequest = onDismiss,
        title = { Text(ready.floor.name, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Level ${ready.floor.levelIndex} · ${ready.renderedRooms.size} rendered room(s)" +
                        if (ready.doorConnectionsCount > 0) " · ${ready.doorConnectionsCount} door connection(s)" else "",
                    fontSize = 13.sp,
                    color = TextDarkSecondary
                )
                HorizontalDivider(color = SurfaceBorderLight)
                Text("Placed Rooms", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDarkPrimary)
                ready.renderedRooms.forEach { r ->
                    Text(
                        text = String.format(
                            Locale.US,
                            "• %s (%d×%d ft) at X %.1f ft, Y %.1f ft, Z %.1f ft, %.0f°",
                            r.roomName, r.widthFeet, r.depthFeet, r.originXFeet, r.originZFeet, r.originYFeet, r.rotationDegrees
                        ),
                        fontSize = 12.sp,
                        color = TextDarkSecondary
                    )
                }
                if (ready.skippedRooms.isNotEmpty()) {
                    HorizontalDivider(color = SurfaceBorderLight)
                    Text("Not Shown (${ready.skippedRooms.size})", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDarkPrimary)
                    ready.skippedRooms.forEach { s ->
                        Text(
                            text = "• ${s.roomName}: ${s.detail}",
                            fontSize = 12.sp,
                            color = TextDarkSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(id = R.string.mp_3d_close_cd))
            }
        }
    )
}

@Composable
private fun FloorFirstPersonMovePad(
    onMove: (forwardFeet: Float, rightFeet: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val stepFeet = 1.0f
    Surface(
        modifier = modifier.testTag("mp_floor_3d_fp_move_pad"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        tonalElevation = 2.dp,
        shadowElevation = 3.dp,
        border = BorderStroke(0.75.dp, SurfaceBorderLight)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(2.dp)) {
            IconButton(
                onClick = { onMove(stepFeet, 0f) },
                modifier = Modifier.size(48.dp).testTag("mp_floor_3d_fp_forward")
            ) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.mp_3d_move_forward_cd))
            }
            Row {
                IconButton(
                    onClick = { onMove(0f, -stepFeet) },
                    modifier = Modifier.size(48.dp).testTag("mp_floor_3d_fp_left")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.mp_3d_move_left_cd))
                }
                IconButton(
                    onClick = { onMove(-stepFeet, 0f) },
                    modifier = Modifier.size(48.dp).testTag("mp_floor_3d_fp_back")
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.mp_3d_move_back_cd))
                }
                IconButton(
                    onClick = { onMove(0f, stepFeet) },
                    modifier = Modifier.size(48.dp).testTag("mp_floor_3d_fp_right")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.mp_3d_move_right_cd))
                }
            }
        }
    }
}

@Composable
private fun Floor3dEmptyStateContent(
    reason: String,
    skippedRooms: List<Floor3dSkippedRoom>,
    onBack: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 32.dp, vertical = 24.dp)
            .testTag("mp_floor_3d_empty_state"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Filled.ViewInAr,
            contentDescription = null,
            modifier = Modifier.size(44.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = stringResource(id = R.string.mp_floor_3d_empty_title),
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextDarkPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = reason,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = TextDarkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )
        if (skippedRooms.isNotEmpty()) {
            Spacer(modifier = Modifier.height(12.dp))
            skippedRooms.take(6).forEach { skipped ->
                Text(
                    text = "• ${skipped.roomName}: ${skipped.detail}",
                    fontSize = 12.sp,
                    color = TextDarkSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 340.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onBack,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .widthIn(min = 140.dp, max = 260.dp)
                .height(48.dp)
                .testTag("mp_floor_3d_empty_back_button")
        ) {
            Text(text = stringResource(id = R.string.mp_3d_back_action))
        }
    }
}

@Composable
private fun Floor3dLoadingContent() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .testTag("mp_floor_3d_loading"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(id = R.string.mp_floor_3d_loading_label),
            fontSize = 14.sp,
            color = TextDarkSecondary
        )
    }
}

@Composable
private fun Floor3dStatusContent(
    tag: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
    primaryActionLabel: String,
    onPrimaryAction: () -> Unit,
    secondaryActionLabel: String? = null,
    onSecondaryAction: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(44.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextDarkPrimary,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = body,
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = TextDarkSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 360.dp)
        )
        Spacer(modifier = Modifier.height(20.dp))
        Button(
            onClick = onPrimaryAction,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .fillMaxWidth(0.6f)
                .widthIn(min = 140.dp, max = 260.dp)
                .height(48.dp)
        ) {
            Text(text = primaryActionLabel)
        }
        if (secondaryActionLabel != null && onSecondaryAction != null) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onSecondaryAction,
                modifier = Modifier
                    .fillMaxWidth(0.6f)
                    .widthIn(min = 140.dp, max = 260.dp)
                    .height(48.dp)
            ) {
                Text(text = secondaryActionLabel)
            }
        }
    }
}
