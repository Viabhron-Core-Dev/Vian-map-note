package com.example.ui.memorypalace

import com.example.data.memorypalace.Room3dBounds
import com.example.data.memorypalace.Room3dBoxCollider
import com.example.data.memorypalace.Room3dCollisionGeometry
import com.example.data.memorypalace.Room3dDisplayDefaults
import com.example.data.memorypalace.Room3dVec3
import com.example.data.memorypalace.Room3dWallCollider
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Snapshot of camera state (primitive fields only) so switching views or opening/closing a Note
 * restores the exact user vantage point without holding any GL or View references.
 */
data class Room3dCameraSnapshot(
    val viewMode: Room3dCamera.CameraViewMode,
    val overviewYawDegrees: Float,
    val overviewPitchDegrees: Float,
    val overviewDistanceFeet: Float,
    val overviewTargetX: Float,
    val overviewTargetY: Float,
    val overviewTargetZ: Float,
    val hasFirstPersonState: Boolean,
    val fpEyeX: Float,
    val fpEyeY: Float,
    val fpEyeZ: Float,
    val fpYawDegrees: Float,
    val fpPitchDegrees: Float
)

/**
 * Pure Kotlin dual-mode camera for the Memory Palace 3D Room Viewer:
 *
 * 1. [CameraViewMode.OVERVIEW] — approved elevation-split `Option 3` orbit camera:
 *    - Interior mode constrains eye inside the room footprint and blocks walls/openings/furniture.
 *    - Elevated exterior mode allows orbiting above/outside walls while blocking collision sweeps.
 *    - Smoothstep transition band + hysteresis prevent snapping or mode oscillation.
 *
 * 2. [CameraViewMode.FIRST_PERSON] — human-height interior camera (~5.5 ft / 66 in, clamped under
 *    persisted ceiling when present):
 *    - 1-finger drag looks around (`yaw`, `pitch` clamped `-65°..+75°`).
 *    - Touch move controls glide smoothly with wall sliding against room bounds, solid wall
 *      sub-spans (respecting passable doorway openings!), non-passable openings (windows &
 *      undersized/elevated doors), and furniture footprints.
 */
