package com.example.data.memorypalace

import com.example.data.db.MemoryPalaceAreaEntity
import com.example.data.db.MemoryPalaceBuildingEntity
import com.example.data.db.MemoryPalaceFloorEntity
import com.example.data.db.MemoryPalaceRoomEntity

/**
 * Canonical local spatial coordinate conventions for Memory Palace.
 *
 * Coordinates are stored exclusively in Memory Palace-local inches
 * (independent of geographic GPS latitude/longitude).
 */
object MemoryPalaceUnits {
    const val CANONICAL_UNIT = "INCHES"
    const val BLUEPRINT_GRID_CELL_INCHES = 12.0
    const val METERS_PER_INCH = 0.0254
}

/**
 * Memory Palace-local 2D placement in inches.
 */
data class MemoryPalaceLocalPlacement2D(
    val xInches: Double,
    val yInches: Double
) {
    init {
        require(xInches.isFinite()) { "localXInches must be finite." }
        require(yInches.isFinite()) { "localYInches must be finite." }
    }
}

/**
 * Memory Palace-local 3D placement in inches (zInches optional for planar placement).
 */
data class MemoryPalaceLocalPlacement3D(
    val xInches: Double,
    val yInches: Double,
    val zInches: Double? = null
) {
    init {
        require(xInches.isFinite()) { "localXInches must be finite." }
        require(yInches.isFinite()) { "localYInches must be finite." }
        require(zInches == null || zInches.isFinite()) { "localZInches must be finite when provided." }
    }
}

data class MemoryPalaceArea(
    val id: String,
    val name: String,
    val localXInches: Double? = null,
    val localYInches: Double? = null,
    val sortOrder: Int = 0,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long,
    val modifiedAt: Long
) {
    val isPlaced: Boolean
        get() = localXInches != null && localYInches != null

    val localPlacement: MemoryPalaceLocalPlacement2D?
        get() = if (localXInches != null && localYInches != null) {
            MemoryPalaceLocalPlacement2D(localXInches, localYInches)
        } else {
            null
        }
}

data class MemoryPalaceBuilding(
    val id: String,
    val areaId: String? = null,
    val name: String,
    val localXInches: Double? = null,
    val localYInches: Double? = null,
    val rotationDegrees: Double = 0.0,
    val sortOrder: Int = 0,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long,
    val modifiedAt: Long
) {
    val isStandalone: Boolean
        get() = areaId == null

    val isPlaced: Boolean
        get() = localXInches != null && localYInches != null

    val localPlacement: MemoryPalaceLocalPlacement2D?
        get() = if (localXInches != null && localYInches != null) {
            MemoryPalaceLocalPlacement2D(localXInches, localYInches)
        } else {
            null
        }
}

data class MemoryPalaceFloor(
    val id: String,
    val buildingId: String? = null,
    val name: String,
    val levelIndex: Int = 0,
    val elevationInches: Double? = null,
    val localXInches: Double? = null,
    val localYInches: Double? = null,
    val sortOrder: Int = 0,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long,
    val modifiedAt: Long
) {
    val isStandalone: Boolean
        get() = buildingId == null

    val isPlaced: Boolean
        get() = localXInches != null && localYInches != null

    val localPlacement: MemoryPalaceLocalPlacement2D?
        get() = if (localXInches != null && localYInches != null) {
            MemoryPalaceLocalPlacement2D(localXInches, localYInches)
        } else {
            null
        }
}

data class MemoryPalaceRoom(
    val id: String,
    val floorId: String? = null,
    val name: String,
    val localXInches: Double? = null,
    val localYInches: Double? = null,
    val localZInches: Double? = null,
    val rotationDegrees: Double = 0.0,
    val sortOrder: Int = 0,
    val isDeleted: Boolean = false,
    val deletedAt: Long? = null,
    val createdAt: Long,
    val modifiedAt: Long
) {
    val isStandalone: Boolean
        get() = floorId == null

    val isPlaced: Boolean
        get() = localXInches != null && localYInches != null

    val localPlacement: MemoryPalaceLocalPlacement3D?
        get() = if (localXInches != null && localYInches != null) {
            MemoryPalaceLocalPlacement3D(localXInches, localYInches, localZInches)
        } else {
            null
        }
}

data class MemoryPalaceAreaDraft(
    val name: String = "",
    val localXInches: Double? = null,
    val localYInches: Double? = null,
    val sortOrder: Int? = null
)

