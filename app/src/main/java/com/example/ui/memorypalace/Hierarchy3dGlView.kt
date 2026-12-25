package com.example.ui.memorypalace

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.memorypalace.Hierarchy3dColoredLines
import com.example.data.memorypalace.Hierarchy3dColoredMesh
import com.example.data.memorypalace.Hierarchy3dDisplayDefaults
import com.example.data.memorypalace.Hierarchy3dLabelAnchor
import com.example.data.memorypalace.Hierarchy3dLabelKind
import com.example.data.memorypalace.MemoryPalaceLocalPlacement2D
import com.example.data.memorypalace.Room3dBounds
import com.example.data.memorypalace.Room3dColor
import com.example.data.memorypalace.Room3dRay
import com.example.data.memorypalace.Room3dSpatialMath
import com.example.ui.theme.SurfaceBorderLight
import com.example.ui.theme.TextDarkPrimary
import com.example.ui.theme.TextDarkSecondary
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/**
 * Pure primitive snapshot for Overview-only Building 3D and Area 3D cameras.
 */
data class Hierarchy3dCameraSnapshot(
    val yawDegrees: Float,
    val pitchDegrees: Float,
    val distanceFeet: Float,
    val targetX: Float,
    val targetY: Float,
    val targetZ: Float
)

/**
 * Overview-only orbit/pan/zoom camera shared by Building 3D and Area 3D.
 * First-Person mode is strictly reserved for single-room [Room3dCamera].
 */
