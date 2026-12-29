package com.example.ui.memorypalace

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.habits.HabitMode
import com.example.data.habits.HabitsRepository
import com.example.ui.habits.TaskQuotaStatus
import com.example.data.memorypalace.BlueprintCoordinateConvention
import com.example.data.memorypalace.BlueprintValidationResult
import com.example.data.memorypalace.MemoryPalaceAreaDraft
import com.example.data.memorypalace.MemoryPalaceBlueprintGeometry
import com.example.data.memorypalace.MemoryPalaceBlueprintRepository
import com.example.data.memorypalace.MemoryPalaceBuildingDraft
import com.example.data.memorypalace.MemoryPalaceFloorDraft
import com.example.data.memorypalace.MemoryPalaceHierarchySnapshot
import com.example.data.memorypalace.MemoryPalaceInformationRecord
import com.example.data.memorypalace.MemoryPalaceInformationRepository
import com.example.data.memorypalace.MemoryPalaceRepository
import com.example.data.memorypalace.RoomBlueprintSummary
import com.example.data.memorypalace.SpatialElementLink
import com.example.data.memorypalace.SpatialElementType
import com.example.data.memorypalace.SpatialLinkType
import com.example.data.notes.NoteRecord
import com.example.data.notes.NoteType
import com.example.data.notes.NotesRepository
import com.example.diagnostics.DiagnosticRepository
import com.example.diagnostics.LogSeverity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class MemoryPalaceBottomTab(val label: String) {
    LIST("List"),
    BUILDINGS("Buildings"),
    TERRAIN("Terrain"),
    MORE("More")
}

enum class MemoryPalaceMoreDestination {
    HUB,
    SEARCH,
    SETTINGS
}

enum class MemoryPalaceCreateTarget(
    val menuLabel: String,
    val subtitle: String,
    val dialogTitle: String,
    val entityLabel: String
) {
    AREA(
        menuLabel = "Add Area",
        subtitle = "Top-level spatial region or campus",
        dialogTitle = "New Area",
        entityLabel = "Area"
    ),
    BUILDING(
        menuLabel = "Add Building",
        subtitle = "Structure inside an Area or standalone",
        dialogTitle = "New Building",
        entityLabel = "Building"
    ),
    FLOOR(
        menuLabel = "Add Floor",
        subtitle = "Level inside a Building or standalone",
        dialogTitle = "New Floor",
        entityLabel = "Floor"
    ),
    ROOM(
        menuLabel = "Add Room",
        subtitle = "2D Blueprint space inside a Floor or standalone",
        dialogTitle = "New Room",
        entityLabel = "Room"
    )
}

sealed class MemoryPalaceHierarchyScope(val displayLabel: String) {
    data object All : MemoryPalaceHierarchyScope("All Spaces")
    data class Area(val areaId: String, val areaName: String) :
        MemoryPalaceHierarchyScope("Area: $areaName")

    data class Building(val buildingId: String, val buildingName: String) :
        MemoryPalaceHierarchyScope("Building: $buildingName")

    data class Floor(val floorId: String, val floorName: String) :
        MemoryPalaceHierarchyScope("Floor: $floorName")

    data class Room(val roomId: String, val roomName: String) :
        MemoryPalaceHierarchyScope("Room: $roomName")
}

enum class MemoryPalaceSearchItemKind(val badgeLabel: String) {
    AREA("Area"),
    BUILDING("Building"),
    FLOOR("Floor"),
    ROOM("Room"),
    INFORMATION("Information"),
    LINKED_NOTE("Note")
}

data class MemoryPalaceSearchResult(
    val kind: MemoryPalaceSearchItemKind,
    val id: String,
    val name: String,
    val ancestryPath: String,
    val roomId: String? = null,
    val roomName: String? = null,
    val blueprintSummary: RoomBlueprintSummary? = null,
    val informationTarget: InformationOwnerTarget? = null,
    val noteId: String? = null
)

data class MemoryPalaceLinkedTaskItem(
    val linkId: String,
    val targetId: String,
    val title: String,
    val statusLabel: String,
    val isCompleted: Boolean,
    val roomId: String,
    val roomName: String,
    val floorId: String?,
    val buildingId: String?,
    val areaId: String?,
    val ancestryPath: String,
    val elementType: SpatialElementType,
    val elementId: String,
    val elementLabel: String
) {
    fun matchesScope(scope: MemoryPalaceHierarchyScope): Boolean = when (scope) {
        MemoryPalaceHierarchyScope.All -> true
        is MemoryPalaceHierarchyScope.Area -> areaId == scope.areaId
        is MemoryPalaceHierarchyScope.Building -> buildingId == scope.buildingId
        is MemoryPalaceHierarchyScope.Floor -> floorId == scope.floorId
        is MemoryPalaceHierarchyScope.Room -> roomId == scope.roomId
    }
}

data class MemoryPalaceLinkedNoteItem(
    val linkId: String,
    val targetId: String,
    val title: String,
    val previewText: String,
    val searchableText: String,
    val isChecklist: Boolean,
    val roomId: String,
    val roomName: String,
    val floorId: String?,
    val buildingId: String?,
    val areaId: String?,
    val ancestryPath: String,
    val elementType: SpatialElementType,
    val elementId: String,
    val elementLabel: String
) {
    fun matchesScope(scope: MemoryPalaceHierarchyScope): Boolean = when (scope) {
        MemoryPalaceHierarchyScope.All -> true
        is MemoryPalaceHierarchyScope.Area -> areaId == scope.areaId
        is MemoryPalaceHierarchyScope.Building -> buildingId == scope.buildingId
        is MemoryPalaceHierarchyScope.Floor -> floorId == scope.floorId
        is MemoryPalaceHierarchyScope.Room -> roomId == scope.roomId
    }
}

data class MemoryPalaceIndexedInformation(
    val recordId: String,
    val roomId: String,
    val roomName: String,
    val ownerType: SpatialElementType,
    val elementId: String?,
    val elementTitle: String,
    val title: String,
    val body: String,
    val ancestryPath: String
)

data class MemoryPalaceParentOption(
    val id: String,
    val label: String
)

