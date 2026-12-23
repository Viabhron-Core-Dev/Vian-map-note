package com.example.data.db

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * Memory Palace Phase 1 spatial entities.
 *
 * All placement values are stored in canonical Memory Palace local inches
 * (12.0 inches = 1 Blueprint grid cell) and are completely independent of
 * geographic GPS latitude/longitude coordinates.
 *
 * Hierarchy: Area -> Building -> Floor -> Room using adjacent nullable
 * foreign keys with ON DELETE SET NULL reserved for permanent deletion.
 * Soft-deleting a parent preserves child foreign keys so restoring the
 * parent immediately restores hierarchy visibility.
 */
@Entity(
    tableName = "mp_areas",
    indices = [
        Index(value = ["isDeleted", "sortOrder", "modifiedAt"])
    ]
)
data class MemoryPalaceAreaEntity(
    @PrimaryKey val id: String,
    val name: String = "",
    val localX: Double? = null,
    val localY: Double? = null,
    val sortOrder: Int = 0,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "mp_buildings",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceAreaEntity::class,
            parentColumns = ["id"],
            childColumns = ["areaId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["areaId"]),
        Index(value = ["isDeleted", "areaId", "sortOrder"])
    ]
)
data class MemoryPalaceBuildingEntity(
    @PrimaryKey val id: String,
    val areaId: String? = null,
    val name: String = "",
    val localX: Double? = null,
    val localY: Double? = null,
    val rotationDegrees: Double = 0.0,
    val sortOrder: Int = 0,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "mp_floors",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceBuildingEntity::class,
            parentColumns = ["id"],
            childColumns = ["buildingId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["buildingId"]),
        Index(value = ["isDeleted", "buildingId", "levelIndex"])
    ]
)
data class MemoryPalaceFloorEntity(
    @PrimaryKey val id: String,
    val buildingId: String? = null,
    val name: String = "",
    val levelIndex: Int = 0,
    val elevationLocal: Double? = null,
    val localX: Double? = null,
    val localY: Double? = null,
    val sortOrder: Int = 0,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "mp_rooms",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceFloorEntity::class,
            parentColumns = ["id"],
            childColumns = ["floorId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["floorId"]),
        Index(value = ["isDeleted", "floorId", "sortOrder"])
    ]
)
data class MemoryPalaceRoomEntity(
    @PrimaryKey val id: String,
    val floorId: String? = null,
    val name: String = "",
    val localX: Double? = null,
    val localY: Double? = null,
    val localZ: Double? = null,
    val rotationDegrees: Double = 0.0,
    val sortOrder: Int = 0,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val modifiedAt: Long = System.currentTimeMillis()
)

@Dao
interface MemoryPalaceDao {

    // -------------------------------------------------------------------------
    // UPSERTS (in-place update; never SQLite REPLACE on parent records)
    // -------------------------------------------------------------------------

    @Upsert
    suspend fun upsertArea(area: MemoryPalaceAreaEntity)

    @Upsert
    suspend fun upsertBuilding(building: MemoryPalaceBuildingEntity)

    @Upsert
    suspend fun upsertFloor(floor: MemoryPalaceFloorEntity)

    @Upsert
    suspend fun upsertRoom(room: MemoryPalaceRoomEntity)

    // -------------------------------------------------------------------------
    // AREAS — ACTIVE & RAW QUERIES
    // -------------------------------------------------------------------------

