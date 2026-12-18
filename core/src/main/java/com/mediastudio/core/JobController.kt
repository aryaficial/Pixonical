package com.mediastudio.core

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface JobState {
    data object Idle : JobState

    data class Running(
        val toolId: String,
        val title: String,
        val stage: String,
        /** Real progress in 0..1, or null when it cannot be measured. */
        val fraction: Float?,
        val startedAt: Long,
    ) : JobState

    data class Done(val toolId: String, val outputs: List<File>, val note: String?, val elapsedMs: Long) : JobState
    data class Failed(val toolId: String, val message: String) : JobState
    data class Cancelled(val toolId: String) : JobState
}

/** What a processing block may use. Files created here are published only if the job succeeds. */
class JobContext(val tempDir: File, val progress: Progress) {
    internal val pending = ArrayList<Pair<File, String>>()
    private val notes = ArrayList<String>()
    internal val noteText: String? get() = notes.takeIf { it.isNotEmpty() }?.joinToString("\n")

    fun newOutput(name: String): File {
        val file = File(tempDir, "out-${pending.size}-$name")
        pending.add(file to name)
        return file
    }

    /** Information the user must see, for example that the resolution was reduced. */
    fun note(text: String) {
        notes.add(text)
    }
}

/**
 * Runs one heavy job at a time, which keeps peak memory and codec use predictable.
 * Jobs live in an application scope, so rotating or switching screens does not stop them.
 */
class JobController(
    private val context: Context,
    private val workspace: Workspace,
    private val history: HistoryStore,
    private val settings: SettingsStore,
    private val device: DeviceProfile,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutable = MutableStateFlow<JobState>(JobState.Idle)
    val state: StateFlow<JobState> = mutable
    private var job: Job? = null

    val isBusy: Boolean get() = job?.isCompleted == false

    /**
     * @param expectedBytes rough output size used for the free-space check.
     * @param workload optional speed measurement: kind and amount of work.
     * @return false if another job is still running.
     */
    @Synchronized
    fun start(
        toolId: String,
        title: String,
        inputName: String,
        expectedBytes: Long = 0,
        workload: Pair<Workload, Double>? = null,
        block: suspend JobContext.() -> Unit,
    ): Boolean {
        if (isBusy) return false
        val started = SystemClock.elapsedRealtime()
        mutable.value = JobState.Running(toolId, title, "Preparing", null, started)
        job = scope.launch {
            var temp: File? = null
            val progress = object : Progress {
                override fun stage(name: String) = mutable.update {
                    if (it is JobState.Running) it.copy(stage = name, fraction = null) else it
                }

                override fun update(fraction: Float?) = mutable.update {
                    if (it !is JobState.Running) return@update it
                    val next = fraction?.coerceIn(0f, 1f)
                    // Skip sub-half-percent changes to avoid needless recomposition.
                    if (next != null && it.fraction != null && next < 1f && next - it.fraction < 0.005f) it
                    else it.copy(fraction = next)
                }
            }
            try {
                workspace.requireSpace(expectedBytes)
                val dir = workspace.tempDir(toolId)
                temp = dir
                val ctx = JobContext(dir, progress)
                if (device.isThermallyThrottled()) {
                    ctx.note("The device is hot, so processing may be slower than usual.")
                }
                ctx.block()
                // A cancelled task never publishes, even if the last step finished normally.
                ensureActive()
                progress.stage("Saving")
                val outputs = withContext(NonCancellable) {
                    ctx.pending.filter { it.first.isFile && it.first.length() > 0 }
                        .map { (file, name) -> workspace.publish(file, name) }
                }
                if (outputs.isEmpty()) throw MediaException("No output was produced.")
                val elapsed = SystemClock.elapsedRealtime() - started
                history.addOutputs(title, outputs)
                workload?.let { settings.recordThroughput(it.first, it.second, elapsed / 1000.0) }
                mutable.value = JobState.Done(toolId, outputs, ctx.noteText, elapsed)
            } catch (e: CancellationException) {
                history.add(inputName, title, 0, JobStatus.CANCELLED, null)
                mutable.value = JobState.Cancelled(toolId)
                throw e
            } catch (e: Throwable) {
                // Includes OutOfMemoryError and UnsatisfiedLinkError, which must not crash the app.
                // Codecs may fail with their own errors while they are being cancelled.
                val cancelled = !isActive
                history.add(inputName, title, 0, if (cancelled) JobStatus.CANCELLED else JobStatus.FAILED, null)
                mutable.value = if (cancelled) JobState.Cancelled(toolId)
                else JobState.Failed(toolId, Errors.describe(e))
            } finally {
                temp?.deleteRecursively()
            }
        }
        return true
    }

    fun cancel() {
        mutable.update { if (it is JobState.Running) it.copy(stage = "Cancelling", fraction = null) else it }
        job?.cancel()
    }

    /** Dismisses a finished result. */
    fun reset() {
        if (!isBusy) mutable.value = JobState.Idle
    }
}
