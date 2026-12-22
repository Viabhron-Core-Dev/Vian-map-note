package com.example.ui.memorypalace

import com.example.data.memorypalace.Room3dBounds
import com.example.data.memorypalace.Room3dVec3
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.tan

/**
 * Pure Kotlin spherical orbit camera for the read-only 3D Room Viewer.
 *
 * Clamps pitch and distance so the camera cannot dip underneath the floor, clip straight inside
 * the room center, or zoom excessively far away.
 */
class Room3dCamera(
    private val bounds: Room3dBounds
) {
    companion object {
        const val FOV_Y_DEGREES: Float = 48.0f
        const val INITIAL_YAW_DEGREES: Float = 36.0f
        const val INITIAL_PITCH_DEGREES: Float = 38.0f
        const val MIN_PITCH_DEGREES: Float = 14.0f
        const val MAX_PITCH_DEGREES: Float = 82.0f
        const val ORBIT_DEGREES_PER_PX: Float = 0.28f
        const val PAN_MARGIN_FEET: Float = 2.0f
        const val NEAR_PLANE: Float = 0.25f
        const val FAR_PLANE_MIN: Float = 200.0f
    }

    private val defaultTargetX: Float = bounds.centerX
    private val defaultTargetY: Float = (bounds.height * 0.28f).coerceIn(0.8f, 3.0f)
    private val defaultTargetZ: Float = bounds.centerZ

    private val boundingRadius: Float = max(
        hypot(bounds.width * 0.5, hypot(bounds.height * 0.5, bounds.depth * 0.5)).toFloat(),
        3.0f
    )

    val minDistanceFeet: Float = max(boundingRadius * 0.55f, 4.5f)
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

    val farPlane: Float
        get() = max(FAR_PLANE_MIN, maxDistanceFeet + boundingRadius * 3.0f)

    fun fitToViewport(viewportWidthPx: Int, viewportHeightPx: Int) {
        val aspect = if (viewportWidthPx > 0 && viewportHeightPx > 0) {
            viewportWidthPx.toFloat() / viewportHeightPx.toFloat()
        } else {
            1.0f
        }
        yawDegrees = INITIAL_YAW_DEGREES
        pitchDegrees = INITIAL_PITCH_DEGREES
        targetX = defaultTargetX
        targetY = defaultTargetY
        targetZ = defaultTargetZ
        distanceFeet = computeFitDistance(aspect)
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
     * Returns true if the camera state actually changed.
     */
    fun orbit(deltaXPx: Float, deltaYPx: Float): Boolean {
        if (!deltaXPx.isFinite() || !deltaYPx.isFinite()) return false
        val nextYaw = (yawDegrees - deltaXPx * ORBIT_DEGREES_PER_PX) % 360f
        val nextPitch = (pitchDegrees + deltaYPx * ORBIT_DEGREES_PER_PX)
            .coerceIn(MIN_PITCH_DEGREES, MAX_PITCH_DEGREES)
        val changed = nextYaw != yawDegrees || nextPitch != pitchDegrees
        yawDegrees = nextYaw
        pitchDegrees = nextPitch
        return changed
    }

    /**
     * Two-finger drag: pans target across the floor XZ plane aligned with current camera heading.
     * Returns true if the camera state actually changed.
     */
    fun pan(deltaXPx: Float, deltaYPx: Float, viewportHeightPx: Int): Boolean {
        if (!deltaXPx.isFinite() || !deltaYPx.isFinite()) return false
        val safeHeight = max(viewportHeightPx, 1).toFloat()
        val feetPerPixel = (2.0f * distanceFeet * tan(Math.toRadians((FOV_Y_DEGREES * 0.5f).toDouble())).toFloat()) / safeHeight
        val yawRad = Math.toRadians(yawDegrees.toDouble())
        val sinY = sin(yawRad).toFloat()
        val cosY = cos(yawRad).toFloat()

        // Camera forward projected onto XZ is (-sinY, -cosY); right is (cosY, -sinY).
        val rightX = cosY
        val rightZ = -sinY
        val forwardX = -sinY
        val forwardZ = -cosY

        val moveRight = -deltaXPx * feetPerPixel
        val moveForward = deltaYPx * feetPerPixel

        val nextX = (targetX + rightX * moveRight + forwardX * moveForward)
            .coerceIn(bounds.minX - PAN_MARGIN_FEET, bounds.maxX + PAN_MARGIN_FEET)
        val nextZ = (targetZ + rightZ * moveRight + forwardZ * moveForward)
            .coerceIn(bounds.minZ - PAN_MARGIN_FEET, bounds.maxZ + PAN_MARGIN_FEET)

        val changed = nextX != targetX || nextZ != targetZ
        targetX = nextX
        targetZ = nextZ
        return changed
    }

    /**
     * Pinch zoom: scaleFactor > 1 zooms in (smaller distance), < 1 zooms out.
     * Returns true if distance actually changed.
     */
    fun zoom(scaleFactor: Float): Boolean {
        if (!scaleFactor.isFinite() || scaleFactor <= 0.05f) return false
        val nextDist = (distanceFeet / scaleFactor).coerceIn(minDistanceFeet, maxDistanceFeet)
        val changed = nextDist != distanceFeet
        distanceFeet = nextDist
        return changed
    }

    fun computeEyePosition(): Room3dVec3 {
        val yawRad = Math.toRadians(yawDegrees.toDouble())
        val pitchRad = Math.toRadians(pitchDegrees.toDouble())
        val horiz = distanceFeet * cos(pitchRad).toFloat()
        val eyeX = targetX + horiz * sin(yawRad).toFloat()
        val eyeY = max(targetY + distanceFeet * sin(pitchRad).toFloat(), 0.75f)
        val eyeZ = targetZ + horiz * cos(yawRad).toFloat()
        return Room3dVec3(eyeX, eyeY, eyeZ)
    }
}
