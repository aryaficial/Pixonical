package com.mediastudio.video.timeline

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES20
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.studio.ColorLut
import com.mediastudio.image.studio.Effect
import com.mediastudio.image.studio.Layer
import com.mediastudio.image.studio.Look
import com.mediastudio.image.studio.PhotoRenderer
import com.mediastudio.image.studio.Transform
import com.mediastudio.video.DecoderSurface
import com.mediastudio.video.FrameBuffer
import com.mediastudio.video.Gl
import com.mediastudio.video.GlProgram
import com.mediastudio.video.VideoReader
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.max

private val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)

private fun buffer() = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer()

/** A decoder positioned somewhere in one video. */
private class VideoSource(context: Context, val uri: String) : Closeable {
    val surface = DecoderSurface()
    private val reader: VideoReader = try {
        VideoReader(context, Uri.parse(uri), surface)
    } catch (e: Throwable) {
        surface.release()
        throw e
    }
    private var shown = -1L
    private var waiting: Long? = null
    private var ended = false
    var hasFrame = false
        private set

    /** Makes [surface] show the frame that is on screen at [timeUs]. */
    fun advance(timeUs: Long) {
        // Going backwards, or far ahead, is faster from the nearest key frame.
        if (hasFrame && (timeUs < shown - TOLERANCE_US || timeUs > shown + SEEK_AHEAD_US)) {
            reader.seek((timeUs - FRAME_US).coerceAtLeast(0))
            waiting = null
            ended = false
        }
        while (true) {
            var next = waiting
            if (next == null) {
                if (ended) break
                next = reader.next(EmptyCoroutineContext)
                if (next == null) {
                    ended = true
                    break
                }
                waiting = next
            }
            // The very first frame is shown even if it starts slightly late.
            if (next > timeUs + TOLERANCE_US && hasFrame) break
            reader.take()
            shown = next
            waiting = null
            hasFrame = true
            if (next >= timeUs - TOLERANCE_US) break
        }
        // A seek that lands past the last frame leaves the previous picture.
    }

    override fun close() {
        reader.close()
        surface.release()
    }

    private companion object {
        const val TOLERANCE_US = 4_000L
        const val FRAME_US = 50_000L
        const val SEEK_AHEAD_US = 1_500_000L
    }
}

private class Picture(val texture: Int, val width: Int, val height: Int)

/**
 * Draws one moment of a [VideoProject] with the graphics chip. The preview and the exporter share
 * it. Create and use it on one thread with a current GL context.
 */
class Compositor(private val context: Context, private val renderer: PhotoRenderer) : Closeable {
    private val video = GlProgram(CompositorShaders.QUAD_VERTEX, CompositorShaders.VIDEO_FRAGMENT)
    private val picture = GlProgram(CompositorShaders.QUAD_VERTEX, CompositorShaders.PICTURE_FRAGMENT)
    private val blur = GlProgram(CompositorShaders.SCREEN_VERTEX, CompositorShaders.BLUR_FRAGMENT)
    private val effects = GlProgram(CompositorShaders.SCREEN_VERTEX, CompositorShaders.EFFECT_FRAGMENT)
    private val transition = GlProgram(CompositorShaders.SCREEN_VERTEX, CompositorShaders.TRANSITION_FRAGMENT)
    private val copy = GlProgram(CompositorShaders.SCREEN_VERTEX, COPY)

    private val positions = buffer()
    private val coordinates = buffer()

    private var width = 0
    private var height = 0
    private var buffers: List<FrameBuffer> = emptyList()
    private var small: List<FrameBuffer> = emptyList()

    private val sources = LinkedHashMap<Pair<Int, String>, VideoSource>(8, 0.75f, true)
    private val pictures = LinkedHashMap<Any, Picture>(8, 0.75f, true)
    private val tables = LinkedHashMap<Look, Int>(8, 0.75f, true)

    private fun resize(w: Int, h: Int) {
        if (w == width && h == height) return
        buffers.forEach { delete(it) }
        small.forEach { delete(it) }
        width = w
        height = h
        // Two clip pictures and one working picture.
        buffers = List(3) { FrameBuffer(w, h) }
        small = List(2) { FrameBuffer(max(1, w / 4), max(1, h / 4)) }
    }

    private fun delete(buffer: FrameBuffer) {
        GLES20.glDeleteTextures(1, intArrayOf(buffer.texture), 0)
        buffer.delete()
    }

