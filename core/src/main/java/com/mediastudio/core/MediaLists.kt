package com.mediastudio.core

/** One picture or video of the phone's library. Nothing here is copied or stored. */
data class MediaItem(
    val id: Long,
    val uri: String,
    val name: String,
    val folder: String,
    val folderId: String,
    /** Seconds since 1970. */
    val added: Long,
    val size: Long,
    val durationMs: Long = 0,
    val video: Boolean = false,
)

enum class MediaSort(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    NAME("Name"),
    LARGEST("Largest first"),
    LONGEST("Longest first"),
}

data class MediaFolder(val id: String, val name: String, val count: Int, val cover: MediaItem)

object MediaLists {
    /** Folders, the one with the most recent file first. */
    fun folders(items: List<MediaItem>): List<MediaFolder> =
        items.groupBy { it.folderId }.map { (id, inside) ->
            val newest = inside.maxByOrNull { it.added } ?: inside.first()
            MediaFolder(id, newest.folder.ifBlank { "Other" }, inside.size, newest)
        }.sortedByDescending { it.cover.added }

    /** The files of one folder (or all of them) whose name or folder contains every searched word. */
    fun view(items: List<MediaItem>, folderId: String?, search: String, sort: MediaSort): List<MediaItem> {
        val words = search.trim().split(' ').filter { it.isNotEmpty() }
        val found = items.filter { item ->
            (folderId == null || item.folderId == folderId) &&
                words.all { item.name.contains(it, true) || item.folder.contains(it, true) }
        }
        return when (sort) {
            MediaSort.NEWEST -> found.sortedByDescending { it.added }
            MediaSort.OLDEST -> found.sortedBy { it.added }
            MediaSort.NAME -> found.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            MediaSort.LARGEST -> found.sortedByDescending { it.size }
            MediaSort.LONGEST -> found.sortedByDescending { it.durationMs }
        }
    }

    /** Adds [value] at the end of the selection, or takes it out; the order is the order tapped. */
    fun <T> toggle(selection: List<T>, value: T): List<T> =
        if (value in selection) selection - value else selection + value
}

/** One sound file of the phone's library. */
data class AudioItem(
    val id: Long,
    val uri: String,
    val title: String,
    val artist: String,
    val folder: String,
    /** Seconds since 1970. */
    val added: Long,
    val size: Long,
    val durationMs: Long,
)

enum class AudioSort(val label: String) {
    NEWEST("Newest first"),
    NAME("Name"),
    LONGEST("Longest first"),
    SHORTEST("Shortest first"),
    LARGEST("Largest first"),
}

object AudioLists {
    /** Sounds whose title, artist or folder contains every searched word, in the chosen order. */
    fun view(items: List<AudioItem>, search: String, sort: AudioSort): List<AudioItem> {
        val words = search.trim().split(' ').filter { it.isNotEmpty() }
        val found = items.filter { item ->
            words.all { item.title.contains(it, true) || item.artist.contains(it, true) || item.folder.contains(it, true) }
        }
        return when (sort) {
            AudioSort.NEWEST -> found.sortedByDescending { it.added }
            AudioSort.NAME -> found.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            AudioSort.LONGEST -> found.sortedByDescending { it.durationMs }
            AudioSort.SHORTEST -> found.sortedBy { it.durationMs }
            AudioSort.LARGEST -> found.sortedByDescending { it.size }
        }
    }
}
