package com.mediastudio.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

enum class GradientType(val label: String) {
    LINEAR("Linear"), RADIAL("Radial"), ANGULAR("Angular"), MIRRORED("Mirrored"),
}

data class GradientStop(val position: Float, val color: Int)

/** Where a linear gradient starts and ends for a box: two points on the box's own centre line. */
data class GradientAxis(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

/** A gradient's colours ready for a shader: [colors] at [positions], with opacity and intensity applied. */
class ResolvedStops(val colors: IntArray, val positions: FloatArray)

/**
 * A multi-stop gradient shared by every tool that can fill with one. It knows nothing about screens, so the
 * editors, the renderers and the saved-colour store all use the same description.
 *
 * - [angle] is in degrees: 0 runs left to right, 90 top to bottom. Angular gradients start at this angle.
 * - [opacity] scales the alpha of every stop, 0 to 1.
 * - [intensity] is how much of the range the blend uses, 0.1 to 1: at 1 the colours blend across the whole
 *   shape, lower values keep the end colours solid for longer and make the change in the middle tighter.
 */
data class ColorGradient(
    val type: GradientType = GradientType.LINEAR,
    val stops: List<GradientStop> = listOf(GradientStop(0f, WHITE), GradientStop(1f, BLACK)),
    val angle: Float = 90f,
    val opacity: Float = 1f,
    val intensity: Float = 1f,
) {
    init {
        require(stops.size >= 2) { "A gradient needs at least two colours" }
    }

    /** Stops in order along the gradient. */
    val ordered: List<GradientStop> get() = stops.sortedBy { it.position }

    /** The colour at [t], 0 to 1, along the gradient before opacity and intensity are applied. */
    fun colorAt(t: Float): Int {
        val list = ordered
        val x = t.coerceIn(0f, 1f)
        if (x <= list.first().position) return list.first().color
        if (x >= list.last().position) return list.last().color
        for (i in 0 until list.lastIndex) {
            val a = list[i]
            val b = list[i + 1]
            if (x <= b.position) {
                val span = (b.position - a.position).coerceAtLeast(0.0001f)
                return mix(a.color, b.color, (x - a.position) / span)
            }
        }
        return list.last().color
    }

    /** Colours and positions for a shader, with [opacity] and [intensity] applied. */
    fun resolved(): ResolvedStops {
        val list = ordered
        val k = intensity.coerceIn(0.1f, 1f)
        val o = opacity.coerceIn(0f, 1f)
        val colors = IntArray(list.size) { i ->
            val c = list[i].color
            val a = ((c ushr 24) * o).roundToInt().coerceIn(0, 255)
            (a shl 24) or (c and 0xFFFFFF)
        }
        var last = 0f
        val positions = FloatArray(list.size) { i ->
            val p = (0.5f + (list[i].position.coerceIn(0f, 1f) - 0.5f) * k).coerceIn(0f, 1f)
            last = maxOf(last, p)
            last
        }
        return ResolvedStops(colors, positions)
    }

    /** The line a linear gradient follows across a [width] by [height] box centred on the origin. */
    fun axis(width: Float, height: Float): GradientAxis {
        val r = Math.toRadians(angle.toDouble())
        val dx = cos(r).toFloat()
        val dy = sin(r).toFloat()
        val half = (abs(width * dx) + abs(height * dy)) / 2
        return if (type == GradientType.MIRRORED) GradientAxis(0f, 0f, dx * half, dy * half)
        else GradientAxis(-dx * half, -dy * half, dx * half, dy * half)
    }

    /** Radius a radial gradient needs to reach the corners of a box. */
    fun radius(width: Float, height: Float) = (hypot(width, height) / 2).coerceAtLeast(1f)

    fun withStop(index: Int, change: (GradientStop) -> GradientStop): ColorGradient =
        copy(stops = stops.mapIndexed { i, s -> if (i == index) change(s) else s })

    fun recolour(index: Int, color: Int) = withStop(index) { it.copy(color = color) }

    fun moveStop(index: Int, position: Float) = withStop(index) { it.copy(position = position.coerceIn(0f, 1f)) }

    /** Adds a stop at [position] in the colour the gradient already has there. */
    fun addStop(position: Float): ColorGradient {
        val p = position.coerceIn(0f, 1f)
        return copy(stops = (stops + GradientStop(p, colorAt(p))))
    }

    fun removeStop(index: Int): ColorGradient =
        if (stops.size <= 2 || index !in stops.indices) this else copy(stops = stops.filterIndexed { i, _ -> i != index })

    fun reversed() = copy(stops = stops.map { it.copy(position = 1f - it.position) })

    /** One line of text that [decode] turns back into the same gradient, for storing with a project or a preference. */
    fun encode(): String =
        listOf(
            "g1", type.name, angle.toString(), opacity.toString(), intensity.toString(),
            stops.joinToString(",") { "${it.position}:${(it.color.toLong() and 0xFFFFFFFFL).toString(16)}" },
        ).joinToString(";")

    companion object {
        const val WHITE = -1
        const val BLACK = -16777216

        fun mix(a: Int, b: Int, t: Float): Int {
            fun ch(shift: Int) = (((a ushr shift) and 255) + ((((b ushr shift) and 255) - ((a ushr shift) and 255)) * t)).roundToInt().coerceIn(0, 255)
            return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }

        /** Reads what [encode] wrote; null for anything else, so old or damaged data is ignored. */
        fun decode(text: String?): ColorGradient? {
            if (text.isNullOrBlank()) return null
            val parts = text.split(';')
            if (parts.size != 6 || parts[0] != "g1") return null
            return try {
                val type = GradientType.valueOf(parts[1])
                val stops = parts[5].split(',').map {
                    val (p, c) = it.split(':')
                    GradientStop(p.toFloat(), c.toLong(16).toInt())
                }
                if (stops.size < 2) null
                else ColorGradient(type, stops, parts[2].toFloat(), parts[3].toFloat(), parts[4].toFloat())
            } catch (_: Exception) {
                null
            }
        }

        private fun two(type: GradientType, a: Long, b: Long, angle: Float = 90f) =
            ColorGradient(type, listOf(GradientStop(0f, a.toInt()), GradientStop(1f, b.toInt())), angle)

        private fun three(a: Long, b: Long, c: Long, angle: Float = 45f) = ColorGradient(
            GradientType.LINEAR, listOf(GradientStop(0f, a.toInt()), GradientStop(0.5f, b.toInt()), GradientStop(1f, c.toInt())), angle,
        )

        /** Ready-made gradients offered to everyone. */
        val PRESETS: List<ColorGradient> = listOf(
            two(GradientType.LINEAR, 0xFFFF512F, 0xFFF09819, 45f),
            two(GradientType.LINEAR, 0xFFFF5E7E, 0xFFFFC371, 45f),
            two(GradientType.LINEAR, 0xFFFDEB71, 0xFFF8D800, 90f),
            two(GradientType.LINEAR, 0xFF43E97B, 0xFF38F9D7, 45f),
            two(GradientType.LINEAR, 0xFF11998E, 0xFF38EF7D, 45f),
            two(GradientType.LINEAR, 0xFF2F7BFF, 0xFF45D5FF, 45f),
            two(GradientType.LINEAR, 0xFF5B3DF5, 0xFFA855F7, 45f),
            two(GradientType.LINEAR, 0xFFFF6AD5, 0xFF8B5CF6, 45f),
            two(GradientType.LINEAR, 0xFF0F2027, 0xFF2C5364, 90f),
            two(GradientType.LINEAR, 0xFF232526, 0xFF414345, 90f),
            two(GradientType.LINEAR, 0xFFFFFFFF, 0xFF000000, 90f),
            two(GradientType.LINEAR, 0xFFFFE259, 0xFFFFA751, 0f),
            three(0xFFFF3B5C, 0xFFFFC83D, 0xFF45D5FF),
            three(0xFF7BE05A, 0xFF45D5FF, 0xFFA855F7),
            three(0xFFFF6AD5, 0xFFFFF27A, 0xFF1FC8A9),
            three(0xFFFEE140, 0xFFFA709A, 0xFF5B3DF5),
            two(GradientType.RADIAL, 0xFFFFF27A, 0xFFFF3B5C),
            two(GradientType.RADIAL, 0xFFFFFFFF, 0xFF2F7BFF),
            two(GradientType.RADIAL, 0xFF45D5FF, 0xFF0B1B3A),
            two(GradientType.RADIAL, 0xFFFFB3C7, 0xFFA855F7),
            ColorGradient(
                GradientType.ANGULAR,
                listOf(GradientStop(0f, 0xFFFF3B5C.toInt()), GradientStop(0.33f, 0xFFFFC83D.toInt()), GradientStop(0.66f, 0xFF45D5FF.toInt()), GradientStop(1f, 0xFFFF3B5C.toInt())),
                0f,
            ),
            ColorGradient(
                GradientType.ANGULAR,
                listOf(GradientStop(0f, 0xFFFFFFFF.toInt()), GradientStop(0.5f, 0xFF8A8F9C.toInt()), GradientStop(1f, 0xFFFFFFFF.toInt())),
                0f,
            ),
            two(GradientType.MIRRORED, 0xFFFF6AD5, 0xFF45D5FF, 0f),
            two(GradientType.MIRRORED, 0xFFFFC83D, 0xFFFF3B5C, 90f),
        )
    }
}
