// android-only
package com.mediastudio.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/**
 * Runs [block] once per item inside one job. A failing item is reported and skipped; its partial
 * outputs are discarded. The job fails only when every item fails. Cancellation stops everything.
 */
suspend fun <T> JobContext.forEach(items: List<T>, name: (T) -> String, block: suspend JobContext.(T) -> Unit) {
    if (items.size == 1) {
        block(items[0])
        return
    }
    val failures = ArrayList<String>()
    items.forEachIndexed { index, item ->
        currentCoroutineContext().ensureActive()
        val outer = progress
        val part = object : Progress {
            override fun stage(name: String) {
                outer.stage("File ${index + 1} of ${items.size} · $name")
                outer.update(index.toFloat() / items.size)
            }

            override fun update(fraction: Float?) {
                outer.update((index + (fraction ?: 0f)) / items.size)
            }
        }
        val dir = File(tempDir, "item$index").apply { mkdirs() }
        val child = JobContext(dir, part)
        try {
            part.stage("Processing")
            child.block(item)
            pending.addAll(child.pending)
            child.noteText?.let { note("${name(item)}: $it") }
            // Only finished outputs need to stay on disk.
            val keep = child.pending.map { it.first.name }.toSet()
            dir.listFiles()?.filter { it.name !in keep }?.forEach { it.deleteRecursively() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            dir.deleteRecursively()
            failures.add("${name(item)}: ${Errors.describe(e)}")
        }
    }
    currentCoroutineContext().ensureActive()
    if (failures.size == items.size) throw MediaException(failures.first())
    note("${items.size - failures.size} of ${items.size} files completed.")
    failures.forEach { note("Failed – $it") }
}
