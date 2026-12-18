package com.mediastudio.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/** The kinds of sound effect, in the order they are shown. */
enum class EffectGroup(val label: String) {
    FUNNY("Funny"), MEME("Meme"), EMOTION("Emotional"), IMPACT("Impact"), MOVE("Transition"), MAGIC("Magic & UI"),
}

/** One sound effect of the library. */
data class SoundEffect(val id: String, val name: String, val group: EffectGroup)

/**
 * A library of short sound effects that are made by calculation, so there is nothing to download, nothing
 * to license and no file to carry around. Each one is generated the first time it is used. Voices are built the
 * way a throat makes them (a buzzing source shaped by resonances that move from vowel to vowel), horns and
 * strings from rich waves opened by a filter, impacts from noise and falling tones, and most are given a room.
 * The meme styles are original sounds in the spirit of well known ones, not copies of any recording.
 */
object SoundEffects {
    const val RATE = 44100

    private class Def(val effect: SoundEffect, val make: () -> FloatArray)

    private val defs: List<Def> by lazy { build() }

    val all: List<SoundEffect> by lazy { defs.map { it.effect } }

    fun of(id: String): SoundEffect? = all.firstOrNull { it.id == id }

    fun byGroup(group: EffectGroup) = all.filter { it.group == group }

    /** Mono 16 bit samples at [RATE]. */
    fun render(id: String): ShortArray {
        val def = defs.firstOrNull { it.effect.id == id } ?: throw IllegalArgumentException("No effect $id")
        return finish(def.make())
    }

    fun durationUs(id: String): Long = render(id).size * 1_000_000L / RATE

    /** The samples as a WAV file. */
    fun wav(samples: ShortArray): ByteArray {
        val data = samples.size * 2
        val out = java.io.ByteArrayOutputStream(44 + data)
        fun int(v: Int) { out.write(v and 255); out.write((v shr 8) and 255); out.write((v shr 16) and 255); out.write((v shr 24) and 255) }
        fun short(v: Int) { out.write(v and 255); out.write((v shr 8) and 255) }
        out.write("RIFF".toByteArray()); int(36 + data); out.write("WAVE".toByteArray())
        out.write("fmt ".toByteArray()); int(16); short(1); short(1); int(RATE); int(RATE * 2); short(2); short(16)
        out.write("data".toByteArray()); int(data)
        samples.forEach { short(it.toInt()) }
        return out.toByteArray()
    }

    // ------------------------------------------------------------ synthesis tools

    private enum class W { SINE, SAW, SQUARE, TRI }

    private fun n(seconds: Double) = max(1, (seconds * RATE).toInt())

    private fun hz(midi: Double) = 440.0 * 2.0.pow((midi - 69.0) / 12.0)

    private class Rng(private var s: Long) {
        fun next(): Float {
            s = s * 6364136223846793005L + 1442695040888963407L
            return ((s ushr 33).toInt() / 1073741824f) - 1f
        }
    }

    private fun noise(seconds: Double, seed: Long = 7): FloatArray {
        val r = Rng(seed)
        return FloatArray(n(seconds)) { r.next() }
    }

    private fun osc(
        w: W, seconds: Double, f0: Double, f1: Double = f0, vibHz: Double = 0.0, vib: Double = 0.0, duty: Double = 0.5,
    ): FloatArray {
        val len = n(seconds)
        val out = FloatArray(len)
        var phase = 0.0
        val ratio = f1 / f0
        for (i in 0 until len) {
            var f = f0 * ratio.pow(i.toDouble() / len)
            if (vib != 0.0) f *= 1.0 + vib * sin(2 * PI * vibHz * i / RATE)
            phase += f / RATE
            phase -= floor(phase)
            out[i] = when (w) {
                W.SINE -> sin(2 * PI * phase).toFloat()
                W.SAW -> (2 * phase - 1).toFloat()
                W.SQUARE -> if (phase < duty) 1f else -1f
                W.TRI -> (4 * abs(phase - 0.5) - 1).toFloat()
            }
        }
        return out
    }

    private fun sine(seconds: Double, f0: Double, f1: Double = f0, vibHz: Double = 0.0, vib: Double = 0.0) =
        osc(W.SINE, seconds, f0, f1, vibHz, vib)

    /** One pole filters. [mode] 0 low pass, 1 high pass, 2 band pass; the cut off glides from [f0] to [f1]. */
    private fun filter(x: FloatArray, mode: Int, f0: Double, f1: Double = f0): FloatArray {
        val out = FloatArray(x.size)
        var a = 0f
        var b = 0f
        val ratio = f1 / f0
        for (i in x.indices) {
            val fc = f0 * ratio.pow(i.toDouble() / x.size)
            val k = (1 - exp(-2 * PI * fc / RATE)).toFloat()
            a += k * (x[i] - a)
            when (mode) {
                0 -> out[i] = a
                1 -> out[i] = x[i] - a
                else -> {
                    val h = x[i] - a
                    b += k * (h - b)
                    out[i] = b * 2.5f
                }
            }
        }
        return out
    }

    /** Quick rise, then an exponential fall with time constant [decay]. */
    private fun env(x: FloatArray, attack: Double = 0.003, decay: Double = 0.0): FloatArray {
        val att = max(1, (attack * RATE).toInt())
        for (i in x.indices) {
            var g = min(1f, i / att.toFloat())
            if (decay > 0) g *= exp(-i / (decay * RATE)).toFloat()
            x[i] *= g
        }
        return x
    }

    /** Rises over [attack] seconds and falls over [release] seconds at the end. */
    private fun swell(x: FloatArray, attack: Double, release: Double): FloatArray {
        val a = max(1, (attack * RATE).toInt())
        val r = max(1, (release * RATE).toInt())
        for (i in x.indices) x[i] *= min(1f, min(i / a.toFloat(), (x.size - i) / r.toFloat()))
        return x
    }

