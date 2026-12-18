package com.mediastudio.video

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.mediastudio.audio.AudioDecoder
import com.mediastudio.audio.AudioInfo
import com.mediastudio.audio.AudioOutput
import com.mediastudio.audio.AudioTools
import com.mediastudio.audio.intOr
import com.mediastudio.audio.openTrack
import com.mediastudio.audio.retime
import com.mediastudio.audio.reverse
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** [width] and [height] are as stored; [display] accounts for rotation. */
data class VideoInfo(
    val width: Int,
    val height: Int,
    val rotation: Int,
    val durationUs: Long,
    val fps: Double,
    val bitrate: Int,
    val mime: String,
    val audio: AudioInfo?,
) {
    val display: VideoSize
        get() = if (rotation % 180 == 0) VideoSize(width, height) else VideoSize(height, width)
    val seconds: Double get() = durationUs / 1_000_000.0
}

data class VideoOptions(val hevc: Boolean, val keepAudio: Boolean, val maxFps: Int?)

data class CompressVideo(
    /** Shorter side of the output, or null to keep the size. */
    val shortSide: Int?,
    val quality: VideoQuality,
    /** Overrides quality when set. */
    val bitrateKbps: Int?,
    val targetBytes: Long?,
    val options: VideoOptions,
)

data class ResizeVideo(val target: VideoSize, val mode: ScaleMode, val options: VideoOptions)

/** Audio to copy into an output, limited to a range of its own timeline. */
internal class SoundTrack(val uri: Uri, val startUs: Long = 0, val endUs: Long = Long.MAX_VALUE)

class VideoTools(internal val context: Context, private val audioTools: AudioTools) {

