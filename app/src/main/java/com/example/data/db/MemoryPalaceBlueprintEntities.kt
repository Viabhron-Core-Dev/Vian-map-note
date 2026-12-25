package com.example.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Memory Palace Phase 2 Room Blueprint persistence entities.
 *
 * Coordinate convention:
 * - Room-local 2D square grid where 1 grid unit = 1 foot = 12 inches.
 * - Independent of geographic GPS latitude/longitude coordinates.
 * - Origin (0, 0) is the room's top-left grid intersection.
 * - X increases left -> right; Y increases top -> bottom.
 * - Wall endpoints are exact integer grid intersections within [0..widthGridUnits, 0..heightGridUnits].
 * - Opening offsets and widths are exact integer inches measured along the owning wall
 *   from (startGridX, startGridY) toward (endGridX, endGridY).
 *
 * Deletion policy:
 * - mp_wall_openings -> mp_room_walls uses ON DELETE RESTRICT so openings are never
 *   silently cascade-deleted when deleting a wall; callers must obtain explicit user
 *   confirmation and remove openings transactionally alongside the wall.
 */
@Entity(
    tableName = "mp_room_blueprints",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceRoomEntity::class,
            parentColumns = ["id"],
            childColumns = ["roomId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["modifiedAt"])
    ]
)
data class MemoryPalaceBlueprintEntity(
    @PrimaryKey val roomId: String,
    val widthGridUnits: Int,
    val heightGridUnits: Int,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis(),
    val wallHeightInches: Double? = null,
    val wallHeightIsEstimated: Boolean = false,
    val ceilingRoofType: String = "NONE",
    val ceilingHeightInches: Double? = null,
    val ceilingHeightIsEstimated: Boolean = false,
    val roofPeakHeightInches: Double? = null,
    val roofPeakHeightIsEstimated: Boolean = false,
    val description: String = ""
)

@Entity(
    tableName = "mp_room_walls",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceBlueprintEntity::class,
            parentColumns = ["roomId"],
            childColumns = ["roomId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["roomId"]),
        Index(value = ["roomId", "sortOrder"])
    ]
)
data class MemoryPalaceWallEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val startGridX: Int,
    val startGridY: Int,
    val endGridX: Int,
    val endGridY: Int,
    val thicknessInches: Double = 6.0,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis(),
    val heightInches: Double? = null,
    val heightIsEstimated: Boolean = false,
    val material: String = "",
    val description: String = ""
)

@Entity(
    tableName = "mp_wall_openings",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceWallEntity::class,
            parentColumns = ["id"],
            childColumns = ["wallId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["wallId"]),
        Index(value = ["wallId", "offsetInches"])
    ]
)
data class MemoryPalaceOpeningEntity(
    @PrimaryKey val id: String,
    val wallId: String,
    val openingType: String,
    val offsetInches: Int,
    val widthInches: Int,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis(),
    val heightInches: Double? = null,
    val sillHeightInches: Double? = null,
    val headHeightInches: Double? = null,
    val heightIsEstimated: Boolean = false,
    val propertiesText: String = ""
)

@Entity(
    tableName = "mp_room_furniture",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceBlueprintEntity::class,
            parentColumns = ["roomId"],
            childColumns = ["roomId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["roomId"]),
        Index(value = ["roomId", "sortOrder"]),
        Index(value = ["id", "roomId"], unique = true)
    ]
)
data class MemoryPalaceFurnitureEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val category: String,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis(),
    val heightInches: Double? = null,
    val heightIsEstimated: Boolean = false,
    val label: String = "",
    val propertiesText: String = ""
)

@Entity(
    tableName = "mp_furniture_cells",
    primaryKeys = ["furnitureId", "cellX", "cellY"],
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceFurnitureEntity::class,
            parentColumns = ["id", "roomId"],
            childColumns = ["furnitureId", "roomId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["furnitureId", "roomId"]),
        Index(value = ["roomId", "cellX", "cellY"], unique = true)
    ]
)
data class MemoryPalaceFurnitureCellEntity(
    val furnitureId: String,
    val roomId: String,
    val cellX: Int,
    val cellY: Int
)