data class MemoryPalaceCreateDialogState(
    val target: MemoryPalaceCreateTarget,
    val name: String = "",
    val selectedParentId: String? = null,
    val requireExplicitParent: Boolean = false,
    val widthText: String = BlueprintCoordinateConvention.DEFAULT_ROOM_WIDTH_GRID_UNITS.toString(),
    val heightText: String = BlueprintCoordinateConvention.DEFAULT_ROOM_HEIGHT_GRID_UNITS.toString(),
    val levelIndexText: String = "0",
    val errorMessage: String? = null,
    val isSubmitting: Boolean = false
)

data class MemoryPalaceWorkspaceUiState(
    val activeTab: MemoryPalaceBottomTab = MemoryPalaceBottomTab.BUILDINGS,
    val moreDestination: MemoryPalaceMoreDestination = MemoryPalaceMoreDestination.HUB,
    val isLoading: Boolean = true,
    val hierarchy: MemoryPalaceHierarchySnapshot = MemoryPalaceHierarchySnapshot(
        areas = emptyList(),
        standaloneBuildings = emptyList(),
        standaloneFloors = emptyList(),
        standaloneRooms = emptyList()
    ),
    val blueprintSummariesByRoomId: Map<String, RoomBlueprintSummary> = emptyMap(),
    val allLinkedTasks: List<MemoryPalaceLinkedTaskItem> = emptyList(),
    val allLinkedNotes: List<MemoryPalaceLinkedNoteItem> = emptyList(),
    val indexedInformationRecords: List<MemoryPalaceIndexedInformation> = emptyList(),
    val expandedAreaIds: Set<String> = emptySet(),
    val expandedBuildingIds: Set<String> = emptySet(),
    val expandedFloorIds: Set<String> = emptySet(),
    val focusedScope: MemoryPalaceHierarchyScope = MemoryPalaceHierarchyScope.All,
    val listScope: MemoryPalaceHierarchyScope = MemoryPalaceHierarchyScope.All,
    val searchQuery: String = "",
    val showPlusMenu: Boolean = false,
    val createDialog: MemoryPalaceCreateDialogState? = null,
    val terrainIntroType: CustomMapCreationType? = null,
    val autoExpandCreatedNodes: Boolean = true,
    val showExploreSummaryStrip: Boolean = true,
    val errorMessage: String? = null,
    val statusMessage: String? = null
) {
    fun filteredLinkedTasks(): List<MemoryPalaceLinkedTaskItem> =
        allLinkedTasks.filter { it.matchesScope(listScope) }

    fun filteredLinkedNotes(): List<MemoryPalaceLinkedNoteItem> =
        allLinkedNotes.filter { it.matchesScope(listScope) }
    val totalAreaCount: Int
        get() = hierarchy.areas.size

    val totalBuildingCount: Int
        get() = hierarchy.areas.sumOf { it.buildings.size } + hierarchy.standaloneBuildings.size

    val totalFloorCount: Int
        get() = hierarchy.areas.sumOf { area -> area.buildings.sumOf { it.floors.size } } +
            hierarchy.standaloneBuildings.sumOf { it.floors.size } +
            hierarchy.standaloneFloors.size

    val totalRoomCount: Int
        get() = hierarchy.areas.sumOf { area ->
            area.buildings.sumOf { building ->
                building.floors.sumOf { it.rooms.size }
            }
        } +
            hierarchy.standaloneBuildings.sumOf { building ->
                building.floors.sumOf { it.rooms.size }
            } +
            hierarchy.standaloneFloors.sumOf { it.rooms.size } +
            hierarchy.standaloneRooms.size

    val hasAnyHierarchyItems: Boolean
        get() = totalAreaCount > 0 || totalBuildingCount > 0 || totalFloorCount > 0 || totalRoomCount > 0

    fun searchResults(): List<MemoryPalaceSearchResult> {
        val trimmed = searchQuery.trim()
        if (trimmed.isEmpty()) return emptyList()
        val query = trimmed.lowercase()
        val results = mutableListOf<MemoryPalaceSearchResult>()

        fun matches(name: String, ancestry: String): Boolean {
            return name.lowercase().contains(query) || ancestry.lowercase().contains(query)
        }

        hierarchy.areas.forEach { areaNode ->
            val area = areaNode.area
            if (matches(area.name, "Top-level Area")) {
                results += MemoryPalaceSearchResult(
                    kind = MemoryPalaceSearchItemKind.AREA,
                    id = area.id,
                    name = area.name,
                    ancestryPath = "Top-level Area"
                )
            }
            areaNode.buildings.forEach { buildingNode ->
                val building = buildingNode.building
                val buildingPath = area.name
                if (matches(building.name, buildingPath)) {
                    results += MemoryPalaceSearchResult(
                        kind = MemoryPalaceSearchItemKind.BUILDING,
                        id = building.id,
                        name = building.name,
                        ancestryPath = buildingPath
                    )
                }
                buildingNode.floors.forEach { floorNode ->
                    val floor = floorNode.floor
                    val floorPath = "${area.name} > ${building.name}"
                    if (matches(floor.name, floorPath)) {
                        results += MemoryPalaceSearchResult(
                            kind = MemoryPalaceSearchItemKind.FLOOR,
                            id = floor.id,
                            name = floor.name,
                            ancestryPath = floorPath
                        )
                    }
                    floorNode.rooms.forEach { room ->
                        val roomPath = "${area.name} > ${building.name} > ${floor.name}"
                        if (matches(room.name, roomPath)) {
                            results += MemoryPalaceSearchResult(
                                kind = MemoryPalaceSearchItemKind.ROOM,
                                id = room.id,
                                name = room.name,
                                ancestryPath = roomPath,
                                roomId = room.id,
                                blueprintSummary = blueprintSummariesByRoomId[room.id]
                            )
                        }
                    }
                }
            }
        }

        hierarchy.standaloneBuildings.forEach { buildingNode ->
            val building = buildingNode.building
            if (matches(building.name, "Standalone Building")) {
                results += MemoryPalaceSearchResult(
                    kind = MemoryPalaceSearchItemKind.BUILDING,
                    id = building.id,
                    name = building.name,
                    ancestryPath = "Standalone Building"
                )
            }
            buildingNode.floors.forEach { floorNode ->
                val floor = floorNode.floor
                val floorPath = building.name
                if (matches(floor.name, floorPath)) {
                    results += MemoryPalaceSearchResult(
                        kind = MemoryPalaceSearchItemKind.FLOOR,
                        id = floor.id,
                        name = floor.name,
                        ancestryPath = floorPath
                    )
                }
                floorNode.rooms.forEach { room ->
                    val roomPath = "${building.name} > ${floor.name}"
                    if (matches(room.name, roomPath)) {
                        results += MemoryPalaceSearchResult(
                            kind = MemoryPalaceSearchItemKind.ROOM,
                            id = room.id,
                            name = room.name,
                            ancestryPath = roomPath,
                            roomId = room.id,
                            blueprintSummary = blueprintSummariesByRoomId[room.id]
                        )
                    }
                }
            }
        }

        hierarchy.standaloneFloors.forEach { floorNode ->
            val floor = floorNode.floor
            if (matches(floor.name, "Standalone Floor")) {
                results += MemoryPalaceSearchResult(
                    kind = MemoryPalaceSearchItemKind.FLOOR,
                    id = floor.id,
                    name = floor.name,
                    ancestryPath = "Standalone Floor"
                )
            }
            floorNode.rooms.forEach { room ->
                val roomPath = floor.name
                if (matches(room.name, roomPath)) {
                    results += MemoryPalaceSearchResult(
                        kind = MemoryPalaceSearchItemKind.ROOM,
                        id = room.id,
                        name = room.name,
                        ancestryPath = roomPath,
                        roomId = room.id,
                        blueprintSummary = blueprintSummariesByRoomId[room.id]
                    )
                }
            }
        }

        hierarchy.standaloneRooms.forEach { room ->
            if (matches(room.name, "Standalone Room")) {
                results += MemoryPalaceSearchResult(
                    kind = MemoryPalaceSearchItemKind.ROOM,
                    id = room.id,
                    name = room.name,
                    ancestryPath = "Standalone Room",
                    roomId = room.id,
                    roomName = room.name,
                    blueprintSummary = blueprintSummariesByRoomId[room.id]
                )
            }
        }

        indexedInformationRecords.forEach { info ->
            val infoMatch = info.title.lowercase().contains(query) ||
                info.body.lowercase().contains(query) ||
                info.roomName.lowercase().contains(query) ||
                info.ancestryPath.lowercase().contains(query) ||
                info.ownerType.displayLabel.lowercase().contains(query)
            if (infoMatch) {
                val displayName = info.title.ifBlank {
                    info.body.lineSequence().firstOrNull { it.isNotBlank() }?.take(60)
                        ?: "${info.ownerType.displayLabel} Info"
                }
                results += MemoryPalaceSearchResult(
                    kind = MemoryPalaceSearchItemKind.INFORMATION,
                    id = info.recordId,
                    name = displayName,
                    ancestryPath = "${info.ancestryPath} · ${info.ownerType.displayLabel}",
                    roomId = info.roomId,
                    roomName = info.roomName,
                    informationTarget = InformationOwnerTarget(
                        roomId = info.roomId,
                        roomName = info.roomName,
                        ownerType = info.ownerType,
                        elementId = info.elementId,
                        elementTitle = info.elementTitle
                    )
                )
            }
        }

        allLinkedNotes.forEach { note ->
            val noteMatch = note.searchableText.lowercase().contains(query) ||
                note.roomName.lowercase().contains(query) ||
                note.ancestryPath.lowercase().contains(query) ||
                note.elementLabel.lowercase().contains(query)
            if (noteMatch) {
                results += MemoryPalaceSearchResult(
                    kind = MemoryPalaceSearchItemKind.LINKED_NOTE,
                    id = note.linkId,
                    name = note.title,
                    ancestryPath = "${note.ancestryPath} · ${note.elementLabel}",
                    roomId = note.roomId,
                    roomName = note.roomName,
                    noteId = note.targetId
                )
            }
        }

        return results
    }

    fun availableParentOptions(target: MemoryPalaceCreateTarget): List<MemoryPalaceParentOption> {
        return when (target) {
            MemoryPalaceCreateTarget.AREA -> emptyList()
            MemoryPalaceCreateTarget.BUILDING -> hierarchy.areas.map {
                MemoryPalaceParentOption(id = it.area.id, label = it.area.name)
            }
            MemoryPalaceCreateTarget.FLOOR -> buildList {
                hierarchy.areas.forEach { areaNode ->
                    areaNode.buildings.forEach { buildingNode ->
                        add(
                            MemoryPalaceParentOption(
                                id = buildingNode.building.id,
                                label = "${buildingNode.building.name} (${areaNode.area.name})"
                            )
                        )
                    }
                }
                hierarchy.standaloneBuildings.forEach { buildingNode ->
                    add(
                        MemoryPalaceParentOption(
                            id = buildingNode.building.id,
                            label = "${buildingNode.building.name} (Standalone)"
                        )
                    )
                }
            }
            MemoryPalaceCreateTarget.ROOM -> buildList {
                hierarchy.areas.forEach { areaNode ->
                    areaNode.buildings.forEach { buildingNode ->
                        buildingNode.floors.forEach { floorNode ->
                            add(
                                MemoryPalaceParentOption(
                                    id = floorNode.floor.id,
                                    label = "${floorNode.floor.name} (${buildingNode.building.name})"
                                )
                            )
                        }
                    }
                }
                hierarchy.standaloneBuildings.forEach { buildingNode ->
                    buildingNode.floors.forEach { floorNode ->
                        add(
                            MemoryPalaceParentOption(
                                id = floorNode.floor.id,
                                label = "${floorNode.floor.name} (${buildingNode.building.name})"
                            )
                        )
                    }
                }
                hierarchy.standaloneFloors.forEach { floorNode ->
                    add(
                        MemoryPalaceParentOption(
                            id = floorNode.floor.id,
                            label = "${floorNode.floor.name} (Standalone)"
                        )
                    )
                }
            }
        }
    }

    fun allScopeChoices(): List<MemoryPalaceHierarchyScope> = buildList {
        add(MemoryPalaceHierarchyScope.All)
        hierarchy.areas.forEach { areaNode ->
            add(MemoryPalaceHierarchyScope.Area(areaNode.area.id, areaNode.area.name))
            areaNode.buildings.forEach { buildingNode ->
                add(
                    MemoryPalaceHierarchyScope.Building(
                        buildingNode.building.id,
                        buildingNode.building.name
                    )
                )
                buildingNode.floors.forEach { floorNode ->
                    add(MemoryPalaceHierarchyScope.Floor(floorNode.floor.id, floorNode.floor.name))
                    floorNode.rooms.forEach { room ->
                        add(MemoryPalaceHierarchyScope.Room(room.id, room.name))
                    }
                }
            }
        }
        hierarchy.standaloneBuildings.forEach { buildingNode ->
            add(
                MemoryPalaceHierarchyScope.Building(
                    buildingNode.building.id,
                    buildingNode.building.name
                )
            )
            buildingNode.floors.forEach { floorNode ->
                add(MemoryPalaceHierarchyScope.Floor(floorNode.floor.id, floorNode.floor.name))
                floorNode.rooms.forEach { room ->
                    add(MemoryPalaceHierarchyScope.Room(room.id, room.name))
                }
            }
        }
        hierarchy.standaloneFloors.forEach { floorNode ->
            add(MemoryPalaceHierarchyScope.Floor(floorNode.floor.id, floorNode.floor.name))
            floorNode.rooms.forEach { room ->
                add(MemoryPalaceHierarchyScope.Room(room.id, room.name))
            }
        }
        hierarchy.standaloneRooms.forEach { room ->
            add(MemoryPalaceHierarchyScope.Room(room.id, room.name))
        }
    }
}

