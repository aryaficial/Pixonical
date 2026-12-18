package com.mediastudio.video.visual

import com.mediastudio.image.draw.Ink
import com.mediastudio.image.draw.Painter
import com.mediastudio.image.draw.VPath
import com.mediastudio.image.draw.group
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class VisualStyle(val label: String, val group: String) {
    BARS("Bars", "Spectrum"), CAPSULES("Capsules", "Spectrum"), MIRROR_BARS("Mirror", "Spectrum"),
    LED("LED equalizer", "Spectrum"), AREA("Mountains", "Spectrum"),
    WAVE("Waveform", "Wave"), WAVE_FILL("Solid wave", "Wave"), WAVE_TRIO("Ribbons", "Wave"),
    CIRCLE("Circle", "Round"), RADIAL("Sunburst", "Round"), RINGS("Pulse rings", "Round"),
    BLOB("Liquid blob", "Round"), VINYL("Vinyl", "Round"),
    PARTICLES("Particles", "Scenes"), STARS("Warp stars", "Scenes"), CITY("Pixel city", "Scenes"),
    SUNSET("Synthwave", "Scenes"),
}

enum class VisualAspect(val label: String, val width: Int, val height: Int) {
    WIDE("16:9", 16, 9), STORY("9:16", 9, 16), SQUARE("1:1", 1, 1), PORTRAIT("4:5", 4, 5),
}

data class VisualConfig(
    val style: VisualStyle = VisualStyle.BARS,
    val color: Int = 0xFF6EA8FF.toInt(),
    val color2: Int = 0xFFA8E4FF.toInt(),
    val background: Int = 0xFF0D0F14.toInt(),
    val background2: Int? = 0xFF112447.toInt(),
    /** A picture behind the visual, and in the centre of round styles. */
    val image: String? = null,
    val imageBlur: Float = 0.3f,
    val imageDim: Float = 0.45f,
    /** Centre of the visual as fractions of the frame. */
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val size: Float = 1f,
    /** How strongly the picture reacts. */
    val strength: Float = 1f,
    val smoothing: Float = 0.5f,
    val title: String = "",
    val subtitle: String = "",
    val font: String = "poppins",
    val titleColor: Int = -1,
    val titleY: Float = 0.84f,
    val progressBar: Boolean = true,
    val aspect: VisualAspect = VisualAspect.WIDE,
) {
    /** Output pixel size whose shorter side is [shortSide]. */
    fun size(shortSide: Int): Pair<Int, Int> {
        val long = shortSide * max(aspect.width, aspect.height) / min(aspect.width, aspect.height) / 2 * 2
        return if (aspect.width >= aspect.height) long to shortSide else shortSide to long
    }
}

private fun mix(a: Int, b: Int, t: Float): Int {
    val k = t.coerceIn(0f, 1f)
    var out = 0
    for (shift in intArrayOf(0, 8, 16, 24)) {
        val x = (a ushr shift) and 255
        val y = (b ushr shift) and 255
        out = out or (((x + (y - x) * k).toInt() and 255) shl shift)
    }
    return out
}

private fun alpha(color: Int, a: Float) =
    (color and 0xFFFFFF) or (((color ushr 24) * a.coerceIn(0f, 1f)).toInt() shl 24)

/** A fixed pseudo random value for an item. */
private fun hash(i: Int, salt: Int = 0): Float {
    var h = i * 374761393 + salt * 668265263
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
}

