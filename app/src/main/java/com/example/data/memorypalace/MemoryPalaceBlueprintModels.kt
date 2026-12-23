package com.example.data.memorypalace

import com.example.data.db.ActiveRoomBlueprintRow
import com.example.data.db.MemoryPalaceBlueprintEntity
import com.example.data.db.MemoryPalaceFurnitureCellEntity
import com.example.data.db.MemoryPalaceFurnitureEntity
import com.example.data.db.MemoryPalaceOpeningEntity
import com.example.data.db.MemoryPalaceSpatialLinkEntity
import com.example.data.db.MemoryPalaceWallEntity
import kotlin.math.hypot

/**
 * Authoritative Room Blueprint coordinate and unit conventions for Memory Palace Phase 2.
 *
 * - Grid system: Room-local 2D square grid, completely independent of GPS coordinates.
 * - Scale: 1 grid unit = 1 foot = 12 inches.
 * - Origin: (0, 0) is the room's top-left grid intersection.
 * - Axis directions: X increases left -> right; Y increases top -> bottom.
 * - Wall endpoints: exact integer grid intersections in [0..widthGridUnits, 0..heightGridUnits].
 * - Opening placement: integer inches measured from wall.start toward wall.end.
 */
object BlueprintCoordinateConvention {
    const val INCHES_PER_GRID_UNIT: Int = 12
    const val FEET_PER_GRID_UNIT: Int = 1

    const val DEFAULT_ROOM_WIDTH_GRID_UNITS: Int = 12
    const val DEFAULT_ROOM_HEIGHT_GRID_UNITS: Int = 10
    const val MIN_ROOM_DIMENSION_GRID_UNITS: Int = 1
    const val MAX_ROOM_DIMENSION_GRID_UNITS: Int = 200

    const val DEFAULT_WALL_THICKNESS_INCHES: Double = 6.0
    const val MIN_WALL_THICKNESS_INCHES: Double = 1.0
    const val MAX_WALL_THICKNESS_INCHES: Double = 48.0

    const val DEFAULT_DOOR_WIDTH_INCHES: Int = 24
    const val DEFAULT_WINDOW_WIDTH_INCHES: Int = 36
    const val MIN_OPENING_WIDTH_INCHES: Int = 12
    const val OPENING_WIDTH_INCREMENT_INCHES: Int = INCHES_PER_GRID_UNIT

    const val MIN_VERTICAL_HEIGHT_INCHES: Double = 1.0
    const val MAX_VERTICAL_HEIGHT_INCHES: Double = 600.0 // 50 ft cap
    const val MIN_DOOR_PASSAGE_WIDTH_INCHES: Int = 20
    const val MAX_DOOR_PASSAGE_SILL_INCHES: Double = 6.0
}

enum class CeilingRoofType(
    val storageKey: String,
    val displayLabel: String
) {
    NONE("NONE", "None"),
    FLAT_CEILING("FLAT_CEILING", "Flat Ceiling"),
    ROOF_SLOPED("ROOF_SLOPED", "Pitched Roof");

    companion object {
        fun fromStorageKey(key: String?): CeilingRoofType =
            entries.firstOrNull { it.storageKey.equals(key?.trim(), ignoreCase = true) } ?: NONE
    }
}

enum class SpatialElementType(
    val storageKey: String,
    val displayLabel: String
) {
    ROOM("ROOM", "Room"),
    WALL("WALL", "Wall"),
    OPENING("OPENING", "Opening"),
    FURNITURE("FURNITURE", "Furniture");

    companion object {
        fun fromStorageKey(key: String): SpatialElementType =
            entries.firstOrNull { it.storageKey.equals(key.trim(), ignoreCase = true) }
                ?: throw IllegalArgumentException("Unsupported spatial element type: $key")
    }
}

enum class SpatialLinkType(
    val storageKey: String,
    val displayLabel: String
) {
    NOTE("NOTE", "Note"),
    TASK("TASK", "Task");

    companion object {
        fun fromStorageKey(key: String): SpatialLinkType =
            entries.firstOrNull { it.storageKey.equals(key.trim(), ignoreCase = true) }
                ?: throw IllegalArgumentException("Unsupported spatial link type: $key")
    }
}

enum class DimensionSource(val displayLabel: String) {
    EXACT("Exact"),
    ESTIMATED("Estimated"),
    UNKNOWN_FALLBACK("Unknown (display default)")
}