@Entity(
    tableName = "mp_spatial_links",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceBlueprintEntity::class,
            parentColumns = ["roomId"],
            childColumns = ["roomId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["roomId"]),
        Index(value = ["roomId", "elementType", "elementId"]),
        Index(value = ["linkType", "targetId"]),
        Index(value = ["roomId", "elementType", "elementId", "linkType", "targetId"], unique = true)
    ]
)
data class MemoryPalaceSpatialLinkEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val elementType: String,
    val elementId: String,
    val linkType: String,
    val targetId: String,
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
)

data class ActiveRoomBlueprintRow(
    val roomId: String,
    val roomName: String,
    val roomModifiedAt: Long,
    val widthGridUnits: Int?,
    val heightGridUnits: Int?,
    val blueprintModifiedAt: Long?,
    val wallCount: Int,
    val openingCount: Int,
    val furnitureCount: Int = 0
)

@Dao
interface MemoryPalaceBlueprintDao {

    // -------------------------------------------------------------------------
    // ACTIVE ROOMS + BLUEPRINT SUMMARY QUERIES (EXCLUDING SOFT-DELETED ANCESTORS)
    // -------------------------------------------------------------------------

    @Query(
        """
        SELECT
            r.id AS roomId,
            r.name AS roomName,
            r.modifiedAt AS roomModifiedAt,
            bp.widthGridUnits AS widthGridUnits,
            bp.heightGridUnits AS heightGridUnits,
            bp.modifiedAt AS blueprintModifiedAt,
            (SELECT COUNT(*) FROM mp_room_walls w WHERE w.roomId = r.id) AS wallCount,
            (
                SELECT COUNT(*) FROM mp_wall_openings o
                INNER JOIN mp_room_walls w2 ON o.wallId = w2.id
                WHERE w2.roomId = r.id
            ) AS openingCount,
            (SELECT COUNT(*) FROM mp_room_furniture fn WHERE fn.roomId = r.id) AS furnitureCount
        FROM mp_rooms r
        LEFT JOIN mp_floors f ON r.floorId = f.id
        LEFT JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        LEFT JOIN mp_room_blueprints bp ON bp.roomId = r.id
        WHERE r.isDeleted = 0
          AND (
              r.floorId IS NULL
              OR (
                  f.id IS NOT NULL
                  AND f.isDeleted = 0
                  AND (
                      f.buildingId IS NULL
                      OR (
                          b.id IS NOT NULL
                          AND b.isDeleted = 0
                          AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
                      )
                  )
              )
          )
        ORDER BY COALESCE(bp.modifiedAt, r.modifiedAt) DESC, r.createdAt ASC, r.id ASC
        """
    )
    fun observeActiveRoomBlueprintSummaries(): Flow<List<ActiveRoomBlueprintRow>>

    @Query(
        """
        SELECT
            r.id AS roomId,
            r.name AS roomName,
            r.modifiedAt AS roomModifiedAt,
            bp.widthGridUnits AS widthGridUnits,
            bp.heightGridUnits AS heightGridUnits,
            bp.modifiedAt AS blueprintModifiedAt,
            (SELECT COUNT(*) FROM mp_room_walls w WHERE w.roomId = r.id) AS wallCount,
            (
                SELECT COUNT(*) FROM mp_wall_openings o
                INNER JOIN mp_room_walls w2 ON o.wallId = w2.id
                WHERE w2.roomId = r.id
            ) AS openingCount,
            (SELECT COUNT(*) FROM mp_room_furniture fn WHERE fn.roomId = r.id) AS furnitureCount
        FROM mp_rooms r
        LEFT JOIN mp_floors f ON r.floorId = f.id
        LEFT JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        LEFT JOIN mp_room_blueprints bp ON bp.roomId = r.id
        WHERE r.isDeleted = 0
          AND (
              r.floorId IS NULL
              OR (
                  f.id IS NOT NULL
                  AND f.isDeleted = 0
                  AND (
                      f.buildingId IS NULL
                      OR (
                          b.id IS NOT NULL
                          AND b.isDeleted = 0
                          AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
                      )
                  )
              )
          )
        ORDER BY COALESCE(bp.modifiedAt, r.modifiedAt) DESC, r.createdAt ASC, r.id ASC
        """
    )
    suspend fun getActiveRoomBlueprintSummariesOnce(): List<ActiveRoomBlueprintRow>