/**
 * ViewModel for the standalone Memory Palace workspace home (Stage 3A).
 *
 * Uses live Room flows from [MemoryPalaceRepository] and [MemoryPalaceBlueprintRepository]
 * without fake fixtures, duplicate Notes storage, or 3D renderer activation.
 */
class MemoryPalaceWorkspaceViewModel(
    private val memoryPalaceRepository: MemoryPalaceRepository,
    private val blueprintRepository: MemoryPalaceBlueprintRepository,
    private val informationRepository: MemoryPalaceInformationRepository? = null,
    private val notesRepository: NotesRepository? = null,
    private val habitsRepository: HabitsRepository? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : ViewModel() {

    private data class RoomHierarchyContext(
        val roomId: String,
        val roomName: String,
        val floorId: String?,
        val buildingId: String?,
        val areaId: String?,
        val ancestryPath: String
    )

    private data class CombinedWorkspaceSnapshot(
        val hierarchy: MemoryPalaceHierarchySnapshot,
        val summaryMap: Map<String, RoomBlueprintSummary>,
        val spatialLinks: List<SpatialElementLink>,
        val informationRecords: List<MemoryPalaceInformationRecord>,
        val activeNotes: List<NoteRecord>,
        val activeTasksAndHabits: List<com.example.data.habits.HabitItemModel>
    )

    private val _uiState = MutableStateFlow(MemoryPalaceWorkspaceUiState())
    val uiState: StateFlow<MemoryPalaceWorkspaceUiState> = _uiState.asStateFlow()

    private var observeJob: Job? = null

    init {
        startObserving()
    }

    companion object {
        fun provideFactory(
            memoryPalaceRepository: MemoryPalaceRepository,
            blueprintRepository: MemoryPalaceBlueprintRepository,
            informationRepository: MemoryPalaceInformationRepository? = null,
            notesRepository: NotesRepository? = null,
            habitsRepository: HabitsRepository? = null,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                if (modelClass.isAssignableFrom(MemoryPalaceWorkspaceViewModel::class.java)) {
                    return MemoryPalaceWorkspaceViewModel(
                        memoryPalaceRepository = memoryPalaceRepository,
                        blueprintRepository = blueprintRepository,
                        informationRepository = informationRepository,
                        notesRepository = notesRepository,
                        habitsRepository = habitsRepository,
                        ioDispatcher = ioDispatcher
                    ) as T
                }
                throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }

    private fun startObserving() {
        observeJob?.cancel()
        val spatialFlow = combine(
            memoryPalaceRepository.observeActiveHierarchy(),
            blueprintRepository.observeRoomBlueprintSummaries(),
            blueprintRepository.observeAllActiveSpatialLinks().onStart { emit(emptyList()) }
        ) { hierarchy, summaries, links ->
            Triple(hierarchy, summaries.associateBy { it.roomId }, links)
        }
        val contentFlow = combine(
            (informationRepository?.observeAllActiveRecords() ?: flowOf(emptyList())).onStart { emit(emptyList()) },
            (notesRepository?.observeActiveNotes() ?: flowOf(emptyList())).onStart { emit(emptyList()) },
            (habitsRepository?.observeActiveItems() ?: flowOf(emptyList())).onStart { emit(emptyList()) }
        ) { infos, notes, habits ->
            Triple(infos, notes, habits)
        }

        observeJob = viewModelScope.launch {
            combine(spatialFlow, contentFlow) { (hierarchy, summaryMap, links), (infos, notes, habits) ->
                CombinedWorkspaceSnapshot(
                    hierarchy = hierarchy,
                    summaryMap = summaryMap,
                    spatialLinks = links,
                    informationRecords = infos,
                    activeNotes = notes,
                    activeTasksAndHabits = habits
                )
            }
                .catch { error ->
                    val message = error.message ?: "Unable to observe Memory Palace records."
                    DiagnosticRepository.log(
                        severity = LogSeverity.ERROR,
                        source = "MemoryPalace",
                        description = "Memory Palace hierarchy observation failed: $message",
                        stage = "MEMORY_PALACE_OBSERVE_FAILED",
                        throwable = error
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = message
                        )
                    }
                }
                .collect { snapshot ->
                    val hierarchy = snapshot.hierarchy
                    val roomContexts = buildRoomContextMap(hierarchy)
                    val notesById = snapshot.activeNotes.associateBy { it.id }
                    val tasksById = snapshot.activeTasksAndHabits
                        .filter { it.mode == HabitMode.TASK }
                        .associateBy { it.id }

                    val linkedTasks = snapshot.spatialLinks.mapNotNull { link ->
                        if (link.linkType != SpatialLinkType.TASK) return@mapNotNull null
                        val ctx = roomContexts[link.roomId] ?: return@mapNotNull null
                        val task = tasksById[link.targetId] ?: return@mapNotNull null
                        val quota = task.taskTotalQuota
                        val statusLabel = if (quota != null && quota > 0) {
                            val unitSuffix = if (task.taskUnit.isNotBlank()) " ${task.taskUnit}" else ""
                            "${task.taskQuotaStatus.label} (${task.currentTaskCompletedUnits}/$quota$unitSuffix)"
                        } else {
                            task.status.label
                        }
                        MemoryPalaceLinkedTaskItem(
                            linkId = link.id,
                            targetId = task.id,
                            title = task.name,
                            statusLabel = statusLabel,
                            isCompleted = task.taskQuotaStatus == TaskQuotaStatus.COMPLETED ||
                                task.taskCompletedAt != null,
                            roomId = ctx.roomId,
                            roomName = ctx.roomName,
                            floorId = ctx.floorId,
                            buildingId = ctx.buildingId,
                            areaId = ctx.areaId,
                            ancestryPath = ctx.ancestryPath,
                            elementType = link.elementType,
                            elementId = link.elementId,
                            elementLabel = resolveElementLabel(link.elementType, ctx.roomName)
                        )
                    }

                    val linkedNotes = snapshot.spatialLinks.mapNotNull { link ->
                        if (link.linkType != SpatialLinkType.NOTE) return@mapNotNull null
                        val ctx = roomContexts[link.roomId] ?: return@mapNotNull null
                        val note = notesById[link.targetId] ?: return@mapNotNull null
                        val preview = buildNotePreview(note)
                        val searchable = buildString {
                            append(note.displayTitle)
                            if (note.title.isNotBlank()) {
                                append(' ').append(note.title)
                            }
                            if (note.body.isNotBlank()) {
                                append(' ').append(note.body)
                            }
                            if (note.items.isNotEmpty()) {
                                append(' ').append(note.items.joinToString(" ") { it.text })
                            }
                        }
                        MemoryPalaceLinkedNoteItem(
                            linkId = link.id,
                            targetId = note.id,
                            title = note.displayTitle,
                            previewText = preview,
                            searchableText = searchable,
                            isChecklist = note.noteType == NoteType.CHECKLIST,
                            roomId = ctx.roomId,
                            roomName = ctx.roomName,
                            floorId = ctx.floorId,
                            buildingId = ctx.buildingId,
                            areaId = ctx.areaId,
                            ancestryPath = ctx.ancestryPath,
                            elementType = link.elementType,
                            elementId = link.elementId,
                            elementLabel = resolveElementLabel(link.elementType, ctx.roomName)
                        )
                    }

                    val indexedInfos = snapshot.informationRecords.mapNotNull { info ->
                        val ctx = roomContexts[info.roomId] ?: return@mapNotNull null
                        val elemTitle = if (info.ownerType == SpatialElementType.ROOM) {
                            ctx.roomName
                        } else {
                            info.ownerType.displayLabel
                        }
                        MemoryPalaceIndexedInformation(
                            recordId = info.id,
                            roomId = ctx.roomId,
                            roomName = ctx.roomName,
                            ownerType = info.ownerType,
                            elementId = if (info.ownerType == SpatialElementType.ROOM) null else info.elementId,
                            elementTitle = elemTitle,
                            title = info.title,
                            body = info.body,
                            ancestryPath = ctx.ancestryPath
                        )
                    }

                    _uiState.update { current ->
                        val activeAreaIds = hierarchy.areas.map { it.area.id }.toSet()
                        val activeBuildingIds = (
                            hierarchy.areas.flatMap { it.buildings.map { b -> b.building.id } } +
                                hierarchy.standaloneBuildings.map { it.building.id }
                            ).toSet()
                        val activeFloorIds = (
                            hierarchy.areas.flatMap { a ->
                                a.buildings.flatMap { b -> b.floors.map { f -> f.floor.id } }
                            } +
                                hierarchy.standaloneBuildings.flatMap { b -> b.floors.map { f -> f.floor.id } } +
                                hierarchy.standaloneFloors.map { it.floor.id }
                            ).toSet()
                        val activeRoomIds = snapshot.summaryMap.keys + hierarchy.standaloneRooms.map { it.id }

                        val validFocus = validateScope(
                            current.focusedScope,
                            activeAreaIds,
                            activeBuildingIds,
                            activeFloorIds,
                            activeRoomIds
                        )
                        val validListScope = validateScope(
                            current.listScope,
                            activeAreaIds,
                            activeBuildingIds,
                            activeFloorIds,
                            activeRoomIds
                        )
                        current.copy(
                            isLoading = false,
                            hierarchy = hierarchy,
                            blueprintSummariesByRoomId = snapshot.summaryMap,
                            allLinkedTasks = linkedTasks,
                            allLinkedNotes = linkedNotes,
                            indexedInformationRecords = indexedInfos,
                            expandedAreaIds = current.expandedAreaIds.intersect(activeAreaIds),
                            expandedBuildingIds = current.expandedBuildingIds.intersect(activeBuildingIds),
                            expandedFloorIds = current.expandedFloorIds.intersect(activeFloorIds),
                            focusedScope = validFocus,
                            listScope = validListScope,
                            errorMessage = null
                        )
                    }
                }
        }
    }

    private fun buildRoomContextMap(
        hierarchy: MemoryPalaceHierarchySnapshot
    ): Map<String, RoomHierarchyContext> = buildMap {
        hierarchy.areas.forEach { areaNode ->
            val area = areaNode.area
            areaNode.buildings.forEach { buildingNode ->
                val building = buildingNode.building
                buildingNode.floors.forEach { floorNode ->
                    val floor = floorNode.floor
                    floorNode.rooms.forEach { room ->
                        put(
                            room.id,
                            RoomHierarchyContext(
                                roomId = room.id,
                                roomName = room.name,
                                floorId = floor.id,
                                buildingId = building.id,
                                areaId = area.id,
                                ancestryPath = "${area.name} > ${building.name} > ${floor.name} > ${room.name}"
                            )
                        )
                    }
                }
            }
        }
        hierarchy.standaloneBuildings.forEach { buildingNode ->
            val building = buildingNode.building
            buildingNode.floors.forEach { floorNode ->
                val floor = floorNode.floor
                floorNode.rooms.forEach { room ->
                    put(
                        room.id,
                        RoomHierarchyContext(
                            roomId = room.id,
                            roomName = room.name,
                            floorId = floor.id,
                            buildingId = building.id,
                            areaId = null,
                            ancestryPath = "${building.name} > ${floor.name} > ${room.name}"
                        )
                    )
                }
            }
        }
        hierarchy.standaloneFloors.forEach { floorNode ->
            val floor = floorNode.floor
            floorNode.rooms.forEach { room ->
                put(
                    room.id,
                    RoomHierarchyContext(
                        roomId = room.id,
                        roomName = room.name,
                        floorId = floor.id,
                        buildingId = null,
                        areaId = null,
                        ancestryPath = "${floor.name} > ${room.name}"
                    )
                )
            }
        }
        hierarchy.standaloneRooms.forEach { room ->
            put(
                room.id,
                RoomHierarchyContext(
                    roomId = room.id,
                    roomName = room.name,
                    floorId = null,
                    buildingId = null,
                    areaId = null,
                    ancestryPath = "Standalone Room > ${room.name}"
                )
            )
        }
    }

    private fun resolveElementLabel(elementType: SpatialElementType, roomName: String): String =
        when (elementType) {
            SpatialElementType.ROOM -> "Room: $roomName"
            SpatialElementType.WALL -> "Wall"
            SpatialElementType.OPENING -> "Opening"
            SpatialElementType.FURNITURE -> "Furniture"
        }

    private fun buildNotePreview(note: NoteRecord): String =
        when (note.noteType) {
            NoteType.CHECKLIST -> {
                if (note.items.isEmpty()) {
                    "Empty checklist"
                } else {
                    val checked = note.items.count { it.isChecked }
                    val firstItem = note.items.firstOrNull { it.text.isNotBlank() }?.text?.take(48).orEmpty()
                    if (firstItem.isNotEmpty()) "$checked/${note.items.size} · $firstItem" else "$checked/${note.items.size} checked"
                }
            }
            NoteType.TEXT -> {
                note.body.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() && it != note.title.trim() }
                    ?.take(72)
                    .orEmpty()
            }
        }

    private fun validateScope(
        scope: MemoryPalaceHierarchyScope,
        areaIds: Set<String>,
        buildingIds: Set<String>,
        floorIds: Set<String>,
        roomIds: Set<String>
    ): MemoryPalaceHierarchyScope = when (scope) {
        MemoryPalaceHierarchyScope.All -> scope
        is MemoryPalaceHierarchyScope.Area -> if (scope.areaId in areaIds) scope else MemoryPalaceHierarchyScope.All
        is MemoryPalaceHierarchyScope.Building -> if (scope.buildingId in buildingIds) scope else MemoryPalaceHierarchyScope.All
        is MemoryPalaceHierarchyScope.Floor -> if (scope.floorId in floorIds) scope else MemoryPalaceHierarchyScope.All
        is MemoryPalaceHierarchyScope.Room -> if (scope.roomId in roomIds) scope else MemoryPalaceHierarchyScope.All
    }

    fun selectTab(tab: MemoryPalaceBottomTab) {
        _uiState.update {
            it.copy(
                activeTab = tab,
                showPlusMenu = false
            )
        }
    }

    fun openMoreDestination(destination: MemoryPalaceMoreDestination) {
        _uiState.update {
            it.copy(
                activeTab = MemoryPalaceBottomTab.MORE,
                moreDestination = destination,
                showPlusMenu = false
            )
        }
    }

    fun navigateBackInMore() {
        _uiState.update {
            it.copy(
                moreDestination = MemoryPalaceMoreDestination.HUB,
                showPlusMenu = false
            )
        }
    }

    fun toggleAreaExpanded(areaId: String) {
        _uiState.update { state ->
            val next = if (areaId in state.expandedAreaIds) {
                state.expandedAreaIds - areaId
            } else {
                state.expandedAreaIds + areaId
            }
            state.copy(expandedAreaIds = next)
        }
    }

    fun toggleBuildingExpanded(buildingId: String) {
        _uiState.update { state ->
            val next = if (buildingId in state.expandedBuildingIds) {
                state.expandedBuildingIds - buildingId
            } else {
                state.expandedBuildingIds + buildingId
            }
            state.copy(expandedBuildingIds = next)
        }
    }

    fun toggleFloorExpanded(floorId: String) {
        _uiState.update { state ->
            val next = if (floorId in state.expandedFloorIds) {
                state.expandedFloorIds - floorId
            } else {
                state.expandedFloorIds + floorId
            }
            state.copy(expandedFloorIds = next)
        }
    }

    fun setFocusedScope(scope: MemoryPalaceHierarchyScope) {
        _uiState.update { state ->
            state.copy(
                focusedScope = scope,
                listScope = scope
            )
        }
    }

    fun setListScope(scope: MemoryPalaceHierarchyScope) {
        _uiState.update { it.copy(listScope = scope) }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun setAutoExpandCreatedNodes(enabled: Boolean) {
        _uiState.update { it.copy(autoExpandCreatedNodes = enabled) }
    }

    fun setShowExploreSummaryStrip(visible: Boolean) {
        _uiState.update { it.copy(showExploreSummaryStrip = visible) }
    }

    fun expandAllNodes() {
        _uiState.update { state ->
            val allAreas = state.hierarchy.areas.map { it.area.id }.toSet()
            val allBuildings = (
                state.hierarchy.areas.flatMap { it.buildings.map { b -> b.building.id } } +
                    state.hierarchy.standaloneBuildings.map { it.building.id }
                ).toSet()
            val allFloors = (
                state.hierarchy.areas.flatMap { a ->
                    a.buildings.flatMap { b -> b.floors.map { f -> f.floor.id } }
                } +
                    state.hierarchy.standaloneBuildings.flatMap { b -> b.floors.map { f -> f.floor.id } } +
                    state.hierarchy.standaloneFloors.map { it.floor.id }
                ).toSet()
            state.copy(
                expandedAreaIds = allAreas,
                expandedBuildingIds = allBuildings,
                expandedFloorIds = allFloors
            )
        }
    }

    fun collapseAllNodes() {
        _uiState.update { state ->
            state.copy(
                expandedAreaIds = emptySet(),
                expandedBuildingIds = emptySet(),
                expandedFloorIds = emptySet()
            )
        }
    }

    fun openPlusMenu() {
        _uiState.update { it.copy(showPlusMenu = true) }
    }

    fun dismissPlusMenu() {
        _uiState.update { it.copy(showPlusMenu = false) }
    }

    fun openTerrainIntro(type: CustomMapCreationType) {
        _uiState.update {
            it.copy(
                showPlusMenu = false,
                terrainIntroType = type
            )
        }
    }

    fun dismissTerrainIntro() {
        _uiState.update { it.copy(terrainIntroType = null) }
    }

    fun openCreateDialog(target: MemoryPalaceCreateTarget) {
        val state = _uiState.value
        val validOptions = state.availableParentOptions(target).map { it.id }.toSet()
        val defaultParentId = when (target) {
            MemoryPalaceCreateTarget.AREA -> null
            MemoryPalaceCreateTarget.BUILDING -> when (val focus = state.focusedScope) {
                is MemoryPalaceHierarchyScope.Area -> focus.areaId.takeIf { it in validOptions }
                else -> null
            }
            MemoryPalaceCreateTarget.FLOOR -> when (val focus = state.focusedScope) {
                is MemoryPalaceHierarchyScope.Building -> focus.buildingId.takeIf { it in validOptions }
                else -> null
            }
            MemoryPalaceCreateTarget.ROOM -> when (val focus = state.focusedScope) {
                is MemoryPalaceHierarchyScope.Floor -> focus.floorId.takeIf { it in validOptions }
                else -> null
            }
        }
        _uiState.update {
            it.copy(
                showPlusMenu = false,
                createDialog = MemoryPalaceCreateDialogState(
                    target = target,
                    selectedParentId = defaultParentId
                )
            )
        }
    }

    fun dismissCreateDialog() {
        _uiState.update { it.copy(createDialog = null) }
    }

    fun updateCreateDialogName(name: String) {
        _uiState.update { state ->
            val dialog = state.createDialog ?: return@update state
            state.copy(
                createDialog = dialog.copy(name = name, errorMessage = null)
            )
        }
    }

    fun updateCreateDialogParent(parentId: String?, requireExplicitParent: Boolean = false) {
        _uiState.update { state ->
            val dialog = state.createDialog ?: return@update state
            state.copy(
                createDialog = dialog.copy(
                    selectedParentId = parentId,
                    requireExplicitParent = requireExplicitParent,
                    errorMessage = null
                )
            )
        }
    }

    fun updateCreateDialogWidth(widthText: String) {
        _uiState.update { state ->
            val dialog = state.createDialog ?: return@update state
            state.copy(createDialog = dialog.copy(widthText = widthText, errorMessage = null))
        }
    }

    fun updateCreateDialogHeight(heightText: String) {
        _uiState.update { state ->
            val dialog = state.createDialog ?: return@update state
            state.copy(createDialog = dialog.copy(heightText = heightText, errorMessage = null))
        }
    }

    fun updateCreateDialogLevelIndex(levelIndexText: String) {
        _uiState.update { state ->
            val dialog = state.createDialog ?: return@update state
            state.copy(
                createDialog = dialog.copy(levelIndexText = levelIndexText, errorMessage = null)
            )
        }
    }

    fun submitCreateDialog(onRoomCreated: ((String) -> Unit)? = null) {
        val currentDialog = _uiState.value.createDialog ?: return
        if (currentDialog.isSubmitting) return

        val trimmedName = currentDialog.name.trim()
        if (trimmedName.isEmpty()) {
            _uiState.update { state ->
                state.copy(
                    createDialog = currentDialog.copy(
                        errorMessage = "${currentDialog.target.entityLabel} name must not be blank."
                    )
                )
            }
            return
        }

        if (currentDialog.requireExplicitParent && currentDialog.selectedParentId == null) {
            val requiredParentName = when (currentDialog.target) {
                MemoryPalaceCreateTarget.BUILDING -> "Area"
                MemoryPalaceCreateTarget.FLOOR -> "Building"
                MemoryPalaceCreateTarget.ROOM -> "Floor"
                MemoryPalaceCreateTarget.AREA -> "Parent"
            }
            _uiState.update { state ->
                state.copy(
                    createDialog = currentDialog.copy(
                        errorMessage = "Select an active $requiredParentName first or switch placement to Standalone."
                    )
                )
            }
            return
        }

        if (currentDialog.target == MemoryPalaceCreateTarget.ROOM) {
            val width = currentDialog.widthText.trim().toIntOrNull()
            val height = currentDialog.heightText.trim().toIntOrNull()
            if (width == null || height == null) {
                _uiState.update { state ->
                    state.copy(
                        createDialog = currentDialog.copy(
                            errorMessage = "Room width and length must be whole feet."
                        )
                    )
                }
                return
            }
            val dimCheck = MemoryPalaceBlueprintGeometry.validateDimensions(width, height)
            if (dimCheck is BlueprintValidationResult.Invalid) {
                _uiState.update { state ->
                    state.copy(
                        createDialog = currentDialog.copy(errorMessage = dimCheck.message)
                    )
                }
                return
            }
        }

        val parsedLevelIndex = if (currentDialog.target == MemoryPalaceCreateTarget.FLOOR) {
            val parsed = currentDialog.levelIndexText.trim().toIntOrNull()
            if (parsed == null) {
                _uiState.update { state ->
                    state.copy(
                        createDialog = currentDialog.copy(
                            errorMessage = "Floor level must be a valid integer (e.g., 0, 1, -1)."
                        )
                    )
                }
                return
            }
            parsed
        } else {
            0
        }

        _uiState.update { state ->
            state.copy(createDialog = currentDialog.copy(isSubmitting = true, errorMessage = null))
        }

        viewModelScope.launch {
            val parentId = currentDialog.selectedParentId
            when (currentDialog.target) {
                MemoryPalaceCreateTarget.AREA -> {
                    val result = withContext(ioDispatcher) {
                        memoryPalaceRepository.createArea(MemoryPalaceAreaDraft(name = trimmedName))
                    }
                    result.fold(
                        onSuccess = { area ->
                            DiagnosticRepository.log(
                                severity = LogSeverity.INFO,
                                source = "MemoryPalace",
                                description = "Created Area (id=${area.id})",
                                stage = "MP_AREA_CREATED"
                            )
                            _uiState.update { state ->
                                state.copy(
                                    createDialog = null,
                                    expandedAreaIds = if (state.autoExpandCreatedNodes) {
                                        state.expandedAreaIds + area.id
                                    } else {
                                        state.expandedAreaIds
                                    },
                                    focusedScope = MemoryPalaceHierarchyScope.Area(area.id, area.name),
                                    statusMessage = "Created Area \"${area.name}\""
                                )
                            }
                        },
                        onFailure = { error -> handleCreateError(error) }
                    )
                }

                MemoryPalaceCreateTarget.BUILDING -> {
                    val result = withContext(ioDispatcher) {
                        memoryPalaceRepository.createBuilding(
                            MemoryPalaceBuildingDraft(
                                name = trimmedName,
                                areaId = parentId
                            )
                        )
                    }
                    result.fold(
                        onSuccess = { building ->
                            DiagnosticRepository.log(
                                severity = LogSeverity.INFO,
                                source = "MemoryPalace",
                                description = "Created Building (id=${building.id}, areaId=${building.areaId})",
                                stage = "MP_BUILDING_CREATED"
                            )
                            _uiState.update { state ->
                                state.copy(
                                    createDialog = null,
                                    expandedAreaIds = if (state.autoExpandCreatedNodes && parentId != null) {
                                        state.expandedAreaIds + parentId
                                    } else {
                                        state.expandedAreaIds
                                    },
                                    expandedBuildingIds = if (state.autoExpandCreatedNodes) {
                                        state.expandedBuildingIds + building.id
                                    } else {
                                        state.expandedBuildingIds
                                    },
                                    focusedScope = MemoryPalaceHierarchyScope.Building(
                                        building.id,
                                        building.name
                                    ),
                                    statusMessage = "Created Building \"${building.name}\""
                                )
                            }
                        },
                        onFailure = { error -> handleCreateError(error) }
                    )
                }

                MemoryPalaceCreateTarget.FLOOR -> {
                    val result = withContext(ioDispatcher) {
                        memoryPalaceRepository.createFloor(
                            MemoryPalaceFloorDraft(
                                name = trimmedName,
                                buildingId = parentId,
                                levelIndex = parsedLevelIndex
                            )
                        )
                    }
                    result.fold(
                        onSuccess = { floor ->
                            DiagnosticRepository.log(
                                severity = LogSeverity.INFO,
                                source = "MemoryPalace",
                                description = "Created Floor (id=${floor.id}, buildingId=${floor.buildingId})",
                                stage = "MP_FLOOR_CREATED"
                            )
                            _uiState.update { state ->
                                val parentAreaId = parentId?.let { bid ->
                                    state.hierarchy.areas.firstOrNull { a ->
                                        a.buildings.any { it.building.id == bid }
                                    }?.area?.id
                                }
                                state.copy(
                                    createDialog = null,
                                    expandedAreaIds = if (state.autoExpandCreatedNodes && parentAreaId != null) {
                                        state.expandedAreaIds + parentAreaId
                                    } else {
                                        state.expandedAreaIds
                                    },
                                    expandedBuildingIds = if (state.autoExpandCreatedNodes && parentId != null) {
                                        state.expandedBuildingIds + parentId
                                    } else {
                                        state.expandedBuildingIds
                                    },
                                    expandedFloorIds = if (state.autoExpandCreatedNodes) {
                                        state.expandedFloorIds + floor.id
                                    } else {
                                        state.expandedFloorIds
                                    },
                                    focusedScope = MemoryPalaceHierarchyScope.Floor(
                                        floor.id,
                                        floor.name
                                    ),
                                    statusMessage = "Created Floor \"${floor.name}\""
                                )
                            }
                        },
                        onFailure = { error -> handleCreateError(error) }
                    )
                }

                MemoryPalaceCreateTarget.ROOM -> {
                    val width = currentDialog.widthText.trim().toInt()
                    val height = currentDialog.heightText.trim().toInt()
                    val result = withContext(ioDispatcher) {
                        blueprintRepository.createRoomWithBlueprint(
                            name = trimmedName,
                            widthGridUnits = width,
                            heightGridUnits = height,
                            floorId = parentId
                        )
                    }
                    result.fold(
                        onSuccess = { created ->
                            DiagnosticRepository.log(
                                severity = LogSeverity.INFO,
                                source = "MemoryPalace",
                                description = "Created Room with Blueprint (roomId=${created.roomId}, size=${width}x${height}ft)",
                                stage = "MP_ROOM_CREATED"
                            )
                            _uiState.update { state ->
                                val owningBuilding = parentId?.let { fid ->
                                    (state.hierarchy.areas.flatMap { it.buildings } + state.hierarchy.standaloneBuildings)
                                        .firstOrNull { b -> b.floors.any { it.floor.id == fid } }
                                        ?.building?.id
                                }
                                val owningArea = owningBuilding?.let { bid ->
                                    state.hierarchy.areas.firstOrNull { a ->
                                        a.buildings.any { it.building.id == bid }
                                    }?.area?.id
                                }
                                state.copy(
                                    createDialog = null,
                                    expandedAreaIds = if (state.autoExpandCreatedNodes && owningArea != null) {
                                        state.expandedAreaIds + owningArea
                                    } else {
                                        state.expandedAreaIds
                                    },
                                    expandedBuildingIds = if (state.autoExpandCreatedNodes && owningBuilding != null) {
                                        state.expandedBuildingIds + owningBuilding
                                    } else {
                                        state.expandedBuildingIds
                                    },
                                    expandedFloorIds = if (state.autoExpandCreatedNodes && parentId != null) {
                                        state.expandedFloorIds + parentId
                                    } else {
                                        state.expandedFloorIds
                                    },
                                    focusedScope = MemoryPalaceHierarchyScope.Room(
                                        created.roomId,
                                        created.roomName
                                    ),
                                    statusMessage = "Created Room \"${created.roomName}\""
                                )
                            }
                            onRoomCreated?.invoke(created.roomId)
                        },
                        onFailure = { error -> handleCreateError(error) }
                    )
                }
            }
        }
    }

    private fun handleCreateError(error: Throwable) {
        val message = error.message ?: "Failed to save record."
        DiagnosticRepository.log(
            severity = LogSeverity.WARNING,
            source = "MemoryPalace",
            description = "Memory Palace creation failed: $message",
            stage = "MP_CREATE_FAILED",
            throwable = error
        )
        _uiState.update { state ->
            val dialog = state.createDialog
            state.copy(
                createDialog = dialog?.copy(isSubmitting = false, errorMessage = message),
                errorMessage = if (dialog == null) message else state.errorMessage
            )
        }
    }

    fun dismissStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun dismissErrorMessage() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
