package com.example.ui.memorypalace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.Room3dScene
import com.example.data.memorypalace.Room3dSceneBuilder
import com.example.data.memorypalace.Room3dSceneResult
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.data.memorypalace.BlueprintValidationErrorCode
import com.example.data.memorypalace.BlueprintValidationException
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.SurfaceOffWhite
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface Room3dViewerState {
    data object Loading : Room3dViewerState
    data object GlesUnavailable : Room3dViewerState
    data class EmptyOrInvalid(val reason: String) : Room3dViewerState
    data class Error(val message: String) : Room3dViewerState
    data class Ready(val scene: Room3dScene) : Room3dViewerState
}

/**
 * Isolated, read-only OpenGL ES 2.0 3D Room Viewer for a single Memory Palace room.
 *
 * Lifecycle guarantees:
 * - Checks OpenGL ES 2.0 support before creating any [Room3dGlSurfaceView].
 * - Loads only the selected [roomId] from [MemoryPalaceBlueprintRepository] off the UI thread.
 * - Converts the blueprint snapshot into an immutable [Room3dScene] on [Dispatchers.Default].
 * - Mounts the [Room3dGlSurfaceView] strictly while active and tears it down asynchronously
 *   on exit/dispose without keeping a warm cache or continuing rendering.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Room3dViewerScreen(
    roomId: String,
    initialRoomName: String,
    blueprintRepository: MemoryPalaceBlueprintRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var retryNonce by remember { mutableIntStateOf(0) }
    var viewerState by remember(roomId) { mutableStateOf<Room3dViewerState>(Room3dViewerState.Loading) }
    var hasFirstFrame by remember(roomId, retryNonce) { mutableStateOf(false) }
    var activeGlView by remember { mutableStateOf<Room3dGlSurfaceView?>(null) }

    val glesSupported = remember(context) { Room3dGlSupport.isGles20Supported(context) }

    BackHandler {
        onNavigateBack()
    }

    DisposableEffect(roomId) {
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "Room3dViewer",
            description = "Entered 3D Room Viewer (roomId=$roomId, gles20Supported=$glesSupported)",
            stage = "ROOM_3D_OPENED"
        )
        onDispose {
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

    LaunchedEffect(roomId, glesSupported, retryNonce) {
        hasFirstFrame = false
        if (!glesSupported) {
            DiagnosticRepository.log(
                severity = LogSeverity.WARNING,
                source = "Room3dViewer",
                description = "OpenGL ES 2.0 unavailable on device (roomId=$roomId)",
                stage = "ROOM_3D_GLES_UNAVAILABLE"
            )
            viewerState = Room3dViewerState.GlesUnavailable
            return@LaunchedEffect
        }

        viewerState = Room3dViewerState.Loading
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
                    Room3dViewerState.EmptyOrInvalid(
                        context.getString(R.string.mp_3d_missing_blueprint)
                    )
                } else {
                    if (failure != null) {
                        DiagnosticRepository.log(
                            severity = LogSeverity.ERROR,
                            source = "Room3dViewer",
                            description = "Failed loading 3D room blueprint (roomId=$roomId): ${failure.message ?: failure.javaClass.simpleName}",
                            stage = "ROOM_3D_LOAD_FAILED",
                            throwable = failure
                        )
                    }
                    Room3dViewerState.Error(
                        failure?.message ?: context.getString(R.string.mp_3d_load_error_fallback)
                    )
                }
            } else {
                when (val result = withContext(Dispatchers.Default) {
                    Room3dSceneBuilder.buildScene(blueprint)
                }) {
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
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val readyScene = (viewerState as? Room3dViewerState.Ready)?.scene
    val titleText = readyScene?.roomName?.ifBlank { initialRoomName } ?: initialRoomName
    val subtitleText = readyScene?.let { scene ->
        val furnitureCount = scene.furnitureGroups.size
        val openingCount = scene.openingGaps.size
        val wallCount = scene.wallPieces.map { it.wallId }.distinct().size
        "${scene.dimensions.widthGridUnits} × ${scene.dimensions.heightGridUnits} ft · " +
            "$wallCount walls · $openingCount openings · $furnitureCount items"
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("mp_3d_viewer_root"),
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
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (subtitleText != null) {
                            Text(
                                text = subtitleText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp,
                                color = TextDarkSecondary
                            )
                        }
                    }
                },
                actions = {
                    if (readyScene != null) {
                        IconButton(
                            onClick = { activeGlView?.resetCamera() },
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
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            when (val state = viewerState) {
                is Room3dViewerState.Loading -> {
                    Room3dLoadingContent()
                }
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
                        onPrimaryAction = onNavigateBack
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
                        AndroidView(
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("mp_3d_gl_surface"),
                            factory = { viewContext ->
                                Room3dGlSurfaceView(
                                    context = viewContext,
                                    scene = state.scene,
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
                                    }
                                ).also { created ->
                                    activeGlView = created
                                }
                            },
                            onRelease = { view ->
                                if (activeGlView === view) {
                                    activeGlView = null
                                }
                                view.beginTeardown()
                            }
                        )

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
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(horizontal = 16.dp, vertical = 14.dp)
                                    .widthIn(max = 460.dp)
                                    .testTag("mp_3d_controls_hint"),
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                tonalElevation = 2.dp,
                                shadowElevation = 2.dp,
                                border = androidx.compose.foundation.BorderStroke(0.75.dp, SurfaceBorderLight)
                            ) {
                                Text(
                                    text = stringResource(id = R.string.mp_3d_controls_hint),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    fontSize = 12.sp,
                                    color = TextDarkSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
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
