package com.mediastudio.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoLogicTest {
    @Test
    fun presetsKeepOrientationAndEvenSizes() {
        assertEquals(VideoSize(1280, 720), VideoMath.forShortSide(VideoSize(1920, 1080), 720))
        assertEquals(VideoSize(720, 1280), VideoMath.forShortSide(VideoSize(1080, 1920), 720))
        val odd = VideoMath.forShortSide(VideoSize(1366, 768), 360)
        assertTrue(odd.width % 2 == 0 && odd.height % 2 == 0)
    }

    @Test
    fun bitrates() {
        val size = VideoSize(1920, 1080)
        val h264 = VideoMath.bitrate(size, 30.0, VideoQuality.MEDIUM, false)
        assertTrue(h264 in 5_000_000..5_600_000)
        assertTrue(VideoMath.bitrate(size, 30.0, VideoQuality.MEDIUM, true) < h264)
        assertNull(VideoMath.bitrateForTarget(100_000, 600.0, 128_000))
        val rate = VideoMath.bitrateForTarget(10_000_000, 60.0, 128_000)
        assertNotNull(rate)
        assertTrue(VideoMath.estimateBytes(rate!!, 128_000, 60.0) <= 10_000_000)
    }

    @Test
    fun scaling() {
        val wide = VideoSize(1920, 1080)
        val square = VideoSize(1000, 1000)
        assertEquals(1f to 1f, VideoMath.quadScale(wide, square, ScaleMode.STRETCH))
        val fit = VideoMath.quadScale(wide, square, ScaleMode.FIT)
        assertEquals(1f, fit.first, 1e-4f)
        assertEquals(0.5625f, fit.second, 1e-4f)
        val crop = VideoMath.quadScale(wide, square, ScaleMode.CROP)
        assertEquals(1.7778f, crop.first, 1e-3f)
        assertEquals(1f, crop.second, 1e-4f)
    }

    @Test
    fun dropsFramesEvenly() {
        fun kept(source: Int, target: Int): Int {
            val dropper = FrameDropper(target)
            return (0 until source).count { dropper.keep(it * 1_000_000L / source) }
        }
        assertEquals(30, kept(60, 30))
        assertEquals(24, kept(30, 24))
        assertEquals(30, kept(30, 60))
        val all = FrameDropper(null)
        assertTrue(all.keep(0) && all.keep(1))
    }

    @Test
    fun directTimingRetimesAndCapsFrames() {
        val double = DirectTiming(speed = 2.0, maxFps = 30)
        val kept = (0 until 60).flatMap { double.next(it * 1_000_000L / 30).fresh }
        assertEquals(30, kept.size)
        assertTrue(kept.zipWithNext().all { it.second > it.first })
        assertTrue(kept.last() < 1_000_000)
    }

    @Test
    fun slotTimingRepeatsAndDropsFrames() {
        fun count(sourceFps: Int, target: Double): List<Long> {
            val timing = SlotTiming.atRate(target)
            val out = ArrayList<Long>()
            for (i in 0 until sourceFps) {
                val step = timing.next(i * 1_000_000L / sourceFps)
                out += step.held
                out += step.fresh
            }
            out += timing.finish(1_000_000)
            return out
        }
        for ((source, target) in listOf(30 to 60.0, 60 to 24.0, 24 to 30.0, 30 to 30.0)) {
            val times = count(source, target)
            assertEquals("$source to $target", target.toInt(), times.size)
            assertTrue(times.zipWithNext().all { it.second > it.first })
        }
    }

    @Test
    fun frameTimesStayInsideTheVideo() {
        val duration = 10_000_000L
        assertEquals(listOf(duration - 1_000), FrameTimes.of(FrameSelection.Single(99f), duration))
        assertEquals(5, FrameTimes.of(FrameSelection.Every(2f), duration).size)
        val spread = FrameTimes.of(FrameSelection.Count(4), duration)
        assertEquals(listOf(1_250_000L, 3_750_000L, 6_250_000L, 8_750_000L), spread)
        assertTrue(FrameTimes.of(FrameSelection.Every(0.01f), 3_600_000_000L).size > FrameTimes.LIMIT)
    }
}