    // -------------------------------------------------------------------------
    // BLUEPRINT METADATA
    // -------------------------------------------------------------------------

    @Upsert
    suspend fun upsertBlueprint(blueprint: MemoryPalaceBlueprintEntity)

    @Query("SELECT * FROM mp_room_blueprints WHERE roomId = :roomId LIMIT 1")
    fun observeBlueprintByRoomId(roomId: String): Flow<MemoryPalaceBlueprintEntity?>

    @Query("SELECT * FROM mp_room_blueprints WHERE roomId = :roomId LIMIT 1")
    suspend fun getBlueprintByRoomId(roomId: String): MemoryPalaceBlueprintEntity?

    @Query(
        """
        UPDATE mp_room_blueprints
        SET widthGridUnits = :widthGridUnits,
            heightGridUnits = :heightGridUnits,
            modifiedAt = :modifiedAt
        WHERE roomId = :roomId
        """
    )
    suspend fun updateBlueprintDimensions(
        roomId: String,
        widthGridUnits: Int,
        heightGridUnits: Int,
        modifiedAt: Long
    ): Int

    @Query("UPDATE mp_room_blueprints SET modifiedAt = :modifiedAt WHERE roomId = :roomId")
    suspend fun touchBlueprintModifiedAt(roomId: String, modifiedAt: Long): Int

    // -------------------------------------------------------------------------
    // WALLS
    // -------------------------------------------------------------------------

    @Upsert
    suspend fun upsertWall(wall: MemoryPalaceWallEntity)

    @Upsert
    suspend fun upsertWalls(walls: List<MemoryPalaceWallEntity>)

    @Query("SELECT * FROM mp_room_walls WHERE roomId = :roomId ORDER BY sortOrder ASC, createdAt ASC, id ASC")
    fun observeWallsForRoom(roomId: String): Flow<List<MemoryPalaceWallEntity>>

    @Query("SELECT * FROM mp_room_walls WHERE roomId = :roomId ORDER BY sortOrder ASC, createdAt ASC, id ASC")
    suspend fun getWallsForRoomOnce(roomId: String): List<MemoryPalaceWallEntity>

    @Query("SELECT * FROM mp_room_walls WHERE id = :wallId LIMIT 1")
    suspend fun getWallById(wallId: String): MemoryPalaceWallEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_room_walls WHERE roomId = :roomId")
    suspend fun getMaxWallSortOrder(roomId: String): Int

    @Query(
        """
        UPDATE mp_room_walls
        SET startGridX = :startGridX,
            startGridY = :startGridY,
            endGridX = :endGridX,
            endGridY = :endGridY,
            thicknessInches = :thicknessInches,
            modifiedAt = :modifiedAt
        WHERE id = :wallId
        """
    )
    suspend fun updateWallGeometry(
        wallId: String,
        startGridX: Int,
        startGridY: Int,
        endGridX: Int,
        endGridY: Int,
        thicknessInches: Double,
        modifiedAt: Long
    ): Int

    @Query("DELETE FROM mp_room_walls WHERE id = :wallId")
    suspend fun deleteWallById(wallId: String): Int

    @Query("DELETE FROM mp_room_walls WHERE roomId = :roomId")
    suspend fun deleteWallsForRoom(roomId: String): Int

    // -------------------------------------------------------------------------
    // OPENINGS (DOORS & WINDOWS)
    // -------------------------------------------------------------------------

    @Upsert
    suspend fun upsertOpening(opening: MemoryPalaceOpeningEntity)

