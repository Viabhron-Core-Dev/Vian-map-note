package com.example.data.memorypalace

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Interleaved colored lit/unlit triangle mesh for lightweight GLES 2.0 Hierarchy 3D views:
 * 10 floats per vertex `(posX, posY, posZ, normX, normY, normZ, r, g, b, a)`.
 */
class Hierarchy3dColoredMesh(
    val vertices: FloatArray,
    val indices: ShortArray,
    val vertexCount: Int,
    val indexCount: Int
) {
    val isEmpty: Boolean get() = indexCount == 0

    companion object {
        const val FLOATS_PER_VERTEX = 10
        val EMPTY = Hierarchy3dColoredMesh(FloatArray(0), ShortArray(0), 0, 0)
    }
}

/**
 * Interleaved colored `GL_LINES` buffer:
 * 7 floats per vertex `(posX, posY, posZ, r, g, b, a)`.
 */
class Hierarchy3dColoredLines(
    val vertices: FloatArray,
    val vertexCount: Int
) {
    val isEmpty: Boolean get() = vertexCount == 0

    companion object {
        const val FLOATS_PER_VERTEX = 7
        val EMPTY = Hierarchy3dColoredLines(FloatArray(0), 0)
    }
}

enum class Hierarchy3dLabelKind {
    FLOOR,
    BUILDING,
    AREA_POINT,
    AREA_PATH
}

data class Hierarchy3dLabelAnchor(
    val id: String,
    val targetKey: String,
    val title: String,
    val subtitle: String,
    val worldX: Float,
    val worldY: Float,
    val worldZ: Float,
    val kind: Hierarchy3dLabelKind,
    val isEstimated: Boolean = false,
    val isTemporaryPreview: Boolean = false
)

object Hierarchy3dDisplayDefaults {
    const val INCHES_PER_FOOT: Double = BlueprintCoordinateConvention.INCHES_PER_GRID_UNIT.toDouble()
    const val DEFAULT_STORY_HEIGHT_INCHES: Double = Room3dDisplayDefaults.WALL_HEIGHT_FEET * INCHES_PER_FOOT // 96 in
    const val DEFAULT_SCHEMATIC_WIDTH_FEET: Float = 16.0f
    const val DEFAULT_SCHEMATIC_DEPTH_FEET: Float = 12.0f
    const val FLOOR_SLAB_THICKNESS_FEET: Float = 0.22f
    const val BUILDING_WALL_PAD_FEET: Float = 0.25f

    const val AREA_MIN_GROUND_HALF_SPAN_FEET: Float = 24.0f
    const val AREA_GROUND_PADDING_FEET: Float = 14.0f
    const val AREA_GRID_STEP_FEET: Float = 5.0f
    const val AREA_POINT_BASE_RADIUS_FEET: Float = 0.65f
    const val AREA_POINT_BEACON_HEIGHT_FEET: Float = 2.4f
    const val AREA_PATH_RIBBON_Y_FEET: Float = 0.045f
    const val AREA_PATH_THICKNESS_FEET: Float = 0.05f
    const val AREA_VERTEX_HANDLE_HALF_FEET: Float = 0.35f

    val GROUND_FILL_COLOR = Room3dColor(0.898f, 0.918f, 0.941f, 1.0f)          // #E5EAF0
    val GROUND_GRID_COLOR = Room3dColor(0.745f, 0.784f, 0.831f, 1.0f)          // #BEC8D4
    val GROUND_BORDER_COLOR = Room3dColor(0.427f, 0.494f, 0.569f, 1.0f)        // #6D7E91
    val FLOOR_SLAB_COLOR = Room3dColor(0.761f, 0.816f, 0.875f, 1.0f)           // #C2D0DF
    val FLOOR_SLAB_ALT_COLOR = Room3dColor(0.698f, 0.761f, 0.835f, 1.0f)       // #B2C2D5
    val FLOOR_SCHEMATIC_COLOR = Room3dColor(0.812f, 0.847f, 0.890f, 0.85f)     // #CFD8E3
    val BUILDING_ENVELOPE_COLOR = Room3dColor(0.290f, 0.412f, 0.549f, 0.30f)   // #4A698C
    val BUILDING_SOLID_COLOR = Room3dColor(0.298f, 0.431f, 0.580f, 0.90f)      // #4C6E94
    val BUILDING_SCHEMATIC_COLOR = Room3dColor(0.518f, 0.596f, 0.682f, 0.74f)  // #8498AE
    val BUILDING_PREVIEW_COLOR = Room3dColor(0.851f, 0.467f, 0.024f, 0.42f)    // #D97706
    val BUILDING_EDGE_COLOR = Room3dColor(0.141f, 0.212f, 0.298f, 1.0f)        // #24364C
    val SELECTION_HIGHLIGHT_COLOR = Room3dColor(0.976f, 0.659f, 0.145f, 1.0f)  // #F9A825
    val DRAFT_PATH_COLOR = Room3dColor(0.863f, 0.149f, 0.149f, 0.95f)          // #DC2626

