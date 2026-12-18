package com.mediastudio.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MixerTest {
    private fun ramp(frames: Int, step: Int = 10) =
        ShortArray(frames * 2) { ((it / 2) * step * if (it % 2 == 0) 1 else -1).toShort() }

    private fun render(mixer: Mixer, from: Long, count: Int) = ShortArray(count * 2).also { mixer.render(from, it, count) }

    @Test
    fun unchangedSoundIsCopiedExactly() {
        val data = ramp(1000)
        val mixer = Mixer(listOf(MixSegment(ArrayPcmSource(data), 0, 1000, 0.0)))
        assertEquals(1000, mixer.length)
        assertArrayEquals(data, render(mixer, 0, 1000))
        assertArrayEquals(data.copyOfRange(200, 400), render(mixer, 100, 100))
    }

    @Test
    fun segmentsArePlacedAddedAndSilentElsewhere() {
        val one = ArrayPcmSource(ShortArray(20) { 100 })
        val mixer = Mixer(listOf(MixSegment(one, 5, 10, 0.0), MixSegment(one, 10, 10, 0.0, gain = 0.5f)))
        val out = render(mixer, 0, 25)
        assertEquals(0, out[0].toInt())
        assertEquals(100, out[5 * 2].toInt())
        assertEquals(150, out[12 * 2].toInt())
        assertEquals(50, out[17 * 2].toInt())
        assertEquals(0, out[22 * 2].toInt())
    }

    @Test
    fun speedFadesAndSplitRenderingAgree() {
        val data = ramp(2000, 5)
        val mixer = Mixer(listOf(MixSegment(ArrayPcmSource(data), 3, 500, 10.0, speed = 1.5, fadeIn = 100, fadeOut = 100)))
        val whole = render(mixer, 0, 600)
        val parts = render(mixer, 0, 137) + render(mixer, 137, 463)
        assertArrayEquals(whole, parts)
        assertEquals(0, whole[3 * 2].toInt())
        // Frame 300 of the segment reads source frame 460.
        assertEquals(460 * 5, whole[(3 + 300) * 2].toInt())
        assertEquals(0, whole[(3 + 499) * 2].toInt())
    }

    @Test
    fun loudPeaksAreRoundedNotWrapped() {
        val loud = ArrayPcmSource(ShortArray(8) { 30000 })
        val out = render(Mixer(List(4) { MixSegment(loud, 0, 4, 0.0) }), 0, 4)
        assertTrue(out.all { it > 29000 })
    }

    @Test
    fun filesAreReadAcrossBlockEdges() {
        val data = ramp(30000, 1)
        val file = File.createTempFile("mix", ".pcm")
        try {
            RawPcmWriter(file).use { it.write(data, data.size); it.finish() }
            FilePcmSource(file).use { source ->
                assertEquals(30000, source.frames)
                val out = ShortArray(20000)
                assertEquals(10000, source.read(7000, out, 10000))
                assertArrayEquals(data.copyOfRange(14000, 34000), out)
                assertEquals(5, source.read(29995, out, 100))
                assertEquals(0, source.read(40000, out, 100))
            }
        } finally {
            file.delete()
        }
    }
}