    private fun gain(x: FloatArray, g: Float): FloatArray {
        for (i in x.indices) x[i] *= g
        return x
    }

    private fun ramp(x: FloatArray, from: Float, to: Float): FloatArray {
        for (i in x.indices) x[i] *= from + (to - from) * i / x.size
        return x
    }

    private fun tremolo(x: FloatArray, rate: Double, depth: Float): FloatArray {
        for (i in x.indices) x[i] *= 1f - depth + depth * (0.5f + 0.5f * sin(2 * PI * rate * i / RATE).toFloat())
        return x
    }

    private fun drive(x: FloatArray, amount: Float): FloatArray {
        for (i in x.indices) x[i] = tanh(x[i] * amount)
        return x
    }

    private fun plus(vararg parts: FloatArray): FloatArray {
        val out = FloatArray(parts.maxOf { it.size })
        parts.forEach { p -> for (i in p.indices) out[i] += p[i] }
        return out
    }

    /** Lays several sounds on one timeline, each starting at its own time in seconds. */
    private fun place(vararg parts: Pair<Double, FloatArray>): FloatArray {
        val out = FloatArray(parts.maxOf { n(it.first) + it.second.size })
        parts.forEach { (at, p) ->
            val start = n(at) - 1
            for (i in p.indices) out[start + i] += p[i]
        }
        return out
    }

    private fun echo(x: FloatArray, delay: Double, feedback: Float, times: Int): FloatArray {
        val d = n(delay)
        val out = FloatArray(x.size + d * times)
        for (t in 0..times) {
            val g = feedback.pow(t)
            for (i in x.indices) out[i + d * t] += x[i] * g
        }
        return out
    }

    private fun bell(f: Double, seconds: Double, decay: Double = 0.35): FloatArray {
        val ratios = doubleArrayOf(1.0, 2.76, 5.4, 8.93)
        val gains = floatArrayOf(1f, 0.5f, 0.28f, 0.12f)
        return plus(*Array(4) { k -> env(sine(seconds, f * ratios[k]), 0.001, decay / (1 + k * 0.7)).also { gain(it, gains[k]) } })
    }

    private fun pluck(f: Double, seconds: Double, decay: Double = 0.4): FloatArray =
        plus(*Array(6) { k -> env(sine(seconds, f * (k + 1)), 0.002, decay / (1 + k * 0.6)).also { gain(it, 1f / (k + 1)) } })

    private fun pad(f: Double, seconds: Double, attack: Double, release: Double): FloatArray {
        val a = osc(W.SAW, seconds, f * 0.997)
        val b = osc(W.SAW, seconds, f * 1.003)
        return swell(filter(plus(a, b), 0, f * 3.0), attack, release)
    }

    private fun kick(seconds: Double = 0.35, low: Double = 45.0) =
        env(drive(sine(seconds, 160.0, low), 1.6f), 0.001, seconds / 3)

    private fun snare(): FloatArray = plus(
        env(filter(noise(0.25, 3), 1, 1500.0), 0.001, 0.07), env(sine(0.25, 190.0, 140.0), 0.001, 0.05),
    )

    private fun thud(seconds: Double, f: Double): FloatArray =
        env(drive(plus(sine(seconds, f, f * 0.5), gain(filter(noise(seconds, 5), 0, 300.0), 0.5f)), 1.4f), 0.001, seconds / 4)

    /** Normalises, removes clicks at both ends and rounds to 16 bit. */
    private fun finish(x: FloatArray): ShortArray {
        val length = min(x.size, 6 * RATE)
        val edge = min(length / 2, (0.006 * RATE).toInt()).coerceAtLeast(1)
        val faded = FloatArray(length) { i ->
            var g = 1f
            if (i < edge) g *= i / edge.toFloat()
            if (length - 1 - i < edge) g *= (length - 1 - i) / edge.toFloat()
            x[i] * g
        }
        var peak = 0f
        for (v in faded) if (abs(v) > peak) peak = abs(v)
        val scale = if (peak > 0f) 0.85f / peak else 0f
        return ShortArray(length) { i -> (faded[i] * scale * 32767f).toInt().coerceIn(-32767, 32767).toShort() }
    }


    // ------------------------------------------------------------ voices, horns and rooms

    /** Piecewise linear value over 0..1 through the given (time, value) points. */
    private fun track(vararg p: Pair<Double, Double>): (Double) -> Double = { t ->
        var v = p.last().second
        if (t <= p.first().first) v = p.first().second
        else for (i in 1 until p.size) if (t <= p[i].first) {
            val (t0, v0) = p[i - 1]
            val (t1, v1) = p[i]
            v = v0 + (v1 - v0) * ((t - t0) / (t1 - t0).coerceAtLeast(1e-9))
            break
        }
        v
    }

    private fun tracks(vararg p: Pair<Double, DoubleArray>): (Double) -> DoubleArray = { t ->
        val k = p.first().second.size
        val out = DoubleArray(k)
        for (j in 0 until k) out[j] = track(*p.map { it.first to it.second[j] }.toTypedArray())(t)
        out
    }

    /** Shapes the loudness over 0..1 through (time, level) points. */
    private fun amp(x: FloatArray, vararg p: Pair<Double, Double>): FloatArray {
        val f = track(*p)
        for (i in x.indices) x[i] *= f(i / x.size.toDouble()).toFloat()
        return x
    }

    /** A two pole resonance, the way one cavity of the throat or a horn rings; both settings may glide. */
    private fun resonate(x: FloatArray, freq: (Int) -> Double, width: (Int) -> Double): FloatArray {
        val out = FloatArray(x.size)
        var y1 = 0.0
        var y2 = 0.0
        for (i in x.indices) {
            val r = exp(-PI * width(i) / RATE)
            val a1 = -2 * r * kotlin.math.cos(2 * PI * freq(i) / RATE)
            val a2 = r * r
            val y = (1 - r) * x[i] - a1 * y1 - a2 * y2
            y2 = y1
            y1 = y
            out[i] = y.toFloat()
        }
        return out
    }

