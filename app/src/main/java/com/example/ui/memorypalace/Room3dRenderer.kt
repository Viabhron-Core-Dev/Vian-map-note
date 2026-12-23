package com.example.ui.memorypalace

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.data.memorypalace.Room3dColor
import com.example.data.memorypalace.Room3dDisplayDefaults
import com.example.data.memorypalace.Room3dLineBuffer
import com.example.data.memorypalace.Room3dMeshBuffer
import com.example.data.memorypalace.Room3dScene
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Lightweight, read-only OpenGL ES 2.0 renderer for a single [Room3dScene].
 *
 * Designed for low-RAM devices (Redmi A5, 3GB):
 * - Static VBO/IBO upload once per EGL surface creation (and clean rebuild on context loss).
 * - Zero per-frame heap allocations inside [onDrawFrame].
 * - Paired with [GLSurfaceView.RENDERMODE_WHEN_DIRTY] so idle scenes consume zero GPU frames.
 * - Opaque pass (floor, grid, walls, wall edges) drawn first; translucent furniture boxes drawn
 *   second, sorted back-to-front using one shared unit-cube mesh and per-instance model transforms.
 */
class Room3dRenderer(
    scene: Room3dScene,
    val camera: Room3dCamera,
    @Volatile private var onFirstFrameRendered: (() -> Unit)? = null,
    @Volatile private var onRenderError: ((Throwable) -> Unit)? = null
) : GLSurfaceView.Renderer {

    private companion object {
        const val BYTES_PER_FLOAT = 4
        const val BYTES_PER_SHORT = 2
        const val LIT_STRIDE_BYTES = 6 * BYTES_PER_FLOAT // pos(3) + normal(3)
        const val NORMAL_OFFSET_BYTES = 3 * BYTES_PER_FLOAT
        const val LINE_STRIDE_BYTES = 3 * BYTES_PER_FLOAT
    }

    @Volatile
    private var sceneRef: Room3dScene? = scene

    @Volatile
    private var isReleased: Boolean = false

    @Volatile
    private var hasReportedFirstFrame: Boolean = false

    @Volatile
    private var hasReportedError: Boolean = false

    private var viewportWidthPx: Int = 1
    private var viewportHeightPx: Int = 1
    private var hasFittedInitialCamera: Boolean = false

    // GL shader programs & locations (GL thread only)
    private var litProgram: Int = 0
    private var litMvpLoc: Int = -1
    private var litBaseColorLoc: Int = -1
    private var litLightDirLoc: Int = -1
    private var litPosLoc: Int = -1
    private var litNormalLoc: Int = -1

    private var lineProgram: Int = 0
    private var lineMvpLoc: Int = -1
    private var lineColorLoc: Int = -1
    private var linePosLoc: Int = -1

    // Static GPU buffers (GL thread only)
    private var floorVbo: Int = 0
    private var floorIbo: Int = 0
    private var floorIndexCount: Int = 0

    private var floorGridVbo: Int = 0
    private var floorGridVertexCount: Int = 0

    private var roomBoundaryVbo: Int = 0
    private var roomBoundaryVertexCount: Int = 0

    private var wallVbo: Int = 0
    private var wallIbo: Int = 0
    private var wallIndexCount: Int = 0

    private var wallEdgeVbo: Int = 0
    private var wallEdgeVertexCount: Int = 0

    private var windowFrameVbo: Int = 0
    private var windowFrameIbo: Int = 0
    private var windowFrameIndexCount: Int = 0

    private var windowFrameEdgeVbo: Int = 0
    private var windowFrameEdgeVertexCount: Int = 0

    private var unitCubeFillVbo: Int = 0
    private var unitCubeFillIbo: Int = 0
    private var unitCubeFillIndexCount: Int = 0

    private var unitCubeEdgeVbo: Int = 0
    private var unitCubeEdgeVertexCount: Int = 0

    private var maxLineWidth: Float = 1.0f
    private var gpuReady: Boolean = false

    // Pre-allocated matrices & sorting scratch buffers (zero per-frame allocations)
    private val projectionMatrix = FloatArray(16)
    private val viewMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val modelMatrix = FloatArray(16)
    private val mvpMatrix = FloatArray(16)

    private val furnitureCount: Int = scene.furnitureBoxes.size
    private val sortOrder = IntArray(furnitureCount) { it }
    private val sortDistancesSq = FloatArray(furnitureCount)

    // Light direction (normalized gently from upper front-right for crisp plane contrast)
    private val lightDirX = 0.45f
    private val lightDirY = 0.80f
    private val lightDirZ = 0.39f

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (isReleased) return
        val scene = sceneRef ?: return
        try {
            // Reset handles first because onSurfaceCreated fires again after EGL context loss.
            clearLocalHandleState()

            val bg = Room3dDisplayDefaults.BACKGROUND_COLOR
            GLES20.glClearColor(bg.r, bg.g, bg.b, bg.a)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
            GLES20.glEnable(GLES20.GL_CULL_FACE)
            GLES20.glCullFace(GLES20.GL_BACK)
            GLES20.glFrontFace(GLES20.GL_CCW)

            val range = FloatArray(2)
            GLES20.glGetFloatv(GLES20.GL_ALIASED_LINE_WIDTH_RANGE, range, 0)
            maxLineWidth = range[1].coerceAtLeast(1.0f)

            litProgram = Room3dGlSupport.compileProgram(
                Room3dGlSupport.LIT_VERTEX_SHADER,
                Room3dGlSupport.LIT_FRAGMENT_SHADER
            )
            litMvpLoc = GLES20.glGetUniformLocation(litProgram, "uMvpMatrix")
            litBaseColorLoc = GLES20.glGetUniformLocation(litProgram, "uBaseColor")
            litLightDirLoc = GLES20.glGetUniformLocation(litProgram, "uLightDir")
            litPosLoc = GLES20.glGetAttribLocation(litProgram, "aPosition")
            litNormalLoc = GLES20.glGetAttribLocation(litProgram, "aNormal")

            lineProgram = Room3dGlSupport.compileProgram(
                Room3dGlSupport.LINE_VERTEX_SHADER,
                Room3dGlSupport.LINE_FRAGMENT_SHADER
            )
            lineMvpLoc = GLES20.glGetUniformLocation(lineProgram, "uMvpMatrix")
            lineColorLoc = GLES20.glGetUniformLocation(lineProgram, "uColor")
            linePosLoc = GLES20.glGetAttribLocation(lineProgram, "aPosition")

            uploadStaticGeometry(scene)
            gpuReady = true
            hasReportedError = false
        } catch (t: Throwable) {
            gpuReady = false
            reportErrorOnce(t)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        if (isReleased || width <= 0 || height <= 0) return
        viewportWidthPx = width
        viewportHeightPx = height
        GLES20.glViewport(0, 0, width, height)
        if (!hasFittedInitialCamera) {
            camera.fitToViewport(width, height)
            hasFittedInitialCamera = true
        }
        updateProjectionMatrix(width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (isReleased || !gpuReady) {
            val bg = Room3dDisplayDefaults.BACKGROUND_COLOR
            GLES20.glClearColor(bg.r, bg.g, bg.b, bg.a)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            return
        }
        val scene = sceneRef ?: return
        try {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

            camera.updateResolvedEyePosition()
            val eyeX = camera.resolvedEyeX
            val eyeY = camera.resolvedEyeY
            val eyeZ = camera.resolvedEyeZ
            Matrix.setLookAtM(
                viewMatrix, 0,
                eyeX, eyeY, eyeZ,
                camera.targetX, camera.targetY, camera.targetZ,
                0f, 1f, 0f
            )
            Matrix.multiplyMM(vpMatrix, 0, projectionMatrix, 0, viewMatrix, 0)

            // --- PASS 1: Opaque geometry (depth write ON, blending OFF) ---
            GLES20.glDisable(GLES20.GL_BLEND)
            GLES20.glDepthMask(true)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glEnable(GLES20.GL_CULL_FACE)

            // Slight polygon offset pushes filled faces behind coplanar grid/boundary/edge lines.
            GLES20.glEnable(GLES20.GL_POLYGON_OFFSET_FILL)
            GLES20.glPolygonOffset(1.0f, 2.0f)

            if (floorIndexCount > 0) {
                drawLitMesh(
                    vbo = floorVbo,
                    ibo = floorIbo,
                    indexCount = floorIndexCount,
                    mvp = vpMatrix,
                    color = Room3dDisplayDefaults.FLOOR_COLOR
                )
            }
            if (wallIndexCount > 0) {
                drawLitMesh(
                    vbo = wallVbo,
                    ibo = wallIbo,
                    indexCount = wallIndexCount,
                    mvp = vpMatrix,
                    color = Room3dDisplayDefaults.WALL_COLOR
                )
            }
            if (windowFrameIndexCount > 0) {
                drawLitMesh(
                    vbo = windowFrameVbo,
                    ibo = windowFrameIbo,
                    indexCount = windowFrameIndexCount,
                    mvp = vpMatrix,
                    color = Room3dDisplayDefaults.WINDOW_FRAME_COLOR
                )
            }
            GLES20.glDisable(GLES20.GL_POLYGON_OFFSET_FILL)

            if (floorGridVertexCount > 0) {
                drawLines(
                    vbo = floorGridVbo,
                    vertexCount = floorGridVertexCount,
                    mvp = vpMatrix,
                    color = Room3dDisplayDefaults.FLOOR_GRID_COLOR,
                    width = 1.0f
                )
            }
            if (roomBoundaryVertexCount > 0) {
                drawLines(
                    vbo = roomBoundaryVbo,
                    vertexCount = roomBoundaryVertexCount,
                    mvp = vpMatrix,
                    color = Room3dDisplayDefaults.ROOM_BOUNDARY_COLOR,
                    width = 2.6f
                )
            }
            if (wallEdgeVertexCount > 0) {
                drawLines(
                    vbo = wallEdgeVbo,
                    vertexCount = wallEdgeVertexCount,
                    mvp = vpMatrix,
                    color = Room3dDisplayDefaults.WALL_EDGE_COLOR,
                    width = 1.5f
                )
            }
            if (windowFrameEdgeVertexCount > 0) {
                drawLines(
                    vbo = windowFrameEdgeVbo,
                    vertexCount = windowFrameEdgeVertexCount,
                    mvp = vpMatrix,
                    color = Room3dDisplayDefaults.WINDOW_FRAME_EDGE_COLOR,
                    width = 1.4f
                )
            }

            // --- PASS 2: Translucent furniture volumes (back-to-front, depth write OFF) ---
            val boxes = scene.furnitureBoxes
            if (boxes.isNotEmpty() && unitCubeFillIndexCount > 0) {
                sortFurnitureBackToFront(boxes, eyeX, eyeY, eyeZ)

                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
                GLES20.glDepthMask(false)
                GLES20.glEnable(GLES20.GL_CULL_FACE)

                val inset = Room3dDisplayDefaults.FURNITURE_CELL_INSET_FEET
                val baseLift = Room3dDisplayDefaults.FURNITURE_BASE_LIFT_FEET

                for (i in 0 until boxes.size) {
                    val box = boxes[sortOrder[i]]
                    val scaleX = (box.widthX - inset * 2f).coerceAtLeast(0.05f)
                    val scaleY = (box.heightY - baseLift).coerceAtLeast(0.05f)
                    val scaleZ = (box.depthZ - inset * 2f).coerceAtLeast(0.05f)

                    Matrix.setIdentityM(modelMatrix, 0)
                    Matrix.translateM(
                        modelMatrix, 0,
                        box.minX + inset,
                        box.minY + baseLift,
                        box.minZ + inset
                    )
                    Matrix.scaleM(modelMatrix, 0, scaleX, scaleY, scaleZ)
                    Matrix.multiplyMM(mvpMatrix, 0, vpMatrix, 0, modelMatrix, 0)

                    drawLitMesh(
                        vbo = unitCubeFillVbo,
                        ibo = unitCubeFillIbo,
                        indexCount = unitCubeFillIndexCount,
                        mvp = mvpMatrix,
                        color = box.fillColor
                    )

                    if (unitCubeEdgeVertexCount > 0) {
                        drawLines(
                            vbo = unitCubeEdgeVbo,
                            vertexCount = unitCubeEdgeVertexCount,
                            mvp = mvpMatrix,
                            color = box.edgeColor,
                            width = 1.6f
                        )
                    }
                }

                // Always restore opaque GL state after transparent pass.
                GLES20.glDepthMask(true)
                GLES20.glDisable(GLES20.GL_BLEND)
            }

            if (!hasReportedFirstFrame) {
                hasReportedFirstFrame = true
                val cb = onFirstFrameRendered
                onFirstFrameRendered = null
                cb?.invoke()
            }
        } catch (t: Throwable) {
            reportErrorOnce(t)
        }
    }

    /**
     * Releases all GL resources and drops scene/callback references. Must be called on the GL thread
     * via [GLSurfaceView.queueEvent] during teardown. Safe to call multiple times.
     */
    fun releaseGpuResources() {
        if (isReleased) return
        isReleased = true
        gpuReady = false
        clearReferences()

        val buffers = intArrayOf(
            floorVbo, floorIbo,
            floorGridVbo,
            roomBoundaryVbo,
            wallVbo, wallIbo,
            wallEdgeVbo,
            windowFrameVbo, windowFrameIbo,
            windowFrameEdgeVbo,
            unitCubeFillVbo, unitCubeFillIbo,
            unitCubeEdgeVbo
        ).filter { it != 0 }.toIntArray()

        if (buffers.isNotEmpty()) {
            GLES20.glDeleteBuffers(buffers.size, buffers, 0)
        }
        if (litProgram != 0) {
            GLES20.glDeleteProgram(litProgram)
        }
        if (lineProgram != 0) {
            GLES20.glDeleteProgram(lineProgram)
        }
        clearLocalHandleState()
    }

    /**
     * Drops scene and callback references safely from the UI thread after teardown/detach
     * without throwing if the GL thread already exited before processing queued events.
     */
    fun clearReferences() {
        sceneRef = null
        onFirstFrameRendered = null
        onRenderError = null
    }

    private fun clearLocalHandleState() {
        gpuReady = false
        litProgram = 0
        lineProgram = 0
        floorVbo = 0
        floorIbo = 0
        floorIndexCount = 0
        floorGridVbo = 0
        floorGridVertexCount = 0
        roomBoundaryVbo = 0
        roomBoundaryVertexCount = 0
        wallVbo = 0
        wallIbo = 0
        wallIndexCount = 0
        wallEdgeVbo = 0
        wallEdgeVertexCount = 0
        windowFrameVbo = 0
        windowFrameIbo = 0
        windowFrameIndexCount = 0
        windowFrameEdgeVbo = 0
        windowFrameEdgeVertexCount = 0
        unitCubeFillVbo = 0
        unitCubeFillIbo = 0
        unitCubeFillIndexCount = 0
        unitCubeEdgeVbo = 0
        unitCubeEdgeVertexCount = 0
    }

    private fun updateProjectionMatrix(width: Int, height: Int) {
        val aspect = width.toFloat() / height.toFloat()
        Matrix.perspectiveM(
            projectionMatrix, 0,
            Room3dCamera.FOV_Y_DEGREES,
            aspect,
            Room3dCamera.NEAR_PLANE,
            camera.farPlane
        )
    }

    private fun uploadStaticGeometry(scene: Room3dScene) {
        val floorHandles = uploadMesh(scene.floorMesh)
        floorVbo = floorHandles.first
        floorIbo = floorHandles.second
        floorIndexCount = floorHandles.third

        val gridHandles = uploadLines(scene.floorGridLines)
        floorGridVbo = gridHandles.first
        floorGridVertexCount = gridHandles.second

        val boundaryHandles = uploadLines(scene.roomBoundaryLines)
        roomBoundaryVbo = boundaryHandles.first
        roomBoundaryVertexCount = boundaryHandles.second

        val wallHandles = uploadMesh(scene.wallMesh)
        wallVbo = wallHandles.first
        wallIbo = wallHandles.second
        wallIndexCount = wallHandles.third

        val edgeHandles = uploadLines(scene.wallEdgeLines)
        wallEdgeVbo = edgeHandles.first
        wallEdgeVertexCount = edgeHandles.second

        val windowFrameHandles = uploadMesh(scene.windowFrameMesh)
        windowFrameVbo = windowFrameHandles.first
        windowFrameIbo = windowFrameHandles.second
        windowFrameIndexCount = windowFrameHandles.third

        val windowFrameEdgeHandles = uploadLines(scene.windowFrameEdgeLines)
        windowFrameEdgeVbo = windowFrameEdgeHandles.first
        windowFrameEdgeVertexCount = windowFrameEdgeHandles.second

        val cubeFillHandles = uploadMesh(scene.sharedUnitCubeFill)
        unitCubeFillVbo = cubeFillHandles.first
        unitCubeFillIbo = cubeFillHandles.second
        unitCubeFillIndexCount = cubeFillHandles.third

        val cubeEdgeHandles = uploadLines(scene.sharedUnitCubeEdges)
        unitCubeEdgeVbo = cubeEdgeHandles.first
        unitCubeEdgeVertexCount = cubeEdgeHandles.second
    }

    private fun uploadMesh(mesh: Room3dMeshBuffer): Triple<Int, Int, Int> {
        if (mesh.isEmpty) return Triple(0, 0, 0)
        val ids = IntArray(2)
        GLES20.glGenBuffers(2, ids, 0)

        val vertexBuffer = Room3dGlSupport.floatArrayToDirectBuffer(mesh.vertices)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            mesh.vertices.size * BYTES_PER_FLOAT,
            vertexBuffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        val indexBuffer = Room3dGlSupport.shortArrayToDirectBuffer(mesh.indices)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[1])
        GLES20.glBufferData(
            GLES20.GL_ELEMENT_ARRAY_BUFFER,
            mesh.indices.size * BYTES_PER_SHORT,
            indexBuffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)

        return Triple(ids[0], ids[1], mesh.indexCount)
    }

    private fun uploadLines(lines: Room3dLineBuffer): Pair<Int, Int> {
        if (lines.isEmpty) return 0 to 0
        val ids = IntArray(1)
        GLES20.glGenBuffers(1, ids, 0)

        val buffer = Room3dGlSupport.floatArrayToDirectBuffer(lines.positions)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
        GLES20.glBufferData(
            GLES20.GL_ARRAY_BUFFER,
            lines.positions.size * BYTES_PER_FLOAT,
            buffer,
            GLES20.GL_STATIC_DRAW
        )
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)

        return ids[0] to lines.vertexCount
    }

    private fun drawLitMesh(
        vbo: Int,
        ibo: Int,
        indexCount: Int,
        mvp: FloatArray,
        color: Room3dColor
    ) {
        GLES20.glUseProgram(litProgram)
        GLES20.glUniformMatrix4fv(litMvpLoc, 1, false, mvp, 0)
        GLES20.glUniform4f(litBaseColorLoc, color.r, color.g, color.b, color.a)
        GLES20.glUniform3f(litLightDirLoc, lightDirX, lightDirY, lightDirZ)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(litPosLoc)
        GLES20.glVertexAttribPointer(litPosLoc, 3, GLES20.GL_FLOAT, false, LIT_STRIDE_BYTES, 0)
        GLES20.glEnableVertexAttribArray(litNormalLoc)
        GLES20.glVertexAttribPointer(
            litNormalLoc, 3, GLES20.GL_FLOAT, false, LIT_STRIDE_BYTES, NORMAL_OFFSET_BYTES
        )

        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, indexCount, GLES20.GL_UNSIGNED_SHORT, 0)

        GLES20.glDisableVertexAttribArray(litPosLoc)
        GLES20.glDisableVertexAttribArray(litNormalLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
    }

    private fun drawLines(
        vbo: Int,
        vertexCount: Int,
        mvp: FloatArray,
        color: Room3dColor,
        width: Float
    ) {
        GLES20.glUseProgram(lineProgram)
        GLES20.glLineWidth(width.coerceIn(1.0f, maxLineWidth))
        GLES20.glUniformMatrix4fv(lineMvpLoc, 1, false, mvp, 0)
        GLES20.glUniform4f(lineColorLoc, color.r, color.g, color.b, color.a)

        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glEnableVertexAttribArray(linePosLoc)
        GLES20.glVertexAttribPointer(linePosLoc, 3, GLES20.GL_FLOAT, false, LINE_STRIDE_BYTES, 0)

        GLES20.glDrawArrays(GLES20.GL_LINES, 0, vertexCount)

        GLES20.glDisableVertexAttribArray(linePosLoc)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    /**
     * In-place insertion sort of furniture indices by descending squared distance from camera eye.
     * Zero allocations and very fast for typical room furniture cell counts.
     */
    private fun sortFurnitureBackToFront(
        boxes: List<com.example.data.memorypalace.Room3dFurnitureBox>,
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float
    ) {
        val count = boxes.size
        for (i in 0 until count) {
            val box = boxes[i]
            val dx = box.centerX - eyeX
            val dy = box.centerY - eyeY
            val dz = box.centerZ - eyeZ
            sortOrder[i] = i
            sortDistancesSq[i] = dx * dx + dy * dy + dz * dz
        }
        for (i in 1 until count) {
            val keyIdx = sortOrder[i]
            val keyDist = sortDistancesSq[keyIdx]
            var j = i - 1
            while (j >= 0 && sortDistancesSq[sortOrder[j]] < keyDist) {
                sortOrder[j + 1] = sortOrder[j]
                j--
            }
            sortOrder[j + 1] = keyIdx
        }
    }

    private fun reportErrorOnce(error: Throwable) {
        if (!hasReportedError) {
            hasReportedError = true
            onRenderError?.invoke(error)
        }
    }
}
