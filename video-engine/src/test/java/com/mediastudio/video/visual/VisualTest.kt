package com.mediastudio.video.visual

import com.mediastudio.audio.ArrayPcmSource
import com.mediastudio.image.draw.Ink
import com.mediastudio.image.draw.Painter
import com.mediastudio.image.draw.TextAlignment
import com.mediastudio.image.draw.VPath
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualTest {
    private fun tone(hz: Double, seconds: Double, gain: Double = 0.5) =
        ShortArray((48000 * seconds).toInt() * 2) {
            (sin(2 * PI * hz * (it / 2) / 48000) * gain * 32767).toInt().toShort()
        }

    @Test
    fun oneMeasurementPerVideoFrame() {
        val analysis = SoundAnalysis.of(ArrayPcmSource(tone(440.0, 1.51)), 30)
        assertEquals(46, analysis.frames)
        assertEquals(SoundAnalysis.BANDS, analysis.frame(0).bands.size)
        assertEquals(SoundAnalysis.WAVE, analysis.frame(999).wave.size)
    }

    @Test
    fun lowAndHighNotesLandInDifferentBands() {
        fun peak(hz: Double): Int {
            val bands = SoundAnalysis.of(ArrayPcmSource(tone(hz, 1.0)), 30).frame(15).bands
            return bands.indices.maxByOrNull { bands[it] }!!
        }
        assertTrue(peak(100.0) < 20)
        assertTrue(peak(6000.0) > 44)
    }

    @Test
    fun silenceStaysStillAndLoudnessAccumulates() {
        val quiet = SoundAnalysis.of(ArrayPcmSource(ShortArray(96000)), 30).frame(20)
        assertEquals(0f, quiet.level, 0f)
        assertEquals(0f, quiet.drive, 0f)
        assertTrue(quiet.bands.all { it == 0f })
        val loud = SoundAnalysis.of(ArrayPcmSource(tone(220.0, 1.0)), 30)
        assertTrue(loud.frame(29).drive > loud.frame(10).drive)
        assertTrue(loud.frame(29).level > 0.5f)
    }

    /** Fails on any coordinate that is not a number. */
    private class Checker : Painter {
        var drawn = 0
        var depth = 0
        private fun check(path: VPath) {
            for (op in path.ops) assertTrue(op.v.all { !it.isNaN() && !it.isInfinite() })
            drawn++
        }
        override fun fill(path: VPath, ink: Ink) = check(path)
        override fun stroke(path: VPath, ink: Ink, width: Float) {
            assertTrue(width >= 0f)
            check(path)
        }
        override fun text(
            text: String, x: Float, y: Float, size: Float, ink: Ink, font: String, align: TextAlignment,
            outline: Ink?, outlineWidth: Float,
        ) { drawn++ }
        override fun picture(x: Float, y: Float, width: Float, height: Float) { drawn++ }
        override fun save() { depth++ }
        override fun restore() { depth-- }
        override fun translate(x: Float, y: Float) = Unit
        override fun rotate(degrees: Float) = Unit
        override fun scale(x: Float, y: Float) = Unit
        override fun clip(path: VPath) { check(path) }
    }

    @Test
    fun everyStyleDrawsAtEveryShape() {
        val silent = SoundAnalysis.of(ArrayPcmSource(ShortArray(9600)), 30).frame(0)
        for (style in VisualStyle.entries) {
            for (aspect in VisualAspect.entries) {
                for (sound in listOf(silent, SoundAnalysis.example(2f))) {
                    val config = VisualConfig(style, title = "A title", aspect = aspect, strength = 2f)
                    val (w, h) = config.size(360)
                    val painter = Checker()
                    Visuals.draw(painter, config, sound, 12.5f, 0.5f, w.toFloat(), h.toFloat())
                    assertTrue(style.name, painter.drawn > 3)
                    assertEquals(style.name, 0, painter.depth)
                }
            }
        }
    }

    @Test
    fun sizesFollowTheShape() {
        assertEquals(1920 to 1080, VisualConfig(aspect = VisualAspect.WIDE).size(1080))
        assertEquals(1080 to 1920, VisualConfig(aspect = VisualAspect.STORY).size(1080))
        assertEquals(720 to 900, VisualConfig(aspect = VisualAspect.PORTRAIT).size(720))
    }
}
