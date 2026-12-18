package com.mediastudio.audio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/** A sound file used by an audio project. */
data class AudioSource(val uri: String, val name: String, val durationUs: Long)

/** One stretch of a source on the audio editor's single track. */
data class AudioPiece(
    val id: Int,
    val source: AudioSource,
    val inUs: Long,
    val outUs: Long,
    val speed: Float = 1f,
    val keepPitch: Boolean = true,
    val volume: Float = 1f,
    val fadeInUs: Long = 0,
    val fadeOutUs: Long = 0,
    /** Silence before this piece, after the piece before it on the same track. */
    val gapUs: Long = 0,
    /** The layer this piece sits on. Pieces on different tracks play at the same time. */
    val track: Int = 0,
) {
    val durationUs: Long get() = ((outUs - inUs) / speed.toDouble()).roundToLong()
}

/** A short sound effect laid over the track at its own time. */
data class EffectClip(
    val id: Int,
    val effectId: String,
    val name: String,
    /** The file the effect was made into. */
    val uri: String,
    val startUs: Long,
    val lengthUs: Long,
    val volume: Float = 1f,
) {
    val endUs get() = startUs + lengthUs
}

data class PlacedPiece(val index: Int, val piece: AudioPiece, val startUs: Long) {
    val endUs get() = startUs + piece.durationUs

    /** The time in the source file heard at timeline time [timeUs]. */
    fun sourceUs(timeUs: Long): Long {
        val local = (timeUs - startUs).coerceIn(0, piece.durationUs)
        return (piece.inUs + (local * piece.speed.toDouble()).roundToLong()).coerceIn(piece.inUs, piece.outUs)
    }
}

