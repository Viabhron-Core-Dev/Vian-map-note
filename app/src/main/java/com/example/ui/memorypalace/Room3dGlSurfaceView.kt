package com.example.ui.memorypalace

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import com.example.data.memorypalace.Room3dScene

/**
 * Isolated [GLSurfaceView] wrapper for the read-only Memory Palace 3D Room Viewer.
 *
 * Uses [GLSurfaceView.RENDERMODE_WHEN_DIRTY] so frames render strictly on surface changes,
 * camera gestures, or explicit resets. Supports:
 * - 1-finger drag: orbit/tilt.
 * - 2-finger drag: pan.
 * - Pinch: zoom.
 */
@SuppressLint("ViewConstructor")
class Room3dGlSurfaceView(
    context: Context,
    scene: Room3dScene,
    onFirstFrameRendered: () -> Unit,
    onRenderError: (Throwable) -> Unit
) : GLSurfaceView(context) {

    private val camera = Room3dCamera(scene.bounds, scene.collisionGeometry)
    private var rendererRef: Room3dRenderer? = null

    @Volatile
    private var isTornDown: Boolean = false

    private var lastTouchX: Float = 0f
    private var lastTouchY: Float = 0f
    private var lastFocusX: Float = 0f
    private var lastFocusY: Float = 0f
    private var wasMultiTouch: Boolean = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (isTornDown) return false
                val changed = camera.zoom(detector.scaleFactor)
                if (changed) requestRender()
                return changed
            }
        }
    )

    init {
        setEGLContextClientVersion(2)
        // Explicit 8-8-8-8 color + 16-bit depth keeps EGL memory lean on 3GB RAM hardware.
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        // Do not hold EGL context in memory when paused/backgrounded on low-RAM devices.
        preserveEGLContextOnPause = false

        val renderer = Room3dRenderer(
            scene = scene,
            camera = camera,
            onFirstFrameRendered = onFirstFrameRendered,
            onRenderError = onRenderError
        )
        rendererRef = renderer
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        isFocusable = true
        contentDescription = "Interactive 3D room viewer canvas"
    }

    fun resetCamera() {
        if (isTornDown) return
        camera.fitToViewport(width, height)
        requestRender()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isTornDown) return false
        scaleDetector.onTouchEvent(event)

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastTouchX = event.x
                lastTouchY = event.y
                wasMultiTouch = false
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) {
                    lastFocusX = computeFocusX(event)
                    lastFocusY = computeFocusY(event)
                    wasMultiTouch = true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val focusX = computeFocusX(event)
                    val focusY = computeFocusY(event)
                    if (wasMultiTouch) {
                        val dx = focusX - lastFocusX
                        val dy = focusY - lastFocusY
                        if (camera.pan(dx, dy, height)) {
                            requestRender()
                        }
                    }
                    lastFocusX = focusX
                    lastFocusY = focusY
                    wasMultiTouch = true
                } else if (event.pointerCount == 1 && !scaleDetector.isInProgress) {
                    if (wasMultiTouch) {
                        // Re-anchor smoothly after lifting a finger so the camera never jumps.
                        lastTouchX = event.x
                        lastTouchY = event.y
                        wasMultiTouch = false
                    } else {
                        val dx = event.x - lastTouchX
                        val dy = event.y - lastTouchY
                        lastTouchX = event.x
                        lastTouchY = event.y
                        if (camera.orbit(dx, dy)) {
                            requestRender()
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.pointerCount == 2) {
                    val remainingIdx = if (event.actionIndex == 0) 1 else 0
                    lastTouchX = event.getX(remainingIdx)
                    lastTouchY = event.getY(remainingIdx)
                    wasMultiTouch = false
                } else if (event.pointerCount > 2) {
                    lastFocusX = computeFocusX(event, skipIndex = event.actionIndex)
                    lastFocusY = computeFocusY(event, skipIndex = event.actionIndex)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                wasMultiTouch = false
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                wasMultiTouch = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private var pausedByLifecycle: Boolean = false

    fun pauseForLifecycle() {
        if (isTornDown || pausedByLifecycle) return
        pausedByLifecycle = true
        onPause()
    }

    fun resumeForLifecycle() {
        if (isTornDown || !pausedByLifecycle) return
        pausedByLifecycle = false
        onResume()
    }

    /**
     * Non-blocking teardown: stops future render requests immediately, queues GPU resource
     * deletion on the GL thread, pauses the surface (destroying the EGL context because
     * `preserveEGLContextOnPause = false`), and clears renderer references.
     */
    fun beginTeardown() {
        if (isTornDown) return
        isTornDown = true
        val renderer = rendererRef
        rendererRef = null
        if (renderer != null) {
            queueEvent {
                renderer.releaseGpuResources()
            }
        }
        onPause()
        renderer?.clearReferences()
    }

    override fun onDetachedFromWindow() {
        val renderer = rendererRef
        if (!isTornDown) {
            isTornDown = true
            rendererRef = null
        }
        super.onDetachedFromWindow()
        renderer?.clearReferences()
    }

    private fun computeFocusX(event: MotionEvent, skipIndex: Int = -1): Float {
        var sum = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == skipIndex) continue
            sum += event.getX(i)
            count++
        }
        return if (count > 0) sum / count else 0f
    }

    private fun computeFocusY(event: MotionEvent, skipIndex: Int = -1): Float {
        var sum = 0f
        var count = 0
        for (i in 0 until event.pointerCount) {
            if (i == skipIndex) continue
            sum += event.getY(i)
            count++
        }
        return if (count > 0) sum / count else 0f
    }
}
