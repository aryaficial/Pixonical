package com.mediastudio.app.camera

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLUtils
import com.mediastudio.image.camera.GpuLook
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.IntBuffer

/**
 * Runs [GpuLook] steps on the graphics processor without showing anything: the result is read back
 * into a bitmap. Every call must come from the same thread, the one that made it.
 */
class GpuRunner {
    private class Target(val texture: Int, val frame: Int, val width: Int, val height: Int)

    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private val programs = HashMap<String, Int>()
    private val targets = ArrayList<Target>()
    private val input: Int
    /** What the steps read as the picture: the sensor texture, or the upright one made from it. */
    private var source: Int = 0
    private var config: EGLConfig? = null
    private val overlayTexture: Int
    private var overlaySize = 0
    private var oriented: Target? = null
    private var snapshot: Target? = null
    private val tables: Int
    private var tableBytes: ByteArray? = null
    private var inputWidth = 0
    private var inputHeight = 0
    private var upload: IntBuffer? = null
    private var read: ByteBuffer? = null
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
        put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        position(0)
    }
    private val maxSize: Int

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
        private const val PRE = """
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying vec2 vUv;
"""
        /** Upright, mirrored and cropped picture from the sensor's frame; the output's row 0 is the picture's top. */
        val ORIENT = PRE + """
uniform sampler2D uImage;
uniform float uTurn;
uniform float uMirror;
uniform vec2 uValid;
uniform vec4 uCrop;
void main() {
    vec2 p = uCrop.xy + vUv * uCrop.zw;
    float x = mix(p.x, 1.0 - p.x, uMirror);
    float y = p.y;
    vec2 t;
    if (uTurn < 0.5) t = vec2(x, y);
    else if (uTurn < 1.5) t = vec2(y, 1.0 - x);
    else if (uTurn < 2.5) t = vec2(1.0 - x, 1.0 - y);
    else t = vec2(1.0 - y, x);
    gl_FragColor = vec4(texture2D(uImage, t * uValid).rgb, 1.0);
}
"""
        /** The picture with the overlay (premultiplied) over it; [uFlip] turns it the way up a screen wants. */
        val COMPOSE = PRE + """
uniform sampler2D uImage;
uniform sampler2D uOver;
uniform float uOn;
uniform float uFlip;
void main() {
    vec2 uv = vec2(vUv.x, mix(vUv.y, 1.0 - vUv.y, uFlip));
    vec3 c = texture2D(uImage, uv).rgb;
    vec4 o = texture2D(uOver, uv) * uOn;
    gl_FragColor = vec4(c * (1.0 - o.a) + o.rgb, 1.0);
}
"""
    }

    init {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "No graphics display" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        fun choose(recordable: Boolean): Boolean {
            val wanted = ArrayList<Int>().apply {
                addAll(listOf(
                    EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT or EGL14.EGL_WINDOW_BIT,
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                ))
                if (recordable) addAll(listOf(EGL_RECORDABLE_ANDROID, 1))
                add(EGL14.EGL_NONE)
            }.toIntArray()
            return EGL14.eglChooseConfig(display, wanted, 0, configs, 0, 1, count, 0) && count[0] > 0
        }
        check(choose(true) || choose(false)) { "No graphics setup" }
        config = configs[0]
        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        surface = EGL14.eglCreatePbufferSurface(
            display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "Graphics could not start" }
        val limit = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, limit, 0)
        maxSize = limit[0]
        input = newTexture()
        source = input
        tables = newTexture()
        overlayTexture = newTexture()
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
    }

    /** [pixels] hold red, green, blue and alpha bytes, row by row. */
    fun render(pixels: IntArray, width: Int, height: Int, look: ByteArray, steps: List<GpuLook.Step>, out: Bitmap) {
        require(width <= maxSize && height <= maxSize) { "Picture is too large for the graphics processor" }
        var buffer = upload
        if (buffer == null || buffer.capacity() < width * height) {
            buffer = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
            upload = buffer
        }
        buffer.clear()
        buffer.put(pixels, 0, width * height)
        buffer.position(0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, input)
        if (inputWidth != width || inputHeight != height) {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer,
            )
            inputWidth = width
            inputHeight = height
        } else {
            GLES20.glTexSubImage2D(
                GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer,
            )
        }
        source = input
        run(look, steps, out)
    }

    /** The same for a bitmap, as a captured photo comes. */
    fun render(bitmap: Bitmap, look: ByteArray, steps: List<GpuLook.Step>, out: Bitmap) {
        require(bitmap.width <= maxSize && bitmap.height <= maxSize) { "Picture is too large for the graphics processor" }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, input)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        inputWidth = 0
        source = input
        run(look, steps, out)
    }

    private fun run(look: ByteArray, steps: List<GpuLook.Step>, out: Bitmap) {
        require(steps.isNotEmpty())
        draw(look, steps)
        readBack(out)
    }

    private fun draw(look: ByteArray, steps: List<GpuLook.Step>) {
        if (tableBytes?.contentEquals(look) != true) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tables)
            val bytes = ByteBuffer.allocateDirect(look.size).put(look)
            bytes.position(0)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, 256, 2, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bytes,
            )
            tableBytes = look
        }
        steps.forEachIndexed { index, step ->
            val program = program(step.fragment)
            GLES20.glUseProgram(program)
            val target = target(index, step.width, step.height)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target.frame)
            step.textures.forEachIndexed { unit, texture ->
                val id = when (texture.id) {
                    GpuLook.INPUT -> source
                    GpuLook.TABLES -> tables
                    else -> targets[texture.id - GpuLook.FIRST].texture
                }
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
                filter(if (texture.nearest || texture.id == GpuLook.TABLES) GLES20.GL_NEAREST else GLES20.GL_LINEAR)
                GLES20.glUniform1i(GLES20.glGetUniformLocation(program, texture.uniform), unit)
            }
            for ((name, value) in step.uniforms) {
                val at = GLES20.glGetUniformLocation(program, name)
                if (at < 0) continue
                when (value.size) {
                    1 -> GLES20.glUniform1f(at, value[0])
                    2 -> GLES20.glUniform2f(at, value[0], value[1])
                    4 -> GLES20.glUniform4f(at, value[0], value[1], value[2], value[3])
                    else -> GLES20.glUniform3f(at, value[0], value[1], value[2])
                }
            }
            GLES20.glViewport(0, 0, step.width, step.height)
            val position = GLES20.glGetAttribLocation(program, "aPosition")
            GLES20.glEnableVertexAttribArray(position)
            GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    private fun readBack(out: Bitmap) {
        val size = out.width * out.height * 4
        var pixels = read
        if (pixels == null || pixels.capacity() != size) {
            pixels = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
            read = pixels
        }
        pixels.clear()
        GLES20.glReadPixels(0, 0, out.width, out.height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        val error = GLES20.glGetError()
        check(error == GLES20.GL_NO_ERROR) { "Graphics error $error" }
        pixels.position(0)
        // An ARGB_8888 bitmap keeps its bytes in the same order.
        out.copyPixelsFromBuffer(pixels)
    }


    // ---- Live pictures: nothing is read back; the result goes straight to the screen and the encoder. ----

    /**
     * Puts the camera's own bytes on the graphics processor, [stride] pixels to a row, [width] of them picture.
     * Only the very last row may come without its padding, so it is sent on its own.
     */
    fun upload(bytes: ByteBuffer, stride: Int, width: Int, height: Int) {
        require(stride <= maxSize && height <= maxSize) { "Picture is too large for the graphics processor" }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, input)
        val whole = bytes.limit() >= stride * height * 4
        val rows = if (whole) height else height - 1
        if (inputWidth != stride || inputHeight != height) {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, stride, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
            )
            inputWidth = stride
            inputHeight = height
        }
        bytes.position(0)
        if (rows > 0) {
            GLES20.glTexSubImage2D(
                GLES20.GL_TEXTURE_2D, 0, 0, 0, stride, rows, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bytes,
            )
        }
        if (!whole) {
            val last = bytes.duplicate().order(ByteOrder.nativeOrder())
            last.position(rows * stride * 4)
            if (last.remaining() >= width * 4) {
                GLES20.glTexSubImage2D(
                    GLES20.GL_TEXTURE_2D, 0, 0, rows, width, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, last,
                )
            }
        }
        bytes.position(0)
    }

    /**
     * Turns the uploaded frame upright, mirrors it and crops it, into a picture of [outWidth] by [outHeight].
     * [valid] is the share of each row that holds picture (the rest is padding); the crop is in upright units 0 to 1.
     */
    fun orient(
        degrees: Int, mirror: Boolean, validX: Float, validY: Float,
        cropX: Float, cropY: Float, cropW: Float, cropH: Float, outWidth: Int, outHeight: Int,
    ) {
        val target = orientTarget(outWidth, outHeight)
        val program = program(ORIENT)
        GLES20.glUseProgram(program)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target.frame)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, input)
        filter(GLES20.GL_LINEAR)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uImage"), 0)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uTurn"), (((degrees % 360) + 360) % 360) / 90f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uMirror"), if (mirror) 1f else 0f)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "uValid"), validX, validY)
        GLES20.glUniform4f(GLES20.glGetUniformLocation(program, "uCrop"), cropX, cropY, cropW, cropH)
        drawQuad(program, outWidth, outHeight)
        source = target.texture
    }

    /** Runs [steps] on the picture made by [orient]; the result is the returned texture, nothing is read back. */
    fun develop(look: ByteArray, steps: List<GpuLook.Step>): Int {
        if (steps.isNotEmpty()) draw(look, steps)
        return if (steps.isEmpty()) source else targets[steps.size - 1].texture
    }

    /**
     * The border and date as the overlay picture, already as premultiplied RGBA bytes (row 0 at the top), or none.
     * The bytes are made on another thread, so this only hands them over: a same-sized picture replaces the old
     * one in place.
     */
    fun setOverlay(rgba: ByteBuffer?, width: Int, height: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTexture)
        if (rgba == null) {
            overlaySize = 0
            return
        }
        rgba.position(0)
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
        if (overlaySize == width * 65536 + height) {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rgba)
        } else {
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, rgba,
            )
        }
        overlaySize = width * 65536 + height
    }

    val hasOverlay: Boolean get() = overlaySize != 0

    fun window(surface: Surface): EGLSurface =
        EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)

    fun destroyWindow(window: EGLSurface) {
        EGL14.eglMakeCurrent(display, this.surface, this.surface, context)
        EGL14.eglDestroySurface(display, window)
    }

    /** Draws [texture] with the overlay on top into [window] and shows it; [nanos] stamps a video frame. */
    fun present(window: EGLSurface, texture: Int, nanos: Long = 0L, width: Int = 0, height: Int = 0): Boolean {
        if (!EGL14.eglMakeCurrent(display, window, window, context)) return false
        EGL14.eglSwapInterval(display, 0)
        val size = IntArray(1)
        val w = if (width > 0) width else EGL14.eglQuerySurface(display, window, EGL14.EGL_WIDTH, size, 0).let { size[0] }
        val h = if (height > 0) height else EGL14.eglQuerySurface(display, window, EGL14.EGL_HEIGHT, size, 0).let { size[0] }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        compose(texture, w, h, flip = true)
        if (nanos > 0L) EGLExt.eglPresentationTimeANDROID(display, window, nanos)
        val shown = EGL14.eglSwapBuffers(display, window)
        EGL14.eglMakeCurrent(display, surface, surface, context)
        return shown
    }

    /** A small copy of the finished picture (overlay included), for thumbnails; row 0 is the top. */
    fun grab(texture: Int, width: Int, height: Int, out: Bitmap) {
        var target = snapshot
        if (target == null || target.width != width || target.height != height) {
            target?.let {
                GLES20.glDeleteFramebuffers(1, intArrayOf(it.frame), 0)
                GLES20.glDeleteTextures(1, intArrayOf(it.texture), 0)
            }
            target = makeTarget(width, height)
            snapshot = target
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target.frame)
        compose(texture, width, height, flip = false)
        readBack(out)
    }

    /** The unfiltered upright picture at its own size, read back; for the thumbnails of the look list. */
    fun grabSource(width: Int, height: Int, out: Bitmap) {
        val target = oriented ?: return
        var copy = snapshot
        if (copy == null || copy.width != width || copy.height != height) {
            copy?.let {
                GLES20.glDeleteFramebuffers(1, intArrayOf(it.frame), 0)
                GLES20.glDeleteTextures(1, intArrayOf(it.texture), 0)
            }
            copy = makeTarget(width, height)
            snapshot = copy
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, copy.frame)
        val saved = overlaySize
        overlaySize = 0
        compose(target.texture, width, height, flip = false)
        overlaySize = saved
        readBack(out)
    }

    private fun compose(texture: Int, width: Int, height: Int, flip: Boolean) {
        val program = program(COMPOSE)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        filter(GLES20.GL_LINEAR)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uImage"), 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, overlayTexture)
        filter(GLES20.GL_LINEAR)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "uOver"), 1)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uOn"), if (overlaySize != 0) 1f else 0f)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uFlip"), if (flip) 1f else 0f)
        drawQuad(program, width, height)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun drawQuad(program: Int, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val position = GLES20.glGetAttribLocation(program, "aPosition")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun orientTarget(width: Int, height: Int): Target {
        val old = oriented
        if (old != null && old.width == width && old.height == height) return old
        old?.let {
            GLES20.glDeleteFramebuffers(1, intArrayOf(it.frame), 0)
            GLES20.glDeleteTextures(1, intArrayOf(it.texture), 0)
        }
        return makeTarget(width, height).also { oriented = it }
    }

    private fun makeTarget(width: Int, height: Int): Target {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val texture = newTexture()
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        val frame = IntArray(1)
        GLES20.glGenFramebuffers(1, frame, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frame[0])
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0,
        )
        check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE) {
            "Graphics memory ran out"
        }
        return Target(texture, frame[0], width, height)
    }

    private fun newTexture(): Int {
        val id = IntArray(1)
        GLES20.glGenTextures(1, id, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id[0])
        filter(GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        return id[0]
    }

    private fun filter(mode: Int) {
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, mode)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, mode)
    }

    private fun target(index: Int, width: Int, height: Int): Target {
        val old = targets.getOrNull(index)
        if (old != null && old.width == width && old.height == height) return old
        if (old != null) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(old.frame), 0)
            GLES20.glDeleteTextures(1, intArrayOf(old.texture), 0)
        }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val texture = newTexture()
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        val frame = IntArray(1)
        GLES20.glGenFramebuffers(1, frame, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, frame[0])
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0,
        )
        check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE) {
            "Graphics memory ran out"
        }
        val made = Target(texture, frame[0], width, height)
        if (index < targets.size) targets[index] = made else targets.add(made)
        return made
    }

    private fun program(fragment: String): Int = programs.getOrPut(fragment) {
        fun shader(type: Int, code: String): Int {
            val id = GLES20.glCreateShader(type)
            GLES20.glShaderSource(id, code)
            GLES20.glCompileShader(id)
            val ok = IntArray(1)
            GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "Shader: " + GLES20.glGetShaderInfoLog(id) }
            return id
        }
        val id = GLES20.glCreateProgram()
        GLES20.glAttachShader(id, shader(GLES20.GL_VERTEX_SHADER, GpuLook.VERTEX))
        GLES20.glAttachShader(id, shader(GLES20.GL_FRAGMENT_SHADER, fragment))
        GLES20.glLinkProgram(id)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "Shader link failed" }
        id
    }

    fun close() {
        if (display == EGL14.EGL_NO_DISPLAY) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        // Destroying the context frees its textures and programs.
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
        display = EGL14.EGL_NO_DISPLAY
    }
}
