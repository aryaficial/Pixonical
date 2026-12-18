package com.mediastudio.audio

// android-only: uses AudioTools

import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.SourceFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class VolumeRequest(
    /** Gain in dB, ignored when [normalizeDb] is set. */
    val gainDb: Float,
    /** Target peak level in dBFS, or null to apply [gainDb]. */
    val normalizeDb: Float?,
    val format: AudioOutput,
)

suspend fun AudioTools.volume(job: JobContext, source: SourceFile, request: VolumeRequest): Unit =
    withContext(Dispatchers.Default) {
        var gain = Loudness.dbToGain(request.gainDb)
        request.normalizeDb?.let { target ->
            job.progress.stage("Measuring peak level")
            var peak = 0f
            AudioDecoder.decode(
                context, source.uri, onProgress = { job.progress.update(it) },
                onFormat = { _, _ -> },
                onPcm = { data, n -> peak = maxOf(peak, Loudness.peak(data, n)) },
            )
            if (peak < 1e-4f) job.note("The audio is silent, so it was not amplified.")
            gain = Loudness.normalizeGain(peak, target)
            job.note(String.format(Locale.US, "Peak was %.1f dBFS.", Loudness.gainToDb(peak)))
        }
        job.note(String.format(Locale.US, "Gain applied: %+.1f dB.", Loudness.gainToDb(gain)))
        val output = resolve(request.format, source.uri)
        val target = job.newOutput("${Format.baseName(source.name)}-volume.${extensionOf(output)}")
        job.progress.stage("Adjusting volume")
        var sink: PcmSink? = null
        try {
            AudioDecoder.decode(
                context, source.uri, onProgress = { job.progress.update(it) },
                onFormat = { rate, channels ->
                    val stages = mutableListOf<PcmStage>(GainStage(gain, channels))
                    // Normalising can never clip, so only manual boosts need the limiter.
                    if (request.normalizeDb == null && gain > 1f) stages.add(LimiterStage(rate, channels))
                    sink = PcmChain(channels, channels, stages, createSink(job, target, output, rate, channels))
                },
                onPcm = { data, n -> sink!!.write(data, n) },
            )
            sink!!.finish()
        } finally {
            sink?.close()
        }
    }
