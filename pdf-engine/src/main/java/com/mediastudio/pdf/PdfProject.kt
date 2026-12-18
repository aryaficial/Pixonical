package com.mediastudio.pdf

/** A file pages were taken from: one picture, or a PDF document. */
data class PdfSource(val uri: String, val name: String, val isPdf: Boolean, val pageCount: Int = 1)

/** One page of the document being built. [turns] counts extra clockwise quarter turns (0..3). */
data class PdfPageItem(val id: Int, val source: Int, val page: Int, val turns: Int = 0)

/**
 * The page list of the PDF workspace. It only refers to the source files, which are never
 * changed, so undo is a matter of keeping earlier lists.
 */
data class PdfProject(
    val sources: List<PdfSource> = emptyList(),
    val pages: List<PdfPageItem> = emptyList(),
    private val nextId: Int = 1,
) {
    fun source(item: PdfPageItem): PdfSource = sources[item.source]

    /** The chosen pages in document order, or every page when nothing is chosen. */
    fun chosen(ids: Set<Int>): List<PdfPageItem> =
        if (ids.isEmpty()) pages else pages.filter { it.id in ids }

    /** Adds all pages of each file at [at], by default at the end. */
    fun add(files: List<PdfSource>, at: Int = pages.size): PdfProject {
        var id = nextId
        val added = ArrayList<PdfPageItem>()
        val all = ArrayList(sources)
        for (file in files) {
            val count = if (file.isPdf) file.pageCount else 1
            if (count <= 0) continue
            val index = all.size
            all.add(file)
            for (page in 0 until count) added.add(PdfPageItem(id++, index, page))
        }
        if (added.isEmpty()) return this
        val list = ArrayList(pages)
        list.addAll(at.coerceIn(0, pages.size), added)
        return PdfProject(all, list, id)
    }

    fun rotate(ids: Set<Int>, quarterTurns: Int): PdfProject = copy(
        pages = pages.map { if (it.id in ids) it.copy(turns = Math.floorMod(it.turns + quarterTurns, 4)) else it },
    )

    fun remove(ids: Set<Int>): PdfProject = copy(pages = pages.filter { it.id !in ids })

    /** Places a copy of each chosen page directly after it. */
    fun duplicate(ids: Set<Int>): PdfProject {
        var id = nextId
        val list = ArrayList<PdfPageItem>()
        for (item in pages) {
            list.add(item)
            if (item.id in ids) list.add(item.copy(id = id++))
        }
        return copy(pages = list, nextId = id)
    }

    /** Moves every chosen page one place towards the start (-1) or the end (+1). */
    fun shift(ids: Set<Int>, direction: Int): PdfProject {
        val list = ArrayList(pages)
        val order = if (direction < 0) list.indices else list.indices.reversed()
        for (i in order) {
            val to = i + if (direction < 0) -1 else 1
            if (list[i].id in ids && to in list.indices && list[to].id !in ids) {
                list[to] = list[i].also { list[i] = list[to] }
            }
        }
        return copy(pages = list)
    }

    /** Moves one page so that it ends up at position [to]. */
    fun move(id: Int, to: Int): PdfProject {
        val from = pages.indexOfFirst { it.id == id }
        if (from < 0) return this
        val list = ArrayList(pages)
        val item = list.removeAt(from)
        list.add(to.coerceIn(0, list.size), item)
        return copy(pages = list)
    }

    /** Gathers the chosen pages, in their current order, at the start or the end. */
    fun gather(ids: Set<Int>, toStart: Boolean): PdfProject {
        val (picked, rest) = pages.partition { it.id in ids }
        return copy(pages = if (toStart) picked + rest else rest + picked)
    }

    /** Reverses the whole list, or only the positions held by the chosen pages. */
    fun reverse(ids: Set<Int> = emptySet()): PdfProject {
        if (ids.size < 2) return copy(pages = pages.reversed())
        val picked = pages.filter { it.id in ids }.reversed().iterator()
        return copy(pages = pages.map { if (it.id in ids) picked.next() else it })
    }

    companion object {
        /**
         * True when [items] are exactly two or more whole PDF documents, in order and unrotated.
         * Such a list can be joined as complete documents, which also keeps bookmarks and forms.
         */
        fun isPlainMerge(project: PdfProject, items: List<PdfPageItem>): Boolean {
            var i = 0
            var documents = 0
            while (i < items.size) {
                val index = items[i].source
                val source = project.sources[index]
                if (!source.isPdf || i + source.pageCount > items.size) return false
                for (page in 0 until source.pageCount) {
                    val item = items[i + page]
                    if (item.source != index || item.page != page || item.turns != 0) return false
                }
                i += source.pageCount
                documents++
            }
            return documents >= 2
        }
    }
}

object EmbeddedImages {
    /**
     * The file type under which a stored image stream can be saved byte for byte, or null when it
     * has to be decoded. Transparency is held apart from the colour data, so it needs decoding.
     */
    fun rawExtension(filters: List<String>, hasMask: Boolean): String? =
        if (!hasMask && filters == listOf("DCTDecode")) "jpg" else null
}
