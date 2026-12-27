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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.ViewInAr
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
import com.example.data.habits.HabitItemModel
import com.example.data.habits.HabitMode
import com.example.data.habits.HabitStatus
import com.example.data.habits.HabitsRepository
import com.example.data.habits.TaskDraft
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationException
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.Room3dPickTarget
import com.example.data.memorypalace.Room3dScene
import com.example.data.memorypalace.Room3dSceneBuilder
import com.example.data.memorypalace.Room3dSceneResult
import com.example.data.memorypalace.RoomVerticalConfig
import com.example.data.memorypalace.SpatialElementLink
import com.example.data.memorypalace.SpatialElementType
import com.example.data.memorypalace.SpatialLinkType
import com.example.data.notes.NoteRecord
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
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

private sealed interface Room3dViewerState {
    data object Loading : Room3dViewerState
    data object GlesUnavailable : Room3dViewerState
    data class EmptyOrInvalid(val reason: String) : Room3dViewerState
    data class Error(val message: String) : Room3dViewerState
    data class Ready(val scene: Room3dScene) : Room3dViewerState
}

private data class ProjectionSnapshot(
    val vpMatrix: FloatArray,
    val widthPx: Int,
    val heightPx: Int
)

/**
 * Single-Room OpenGL ES 2.0 3D Viewer for Memory Palace.
 *
 * Features:
 * - Default full-height walls derived from persisted vertical properties (+ optional temporary
 *   50% cutaway preview & ceiling/roof visibility toggle that never mutate DB values).
 * - Dual cameras: approved `Option 3` Overview + human-height First-Person mode with doorway
 *   passage and solid wall/window/furniture collision.
 * - Tap element -> read-only info card with intentional Edit action.
 * - Long-press element -> exact 3-action menu (Information, Note, Task).
 * - Lightweight 2D Note placards projected on camera/viewport change only (zero polling).
 * - Clean GL teardown on exit or before opening a Note full-screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Room3dViewerScreen(
    roomId: String,
    initialRoomName: String,
    blueprintRepository: MemoryPalaceBlueprintRepository,
    notesRepository: NotesRepository,
    habitsRepository: HabitsRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialCameraSnapshot: Room3dCameraSnapshot? = null,
    initialShowCeilingRoof: Boolean = true,
    initialCutawayPreview: Boolean = false,
    initialSelectedElement: Pair<SpatialElementType, String>? = null,
    onPersistViewerState: (
        camera: Room3dCameraSnapshot?,
        showCeiling: Boolean,
        cutawayPreview: Boolean,
        selected: Pair<SpatialElementType, String>?
    ) -> Unit = { _, _, _, _ -> },
    onOpenExistingNote: (noteId: String) -> Unit = {},
    onCreateLinkedNote: (elementType: SpatialElementType, elementId: String, noteType: NoteType) -> Unit = { _, _, _ -> },
    onOpenInformation: (ownerType: SpatialElementType, elementId: String?, elementTitle: String) -> Unit = { _, _, _ -> },
    onOpenBlueprint: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var retryNonce by remember { mutableIntStateOf(0) }
    var sceneRevision by remember(roomId) { mutableIntStateOf(0) }
    var linksRefreshNonce by remember(roomId) { mutableIntStateOf(0) }

    var viewerState by remember(roomId) { mutableStateOf<Room3dViewerState>(Room3dViewerState.Loading) }
    var hasFirstFrame by remember(roomId, retryNonce, sceneRevision) { mutableStateOf(false) }
    var activeGlView by remember { mutableStateOf<Room3dGlSurfaceView?>(null) }

    var cameraSnapshot by remember(roomId) { mutableStateOf(initialCameraSnapshot) }
    var showCeilingRoof by remember(roomId) { mutableStateOf(initialShowCeilingRoof) }
    var cutawayPreview by remember(roomId) { mutableStateOf(initialCutawayPreview) }
    var showVisibilityMenu by remember { mutableStateOf(false) }
    var showHelpDialog by remember { mutableStateOf(false) }

    var selectedTarget by remember(roomId) { mutableStateOf<Room3dPickTarget?>(null) }
    var longPressTarget by remember { mutableStateOf<Room3dPickTarget?>(null) }
    var editingTarget by remember { mutableStateOf<Room3dPickTarget?>(null) }
    var noteLinkTarget by remember { mutableStateOf<Room3dPickTarget?>(null) }
    var taskLinkTarget by remember { mutableStateOf<Room3dPickTarget?>(null) }

    var resolvedLinks by remember(roomId) { mutableStateOf<List<ResolvedSpatialLink>>(emptyList()) }
    var activeNotesForPicker by remember { mutableStateOf<List<NoteRecord>>(emptyList()) }
    var activeTasksForPicker by remember { mutableStateOf<List<HabitItemModel>>(emptyList()) }
    var projectionSnapshot by remember { mutableStateOf<ProjectionSnapshot?>(null) }

    val glesSupported = remember(context) { Room3dGlSupport.isGles20Supported(context) }

    val activeViewMode = cameraSnapshot?.viewMode ?: Room3dCamera.CameraViewMode.OVERVIEW

    fun publishStateNow() {
        val snap = activeGlView?.getCameraSnapshot() ?: cameraSnapshot
        cameraSnapshot = snap
        val selPair = selectedTarget?.let { it.elementType to it.elementId }
        onPersistViewerState(snap, showCeilingRoof, cutawayPreview, selPair)
    }

    BackHandler {
        when {
            showHelpDialog -> showHelpDialog = false
            taskLinkTarget != null -> taskLinkTarget = null
            noteLinkTarget != null -> noteLinkTarget = null
            editingTarget != null -> editingTarget = null
            longPressTarget != null -> longPressTarget = null
            selectedTarget != null -> {
                selectedTarget = null
                activeGlView?.setSelectedElement(null, null)
                publishStateNow()
            }
            else -> onNavigateBack()
        }
    }

    DisposableEffect(roomId) {
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "Room3dViewer",
            description = "Entered 3D Room Viewer (roomId=$roomId, gles20Supported=$glesSupported)",
            stage = "ROOM_3D_OPENED"
        )
        onDispose {
            publishStateNow()
            activeGlView?.beginTeardown()
            activeGlView = null
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "Room3dViewer",
                description = "Exited 3D Room Viewer (roomId=$roomId)",
                stage = "ROOM_3D_CLOSED"
            )
        }
    }

    // Load blueprint + rebuild scene (never mutates DB).
    LaunchedEffect(roomId, glesSupported, retryNonce, sceneRevision) {
        hasFirstFrame = false
        if (!glesSupported) {
            viewerState = Room3dViewerState.GlesUnavailable
            return@LaunchedEffect
        }
        if (viewerState !is Room3dViewerState.Ready) {
            viewerState = Room3dViewerState.Loading
        }
        val nextState = try {
            val blueprintResult = withContext(Dispatchers.IO) {
                blueprintRepository.loadBlueprint(roomId)
            }
            val blueprint = blueprintResult.getOrNull()
            if (blueprint == null) {
                val failure = blueprintResult.exceptionOrNull()
                if (failure is BlueprintValidationException &&
                    failure.code == BlueprintValidationErrorCode.ROOM_NOT_FOUND
                ) {
                    Room3dViewerState.EmptyOrInvalid(context.getString(R.string.mp_3d_missing_blueprint))
                } else {
                    Room3dViewerState.Error(failure?.message ?: context.getString(R.string.mp_3d_load_error_fallback))
                }
            } else {
                when (val result = withContext(Dispatchers.Default) { Room3dSceneBuilder.buildScene(blueprint) }) {
                    is Room3dSceneResult.Ready -> Room3dViewerState.Ready(result.scene)
                    is Room3dSceneResult.EmptyOrInvalid -> Room3dViewerState.EmptyOrInvalid(result.reason)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            DiagnosticRepository.log(
                severity = LogSeverity.ERROR,
                source = "Room3dViewer",
                description = "Failed loading 3D room scene (roomId=$roomId): ${t.message ?: t.javaClass.simpleName}",
                stage = "ROOM_3D_LOAD_FAILED",
                throwable = t
            )
            Room3dViewerState.Error(t.message ?: context.getString(R.string.mp_3d_load_error_fallback))
        }
        viewerState = nextState
        // Restore previously selected element if returning from Note or scene reload.
        if (nextState is Room3dViewerState.Ready && selectedTarget == null && initialSelectedElement != null) {
            val (t, id) = initialSelectedElement
            val anchor = com.example.data.memorypalace.Room3dSpatialMath.computeElementAnchor(
                nextState.scene, t, id, cutawayPreview
            )
            if (anchor != null) {
                selectedTarget = Room3dPickTarget(t, id, anchor.x, anchor.y, anchor.z)
            }
        }
    }

    // Resolve spatial links against authoritative Notes and Tasks tables (no duplicate storage).
    LaunchedEffect(roomId, linksRefreshNonce) {
        val loaded = withContext(Dispatchers.IO) {
            val links = blueprintRepository.getSpatialLinksForRoomOnce(roomId)
            resolveSpatialLinks(links, notesRepository, habitsRepository)
        }
        resolvedLinks = loaded
    }

    LaunchedEffect(noteLinkTarget != null) {
        if (noteLinkTarget != null) {
            activeNotesForPicker = withContext(Dispatchers.IO) { notesRepository.getActiveNotesOnce() }
        }
    }

    LaunchedEffect(taskLinkTarget != null) {
        if (taskLinkTarget != null) {
            val items = withContext(Dispatchers.IO) {
                habitsRepository.observeActiveItems().first()
            }
            activeTasksForPicker = items.filter { it.mode == HabitMode.TASK && !it.isDeleted && it.status == HabitStatus.ACTIVE }
        }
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

    val readyScene = (viewerState as? Room3dViewerState.Ready)?.scene
    val titleText = readyScene?.roomName?.ifBlank { initialRoomName } ?: initialRoomName
    val subtitleText = readyScene?.let { scene ->
        val wallCount = scene.wallInfoById.size
        val openingCount = scene.openingInfoById.size
        val furnitureCount = scene.furnitureInfoById.size
        val modeTag = if (activeViewMode == Room3dCamera.CameraViewMode.FIRST_PERSON) "1st-Person" else "Overview"
        "$modeTag · ${scene.dimensions.widthGridUnits}×${scene.dimensions.heightGridUnits} ft · $wallCount w · $openingCount o · $furnitureCount f"
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("mp_3d_viewer_root"),
        containerColor = SurfaceOffWhite,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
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
                            .testTag("mp_3d_back_button")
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
                    if (readyScene != null) {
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
                                .testTag("mp_3d_camera_mode_button")
                        ) {
                            Icon(
                                imageVector = if (activeViewMode == Room3dCamera.CameraViewMode.FIRST_PERSON) {
                                    Icons.Filled.Public
                                } else {
                                    Icons.Filled.DirectionsWalk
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
                                    .testTag("mp_3d_visibility_button")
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
                                    onClick = {
                                        cutawayPreview = !cutawayPreview
                                        activeGlView?.setCutawayPreview(cutawayPreview)
                                        publishStateNow()
                                    }
                                )
                            }
                        }

                        IconButton(
                            onClick = {
                                val anchor = readyScene.elementAnchors[
                                    com.example.data.memorypalace.Room3dSpatialMath.elementAnchorKey(
                                        SpatialElementType.ROOM, readyScene.roomId
                                    )
                                ]
                                selectedTarget = Room3dPickTarget(
                                    elementType = SpatialElementType.ROOM,
                                    elementId = readyScene.roomId,
                                    anchorX = anchor?.x ?: readyScene.bounds.centerX,
                                    anchorY = anchor?.y ?: 0.55f,
                                    anchorZ = anchor?.z ?: readyScene.bounds.centerZ
                                )
                                activeGlView?.setSelectedElement(SpatialElementType.ROOM, readyScene.roomId)
                                publishStateNow()
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("mp_3d_room_info_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = stringResource(id = R.string.mp_3d_room_info_cd),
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
                                .testTag("mp_3d_reset_camera_button")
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            if (readyScene != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            if (onOpenBlueprint != null) {
                                OutlinedButton(
                                    onClick = {
                                        publishStateNow()
                                        onOpenBlueprint()
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier
                                        .testTag("mp_3d_open_blueprint_button")
                                        .widthIn(min = 48.dp)
                                        .heightIn(min = 48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AspectRatio,
                                        contentDescription = stringResource(id = R.string.mp_3d_open_blueprint_cd),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(id = R.string.mp_3d_open_blueprint),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            } else {
                                Spacer(modifier = Modifier.width(1.dp))
                            }
                            IconButton(
                                onClick = { showHelpDialog = true },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("mp_3d_help_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                                    contentDescription = stringResource(id = R.string.mp_3d_help_cd),
                                    tint = TextDarkSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        HorizontalDivider(color = SurfaceBorderLight)
                    }
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when (val state = viewerState) {
                    is Room3dViewerState.Loading -> Room3dLoadingContent()
                    is Room3dViewerState.GlesUnavailable -> {
                        Room3dStatusContent(
                            tag = "mp_3d_gles_unavailable",
                            icon = Icons.Filled.ErrorOutline,
                            title = stringResource(id = R.string.mp_3d_unavailable_title),
                            body = stringResource(id = R.string.mp_3d_unavailable_body),
                            primaryActionLabel = stringResource(id = R.string.mp_3d_back_action),
                            onPrimaryAction = onNavigateBack
                        )
                    }
                    is Room3dViewerState.EmptyOrInvalid -> {
                        Room3dStatusContent(
                            tag = "mp_3d_empty_state",
                            icon = Icons.Filled.ViewInAr,
                            title = stringResource(id = R.string.mp_3d_empty_title),
                            body = state.reason,
                            primaryActionLabel = stringResource(id = R.string.mp_3d_back_action),
                            onPrimaryAction = onNavigateBack,
                            secondaryActionLabel = if (onOpenBlueprint != null) {
                                stringResource(id = R.string.mp_3d_open_blueprint)
                            } else {
                                null
                            },
                            onSecondaryAction = onOpenBlueprint?.let { cb ->
                                {
                                    publishStateNow()
                                    cb()
                                }
                            }
                        )
                    }
                    is Room3dViewerState.Error -> {
                        Room3dStatusContent(
                            tag = "mp_3d_error_state",
                            icon = Icons.Filled.ErrorOutline,
                            title = stringResource(id = R.string.mp_3d_error_title),
                            body = state.message,
                            primaryActionLabel = stringResource(id = R.string.blueprint_action_retry),
                            onPrimaryAction = { retryNonce++ },
                            secondaryActionLabel = stringResource(id = R.string.mp_3d_back_action),
                            onSecondaryAction = onNavigateBack
                        )
                    }
                is Room3dViewerState.Ready -> {
                    Box(modifier = Modifier.fillMaxSize()) {
                        key(roomId, sceneRevision) {
                            AndroidView(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("mp_3d_gl_surface"),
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
                                                        source = "Room3dViewer",
                                                        description = "Rendered first 3D frame (roomId=$roomId)",
                                                        stage = "ROOM_3D_FIRST_FRAME"
                                                    )
                                                }
                                            }
                                        },
                                        onRenderError = { error ->
                                            DiagnosticRepository.log(
                                                severity = LogSeverity.ERROR,
                                                source = "Room3dViewer",
                                                description = "GLES20 render error (roomId=$roomId): ${error.message ?: error.javaClass.simpleName}",
                                                stage = "ROOM_3D_RENDER_ERROR",
                                                throwable = error
                                            )
                                            ContextCompat.getMainExecutor(viewContext).execute {
                                                viewerState = Room3dViewerState.Error(
                                                    error.message ?: viewContext.getString(R.string.mp_3d_render_error_fallback)
                                                )
                                            }
                                        },
                                        onProjectionUpdated = { vp, w, h ->
                                            projectionSnapshot = ProjectionSnapshot(vp, w, h)
                                        },
                                        onElementTap = { hit ->
                                            selectedTarget = hit
                                            activeGlView?.setSelectedElement(hit?.elementType, hit?.elementId)
                                            publishStateNow()
                                        },
                                        onElementLongPress = { hit ->
                                            val fallback = hit ?: Room3dPickTarget(
                                                SpatialElementType.ROOM, state.scene.roomId,
                                                state.scene.bounds.centerX, 0.55f, state.scene.bounds.centerZ
                                            )
                                            longPressTarget = fallback
                                            selectedTarget = fallback
                                            activeGlView?.setSelectedElement(fallback.elementType, fallback.elementId)
                                            publishStateNow()
                                        },
                                        onCameraStateChanged = { snap ->
                                            cameraSnapshot = snap
                                            onPersistViewerState(
                                                snap,
                                                showCeilingRoof,
                                                cutawayPreview,
                                                selectedTarget?.let { it.elementType to it.elementId }
                                            )
                                        }
                                    ).also { created ->
                                        activeGlView = created
                                        selectedTarget?.let { created.setSelectedElement(it.elementType, it.elementId) }
                                    }
                                },
                                onRelease = { view ->
                                    if (activeGlView === view) activeGlView = null
                                    view.beginTeardown()
                                }
                            )
                        }

                        // Lightweight 2D Note placards anchored to 3D elements.
                        val proj = projectionSnapshot
                        if (hasFirstFrame && proj != null) {
                            Room3dPlacardOverlay(
                                scene = state.scene,
                                noteLinks = resolvedLinks,
                                vpMatrix = proj.vpMatrix,
                                viewportWidthPx = proj.widthPx,
                                viewportHeightPx = proj.heightPx,
                                cutawayPreview = cutawayPreview,
                                onOpenNote = { item ->
                                    if (item.status == LinkedTargetStatus.DELETED || item.status == LinkedTargetStatus.MISSING) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar("This linked Note is ${item.status.label.lowercase()}.")
                                        }
                                    } else {
                                        publishStateNow()
                                        onOpenExistingNote(item.link.targetId)
                                    }
                                }
                            )
                        }

                        if (!hasFirstFrame) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(SurfaceOffWhite.copy(alpha = 0.92f))
                                    .testTag("mp_3d_first_frame_loading"),
                                contentAlignment = Alignment.Center
                            ) {
                                Room3dLoadingContent()
                            }
                        } else {
                            // First-person compact touch movement pad (only visible in FIRST_PERSON mode).
                            if (activeViewMode == Room3dCamera.CameraViewMode.FIRST_PERSON && selectedTarget == null) {
                                FirstPersonMovePad(
                                    onMove = { fwd, right -> activeGlView?.moveFirstPerson(fwd, right) },
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(start = 12.dp, bottom = 56.dp)
                                )
                            }

                            val sel = selectedTarget
                            if (sel != null) {
                                val elementLinks = remember(resolvedLinks, sel) {
                                    resolvedLinks.filter {
                                        it.link.elementType == sel.elementType && it.link.elementId == sel.elementId
                                    }
                                }
                                Room3dElementInfoCard(
                                    scene = state.scene,
                                    target = sel,
                                    links = elementLinks,
                                    onEdit = { editingTarget = sel },
                                    onAddNote = { noteLinkTarget = sel },
                                    onAddTask = { taskLinkTarget = sel },
                                    onOpenNote = { noteId ->
                                        publishStateNow()
                                        onOpenExistingNote(noteId)
                                    },
                                    onUnlink = { linkId ->
                                        scope.launch {
                                            withContext(Dispatchers.IO) { blueprintRepository.unlinkSpatialLink(linkId) }
                                            linksRefreshNonce++
                                        }
                                    },
                                    onDismiss = {
                                        selectedTarget = null
                                        activeGlView?.setSelectedElement(null, null)
                                        publishStateNow()
                                    },
                                    modifier = Modifier.align(Alignment.BottomCenter)
                                )
                            }
                        }
                    }

                    // Exact 3-action Long-Press Menu: Information, Note, Task.
                    val lp = longPressTarget
                    if (lp != null) {
                        Room3dLongPressMenuDialog(
                            title = formatElementTitle(state.scene, lp.elementType, lp.elementId),
                            subtitle = lp.elementType.displayLabel,
                            onInformation = {
                                longPressTarget = null
                                selectedTarget = lp
                                publishStateNow()
                                val infoElementId = if (lp.elementType == SpatialElementType.ROOM) null else lp.elementId
                                val infoElementTitle = formatElementTitle(state.scene, lp.elementType, lp.elementId)
                                onOpenInformation(lp.elementType, infoElementId, infoElementTitle)
                            },
                            onNote = {
                                longPressTarget = null
                                noteLinkTarget = lp
                            },
                            onTask = {
                                longPressTarget = null
                                taskLinkTarget = lp
                            },
                            onDismiss = { longPressTarget = null }
                        )
                    }

                    // Element & Room edit dialogs (only opened via explicit Edit button).
                    val ed = editingTarget
                    if (ed != null) {
                        when (ed.elementType) {
                            SpatialElementType.ROOM -> Room3dRoomEditDialog(
                                scene = state.scene,
                                onSave = { wH, wE, rT, cH, cE, pH, pE, desc ->
                                    editingTarget = null
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            blueprintRepository.updateRoomVerticalAndInfo(
                                                roomId,
                                                RoomVerticalConfig(
                                                    wallHeightInches = wH,
                                                    wallHeightIsEstimated = wE,
                                                    ceilingRoofType = rT,
                                                    ceilingHeightInches = cH,
                                                    ceilingHeightIsEstimated = cE,
                                                    roofPeakHeightInches = pH,
                                                    roofPeakHeightIsEstimated = pE,
                                                    description = desc
                                                )
                                            )
                                        }
                                        if (res.isSuccess) {
                                            publishStateNow()
                                            sceneRevision++
                                        } else {
                                            snackbarHostState.showSnackbar(res.exceptionOrNull()?.message ?: "Save failed.")
                                        }
                                    }
                                },
                                onDismiss = { editingTarget = null }
                            )
                            SpatialElementType.WALL -> Room3dWallEditDialog(
                                scene = state.scene,
                                wallId = ed.elementId,
                                onSave = { h, est, mat, desc ->
                                    editingTarget = null
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            blueprintRepository.updateWallInfo(ed.elementId, h, est, mat, desc)
                                        }
                                        if (res.isSuccess) {
                                            publishStateNow()
                                            sceneRevision++
                                        } else {
                                            snackbarHostState.showSnackbar(res.exceptionOrNull()?.message ?: "Save failed.")
                                        }
                                    }
                                },
                                onDismiss = { editingTarget = null }
                            )
                            SpatialElementType.OPENING -> Room3dOpeningEditDialog(
                                scene = state.scene,
                                openingId = ed.elementId,
                                onSave = { h, s, hd, est, props ->
                                    editingTarget = null
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            blueprintRepository.updateOpeningInfo(ed.elementId, h, s, hd, est, props)
                                        }
                                        if (res.isSuccess) {
                                            publishStateNow()
                                            sceneRevision++
                                        } else {
                                            snackbarHostState.showSnackbar(res.exceptionOrNull()?.message ?: "Save failed.")
                                        }
                                    }
                                },
                                onDismiss = { editingTarget = null }
                            )
                            SpatialElementType.FURNITURE -> Room3dFurnitureEditDialog(
                                scene = state.scene,
                                furnitureId = ed.elementId,
                                onSave = { h, est, lbl, props ->
                                    editingTarget = null
                                    scope.launch {
                                        val res = withContext(Dispatchers.IO) {
                                            blueprintRepository.updateFurnitureInfo(ed.elementId, h, est, lbl, props)
                                        }
                                        if (res.isSuccess) {
                                            publishStateNow()
                                            sceneRevision++
                                        } else {
                                            snackbarHostState.showSnackbar(res.exceptionOrNull()?.message ?: "Save failed.")
                                        }
                                    }
                                },
                                onDismiss = { editingTarget = null }
                            )
                        }
                    }

                    // Link / Create Note dialog.
                    val nTarget = noteLinkTarget
                    if (nTarget != null) {
                        Room3dNoteLinkDialog(
                            elementTitle = formatElementTitle(state.scene, nTarget.elementType, nTarget.elementId),
                            activeNotes = activeNotesForPicker,
                            onCreateNote = { noteType ->
                                noteLinkTarget = null
                                publishStateNow()
                                onCreateLinkedNote(nTarget.elementType, nTarget.elementId, noteType)
                            },
                            onLinkExistingNote = { noteId ->
                                noteLinkTarget = null
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        blueprintRepository.linkElementToTarget(
                                            roomId = roomId,
                                            elementType = nTarget.elementType,
                                            elementId = nTarget.elementId,
                                            linkType = SpatialLinkType.NOTE,
                                            targetId = noteId
                                        )
                                    }
                                    linksRefreshNonce++
                                }
                            },
                            onDismiss = { noteLinkTarget = null }
                        )
                    }

                    // Link / Create Task dialog (stored in habits table with mode = TASK).
                    val tTarget = taskLinkTarget
                    if (tTarget != null) {
                        Room3dTaskLinkDialog(
                            elementTitle = formatElementTitle(state.scene, tTarget.elementType, tTarget.elementId),
                            activeTasks = activeTasksForPicker,
                            onCreateTask = { name, quota, unit ->
                                taskLinkTarget = null
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        habitsRepository.createTask(TaskDraft(name = name, totalQuota = quota, unit = unit))
                                    }
                                    val created = res.getOrNull()
                                    if (created != null) {
                                        withContext(Dispatchers.IO) {
                                            blueprintRepository.linkElementToTarget(
                                                roomId = roomId,
                                                elementType = tTarget.elementType,
                                                elementId = tTarget.elementId,
                                                linkType = SpatialLinkType.TASK,
                                                targetId = created.id
                                            )
                                        }
                                        linksRefreshNonce++
                                    } else {
                                        snackbarHostState.showSnackbar(res.exceptionOrNull()?.message ?: "Task failed.")
                                    }
                                }
                            },
                            onLinkExistingTask = { taskId ->
                                taskLinkTarget = null
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        blueprintRepository.linkElementToTarget(
                                            roomId = roomId,
                                            elementType = tTarget.elementType,
                                            elementId = tTarget.elementId,
                                            linkType = SpatialLinkType.TASK,
                                            targetId = taskId
                                        )
                                    }
                                    linksRefreshNonce++
                                }
                            },
                            onDismiss = { taskLinkTarget = null }
                        )
                    }
                }
            }
            }
        }
    }

    if (showHelpDialog) {
        Room3dHelpDialog(
            viewMode = activeViewMode,
            onDismiss = { showHelpDialog = false }
        )
    }
}

@Composable
private fun Room3dHelpDialog(
    viewMode: Room3dCamera.CameraViewMode,
    onDismiss: () -> Unit
) {
    val isFirstPerson = viewMode == Room3dCamera.CameraViewMode.FIRST_PERSON
    AlertDialog(
        modifier = Modifier.testTag("mp_3d_help_dialog"),
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    if (isFirstPerson) R.string.mp_3d_help_title_fp else R.string.mp_3d_help_title_overview
                ),
                fontWeight = FontWeight.Bold,
                color = TextDarkPrimary
            )
        },
        text = {
            Text(
                text = stringResource(
                    if (isFirstPerson) R.string.mp_3d_help_fp_body else R.string.mp_3d_help_overview_body
                ),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                color = TextDarkSecondary,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("mp_3d_help_dismiss")
            ) {
                Text(stringResource(R.string.blueprint_help_close))
            }
        }
    )
}

private suspend fun resolveSpatialLinks(
    links: List<SpatialElementLink>,
    notesRepository: NotesRepository,
    habitsRepository: HabitsRepository
): List<ResolvedSpatialLink> = links.map { link ->
    when (link.linkType) {
        SpatialLinkType.NOTE -> {
            val note = notesRepository.getNoteById(link.targetId)
            when {
                note == null -> ResolvedSpatialLink(link, "Missing Note", "Removed from Notes", LinkedTargetStatus.MISSING)
                note.isDeleted -> ResolvedSpatialLink(
                    link,
                    note.title.ifBlank { "Deleted Note" },
                    "In Trash",
                    LinkedTargetStatus.DELETED
                )
                note.isArchived -> ResolvedSpatialLink(
                    link,
                    note.title.ifBlank { "Untitled Note" },
                    "Archived Note",
                    LinkedTargetStatus.ARCHIVED
                )
                else -> ResolvedSpatialLink(
                    link,
                    note.title.ifBlank { note.body.lineSequence().firstOrNull().orEmpty().ifBlank { "Untitled Note" } },
                    if (note.noteType == NoteType.CHECKLIST) "Checklist" else "Note",
                    LinkedTargetStatus.ACTIVE
                )
            }
        }
        SpatialLinkType.TASK -> {
            val task = habitsRepository.getItemById(link.targetId)
            when {
                task == null -> ResolvedSpatialLink(link, "Missing Task", "Removed from Tasks", LinkedTargetStatus.MISSING)
                task.isDeleted -> ResolvedSpatialLink(link, task.name.ifBlank { "Deleted Task" }, "Deleted", LinkedTargetStatus.DELETED)
                task.status == HabitStatus.ARCHIVED -> ResolvedSpatialLink(link, task.name, "Archived", LinkedTargetStatus.ARCHIVED)
                else -> ResolvedSpatialLink(
                    link,
                    task.name,
                    "${task.currentTaskCompletedUnits}/${task.taskTotalQuota ?: 1} ${task.taskUnit}".trim(),
                    LinkedTargetStatus.ACTIVE
                )
            }
        }
    }
}

@Composable
private fun FirstPersonMovePad(
    onMove: (forwardFeet: Float, rightFeet: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val stepFeet = 1.0f
    Surface(
        modifier = modifier.testTag("mp_3d_fp_move_pad"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        tonalElevation = 2.dp,
        shadowElevation = 3.dp,
        border = BorderStroke(0.75.dp, SurfaceBorderLight)
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(2.dp)) {
            IconButton(
                onClick = { onMove(stepFeet, 0f) },
                modifier = Modifier.size(48.dp).testTag("mp_3d_fp_forward")
            ) {
                Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.mp_3d_move_forward_cd))
            }
            Row {
                IconButton(
                    onClick = { onMove(0f, -stepFeet) },
                    modifier = Modifier.size(48.dp).testTag("mp_3d_fp_left")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = stringResource(R.string.mp_3d_move_left_cd))
                }
                IconButton(
                    onClick = { onMove(-stepFeet, 0f) },
                    modifier = Modifier.size(48.dp).testTag("mp_3d_fp_back")
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.mp_3d_move_back_cd))
                }
                IconButton(
                    onClick = { onMove(0f, stepFeet) },
                    modifier = Modifier.size(48.dp).testTag("mp_3d_fp_right")
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.mp_3d_move_right_cd))
                }
            }
        }
    }
}

@Composable
private fun Room3dLoadingContent() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp)
            .testTag("mp_3d_loading"),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(id = R.string.mp_3d_loading_label),
            fontSize = 14.sp,
            color = TextDarkSecondary
        )
    }
}

@Composable
private fun Room3dStatusContent(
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
