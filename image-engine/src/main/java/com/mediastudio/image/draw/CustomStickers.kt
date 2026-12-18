package com.mediastudio.image.draw

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.LruCache
import java.io.File

/**
 * Stickers the user made from their own photos. Each is a 512 px PNG with transparency in the app's
 * files, listed in a small index. They live beside the bundled stickers: [Stickers.of] finds them
 * by id, so every editor can use them like any other sticker.
 */
object CustomStickers {
    const val PREFIX = "mine_"
    private var folder: File? = null
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    @Volatile private var names: Map<String, String>? = null

    /** Call once at start-up with a folder inside the app's own storage. */
    fun install(dir: File) {
        folder = dir
        names = null
        Stickers.made = ::find
    }

    private fun index(): File? {
        val dir = folder ?: return null
        return File(dir, "index.txt")
    }

    @Synchronized
    private fun load(): Map<String, String> {
        names?.let { return it }
        val map = LinkedHashMap<String, String>()
        val file = index() ?: run {
            names = map
            return map
        }
        if (file.exists()) file.readLines().forEach { line ->
            val at = line.indexOf('|')
            if (at > 0) map[line.substring(0, at)] = line.substring(at + 1)
        }
        names = map
        return map
    }

    private fun save(map: Map<String, String>) {
        val file = index() ?: return
        file.parentFile?.mkdirs()
        file.writeText(map.entries.joinToString("\n") { "${it.key}|${it.value.replace('\n', ' ')}" })
    }

    private fun make(id: String, name: String) = Sticker(id, name, StickerCategory.DOODLES, finish = false) {
        picture(0f, 0f, Stickers.SIZE, Stickers.SIZE)
    }

    /** Newest first. */
    @Synchronized
    fun list(): List<Sticker> = load().entries.reversed().map { make(it.key, it.value) }

    @Synchronized
    fun find(id: String): Sticker? = if (id.startsWith(PREFIX)) load()[id]?.let { make(id, it) } else null

    /** Stores [art] as a new sticker and returns it. */
    @Synchronized
    fun add(art: Bitmap, name: String, now: Long = System.currentTimeMillis()): Sticker? {
        val dir = folder ?: return null
        dir.mkdirs()
        val id = PREFIX + now
        val file = File(dir, "$id.png")
        file.outputStream().use { art.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val map = LinkedHashMap(load())
        map[id] = name.ifBlank { "My sticker" }
        names = map
        save(map)
        return make(id, map.getValue(id))
    }

    @Synchronized
    fun remove(id: String) {
        val dir = folder ?: return
        File(dir, "$id.png").delete()
        cache.remove(id)
        val map = LinkedHashMap(load())
        if (map.remove(id) != null) {
            names = map
            save(map)
        }
    }

    /** The sticker's picture, or null when it is not one of the user's. */
    fun bitmap(id: String): Bitmap? {
        if (!id.startsWith(PREFIX)) return null
        cache.get(id)?.let { return it }
        val file = File(folder ?: return null, "$id.png")
        val bitmap = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull() ?: return null
        cache.put(id, bitmap)
        return bitmap
    }
}

/** Draws any sticker, bundled or made, on an Android canvas whose 200 x 200 box is already set up. */
object StickerCanvas {
    /** Bundled fonts for places with no context to hand. Set by the app. */
    @Volatile var fonts: ((String) -> android.graphics.Typeface)? = null

    fun draw(sticker: Sticker, canvas: Canvas) =
        draw(sticker, canvas, fonts ?: { android.graphics.Typeface.DEFAULT })

    fun draw(sticker: Sticker, canvas: Canvas, typeface: (String) -> android.graphics.Typeface) {
        StickerArt.draw(sticker, AndroidPainter(canvas, typeface, CustomStickers.bitmap(sticker.id) ?: PackStickers.bitmap(sticker.id)))
    }
}

/** Turns a photo into a die-cut sticker: the subject, a white border and a soft shadow, on 512 px. */
object StickerMaker {
    const val SIDE = 512
    private const val PAD = 30
    private const val BORDER = 12

