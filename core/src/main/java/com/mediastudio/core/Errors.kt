package com.mediastudio.core

import java.io.FileNotFoundException
import java.io.IOException

/** An error whose message is safe and useful to show to the user. */
class MediaException(message: String, cause: Throwable? = null) : Exception(message, cause)

object Errors {
    /** Converts any failure into an understandable, actionable sentence. Never exposes stack traces. */
    fun describe(error: Throwable): String {
        val text = generateSequence(error) { it.cause }.take(6)
            .joinToString(" ") { "${it.javaClass.name} ${it.message.orEmpty()}" }
        return when {
            error is MediaException -> error.message ?: "The operation failed."
            error is OutOfMemoryError ->
                "Not enough memory. Close other apps or choose a smaller file or resolution."
            text.contains("ENOSPC") || text.contains("No space left") ->
                "Storage is full. Free some space and try again."
            error is SecurityException || text.contains("EACCES") || text.contains("Permission denied") ->
                "Permission to access this file was lost. Select the file again."
            error is FileNotFoundException ->
                "The file could not be opened. It may have been moved or deleted."
            error is UnsatisfiedLinkError ->
                "A processing library could not be loaded on this device."
            text.contains("CodecException") || text.contains("MediaCodec") ->
                "The device codec failed. Try a lower resolution or a different output format."
            text.contains("CvException") ->
                "Image processing failed. The image may be corrupted or too small."
            error is IOException ->
                "The file could not be read or written. It may be corrupted or unavailable."
            error is IllegalArgumentException || error is IllegalStateException ->
                "This file or setting is not supported on this device."
            else -> "The operation failed. Check the file and settings, then try again."
        }
    }
}
