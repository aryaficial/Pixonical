package com.mediastudio.video.timeline

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** How an animation changes an item. Offsets are fractions of the frame. */
data class AnimState(
    val alpha: Float = 1f,
    val dx: Float = 0f,
    val dy: Float = 0f,
    val scale: Float = 1f,
    val scaleX: Float = 1f,
    val rotation: Float = 0f,
    /** Share of the width that is shown, from the left. */
    val reveal: Float = 1f,
) {
    operator fun plus(o: AnimState) = AnimState(
        alpha * o.alpha, dx + o.dx, dy + o.dy, scale * o.scale, scaleX * o.scaleX,
        rotation + o.rotation, min(reveal, o.reveal),
    )
}

object Motion {
    private fun easeOut(p: Float) = 1f - (1f - p) * (1f - p) * (1f - p)

    private fun back(p: Float): Float {
        val q = p - 1f
        return 1f + q * q * (2.7f * q + 1.7f)
    }

    private fun bounce(p: Float): Float {
        val k = 7.5625f
        return when {
            p < 1 / 2.75f -> k * p * p
            p < 2 / 2.75f -> (p - 1.5f / 2.75f).let { k * it * it + 0.75f }
            p < 2.5f / 2.75f -> (p - 2.25f / 2.75f).let { k * it * it + 0.9375f }
            else -> (p - 2.625f / 2.75f).let { k * it * it + 0.984375f }
        }
    }

    /** [p] runs from 0, fully away, to 1, in place. */
    fun state(kind: AnimKind, p: Float): AnimState {
        if (p >= 1f) return AnimState()
        val t = p.coerceAtLeast(0f)
        val e = easeOut(t)
        val fade = min(1f, t * 2.5f)
        return when (kind) {
            AnimKind.NONE -> AnimState()
            AnimKind.FADE -> AnimState(alpha = t)
            // The name says which way the item travels while arriving.
            AnimKind.SLIDE_LEFT -> AnimState(alpha = fade, dx = (1 - e) * 0.8f)
            AnimKind.SLIDE_RIGHT -> AnimState(alpha = fade, dx = -(1 - e) * 0.8f)
            AnimKind.SLIDE_UP -> AnimState(alpha = fade, dy = (1 - e) * 0.6f)
            AnimKind.SLIDE_DOWN -> AnimState(alpha = fade, dy = -(1 - e) * 0.6f)
            AnimKind.ZOOM_IN -> AnimState(alpha = fade, scale = 0.2f + 0.8f * e)
            AnimKind.ZOOM_OUT -> AnimState(alpha = fade, scale = 1f + (1 - e) * 1.2f)
            AnimKind.POP -> AnimState(alpha = fade, scale = max(0.001f, back(t)))
            AnimKind.BOUNCE -> AnimState(alpha = fade, dy = -(1 - bounce(t)) * 0.4f)
            AnimKind.SPIN -> AnimState(alpha = fade, rotation = -(1 - e) * 360f, scale = 0.3f + 0.7f * e)
            AnimKind.FLIP -> AnimState(alpha = fade, scaleX = max(0.001f, sin(e * 1.5707964f)))
            AnimKind.WIPE -> AnimState(reveal = t)
        }
    }

    /**
     * A movement that repeats for as long as the item is shown. It starts and ends at rest, so it joins the
     * arrival and leaving animations without a jump. [seconds] is the time since the item appeared.
     */
    fun loop(loop: Loop, seconds: Float): AnimState {
        if (loop.kind == LoopKind.NONE) return AnimState()
        val tau = 6.2831855f
        val cycles = seconds * loop.speed.coerceIn(0.1f, 6f)
        val w = tau * cycles
        val frac = cycles - kotlin.math.floor(cycles)
        return when (loop.kind) {
            LoopKind.NONE -> AnimState()
            LoopKind.PULSE -> AnimState(scale = 1f + 0.08f * sin(w))
            LoopKind.BREATHE -> AnimState(scale = 1f + 0.05f * (0.5f - 0.5f * cos(w)), alpha = 0.85f + 0.15f * (0.5f - 0.5f * cos(w)))
            // Two quick beats, then a rest: the shape of a pulse in a chest.
            LoopKind.HEARTBEAT -> {
                fun beat(c: Float, width: Float) = if (abs(frac - c) < width) 0.5f + 0.5f * cos(tau * (frac - c) / (2 * width)) else 0f
                AnimState(scale = 1f + 0.14f * beat(0.1f, 0.1f) + 0.09f * beat(0.34f, 0.09f))
            }
            LoopKind.FLOAT -> AnimState(dy = 0.025f * sin(w), dx = 0.006f * sin(w * 0.5f))
            LoopKind.SWAY -> AnimState(rotation = 6f * sin(w))
            LoopKind.WOBBLE -> AnimState(rotation = 5f * sin(w * 2f) * cos(w * 0.5f), dx = 0.008f * sin(w * 2f))
            // Quick, small and irregular, made from waves that do not line up.
            LoopKind.SHAKE -> {
                val k = seconds * loop.speed.coerceIn(0.1f, 6f) * 9f
                AnimState(dx = 0.012f * (sin(k * 6.1f) + 0.5f * sin(k * 13.7f)), dy = 0.012f * (sin(k * 7.3f + 1f) + 0.5f * sin(k * 11.9f)), rotation = 1.5f * sin(k * 5.3f))
            }
            LoopKind.SPIN -> AnimState(rotation = 360f * frac)
            LoopKind.FLICKER -> {
                val q = (sin(w * 7f) * 43758.547f).let { it - kotlin.math.floor(it) }
                AnimState(alpha = if (frac > 0.78f && q > 0.35f) 0.35f + 0.4f * q else 1f)
            }
            LoopKind.DRIFT -> AnimState(scale = 1.06f + 0.06f * sin(w * 0.5f), dx = 0.015f * sin(w * 0.5f), dy = 0.01f * cos(w * 0.5f))
            // Squashes one way while stretching the other, like something soft being bounced.
            LoopKind.JELLY -> AnimState(scale = 1f + 0.06f * sin(w), scaleX = 1f - 0.12f * sin(w))
        }
    }