    @Upsert
    suspend fun upsertOpenings(openings: List<MemoryPalaceOpeningEntity>)

    @Query(
        """
        SELECT o.* FROM mp_wall_openings o
        INNER JOIN mp_room_walls w ON o.wallId = w.id
        WHERE w.roomId = :roomId
        ORDER BY w.sortOrder ASC, o.offsetInches ASC, o.sortOrder ASC, o.id ASC
        """
    )
    fun observeOpeningsForRoom(roomId: String): Flow<List<MemoryPalaceOpeningEntity>>

    @Query(
        """
        SELECT o.* FROM mp_wall_openings o
        INNER JOIN mp_room_walls w ON o.wallId = w.id
        WHERE w.roomId = :roomId
        ORDER BY w.sortOrder ASC, o.offsetInches ASC, o.sortOrder ASC, o.id ASC
        """
    )
    suspend fun getOpeningsForRoomOnce(roomId: String): List<MemoryPalaceOpeningEntity>

    @Query("SELECT * FROM mp_wall_openings WHERE wallId = :wallId ORDER BY offsetInches ASC, sortOrder ASC, id ASC")
    suspend fun getOpeningsForWallOnce(wallId: String): List<MemoryPalaceOpeningEntity>

    @Query("SELECT * FROM mp_wall_openings WHERE id = :openingId LIMIT 1")
    suspend fun getOpeningById(openingId: String): MemoryPalaceOpeningEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_wall_openings WHERE wallId = :wallId")
    suspend fun getMaxOpeningSortOrder(wallId: String): Int

    @Query(
        """
        UPDATE mp_wall_openings
        SET openingType = :openingType,
            offsetInches = :offsetInches,
            widthInches = :widthInches,
            modifiedAt = :modifiedAt
        WHERE id = :openingId
        """
    )
    suspend fun updateOpeningGeometry(
        openingId: String,
        openingType: String,
        offsetInches: Int,
        widthInches: Int,
        modifiedAt: Long
    ): Int

    @Query("DELETE FROM mp_wall_openings WHERE id = :openingId")
    suspend fun deleteOpeningById(openingId: String): Int

    @Query("DELETE FROM mp_wall_openings WHERE wallId = :wallId")
    suspend fun deleteOpeningsForWall(wallId: String): Int

    @Query(
        """
        DELETE FROM mp_wall_openings
        WHERE wallId IN (SELECT id FROM mp_room_walls WHERE roomId = :roomId)
        """
    )
    suspend fun deleteOpeningsForRoom(roomId: String): Int

    // -------------------------------------------------------------------------
    // ATOMIC MULTI-TABLE TRANSACTIONS
    // -------------------------------------------------------------------------

    @Upsert
    suspend fun upsertRoomInternal(room: MemoryPalaceRoomEntity)

    @Transaction
    suspend fun createRoomAndBlueprintTransaction(
        room: MemoryPalaceRoomEntity,
        blueprint: MemoryPalaceBlueprintEntity
    ) {
        upsertRoomInternal(room)
        upsertBlueprint(blueprint)
    }

    @Transaction
    suspend fun deleteWallAndOpeningsTransaction(
        wallId: String,
        roomId: String,
        modifiedAt: Long
    ): Int {
        deleteInformationRecordsForOpeningsOnWall(wallId)
        deleteInformationRecordsForElement(roomId, "WALL", wallId)
        deleteOpeningsForWall(wallId)
        val deletedWalls = deleteWallById(wallId)
        if (deletedWalls > 0) {
            touchBlueprintModifiedAt(roomId, modifiedAt)
        }
        return deletedWalls
    }

    @Transaction
    suspend fun upsertWallAndTouchBlueprintTransaction(
        wall: MemoryPalaceWallEntity,
        modifiedAt: Long
    ) {
        upsertWall(wall)
        touchBlueprintModifiedAt(wall.roomId, modifiedAt)
    }

