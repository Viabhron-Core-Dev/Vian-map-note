package com.example.data.memorypalace

import com.example.data.db.MemoryPalaceBlueprintDao
import com.example.data.db.MemoryPalaceDao
import com.example.data.db.MemoryPalaceInformationDao
import com.example.data.db.MemoryPalaceInformationRecordEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Local-first repository for Memory Palace v12 Information records.
 *
 * Keeps Information records strictly distinct from Notes (`notes`), Tasks/Habits (`habits`),
 * and technical Info Card properties. Enforces:
 * - Multiple records per room or per element (wall, opening, furniture).
 * - Strict ownership validation (ROOM requires `elementId == null`; WALL/OPENING/FURNITURE
 *   require an existing element belonging to the specified active room).
 * - Records are preserved across room soft-delete/restore and removed on permanent deletion
 *   (via SQLite CASCADE for rooms and atomic `@Transaction` cleanup for walls, openings, and
 *   furniture inside [MemoryPalaceBlueprintDao]).
 */
class MemoryPalaceInformationRepository(
    private val memoryPalaceDao: MemoryPalaceDao,
    private val blueprintDao: MemoryPalaceBlueprintDao,
    private val informationDao: MemoryPalaceInformationDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    private val writeMutex = Mutex()

    // -------------------------------------------------------------------------
    // OBSERVERS & READS
    // -------------------------------------------------------------------------

    fun observeAllActiveRecords(): Flow<List<MemoryPalaceInformationRecord>> =
        informationDao.observeAllActiveRecords().map { list -> list.map { it.toDomain() } }

    fun observeRecordsForRoom(roomId: String): Flow<List<MemoryPalaceInformationRecord>> =
        informationDao.observeRecordsForRoom(roomId).map { list -> list.map { it.toDomain() } }

    suspend fun getRecordsForRoomOnce(roomId: String): List<MemoryPalaceInformationRecord> =
        informationDao.getRecordsForRoomOnce(roomId).map { it.toDomain() }

    fun observeRoomLevelRecords(roomId: String): Flow<List<MemoryPalaceInformationRecord>> =
        informationDao.observeRoomLevelRecords(roomId).map { list -> list.map { it.toDomain() } }

    suspend fun getRoomLevelRecordsOnce(roomId: String): List<MemoryPalaceInformationRecord> =
        informationDao.getRoomLevelRecordsOnce(roomId).map { it.toDomain() }

    fun observeRecordsForElement(
        roomId: String,
        ownerType: SpatialElementType,
        elementId: String
    ): Flow<List<MemoryPalaceInformationRecord>> =
        informationDao.observeRecordsForElement(
            roomId = roomId,
            ownerType = ownerType.storageKey,
            elementId = elementId
        ).map { list -> list.map { it.toDomain() } }

    suspend fun getRecordsForElementOnce(
        roomId: String,
        ownerType: SpatialElementType,
        elementId: String
    ): List<MemoryPalaceInformationRecord> =
        informationDao.getRecordsForElementOnce(
            roomId = roomId,
            ownerType = ownerType.storageKey,
            elementId = elementId
        ).map { it.toDomain() }

    suspend fun getRecordById(recordId: String): MemoryPalaceInformationRecord? =
        informationDao.getRecordById(recordId)?.toDomain()

    // -------------------------------------------------------------------------
    // CRUD (SERIALIZED)
    // -------------------------------------------------------------------------

    /**
     * Creates a new Information record.
     *
     * At least one of [title] or [body] must be non-blank after trimming.
     * For [SpatialElementType.ROOM], [elementId] must be `null`.
     * For WALL, OPENING, or FURNITURE, [elementId] must identify an existing element in [roomId].
     */
    suspend fun createRecord(
        roomId: String,
        ownerType: SpatialElementType,
        elementId: String? = null,
        title: String,
        body: String,
        sortOrder: Int? = null
    ): Result<MemoryPalaceInformationRecord> = writeMutex.withLock {
        runCatching {
            val validRoomId = requireValidId(roomId, "Room ID")
            val cleanTitle = title.trim()
            val cleanBody = body.trim()
            if (cleanTitle.isEmpty() && cleanBody.isEmpty()) {
                throw InformationValidationException(
                    InformationRecordErrorCode.EMPTY_CONTENT,
                    "Information record must have a non-blank title or body."
                )
            }

            memoryPalaceDao.getActiveRoomById(validRoomId)
                ?: throw InformationValidationException(
                    InformationRecordErrorCode.ROOM_NOT_FOUND,
                    "Active Room not found."
                )

            val resolvedElementId = validateOwnership(validRoomId, ownerType, elementId)
            val nextSortOrder = sortOrder ?: if (ownerType == SpatialElementType.ROOM) {
                informationDao.getMaxRoomLevelSortOrder(validRoomId) + 1
            } else {
                informationDao.getMaxElementSortOrder(
                    roomId = validRoomId,
                    ownerType = ownerType.storageKey,
                    elementId = resolvedElementId!!
                ) + 1
            }

            val now = clock()
            val entity = MemoryPalaceInformationRecordEntity(
                id = requireValidId(idGenerator(), "Information Record ID"),
                roomId = validRoomId,
                ownerType = ownerType.storageKey,
                elementId = resolvedElementId,
                title = cleanTitle,
                body = cleanBody,
                sortOrder = nextSortOrder,
                createdAt = now,
                modifiedAt = now
            )
            informationDao.insertRecord(entity)
            entity.toDomain()
        }
    }

    suspend fun updateRecord(
        recordId: String,
        title: String,
        body: String,
        sortOrder: Int? = null
    ): Result<MemoryPalaceInformationRecord> = writeMutex.withLock {
        runCatching {
            val validRecordId = requireValidId(recordId, "Information Record ID")
            val existing = informationDao.getRecordById(validRecordId)
                ?: throw InformationValidationException(
                    InformationRecordErrorCode.RECORD_NOT_FOUND,
                    "Information record not found."
                )
            memoryPalaceDao.getActiveRoomById(existing.roomId)
                ?: throw InformationValidationException(
                    InformationRecordErrorCode.ROOM_NOT_FOUND,
                    "Active owning Room not found."
                )

            val cleanTitle = title.trim()
            val cleanBody = body.trim()
            if (cleanTitle.isEmpty() && cleanBody.isEmpty()) {
                throw InformationValidationException(
                    InformationRecordErrorCode.EMPTY_CONTENT,
                    "Information record must have a non-blank title or body."
                )
            }

            val nextSortOrder = sortOrder ?: existing.sortOrder
            val now = clock()
            val rows = informationDao.updateRecord(
                recordId = validRecordId,
                title = cleanTitle,
                body = cleanBody,
                sortOrder = nextSortOrder,
                modifiedAt = now
            )
            if (rows == 0) {
                throw InformationValidationException(
                    InformationRecordErrorCode.RECORD_NOT_FOUND,
                    "Information record not found."
                )
            }
            existing.copy(
                title = cleanTitle,
                body = cleanBody,
                sortOrder = nextSortOrder,
                modifiedAt = now
            ).toDomain()
        }
    }

    suspend fun deleteRecord(recordId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            val validRecordId = requireValidId(recordId, "Information Record ID")
            val existing = informationDao.getRecordById(validRecordId) ?: return@runCatching false
            memoryPalaceDao.getActiveRoomById(existing.roomId)
                ?: throw InformationValidationException(
                    InformationRecordErrorCode.ROOM_NOT_FOUND,
                    "Active owning Room not found."
                )
            informationDao.deleteRecordById(validRecordId) > 0
        }
    }

    // -------------------------------------------------------------------------
    // INTERNAL VALIDATION
    // -------------------------------------------------------------------------

    private suspend fun validateOwnership(
        roomId: String,
        ownerType: SpatialElementType,
        elementId: String?
    ): String? {
        return when (ownerType) {
            SpatialElementType.ROOM -> {
                if (elementId != null) {
                    throw InformationValidationException(
                        InformationRecordErrorCode.INVALID_OWNERSHIP,
                        "ROOM-level Information records must have a null elementId."
                    )
                }
                null
            }
            SpatialElementType.WALL -> {
                val validElementId = requireNonBlankElementId(ownerType, elementId)
                val wall = blueprintDao.getWallById(validElementId)
                    ?: throw InformationValidationException(
                        InformationRecordErrorCode.ELEMENT_NOT_FOUND,
                        "Owning wall not found."
                    )
                if (wall.roomId != roomId) {
                    throw InformationValidationException(
                        InformationRecordErrorCode.ELEMENT_WRONG_ROOM,
                        "Owning wall belongs to a different room."
                    )
                }
                validElementId
            }
            SpatialElementType.OPENING -> {
                val validElementId = requireNonBlankElementId(ownerType, elementId)
                val opening = blueprintDao.getOpeningById(validElementId)
                    ?: throw InformationValidationException(
                        InformationRecordErrorCode.ELEMENT_NOT_FOUND,
                        "Owning opening not found."
                    )
                val wall = blueprintDao.getWallById(opening.wallId)
                    ?: throw InformationValidationException(
                        InformationRecordErrorCode.ELEMENT_NOT_FOUND,
                        "Parent wall for opening not found."
                    )
                if (wall.roomId != roomId) {
                    throw InformationValidationException(
                        InformationRecordErrorCode.ELEMENT_WRONG_ROOM,
                        "Owning opening belongs to a different room."
                    )
                }
                validElementId
            }
            SpatialElementType.FURNITURE -> {
                val validElementId = requireNonBlankElementId(ownerType, elementId)
                val item = blueprintDao.getFurnitureById(validElementId)
                    ?: throw InformationValidationException(
                        InformationRecordErrorCode.ELEMENT_NOT_FOUND,
                        "Owning furniture item not found."
                    )
                if (item.roomId != roomId) {
                    throw InformationValidationException(
                        InformationRecordErrorCode.ELEMENT_WRONG_ROOM,
                        "Owning furniture item belongs to a different room."
                    )
                }
                validElementId
            }
        }
    }

    private fun requireNonBlankElementId(ownerType: SpatialElementType, elementId: String?): String {
        val trimmed = elementId?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            throw InformationValidationException(
                InformationRecordErrorCode.INVALID_OWNERSHIP,
                "${ownerType.displayLabel}-level Information records require a non-blank elementId."
            )
        }
        return trimmed
    }

    private fun requireValidId(id: String, label: String): String {
        val trimmed = id.trim()
        if (trimmed.isEmpty()) {
            throw InformationValidationException(
                InformationRecordErrorCode.INVALID_ID,
                "$label must not be blank."
            )
        }
        return trimmed
    }
}
