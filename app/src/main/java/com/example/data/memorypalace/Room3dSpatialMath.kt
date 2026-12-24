package com.example.data.memorypalace

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class Room3dRay(
    val originX: Float,
    val originY: Float,
    val originZ: Float,
    val dirX: Float,
    val dirY: Float,
    val dirZ: Float
)

/**
 * Pure Kotlin 3D math, ray-picking, and 3D-to-2D projection helpers for the Memory Palace 3D Viewer.
 *
 * Intentionally free of `android.opengl.Matrix` so every calculation can be verified in fast JVM unit tests.
 * Uses OpenGL column-major 4x4 matrix layout.
 */
object Room3dSpatialMath {

    private const val EPS = 1e-5f

    fun elementAnchorKey(elementType: SpatialElementType, elementId: String): String =
        "${elementType.storageKey}:$elementId"

    /**
     * Multiplies a column-major 4x4 matrix by a 4-component vector `(x, y, z, w)`.
     * Writes `[outX, outY, outZ, outW]` into [out] at index 0. Zero allocations.
     */
    fun multiplyMv(
        m: FloatArray,
        x: Float,
        y: Float,
        z: Float,
        w: Float,
        out: FloatArray
    ) {
        out[0] = m[0] * x + m[4] * y + m[8] * z + m[12] * w
        out[1] = m[1] * x + m[5] * y + m[9] * z + m[13] * w
        out[2] = m[2] * x + m[6] * y + m[10] * z + m[14] * w
        out[3] = m[3] * x + m[7] * y + m[11] * z + m[15] * w
    }

    /**
     * Column-major 4x4 matrix inverse. Writes result to [out] and returns `false` if singular.
     * Allocation-free (no temporary arrays).
     */
    fun invertMatrix4x4(m: FloatArray, out: FloatArray): Boolean {
        val m00 = m[0]; val m10 = m[1]; val m20 = m[2]; val m30 = m[3]
        val m01 = m[4]; val m11 = m[5]; val m21 = m[6]; val m31 = m[7]
        val m02 = m[8]; val m12 = m[9]; val m22 = m[10]; val m32 = m[11]
        val m03 = m[12]; val m13 = m[13]; val m23 = m[14]; val m33 = m[15]

        val a0 = m00 * m11 - m10 * m01
        val a1 = m00 * m21 - m20 * m01
        val a2 = m00 * m31 - m30 * m01
        val a3 = m10 * m21 - m20 * m11
        val a4 = m10 * m31 - m30 * m11
        val a5 = m20 * m31 - m30 * m21

        val b0 = m02 * m13 - m12 * m03
        val b1 = m02 * m23 - m22 * m03
        val b2 = m02 * m33 - m32 * m03
        val b3 = m12 * m23 - m22 * m13
        val b4 = m12 * m33 - m32 * m13
        val b5 = m22 * m33 - m32 * m23

        val det = a0 * b5 - a1 * b4 + a2 * b3 + a3 * b2 - a4 * b1 + a5 * b0
        if (!det.isFinite() || abs(det) < 1e-12f) return false
        val invDet = 1.0f / det

        out[0] = (m11 * b5 - m21 * b4 + m31 * b3) * invDet
        out[1] = (-m10 * b5 + m20 * b4 - m30 * b3) * invDet
        out[2] = (m13 * a5 - m23 * a4 + m33 * a3) * invDet
        out[3] = (-m12 * a5 + m22 * a4 - m32 * a3) * invDet

        out[4] = (-m01 * b5 + m21 * b2 - m31 * b1) * invDet
        out[5] = (m00 * b5 - m20 * b2 + m30 * b1) * invDet
        out[6] = (-m03 * a5 + m23 * a2 - m33 * a1) * invDet
        out[7] = (m02 * a5 - m22 * a2 + m32 * a1) * invDet

        out[8] = (m01 * b4 - m11 * b2 + m31 * b0) * invDet
        out[9] = (-m00 * b4 + m10 * b2 - m30 * b0) * invDet
        out[10] = (m03 * a4 - m13 * a2 + m33 * a0) * invDet
        out[11] = (-m02 * a4 + m12 * a2 - m32 * a0) * invDet

        out[12] = (-m01 * b3 + m11 * b1 - m21 * b0) * invDet
        out[13] = (m00 * b3 - m10 * b1 + m20 * b0) * invDet
        out[14] = (-m03 * a3 + m13 * a1 - m23 * a0) * invDet
        out[15] = (m02 * a3 - m12 * a1 + m22 * a0) * invDet
        return true
    }