class Hierarchy3dCamera(
    initialBounds: Room3dBounds
) {
    companion object {
        const val FOV_Y_DEGREES = 46f
        const val INITIAL_YAW_DEGREES = 38f
        const val INITIAL_PITCH_DEGREES = 40f
        const val MIN_PITCH_DEGREES = 14f
        const val MAX_PITCH_DEGREES = 84f
        const val MIN_EYE_Y_FEET = 1.2f
        const val ORBIT_DEGREES_PER_PX = 0.28f
        const val NEAR_PLANE = 0.3f
        const val FAR_PLANE_MIN = 420f
        private const val EPS = 1e-4f
    }

    private var bounds: Room3dBounds = initialBounds
    var viewportWidthPx: Int = 1080
        private set
    var viewportHeightPx: Int = 1920
        private set

    var yawDegrees: Float = INITIAL_YAW_DEGREES
        private set
    var pitchDegrees: Float = INITIAL_PITCH_DEGREES
        private set
    var distanceFeet: Float = 40f
        private set
    var targetX: Float = initialBounds.centerX
        private set
    var targetY: Float = initialBounds.centerY
        private set
    var targetZ: Float = initialBounds.centerZ
        private set

    var resolvedEyeX: Float = 0f
        private set
    var resolvedEyeY: Float = 20f
        private set
    var resolvedEyeZ: Float = 20f
        private set

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val invVpMatrix = FloatArray(16)

    init {
        fitToBounds()
    }

    private fun sceneRadius(): Float {
        val w = bounds.width.coerceAtLeast(4f)
        val h = bounds.height.coerceAtLeast(4f)
        val d = bounds.depth.coerceAtLeast(4f)
        return (hypot(hypot(w, d), h) * 0.5f).coerceAtLeast(8f)
    }

    private fun minDistance(): Float = max(8f, sceneRadius() * 0.22f)
    private fun maxDistance(): Float = max(120f, sceneRadius() * 6.5f)

    fun setViewport(widthPx: Int, heightPx: Int) {
        if (widthPx > 0 && heightPx > 0) {
            viewportWidthPx = widthPx
            viewportHeightPx = heightPx
            recomputeMatrices()
        }
    }

    fun updateBoundsPreservePose(newBounds: Room3dBounds) {
        bounds = newBounds
        distanceFeet = distanceFeet.coerceIn(minDistance(), maxDistance())
        clampTarget()
        recomputeMatrices()
    }

    fun fitToBounds() {
        yawDegrees = INITIAL_YAW_DEGREES
        pitchDegrees = INITIAL_PITCH_DEGREES
        targetX = bounds.centerX
        targetY = bounds.centerY * 0.7f
        targetZ = bounds.centerZ

        val aspect = (viewportWidthPx.toFloat() / max(1, viewportHeightPx).toFloat()).coerceIn(0.42f, 2.4f)
        val halfFovRad = Math.toRadians((FOV_Y_DEGREES * 0.5f).toDouble())
        val tanHalfFovY = tan(halfFovRad).toFloat().coerceAtLeast(0.15f)
        val tanHalfFovX = (tanHalfFovY * aspect).coerceAtLeast(0.12f)
        val r = sceneRadius()
        val distV = (r * 1.18f) / tanHalfFovY
        val distH = (r * 1.18f) / tanHalfFovX
        distanceFeet = max(distV, distH).coerceIn(minDistance(), maxDistance())
        recomputeMatrices()
    }

    fun snapshot(): Hierarchy3dCameraSnapshot = Hierarchy3dCameraSnapshot(
        yawDegrees = yawDegrees,
        pitchDegrees = pitchDegrees,
        distanceFeet = distanceFeet,
        targetX = targetX,
        targetY = targetY,
        targetZ = targetZ
    )

    fun restoreSnapshot(snap: Hierarchy3dCameraSnapshot) {
        if (!snap.yawDegrees.isFinite() || !snap.pitchDegrees.isFinite() || !snap.distanceFeet.isFinite() ||
            !snap.targetX.isFinite() || !snap.targetY.isFinite() || !snap.targetZ.isFinite()
        ) return
        yawDegrees = ((snap.yawDegrees % 360f) + 360f) % 360f
        pitchDegrees = snap.pitchDegrees.coerceIn(MIN_PITCH_DEGREES, MAX_PITCH_DEGREES)
        distanceFeet = snap.distanceFeet.coerceIn(minDistance(), maxDistance())
        targetX = snap.targetX
        targetY = snap.targetY
        targetZ = snap.targetZ
        clampTarget()
        recomputeMatrices()
    }

    fun orbit(deltaXPx: Float, deltaYPx: Float): Boolean {
        if (!deltaXPx.isFinite() || !deltaYPx.isFinite()) return false
        yawDegrees = ((yawDegrees - deltaXPx * ORBIT_DEGREES_PER_PX) % 360f + 360f) % 360f
        pitchDegrees = (pitchDegrees + deltaYPx * ORBIT_DEGREES_PER_PX)
            .coerceIn(MIN_PITCH_DEGREES, MAX_PITCH_DEGREES)
        recomputeMatrices()
        return true
    }

    fun pan(deltaXPx: Float, deltaYPx: Float): Boolean {
        if (!deltaXPx.isFinite() || !deltaYPx.isFinite()) return false
        val w = max(1, viewportWidthPx).toFloat()
        val h = max(1, viewportHeightPx).toFloat()
        val worldSpan = distanceFeet * 1.15f
        val yawRad = Math.toRadians(yawDegrees.toDouble())
        val rightX = cos(yawRad).toFloat()
        val rightZ = -sin(yawRad).toFloat()
        val forwardX = -sin(yawRad).toFloat()
        val forwardZ = -cos(yawRad).toFloat()

        val moveRight = -(deltaXPx / w) * worldSpan
        val moveForward = (deltaYPx / h) * worldSpan

        targetX += rightX * moveRight + forwardX * moveForward
        targetZ += rightZ * moveRight + forwardZ * moveForward
        clampTarget()
        recomputeMatrices()
        return true
    }

    fun zoom(scaleFactor: Float): Boolean {
        if (!scaleFactor.isFinite() || scaleFactor <= 0.05f) return false
        val nextDist = (distanceFeet / scaleFactor.coerceIn(0.6f, 1.6f))
            .coerceIn(minDistance(), maxDistance())
        if (abs(nextDist - distanceFeet) < 1e-3f) return false
        distanceFeet = nextDist
        recomputeMatrices()
        return true
    }

    private fun clampTarget() {
        val margin = max(16f, sceneRadius() * 0.9f)
        targetX = targetX.coerceIn(bounds.minX - margin, bounds.maxX + margin)
        targetY = targetY.coerceIn(bounds.minY - 2f, bounds.maxY + 8f)
        targetZ = targetZ.coerceIn(bounds.minZ - margin, bounds.maxZ + margin)
    }

    private fun recomputeMatrices() {
        val yawRad = Math.toRadians(yawDegrees.toDouble())
        val pitchRad = Math.toRadians(pitchDegrees.toDouble())
        val cosPitch = cos(pitchRad).toFloat()
        val sinPitch = sin(pitchRad).toFloat()
        val sinYaw = sin(yawRad).toFloat()
        val cosYaw = cos(yawRad).toFloat()

        resolvedEyeX = targetX + distanceFeet * cosPitch * sinYaw
        resolvedEyeY = max(MIN_EYE_Y_FEET, targetY + distanceFeet * sinPitch)
        resolvedEyeZ = targetZ + distanceFeet * cosPitch * cosYaw

        buildLookAtMatrix(
            viewMatrix,
            resolvedEyeX, resolvedEyeY, resolvedEyeZ,
            targetX, targetY, targetZ
        )
        val aspect = viewportWidthPx.toFloat() / max(1, viewportHeightPx).toFloat()
        val farPlane = max(FAR_PLANE_MIN, distanceFeet + sceneRadius() * 4f)
        buildPerspectiveMatrix(projMatrix, FOV_Y_DEGREES, aspect, NEAR_PLANE, farPlane)
        multiply4x4(vpMatrix, projMatrix, viewMatrix)
        Room3dSpatialMath.invertMatrix4x4(vpMatrix, invVpMatrix)
    }

    fun copyVpMatrix(out16: FloatArray) {
        System.arraycopy(vpMatrix, 0, out16, 0, 16)
    }

    fun unprojectRay(screenX: Float, screenY: Float): Room3dRay? =
        Room3dSpatialMath.unprojectScreenToRay(
            screenX = screenX,
            screenY = screenY,
            invVpMatrix = invVpMatrix,
            viewportWidthPx = viewportWidthPx,
            viewportHeightPx = viewportHeightPx
        )

    fun intersectScreenPointWithGroundInches(screenX: Float, screenY: Float): MemoryPalaceLocalPlacement2D? {
        val ray = unprojectRay(screenX, screenY) ?: return null
        return intersectRayWithGroundInches(ray)
    }

    fun intersectRayWithGroundInches(ray: Room3dRay): MemoryPalaceLocalPlacement2D? {
        if (abs(ray.dirY) < EPS) return null
        val t = (0f - ray.originY) / ray.dirY
        if (!t.isFinite() || t <= 0f || t > 1500f) return null
        val wx = ray.originX + ray.dirX * t
        val wz = ray.originZ + ray.dirZ * t
        val xIn = (wx * Hierarchy3dDisplayDefaults.INCHES_PER_FOOT)
        val yIn = (wz * Hierarchy3dDisplayDefaults.INCHES_PER_FOOT)
        if (!xIn.isFinite() || !yIn.isFinite()) return null
        // Snap lightly to whole-inch coordinates for tidy numeric inputs while preserving precision
        val snappedX = (xIn * 2.0).roundToInt() / 2.0
        val snappedY = (yIn * 2.0).roundToInt() / 2.0
        return MemoryPalaceLocalPlacement2D(snappedX, snappedY)
    }

    private fun buildLookAtMatrix(
        out: FloatArray,
        eyeX: Float, eyeY: Float, eyeZ: Float,
        centerX: Float, centerY: Float, centerZ: Float
    ) {
        var fx = centerX - eyeX
        var fy = centerY - eyeY
        var fz = centerZ - eyeZ
        val fLen = sqrtCompat(fx * fx + fy * fy + fz * fz).coerceAtLeast(EPS)
        fx /= fLen; fy /= fLen; fz /= fLen

        // up = (0, 1, 0), s = f x up
        var sx = -fz
        val sy = 0f
        var sz = fx
        val sLen = sqrtCompat(sx * sx + sz * sz).coerceAtLeast(EPS)
        sx /= sLen; sz /= sLen

        // u = s x f
        val ux = sy * fz - sz * fy
        val uy = sz * fx - sx * fz
        val uz = sx * fy - sy * fx

        out[0] = sx; out[4] = sy; out[8] = sz; out[12] = -(sx * eyeX + sy * eyeY + sz * eyeZ)
        out[1] = ux; out[5] = uy; out[9] = uz; out[13] = -(ux * eyeX + uy * eyeY + uz * eyeZ)
        out[2] = -fx; out[6] = -fy; out[10] = -fz; out[14] = (fx * eyeX + fy * eyeY + fz * eyeZ)
        out[3] = 0f; out[7] = 0f; out[11] = 0f; out[15] = 1f
    }

    private fun buildPerspectiveMatrix(
        out: FloatArray,
        fovYDeg: Float,
        aspect: Float,
        near: Float,
        far: Float
    ) {
        val f = (1.0 / tan(Math.toRadians(fovYDeg.toDouble()) * 0.5)).toFloat()
        val rangeInv = 1f / (near - far)
        out.fill(0f)
        out[0] = f / aspect.coerceAtLeast(0.1f)
        out[5] = f
        out[10] = (far + near) * rangeInv
        out[11] = -1f
        out[14] = 2f * far * near * rangeInv
    }

    private fun multiply4x4(out: FloatArray, a: FloatArray, b: FloatArray) {
        for (col in 0..3) {
            val c4 = col * 4
            val b0 = b[c4]
            val b1 = b[c4 + 1]
            val b2 = b[c4 + 2]
            val b3 = b[c4 + 3]
            out[c4] = a[0] * b0 + a[4] * b1 + a[8] * b2 + a[12] * b3
            out[c4 + 1] = a[1] * b0 + a[5] * b1 + a[9] * b2 + a[13] * b3
            out[c4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            out[c4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
    }

    private fun sqrtCompat(v: Float): Float = kotlin.math.sqrt(v.coerceAtLeast(0f))
}

data class Hierarchy3dRenderData(
    val version: Int,
    val backgroundColor: Room3dColor,
    val opaqueMesh: Hierarchy3dColoredMesh,
    val translucentMesh: Hierarchy3dColoredMesh,
    val lineBuffer: Hierarchy3dColoredLines,
    val highlightLines: Hierarchy3dColoredLines
)

private class Hierarchy3dGpuBatch(
    var vboId: Int = 0,
    var iboId: Int = 0,
    var indexCount: Int = 0,
    var vertexCount: Int = 0
)

/**
 * Lightweight OpenGL ES 2.0 renderer for Building 3D & Area 3D scenes.
 * Supports smooth live VBO re-uploads on Area Point/Path mutations with zero per-frame allocations.
 */
class Hierarchy3dRenderer(
    initialData: Hierarchy3dRenderData,
    private val camera: Hierarchy3dCamera,
    private val onFirstFrameRendered: () -> Unit,
    private val onRenderError: (Throwable) -> Unit,
    private val onProjectionUpdated: (FloatArray, Int, Int) -> Unit
) : GLSurfaceView.Renderer {

    @Volatile
    private var latestData: Hierarchy3dRenderData = initialData
    private var uploadedVersion: Int = -1

    private var triProgram = 0
    private var triMvpLoc = -1
    private var triPosLoc = -1
    private var triNormLoc = -1
    private var triColorLoc = -1
    private var triLitLoc = -1

    private var lineProgram = 0
    private var lineMvpLoc = -1
    private var linePosLoc = -1
    private var lineColorLoc = -1

    private val opaqueGpu = Hierarchy3dGpuBatch()
    private val translucentGpu = Hierarchy3dGpuBatch()
    private val lineGpu = Hierarchy3dGpuBatch()
    private val highlightGpu = Hierarchy3dGpuBatch()

    private val vpMatrix = FloatArray(16)
    private val lastBroadcastVp = FloatArray(16)
    private var lastBroadcastW = -1
    private var lastBroadcastH = -1
    private var hasSignaledFirstFrame = false

    fun updateRenderData(next: Hierarchy3dRenderData) {
        latestData = next
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        try {
            val bg = latestData.backgroundColor
            GLES20.glClearColor(bg.r, bg.g, bg.b, bg.a)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)

            triProgram = createProgram(TRI_VERTEX_SHADER, TRI_FRAGMENT_SHADER)
            triMvpLoc = GLES20.glGetUniformLocation(triProgram, "uMvp")
            triLitLoc = GLES20.glGetUniformLocation(triProgram, "uLit")
            triPosLoc = GLES20.glGetAttribLocation(triProgram, "aPos")
            triNormLoc = GLES20.glGetAttribLocation(triProgram, "aNorm")
            triColorLoc = GLES20.glGetAttribLocation(triProgram, "aColor")

            lineProgram = createProgram(LINE_VERTEX_SHADER, LINE_FRAGMENT_SHADER)
            lineMvpLoc = GLES20.glGetUniformLocation(lineProgram, "uMvp")
            linePosLoc = GLES20.glGetAttribLocation(lineProgram, "aPos")
            lineColorLoc = GLES20.glGetAttribLocation(lineProgram, "aColor")

            uploadedVersion = -1
            syncGpuBuffers(latestData)
        } catch (t: Throwable) {
            onRenderError(t)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        GLES20.glViewport(0, 0, width, height)
        camera.setViewport(width, height)
        lastBroadcastW = -1
    }

    override fun onDrawFrame(gl: GL10?) {
        try {
            val current = latestData
            if (uploadedVersion != current.version) {
                syncGpuBuffers(current)
            }

            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            camera.copyVpMatrix(vpMatrix)

            // Draw opaque geometry first
            if (opaqueGpu.indexCount > 0 && opaqueGpu.vboId != 0 && opaqueGpu.iboId != 0) {
                GLES20.glDepthMask(true)
                drawMeshBatch(opaqueGpu, lit = 1f)
            }

            // Draw structural/grid/highlight lines
            drawLineBatch(lineGpu, width = 2.0f)
            drawLineBatch(highlightGpu, width = 4.2f)

            // Draw translucent envelopes with depth write off
            if (translucentGpu.indexCount > 0 && translucentGpu.vboId != 0 && translucentGpu.iboId != 0) {
                GLES20.glDepthMask(false)
                drawMeshBatch(translucentGpu, lit = 0.7f)
                GLES20.glDepthMask(true)
            }

            maybePublishProjection()
            if (!hasSignaledFirstFrame) {
                hasSignaledFirstFrame = true
                onFirstFrameRendered()
            }
        } catch (t: Throwable) {
            onRenderError(t)
        }
    }

    fun releaseGl() {
        val ids = intArrayOf(
            opaqueGpu.vboId, opaqueGpu.iboId,
            translucentGpu.vboId, translucentGpu.iboId,
            lineGpu.vboId, highlightGpu.vboId
        ).filter { it != 0 }.toIntArray()
        if (ids.isNotEmpty()) {
            GLES20.glDeleteBuffers(ids.size, ids, 0)
        }
        opaqueGpu.vboId = 0; opaqueGpu.iboId = 0; opaqueGpu.indexCount = 0
        translucentGpu.vboId = 0; translucentGpu.iboId = 0; translucentGpu.indexCount = 0
        lineGpu.vboId = 0; lineGpu.vertexCount = 0
        highlightGpu.vboId = 0; highlightGpu.vertexCount = 0

        if (triProgram != 0) {
            GLES20.glDeleteProgram(triProgram)
            triProgram = 0
        }
        if (lineProgram != 0) {
            GLES20.glDeleteProgram(lineProgram)
            lineProgram = 0
        }
    }

    private fun drawMeshBatch(batch: Hierarchy3dGpuBatch, lit: Float) {
        GLES20.glUseProgram(triProgram)
        GLES20.glUniformMatrix4fv(triMvpLoc, 1, false, vpMatrix, 0)
        GLES20.glUniform1f(triLitLoc, lit)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, batch.vboId)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, batch.iboId)

        val stride = Hierarchy3dColoredMesh.FLOATS_PER_VERTEX * 4
        GLES20.glEnableVertexAttribArray(triPosLoc)
        GLES20.glVertexAttribPointer(triPosLoc, 3, GLES20.GL_FLOAT, false, stride, 0)

        GLES20.glEnableVertexAttribArray(triNormLoc)
        GLES20.glVertexAttribPointer(triNormLoc, 3, GLES20.GL_FLOAT, false, stride, 12)

        GLES20.glEnableVertexAttribArray(triColorLoc)
        GLES20.glVertexAttribPointer(triColorLoc, 4, GLES20.GL_FLOAT, false, stride, 24)

        GLES20.glDrawElements(GLES20.GL_TRIANGLES, batch.indexCount, GLES20.GL_UNSIGNED_SHORT, 0)

        GLES20.glDisableVertexAttribArray(triPosLoc)
        GLES20.glDisableVertexAttribArray(triNormLoc)
        GLES20.glDisableVertexAttribArray(triColorLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun drawLineBatch(batch: Hierarchy3dGpuBatch, width: Float) {
        if (batch.vertexCount <= 0 || batch.vboId == 0) return
        GLES20.glUseProgram(lineProgram)
        GLES20.glUniformMatrix4fv(lineMvpLoc, 1, false, vpMatrix, 0)
        GLES20.glLineWidth(width)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, batch.vboId)
        val stride = Hierarchy3dColoredLines.FLOATS_PER_VERTEX * 4
        GLES20.glEnableVertexAttribArray(linePosLoc)
        GLES20.glVertexAttribPointer(linePosLoc, 3, GLES20.GL_FLOAT, false, stride, 0)
        GLES20.glEnableVertexAttribArray(lineColorLoc)
        GLES20.glVertexAttribPointer(lineColorLoc, 4, GLES20.GL_FLOAT, false, stride, 12)

        GLES20.glDrawArrays(GLES20.GL_LINES, 0, batch.vertexCount)

        GLES20.glDisableVertexAttribArray(linePosLoc)
        GLES20.glDisableVertexAttribArray(lineColorLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun syncGpuBuffers(data: Hierarchy3dRenderData) {
        uploadMesh(data.opaqueMesh, opaqueGpu)
        uploadMesh(data.translucentMesh, translucentGpu)
        uploadLines(data.lineBuffer, lineGpu)
        uploadLines(data.highlightLines, highlightGpu)
        uploadedVersion = data.version
    }

    private fun uploadMesh(mesh: Hierarchy3dColoredMesh, batch: Hierarchy3dGpuBatch) {
        if (mesh.isEmpty) {
            batch.indexCount = 0
            return
        }
        if (batch.vboId == 0) {
            val ids = IntArray(2)
            GLES20.glGenBuffers(2, ids, 0)
            batch.vboId = ids[0]
            batch.iboId = ids[1]
        }
        val vb: FloatBuffer = ByteBuffer.allocateDirect(mesh.vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(mesh.vertices); position(0) }
        val ib: ShortBuffer = ByteBuffer.allocateDirect(mesh.indices.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply { put(mesh.indices); position(0) }

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, batch.vboId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, mesh.vertices.size * 4, vb, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, batch.iboId)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, mesh.indices.size * 2, ib, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        batch.indexCount = mesh.indexCount
        batch.vertexCount = mesh.vertexCount
    }

    private fun uploadLines(lines: Hierarchy3dColoredLines, batch: Hierarchy3dGpuBatch) {
        if (lines.isEmpty) {
            batch.vertexCount = 0
            return
        }
        if (batch.vboId == 0) {
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            batch.vboId = ids[0]
        }
        val vb: FloatBuffer = ByteBuffer.allocateDirect(lines.vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply { put(lines.vertices); position(0) }

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, batch.vboId)
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, lines.vertices.size * 4, vb, GLES20.GL_STATIC_DRAW)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        batch.vertexCount = lines.vertexCount
    }

    private fun maybePublishProjection() {
        val w = camera.viewportWidthPx
        val h = camera.viewportHeightPx
        var changed = (w != lastBroadcastW || h != lastBroadcastH)
        if (!changed) {
            for (i in 0..15) {
                if (abs(vpMatrix[i] - lastBroadcastVp[i]) > 1e-4f) {
                    changed = true
                    break
                }
            }
        }
        if (changed) {
            System.arraycopy(vpMatrix, 0, lastBroadcastVp, 0, 16)
            lastBroadcastW = w
            lastBroadcastH = h
            val copy = FloatArray(16)
            System.arraycopy(vpMatrix, 0, copy, 0, 16)
            onProjectionUpdated(copy, w, h)
        }
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (linkStatus[0] == 0) {
            val msg = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            error("GLES link failed: $msg")
        }
        return program
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val msg = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            error("GLES shader compile failed: $msg")
        }
        return shader
    }

    companion object {
        private const val TRI_VERTEX_SHADER = """
            uniform mat4 uMvp;
            attribute vec4 aPos;
            attribute vec3 aNorm;
            attribute vec4 aColor;
            varying vec3 vNorm;
            varying vec4 vColor;
            void main() {
                gl_Position = uMvp * aPos;
                vNorm = aNorm;
                vColor = aColor;
            }
        """

        private const val TRI_FRAGMENT_SHADER = """
            precision mediump float;
            uniform float uLit;
            varying vec3 vNorm;
            varying vec4 vColor;
            void main() {
                vec3 sunDir = normalize(vec3(0.45, 0.85, 0.35));
                float diff = max(dot(normalize(vNorm), sunDir), 0.0);
                float shade = mix(1.0, 0.58 + 0.42 * diff, uLit);
                gl_FragColor = vec4(vColor.rgb * shade, vColor.a);
            }
        """

        private const val LINE_VERTEX_SHADER = """
            uniform mat4 uMvp;
            attribute vec4 aPos;
            attribute vec4 aColor;
            varying vec4 vColor;
            void main() {
                gl_Position = uMvp * aPos;
                vColor = aColor;
            }
        """

        private const val LINE_FRAGMENT_SHADER = """
            precision mediump float;
            varying vec4 vColor;
            void main() {
                gl_FragColor = vColor;
            }
        """
    }
}

/**
 * Overview-only [GLSurfaceView] shared by [Building3dViewerScreen] and [Area3dViewerScreen].
 */
@SuppressLint("ViewConstructor")
class Hierarchy3dGlSurfaceView(
    context: Context,
    initialBounds: Room3dBounds,
    initialData: Hierarchy3dRenderData,
    initialCameraSnapshot: Hierarchy3dCameraSnapshot?,
    onFirstFrameRendered: () -> Unit,
    onRenderError: (Throwable) -> Unit,
    onProjectionUpdated: (FloatArray, Int, Int) -> Unit,
    private val onTapRay: (Room3dRay, MemoryPalaceLocalPlacement2D?) -> Unit,
    private val onCameraChanged: (Hierarchy3dCameraSnapshot) -> Unit
) : GLSurfaceView(context) {

    private val camera = Hierarchy3dCamera(initialBounds)
    private var rendererRef: Hierarchy3dRenderer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    @Volatile
    private var isTornDown = false
    private var downX = 0f
    private var downY = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var lastFocusX = 0f
    private var lastFocusY = 0f
    private var wasMultiTouch = false
    private var hasDraggedBeyondSlop = false
    private var pausedByLifecycle = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (isTornDown) return false
                if (camera.zoom(detector.scaleFactor)) {
                    onCameraChanged(camera.snapshot())
                    requestRender()
                }
                return true
            }
        }
    )

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        preserveEGLContextOnPause = false

        if (initialCameraSnapshot != null) {
            camera.restoreSnapshot(initialCameraSnapshot)
        }
        val renderer = Hierarchy3dRenderer(
            initialData = initialData,
            camera = camera,
            onFirstFrameRendered = {
                mainHandler.post { if (!isTornDown) onFirstFrameRendered() }
            },
            onRenderError = { err ->
                mainHandler.post { if (!isTornDown) onRenderError(err) }
            },
            onProjectionUpdated = { vp, w, h ->
                mainHandler.post { if (!isTornDown) onProjectionUpdated(vp, w, h) }
            }
        )
        rendererRef = renderer
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        isFocusable = true
        contentDescription = "Interactive 3D overview canvas"
    }

    fun updateScene(bounds: Room3dBounds, data: Hierarchy3dRenderData) {
        if (isTornDown) return
        camera.updateBoundsPreservePose(bounds)
        rendererRef?.updateRenderData(data)
        requestRender()
    }

    fun resetCamera() {
        if (isTornDown) return
        camera.fitToBounds()
        onCameraChanged(camera.snapshot())
        requestRender()
    }

    fun getCameraSnapshot(): Hierarchy3dCameraSnapshot = camera.snapshot()

    fun handleHostPause() {
        if (isTornDown || pausedByLifecycle) return
        pausedByLifecycle = true
        onPause()
    }

    fun handleHostResume() {
        if (isTornDown || !pausedByLifecycle) return
        pausedByLifecycle = false
        onResume()
        requestRender()
    }

    fun beginTeardown() {
        if (isTornDown) return
        isTornDown = true
        mainHandler.removeCallbacksAndMessages(null)
        queueEvent { rendererRef?.releaseGl() }
        if (!pausedByLifecycle) {
            pausedByLifecycle = true
            onPause()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isTornDown) return false
        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastTouchX = event.x
                lastTouchY = event.y
                wasMultiTouch = false
                hasDraggedBeyondSlop = false
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                wasMultiTouch = true
                hasDraggedBeyondSlop = true
                val (fx, fy) = computePointerFocus(event)
                lastFocusX = fx
                lastFocusY = fy
            }

            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    wasMultiTouch = true
                    hasDraggedBeyondSlop = true
                    val (fx, fy) = computePointerFocus(event)
                    val dx = fx - lastFocusX
                    val dy = fy - lastFocusY
                    lastFocusX = fx
                    lastFocusY = fy
                    if (!scaleDetector.isInProgress && (abs(dx) > 0.5f || abs(dy) > 0.5f)) {
                        camera.pan(dx, dy)
                        onCameraChanged(camera.snapshot())
                        requestRender()
                    }
                } else if (!wasMultiTouch) {
                    val totalDist = hypot(event.x - downX, event.y - downY)
                    if (totalDist > touchSlopPx) {
                        hasDraggedBeyondSlop = true
                    }
                    if (hasDraggedBeyondSlop) {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        camera.orbit(dx, dy)
                        onCameraChanged(camera.snapshot())
                        requestRender()
                    }
                    lastTouchX = event.x
                    lastTouchY = event.y
                }
            }

            MotionEvent.ACTION_UP -> {
                if (!wasMultiTouch && !hasDraggedBeyondSlop) {
                    val ray = camera.unprojectRay(event.x, event.y)
                    val groundInches = camera.intersectScreenPointWithGroundInches(event.x, event.y)
                    if (ray != null) {
                        onTapRay(ray, groundInches)
                    }
                }
            }
        }
        return true
    }

    private fun computePointerFocus(event: MotionEvent): Pair<Float, Float> {
        var sumX = 0f
        var sumY = 0f
        val count = max(1, event.pointerCount)
        for (i in 0 until count) {
            sumX += event.getX(i)
            sumY += event.getY(i)
        }
        return (sumX / count) to (sumY / count)
    }
}

