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
 * Persistent Memory Palace Information record (v12).
 *
 * Intentionally distinct from:
 * - Standalone Notes (`notes` / `note_checklist_items`)
 * - Tasks & Habits (`habits` / `task_progress_logs`)
 * - Technical Info Card properties (`description`, `material`, `propertiesText`, `label`)
 *
 * Ownership model:
 * - [roomId] always references `mp_rooms(id)` with `ON DELETE CASCADE`, so room-level
 *   Information works even before a blueprint exists, survives soft-delete/restore, and
 *   is automatically cleaned up when a room is permanently deleted.
 * - [ownerType] is `"ROOM"`, `"WALL"`, `"OPENING"`, or `"FURNITURE"`.
 * - [elementId] is `null` strictly when [ownerType] is `"ROOM"`, and otherwise holds the
 *   stable ID of the owning wall, opening, or furniture item inside [roomId].
 */
@Entity(
    tableName = "mp_information_records",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceRoomEntity::class,
            parentColumns = ["id"],
            childColumns = ["roomId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["roomId"]),
        Index(value = ["roomId", "sortOrder"]),
        Index(value = ["roomId", "ownerType", "elementId", "sortOrder"])
    ]
)
data class MemoryPalaceInformationRecordEntity(
    @PrimaryKey val id: String,
    val roomId: String,
    val ownerType: String,
    val elementId: String? = null,
    val title: String,
    val body: String,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val modifiedAt: Long
)

/**
 * Explicit room-to-room doorway connection (v12).
 *
 * Stores ONLY explicit links between two distinct `DOOR` openings belonging to different rooms.
 * Endpoints are always canonicalized so `openingAId < openingBId` prior to insertion,
 * preventing reversed duplicates. Individual unique indexes on `openingAId` and `openingBId`
 * plus repository validation across both columns ensure a door participates in at most one
 * connection.
 *
 * Authoritative room ownership is resolved through `mp_wall_openings -> mp_room_walls -> mp_rooms`
 * rather than duplicated here.
 */