    /**
     * Draws the frame at [timeUs] sized [w] x [h]. [target] must bind the destination and set its
     * viewport. [editing] omits one overlay while the interface draws it itself.
     */
    fun draw(project: VideoProject, timeUs: Long, w: Int, h: Int, editing: Int? = null, target: () -> Unit) {
        resize(w, h)
        GLES20.glDisable(GLES20.GL_BLEND)
        val state = project.at(timeUs)
        if (state == null) {
            target()
            clear(project.background)
        } else if (state.from != null) {
            val first = buffers[0]
            val second = buffers[1]
            clip(project, state.from, timeUs, first)
            clip(project, state.clip, timeUs, second)
            target()
            transition.use()
            transition.bind(0, "uFrom", first.texture)
            transition.bind(1, "uTo", second.texture)
            transition.set("uType", (state.clip.clip.transition?.type ?: TransitionType.DISSOLVE).ordinal)
            transition.set("uProgress", state.progress)
            transition.set("uSize", w.toFloat(), h.toFloat())
            transition.draw()
        } else {
            val result = buffers[0]
            clip(project, state.clip, timeUs, result)
            target()
            copy.use()
            copy.bind(0, "uSource", result.texture)
            copy.draw()
        }
        overlays(project, timeUs, editing)
        trim()
    }

    /** Opens the decoder for the clip starting soon, so playback does not pause at the cut. */
    fun prepare(project: VideoProject, timeUs: Long) {
        val next = project.timeline.firstOrNull { it.startUs > timeUs } ?: return
        if (next.startUs - timeUs > 800_000 || !next.clip.media.isVideo) return
        val key = next.clip.id to next.clip.media.uri
        if (key in sources) return
        val source = VideoSource(context, next.clip.media.uri)
        sources[key] = source
        source.advance(next.clip.inUs)
    }

    private fun clear(color: Int) {
        GLES20.glClearColor(
            ((color shr 16) and 255) / 255f, ((color shr 8) and 255) / 255f, (color and 255) / 255f, 1f,
        )
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    }

    private fun clip(project: VideoProject, placed: Placed, timeUs: Long, out: FrameBuffer) {
        val clip = placed.clip
        val media = clip.media
        val effect = clip.effect?.takeIf { it.amount > 0f }
        val processed = effect != null || clip.look.sharpness > 0f || clip.look.vignette > 0f || clip.look.grain > 0f
        val first = if (processed) buffers[2] else out
        val lut = if (clip.look.keepsColor) null else table(clip.look)

        val anim = Motion.at(clip.animIn, clip.animOut, timeUs - placed.startUs, clip.durationUs, clip.loop)
        val quads = Geometry.place(media.width, media.height, clip.framing, anim, width.toFloat(), height.toFloat())
        val alpha = (clip.opacity * anim.alpha).coerceIn(0f, 1f)

        if (media.isVideo) {
            val source = source(clip.id, media.uri)
            source.advance(placed.sourceUs(timeUs))
            first.bind()
            clear(project.background)
            if (source.hasFrame) {
                val stored = FloatArray(8)
                for (i in 0..3) {
                    val (u, v) = Geometry.toStored(quads.source[i * 2], quads.source[i * 2 + 1], media.rotation)
                    stored[i * 2] = u
                    stored[i * 2 + 1] = v
                }
                quad(
                    video, quads.position, stored, source.surface.textureId,
                    GLES11Ext.GL_TEXTURE_EXTERNAL_OES, source.surface.matrix, lut, alpha,
                )
            }
        } else {
            val image = still(media.uri)
            first.bind()
            clear(project.background)
            quad(picture, quads.position, quads.source, image.texture, GLES20.GL_TEXTURE_2D, IDENTITY, lut, alpha)
        }
        if (!processed) return

        val seconds = (timeUs % 3_600_000_000L) / 1_000_000f
        val unit = max(width, height) / 1000f
        var soft = first.texture
        val radius = when (effect?.effect) {
            Effect.BLUR -> effect.amount * 28f * unit
            Effect.TILT -> effect.amount * 24f * unit
            Effect.GLOW, Effect.DREAM -> 22f * unit
            else -> 0f
        }
        if (radius > 0f) {
            val threshold = if (effect?.effect == Effect.GLOW) 0.55f else 0f
            // Blurring a quarter size copy is much faster and just as smooth.
            // Chosen to match the strength of the photo editor's blur.
            val step = max(0.15f, radius * 0.045f)
            soften(first.texture, small[0], step / small[0].width, 0f, threshold)
            soften(small[0].texture, small[1], 0f, step / small[1].height, 0f)
            soften(small[1].texture, small[0], step * 0.6f / small[0].width, 0f, 0f)
            soften(small[0].texture, small[1], 0f, step * 0.6f / small[1].height, 0f)
            soft = small[1].texture
        }
        out.bind()
        effects.use()
        effects.bind(0, "uSource", first.texture)
        effects.bind(1, "uBlur", soft)
        effects.set("uEffect", effect?.effect?.ordinal ?: -1)
        effects.set("uAmount", effect?.amount ?: 0f)
        effects.set("uMode", effect?.mode ?: 0)
        // The extra sliders of the effect; the defaults match the photo editor's.
        val uses = effect
        effects.set("uP0", uses?.p(0, defaultParam(uses.effect, 0)) ?: 0f)
        effects.set("uP1", uses?.p(1, defaultParam(uses.effect, 1)) ?: 0f)
        effects.set("uP2", uses?.p(2, defaultParam(uses.effect, 2)) ?: 0f)
        effects.set("uP3", uses?.p(3, defaultParam(uses.effect, 3)) ?: 0f)
        effects.set("uP4", uses?.p(4, defaultParam(uses.effect, 4)) ?: 0f)
        effects.set("uP5", uses?.p(5, defaultParam(uses.effect, 5)) ?: 0f)
        effects.set("uTime", seconds)
        effects.set("uSize", width.toFloat(), height.toFloat())
        effects.set("uSharpen", clip.look.sharpness)
        effects.set("uVignette", clip.look.vignette)
        effects.set("uGrain", clip.look.grain)
        effects.draw()
    }

