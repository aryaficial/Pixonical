package com.mediastudio.video

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.mediastudio.core.MediaException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * An OpenGL ES 2 context drawing into a video encoder's input surface, or off screen when
 * [surface] is null. Single threaded.
 */
class EglEnv(surface: Surface?, recordable: Boolean = surface != null) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val context: android.opengl.EGLContext
    private val eglSurface: android.opengl.EGLSurface

    init {
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) fail()
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, if (surface == null) EGL14.EGL_PBUFFER_BIT else EGL14.EGL_WINDOW_BIT,
            // EGL_RECORDABLE_ANDROID is only meaningful for encoder surfaces.
            if (!recordable) EGL14.EGL_NONE else 0x3142, 1,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0) || count[0] == 0) fail()
        context = EGL14.eglCreateContext(
            display, configs[0]!!, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        ) ?: fail()
        eglSurface = if (surface != null) {
            EGL14.eglCreateWindowSurface(display, configs[0]!!, surface, intArrayOf(EGL14.EGL_NONE), 0)
        } else {
            EGL14.eglCreatePbufferSurface(
                display, configs[0]!!, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        } ?: fail()
        if (!EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) fail()
    }

    private fun fail(): Nothing = throw MediaException("The graphics system could not be initialised.")

    /** Submits the drawn frame to the encoder with the given timestamp. */
    fun submit(timeUs: Long) {
        EGLExt.eglPresentationTimeANDROID(display, eglSurface, timeUs * 1000)
        if (!EGL14.eglSwapBuffers(display, eglSurface)) {
            throw MediaException("A video frame could not be sent to the encoder.")
        }
    }

    /** Shows the drawn frame on a window surface. @return false if the window has gone. */
    fun show(): Boolean = EGL14.eglSwapBuffers(display, eglSurface)

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, eglSurface)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }
}

/** Receives decoder output as an external texture. */
class DecoderSurface {
    val textureId: Int = Gl.texture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
    private val thread = HandlerThread("frames").apply { start() }
    private val lock = Object()
    private var available = false
    private val texture = SurfaceTexture(textureId)
    val surface = Surface(texture)
    val matrix = FloatArray(16)

    init {
        texture.setOnFrameAvailableListener({
            synchronized(lock) {
                available = true
                lock.notifyAll()
            }
        }, Handler(thread.looper))
    }

    fun setBufferSize(width: Int, height: Int) = texture.setDefaultBufferSize(width, height)

    fun await() {
        synchronized(lock) {
            val deadline = System.currentTimeMillis() + 5_000
            while (!available) {
                val wait = deadline - System.currentTimeMillis()
                if (wait <= 0) throw MediaException("The video decoder stopped delivering frames.")
                lock.wait(wait)
            }
            available = false
        }
        texture.updateTexImage()
        texture.getTransformMatrix(matrix)
    }

    fun release() {
        surface.release()
        texture.release()
        thread.quitSafely()
    }
}

class GlProgram(vertex: String, fragment: String) {
    val id: Int = GLES20.glCreateProgram()
    private val position: Int
    private val uniforms = HashMap<String, Int>()

    init {
        val vs = compile(GLES20.GL_VERTEX_SHADER, vertex)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment)
        GLES20.glAttachShader(id, vs)
        GLES20.glAttachShader(id, fs)
        GLES20.glLinkProgram(id)
        val status = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        if (status[0] == 0) throw MediaException("A video filter is not supported by this GPU.")
        position = GLES20.glGetAttribLocation(id, "aPosition")
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) throw MediaException("A video filter is not supported by this GPU.")
        return shader
    }

    fun use() = GLES20.glUseProgram(id)

    fun uniform(name: String): Int = uniforms.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }
    fun set(name: String, value: Float) = GLES20.glUniform1f(uniform(name), value)
    fun set(name: String, value: Int) = GLES20.glUniform1i(uniform(name), value)
    fun set(name: String, x: Float, y: Float) = GLES20.glUniform2f(uniform(name), x, y)
    fun set(name: String, x: Float, y: Float, z: Float) = GLES20.glUniform3f(uniform(name), x, y, z)
    fun matrix(name: String, value: FloatArray) = GLES20.glUniformMatrix4fv(uniform(name), 1, false, value, 0)

    /** A clockwise rotation of [degrees] as a 2x2 uniform. */
    fun rotation(name: String, degrees: Int) {
        val a = Math.toRadians(degrees.toDouble())
        val c = Math.round(Math.cos(a)).toFloat()
        val s = Math.round(Math.sin(a)).toFloat()
        GLES20.glUniformMatrix2fv(uniform(name), 1, false, floatArrayOf(c, -s, s, c), 0)
    }

    fun bind(unit: Int, name: String, texture: Int, target: Int = GLES20.GL_TEXTURE_2D) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(target, texture)
        set(name, unit)
    }

    /** Draws a full-screen quad. */
    fun draw() {
        Gl.quad.position(0)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, Gl.quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
    }

    fun release() = GLES20.glDeleteProgram(id)
}

