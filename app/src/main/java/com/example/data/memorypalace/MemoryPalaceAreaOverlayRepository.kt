package com.example.data.memorypalace

import com.example.data.db.MemoryPalaceAreaOverlayDao
import com.example.data.db.MemoryPalaceAreaPathEntity
import com.example.data.db.MemoryPalaceAreaPathVertexEntity
import com.example.data.db.MemoryPalaceAreaPointEntity
import com.example.data.db.MemoryPalaceDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/**
 * Repository for Area-level spatial overlays (v13):
 * - [AreaPoint] markers in local Area inches (independent of GPS)
 * - [AreaPath] / road polylines with ordered [AreaPathVertex] coordinates
 */
class MemoryPalaceAreaOverlayRepository(
    private val memoryPalaceDao: MemoryPalaceDao,
    private val overlayDao: MemoryPalaceAreaOverlayDao,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val idGenerator: () -> String = { UUID.randomUUID().toString() }
) {
    private val writeMutex = Mutex()

    companion object {
        const val MAX_NAME_LENGTH = 120
        const val MAX_WIDTH_INCHES = 12_000.0
    }

    // -------------------------------------------------------------------------
    // OBSERVERS & SNAPSHOT READS
    // -------------------------------------------------------------------------

    fun observePointsForArea(areaId: String): Flow<List<AreaPoint>> =
        overlayDao.observePointsForArea(areaId).map { list -> list.map { it.toDomain() } }

    suspend fun getPointsForAreaOnce(areaId: String): List<AreaPoint> =
        overlayDao.getPointsForAreaOnce(areaId).map { it.toDomain() }

    fun observePathsForArea(areaId: String): Flow<List<AreaPath>> =
        combine(
            overlayDao.observePathsForArea(areaId),
            overlayDao.observeVerticesForArea(areaId)
        ) { paths, vertices ->
            val byPath = vertices.map { it.toDomain() }.groupBy { it.pathId }
            paths.map { entity -> entity.toDomain(byPath[entity.id].orEmpty()) }
        }

    suspend fun getPathsForAreaOnce(areaId: String): List<AreaPath> {
        val paths = overlayDao.getPathsForAreaOnce(areaId)
        val byPath = overlayDao.getVerticesForAreaOnce(areaId).map { it.toDomain() }.groupBy { it.pathId }
        return paths.map { entity -> entity.toDomain(byPath[entity.id].orEmpty()) }
    }

    fun observeAreaOverlays(areaId: String): Flow<AreaOverlaySnapshot> =
        combine(
            observePointsForArea(areaId),
            observePathsForArea(areaId)
        ) { points, paths ->
            AreaOverlaySnapshot(areaId = areaId, points = points, paths = paths)
        }

    suspend fun countPathsReferencingPoint(pointId: String): Int =
        overlayDao.countPathsReferencingPoint(pointId)

    // -------------------------------------------------------------------------
    // AREA POINT CRUD
    // -------------------------------------------------------------------------

    suspend fun createPoint(draft: AreaPointDraft): Result<AreaPoint> = writeMutex.withLock {
        runCatching {
            val cleanAreaId = requireValidId(draft.areaId, "Area ID")
            requireActiveArea(cleanAreaId)
            val cleanName = normalizeName(draft.name, "Point")
            validateLocalCoordinates(draft.localXInches, draft.localYInches)

            val now = clock()
            val id = requireValidId(idGenerator(), "Point ID")
            val sortOrder = draft.sortOrder ?: (overlayDao.getMaxPointSortOrder(cleanAreaId) + 1)
            val entity = MemoryPalaceAreaPointEntity(
                id = id,
                areaId = cleanAreaId,
                name = cleanName,
                category = draft.category.name,
                localX = draft.localXInches,
                localY = draft.localYInches,
                sortOrder = sortOrder,
                createdAt = now,
                modifiedAt = now
            )
            overlayDao.insertPoint(entity)
            entity.toDomain()
        }
    }

    suspend fun updatePoint(
        pointId: String,
        name: String? = null,
        category: AreaPointCategory? = null,
        localXInches: Double? = null,
        localYInches: Double? = null
    ): Result<AreaPoint> = writeMutex.withLock {
        runCatching {
            val cleanPointId = requireValidId(pointId, "Point ID")
            val existing = overlayDao.getPointById(cleanPointId)
                ?: throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.POINT_NOT_FOUND,
                    "Area Point not found."
                )
            requireActiveArea(existing.areaId)

            val nextName = if (name != null) normalizeName(name, "Point") else existing.name
            val nextCategory = category?.name ?: existing.category
            val nextX = localXInches ?: existing.localX
            val nextY = localYInches ?: existing.localY
            validateLocalCoordinates(nextX, nextY)

            val now = clock()
            val rows = overlayDao.updatePoint(
                pointId = existing.id,
                name = nextName,
                category = nextCategory,
                localX = nextX,
                localY = nextY,
                sortOrder = existing.sortOrder,
                modifiedAt = now
            )
            check(rows > 0) { "Failed to update Area Point." }
            existing.copy(
                name = nextName,
                category = nextCategory,
                localX = nextX,
                localY = nextY,
                modifiedAt = now
            ).toDomain()
        }
    }

    suspend fun deletePoint(pointId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            val cleanPointId = requireValidId(pointId, "Point ID")
            overlayDao.deletePointById(cleanPointId) > 0
        }
    }

    // -------------------------------------------------------------------------
    // AREA PATH CRUD & VERTEX EDITING
    // -------------------------------------------------------------------------

    suspend fun createPath(draft: AreaPathDraft): Result<AreaPath> = writeMutex.withLock {
        runCatching {
            val cleanAreaId = requireValidId(draft.areaId, "Area ID")
            requireActiveArea(cleanAreaId)
            val cleanName = normalizeName(draft.name, "Path")
            validateOptionalWidth(draft.widthInches)
            if (draft.vertices.size < 2) {
                throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.INSUFFICIENT_VERTICES,
                    "A path requires at least 2 vertices."
                )
            }
            for (v in draft.vertices) {
                validateLocalCoordinates(v.localXInches, v.localYInches)
                validateOptionalPointReference(v.pointId, cleanAreaId)
            }

            val now = clock()
            val pathId = requireValidId(idGenerator(), "Path ID")
            val sortOrder = draft.sortOrder ?: (overlayDao.getMaxPathSortOrder(cleanAreaId) + 1)
            val pathEntity = MemoryPalaceAreaPathEntity(
                id = pathId,
                areaId = cleanAreaId,
                name = cleanName,
                pathType = draft.pathType.name,
                widthInches = draft.widthInches,
                sortOrder = sortOrder,
                createdAt = now,
                modifiedAt = now
            )
            val vertexEntities = draft.vertices.mapIndexed { idx, v ->
                MemoryPalaceAreaPathVertexEntity(
                    id = requireValidId(idGenerator(), "Vertex ID"),
                    pathId = pathId,
                    orderIndex = idx,
                    localX = v.localXInches,
                    localY = v.localYInches,
                    pointId = v.pointId?.trim()?.takeIf { it.isNotEmpty() },
                    createdAt = now,
                    modifiedAt = now
                )
            }
            overlayDao.createPathWithVerticesTransaction(pathEntity, vertexEntities)
            pathEntity.toDomain(vertexEntities.map { it.toDomain() })
        }
    }

    suspend fun updatePathMetadata(
        pathId: String,
        name: String? = null,
        pathType: AreaPathType? = null,
        widthInches: Double? = null,
        updateWidth: Boolean = false
    ): Result<AreaPath> = writeMutex.withLock {
        runCatching {
            val cleanPathId = requireValidId(pathId, "Path ID")
            val existing = overlayDao.getPathById(cleanPathId)
                ?: throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.PATH_NOT_FOUND,
                    "Area Path not found."
                )
            requireActiveArea(existing.areaId)

            val nextName = if (name != null) normalizeName(name, "Path") else existing.name
            val nextType = pathType?.name ?: existing.pathType
            val nextWidth = if (updateWidth) widthInches else existing.widthInches
            validateOptionalWidth(nextWidth)

            val now = clock()
            val rows = overlayDao.updatePath(
                pathId = existing.id,
                name = nextName,
                pathType = nextType,
                widthInches = nextWidth,
                sortOrder = existing.sortOrder,
                modifiedAt = now
            )
            check(rows > 0) { "Failed to update Area Path." }
            val vertices = overlayDao.getVerticesForPathOnce(existing.id).map { it.toDomain() }
            existing.copy(
                name = nextName,
                pathType = nextType,
                widthInches = nextWidth,
                modifiedAt = now
            ).toDomain(vertices)
        }
    }

    suspend fun appendPathVertex(
        pathId: String,
        input: AreaPathVertexInput
    ): Result<AreaPath> = writeMutex.withLock {
        runCatching {
            val cleanPathId = requireValidId(pathId, "Path ID")
            val existing = overlayDao.getPathById(cleanPathId)
                ?: throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.PATH_NOT_FOUND,
                    "Area Path not found."
                )
            insertVertexAtInternal(existing, index = Int.MAX_VALUE, input = input)
        }
    }

    suspend fun insertPathVertexAfter(
        pathId: String,
        afterIndex: Int,
        input: AreaPathVertexInput
    ): Result<AreaPath> = writeMutex.withLock {
        runCatching {
            val cleanPathId = requireValidId(pathId, "Path ID")
            val existing = overlayDao.getPathById(cleanPathId)
                ?: throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.PATH_NOT_FOUND,
                    "Area Path not found."
                )
            val currentCount = overlayDao.getVerticesForPathOnce(existing.id).size
            if (afterIndex !in -1 until currentCount) {
                throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.INVALID_VERTEX_INDEX,
                    "Invalid insertion segment index $afterIndex."
                )
            }
            insertVertexAtInternal(existing, index = afterIndex + 1, input = input)
        }
    }

    suspend fun movePathVertex(
        pathId: String,
        vertexId: String,
        localXInches: Double,
        localYInches: Double,
        pointId: String? = null,
        updatePointLink: Boolean = false
    ): Result<AreaPath> = writeMutex.withLock {
        runCatching {
            val cleanPathId = requireValidId(pathId, "Path ID")
            val cleanVertexId = requireValidId(vertexId, "Vertex ID")
            val existing = overlayDao.getPathById(cleanPathId)
                ?: throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.PATH_NOT_FOUND,
                    "Area Path not found."
                )
            requireActiveArea(existing.areaId)
            validateLocalCoordinates(localXInches, localYInches)
            if (updatePointLink) {
                validateOptionalPointReference(pointId, existing.areaId)
            }

            val existingVertices = overlayDao.getVerticesForPathOnce(existing.id)
            val idx = existingVertices.indexOfFirst { it.id == cleanVertexId }
            if (idx < 0) {
                throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.VERTEX_NOT_FOUND,
                    "Path vertex not found."
                )
            }

            val now = clock()
            val updatedVertices = existingVertices.mapIndexed { i, v ->
                val updated = if (i == idx) {
                    v.copy(
                        localX = localXInches,
                        localY = localYInches,
                        pointId = if (updatePointLink) pointId?.trim()?.takeIf { it.isNotEmpty() } else v.pointId,
                        modifiedAt = now
                    )
                } else {
                    v
                }
                updated.copy(orderIndex = i)
            }
            overlayDao.replacePathVerticesTransaction(existing.id, updatedVertices, now)
            existing.copy(modifiedAt = now).toDomain(updatedVertices.map { it.toDomain() })
        }
    }

    suspend fun deletePathVertex(
        pathId: String,
        vertexId: String
    ): Result<AreaPath> = writeMutex.withLock {
        runCatching {
            val cleanPathId = requireValidId(pathId, "Path ID")
            val cleanVertexId = requireValidId(vertexId, "Vertex ID")
            val existing = overlayDao.getPathById(cleanPathId)
                ?: throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.PATH_NOT_FOUND,
                    "Area Path not found."
                )
            requireActiveArea(existing.areaId)

            val existingVertices = overlayDao.getVerticesForPathOnce(existing.id)
            if (existingVertices.none { it.id == cleanVertexId }) {
                throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.VERTEX_NOT_FOUND,
                    "Path vertex not found."
                )
            }
            if (existingVertices.size <= 2) {
                throw AreaOverlayValidationException(
                    AreaOverlayErrorCode.INSUFFICIENT_VERTICES,
                    "A path must retain at least 2 vertices. Delete the path instead."
                )
            }

            val now = clock()
            val remaining = existingVertices
                .filterNot { it.id == cleanVertexId }
                .mapIndexed { i, v -> v.copy(orderIndex = i) }
            overlayDao.replacePathVerticesTransaction(existing.id, remaining, now)
            existing.copy(modifiedAt = now).toDomain(remaining.map { it.toDomain() })
        }
    }

    suspend fun deletePath(pathId: String): Result<Boolean> = writeMutex.withLock {
        runCatching {
            val cleanPathId = requireValidId(pathId, "Path ID")
            overlayDao.deletePathById(cleanPathId) > 0
        }
    }

    // -------------------------------------------------------------------------
    // HELPERS
    // -------------------------------------------------------------------------

    private suspend fun insertVertexAtInternal(
        existing: MemoryPalaceAreaPathEntity,
        index: Int,
        input: AreaPathVertexInput
    ): AreaPath {
        requireActiveArea(existing.areaId)
        validateLocalCoordinates(input.localXInches, input.localYInches)
        validateOptionalPointReference(input.pointId, existing.areaId)

        val now = clock()
        val current = overlayDao.getVerticesForPathOnce(existing.id).toMutableList()
        val insertPos = index.coerceIn(0, current.size)
        val newEntity = MemoryPalaceAreaPathVertexEntity(
            id = requireValidId(idGenerator(), "Vertex ID"),
            pathId = existing.id,
            orderIndex = insertPos,
            localX = input.localXInches,
            localY = input.localYInches,
            pointId = input.pointId?.trim()?.takeIf { it.isNotEmpty() },
            createdAt = now,
            modifiedAt = now
        )
        current.add(insertPos, newEntity)
        val reindexed = current.mapIndexed { i, v -> v.copy(orderIndex = i) }
        overlayDao.replacePathVerticesTransaction(existing.id, reindexed, now)
        return existing.copy(modifiedAt = now).toDomain(reindexed.map { it.toDomain() })
    }

    private suspend fun requireActiveArea(areaId: String) {
        if (memoryPalaceDao.getActiveAreaById(areaId) == null) {
            throw AreaOverlayValidationException(
                AreaOverlayErrorCode.INVALID_AREA,
                "Target Area does not exist or has been deleted."
            )
        }
    }

    private suspend fun validateOptionalPointReference(pointId: String?, areaId: String) {
        val clean = pointId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val point = overlayDao.getPointById(clean)
            ?: throw AreaOverlayValidationException(
                AreaOverlayErrorCode.INVALID_POINT_REFERENCE,
                "Referenced Area Point does not exist."
            )
        if (point.areaId != areaId) {
            throw AreaOverlayValidationException(
                AreaOverlayErrorCode.INVALID_POINT_REFERENCE,
                "Referenced Area Point belongs to a different Area."
            )
        }
    }

    private fun normalizeName(raw: String, label: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            throw AreaOverlayValidationException(
                AreaOverlayErrorCode.INVALID_NAME,
                "$label name must not be blank."
            )
        }
        return if (trimmed.length > MAX_NAME_LENGTH) trimmed.substring(0, MAX_NAME_LENGTH) else trimmed
    }

    private fun validateLocalCoordinates(xInches: Double, yInches: Double) {
        if (!xInches.isFinite() || !yInches.isFinite()) {
            throw AreaOverlayValidationException(
                AreaOverlayErrorCode.INVALID_COORDINATES,
                "Coordinates must be finite local inch values."
            )
        }
    }

    private fun validateOptionalWidth(widthInches: Double?) {
        if (widthInches == null) return
        if (!widthInches.isFinite() || widthInches <= 0.0 || widthInches > MAX_WIDTH_INCHES) {
            throw AreaOverlayValidationException(
                AreaOverlayErrorCode.INVALID_WIDTH,
                "Path width must be greater than 0 and at most $MAX_WIDTH_INCHES inches."
            )
        }
    }

    private fun requireValidId(id: String, label: String): String {
        val trimmed = id.trim()
        if (trimmed.isEmpty()) {
            throw AreaOverlayValidationException(
                AreaOverlayErrorCode.INVALID_ID,
                "$label must not be blank."
            )
        }
        return trimmed
    }
}
