package com.mediastudio.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.random.Random

class GifTest {
    private val width = 80
    private val height = 60

    private fun frames(colors: Int) = List(4) { n ->
        IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            val inside = x in (n * 10) until (n * 10 + 20) && y in 10 until 40
            val shade = if (inside) 200 else ((x + y) % colors) * 3
            0xFF000000.toInt() or (shade shl 16) or (shade shl 8) or (255 - shade)
        }
    }

    private fun encode(frames: List<IntArray>, dither: Dither): ByteArray {
        val out = ByteArrayOutputStream()
        val writer = GifWriter(out, width, height, true, dither)
        frames.forEachIndexed { i, f -> writer.add(f, i * 100_000L) }
        writer.finish(frames.size * 100_000L)
        return out.toByteArray()
    }

    @Test
    fun fewColoursSurviveExactly() {
        val source = frames(20)
        var index = 0
        val count = GifDecoder.decode(encode(source, Dither.STABLE)) { canvas, delay ->
            assertArrayEquals(source[index++], canvas)
            assertEquals(100, delay)
            true
        }
        assertEquals(4, count)
    }

    @Test
    fun manyColoursStayClose() {
        val random = Random(3)
        val source = IntArray(width * height) { i ->
            val x = i % width
            val y = i / width
            0xFF000000.toInt() or ((x * 3) shl 16) or ((y * 4) shl 8) or random.nextInt(60)
        }
        for (dither in Dither.entries) {
            GifDecoder.decode(encode(listOf(source), dither)) { canvas, _ ->
                val error = source.indices.sumOf {
                    kotlin.math.abs((canvas[it] shr 16 and 255) - (source[it] shr 16 and 255)).toLong()
                } / source.size
                assertTrue("$dither error $error", error < 14)
                true
            }
        }
    }

    @Test
    fun identicalFramesAreMerged() {
        val frame = frames(10)[0]
        val delays = ArrayList<Int>()
        GifDecoder.decode(encode(listOf(frame, frame, frame), Dither.NONE)) { _, d -> delays.add(d) }
        assertEquals(listOf(300), delays)
    }

    @Test
    fun longNoiseFillsTheCodeTable() {
        val random = Random(9)
        val data = ByteArray(200_000) { random.nextInt(256).toByte() }
        val out = ByteArrayOutputStream()
        Lzw.encode(data, 8, out)
        val bytes = out.toByteArray()
        val joined = ByteArrayOutputStream()
        var at = 1
        while (bytes[at].toInt() != 0) {
            val n = bytes[at].toInt() and 255
            joined.write(bytes, at + 1, n)
            at += n + 1
        }
        val decoded = ByteArray(data.size)
        Lzw.decode(joined.toByteArray(), joined.size(), 8, decoded)
        assertArrayEquals(data, decoded)
    }

    @Test
    fun damagedInputDoesNotCrash() {
        val good = encode(frames(30), Dither.STABLE)
        for (length in 13 until good.size step 97) {
            try {
                GifDecoder.decode(good.copyOf(length)) { _, _ -> true }
            } catch (_: GifDecoder.Malformed) {
            }
        }
        val random = Random(1)
        repeat(300) {
            val bad = good.copyOf()
            repeat(6) { bad[13 + random.nextInt(bad.size - 13)] = random.nextInt(256).toByte() }
            try {
                GifDecoder.decode(bad) { _, _ -> true }
            } catch (_: GifDecoder.Malformed) {
            }
        }
    }
}
