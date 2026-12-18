package com.mediastudio.audio

import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcmStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Interleaved stereo noise from a fixed sequence. */
    private fun noise(frames: Int): ShortArray {
        var state = 12345
        return ShortArray(frames * 2) {
            state = state * 1103515245 + 12345
            (state shr 16).toShort()
        }
    }

    private fun feed(sink: (ShortArray, Int) -> Unit, data: ShortArray, step: Int) {
        var at = 0
        while (at < data.size) {
            val n = minOf(step, data.size - at)
            sink(data.copyOfRange(at, at + n), n)
            at += n
        }
    }

    @Test
    fun peaksDoNotDependOnHowTheSoundArrives() {
        val data = noise(48000 + 123)
        val whole = PeakTrack().apply { add(data, data.size); finish() }
        val pieces = PeakTrack()
        feed({ a, n -> pieces.add(a, n) }, data, 1234)
        pieces.finish()
        assertEquals(101, whole.size)
        assertEquals(101, pieces.size)
        assertArrayEquals(whole.outline(0, 101), pieces.outline(0, 101), 0f)
    }

    @Test
    fun outlineMatchesTheWholeFileMeasurement() {
        // 4 s with a different loudness in each second.
        val data = ShortArray(4 * 48000 * 2) { i -> (((i / 96000) + 1) * 5000).toShort() }
        val file = folder.newFile()
        RawPcmWriter(file).use {
            it.write(data, data.size)
            it.finish()
        }
        val expected = RawPcmReader(file, 2).use { Waveform.peaks(it, 2, 8) }
        val track = PeakTrack().apply { add(data, data.size); finish() }
        assertArrayEquals(expected, track.outline(4_000_000, 8), 0f)
    }

    @Test
    fun partsNotYetReadAreFlat() {
        val track = PeakTrack()
        track.add(ShortArray(48000 * 2) { 1000 }, 48000 * 2)
        val outline = track.outline(4_000_000, 8)
        assertTrue(outline[0] > 0f && outline[1] > 0f)
        for (i in 2 until 8) assertEquals(0f, outline[i], 0f)
    }

    @Test
    fun theLoudestNegativeSampleCounts() {
        val data = ShortArray(960)
        data[77] = Short.MIN_VALUE
        val track = PeakTrack().apply { add(data, data.size); finish() }
        assertEquals(1f, track.outline(0, 1)[0], 0f)
    }

    @Test
    fun waveformsAreKeptUnderHashedNames() {
        val directory = folder.newFolder()
        val cache = PeakCache(directory, limit = 3)
        val track = PeakTrack().apply { add(noise(5000), 10000); finish() }
        assertNull(cache.load("content://private/holiday song.mp3|5|6"))
        cache.save("content://private/holiday song.mp3|5|6", track)
        val loaded = cache.load("content://private/holiday song.mp3|5|6")
        assertNotNull(loaded)
        assertArrayEquals(track.outline(0, 11), loaded!!.outline(0, 11), 1f / 32768)
        val names = directory.list()!!
        assertEquals(1, names.size)
        assertTrue(names[0].matches(Regex("[0-9a-f]{64}\\.peaks")))
        assertFalse(directory.listFiles()!![0].readBytes().toString(Charsets.ISO_8859_1).contains("holiday"))
        assertNull("a changed file is measured again", cache.load("content://private/holiday song.mp3|5|7"))
        for (i in 0 until 6) cache.save("other $i", track)
        assertEquals(3, directory.list()!!.size)
    }

    @Test
    fun damagedEntriesAreIgnored() {
        val directory = folder.newFolder()
        val cache = PeakCache(directory)
        cache.save("key", PeakTrack().apply { add(noise(5000), 10000); finish() })
        val file = directory.listFiles()!![0]
        file.writeBytes(file.readBytes().copyOf(15))
        assertNull(cache.load("key"))
        file.writeBytes(ByteArray(40) { 7 })
        assertNull(cache.load("key"))
    }

    @Test
    fun aGrowingFileCanBeReadAsItArrives() {
        val data = noise(48000)
        val state = GrowingPcm(folder.newFile())
        val peaks = PeakTrack()
        val writer = GrowingWriter(state, peaks)
        var released = 0
        val source = GrowingPcmSource(state) { released++ }
        val out = ShortArray(2000)
        assertFalse(source.ready(0, 1000))
        assertEquals(0, source.read(0, out, 1000))
        writer.write(data.copyOfRange(0, 24000 * 2), 24000 * 2)
        assertEquals(24000L, source.frames)
        assertTrue(source.ready(23000, 1000))
        assertFalse(source.ready(23001, 1000))
        assertEquals(1000, source.read(500, out, 1000))
        assertArrayEquals(data.copyOfRange(1000, 3000), out)
        writer.write(data.copyOfRange(24000 * 2, data.size), data.size - 24000 * 2)
        writer.finish()
        writer.close()
        state.end()
        assertEquals(48000L, source.frames)
        assertTrue("past the end of a finished file is ready", source.ready(47500, 1000))
        assertEquals(500, source.read(47500, out, 1000))
        assertEquals(100, peaks.size)
        source.close()
        source.close()
        assertEquals(1, released)
        assertEquals(0, source.read(0, out, 1000))
    }

    @Test
    fun theMixerWaitsOnlyForSoundItWillPlay() {
        val state = GrowingPcm(folder.newFile())
        val writer = GrowingWriter(state, PeakTrack())
        writer.write(ShortArray(24000 * 2) { 8000 }, 24000 * 2)
        GrowingPcmSource(state).use { source ->
            // Half a second has arrived. One piece plays it from 1 s at double speed.
            val mixer = Mixer(listOf(MixSegment(source, 48000, 48000, 0.0, 2.0, 1f, 0, 0)))
            assertTrue("silence before the piece", mixer.ready(0, 48000))
            assertTrue(mixer.ready(48000, 11000))
            assertFalse(mixer.ready(48000 + 12000, 2048))
            assertTrue("silence after the piece", mixer.ready(96000, 2048))
            val muted = Mixer(listOf(MixSegment(source, 0, 96000, 0.0, 1.0, 0f, 0, 0)))
            assertTrue(muted.ready(60000, 2048))
            state.end(IllegalStateException("stopped"))
            assertTrue(mixer.ready(48000 + 12000, 2048))
            assertNotNull(source.failure)
            val out = ShortArray(4096)
            mixer.render(48000, out, 2048)
            assertTrue(abs(out[100].toInt() - 8000) <= 1)
        }
        writer.close()
    }
}
