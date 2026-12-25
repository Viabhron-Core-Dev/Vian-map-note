package com.example.ui.memorypalace

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import com.example.data.memorypalace.Room3dPickTarget
import com.example.data.memorypalace.Room3dScene
import com.example.data.memorypalace.SpatialElementType
import kotlin.math.hypot

/**
 * Isolated [GLSurfaceView] wrapper for the Memory Palace 3D Room Viewer.
 *
 * Uses [GLSurfaceView.RENDERMODE_WHEN_DIRTY] so idle scenes consume zero GPU frames.
 * Provides clean gesture arbitration with zero conflict between:
 * - Single tap -> [onElementTap]
 * - Long-press (system timeout, cancelled by drag/multi-touch) -> [onElementLongPress]
 * - 1-finger drag -> orbit (Overview) or look around (First-Person)
 * - 2-finger drag / pinch -> pan / zoom (Overview only)
 */
@SuppressLint("ViewConstructor")
class Room3dGlSurfaceView(
    context: Context,
    scene: Room3dScene,
    initialCameraSnapshot: Room3dCameraSnapshot?,
    initialShowCeilingRoof: Boolean,
    initialCutawayPreview: Boolean,
    onFirstFrameRendered: () -> Unit,
    onRenderError: (Throwable) -> Unit,
    onProjectionUpdated: (FloatArray, Int, Int) -> Unit,
    private val onElementTap: (Room3dPickTarget?) -> Unit,
    private val onElementLongPress: (Room3dPickTarget?) -> Unit,
    private val onCameraStateChanged: (Room3dCameraSnapshot) -> Unit,
    allowFirstPerson: Boolean = true
) : GLSurfaceView(context) {

    private val camera = Room3dCamera(
        bounds = scene.bounds,
        collisionGeometry = scene.collisionGeometry,
        allowFirstPerson = allowFirstPerson
    )
    private var rendererRef: Room3dRenderer? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val longPressTimeoutMs = ViewConfiguration.getLongPressTimeout().toLong()

    @Volatile
    private var isTornDown: Boolean = false

    private var downX: Float = 0f
    private var downY: Float = 0f
    private var lastTouchX: Float = 0f
    private var lastTouchY: Float = 0f
    private var lastFocusX: Float = 0f
    private var lastFocusY: Float = 0f
    private var wasMultiTouch: Boolean = false
    private var hasDraggedBeyondSlop: Boolean = false
    private var longPressFired: Boolean = false
    private var pausedByLifecycle: Boolean = false

    private val pendingLongPress = Runnable {
        if (isTornDown || hasDraggedBeyondSlop || wasMultiTouch) return@Runnable
        longPressFired = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val hit = rendererRef?.pickAtScreenPoint(downX, downY)
        onElementLongPress(hit)
    }

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (isTornDown || camera.viewMode == Room3dCamera.CameraViewMode.FIRST_PERSON) return false
                cancelPendingLongPress()
                val changed = camera.zoom(detector.scaleFactor)
                if (changed) {
                    onCameraStateChanged(camera.snapshot())
                    requestRender()
                }
                return changed
            }
        }
    )

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        preserveEGLContextOnPause = false

        val renderer = Room3dRenderer(
            scene = scene,
            camera = camera,
            initialShowCeilingRoof = initialShowCeilingRoof,
            initialCutawayPreview = initialCutawayPreview,
            onFirstFrameRendered = onFirstFrameRendered,
            onRenderError = onRenderError,
            onProjectionUpdated = { vp, w, h ->
                mainHandler.post {
                    if (!isTornDown) onProjectionUpdated(vp, w, h)
                }
            }
        )
        if (initialCameraSnapshot != null) {
            camera.restoreSnapshot(initialCameraSnapshot)
            renderer.markInitialCameraFitted()
        }
        rendererRef = renderer
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        isFocusable = true
        contentDescription = "Interactive 3D room viewer canvas"
    }

    fun getCameraSnapshot(): Room3dCameraSnapshot = camera.snapshot()

    fun setViewMode(mode: Room3dCamera.CameraViewMode) {
        if (isTornDown) return
        if (camera.setViewMode(mode)) {
            onCameraStateChanged(camera.snapshot())
            requestRender()
        }
    }

    fun moveFirstPerson(forwardFeet: Float, rightFeet: Float) {
        if (isTornDown) return
        if (camera.moveFirstPerson(forwardFeet, rightFeet)) {
            onCameraStateChanged(camera.snapshot())
            requestRender()
        }
    }

    fun setCeilingVisible(visible: Boolean) {
        if (isTornDown) return
        rendererRef?.let {
            if (it.showCeilingRoof != visible) {
                it.showCeilingRoof = visible
                requestRender()
            }
        }
    }

    fun setCutawayPreview(enabled: Boolean) {
        if (isTornDown) return
        rendererRef?.let {
            if (it.cutawayPreview != enabled) {
                it.cutawayPreview = enabled
                requestRender()
            }
        }
    }

    fun setSelectedElement(elementType: SpatialElementType?, elementId: String?) {
        if (isTornDown) return
        rendererRef?.setSelectedElement(elementType, elementId)
        requestRender()
    }

    fun resetCamera() {
        if (isTornDown) return
        camera.fitToViewport(width, height)
        onCameraStateChanged(camera.snapshot())
        requestRender()
    }

    private fun cancelPendingLongPress() {
        mainHandler.removeCallbacks(pendingLongPress)
    }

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
                longPressFired = false
                cancelPendingLongPress()
                mainHandler.postDelayed(pendingLongPress, longPressTimeoutMs)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                cancelPendingLongPress()
                if (event.pointerCount >= 2) {
                    lastFocusX = computeFocusX(event)
                    lastFocusY = computeFocusY(event)
                    wasMultiTouch = true
                    hasDraggedBeyondSlop = true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    cancelPendingLongPress()
                    val focusX = computeFocusX(event)
                    val focusY = computeFocusY(event)
                    if (wasMultiTouch && camera.viewMode == Room3dCamera.CameraViewMode.OVERVIEW) {
                        val dx = focusX - lastFocusX
                        val dy = focusY - lastFocusY
                        if (camera.pan(dx, dy, height)) {
                            onCameraStateChanged(camera.snapshot())
                            requestRender()
                        }
                    }
                    lastFocusX = focusX
                    lastFocusY = focusY
                    wasMultiTouch = true
                } else if (event.pointerCount == 1 && !scaleDetector.isInProgress && !longPressFired) {
                    if (!hasDraggedBeyondSlop) {
                        val dist = hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()).toFloat()
                        if (dist > touchSlopPx) {
                            hasDraggedBeyondSlop = true
                            cancelPendingLongPress()
                            lastTouchX = event.x
                            lastTouchY = event.y
                        }
                    }
                    if (hasDraggedBeyondSlop) {
                        if (wasMultiTouch) {
                            lastTouchX = event.x
                            lastTouchY = event.y
                            wasMultiTouch = false
                        } else {
                            val dx = event.x - lastTouchX
                            val dy = event.y - lastTouchY
                            lastTouchX = event.x
                            lastTouchY = event.y
                            val changed = if (camera.viewMode == Room3dCamera.CameraViewMode.FIRST_PERSON) {
                                camera.lookFirstPerson(dx, dy)
                            } else {
                                camera.orbit(dx, dy)
                            }
                            if (changed) {
                                onCameraStateChanged(camera.snapshot())
                                requestRender()
                            }
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                cancelPendingLongPress()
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
                cancelPendingLongPress()
                val shouldTap = !hasDraggedBeyondSlop && !wasMultiTouch && !longPressFired
                wasMultiTouch = false
                if (shouldTap) {
                    val hit = rendererRef?.pickAtScreenPoint(event.x, event.y)
                    onElementTap(hit)
                }
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelPendingLongPress()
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

    fun pauseForLifecycle() {
        cancelPendingLongPress()
        if (isTornDown || pausedByLifecycle) return
        pausedByLifecycle = true
        onPause()
    }

    fun resumeForLifecycle() {
        if (isTornDown || !pausedByLifecycle) return
        pausedByLifecycle = false
        onResume()
        requestRender()
    }

    fun beginTeardown() {
        cancelPendingLongPress()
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
        cancelPendingLongPress()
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
