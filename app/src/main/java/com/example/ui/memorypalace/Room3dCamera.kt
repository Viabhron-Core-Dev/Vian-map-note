package com.example.ui.memorypalace

import com.example.data.memorypalace.Room3dBounds
import com.example.data.memorypalace.Room3dBoxCollider
import com.example.data.memorypalace.Room3dCollisionGeometry
import com.example.data.memorypalace.Room3dDisplayDefaults
import com.example.data.memorypalace.Room3dVec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Pure Kotlin elevation-split orbit camera for the read-only 3D Room Viewer (Option 3).
 *
 * Guarantees (zero per-frame allocations):
 * - **Ground protection**: eye Y is strictly clamped >= [MIN_EYE_HEIGHT_FEET] after all ops & edge cases.
 * - **Pan target**: clamped strictly inside the actual room footprint (zero exterior pan margin).
 * - **Interior mode**: constrains eye horizontally inside the actual room footprint (with clearance),
 *   and prevents crossing full-height logical walls, solid doorway/window barriers, or furniture.
 * - **Elevated exterior mode**: permits orbiting outside the room footprint above the logical wall
 *   plane to frame the full room on portrait displays, while still preventing camera-eye entry/passage
 *   through full-height walls, solid opening barriers, furniture, or the floor.
 * - **Smooth transition + hysteresis**: blends horizontal boundary clearance continuously via
 *   smoothstep across `[logicalWallHeight + clearance .. logicalWallHeight + 3.0 ft]`, holding
 *   eye height cleanly above `logicalWallHeight + clearance` while horizontally outside the room
 *   footprint so there is no snap, teleportation, or mode oscillation.
 */