    /**
     * Projects a 3D world point through [vpMatrix] into screen pixel coordinates.
     * Writes `[screenX, screenY, ndcZ]` into [outScreen]. Returns `true` if the point lies in front
     * of the near plane and within clip depth (`-1 <= ndcZ <= 1`).
     */
    fun projectWorldToScreen(
        worldX: Float,
        worldY: Float,
        worldZ: Float,
        vpMatrix: FloatArray,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
        outScreen: FloatArray,
        scratchClip: FloatArray = FloatArray(4)
    ): Boolean {
        if (viewportWidthPx <= 0 || viewportHeightPx <= 0) return false
        multiplyMv(vpMatrix, worldX, worldY, worldZ, 1f, scratchClip)
        val clipW = scratchClip[3]
        if (!clipW.isFinite() || clipW <= 0.01f) return false
        val ndcX = scratchClip[0] / clipW
        val ndcY = scratchClip[1] / clipW
        val ndcZ = scratchClip[2] / clipW
        if (!ndcX.isFinite() || !ndcY.isFinite() || !ndcZ.isFinite()) return false
        if (ndcZ < -1f || ndcZ > 1f) return false

        outScreen[0] = (ndcX * 0.5f + 0.5f) * viewportWidthPx.toFloat()
        outScreen[1] = (1f - (ndcY * 0.5f + 0.5f)) * viewportHeightPx.toFloat()
        outScreen[2] = ndcZ
        return true
    }

    /**
     * Unprojects a screen tap point `(screenX, screenY)` into a normalized world-space ray.
     */
    fun unprojectScreenToRay(
        screenX: Float,
        screenY: Float,
        invVpMatrix: FloatArray,
        viewportWidthPx: Int,
        viewportHeightPx: Int
    ): Room3dRay? {
        if (viewportWidthPx <= 0 || viewportHeightPx <= 0) return null
        val ndcX = (2f * screenX) / viewportWidthPx.toFloat() - 1f
        val ndcY = 1f - (2f * screenY) / viewportHeightPx.toFloat()

        val nearClip = FloatArray(4)
        val farClip = FloatArray(4)
        multiplyMv(invVpMatrix, ndcX, ndcY, -1f, 1f, nearClip)
        multiplyMv(invVpMatrix, ndcX, ndcY, 1f, 1f, farClip)

        if (abs(nearClip[3]) < EPS || abs(farClip[3]) < EPS) return null
        val ox = nearClip[0] / nearClip[3]
        val oy = nearClip[1] / nearClip[3]
        val oz = nearClip[2] / nearClip[3]
        val fx = farClip[0] / farClip[3]
        val fy = farClip[1] / farClip[3]
        val fz = farClip[2] / farClip[3]

        val dx = fx - ox
        val dy = fy - oy
        val dz = fz - oz
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        if (!len.isFinite() || len < EPS) return null
        return Room3dRay(ox, oy, oz, dx / len, dy / len, dz / len)
    }

    /**
     * Computes a stable 3D world anchor point for an element (used for 2D Note placards and highlights).
     */
    fun computeElementAnchor(
        scene: Room3dScene,
        elementType: SpatialElementType,
        elementId: String,
        cutawayPreview: Boolean = false
    ): Room3dVec3? {
        val base = scene.elementAnchors[elementAnchorKey(elementType, elementId)] ?: when (elementType) {
            SpatialElementType.ROOM -> Room3dVec3(scene.bounds.centerX, 0.5f, scene.bounds.centerZ)
            else -> null
        } ?: return null

        if (cutawayPreview && elementType == SpatialElementType.WALL) {
            val maxY = scene.fullWallHeightFeet * Room3dDisplayDefaults.WALL_CUTAWAY_HEIGHT_RATIO
            return base.copy(y = min(base.y, maxY + 0.35f))
        }
        return base
    }

    /**
     * Ray-picks the closest spatial element in [scene] along the screen tap ray.
     *
     * Priority order for exact coplanar ties: Opening > Furniture > Wall > Room (floor/ceiling).
     */
    fun pickElementAtScreenPoint(
        screenX: Float,
        screenY: Float,
        invVpMatrix: FloatArray,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
        scene: Room3dScene,
        cutawayPreview: Boolean,
        showCeilingRoof: Boolean
    ): Room3dPickTarget? {
        val ray = unprojectScreenToRay(screenX, screenY, invVpMatrix, viewportWidthPx, viewportHeightPx)
            ?: return null
        return pickElementAlongRay(ray, scene, cutawayPreview, showCeilingRoof)
    }

