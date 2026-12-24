package com.example.data.memorypalace

import kotlin.math.hypot

/**
 * Display-only vertical dimensions and visual defaults for the GLES 2.0 3D Room Viewer.
 *
 * These fallback constants are NEVER written back into Room Blueprint storage or schema.
 * When persisted element dimensions exist, those authoritative values override these fallbacks
 * identically in 3D geometry, camera collision, and inspection UI.
 *
 * Blueprint coordinate convention:
 * - 1 grid unit = 1 foot = 12 inches.
 * - Blueprint (x, y) maps to 3D right-handed (worldX = x, worldY = elevationFeet, worldZ = y).
 */
object Room3dDisplayDefaults {
    /** Fallback logical wall height when Room/Wall height is unknown (`NULL`). */
    const val WALL_HEIGHT_FEET: Float = 8.0f

    /** Optional temporary cutaway preview ratio (50% of normal height). Never alters saved DB values. */
    const val WALL_CUTAWAY_HEIGHT_RATIO: Float = 0.5f

    /** Visual-only cutaway fallback height (4.0 ft). */
    const val WALL_CUTAWAY_HEIGHT_FEET: Float = WALL_HEIGHT_FEET * WALL_CUTAWAY_HEIGHT_RATIO

    const val DOOR_HEIGHT_FEET: Float = 6.75f
    const val WINDOW_SILL_HEIGHT_FEET: Float = 3.0f
    const val WINDOW_HEAD_HEIGHT_FEET: Float = 6.5f
    const val WINDOW_FRAME_BAR_THICKNESS_FEET: Float = 0.14f
    const val WINDOW_FRAME_OUTSET_FEET: Float = 0.03f

    /** Lightweight ceiling/roof display constants. */
    const val CEILING_SLAB_THICKNESS_FEET: Float = 0.16f
    const val DEFAULT_ROOF_PEAK_EXTRA_FEET: Float = 4.0f

    /** First-person eye height (~5.5 ft / 66 in) and doorway head clearance (~5.75 ft / 69 in). */
    const val FIRST_PERSON_EYE_HEIGHT_FEET: Float = 5.5f
    const val FIRST_PERSON_DOOR_MIN_HEAD_FEET: Float = 5.75f

    /** Extended single-quad visual floor lies slightly below 0 so walls/outlines avoid z-fighting. */
    const val FLOOR_THICKNESS_FEET: Float = 0.08f
    const val EXTENDED_FLOOR_Y_FEET: Float = -0.02f
    const val EXTENDED_FLOOR_MIN_MARGIN_FEET: Float = 48.0f
    const val EXTENDED_FLOOR_MAX_MARGIN_FEET: Float = 120.0f
    const val FLOOR_GRID_LINE_Y_FEET: Float = 0.004f
    const val ROOM_BOUNDARY_LINE_Y_FEET: Float = 0.012f

    const val FURNITURE_BASE_LIFT_FEET: Float = 0.006f
    const val FURNITURE_CELL_INSET_FEET: Float = 0.02f
    const val FURNITURE_FILL_ALPHA: Float = 0.38f
    const val FURNITURE_EDGE_ALPHA: Float = 0.82f

    const val CHAIR_STOOL_HEIGHT_FEET: Float = 3.0f
    const val VASE_HEIGHT_FEET: Float = 2.2f
    const val SOFA_HEIGHT_FEET: Float = 2.8f
    const val BED_HEIGHT_FEET: Float = 2.0f
    const val TABLE_HEIGHT_FEET: Float = 2.5f

    const val MAX_GRID_LINE_SPAN: Int = 120

