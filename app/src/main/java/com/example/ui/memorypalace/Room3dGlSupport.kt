package com.example.ui.memorypalace

import android.app.ActivityManager
import android.content.Context
import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer

/**
 * Lightweight OpenGL ES 2.0 capability check, shader helpers, and direct NIO buffer utilities.
 */
object Room3dGlSupport {

    private const val GLES_20_VERSION = 0x00020000

    @androidx.annotation.VisibleForTesting
    internal var glEs20SupportOverrideForTests: Boolean? = null

    /**
     * Checks runtime OpenGL ES 2.0 support safely before attempting to construct a [android.opengl.GLSurfaceView].
     */
    fun isGles20Supported(context: Context): Boolean {
        glEs20SupportOverrideForTests?.let { return it }
        return try {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return false
            val configInfo = activityManager.deviceConfigurationInfo ?: return false
            configInfo.reqGlEsVersion >= GLES_20_VERSION
        } catch (_: Throwable) {
            false
        }
    }

    const val LIT_VERTEX_SHADER: String = """
        uniform mat4 uMvpMatrix;
        uniform vec4 uBaseColor;
        uniform vec3 uLightDir;
        attribute vec3 aPosition;
        attribute vec3 aNormal;
        varying vec4 vColor;
        void main() {
            vec3 n = normalize(aNormal);
            float diffuse = max(dot(n, normalize(uLightDir)), 0.0);
            float hemi = 0.5 + 0.5 * n.y;
            float shade = 0.58 + 0.14 * hemi + 0.28 * diffuse;
            vColor = vec4(clamp(uBaseColor.rgb * shade, 0.0, 1.0), uBaseColor.a);
            gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
        }
    """

    const val LIT_FRAGMENT_SHADER: String = """
        precision mediump float;
        varying vec4 vColor;
        void main() {
            gl_FragColor = vColor;
        }
    """

    const val LINE_VERTEX_SHADER: String = """
        uniform mat4 uMvpMatrix;
        attribute vec3 aPosition;
        void main() {
            gl_Position = uMvpMatrix * vec4(aPosition, 1.0);
        }
    """

    const val LINE_FRAGMENT_SHADER: String = """
        precision mediump float;
        uniform vec4 uColor;
        void main() {
            gl_FragColor = uColor;
        }
    """

    fun compileProgram(vertexSource: String, fragmentSource: String): Int {
        val vertexShader = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        if (vertexShader == 0) return 0
        val fragmentShader = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        if (fragmentShader == 0) {
            GLES20.glDeleteShader(vertexShader)
            return 0
        }
        val program = GLES20.glCreateProgram()
        if (program == 0) {
            GLES20.glDeleteShader(vertexShader)
            GLES20.glDeleteShader(fragmentShader)
            return 0
        }
        GLES20.glAttachShader(program, vertexShader)
        GLES20.glAttachShader(program, fragmentShader)
        GLES20.glLinkProgram(program)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linkStatus, 0)
        // Shaders can be detached/deleted once linked into the program.
        GLES20.glDetachShader(program, vertexShader)
        GLES20.glDetachShader(program, fragmentShader)
        GLES20.glDeleteShader(vertexShader)
        GLES20.glDeleteShader(fragmentShader)
        if (linkStatus[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(program)
            GLES20.glDeleteProgram(program)
            throw IllegalStateException("GLES20 program link failed: $log")
        }
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val compileStatus = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compileStatus, 0)
        if (compileStatus[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("GLES20 shader compile failed (type=$type): $log")
        }
        return shader
    }

    fun floatArrayToDirectBuffer(data: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(data)
                position(0)
            }

    fun shortArrayToDirectBuffer(data: ShortArray): ShortBuffer =
        ByteBuffer.allocateDirect(data.size * 2)
            .order(ByteOrder.nativeOrder())
            .asShortBuffer()
            .apply {
                put(data)
                position(0)
            }
}
