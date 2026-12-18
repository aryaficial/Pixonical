package com.mediastudio.core

/** Kinds of workload whose speed is measured on this device. Units are described per entry. */
enum class Workload(val unitsPerSecondGuess: Double) {
    /** Output megapixels processed per second (decode, GPU scale, hardware encode). */
    VIDEO_TRANSCODE(90.0),
    VIDEO_FROM_AUDIO(100.0),
    /** Seconds of audio processed per second. */
    AUDIO_DENOISE(25.0),
    AUDIO_CONVERT(60.0),
    /** Megapixels rendered or encoded per second. */
    PDF_RENDER(12.0),
}

/**
 * Pre-run time estimate. It starts from a conservative guess and is replaced by the
 * throughput actually measured on this device after the first completed job.
 */
object Estimator {
    const val BUDGET_SECONDS = 30.0

    fun seconds(units: Double, unitsPerSecond: Double): Double =
        if (unitsPerSecond <= 0) Double.POSITIVE_INFINITY else units / unitsPerSecond

    /** Exponential moving average, ignoring runs too short to be meaningful. */
    fun blend(previous: Double?, units: Double, elapsedSeconds: Double): Double? {
        if (elapsedSeconds < 0.5 || units <= 0) return previous
        val measured = units / elapsedSeconds
        return if (previous == null) measured else previous * 0.6 + measured * 0.4
    }

    fun describe(seconds: Double, measured: Boolean): String {
        val basis = if (measured) "measured on this device" else "rough guess"
        val time = when {
            seconds < 2 -> "under 2 s"
            seconds < 90 -> "about ${seconds.toInt()} s"
            else -> "about ${(seconds / 60).toInt()} min"
        }
        val warning = if (seconds > BUDGET_SECONDS)
            "  Over the 30 s budget: lower the resolution or frame rate, or use a shorter file." else ""
        return "Time: $time ($basis).$warning"
    }
}