    val BACKGROUND_COLOR = Room3dColor(0.933f, 0.949f, 0.965f, 1.0f)       // #EEF2F6
    val FLOOR_COLOR = Room3dColor(0.878f, 0.898f, 0.922f, 1.0f)            // #E0E5EB
    val FLOOR_GRID_COLOR = Room3dColor(0.710f, 0.749f, 0.796f, 1.0f)       // #B5BFCB
    val ROOM_BOUNDARY_COLOR = Room3dColor(0.055f, 0.455f, 0.569f, 1.0f)    // #0E7491
    val WALL_COLOR = Room3dColor(0.278f, 0.349f, 0.427f, 1.0f)             // #47596D
    val WALL_EDGE_COLOR = Room3dColor(0.141f, 0.188f, 0.243f, 1.0f)        // #24303E
    val WINDOW_FRAME_COLOR = Room3dColor(0.184f, 0.443f, 0.659f, 1.0f)     // #2F71A8
    val WINDOW_FRAME_EDGE_COLOR = Room3dColor(0.098f, 0.251f, 0.400f, 1.0f)// #194066
    val CEILING_COLOR = Room3dColor(0.835f, 0.855f, 0.878f, 0.92f)         // #D5DAE0
    val CEILING_EDGE_COLOR = Room3dColor(0.320f, 0.388f, 0.467f, 0.95f)    // #526377
    val HIGHLIGHT_EDGE_COLOR = Room3dColor(0.976f, 0.659f, 0.145f, 1.0f)   // #F9A825

    fun furnitureHeightFeet(category: BlueprintFurnitureCategory): Float = when (category) {
        BlueprintFurnitureCategory.CHAIR_STOOL -> CHAIR_STOOL_HEIGHT_FEET
        BlueprintFurnitureCategory.VASE -> VASE_HEIGHT_FEET
        BlueprintFurnitureCategory.SOFA -> SOFA_HEIGHT_FEET
        BlueprintFurnitureCategory.BED -> BED_HEIGHT_FEET
        BlueprintFurnitureCategory.TABLE -> TABLE_HEIGHT_FEET
    }

    fun furnitureFillColor(category: BlueprintFurnitureCategory): Room3dColor = when (category) {
        BlueprintFurnitureCategory.CHAIR_STOOL -> Room3dColor(0.055f, 0.647f, 0.600f, FURNITURE_FILL_ALPHA)
        BlueprintFurnitureCategory.VASE -> Room3dColor(0.851f, 0.467f, 0.024f, FURNITURE_FILL_ALPHA)
        BlueprintFurnitureCategory.SOFA -> Room3dColor(0.075f, 0.455f, 0.725f, FURNITURE_FILL_ALPHA)
        BlueprintFurnitureCategory.BED -> Room3dColor(0.388f, 0.400f, 0.945f, FURNITURE_FILL_ALPHA)
        BlueprintFurnitureCategory.TABLE -> Room3dColor(0.451f, 0.525f, 0.180f, FURNITURE_FILL_ALPHA)
    }

    fun furnitureEdgeColor(category: BlueprintFurnitureCategory): Room3dColor =
        furnitureFillColor(category).copy(a = FURNITURE_EDGE_ALPHA)
}

data class Room3dColor(
    val r: Float,
    val g: Float,
    val b: Float,
    val a: Float
)

data class Room3dVec3(
    val x: Float,
    val y: Float,
    val z: Float
)

data class Room3dBounds(
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float
) {
    val width: Float get() = (maxX - minX).coerceAtLeast(0f)
    val height: Float get() = (maxY - minY).coerceAtLeast(0f)
    val depth: Float get() = (maxZ - minZ).coerceAtLeast(0f)
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
}

/**
 * Interleaved triangle mesh buffer: 6 floats per vertex (posX, posY, posZ, normX, normY, normZ).
 */
class Room3dMeshBuffer(
    val vertices: FloatArray,
    val indices: ShortArray,
    val vertexCount: Int,
    val indexCount: Int
) {
    val isEmpty: Boolean get() = indexCount == 0

    companion object {
        val EMPTY = Room3dMeshBuffer(FloatArray(0), ShortArray(0), 0, 0)
    }
}

/**
 * Raw GL_LINES vertex buffer: 3 floats per vertex (posX, posY, posZ).
 */