/** Draws one frame of a visualiser. The preview and the exported video both use this. */
object Visuals {
    /**
     * @param drawBackground false when the caller has already drawn a picture background.
     * @param progress 0..1 through the file, for the progress bar.
     */
    fun draw(
        painter: Painter, config: VisualConfig, sound: SoundFrame, time: Float, progress: Float,
        width: Float, height: Float, drawBackground: Boolean = true,
    ) {
        if (drawBackground) background(painter, config, width, height)
        val unit = min(width, height) / 1000f
        // Round styles make room for a title underneath.
        val titled = config.style.group == "Round" && (config.title.isNotBlank() || config.subtitle.isNotBlank())
        val cx = width * config.x
        val cy = height * (config.y - if (titled) 0.09f else 0f)
        val s = Scene(
            painter, config, sound, time, unit * config.size * (if (titled) 0.76f else 1f), width, height, cx, cy,
            // Neighbouring bands are blended so that single notes do not leave holes.
            FloatArray(SoundAnalysis.BANDS) {
                val left = sound.bands[max(0, it - 1)]
                val right = sound.bands[min(SoundAnalysis.BANDS - 1, it + 1)]
                (max(sound.bands[it], (left + right) * 0.4f) * config.strength).coerceIn(0f, 1f)
            },
        )
        when (config.style) {
            VisualStyle.BARS -> s.bars(false)
            VisualStyle.CAPSULES -> s.bars(true)
            VisualStyle.MIRROR_BARS -> s.mirror()
            VisualStyle.LED -> s.led()
            VisualStyle.AREA -> s.area()
            VisualStyle.WAVE -> s.wave()
            VisualStyle.WAVE_FILL -> s.filledWave()
            VisualStyle.WAVE_TRIO -> s.ribbons()
            VisualStyle.CIRCLE -> s.circle()
            VisualStyle.RADIAL -> s.radial()
            VisualStyle.RINGS -> s.rings()
            VisualStyle.BLOB -> s.blob()
            VisualStyle.VINYL -> s.vinyl()
            VisualStyle.PARTICLES -> s.particles()
            VisualStyle.STARS -> s.stars()
            VisualStyle.CITY -> s.city()
            VisualStyle.SUNSET -> s.sunset()
        }
        titles(painter, config, width, height, unit)
        if (config.progressBar) {
            val h = max(2f, 7 * unit)
            painter.fill(VPath().rect(0f, height - h, width, h), Ink.Solid(alpha(config.titleColor, 0.18f)))
            painter.fill(
                VPath().rect(0f, height - h, width * progress.coerceIn(0f, 1f), h),
                Ink.Linear(0f, 0f, width, 0f, intArrayOf(config.color, config.color2)),
            )
        }
    }

    fun background(painter: Painter, config: VisualConfig, width: Float, height: Float) {
        val second = config.background2
        val ink = if (second == null) Ink.Solid(config.background)
        else Ink.Linear(0f, 0f, width * 0.35f, height, intArrayOf(config.background, second))
        painter.fill(VPath().rect(0f, 0f, width, height), ink)
    }

    private fun titles(painter: Painter, config: VisualConfig, width: Float, height: Float, unit: Float) {
        if (config.title.isBlank() && config.subtitle.isBlank()) return
        // Long titles shrink to stay inside the frame.
        fun fit(text: String, size: Float) = min(size, width * 0.9f / (max(1, text.length) * 0.6f))
        var y = height * config.titleY
        val shadow = Ink.Solid(0x66000000)
        if (config.title.isNotBlank()) {
            val size = fit(config.title, 62 * unit)
            painter.text(config.title, width / 2, y + 3 * unit, size, shadow, config.font)
            painter.text(config.title, width / 2, y, size, Ink.Solid(config.titleColor), config.font)
            y += 58 * unit
        }
        if (config.subtitle.isNotBlank()) {
            val size = fit(config.subtitle, 36 * unit)
            painter.text(config.subtitle, width / 2, y + 2 * unit, size, shadow, config.font)
            painter.text(config.subtitle, width / 2, y, size, Ink.Solid(alpha(config.titleColor, 0.75f)), config.font)
        }
    }
}