data class MemoryPalaceBuildingDraft(
    val name: String = "",
    val areaId: String? = null,
    val localXInches: Double? = null,
    val localYInches: Double? = null,
    val rotationDegrees: Double = 0.0,
    val sortOrder: Int? = null
)

data class MemoryPalaceFloorDraft(
    val name: String = "",
    val buildingId: String? = null,
    val levelIndex: Int = 0,
    val elevationInches: Double? = null,
    val localXInches: Double? = null,
    val localYInches: Double? = null,
    val sortOrder: Int? = null
)

data class MemoryPalaceRoomDraft(
    val name: String = "",
    val floorId: String? = null,
    val localXInches: Double? = null,
    val localYInches: Double? = null,
    val localZInches: Double? = null,
    val rotationDegrees: Double = 0.0,
    val sortOrder: Int? = null
)

data class MemoryPalaceFloorNode(
    val floor: MemoryPalaceFloor,
    val rooms: List<MemoryPalaceRoom>
)

data class MemoryPalaceBuildingNode(
    val building: MemoryPalaceBuilding,
    val floors: List<MemoryPalaceFloorNode>
)

data class MemoryPalaceAreaNode(
    val area: MemoryPalaceArea,
    val buildings: List<MemoryPalaceBuildingNode>
)

data class MemoryPalaceHierarchySnapshot(
    val areas: List<MemoryPalaceAreaNode>,
    val standaloneBuildings: List<MemoryPalaceBuildingNode>,
    val standaloneFloors: List<MemoryPalaceFloorNode>,
    val standaloneRooms: List<MemoryPalaceRoom>
)

/**
 * Resolved ancestry chain for a Room, walking adjacent parent links:
 * Room -> Floor? -> Building? -> Area?.
 */
data class MemoryPalaceRoomAncestry(
    val area: MemoryPalaceArea?,
    val building: MemoryPalaceBuilding?,
    val floor: MemoryPalaceFloor?,
    val room: MemoryPalaceRoom
) {
    /**
     * Ordered non-blank hierarchy labels from broadest ancestor to Room.
     * Supports dynamic hierarchy derivation without duplicating names elsewhere.
     */
    fun derivedHierarchyLabels(): List<String> = listOfNotNull(
        area?.name?.trim()?.takeIf { it.isNotEmpty() },
        building?.name?.trim()?.takeIf { it.isNotEmpty() },
        floor?.name?.trim()?.takeIf { it.isNotEmpty() },
        room.name.trim().takeIf { it.isNotEmpty() }
    )
}

internal fun MemoryPalaceAreaEntity.toDomain(): MemoryPalaceArea = MemoryPalaceArea(
    id = id,
    name = name,
    localXInches = localX,
    localYInches = localY,
    sortOrder = sortOrder,
    isDeleted = isDeleted,
    deletedAt = deletedAt,
    createdAt = createdAt,
    modifiedAt = modifiedAt
)

internal fun MemoryPalaceBuildingEntity.toDomain(): MemoryPalaceBuilding = MemoryPalaceBuilding(
    id = id,
    areaId = areaId,
    name = name,
    localXInches = localX,
    localYInches = localY,
    rotationDegrees = rotationDegrees,
    sortOrder = sortOrder,
    isDeleted = isDeleted,
    deletedAt = deletedAt,
    createdAt = createdAt,
    modifiedAt = modifiedAt
)

internal fun MemoryPalaceFloorEntity.toDomain(): MemoryPalaceFloor = MemoryPalaceFloor(
    id = id,
    buildingId = buildingId,
    name = name,
    levelIndex = levelIndex,
    elevationInches = elevationLocal,
    localXInches = localX,
    localYInches = localY,
    sortOrder = sortOrder,
    isDeleted = isDeleted,
    deletedAt = deletedAt,
    createdAt = createdAt,
    modifiedAt = modifiedAt
)

internal fun MemoryPalaceRoomEntity.toDomain(): MemoryPalaceRoom = MemoryPalaceRoom(
    id = id,
    floorId = floorId,
    name = name,
    localXInches = localX,
    localYInches = localY,
    localZInches = localZ,
    rotationDegrees = rotationDegrees,
    sortOrder = sortOrder,
    isDeleted = isDeleted,
    deletedAt = deletedAt,
    createdAt = createdAt,
    modifiedAt = modifiedAt
)