/**
 * Lightweight Compose overlay projecting 3D [Hierarchy3dLabelAnchor] items cleanly over the viewport.
 */
@Composable
fun Hierarchy3dLabelOverlay(
    anchors: List<Hierarchy3dLabelAnchor>,
    vpMatrix: FloatArray?,
    viewportWidthPx: Int,
    viewportHeightPx: Int,
    selectedKey: String?,
    onSelectAnchor: (Hierarchy3dLabelAnchor) -> Unit,
    modifier: Modifier = Modifier
) {
    if (vpMatrix == null || viewportWidthPx <= 0 || viewportHeightPx <= 0 || anchors.isEmpty()) return
    val density = LocalDensity.current
    val screenOut = FloatArray(3)
    val scratch = FloatArray(4)

    Box(modifier = modifier.fillMaxSize()) {
        for (anchor in anchors) {
            val visible = Room3dSpatialMath.projectWorldToScreen(
                worldX = anchor.worldX,
                worldY = anchor.worldY,
                worldZ = anchor.worldZ,
                vpMatrix = vpMatrix,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
                outScreen = screenOut,
                scratchClip = scratch
            )
            if (!visible) continue
            val sx = screenOut[0]
            val sy = screenOut[1]
            if (sx < 16f || sx > viewportWidthPx - 16f || sy < 16f || sy > viewportHeightPx - 16f) continue

            val isSelected = anchor.targetKey == selectedKey
            val approxHalfW = with(density) { 54.dp.toPx() }
            val approxH = with(density) { 36.dp.toPx() }
            val xPx = (sx - approxHalfW).roundToInt().coerceIn(8, max(8, viewportWidthPx - 120))
            val yPx = (sy - approxH).roundToInt().coerceIn(8, max(8, viewportHeightPx - 64))

            val containerColor = when {
                isSelected -> MaterialTheme.colorScheme.primaryContainer
                anchor.isTemporaryPreview -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.94f)
                anchor.kind == Hierarchy3dLabelKind.AREA_POINT -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.95f)
                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = containerColor,
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else SurfaceBorderLight
                ),
                shadowElevation = if (isSelected) 4.dp else 1.dp,
                modifier = Modifier
                    .offset { IntOffset(xPx, yPx) }
                    .clickable { onSelectAnchor(anchor) }
                    .testTag("mp_3d_label_${anchor.id}")
            ) {
                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(
                        text = anchor.title,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = TextDarkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (anchor.subtitle.isNotBlank()) {
                        Text(
                            text = anchor.subtitle,
                            fontSize = 10.sp,
                            color = TextDarkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