    /** What a missing extra slider means for each effect (the same as the photo editor's). */
    private fun defaultParam(effect: Effect, index: Int): Float = when (effect) {
        Effect.MOTION -> floatArrayOf(0f, 0.5f, 0.5f, 0.6f).getOrElse(index) { 0f }
        Effect.VHS -> floatArrayOf(0.5f, 0.5f, 0.5f, 0.4f, 0.3f, 0.4f).getOrElse(index) { 0f }
        Effect.PIXELATE -> floatArrayOf(0f, 0.7f, 0f, 0f, 0f).getOrElse(index) { 0f }
        Effect.DITHER -> floatArrayOf(0f, 0.7f, 4f).getOrElse(index) { 0f }
        else -> 0f
    }

    private fun soften(texture: Int, out: FrameBuffer, dx: Float, dy: Float, threshold: Float) {
        out.bind()
        blur.use()
        blur.bind(0, "uSource", texture)
        blur.set("uStep", dx, dy)
        blur.set("uThreshold", threshold)
        blur.draw()
    }

    /** [position] is in frame pixels with y downwards. */
    private fun quad(
        program: GlProgram, position: FloatArray, source: FloatArray, texture: Int, target: Int,
        matrix: FloatArray, lut: Int?, alpha: Float,
    ) {
        positions.clear()
        for (i in 0..3) {
            positions.put(position[i * 2] / width * 2 - 1)
            positions.put(1 - position[i * 2 + 1] / height * 2)
        }
        positions.position(0)
        coordinates.clear()
        coordinates.put(source)
        coordinates.position(0)
        program.use()
        program.matrix("uMatrix", matrix)
        program.bind(0, "uSource", texture, target)
        program.bind(1, "uLut", lut ?: 0)
        program.set("uGraded", if (lut != null) 1f else 0f)
        program.set("uAlpha", alpha)
        // Decoded and drawn pictures are premultiplied.
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        attributes(program, positions, coordinates)
        GLES20.glDisable(GLES20.GL_BLEND)
    }

