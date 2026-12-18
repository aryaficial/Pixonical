package com.mediastudio.image.draw

/** The user's favourite and recently used stickers, kept as lists of ids, newest first. */
object StickerLists {
    const val RECENT_LIMIT = 36

    fun used(recents: List<String>, id: String): List<String> =
        (listOf(id) + recents.filter { it != id }).take(RECENT_LIMIT)

    fun toggle(favourites: List<String>, id: String): List<String> =
        if (id in favourites) favourites - id else listOf(id) + favourites

    fun encode(ids: List<String>): String = ids.joinToString(",")

    fun decode(text: String?): List<String> =
        text.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
}