data class RoomVerticalConfig(
    val wallHeightInches: Double? = null,
    val wallHeightIsEstimated: Boolean = false,
    val ceilingRoofType: CeilingRoofType = CeilingRoofType.NONE,
    val ceilingHeightInches: Double? = null,
    val ceilingHeightIsEstimated: Boolean = false,
    val roofPeakHeightInches: Double? = null,
    val roofPeakHeightIsEstimated: Boolean = false,
    val description: String = ""
) {
    val hasAnyInfo: Boolean
        get() = wallHeightInches != null ||
            ceilingRoofType != CeilingRoofType.NONE ||
            ceilingHeightInches != null ||
            roofPeakHeightInches != null ||
            description.isNotBlank()
}

data class SpatialElementLink(
    val id: String,
    val roomId: String,
    val elementType: SpatialElementType,
    val elementId: String,
    val linkType: SpatialLinkType,
    val targetId: String,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
    val modifiedAt: Long = 0L
)

/**
 * Exact integer grid intersection coordinate inside a Room Blueprint.
 */
data class BlueprintGridPoint(
    val x: Int,
    val y: Int
) {
    val xInches: Int
        get() = x * BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT

    val yInches: Int
        get() = y * BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT
}

/**
 * Positive integer room dimensions in grid units (1 grid unit = 1 ft = 12 in).
 */
data class BlueprintRoomDimensions(
    val widthGridUnits: Int,
    val heightGridUnits: Int
) {
    val widthInches: Int
        get() = widthGridUnits * BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT

    val heightInches: Int
        get() = heightGridUnits * BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT
}

enum class BlueprintOpeningType(
    val storageKey: String,
    val displayLabel: String,
    val defaultWidthInches: Int
) {
    DOOR(
        storageKey = "DOOR",
        displayLabel = "Door",
        defaultWidthInches = BlueprintCoordinateConvention.DEFAULT_DOOR_WIDTH_INCHES
    ),
    WINDOW(
        storageKey = "WINDOW",
        displayLabel = "Window",
        defaultWidthInches = BlueprintCoordinateConvention.DEFAULT_WINDOW_WIDTH_INCHES
    );

    companion object {
        fun fromStorageKey(key: String): BlueprintOpeningType =
            entries.firstOrNull { it.storageKey.equals(key.trim(), ignoreCase = true) }
                ?: throw IllegalArgumentException("Unsupported opening type: $key")
    }
}

/**
 * Wall-hosted opening (Door or Window) positioned in integer inches along its owning wall.
 * Advanced door swing configuration and window construction details are intentionally deferred.
 */
sealed interface BlueprintWallOpening {
    val id: String
    val wallId: String
    val type: BlueprintOpeningType
    val offsetInches: Int
    val widthInches: Int
    val sortOrder: Int
    val createdAt: Long
    val modifiedAt: Long
    val heightInches: Double?
    val sillHeightInches: Double?
    val headHeightInches: Double?
    val heightIsEstimated: Boolean
    val propertiesText: String

    val endOffsetInches: Int
        get() = offsetInches + widthInches

    val hasAnyInfo: Boolean
        get() = heightInches != null ||
            sillHeightInches != null ||
            headHeightInches != null ||
            propertiesText.isNotBlank()
}

data class BlueprintDoorOpening(
    override val id: String,
    override val wallId: String,
    override val offsetInches: Int,
    override val widthInches: Int,
    override val sortOrder: Int = 0,
    override val createdAt: Long,
    override val modifiedAt: Long,
    override val heightInches: Double? = null,
    override val sillHeightInches: Double? = null,
    override val headHeightInches: Double? = null,
    override val heightIsEstimated: Boolean = false,
    override val propertiesText: String = ""
) : BlueprintWallOpening {
    override val type: BlueprintOpeningType = BlueprintOpeningType.DOOR
}

data class BlueprintWindowOpening(
    override val id: String,
    override val wallId: String,
    override val offsetInches: Int,
    override val widthInches: Int,
    override val sortOrder: Int = 0,
    override val createdAt: Long,
    override val modifiedAt: Long,
    override val heightInches: Double? = null,
    override val sillHeightInches: Double? = null,
    override val headHeightInches: Double? = null,
    override val heightIsEstimated: Boolean = false,
    override val propertiesText: String = ""
) : BlueprintWallOpening {
    override val type: BlueprintOpeningType = BlueprintOpeningType.WINDOW
}