    @Transaction
    suspend fun updateWallAndTouchBlueprintTransaction(
        wallId: String,
        roomId: String,
        startGridX: Int,
        startGridY: Int,
        endGridX: Int,
        endGridY: Int,
        thicknessInches: Double,
        modifiedAt: Long
    ): Int {
        val updated = updateWallGeometry(
            wallId = wallId,
            startGridX = startGridX,
            startGridY = startGridY,
            endGridX = endGridX,
            endGridY = endGridY,
            thicknessInches = thicknessInches,
            modifiedAt = modifiedAt
        )
        if (updated > 0) {
            touchBlueprintModifiedAt(roomId, modifiedAt)
        }
        return updated
    }

    @Transaction
    suspend fun upsertOpeningAndTouchBlueprintTransaction(
        opening: MemoryPalaceOpeningEntity,
        roomId: String,
        modifiedAt: Long
    ) {
        upsertOpening(opening)
        touchBlueprintModifiedAt(roomId, modifiedAt)
    }

    @Transaction
    suspend fun updateOpeningAndTouchBlueprintTransaction(
        openingId: String,
        roomId: String,
        openingType: String,
        offsetInches: Int,
        widthInches: Int,
        modifiedAt: Long
    ): Int {
        val updated = updateOpeningGeometry(
            openingId = openingId,
            openingType = openingType,
            offsetInches = offsetInches,
            widthInches = widthInches,
            modifiedAt = modifiedAt
        )
        if (updated > 0) {
            touchBlueprintModifiedAt(roomId, modifiedAt)
        }
        return updated
    }

    @Transaction
    suspend fun deleteOpeningAndTouchBlueprintTransaction(
        openingId: String,
        roomId: String,
        modifiedAt: Long
    ): Int {
        deleteInformationRecordsForElement(roomId, "OPENING", openingId)
        val deleted = deleteOpeningById(openingId)
        if (deleted > 0) {
            touchBlueprintModifiedAt(roomId, modifiedAt)
        }
        return deleted
    }

    // -------------------------------------------------------------------------
    // FURNITURE & OCCUPIED CELLS (STAGE 3C)
    // -------------------------------------------------------------------------

    @Upsert
    suspend fun upsertFurniture(item: MemoryPalaceFurnitureEntity)

    @Upsert
    suspend fun upsertFurnitureList(items: List<MemoryPalaceFurnitureEntity>)

    // Must use ABORT instead of @Upsert: Room's EntityUpsertAdapter catches SQLITE_CONSTRAINT_UNIQUE
    // on (roomId, cellX, cellY) and silently attempts an UPDATE affecting 0 rows for another furnitureId.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun upsertFurnitureCells(cells: List<MemoryPalaceFurnitureCellEntity>)

    @Query("SELECT * FROM mp_room_furniture WHERE roomId = :roomId ORDER BY sortOrder ASC, createdAt ASC, id ASC")
    fun observeFurnitureForRoom(roomId: String): Flow<List<MemoryPalaceFurnitureEntity>>

    @Query("SELECT * FROM mp_room_furniture WHERE roomId = :roomId ORDER BY sortOrder ASC, createdAt ASC, id ASC")
    suspend fun getFurnitureForRoomOnce(roomId: String): List<MemoryPalaceFurnitureEntity>

    @Query("SELECT * FROM mp_room_furniture WHERE id = :furnitureId LIMIT 1")
    suspend fun getFurnitureById(furnitureId: String): MemoryPalaceFurnitureEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_room_furniture WHERE roomId = :roomId")
    suspend fun getMaxFurnitureSortOrder(roomId: String): Int

    @Query("SELECT * FROM mp_furniture_cells WHERE roomId = :roomId ORDER BY furnitureId ASC, cellY ASC, cellX ASC")
    fun observeFurnitureCellsForRoom(roomId: String): Flow<List<MemoryPalaceFurnitureCellEntity>>

    @Query("SELECT * FROM mp_furniture_cells WHERE roomId = :roomId ORDER BY furnitureId ASC, cellY ASC, cellX ASC")
    suspend fun getFurnitureCellsForRoomOnce(roomId: String): List<MemoryPalaceFurnitureCellEntity>

