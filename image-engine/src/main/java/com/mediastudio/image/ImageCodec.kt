package com.mediastudio.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream

enum class ImageFormat(val label: String, val extension: String, val lossy: Boolean, val alpha: Boolean) {
    JPEG("JPEG", "jpg", true, false),
    PNG("PNG", "png", false, true),
    WEBP("WebP", "webp", true, true),
    WEBP_LOSSLESS("WebP lossless", "webp", false, true);

    companion object {
        fun of(name: String) = entries.firstOrNull { it.name == name } ?: JPEG
    }
}

data class ImageInfo(val width: Int, val height: Int, val mime: String, val orientation: Int)

class DecodedImage(val bitmap: Bitmap, val info: ImageInfo) {
    val downsampled: Boolean get() = bitmap.width.toLong() * bitmap.height < info.width.toLong() * info.height
}

object ImageCodec {
    /** Reads size and orientation without decoding pixels. Width and height are as displayed. */
    suspend fun info(context: Context, uri: Uri): ImageInfo = withContext(Dispatchers.IO) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        SourceFiles.open(context, uri).use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) {
            throw MediaException("This is not a supported image, or the file is corrupted.")
        }
        val mime = options.outMimeType.orEmpty()
        // HEIF decoders apply rotation themselves.
        val orientation = if (mime.contains("hei")) ExifInterface.ORIENTATION_NORMAL else try {
            SourceFiles.open(context, uri).use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        } catch (_: java.io.IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val swap = orientation in 5..8
        ImageInfo(
            width = if (swap) options.outHeight else options.outWidth,
            height = if (swap) options.outWidth else options.outHeight,
            mime = mime,
            orientation = if (orientation in 1..8) orientation else 1,
        )
    }

    /** Decodes an upright sRGB bitmap holding at most [maxPixels] pixels. */
    suspend fun decode(context: Context, uri: Uri, maxPixels: Int): DecodedImage = withContext(Dispatchers.IO) {
        val info = info(context, uri)
        var sample = 1
        while (info.width.toLong() * info.height / (sample.toLong() * sample) > maxPixels) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        var bitmap = SourceFiles.open(context, uri).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw MediaException("The image could not be decoded. It may be corrupted.")
        if (bitmap.config != Bitmap.Config.ARGB_8888) {
            val converted = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw MediaException("This image pixel format is not supported.")
            bitmap.recycle()
            bitmap = converted
        }
        val matrix = orientationMatrix(info.orientation)
        if (!matrix.isIdentity) {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated !== bitmap) bitmap.recycle()
            bitmap = rotated
        }
        DecodedImage(bitmap, info)
    }

    private fun orientationMatrix(orientation: Int) = Matrix().apply {
        when (orientation) {
            2 -> postScale(-1f, 1f)
            3 -> postRotate(180f)
            4 -> postScale(1f, -1f)
            5 -> { postRotate(90f); postScale(-1f, 1f) }
            6 -> postRotate(90f)
            7 -> { postRotate(270f); postScale(-1f, 1f) }
            8 -> postRotate(270f)
        }
    }

    fun encode(bitmap: Bitmap, format: ImageFormat, quality: Int, out: OutputStream) {
        val target = if (!format.alpha && bitmap.hasAlpha()) flatten(bitmap, Color.WHITE) else bitmap
        try {
            @Suppress("DEPRECATION")
            val compressFormat = when (format) {
                ImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
                ImageFormat.PNG -> Bitmap.CompressFormat.PNG
                ImageFormat.WEBP ->
                    if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
                ImageFormat.WEBP_LOSSLESS ->
                    if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP
            }
            // Before Android 11, WebP is lossless only at quality 100.
            val q = if (format == ImageFormat.WEBP_LOSSLESS) 100 else quality.coerceIn(1, 100)
            if (!target.compress(compressFormat, q, out)) throw MediaException("The image could not be encoded.")
        } finally {
            if (target !== bitmap) target.recycle()
        }
    }

    fun flatten(source: Bitmap, color: Int): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        Canvas(result).apply {
            drawColor(color)
            drawBitmap(source, 0f, 0f, null)
        }
        result.setHasAlpha(false)
        return result
    }
}