data class BlueprintWall(
    val id: String,
    val roomId: String,
    val start: BlueprintGridPoint,
    val end: BlueprintGridPoint,
    val thicknessInches: Double = BlueprintCoordinateConvention.DEFAULT_WALL_THICKNESS_INCHES,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val modifiedAt: Long,
    val heightInches: Double? = null,
    val heightIsEstimated: Boolean = false,
    val material: String = "",
    val description: String = ""
) {
    val lengthGridUnits: Double
        get() = hypot((end.x - start.x).toDouble(), (end.y - start.y).toDouble())

    val lengthFeet: Double
        get() = lengthGridUnits * BlueprintCoordinateConvention.FEET_PER_GRID_UNIT

    val lengthInches: Double
        get() = lengthGridUnits * BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT

    val hasAnyInfo: Boolean
        get() = heightInches != null || material.isNotBlank() || description.isNotBlank()
}

enum class BlueprintFurnitureCategory(
    val storageKey: String,
    val displayLabel: String,
    val minTileCount: Int,
    val maxTileCount: Int?
) {
    CHAIR_STOOL(
        storageKey = "CHAIR_STOOL",
        displayLabel = "Chair / Stool",
        minTileCount = 1,
        maxTileCount = 1
    ),
    VASE(
        storageKey = "VASE",
        displayLabel = "Vase",
        minTileCount = 1,
        maxTileCount = 1
    ),
    SOFA(
        storageKey = "SOFA",
        displayLabel = "Sofa",
        minTileCount = 2,
        maxTileCount = null
    ),
    BED(
        storageKey = "BED",
        displayLabel = "Bed",
        minTileCount = 2,
        maxTileCount = null
    ),
    TABLE(
        storageKey = "TABLE",
        displayLabel = "Table",
        minTileCount = 2,
        maxTileCount = null
    );

    val isSingleTileFixed: Boolean
        get() = maxTileCount == 1 && minTileCount == 1

    companion object {
        fun fromStorageKey(key: String): BlueprintFurnitureCategory =
            entries.firstOrNull { it.storageKey.equals(key.trim(), ignoreCase = true) }
                ?: throw IllegalArgumentException("Unsupported furniture category: $key")
    }
}

data class BlueprintFurnitureItem(
    val id: String,
    val roomId: String,
    val category: BlueprintFurnitureCategory,
    val cells: List<BlueprintGridPoint>,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val modifiedAt: Long,
    val heightInches: Double? = null,
    val heightIsEstimated: Boolean = false,
    val label: String = "",
    val propertiesText: String = ""
) {
    val tileCount: Int
        get() = cells.size

    val hasAnyInfo: Boolean
        get() = heightInches != null || label.isNotBlank() || propertiesText.isNotBlank()

    fun occupiesCell(cellX: Int, cellY: Int): Boolean =
        cells.any { it.x == cellX && it.y == cellY }
}

data class RoomBlueprint(
    val roomId: String,
    val roomName: String,
    val dimensions: BlueprintRoomDimensions,
    val walls: List<BlueprintWall>,
    val openings: List<BlueprintWallOpening>,
    val createdAt: Long,
    val modifiedAt: Long,
    val furniture: List<BlueprintFurnitureItem> = emptyList(),
    val verticalConfig: RoomVerticalConfig = RoomVerticalConfig()
) {
    fun openingsForWall(wallId: String): List<BlueprintWallOpening> =
        openings.filter { it.wallId == wallId }.sortedWith(compareBy({ it.offsetInches }, { it.sortOrder }, { it.id }))

    fun wallById(wallId: String): BlueprintWall? = walls.firstOrNull { it.id == wallId }

    fun openingById(openingId: String): BlueprintWallOpening? = openings.firstOrNull { it.id == openingId }

    fun furnitureById(furnitureId: String): BlueprintFurnitureItem? = furniture.firstOrNull { it.id == furnitureId }
}

data class RoomBlueprintSummary(
    val roomId: String,
    val roomName: String,
    val hasBlueprint: Boolean,
    val dimensions: BlueprintRoomDimensions?,
    val wallCount: Int,
    val openingCount: Int,
    val modifiedAt: Long,
    val furnitureCount: Int = 0
)

