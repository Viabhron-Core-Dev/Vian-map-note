package com.example.data.memorypalace

import com.example.data.db.MemoryPalaceAreaPathEntity
import com.example.data.db.MemoryPalaceAreaPathVertexEntity
import com.example.data.db.MemoryPalaceAreaPointEntity

enum class AreaPointCategory(val displayLabel: String) {
    LANDMARK("Landmark"),
    GATE("Gate"),
    ENTRANCE("Entrance"),
    COURTYARD("Courtyard"),
    BENCH("Bench / Anchor"),
    OTHER("Marker");

    companion object {
        fun fromRaw(raw: String): AreaPointCategory =
            entries.firstOrNull { it.name == raw.trim().uppercase() } ?: OTHER
    }
}

enum class AreaPathType(
    val displayLabel: String,
    val defaultVisualWidthInches: Double
) {
    ROAD("Road", 120.0),
    DRIVEWAY("Driveway", 96.0),
    WALKWAY("Walkway", 48.0),
    FOOTPATH("Footpath", 36.0),
    OTHER("Path", 36.0);

    companion object {
        fun fromRaw(raw: String): AreaPathType =
            entries.firstOrNull { it.name == raw.trim().uppercase() } ?: FOOTPATH
    }
}

data class AreaPoint(
    val id: String,
    val areaId: String,
    val name: String,
    val category: AreaPointCategory,
    val localXInches: Double,
    val localYInches: Double,
    val sortOrder: Int,
    val createdAt: Long,
    val modifiedAt: Long
)

data class AreaPointDraft(
    val areaId: String,
    val name: String,
    val category: AreaPointCategory = AreaPointCategory.LANDMARK,
    val localXInches: Double,
    val localYInches: Double,
    val sortOrder: Int? = null
)

data class AreaPathVertex(
    val id: String,
    val pathId: String,
    val orderIndex: Int,
    val localXInches: Double,
    val localYInches: Double,
    val pointId: String?,
    val createdAt: Long,
    val modifiedAt: Long
)

data class AreaPathVertexInput(
    val localXInches: Double,
    val localYInches: Double,
    val pointId: String? = null
)

data class AreaPath(
    val id: String,
    val areaId: String,
    val name: String,
    val pathType: AreaPathType,
    val widthInches: Double?,
    val vertices: List<AreaPathVertex>,
    val sortOrder: Int,
    val createdAt: Long,
    val modifiedAt: Long
) {
    val effectiveVisualWidthInches: Double
        get() = widthInches?.takeIf { it.isFinite() && it > 0.0 } ?: pathType.defaultVisualWidthInches
}

data class AreaPathDraft(
    val areaId: String,
    val name: String,
    val pathType: AreaPathType = AreaPathType.FOOTPATH,
    val widthInches: Double? = null,
    val vertices: List<AreaPathVertexInput>,
    val sortOrder: Int? = null
)

data class AreaOverlaySnapshot(
    val areaId: String,
    val points: List<AreaPoint>,
    val paths: List<AreaPath>
)

enum class AreaOverlayErrorCode {
    INVALID_ID,
    INVALID_AREA,
    INVALID_NAME,
    INVALID_COORDINATES,
    INVALID_WIDTH,
    INSUFFICIENT_VERTICES,
    INVALID_POINT_REFERENCE,
    INVALID_VERTEX_INDEX,
    POINT_NOT_FOUND,
    PATH_NOT_FOUND,
    VERTEX_NOT_FOUND
}

class AreaOverlayValidationException(
    val code: AreaOverlayErrorCode,
    override val message: String
) : IllegalArgumentException(message)

internal fun MemoryPalaceAreaPointEntity.toDomain(): AreaPoint = AreaPoint(
    id = id,
    areaId = areaId,
    name = name,
    category = AreaPointCategory.fromRaw(category),
    localXInches = localX,
    localYInches = localY,
    sortOrder = sortOrder,
    createdAt = createdAt,
    modifiedAt = modifiedAt
)

internal fun MemoryPalaceAreaPathVertexEntity.toDomain(): AreaPathVertex = AreaPathVertex(
    id = id,
    pathId = pathId,
    orderIndex = orderIndex,
    localXInches = localX,
    localYInches = localY,
    pointId = pointId,
    createdAt = createdAt,
    modifiedAt = modifiedAt
)

internal fun MemoryPalaceAreaPathEntity.toDomain(
    vertices: List<AreaPathVertex>
): AreaPath = AreaPath(
    id = id,
    areaId = areaId,
    name = name,
    pathType = AreaPathType.fromRaw(pathType),
    widthInches = widthInches,
    vertices = vertices.sortedBy { it.orderIndex },
    sortOrder = sortOrder,
    createdAt = createdAt,
    modifiedAt = modifiedAt
)