class Room3dLineBuffer(
    val positions: FloatArray,
    val vertexCount: Int
) {
    val isEmpty: Boolean get() = vertexCount == 0

    companion object {
        val EMPTY = Room3dLineBuffer(FloatArray(0), 0)
    }
}

enum class Room3dWallPieceRole {
    FULL_HEIGHT_SEGMENT,
    DOOR_HEADER,
    WINDOW_SILL,
    WINDOW_HEADER
}

/**
 * Immutable 3D oriented wall piece produced after subtracting owning door/window openings.
 * Coordinates are in feet in the 3D world frame (worldX = blueprintX, worldZ = blueprintY).
 */
data class Room3dWallPiece(
    val wallId: String,
    val startX: Float,
    val startZ: Float,
    val endX: Float,
    val endZ: Float,
    val thicknessFeet: Float,
    val bottomY: Float,
    val topY: Float,
    val role: Room3dWallPieceRole
)

/**
 * Immutable metadata describing an actual opening gap carved out of an owning wall at its
 * authoritative vertical position (persisted inches when set, otherwise display fallback).
 */
data class Room3dOpeningGap(
    val openingId: String,
    val wallId: String,
    val type: BlueprintOpeningType,
    val startOffsetFeet: Float,
    val endOffsetFeet: Float,
    val widthFeet: Float,
    val sillHeightFeet: Float,
    val headHeightFeet: Float,
    val startX: Float,
    val startZ: Float,
    val endX: Float,
    val endZ: Float
)

data class Room3dWallInfo(
    val id: String,
    val lengthFeet: Float,
    val thicknessFeet: Float,
    val heightInches: Double?,
    val resolvedHeightFeet: Float,
    val heightSource: DimensionSource,
    val heightIsEstimated: Boolean,
    val material: String,
    val description: String,
    val centerX: Float,
    val centerZ: Float,
    val roomId: String = "",
    val roomName: String = ""
)

data class Room3dOpeningInfo(
    val id: String,
    val wallId: String,
    val type: BlueprintOpeningType,
    val offsetInches: Int,
    val widthInches: Int,
    val heightInches: Double?,
    val sillHeightInches: Double?,
    val headHeightInches: Double?,
    val resolvedSillFeet: Float,
    val resolvedHeadFeet: Float,
    val heightSource: DimensionSource,
    val heightIsEstimated: Boolean,
    val isPassableInFirstPerson: Boolean,
    val propertiesText: String,
    val roomId: String = "",
    val roomName: String = ""
)

data class Room3dFurnitureInfo(
    val id: String,
    val category: BlueprintFurnitureCategory,
    val tileCount: Int,
    val heightInches: Double?,
    val resolvedHeightFeet: Float,
    val heightSource: DimensionSource,
    val heightIsEstimated: Boolean,
    val label: String,
    val propertiesText: String,
    val roomId: String = "",
    val roomName: String = ""
)

data class Room3dCeilingInfo(
    val type: CeilingRoofType = CeilingRoofType.NONE,
    val ceilingHeightInches: Double? = null,
    val resolvedCeilingFeet: Float = Room3dDisplayDefaults.WALL_HEIGHT_FEET,
    val ceilingSource: DimensionSource = DimensionSource.UNKNOWN_FALLBACK,
    val ceilingIsEstimated: Boolean = false,
    val roofPeakHeightInches: Double? = null,
    val resolvedRoofPeakFeet: Float? = null,
    val roofPeakSource: DimensionSource = DimensionSource.UNKNOWN_FALLBACK,
    val roofPeakIsEstimated: Boolean = false
)

data class Room3dPickTarget(
    val elementType: SpatialElementType,
    val elementId: String,
    val anchorX: Float,
    val anchorY: Float,
    val anchorZ: Float
)

data class Room3dProjectedPlacard(
    val elementType: SpatialElementType,
    val elementId: String,
    val anchorScreenX: Float,
    val anchorScreenY: Float,
    val isOnScreen: Boolean
)