enum class BlueprintValidationErrorCode {
    INVALID_DIMENSIONS,
    OUT_OF_BOUNDS,
    ZERO_LENGTH_WALL,
    INVALID_WALL_THICKNESS,
    DUPLICATE_WALL,
    OVERLAPPING_WALL,
    CROSSING_WALL,
    DIMENSION_REDUCTION_BLOCKED,
    INVALID_OPENING_BOUNDS,
    OVERLAPPING_OPENING,
    WALL_EDIT_INVALIDATES_OPENINGS,
    WALL_HAS_OPENINGS_CONFIRM_REQUIRED,
    INVALID_FURNITURE_FOOTPRINT,
    DISCONNECTED_FURNITURE,
    OVERLAPPING_FURNITURE,
    FURNITURE_CROSSES_WALL,
    WALL_CROSSES_FURNITURE,
    FURNITURE_NOT_FOUND,
    ROOM_NOT_FOUND,
    WALL_NOT_FOUND,
    OPENING_NOT_FOUND
}

sealed class BlueprintValidationResult {
    data object Valid : BlueprintValidationResult()

    data class Invalid(
        val code: BlueprintValidationErrorCode,
        val message: String
    ) : BlueprintValidationResult()

    val isValid: Boolean
        get() = this is Valid
}

class BlueprintValidationException(
    val code: BlueprintValidationErrorCode,
    override val message: String
) : IllegalArgumentException(message)

data class WallDeleteOutcome(
    val deletedWallId: String,
    val deletedOpeningCount: Int
)

// -----------------------------------------------------------------------------
// ENTITY <-> DOMAIN MAPPERS
// -----------------------------------------------------------------------------

internal fun MemoryPalaceWallEntity.toDomain(): BlueprintWall = BlueprintWall(
    id = id,
    roomId = roomId,
    start = BlueprintGridPoint(startGridX, startGridY),
    end = BlueprintGridPoint(endGridX, endGridY),
    thicknessInches = thicknessInches,
    sortOrder = sortOrder,
    createdAt = createdAt,
    modifiedAt = modifiedAt,
    heightInches = heightInches,
    heightIsEstimated = heightIsEstimated,
    material = material,
    description = description
)

internal fun BlueprintWall.toEntity(): MemoryPalaceWallEntity = MemoryPalaceWallEntity(
    id = id,
    roomId = roomId,
    startGridX = start.x,
    startGridY = start.y,
    endGridX = end.x,
    endGridY = end.y,
    thicknessInches = thicknessInches,
    sortOrder = sortOrder,
    createdAt = createdAt,
    modifiedAt = modifiedAt,
    heightInches = heightInches,
    heightIsEstimated = heightIsEstimated,
    material = material,
    description = description
)

internal fun MemoryPalaceOpeningEntity.toDomain(): BlueprintWallOpening {
    val parsedType = BlueprintOpeningType.fromStorageKey(openingType)
    return when (parsedType) {
        BlueprintOpeningType.DOOR -> BlueprintDoorOpening(
            id = id,
            wallId = wallId,
            offsetInches = offsetInches,
            widthInches = widthInches,
            sortOrder = sortOrder,
            createdAt = createdAt,
            modifiedAt = modifiedAt,
            heightInches = heightInches,
            sillHeightInches = sillHeightInches,
            headHeightInches = headHeightInches,
            heightIsEstimated = heightIsEstimated,
            propertiesText = propertiesText
        )
        BlueprintOpeningType.WINDOW -> BlueprintWindowOpening(
            id = id,
            wallId = wallId,
            offsetInches = offsetInches,
            widthInches = widthInches,
            sortOrder = sortOrder,
            createdAt = createdAt,
            modifiedAt = modifiedAt,
            heightInches = heightInches,
            sillHeightInches = sillHeightInches,
            headHeightInches = headHeightInches,
            heightIsEstimated = heightIsEstimated,
            propertiesText = propertiesText
        )
    }
}

internal fun BlueprintWallOpening.toEntity(): MemoryPalaceOpeningEntity = MemoryPalaceOpeningEntity(
    id = id,
    wallId = wallId,
    openingType = type.storageKey,
    offsetInches = offsetInches,
    widthInches = widthInches,
    sortOrder = sortOrder,
    createdAt = createdAt,
    modifiedAt = modifiedAt,
    heightInches = heightInches,
    sillHeightInches = sillHeightInches,
    headHeightInches = headHeightInches,
    heightIsEstimated = heightIsEstimated,
    propertiesText = propertiesText
)