    fun pickElementAlongRay(
        ray: Room3dRay,
        scene: Room3dScene,
        cutawayPreview: Boolean,
        showCeilingRoof: Boolean
    ): Room3dPickTarget? {
        var bestT = Float.POSITIVE_INFINITY
        var bestType: SpatialElementType? = null
        var bestId: String? = null

        fun consider(t: Float, type: SpatialElementType, id: String, tieBias: Float = 0f) {
            if (t >= 0f && t.isFinite() && (t - tieBias) < bestT) {
                bestT = t - tieBias
                bestType = type
                bestId = id
            }
        }

        // 1. Furniture boxes (actual dimensions, with optional planar Y rotation)
        for (i in 0 until scene.furnitureBoxes.size) {
            val f = scene.furnitureBoxes[i]
            val t = if (abs(f.rotationYDegrees) <= 1e-3f) {
                intersectRayAabb(
                    ray,
                    f.minX, f.maxX,
                    f.minY, f.maxY,
                    f.minZ, f.maxZ
                )
            } else {
                intersectRayRotatedBox(
                    ray = ray,
                    centerX = f.centerX,
                    centerZ = f.centerZ,
                    halfW = f.widthX * 0.5f,
                    halfD = f.depthZ * 0.5f,
                    minY = f.minY,
                    maxY = f.maxY,
                    rotationDegrees = f.rotationYDegrees
                )
            }
            if (t < Float.POSITIVE_INFINITY) {
                consider(t, SpatialElementType.FURNITURE, f.furnitureId, tieBias = 0.01f)
            }
        }

        // 2. Openings (sill..head span along wall centerline, slight thickness padding so frames are easy to tap)
        val wallThickById = scene.wallInfoById
        for (i in 0 until scene.openingGaps.size) {
            val gap = scene.openingGaps[i]
            val thickness = wallThickById[gap.wallId]?.thicknessFeet ?: 0.5f
            val t = intersectRayOrientedPrism(
                ray = ray,
                startX = gap.startX,
                startZ = gap.startZ,
                endX = gap.endX,
                endZ = gap.endZ,
                halfThickness = thickness * 0.5f + 0.08f,
                minY = gap.sillHeightFeet,
                maxY = gap.headHeightFeet
            )
            if (t < Float.POSITIVE_INFINITY) {
                consider(t, SpatialElementType.OPENING, gap.openingId, tieBias = 0.02f)
            }
        }

        // 3. Wall pieces (matches currently displayed full-height OR cutaway geometry)
        val activeWallPieces = if (cutawayPreview && scene.cutawayWallPieces.isNotEmpty()) {
            scene.cutawayWallPieces
        } else {
            scene.wallPieces
        }
        for (i in 0 until activeWallPieces.size) {
            val p = activeWallPieces[i]
            val t = intersectRayOrientedPrism(
                ray = ray,
                startX = p.startX,
                startZ = p.startZ,
                endX = p.endX,
                endZ = p.endZ,
                halfThickness = p.thicknessFeet * 0.5f,
                minY = p.bottomY,
                maxY = p.topY
            )
            if (t < Float.POSITIVE_INFINITY) {
                consider(t, SpatialElementType.WALL, p.wallId)
            }
        }

        // 4 & 5. Optional ceiling/roof slab + room floor plane -> selects owning Room
        if (scene.placedRoomRegions.isEmpty()) {
            if (showCeilingRoof && scene.ceilingInfo.type != CeilingRoofType.NONE) {
                val ceilY = scene.ceilingInfo.resolvedCeilingFeet
                val peakY = if (scene.ceilingInfo.type == CeilingRoofType.ROOF_SLOPED) {
                    scene.ceilingInfo.resolvedRoofPeakFeet ?: (ceilY + Room3dDisplayDefaults.DEFAULT_ROOF_PEAK_EXTRA_FEET)
                } else {
                    ceilY + Room3dDisplayDefaults.CEILING_SLAB_THICKNESS_FEET
                }
                val ceilT = intersectRayAabb(
                    ray,
                    scene.bounds.minX, scene.bounds.maxX,
                    ceilY, peakY,
                    scene.bounds.minZ, scene.bounds.maxZ
                )
                if (ceilT < Float.POSITIVE_INFINITY) {
                    consider(ceilT, SpatialElementType.ROOM, scene.roomId)
                }
            }

            if (abs(ray.dirY) > EPS) {
                val floorT = (0f - ray.originY) / ray.dirY
                if (floorT > 0f) {
                    val hx = ray.originX + ray.dirX * floorT
                    val hz = ray.originZ + ray.dirZ * floorT
                    if (hx in scene.bounds.minX..scene.bounds.maxX && hz in scene.bounds.minZ..scene.bounds.maxZ) {
                        consider(floorT, SpatialElementType.ROOM, scene.roomId)
                    }
                }
            }
        } else {
            for (i in 0 until scene.placedRoomRegions.size) {
                val region = scene.placedRoomRegions[i]
                val rad = Math.toRadians(region.rotationDegrees.toDouble())
                val cosR = cos(rad).toFloat()
                val sinR = sin(rad).toFloat()

                if (showCeilingRoof && region.ceilingInfo.type != CeilingRoofType.NONE) {
                    val ceilY = region.originYFeet + region.ceilingInfo.resolvedCeilingFeet
                    val peakY = region.originYFeet + if (region.ceilingInfo.type == CeilingRoofType.ROOF_SLOPED) {
                        region.ceilingInfo.resolvedRoofPeakFeet ?: (region.ceilingInfo.resolvedCeilingFeet + Room3dDisplayDefaults.DEFAULT_ROOF_PEAK_EXTRA_FEET)
                    } else {
                        region.ceilingInfo.resolvedCeilingFeet + Room3dDisplayDefaults.CEILING_SLAB_THICKNESS_FEET
                    }
                    val halfW = region.widthFeet * 0.5f
                    val halfD = region.depthFeet * 0.5f
                    val centerX = region.originXFeet + halfW * cosR - halfD * sinR
                    val centerZ = region.originZFeet + halfW * sinR + halfD * cosR
                    val ceilT = intersectRayRotatedBox(
                        ray = ray,
                        centerX = centerX,
                        centerZ = centerZ,
                        halfW = halfW,
                        halfD = halfD,
                        minY = ceilY,
                        maxY = peakY,
                        rotationDegrees = region.rotationDegrees
                    )
                    if (ceilT < Float.POSITIVE_INFINITY) {
                        consider(ceilT, SpatialElementType.ROOM, region.roomId)
                    }
                }

                if (abs(ray.dirY) > EPS) {
                    val floorT = (region.originYFeet - ray.originY) / ray.dirY
                    if (floorT > 0f) {
                        val rx = ray.originX + ray.dirX * floorT - region.originXFeet
                        val rz = ray.originZ + ray.dirZ * floorT - region.originZFeet
                        val lx = rx * cosR + rz * sinR
                        val lz = -rx * sinR + rz * cosR
                        if (lx in 0f..region.widthFeet && lz in 0f..region.depthFeet) {
                            consider(floorT, SpatialElementType.ROOM, region.roomId)
                        }
                    }
                }
            }
        }

        val hitType = bestType ?: return null
        val hitId = bestId ?: return null
        val anchor = computeElementAnchor(scene, hitType, hitId, cutawayPreview)
            ?: Room3dVec3(scene.bounds.centerX, 0.5f, scene.bounds.centerZ)
        return Room3dPickTarget(
            elementType = hitType,
            elementId = hitId,
            anchorX = anchor.x,
            anchorY = anchor.y,
            anchorZ = anchor.z
        )
    }

