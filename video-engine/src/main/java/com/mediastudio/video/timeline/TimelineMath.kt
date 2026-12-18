package com.mediastudio.video.timeline

import kotlin.math.abs

/** Layout arithmetic of the timeline view. */
object TimelineMath {
    /**
     * Puts items that overlap in time on separate rows, using as few rows as possible.
     * @param spans start and end of each item. @return the row of each item, in the same order.
     */
    fun lanes(spans: List<Pair<Long, Long>>): IntArray {
        val result = IntArray(spans.size)
        val ends = ArrayList<Long>()
        for (i in spans.indices.sortedBy { spans[it].first }) {
            val (start, end) = spans[i]
            var lane = ends.indexOfFirst { it <= start }
            if (lane < 0) {
                lane = ends.size
                ends.add(end)
            } else ends[lane] = end
            result[i] = lane
        }
        return result
    }

    /** [time] moved onto the nearest of [marks] if one is within [reach]. */
    fun snap(time: Long, marks: Iterable<Long>, reach: Long): Long {
        var best = time
        var distance = reach + 1
        for (mark in marks) {
            val d = abs(mark - time)
            if (d < distance) {
                distance = d
                best = mark
            }
        }
        return best
    }

    /** The time between ruler labels so that they stay at least [least] pixels apart. */
    fun rulerStep(pixelsPerSecond: Float, least: Float): Long {
        val steps = longArrayOf(100, 200, 500, 1000, 2000, 5000, 10_000, 15_000, 30_000, 60_000, 120_000, 300_000, 600_000)
        val millis = steps.firstOrNull { it / 1000f * pixelsPerSecond >= least } ?: steps.last()
        return millis * 1000
    }

    /** The list position a clip dragged so that its middle is at [middleUs] should take. */
    fun dropIndex(project: VideoProject, id: Int, middleUs: Long): Int =
        project.timeline.count { it.clip.id != id && (it.startUs + it.endUs) / 2 < middleUs }
}
