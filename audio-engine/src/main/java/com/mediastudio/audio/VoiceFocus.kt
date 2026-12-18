package com.mediastudio.audio

import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** The level of a recording's quieter moments, which is its background, in dB below full scale. */
class BackgroundLevel(rate: Int) {
    private val window = maxOf(1, rate / 20)
    private var sum = 0.0
    private var n = 0
    private val values = ArrayList<Float>()

    fun add(data: ShortArray, count: Int) {
        for (i in 0 until count) {
            val v = data[i] / 32768.0
            sum += v * v
            if (++n == window) {
                values.add((10 * log10(sum / n + 1e-12)).toFloat())
                sum = 0.0
                n = 0
            }
        }
    }

    fun db(): Float = if (values.isEmpty()) -120f else values.sorted()[values.size / 10]
}