class FrameBuffer(val width: Int, val height: Int) {
    val texture = Gl.texture(GLES20.GL_TEXTURE_2D)
    private val id: Int

    init {
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        val ids = IntArray(1)
        GLES20.glGenFramebuffers(1, ids, 0)
        id = ids[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, id)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0,
        )
        val complete = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        if (!complete) throw MediaException("This resolution is too large for the GPU.")
    }

    fun bind() {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, id)
        GLES20.glViewport(0, 0, width, height)
    }

    /** Frees the framebuffer object. The [texture] belongs to the caller. */
    fun delete() = GLES20.glDeleteFramebuffers(1, intArrayOf(id), 0)
}

object Gl {
    val quad: FloatBuffer = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)) }

    fun texture(target: Int): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        GLES20.glBindTexture(target, ids[0])
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return ids[0]
    }

    fun upload(bitmap: Bitmap): Int {
        val id = texture(GLES20.GL_TEXTURE_2D)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        return id
    }

    /** Replaces the contents of a texture made by [upload]. */
    fun update(texture: Int, bitmap: Bitmap) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
    }

    /** Replaces the contents with a bitmap of the same size, keeping the texture's memory. */
    fun replace(texture: Int, bitmap: Bitmap) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLUtils.texSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, bitmap)
    }

    fun screen(width: Int, height: Int) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glViewport(0, 0, width, height)
    }
}

object Shaders {
    /** uScale fits or crops the picture; uTexture applies the decoder's crop and flip. */
    const val VIDEO_VERTEX = """
        attribute vec2 aPosition;
        uniform vec2 uScale;
        uniform mat4 uTexture;
        varying vec2 vTex;
        varying vec2 vScreen;
        void main() {
            gl_Position = vec4(aPosition * uScale, 0.0, 1.0);
            vec2 unit = aPosition * 0.5 + 0.5;
            vTex = (uTexture * vec4(unit, 0.0, 1.0)).xy;
            vScreen = unit;
        }
    """

    const val COPY_FRAGMENT = """
        #extension GL_OES_EGL_image_external : require
        precision mediump float;
        varying vec2 vTex;
        uniform samplerExternalOES uVideo;
        void main() { gl_FragColor = texture2D(uVideo, vTex); }
    """

    const val IMAGE_VERTEX = """
        attribute vec2 aPosition;
        varying vec2 vTex;
        void main() {
            gl_Position = vec4(aPosition, 0.0, 1.0);
            vTex = vec2(aPosition.x * 0.5 + 0.5, 0.5 - aPosition.y * 0.5);
        }
    """

    const val IMAGE_FRAGMENT = """
        precision mediump float;
        varying vec2 vTex;
        uniform sampler2D uImage;
        void main() { gl_FragColor = texture2D(uImage, vTex); }
    """

    /** Like [VIDEO_VERTEX], first turning the picture upright by uRotate. */
    const val ROTATE_VERTEX = """
        attribute vec2 aPosition;
        uniform vec2 uScale;
        uniform mat2 uRotate;
        uniform mat4 uTexture;
        varying vec2 vTex;
        void main() {
            gl_Position = vec4((uRotate * aPosition) * uScale, 0.0, 1.0);
            vec2 unit = aPosition * 0.5 + 0.5;
            vTex = (uTexture * vec4(unit, 0.0, 1.0)).xy;
        }
    """
}