    @Query("SELECT * FROM mp_furniture_cells WHERE furnitureId = :furnitureId ORDER BY cellY ASC, cellX ASC")
    suspend fun getFurnitureCellsForItemOnce(furnitureId: String): List<MemoryPalaceFurnitureCellEntity>

    @Query("UPDATE mp_room_furniture SET modifiedAt = :modifiedAt WHERE id = :furnitureId")
    suspend fun touchFurnitureModifiedAt(furnitureId: String, modifiedAt: Long): Int

    @Query("DELETE FROM mp_furniture_cells WHERE furnitureId = :furnitureId")
    suspend fun deleteFurnitureCellsByItemId(furnitureId: String): Int

    @Query("DELETE FROM mp_furniture_cells WHERE roomId = :roomId")
    suspend fun deleteFurnitureCellsForRoom(roomId: String): Int

    @Query("DELETE FROM mp_room_furniture WHERE id = :furnitureId")
    suspend fun deleteFurnitureById(furnitureId: String): Int

    @Query("DELETE FROM mp_room_furniture WHERE roomId = :roomId")
    suspend fun deleteFurnitureForRoom(roomId: String): Int

    @Transaction
    suspend fun insertFurnitureWithCellsTransaction(
        item: MemoryPalaceFurnitureEntity,
        cells: List<MemoryPalaceFurnitureCellEntity>,
        modifiedAt: Long
    ) {
        upsertFurniture(item)
        if (cells.isNotEmpty()) {
            upsertFurnitureCells(cells)
        }
        touchBlueprintModifiedAt(item.roomId, modifiedAt)
    }

    @Transaction
    suspend fun replaceFurnitureCellsTransaction(
        furnitureId: String,
        roomId: String,
        newCells: List<MemoryPalaceFurnitureCellEntity>,
        modifiedAt: Long
    ) {
        // Delete previous cells first so overlapping/reused room cells never hit transient UNIQUE collisions
        deleteFurnitureCellsByItemId(furnitureId)
        if (newCells.isNotEmpty()) {
            upsertFurnitureCells(newCells)
        }
        touchFurnitureModifiedAt(furnitureId, modifiedAt)
        touchBlueprintModifiedAt(roomId, modifiedAt)
    }

    @Transaction
    suspend fun deleteFurnitureAndTouchBlueprintTransaction(
        furnitureId: String,
        roomId: String,
        modifiedAt: Long
    ): Int {
        deleteInformationRecordsForElement(roomId, "FURNITURE", furnitureId)
        deleteFurnitureCellsByItemId(furnitureId)
        val deleted = deleteFurnitureById(furnitureId)
        if (deleted > 0) {
            touchBlueprintModifiedAt(roomId, modifiedAt)
        }
        return deleted
    }

    @Transaction
    suspend fun replaceBlueprintStateTransaction(
        blueprint: MemoryPalaceBlueprintEntity,
        walls: List<MemoryPalaceWallEntity>,
        openings: List<MemoryPalaceOpeningEntity>,
        furniture: List<MemoryPalaceFurnitureEntity> = emptyList(),
        furnitureCells: List<MemoryPalaceFurnitureCellEntity> = emptyList()
    ) {
        val savedConnections = getDoorConnectionsForRoomEntities(blueprint.roomId)
        deleteOpeningsForRoom(blueprint.roomId)
        deleteWallsForRoom(blueprint.roomId)
        deleteFurnitureCellsForRoom(blueprint.roomId)
        deleteFurnitureForRoom(blueprint.roomId)
        upsertBlueprint(blueprint)
        if (walls.isNotEmpty()) {
            upsertWalls(walls)
        }
        if (openings.isNotEmpty()) {
            upsertOpenings(openings)
        }
        if (furniture.isNotEmpty()) {
            upsertFurnitureList(furniture)
        }
        if (furnitureCells.isNotEmpty()) {
            upsertFurnitureCells(furnitureCells)
        }
        for (conn in savedConnections) {
            if (isValidCrossRoomDoorPair(conn.openingAId, conn.openingBId)) {
                insertDoorConnectionInternal(conn)
            }
        }
    }

