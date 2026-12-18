package com.mediastudio.video.visual

import com.mediastudio.audio.ArrayPcmSource
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedTest {
    private fun sound(seconds: Int) = ShortArray(48000 * seconds * 2) {
        val t = (it / 2) / 48000.0
        (sin(t * 700 * (1 + t / 9)) * sin(t * 2.3) * 12000).toInt().toShort()
    }

    @Test
    fun analysisIsTheSameOnOneProcessorOrMany() {
        val data = sound(12)
        val one = SoundAnalysis.of(ArrayPcmSource(data), 30, 0.7f, threads = 1)
        var reports = 0
        val many = SoundAnalysis.of(ArrayPcmSource(data), 30, 0.7f, threads = 5) { reports++ }
        assertEquals(one.frames, many.frames)
        for (i in 0 until one.frames) {
            val a = one.frame(i)
            val b = many.frame(i)
            assertArrayEquals(a.bands, b.bands, 0f)
            assertArrayEquals(a.wave, b.wave, 0f)
            assertEquals(a.level, b.level, 0f)
            assertEquals(a.bass, b.bass, 0f)
            assertEquals(a.drive, b.drive, 0f)
        }
        assertTrue(reports > 0)
    }

    @Test
    fun analysisCanBeStopped() {
        val source = ArrayPcmSource(sound(20))
        assertThrows(InterruptedException::class.java) {
            SoundAnalysis.of(source, 30, threads = 4) { throw InterruptedException() }
        }
        assertTrue(Thread.getAllStackTraces().keys.none { it.name == "sound-analysis" && it.isAlive })
    }

    @Test
    fun framesArriveInOrderAndBuffersAreNotReusedEarly() {
        val buffers = List(4) { IntArray(1) }
        val busy = AtomicInteger()
        var most = 0
        val seen = ArrayList<Int>()
        OrderedFrames(listOf("a", "b", "c"), buffers).run(
            200,
            draw = { _, buffer, i ->
                synchronized(seen) { most = maxOf(most, busy.incrementAndGet()) }
                // Later frames often finish first.
                Thread.sleep(((i * 7) % 3).toLong())
                buffer[0] = i
                busy.decrementAndGet()
            },
            use = { i, buffer ->
                Thread.sleep((i % 2).toLong())
                assertEquals(i, buffer[0])
                seen.add(i)
            },
        )
        assertEquals((0 until 200).toList(), seen)
        assertTrue(most in 2..3)
    }

    @Test
    fun eachWorkerDrawsOneFrameAtATime() {
        class Worker { val inUse = AtomicInteger() }
        val workers = List(3) { Worker() }
        OrderedFrames(workers, List(5) { it }).run(
            100,
            draw = { worker, _, _ ->
                check(worker.inUse.incrementAndGet() == 1)
                Thread.sleep(1)
                worker.inUse.decrementAndGet()
            },
            use = { _, _ -> },
        )
    }

    @Test
    fun aFailureStopsAllDrawing() {
        val running = AtomicInteger()
        val drawing: (Int, Int, Int) -> Unit = { _, _, i ->
            running.incrementAndGet()
            try {
                Thread.sleep(2)
                if (i == 20) throw IllegalStateException("frame 20")
            } finally {
                running.decrementAndGet()
            }
        }
        val frames = OrderedFrames(listOf(1, 2, 3), listOf(1, 2, 3, 4))
        val failure = assertThrows(IllegalStateException::class.java) {
            frames.run(100, drawing) { _, _ -> }
        }
        assertEquals("frame 20", failure.message)
        assertEquals(0, running.get())
        assertThrows(UnsupportedOperationException::class.java) {
            frames.run(100, { _, _, _ ->
                running.incrementAndGet()
                Thread.sleep(2)
                running.decrementAndGet()
            }) { i, _ -> if (i == 5) throw UnsupportedOperationException() }
        }
        assertEquals(0, running.get())
    }
}
