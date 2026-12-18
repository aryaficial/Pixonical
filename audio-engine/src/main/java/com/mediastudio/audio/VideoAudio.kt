package com.mediastudio.audio

// android-only: uses AudioTools

import android.net.Uri
import com.mediastudio.core.JobContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/** Sound-track processing needed by the video tools. All results are AAC in an .m4a file. */

private fun aacRate(rate: Int) = minOf(rate, 48000)

/** Changes the speed of the audio in [uri], optionally keeping the pitch. */
suspend fun AudioTools.retime(job: JobContext, uri: Uri, target: File, speed: Double, keepPitch: Boolean): Unit =
    withContext(Dispatchers.Default) {
        job.progress.stage("Processing sound")
        var chain: PcmChain? = null
        try {
            AudioDecoder.decode(
                context, uri, onProgress = { job.progress.update(it) },
                onFormat = { rate, channels ->
                    val out = minOf(channels, 2)
                    val outRate = aacRate(rate)
                    val stages = ArrayList<PcmStage>()
                    if (keepPitch) {
                        stages.add(TimeStretchStage(rate, out, speed))
                        if (outRate != rate) stages.add(ResampleStage(rate.toDouble(), outRate.toDouble(), out))
                    } else {
                        stages.add(ResampleStage(rate * speed, outRate.toDouble(), out))
                    }
                    chain = PcmChain(channels, out, stages, createSink(job, target, AudioOutput.M4A, outRate, out))
                },
                onPcm = { data, n -> chain!!.write(data, n) },
            )
            chain!!.finish()
        } finally {
            chain?.close()
        }
    }

/** Writes the audio of [uri] played backwards. */
suspend fun AudioTools.reverse(
    job: JobContext, uri: Uri, target: File, startUs: Long = 0, endUs: Long = Long.MAX_VALUE,
): Unit = withContext(Dispatchers.Default) {
    job.progress.stage("Reversing sound")
    val raw = File(job.tempDir, "reverse.pcm")
    val (rate, channels) = decodeToRaw(uri, raw, startUs, endUs) { job.progress.update(it) }
    val outChannels = minOf(channels, 2)
    val outRate = aacRate(rate)
    val stages = if (outRate == rate) emptyList()
    else listOf(ResampleStage(rate.toDouble(), outRate.toDouble(), outChannels))
    PcmChain(channels, outChannels, stages, createSink(job, target, AudioOutput.M4A, outRate, outChannels)).use { chain ->
        RawPcmReader(raw, channels).use { reader ->
            val block = 8192
            val buffer = ShortArray(block * channels)
            var end = reader.totalFrames
            val total = end.coerceAtLeast(1)
            while (end > 0) {
                ensureActive()
                val frames = minOf(end, block.toLong()).toInt()
                reader.seek(end - frames)
                val exact = if (frames == block) buffer else ShortArray(frames * channels)
                val n = reader.read(exact)
                PcmOrder.reverseFrames(exact, n / channels, channels)
                chain.write(exact, n)
                end -= frames
                job.progress.update(1f - end.toFloat() / total)
            }
        }
        chain.finish()
    }
    raw.delete()
}