    private val VOWEL_A = doubleArrayOf(730.0, 1090.0, 2440.0)
    private val VOWEL_UH = doubleArrayOf(640.0, 1190.0, 2390.0)
    private val VOWEL_O = doubleArrayOf(570.0, 840.0, 2410.0)
    private val VOWEL_U = doubleArrayOf(300.0, 870.0, 2240.0)
    private val VOWEL_I = doubleArrayOf(270.0, 2290.0, 3010.0)
    private val VOWEL_E = doubleArrayOf(530.0, 1840.0, 2480.0)

    /**
     * A voice: pulses of air at the pitch [f0] (hertz, over 0..1) shaped by three resonances [form] that move
     * with the vowel, plus a little breath, wobble and roughness.
     */
    private fun voice(
        seconds: Double, f0: (Double) -> Double, form: (Double) -> DoubleArray, breath: Double = 0.04,
        vibrato: Double = 0.0, vibHz: Double = 5.5, rough: Double = 0.01, seed: Long = 3,
    ): FloatArray {
        val len = n(seconds)
        val rng = Rng(seed)
        val source = FloatArray(len)
        var phase = 0.0
        var last = 0.0
        var wobble = 0.0
        for (i in 0 until len) {
            val t = i / len.toDouble()
            wobble += (rng.next() - wobble) * 0.002
            var f = f0(t) * (1 + rough * wobble * 8)
            if (vibrato != 0.0) f *= 1 + vibrato * sin(2 * PI * vibHz * i / RATE)
            phase += f / RATE
            phase -= floor(phase)
            // A pulse of the vocal folds: a slow opening and a quick snap shut; its slope carries the harmonics.
            val open = 0.62
            val g = if (phase < open) 0.5 * (1 - kotlin.math.cos(PI * phase / open)) else kotlin.math.cos(PI / 2 * (phase - open) / (1 - open))
            source[i] = (g - last).toFloat() * 14f + breath.toFloat() * rng.next()
            last = g
        }
        val widths = doubleArrayOf(90.0, 110.0, 170.0)
        val weights = floatArrayOf(1f, 0.7f, 0.35f)
        val parts = Array(3) { k ->
            gain(
                resonate(source, { i -> form(i / len.toDouble())[k] }, { widths[k] }),
                weights[k],
            )
        }
        return plus(*parts)
    }

    /** Breath or an 'h': noise through the same moving resonances. */
    private fun breathy(seconds: Double, form: (Double) -> DoubleArray, seed: Long = 11): FloatArray {
        val x = noise(seconds, seed)
        val len = x.size
        return plus(*Array(3) { k ->
            gain(resonate(x, { i -> form(i / len.toDouble())[k] }, { 260.0 + 160.0 * k }), floatArrayOf(1f, 0.8f, 0.5f)[k])
        })
    }

    /** Sound bounced round a room: four combs and two allpass filters, mixed with the dry sound. */
    private fun room(x: FloatArray, mix: Float, size: Double = 1.0, tail: Double = 0.8): FloatArray {
        val delays = doubleArrayOf(0.0297, 0.0371, 0.0411, 0.0437).map { n(it * size) }
        val out = FloatArray(x.size + n(tail * 2))
        val wet = FloatArray(out.size)
        for (d in delays) {
            val g = Math.pow(10.0, -3.0 * d / RATE / tail).toFloat()
            val buf = FloatArray(out.size)
            for (i in out.indices) {
                val inp = if (i < x.size) x[i] else 0f
                buf[i] = inp + (if (i >= d) buf[i - d] * g else 0f)
            }
            for (i in out.indices) wet[i] += buf[i] * 0.25f
        }
        for (d in intArrayOf(n(0.0050), n(0.0017))) {
            val buf = FloatArray(out.size)
            for (i in out.indices) {
                val prev = if (i >= d) buf[i - d] else 0f
                val before = if (i >= d) wet[i - d] else 0f
                buf[i] = -0.7f * wet[i] + before + 0.7f * prev
            }
            System.arraycopy(buf, 0, wet, 0, buf.size)
        }
        for (i in out.indices) out[i] = (if (i < x.size) x[i] else 0f) + wet[i] * mix * 1.6f
        return out
    }

    /** A bowed or blown note: a rich wave whose brightness opens with the sound, with a slow wobble. */
    private fun horn(
        f0: Double, f1: Double, seconds: Double, open: Double = 0.12, bright: Double = 3200.0, vibHz: Double = 5.0,
        vib: Double = 0.0, wave: W = W.SAW, detune: Double = 0.0,
    ): FloatArray {
        var x = osc(wave, seconds, f0, f1, vibHz, vib)
        if (detune != 0.0) x = plus(x, osc(wave, seconds, f0 * (1 + detune), f1 * (1 + detune), vibHz * 1.1, vib))
        val len = x.size
        val out = FloatArray(len)
        var a = 0f
        for (i in 0 until len) {
            val t = i / RATE.toDouble()
            val cut = f0 + (bright - f0) * (1 - exp(-t / open)) * exp(-t / (seconds * 1.6))
            val k = (1 - exp(-2 * PI * cut / RATE)).toFloat()
            a += k * (x[i] - a)
            out[i] = a
        }
        return out
    }

    /** A piano-like note: stretched harmonics that fade at different speeds, and the knock of the hammer. */
    private fun piano(f: Double, seconds: Double, decay: Double = 0.9): FloatArray {
        val parts = ArrayList<FloatArray>()
        for (k in 1..9) {
            val fk = f * k * (1 + 0.0004 * k * k)
            if (fk > 9000) break
            for (s in -1..1) {
                val d = if (s == 0) 1.0 else 1 + 0.0007 * s
                parts.add(gain(env(sine(seconds, fk * d), 0.002, decay / (1 + k * 0.45)), (1f / (k * 0.8f + 0.2f)) * (if (s == 0) 1f else 0.5f)))
            }
        }
        parts.add(gain(env(filter(noise(seconds, 9), 0, 1800.0), 0.001, 0.012), 0.5f))
        return plus(*parts.toTypedArray())
    }

