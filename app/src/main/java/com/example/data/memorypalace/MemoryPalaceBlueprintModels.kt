package com.example.data.memorypalace

import com.example.data.db.ActiveRoomBlueprintRow
import com.example.data.db.MemoryPalaceBlueprintEntity
import com.example.data.db.MemoryPalaceOpeningEntity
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
}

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

    val endOffsetInches: Int
        get() = offsetInches + widthInches
}

data class BlueprintDoorOpening(
    override val id: String,
    override val wallId: String,
    override val offsetInches: Int,
    override val widthInches: Int,
    override val sortOrder: Int = 0,
    override val createdAt: Long,
    override val modifiedAt: Long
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
    override val modifiedAt: Long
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
    val modifiedAt: Long
) {
    val lengthGridUnits: Double
        get() = hypot((end.x - start.x).toDouble(), (end.y - start.y).toDouble())

    val lengthFeet: Double
        get() = lengthGridUnits * BlueprintCoordinateConvention.FEET_PER_GRID_UNIT

    val lengthInches: Double
        get() = lengthGridUnits * BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT
}

data class RoomBlueprint(
    val roomId: String,
    val roomName: String,
    val dimensions: BlueprintRoomDimensions,
    val walls: List<BlueprintWall>,
    val openings: List<BlueprintWallOpening>,
    val createdAt: Long,
    val modifiedAt: Long
) {
    fun openingsForWall(wallId: String): List<BlueprintWallOpening> =
        openings.filter { it.wallId == wallId }.sortedWith(compareBy({ it.offsetInches }, { it.sortOrder }, { it.id }))

    fun wallById(wallId: String): BlueprintWall? = walls.firstOrNull { it.id == wallId }

    fun openingById(openingId: String): BlueprintWallOpening? = openings.firstOrNull { it.id == openingId }
}

data class RoomBlueprintSummary(
    val roomId: String,
    val roomName: String,
    val hasBlueprint: Boolean,
    val dimensions: BlueprintRoomDimensions?,
    val wallCount: Int,
    val openingCount: Int,
    val modifiedAt: Long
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
    modifiedAt = modifiedAt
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
    modifiedAt = modifiedAt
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
            modifiedAt = modifiedAt
        )
        BlueprintOpeningType.WINDOW -> BlueprintWindowOpening(
            id = id,
            wallId = wallId,
            offsetInches = offsetInches,
            widthInches = widthInches,
            sortOrder = sortOrder,
            createdAt = createdAt,
            modifiedAt = modifiedAt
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
    modifiedAt = modifiedAt
)

internal fun RoomBlueprint.toBlueprintEntity(): MemoryPalaceBlueprintEntity = MemoryPalaceBlueprintEntity(
    roomId = roomId,
    widthGridUnits = dimensions.widthGridUnits,
    heightGridUnits = dimensions.heightGridUnits,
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
    modifiedAt = blueprintModifiedAt ?: roomModifiedAt
)