internal fun MemoryPalaceFurnitureEntity.toDomain(
    cellEntities: List<MemoryPalaceFurnitureCellEntity>
): BlueprintFurnitureItem = BlueprintFurnitureItem(
    id = id,
    roomId = roomId,
    category = BlueprintFurnitureCategory.fromStorageKey(category),
    cells = cellEntities
        .sortedWith(compareBy({ it.cellY }, { it.cellX }))
        .map { BlueprintGridPoint(it.cellX, it.cellY) },
    sortOrder = sortOrder,
    createdAt = createdAt,
    modifiedAt = modifiedAt,
    heightInches = heightInches,
    heightIsEstimated = heightIsEstimated,
    label = label,
    propertiesText = propertiesText
)

internal fun BlueprintFurnitureItem.toFurnitureEntity(): MemoryPalaceFurnitureEntity =
    MemoryPalaceFurnitureEntity(
        id = id,
        roomId = roomId,
        category = category.storageKey,
        sortOrder = sortOrder,
        createdAt = createdAt,
        modifiedAt = modifiedAt,
        heightInches = heightInches,
        heightIsEstimated = heightIsEstimated,
        label = label,
        propertiesText = propertiesText
    )

internal fun BlueprintFurnitureItem.toCellEntities(): List<MemoryPalaceFurnitureCellEntity> =
    cells.map { cell ->
        MemoryPalaceFurnitureCellEntity(
            furnitureId = id,
            roomId = roomId,
            cellX = cell.x,
            cellY = cell.y
        )
    }

internal fun MemoryPalaceBlueprintEntity.toVerticalConfig(): RoomVerticalConfig = RoomVerticalConfig(
    wallHeightInches = wallHeightInches,
    wallHeightIsEstimated = wallHeightIsEstimated,
    ceilingRoofType = CeilingRoofType.fromStorageKey(ceilingRoofType),
    ceilingHeightInches = ceilingHeightInches,
    ceilingHeightIsEstimated = ceilingHeightIsEstimated,
    roofPeakHeightInches = roofPeakHeightInches,
    roofPeakHeightIsEstimated = roofPeakHeightIsEstimated,
    description = description
)

internal fun RoomBlueprint.toBlueprintEntity(): MemoryPalaceBlueprintEntity = MemoryPalaceBlueprintEntity(
    roomId = roomId,
    widthGridUnits = dimensions.widthGridUnits,
    heightGridUnits = dimensions.heightGridUnits,
    createdAt = createdAt,
    modifiedAt = modifiedAt,
    wallHeightInches = verticalConfig.wallHeightInches,
    wallHeightIsEstimated = verticalConfig.wallHeightIsEstimated,
    ceilingRoofType = verticalConfig.ceilingRoofType.storageKey,
    ceilingHeightInches = verticalConfig.ceilingHeightInches,
    ceilingHeightIsEstimated = verticalConfig.ceilingHeightIsEstimated,
    roofPeakHeightInches = verticalConfig.roofPeakHeightInches,
    roofPeakHeightIsEstimated = verticalConfig.roofPeakHeightIsEstimated,
    description = verticalConfig.description
)

internal fun MemoryPalaceSpatialLinkEntity.toDomain(): SpatialElementLink = SpatialElementLink(
    id = id,
    roomId = roomId,
    elementType = SpatialElementType.fromStorageKey(elementType),
    elementId = elementId,
    linkType = SpatialLinkType.fromStorageKey(linkType),
    targetId = targetId,
    sortOrder = sortOrder,
    createdAt = createdAt,
    modifiedAt = modifiedAt
)

internal fun ActiveRoomBlueprintRow.toSummary(): RoomBlueprintSummary = RoomBlueprintSummary(
    roomId = roomId,
    roomName = roomName,
    hasBlueprint = widthGridUnits != null && heightGridUnits != null,
    dimensions = if (widthGridUnits != null && heightGridUnits != null) {
        BlueprintRoomDimensions(widthGridUnits, heightGridUnits)
    } else {
        null
    },
    wallCount = wallCount,
    openingCount = openingCount,
    modifiedAt = blueprintModifiedAt ?: roomModifiedAt,
    furnitureCount = furnitureCount
)