    fun pointColor(category: AreaPointCategory): Room3dColor = when (category) {
        AreaPointCategory.LANDMARK -> Room3dColor(0.055f, 0.455f, 0.569f, 1.0f)  // Teal
        AreaPointCategory.GATE -> Room3dColor(0.851f, 0.467f, 0.024f, 1.0f)      // Amber
        AreaPointCategory.ENTRANCE -> Room3dColor(0.086f, 0.639f, 0.290f, 1.0f)  // Green
        AreaPointCategory.COURTYARD -> Room3dColor(0.388f, 0.400f, 0.945f, 1.0f) // Indigo
        AreaPointCategory.BENCH -> Room3dColor(0.659f, 0.333f, 0.969f, 1.0f)     // Purple
        AreaPointCategory.OTHER -> Room3dColor(0.353f, 0.412f, 0.482f, 1.0f)     // Slate
    }

    fun pathColor(type: AreaPathType): Room3dColor = when (type) {
        AreaPathType.ROAD -> Room3dColor(0.278f, 0.333f, 0.412f, 0.94f)      // Asphalt slate
        AreaPathType.DRIVEWAY -> Room3dColor(0.145f, 0.388f, 0.922f, 0.92f)  // Blue
        AreaPathType.WALKWAY -> Room3dColor(0.055f, 0.565f, 0.494f, 0.92f)   // Teal-emerald
        AreaPathType.FOOTPATH -> Room3dColor(0.769f, 0.435f, 0.118f, 0.92f)  // Warm ochre
        AreaPathType.OTHER -> Room3dColor(0.392f, 0.455f, 0.545f, 0.90f)     // Cool gray
    }
}

data class Building3dFloorSummary(
    val floor: MemoryPalaceFloor,
    val levelIndex: Int,
    val roomCount: Int,
    val placedRoomCount: Int,
    val derivedFromPlacedRooms: Boolean,
    val isEstimatedElevation: Boolean,
    val isSchematicFootprint: Boolean,
    val elevationFeet: Float,
    val heightFeet: Float,
    val footprintMinXFeet: Float,
    val footprintMinZFeet: Float,
    val footprintMaxXFeet: Float,
    val footprintMaxZFeet: Float
) {
    val minYFeet: Float get() = elevationFeet
    val maxYFeet: Float get() = elevationFeet + heightFeet
    val widthFeet: Float get() = (footprintMaxXFeet - footprintMinXFeet).coerceAtLeast(0.5f)
    val depthFeet: Float get() = (footprintMaxZFeet - footprintMinZFeet).coerceAtLeast(0.5f)
    val centerXFeet: Float get() = (footprintMinXFeet + footprintMaxXFeet) * 0.5f
    val centerZFeet: Float get() = (footprintMinZFeet + footprintMaxZFeet) * 0.5f
}

data class Building3dPickTarget(
    val floorId: String,
    val floorSummary: Building3dFloorSummary
)