class Room3dCamera(
    private val bounds: Room3dBounds,
    private val collisionGeometry: Room3dCollisionGeometry? = null,
    private val allowFirstPerson: Boolean = true
) {
    enum class CameraMode {
        INTERIOR,
        ELEVATED_EXTERIOR
    }

    enum class CameraViewMode {
        OVERVIEW,
        FIRST_PERSON
    }

    companion object {
        const val FOV_Y_DEGREES: Float = 48.0f
        const val INITIAL_YAW_DEGREES: Float = 36.0f
        const val INITIAL_PITCH_DEGREES: Float = 38.0f
        const val MIN_PITCH_DEGREES: Float = 14.0f
        const val MAX_PITCH_DEGREES: Float = 82.0f
        const val ORBIT_DEGREES_PER_PX: Float = 0.28f
        const val NEAR_PLANE: Float = 0.25f
        const val FAR_PLANE_MIN: Float = 240.0f

        const val MIN_EYE_HEIGHT_FEET: Float = 0.85f
        const val CAMERA_CLEARANCE_RADIUS_FEET: Float = 0.45f
        const val TRANSITION_BAND_TOP_OFFSET_FEET: Float = 6.0f
        const val MODE_HYSTERESIS_FEET: Float = 0.5f

        const val FP_LOOK_DEGREES_PER_PX: Float = 0.22f
        const val FP_MIN_PITCH_DEGREES: Float = -65.0f
        const val FP_MAX_PITCH_DEGREES: Float = 75.0f
        const val FP_BODY_CLEARANCE_FEET: Float = 0.35f
        const val FP_CEILING_CLEARANCE_FEET: Float = 0.5f
        private const val FP_LOOK_TARGET_DISTANCE_FEET: Float = 4.0f

        private const val EPS = 1e-4f
        private const val HIT_BACKOFF_EPS = 0.01f
    }

    private data class SolidSpan(
        val wallId: String,
        val centerX: Float,
        val centerZ: Float,
        val dirX: Float,
        val dirZ: Float,
        val normalX: Float,
        val normalZ: Float,
        val halfLengthFeet: Float,
        val halfThicknessFeet: Float,
        val bottomY: Float,
        val topY: Float
    )

    private val logicalWallHeight: Float =
        (collisionGeometry?.logicalWallHeightFeet ?: Room3dDisplayDefaults.WALL_HEIGHT_FEET)
            .coerceAtLeast(MIN_EYE_HEIGHT_FEET + 1.0f)

    private val clearance: Float = min(
        CAMERA_CLEARANCE_RADIUS_FEET,
        min(bounds.width, bounds.depth).coerceAtLeast(0.5f) * 0.25f
    )

    private val fpClearance: Float = min(
        FP_BODY_CLEARANCE_FEET,
        min(bounds.width, bounds.depth).coerceAtLeast(0.5f) * 0.22f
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

    // Precomputed solid wall spans with passable doorways carved out for first-person collision.
    private val fpSolidWallSpans: List<SolidSpan> = buildFirstPersonSolidWallSpans(collisionGeometry)

    var viewMode: CameraViewMode = CameraViewMode.OVERVIEW
        private set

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

    // Preserved Overview state while in First-Person mode.
    private var savedOverviewTargetX: Float = defaultTargetX
    private var savedOverviewTargetY: Float = defaultTargetY
    private var savedOverviewTargetZ: Float = defaultTargetZ

    // First-person state.
    private var hasFirstPersonState: Boolean = false
    var fpEyeX: Float = defaultTargetX
        private set
    var fpEyeY: Float = computeFirstPersonEyeHeight()
        private set
    var fpEyeZ: Float = defaultTargetZ
        private set
    var fpYawDegrees: Float = 0f
        private set
    var fpPitchDegrees: Float = 0f
        private set

    var currentMode: CameraMode = CameraMode.ELEVATED_EXTERIOR
        private set
    var exteriorBlend: Float = 1.0f
        private set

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

    fun computeFirstPersonEyeHeight(): Float {
        val ceiling = collisionGeometry?.ceilingHeightFeet
        val capped = if (ceiling != null && ceiling.isFinite()) {
            min(Room3dDisplayDefaults.FIRST_PERSON_EYE_HEIGHT_FEET, ceiling - FP_CEILING_CLEARANCE_FEET)
        } else {
            Room3dDisplayDefaults.FIRST_PERSON_EYE_HEIGHT_FEET
        }
        return max(capped, MIN_EYE_HEIGHT_FEET)
    }

    fun snapshot(): Room3dCameraSnapshot = Room3dCameraSnapshot(
        viewMode = viewMode,
        overviewYawDegrees = yawDegrees,
        overviewPitchDegrees = pitchDegrees,
        overviewDistanceFeet = distanceFeet,
        overviewTargetX = if (viewMode == CameraViewMode.OVERVIEW) targetX else savedOverviewTargetX,
        overviewTargetY = if (viewMode == CameraViewMode.OVERVIEW) targetY else savedOverviewTargetY,
        overviewTargetZ = if (viewMode == CameraViewMode.OVERVIEW) targetZ else savedOverviewTargetZ,
        hasFirstPersonState = hasFirstPersonState,
        fpEyeX = fpEyeX,
        fpEyeY = fpEyeY,
        fpEyeZ = fpEyeZ,
        fpYawDegrees = fpYawDegrees,
        fpPitchDegrees = fpPitchDegrees
    )

    fun restoreSnapshot(snapshot: Room3dCameraSnapshot) {
        yawDegrees = normalizeYaw(snapshot.overviewYawDegrees)
        pitchDegrees = snapshot.overviewPitchDegrees.coerceIn(MIN_PITCH_DEGREES, MAX_PITCH_DEGREES)
        distanceFeet = snapshot.overviewDistanceFeet.coerceIn(minDistanceFeet, maxDistanceFeet)
        savedOverviewTargetX = clampTargetX(snapshot.overviewTargetX)
        savedOverviewTargetY = if (snapshot.overviewTargetY.isFinite()) snapshot.overviewTargetY else defaultTargetY
        savedOverviewTargetZ = clampTargetZ(snapshot.overviewTargetZ)

        hasFirstPersonState = allowFirstPerson && snapshot.hasFirstPersonState
        if (hasFirstPersonState) {
            fpEyeY = computeFirstPersonEyeHeight()
            fpEyeX = snapshot.fpEyeX.coerceIn(
                bounds.minX + fpClearance,
                max(bounds.minX + fpClearance, bounds.maxX - fpClearance)
            )
            fpEyeZ = snapshot.fpEyeZ.coerceIn(
                bounds.minZ + fpClearance,
                max(bounds.minZ + fpClearance, bounds.maxZ - fpClearance)
            )
            fpYawDegrees = normalizeYaw(snapshot.fpYawDegrees)
            fpPitchDegrees = snapshot.fpPitchDegrees.coerceIn(FP_MIN_PITCH_DEGREES, FP_MAX_PITCH_DEGREES)
            if (isFirstPersonPointBlocked(fpEyeX, fpEyeZ, fpClearance)) {
                spawnFirstPersonSafely()
            }
        }

        viewMode = if (allowFirstPerson) snapshot.viewMode else CameraViewMode.OVERVIEW
        hasLastSafeEye = false
        if (viewMode == CameraViewMode.FIRST_PERSON) {
            if (!hasFirstPersonState) spawnFirstPersonSafely()
            syncFirstPersonLookTarget()
        } else {
            targetX = savedOverviewTargetX
            targetY = savedOverviewTargetY
            targetZ = savedOverviewTargetZ
            resolveEye(allowSweepFromLast = false)
        }
    }

    fun setViewMode(mode: CameraViewMode): Boolean {
        if (mode == CameraViewMode.FIRST_PERSON && !allowFirstPerson) return false
        if (mode == viewMode) return false
        if (mode == CameraViewMode.FIRST_PERSON) {
            savedOverviewTargetX = targetX
            savedOverviewTargetY = targetY
            savedOverviewTargetZ = targetZ
            viewMode = CameraViewMode.FIRST_PERSON
            fpEyeY = computeFirstPersonEyeHeight()
            if (!hasFirstPersonState || isFirstPersonPointBlocked(fpEyeX, fpEyeZ, fpClearance)) {
                spawnFirstPersonSafely()
            }
            syncFirstPersonLookTarget()
        } else {
            viewMode = CameraViewMode.OVERVIEW
            targetX = clampTargetX(savedOverviewTargetX)
            targetY = savedOverviewTargetY
            targetZ = clampTargetZ(savedOverviewTargetZ)
            hasLastSafeEye = false
            resolveEye(allowSweepFromLast = false)
        }
        return true
    }

    fun fitToViewport(viewportWidthPx: Int, viewportHeightPx: Int) {
        val aspect = if (viewportWidthPx > 0 && viewportHeightPx > 0) {
            viewportWidthPx.toFloat() / viewportHeightPx.toFloat()
        } else {
            1.0f
        }
        if (viewMode == CameraViewMode.FIRST_PERSON) {
            spawnFirstPersonSafely()
            fpYawDegrees = 0f
            fpPitchDegrees = 0f
            syncFirstPersonLookTarget()
            return
        }
        yawDegrees = INITIAL_YAW_DEGREES
        pitchDegrees = INITIAL_PITCH_DEGREES
        targetX = clampTargetX(defaultTargetX)
        targetY = defaultTargetY
        targetZ = clampTargetZ(defaultTargetZ)
        savedOverviewTargetX = targetX
        savedOverviewTargetY = targetY
        savedOverviewTargetZ = targetZ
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

    fun orbit(deltaXPx: Float, deltaYPx: Float): Boolean {
        if (viewMode == CameraViewMode.FIRST_PERSON) {
            return lookFirstPerson(deltaXPx, deltaYPx)
        }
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

    fun lookFirstPerson(deltaXPx: Float, deltaYPx: Float): Boolean {
        if (viewMode != CameraViewMode.FIRST_PERSON) return false
        if (!deltaXPx.isFinite() || !deltaYPx.isFinite()) return false
        val prevYaw = fpYawDegrees
        val prevPitch = fpPitchDegrees
        fpYawDegrees = normalizeYaw(fpYawDegrees - deltaXPx * FP_LOOK_DEGREES_PER_PX)
        fpPitchDegrees = (fpPitchDegrees - deltaYPx * FP_LOOK_DEGREES_PER_PX)
            .coerceIn(FP_MIN_PITCH_DEGREES, FP_MAX_PITCH_DEGREES)
        syncFirstPersonLookTarget()
        return fpYawDegrees != prevYaw || fpPitchDegrees != prevPitch
    }

    /**
     * Moves the first-person camera relative to current heading using swept collision with wall
     * sliding. Respects room footprint, solid walls (with passable doorway carve-outs!), windows,
     * non-passable doors, and furniture volumes.
     */
    fun moveFirstPerson(forwardFeet: Float, rightFeet: Float): Boolean {
        if (viewMode != CameraViewMode.FIRST_PERSON) return false
        if (!forwardFeet.isFinite() || !rightFeet.isFinite()) return false
        if (abs(forwardFeet) < EPS && abs(rightFeet) < EPS) return false

        val yawRad = Math.toRadians(fpYawDegrees.toDouble())
        val sinY = sin(yawRad).toFloat()
        val cosY = cos(yawRad).toFloat()

        // Right-handed basis where fpYaw = 0 faces -Z:
        val fwdX = -sinY
        val fwdZ = -cosY
        val rgtX = cosY
        val rgtZ = -sinY

        val stepX = fwdX * forwardFeet + rgtX * rightFeet
        val stepZ = fwdZ * forwardFeet + rgtZ * rightFeet

        val prevX = fpEyeX
        val prevZ = fpEyeZ

        val nextFullX = clampFirstPersonX(prevX + stepX)
        val nextFullZ = clampFirstPersonZ(prevZ + stepZ)

        if (!isFirstPersonMoveBlocked(prevX, prevZ, nextFullX, nextFullZ)) {
            fpEyeX = nextFullX
            fpEyeZ = nextFullZ
        } else {
            // Smooth wall sliding: test X-only then Z-only movement.
            val slideX = clampFirstPersonX(prevX + stepX)
            val slideZ = clampFirstPersonZ(prevZ + stepZ)
            val canMoveX = abs(slideX - prevX) > EPS && !isFirstPersonMoveBlocked(prevX, prevZ, slideX, prevZ)
            val canMoveZ = abs(slideZ - prevZ) > EPS && !isFirstPersonMoveBlocked(prevX, prevZ, prevX, slideZ)
            if (canMoveX) {
                fpEyeX = slideX
            }
            if (canMoveZ && !isFirstPersonMoveBlocked(fpEyeX, prevZ, fpEyeX, slideZ)) {
                fpEyeZ = slideZ
            }
        }

        fpEyeY = computeFirstPersonEyeHeight()
        syncFirstPersonLookTarget()
        return abs(fpEyeX - prevX) > EPS || abs(fpEyeZ - prevZ) > EPS
    }

    fun pan(deltaXPx: Float, deltaYPx: Float, viewportHeightPx: Int): Boolean {
        if (viewMode == CameraViewMode.FIRST_PERSON) return false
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
        savedOverviewTargetX = targetX
        savedOverviewTargetZ = targetZ

        resolveEye(allowSweepFromLast = true)
        return targetX != prevTx || targetZ != prevTz ||
            resolvedEyeX != prevEx || resolvedEyeY != prevEy || resolvedEyeZ != prevEz
    }

    fun zoom(scaleFactor: Float): Boolean {
        if (viewMode == CameraViewMode.FIRST_PERSON) return false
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

    fun updateResolvedEyePosition() {
        if (viewMode == CameraViewMode.FIRST_PERSON) {
            syncFirstPersonLookTarget()
            return
        }
        if (!hasLastSafeEye) {
            resolveEye(allowSweepFromLast = false)
        }
    }

    fun computeEyePosition(): Room3dVec3 {
        updateResolvedEyePosition()
        return Room3dVec3(resolvedEyeX, resolvedEyeY, resolvedEyeZ)
    }

    private fun spawnFirstPersonSafely() {
        fpEyeY = computeFirstPersonEyeHeight()
        val cx = clampFirstPersonX(bounds.centerX)
        val cz = clampFirstPersonZ(bounds.centerZ)
        var bestX = cx
        var bestZ = cz
        if (isFirstPersonPointBlocked(cx, cz, fpClearance)) {
            var found = false
            val maxRadius = max(bounds.width, bounds.depth) * 0.5f
            var r = 0.5f
            while (r <= maxRadius && !found) {
                for (step in 0 until 12) {
                    val angle = (step * 30.0) * Math.PI / 180.0
                    val tx = clampFirstPersonX(cx + (cos(angle) * r).toFloat())
                    val tz = clampFirstPersonZ(cz + (sin(angle) * r).toFloat())
                    if (!isFirstPersonPointBlocked(tx, tz, fpClearance)) {
                        bestX = tx
                        bestZ = tz
                        found = true
                        break
                    }
                }
                r += 0.75f
            }
        }
        fpEyeX = bestX
        fpEyeZ = bestZ
        hasFirstPersonState = true
    }

    private fun syncFirstPersonLookTarget() {
        val yawRad = Math.toRadians(fpYawDegrees.toDouble())
        val pitchRad = Math.toRadians(fpPitchDegrees.toDouble())
        val cosP = cos(pitchRad).toFloat()
        val dirX = -sin(yawRad).toFloat() * cosP
        val dirY = sin(pitchRad).toFloat()
        val dirZ = -cos(yawRad).toFloat() * cosP

        resolvedEyeX = fpEyeX
        resolvedEyeY = fpEyeY
        resolvedEyeZ = fpEyeZ
        targetX = fpEyeX + dirX * FP_LOOK_TARGET_DISTANCE_FEET
        targetY = fpEyeY + dirY * FP_LOOK_TARGET_DISTANCE_FEET
        targetZ = fpEyeZ + dirZ * FP_LOOK_TARGET_DISTANCE_FEET
        currentMode = CameraMode.INTERIOR
        exteriorBlend = 0f
    }

    private fun clampFirstPersonX(x: Float): Float {
        if (!x.isFinite()) return bounds.centerX
        val minX = bounds.minX + fpClearance
        val maxX = bounds.maxX - fpClearance
        return if (minX <= maxX) x.coerceIn(minX, maxX) else bounds.centerX
    }

    private fun clampFirstPersonZ(z: Float): Float {
        if (!z.isFinite()) return bounds.centerZ
        val minZ = bounds.minZ + fpClearance
        val maxZ = bounds.maxZ - fpClearance
        return if (minZ <= maxZ) z.coerceIn(minZ, maxZ) else bounds.centerZ
    }

    private fun isFirstPersonMoveBlocked(x0: Float, z0: Float, x1: Float, z1: Float): Boolean {
        if (isFirstPersonPointBlocked(x1, z1, fpClearance)) return true
        val dx = x1 - x0
        val dz = z1 - z0
        val bodyY = min(1.5f, fpEyeY)

        for (i in 0 until fpSolidWallSpans.size) {
            val s = fpSolidWallSpans[i]
            val t = intersectSegmentWithOrientedPrism(
                x0, bodyY, z0,
                dx, 0f, dz,
                s.centerX, s.centerZ, s.dirX, s.dirZ, s.normalX, s.normalZ,
                s.halfLengthFeet + fpClearance,
                s.halfThicknessFeet + fpClearance,
                s.bottomY - 0.1f,
                s.topY + 0.1f,
                skipStartInside = false
            )
            if (t < 1.0f) return true
        }

        val geom = collisionGeometry ?: return false
        val barriers = geom.openingBarriers
        for (i in 0 until barriers.size) {
            val b = barriers[i]
            if (b.isPassableInFirstPerson) continue
            val t = intersectSegmentWithOrientedPrism(
                x0, bodyY, z0,
                dx, 0f, dz,
                b.centerX, b.centerZ, b.dirX, b.dirZ, b.normalX, b.normalZ,
                b.halfLengthFeet + fpClearance,
                b.halfThicknessFeet + fpClearance,
                b.bottomY - 0.1f,
                b.topY + 0.1f,
                skipStartInside = false
            )
            if (t < 1.0f) return true
        }

        val boxes = geom.furnitureColliders
        for (i in 0 until boxes.size) {
            val f = boxes[i]
            if (f.maxY <= 0.25f) continue
            val t = if (abs(f.rotationYDegrees) <= 1e-3f) {
                intersectSegmentWithAabb(
                    x0, bodyY, z0,
                    dx, 0f, dz,
                    f.minX - fpClearance, f.maxX + fpClearance,
                    -1f, 100f,
                    f.minZ - fpClearance, f.maxZ + fpClearance,
                    skipStartInside = false
                )
            } else {
                val rad = Math.toRadians(f.rotationYDegrees.toDouble())
                val dX = cos(rad).toFloat()
                val dZ = sin(rad).toFloat()
                intersectSegmentWithOrientedPrism(
                    x0, bodyY, z0,
                    dx, 0f, dz,
                    f.centerX, f.centerZ, dX, dZ, -dZ, dX,
                    f.halfWidthX + fpClearance,
                    f.halfDepthZ + fpClearance,
                    -1f, 100f,
                    skipStartInside = false
                )
            }
            if (t < 1.0f) return true
        }
        return false
    }

    private fun isFirstPersonPointBlocked(px: Float, pz: Float, radius: Float): Boolean {
        if (px < bounds.minX + radius - EPS || px > bounds.maxX - radius + EPS ||
            pz < bounds.minZ + radius - EPS || pz > bounds.maxZ - radius + EPS
        ) {
            return true
        }
        for (i in 0 until fpSolidWallSpans.size) {
            val s = fpSolidWallSpans[i]
            val rx = px - s.centerX
            val rz = pz - s.centerZ
            val lx = rx * s.dirX + rz * s.dirZ
            val lz = rx * s.normalX + rz * s.normalZ
            if (abs(lx) < s.halfLengthFeet + radius && abs(lz) < s.halfThicknessFeet + radius) {
                return true
            }
        }
        val geom = collisionGeometry ?: return false
        val barriers = geom.openingBarriers
        for (i in 0 until barriers.size) {
            val b = barriers[i]
            if (b.isPassableInFirstPerson) continue
            val rx = px - b.centerX
            val rz = pz - b.centerZ
            val lx = rx * b.dirX + rz * b.dirZ
            val lz = rx * b.normalX + rz * b.normalZ
            if (abs(lx) < b.halfLengthFeet + radius && abs(lz) < b.halfThicknessFeet + radius) {
                return true
            }
        }
        val boxes = geom.furnitureColliders
        for (i in 0 until boxes.size) {
            val f = boxes[i]
            if (f.maxY <= 0.25f) continue
            if (isPointInsideFurnitureBox2D(f, px, pz, radius)) {
                return true
            }
        }
        return false
    }

    private fun isPointInsideFurnitureBox2D(
        f: Room3dBoxCollider,
        px: Float,
        pz: Float,
        radius: Float
    ): Boolean {
        if (abs(f.rotationYDegrees) <= 1e-3f) {
            return px > f.minX - radius && px < f.maxX + radius &&
                pz > f.minZ - radius && pz < f.maxZ + radius
        }
        val rad = Math.toRadians(f.rotationYDegrees.toDouble())
        val dX = cos(rad).toFloat()
        val dZ = sin(rad).toFloat()
        val rx = px - f.centerX
        val rz = pz - f.centerZ
        val lx = rx * dX + rz * dZ
        val lz = -rx * dZ + rz * dX
        return abs(lx) < f.halfWidthX + radius && abs(lz) < f.halfDepthZ + radius
    }

    /**
     * Subtracts passable doorway spans from each wall collider once at camera creation so
     * first-person movement treats valid doorways as clean walkable openings while every solid
     * wall section, window, and narrow/elevated door remains strictly blocking.
     */
    private fun buildFirstPersonSolidWallSpans(geom: Room3dCollisionGeometry?): List<SolidSpan> {
        if (geom == null) return emptyList()
        val passableByWall = geom.openingBarriers
            .filter { it.isPassableInFirstPerson }
            .groupBy { it.wallId }

        val out = mutableListOf<SolidSpan>()
        for (w in geom.wallColliders) {
            val doorways = passableByWall[w.wallId].orEmpty()
            if (doorways.isEmpty()) {
                out.add(spanFromRange(w, 0f, w.lengthFeet))
                continue
            }
            val intervals = doorways.mapNotNull { d ->
                val t0 = ((d.startX - w.startX) * w.dirX + (d.startZ - w.startZ) * w.dirZ)
                    .coerceIn(0f, w.lengthFeet)
                val t1 = ((d.endX - w.startX) * w.dirX + (d.endZ - w.startZ) * w.dirZ)
                    .coerceIn(0f, w.lengthFeet)
                val a = min(t0, t1)
                val b = max(t0, t1)
                if (b - a > EPS) a to b else null
            }.sortedBy { it.first }

            var cursor = 0f
            for ((a, b) in intervals) {
                if (a > cursor + EPS) {
                    out.add(spanFromRange(w, cursor, a))
                }
                cursor = max(cursor, b)
            }
            if (w.lengthFeet > cursor + EPS) {
                out.add(spanFromRange(w, cursor, w.lengthFeet))
            }
        }
        return out
    }

    private fun spanFromRange(w: Room3dWallCollider, startDist: Float, endDist: Float): SolidSpan {
        val sx = w.startX + w.dirX * startDist
        val sz = w.startZ + w.dirZ * startDist
        val ex = w.startX + w.dirX * endDist
        val ez = w.startZ + w.dirZ * endDist
        return SolidSpan(
            wallId = w.wallId,
            centerX = (sx + ex) * 0.5f,
            centerZ = (sz + ez) * 0.5f,
            dirX = w.dirX,
            dirZ = w.dirZ,
            normalX = w.normalX,
            normalZ = w.normalZ,
            halfLengthFeet = (endDist - startDist) * 0.5f,
            halfThicknessFeet = w.halfThicknessFeet,
            bottomY = w.bottomY,
            topY = w.topY
        )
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

        val footprintHoriz = computeFootprintRayDistance(targetX, targetZ, dirHorizX, dirHorizZ)
        val interiorWallHoriz = computeInteriorSafeHorizDistance(
            targetX, targetZ, dirHorizX, dirHorizZ, footprintHoriz
        )

        val blend = smoothstep(transitionLowY, transitionHighY, desiredEyeY)
        exteriorBlend = blend

        val effectiveHoriz = interiorWallHoriz + (desiredHoriz - interiorWallHoriz) * blend
        var candidateEyeY = desiredEyeY

        val isHorizontallyOutside = effectiveHoriz > interiorWallHoriz + EPS
        if (isHorizontallyOutside) {
            candidateEyeY = max(candidateEyeY, transitionLowY)
        }

        var candidateEyeX = targetX + dirHorizX * effectiveHoriz
        var candidateEyeZ = targetZ + dirHorizZ * effectiveHoriz

        val geom = collisionGeometry
        if (geom != null) {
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

        if (!candidateEyeX.isFinite()) candidateEyeX = defaultTargetX
        if (!candidateEyeZ.isFinite()) candidateEyeZ = defaultTargetZ
        if (!candidateEyeY.isFinite()) candidateEyeY = transitionLowY
        candidateEyeY = max(candidateEyeY, MIN_EYE_HEIGHT_FEET)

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
            val t = if (abs(f.rotationYDegrees) <= 1e-3f) {
                intersectSegmentWithAabb(
                    ox, oy, oz, dx, dy, dz,
                    f.minX - radius, f.maxX + radius,
                    f.minY - radius, f.maxY + radius,
                    f.minZ - radius, f.maxZ + radius,
                    skipStartInside
                )
            } else {
                val rad = Math.toRadians(f.rotationYDegrees.toDouble())
                val dX = cos(rad).toFloat()
                val dZ = sin(rad).toFloat()
                intersectSegmentWithOrientedPrism(
                    ox, oy, oz, dx, dy, dz,
                    f.centerX, f.centerZ, dX, dZ, -dZ, dX,
                    f.halfWidthX + radius,
                    f.halfDepthZ + radius,
                    f.minY - radius,
                    f.maxY + radius,
                    skipStartInside
                )
            }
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
            if (py >= f.minY - radius && py <= f.maxY + radius) {
                if (abs(f.rotationYDegrees) <= 1e-3f) {
                    if (px >= f.minX - radius && px <= f.maxX + radius &&
                        pz >= f.minZ - radius && pz <= f.maxZ + radius
                    ) {
                        return true
                    }
                } else {
                    val rad = Math.toRadians(f.rotationYDegrees.toDouble())
                    val dX = cos(rad).toFloat()
                    val dZ = sin(rad).toFloat()
                    val rx = px - f.centerX
                    val rz = pz - f.centerZ
                    val localX = rx * dX + rz * dZ
                    val localZ = -rx * dZ + rz * dX
                    if (abs(localX) <= f.halfWidthX + radius && abs(localZ) <= f.halfDepthZ + radius) {
                        return true
                    }
                }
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