/**
 * Camera-only full-height oriented wall collision segment (precomputed basis for zero-alloc queries).
 * Uses the exact same authoritative wall height as 3D display and info UI.
 */
class Room3dWallCollider(
    val wallId: String,
    val startX: Float,
    val startZ: Float,
    val endX: Float,
    val endZ: Float,
    val halfThicknessFeet: Float,
    val bottomY: Float,
    val topY: Float
) {
    val centerX: Float = (startX + endX) * 0.5f
    val centerZ: Float = (startZ + endZ) * 0.5f
    val lengthFeet: Float = hypot((endX - startX).toDouble(), (endZ - startZ).toDouble()).toFloat()
    val halfLengthFeet: Float = lengthFeet * 0.5f
    val dirX: Float = if (lengthFeet > 1e-5f) (endX - startX) / lengthFeet else 1f
    val dirZ: Float = if (lengthFeet > 1e-5f) (endZ - startZ) / lengthFeet else 0f
    val normalX: Float = -dirZ
    val normalZ: Float = dirX
}

/**
 * Camera-only barrier across a doorway or window opening.
 * In Overview mode (`Option 3`), all openings act as solid camera barriers.
 * In First-Person mode, doorways marked [isPassableInFirstPerson] allow walking cleanly through
 * the actual carved doorway opening while windows and undersized/elevated openings remain solid.
 */
class Room3dOpeningBarrier(
    val openingId: String,
    val wallId: String,
    val type: BlueprintOpeningType,
    val startX: Float,
    val startZ: Float,
    val endX: Float,
    val endZ: Float,
    val halfThicknessFeet: Float,
    val bottomY: Float,
    val topY: Float,
    val isPassableInFirstPerson: Boolean = false,
    val sillHeightFeet: Float = 0f,
    val headHeightFeet: Float = topY,
    val widthFeet: Float = hypot((endX - startX).toDouble(), (endZ - startZ).toDouble()).toFloat()
) {
    val centerX: Float = (startX + endX) * 0.5f
    val centerZ: Float = (startZ + endZ) * 0.5f
    val lengthFeet: Float = hypot((endX - startX).toDouble(), (endZ - startZ).toDouble()).toFloat()
    val halfLengthFeet: Float = lengthFeet * 0.5f
    val dirX: Float = if (lengthFeet > 1e-5f) (endX - startX) / lengthFeet else 1f
    val dirZ: Float = if (lengthFeet > 1e-5f) (endZ - startZ) / lengthFeet else 0f
    val normalX: Float = -dirZ
    val normalZ: Float = dirX
}

/**
 * Camera-only axis-aligned bounding box derived from a furniture cell using its exact height.
 */
data class Room3dBoxCollider(
    val furnitureId: String,
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float,
    val rotationYDegrees: Float = 0f
) {
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
    val halfWidthX: Float get() = (maxX - minX) * 0.5f
    val halfDepthZ: Float get() = (maxZ - minZ) * 0.5f
}

/**
 * Immutable precomputed collision geometry for lightweight, allocation-free camera safety checks.
 */
class Room3dCollisionGeometry(
    val roomBounds: Room3dBounds,
    val logicalWallHeightFeet: Float,
    val wallColliders: List<Room3dWallCollider>,
    val openingBarriers: List<Room3dOpeningBarrier>,
    val furnitureColliders: List<Room3dBoxCollider>,
    val ceilingHeightFeet: Float? = null
)

/**
 * Exact 1x1 cell box derived from a connected furniture cell in blueprint space.
 * The renderer draws every box using one shared unit-cube mesh and per-instance transforms.
 */