class Room3dCamera(
    private val bounds: Room3dBounds,
    private val collisionGeometry: Room3dCollisionGeometry? = null
) {
    enum class CameraMode {
        INTERIOR,
        ELEVATED_EXTERIOR
    }

    companion object {
        const val FOV_Y_DEGREES: Float = 48.0f
        const val INITIAL_YAW_DEGREES: Float = 36.0f
        const val INITIAL_PITCH_DEGREES: Float = 38.0f
        const val MIN_PITCH_DEGREES: Float = 14.0f
        const val MAX_PITCH_DEGREES: Float = 82.0f
        const val ORBIT_DEGREES_PER_PX: Float = 0.28f
        const val NEAR_PLANE: Float = 0.35f
        const val FAR_PLANE_MIN: Float = 240.0f

        const val MIN_EYE_HEIGHT_FEET: Float = 0.85f
        const val CAMERA_CLEARANCE_RADIUS_FEET: Float = 0.45f
        const val TRANSITION_BAND_TOP_OFFSET_FEET: Float = 6.0f
        const val MODE_HYSTERESIS_FEET: Float = 0.5f

        private const val EPS = 1e-4f
        private const val HIT_BACKOFF_EPS = 0.01f
    }

    private val logicalWallHeight: Float =
        (collisionGeometry?.logicalWallHeightFeet ?: Room3dDisplayDefaults.WALL_HEIGHT_FEET)
            .coerceAtLeast(MIN_EYE_HEIGHT_FEET + 1.0f)

    private val clearance: Float = min(
        CAMERA_CLEARANCE_RADIUS_FEET,
        min(bounds.width, bounds.depth).coerceAtLeast(0.5f) * 0.25f
    )

    private val targetPadX: Float = min(0.25f, bounds.width * 0.25f)
    private val targetPadZ: Float = min(0.25f, bounds.depth * 0.25f)

    private val transitionLowY: Float = logicalWallHeight + clearance
    private val transitionHighY: Float = logicalWallHeight + TRANSITION_BAND_TOP_OFFSET_FEET

    private val defaultTargetX: Float = bounds.centerX
    private val defaultTargetY: Float = (bounds.height * 0.28f).coerceIn(0.8f, 3.0f)
    private val defaultTargetZ: Float = bounds.centerZ

    private val boundingRadius: Float = max(
        hypot(bounds.width * 0.5, hypot(bounds.height * 0.5, bounds.depth * 0.5)).toFloat(),
        3.0f
    )

    val minDistanceFeet: Float = max(boundingRadius * 0.45f, 3.0f)
    val maxDistanceFeet: Float = max(boundingRadius * 4.5f, 35.0f)

    var yawDegrees: Float = INITIAL_YAW_DEGREES
        private set
    var pitchDegrees: Float = INITIAL_PITCH_DEGREES
        private set
    var distanceFeet: Float = computeFitDistance(aspectRatio = 1.0f)
        private set
    var targetX: Float = defaultTargetX
        private set
    var targetY: Float = defaultTargetY
        private set
    var targetZ: Float = defaultTargetZ
        private set

    var currentMode: CameraMode = CameraMode.ELEVATED_EXTERIOR
        private set
    var exteriorBlend: Float = 1.0f
        private set

    // Pre-allocated resolved eye coordinates for zero-allocation GL render loop.
    var resolvedEyeX: Float = defaultTargetX
        private set
    var resolvedEyeY: Float = defaultTargetY + distanceFeet * sin(Math.toRadians(INITIAL_PITCH_DEGREES.toDouble())).toFloat()
        private set
    var resolvedEyeZ: Float = defaultTargetZ
        private set

    private var hasLastSafeEye: Boolean = false
    private var lastSafeEyeX: Float = resolvedEyeX
    private var lastSafeEyeY: Float = resolvedEyeY
    private var lastSafeEyeZ: Float = resolvedEyeZ

    val farPlane: Float
        get() {
            val floorMargin = (max(bounds.width, bounds.depth) * 2.5f)
                .coerceIn(
                    Room3dDisplayDefaults.EXTENDED_FLOOR_MIN_MARGIN_FEET,
                    Room3dDisplayDefaults.EXTENDED_FLOOR_MAX_MARGIN_FEET
                )
            return max(FAR_PLANE_MIN, maxDistanceFeet + floorMargin + boundingRadius * 2.5f)
        }

    init {
        resolveEye(allowSweepFromLast = false)
    }

    fun fitToViewport(viewportWidthPx: Int, viewportHeightPx: Int) {
        val aspect = if (viewportWidthPx > 0 && viewportHeightPx > 0) {
            viewportWidthPx.toFloat() / viewportHeightPx.toFloat()
        } else {
            1.0f
        }
        yawDegrees = INITIAL_YAW_DEGREES
        pitchDegrees = INITIAL_PITCH_DEGREES
        targetX = clampTargetX(defaultTargetX)
        targetY = defaultTargetY
        targetZ = clampTargetZ(defaultTargetZ)
        distanceFeet = computeFitDistance(aspect)
        hasLastSafeEye = false
        resolveEye(allowSweepFromLast = false)
    }

    fun computeFitDistance(aspectRatio: Float): Float {
        val safeAspect = aspectRatio.coerceIn(0.4f, 3.0f)
        val halfFovY = Math.toRadians((FOV_Y_DEGREES * 0.5f).toDouble())
        val tanHalfY = tan(halfFovY).toFloat()
        val tanHalfX = tanHalfY * safeAspect
        val limitingTan = min(tanHalfY, tanHalfX).coerceAtLeast(0.15f)
        val fitDist = (boundingRadius / limitingTan) * 1.18f
        return fitDist.coerceIn(minDistanceFeet, maxDistanceFeet)
    }

    /**
     * One-finger drag: horizontal rotation (yaw) and vertical tilt (pitch).
     * Returns true if camera parameters or resolved eye changed.
     */
    fun orbit(deltaXPx: Float, deltaYPx: Float): Boolean {
        if (!deltaXPx.isFinite() || !deltaYPx.isFinite()) return false
        val prevYaw = yawDegrees
        val prevPitch = pitchDegrees
        val prevEx = resolvedEyeX
        val prevEy = resolvedEyeY
        val prevEz = resolvedEyeZ

        yawDegrees = normalizeYaw(yawDegrees - deltaXPx * ORBIT_DEGREES_PER_PX)
        pitchDegrees = (pitchDegrees + deltaYPx * ORBIT_DEGREES_PER_PX)
            .coerceIn(MIN_PITCH_DEGREES, MAX_PITCH_DEGREES)

        resolveEye(allowSweepFromLast = true)
        return yawDegrees != prevYaw || pitchDegrees != prevPitch ||
            resolvedEyeX != prevEx || resolvedEyeY != prevEy || resolvedEyeZ != prevEz
    }

    /**
     * Two-finger drag: pans target strictly inside the actual room footprint aligned with current heading.
     * Returns true if camera target or resolved eye changed.
     */
    fun pan(deltaXPx: Float, deltaYPx: Float, viewportHeightPx: Int): Boolean {
        if (!deltaXPx.isFinite() || !deltaYPx.isFinite()) return false
        val prevTx = targetX
        val prevTz = targetZ
        val prevEx = resolvedEyeX
        val prevEy = resolvedEyeY
        val prevEz = resolvedEyeZ

        val safeHeight = max(viewportHeightPx, 1).toFloat()
        val feetPerPixel = (2.0f * distanceFeet * tan(Math.toRadians((FOV_Y_DEGREES * 0.5f).toDouble())).toFloat()) / safeHeight
        val yawRad = Math.toRadians(yawDegrees.toDouble())
        val sinY = sin(yawRad).toFloat()
        val cosY = cos(yawRad).toFloat()

        val rightX = cosY
        val rightZ = -sinY
        val forwardX = -sinY
        val forwardZ = -cosY

        val moveRight = -deltaXPx * feetPerPixel
        val moveForward = deltaYPx * feetPerPixel

        targetX = clampTargetX(targetX + rightX * moveRight + forwardX * moveForward)
        targetZ = clampTargetZ(targetZ + rightZ * moveRight + forwardZ * moveForward)

        resolveEye(allowSweepFromLast = true)
        return targetX != prevTx || targetZ != prevTz ||
            resolvedEyeX != prevEx || resolvedEyeY != prevEy || resolvedEyeZ != prevEz
    }

    /**
     * Pinch zoom: scaleFactor > 1 zooms in (smaller distance), < 1 zooms out.
     * Returns true if distance or resolved eye changed.
     */
    fun zoom(scaleFactor: Float): Boolean {
        if (!scaleFactor.isFinite() || scaleFactor <= 0.05f) return false
        val prevDist = distanceFeet
        val prevEx = resolvedEyeX
        val prevEy = resolvedEyeY
        val prevEz = resolvedEyeZ

        distanceFeet = (distanceFeet / scaleFactor).coerceIn(minDistanceFeet, maxDistanceFeet)
        resolveEye(allowSweepFromLast = true)
        return distanceFeet != prevDist ||
            resolvedEyeX != prevEx || resolvedEyeY != prevEy || resolvedEyeZ != prevEz
    }

    /**
     * Ensures pre-allocated [resolvedEyeX], [resolvedEyeY], [resolvedEyeZ] are initialized with zero
     * heap allocations and without bypassing sweep collision clamping performed during gestures.
     */
    fun updateResolvedEyePosition() {
        if (!hasLastSafeEye) {
            resolveEye(allowSweepFromLast = false)
        }
    }

    fun computeEyePosition(): Room3dVec3 {
        updateResolvedEyePosition()
        return Room3dVec3(resolvedEyeX, resolvedEyeY, resolvedEyeZ)
    }

    private fun clampTargetX(x: Float): Float {
        if (!x.isFinite()) return defaultTargetX
        val minT = bounds.minX + targetPadX
        val maxT = bounds.maxX - targetPadX
        return if (minT <= maxT) x.coerceIn(minT, maxT) else bounds.centerX
    }

    private fun clampTargetZ(z: Float): Float {
        if (!z.isFinite()) return defaultTargetZ
        val minT = bounds.minZ + targetPadZ
        val maxT = bounds.maxZ - targetPadZ
        return if (minT <= maxT) z.coerceIn(minT, maxT) else bounds.centerZ
    }

    private fun normalizeYaw(yaw: Float): Float {
        if (!yaw.isFinite()) return INITIAL_YAW_DEGREES
        var r = yaw % 360f
        if (r < 0f) r += 360f
        return r
    }

    private fun resolveEye(allowSweepFromLast: Boolean) {
        // Guard against any numerical corruption.
        if (!distanceFeet.isFinite()) distanceFeet = computeFitDistance(1.0f)
        distanceFeet = distanceFeet.coerceIn(minDistanceFeet, maxDistanceFeet)
        if (!pitchDegrees.isFinite()) pitchDegrees = INITIAL_PITCH_DEGREES
        pitchDegrees = pitchDegrees.coerceIn(MIN_PITCH_DEGREES, MAX_PITCH_DEGREES)
        yawDegrees = normalizeYaw(yawDegrees)
        targetX = clampTargetX(targetX)
        targetZ = clampTargetZ(targetZ)
        if (!targetY.isFinite()) targetY = defaultTargetY

        val yawRad = Math.toRadians(yawDegrees.toDouble())
        val pitchRad = Math.toRadians(pitchDegrees.toDouble())
        val dirHorizX = sin(yawRad).toFloat()
        val dirHorizZ = cos(yawRad).toFloat()
        val desiredHoriz = max(distanceFeet * cos(pitchRad).toFloat(), 0f)
        val desiredEyeY = max(targetY + distanceFeet * sin(pitchRad).toFloat(), MIN_EYE_HEIGHT_FEET)

        // Exact distance from target along XZ ray to the room footprint shrunk by clearance
        // AND any full-height wall / opening barrier inner face (so the eye clears the inner face
        // before descending below logicalWallHeight + clearance).
        val footprintHoriz = computeFootprintRayDistance(targetX, targetZ, dirHorizX, dirHorizZ)
        val interiorWallHoriz = computeInteriorSafeHorizDistance(
            targetX, targetZ, dirHorizX, dirHorizZ, footprintHoriz
        )

        // Smoothstep transition band above logical wall height so eye clears wall top before leaving footprint.
        val blend = smoothstep(transitionLowY, transitionHighY, desiredEyeY)
        exteriorBlend = blend

        val effectiveHoriz = interiorWallHoriz + (desiredHoriz - interiorWallHoriz) * blend
        var candidateEyeY = desiredEyeY

        // While horizontally outside the safe interior envelope, keep eye cleanly above logical wall height.
        val isHorizontallyOutside = effectiveHoriz > interiorWallHoriz + EPS
        if (isHorizontallyOutside) {
            candidateEyeY = max(candidateEyeY, transitionLowY)
        }

        var candidateEyeX = targetX + dirHorizX * effectiveHoriz
        var candidateEyeZ = targetZ + dirHorizZ * effectiveHoriz

        val geom = collisionGeometry
        if (geom != null) {
            // 1. In interior mode (or when horizontally inside the safe interior envelope), shorten
            //    orbit ray against full-height walls, solid opening barriers, and furniture volumes.
            if (!isHorizontallyOutside) {
                val hitT = findClosestSegmentHitSkippingStartInside(
                    geom = geom,
                    ox = targetX, oy = targetY, oz = targetZ,
                    ex = candidateEyeX, ey = candidateEyeY, ez = candidateEyeZ,
                    radius = clearance
                )
                if (hitT < 1.0f) {
                    val safeT = (hitT - HIT_BACKOFF_EPS).coerceAtLeast(0f)
                    candidateEyeX = targetX + (candidateEyeX - targetX) * safeT
                    candidateEyeY = targetY + (candidateEyeY - targetY) * safeT
                    candidateEyeZ = targetZ + (candidateEyeZ - targetZ) * safeT
                }
            }

            // 2. Prevent eye movement sweep from crossing any full-height wall, opening barrier, or furniture
            //    in BOTH interior and elevated modes.
            if (allowSweepFromLast && hasLastSafeEye) {
                val sweepT = findClosestSegmentHit(
                    geom = geom,
                    ox = lastSafeEyeX, oy = lastSafeEyeY, oz = lastSafeEyeZ,
                    ex = candidateEyeX, ey = candidateEyeY, ez = candidateEyeZ,
                    radius = clearance
                )
                if (sweepT < 1.0f) {
                    val safeT = (sweepT - HIT_BACKOFF_EPS).coerceAtLeast(0f)
                    candidateEyeX = lastSafeEyeX + (candidateEyeX - lastSafeEyeX) * safeT
                    candidateEyeY = lastSafeEyeY + (candidateEyeY - lastSafeEyeY) * safeT
                    candidateEyeZ = lastSafeEyeZ + (candidateEyeZ - lastSafeEyeZ) * safeT
                }
            }

            // 3. Final occupancy check: if candidate eye is still inside any inflated obstacle
            //    (e.g. target placed next to furniture/wall), pull cleanly to last safe eye or lift above.
            if (isPointInsideAnyCollider(geom, candidateEyeX, candidateEyeY, candidateEyeZ, clearance)) {
                if (hasLastSafeEye &&
                    !isPointInsideAnyCollider(geom, lastSafeEyeX, lastSafeEyeY, lastSafeEyeZ, clearance)
                ) {
                    candidateEyeX = lastSafeEyeX
                    candidateEyeY = lastSafeEyeY
                    candidateEyeZ = lastSafeEyeZ
                } else {
                    candidateEyeY = max(candidateEyeY, geom.logicalWallHeightFeet + clearance)
                }
            }
        }

        // Guarantee strict floor clearance after all collision adjustments and numerical edge cases.
        if (!candidateEyeX.isFinite()) candidateEyeX = defaultTargetX
        if (!candidateEyeZ.isFinite()) candidateEyeZ = defaultTargetZ
        if (!candidateEyeY.isFinite()) candidateEyeY = transitionLowY
        candidateEyeY = max(candidateEyeY, MIN_EYE_HEIGHT_FEET)

        // Derive CameraMode with hysteresis from the FINAL resolved eye coordinates (never pre-sweep).
        val resolvedHorizFromTarget = hypot(
            (candidateEyeX - targetX).toDouble(),
            (candidateEyeZ - targetZ).toDouble()
        ).toFloat()
        val resolvedOutside = resolvedHorizFromTarget > interiorWallHoriz + 0.05f ||
            candidateEyeX < bounds.minX + clearance - EPS ||
            candidateEyeX > bounds.maxX - clearance + EPS ||
            candidateEyeZ < bounds.minZ + clearance - EPS ||
            candidateEyeZ > bounds.maxZ - clearance + EPS

        currentMode = when (currentMode) {
            CameraMode.ELEVATED_EXTERIOR -> {
                if (!resolvedOutside && candidateEyeY <= transitionLowY - MODE_HYSTERESIS_FEET) {
                    CameraMode.INTERIOR
                } else {
                    CameraMode.ELEVATED_EXTERIOR
                }
            }
            CameraMode.INTERIOR -> {
                if (resolvedOutside || candidateEyeY >= transitionLowY + MODE_HYSTERESIS_FEET) {
                    CameraMode.ELEVATED_EXTERIOR
                } else {
                    CameraMode.INTERIOR
                }
            }
        }

        resolvedEyeX = candidateEyeX
        resolvedEyeY = candidateEyeY
        resolvedEyeZ = candidateEyeZ
        lastSafeEyeX = candidateEyeX
        lastSafeEyeY = candidateEyeY
        lastSafeEyeZ = candidateEyeZ
        hasLastSafeEye = true
    }

    private fun computeInteriorSafeHorizDistance(
        ox: Float,
        oz: Float,
        dx: Float,
        dz: Float,
        footprintHoriz: Float
    ): Float {
        if (footprintHoriz <= 0f) return 0f
        val geom = collisionGeometry ?: return footprintHoriz
        val ex = ox + dx * footprintHoriz
        val ez = oz + dz * footprintHoriz
        val queryY = targetY.coerceIn(MIN_EYE_HEIGHT_FEET, logicalWallHeight - 0.1f)
        var bestT = 1.0f
        val walls = geom.wallColliders
        for (i in 0 until walls.size) {
            val w = walls[i]
            val t = intersectSegmentWithOrientedPrism(
                ox, queryY, oz,
                ex - ox, 0f, ez - oz,
                w.centerX, w.centerZ, w.dirX, w.dirZ, w.normalX, w.normalZ,
                w.halfLengthFeet + clearance,
                w.halfThicknessFeet + clearance,
                w.bottomY - clearance,
                w.topY + clearance,
                skipStartInside = true
            )
            if (t < bestT) bestT = t
        }
        val barriers = geom.openingBarriers
        for (i in 0 until barriers.size) {
            val b = barriers[i]
            val t = intersectSegmentWithOrientedPrism(
                ox, queryY, oz,
                ex - ox, 0f, ez - oz,
                b.centerX, b.centerZ, b.dirX, b.dirZ, b.normalX, b.normalZ,
                b.halfLengthFeet + clearance,
                b.halfThicknessFeet + clearance,
                b.bottomY - clearance,
                b.topY + clearance,
                skipStartInside = true
            )
            if (t < bestT) bestT = t
        }
        return if (bestT < 1.0f) {
            max(0f, footprintHoriz * (bestT - HIT_BACKOFF_EPS).coerceAtLeast(0f))
        } else {
            footprintHoriz
        }
    }

    private fun computeFootprintRayDistance(ox: Float, oz: Float, dx: Float, dz: Float): Float {
        val minX = bounds.minX + clearance
        val maxX = bounds.maxX - clearance
        val minZ = bounds.minZ + clearance
        val maxZ = bounds.maxZ - clearance
        if (minX >= maxX || minZ >= maxZ) return 0f

        var maxT = Float.POSITIVE_INFINITY
        if (dx > EPS) {
            maxT = min(maxT, (maxX - ox) / dx)
        } else if (dx < -EPS) {
            maxT = min(maxT, (minX - ox) / dx)
        }
        if (dz > EPS) {
            maxT = min(maxT, (maxZ - oz) / dz)
        } else if (dz < -EPS) {
            maxT = min(maxT, (minZ - oz) / dz)
        }
        return if (maxT.isFinite()) max(maxT, 0f) else 0f
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        if (edge1 <= edge0) return if (x >= edge1) 1f else 0f
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun findClosestSegmentHit(
        geom: Room3dCollisionGeometry,
        ox: Float, oy: Float, oz: Float,
        ex: Float, ey: Float, ez: Float,
        radius: Float
    ): Float = querySegmentColliders(geom, ox, oy, oz, ex, ey, ez, radius, skipStartInside = false)

    private fun findClosestSegmentHitSkippingStartInside(
        geom: Room3dCollisionGeometry,
        ox: Float, oy: Float, oz: Float,
        ex: Float, ey: Float, ez: Float,
        radius: Float
    ): Float = querySegmentColliders(geom, ox, oy, oz, ex, ey, ez, radius, skipStartInside = true)

    private fun querySegmentColliders(
        geom: Room3dCollisionGeometry,
        ox: Float, oy: Float, oz: Float,
        ex: Float, ey: Float, ez: Float,
        radius: Float,
        skipStartInside: Boolean
    ): Float {
        val dx = ex - ox
        val dy = ey - oy
        val dz = ez - oz
        if (abs(dx) < EPS && abs(dy) < EPS && abs(dz) < EPS) return 1.0f

        var bestT = 1.0f

        val walls = geom.wallColliders
        for (i in 0 until walls.size) {
            val w = walls[i]
            val t = intersectSegmentWithOrientedPrism(
                ox, oy, oz, dx, dy, dz,
                w.centerX, w.centerZ, w.dirX, w.dirZ, w.normalX, w.normalZ,
                w.halfLengthFeet + radius,
                w.halfThicknessFeet + radius,
                w.bottomY - radius,
                w.topY + radius,
                skipStartInside
            )
            if (t < bestT) bestT = t
        }

        val barriers = geom.openingBarriers
        for (i in 0 until barriers.size) {
            val b = barriers[i]
            val t = intersectSegmentWithOrientedPrism(
                ox, oy, oz, dx, dy, dz,
                b.centerX, b.centerZ, b.dirX, b.dirZ, b.normalX, b.normalZ,
                b.halfLengthFeet + radius,
                b.halfThicknessFeet + radius,
                b.bottomY - radius,
                b.topY + radius,
                skipStartInside
            )
            if (t < bestT) bestT = t
        }

        val boxes = geom.furnitureColliders
        for (i in 0 until boxes.size) {
            val f = boxes[i]
            val t = intersectSegmentWithAabb(
                ox, oy, oz, dx, dy, dz,
                f.minX - radius, f.maxX + radius,
                f.minY - radius, f.maxY + radius,
                f.minZ - radius, f.maxZ + radius,
                skipStartInside
            )
            if (t < bestT) bestT = t
        }

        return bestT
    }

    private fun isPointInsideAnyCollider(
        geom: Room3dCollisionGeometry,
        px: Float, py: Float, pz: Float,
        radius: Float
    ): Boolean {
        val walls = geom.wallColliders
        for (i in 0 until walls.size) {
            val w = walls[i]
            if (py >= w.bottomY - radius && py <= w.topY + radius) {
                val rx = px - w.centerX
                val rz = pz - w.centerZ
                val localX = rx * w.dirX + rz * w.dirZ
                val localZ = rx * w.normalX + rz * w.normalZ
                if (abs(localX) <= w.halfLengthFeet + radius && abs(localZ) <= w.halfThicknessFeet + radius) {
                    return true
                }
            }
        }
        val barriers = geom.openingBarriers
        for (i in 0 until barriers.size) {
            val b = barriers[i]
            if (py >= b.bottomY - radius && py <= b.topY + radius) {
                val rx = px - b.centerX
                val rz = pz - b.centerZ
                val localX = rx * b.dirX + rz * b.dirZ
                val localZ = rx * b.normalX + rz * b.normalZ
                if (abs(localX) <= b.halfLengthFeet + radius && abs(localZ) <= b.halfThicknessFeet + radius) {
                    return true
                }
            }
        }
        val boxes = geom.furnitureColliders
        for (i in 0 until boxes.size) {
            val f: Room3dBoxCollider = boxes[i]
            if (px >= f.minX - radius && px <= f.maxX + radius &&
                py >= f.minY - radius && py <= f.maxY + radius &&
                pz >= f.minZ - radius && pz <= f.maxZ + radius
            ) {
                return true
            }
        }
        return false
    }

    private fun intersectSegmentWithOrientedPrism(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        cx: Float, cz: Float,
        dirX: Float, dirZ: Float,
        normX: Float, normZ: Float,
        halfLen: Float,
        halfThick: Float,
        minY: Float,
        maxY: Float,
        skipStartInside: Boolean
    ): Float {
        val rx = ox - cx
        val rz = oz - cz
        val loX = rx * dirX + rz * dirZ
        val loZ = rx * normX + rz * normZ
        val ldX = dx * dirX + dz * dirZ
        val ldZ = dx * normX + dz * normZ

        return intersectSegmentWithAabb(
            loX, oy, loZ,
            ldX, dy, ldZ,
            -halfLen, halfLen,
            minY, maxY,
            -halfThick, halfThick,
            skipStartInside
        )
    }

    private fun intersectSegmentWithAabb(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        minX: Float, maxX: Float,
        minY: Float, maxY: Float,
        minZ: Float, maxZ: Float,
        skipStartInside: Boolean
    ): Float {
        val startInside = ox in minX..maxX && oy in minY..maxY && oz in minZ..maxZ
        if (startInside) {
            return if (skipStartInside) 1.0f else 0.0f
        }

        var tMin = 0.0f
        var tMax = 1.0f

        // X slab
        if (abs(dx) < EPS) {
            if (ox < minX || ox > maxX) return 1.0f
        } else {
            val invD = 1.0f / dx
            var t1 = (minX - ox) * invD
            var t2 = (maxX - ox) * invD
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return 1.0f
        }

        // Y slab
        if (abs(dy) < EPS) {
            if (oy < minY || oy > maxY) return 1.0f
        } else {
            val invD = 1.0f / dy
            var t1 = (minY - oy) * invD
            var t2 = (maxY - oy) * invD
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return 1.0f
        }

        // Z slab
        if (abs(dz) < EPS) {
            if (oz < minZ || oz > maxZ) return 1.0f
        } else {
            val invD = 1.0f / dz
            var t1 = (minZ - oz) * invD
            var t2 = (maxZ - oz) * invD
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            tMin = max(tMin, t1)
            tMax = min(tMax, t2)
            if (tMin > tMax) return 1.0f
        }

        return if (tMin in 0.0f..1.0f) tMin else 1.0f
    }
}
