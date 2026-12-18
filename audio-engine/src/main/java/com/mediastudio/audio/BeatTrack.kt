package com.mediastudio.audio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

/** Beat marks on a timeline, in microseconds, always sorted. Every function returns a new list. */
object BeatTrack {
    /** Two marks closer than this are the same mark. */
    const val MIN_GAP_US = 40_000L

    fun add(beats: List<Long>, at: Long): List<Long> {
        val t = max(0L, at)
        if (beats.any { abs(it - t) < MIN_GAP_US }) return beats
        return (beats + t).sorted()
    }

    /** The index of the mark nearest to [at] within [withinUs], or -1. */
    fun nearest(beats: List<Long>, at: Long, withinUs: Long = 150_000L): Int {
        var best = -1
        var distance = Long.MAX_VALUE
        for ((i, b) in beats.withIndex()) {
            val d = abs(b - at)
            if (d < distance) { distance = d; best = i }
        }
        return if (best >= 0 && distance <= withinUs) best else -1
    }

    fun remove(beats: List<Long>, index: Int) = beats.filterIndexed { i, _ -> i != index }

    /** Moves a mark; it keeps clear of its neighbours. Returns the new list and the mark's new index. */
    fun move(beats: List<Long>, index: Int, to: Long, durationUs: Long): Pair<List<Long>, Int> {
        if (index !in beats.indices) return beats to index
        val lo = if (index > 0) beats[index - 1] + MIN_GAP_US else 0L
        val hi = if (index < beats.lastIndex) beats[index + 1] - MIN_GAP_US else durationUs
        val t = to.coerceIn(lo, max(lo, hi))
        return beats.toMutableList().also { it[index] = t } to index
    }

    /** The tempo, from the typical gap between marks; null with fewer than three marks. */
    fun bpm(beats: List<Long>): Float? {
        if (beats.size < 3) return null
        val gaps = beats.zipWithNext { a, b -> b - a }.sorted()
        val median = gaps[gaps.size / 2]
        if (median <= 0) return null
        return (60_000_000.0 / median).toFloat()
    }

    /** Evenly spaced marks from [startUs] to [endUs] at [bpm]. */
    fun grid(startUs: Long, bpm: Float, endUs: Long): List<Long> {
        if (bpm < 20f || bpm > 400f) return emptyList()
        val step = (60_000_000.0 / bpm).roundToLong()
        val out = ArrayList<Long>()
        var t = max(0L, startUs)
        while (t <= endUs && out.size < 20_000) { out.add(t); t += step }
        return out
    }

    /** Moves [at] to the loudest moment of the sound within [windowUs] either side. [envelope] covers [durationUs]. */
    fun snapToPeak(envelope: FloatArray, durationUs: Long, at: Long, windowUs: Long = 90_000L): Long {
        if (envelope.isEmpty() || durationUs <= 0) return at
        val per = durationUs.toDouble() / envelope.size
        val from = ((at - windowUs) / per).toInt().coerceIn(0, envelope.size - 1)
        val to = ((at + windowUs) / per).toInt().coerceIn(from, envelope.size - 1)
        var best = from
        for (i in from..to) if (envelope[i] > envelope[best]) best = i
        return ((best + 0.5) * per).roundToLong().coerceIn(0, durationUs)
    }

    /**
     * Guesses where beats fall: sudden rises in loudness, at least [minGapUs] apart. [sensitivity] 0..1 chooses how
     * many are found. This only suggests; people mark and move the beats themselves.
     */
    fun suggest(envelope: FloatArray, durationUs: Long, sensitivity: Float, minGapUs: Long = 250_000L): List<Long> {
        if (envelope.size < 8 || durationUs <= 0) return emptyList()
        val per = durationUs.toDouble() / envelope.size
        // A little smoothing, then the rise from one bin to the next.
        val smooth = FloatArray(envelope.size) { i ->
            var sum = 0f; var n = 0
            for (k in -1..1) { val j = i + k; if (j in envelope.indices) { sum += envelope[j]; n++ } }
            sum / n
        }
        val flux = FloatArray(envelope.size) { i -> if (i == 0) 0f else max(0f, smooth[i] - smooth[i - 1]) }
        val mean = flux.average().toFloat()
        val deviation = sqrt(flux.map { (it - mean) * (it - mean) }.average()).toFloat()
        val threshold = mean + deviation * (1.8f - sensitivity.coerceIn(0f, 1f) * 1.4f)
        val out = ArrayList<Long>()
        for (i in 1 until flux.size - 1) {
            if (flux[i] > threshold && flux[i] >= flux[i - 1] && flux[i] > flux[i + 1]) {
                val t = (i * per).roundToLong()
                if (out.isEmpty() || t - out.last() >= minGapUs) out.add(t)
            }
        }
        return out
    }

    // ------------------------------------------------------------ files

    fun toJson(beats: List<Long>, name: String = ""): String {
        val bpm = bpm(beats)
        val items = beats.joinToString(",\n    ") { "{\"time\": ${it / 1000.0}}" }
        val title = name.replace("\\", "\\\\").replace("\"", "\\\"")
        return "{\n  \"version\": 1,\n  \"unit\": \"ms\",\n  \"source\": \"$title\",\n" +
            (if (bpm != null) "  \"bpm\": ${"%.1f".format(java.util.Locale.US, bpm)},\n" else "") +
            "  \"beats\": [\n    $items\n  ]\n}\n"
    }

    fun toCsv(beats: List<Long>): String =
        "index,seconds,milliseconds\n" + beats.withIndex().joinToString("\n") { (i, t) ->
            "${i + 1},${"%.3f".format(java.util.Locale.US, t / 1e6)},${t / 1000}"
        } + "\n"

    fun toText(beats: List<Long>): String = beats.joinToString("\n") { "%.3f".format(java.util.Locale.US, it / 1e6) } + "\n"

    /** Reads marks from the JSON, CSV or plain seconds-per-line files this app writes. Returns an empty list if none. */
    fun parse(text: String): List<Long> {
        val trimmed = text.trim()
        val found = if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            Regex("\"time\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)").findAll(trimmed).mapNotNull { it.groupValues[1].toDoubleOrNull() }
                .map { (it * 1000).roundToLong() }.toList()
        } else {
            trimmed.lines().mapNotNull { line ->
                val numbers = line.split(',', ';', '\t', ' ').mapNotNull { it.trim().toDoubleOrNull() }
                when {
                    numbers.size >= 3 -> numbers[1]
                    numbers.isNotEmpty() -> numbers[0]
                    else -> null
                }?.let { (it * 1e6).roundToLong() }
            }
        }
        return found.filter { it >= 0 }.sorted().fold(ArrayList<Long>()) { acc, t ->
            if (acc.isEmpty() || t - acc.last() >= MIN_GAP_US) acc.add(t)
            acc
        }
    }

    @Suppress("unused")
    private fun clamp(a: Long, b: Long) = min(a, b)
}