private class Scene(
    val p: Painter,
    val config: VisualConfig,
    val sound: SoundFrame,
    val time: Float,
    /** One thousandth of the shorter side, times the chosen size. */
    val u: Float,
    val width: Float,
    val height: Float,
    val cx: Float,
    val cy: Float,
    val bands: FloatArray,
) {
    private val a = config.color
    private val b = config.color2
    private val level = (sound.level * config.strength).coerceIn(0f, 1f)
    private val bass = (sound.bass * config.strength).coerceIn(0f, 1f)

    /** Width of linear styles. */
    private val span = min(width * 0.9f, 900 * u * max(1f, width / height * 0.9f))

    private fun solid(color: Int) = Ink.Solid(color)

    /** Band value at 0..1 along the spectrum. */
    private fun at(x: Float): Float {
        val f = x.coerceIn(0f, 1f) * (bands.size - 1)
        val i = floor(f).toInt()
        val j = min(bands.size - 1, i + 1)
        return bands[i] + (bands[j] - bands[i]) * (f - i)
    }

    fun bars(rounded: Boolean) {
        val n = if (rounded) 32 else 48
        val step = span / n
        val left = cx - span / 2
        val tall = 420 * u
        val base = cy + tall / 2
        val ink = Ink.Linear(0f, base - tall, 0f, base, intArrayOf(b, a))
        for (i in 0 until n) {
            val h = max(step * 0.3f, at(i / (n - 1f)) * tall)
            val x = left + i * step + step * 0.18f
            val w = step * 0.64f
            if (rounded) p.fill(VPath().roundRect(x, cy - h / 2, w, max(w, h), w / 2),
                Ink.Linear(left, 0f, left + span, 0f, intArrayOf(a, b)))
            else p.fill(VPath().rect(x, base - h, w, h), ink)
        }
    }

    fun mirror() {
        val n = 56
        val step = span / n
        val left = cx - span / 2
        for (i in 0 until n) {
            // Low notes in the middle, spreading both ways.
            val d = abs(i - (n - 1) / 2f) / ((n - 1) / 2f)
            val h = max(4 * u, at(d * 0.85f) * 230 * u)
            val x = left + i * step + step * 0.22f
            val w = step * 0.56f
            p.fill(VPath().roundRect(x, cy - h, w, h, w / 2), solid(mix(a, b, d)))
            p.fill(VPath().roundRect(x, cy + 6 * u, w, h * 0.55f, w / 2), solid(alpha(mix(a, b, d), 0.35f)))
        }
    }

    fun led() {
        val columns = 24
        val rows = 18
        val step = span / columns
        val cell = min(step * 0.78f, 460 * u / rows * 0.78f)
        val rowStep = 460 * u / rows
        val left = cx - span / 2
        val bottom = cy + 230 * u
        for (c in 0 until columns) {
            val value = at(c / (columns - 1f))
            val lit = (value * rows).toInt()
            for (r in 0 until rows) {
                val color = mix(a, b, r / (rows - 1f))
                val shown = if (r < lit) color else alpha(color, 0.1f)
                p.fill(VPath().rect(left + c * step + step * 0.11f, bottom - (r + 1) * rowStep, step * 0.78f, cell), solid(shown))
            }
        }
    }

    private fun smooth(path: VPath, xs: FloatArray, ys: FloatArray) {
        for (i in 1 until xs.size - 1) path.quadTo(xs[i], ys[i], (xs[i] + xs[i + 1]) / 2, (ys[i] + ys[i + 1]) / 2)
        path.lineTo(xs.last(), ys.last())
    }

    fun area() {
        val base = cy + 250 * u
        for (layer in 2 downTo 0) {
            val n = 40
            val xs = FloatArray(n) { width * it / (n - 1f) }
            val ys = FloatArray(n) {
                val x = it / (n - 1f)
                val v = at(if (layer == 1) 1f - x else if (layer == 2) (x + 0.33f) % 1f else x)
                base - v * (480 - layer * 70) * u * (0.8f + 0.2f * sin(x * 9f + layer * 2 + time))
            }
            val path = VPath().moveTo(0f, height).lineTo(xs[0], ys[0])
            smooth(path, xs, ys)
            path.lineTo(width, height).close()
            val color = mix(a, b, layer / 2f)
            p.fill(path, Ink.Linear(0f, base - 400 * u, 0f, height, intArrayOf(alpha(color, 0.85f), alpha(color, 0.15f))))
        }
    }

    private fun waveAt(x: Float): Float {
        val w = sound.wave
        val f = x.coerceIn(0f, 1f) * (w.size - 1)
        val i = floor(f).toInt()
        val j = min(w.size - 1, i + 1)
        return ((w[i] + (w[j] - w[i]) * (f - i)) * config.strength).coerceIn(-1f, 1f)
    }

    private fun wavePath(n: Int, amplitude: Float, shift: Float = 0f): VPath {
        val left = cx - span / 2
        val xs = FloatArray(n) { left + span * it / (n - 1f) }
        val ys = FloatArray(n) {
            val x = it / (n - 1f)
            val taper = sin(x * PI.toFloat())
            cy + waveAt((x + shift) % 1f) * amplitude * (0.35f + 0.65f * taper)
        }
        val path = VPath().moveTo(xs[0], ys[0])
        smooth(path, xs, ys)
        return path
    }

    fun wave() {
        val path = wavePath(SoundAnalysis.WAVE, 260 * u)
        val ink = Ink.Linear(cx - span / 2, 0f, cx + span / 2, 0f, intArrayOf(a, b))
        p.stroke(path, solid(alpha(a, 0.18f)), 30 * u)
        p.stroke(path, solid(alpha(a, 0.3f)), 16 * u)
        p.stroke(path, ink, 7 * u)
    }

    fun filledWave() {
        val n = 90
        val left = cx - span / 2
        val xs = FloatArray(n) { left + span * it / (n - 1f) }
        val h = FloatArray(n) {
            val x = it / (n - 1f)
            val d = abs(x - 0.5f) * 2
            (at(d * 0.8f) * 0.75f + abs(waveAt(x)) * 0.35f) * 240 * u * (1f - d * d * 0.8f) + 3 * u
        }
        val path = VPath().moveTo(xs[0], cy - h[0])
        smooth(path, xs, FloatArray(n) { cy - h[it] })
        for (i in n - 1 downTo 0) path.lineTo(xs[i], cy + h[i])
        path.close()
        p.fill(path, Ink.Linear(left, 0f, left + span, 0f, intArrayOf(a, b, a)))
    }

    fun ribbons() {
        for (k in 0 until 5) {
            val t = k / 4f
            val n = 60
            val left = cx - span / 2
            val xs = FloatArray(n) { left + span * it / (n - 1f) }
            val ys = FloatArray(n) {
                val x = it / (n - 1f)
                val taper = sin(x * PI.toFloat())
                val swell = 40 * u + (at(t * 0.6f) * 170 * u)
                cy + sin(x * (6f + k * 1.4f) + time * (1.2f + k * 0.35f) + k) * swell * taper * taper +
                    waveAt(x) * 60 * u * taper
            }
            val path = VPath().moveTo(xs[0], ys[0])
            smooth(path, xs, ys)
            p.stroke(path, solid(alpha(mix(a, b, t), 0.85f - abs(t - 0.5f) * 0.6f)), (3 + (1 - abs(t - 0.5f) * 2) * 5) * u)
        }
    }

    private fun disc(radius: Float) {
        p.group {
            clip(VPath().circle(cx, cy, radius))
            if (config.image != null) picture(cx - radius, cy - radius, radius * 2, radius * 2)
            else fill(VPath().circle(cx, cy, radius), Ink.Linear(cx - radius, cy - radius, cx + radius, cy + radius, intArrayOf(b, a)))
        }
    }

    fun circle() {
        val radius = 220 * u * (1f + bass * 0.07f)
        val n = 96
        for (i in 0 until n) {
            // Both halves show the same bands, so the ring has no seam.
            val t = i / (n / 2f)
            val v = at((if (t <= 1f) t else 2f - t) * 0.8f)
            val angle = i * 2 * PI.toFloat() / n + PI.toFloat() / 2
            val inner = radius + 14 * u
            val outer = inner + 6 * u + v * 170 * u
            p.stroke(
                VPath().moveTo(cx + cos(angle) * inner, cy + sin(angle) * inner)
                    .lineTo(cx + cos(angle) * outer, cy + sin(angle) * outer),
                solid(mix(a, b, if (t <= 1f) t else 2f - t)), 8 * u,
            )
        }
        disc(radius)
        p.stroke(VPath().circle(cx, cy, radius), solid(alpha(-1, 0.7f)), 4 * u)
    }

    fun radial() {
        val n = 72
        val inner = 130 * u * (1f + bass * 0.2f)
        for (i in 0 until n) {
            val v = at((i * 7 % n) / n.toFloat() * 0.85f)
            val angle = i * 2 * PI.toFloat() / n + time * 0.12f
            val half = PI.toFloat() / n * 0.7f
            val outer = inner + 20 * u + v * 330 * u
            val path = VPath().moveTo(cx + cos(angle) * inner, cy + sin(angle) * inner)
                .lineTo(cx + cos(angle - half) * outer, cy + sin(angle - half) * outer)
                .lineTo(cx + cos(angle + half) * outer, cy + sin(angle + half) * outer).close()
            p.fill(path, Ink.Radial(cx, cy, inner + 350 * u, intArrayOf(a, a, b)))
        }
        p.fill(VPath().circle(cx, cy, inner * 0.72f), solid(alpha(b, 0.9f)))
        p.fill(VPath().circle(cx, cy, inner * 0.5f * (0.7f + level * 0.5f)), solid(-1))
    }

    fun rings() {
        for (i in 0 until 9) {
            val phase = ((sound.drive * 0.45f + i / 9f) % 1f)
            val radius = 70 * u + phase * 460 * u
            val v = at(i / 12f)
            p.stroke(
                VPath().circle(cx, cy, radius * (1f + v * 0.06f)),
                solid(alpha(mix(a, b, phase), (1f - phase) * (0.35f + v * 0.65f))), (3 + v * 20) * u * (1f - phase * 0.5f),
            )
        }
        val core = 95 * u * (1f + bass * 0.35f)
        p.fill(VPath().circle(cx, cy, core * 1.5f), Ink.Radial(cx, cy, core * 1.5f, intArrayOf(alpha(a, 0.6f), alpha(a, 0f))))
        disc(core)
    }

    fun blob() {
        fun shape(scale: Float, spin: Float): VPath {
            val n = 48
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            for (i in 0 until n) {
                val angle = i * 2 * PI.toFloat() / n
                val wobble = sin(angle * 3 + time * 1.7f + spin) * at(0.08f) +
                    sin(angle * 5 - time * 2.3f + spin * 2) * at(0.3f) * 0.7f +
                    sin(angle * 8 + time * 3.1f) * at(0.6f) * 0.35f
                val r = (230 + wobble * 80 + bass * 40) * u * scale
                xs[i] = cx + cos(angle) * r
                ys[i] = cy + sin(angle) * r
            }
            val path = VPath().moveTo((xs[n - 1] + xs[0]) / 2, (ys[n - 1] + ys[0]) / 2)
            for (i in 0 until n) {
                val j = (i + 1) % n
                path.quadTo(xs[i], ys[i], (xs[i] + xs[j]) / 2, (ys[i] + ys[j]) / 2)
            }
            return path.close()
        }
        p.fill(shape(1.22f, 2f), solid(alpha(b, 0.22f)))
        p.fill(shape(1.1f, 4f), solid(alpha(mix(a, b, 0.5f), 0.4f)))
        p.fill(shape(0.95f, 0f), Ink.Linear(cx - 250 * u, cy - 250 * u, cx + 250 * u, cy + 250 * u, intArrayOf(a, b)))
        p.fill(VPath().oval(cx - 75 * u, cy - 100 * u, 62 * u, 34 * u), solid(alpha(-1, 0.28f)))
    }

    fun vinyl() {
        val radius = 310 * u
        // A ring that follows the loudness.
        p.stroke(VPath().circle(cx, cy, radius + 22 * u + level * 26 * u), solid(alpha(a, 0.35f)), 8 * u)
        p.stroke(VPath().circle(cx, cy, radius + 62 * u + bass * 40 * u), solid(alpha(b, 0.2f)), 4 * u)
        p.fill(VPath().circle(cx, cy, radius), solid(0xFF111116.toInt()))
        var r = radius * 0.94f
        while (r > radius * 0.55f) {
            p.stroke(VPath().circle(cx, cy, r), solid(0x16FFFFFF), 1.5f * u)
            r -= 12 * u
        }
        p.group {
            translate(cx, cy)
            rotate(time * 60f)
            translate(-cx, -cy)
            disc(radius * 0.52f)
            // A mark that shows the turning.
            fill(VPath().circle(cx, cy - radius * 0.76f, 7 * u), solid(alpha(-1, 0.55f)))
        }
        // Fixed reflections make the disc look glossy.
        for (side in intArrayOf(-1, 1)) {
            val path = VPath().moveTo(cx, cy)
                .lineTo(cx + side * radius * 0.78f, cy - side * radius * 0.56f)
                .quadTo(cx + side * radius * 1.06f, cy - side * radius * 0.2f, cx + side * radius * 0.95f, cy + side * radius * 0.06f)
                .close()
            p.group {
                clip(VPath().circle(cx, cy, radius))
                fill(path, solid(0x12FFFFFF))
            }
        }
        p.fill(VPath().circle(cx, cy, 11 * u), solid(config.background))
    }

    fun particles() {
        val unit = min(width, height) / 1000f
        for (i in 0 until 150) {
            val speed = 0.03f + hash(i, 1) * 0.09f
            // Rising dots that hurry when the music is loud.
            val travel = (hash(i, 2) + time * speed * 0.4f + sound.drive * speed) % 1f
            val x = width * ((hash(i, 3) + sin(time * (0.3f + hash(i, 4)) + i) * 0.025f + 1f) % 1f)
            val y = height * (1.05f - travel * 1.1f)
            val v = bands[(hash(i, 5) * 40).toInt()]
            val r = (2.5f + hash(i, 6) * 7f) * unit * config.size * (0.6f + v * 1.6f)
            val color = mix(a, b, hash(i, 7))
            val fade = sin(travel * PI.toFloat())
            p.fill(VPath().circle(x, y, r * 2.4f), solid(alpha(color, 0.14f * fade)))
            p.fill(VPath().circle(x, y, r), solid(alpha(color, fade * (0.45f + v * 0.55f))))
        }
        val core = 150 * u * (1f + bass * 0.3f)
        p.fill(VPath().circle(cx, cy, core * 2), Ink.Radial(cx, cy, core * 2, intArrayOf(alpha(a, 0.55f * level), alpha(a, 0f))))
        p.stroke(wavePath(100, 130 * u), solid(alpha(-1, 0.85f)), 5 * u)
    }

    fun stars() {
        val far = sqrt(width * width + height * height) / 2
        for (i in 0 until 220) {
            val angle = hash(i, 1) * 2 * PI.toFloat()
            val depth = (hash(i, 2) + time * 0.06f + sound.drive * 0.35f) % 1f
            val near = depth * depth
            val tail = max(0f, near - 0.015f - level * 0.09f * depth)
            val dx = cos(angle)
            val dy = sin(angle)
            p.stroke(
                VPath().moveTo(cx + dx * far * tail, cy + dy * far * tail).lineTo(cx + dx * far * near, cy + dy * far * near + 0.1f),
                solid(alpha(mix(-1, if (i % 2 == 0) a else b, 0.65f), min(1f, depth * 1.8f))),
                (1f + depth * 5f) * min(width, height) / 1000f,
            )
        }
        val r = 110 * u * (1f + bass * 0.4f)
        p.fill(VPath().circle(cx, cy, r * 2.2f), Ink.Radial(cx, cy, r * 2.2f, intArrayOf(alpha(a, 0.7f), alpha(a, 0f))))
        disc(r * 0.8f)
    }

    fun city() {
        val unit = min(width, height) / 1000f
        val block = 22 * unit
        // A blocky moon.
        val moon = 110 * unit * (1f + bass * 0.1f)
        var gy = -moon
        while (gy <= moon) {
            var gx = -moon
            while (gx <= moon) {
                if (gx * gx + gy * gy <= moon * moon) {
                    p.fill(VPath().rect(width * 0.78f + gx, height * 0.2f + gy, block * 0.94f, block * 0.94f), solid(b))
                }
                gx += block
            }
            gy += block
        }
        for (i in 0 until 60) {
            val twinkle = 0.3f + 0.7f * abs(sin(time * (0.5f + hash(i, 3)) + i))
            p.fill(VPath().rect(hash(i, 1) * width, hash(i, 2) * height * 0.5f, block * 0.25f, block * 0.25f), solid(alpha(-1, twinkle * 0.7f)))
        }
        val base = cy + 340 * u
        for (layer in 1 downTo 0) {
            val count = (width / (block * 5)).toInt() + 2
            for (c in 0 until count) {
                val w = block * 4
                val x = c * block * 5 - layer * block * 2.5f
                val v = at(((c * 11 + layer * 5) % count) / count.toFloat() * 0.75f)
                val tall = ((hash(c, layer) * 5 + 3 + v * (16 - layer * 4)).toInt()) * block * config.size + layer * block * 3
                val color = if (layer == 1) mix(config.background, a, 0.35f) else mix(config.background, a, 0.75f)
                p.fill(VPath().rect(x, base - tall, w, tall + height), solid(color))
                if (layer == 0) {
                    var wy = base - tall + block * 0.6f
                    var row = 0
                    while (wy < base - block) {
                        for (k in 0 until 3) {
                            val lit = hash(c * 31 + row, k) < 0.2f + v * 0.5f
                            p.fill(
                                VPath().rect(x + block * (0.45f + k * 1.2f), wy, block * 0.7f, block * 0.7f),
                                solid(if (lit) mix(b, -1, 0.4f) else alpha(0xFF000000.toInt(), 0.25f)),
                            )
                        }
                        wy += block * 1.5f
                        row++
                    }
                }
            }
        }
        p.fill(VPath().rect(0f, base, width, max(0f, height - base)), solid(mix(config.background, 0xFF000000.toInt(), 0.5f)))
    }

    fun sunset() {
        val unit = min(width, height) / 1000f
        val horizon = cy + 90 * u
        val r = 250 * u * (1f + bass * 0.05f)
        // The striped sun.
        var top = horizon - r * 1.55f
        val sunCentre = horizon - r * 0.55f
        val ink = Ink.Linear(0f, sunCentre - r, 0f, sunCentre + r, intArrayOf(b, a))
        var stripe = 0
        while (top < horizon) {
            val share = (top - (sunCentre - r)) / (horizon - (sunCentre - r))
            val gap = if (share > 0.4f) (share - 0.4f) * 26 * u else 0f
            val h = 24 * u
            p.group {
                clip(VPath().rect(0f, top, width, max(1f, min(h - gap, horizon - top))))
                fill(VPath().circle(cx, sunCentre, r), ink)
            }
            top += h
            stripe++
            if (stripe > 60) break
        }
        // Spectrum rising from the horizon on both sides.
        val n = 20
        for (i in 0 until n) {
            val v = at(i / (n - 1f) * 0.8f)
            val w = (width / 2 - r * 0.9f).coerceAtLeast(width * 0.12f) / n
            val h = 8 * unit + v * 260 * u
            for (side in intArrayOf(-1, 1)) {
                val x = cx + side * (r * 0.95f + i * w) - if (side < 0) w * 0.7f else 0f
                p.fill(VPath().rect(x, horizon - h, w * 0.7f, h), solid(alpha(mix(a, b, i / (n - 1f)), 0.85f)))
            }
        }
        p.fill(VPath().rect(0f, horizon, width, max(0f, height - horizon)), solid(mix(config.background, 0xFF000000.toInt(), 0.45f)))
        val line = solid(alpha(b, 0.75f))
        p.stroke(VPath().moveTo(0f, horizon).lineTo(width, horizon), line, 4 * unit)
        // A floor grid running towards the viewer.
        for (i in 0 until 12) {
            val d = ((i / 12f + time * 0.12f + sound.drive * 0.12f) % 1f)
            val y = horizon + d * d * (height - horizon)
            p.stroke(VPath().moveTo(0f, y).lineTo(width, y), solid(alpha(b, 0.2f + d * 0.6f)), (1f + d * 3f) * unit)
        }
        for (i in -9..9) {
            p.stroke(
                VPath().moveTo(cx + i * 22 * unit, horizon).lineTo(cx + i * 210 * unit, height),
                solid(alpha(b, 0.45f)), 2 * unit,
            )
        }
    }
}
