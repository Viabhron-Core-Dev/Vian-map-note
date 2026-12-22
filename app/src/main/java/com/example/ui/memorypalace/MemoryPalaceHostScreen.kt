package com.example.ui.memorypalace

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.db.AppDatabase
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.ui.theme.SurfaceOffWhite

/**
 * Standalone top-level Memory Palace workspace hosted inside [com.example.host.AppHostShell].
 *
 * Completely independent from MapFeatureActivation and MapView: when active, the Map feature
 * has been deactivated and its MapView has been cleanly released. Returning to Map via Back
 * or the top bar triggers intentional Map reactivation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryPalaceHostScreen(
    onReturnToMap: () -> Unit,
    modifier: Modifier = Modifier,
    memoryPalaceRepositoryOverride: MemoryPalaceRepository? = null,
    repositoryOverride: MemoryPalaceBlueprintRepository? = null
) {
    val context = LocalContext.current
    val memoryPalaceRepository = remember(memoryPalaceRepositoryOverride, context) {
        memoryPalaceRepositoryOverride ?: MemoryPalaceRepository(
            dao = AppDatabase.getInstance(context).memoryPalaceDao()
        )
    }
    val blueprintRepository = remember(repositoryOverride, context) {
        repositoryOverride ?: run {
            val db = AppDatabase.getInstance(context)
            MemoryPalaceBlueprintRepository(
                memoryPalaceDao = db.memoryPalaceDao(),
                blueprintDao = db.memoryPalaceBlueprintDao()
            )
        }
    }

    val workspaceViewModel: MemoryPalaceWorkspaceViewModel = viewModel(
        key = "mp_workspace_home",
        factory = MemoryPalaceWorkspaceViewModel.provideFactory(
            memoryPalaceRepository = memoryPalaceRepository,
            blueprintRepository = blueprintRepository
        )
    )
    val uiState by workspaceViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeBlueprintRoomId by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dRoomId by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dRoomName by rememberSaveable { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        DiagnosticRepository.log(
            severity = LogSeverity.INFO,
            source = "MemoryPalace",
            description = "Memory Palace workspace opened independently of MapView",
            stage = "MEMORY_PALACE_OPENED"
        )
        onDispose {
            DiagnosticRepository.log(
                severity = LogSeverity.INFO,
                source = "MemoryPalace",
                description = "Memory Palace workspace closed",
                stage = "MEMORY_PALACE_CLOSED"
            )
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        workspaceViewModel.dismissStatusMessage()
    }

    val selectedRoom = activeBlueprintRoomId
    if (selectedRoom != null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .testTag("memory_palace_workspace_screen")
        ) {
            DisposableEffect(selectedRoom) {
                DiagnosticRepository.log(
                    severity = LogSeverity.INFO,
                    source = "BlueprintEditor",
                    description = "Entered 2D Room Blueprint Editor (roomId=$selectedRoom)",
                    stage = "BLUEPRINT_EDITOR_ENTERED"
                )
                onDispose {
                    DiagnosticRepository.log(
                        severity = LogSeverity.INFO,
                        source = "BlueprintEditor",
                        description = "Exited 2D Room Blueprint Editor (roomId=$selectedRoom)",
                        stage = "BLUEPRINT_EDITOR_EXITED"
                    )
                }
            }
            val editorViewModel: RoomBlueprintViewModel = viewModel(
                key = "mp_blueprint_editor_$selectedRoom",
                factory = RoomBlueprintViewModel.provideFactory(blueprintRepository)
            )
            LaunchedEffect(selectedRoom) {
                editorViewModel.loadRoom(selectedRoom)
            }
            RoomBlueprintEditorScreen(
                viewModel = editorViewModel,
                onNavigateBack = { activeBlueprintRoomId = null }
            )
        }
        return
    }

    val selected3dRoomId = active3dRoomId
    if (selected3dRoomId != null) {
        Room3dViewerScreen(
            roomId = selected3dRoomId,
            initialRoomName = active3dRoomName.orEmpty(),
            blueprintRepository = blueprintRepository,
            onNavigateBack = {
                active3dRoomId = null
                active3dRoomName = null
            },
            modifier = modifier
        )
        return
    }

    BackHandler {
        when {
            uiState.createDialog != null -> workspaceViewModel.dismissCreateDialog()
            uiState.showPlusMenu -> workspaceViewModel.dismissPlusMenu()
            uiState.activeTab != MemoryPalaceBottomTab.EXPLORE -> {
                workspaceViewModel.selectTab(MemoryPalaceBottomTab.EXPLORE)
            }
            else -> onReturnToMap()
        }
    }

    val topBarTitle = when (uiState.activeTab) {
        MemoryPalaceBottomTab.EXPLORE -> stringResource(id = R.string.memory_palace_workspace_title)
        MemoryPalaceBottomTab.LIST -> stringResource(id = R.string.mp_tab_list)
        MemoryPalaceBottomTab.SEARCH -> stringResource(id = R.string.mp_tab_search)
        MemoryPalaceBottomTab.SETTINGS -> stringResource(id = R.string.mp_tab_settings)
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("memory_palace_workspace_screen"),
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
                        onClick = onReturnToMap,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("memory_palace_return_to_map_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(id = R.string.memory_palace_return_to_map_cd)
                        )
                    }
                },
                title = {
                    Text(text = topBarTitle)
                }
            )
        },
        bottomBar = {
            MemoryPalaceFiveSlotBottomBar(
                activeTab = uiState.activeTab,
                onSelectTab = { workspaceViewModel.selectTab(it) },
                onAddClick = { workspaceViewModel.openPlusMenu() }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
        ) {
            when (uiState.activeTab) {
                MemoryPalaceBottomTab.EXPLORE -> {
                    MemoryPalaceExploreContent(
                        uiState = uiState,
                        onToggleArea = { workspaceViewModel.toggleAreaExpanded(it) },
                        onToggleBuilding = { workspaceViewModel.toggleBuildingExpanded(it) },
                        onToggleFloor = { workspaceViewModel.toggleFloorExpanded(it) },
                        onFocusScope = { workspaceViewModel.setFocusedScope(it) },
                        onOpenRoomBlueprint = { activeBlueprintRoomId = it },
                        onOpen3dView = { roomId, roomName ->
                            active3dRoomId = roomId
                            active3dRoomName = roomName
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                MemoryPalaceBottomTab.LIST -> {
                    MemoryPalaceListContent(
                        uiState = uiState,
                        onSelectScope = { workspaceViewModel.setListScope(it) },
                        modifier = Modifier.weight(1f)
                    )
                }
                MemoryPalaceBottomTab.SEARCH -> {
                    MemoryPalaceSearchContent(
                        uiState = uiState,
                        onQueryChange = { workspaceViewModel.updateSearchQuery(it) },
                        onOpenRoomBlueprint = { activeBlueprintRoomId = it },
                        onOpen3dView = { roomId, roomName ->
                            active3dRoomId = roomId
                            active3dRoomName = roomName
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                MemoryPalaceBottomTab.SETTINGS -> {
                    MemoryPalaceSettingsContent(
                        uiState = uiState,
                        onToggleAutoExpand = { workspaceViewModel.setAutoExpandCreatedNodes(it) },
                        onToggleSummaryStrip = { workspaceViewModel.setShowExploreSummaryStrip(it) },
                        onExpandAll = { workspaceViewModel.expandAllNodes() },
                        onCollapseAll = { workspaceViewModel.collapseAllNodes() },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (uiState.showPlusMenu) {
        MemoryPalacePlusMenuDialog(
            onSelectTarget = { workspaceViewModel.openCreateDialog(it) },
            onDismiss = { workspaceViewModel.dismissPlusMenu() }
        )
    }

    val createDialog = uiState.createDialog
    if (createDialog != null) {
        val parentOptions = remember(uiState.hierarchy, createDialog.target) {
            uiState.availableParentOptions(createDialog.target)
        }
        MemoryPalaceCreateEntityDialog(
            state = createDialog,
            parentOptions = parentOptions,
            onNameChange = { workspaceViewModel.updateCreateDialogName(it) },
            onSelectParent = { id, req ->
                workspaceViewModel.updateCreateDialogParent(id, req)
            },
            onWidthChange = { workspaceViewModel.updateCreateDialogWidth(it) },
            onHeightChange = { workspaceViewModel.updateCreateDialogHeight(it) },
            onLevelIndexChange = { workspaceViewModel.updateCreateDialogLevelIndex(it) },
            onSubmit = { workspaceViewModel.submitCreateDialog() },
            onDismiss = { workspaceViewModel.dismissCreateDialog() }
        )
    }
}
