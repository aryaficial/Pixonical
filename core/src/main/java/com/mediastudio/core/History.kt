package com.mediastudio.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class JobStatus { COMPLETED, FAILED, CANCELLED }

data class HistoryEntry(
    val id: Long,
    val fileName: String,
    val operation: String,
    val size: Long,
    val status: JobStatus,
    val date: Long,
    /** Absolute path of the output, or null when nothing was produced. */
    val path: String?,
)

/** Small JSON-backed log. Outputs are only deleted when the user asks for it. */
class HistoryStore(context: Context) {
    private val file = File(context.filesDir, "history.json")
    private val state = MutableStateFlow(load())
    val entries: StateFlow<List<HistoryEntry>> = state
    private var lastId = state.value.maxOfOrNull { it.id } ?: 0L

    private fun load(): List<HistoryEntry> = try {
        if (!file.exists()) emptyList() else {
            val array = JSONArray(file.readText())
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                HistoryEntry(
                    id = o.getLong("id"),
                    fileName = o.getString("fileName"),
                    operation = o.getString("operation"),
                    size = o.getLong("size"),
                    status = JobStatus.valueOf(o.getString("status")),
                    date = o.getLong("date"),
                    path = if (o.isNull("path")) null else o.getString("path"),
                )
            }
        }
    } catch (_: Exception) {
        emptyList() // A damaged history file must never stop the app; outputs stay on disk.
    }

    private fun save(list: List<HistoryEntry>) {
        val array = JSONArray()
        list.forEach {
            array.put(
                JSONObject()
                    .put("id", it.id).put("fileName", it.fileName).put("operation", it.operation)
                    .put("size", it.size).put("status", it.status.name).put("date", it.date)
                    .put("path", it.path ?: JSONObject.NULL)
            )
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(array.toString())
        tmp.renameTo(file)
    }

    fun add(fileName: String, operation: String, size: Long, status: JobStatus, path: String?) =
        insert(listOf(entry(fileName, operation, size, status, path)))

    /** Records many outputs with a single write. */
    fun addOutputs(operation: String, files: List<File>) =
        insert(files.map { entry(it.name, operation, it.length(), JobStatus.COMPLETED, it.absolutePath) })

    @Synchronized
    private fun entry(name: String, operation: String, size: Long, status: JobStatus, path: String?) =
        HistoryEntry(++lastId, name, operation, size, status, System.currentTimeMillis(), path)

    @Synchronized
    private fun insert(added: List<HistoryEntry>) {
        var list = added.asReversed() + state.value
        // Trim only failure records; entries that own a file are always kept.
        if (list.size > 300) list = list.filterIndexed { i, e -> i < 300 || e.path != null }
        state.value = list
        save(list)
    }

    @Synchronized
    fun delete(entry: HistoryEntry) {
        entry.path?.let { File(it).delete() }
        val list = state.value.filterNot { it.id == entry.id }
        state.value = list
        save(list)
    }
}