class Building3dScene(
    val building: MemoryPalaceBuilding,
    val bounds: Room3dBounds,
    val opaqueMesh: Hierarchy3dColoredMesh,
    val translucentMesh: Hierarchy3dColoredMesh,
    val lineBuffer: Hierarchy3dColoredLines,
    val floors: List<Building3dFloorSummary>,
    val labelAnchors: List<Hierarchy3dLabelAnchor>,
    val estimatedElevationCount: Int,
    val schematicFloorCount: Int
) {
    fun floorById(floorId: String?): Building3dFloorSummary? =
        if (floorId == null) null else floors.firstOrNull { it.floor.id == floorId }

    fun pickFloor(ray: Room3dRay): Building3dPickTarget? {
        var bestT = Float.POSITIVE_INFINITY
        var bestSummary: Building3dFloorSummary? = null
        for (i in 0 until floors.size) {
            val summary = floors[i]
            val t = Room3dSpatialMath.intersectRayAabb(
                ray = ray,
                minX = summary.footprintMinXFeet,
                maxX = summary.footprintMaxXFeet,
                minY = summary.minYFeet,
                maxY = summary.maxYFeet,
                minZ = summary.footprintMinZFeet,
                maxZ = summary.footprintMaxZFeet
            )
            if (t < bestT && t.isFinite()) {
                bestT = t
                bestSummary = summary
            }
        }
        return bestSummary?.let { Building3dPickTarget(floorId = it.floor.id, floorSummary = it) }
    }

    fun buildSelectionHighlightLines(selectedFloorId: String?): Hierarchy3dColoredLines {
        val summary = floorById(selectedFloorId) ?: return Hierarchy3dColoredLines.EMPTY
        val builder = Hierarchy3dGeometryBuilder()
        val c = Hierarchy3dDisplayDefaults.SELECTION_HIGHLIGHT_COLOR
        val pad = 0.14f
        builder.addBoxWireframe(
            minX = summary.footprintMinXFeet - pad,
            maxX = summary.footprintMaxXFeet + pad,
            minY = summary.minYFeet - 0.04f,
            maxY = summary.maxYFeet + 0.04f,
            minZ = summary.footprintMinZFeet - pad,
            maxZ = summary.footprintMaxZFeet + pad,
            color = c
        )
        return builder.buildLinesOnly()
    }
}

sealed interface Building3dSceneResult {
    data class Ready(val scene: Building3dScene) : Building3dSceneResult
    data class EmptyOrInvalid(
        val building: MemoryPalaceBuilding,
        val reason: String
    ) : Building3dSceneResult
}

data class Area3dBuildingFootprint(
    val building: MemoryPalaceBuilding,
    val floorCount: Int,
    val roomCount: Int,
    val isPlacedInArea: Boolean,
    val isTemporaryPreview: Boolean,
    val isSchematicGeometry: Boolean,
    val hasEstimatedElevation: Boolean,
    val originXFeet: Float,
    val originZFeet: Float,
    val localMinXFeet: Float,
    val localMaxXFeet: Float,
    val localMinZFeet: Float,
    val localMaxZFeet: Float,
    val minYFeet: Float,
    val maxYFeet: Float,
    val rotationDegrees: Float
) {
    val widthFeet: Float get() = (localMaxXFeet - localMinXFeet).coerceAtLeast(1f)
    val depthFeet: Float get() = (localMaxZFeet - localMinZFeet).coerceAtLeast(1f)
    val heightFeet: Float get() = (maxYFeet - minYFeet).coerceAtLeast(2f)

    val centerWorldXFeet: Float
        get() {
            val lcx = (localMinXFeet + localMaxXFeet) * 0.5f
            val lcz = (localMinZFeet + localMaxZFeet) * 0.5f
            val rad = Math.toRadians(rotationDegrees.toDouble())
            return originXFeet + (lcx * cos(rad) - lcz * sin(rad)).toFloat()
        }

    val centerWorldZFeet: Float
        get() {
            val lcx = (localMinXFeet + localMaxXFeet) * 0.5f
            val lcz = (localMinZFeet + localMaxZFeet) * 0.5f
            val rad = Math.toRadians(rotationDegrees.toDouble())
            return originZFeet + (lcx * sin(rad) + lcz * cos(rad)).toFloat()
        }
}

data class Area3dUnplacedBuildingInfo(
    val building: MemoryPalaceBuilding,
    val floorCount: Int,
    val roomCount: Int
)

sealed interface Area3dPickTarget {
    val targetKey: String

    data class Building(val footprint: Area3dBuildingFootprint) : Area3dPickTarget {
        override val targetKey: String = "BUILDING:${footprint.building.id}"
    }

    data class Point(val point: AreaPoint) : Area3dPickTarget {
        override val targetKey: String = "POINT:${point.id}"
    }

    data class Path(val path: AreaPath) : Area3dPickTarget {
        override val targetKey: String = "PATH:${path.id}"
    }

