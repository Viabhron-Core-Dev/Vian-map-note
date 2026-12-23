package com.example.data.memorypalace

import com.example.data.db.MemoryPalaceBlueprintDao
import com.example.data.db.MemoryPalaceDao
import com.example.data.db.MemoryPalaceDoorConnectionDao
import com.example.data.db.MemoryPalaceDoorConnectionEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Local-first repository for explicit room-to-room doorway connections (v12).
 *
 * Enforces:
 * - Only explicit links between two distinct `DOOR` openings (never windows).
 * - Endpoints belong to different active rooms (resolved authoritatively via opening -> wall -> room).
 * - Canonical endpoint ordering (`openingAId < openingBId`) prevents reversed duplicates.
 * - Each door opening may participate in at most one connection across both columns.
 * - Never infers connections from geometry or proximity.
 */
class MemoryPalaceDoorConnectionRepository(
    private val memoryPalaceDao: MemoryPalaceDao,
    private val blueprintDao: MemoryPalaceBlueprintDao,
    private val doorConnectionDao: MemoryPalaceDoorConnectionDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    private val writeMutex = Mutex()

    // -------------------------------------------------------------------------
    // OBSERVERS & READS
    // -------------------------------------------------------------------------

    fun observeAllConnections(): Flow<List<DoorConnection>> =
        doorConnectionDao.observeAllRaw().map { list -> list.map { it.toDomain() } }

    suspend fun getAllConnectionsOnce(): List<DoorConnection> =
        doorConnectionDao.getAllRawOnce().map { it.toDomain() }

    suspend fun getConnectionById(connectionId: String): DoorConnection? =
        doorConnectionDao.getById(connectionId)?.toDomain()

    suspend fun getConnectionForOpening(openingId: String): DoorConnection? =
        doorConnectionDao.findForOpening(openingId)?.toDomain()

    /**
     * Observes explicit door connections attached to [roomId] from [roomId]'s perspective.
     * When [includeInactiveNeighbors] is false (default), connections whose neighboring room
     * is soft-deleted or under a soft-deleted ancestor are filtered out.
     */
    fun observeConnectionsForRoom(
        roomId: String,
        includeInactiveNeighbors: Boolean = false
    ): Flow<List<RoomNeighborConnection>> =
        doorConnectionDao.observeResolvedConnectionsForRoom(roomId).map { rows ->
            resolveNeighborConnections(roomId, rows, includeInactiveNeighbors)
        }

    suspend fun getConnectionsForRoomOnce(
        roomId: String,
        includeInactiveNeighbors: Boolean = false
    ): List<RoomNeighborConnection> {
        val rows = doorConnectionDao.getResolvedConnectionsForRoomOnce(roomId)
        return resolveNeighborConnections(roomId, rows, includeInactiveNeighbors)
    }

    // -------------------------------------------------------------------------
    // CONNECT / DISCONNECT (SERIALIZED)
    // -------------------------------------------------------------------------

    suspend fun connectDoors(
        firstOpeningId: String,
        secondOpeningId: String
    ): Result<DoorConnection> = writeMutex.withLock {
        runCatching {
            val validFirstId = requireValidId(firstOpeningId, "First opening ID")
            val validSecondId = requireValidId(secondOpeningId, "Second opening ID")

            if (validFirstId == validSecondId) {
                throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.SELF_CONNECTION,
                    "A door cannot be connected to itself."
                )
            }

            // Canonicalize so (d1, d2) and (d2, d1) always occupy the same column order
            val (openingAId, openingBId) = if (validFirstId < validSecondId) {
                validFirstId to validSecondId
            } else {
                validSecondId to validFirstId
            }

            val openingA = blueprintDao.getOpeningById(openingAId)
                ?: throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.OPENING_NOT_FOUND,
                    "Opening $openingAId not found."
                )
            val openingB = blueprintDao.getOpeningById(openingBId)
                ?: throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.OPENING_NOT_FOUND,
                    "Opening $openingBId not found."
                )

            if (BlueprintOpeningType.fromStorageKey(openingA.openingType) != BlueprintOpeningType.DOOR) {
                throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.OPENING_NOT_DOOR,
                    "Opening $openingAId is not a door. Only door openings can be connected."
                )
            }
            if (BlueprintOpeningType.fromStorageKey(openingB.openingType) != BlueprintOpeningType.DOOR) {
                throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.OPENING_NOT_DOOR,
                    "Opening $openingBId is not a door. Only door openings can be connected."
                )
            }

            val wallA = blueprintDao.getWallById(openingA.wallId)
                ?: throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.WALL_NOT_FOUND,
                    "Owning wall for opening $openingAId not found."
                )
            val wallB = blueprintDao.getWallById(openingB.wallId)
                ?: throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.WALL_NOT_FOUND,
                    "Owning wall for opening $openingBId not found."
                )

            memoryPalaceDao.getActiveRoomById(wallA.roomId)
                ?: throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.ROOM_NOT_FOUND,
                    "Active room for opening $openingAId not found."
                )
            memoryPalaceDao.getActiveRoomById(wallB.roomId)
                ?: throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.ROOM_NOT_FOUND,
                    "Active room for opening $openingBId not found."
                )

            if (wallA.roomId == wallB.roomId) {
                throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.SAME_ROOM,
                    "Cannot connect two doors that belong to the same room."
                )
            }

            val existingConflicts = doorConnectionDao.findAnyTouchingOpenings(openingAId, openingBId)
            if (existingConflicts.isNotEmpty()) {
                val exactDuplicate = existingConflicts.any {
                    it.openingAId == openingAId && it.openingBId == openingBId
                }
                if (exactDuplicate) {
                    throw DoorConnectionValidationException(
                        DoorConnectionErrorCode.DUPLICATE_CONNECTION,
                        "These two doors are already connected."
                    )
                }
                throw DoorConnectionValidationException(
                    DoorConnectionErrorCode.DOOR_ALREADY_CONNECTED,
                    "One or both doors are already connected to another doorway."
                )
            }

            val now = clock()
            val entity = MemoryPalaceDoorConnectionEntity(
                id = requireValidId(idGenerator(), "Connection ID"),
                openingAId = openingAId,
                openingBId = openingBId,
                createdAt = now,
                modifiedAt = now
            )
            doorConnectionDao.insertValidatedConnection(entity)
            entity.toDomain()
        }
    }

    suspend fun disconnect(connectionId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            val validId = requireValidId(connectionId, "Connection ID")
            doorConnectionDao.deleteById(validId) > 0
        }
    }

    suspend fun disconnectByOpening(openingId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            val validId = requireValidId(openingId, "Opening ID")
            doorConnectionDao.deleteForOpening(validId) > 0
        }
    }

    // -------------------------------------------------------------------------
    // INTERNAL HELPERS
    // -------------------------------------------------------------------------

    private suspend fun resolveNeighborConnections(
        perspectiveRoomId: String,
        rows: List<com.example.data.db.DoorConnectionResolvedRow>,
        includeInactiveNeighbors: Boolean
    ): List<RoomNeighborConnection> {
        val result = ArrayList<RoomNeighborConnection>(rows.size)
        for (row in rows) {
            val neighborRoomId = if (row.roomAId == perspectiveRoomId) row.roomBId else row.roomAId
            val neighborActive = memoryPalaceDao.getActiveRoomById(neighborRoomId) != null
            if (!includeInactiveNeighbors && !neighborActive) continue
            result.add(row.toNeighborConnection(perspectiveRoomId, neighborActive))
        }
        return result
    }

    private fun requireValidId(id: String, label: String): String {
        val trimmed = id.trim()
        if (trimmed.isEmpty()) {
            throw DoorConnectionValidationException(
                DoorConnectionErrorCode.INVALID_ID,
                "$label must not be blank."
            )
        }
        return trimmed
    }
}
