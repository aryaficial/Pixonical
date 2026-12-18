package com.mediastudio.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SoundEffectsTest {
    @Test fun hasAThoroughlyChosenSetWithUniqueIds() {
        val all = SoundEffects.all
        assertTrue("only ${all.size}", all.size in 40..60)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.name }.toSet().size)
    }

    @Test fun everyGroupIsStocked() {
        EffectGroup.values().forEach { g -> assertTrue("${g.label} has ${SoundEffects.byGroup(g).size}", SoundEffects.byGroup(g).size >= 4) }
    }

    @Test fun everyEffectIsAudibleShortAndClean() {
        SoundEffects.all.forEach { e ->
            val s = SoundEffects.render(e.id)
            val seconds = s.size / SoundEffects.RATE.toDouble()
            assertTrue("${e.id} length $seconds", seconds in 0.08..6.0)
            val peak = s.maxOf { abs(it.toInt()) }
            assertTrue("${e.id} peak $peak", peak in 20000..32767)
            // The ends are faded, so the effect never clicks.
            assertTrue("${e.id} start", abs(s.first().toInt()) < 2500)
            assertTrue("${e.id} end", abs(s.last().toInt()) < 2500)
            // Not a flat tone of silence: the sound has energy in more than one part of it.
            val rms = Math.sqrt(s.sumOf { it.toDouble() * it } / s.size)
            assertTrue("${e.id} rms $rms", rms > 600)
        }
    }

    @Test fun noTwoEffectsAreTheSameSound() {
        val seen = HashMap<Int, String>()
        SoundEffects.all.forEach { e ->
            val hash = SoundEffects.render(e.id).contentHashCode()
            assertTrue("${e.id} equals ${seen[hash]}", seen.put(hash, e.id) == null)
        }
    }

    @Test fun rendersTheSameEveryTime() {
        assertTrue(SoundEffects.render("airhorn").contentEquals(SoundEffects.render("airhorn")))
    }

    @Test fun wavHeaderIsValid() {
        val s = SoundEffects.render("censor")
        val wav = SoundEffects.wav(s)
        assertEquals(44 + s.size * 2, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
    }
}
