package com.mediastudio.core

import android.app.ActivityManager
import android.content.Context
import android.media.MediaCodecList
import android.os.Build
import android.os.PowerManager

/** Live view of what this device can handle right now. */
class DeviceProfile(private val context: Context) {
    val cores: Int = Runtime.getRuntime().availableProcessors()

    private fun memory(): ActivityManager.MemoryInfo {
        val info = ActivityManager.MemoryInfo()
        (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(info)
        return info
    }

    fun availableRam(): Long = memory().availMem

    /**
     * Largest bitmap (in pixels) that should be decoded. Bitmaps and OpenCV buffers live in
     * native memory, and a job needs several copies, so budget about 24 bytes per pixel.
     */
    fun maxImagePixels(): Int {
        val m = memory()
        val usable = (m.availMem - m.threshold).coerceAtLeast(128L * 1024 * 1024)
        return (usable / 2 / 24).coerceIn(4_000_000L, 50_000_000L).toInt()
    }

    fun isThermallyThrottled(): Boolean =
        Build.VERSION.SDK_INT >= 29 &&
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus >=
            PowerManager.THERMAL_STATUS_SEVERE

    fun hasEncoder(mime: String): Boolean =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) }
        }

    fun summary(): String {
        val m = memory()
        return "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · $cores cores · " +
            "${Format.bytes(m.totalMem)} RAM · H.264 ${yes(hasEncoder("video/avc"))} · HEVC ${yes(hasEncoder("video/hevc"))}"
    }

    private fun yes(b: Boolean) = if (b) "yes" else "no"
}