    // -------------------------------------------------------------------------
    // v11: ROOM CEILING/ROOF, ELEMENT HEIGHTS/INFO & SPATIAL LINKS
    // -------------------------------------------------------------------------

    @Query(
        """
        UPDATE mp_room_blueprints
        SET wallHeightInches = :wallHeightInches,
            wallHeightIsEstimated = :wallHeightIsEstimated,
            ceilingRoofType = :ceilingRoofType,
            ceilingHeightInches = :ceilingHeightInches,
            ceilingHeightIsEstimated = :ceilingHeightIsEstimated,
            roofPeakHeightInches = :roofPeakHeightInches,
            roofPeakHeightIsEstimated = :roofPeakHeightIsEstimated,
            description = :description,
            modifiedAt = :modifiedAt
        WHERE roomId = :roomId
        """
    )
    suspend fun updateBlueprintVerticalAndInfo(
        roomId: String,
        wallHeightInches: Double?,
        wallHeightIsEstimated: Boolean,
        ceilingRoofType: String,
        ceilingHeightInches: Double?,
        ceilingHeightIsEstimated: Boolean,
        roofPeakHeightInches: Double?,
        roofPeakHeightIsEstimated: Boolean,
        description: String,
        modifiedAt: Long
    ): Int

    @Query(
        """
        UPDATE mp_room_walls
        SET heightInches = :heightInches,
            heightIsEstimated = :heightIsEstimated,
            material = :material,
            description = :description,
            modifiedAt = :modifiedAt
        WHERE id = :wallId
        """
    )
    suspend fun updateWallInfo(
        wallId: String,
        heightInches: Double?,
        heightIsEstimated: Boolean,
        material: String,
        description: String,
        modifiedAt: Long
    ): Int

    @Query(
        """
        UPDATE mp_wall_openings
        SET heightInches = :heightInches,
            sillHeightInches = :sillHeightInches,
            headHeightInches = :headHeightInches,
            heightIsEstimated = :heightIsEstimated,
            propertiesText = :propertiesText,
            modifiedAt = :modifiedAt
        WHERE id = :openingId
        """
    )
    suspend fun updateOpeningInfo(
        openingId: String,
        heightInches: Double?,
        sillHeightInches: Double?,
        headHeightInches: Double?,
        heightIsEstimated: Boolean,
        propertiesText: String,
        modifiedAt: Long
    ): Int

    @Query(
        """
        UPDATE mp_room_furniture
        SET heightInches = :heightInches,
            heightIsEstimated = :heightIsEstimated,
            label = :label,
            propertiesText = :propertiesText,
            modifiedAt = :modifiedAt
        WHERE id = :furnitureId
        """
    )
    suspend fun updateFurnitureInfo(
        furnitureId: String,
        heightInches: Double?,
        heightIsEstimated: Boolean,
        label: String,
        propertiesText: String,
        modifiedAt: Long
    ): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSpatialLink(link: MemoryPalaceSpatialLinkEntity)

    @Query("SELECT * FROM mp_spatial_links WHERE roomId = :roomId ORDER BY sortOrder ASC, createdAt ASC, id ASC")
    fun observeSpatialLinksForRoom(roomId: String): Flow<List<MemoryPalaceSpatialLinkEntity>>

    @Query("SELECT * FROM mp_spatial_links WHERE roomId = :roomId ORDER BY sortOrder ASC, createdAt ASC, id ASC")
    suspend fun getSpatialLinksForRoomOnce(roomId: String): List<MemoryPalaceSpatialLinkEntity>