data class Room3dFurnitureBox(
    val furnitureId: String,
    val category: BlueprintFurnitureCategory,
    val cellX: Int,
    val cellY: Int,
    val minX: Float,
    val minY: Float,
    val minZ: Float,
    val maxX: Float,
    val maxY: Float,
    val maxZ: Float,
    val fillColor: Room3dColor,
    val edgeColor: Room3dColor,
    val rotationYDegrees: Float = 0f,
    val roomId: String = ""
) {
    val centerX: Float get() = (minX + maxX) * 0.5f
    val centerY: Float get() = (minY + maxY) * 0.5f
    val centerZ: Float get() = (minZ + maxZ) * 0.5f
    val widthX: Float get() = maxX - minX
    val heightY: Float get() = maxY - minY
    val depthZ: Float get() = maxZ - minZ
}

data class Room3dFurnitureGroup(
    val furnitureId: String,
    val category: BlueprintFurnitureCategory,
    val cells: List<BlueprintGridPoint>,
    val heightFeet: Float,
    val boxes: List<Room3dFurnitureBox>
)

/**
 * Placed room footprint inside a composite floor scene (coordinates in feet in floor world space).
 */
data class Room3dPlacedRoomRegion(
    val roomId: String,
    val roomName: String,
    val originXFeet: Float,
    val originYFeet: Float,
    val originZFeet: Float,
    val widthFeet: Float,
    val depthFeet: Float,
    val rotationDegrees: Float,
    val ceilingInfo: Room3dCeilingInfo = Room3dCeilingInfo()
)

/**
 * Complete immutable, renderer-independent 3D scene representation built strictly from a
 * Room Blueprint snapshot. Holds no Android, Compose, View, or GL references.
 */
class Room3dScene(
    val roomId: String,
    val roomName: String,
    val dimensions: BlueprintRoomDimensions,
    val bounds: Room3dBounds,
    val fullWallHeightFeet: Float,
    val wallHeightFeet: Float,
    val floorMesh: Room3dMeshBuffer,
    val floorGridLines: Room3dLineBuffer,
    val roomBoundaryLines: Room3dLineBuffer,
    val wallMesh: Room3dMeshBuffer,
    val wallEdgeLines: Room3dLineBuffer,
    val windowFrameMesh: Room3dMeshBuffer,
    val windowFrameEdgeLines: Room3dLineBuffer,
    val wallPieces: List<Room3dWallPiece>,
    val openingGaps: List<Room3dOpeningGap>,
    val furnitureGroups: List<Room3dFurnitureGroup>,
    val furnitureBoxes: List<Room3dFurnitureBox>,
    val sharedUnitCubeFill: Room3dMeshBuffer,
    val sharedUnitCubeEdges: Room3dLineBuffer,
    val collisionGeometry: Room3dCollisionGeometry,
    val verticalConfig: RoomVerticalConfig = RoomVerticalConfig(),
    val roomDescription: String = "",
    val roomWallHeightSource: DimensionSource = DimensionSource.UNKNOWN_FALLBACK,
    val wallInfoById: Map<String, Room3dWallInfo> = emptyMap(),
    val openingInfoById: Map<String, Room3dOpeningInfo> = emptyMap(),
    val furnitureInfoById: Map<String, Room3dFurnitureInfo> = emptyMap(),
    val ceilingInfo: Room3dCeilingInfo = Room3dCeilingInfo(),
    val cutawayWallMesh: Room3dMeshBuffer = Room3dMeshBuffer.EMPTY,
    val cutawayWallEdgeLines: Room3dLineBuffer = Room3dLineBuffer.EMPTY,
    val cutawayWallPieces: List<Room3dWallPiece> = emptyList(),
    val ceilingRoofMesh: Room3dMeshBuffer = Room3dMeshBuffer.EMPTY,
    val ceilingRoofEdgeLines: Room3dLineBuffer = Room3dLineBuffer.EMPTY,
    val elementAnchors: Map<String, Room3dVec3> = emptyMap(),
    val placedRoomRegions: List<Room3dPlacedRoomRegion> = emptyList()
)

sealed interface Room3dSceneResult {
    data class Ready(val scene: Room3dScene) : Room3dSceneResult
    data class EmptyOrInvalid(val reason: String) : Room3dSceneResult
}