    data class PathVertex(val path: AreaPath, val vertex: AreaPathVertex) : Area3dPickTarget {
        override val targetKey: String = "VERTEX:${path.id}:${vertex.orderIndex}"
    }
}

class Area3dScene(
    val area: MemoryPalaceArea,
    val bounds: Room3dBounds,
    val groundMinXFeet: Float,
    val groundMaxXFeet: Float,
    val groundMinZFeet: Float,
    val groundMaxZFeet: Float,
    val opaqueMesh: Hierarchy3dColoredMesh,
    val translucentMesh: Hierarchy3dColoredMesh,
    val lineBuffer: Hierarchy3dColoredLines,
    val renderedBuildings: List<Area3dBuildingFootprint>,
    val unplacedBuildings: List<Area3dUnplacedBuildingInfo>,
    val points: List<AreaPoint>,
    val paths: List<AreaPath>,
    val draftVerticesInches: List<MemoryPalaceLocalPlacement2D>,
    val labelAnchors: List<Hierarchy3dLabelAnchor>
) {
    fun pickTarget(ray: Room3dRay): Area3dPickTarget? {
        var bestT = Float.POSITIVE_INFINITY
        var bestTarget: Area3dPickTarget? = null

        fun consider(t: Float, target: Area3dPickTarget, bias: Float = 0f) {
            if (t >= 0f && t.isFinite() && (t - bias) < bestT) {
                bestT = t - bias
                bestTarget = target
            }
        }

        // 1. Area Points (elevated beacons with generous touch radius)
        for (i in 0 until points.size) {
            val pt = points[i]
            val wx = (pt.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
            val wz = (pt.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
            val r = 0.95f
            val t = Room3dSpatialMath.intersectRayAabb(
                ray = ray,
                minX = wx - r,
                maxX = wx + r,
                minY = 0f,
                maxY = Hierarchy3dDisplayDefaults.AREA_POINT_BEACON_HEIGHT_FEET + 0.6f,
                minZ = wz - r,
                maxZ = wz + r
            )
            consider(t, Area3dPickTarget.Point(pt), bias = 0.35f)
        }

        // 2. Path Vertices (higher bias than path segments so vertices can be edited easily)
        for (pIdx in 0 until paths.size) {
            val path = paths[pIdx]
            val vertices = path.vertices
            for (vIdx in 0 until vertices.size) {
                val v = vertices[vIdx]
                val wx = (v.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val wz = (v.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val r = 0.55f
                val t = Room3dSpatialMath.intersectRayAabb(
                    ray = ray,
                    minX = wx - r,
                    maxX = wx + r,
                    minY = 0f,
                    maxY = 0.65f,
                    minZ = wz - r,
                    maxZ = wz + r
                )
                consider(t, Area3dPickTarget.PathVertex(path, v), bias = 0.25f)
            }
        }

        // 3. Path Segments (oriented prisms)
        for (pIdx in 0 until paths.size) {
            val path = paths[pIdx]
            val halfWidthFeet = ((path.effectiveVisualWidthInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat() * 0.5f)
                .coerceAtLeast(0.45f)
            val verts = path.vertices
            for (vIdx in 0 until verts.size - 1) {
                val a = verts[vIdx]
                val b = verts[vIdx + 1]
                val sx = (a.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val sz = (a.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val ex = (b.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val ez = (b.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val t = Room3dSpatialMath.intersectRayOrientedPrism(
                    ray = ray,
                    startX = sx,
                    startZ = sz,
                    endX = ex,
                    endZ = ez,
                    halfThickness = halfWidthFeet,
                    minY = 0f,
                    maxY = 0.35f
                )
                consider(t, Area3dPickTarget.Path(path), bias = 0.12f)
            }
        }

        // 4. Buildings (rotated boxes)
        for (bIdx in 0 until renderedBuildings.size) {
            val fp = renderedBuildings[bIdx]
            val t = Room3dSpatialMath.intersectRayRotatedBox(
                ray = ray,
                centerX = fp.centerWorldXFeet,
                centerZ = fp.centerWorldZFeet,
                halfW = fp.widthFeet * 0.5f,
                halfD = fp.depthFeet * 0.5f,
                minY = fp.minYFeet,
                maxY = fp.maxYFeet,
                rotationDegrees = fp.rotationDegrees
            )
            consider(t, Area3dPickTarget.Building(fp), bias = 0f)
        }

        return bestTarget
    }

    fun buildSelectionHighlightLines(selected: Area3dPickTarget?): Hierarchy3dColoredLines {
        if (selected == null) return Hierarchy3dColoredLines.EMPTY
        val builder = Hierarchy3dGeometryBuilder()
        val c = Hierarchy3dDisplayDefaults.SELECTION_HIGHLIGHT_COLOR
        when (selected) {
            is Area3dPickTarget.Building -> {
                val fp = selected.footprint
                builder.addRotatedBoxWireframe(
                    originX = fp.originXFeet,
                    originZ = fp.originZFeet,
                    localMinX = fp.localMinXFeet - 0.25f,
                    localMaxX = fp.localMaxXFeet + 0.25f,
                    localMinZ = fp.localMinZFeet - 0.25f,
                    localMaxZ = fp.localMaxZFeet + 0.25f,
                    minY = fp.minYFeet,
                    maxY = fp.maxYFeet + 0.15f,
                    rotationDegrees = fp.rotationDegrees,
                    color = c
                )
            }
            is Area3dPickTarget.Point -> {
                val wx = (selected.point.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val wz = (selected.point.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                builder.addBoxWireframe(
                    minX = wx - 0.9f,
                    maxX = wx + 0.9f,
                    minY = 0.04f,
                    maxY = Hierarchy3dDisplayDefaults.AREA_POINT_BEACON_HEIGHT_FEET + 0.4f,
                    minZ = wz - 0.9f,
                    maxZ = wz + 0.9f,
                    color = c
                )
            }
            is Area3dPickTarget.Path -> {
                val verts = selected.path.vertices
                for (i in 0 until verts.size - 1) {
                    val ax = (verts[i].localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                    val az = (verts[i].localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                    val bx = (verts[i + 1].localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                    val bz = (verts[i + 1].localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                    builder.addLine(ax, 0.22f, az, bx, 0.22f, bz, c)
                }
            }
            is Area3dPickTarget.PathVertex -> {
                val wx = (selected.vertex.localXInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                val wz = (selected.vertex.localYInches / Hierarchy3dDisplayDefaults.INCHES_PER_FOOT).toFloat()
                builder.addBoxWireframe(
                    minX = wx - 0.5f,
                    maxX = wx + 0.5f,
                    minY = 0.05f,
                    maxY = 0.7f,
                    minZ = wz - 0.5f,
                    maxZ = wz + 0.5f,
                    color = c
                )
            }
        }
        return builder.buildLinesOnly()
    }
}

/**
 * Compact zero-regex geometry accumulator shared by [Building3dSceneBuilder] and [Area3dSceneBuilder].
 */
internal class Hierarchy3dGeometryBuilder {
    private val vertices = ArrayList<Float>(1024)
    private val indices = ArrayList<Short>(512)
    private val lineFloats = ArrayList<Float>(512)
    private var vertexCount = 0

    fun addBoxFill(
        minX: Float, maxX: Float,
        minY: Float, maxY: Float,
        minZ: Float, maxZ: Float,
        color: Room3dColor
    ) {
        addRotatedBoxFill(
            originX = 0f,
            originZ = 0f,
            localMinX = minX,
            localMaxX = maxX,
            localMinZ = minZ,
            localMaxZ = maxZ,
            minY = minY,
            maxY = maxY,
            rotationDegrees = 0f,
            color = color
        )
    }

    fun addRotatedBoxFill(
        originX: Float,
        originZ: Float,
        localMinX: Float,
        localMaxX: Float,
        localMinZ: Float,
        localMaxZ: Float,
        minY: Float,
        maxY: Float,
        rotationDegrees: Float,
        color: Room3dColor
    ) {
        if (vertexCount + 24 > 65_000) return
        val rad = Math.toRadians(rotationDegrees.toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()

        fun wx(lx: Float, lz: Float) = originX + lx * cosR - lz * sinR
        fun wz(lx: Float, lz: Float) = originZ + lx * sinR + lz * cosR

        val x00 = wx(localMinX, localMinZ); val z00 = wz(localMinX, localMinZ)
        val x10 = wx(localMaxX, localMinZ); val z10 = wz(localMaxX, localMinZ)
        val x11 = wx(localMaxX, localMaxZ); val z11 = wz(localMaxX, localMaxZ)
        val x01 = wx(localMinX, localMaxZ); val z01 = wz(localMinX, localMaxZ)

        // Top (+Y)
        addQuad(
            x00, maxY, z00,
            x01, maxY, z01,
            x11, maxY, z11,
            x10, maxY, z10,
            0f, 1f, 0f, color
        )
        // Bottom (-Y)
        addQuad(
            x00, minY, z00,
            x10, minY, z10,
            x11, minY, z11,
            x01, minY, z01,
            0f, -1f, 0f, color
        )
        // North (-Z in local space)
        addQuad(
            x00, minY, z00,
            x00, maxY, z00,
            x10, maxY, z10,
            x10, minY, z10,
            sinR, 0f, -cosR, color
        )
        // South (+Z in local space)
        addQuad(
            x11, minY, z11,
            x11, maxY, z11,
            x01, maxY, z01,
            x01, minY, z01,
            -sinR, 0f, cosR, color
        )
        // West (-X in local space)
        addQuad(
            x01, minY, z01,
            x01, maxY, z01,
            x00, maxY, z00,
            x00, minY, z00,
            -cosR, 0f, -sinR, color
        )
        // East (+X in local space)
        addQuad(
            x10, minY, z10,
            x10, maxY, z10,
            x11, maxY, z11,
            x11, minY, z11,
            cosR, 0f, sinR, color
        )
    }

    fun addOrientedSegmentPrism(
        startX: Float,
        startZ: Float,
        endX: Float,
        endZ: Float,
        halfWidth: Float,
        minY: Float,
        maxY: Float,
        color: Room3dColor
    ) {
        val dx = endX - startX
        val dz = endZ - startZ
        val len = sqrt(dx * dx + dz * dz)
        if (len <= 1e-4f || vertexCount + 24 > 65_000) return
        val ux = dx / len
        val uz = dz / len
        val nx = -uz * halfWidth
        val nz = ux * halfWidth

        val ax = startX - nx; val az = startZ - nz
        val bx = startX + nx; val bz = startZ + nz
        val cx = endX + nx; val cz = endZ + nz
        val dxp = endX - nx; val dzp = endZ - nz

        // Top
        addQuad(ax, maxY, az, bx, maxY, bz, cx, maxY, cz, dxp, maxY, dzp, 0f, 1f, 0f, color)
        // Left side
        addQuad(dxp, minY, dzp, dxp, maxY, dzp, ax, maxY, az, ax, minY, az, -(-uz), 0f, -ux, color)
        // Right side
        addQuad(bx, minY, bz, bx, maxY, bz, cx, maxY, cz, cx, minY, cz, -uz, 0f, ux, color)
        // Start cap
        addQuad(ax, minY, az, ax, maxY, az, bx, maxY, bz, bx, minY, bz, -ux, 0f, -uz, color)
        // End cap
        addQuad(cx, minY, cz, cx, maxY, cz, dxp, maxY, dzp, dxp, minY, dzp, ux, 0f, uz, color)
    }

    fun addGroundQuad(
        minX: Float, maxX: Float,
        minZ: Float, maxZ: Float,
        y: Float,
        color: Room3dColor
    ) {
        if (vertexCount + 4 > 65_000) return
        addQuad(
            minX, y, minZ,
            minX, y, maxZ,
            maxX, y, maxZ,
            maxX, y, minZ,
            0f, 1f, 0f, color
        )
    }

    fun addBoxWireframe(
        minX: Float, maxX: Float,
        minY: Float, maxY: Float,
        minZ: Float, maxZ: Float,
        color: Room3dColor
    ) {
        addRotatedBoxWireframe(0f, 0f, minX, maxX, minZ, maxZ, minY, maxY, 0f, color)
    }

    fun addRotatedBoxWireframe(
        originX: Float,
        originZ: Float,
        localMinX: Float,
        localMaxX: Float,
        localMinZ: Float,
        localMaxZ: Float,
        minY: Float,
        maxY: Float,
        rotationDegrees: Float,
        color: Room3dColor
    ) {
        val rad = Math.toRadians(rotationDegrees.toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()

        fun wx(lx: Float, lz: Float) = originX + lx * cosR - lz * sinR
        fun wz(lx: Float, lz: Float) = originZ + lx * sinR + lz * cosR

        val x00 = wx(localMinX, localMinZ); val z00 = wz(localMinX, localMinZ)
        val x10 = wx(localMaxX, localMinZ); val z10 = wz(localMaxX, localMinZ)
        val x11 = wx(localMaxX, localMaxZ); val z11 = wz(localMaxX, localMaxZ)
        val x01 = wx(localMinX, localMaxZ); val z01 = wz(localMinX, localMaxZ)

        // Bottom loop
        addLine(x00, minY, z00, x10, minY, z10, color)
        addLine(x10, minY, z10, x11, minY, z11, color)
        addLine(x11, minY, z11, x01, minY, z01, color)
        addLine(x01, minY, z01, x00, minY, z00, color)
        // Top loop
        addLine(x00, maxY, z00, x10, maxY, z10, color)
        addLine(x10, maxY, z10, x11, maxY, z11, color)
        addLine(x11, maxY, z11, x01, maxY, z01, color)
        addLine(x01, maxY, z01, x00, maxY, z00, color)
        // Verticals
        addLine(x00, minY, z00, x00, maxY, z00, color)
        addLine(x10, minY, z10, x10, maxY, z10, color)
        addLine(x11, minY, z11, x11, maxY, z11, color)
        addLine(x01, minY, z01, x01, maxY, z01, color)
    }

    fun addOctagonRingLines(
        centerX: Float,
        centerZ: Float,
        y: Float,
        radius: Float,
        color: Room3dColor
    ) {
        val segments = 12
        val step = (Math.PI * 2.0) / segments
        for (i in 0 until segments) {
            val a0 = i * step
            val a1 = (i + 1) * step
            addLine(
                centerX + (cos(a0) * radius).toFloat(),
                y,
                centerZ + (sin(a0) * radius).toFloat(),
                centerX + (cos(a1) * radius).toFloat(),
                y,
                centerZ + (sin(a1) * radius).toFloat(),
                color
            )
        }
    }

    fun addLine(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        color: Room3dColor
    ) {
        lineFloats.add(x0); lineFloats.add(y0); lineFloats.add(z0)
        lineFloats.add(color.r); lineFloats.add(color.g); lineFloats.add(color.b); lineFloats.add(color.a)
        lineFloats.add(x1); lineFloats.add(y1); lineFloats.add(z1)
        lineFloats.add(color.r); lineFloats.add(color.g); lineFloats.add(color.b); lineFloats.add(color.a)
    }

    private fun addQuad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        nx: Float, ny: Float, nz: Float,
        color: Room3dColor
    ) {
        val base = vertexCount
        appendVertex(x0, y0, z0, nx, ny, nz, color)
        appendVertex(x1, y1, z1, nx, ny, nz, color)
        appendVertex(x2, y2, z2, nx, ny, nz, color)
        appendVertex(x3, y3, z3, nx, ny, nz, color)

        indices.add(base.toShort())
        indices.add((base + 1).toShort())
        indices.add((base + 2).toShort())
        indices.add(base.toShort())
        indices.add((base + 2).toShort())
        indices.add((base + 3).toShort())
        vertexCount += 4
    }

    private fun appendVertex(
        x: Float, y: Float, z: Float,
        nx: Float, ny: Float, nz: Float,
        color: Room3dColor
    ) {
        vertices.add(x); vertices.add(y); vertices.add(z)
        vertices.add(nx); vertices.add(ny); vertices.add(nz)
        vertices.add(color.r); vertices.add(color.g); vertices.add(color.b); vertices.add(color.a)
    }

    fun buildMeshOnly(): Hierarchy3dColoredMesh {
        if (indices.isEmpty()) return Hierarchy3dColoredMesh.EMPTY
        return Hierarchy3dColoredMesh(
            vertices = vertices.toFloatArray(),
            indices = indices.toShortArray(),
            vertexCount = vertexCount,
            indexCount = indices.size
        )
    }

    fun buildLinesOnly(): Hierarchy3dColoredLines {
        if (lineFloats.isEmpty()) return Hierarchy3dColoredLines.EMPTY
        return Hierarchy3dColoredLines(
            vertices = lineFloats.toFloatArray(),
            vertexCount = lineFloats.size / Hierarchy3dColoredLines.FLOATS_PER_VERTEX
        )
    }
}
