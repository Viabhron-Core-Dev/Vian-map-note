package com.example.data.memorypalace

/**
 * Display-only vertical dimensions and visual defaults for the read-only GLES 2.0 3D Room Viewer.
 *
 * These constants are NEVER written back into Room Blueprint storage or schema.
 * Blueprint coordinate convention:
 * - 1 grid unit = 1 foot = 12 inches.
 * - Blueprint (x, y) maps to 3D right-handed (worldX = x, worldY = elevationFeet, worldZ = y).
 *   Looking down from +Y toward the origin with +X right puts blueprint origin (0, 0) at top-left
 *   and +Z (+blueprintY) going down.
 */
object Room3dDisplayDefaults {
    const val WALL_HEIGHT_FEET: Float = 8.0f
    const val DOOR_HEIGHT_FEET: Float = 6.75f
    const val WINDOW_SILL_HEIGHT_FEET: Float = 3.0f
    const val WINDOW_HEAD_HEIGHT_FEET: Float = 6.5f
    const val FLOOR_THICKNESS_FEET: Float = 0.08f
    const val FURNITURE_BASE_LIFT_FEET: Float = 0.005f
    const val FURNITURE_CELL_INSET_FEET: Float = 0.02f
    const val FURNITURE_FILL_ALPHA: Float = 0.38f
    const val FURNITURE_EDGE_ALPHA: Float = 0.82f

    const val CHAIR_STOOL_HEIGHT_FEET: Float = 3.0f
    const val VASE_HEIGHT_FEET: Float = 2.2f
    const val SOFA_HEIGHT_FEET: Float = 2.8f
    const val BED_HEIGHT_FEET: Float = 2.0f
    const val TABLE_HEIGHT_FEET: Float = 2.5f

    const val MAX_GRID_LINE_SPAN: Int = 120

    val BACKGROUND_COLOR = Room3dColor(0.933f, 0.949f, 0.965f, 1.0f) // #EEF2F6
    val FLOOR_COLOR = Room3dColor(0.847f, 0.867f, 0.890f, 1.0f)      // #D8DDE3
    val FLOOR_GRID_COLOR = Room3dColor(0.710f, 0.749f, 0.796f, 1.0f) // #B5BFCB
    val WALL_COLOR = Room3dColor(0.278f, 0.349f, 0.427f, 1.0f)       // #47596D
    val WALL_EDGE_COLOR = Room3dColor(0.141f, 0.188f, 0.243f, 1.0f)  // #24303E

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
}

/**
 * Raw GL_LINES vertex buffer: 3 floats per vertex (posX, posY, posZ).
 */
class Room3dLineBuffer(
    val positions: FloatArray,
    val vertexCount: Int
) {
    val isEmpty: Boolean get() = vertexCount == 0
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
 * Immutable metadata describing an actual opening gap carved out of an owning wall.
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
    val edgeColor: Room3dColor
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
 * Complete immutable, renderer-independent 3D scene representation built strictly from a
 * Room Blueprint snapshot. Holds no Android, Compose, View, or GL references.
 */
class Room3dScene(
    val roomId: String,
    val roomName: String,
    val dimensions: BlueprintRoomDimensions,
    val bounds: Room3dBounds,
    val wallHeightFeet: Float,
    val floorMesh: Room3dMeshBuffer,
    val floorGridLines: Room3dLineBuffer,
    val wallMesh: Room3dMeshBuffer,
    val wallEdgeLines: Room3dLineBuffer,
    val wallPieces: List<Room3dWallPiece>,
    val openingGaps: List<Room3dOpeningGap>,
    val furnitureGroups: List<Room3dFurnitureGroup>,
    val furnitureBoxes: List<Room3dFurnitureBox>,
    val sharedUnitCubeFill: Room3dMeshBuffer,
    val sharedUnitCubeEdges: Room3dLineBuffer
)

sealed interface Room3dSceneResult {
    data class Ready(val scene: Room3dScene) : Room3dSceneResult
    data class EmptyOrInvalid(val reason: String) : Room3dSceneResult
}
