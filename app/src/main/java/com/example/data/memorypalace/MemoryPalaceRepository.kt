package com.example.data.memorypalace

import com.example.data.db.MemoryPalaceAreaEntity
import com.example.data.db.MemoryPalaceBuildingEntity
import com.example.data.db.MemoryPalaceDao
import com.example.data.db.MemoryPalaceFloorEntity
import com.example.data.db.MemoryPalaceRoomEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Local-first repository for Memory Palace Phase 1 spatial records and hierarchy operations.
 *
 * Enforces:
 * - Stable client-generated UUID primary keys preserved across renames, moves, and reparenting.
 * - Adjacent nullable hierarchy links: Area -> Building -> Floor -> Room, supporting standalone
 *   Rooms and arbitrary partial hierarchies.
 * - Finite local-coordinate validation in inches (completely independent of GPS coordinates).
 * - Soft-delete preservation of child foreign keys, ancestor-aware active visibility queries,
 *   parent restore without relationship reconstruction, and permanent deletion using SQLite
 *   ON DELETE SET NULL so surviving children become independent records.
 */
class MemoryPalaceRepository(
    private val dao: MemoryPalaceDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    private val writeMutex = Mutex()

    // -------------------------------------------------------------------------
    // OBSERVERS & SNAPSHOT READS (ACTIVE HIERARCHY ONLY)
    // -------------------------------------------------------------------------

    fun observeActiveAreas(): Flow<List<MemoryPalaceArea>> =
        dao.observeActiveAreas().map { list -> list.map { it.toDomain() } }

    fun observeActiveBuildings(): Flow<List<MemoryPalaceBuilding>> =
        dao.observeActiveBuildings().map { list -> list.map { it.toDomain() } }

    fun observeActiveBuildingsInArea(areaId: String): Flow<List<MemoryPalaceBuilding>> =
        dao.observeActiveBuildingsInArea(areaId).map { list -> list.map { it.toDomain() } }

    fun observeStandaloneBuildings(): Flow<List<MemoryPalaceBuilding>> =
        dao.observeStandaloneBuildings().map { list -> list.map { it.toDomain() } }

    fun observeActiveFloors(): Flow<List<MemoryPalaceFloor>> =
        dao.observeActiveFloors().map { list -> list.map { it.toDomain() } }

    fun observeActiveFloorsInBuilding(buildingId: String): Flow<List<MemoryPalaceFloor>> =
        dao.observeActiveFloorsInBuilding(buildingId).map { list -> list.map { it.toDomain() } }

    fun observeStandaloneFloors(): Flow<List<MemoryPalaceFloor>> =
        dao.observeStandaloneFloors().map { list -> list.map { it.toDomain() } }

    fun observeActiveRooms(): Flow<List<MemoryPalaceRoom>> =
        dao.observeActiveRooms().map { list -> list.map { it.toDomain() } }

    fun observeActiveRoomsInFloor(floorId: String): Flow<List<MemoryPalaceRoom>> =
        dao.observeActiveRoomsInFloor(floorId).map { list -> list.map { it.toDomain() } }

    fun observeStandaloneRooms(): Flow<List<MemoryPalaceRoom>> =
        dao.observeStandaloneRooms().map { list -> list.map { it.toDomain() } }

    fun observeActiveHierarchy(): Flow<MemoryPalaceHierarchySnapshot> = combine(
        observeActiveAreas(),
        observeActiveBuildings(),
        observeActiveFloors(),
        observeActiveRooms()
    ) { areas, buildings, floors, rooms ->
        assembleHierarchySnapshot(areas, buildings, floors, rooms)
    }

    suspend fun getActiveHierarchySnapshot(): MemoryPalaceHierarchySnapshot {
        val areas = dao.getActiveAreasOnce().map { it.toDomain() }
        val buildings = dao.getActiveBuildingsOnce().map { it.toDomain() }
        val floors = dao.getActiveFloorsOnce().map { it.toDomain() }
        val rooms = dao.getActiveRoomsOnce().map { it.toDomain() }
        return assembleHierarchySnapshot(areas, buildings, floors, rooms)
    }

    suspend fun getActiveAreaById(areaId: String): MemoryPalaceArea? =
        dao.getActiveAreaById(areaId)?.toDomain()

    suspend fun getAreaByIdRaw(areaId: String): MemoryPalaceArea? =
        dao.getAreaByIdRaw(areaId)?.toDomain()

    suspend fun getActiveBuildingById(buildingId: String): MemoryPalaceBuilding? =
        dao.getActiveBuildingById(buildingId)?.toDomain()

    suspend fun getBuildingByIdRaw(buildingId: String): MemoryPalaceBuilding? =
        dao.getBuildingByIdRaw(buildingId)?.toDomain()

    suspend fun getActiveFloorById(floorId: String): MemoryPalaceFloor? =
        dao.getActiveFloorById(floorId)?.toDomain()

    suspend fun getFloorByIdRaw(floorId: String): MemoryPalaceFloor? =
        dao.getFloorByIdRaw(floorId)?.toDomain()

    suspend fun getActiveRoomById(roomId: String): MemoryPalaceRoom? =
        dao.getActiveRoomById(roomId)?.toDomain()

    suspend fun getRoomByIdRaw(roomId: String): MemoryPalaceRoom? =
        dao.getRoomByIdRaw(roomId)?.toDomain()

    suspend fun getStandaloneRoomsOnce(): List<MemoryPalaceRoom> =
        dao.getStandaloneRoomsOnce().map { it.toDomain() }

    suspend fun getStandaloneFloorsOnce(): List<MemoryPalaceFloor> =
        dao.getStandaloneFloorsOnce().map { it.toDomain() }

    suspend fun getStandaloneBuildingsOnce(): List<MemoryPalaceBuilding> =
        dao.getStandaloneBuildingsOnce().map { it.toDomain() }

    /**
     * Resolves active Room -> Floor? -> Building? -> Area? ancestry.
     * Returns null if the Room does not exist or if the Room or any ancestor is soft-deleted.
     */
    suspend fun getActiveRoomAncestry(roomId: String): MemoryPalaceRoomAncestry? {
        val room = dao.getActiveRoomById(roomId)?.toDomain() ?: return null
        val floor = room.floorId?.let { dao.getActiveFloorById(it)?.toDomain() }
        val building = floor?.buildingId?.let { dao.getActiveBuildingById(it)?.toDomain() }
        val area = building?.areaId?.let { dao.getActiveAreaById(it)?.toDomain() }
        return MemoryPalaceRoomAncestry(
            area = area,
            building = building,
            floor = floor,
            room = room
        )
    }

    /**
     * Resolves raw Room -> Floor? -> Building? -> Area? ancestry without filtering soft-deleted rows.
     */
    suspend fun getRoomAncestryRaw(roomId: String): MemoryPalaceRoomAncestry? {
        val room = dao.getRoomByIdRaw(roomId)?.toDomain() ?: return null
        val floor = room.floorId?.let { dao.getFloorByIdRaw(it)?.toDomain() }
        val building = floor?.buildingId?.let { dao.getBuildingByIdRaw(it)?.toDomain() }
        val area = building?.areaId?.let { dao.getAreaByIdRaw(it)?.toDomain() }
        return MemoryPalaceRoomAncestry(
            area = area,
            building = building,
            floor = floor,
            room = room
        )
    }

    // -------------------------------------------------------------------------
    // AREA CRUD & LIFECYCLE
    // -------------------------------------------------------------------------

    suspend fun createArea(draft: MemoryPalaceAreaDraft): Result<MemoryPalaceArea> = writeMutex.withLock {
        runCatching {
            validatePlanarCoordinates(draft.localXInches, draft.localYInches)
            val now = clock()
            val id = requireValidId(idGenerator(), "Area ID")
            val sortOrder = draft.sortOrder ?: (dao.getMaxAreaSortOrder() + 1)
            val entity = MemoryPalaceAreaEntity(
                id = id,
                name = draft.name.trim(),
                localX = draft.localXInches,
                localY = draft.localYInches,
                sortOrder = sortOrder,
                isDeleted = false,
                deletedAt = null,
                createdAt = now,
                modifiedAt = now
            )
            dao.upsertArea(entity)
            entity.toDomain()
        }
    }

    suspend fun updateArea(
        areaId: String,
        name: String? = null,
        localXInches: Double? = null,
        localYInches: Double? = null,
        updatePlacement: Boolean = false,
        sortOrder: Int? = null
    ): Result<MemoryPalaceArea> = writeMutex.withLock {
        runCatching {
            requireValidId(areaId, "Area ID")
            val existing = dao.getActiveAreaById(areaId)
                ?: throw IllegalArgumentException("Active Area not found.")
            val nextX = if (updatePlacement) localXInches else existing.localX
            val nextY = if (updatePlacement) localYInches else existing.localY
            validatePlanarCoordinates(nextX, nextY)
            val now = clock()
            val updated = existing.copy(
                name = name?.trim() ?: existing.name,
                localX = nextX,
                localY = nextY,
                sortOrder = sortOrder ?: existing.sortOrder,
                modifiedAt = now
            )
            val rows = dao.updateAreaDetails(
                areaId = updated.id,
                name = updated.name,
                localX = updated.localX,
                localY = updated.localY,
                sortOrder = updated.sortOrder,
                modifiedAt = updated.modifiedAt
            )
            check(rows > 0) { "Failed to update Area." }
            updated.toDomain()
        }
    }

    suspend fun softDeleteArea(areaId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(areaId, "Area ID")
            dao.softDeleteArea(areaId, clock()) > 0
        }
    }

    suspend fun restoreArea(areaId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(areaId, "Area ID")
            dao.restoreArea(areaId, clock()) > 0
        }
    }

    suspend fun permanentlyDeleteArea(areaId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(areaId, "Area ID")
            dao.permanentlyDeleteArea(areaId) > 0
        }
    }

    // -------------------------------------------------------------------------
    // BUILDING CRUD, REPARENTING & LIFECYCLE
    // -------------------------------------------------------------------------

    suspend fun createBuilding(draft: MemoryPalaceBuildingDraft): Result<MemoryPalaceBuilding> = writeMutex.withLock {
        runCatching {
            validatePlanarCoordinates(draft.localXInches, draft.localYInches)
            validateFiniteValue(draft.rotationDegrees, "rotationDegrees")
            val parentAreaId = draft.areaId?.let { id ->
                requireValidId(id, "Area ID")
                requireNotNull(dao.getActiveAreaById(id)) { "Target parent Area does not exist or is deleted." }
                id
            }
            val now = clock()
            val id = requireValidId(idGenerator(), "Building ID")
            val sortOrder = draft.sortOrder ?: if (parentAreaId != null) {
                dao.getMaxBuildingSortOrderInArea(parentAreaId) + 1
            } else {
                dao.getMaxStandaloneBuildingSortOrder() + 1
            }
            val entity = MemoryPalaceBuildingEntity(
                id = id,
                areaId = parentAreaId,
                name = draft.name.trim(),
                localX = draft.localXInches,
                localY = draft.localYInches,
                rotationDegrees = draft.rotationDegrees,
                sortOrder = sortOrder,
                isDeleted = false,
                deletedAt = null,
                createdAt = now,
                modifiedAt = now
            )
            dao.upsertBuilding(entity)
            entity.toDomain()
        }
    }

    suspend fun updateBuilding(
        buildingId: String,
        name: String? = null,
        localXInches: Double? = null,
        localYInches: Double? = null,
        updatePlacement: Boolean = false,
        rotationDegrees: Double? = null,
        sortOrder: Int? = null
    ): Result<MemoryPalaceBuilding> = writeMutex.withLock {
        runCatching {
            requireValidId(buildingId, "Building ID")
            val existing = dao.getActiveBuildingById(buildingId)
                ?: throw IllegalArgumentException("Active Building not found.")
            val nextX = if (updatePlacement) localXInches else existing.localX
            val nextY = if (updatePlacement) localYInches else existing.localY
            val nextRotation = rotationDegrees ?: existing.rotationDegrees
            validatePlanarCoordinates(nextX, nextY)
            validateFiniteValue(nextRotation, "rotationDegrees")
            val now = clock()
            val updated = existing.copy(
                name = name?.trim() ?: existing.name,
                localX = nextX,
                localY = nextY,
                rotationDegrees = nextRotation,
                sortOrder = sortOrder ?: existing.sortOrder,
                modifiedAt = now
            )
            val rows = dao.updateBuildingDetails(
                buildingId = updated.id,
                name = updated.name,
                localX = updated.localX,
                localY = updated.localY,
                rotationDegrees = updated.rotationDegrees,
                sortOrder = updated.sortOrder,
                modifiedAt = updated.modifiedAt
            )
            check(rows > 0) { "Failed to update Building." }
            updated.toDomain()
        }
    }

    /**
     * Attaches, moves, or detaches (areaId = null) a Building while preserving its stable ID.
     */
    suspend fun assignBuildingToArea(
        buildingId: String,
        areaId: String?
    ): Result<MemoryPalaceBuilding> = writeMutex.withLock {
        runCatching {
            requireValidId(buildingId, "Building ID")
            val existing = dao.getActiveBuildingById(buildingId)
                ?: throw IllegalArgumentException("Active Building not found.")
            val validatedAreaId = areaId?.let { targetId ->
                requireValidId(targetId, "Area ID")
                requireNotNull(dao.getActiveAreaById(targetId)) { "Target parent Area does not exist or is deleted." }
                targetId
            }
            val now = clock()
            val rows = dao.updateBuildingArea(buildingId, validatedAreaId, now)
            check(rows > 0) { "Failed to reparent Building." }
            existing.copy(areaId = validatedAreaId, modifiedAt = now).toDomain()
        }
    }

    suspend fun softDeleteBuilding(buildingId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(buildingId, "Building ID")
            dao.softDeleteBuilding(buildingId, clock()) > 0
        }
    }

    suspend fun restoreBuilding(buildingId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(buildingId, "Building ID")
            dao.restoreBuilding(buildingId, clock()) > 0
        }
    }

    suspend fun permanentlyDeleteBuilding(buildingId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(buildingId, "Building ID")
            dao.permanentlyDeleteBuilding(buildingId) > 0
        }
    }

    // -------------------------------------------------------------------------
    // FLOOR CRUD, REPARENTING & LIFECYCLE
    // -------------------------------------------------------------------------

    suspend fun createFloor(draft: MemoryPalaceFloorDraft): Result<MemoryPalaceFloor> = writeMutex.withLock {
        runCatching {
            validatePlanarCoordinates(draft.localXInches, draft.localYInches)
            validateOptionalFiniteValue(draft.elevationInches, "elevationInches")
            val parentBuildingId = draft.buildingId?.let { id ->
                requireValidId(id, "Building ID")
                requireNotNull(dao.getActiveBuildingById(id)) {
                    "Target parent Building does not exist or is deleted."
                }
                id
            }
            val now = clock()
            val id = requireValidId(idGenerator(), "Floor ID")
            val sortOrder = draft.sortOrder ?: if (parentBuildingId != null) {
                dao.getMaxFloorSortOrderInBuilding(parentBuildingId) + 1
            } else {
                dao.getMaxStandaloneFloorSortOrder() + 1
            }
            val entity = MemoryPalaceFloorEntity(
                id = id,
                buildingId = parentBuildingId,
                name = draft.name.trim(),
                levelIndex = draft.levelIndex,
                elevationLocal = draft.elevationInches,
                localX = draft.localXInches,
                localY = draft.localYInches,
                sortOrder = sortOrder,
                isDeleted = false,
                deletedAt = null,
                createdAt = now,
                modifiedAt = now
            )
            dao.upsertFloor(entity)
            entity.toDomain()
        }
    }

    suspend fun updateFloor(
        floorId: String,
        name: String? = null,
        levelIndex: Int? = null,
        elevationInches: Double? = null,
        updateElevation: Boolean = false,
        localXInches: Double? = null,
        localYInches: Double? = null,
        updatePlacement: Boolean = false,
        sortOrder: Int? = null
    ): Result<MemoryPalaceFloor> = writeMutex.withLock {
        runCatching {
            requireValidId(floorId, "Floor ID")
            val existing = dao.getActiveFloorById(floorId)
                ?: throw IllegalArgumentException("Active Floor not found.")
            val nextX = if (updatePlacement) localXInches else existing.localX
            val nextY = if (updatePlacement) localYInches else existing.localY
            val nextElevation = if (updateElevation) elevationInches else existing.elevationLocal
            validatePlanarCoordinates(nextX, nextY)
            validateOptionalFiniteValue(nextElevation, "elevationInches")
            val now = clock()
            val updated = existing.copy(
                name = name?.trim() ?: existing.name,
                levelIndex = levelIndex ?: existing.levelIndex,
                elevationLocal = nextElevation,
                localX = nextX,
                localY = nextY,
                sortOrder = sortOrder ?: existing.sortOrder,
                modifiedAt = now
            )
            val rows = dao.updateFloorDetails(
                floorId = updated.id,
                name = updated.name,
                levelIndex = updated.levelIndex,
                elevationLocal = updated.elevationLocal,
                localX = updated.localX,
                localY = updated.localY,
                sortOrder = updated.sortOrder,
                modifiedAt = updated.modifiedAt
            )
            check(rows > 0) { "Failed to update Floor." }
            updated.toDomain()
        }
    }

    /**
     * Attaches, moves, or detaches (buildingId = null) a Floor while preserving its stable ID.
     */
    suspend fun assignFloorToBuilding(
        floorId: String,
        buildingId: String?
    ): Result<MemoryPalaceFloor> = writeMutex.withLock {
        runCatching {
            requireValidId(floorId, "Floor ID")
            val existing = dao.getActiveFloorById(floorId)
                ?: throw IllegalArgumentException("Active Floor not found.")
            val validatedBuildingId = buildingId?.let { targetId ->
                requireValidId(targetId, "Building ID")
                requireNotNull(dao.getActiveBuildingById(targetId)) {
                    "Target parent Building does not exist or is deleted."
                }
                targetId
            }
            val now = clock()
            val rows = dao.updateFloorBuilding(floorId, validatedBuildingId, now)
            check(rows > 0) { "Failed to reparent Floor." }
            existing.copy(buildingId = validatedBuildingId, modifiedAt = now).toDomain()
        }
    }

    suspend fun softDeleteFloor(floorId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(floorId, "Floor ID")
            dao.softDeleteFloor(floorId, clock()) > 0
        }
    }

    suspend fun restoreFloor(floorId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(floorId, "Floor ID")
            dao.restoreFloor(floorId, clock()) > 0
        }
    }

    suspend fun permanentlyDeleteFloor(floorId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(floorId, "Floor ID")
            dao.permanentlyDeleteFloor(floorId) > 0
        }
    }

    // -------------------------------------------------------------------------
    // ROOM CRUD, REPARENTING & LIFECYCLE
    // -------------------------------------------------------------------------

    suspend fun createRoom(draft: MemoryPalaceRoomDraft): Result<MemoryPalaceRoom> = writeMutex.withLock {
        runCatching {
            validatePlanarCoordinates(draft.localXInches, draft.localYInches)
            validateOptionalFiniteValue(draft.localZInches, "localZInches")
            validateFiniteValue(draft.rotationDegrees, "rotationDegrees")
            val parentFloorId = draft.floorId?.let { id ->
                requireValidId(id, "Floor ID")
                requireNotNull(dao.getActiveFloorById(id)) {
                    "Target parent Floor does not exist or is deleted."
                }
                id
            }
            val now = clock()
            val id = requireValidId(idGenerator(), "Room ID")
            val sortOrder = draft.sortOrder ?: if (parentFloorId != null) {
                dao.getMaxRoomSortOrderInFloor(parentFloorId) + 1
            } else {
                dao.getMaxStandaloneRoomSortOrder() + 1
            }
            val entity = MemoryPalaceRoomEntity(
                id = id,
                floorId = parentFloorId,
                name = draft.name.trim(),
                localX = draft.localXInches,
                localY = draft.localYInches,
                localZ = draft.localZInches,
                rotationDegrees = draft.rotationDegrees,
                sortOrder = sortOrder,
                isDeleted = false,
                deletedAt = null,
                createdAt = now,
                modifiedAt = now
            )
            dao.upsertRoom(entity)
            entity.toDomain()
        }
    }

    suspend fun updateRoom(
        roomId: String,
        name: String? = null,
        localXInches: Double? = null,
        localYInches: Double? = null,
        localZInches: Double? = null,
        updatePlacement: Boolean = false,
        rotationDegrees: Double? = null,
        sortOrder: Int? = null
    ): Result<MemoryPalaceRoom> = writeMutex.withLock {
        runCatching {
            requireValidId(roomId, "Room ID")
            val existing = dao.getActiveRoomById(roomId)
                ?: throw IllegalArgumentException("Active Room not found.")
            val nextX = if (updatePlacement) localXInches else existing.localX
            val nextY = if (updatePlacement) localYInches else existing.localY
            val nextZ = if (updatePlacement) localZInches else existing.localZ
            val nextRotation = rotationDegrees ?: existing.rotationDegrees
            validatePlanarCoordinates(nextX, nextY)
            validateOptionalFiniteValue(nextZ, "localZInches")
            validateFiniteValue(nextRotation, "rotationDegrees")
            val now = clock()
            val updated = existing.copy(
                name = name?.trim() ?: existing.name,
                localX = nextX,
                localY = nextY,
                localZ = nextZ,
                rotationDegrees = nextRotation,
                sortOrder = sortOrder ?: existing.sortOrder,
                modifiedAt = now
            )
            val rows = dao.updateRoomDetails(
                roomId = updated.id,
                name = updated.name,
                localX = updated.localX,
                localY = updated.localY,
                localZ = updated.localZ,
                rotationDegrees = updated.rotationDegrees,
                sortOrder = updated.sortOrder,
                modifiedAt = updated.modifiedAt
            )
            check(rows > 0) { "Failed to update Room." }
            updated.toDomain()
        }
    }

    /**
     * Attaches, moves, or detaches (floorId = null -> standalone) a Room while preserving its stable ID.
     */
    suspend fun assignRoomToFloor(
        roomId: String,
        floorId: String?
    ): Result<MemoryPalaceRoom> = writeMutex.withLock {
        runCatching {
            requireValidId(roomId, "Room ID")
            val existing = dao.getActiveRoomById(roomId)
                ?: throw IllegalArgumentException("Active Room not found.")
            val validatedFloorId = floorId?.let { targetId ->
                requireValidId(targetId, "Floor ID")
                requireNotNull(dao.getActiveFloorById(targetId)) {
                    "Target parent Floor does not exist or is deleted."
                }
                targetId
            }
            val now = clock()
            val rows = dao.updateRoomFloor(roomId, validatedFloorId, now)
            check(rows > 0) { "Failed to reparent Room." }
            existing.copy(floorId = validatedFloorId, modifiedAt = now).toDomain()
        }
    }

    suspend fun softDeleteRoom(roomId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(roomId, "Room ID")
            dao.softDeleteRoom(roomId, clock()) > 0
        }
    }

    suspend fun restoreRoom(roomId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(roomId, "Room ID")
            dao.restoreRoom(roomId, clock()) > 0
        }
    }

    suspend fun permanentlyDeleteRoom(roomId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            requireValidId(roomId, "Room ID")
            dao.permanentlyDeleteRoom(roomId) > 0
        }
    }

    // -------------------------------------------------------------------------
    // INTERNAL HELPERS & VALIDATION
    // -------------------------------------------------------------------------

    private fun assembleHierarchySnapshot(
        areas: List<MemoryPalaceArea>,
        buildings: List<MemoryPalaceBuilding>,
        floors: List<MemoryPalaceFloor>,
        rooms: List<MemoryPalaceRoom>
    ): MemoryPalaceHierarchySnapshot {
        val roomsByFloorId = rooms.filter { it.floorId != null }.groupBy { it.floorId!! }
        val standaloneRooms = rooms.filter { it.floorId == null }

        val floorNodesByBuildingId = floors
            .filter { it.buildingId != null }
            .groupBy { it.buildingId!! }
            .mapValues { (_, buildingFloors) ->
                buildingFloors.map { floor ->
                    MemoryPalaceFloorNode(
                        floor = floor,
                        rooms = roomsByFloorId[floor.id].orEmpty()
                    )
                }
            }

        val standaloneFloors = floors
            .filter { it.buildingId == null }
            .map { floor ->
                MemoryPalaceFloorNode(
                    floor = floor,
                    rooms = roomsByFloorId[floor.id].orEmpty()
                )
            }

        val buildingNodesByAreaId = buildings
            .filter { it.areaId != null }
            .groupBy { it.areaId!! }
            .mapValues { (_, areaBuildings) ->
                areaBuildings.map { building ->
                    MemoryPalaceBuildingNode(
                        building = building,
                        floors = floorNodesByBuildingId[building.id].orEmpty()
                    )
                }
            }

        val standaloneBuildings = buildings
            .filter { it.areaId == null }
            .map { building ->
                MemoryPalaceBuildingNode(
                    building = building,
                    floors = floorNodesByBuildingId[building.id].orEmpty()
                )
            }

        val areaNodes = areas.map { area ->
            MemoryPalaceAreaNode(
                area = area,
                buildings = buildingNodesByAreaId[area.id].orEmpty()
            )
        }

        return MemoryPalaceHierarchySnapshot(
            areas = areaNodes,
            standaloneBuildings = standaloneBuildings,
            standaloneFloors = standaloneFloors,
            standaloneRooms = standaloneRooms
        )
    }

    private fun requireValidId(id: String, label: String): String {
        val trimmed = id.trim()
        require(trimmed.isNotEmpty()) { "$label must not be blank." }
        return trimmed
    }

    private fun validatePlanarCoordinates(xInches: Double?, yInches: Double?) {
        require((xInches == null) == (yInches == null)) {
            "localXInches and localYInches must both be null (unplaced) or both be provided."
        }
        validateOptionalFiniteValue(xInches, "localXInches")
        validateOptionalFiniteValue(yInches, "localYInches")
    }

    private fun validateOptionalFiniteValue(value: Double?, fieldName: String) {
        if (value != null) {
            validateFiniteValue(value, fieldName)
        }
    }

    private fun validateFiniteValue(value: Double, fieldName: String) {
        require(value.isFinite()) { "$fieldName must be a finite number." }
    }
}
