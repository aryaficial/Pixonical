package com.mediastudio.core

import java.util.Locale

object Format {
    fun bytes(size: Long): String = when {
        size < 0 -> "unknown"
        size < 1024 -> "$size B"
        size < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", size / 1024.0)
        size < 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f MB", size / (1024.0 * 1024))
        else -> String.format(Locale.US, "%.2f GB", size / (1024.0 * 1024 * 1024))
    }

    fun duration(ms: Long): String {
        val total = (ms.coerceAtLeast(0) + 500) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%d:%02d", m, s)
    }

    /** File name without extension, restricted to characters that are safe on any file system. */
    fun baseName(name: String): String {
        val stem = name.substringBeforeLast('.', name)
        val safe = stem.map { if (it.isLetterOrDigit() || it in " -_()") it else '_' }.joinToString("").trim()
        return safe.take(60).ifBlank { "file" }
    }

    fun mimeForName(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "weba" -> "audio/webm"
        "gif" -> "image/gif"
        "m4a" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "flac" -> "audio/flac"
        "pdf" -> "application/pdf"
        "txt" -> "text/plain"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }
}