    /**
     * [subject] is the photo, with transparency when its background was removed. When
     * [keepBackground] is set the whole photo is kept inside rounded corners.
     */
    fun build(subject: Bitmap, keepBackground: Boolean): Bitmap {
        val room = SIDE - 2 * PAD
        val piece = if (keepBackground) rounded(subject) else trimmed(subject)
        val scale = minOf(room / piece.width.toFloat(), room / piece.height.toFloat())
        val w = (piece.width * scale).toInt().coerceAtLeast(1)
        val h = (piece.height * scale).toInt().coerceAtLeast(1)
        val fitted = Bitmap.createScaledBitmap(piece, w, h, true)
        if (piece !== subject) piece.recycle()
        val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val left = (SIDE - w) / 2f
        val top = (SIDE - h) / 2f - 4f
        val mask = fitted.extractAlpha()
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        // Shadow, then the white border as the silhouette stamped all the way round, then the subject.
        paint.color = 0x40000000
        for (i in 0 until 16) {
            val a = i * Math.PI * 2 / 16
            canvas.drawBitmap(mask, left + (BORDER * Math.cos(a)).toFloat(), top + 7f + (BORDER * Math.sin(a)).toFloat(), paint)
        }
        paint.color = 0xFFFFFFFF.toInt()
        for (ring in intArrayOf(BORDER, BORDER * 2 / 3, BORDER / 3)) for (i in 0 until 16) {
            val a = i * Math.PI * 2 / 16
            canvas.drawBitmap(mask, left + (ring * Math.cos(a)).toFloat(), top + (ring * Math.sin(a)).toFloat(), paint)
        }
        canvas.drawBitmap(mask, left, top, paint)
        canvas.drawBitmap(fitted, left, top, null)
        mask.recycle()
        fitted.recycle()
        return out
    }

    private fun rounded(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val r = minOf(source.width, source.height) * 0.12f
        canvas.drawRoundRect(0f, 0f, source.width.toFloat(), source.height.toFloat(), r, r, paint)
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    /** The subject cropped to where it is visible, so it fills the sticker. */
    private fun trimmed(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        val row = IntArray(w)
        var top = h; var bottom = -1; var left = w; var right = -1
        for (y in 0 until h) {
            source.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w) if ((row[x] ushr 24) > 24) {
                if (y < top) top = y
                if (y > bottom) bottom = y
                if (x < left) left = x
                if (x > right) right = x
            }
        }
        if (bottom < 0) return source
        return Bitmap.createBitmap(source, left, top, right - left + 1, bottom - top + 1)
    }
}

/**
 * The sticker collection bundled with the app: pictures in `assets/stickers/pack/<folder>/`, one
 * folder per shelf. Each picture is a 640 px square with the sticker centred, so it keeps its shape
 * when drawn into the 200 x 200 sticker box. Pictures are read the first time they are shown.
 */
object PackStickers {
    class Group(val key: String, val label: String, val stickers: List<Sticker>)

    private const val ROOT = "stickers/pack"
    private var assets: android.content.res.AssetManager? = null
    private var groupList: List<Group>? = null
    private var folderOf: Map<String, String> = emptyMap()
    private var byId: Map<String, Sticker> = emptyMap()
    private val cache = object : LruCache<String, Bitmap>(40 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun install(manager: android.content.res.AssetManager) {
        assets = manager
        groupList = null
        val before = Stickers.made
        Stickers.made = { id -> before?.invoke(id) ?: find(id) }
    }

    /** "08_planets" becomes "Planets"; "04_art_and_music" becomes "Art and music". */
    fun label(folder: String): String {
        val words = folder.substringAfter('_').replace('_', ' ')
        return words.replaceFirstChar { it.uppercase() }
    }

    @Synchronized
    fun groups(): List<Group> {
        groupList?.let { return it }
        val manager = assets ?: return emptyList()
        val folders = manager.list(ROOT)?.filter { it.firstOrNull()?.isDigit() == true }?.sorted().orEmpty()
        val owner = HashMap<String, String>()
        val all = HashMap<String, Sticker>()
        val result = folders.map { folder ->
            val files = manager.list("$ROOT/$folder")?.filter { it.endsWith(".webp") }?.sorted().orEmpty()
            val name = label(folder)
            val stickers = files.map { file ->
                val stem = file.removeSuffix(".webp")
                val id = "pk_$stem"
                owner[id] = folder
                val number = stem.substringAfterLast('_').trimStart('0').ifEmpty { "0" }
                Sticker(id, "$name $number", StickerCategory.SCRAPBOOK, finish = false) {
                    picture(0f, 0f, Stickers.SIZE, Stickers.SIZE)
                }.also { all[id] = it }
            }
            Group(folder, name, stickers)
        }
        folderOf = owner
        byId = all
        groupList = result
        return result
    }

    fun find(id: String): Sticker? {
        if (!id.startsWith("pk_")) return null
        groups()
        return byId[id]
    }

    fun bitmap(id: String): Bitmap? {
        if (!id.startsWith("pk_")) return null
        cache.get(id)?.let { return it }
        groups()
        val folder = folderOf[id] ?: return null
        val manager = assets ?: return null
        val bitmap = runCatching {
            manager.open("$ROOT/$folder/${id.removePrefix("pk_")}.webp").use { BitmapFactory.decodeStream(it) }
        }.getOrNull() ?: return null
        cache.put(id, bitmap)
        return bitmap
    }
}
