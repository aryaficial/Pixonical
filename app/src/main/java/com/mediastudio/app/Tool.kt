package com.mediastudio.app

import androidx.annotation.DrawableRes

enum class Category(val title: String) {
    IMAGE("Image"), VIDEO("Video"), AUDIO("Audio")
}

/** True when every search word appears in [text]. */
private fun containsAll(text: String, query: String): Boolean {
    val low = text.lowercase()
    return query.lowercase().split(' ', '/', '-').filter { it.isNotBlank() }.all { it in low }
}

/** A full editing environment, as opposed to a single purpose [Tool]. */
enum class Studio(
    val route: String,
    val title: String,
    val description: String,
    @DrawableRes val icon: Int,
    /** Extra words the search should find. */
    val keywords: String,
) {
    PHOTO(
        "photo", "Photo editor", "Layers, text, stickers, filters", R.drawable.ic_t_image,
        "image picture crop adjust effect draw brush blur pixelate background removal rotate flip perspective collage",
    ),
    VIDEO(
        "video", "Video editor", "Timeline, transitions, overlays", R.drawable.ic_t_video,
        "clip trim cut split merge join reverse speed text sticker transition filter music movie",
    ),
    AUDIO(
        "audio", "Audio editor", "Cut, join, clean and convert sound", R.drawable.ic_t_audio,
        "trim merge join volume fade record ringtone music",
    ),
    PDF(
        "pdf", "PDF workspace", "Create, merge, arrange and extract", R.drawable.ic_t_pdf,
        "images to pdf merge join pages extract document scan rotate reorder delete",
    ),
    COLLAGE(
        "collage", "Collage maker", "Combine pictures in layouts", R.drawable.ic_t_layers,
        "photos grid layout frames template pictures join combine mosaic",
    ),
    ASCII(
        "ascii", "ASCII maker", "Turn a photo into letters and symbols", R.drawable.ic_t_ascii,
        "ascii text art letters characters symbols numbers typewriter code",
    ),
    VISUAL(
        "visual", "Audio visualiser", "Turn sound into animated video", R.drawable.ic_t_visual,
        "audio to video waveform spectrum equalizer particles music mp4",
    );

    fun matches(query: String): Boolean = containsAll("$title $description $keywords", query)

    companion object {
        fun search(query: String): List<Studio> = entries.filter { it.matches(query) }
    }
}

/** How many files a tool works on. */
enum class Input {
    /** One file, with settings which depend on it. */
    SINGLE,

    /** One file, or several processed one after another with the same settings. */
    BATCH,

    /** The tool asks for its own files. */
    CUSTOM,
}

private val IMAGES = listOf("image/*")
private val VIDEOS = listOf("video/*")
private val SOUND = listOf("audio/*", "video/*")

enum class Tool(
    val category: Category,
    val title: String,
    val description: String,
    @DrawableRes val icon: Int,
    val input: Input,
    val mimes: List<String>,
    /** Extra words the search should find. */
    val keywords: String = "",
) {
    BACKGROUND(Category.IMAGE, "Background Removal", "Cut out the subject", R.drawable.ic_t_cutout, Input.BATCH, IMAGES, "transparent cutout erase png"),
    IMAGE_COMPRESS(Category.IMAGE, "Image Compression", "Make pictures smaller", R.drawable.ic_t_compress, Input.BATCH, IMAGES, "reduce size kb quality"),
    IMAGE_CONVERT(Category.IMAGE, "Image Format Converter", "JPEG, PNG, WebP", R.drawable.ic_t_convert, Input.BATCH, IMAGES, "jpg heic bmp"),
    IMAGE_METADATA(Category.IMAGE, "Metadata Remover", "Delete location and camera data", R.drawable.ic_t_meta, Input.BATCH, IMAGES, "exif gps privacy"),

    VIDEO_COMPRESS(Category.VIDEO, "Video Compression", "Make videos smaller", R.drawable.ic_t_videocompress, Input.BATCH, VIDEOS, "reduce size mb"),
    VIDEO_TO_AUDIO(Category.VIDEO, "Video to Audio", "Save the soundtrack", R.drawable.ic_t_toaudio, Input.BATCH, VIDEOS, "extract m4a wav flac music"),
    VIDEO_FPS(Category.VIDEO, "Frame Rate Converter", "Change frames per second", R.drawable.ic_t_fps, Input.BATCH, VIDEOS, "fps 24 30 60"),
    VIDEO_FRAMES(Category.VIDEO, "Thumbnail / Frame Extractor", "Save pictures from a video", R.drawable.ic_t_frames, Input.SINGLE, VIDEOS, "screenshot still"),
    GIF_MAKER(Category.VIDEO, "GIF Maker", "Video or pictures to GIF", R.drawable.ic_t_gif, Input.BATCH, VIDEOS + IMAGES, "animation text sticker photos"),
    GIF_TO_VIDEO(Category.VIDEO, "GIF to Video", "GIF to MP4", R.drawable.ic_t_gifvideo, Input.BATCH, listOf("image/gif"), "mp4 animation"),

    AUDIO_CONVERT(Category.AUDIO, "Audio Format Converter", "M4A, WAV, FLAC", R.drawable.ic_t_audioconvert, Input.BATCH, SOUND, "aac ogg mp3");

    /** True when every search word appears in the tool's name, description or keywords. */
    fun matches(query: String): Boolean = containsAll("$title $description ${category.title} $keywords", query)

    companion object {
        fun of(id: String?) = entries.firstOrNull { it.name == id }

        /** Matching tools, those whose title matches first. */
        fun search(query: String): List<Tool> =
            entries.filter { it.matches(query) }
                .sortedBy { if (it.title.lowercase().contains(query.trim().lowercase())) 0 else 1 }
    }
}
