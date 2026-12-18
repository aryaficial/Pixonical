package com.mediastudio.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Finds the main voice in a recording and shapes the noise reducer so that only that voice is left.
 *
 * Pass one ([listen]) reads the whole recording and, in every frame of the noise reducer, looks for pitched sound
 * (a voice is a comb of harmonics of one pitch). [decide] then works out who the main speaker is: the loudest voiced
 * sound, by its typical pitch. Frames dominated by a different pitch (another talker, a TV, music) are not the main
 * voice. Pass two is the noise reducer itself, which calls [shaper] for every frame. In a frame that holds the main
 * voice only the bins on its harmonics keep their level, so steady noise, hiss and other voices between and beside
 * the harmonics go down while the voice is speaking. Where there is no main voice, the sound is turned down, except
 * for the short stretches around words where consonants live.
 *
 * Framing is the same as in [SpectralDenoiser], so frame n here is frame n there.
 */
class VoiceTrack(private val rate: Int, strength: Float) {
    private val size = SpectralDenoiser.frameSizeFor(rate)
    private val hop = size / 4
    private val bins = size / 2 + 1
    private val binHz = rate.toFloat() / size
    private val amount = strength.coerceIn(0f, 1f)
    private val fft = Fft(size)
    private val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / size)).toFloat() }
    private val buffer = FloatArray(size)
    private var filled = size - hop
    private val re = FloatArray(size)
    private val im = FloatArray(size)
    private val comp = FloatArray(bins)

    private val grid: FloatArray = run {
        val list = ArrayList<Float>()
        var f = MIN_F0
        while (f <= MAX_F0) { list.add(f); f *= 1.012f }
        list.toFloatArray()
    }

    private var count = 0
    private var level = FloatArray(1024)
    private var candF = FloatArray(1024 * CANDIDATES)
    private var candS = FloatArray(1024 * CANDIDATES)

    private var voiced = BooleanArray(0)
    private var near = BooleanArray(0)
    private var pitch = FloatArray(0)
    private var active = false
    private var decided = false

    /** How many frames had a recognised main voice, once [decide] has run. */
    val voicedFrames: Int get() { decideOnce(); return voiced.count { it } }
    val found: Boolean get() { decideOnce(); return active }

    /** [mono] is the average of all channels; feed the whole recording in order. */
    fun listen(mono: FloatArray, frames: Int) {
        var i = 0
        while (i < frames) {
            val n = min(frames - i, size - filled)
            System.arraycopy(mono, i, buffer, filled, n)
            filled += n
            i += n
            if (filled == size) {
                analyse()
                System.arraycopy(buffer, hop, buffer, 0, size - hop)
                filled = size - hop
            }
        }
    }

    private fun grow() {
        level = level.copyOf(level.size * 2)
        candF = candF.copyOf(candF.size * 2)
        candS = candS.copyOf(candS.size * 2)
    }

    private fun analyse() {
        if (count == level.size) grow()
        var energy = 0f
        for (i in 0 until size) {
            re[i] = buffer[i] * window[i]
            im[i] = 0f
            energy += re[i] * re[i]
        }
        level[count] = 10f * log10(energy / size + 1e-12f)
        val base = count * CANDIDATES
        for (c in 0 until CANDIDATES) { candF[base + c] = 0f; candS[base + c] = 0f }
        if (energy / size > 1e-9f) {
            fft.transform(re, im, false)
            val low = max(1, (100f / binHz).toInt())
            val high = min(bins - 2, (4000f / binHz).toInt())
            var total = 0f
            for (k in 0 until bins) {
                comp[k] = sqrt(sqrt(re[k] * re[k] + im[k] * im[k]))
                if (k in low..high) total += comp[k]
            }
            val mean = total / max(1, high - low + 1) + 1e-9f
            for (f0 in grid) {
                var gain = 0f
                var weight = 0f
                var h = 1
                while (h * f0 < 4000f) {
                    val b = (h * f0 / binHz).roundToInt()
                    val v = ((h + 0.5f) * f0 / binHz).roundToInt()
                    if (b + 1 >= bins || v + 1 >= bins) break
                    val peak = 0.5f * comp[b] + 0.25f * (comp[b - 1] + comp[b + 1])
                    val valley = 0.5f * comp[v] + 0.25f * (comp[v - 1] + comp[v + 1])
                    val w = 1f / sqrt(h.toFloat())
                    gain += w * (peak - valley)
                    weight += w
                    h++
                }
                if (h < 4) continue
                insert(base, f0, gain / weight / mean)
            }
        }
        count++
    }

    /** Keeps the best few candidates, at least 7% apart. */
    private fun insert(base: Int, f0: Float, score: Float) {
        for (c in 0 until CANDIDATES) {
            val other = candF[base + c]
            if (other > 0f && abs(other / f0 - 1f) < 0.07f) {
                if (score > candS[base + c]) { candF[base + c] = f0; candS[base + c] = score }
                return
            }
        }
        var worst = 0
        for (c in 1 until CANDIDATES) if (candS[base + c] < candS[base + worst]) worst = c
        if (score > candS[base + worst]) { candF[base + worst] = f0; candS[base + worst] = score }
    }

    private fun decideOnce() {
        if (!decided) decide()
    }

    private fun decide() {
        decided = true
        val n = count
        voiced = BooleanArray(n)
        near = BooleanArray(n)
        pitch = FloatArray(n)
        if (n < 20) return
        // A pitch whose multiple is a much clearer pitch is only its echo (an octave down); drop those first.
        for (i in 0 until n) for (c in 0 until CANDIDATES) {
            val f = candF[i * CANDIDATES + c]
            val sc = candS[i * CANDIDATES + c]
            if (f <= 0f) continue
            for (c2 in 0 until CANDIDATES) {
                val f2 = candF[i * CANDIDATES + c2]
                if (f2 <= f || candS[i * CANDIDATES + c2] < 1.3f * sc) continue
                val r = f2 / f
                if (abs(r - 2f) < 0.14f || abs(r - 3f) < 0.2f || abs(r - 1.5f) < 0.1f) { candS[i * CANDIDATES + c] = 0f; break }
            }
        }
        fun best(i: Int): Int {
            var b = 0
            for (c in 1 until CANDIDATES) if (candS[i * CANDIDATES + c] > candS[i * CANDIDATES + b]) b = c
            // Several multiples of the real pitch score about the same: the real one is the lowest of them.
            val top = candS[i * CANDIDATES + b]
            for (c in 0 until CANDIDATES) {
                val f = candF[i * CANDIDATES + c]
                if (f > 0f && candS[i * CANDIDATES + c] >= 0.75f * top && f < candF[i * CANDIDATES + b]) b = c
            }
            return i * CANDIDATES + b
        }
        val strong = (0 until n).filter { candS[best(it)] >= VOICED && level[it] > -70f }
        if (strong.size < 10) return
        val sortedLevels = strong.map { level[it] }.sorted()
        val reference = sortedLevels[sortedLevels.size * 9 / 10]
        val loud = strong.filter { level[it] >= reference - 6f }.map { candF[best(it)] }.sorted()
        if (loud.isEmpty()) return
        val main = loud[loud.size / 2]

        fun prior(f0: Float): Float {
            val octaves = ln(f0 / main) / ln(2f)
            return if (abs(octaves) > 0.9f) 0f else kotlin.math.exp(-octaves * octaves / (2f * 0.35f * 0.35f))
        }
        for (i in 0 until n) {
            if (level[i] < reference - 30f) continue
            var chosen = -1f
            var chosenScore = 0f
            for (c in 0 until CANDIDATES) {
                val s = candS[i * CANDIDATES + c]
                val f = candF[i * CANDIDATES + c]
                if (f <= 0f || s < VOICED) continue
                val p = prior(f)
                if (p < 0.2f) continue
                if (s * p > chosenScore) { chosenScore = s * p; chosen = f }
            }
            if (chosen > 0f) { voiced[i] = true; pitch[i] = chosen }
        }
        // A pitch never jumps from frame to frame: take the median of five.
        val smooth = pitch.copyOf()
        for (i in 2 until n - 2) if (voiced[i]) {
            val w = (i - 2..i + 2).filter { voiced[it] }.map { pitch[it] }.sorted()
            smooth[i] = w[w.size / 2]
        }
        smooth.copyInto(pitch)
        // Short holes inside a word (a dip in the harmonics) are part of the voice.
        for (i in 1 until n - 1) if (!voiced[i]) {
            val a = (max(0, i - 3) until i).lastOrNull { voiced[it] }
            val b = (i + 1..min(n - 1, i + 3)).firstOrNull { voiced[it] }
            if (a != null && b != null) { voiced[i] = true; pitch[i] = (pitch[a] + pitch[b]) / 2f }
        }
        for (i in 0 until n) {
            for (j in max(0, i - BEFORE)..min(n - 1, i + AFTER)) if (voiced[j]) { near[i] = true; break }
        }
        active = voiced.count { it } >= 10
    }

    /**
     * A function for one channel of the noise reducer: given the number of the frame and the gain it has worked out
     * for every bin, it lowers the gain where the main voice is not.
     */
    fun shaper(): ((Int, FloatArray) -> Unit)? {
        decideOnce()
        if (!active || amount == 0f) return null
        val inside = 10f.pow(-amount * 22f / 20f)
        val outside = 10f.pow(-amount * 36f / 20f)
        val edge = 10f.pow(-amount * 16f / 20f)
        val previous = FloatArray(bins) { 1f }
        val wanted = FloatArray(bins)
        return { index, gains ->
            val i = index.coerceIn(0, voiced.size - 1)
            if (voiced[i]) {
                val f0 = pitch[i]
                for (k in 0 until bins) {
                    val f = k * binHz
                    val h = f / f0
                    var mask = if (h < 0.6f) 0f else {
                        val d = abs(h - h.roundToInt())
                        val w = max(1.4f * binHz, 0.16f * f0) / f0
                        1f - smooth(w, 2.4f * w, d)
                    }
                    if (f > 5500f) mask = max(mask, 0.5f)
                    wanted[k] = inside + (1f - inside) * mask
                }
            } else if (near[i]) {
                // Consonants sit just before and after the vowels; the noise reducer alone handles them.
                for (k in 0 until bins) wanted[k] = if (k * binHz < 150f) inside else edge
            } else {
                for (k in 0 until bins) wanted[k] = outside
            }
            for (k in 0 until bins) {
                previous[k] += (wanted[k] - previous[k]) * if (wanted[k] > previous[k]) 0.75f else 0.5f
                gains[k] *= previous[k]
            }
        }
    }

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private companion object {
        const val MIN_F0 = 70f
        const val MAX_F0 = 420f
        const val CANDIDATES = 4
        const val VOICED = 0.5f
        const val BEFORE = 4
        const val AFTER = 6
    }
}