    /**
     * Clamps a 2D placard card top-left corner inside the viewport safe area so labels stay readable
     * near screen edges in both Overview and First-Person views.
     */
    fun clampPlacardCardTopLeft(
        anchorScreenX: Float,
        anchorScreenY: Float,
        viewportWidthPx: Float,
        viewportHeightPx: Float,
        cardWidthPx: Float,
        cardHeightPx: Float,
        safeTopPx: Float,
        safeBottomPx: Float,
        edgeMarginPx: Float,
        liftPx: Float
    ): Pair<Float, Float> {
        val minX = edgeMarginPx
        val maxX = max(minX, viewportWidthPx - cardWidthPx - edgeMarginPx)
        val minY = safeTopPx + edgeMarginPx
        val maxY = max(minY, viewportHeightPx - safeBottomPx - cardHeightPx - edgeMarginPx)
        val desiredX = anchorScreenX - cardWidthPx * 0.5f
        val desiredY = anchorScreenY - cardHeightPx - liftPx
        return desiredX.coerceIn(minX, maxX) to desiredY.coerceIn(minY, maxY)
    }

    private fun intersectRayOrientedPrism(
        ray: Room3dRay,
        startX: Float,
        startZ: Float,
        endX: Float,
        endZ: Float,
        halfThickness: Float,
        minY: Float,
        maxY: Float
    ): Float {
        val dx = endX - startX
        val dz = endZ - startZ
        val len = sqrt(dx * dx + dz * dz)
        if (len <= EPS) return Float.POSITIVE_INFINITY
        val dirX = dx / len
        val dirZ = dz / len
        val normX = -dirZ
        val normZ = dirX
        val cx = (startX + endX) * 0.5f
        val cz = (startZ + endZ) * 0.5f
        val halfLen = len * 0.5f

        val rx = ray.originX - cx
        val rz = ray.originZ - cz
        val loX = rx * dirX + rz * dirZ
        val loZ = rx * normX + rz * normZ
        val ldX = ray.dirX * dirX + ray.dirZ * dirZ
        val ldZ = ray.dirX * normX + ray.dirZ * normZ

        return intersectLocalRayAabb(
            ox = loX, oy = ray.originY, oz = loZ,
            dx = ldX, dy = ray.dirY, dz = ldZ,
            minX = -halfLen, maxX = halfLen,
            minY = minY, maxY = maxY,
            minZ = -halfThickness, maxZ = halfThickness
        )
    }

