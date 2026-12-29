package com.example.ui.memorypalace

import android.app.Application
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.db.AppDatabase
import com.example.data.habits.HabitsRepository
import com.example.data.memorypalace.MemoryPalaceAreaOverlayRepository
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceDoorConnectionRepository
import com.example.data.memorypalace.MemoryPalaceInformationRepository
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.SpatialElementType
import com.example.data.memorypalace.SpatialLinkType
import com.example.data.notes.NotesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import com.example.ui.notes.NoteViewerEditorScreen
import com.example.ui.notes.NotesViewModel
import com.example.ui.theme.SurfaceOffWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class PendingNewNoteLink(
    val roomId: String,
    val elementType: SpatialElementType,
    val elementId: String,
    val noteId: String
)

private enum class Room3dReturnTarget {
    WORKSPACE,
    BLUEPRINT,
    FLOOR_3D
}

private enum class BlueprintReturnTarget {
    WORKSPACE,
    ROOM_3D
}

/**
 * Standalone top-level Memory Palace workspace hosted inside [com.example.host.AppHostShell].
 *
 * Reuses the real [NotesViewModel] + [NoteViewerEditorScreen] for linked Notes (zero duplicate
 * storage). While a Note is open full-screen, [Room3dViewerScreen] is unmounted so its GL surface
 * tears down cleanly, and its exact camera snapshot, visibility toggles, and selection context
 * are restored on return.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryPalaceHostScreen(
    onReturnToMap: () -> Unit,
    modifier: Modifier = Modifier,
    memoryPalaceRepositoryOverride: MemoryPalaceRepository? = null,
    repositoryOverride: MemoryPalaceBlueprintRepository? = null,
    notesRepositoryOverride: NotesRepository? = null,
    habitsRepositoryOverride: HabitsRepository? = null,
    informationRepositoryOverride: MemoryPalaceInformationRepository? = null,
    doorConnectionRepositoryOverride: MemoryPalaceDoorConnectionRepository? = null,
    areaOverlayRepositoryOverride: MemoryPalaceAreaOverlayRepository? = null
) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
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
    val notesRepository = remember(notesRepositoryOverride, context) {
        notesRepositoryOverride ?: NotesRepository(AppDatabase.getInstance(context).notesDao())
    }
    val habitsRepository = remember(habitsRepositoryOverride, context) {
        habitsRepositoryOverride ?: HabitsRepository(AppDatabase.getInstance(context).habitsDao())
    }
    val informationRepository = remember(informationRepositoryOverride, context) {
        informationRepositoryOverride ?: run {
            val db = AppDatabase.getInstance(context)
            MemoryPalaceInformationRepository(
                memoryPalaceDao = db.memoryPalaceDao(),
                blueprintDao = db.memoryPalaceBlueprintDao(),
                informationDao = db.memoryPalaceInformationDao()
            )
        }
    }
    val doorConnectionRepository = remember(doorConnectionRepositoryOverride, context) {
        doorConnectionRepositoryOverride ?: run {
            val db = AppDatabase.getInstance(context)
            MemoryPalaceDoorConnectionRepository(
                memoryPalaceDao = db.memoryPalaceDao(),
                blueprintDao = db.memoryPalaceBlueprintDao(),
                doorConnectionDao = db.memoryPalaceDoorConnectionDao()
            )
        }
    }
    val areaOverlayRepository = remember(areaOverlayRepositoryOverride, context) {
        areaOverlayRepositoryOverride ?: run {
            val db = AppDatabase.getInstance(context)
            MemoryPalaceAreaOverlayRepository(
                memoryPalaceDao = db.memoryPalaceDao(),
                overlayDao = db.memoryPalaceAreaOverlayDao()
            )
        }
    }

    val workspaceViewModel: MemoryPalaceWorkspaceViewModel = viewModel(
        key = "mp_workspace_home",
        factory = MemoryPalaceWorkspaceViewModel.provideFactory(
            memoryPalaceRepository = memoryPalaceRepository,
            blueprintRepository = blueprintRepository,
            informationRepository = informationRepository,
            notesRepository = notesRepository,
            habitsRepository = habitsRepository
        )
    )
    val notesViewModel: NotesViewModel = viewModel(
        key = "mp_linked_notes_owner",
        factory = remember(app, notesRepository) {
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    NotesViewModel(application = app, repository = notesRepository) as T
            }
        }
    )

    val uiState by workspaceViewModel.uiState.collectAsStateWithLifecycle()
    val notesState by notesViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeBlueprintRoomId by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dRoomId by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dRoomName by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dFloorId by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dFloorName by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dBuildingId by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dBuildingName by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dAreaId by rememberSaveable { mutableStateOf<String?>(null) }
    var active3dAreaName by rememberSaveable { mutableStateOf<String?>(null) }
    var room3dReturnTarget by rememberSaveable { mutableStateOf(Room3dReturnTarget.WORKSPACE) }
    var blueprintReturnTarget by rememberSaveable { mutableStateOf(BlueprintReturnTarget.WORKSPACE) }

    val informationViewModel: MemoryPalaceInformationViewModel = viewModel(
        key = "mp_information_owner",
        factory = MemoryPalaceInformationViewModel.provideFactory(informationRepository)
    )

    // Preserved 3D viewer state across Note, Information, and hierarchy drilldown open/return.
    var saved3dCameraSnapshot by remember { mutableStateOf<Room3dCameraSnapshot?>(null) }
    var saved3dShowCeiling by remember { mutableStateOf(true) }
    var saved3dCutawayPreview by remember { mutableStateOf(false) }
    var saved3dSelectedElement by remember { mutableStateOf<Pair<SpatialElementType, String>?>(null) }
    var savedFloor3dCameraSnapshot by remember { mutableStateOf<Room3dCameraSnapshot?>(null) }
    var savedFloor3dShowCeiling by remember { mutableStateOf(true) }
    var savedFloor3dCutawayPreview by remember { mutableStateOf(false) }
    var savedBuilding3dCameraSnapshot by remember { mutableStateOf<Hierarchy3dCameraSnapshot?>(null) }
    var savedArea3dCameraSnapshot by remember { mutableStateOf<Hierarchy3dCameraSnapshot?>(null) }
    var pendingNewNoteLink by remember { mutableStateOf<PendingNewNoteLink?>(null) }
    var activeInformationTarget by rememberSaveable(stateSaver = InformationOwnerTarget.NullableSaver) {
        mutableStateOf(null)
    }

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

    // When a newly created linked Note finishes closing, persist the link ONLY if saved (not discarded blank).
    val openedNoteEditor = notesState.editor
    LaunchedEffect(openedNoteEditor == null) {
        if (openedNoteEditor == null) {
            val pending = pendingNewNoteLink ?: return@LaunchedEffect
            pendingNewNoteLink = null
            val savedNote = withContext(Dispatchers.IO) { notesRepository.getNoteById(pending.noteId) }
            if (savedNote != null && !savedNote.isDeleted) {
                withContext(Dispatchers.IO) {
                    blueprintRepository.linkElementToTarget(
                        roomId = pending.roomId,
                        elementType = pending.elementType,
                        elementId = pending.elementId,
                        linkType = SpatialLinkType.NOTE,
                        targetId = savedNote.id
                    )
                }
            }
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        workspaceViewModel.dismissStatusMessage()
    }

    // Full-screen Note Viewer/Editor (GL surface in Room3dViewerScreen is unmounted while open!).
    if (openedNoteEditor != null) {
        BackHandler { notesViewModel.onEditorBackPressed() }
        Box(
            modifier = modifier
                .fillMaxSize()
                .testTag("mp_linked_note_editor_screen")
        ) {
            NoteViewerEditorScreen(
                editorState = openedNoteEditor,
                onBack = { notesViewModel.onEditorBackPressed() },
                onEnterEditMode = { notesViewModel.enterEditMode() },
                onDoneEditing = { notesViewModel.finishEditingToViewMode() },
                onTitleChange = { notesViewModel.updateEditorTitle(it) },
                onBodyChange = { notesViewModel.updateEditorBody(it) },
                onOpenColorPicker = { notesViewModel.openEditorColorPicker() },
                onDismissColorPicker = { notesViewModel.dismissEditorColorPicker() },
                onSelectColor = { notesViewModel.updateEditorColor(it) },
                onUndo = { notesViewModel.undoEditorChange() },
                onRedo = { notesViewModel.redoEditorChange() },
                onToggleChecklistItem = { notesViewModel.toggleChecklistItemInViewOrEdit(it) },
                onOpenAddChecklistDialog = { notesViewModel.openAddChecklistItemDialog(it) },
                onOpenEditChecklistDialog = { notesViewModel.openEditChecklistItemDialog(it) },
                onReorderChecklistItems = { notesViewModel.reorderChecklistItems(it) },
                onDeleteChecklistItem = { notesViewModel.deleteChecklistItem(it) },
                onDialogTextChange = { notesViewModel.updateChecklistDialogText(it) },
                onDialogNext = { notesViewModel.confirmChecklistDialogNext() },
                onDialogOk = { notesViewModel.confirmChecklistDialogOk() },
                onDialogCancel = { notesViewModel.cancelChecklistDialog() },
                onDeleteNote = { notesViewModel.deleteOpenedNote() },
                onDiscard = { notesViewModel.discardEditorChangesOrNewNote() },
                onBuildShareIntent = { notesViewModel.buildShareIntentForOpenedNote() }
            )
        }
        return
    }

    // Full-screen Information Experience (GL surface in Room3dViewerScreen is unmounted while open!).
    val openedInfoTarget = activeInformationTarget
    if (openedInfoTarget != null) {
        MemoryPalaceInformationScreen(
            target = openedInfoTarget,
            viewModel = informationViewModel,
            onNavigateBack = {
                informationViewModel.clearSession()
                activeInformationTarget = null
            },
            modifier = modifier
        )
        return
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
                onNavigateBack = {
                    activeBlueprintRoomId = null
                    blueprintReturnTarget = BlueprintReturnTarget.WORKSPACE
                },
                onOpen3dView = {
                    if (blueprintReturnTarget == BlueprintReturnTarget.ROOM_3D && active3dRoomId == selectedRoom) {
                        activeBlueprintRoomId = null
                        blueprintReturnTarget = BlueprintReturnTarget.WORKSPACE
                    } else {
                        val roomName = editorViewModel.uiState.value.blueprint?.roomName.orEmpty()
                        saved3dCameraSnapshot = null
                        saved3dSelectedElement = null
                        saved3dShowCeiling = true
                        saved3dCutawayPreview = false
                        active3dRoomId = selectedRoom
                        active3dRoomName = roomName
                        room3dReturnTarget = Room3dReturnTarget.BLUEPRINT
                        blueprintReturnTarget = BlueprintReturnTarget.WORKSPACE
                        activeBlueprintRoomId = null
                    }
                }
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
            notesRepository = notesRepository,
            habitsRepository = habitsRepository,
            initialCameraSnapshot = saved3dCameraSnapshot,
            initialShowCeilingRoof = saved3dShowCeiling,
            initialCutawayPreview = saved3dCutawayPreview,
            initialSelectedElement = saved3dSelectedElement,
            onPersistViewerState = { cam, ceiling, cutaway, selected ->
                saved3dCameraSnapshot = cam
                saved3dShowCeiling = ceiling
                saved3dCutawayPreview = cutaway
                saved3dSelectedElement = selected
            },
            onOpenExistingNote = { noteId ->
                notesViewModel.openExistingNote(noteId)
            },
            onCreateLinkedNote = { elemType, elemId, noteType ->
                notesViewModel.createNewNote(noteType)
                val draftId = notesViewModel.uiState.value.editor?.note?.id
                if (draftId != null) {
                    pendingNewNoteLink = PendingNewNoteLink(
                        roomId = selected3dRoomId,
                        elementType = elemType,
                        elementId = elemId,
                        noteId = draftId
                    )
                }
            },
            onOpenInformation = { ownerType, elementId, elementTitle ->
                activeInformationTarget = InformationOwnerTarget(
                    roomId = selected3dRoomId,
                    roomName = active3dRoomName.orEmpty(),
                    ownerType = ownerType,
                    elementId = elementId,
                    elementTitle = elementTitle
                )
            },
            onOpenBlueprint = {
                blueprintReturnTarget = BlueprintReturnTarget.ROOM_3D
                activeBlueprintRoomId = selected3dRoomId
            },
            onNavigateBack = {
                val exitedRoomId = selected3dRoomId
                val returnTo = room3dReturnTarget
                active3dRoomId = null
                active3dRoomName = null
                saved3dCameraSnapshot = null
                saved3dSelectedElement = null
                saved3dShowCeiling = true
                saved3dCutawayPreview = false
                activeInformationTarget = null
                informationViewModel.clearSession()
                room3dReturnTarget = Room3dReturnTarget.WORKSPACE
                if (returnTo == Room3dReturnTarget.BLUEPRINT) {
                    blueprintReturnTarget = BlueprintReturnTarget.WORKSPACE
                    activeBlueprintRoomId = exitedRoomId
                }
            },
            modifier = modifier
        )
        return
    }

    val selected3dFloorId = active3dFloorId
    if (selected3dFloorId != null) {
        Floor3dViewerScreen(
            floorId = selected3dFloorId,
            initialFloorName = active3dFloorName.orEmpty(),
            memoryPalaceRepository = memoryPalaceRepository,
            blueprintRepository = blueprintRepository,
            doorConnectionRepository = doorConnectionRepository,
            initialCameraSnapshot = savedFloor3dCameraSnapshot,
            initialShowCeilingRoof = savedFloor3dShowCeiling,
            initialCutawayPreview = savedFloor3dCutawayPreview,
            onPersistViewerState = { cam, ceiling, cutaway ->
                savedFloor3dCameraSnapshot = cam
                savedFloor3dShowCeiling = ceiling
                savedFloor3dCutawayPreview = cutaway
            },
            onOpenRoom3d = { roomId, roomName ->
                saved3dCameraSnapshot = null
                saved3dSelectedElement = null
                saved3dShowCeiling = true
                saved3dCutawayPreview = false
                active3dRoomId = roomId
                active3dRoomName = roomName
                room3dReturnTarget = Room3dReturnTarget.FLOOR_3D
            },
            onNavigateBack = {
                active3dFloorId = null
                active3dFloorName = null
                savedFloor3dCameraSnapshot = null
                savedFloor3dShowCeiling = true
                savedFloor3dCutawayPreview = false
            },
            modifier = modifier
        )
        return
    }

    val selected3dBuildingId = active3dBuildingId
    if (selected3dBuildingId != null) {
        Building3dViewerScreen(
            buildingId = selected3dBuildingId,
            initialBuildingName = active3dBuildingName.orEmpty(),
            memoryPalaceRepository = memoryPalaceRepository,
            blueprintRepository = blueprintRepository,
            initialCameraSnapshot = savedBuilding3dCameraSnapshot,
            onPersistCameraSnapshot = { cam ->
                savedBuilding3dCameraSnapshot = cam
            },
            onOpenFloor3d = { floorId, floorName ->
                active3dFloorId = floorId
                active3dFloorName = floorName
            },
            onNavigateBack = {
                active3dBuildingId = null
                active3dBuildingName = null
                savedBuilding3dCameraSnapshot = null
            },
            modifier = modifier
        )
        return
    }

    val selected3dAreaId = active3dAreaId
    if (selected3dAreaId != null) {
        Area3dViewerScreen(
            areaId = selected3dAreaId,
            initialAreaName = active3dAreaName.orEmpty(),
            memoryPalaceRepository = memoryPalaceRepository,
            blueprintRepository = blueprintRepository,
            areaOverlayRepository = areaOverlayRepository,
            initialCameraSnapshot = savedArea3dCameraSnapshot,
            onPersistCameraSnapshot = { cam ->
                savedArea3dCameraSnapshot = cam
            },
            onOpenBuilding3d = { buildingId, buildingName ->
                active3dBuildingId = buildingId
                active3dBuildingName = buildingName
            },
            onNavigateBack = {
                active3dAreaId = null
                active3dAreaName = null
                savedArea3dCameraSnapshot = null
            },
            modifier = modifier
        )
        return
    }

    val isMoreSubpage = uiState.activeTab == MemoryPalaceBottomTab.MORE &&
        uiState.moreDestination != MemoryPalaceMoreDestination.HUB

    BackHandler {
        when {
            uiState.terrainIntroType != null -> workspaceViewModel.dismissTerrainIntro()
            uiState.createDialog != null -> workspaceViewModel.dismissCreateDialog()
            uiState.showPlusMenu -> workspaceViewModel.dismissPlusMenu()
            isMoreSubpage -> workspaceViewModel.navigateBackInMore()
            uiState.activeTab != MemoryPalaceBottomTab.BUILDINGS -> {
                workspaceViewModel.selectTab(MemoryPalaceBottomTab.BUILDINGS)
            }
            else -> onReturnToMap()
        }
    }

    val topBarTitle = when (uiState.activeTab) {
        MemoryPalaceBottomTab.LIST -> stringResource(id = R.string.mp_tab_list)
        MemoryPalaceBottomTab.BUILDINGS -> stringResource(id = R.string.mp_tab_buildings)
        MemoryPalaceBottomTab.TERRAIN -> stringResource(id = R.string.mp_custom_maps_title)
        MemoryPalaceBottomTab.MORE -> when (uiState.moreDestination) {
            MemoryPalaceMoreDestination.HUB -> stringResource(id = R.string.mp_tab_more)
            MemoryPalaceMoreDestination.SEARCH -> stringResource(id = R.string.mp_tab_search)
            MemoryPalaceMoreDestination.SETTINGS -> stringResource(id = R.string.mp_tab_settings)
        }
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
                    if (isMoreSubpage) {
                        IconButton(
                            onClick = { workspaceViewModel.navigateBackInMore() },
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("memory_palace_more_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(id = R.string.mp_back_to_more_cd)
                            )
                        }
                    } else {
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
                    }
                },
                title = { Text(text = topBarTitle) }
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
                MemoryPalaceBottomTab.LIST -> {
                    MemoryPalaceListContent(
                        uiState = uiState,
                        onSelectScope = { workspaceViewModel.setListScope(it) },
                        onOpenLinkedNote = { noteId ->
                            notesViewModel.openExistingNote(noteId)
                        },
                        onOpenRoom3dView = { roomId, roomName ->
                            room3dReturnTarget = Room3dReturnTarget.WORKSPACE
                            active3dRoomId = roomId
                            active3dRoomName = roomName
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                MemoryPalaceBottomTab.BUILDINGS -> {
                    MemoryPalaceExploreContent(
                        uiState = uiState,
                        onToggleArea = { workspaceViewModel.toggleAreaExpanded(it) },
                        onToggleBuilding = { workspaceViewModel.toggleBuildingExpanded(it) },
                        onToggleFloor = { workspaceViewModel.toggleFloorExpanded(it) },
                        onFocusScope = { workspaceViewModel.setFocusedScope(it) },
                        onOpenRoomBlueprint = {
                            blueprintReturnTarget = BlueprintReturnTarget.WORKSPACE
                            activeBlueprintRoomId = it
                        },
                        onOpen3dView = { roomId, roomName ->
                            room3dReturnTarget = Room3dReturnTarget.WORKSPACE
                            active3dRoomId = roomId
                            active3dRoomName = roomName
                        },
                        onOpenFloor3dView = { floorId, floorName ->
                            active3dFloorId = floorId
                            active3dFloorName = floorName
                        },
                        onOpenBuilding3dView = { buildingId, buildingName ->
                            active3dBuildingId = buildingId
                            active3dBuildingName = buildingName
                        },
                        onOpenArea3dView = { areaId, areaName ->
                            active3dAreaId = areaId
                            active3dAreaName = areaName
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                MemoryPalaceBottomTab.TERRAIN -> {
                    CustomMapsLandingContent(
                        modifier = Modifier.weight(1f)
                    )
                }
                MemoryPalaceBottomTab.MORE -> {
                    when (uiState.moreDestination) {
                        MemoryPalaceMoreDestination.HUB -> {
                            MemoryPalaceMoreHubContent(
                                onOpenSearch = {
                                    workspaceViewModel.openMoreDestination(MemoryPalaceMoreDestination.SEARCH)
                                },
                                onOpenSettings = {
                                    workspaceViewModel.openMoreDestination(MemoryPalaceMoreDestination.SETTINGS)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        MemoryPalaceMoreDestination.SEARCH -> {
                            MemoryPalaceSearchContent(
                                uiState = uiState,
                                onQueryChange = { workspaceViewModel.updateSearchQuery(it) },
                                onOpenRoomBlueprint = {
                                    blueprintReturnTarget = BlueprintReturnTarget.WORKSPACE
                                    activeBlueprintRoomId = it
                                },
                                onOpen3dView = { roomId, roomName ->
                                    room3dReturnTarget = Room3dReturnTarget.WORKSPACE
                                    active3dRoomId = roomId
                                    active3dRoomName = roomName
                                },
                                onOpenFloor3dView = { floorId, floorName ->
                                    active3dFloorId = floorId
                                    active3dFloorName = floorName
                                },
                                onOpenBuilding3dView = { buildingId, buildingName ->
                                    active3dBuildingId = buildingId
                                    active3dBuildingName = buildingName
                                },
                                onOpenArea3dView = { areaId, areaName ->
                                    active3dAreaId = areaId
                                    active3dAreaName = areaName
                                },
                                onOpenInformationTarget = { target ->
                                    activeInformationTarget = target
                                },
                                onOpenLinkedNote = { noteId ->
                                    notesViewModel.openExistingNote(noteId)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        MemoryPalaceMoreDestination.SETTINGS -> {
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
        }
    }

    if (uiState.showPlusMenu) {
        MemoryPalacePlusMenuDialog(
            onSelectTarget = { workspaceViewModel.openCreateDialog(it) },
            onSelectTerrainType = { workspaceViewModel.openTerrainIntro(it) },
            onDismiss = { workspaceViewModel.dismissPlusMenu() }
        )
    }

    val activeTerrainIntro = uiState.terrainIntroType
    if (activeTerrainIntro != null) {
        CustomMapPlannedIntroDialog(
            type = activeTerrainIntro,
            onDismiss = { workspaceViewModel.dismissTerrainIntro() }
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