    @Query(
        """
        SELECT * FROM mp_areas
        WHERE isDeleted = 0
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observeActiveAreas(): Flow<List<MemoryPalaceAreaEntity>>

    @Query(
        """
        SELECT * FROM mp_areas
        WHERE isDeleted = 0
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getActiveAreasOnce(): List<MemoryPalaceAreaEntity>

    @Query("SELECT * FROM mp_areas WHERE id = :areaId AND isDeleted = 0 LIMIT 1")
    suspend fun getActiveAreaById(areaId: String): MemoryPalaceAreaEntity?

    @Query("SELECT * FROM mp_areas WHERE id = :areaId LIMIT 1")
    suspend fun getAreaByIdRaw(areaId: String): MemoryPalaceAreaEntity?

    @Query("SELECT * FROM mp_areas WHERE isDeleted = 1 ORDER BY deletedAt DESC, id ASC")
    suspend fun getSoftDeletedAreasOnce(): List<MemoryPalaceAreaEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_areas WHERE isDeleted = 0")
    suspend fun getMaxAreaSortOrder(): Int

    @Query(
        """
        UPDATE mp_areas
        SET name = :name,
            localX = :localX,
            localY = :localY,
            sortOrder = :sortOrder,
            modifiedAt = :modifiedAt
        WHERE id = :areaId AND isDeleted = 0
        """
    )
    suspend fun updateAreaDetails(
        areaId: String,
        name: String,
        localX: Double?,
        localY: Double?,
        sortOrder: Int,
        modifiedAt: Long
    ): Int

    @Query(
        """
        UPDATE mp_areas
        SET isDeleted = 1, deletedAt = :deletedAt, modifiedAt = :deletedAt
        WHERE id = :areaId AND isDeleted = 0
        """
    )
    suspend fun softDeleteArea(areaId: String, deletedAt: Long): Int

    @Query(
        """
        UPDATE mp_areas
        SET isDeleted = 0, deletedAt = NULL, modifiedAt = :restoredAt
        WHERE id = :areaId AND isDeleted = 1
        """
    )
    suspend fun restoreArea(areaId: String, restoredAt: Long): Int

    @Query("DELETE FROM mp_areas WHERE id = :areaId")
    suspend fun permanentlyDeleteArea(areaId: String): Int

    // -------------------------------------------------------------------------
    // BUILDINGS — ACTIVE (EXCLUDING SOFT-DELETED SELF OR ANCESTOR) & RAW QUERIES
    // -------------------------------------------------------------------------

    @Query(
        """
        SELECT b.* FROM mp_buildings b
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE b.isDeleted = 0
          AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
        ORDER BY b.sortOrder ASC, b.createdAt ASC, b.id ASC
        """
    )
    fun observeActiveBuildings(): Flow<List<MemoryPalaceBuildingEntity>>

    @Query(
        """
        SELECT b.* FROM mp_buildings b
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE b.isDeleted = 0
          AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
        ORDER BY b.sortOrder ASC, b.createdAt ASC, b.id ASC
        """
    )
    suspend fun getActiveBuildingsOnce(): List<MemoryPalaceBuildingEntity>

    @Query(
        """
        SELECT b.* FROM mp_buildings b
        INNER JOIN mp_areas a ON b.areaId = a.id
        WHERE b.areaId = :areaId
          AND b.isDeleted = 0
          AND a.isDeleted = 0
        ORDER BY b.sortOrder ASC, b.createdAt ASC, b.id ASC
        """
    )
    fun observeActiveBuildingsInArea(areaId: String): Flow<List<MemoryPalaceBuildingEntity>>

    @Query(
        """
        SELECT b.* FROM mp_buildings b
        INNER JOIN mp_areas a ON b.areaId = a.id
        WHERE b.areaId = :areaId
          AND b.isDeleted = 0
          AND a.isDeleted = 0
        ORDER BY b.sortOrder ASC, b.createdAt ASC, b.id ASC
        """
    )
    suspend fun getActiveBuildingsInAreaOnce(areaId: String): List<MemoryPalaceBuildingEntity>

    @Query(
        """
        SELECT * FROM mp_buildings
        WHERE isDeleted = 0 AND areaId IS NULL
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observeStandaloneBuildings(): Flow<List<MemoryPalaceBuildingEntity>>

    @Query(
        """
        SELECT * FROM mp_buildings
        WHERE isDeleted = 0 AND areaId IS NULL
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getStandaloneBuildingsOnce(): List<MemoryPalaceBuildingEntity>

    @Query(
        """
        SELECT b.* FROM mp_buildings b
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE b.id = :buildingId
          AND b.isDeleted = 0
          AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
        LIMIT 1
        """
    )
    suspend fun getActiveBuildingById(buildingId: String): MemoryPalaceBuildingEntity?

    @Query("SELECT * FROM mp_buildings WHERE id = :buildingId LIMIT 1")
    suspend fun getBuildingByIdRaw(buildingId: String): MemoryPalaceBuildingEntity?

    @Query("SELECT * FROM mp_buildings WHERE isDeleted = 1 ORDER BY deletedAt DESC, id ASC")
    suspend fun getSoftDeletedBuildingsOnce(): List<MemoryPalaceBuildingEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_buildings WHERE isDeleted = 0 AND areaId = :areaId")
    suspend fun getMaxBuildingSortOrderInArea(areaId: String): Int

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_buildings WHERE isDeleted = 0 AND areaId IS NULL")
    suspend fun getMaxStandaloneBuildingSortOrder(): Int

    @Query(
        """
        UPDATE mp_buildings
        SET name = :name,
            localX = :localX,
            localY = :localY,
            rotationDegrees = :rotationDegrees,
            sortOrder = :sortOrder,
            modifiedAt = :modifiedAt
        WHERE id = :buildingId AND isDeleted = 0
        """
    )
    suspend fun updateBuildingDetails(
        buildingId: String,
        name: String,
        localX: Double?,
        localY: Double?,
        rotationDegrees: Double,
        sortOrder: Int,
        modifiedAt: Long
    ): Int

    @Query(
        """
        UPDATE mp_buildings
        SET areaId = :areaId, modifiedAt = :modifiedAt
        WHERE id = :buildingId AND isDeleted = 0
        """
    )
    suspend fun updateBuildingArea(buildingId: String, areaId: String?, modifiedAt: Long): Int

    @Query(
        """
        UPDATE mp_buildings
        SET isDeleted = 1, deletedAt = :deletedAt, modifiedAt = :deletedAt
        WHERE id = :buildingId AND isDeleted = 0
        """
    )
    suspend fun softDeleteBuilding(buildingId: String, deletedAt: Long): Int

    @Query(
        """
        UPDATE mp_buildings
        SET isDeleted = 0, deletedAt = NULL, modifiedAt = :restoredAt
        WHERE id = :buildingId AND isDeleted = 1
        """
    )
    suspend fun restoreBuilding(buildingId: String, restoredAt: Long): Int

    @Query("DELETE FROM mp_buildings WHERE id = :buildingId")
    suspend fun permanentlyDeleteBuilding(buildingId: String): Int

    // -------------------------------------------------------------------------
    // FLOORS — ACTIVE (EXCLUDING SOFT-DELETED SELF OR ANCESTOR) & RAW QUERIES
    // -------------------------------------------------------------------------

    @Query(
        """
        SELECT f.* FROM mp_floors f
        LEFT JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE f.isDeleted = 0
          AND (
              f.buildingId IS NULL
              OR (
                  b.id IS NOT NULL
                  AND b.isDeleted = 0
                  AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
              )
          )
        ORDER BY f.levelIndex ASC, f.sortOrder ASC, f.createdAt ASC, f.id ASC
        """
    )
    fun observeActiveFloors(): Flow<List<MemoryPalaceFloorEntity>>

    @Query(
        """
        SELECT f.* FROM mp_floors f
        LEFT JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE f.isDeleted = 0
          AND (
              f.buildingId IS NULL
              OR (
                  b.id IS NOT NULL
                  AND b.isDeleted = 0
                  AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
              )
          )
        ORDER BY f.levelIndex ASC, f.sortOrder ASC, f.createdAt ASC, f.id ASC
        """
    )
    suspend fun getActiveFloorsOnce(): List<MemoryPalaceFloorEntity>

    @Query(
        """
        SELECT f.* FROM mp_floors f
        INNER JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE f.buildingId = :buildingId
          AND f.isDeleted = 0
          AND b.isDeleted = 0
          AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
        ORDER BY f.levelIndex ASC, f.sortOrder ASC, f.createdAt ASC, f.id ASC
        """
    )
    fun observeActiveFloorsInBuilding(buildingId: String): Flow<List<MemoryPalaceFloorEntity>>

    @Query(
        """
        SELECT f.* FROM mp_floors f
        INNER JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE f.buildingId = :buildingId
          AND f.isDeleted = 0
          AND b.isDeleted = 0
          AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
        ORDER BY f.levelIndex ASC, f.sortOrder ASC, f.createdAt ASC, f.id ASC
        """
    )
    suspend fun getActiveFloorsInBuildingOnce(buildingId: String): List<MemoryPalaceFloorEntity>

    @Query(
        """
        SELECT * FROM mp_floors
        WHERE isDeleted = 0 AND buildingId IS NULL
        ORDER BY levelIndex ASC, sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observeStandaloneFloors(): Flow<List<MemoryPalaceFloorEntity>>

    @Query(
        """
        SELECT * FROM mp_floors
        WHERE isDeleted = 0 AND buildingId IS NULL
        ORDER BY levelIndex ASC, sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getStandaloneFloorsOnce(): List<MemoryPalaceFloorEntity>

    @Query(
        """
        SELECT f.* FROM mp_floors f
        LEFT JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE f.id = :floorId
          AND f.isDeleted = 0
          AND (
              f.buildingId IS NULL
              OR (
                  b.id IS NOT NULL
                  AND b.isDeleted = 0
                  AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
              )
          )
        LIMIT 1
        """
    )
    suspend fun getActiveFloorById(floorId: String): MemoryPalaceFloorEntity?

    @Query("SELECT * FROM mp_floors WHERE id = :floorId LIMIT 1")
    suspend fun getFloorByIdRaw(floorId: String): MemoryPalaceFloorEntity?

    @Query("SELECT * FROM mp_floors WHERE isDeleted = 1 ORDER BY deletedAt DESC, id ASC")
    suspend fun getSoftDeletedFloorsOnce(): List<MemoryPalaceFloorEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_floors WHERE isDeleted = 0 AND buildingId = :buildingId")
    suspend fun getMaxFloorSortOrderInBuilding(buildingId: String): Int

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_floors WHERE isDeleted = 0 AND buildingId IS NULL")
    suspend fun getMaxStandaloneFloorSortOrder(): Int

    @Query(
        """
        UPDATE mp_floors
        SET name = :name,
            levelIndex = :levelIndex,
            elevationLocal = :elevationLocal,
            localX = :localX,
            localY = :localY,
            sortOrder = :sortOrder,
            modifiedAt = :modifiedAt
        WHERE id = :floorId AND isDeleted = 0
        """
    )
    suspend fun updateFloorDetails(
        floorId: String,
        name: String,
        levelIndex: Int,
        elevationLocal: Double?,
        localX: Double?,
        localY: Double?,
        sortOrder: Int,
        modifiedAt: Long
    ): Int

    @Query(
        """
        UPDATE mp_floors
        SET buildingId = :buildingId, modifiedAt = :modifiedAt
        WHERE id = :floorId AND isDeleted = 0
        """
    )
    suspend fun updateFloorBuilding(floorId: String, buildingId: String?, modifiedAt: Long): Int

    @Query(
        """
        UPDATE mp_floors
        SET isDeleted = 1, deletedAt = :deletedAt, modifiedAt = :deletedAt
        WHERE id = :floorId AND isDeleted = 0
        """
    )
    suspend fun softDeleteFloor(floorId: String, deletedAt: Long): Int

    @Query(
        """
        UPDATE mp_floors
        SET isDeleted = 0, deletedAt = NULL, modifiedAt = :restoredAt
        WHERE id = :floorId AND isDeleted = 1
        """
    )
    suspend fun restoreFloor(floorId: String, restoredAt: Long): Int

    @Query("DELETE FROM mp_floors WHERE id = :floorId")
    suspend fun permanentlyDeleteFloor(floorId: String): Int

    // -------------------------------------------------------------------------
    // ROOMS — ACTIVE (EXCLUDING SOFT-DELETED SELF OR ANCESTOR) & RAW QUERIES
    // -------------------------------------------------------------------------

    @Query(
        """
        SELECT r.* FROM mp_rooms r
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
        ORDER BY r.sortOrder ASC, r.createdAt ASC, r.id ASC
        """
    )
    fun observeActiveRooms(): Flow<List<MemoryPalaceRoomEntity>>

    @Query(
        """
        SELECT r.* FROM mp_rooms r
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
        ORDER BY r.sortOrder ASC, r.createdAt ASC, r.id ASC
        """
    )
    suspend fun getActiveRoomsOnce(): List<MemoryPalaceRoomEntity>

    @Query(
        """
        SELECT r.* FROM mp_rooms r
        INNER JOIN mp_floors f ON r.floorId = f.id
        LEFT JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE r.floorId = :floorId
          AND r.isDeleted = 0
          AND f.isDeleted = 0
          AND (
              f.buildingId IS NULL
              OR (
                  b.id IS NOT NULL
                  AND b.isDeleted = 0
                  AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
              )
          )
        ORDER BY r.sortOrder ASC, r.createdAt ASC, r.id ASC
        """
    )
    fun observeActiveRoomsInFloor(floorId: String): Flow<List<MemoryPalaceRoomEntity>>

    @Query(
        """
        SELECT r.* FROM mp_rooms r
        INNER JOIN mp_floors f ON r.floorId = f.id
        LEFT JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE r.floorId = :floorId
          AND r.isDeleted = 0
          AND f.isDeleted = 0
          AND (
              f.buildingId IS NULL
              OR (
                  b.id IS NOT NULL
                  AND b.isDeleted = 0
                  AND (b.areaId IS NULL OR (a.id IS NOT NULL AND a.isDeleted = 0))
              )
          )
        ORDER BY r.sortOrder ASC, r.createdAt ASC, r.id ASC
        """
    )
    suspend fun getActiveRoomsInFloorOnce(floorId: String): List<MemoryPalaceRoomEntity>

    @Query(
        """
        SELECT * FROM mp_rooms
        WHERE isDeleted = 0 AND floorId IS NULL
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observeStandaloneRooms(): Flow<List<MemoryPalaceRoomEntity>>

    @Query(
        """
        SELECT * FROM mp_rooms
        WHERE isDeleted = 0 AND floorId IS NULL
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getStandaloneRoomsOnce(): List<MemoryPalaceRoomEntity>

    @Query(
        """
        SELECT r.* FROM mp_rooms r
        LEFT JOIN mp_floors f ON r.floorId = f.id
        LEFT JOIN mp_buildings b ON f.buildingId = b.id
        LEFT JOIN mp_areas a ON b.areaId = a.id
        WHERE r.id = :roomId
          AND r.isDeleted = 0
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
        LIMIT 1
        """
    )
    suspend fun getActiveRoomById(roomId: String): MemoryPalaceRoomEntity?

    @Query("SELECT * FROM mp_rooms WHERE id = :roomId LIMIT 1")
    suspend fun getRoomByIdRaw(roomId: String): MemoryPalaceRoomEntity?

    @Query("SELECT * FROM mp_rooms WHERE isDeleted = 1 ORDER BY deletedAt DESC, id ASC")
    suspend fun getSoftDeletedRoomsOnce(): List<MemoryPalaceRoomEntity>

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_rooms WHERE isDeleted = 0 AND floorId = :floorId")
    suspend fun getMaxRoomSortOrderInFloor(floorId: String): Int

    @Query("SELECT COALESCE(MAX(sortOrder), -1) FROM mp_rooms WHERE isDeleted = 0 AND floorId IS NULL")
    suspend fun getMaxStandaloneRoomSortOrder(): Int

    @Query(
        """
        UPDATE mp_rooms
        SET name = :name,
            localX = :localX,
            localY = :localY,
            localZ = :localZ,
            rotationDegrees = :rotationDegrees,
            sortOrder = :sortOrder,
            modifiedAt = :modifiedAt
        WHERE id = :roomId AND isDeleted = 0
        """
    )
    suspend fun updateRoomDetails(
        roomId: String,
        name: String,
        localX: Double?,
        localY: Double?,
        localZ: Double?,
        rotationDegrees: Double,
        sortOrder: Int,
        modifiedAt: Long
    ): Int

    @Query(
        """
        UPDATE mp_rooms
        SET floorId = :floorId, modifiedAt = :modifiedAt
        WHERE id = :roomId AND isDeleted = 0
        """
    )
    suspend fun updateRoomFloor(roomId: String, floorId: String?, modifiedAt: Long): Int

    @Query(
        """
        UPDATE mp_rooms
        SET isDeleted = 1, deletedAt = :deletedAt, modifiedAt = :deletedAt
        WHERE id = :roomId AND isDeleted = 0
        """
    )
    suspend fun softDeleteRoom(roomId: String, deletedAt: Long): Int

    @Query(
        """
        UPDATE mp_rooms
        SET isDeleted = 0, deletedAt = NULL, modifiedAt = :restoredAt
        WHERE id = :roomId AND isDeleted = 1
        """
    )
    suspend fun restoreRoom(roomId: String, restoredAt: Long): Int

    @Query(
        """
        DELETE FROM mp_wall_openings
        WHERE wallId IN (SELECT id FROM mp_room_walls WHERE roomId = :roomId)
        """
    )
    suspend fun deleteWallOpeningsForRoom(roomId: String): Int

    @Query("DELETE FROM mp_rooms WHERE id = :roomId")
    suspend fun deleteRoomRow(roomId: String): Int

    /**
     * Permanently deletes a room and its owned blueprint/element records atomically.
     * Removes wall openings first because `mp_wall_openings -> mp_room_walls` intentionally keeps
     * `ON DELETE RESTRICT` to guard unconfirmed wall deletion. Deleting openings also cascades
     * `mp_door_connections`; deleting the room row cascades `mp_information_records`,
     * `mp_room_blueprints`, `mp_room_walls`, `mp_room_furniture`, `mp_furniture_cells`, and
     * `mp_spatial_links`.
     */
    @Transaction
    suspend fun permanentlyDeleteRoom(roomId: String): Int {
        deleteWallOpeningsForRoom(roomId)
        return deleteRoomRow(roomId)
    }
}