    private fun intersectRayRotatedBox(
        ray: Room3dRay,
        centerX: Float,
        centerZ: Float,
        halfW: Float,
        halfD: Float,
        minY: Float,
        maxY: Float,
        rotationDegrees: Float
    ): Float {
        val rad = Math.toRadians(rotationDegrees.toDouble())
        val dirX = cos(rad).toFloat()
        val dirZ = sin(rad).toFloat()
        val normX = -dirZ
        val normZ = dirX
        val rx = ray.originX - centerX
        val rz = ray.originZ - centerZ
        val loX = rx * dirX + rz * dirZ
        val loZ = rx * normX + rz * normZ
        val ldX = ray.dirX * dirX + ray.dirZ * dirZ
        val ldZ = ray.dirX * normX + ray.dirZ * normZ
        return intersectLocalRayAabb(
            ox = loX, oy = ray.originY, oz = loZ,
            dx = ldX, dy = ray.dirY, dz = ldZ,
            minX = -halfW, maxX = halfW,
            minY = minY, maxY = maxY,
            minZ = -halfD, maxZ = halfD
        )
    }

    private fun intersectRayAabb(
        ray: Room3dRay,
        minX: Float, maxX: Float,
        minY: Float, maxY: Float,
        minZ: Float, maxZ: Float
    ): Float = intersectLocalRayAabb(
        ray.originX, ray.originY, ray.originZ,
        ray.dirX, ray.dirY, ray.dirZ,
        minX, maxX, minY, maxY, minZ, maxZ
    )

    private fun intersectLocalRayAabb(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        minX: Float, maxX: Float,
        minY: Float, maxY: Float,
        minZ: Float, maxZ: Float
    ): Float {
        var tMin = 0f
        var tMax = Float.POSITIVE_INFINITY

        if (abs(dx) < EPS) {
            if (ox < minX || ox > maxX) return Float.POSITIVE_INFINITY
        } else {
            val inv = 1f / dx
            var t1 = (minX - ox) * inv
            var t2 = (maxX - ox) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return Float.POSITIVE_INFINITY
        }

        if (abs(dy) < EPS) {
            if (oy < minY || oy > maxY) return Float.POSITIVE_INFINITY
        } else {
            val inv = 1f / dy
            var t1 = (minY - oy) * inv
            var t2 = (maxY - oy) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return Float.POSITIVE_INFINITY
        }

        if (abs(dz) < EPS) {
            if (oz < minZ || oz > maxZ) return Float.POSITIVE_INFINITY
        } else {
            val inv = 1f / dz
            var t1 = (minZ - oz) * inv
            var t2 = (maxZ - oz) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return Float.POSITIVE_INFINITY
        }

        return if (tMax >= 0f && tMin >= 0f) tMin else Float.POSITIVE_INFINITY
    }
}
