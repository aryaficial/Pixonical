package com.mediastudio.video.timeline

import com.mediastudio.audio.SoundNeed
import kotlin.math.min
import kotlin.math.roundToLong

/** Everything audible in a project, for the preview and the export alike. */
fun VideoProject.sounds(): List<SoundNeed> {
    val result = ArrayList<SoundNeed>()
    val placed = timeline
    placed.forEachIndexed { i, p ->
        val clip = p.clip
        if (!clip.audible) return@forEachIndexed
        // Sound cross-fades while a transition runs.
        result.add(
            SoundNeed(
                clip.media.uri, p.startUs, clip.inUs, clip.outUs, clip.speed, clip.keepPitch, clip.volume,
                fadeInUs = p.overlapUs, fadeOutUs = placed.getOrNull(i + 1)?.overlapUs ?: 0,
            )
        )
    }
    val end = durationUs
    audio.forEach { sound ->
        if (sound.muted || sound.volume <= 0f) return@forEach
        // Sound running past the picture is cut off.
        val room = if (clips.isEmpty()) sound.durationUs else end - sound.startUs
        if (room <= 0) return@forEach
        val length = min(room, sound.durationUs)
        val out = if (length >= sound.durationUs) sound.outUs
        else sound.inUs + (length * sound.speed.toDouble()).roundToLong()
        result.add(
            SoundNeed(
                sound.uri, sound.startUs, sound.inUs, out, sound.speed, sound.keepPitch, sound.volume,
                min(sound.fadeInUs, length), min(sound.fadeOutUs, length),
            )
        )
    }
    return result
}