    suspend fun probe(uri: Uri): VideoInfo = withContext(Dispatchers.IO) {
        val (extractor, format) = openTrack(context, uri, "video/")
            ?: throw MediaException("This file has no video track.")
        // The sound is described from the same reading of the file, which is not opened twice.
        val audio = try {
            (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?.let { AudioDecoder.describe(it) }
        } finally {
            extractor.release()
        }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            fun meta(key: Int) = retriever.extractMetadata(key)
            val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else (meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
            var fps = try {
                format.intOr(MediaFormat.KEY_FRAME_RATE, 0).toDouble()
            } catch (_: ClassCastException) {
                format.getFloat(MediaFormat.KEY_FRAME_RATE).toDouble()
            }
            if (fps <= 0 && Build.VERSION.SDK_INT >= 28 && duration > 0) {
                val count = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toDoubleOrNull()
                if (count != null) fps = count * 1_000_000 / duration
            }
            val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            VideoInfo(
                width = format.getInteger(MediaFormat.KEY_WIDTH),
                height = format.getInteger(MediaFormat.KEY_HEIGHT),
                rotation = ((rotation % 360) + 360) % 360,
                durationUs = duration,
                fps = if (fps in 1.0..240.0) fps else 30.0,
                bitrate = meta(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0,
                mime = format.getString(MediaFormat.KEY_MIME).orEmpty(),
                audio = audio,
            )
        } catch (e: IllegalArgumentException) {
            throw MediaException("This video is corrupted or not supported.", e)
        } catch (e: RuntimeException) {
            throw MediaException("This video is corrupted or not supported.", e)
        } finally {
            retriever.release()
        }
    }

    internal fun mimeFor(hevc: Boolean) =
        if (hevc) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC

    internal fun coded(display: VideoSize, rotation: Int) =
        if (rotation % 180 == 0) display else VideoSize(display.height, display.width)

    /** Video bitrate for a compression request, or null if its target size cannot be reached. */
    fun plannedBitrate(info: VideoInfo, request: CompressVideo, size: VideoSize, fps: Double): Int? {
        val audioRate = if (request.options.keepAudio && info.audio != null) 128_000 else 0
        val target = request.targetBytes
        return when {
            target != null -> VideoMath.bitrateForTarget(target, info.seconds, audioRate)
            request.bitrateKbps != null -> request.bitrateKbps.coerceIn(100, 80_000) * 1000
            else -> {
                val preset = VideoMath.bitrate(size, fps, request.quality, request.options.hevc)
                // Never aim above the source, otherwise "compression" can enlarge the file.
                val ceiling = ((info.bitrate - audioRate) * 0.85).toInt()
                if (info.bitrate > 0 && ceiling >= 150_000) min(preset, ceiling) else preset
            }
        }
    }

    suspend fun compress(job: JobContext, source: SourceFile, request: CompressVideo): Unit = withContext(Dispatchers.Default) {
        job.progress.stage("Analysing video")
        val info = probe(source.uri)
        val shortSide = min(info.display.width, info.display.height)
        val wanted = request.shortSide?.takeIf { it < shortSide }
            ?.let { VideoMath.forShortSide(info.display, it) } ?: info.display
        val mime = mimeFor(request.options.hevc)
        val size = Encoders.supportedSize(mime, coded(wanted, info.rotation))
        val fps = request.options.maxFps?.let { min(it.toDouble(), info.fps) } ?: info.fps
        val bitrate = plannedBitrate(info, request, size, fps)
            ?: throw MediaException("The target size is too small for a video of this length.")
        val file = job.newOutput("${Format.baseName(source.name)}-compressed.mp4")
        val sound = if (request.options.keepAudio) copiedSound(job, source.uri, info) else null
        transcode(
            job, source.uri, file, EncodeSpec(size, bitrate, fps.roundToInt(), mime, info.rotation), sound,
            timing = { DirectTiming(maxFps = request.options.maxFps) },
        )
        if (source.size > 0) {
            job.note("${Format.bytes(source.size)} → ${Format.bytes(file.length())}")
            if (file.length() >= source.size) {
                job.note("The result is not smaller. Lower the quality or resolution.")
            }
        }
    }

    suspend fun resize(job: JobContext, source: SourceFile, request: ResizeVideo): Unit = withContext(Dispatchers.Default) {
        job.progress.stage("Analysing video")
        val info = probe(source.uri)
        if (request.target.width !in 64..7680 || request.target.height !in 64..7680) {
            throw MediaException("Width and height must be between 64 and 7680.")
        }
        val mime = mimeFor(request.options.hevc)
        val codedTarget = coded(request.target, info.rotation)
        val size = Encoders.supportedSize(mime, codedTarget)
        if (size != codedTarget) job.note("Size adjusted to ${coded(size, info.rotation)} for this encoder.")
        val fps = request.options.maxFps?.let { min(it.toDouble(), info.fps) } ?: info.fps
        val bitrate = VideoMath.bitrate(size, fps, VideoQuality.HIGH, request.options.hevc)
        val scale = VideoMath.quadScale(coded(info.display, info.rotation), codedTarget, request.mode)
        val shown = coded(size, info.rotation)
        val file = job.newOutput("${Format.baseName(source.name)}-${shown.width}x${shown.height}.mp4")
        val sound = if (request.options.keepAudio) copiedSound(job, source.uri, info) else null
        transcode(
            job, source.uri, file, EncodeSpec(size, bitrate, fps.roundToInt(), mime, info.rotation), sound,
            scale = scale, timing = { DirectTiming(maxFps = request.options.maxFps) },
        )
    }

    /** Removes the sound without touching the picture data. */
    suspend fun mute(job: JobContext, source: SourceFile): Unit = withContext(Dispatchers.Default) {
        job.progress.stage("Analysing video")
        val info = probe(source.uri)
        if (info.audio == null) throw MediaException("This video already has no sound.")
        copy(job, source, info, "${Format.baseName(source.name)}-muted", keepAudio = false)
        job.note("Sound removed. The picture was copied without re-encoding.")
    }

    suspend fun changeFrameRate(job: JobContext, source: SourceFile, fps: Int, hevc: Boolean): Unit =
        withContext(Dispatchers.Default) {
            if (fps !in 1..120) throw MediaException("Choose a frame rate from 1 to 120.")
            job.progress.stage("Analysing video")
            val info = probe(source.uri)
            val (mime, size) = encoderFor(info, hevc)
            val ratio = (fps / info.fps).coerceIn(0.1, 4.0).pow(0.6)
            val bitrate = (matchingBitrate(info, size, info.fps) * ratio).toInt().coerceAtLeast(150_000)
            transcode(
                job, source.uri, job.newOutput("${Format.baseName(source.name)}-${fps}fps.mp4"),
                EncodeSpec(size, bitrate, fps, mime, info.rotation), copiedSound(job, source.uri, info),
                timing = { SlotTiming.atRate(fps.toDouble()) },
            )
            if (fps > info.fps + 0.5) {
                job.note("Frames were repeated to reach $fps fps; no new motion is invented.")
            }
        }

    suspend fun changeSpeed(
        job: JobContext, source: SourceFile, speed: Double, keepPitch: Boolean, keepAudio: Boolean,
    ): Unit = withContext(Dispatchers.Default) {
        if (speed !in 0.1..10.0) throw MediaException("Choose a speed between 0.1× and 10×.")
        job.progress.stage("Analysing video")
        val info = probe(source.uri)
        val sound = if (keepAudio && info.audio != null) {
            val temp = File(job.tempDir, "speed.m4a")
            audioTools.retime(job, source.uri, temp, speed, keepPitch)
            SoundTrack(Uri.fromFile(temp))
        } else null
        // Faster playback packs frames closer together; drop the excess.
        val cap = info.fps.roundToInt().coerceIn(30, 60)
        val fps = (info.fps * speed).coerceIn(1.0, cap.toDouble())
        val (mime, size) = encoderFor(info)
        val label = speed.toString().removeSuffix(".0")
        transcode(
            job, source.uri, job.newOutput("${Format.baseName(source.name)}-${label}x.mp4"),
            EncodeSpec(size, matchingBitrate(info, size, info.fps), fps.roundToInt().coerceAtLeast(1), mime, info.rotation),
            sound, timing = { DirectTiming(speed, cap) },
            outputDurationUs = (info.durationUs / speed).toLong(),
        )
        if (info.fps * speed < 20) job.note("Slow motion plays the original frames longer; no frames are invented.")
    }

    /**
     * Plays a video backwards. A temporary copy in which every frame stands alone is made first,
     * then its frames are decoded from last to first.
     */
    suspend fun reverse(job: JobContext, source: SourceFile, keepAudio: Boolean): Unit =
        reverseRange(job, source.uri, keepAudio, 0, Long.MAX_VALUE) {
            job.newOutput("${Format.baseName(source.name)}-reversed.mp4")
        }

    /**
     * Writes the part of [uri] between [startUs] and [endUs] backwards into the file given by
     * [target].
     */
    suspend fun reverseRange(
        job: JobContext, uri: Uri, keepAudio: Boolean, startUs: Long, endUs: Long, target: () -> File,
    ): Unit =
        withContext(Dispatchers.Default) {
            job.progress.stage("Analysing video")
            val info = probe(uri)
            val length = (min(endUs, info.durationUs.takeIf { it > 0 } ?: endUs) - startUs).coerceAtLeast(0)
            val seconds = if (endUs == Long.MAX_VALUE) info.seconds else length / 1_000_000.0
            val (mime, size) = encoderFor(info)
            val normal = matchingBitrate(info, size, info.fps)
            val intermediate = (size.width.toDouble() * size.height * info.fps * 0.35)
                .toLong().coerceIn(normal.toLong(), 80_000_000L).toInt()
            val needed = VideoMath.estimateBytes(intermediate + normal, 128_000, seconds) + 100L * 1024 * 1024
            if (job.tempDir.usableSpace < needed) {
                throw MediaException(
                    "Reversing this video needs about ${Format.bytes(needed)} of free space. Trim it first."
                )
            }
            val sound = if (keepAudio && info.audio != null) {
                val temp = File(job.tempDir, "reversed.m4a")
                audioTools.reverse(job, uri, temp, startUs, endUs)
                SoundTrack(Uri.fromFile(temp))
            } else null
            val standalone = File(job.tempDir, "frames.mp4")
            val file = target()
            val fps = info.fps.roundToInt()
            val coroutine = currentCoroutineContext()
            var software = false
            while (true) {
                job.progress.stage("Preparing frames (1 of 2)")
                transcode(
                    job, uri, standalone, EncodeSpec(size, intermediate, fps, mime), null,
                    startUs = startUs, endUs = endUs,
                    timing = { DirectTiming() }, allKeyFrames = true, softwareOnly = software,
                )
                try {
                    coroutine.ensureActive()
                    transcode(
                        job, Uri.fromFile(standalone), file,
                        EncodeSpec(size, normal, fps, mime, info.rotation), sound,
                        timing = { DirectTiming() }, reversed = true, stage = "Reversing (2 of 2)",
                    )
                    break
                } catch (e: NotAllKeyFrames) {
                    coroutine.ensureActive()
                    if (software) throw MediaException("This device's video encoders cannot prepare frames for reversing.", e)
                    software = true
                }
            }
            standalone.delete()
        }

    private suspend fun copy(
        job: JobContext, source: SourceFile, info: VideoInfo, name: String, keepAudio: Boolean,
        start: Long = 0, end: Long = Long.MAX_VALUE,
    ): Remuxer.Result {
        val audio = info.audio
        val webm = (info.mime == "video/x-vnd.on2.vp8" || info.mime == "video/x-vnd.on2.vp9") &&
            (!keepAudio || audio == null || audio.mime == MediaFormat.MIMETYPE_AUDIO_VORBIS ||
                audio.mime == MediaFormat.MIMETYPE_AUDIO_OPUS)
        val sound: Uri? = if (!keepAudio || audio == null) null
        else if (webm) source.uri else prepareAudio(job, source.uri, audio)
        job.progress.stage("Copying video")
        val file = job.newOutput("$name.${if (webm) "webm" else "mp4"}")
        return Remuxer.run(
            context, listOf(RemuxClip(source.uri, sound, start, end)), file, webm, info.rotation,
            currentCoroutineContext(), job.progress,
        )
    }

    /** The codec and size for a re-encode that keeps the source's dimensions. */
    private fun encoderFor(info: VideoInfo, hevc: Boolean = false): Pair<String, VideoSize> {
        val mime = mimeFor(hevc)
        return mime to Encoders.supportedSize(mime, VideoSize(info.width, info.height))
    }

    private fun matchingBitrate(info: VideoInfo, size: VideoSize, fps: Double): Int =
        if (info.bitrate > 0) (info.bitrate * 1.15).toLong().coerceIn(500_000L, 80_000_000L).toInt()
        else VideoMath.bitrate(size, fps, VideoQuality.HIGH, false)

    private suspend fun copiedSound(job: JobContext, uri: Uri, info: VideoInfo): SoundTrack? =
        info.audio?.let { SoundTrack(prepareAudio(job, uri, it)) }

    /** Retries with a software encoder when the hardware one fails part way. */
    internal suspend fun <T> withEncoderFallback(job: JobContext, file: File, block: (software: Boolean) -> T): T {
        val coroutine = currentCoroutineContext()
        return try {
            block(false)
        } catch (e: NotAllKeyFrames) {
            throw e
        } catch (e: IllegalStateException) {
            // MediaCodec.CodecException is a subclass; so is cancellation, which is rethrown here.
            coroutine.ensureActive()
            job.note("The hardware encoder failed, so the software encoder was used.")
            file.delete()
            block(true)
        }
    }

    /** Runs [block] with an open writer and releases everything afterwards. */
    internal fun <T> writing(
        file: File, spec: EncodeSpec, sound: SoundTrack?, software: Boolean, allKeyFrames: Boolean = false,
        block: (VideoWriter) -> T,
    ): T {
        val audio = sound?.let { AudioPassthrough.open(context, it.uri, it.startUs, it.endUs) }
        try {
            return VideoWriter(file, spec, audio, sound?.startUs ?: 0, software, allKeyFrames).use(block)
        } finally {
            audio?.close()
        }
    }

    /** Runs [block] with a decoder for [uri]. A GL context must be current. */
    internal fun <T> reading(
        uri: Uri, startUs: Long = 0, endUs: Long = Long.MAX_VALUE, reversed: Boolean = false,
        block: (VideoReader, DecoderSurface) -> T,
    ): T {
        val surface = DecoderSurface()
        try {
            return VideoReader(context, uri, surface, startUs, endUs, reversed).use { block(it, surface) }
        } finally {
            surface.release()
        }
    }

    private suspend fun transcode(
        job: JobContext, uri: Uri, file: File, spec: EncodeSpec, sound: SoundTrack?,
        startUs: Long = 0, endUs: Long = Long.MAX_VALUE,
        scale: Pair<Float, Float> = 1f to 1f,
        timing: () -> FrameTiming,
        outputDurationUs: Long? = null,
        allKeyFrames: Boolean = false,
        reversed: Boolean = false,
        softwareOnly: Boolean = false,
        stage: String = "Encoding video",
    ) {
        val coroutine = currentCoroutineContext()
        val hardware = withEncoderFallback(job, file) { fallback ->
            writing(file, spec, sound, fallback || softwareOnly, allKeyFrames) { writer ->
                reading(uri, startUs, endUs, reversed) { reader, surface ->
                    val length = (if (endUs == Long.MAX_VALUE) reader.durationUs else endUs) - startUs
                    val drawer = FrameDrawer()
                    job.progress.stage(stage)
                    Pipeline.run(reader, writer, timing(), coroutine, job.progress, startUs, length) {
                        drawer.draw(surface, scale)
                    }
                    job.progress.stage("Finalising")
                    writer.finish(outputDurationUs ?: length)
                    writer.hardware
                }
            }
        }
        if (!hardware && !softwareOnly) job.note("Software encoding was used; this is slower.")
    }

    /** MP4-compatible audio is copied untouched; other codecs are converted to AAC first. */
    internal suspend fun prepareAudio(job: JobContext, uri: Uri, audio: AudioInfo): Uri {
        if (AudioPassthrough.fitsMp4(audio.mime)) return uri
        job.progress.stage("Converting audio to AAC")
        val temp = File(job.tempDir, "audio.m4a")
        audioTools.transcode(job, uri, temp, AudioOutput.M4A)
        return Uri.fromFile(temp)
    }

    /** One upright frame, scaled so its longer side is at most [maxSide]. */
    suspend fun frame(uri: Uri, seconds: Float, maxSide: Int = 720): Bitmap = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val full = retriever.getFrameAtTime((seconds * 1_000_000).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)
                ?: throw MediaException("No frame could be read at that time.")
            val scale = min(1f, maxSide.toFloat() / max(full.width, full.height))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    full, (full.width * scale).roundToInt(), (full.height * scale).roundToInt(), true
                )
            } else full
            if (scaled.config == Bitmap.Config.ARGB_8888) scaled
            else scaled.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw MediaException("No frame could be read at that time.")
        } catch (e: IllegalArgumentException) {
            throw MediaException("This video is corrupted or not supported.", e)
        } finally {
            retriever.release()
        }
    }
}
