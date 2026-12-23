package com.example.data.memorypalace

import com.example.data.db.DoorConnectionResolvedRow
import com.example.data.db.MemoryPalaceDoorConnectionEntity
import com.example.data.db.MemoryPalaceInformationRecordEntity

/**
 * Domain models and explicit validation error codes for Memory Palace v12 Data Foundation:
 * - Persistent Information records (distinct from Notes, Tasks/Habits, and technical Info Card fields)
 * - Explicit room-to-room doorway connections (door openings only, different rooms)
 */
data class MemoryPalaceInformationRecord(
    val id: String,
    val roomId: String,
    val ownerType: SpatialElementType,
    val elementId: String?,
    val title: String,
    val body: String,
    val sortOrder: Int,
    val createdAt: Long,
    val modifiedAt: Long
)

enum class InformationRecordErrorCode {
    INVALID_ID,
    EMPTY_CONTENT,
    ROOM_NOT_FOUND,
    INVALID_OWNERSHIP,
    ELEMENT_NOT_FOUND,
    ELEMENT_WRONG_ROOM,
    RECORD_NOT_FOUND
}

class InformationValidationException(
    val code: InformationRecordErrorCode,
    override val message: String
) : IllegalArgumentException(message)

data class DoorConnection(
    val id: String,
    val openingAId: String,
    val openingBId: String,
    val createdAt: Long,
    val modifiedAt: Long
)

data class RoomNeighborConnection(
    val connectionId: String,
    val localOpeningId: String,
    val localWallId: String,
    val localRoomId: String,
    val neighborOpeningId: String,
    val neighborWallId: String,
    val neighborRoomId: String,
    val neighborRoomName: String,
    val isNeighborActive: Boolean,
    val createdAt: Long,
    val modifiedAt: Long
)

enum class DoorConnectionErrorCode {
    INVALID_ID,
    SELF_CONNECTION,
    OPENING_NOT_FOUND,
    OPENING_NOT_DOOR,
    WALL_NOT_FOUND,
    ROOM_NOT_FOUND,
    SAME_ROOM,
    DUPLICATE_CONNECTION,
    DOOR_ALREADY_CONNECTED
}

class DoorConnectionValidationException(
    val code: DoorConnectionErrorCode,
    override val message: String
) : IllegalArgumentException(message)

// -----------------------------------------------------------------------------
// ENTITY <-> DOMAIN MAPPERS
// -----------------------------------------------------------------------------

internal fun MemoryPalaceInformationRecordEntity.toDomain(): MemoryPalaceInformationRecord =
    MemoryPalaceInformationRecord(
        id = id,
        roomId = roomId,
        ownerType = SpatialElementType.fromStorageKey(ownerType),
        elementId = elementId,
        title = title,
        body = body,
        sortOrder = sortOrder,
        createdAt = createdAt,
        modifiedAt = modifiedAt
    )

internal fun MemoryPalaceDoorConnectionEntity.toDomain(): DoorConnection = DoorConnection(
    id = id,
    openingAId = openingAId,
    openingBId = openingBId,
    createdAt = createdAt,
    modifiedAt = modifiedAt
)

internal fun DoorConnectionResolvedRow.toNeighborConnection(
    perspectiveRoomId: String,
    isNeighborActive: Boolean
): RoomNeighborConnection {
    val isLocalA = roomAId == perspectiveRoomId
    return if (isLocalA) {
        RoomNeighborConnection(
            connectionId = id,
            localOpeningId = openingAId,
            localWallId = wallAId,
            localRoomId = roomAId,
            neighborOpeningId = openingBId,
            neighborWallId = wallBId,
            neighborRoomId = roomBId,
            neighborRoomName = roomBName,
            isNeighborActive = isNeighborActive,
            createdAt = createdAt,
            modifiedAt = modifiedAt
        )
    } else {
        RoomNeighborConnection(
            connectionId = id,
            localOpeningId = openingBId,
            localWallId = wallBId,
            localRoomId = roomBId,
            neighborOpeningId = openingAId,
            neighborWallId = wallAId,
            neighborRoomId = roomAId,
            neighborRoomName = roomAName,
            isNeighborActive = isNeighborActive,
            createdAt = createdAt,
            modifiedAt = modifiedAt
        )
    }
}