    /** Playing a sound at a changing speed, forwards or back, as a hand moves a record. */
    private fun scratch(x: FloatArray, speed: (Double) -> Double, seconds: Double): FloatArray {
        val len = n(seconds)
        val out = FloatArray(len)
        var pos = 0.0
        for (i in 0 until len) {
            val v = speed(i / len.toDouble())
            pos += v
            var p = pos % x.size
            if (p < 0) p += x.size
            val i0 = p.toInt()
            val fr = (p - i0).toFloat()
            out[i] = (x[i0] * (1 - fr) + x[(i0 + 1) % x.size] * fr) * min(1f, (abs(v) * 1.2).toFloat())
        }
        return out
    }

    // ------------------------------------------------------------ the library

    private fun build(): List<Def> {
        val list = ArrayList<Def>()
        fun fx(id: String, name: String, group: EffectGroup, make: () -> FloatArray) {
            list.add(Def(SoundEffect(id, name, group), make))
        }
        val F = EffectGroup.FUNNY
        val M = EffectGroup.MEME
        val E = EffectGroup.EMOTION
        val I = EffectGroup.IMPACT
        val T = EffectGroup.MOVE
        val G = EffectGroup.MAGIC

        // ---- Meme
        fx("vine_boom", "Boom", M) {
            val body = env(drive(sine(1.1, 150.0, 38.0), 2.2f), 0.001, 0.32)
            val sub = env(sine(1.4, 52.0, 40.0), 0.002, 0.45)
            val click = env(filter(noise(0.05, 4), 0, 3000.0), 0.0005, 0.006)
            room(plus(body, gain(sub, 0.8f), gain(click, 0.6f)), 0.35f, 1.4, 1.1)
        }
        fx("sad_trombone", "Sad trombone", M) {
            fun note(f0: Double, f1: Double, d: Double, wob: Double = 0.0): FloatArray {
                val t = horn(f0, f1, d, open = 0.09, bright = 2600.0, vibHz = 5.2, vib = wob, detune = 0.004)
                val wah = resonate(t, { i -> 520.0 + 700.0 * kotlin.math.sin(PI * min(1.0, i / (d * RATE * 0.7))) }, { 220.0 })
                return amp(plus(gain(t, 0.5f), gain(wah, 2.6f)), 0.0 to 0.0, 0.06 to 1.0, 0.75 to 0.85, 1.0 to 0.0)
            }
            room(
                place(
                    0.0 to note(233.1, 233.1, 0.5), 0.55 to note(220.0, 220.0, 0.5), 1.1 to note(207.7, 207.7, 0.5),
                    1.65 to note(196.0, 174.6, 1.35, 0.018),
                ), 0.18f, 0.8, 0.5,
            )
        }
        fx("airhorn", "Air horn", M) {
            fun blast(d: Double, drop: Double = 1.0): FloatArray {
                val chord = doubleArrayOf(466.2, 587.3, 698.5, 932.3)
                val voices = chord.map { f ->
                    plus(horn(f * 1.04, f, d, 0.02, 5200.0, wave = W.SQUARE, detune = 0.006), horn(f * 1.02, f * drop, d, 0.02, 4200.0, detune = -0.005))
                }
                return amp(drive(plus(*voices.toTypedArray()), 1.8f), 0.0 to 0.0, 0.03 to 1.0, 0.85 to 0.95, 1.0 to 0.0)
            }
            room(place(0.0 to blast(0.34), 0.42 to blast(0.34), 0.84 to blast(1.0, 0.985)), 0.22f, 0.7, 0.6)
        }
        fx("record_scratch", "Record scratch", M) {
            val chord = drive(plus(osc(W.SAW, 0.4, 196.0), osc(W.SAW, 0.4, 294.0), osc(W.SAW, 0.4, 392.0)), 1.2f)
            val speed = track(
                0.0 to 1.0, 0.1 to 1.0, 0.2 to -2.4, 0.32 to 2.2, 0.42 to -1.3, 0.55 to 0.7, 0.7 to 0.25, 1.0 to 0.0,
            )
            val sc = scratch(filter(chord, 0, 4800.0), speed, 0.85)
            val grit = env(filter(noise(0.85, 12), 1, 2500.0), 0.002, 0.3)
            plus(sc, gain(grit, 0.12f))
        }
        fx("bruh", "Bruh", M) {
            val v = voice(
                0.8, track(0.0 to 120.0, 0.2 to 128.0, 1.0 to 88.0),
                tracks(0.0 to doubleArrayOf(380.0, 1250.0, 1550.0), 0.25 to VOWEL_UH, 0.7 to doubleArrayOf(560.0, 1040.0, 2300.0), 1.0 to doubleArrayOf(500.0, 980.0, 2250.0)),
                breath = 0.07, rough = 0.03, seed = 21,
            )
            val b = env(filter(noise(0.03, 3), 0, 900.0), 0.0005, 0.008)
            room(plus(amp(drive(v, 1.5f), 0.0 to 0.0, 0.05 to 1.0, 0.75 to 0.8, 1.0 to 0.0), gain(b, 0.9f)), 0.08f, 0.5, 0.3)
        }
        fx("wow", "Wow", M) {
            val v = voice(
                0.95, track(0.0 to 150.0, 0.2 to 175.0, 0.45 to 235.0, 0.75 to 190.0, 1.0 to 135.0),
                tracks(0.0 to doubleArrayOf(290.0, 700.0, 2200.0), 0.18 to VOWEL_A, 0.6 to doubleArrayOf(680.0, 1050.0, 2400.0), 1.0 to doubleArrayOf(380.0, 820.0, 2300.0)),
                breath = 0.03, vibrato = 0.012, rough = 0.012, seed = 5,
            )
            room(amp(v, 0.0 to 0.0, 0.08 to 1.0, 0.7 to 0.9, 1.0 to 0.0), 0.1f, 0.6, 0.35)
        }
        fx("oof", "Oof", M) {
            val v = voice(
                0.34, track(0.0 to 205.0, 0.35 to 150.0, 1.0 to 105.0),
                tracks(0.0 to doubleArrayOf(330.0, 1000.0, 2300.0), 1.0 to doubleArrayOf(470.0, 940.0, 2400.0)),
                breath = 0.05, rough = 0.02, seed = 8,
            )
            val f = amp(filter(noise(0.14, 6), 1, 2200.0), 0.0 to 0.0, 0.2 to 1.0, 1.0 to 0.0)
            drive(place(0.0 to amp(v, 0.0 to 0.0, 0.05 to 1.0, 0.8 to 0.9, 1.0 to 0.0), 0.27 to gain(f, 0.35f)), 1.4f)
        }
        fx("dun_dun_dun", "Dun dun dun", M) {
            fun hit(f: Double, d: Double): FloatArray {
                val brass = plus(horn(f, f, d, 0.015, 2400.0, detune = 0.004), horn(f * 1.5, f * 1.5, d, 0.015, 2000.0, detune = -0.004), horn(f * 2, f * 2, d, 0.015, 1800.0))
                val timp = env(sine(d, f * 0.5, f * 0.46), 0.002, 0.3)
                return amp(plus(gain(brass, 0.6f), gain(timp, 1.2f)), 0.0 to 0.0, 0.02 to 1.0, 0.4 to 0.7, 1.0 to 0.0)
            }
            room(place(0.0 to hit(98.0, 0.7), 0.6 to hit(98.0, 0.7), 1.2 to hit(87.3, 1.7)), 0.3f, 1.3, 1.2)
        }
        fx("crickets", "Crickets", M) {
            fun chirp(f: Double): FloatArray {
                val pulses = (0 until 4).map { k ->
                    (k * 0.035) to env(sine(0.03, f, f * 1.01), 0.004, 0.012)
                }
                return place(*pulses.toTypedArray())
            }
            val a = place(*(0 until 5).map { (it * 0.55) to chirp(4300.0) }.toTypedArray())
            val b = place(*(0 until 5).map { (0.2 + it * 0.6) to gain(chirp(4700.0), 0.6f) }.toTypedArray())
            plus(a, b, gain(filter(noise(3.0, 2), 0, 700.0), 0.01f))
        }
        fx("rimshot", "Ba dum tss", M) {
            fun tom(f: Double) = env(plus(sine(0.3, f * 1.5, f), gain(filter(noise(0.3, 5), 0, 1400.0), 0.3f)), 0.001, 0.09)
            val crash = env(plus(filter(noise(1.4, 9), 1, 5000.0), gain(plus(snare(), FloatArray(61740)), 0.6f)), 0.001, 0.45)
            room(place(0.0 to tom(200.0), 0.2 to tom(150.0), 0.55 to gain(crash, 0.8f)), 0.12f, 0.6, 0.4)
        }
        fx("censor", "Censor beep", M) { amp(drive(sine(0.9, 1000.0), 1.3f), 0.0 to 0.0, 0.01 to 1.0, 0.98 to 1.0, 1.0 to 0.0) }
        fx("error", "Error", M) {
            fun buzz(f: Double) = amp(filter(plus(osc(W.SQUARE, 0.22, f), osc(W.SQUARE, 0.22, f * 1.5)), 0, 2400.0), 0.0 to 0.0, 0.05 to 1.0, 0.9 to 1.0, 1.0 to 0.0)
            room(place(0.0 to buzz(233.0), 0.28 to buzz(175.0)), 0.1f, 0.5, 0.3)
        }
        fx("ta_da", "Ta-da", M) {
            val a = horn(392.0, 392.0, 0.22, 0.02, 3000.0, detune = 0.004)
            val b = plus(horn(523.3, 523.3, 1.1, 0.02, 3600.0, vibHz = 5.5, vib = 0.004, detune = 0.004), horn(659.3, 659.3, 1.1, 0.02, 3200.0, detune = -0.003), horn(784.0, 784.0, 1.1, 0.02, 3000.0))
            room(place(0.0 to amp(a, 0.0 to 0.0, 0.05 to 1.0, 1.0 to 0.0), 0.24 to amp(gain(b, 0.6f), 0.0 to 0.0, 0.03 to 1.0, 0.5 to 0.8, 1.0 to 0.0)), 0.2f, 1.0, 0.8)
        }
        fx("cash", "Cash register", M) {
            val thunk = env(plus(sine(0.15, 180.0, 90.0), gain(filter(noise(0.15, 3), 0, 900.0), 0.5f)), 0.001, 0.04)
            val ring = plus(bell(2637.0, 1.3, 0.5), gain(bell(3520.0, 1.3, 0.4), 0.7f))
            val slide = env(filter(noise(0.18, 6), 2, 4000.0), 0.01, 0.06)
            room(place(0.0 to thunk, 0.0 to gain(slide, 0.35f), 0.07 to gain(ring, 0.7f)), 0.12f, 0.6, 0.5)
        }

        // ---- Funny
        fx("uh_oh", "Uh oh", F) {
            val a = amp(voice(0.24, track(0.0 to 190.0, 1.0 to 205.0), tracks(0.0 to VOWEL_UH, 1.0 to VOWEL_UH), seed = 14), 0.0 to 0.0, 0.1 to 1.0, 0.8 to 0.9, 1.0 to 0.0)
            val b = amp(voice(0.5, track(0.0 to 150.0, 0.5 to 135.0, 1.0 to 100.0), tracks(0.0 to VOWEL_O, 0.6 to VOWEL_O, 1.0 to VOWEL_U), seed = 15, vibrato = 0.01), 0.0 to 0.0, 0.08 to 1.0, 0.6 to 0.9, 1.0 to 0.0)
            room(place(0.0 to a, 0.34 to b), 0.1f, 0.6, 0.35)
        }
        fx("gasp", "Gasp", F) {
            val form = tracks(0.0 to doubleArrayOf(700.0, 1200.0, 2600.0), 1.0 to doubleArrayOf(900.0, 1500.0, 2900.0))
            amp(breathy(0.55, form, 17), 0.0 to 0.05, 0.35 to 1.0, 0.7 to 0.85, 1.0 to 0.0)
        }
        fx("evil_laugh", "Evil laugh", F) {
            fun ha(k: Int): FloatArray {
                val d = if (k == 0) 0.42 else 0.2
                val pitch = 175.0 - 14 * k
                val v = voice(d, track(0.0 to pitch, 1.0 to pitch * 0.82), tracks(0.0 to VOWEL_A, 1.0 to VOWEL_UH), breath = 0.1, vibrato = 0.02, vibHz = 7.0, rough = 0.02, seed = 30L + k)
                val h = breathy(0.05, tracks(0.0 to VOWEL_A, 1.0 to VOWEL_A), 40L + k)
                return plus(amp(v, 0.0 to 0.0, 0.06 to 1.0, 0.5 to 0.8, 1.0 to 0.0), gain(h, 0.4f))
            }
            room(place(0.0 to ha(0), 0.5 to ha(1), 0.78 to ha(2), 1.06 to ha(3), 1.34 to ha(4)), 0.18f, 1.0, 0.7)
        }
        fx("giggle", "Giggle", F) {
            val parts = (0 until 6).map { k ->
                (k * 0.115) to amp(voice(0.1, track(0.0 to 330.0 + 18 * k, 1.0 to 300.0 + 12 * k), tracks(0.0 to VOWEL_I, 1.0 to VOWEL_E), breath = 0.08, vibrato = 0.01, vibHz = 8.0, seed = 50L + k), 0.0 to 0.0, 0.15 to 1.0, 0.6 to 0.7, 1.0 to 0.0)
            }
            room(place(*parts.toTypedArray()), 0.08f, 0.5, 0.3)
        }
        fx("sigh", "Sigh", F) {
            val form = tracks(0.0 to doubleArrayOf(520.0, 1300.0, 2500.0), 1.0 to doubleArrayOf(760.0, 1150.0, 2450.0))
            val air = breathy(1.1, form, 19)
            val tone = voice(1.1, track(0.0 to 170.0, 1.0 to 110.0), form, breath = 0.2, seed = 23)
            amp(plus(air, gain(tone, 0.35f)), 0.0 to 0.0, 0.2 to 1.0, 0.55 to 0.7, 1.0 to 0.0)
        }
        fx("scream", "Scream", F) {
            val v = voice(1.35, track(0.0 to 420.0, 0.12 to 640.0, 0.6 to 600.0, 1.0 to 330.0), tracks(0.0 to doubleArrayOf(800.0, 1250.0, 2800.0), 1.0 to doubleArrayOf(870.0, 1250.0, 2800.0)), breath = 0.12, vibrato = 0.03, vibHz = 6.5, rough = 0.05, seed = 61)
            room(drive(amp(v, 0.0 to 0.0, 0.03 to 1.0, 0.8 to 0.9, 1.0 to 0.0), 2.0f), 0.15f, 1.0, 0.6)
        }
        fx("whoopee", "Whoopee", F) {
            val len = 0.85
            val x = FloatArray(n(len))
            val r = Rng(77)
            var phase = 0.0
            for (i in x.indices) {
                val t = i / x.size.toDouble()
                val f = 95.0 - 45.0 * t + 14.0 * sin(2 * PI * 17.0 * t) + 10.0 * r.next()
                phase += f / RATE
                phase -= floor(phase)
                x[i] = (if (phase < 0.18) 1f else -0.2f) + 0.2f * r.next()
            }
            val res = plus(resonate(x, { 520.0 }, { 180.0 }), gain(resonate(x, { 1400.0 }, { 300.0 }), 0.6f))
            amp(drive(res, 2.5f), 0.0 to 0.0, 0.04 to 1.0, 0.8 to 0.8, 1.0 to 0.0)
        }
        fx("boing", "Boing", F) {
            val len = n(1.0)
            val x = FloatArray(len)
            var phase = 0.0
            for (i in 0 until len) {
                val t = i / RATE.toDouble()
                val f = (150.0 + 90.0 * exp(-t / 0.5)) * (1 + 0.5 * exp(-t / 0.22) * sin(2 * PI * 24.0 * t))
                phase += f / RATE
                x[i] = (sin(2 * PI * phase) + 0.35 * sin(4 * PI * phase)).toFloat()
            }
            room(env(x, 0.002, 0.3), 0.08f, 0.5, 0.3)
        }
        fx("slide_up", "Slide whistle up", F) {
            val tone = swell(sine(0.8, 380.0, 1900.0, 6.0, 0.018), 0.05, 0.08)
            val air = swell(filter(noise(0.8, 4), 2, 1200.0, 3500.0), 0.06, 0.1)
            room(plus(tone, gain(air, 0.07f)), 0.12f, 0.6, 0.35)
        }
        fx("slide_down", "Slide whistle down", F) {
            val tone = swell(sine(0.8, 1900.0, 380.0, 6.0, 0.018), 0.03, 0.12)
            val air = swell(filter(noise(0.8, 4), 2, 3500.0, 1200.0), 0.03, 0.12)
            room(plus(tone, gain(air, 0.07f)), 0.12f, 0.6, 0.35)
        }
        fx("bonk", "Bonk", F) {
            val wood = plus(env(sine(0.25, 410.0, 380.0), 0.0008, 0.05), gain(env(sine(0.25, 990.0, 940.0), 0.0008, 0.03), 0.5f), gain(env(sine(0.25, 1680.0), 0.0008, 0.018), 0.25f))
            val knock = env(plus(sine(0.2, 150.0, 80.0), filter(noise(0.2, 3), 0, 1500.0)), 0.0005, 0.03)
            room(plus(wood, gain(knock, 0.9f)), 0.1f, 0.4, 0.25)
        }
        fx("squeak", "Squeaky toy", F) {
            fun sq(f0: Double, f1: Double, d: Double) = amp(resonate(plus(osc(W.SAW, d, f0, f1, 40.0, 0.02), gain(osc(W.SQUARE, d, f0 * 2, f1 * 2), 0.3f)), { 2400.0 }, { 400.0 }), 0.0 to 0.0, 0.1 to 1.0, 0.8 to 0.8, 1.0 to 0.0)
            place(0.0 to sq(900.0, 1900.0, 0.16), 0.17 to sq(1900.0, 1100.0, 0.12))
        }
        fx("splat", "Splat", F) {
            val wet = env(filter(noise(0.5, 7), 0, 3500.0, 220.0), 0.001, 0.1)
            val squelch = tremolo(wet, 38.0, 0.6f)
            val thud = env(sine(0.3, 220.0, 70.0), 0.001, 0.07)
            room(plus(gain(squelch, 0.9f), gain(thud, 0.8f)), 0.08f, 0.4, 0.25)
        }
        fx("quack", "Quack", F) {
            fun q(f: Double, d: Double, seed: Long) = amp(voice(d, track(0.0 to f * 1.15, 0.3 to f, 1.0 to f * 0.8), tracks(0.0 to doubleArrayOf(700.0, 1300.0, 2700.0), 1.0 to doubleArrayOf(900.0, 1600.0, 2700.0)), breath = 0.02, rough = 0.06, seed = seed), 0.0 to 0.0, 0.08 to 1.0, 0.6 to 0.8, 1.0 to 0.0)
            drive(place(0.0 to q(330.0, 0.24, 90), 0.3 to gain(q(300.0, 0.2, 91), 0.8f)), 1.6f)
        }
        fx("honk", "Clown honk", F) {
            fun h(d: Double) = amp(resonate(plus(osc(W.SQUARE, d, 392.0, 370.0), osc(W.SAW, d, 394.0, 372.0)), { 1100.0 }, { 500.0 }), 0.0 to 0.0, 0.03 to 1.0, 0.85 to 0.9, 1.0 to 0.0)
            drive(place(0.0 to h(0.2), 0.26 to h(0.38)), 1.5f)
        }

        // ---- Emotional
        fx("sad_piano", "Sad piano", E) {
            val notes = doubleArrayOf(hz(69.0), hz(67.0), hz(64.0), hz(62.0))
            room(place(*notes.mapIndexed { i, f -> (i * 0.55) to gain(piano(f, 2.4, 1.2), 1f - i * 0.05f) }.toTypedArray()), 0.3f, 1.2, 1.3)
        }
        fx("strings_swell", "Strings swell", E) {
            val chord = doubleArrayOf(220.0, 261.6, 329.6, 440.0)
            val s = chord.map { f -> plus(filter(osc(W.SAW, 3.0, f * 0.996, f * 0.996, 5.2, 0.004), 0, f * 5.0), filter(osc(W.SAW, 3.0, f * 1.004, f * 1.004, 4.7, 0.004), 0, f * 5.0)) }
            room(amp(plus(*s.toTypedArray()), 0.0 to 0.0, 0.55 to 1.0, 0.8 to 0.9, 1.0 to 0.0), 0.3f, 1.3, 1.2)
        }
        fx("heartbeat", "Heartbeat", E) {
            fun beat(a: Float) = gain(env(filter(drive(sine(0.25, 78.0, 48.0), 1.5f), 0, 220.0), 0.003, 0.06), a)
            room(place(*(0 until 3).flatMap { k -> listOf((k * 0.95) to beat(1f), (k * 0.95 + 0.26) to beat(0.65f)) }.toTypedArray()), 0.1f, 0.6, 0.4)
        }
        fx("music_box", "Music box", E) {
            val tune = intArrayOf(76, 79, 83, 81, 79, 76, 74, 71)
            room(place(*tune.mapIndexed { i, m -> (i * 0.27) to gain(bell(hz(m.toDouble() + 12), 1.0, 0.5), 0.6f) }.toTypedArray()), 0.25f, 1.0, 1.0)
        }
        fx("hopeful", "Hopeful rise", E) {
            val notes = intArrayOf(60, 64, 67, 72, 76)
            room(place(*notes.mapIndexed { i, m -> (i * 0.22) to piano(hz(m.toDouble()), 2.0, 1.0) }.toTypedArray()), 0.32f, 1.2, 1.4)
        }
        fx("tension", "Tension drone", E) {
            val low = plus(filter(osc(W.SAW, 3.0, 55.0, 55.0, 0.3, 0.01), 0, 300.0), filter(osc(W.SAW, 3.0, 58.3, 58.3, 0.4, 0.01), 0, 300.0))
            val hi = gain(filter(osc(W.SAW, 3.0, 880.0, 932.0), 0, 1600.0), 0.15f)
            amp(room(plus(low, hi), 0.2f, 1.2, 1.0), 0.0 to 0.0, 0.5 to 1.0, 0.85 to 0.9, 1.0 to 0.0)
        }

        // ---- Impact
        fx("punch", "Punch", I) {
            val thump = env(drive(sine(0.25, 140.0, 55.0), 1.6f), 0.001, 0.06)
            val slap = env(filter(noise(0.12, 5), 0, 2400.0), 0.0005, 0.02)
            room(plus(thump, gain(slap, 0.8f)), 0.08f, 0.4, 0.25)
        }
        fx("glass_break", "Glass break", I) {
            val shards = (0 until 14).map { k ->
                val at = 0.01 + 0.18 * (k / 14.0) * (k / 14.0) * 3.0
                at to gain(env(sine(0.2, 2800.0 + 3300.0 * ((k * 37) % 11) / 11.0, 0.0 + 2600.0 + ((k * 53) % 9) * 380.0), 0.0005, 0.03 + 0.01 * (k % 3)), 0.5f)
            }
            val crack = env(filter(noise(0.25, 8), 1, 3000.0), 0.0005, 0.05)
            room(plus(place(0.0 to crack, *shards.toTypedArray()), gain(env(filter(noise(1.0, 3), 1, 6000.0), 0.002, 0.15), 0.18f)), 0.15f, 0.7, 0.6)
        }
        fx("explosion", "Explosion", I) {
            val boom = env(filter(noise(2.2, 1), 0, 4200.0, 120.0), 0.002, 0.6)
            val sub = env(sine(2.0, 70.0, 28.0), 0.004, 0.6)
            val crack = env(filter(noise(0.3, 2), 1, 1200.0), 0.0005, 0.08)
            drive(room(plus(boom, gain(sub, 1.3f), gain(crack, 0.8f)), 0.3f, 1.4, 1.2), 1.4f)
        }
        fx("door_slam", "Door slam", I) {
            val wood = plus(env(sine(0.5, 120.0, 85.0), 0.001, 0.12), gain(env(sine(0.5, 310.0, 280.0), 0.001, 0.07), 0.5f))
            val slam = env(filter(noise(0.3, 4), 0, 1800.0), 0.0005, 0.05)
            room(plus(wood, gain(slam, 0.9f)), 0.25f, 1.0, 0.5)
        }
        fx("braam", "Cinematic braam", I) {
            val stack = (0 until 5).map { k -> horn(55.0 * (1 + 0.003 * k), 55.0 * (1 + 0.003 * k), 2.0, 0.35, 2600.0, detune = 0.005) }
            val high = gain(horn(220.0, 215.0, 2.0, 0.3, 3000.0, detune = 0.01), 0.4f)
            room(amp(drive(plus(plus(*stack.toTypedArray()), high), 1.8f), 0.0 to 0.0, 0.05 to 1.0, 0.4 to 0.9, 1.0 to 0.0), 0.3f, 1.3, 1.2)
        }
        fx("cymbal", "Cymbal crash", I) {
            val parts = doubleArrayOf(3170.0, 4120.0, 5430.0, 6870.0, 8200.0).map { f -> gain(env(osc(W.SQUARE, 2.0, f), 0.001, 0.5), 0.12f) }
            val wash = env(filter(noise(2.0, 13), 1, 5500.0), 0.001, 0.55)
            room(plus(wash, *parts.toTypedArray()), 0.15f, 0.8, 0.7)
        }

        // ---- Transition
        fx("whoosh", "Whoosh", T) {
            amp(filter(noise(0.8, 3), 2, 300.0, 2800.0), 0.0 to 0.0, 0.45 to 1.0, 1.0 to 0.0).let { room(it, 0.1f, 0.6, 0.3) }
        }
        fx("fast_whoosh", "Fast whoosh", T) {
            amp(filter(noise(0.35, 4), 2, 600.0, 4500.0), 0.0 to 0.0, 0.5 to 1.0, 1.0 to 0.0)
        }
        fx("riser", "Riser", T) {
            val n1 = amp(filter(noise(2.2, 5), 2, 200.0, 5000.0), 0.0 to 0.0, 0.9 to 1.0, 1.0 to 0.0)
            val tone = amp(plus(osc(W.SAW, 2.2, 110.0, 880.0), osc(W.SAW, 2.2, 112.0, 892.0)), 0.0 to 0.0, 0.9 to 0.5, 1.0 to 0.0)
            room(plus(n1, gain(filter(tone, 0, 3000.0), 0.4f)), 0.15f, 0.8, 0.5)
        }
        fx("downer", "Downer", T) {
            val n1 = amp(filter(noise(1.6, 6), 2, 4500.0, 180.0), 0.0 to 1.0, 0.1 to 1.0, 1.0 to 0.0)
            val tone = amp(filter(osc(W.SAW, 1.6, 700.0, 70.0), 0, 2400.0), 0.0 to 0.6, 1.0 to 0.0)
            room(plus(n1, gain(tone, 0.5f)), 0.15f, 0.8, 0.5)
        }

        // ---- Magic and interface
        fx("notify", "Notification", G) {
            room(place(0.0 to bell(1175.0, 0.8, 0.25), 0.14 to bell(1568.0, 1.0, 0.3)), 0.2f, 0.7, 0.6)
        }
        fx("success", "Success chime", G) {
            val m = intArrayOf(72, 76, 79, 84)
            room(place(*m.mapIndexed { i, k -> (i * 0.1) to bell(hz(k.toDouble()), 1.2, 0.4) }.toTypedArray()), 0.22f, 0.9, 0.9)
        }
        fx("shutter", "Camera shutter", G) {
            fun click(f: Double, a: Float) = gain(plus(env(filter(noise(0.04, 3), 1, f), 0.0003, 0.008), gain(env(sine(0.04, 1900.0, 900.0), 0.0003, 0.006), 0.4f)), a)
            room(place(0.0 to click(2200.0, 1f), 0.07 to click(1400.0, 0.8f)), 0.06f, 0.3, 0.2)
        }
        fx("sparkle", "Sparkle", G) {
            val pings = (0 until 9).map { k -> (k * 0.075) to gain(bell(2400.0 + ((k * 7) % 5) * 520.0, 0.7, 0.25), 0.6f - k * 0.04f) }
            room(place(*pings.toTypedArray()), 0.25f, 0.9, 0.9)
        }

        return list
    }

}