/** Sound pieces played one after another. Every change returns a new project. */
data class AudioProject(
    val pieces: List<AudioPiece> = emptyList(),
    val nextId: Int = 1,
    /** Sound effects over the track. They end where the track ends. */
    val effects: List<EffectClip> = emptyList(),
    /** Beat marks on the timeline, in microseconds, sorted. See [BeatTrack]. */
    val beats: List<Long> = emptyList(),
    /** Layers that are switched off: they are neither played nor exported. */
    val muted: Set<Int> = emptySet(),
) {
    val timeline: List<PlacedPiece> by lazy {
        // Every track plays its pieces one after another, with each piece's silence in front of it.
        val ends = HashMap<Int, Long>()
        pieces.mapIndexed { i, piece ->
            val start = (ends[piece.track] ?: 0L) + piece.gapUs
            ends[piece.track] = start + piece.durationUs
            PlacedPiece(i, piece, start)
        }
    }

    val durationUs: Long get() = timeline.maxOfOrNull { it.endUs } ?: 0L

    /** How many layers there are (at least one). */
    val trackCount: Int get() = max(1, (pieces.maxOfOrNull { it.track } ?: 0) + 1)

    fun piece(id: Int?) = pieces.firstOrNull { it.id == id }
    fun placed(id: Int?) = timeline.firstOrNull { it.piece.id == id }

    /** The piece heard at [timeUs], if any. */
    fun at(timeUs: Long) = timeline.firstOrNull { timeUs >= it.startUs && timeUs < it.endUs }

    /** Adds whole files after the piece [after], or at the end. */
    fun add(sources: List<AudioSource>, after: Int? = null): AudioProject {
        var id = nextId
        val added = sources.map { AudioPiece(id++, it, 0, max(MIN_US, it.durationUs)) }
        val index = pieces.indexOfFirst { it.id == after }
        val list = pieces.toMutableList().also { it.addAll(if (index < 0) it.size else index + 1, added) }
        return copy(pieces = list, nextId = id)
    }

    fun update(piece: AudioPiece) = copy(pieces = pieces.map { if (it.id == piece.id) piece else it })

    /** Cuts the piece under [timeUs] in two. Returns this project if a part would be too short. */
    fun split(timeUs: Long): AudioProject {
        val p = at(timeUs) ?: return this
        return splitPiece(p.piece.id, timeUs)
    }

    /** Cuts one piece in two at [timeUs]. Returns this project if the time is not inside it or a part would be too short. */
    fun splitPiece(id: Int, timeUs: Long): AudioProject {
        val p = placed(id) ?: return this
        if (timeUs < p.startUs || timeUs >= p.endUs) return this
        val local = timeUs - p.startUs
        if (local < MIN_US || p.piece.durationUs - local < MIN_US) return this
        val cut = p.sourceUs(timeUs)
        val first = p.piece.copy(outUs = cut, fadeOutUs = 0)
        val second = p.piece.copy(id = nextId, inUs = cut, fadeInUs = 0, gapUs = 0)
        val list = pieces.toMutableList()
        list[p.index] = first
        list.add(p.index + 1, second)
        return copy(pieces = list, nextId = nextId + 1)
    }

    /** Cuts every piece, on every track, that spans [timeUs]. */
    fun splitAll(timeUs: Long): AudioProject {
        var result = this
        timeline.filter { timeUs > it.startUs && timeUs < it.endUs }.forEach { result = result.splitPiece(it.piece.id, timeUs) }
        return result
    }

    private fun cutAt(fromUs: Long, toUs: Long) = splitAll(fromUs).splitAll(toUs)

    private fun inside(p: PlacedPiece, fromUs: Long, toUs: Long): Boolean {
        val middle = p.startUs + p.piece.durationUs / 2
        return middle >= fromUs && middle < toUs
    }

    /** Puts [list] in order (by track, then start) and works out each piece's silence from the wanted [starts]. */
    private fun settle(list: List<AudioPiece>, starts: Map<Int, Long>): List<AudioPiece> {
        val order = list.withIndex().sortedWith(compareBy({ it.value.track }, { starts[it.value.id] ?: 0L }, { it.index })).map { it.value }
        val ends = HashMap<Int, Long>()
        return order.map { piece ->
            val before = ends[piece.track] ?: 0L
            val start = max(before, starts[piece.id] ?: before)
            ends[piece.track] = start + piece.durationUs
            piece.copy(gapUs = start - before)
        }
    }

    private fun startsOf() = timeline.associate { it.piece.id to it.startUs }

    /** Removes the sound between two times on every track; what follows moves up. */
    fun cut(fromUs: Long, toUs: Long): AudioProject {
        if (toUs <= fromUs) return this
        val split = cutAt(fromUs, toUs)
        val gone = split.timeline.filter { split.inside(it, fromUs, toUs) }.map { it.piece.id }.toSet()
        if (gone.isEmpty()) return this
        val length = toUs - fromUs
        // Effects inside the removed part go with it; later ones move up.
        val moved = split.effects.filterNot { it.startUs >= fromUs && it.startUs < toUs }
            .map { if (it.startUs >= toUs) it.copy(startUs = it.startUs - length) else it }
        val starts = split.startsOf().mapValues { (_, start) -> if (start >= toUs) start - length else start }
        val left = split.pieces.filterNot { it.id in gone }
        return split.copy(pieces = settle(left, starts), effects = moved)
    }

    /** Keeps only the sound between two times. */
    fun keep(fromUs: Long, toUs: Long): AudioProject {
        if (toUs <= fromUs) return this
        val split = cutAt(fromUs, toUs)
        val kept = split.timeline.filter { split.inside(it, fromUs, toUs) }
        if (kept.isEmpty()) return this
        val shifted = split.effects.filter { it.startUs >= fromUs && it.startUs < toUs }.map { it.copy(startUs = it.startUs - fromUs) }
        val starts = kept.associate { it.piece.id to max(0L, it.startUs - fromUs) }
        return split.copy(pieces = settle(kept.map { it.piece }, starts), effects = shifted)
    }

    /** Copies a piece onto the nearest free place on its own track, just after it. */
    fun duplicate(id: Int): AudioProject {
        val placed = placed(id) ?: return this
        val copy = placed.piece.copy(id = nextId, gapUs = 0)
        val base = copy(pieces = pieces + copy, nextId = nextId + 1)
        return base.moveTo(copy.id, copy.track, placed.endUs)
    }

    /** Removes a piece. Later pieces on its track stay where they are. */
    fun remove(id: Int): AudioProject {
        val gone = piece(id) ?: return this
        val after = pieces.firstOrNull { it.track == gone.track && pieces.indexOf(it) > pieces.indexOf(gone) }
        val list = pieces.filterNot { it.id == id }.map {
            if (it.id == after?.id) it.copy(gapUs = it.gapUs + gone.gapUs + gone.durationUs) else it
        }
        return copy(pieces = list)
    }

    fun move(id: Int, to: Int): AudioProject {
        val from = pieces.indexOfFirst { it.id == id }
        if (from < 0) return this
        val target = to.coerceIn(0, pieces.size - 1)
        if (target == from) return this
        return copy(pieces = pieces.toMutableList().also { it.add(target, it.removeAt(from)) })
    }

    /** Sets a piece's range in its source file, keeping it valid. */
    fun trim(id: Int, inUs: Long, outUs: Long): AudioProject {
        val piece = piece(id) ?: return this
        val limit = max(MIN_US, piece.source.durationUs)
        val from = inUs.coerceIn(0, limit - MIN_US)
        return update(piece.copy(inUs = from, outUs = outUs.coerceIn(from + MIN_US, limit)))
    }

    /** Fades the beginning of the first piece and the end of the last. */
    fun fadeEnds(inUs: Long, outUs: Long) = copy(
        pieces = pieces.mapIndexed { i, p ->
            var next = p
            if (i == 0) next = next.copy(fadeInUs = min(inUs, p.durationUs))
            if (i == pieces.lastIndex) next = next.copy(fadeOutUs = min(outUs, p.durationUs))
            next
        }
    )

    /** The same silence between all pieces. */
    fun spaced(gapUs: Long) = copy(pieces = pieces.mapIndexed { i, p ->
        p.copy(gapUs = if (pieces.take(i).none { it.track == p.track }) 0 else gapUs)
    })

    /** Points every piece of one file at another of the same length, for example a cleaned copy. */
    fun swap(uri: String, replacement: AudioSource) = copy(
        pieces = pieces.map { if (it.source.uri == uri) it.copy(source = replacement) else it }
    )

    // ------------------------------------------------------------ effects

    fun effect(id: Int?) = effects.firstOrNull { it.id == id }

    fun addEffect(effectId: String, name: String, uri: String, lengthUs: Long, atUs: Long): AudioProject {
        val start = atUs.coerceIn(0, max(0L, durationUs - MIN_US))
        return copy(effects = effects + EffectClip(nextId, effectId, name, uri, start, lengthUs), nextId = nextId + 1)
    }

    fun updateEffect(clip: EffectClip) = copy(effects = effects.map { if (it.id == clip.id) clip else it })

    fun removeEffect(id: Int) = copy(effects = effects.filterNot { it.id == id })

    fun moveEffect(id: Int, startUs: Long): AudioProject {
        val clip = effect(id) ?: return this
        return updateEffect(clip.copy(startUs = startUs.coerceIn(0, max(0L, durationUs - MIN_US))))
    }

    /** What the mixer has to play. */
    fun needs(): List<SoundNeed> = timeline.filter { it.piece.track !in muted }.map { p ->
        val piece = p.piece
        SoundNeed(
            piece.source.uri, p.startUs, piece.inUs, piece.outUs, piece.speed, piece.keepPitch, piece.volume,
            min(piece.fadeInUs, piece.durationUs), min(piece.fadeOutUs, piece.durationUs),
        )
    } + effects.mapNotNull { e ->
        // An effect that runs past the end of the track is cut off there.
        val room = durationUs - e.startUs
        if (room <= 0 || e.volume <= 0f) null
        else SoundNeed(e.uri, e.startUs, 0, min(room, e.lengthUs), 1f, true, e.volume)
    }

    // ------------------------------------------------------------ timeline editing

    /**
     * Moves the start of a piece by [deltaUs] of timeline time (positive shortens it). The piece cannot get
     * shorter than [MIN_US] or start before its file does; fades are kept inside the new length. By default
     * the end stays where it is, so the silence before the piece changes instead (and cannot go below zero);
     * with [keepEnd] false the later pieces move up instead.
     */
    fun trimStartBy(id: Int, deltaUs: Long, keepEnd: Boolean = true): AudioProject {
        val piece = piece(id) ?: return this
        val speed = piece.speed.toDouble()
        val limited = if (keepEnd) max(deltaUs, -piece.gapUs) else deltaUs
        val wanted = piece.inUs + (limited * speed).roundToLong()
        val from = wanted.coerceIn(0L, max(0L, piece.outUs - (MIN_US * speed).roundToLong()))
        val applied = ((from - piece.inUs) / speed).roundToLong()
        val gap = if (keepEnd) max(0L, piece.gapUs + applied) else piece.gapUs
        return fitFades(update(piece.copy(inUs = from, gapUs = gap)), id)
    }

    /** Moves the end of a piece by [deltaUs] of timeline time (positive lengthens it), within its file. */
    fun trimEndBy(id: Int, deltaUs: Long): AudioProject {
        val piece = piece(id) ?: return this
        val speed = piece.speed.toDouble()
        val wanted = piece.outUs + (deltaUs * speed).roundToLong()
        val to = wanted.coerceIn(piece.inUs + (MIN_US * speed).roundToLong(), max(piece.inUs + 1, piece.source.durationUs))
        val changed = piece.copy(outUs = to)
        val applied = changed.durationUs - piece.durationUs
        // The piece after it on the same track keeps its place; only the silence between them changes.
        val next = pieces.drop(pieces.indexOf(piece) + 1).firstOrNull { it.track == piece.track }
        val list = pieces.map {
            when (it.id) {
                piece.id -> changed
                next?.id -> it.copy(gapUs = max(0L, it.gapUs - applied))
                else -> it
            }
        }
        return fitFades(copy(pieces = list), id)
    }

    private fun fitFades(project: AudioProject, id: Int): AudioProject {
        val piece = project.piece(id) ?: return project
        val length = piece.durationUs
        if (piece.fadeInUs <= length && piece.fadeOutUs <= length) return project
        return project.update(piece.copy(fadeInUs = min(piece.fadeInUs, length), fadeOutUs = min(piece.fadeOutUs, length)))
    }

    /**
     * Where piece [id] belongs when its centre is dropped at [centreUs]: the index it would have after being
     * lifted out, counted by the middles of the other pieces.
     */
    fun dropIndex(id: Int, centreUs: Long): Int {
        var index = 0
        for (placed in timeline) {
            if (placed.piece.id == id) continue
            val middle = placed.startUs + placed.piece.durationUs / 2
            if (centreUs > middle) index++
        }
        return index
    }

    /** The piece under [timeUs], or the nearest one when it falls in a gap. */
    fun nearest(timeUs: Long): PlacedPiece? = at(timeUs) ?: timeline.minByOrNull {
        min(abs(timeUs - it.startUs), abs(timeUs - it.endUs))
    }

    // ------------------------------------------------------------ layers

    private fun free(track: Int, startUs: Long, lengthUs: Long, except: Int?): Boolean =
        timeline.none { it.piece.track == track && it.piece.id != except && startUs < it.endUs && startUs + lengthUs > it.startUs }

    /**
     * The start closest to [wantedUs] where piece [id] fits on [track] without overlapping another piece
     * there, never before zero. Pieces on other tracks do not matter.
     */
    fun placement(id: Int, track: Int, wantedUs: Long): Long {
        val piece = piece(id) ?: return max(0L, wantedUs)
        val length = piece.durationUs
        val want = max(0L, wantedUs)
        if (free(track, want, length, id)) return want
        val others = timeline.filter { it.piece.track == track && it.piece.id != id }
        val candidates = others.flatMap { listOf(it.endUs, it.startUs - length) }.filter { it >= 0 && free(track, it, length, id) }
        return candidates.minByOrNull { abs(it - want) } ?: want
    }

    fun isMuted(track: Int) = track in muted

    fun toggleMute(track: Int): AudioProject = copy(muted = if (track in muted) muted - track else muted + track)

    /** Moves piece [id] to [track] starting at [startUs] (adjusted by [placement] so nothing overlaps). */
    fun moveTo(id: Int, track: Int, startUs: Long): AudioProject {
        val piece = piece(id) ?: return this
        val at = placement(id, track, startUs)
        val starts = startsOf().toMutableMap().also { it[id] = at }
        val list = pieces.map { if (it.id == id) it.copy(track = max(0, track)) else it }
        return copy(pieces = settle(list, starts))
    }

    /**
     * Adds whole files starting at [startUs], each on the first track with room for it (a new track if none
     * has), so that background music and voices can sit over one another.
     */
    fun addAt(sources: List<AudioSource>, startUs: Long, newLayer: Boolean = false): AudioProject {
        var result = this
        // A new layer is asked for explicitly: the first file opens it, the rest go wherever they fit from there.
        var floor = if (newLayer && pieces.isNotEmpty()) trackCount else 0
        for (source in sources) {
            val id = result.nextId
            val length = max(MIN_US, source.durationUs)
            val piece = AudioPiece(id, source, 0, length)
            val base = result.copy(pieces = result.pieces + piece, nextId = id + 1)
            var track = floor
            while (track <= base.trackCount && !base.free(track, max(0L, startUs), length, id)) track++
            result = base.moveTo(id, track, startUs)
            floor = 0
        }
        return result
    }

    companion object {
        const val MIN_US = 50_000L
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f
        const val MAX_VOLUME = 4f
    }
}