@Entity(
    tableName = "mp_door_connections",
    foreignKeys = [
        ForeignKey(
            entity = MemoryPalaceOpeningEntity::class,
            parentColumns = ["id"],
            childColumns = ["openingAId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = MemoryPalaceOpeningEntity::class,
            parentColumns = ["id"],
            childColumns = ["openingBId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["openingAId"], unique = true),
        Index(value = ["openingBId"], unique = true),
        Index(value = ["openingAId", "openingBId"], unique = true)
    ]
)
data class MemoryPalaceDoorConnectionEntity(
    @PrimaryKey val id: String,
    val openingAId: String,
    val openingBId: String,
    val createdAt: Long,
    val modifiedAt: Long
)

/**
 * Projection joining an explicit door connection with authoritative wall & room metadata.
 */
data class DoorConnectionResolvedRow(
    val id: String,
    val openingAId: String,
    val wallAId: String,
    val roomAId: String,
    val roomAName: String,
    val roomAIsDeleted: Boolean,
    val openingBId: String,
    val wallBId: String,
    val roomBId: String,
    val roomBName: String,
    val roomBIsDeleted: Boolean,
    val createdAt: Long,
    val modifiedAt: Long
)

@Dao
interface MemoryPalaceInformationDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRecord(record: MemoryPalaceInformationRecordEntity)

    @Upsert
    suspend fun upsertRecord(record: MemoryPalaceInformationRecordEntity)

    @Query("SELECT * FROM mp_information_records WHERE id = :recordId LIMIT 1")
    suspend fun getRecordById(recordId: String): MemoryPalaceInformationRecordEntity?

    @Query(
        """
        SELECT ir.* FROM mp_information_records ir
        INNER JOIN mp_rooms r ON ir.roomId = r.id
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
        ORDER BY ir.sortOrder ASC, ir.createdAt ASC, ir.id ASC
        """
    )
    fun observeAllActiveRecords(): Flow<List<MemoryPalaceInformationRecordEntity>>

    @Query(
        """
        SELECT * FROM mp_information_records
        WHERE roomId = :roomId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observeRecordsForRoom(roomId: String): Flow<List<MemoryPalaceInformationRecordEntity>>

    @Query(
        """
        SELECT * FROM mp_information_records
        WHERE roomId = :roomId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getRecordsForRoomOnce(roomId: String): List<MemoryPalaceInformationRecordEntity>

    @Query(
        """
        SELECT * FROM mp_information_records
        WHERE roomId = :roomId
          AND ownerType = 'ROOM'
          AND elementId IS NULL
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observeRoomLevelRecords(roomId: String): Flow<List<MemoryPalaceInformationRecordEntity>>

    @Query(
        """
        SELECT * FROM mp_information_records
        WHERE roomId = :roomId
          AND ownerType = 'ROOM'
          AND elementId IS NULL
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getRoomLevelRecordsOnce(roomId: String): List<MemoryPalaceInformationRecordEntity>

    @Query(
        """
        SELECT * FROM mp_information_records
        WHERE roomId = :roomId
          AND ownerType = :ownerType
          AND elementId = :elementId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    fun observeRecordsForElement(
        roomId: String,
        ownerType: String,
        elementId: String
    ): Flow<List<MemoryPalaceInformationRecordEntity>>

    @Query(
        """
        SELECT * FROM mp_information_records
        WHERE roomId = :roomId
          AND ownerType = :ownerType
          AND elementId = :elementId
        ORDER BY sortOrder ASC, createdAt ASC, id ASC
        """
    )
    suspend fun getRecordsForElementOnce(
        roomId: String,
        ownerType: String,
        elementId: String
    ): List<MemoryPalaceInformationRecordEntity>

    @Query(
        """
        SELECT COALESCE(MAX(sortOrder), -1) FROM mp_information_records
        WHERE roomId = :roomId
          AND ownerType = 'ROOM'
          AND elementId IS NULL
        """
    )
    suspend fun getMaxRoomLevelSortOrder(roomId: String): Int

    @Query(
        """
        SELECT COALESCE(MAX(sortOrder), -1) FROM mp_information_records
        WHERE roomId = :roomId
          AND ownerType = :ownerType
          AND elementId = :elementId
        """
    )
    suspend fun getMaxElementSortOrder(
        roomId: String,
        ownerType: String,
        elementId: String
    ): Int

    @Query(
        """
        UPDATE mp_information_records
        SET title = :title,
            body = :body,
            sortOrder = :sortOrder,
            modifiedAt = :modifiedAt
        WHERE id = :recordId
        """
    )
    suspend fun updateRecord(
        recordId: String,
        title: String,
        body: String,
        sortOrder: Int,
        modifiedAt: Long
    ): Int

    @Query("DELETE FROM mp_information_records WHERE id = :recordId")
    suspend fun deleteRecordById(recordId: String): Int

    @Query(
        """
        DELETE FROM mp_information_records
        WHERE roomId = :roomId
          AND ownerType = :ownerType
          AND elementId = :elementId
        """
    )
    suspend fun deleteRecordsForElement(
        roomId: String,
        ownerType: String,
        elementId: String
    ): Int

    @Query("DELETE FROM mp_information_records WHERE roomId = :roomId")
    suspend fun deleteRecordsForRoom(roomId: String): Int
}

@Dao
interface MemoryPalaceDoorConnectionDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertConnection(connection: MemoryPalaceDoorConnectionEntity)

    @Query("SELECT * FROM mp_door_connections WHERE id = :connectionId LIMIT 1")
    suspend fun getById(connectionId: String): MemoryPalaceDoorConnectionEntity?

    @Query(
        """
        SELECT * FROM mp_door_connections
        WHERE openingAId = :openingId OR openingBId = :openingId
        LIMIT 1
        """
    )
    suspend fun findForOpening(openingId: String): MemoryPalaceDoorConnectionEntity?

    @Query(
        """
        SELECT * FROM mp_door_connections
        WHERE openingAId IN (:firstOpeningId, :secondOpeningId)
           OR openingBId IN (:firstOpeningId, :secondOpeningId)
        """
    )
    suspend fun findAnyTouchingOpenings(
        firstOpeningId: String,
        secondOpeningId: String
    ): List<MemoryPalaceDoorConnectionEntity>

    @Query("SELECT * FROM mp_door_connections ORDER BY createdAt ASC, id ASC")
    fun observeAllRaw(): Flow<List<MemoryPalaceDoorConnectionEntity>>

    @Query("SELECT * FROM mp_door_connections ORDER BY createdAt ASC, id ASC")
    suspend fun getAllRawOnce(): List<MemoryPalaceDoorConnectionEntity>

    @Query(
        """
        SELECT c.id AS id,
               c.openingAId AS openingAId,
               wA.id AS wallAId,
               rA.id AS roomAId,
               rA.name AS roomAName,
               rA.isDeleted AS roomAIsDeleted,
               c.openingBId AS openingBId,
               wB.id AS wallBId,
               rB.id AS roomBId,
               rB.name AS roomBName,
               rB.isDeleted AS roomBIsDeleted,
               c.createdAt AS createdAt,
               c.modifiedAt AS modifiedAt
        FROM mp_door_connections c
        INNER JOIN mp_wall_openings oA ON c.openingAId = oA.id
        INNER JOIN mp_room_walls wA ON oA.wallId = wA.id
        INNER JOIN mp_rooms rA ON wA.roomId = rA.id
        INNER JOIN mp_wall_openings oB ON c.openingBId = oB.id
        INNER JOIN mp_room_walls wB ON oB.wallId = wB.id
        INNER JOIN mp_rooms rB ON wB.roomId = rB.id
        WHERE wA.roomId = :roomId OR wB.roomId = :roomId
        ORDER BY c.createdAt ASC, c.id ASC
        """
    )
    fun observeResolvedConnectionsForRoom(roomId: String): Flow<List<DoorConnectionResolvedRow>>

    @Query(
        """
        SELECT c.id AS id,
               c.openingAId AS openingAId,
               wA.id AS wallAId,
               rA.id AS roomAId,
               rA.name AS roomAName,
               rA.isDeleted AS roomAIsDeleted,
               c.openingBId AS openingBId,
               wB.id AS wallBId,
               rB.id AS roomBId,
               rB.name AS roomBName,
               rB.isDeleted AS roomBIsDeleted,
               c.createdAt AS createdAt,
               c.modifiedAt AS modifiedAt
        FROM mp_door_connections c
        INNER JOIN mp_wall_openings oA ON c.openingAId = oA.id
        INNER JOIN mp_room_walls wA ON oA.wallId = wA.id
        INNER JOIN mp_rooms rA ON wA.roomId = rA.id
        INNER JOIN mp_wall_openings oB ON c.openingBId = oB.id
        INNER JOIN mp_room_walls wB ON oB.wallId = wB.id
        INNER JOIN mp_rooms rB ON wB.roomId = rB.id
        WHERE wA.roomId = :roomId OR wB.roomId = :roomId
        ORDER BY c.createdAt ASC, c.id ASC
        """
    )
    suspend fun getResolvedConnectionsForRoomOnce(roomId: String): List<DoorConnectionResolvedRow>

    @Query("DELETE FROM mp_door_connections WHERE id = :connectionId")
    suspend fun deleteById(connectionId: String): Int

    @Query("DELETE FROM mp_door_connections WHERE openingAId = :openingId OR openingBId = :openingId")
    suspend fun deleteForOpening(openingId: String): Int

    @Query(
        """
        DELETE FROM mp_door_connections
        WHERE openingAId IN (SELECT id FROM mp_wall_openings WHERE wallId = :wallId)
           OR openingBId IN (SELECT id FROM mp_wall_openings WHERE wallId = :wallId)
        """
    )
    suspend fun deleteForWall(wallId: String): Int

    @Query(
        """
        DELETE FROM mp_door_connections
        WHERE openingAId IN (
            SELECT o.id FROM mp_wall_openings o
            INNER JOIN mp_room_walls w ON o.wallId = w.id
            WHERE w.roomId = :roomId
        )
           OR openingBId IN (
            SELECT o.id FROM mp_wall_openings o
            INNER JOIN mp_room_walls w ON o.wallId = w.id
            WHERE w.roomId = :roomId
        )
        """
    )
    suspend fun deleteForRoom(roomId: String): Int

    @Transaction
    suspend fun insertValidatedConnection(
        connection: MemoryPalaceDoorConnectionEntity
    ) {
        insertConnection(connection)
    }
}
