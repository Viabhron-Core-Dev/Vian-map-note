package com.example.data.memorypalace

import com.example.data.db.MemoryPalaceBlueprintDao
import com.example.data.db.MemoryPalaceBlueprintEntity
import com.example.data.db.MemoryPalaceDao
import com.example.data.db.MemoryPalaceFurnitureCellEntity
import com.example.data.db.MemoryPalaceFurnitureEntity
import com.example.data.db.MemoryPalaceOpeningEntity
import com.example.data.db.MemoryPalaceRoomEntity
import com.example.data.db.MemoryPalaceSpatialLinkEntity
import com.example.data.db.MemoryPalaceWallEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Local-first repository for Memory Palace Phase 2 Room Blueprints, Walls, and Openings.
 *
 * Enforces:
 * - Room-scoped data isolation and active ancestor visibility checks.
 * - Full geometry validation via [MemoryPalaceBlueprintGeometry] before every write.
 * - Explicit confirmation requirement before deleting any wall with attached openings
 *   (backed by SQLite ON DELETE RESTRICT + explicit Room @Transaction cleanup).
 * - Atomic multi-table persistence for room+blueprint creation, wall+opening deletion,
 *   and validated Undo/Redo snapshot restoration.
 */
class MemoryPalaceBlueprintRepository(
    private val memoryPalaceDao: MemoryPalaceDao,
    private val blueprintDao: MemoryPalaceBlueprintDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    private val writeMutex = Mutex()

    // -------------------------------------------------------------------------
    // OBSERVERS & READS
    // -------------------------------------------------------------------------

    fun observeRoomBlueprintSummaries(): Flow<List<RoomBlueprintSummary>> =
        blueprintDao.observeActiveRoomBlueprintSummaries().map { rows ->
            rows.map { it.toSummary() }
        }

    suspend fun getRoomBlueprintSummariesOnce(): List<RoomBlueprintSummary> =
        blueprintDao.getActiveRoomBlueprintSummariesOnce().map { it.toSummary() }

    fun observeBlueprint(roomId: String): Flow<RoomBlueprint?> {
        val furnitureFlow = combine(
            blueprintDao.observeFurnitureForRoom(roomId),
            blueprintDao.observeFurnitureCellsForRoom(roomId)
        ) { items, cells ->
            buildDomainFurniture(items, cells)
        }
        return combine(
            memoryPalaceDao.observeActiveRooms(),
            blueprintDao.observeBlueprintByRoomId(roomId),
            blueprintDao.observeWallsForRoom(roomId),
            blueprintDao.observeOpeningsForRoom(roomId),
            furnitureFlow
        ) { activeRooms, bpEntity, wallEntities, openingEntities, furnitureItems ->
            val room = activeRooms.firstOrNull { it.id == roomId } ?: return@combine null
            val blueprint = bpEntity ?: return@combine null
            RoomBlueprint(
                roomId = room.id,
                roomName = room.name,
                dimensions = BlueprintRoomDimensions(
                    widthGridUnits = blueprint.widthGridUnits,
                    heightGridUnits = blueprint.heightGridUnits
                ),
                walls = wallEntities.map { it.toDomain() },
                openings = openingEntities.map { it.toDomain() },
                createdAt = blueprint.createdAt,
                modifiedAt = blueprint.modifiedAt,
                furniture = furnitureItems,
                verticalConfig = blueprint.toVerticalConfig()
            )
        }
    }

    suspend fun loadBlueprint(roomId: String): Result<RoomBlueprint> = runCatching {
        val validRoomId = requireValidId(roomId, "Room ID")
        val room = memoryPalaceDao.getActiveRoomById(validRoomId)
            ?: throw BlueprintValidationException(
                BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                "Active Room not found."
            )
        val bp = blueprintDao.getBlueprintByRoomId(validRoomId)
            ?: throw BlueprintValidationException(
                BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                "Blueprint has not been initialized for this Room."
            )
        val walls = blueprintDao.getWallsForRoomOnce(validRoomId).map { it.toDomain() }
        val openings = blueprintDao.getOpeningsForRoomOnce(validRoomId).map { it.toDomain() }
        val furniture = loadFurnitureOnce(validRoomId)
        RoomBlueprint(
            roomId = room.id,
            roomName = room.name,
            dimensions = BlueprintRoomDimensions(bp.widthGridUnits, bp.heightGridUnits),
            walls = walls,
            openings = openings,
            createdAt = bp.createdAt,
            modifiedAt = bp.modifiedAt,
            furniture = furniture,
            verticalConfig = bp.toVerticalConfig()
        )
    }

    // -------------------------------------------------------------------------
    // ROOM + BLUEPRINT CREATION & DIMENSION UPDATES
    // -------------------------------------------------------------------------

    /**
     * Atomically creates a new Phase 1 Room and its Phase 2 Blueprint record.
     */
    suspend fun createRoomWithBlueprint(
        name: String,
        widthGridUnits: Int = BlueprintCoordinateConvention.DEFAULT_ROOM_WIDTH_GRID_UNITS,
        heightGridUnits: Int = BlueprintCoordinateConvention.DEFAULT_ROOM_HEIGHT_GRID_UNITS,
        floorId: String? = null
    ): Result<RoomBlueprint> = writeMutex.withLock {
        runCatching {
            val trimmedName = name.trim()
            require(trimmedName.isNotEmpty()) { "Room name must not be blank." }
            requireValidResult(MemoryPalaceBlueprintGeometry.validateDimensions(widthGridUnits, heightGridUnits))

            val parentFloorId = floorId?.let { id ->
                val validId = requireValidId(id, "Floor ID")
                requireNotNull(memoryPalaceDao.getActiveFloorById(validId)) {
                    "Target parent Floor does not exist or is deleted."
                }
                validId
            }

            val now = clock()
            val roomId = requireValidId(idGenerator(), "Room ID")
            val sortOrder = if (parentFloorId != null) {
                memoryPalaceDao.getMaxRoomSortOrderInFloor(parentFloorId) + 1
            } else {
                memoryPalaceDao.getMaxStandaloneRoomSortOrder() + 1
            }

            val roomEntity = MemoryPalaceRoomEntity(
                id = roomId,
                floorId = parentFloorId,
                name = trimmedName,
                sortOrder = sortOrder,
                isDeleted = false,
                deletedAt = null,
                createdAt = now,
                modifiedAt = now
            )
            val blueprintEntity = MemoryPalaceBlueprintEntity(
                roomId = roomId,
                widthGridUnits = widthGridUnits,
                heightGridUnits = heightGridUnits,
                createdAt = now,
                modifiedAt = now
            )
            blueprintDao.createRoomAndBlueprintTransaction(roomEntity, blueprintEntity)

            RoomBlueprint(
                roomId = roomId,
                roomName = trimmedName,
                dimensions = BlueprintRoomDimensions(widthGridUnits, heightGridUnits),
                walls = emptyList(),
                openings = emptyList(),
                createdAt = now,
                modifiedAt = now
            )
        }
    }

    /**
     * Loads the blueprint for an existing active Room, or initializes one with default dimensions
     * if the Room existed from Phase 1 without a blueprint yet.
     */
    suspend fun ensureBlueprintForRoom(
        roomId: String,
        defaultWidthGridUnits: Int = BlueprintCoordinateConvention.DEFAULT_ROOM_WIDTH_GRID_UNITS,
        defaultHeightGridUnits: Int = BlueprintCoordinateConvention.DEFAULT_ROOM_HEIGHT_GRID_UNITS
    ): Result<RoomBlueprint> = writeMutex.withLock {
        runCatching {
            val validRoomId = requireValidId(roomId, "Room ID")
            val room = memoryPalaceDao.getActiveRoomById(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )

            val existingBp = blueprintDao.getBlueprintByRoomId(validRoomId)
            val bp = if (existingBp != null) {
                existingBp
            } else {
                requireValidResult(
                    MemoryPalaceBlueprintGeometry.validateDimensions(defaultWidthGridUnits, defaultHeightGridUnits)
                )
                val now = clock()
                val created = MemoryPalaceBlueprintEntity(
                    roomId = validRoomId,
                    widthGridUnits = defaultWidthGridUnits,
                    heightGridUnits = defaultHeightGridUnits,
                    createdAt = now,
                    modifiedAt = now
                )
                blueprintDao.upsertBlueprint(created)
                created
            }

            val walls = blueprintDao.getWallsForRoomOnce(validRoomId).map { it.toDomain() }
            val openings = blueprintDao.getOpeningsForRoomOnce(validRoomId).map { it.toDomain() }
            val furniture = loadFurnitureOnce(validRoomId)
            RoomBlueprint(
                roomId = room.id,
                roomName = room.name,
                dimensions = BlueprintRoomDimensions(bp.widthGridUnits, bp.heightGridUnits),
                walls = walls,
                openings = openings,
                createdAt = bp.createdAt,
                modifiedAt = bp.modifiedAt,
                furniture = furniture,
                verticalConfig = bp.toVerticalConfig()
            )
        }
    }

    suspend fun updateDimensions(
        roomId: String,
        widthGridUnits: Int,
        heightGridUnits: Int
    ): Result<RoomBlueprint> = writeMutex.withLock {
        runCatching {
            val validRoomId = requireValidId(roomId, "Room ID")
            val room = memoryPalaceDao.getActiveRoomById(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val bp = blueprintDao.getBlueprintByRoomId(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Blueprint not found for this Room."
                )
            val walls = blueprintDao.getWallsForRoomOnce(validRoomId).map { it.toDomain() }
            val openings = blueprintDao.getOpeningsForRoomOnce(validRoomId).map { it.toDomain() }
            val furniture = loadFurnitureOnce(validRoomId)

            requireValidResult(
                MemoryPalaceBlueprintGeometry.validateDimensionChange(
                    newWidthGridUnits = widthGridUnits,
                    newHeightGridUnits = heightGridUnits,
                    existingWalls = walls,
                    existingOpenings = openings,
                    existingFurniture = furniture
                )
            )

            val now = clock()
            val updatedRows = blueprintDao.updateBlueprintDimensions(
                roomId = validRoomId,
                widthGridUnits = widthGridUnits,
                heightGridUnits = heightGridUnits,
                modifiedAt = now
            )
            check(updatedRows > 0) { "Failed to update Room Blueprint dimensions." }

            RoomBlueprint(
                roomId = room.id,
                roomName = room.name,
                dimensions = BlueprintRoomDimensions(widthGridUnits, heightGridUnits),
                walls = walls,
                openings = openings,
                createdAt = bp.createdAt,
                modifiedAt = now,
                furniture = furniture,
                verticalConfig = bp.toVerticalConfig()
            )
        }
    }

    // -------------------------------------------------------------------------
    // WALL CRUD
    // -------------------------------------------------------------------------

    suspend fun addWall(
        roomId: String,
        start: BlueprintGridPoint,
        end: BlueprintGridPoint,
        thicknessInches: Double = BlueprintCoordinateConvention.DEFAULT_WALL_THICKNESS_INCHES
    ): Result<BlueprintWall> = writeMutex.withLock {
        runCatching {
            val validRoomId = requireValidId(roomId, "Room ID")
            memoryPalaceDao.getActiveRoomById(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val bp = blueprintDao.getBlueprintByRoomId(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Blueprint not found for this Room."
                )
            val dimensions = BlueprintRoomDimensions(bp.widthGridUnits, bp.heightGridUnits)
            val existingWalls = blueprintDao.getWallsForRoomOnce(validRoomId).map { it.toDomain() }
            val existingFurniture = loadFurnitureOnce(validRoomId)

            requireValidResult(
                MemoryPalaceBlueprintGeometry.validateWall(
                    start = start,
                    end = end,
                    thicknessInches = thicknessInches,
                    dimensions = dimensions,
                    existingWalls = existingWalls,
                    existingFurniture = existingFurniture
                )
            )

            val now = clock()
            val wallId = requireValidId(idGenerator(), "Wall ID")
            val sortOrder = blueprintDao.getMaxWallSortOrder(validRoomId) + 1
            val entity = MemoryPalaceWallEntity(
                id = wallId,
                roomId = validRoomId,
                startGridX = start.x,
                startGridY = start.y,
                endGridX = end.x,
                endGridY = end.y,
                thicknessInches = thicknessInches,
                sortOrder = sortOrder,
                createdAt = now,
                modifiedAt = now
            )
            blueprintDao.upsertWallAndTouchBlueprintTransaction(entity, now)
            entity.toDomain()
        }
    }

    suspend fun updateWall(
        wallId: String,
        start: BlueprintGridPoint,
        end: BlueprintGridPoint,
        thicknessInches: Double? = null
    ): Result<BlueprintWall> = writeMutex.withLock {
        runCatching {
            val validWallId = requireValidId(wallId, "Wall ID")
            val existingEntity = blueprintDao.getWallById(validWallId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.WALL_NOT_FOUND,
                    "Wall not found."
                )
            memoryPalaceDao.getActiveRoomById(existingEntity.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val bp = blueprintDao.getBlueprintByRoomId(existingEntity.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Blueprint not found for this Room."
                )
            val dimensions = BlueprintRoomDimensions(bp.widthGridUnits, bp.heightGridUnits)
            val roomWalls = blueprintDao.getWallsForRoomOnce(existingEntity.roomId).map { it.toDomain() }
            val attachedOpenings = blueprintDao.getOpeningsForWallOnce(validWallId).map { it.toDomain() }
            val existingFurniture = loadFurnitureOnce(existingEntity.roomId)
            val nextThickness = thicknessInches ?: existingEntity.thicknessInches

            requireValidResult(
                MemoryPalaceBlueprintGeometry.validateWall(
                    start = start,
                    end = end,
                    thicknessInches = nextThickness,
                    dimensions = dimensions,
                    existingWalls = roomWalls,
                    ignoreWallId = validWallId,
                    existingOpeningsOnWall = attachedOpenings,
                    existingFurniture = existingFurniture
                )
            )

            val now = clock()
            val updatedRows = blueprintDao.updateWallAndTouchBlueprintTransaction(
                wallId = validWallId,
                roomId = existingEntity.roomId,
                startGridX = start.x,
                startGridY = start.y,
                endGridX = end.x,
                endGridY = end.y,
                thicknessInches = nextThickness,
                modifiedAt = now
            )
            check(updatedRows > 0) { "Failed to update Wall." }

            existingEntity.copy(
                startGridX = start.x,
                startGridY = start.y,
                endGridX = end.x,
                endGridY = end.y,
                thicknessInches = nextThickness,
                modifiedAt = now
            ).toDomain()
        }
    }

    /**
     * Deletes a wall segment without affecting connected sibling walls.
     *
     * If the wall contains doors or windows, [confirmDeleteOpenings] MUST be true;
     * otherwise fails with [BlueprintValidationErrorCode.WALL_HAS_OPENINGS_CONFIRM_REQUIRED]
     * and leaves both the wall and its openings untouched.
     */
    suspend fun deleteWall(
        wallId: String,
        confirmDeleteOpenings: Boolean = false
    ): Result<WallDeleteOutcome> = writeMutex.withLock {
        runCatching {
            val validWallId = requireValidId(wallId, "Wall ID")
            val existingWall = blueprintDao.getWallById(validWallId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.WALL_NOT_FOUND,
                    "Wall not found."
                )
            memoryPalaceDao.getActiveRoomById(existingWall.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val attachedOpenings = blueprintDao.getOpeningsForWallOnce(validWallId)
            if (attachedOpenings.isNotEmpty() && !confirmDeleteOpenings) {
                throw BlueprintValidationException(
                    BlueprintValidationErrorCode.WALL_HAS_OPENINGS_CONFIRM_REQUIRED,
                    "This wall has ${attachedOpenings.size} opening(s) attached. Explicit confirmation is required to delete both the wall and its openings."
                )
            }

            val now = clock()
            val deletedWalls = blueprintDao.deleteWallAndOpeningsTransaction(
                wallId = validWallId,
                roomId = existingWall.roomId,
                modifiedAt = now
            )
            check(deletedWalls > 0) { "Failed to delete Wall." }

            blueprintDao.deleteSpatialLinksForElement(existingWall.roomId, SpatialElementType.WALL.storageKey, validWallId)
            for (opening in attachedOpenings) {
                blueprintDao.deleteSpatialLinksForElement(existingWall.roomId, SpatialElementType.OPENING.storageKey, opening.id)
            }

            WallDeleteOutcome(
                deletedWallId = validWallId,
                deletedOpeningCount = attachedOpenings.size
            )
        }
    }

    // -------------------------------------------------------------------------
    // OPENING CRUD (DOORS & WINDOWS)
    // -------------------------------------------------------------------------

    suspend fun addOpening(
        wallId: String,
        type: BlueprintOpeningType,
        offsetInches: Int,
        widthInches: Int = type.defaultWidthInches
    ): Result<BlueprintWallOpening> = writeMutex.withLock {
        runCatching {
            val validWallId = requireValidId(wallId, "Wall ID")
            val wall = blueprintDao.getWallById(validWallId)?.toDomain()
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.WALL_NOT_FOUND,
                    "Target wall not found."
                )
            memoryPalaceDao.getActiveRoomById(wall.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val existingOpenings = blueprintDao.getOpeningsForWallOnce(validWallId).map { it.toDomain() }

            requireValidResult(
                MemoryPalaceBlueprintGeometry.validateOpening(
                    wall = wall,
                    openingType = type,
                    offsetInches = offsetInches,
                    widthInches = widthInches,
                    existingOpeningsOnWall = existingOpenings
                )
            )

            val now = clock()
            val openingId = requireValidId(idGenerator(), "Opening ID")
            val sortOrder = blueprintDao.getMaxOpeningSortOrder(validWallId) + 1
            val entity = MemoryPalaceOpeningEntity(
                id = openingId,
                wallId = validWallId,
                openingType = type.storageKey,
                offsetInches = offsetInches,
                widthInches = widthInches,
                sortOrder = sortOrder,
                createdAt = now,
                modifiedAt = now
            )
            blueprintDao.upsertOpeningAndTouchBlueprintTransaction(entity, wall.roomId, now)
            entity.toDomain()
        }
    }

    suspend fun updateOpening(
        openingId: String,
        type: BlueprintOpeningType? = null,
        offsetInches: Int,
        widthInches: Int
    ): Result<BlueprintWallOpening> = writeMutex.withLock {
        runCatching {
            val validOpeningId = requireValidId(openingId, "Opening ID")
            val existingEntity = blueprintDao.getOpeningById(validOpeningId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.OPENING_NOT_FOUND,
                    "Opening not found."
                )
            val wall = blueprintDao.getWallById(existingEntity.wallId)?.toDomain()
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.WALL_NOT_FOUND,
                    "Owning wall not found."
                )
            memoryPalaceDao.getActiveRoomById(wall.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val nextType = type ?: BlueprintOpeningType.fromStorageKey(existingEntity.openingType)
            if (BlueprintOpeningType.fromStorageKey(existingEntity.openingType) == BlueprintOpeningType.DOOR &&
                nextType != BlueprintOpeningType.DOOR &&
                blueprintDao.countDoorConnectionsForOpening(validOpeningId) > 0
            ) {
                throw IllegalStateException(
                    "Disconnect this door before changing it to a window."
                )
            }
            val siblingOpenings = blueprintDao.getOpeningsForWallOnce(wall.id).map { it.toDomain() }

            requireValidResult(
                MemoryPalaceBlueprintGeometry.validateOpening(
                    wall = wall,
                    openingType = nextType,
                    offsetInches = offsetInches,
                    widthInches = widthInches,
                    existingOpeningsOnWall = siblingOpenings,
                    ignoreOpeningId = validOpeningId
                )
            )

            val now = clock()
            val updatedRows = blueprintDao.updateOpeningAndTouchBlueprintTransaction(
                openingId = validOpeningId,
                roomId = wall.roomId,
                openingType = nextType.storageKey,
                offsetInches = offsetInches,
                widthInches = widthInches,
                modifiedAt = now
            )
            check(updatedRows > 0) { "Failed to update Opening." }

            existingEntity.copy(
                openingType = nextType.storageKey,
                offsetInches = offsetInches,
                widthInches = widthInches,
                modifiedAt = now
            ).toDomain()
        }
    }

    suspend fun deleteOpening(openingId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            val validOpeningId = requireValidId(openingId, "Opening ID")
            val existingEntity = blueprintDao.getOpeningById(validOpeningId) ?: return@runCatching false
            val wall = blueprintDao.getWallById(existingEntity.wallId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.WALL_NOT_FOUND,
                    "Owning wall not found."
                )
            memoryPalaceDao.getActiveRoomById(wall.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val deleted = blueprintDao.deleteOpeningAndTouchBlueprintTransaction(
                openingId = validOpeningId,
                roomId = wall.roomId,
                modifiedAt = clock()
            ) > 0
            if (deleted) {
                blueprintDao.deleteSpatialLinksForElement(wall.roomId, SpatialElementType.OPENING.storageKey, validOpeningId)
            }
            deleted
        }
    }

    // -------------------------------------------------------------------------
    // FURNITURE CRUD (STAGE 3C)
    // -------------------------------------------------------------------------

    suspend fun addFurniture(
        roomId: String,
        category: BlueprintFurnitureCategory,
        cells: List<BlueprintGridPoint>
    ): Result<BlueprintFurnitureItem> = writeMutex.withLock {
        runCatching {
            val validRoomId = requireValidId(roomId, "Room ID")
            memoryPalaceDao.getActiveRoomById(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val bp = blueprintDao.getBlueprintByRoomId(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Blueprint not found for this Room."
                )
            val dimensions = BlueprintRoomDimensions(bp.widthGridUnits, bp.heightGridUnits)
            val existingWalls = blueprintDao.getWallsForRoomOnce(validRoomId).map { it.toDomain() }
            val existingFurniture = loadFurnitureOnce(validRoomId)

            requireValidResult(
                MemoryPalaceBlueprintGeometry.validateFurniture(
                    category = category,
                    cells = cells,
                    dimensions = dimensions,
                    existingWalls = existingWalls,
                    existingFurniture = existingFurniture
                )
            )

            val now = clock()
            val furnitureId = requireValidId(idGenerator(), "Furniture ID")
            val sortOrder = blueprintDao.getMaxFurnitureSortOrder(validRoomId) + 1
            val item = BlueprintFurnitureItem(
                id = furnitureId,
                roomId = validRoomId,
                category = category,
                cells = MemoryPalaceBlueprintGeometry.normalizeFurnitureCells(cells),
                sortOrder = sortOrder,
                createdAt = now,
                modifiedAt = now
            )
            blueprintDao.insertFurnitureWithCellsTransaction(
                item = item.toFurnitureEntity(),
                cells = item.toCellEntities(),
                modifiedAt = now
            )
            item
        }
    }

    suspend fun updateFurnitureFootprint(
        furnitureId: String,
        cells: List<BlueprintGridPoint>
    ): Result<BlueprintFurnitureItem> = writeMutex.withLock {
        runCatching {
            val validFurnitureId = requireValidId(furnitureId, "Furniture ID")
            val existingEntity = blueprintDao.getFurnitureById(validFurnitureId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.FURNITURE_NOT_FOUND,
                    "Furniture item not found."
                )
            memoryPalaceDao.getActiveRoomById(existingEntity.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val bp = blueprintDao.getBlueprintByRoomId(existingEntity.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Blueprint not found for this Room."
                )
            val category = BlueprintFurnitureCategory.fromStorageKey(existingEntity.category)
            val dimensions = BlueprintRoomDimensions(bp.widthGridUnits, bp.heightGridUnits)
            val existingWalls = blueprintDao.getWallsForRoomOnce(existingEntity.roomId).map { it.toDomain() }
            val existingFurniture = loadFurnitureOnce(existingEntity.roomId)

            requireValidResult(
                MemoryPalaceBlueprintGeometry.validateFurniture(
                    category = category,
                    cells = cells,
                    dimensions = dimensions,
                    existingWalls = existingWalls,
                    existingFurniture = existingFurniture,
                    ignoreFurnitureId = validFurnitureId
                )
            )

            val now = clock()
            val updatedItem = BlueprintFurnitureItem(
                id = existingEntity.id,
                roomId = existingEntity.roomId,
                category = category,
                cells = MemoryPalaceBlueprintGeometry.normalizeFurnitureCells(cells),
                sortOrder = existingEntity.sortOrder,
                createdAt = existingEntity.createdAt,
                modifiedAt = now
            )
            blueprintDao.replaceFurnitureCellsTransaction(
                furnitureId = existingEntity.id,
                roomId = existingEntity.roomId,
                newCells = updatedItem.toCellEntities(),
                modifiedAt = now
            )
            updatedItem
        }
    }

    suspend fun deleteFurniture(furnitureId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            val validFurnitureId = requireValidId(furnitureId, "Furniture ID")
            val existingEntity = blueprintDao.getFurnitureById(validFurnitureId) ?: return@runCatching false
            memoryPalaceDao.getActiveRoomById(existingEntity.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val deleted = blueprintDao.deleteFurnitureAndTouchBlueprintTransaction(
                furnitureId = validFurnitureId,
                roomId = existingEntity.roomId,
                modifiedAt = clock()
            ) > 0
            if (deleted) {
                blueprintDao.deleteSpatialLinksForElement(existingEntity.roomId, SpatialElementType.FURNITURE.storageKey, validFurnitureId)
            }
            deleted
        }
    }

    // -------------------------------------------------------------------------
    // ATOMIC SNAPSHOT RESTORATION (SAFE UNDO / REDO)
    // -------------------------------------------------------------------------

    /**
     * Validates a complete [RoomBlueprint] snapshot and persists it atomically inside a
     * Room transaction so Undo/Redo transitions never leave partial or invalid geometry.
     */
    suspend fun restoreBlueprintSnapshot(snapshot: RoomBlueprint): Result<RoomBlueprint> = writeMutex.withLock {
        runCatching {
            val validRoomId = requireValidId(snapshot.roomId, "Room ID")
            val activeRoom = memoryPalaceDao.getActiveRoomById(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            requireValidResult(
                MemoryPalaceBlueprintGeometry.validateDimensions(
                    snapshot.dimensions.widthGridUnits,
                    snapshot.dimensions.heightGridUnits
                )
            )

            val validatedWalls = mutableListOf<BlueprintWall>()
            for (wall in snapshot.walls) {
                require(wall.roomId == validRoomId) { "Wall ${wall.id} does not belong to room $validRoomId." }
                requireValidResult(
                    MemoryPalaceBlueprintGeometry.validateWall(
                        start = wall.start,
                        end = wall.end,
                        thicknessInches = wall.thicknessInches,
                        dimensions = snapshot.dimensions,
                        existingWalls = validatedWalls
                    )
                )
                validatedWalls.add(wall)
            }

            val wallsById = validatedWalls.associateBy { it.id }
            val validatedOpeningsByWall = mutableMapOf<String, MutableList<BlueprintWallOpening>>()
            for (opening in snapshot.openings) {
                val ownerWall = wallsById[opening.wallId]
                    ?: throw BlueprintValidationException(
                        BlueprintValidationErrorCode.WALL_NOT_FOUND,
                        "Snapshot opening references missing wall ${opening.wallId}."
                    )
                val existingForWall = validatedOpeningsByWall.getOrPut(ownerWall.id) { mutableListOf() }
                requireValidResult(
                    MemoryPalaceBlueprintGeometry.validateOpening(
                        wall = ownerWall,
                        openingType = opening.type,
                        offsetInches = opening.offsetInches,
                        widthInches = opening.widthInches,
                        existingOpeningsOnWall = existingForWall
                    )
                )
                existingForWall.add(opening)
            }

            val validatedFurniture = mutableListOf<BlueprintFurnitureItem>()
            for (item in snapshot.furniture) {
                require(item.roomId == validRoomId) { "Furniture ${item.id} does not belong to room $validRoomId." }
                requireValidResult(
                    MemoryPalaceBlueprintGeometry.validateFurniture(
                        category = item.category,
                        cells = item.cells,
                        dimensions = snapshot.dimensions,
                        existingWalls = validatedWalls,
                        existingFurniture = validatedFurniture
                    )
                )
                validatedFurniture.add(
                    item.copy(cells = MemoryPalaceBlueprintGeometry.normalizeFurnitureCells(item.cells))
                )
            }

            val now = clock()
            val updatedSnapshot = snapshot.copy(
                roomName = activeRoom.name,
                modifiedAt = now,
                furniture = validatedFurniture
            )
            blueprintDao.replaceBlueprintStateTransaction(
                blueprint = updatedSnapshot.toBlueprintEntity(),
                walls = updatedSnapshot.walls.map { it.toEntity() },
                openings = updatedSnapshot.openings.map { it.toEntity() },
                furniture = validatedFurniture.map { it.toFurnitureEntity() },
                furnitureCells = validatedFurniture.flatMap { it.toCellEntities() }
            )
            updatedSnapshot
        }
    }

    // -------------------------------------------------------------------------
    // v11: ROOM CEILING/ROOF, ELEMENT HEIGHTS/INFO & SPATIAL LINKS
    // -------------------------------------------------------------------------

    suspend fun updateRoomVerticalAndInfo(
        roomId: String,
        config: RoomVerticalConfig
    ): Result<RoomVerticalConfig> = writeMutex.withLock {
        runCatching {
            val validRoomId = requireValidId(roomId, "Room ID")
            memoryPalaceDao.getActiveRoomById(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            require(MemoryPalaceBlueprintGeometry.isValidOptionalHeightInches(config.wallHeightInches)) {
                "Wall height must be between 1 and 600 inches (or empty for unknown)."
            }
            require(MemoryPalaceBlueprintGeometry.isValidOptionalHeightInches(config.ceilingHeightInches)) {
                "Ceiling height must be between 1 and 600 inches (or empty for unknown)."
            }
            require(MemoryPalaceBlueprintGeometry.isValidOptionalHeightInches(config.roofPeakHeightInches)) {
                "Roof peak height must be between 1 and 600 inches (or empty for unknown)."
            }
            if (config.ceilingRoofType == CeilingRoofType.ROOF_SLOPED &&
                config.roofPeakHeightInches != null &&
                config.ceilingHeightInches != null
            ) {
                require(config.roofPeakHeightInches >= config.ceilingHeightInches) {
                    "Roof peak height must be at least the eave/ceiling height."
                }
            }
            val now = clock()
            val normalized = config.copy(description = config.description.trim())
            val updated = blueprintDao.updateBlueprintVerticalAndInfo(
                roomId = validRoomId,
                wallHeightInches = normalized.wallHeightInches,
                wallHeightIsEstimated = normalized.wallHeightInches != null && normalized.wallHeightIsEstimated,
                ceilingRoofType = normalized.ceilingRoofType.storageKey,
                ceilingHeightInches = normalized.ceilingHeightInches,
                ceilingHeightIsEstimated = normalized.ceilingHeightInches != null && normalized.ceilingHeightIsEstimated,
                roofPeakHeightInches = normalized.roofPeakHeightInches,
                roofPeakHeightIsEstimated = normalized.roofPeakHeightInches != null && normalized.roofPeakHeightIsEstimated,
                description = normalized.description,
                modifiedAt = now
            )
            check(updated > 0) { "Room blueprint not found." }
            normalized
        }
    }

    suspend fun updateWallInfo(
        wallId: String,
        heightInches: Double?,
        heightIsEstimated: Boolean,
        material: String,
        description: String
    ): Result<BlueprintWall> = writeMutex.withLock {
        runCatching {
            val validWallId = requireValidId(wallId, "Wall ID")
            val existing = blueprintDao.getWallById(validWallId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.WALL_NOT_FOUND,
                    "Wall not found."
                )
            memoryPalaceDao.getActiveRoomById(existing.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            require(MemoryPalaceBlueprintGeometry.isValidOptionalHeightInches(heightInches)) {
                "Wall height must be between 1 and 600 inches (or empty for unknown)."
            }
            val now = clock()
            val cleanMat = material.trim()
            val cleanDesc = description.trim()
            val cleanEst = heightInches != null && heightIsEstimated
            val updated = blueprintDao.updateWallInfo(
                wallId = validWallId,
                heightInches = heightInches,
                heightIsEstimated = cleanEst,
                material = cleanMat,
                description = cleanDesc,
                modifiedAt = now
            )
            check(updated > 0) { "Failed to update wall info." }
            blueprintDao.touchBlueprintModifiedAt(existing.roomId, now)
            existing.copy(
                heightInches = heightInches,
                heightIsEstimated = cleanEst,
                material = cleanMat,
                description = cleanDesc,
                modifiedAt = now
            ).toDomain()
        }
    }

    suspend fun updateOpeningInfo(
        openingId: String,
        heightInches: Double?,
        sillHeightInches: Double?,
        headHeightInches: Double?,
        heightIsEstimated: Boolean,
        propertiesText: String
    ): Result<BlueprintWallOpening> = writeMutex.withLock {
        runCatching {
            val validOpeningId = requireValidId(openingId, "Opening ID")
            val existing = blueprintDao.getOpeningById(validOpeningId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.OPENING_NOT_FOUND,
                    "Opening not found."
                )
            val wall = blueprintDao.getWallById(existing.wallId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.WALL_NOT_FOUND,
                    "Owning wall not found."
                )
            memoryPalaceDao.getActiveRoomById(wall.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            require(MemoryPalaceBlueprintGeometry.isValidOptionalHeightInches(heightInches)) {
                "Opening height must be between 1 and 600 inches (or empty for unknown)."
            }
            if (sillHeightInches != null) {
                require(
                    sillHeightInches.isFinite() &&
                        sillHeightInches >= 0.0 &&
                        sillHeightInches <= BlueprintCoordinateConvention.MAX_VERTICAL_HEIGHT_INCHES
                ) {
                    "Sill height must be between 0 and 600 inches (or empty for unknown)."
                }
            }
            require(MemoryPalaceBlueprintGeometry.isValidOptionalHeightInches(headHeightInches)) {
                "Head height must be between 1 and 600 inches (or empty for unknown)."
            }

            // Reconcile consistent sill / height / head when partial fields are provided.
            var resolvedSill = sillHeightInches
            var resolvedHeight = heightInches
            var resolvedHead = headHeightInches
            if (existing.openingType == BlueprintOpeningType.DOOR.storageKey && resolvedSill == null &&
                (resolvedHeight != null || resolvedHead != null)
            ) {
                resolvedSill = 0.0
            }
            if (resolvedSill != null && resolvedHeight != null && resolvedHead == null) {
                resolvedHead = resolvedSill + resolvedHeight
            } else if (resolvedSill != null && resolvedHead != null && resolvedHeight == null) {
                require(resolvedHead > resolvedSill) { "Head height must be greater than sill height." }
                resolvedHeight = resolvedHead - resolvedSill
            } else if (resolvedHead != null && resolvedHeight != null && resolvedSill == null) {
                require(resolvedHead >= resolvedHeight) { "Head height must be at least the opening height." }
                resolvedSill = resolvedHead - resolvedHeight
            }
            if (resolvedSill != null && resolvedHead != null) {
                require(resolvedHead > resolvedSill) { "Head height must be greater than sill height." }
            }

            val now = clock()
            val cleanProps = propertiesText.trim()
            val cleanEst = (resolvedHeight != null || resolvedSill != null || resolvedHead != null) && heightIsEstimated
            val updated = blueprintDao.updateOpeningInfo(
                openingId = validOpeningId,
                heightInches = resolvedHeight,
                sillHeightInches = resolvedSill,
                headHeightInches = resolvedHead,
                heightIsEstimated = cleanEst,
                propertiesText = cleanProps,
                modifiedAt = now
            )
            check(updated > 0) { "Failed to update opening info." }
            blueprintDao.touchBlueprintModifiedAt(wall.roomId, now)
            existing.copy(
                heightInches = resolvedHeight,
                sillHeightInches = resolvedSill,
                headHeightInches = resolvedHead,
                heightIsEstimated = cleanEst,
                propertiesText = cleanProps,
                modifiedAt = now
            ).toDomain()
        }
    }

    suspend fun updateFurnitureInfo(
        furnitureId: String,
        heightInches: Double?,
        heightIsEstimated: Boolean,
        label: String,
        propertiesText: String
    ): Result<BlueprintFurnitureItem> = writeMutex.withLock {
        runCatching {
            val validId = requireValidId(furnitureId, "Furniture ID")
            val existing = blueprintDao.getFurnitureById(validId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.FURNITURE_NOT_FOUND,
                    "Furniture item not found."
                )
            memoryPalaceDao.getActiveRoomById(existing.roomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            require(MemoryPalaceBlueprintGeometry.isValidOptionalHeightInches(heightInches)) {
                "Furniture height must be between 1 and 600 inches (or empty for unknown)."
            }
            val now = clock()
            val cleanLabel = label.trim()
            val cleanProps = propertiesText.trim()
            val cleanEst = heightInches != null && heightIsEstimated
            val updated = blueprintDao.updateFurnitureInfo(
                furnitureId = validId,
                heightInches = heightInches,
                heightIsEstimated = cleanEst,
                label = cleanLabel,
                propertiesText = cleanProps,
                modifiedAt = now
            )
            check(updated > 0) { "Failed to update furniture info." }
            blueprintDao.touchBlueprintModifiedAt(existing.roomId, now)
            val cells = blueprintDao.getFurnitureCellsForItemOnce(validId)
            existing.copy(
                heightInches = heightInches,
                heightIsEstimated = cleanEst,
                label = cleanLabel,
                propertiesText = cleanProps,
                modifiedAt = now
            ).toDomain(cells)
        }
    }

    fun observeSpatialLinksForRoom(roomId: String): Flow<List<SpatialElementLink>> =
        blueprintDao.observeSpatialLinksForRoom(roomId).map { list -> list.map { it.toDomain() } }

    fun observeAllActiveSpatialLinks(): Flow<List<SpatialElementLink>> =
        blueprintDao.observeAllActiveSpatialLinks().map { list -> list.map { it.toDomain() } }

    suspend fun getSpatialLinksForRoomOnce(roomId: String): List<SpatialElementLink> =
        blueprintDao.getSpatialLinksForRoomOnce(roomId).map { it.toDomain() }

    suspend fun getSpatialLinksForElementOnce(
        roomId: String,
        elementType: SpatialElementType,
        elementId: String
    ): List<SpatialElementLink> = blueprintDao.getSpatialLinksForElementOnce(
        roomId = roomId,
        elementType = elementType.storageKey,
        elementId = elementId
    ).map { it.toDomain() }

    suspend fun linkElementToTarget(
        roomId: String,
        elementType: SpatialElementType,
        elementId: String,
        linkType: SpatialLinkType,
        targetId: String
    ): Result<SpatialElementLink> = writeMutex.withLock {
        runCatching {
            val validRoomId = requireValidId(roomId, "Room ID")
            val validElementId = requireValidId(elementId, "Element ID")
            val validTargetId = requireValidId(targetId, "Target ID")
            memoryPalaceDao.getActiveRoomById(validRoomId)
                ?: throw BlueprintValidationException(
                    BlueprintValidationErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )
            val existing = blueprintDao.findSpatialLink(
                roomId = validRoomId,
                elementType = elementType.storageKey,
                elementId = validElementId,
                linkType = linkType.storageKey,
                targetId = validTargetId
            )
            if (existing != null) {
                return@runCatching existing.toDomain()
            }
            val now = clock()
            val entity = MemoryPalaceSpatialLinkEntity(
                id = requireValidId(idGenerator(), "Link ID"),
                roomId = validRoomId,
                elementType = elementType.storageKey,
                elementId = validElementId,
                linkType = linkType.storageKey,
                targetId = validTargetId,
                sortOrder = blueprintDao.getMaxSpatialLinkSortOrder(validRoomId) + 1,
                createdAt = now,
                modifiedAt = now
            )
            blueprintDao.insertSpatialLink(entity)
            entity.toDomain()
        }
    }

    suspend fun unlinkSpatialLink(linkId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            val validId = requireValidId(linkId, "Link ID")
            blueprintDao.deleteSpatialLinkById(validId) > 0
        }
    }

    // -------------------------------------------------------------------------
    // INTERNAL HELPERS
    // -------------------------------------------------------------------------

    private suspend fun loadFurnitureOnce(roomId: String): List<BlueprintFurnitureItem> {
        val items = blueprintDao.getFurnitureForRoomOnce(roomId)
        val cells = blueprintDao.getFurnitureCellsForRoomOnce(roomId)
        return buildDomainFurniture(items, cells)
    }

    private fun buildDomainFurniture(
        items: List<MemoryPalaceFurnitureEntity>,
        cells: List<MemoryPalaceFurnitureCellEntity>
    ): List<BlueprintFurnitureItem> {
        val cellsByFurniture = cells.groupBy { it.furnitureId }
        return items.map { item ->
            item.toDomain(cellsByFurniture[item.id].orEmpty())
        }
    }

    private fun requireValidId(id: String, label: String): String {
        val trimmed = id.trim()
        require(trimmed.isNotEmpty()) { "$label must not be blank." }
        return trimmed
    }

    private fun requireValidResult(result: BlueprintValidationResult) {
        if (result is BlueprintValidationResult.Invalid) {
            throw BlueprintValidationException(result.code, result.message)
        }
    }
}