    /** The combined entry and exit animation at [localUs] within an item of [durationUs]. */
    fun at(animIn: Animation, animOut: Animation, localUs: Long, durationUs: Long, loop: Loop = Loop()): AnimState {
        var result = if (loop.kind == LoopKind.NONE) AnimState() else loop(loop, localUs / 1_000_000f)
        val half = max(1L, durationUs / 2)
        if (animIn.kind != AnimKind.NONE) {
            val length = animIn.durationUs.coerceIn(1, half)
            result += state(animIn.kind, localUs.toFloat() / length)
        }
        if (animOut.kind != AnimKind.NONE) {
            val length = animOut.durationUs.coerceIn(1, half)
            // Leaving mirrors arriving: slides carry on in the direction their name says.
            val s = state(animOut.kind, (durationUs - localUs).toFloat() / length)
            val slide = animOut.kind in listOf(AnimKind.SLIDE_LEFT, AnimKind.SLIDE_RIGHT, AnimKind.SLIDE_UP, AnimKind.SLIDE_DOWN)
            result += if (slide) s.copy(dx = -s.dx, dy = -s.dy) else s
        }
        return result
    }
}

/** A picture's four corners in frame pixels with the matching points of the source picture. */
class Quads(
    /** x, y pairs: top left, top right, bottom left, bottom right. */
    val position: FloatArray,
    /** The same corners as fractions of the upright source, y downwards. */
    val source: FloatArray,
)

object Geometry {
    /** Where a clip of [mediaWidth] x [mediaHeight] lands in a frame of [width] x [height]. */
    fun place(
        mediaWidth: Int, mediaHeight: Int, framing: Framing, anim: AnimState,
        width: Float, height: Float,
    ): Quads {
        val crop = framing.crop
        val cw = max(1f, mediaWidth * crop.width)
        val ch = max(1f, mediaHeight * crop.height)
        // A quarter turned picture is fitted by its turned shape.
        val quarter = Math.floorMod(Math.round(framing.rotation / 90f), 2) != 0 &&
            abs(framing.rotation / 90f - Math.round(framing.rotation / 90f)) < 0.01f
        val fw = if (quarter) ch else cw
        val fh = if (quarter) cw else ch
        val base = if (framing.fit == Fit.FIT) min(width / fw, height / fh) else max(width / fw, height / fh)
        val k = base * framing.scale * anim.scale
        val halfW = cw * k / 2 * anim.scaleX * if (framing.flipX) -1 else 1
        val halfH = ch * k / 2 * if (framing.flipY) -1 else 1
        val cx = width * (0.5f + framing.x + anim.dx)
        val cy = height * (0.5f + framing.y + anim.dy)
        val reveal = anim.reveal.coerceIn(0f, 1f)
        val right = -halfW + halfW * 2 * reveal
        val sourceRight = crop.left + crop.width * reveal
        val position = corners(cx, cy, -halfW, -halfH, right, halfH, framing.rotation + anim.rotation)
        val source = floatArrayOf(
            crop.left, crop.top, sourceRight, crop.top, crop.left, crop.bottom, sourceRight, crop.bottom,
        )
        return Quads(position, source)
    }

    /** The corners of a rectangle given relative to ([cx], [cy]), turned about that point. */
    fun corners(
        cx: Float, cy: Float, left: Float, top: Float, right: Float, bottom: Float, degrees: Float,
    ): FloatArray {
        val a = Math.toRadians(degrees.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val out = FloatArray(8)
        val xs = floatArrayOf(left, right, left, right)
        val ys = floatArrayOf(top, top, bottom, bottom)
        for (i in 0..3) {
            out[i * 2] = cx + xs[i] * c - ys[i] * s
            out[i * 2 + 1] = cy + xs[i] * s + ys[i] * c
        }
        return out
    }

    /**
     * Converts a point of the upright picture (fractions, y downwards) to the stored video
     * frame's texture coordinates (y upwards), before the decoder's own transform.
     */
    fun toStored(u: Float, v: Float, rotation: Int): Pair<Float, Float> {
        val x = u - 0.5f
        val y = 0.5f - v
        return when (Math.floorMod(rotation, 360)) {
            90 -> (0.5f - y) to (0.5f + x)
            180 -> (0.5f - x) to (0.5f - y)
            270 -> (0.5f + y) to (0.5f - x)
            else -> (0.5f + x) to (0.5f + y)
        }
    }
}