    private fun attributes(program: GlProgram, position: FloatBuffer, source: FloatBuffer) {
        val a = GLES20.glGetAttribLocation(program.id, "aPosition")
        val t = GLES20.glGetAttribLocation(program.id, "aTex")
        GLES20.glEnableVertexAttribArray(a)
        GLES20.glVertexAttribPointer(a, 2, GLES20.GL_FLOAT, false, 0, position)
        GLES20.glEnableVertexAttribArray(t)
        GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 0, source)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(a)
        GLES20.glDisableVertexAttribArray(t)
    }

    private fun overlays(project: VideoProject, timeUs: Long, editing: Int?) {
        val toFrame = width / VideoProject.REFERENCE
        for (overlay in project.overlaysAt(timeUs)) {
            if (overlay.id == editing) continue
            val layer = overlay.layer
            val t = layer.transform
            val anim = Motion.at(overlay.animIn, overlay.animOut, timeUs - overlay.startUs, overlay.endUs - overlay.startUs, overlay.loop)
            val sprite = sprite(layer, toFrame)
            val (w, h) = renderer.size(layer)
            val halfW = w / 2 * t.scaleX * anim.scale * anim.scaleX * toFrame
            val halfH = h / 2 * t.scaleY * anim.scale * toFrame
            val reveal = anim.reveal.coerceIn(0f, 1f)
            val position = Geometry.corners(
                t.x * toFrame + anim.dx * width, t.y * toFrame + anim.dy * height,
                -halfW, -halfH, -halfW + halfW * 2 * reveal, halfH, t.rotation + anim.rotation,
            )
            val source = floatArrayOf(0f, 0f, reveal, 0f, 0f, 1f, reveal, 1f)
            val alpha = (layer.opacity * anim.alpha).coerceIn(0f, 1f)
            quad(picture, position, source, sprite.texture, GLES20.GL_TEXTURE_2D, IDENTITY, null, alpha)
        }
    }

    private fun sprite(layer: Layer, toFrame: Float): Picture {
        val t = layer.transform
        // Drawn at the size it appears so that text stays sharp.
        val scale = (abs(t.scale) * max(abs(t.stretchX), abs(t.stretchY)) * toFrame).coerceIn(0.05f, 8f)
        val bucket = Math.round(scale * 16) / 16f
        val key = layer.update(opacity = 1f, transform = Transform(0f, 0f, max(0.0625f, bucket)))
        pictures[key]?.let { return it }
        val bitmap = runBlocking { renderer.sprite(layer, max(0.0625f, bucket), width * height * 2) }
        return upload(key, bitmap)
    }

    private fun still(uri: String): Picture {
        val limit = (width * height * 2).coerceAtLeast(1_000_000)
        val key = uri to limit
        pictures[key]?.let { return it }
        val bitmap = runBlocking { ImageCodec.decode(context, Uri.parse(uri), limit).bitmap }
        val most = maxTexture
        val fitted = if (bitmap.width > most || bitmap.height > most) {
            val k = most.toFloat() / max(bitmap.width, bitmap.height)
            Bitmap.createScaledBitmap(bitmap, max(1, (bitmap.width * k).toInt()), max(1, (bitmap.height * k).toInt()), true)
                .also { bitmap.recycle() }
        } else bitmap
        return upload(key, fitted)
    }

    private val maxTexture: Int by lazy {
        val value = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, value, 0)
        value[0].coerceAtLeast(2048)
    }

    private fun upload(key: Any, bitmap: Bitmap): Picture {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        val result = Picture(Gl.upload(bitmap), bitmap.width, bitmap.height)
        bitmap.recycle()
        pictures[key] = result
        return result
    }

    private fun table(look: Look): Int {
        // Sharpening and grain do not change the table.
        val key = look.copy(grade = look.grade.copy(sharpness = 0f, vignette = 0f, grain = 0f))
        tables[key]?.let { return it }
        val data = ColorLut.build(key).data
        val n = ColorLut.SIZE
        val pixels = IntArray(data.size)
        // One slice per blue level, placed side by side.
        for (b in 0 until n) for (g in 0 until n) {
            System.arraycopy(data, (b * n + g) * n, pixels, g * n * n + b * n, n)
        }
        val bitmap = Bitmap.createBitmap(pixels, n * n, n, Bitmap.Config.ARGB_8888)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        val id = Gl.upload(bitmap)
        bitmap.recycle()
        tables[key] = id
        return id
    }

    private fun source(clip: Int, uri: String): VideoSource {
        val key = clip to uri
        sources[key]?.let { return it }
        // Phones decode only a few videos at once, so the oldest decoder goes first.
        while (sources.size >= MAX_DECODERS) closeOldest()
        return VideoSource(context, uri).also { sources[key] = it }
    }

    private fun closeOldest() {
        val oldest = sources.entries.iterator()
        if (!oldest.hasNext()) return
        val entry = oldest.next()
        entry.value.close()
        oldest.remove()
    }

    private fun trim() {
        while (sources.size > MAX_DECODERS) closeOldest()
        fun drop(textures: IntArray) = GLES20.glDeleteTextures(textures.size, textures, 0)
        while (pictures.size > 40) {
            val oldest = pictures.entries.iterator()
            drop(intArrayOf(oldest.next().value.texture))
            oldest.remove()
        }
        while (tables.size > 8) {
            val oldest = tables.entries.iterator()
            drop(intArrayOf(oldest.next().value))
            oldest.remove()
        }
    }

    /** Closes decoders, for example while the editor is in the background. */
    fun releaseDecoders() {
        sources.values.forEach { it.close() }
        sources.clear()
    }

    override fun close() {
        releaseDecoders()
        pictures.values.forEach { GLES20.glDeleteTextures(1, intArrayOf(it.texture), 0) }
        tables.values.forEach { GLES20.glDeleteTextures(1, intArrayOf(it), 0) }
        pictures.clear()
        tables.clear()
        buffers.forEach { delete(it) }
        small.forEach { delete(it) }
        buffers = emptyList()
        small = emptyList()
        listOf(video, picture, blur, effects, transition, copy).forEach { it.release() }
        width = 0
        height = 0
    }

    private companion object {
        const val MAX_DECODERS = 3
        const val COPY = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uSource;
            void main() { gl_FragColor = texture2D(uSource, vUv); }
        """
    }
}