    @Query(
        """
        SELECT sl.* FROM mp_spatial_links sl
        INNER JOIN mp_rooms r ON sl.roomId = r.id
        LEFT JOIN mp_floors f ON r.floorId = f.id
        LEFT JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE r.isDeleted = 0
          AND (
              r.floorId IS NULL
              OR (
                  f.id IS NOT NULL
                  AND f.isDeleted = 0
                  AND (
                      f.buildingId IS NULL
                      OR (
                          b.id IS NOT NULL
                          AND b.isDeleted = 0
                          AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
                      )
                  )
              )
          )
        ORDER BY sl.sortOrder ASC, sl.createdAt ASC, sl.id ASC
        """
    )
    fun observeAllActiveSpatialLinks(): Flow<List<MemoryPalaceSpatialLinkEntity>>

    @Query(
        """
        SELECT * FROM mp_spatial_links
        WHERE roomId = :roomId AND elementType = :elementType AND elementId = :elementId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getSpatialLinksForElementOnce(
        roomId: String,
        elementType: String,
        elementId: String
    ): List<MemoryPalaceSpatialLinkEntity>

    @Query(
        """
        SELECT * FROM mp_spatial_links
        WHERE roomId = :roomId
          AND elementType = :elementType
          AND elementId = :elementId
          AND linkType = :linkType
          AND targetId = :targetId
        LIMIT 1
        """
    )
    suspend fun findSpatialLink(
        roomId: String,
        elementType: String,
        elementId: String,
        linkType: String,
        targetId: String
    ): MemoryPalaceSpatialLinkEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_spatial_links WHERE roomId = :roomId")
    suspend fun getMaxSpatialLinkSortOrder(roomId: String): Int

    @Query("DELETE FROM mp_spatial_links WHERE id = :linkId")
    suspend fun deleteSpatialLinkById(linkId: String): Int

    @Query("DELETE FROM mp_spatial_links WHERE roomId = :roomId AND elementType = :elementType AND elementId = :elementId")
    suspend fun deleteSpatialLinksForElement(roomId: String, elementType: String, elementId: String): Int

    // -------------------------------------------------------------------------
    // v12: ATOMIC CLEANUP & DOOR-CONNECTION INTEGRITY HELPERS
    // -------------------------------------------------------------------------

    @Query(
        """
        DELETE FROM mp_information_records
        WHERE roomId = :roomId
          AND ownerType = :ownerType
          AND elementId = :elementId
        """
    )
    suspend fun deleteInformationRecordsForElement(
        roomId: String,
        ownerType: String,
        elementId: String
    ): Int

    @Query(
        """
        DELETE FROM mp_information_records
        WHERE ownerType = 'OPENING'
          AND elementId IN (SELECT id FROM mp_wall_openings WHERE wallId = :wallId)
        """
    )
    suspend fun deleteInformationRecordsForOpeningsOnWall(wallId: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM mp_door_connections
        WHERE openingAId = :openingId OR openingBId = :openingId
        """
    )
    suspend fun countDoorConnectionsForOpening(openingId: String): Int

    @Query(
        """
        SELECT c.* FROM mp_door_connections c
        WHERE c.openingAId IN (
            SELECT o.id FROM mp_wall_openings o
            INNER JOIN mp_room_walls w ON o.wallId = w.id
            WHERE w.roomId = :roomId
        )
           OR c.openingBId IN (
            SELECT o.id FROM mp_wall_openings o
            INNER JOIN mp_room_walls w ON o.wallId = w.id
            WHERE w.roomId = :roomId
        )
        """
    )
    suspend fun getDoorConnectionsForRoomEntities(roomId: String): List<MemoryPalaceDoorConnectionEntity>

    @Query(
        """
        SELECT COUNT(*) > 0 FROM mp_wall_openings oA
        INNER JOIN mp_room_walls wA ON oA.wallId = wA.id
        INNER JOIN mp_wall_openings oB ON oB.id = :openingBId
        INNER JOIN mp_room_walls wB ON oB.wallId = wB.id
        WHERE oA.id = :openingAId
          AND oA.openingType = 'DOOR'
          AND oB.openingType = 'DOOR'
          AND wA.roomId != wB.roomId
        """
    )
    suspend fun isValidCrossRoomDoorPair(openingAId: String, openingBId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDoorConnectionInternal(connection: MemoryPalaceDoorConnectionEntity)
}
