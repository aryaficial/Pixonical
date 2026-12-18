package com.mediastudio.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class ProcessingMode(val label: String) { QUALITY("Quality"), BALANCED("Balanced"), FAST("Fast") }

enum class ThemeChoice(val label: String) { DARK("Dark"), LIGHT("Light"), SYSTEM("Follow device") }

data class AppSettings(
    /** JPEG, PNG or WEBP. */
    val imageFormat: String = "JPEG",
    val imageQuality: Int = 85,
    /** LOW, MEDIUM or HIGH. */
    val videoQuality: String = "MEDIUM",
    val videoHevc: Boolean = false,
    /** ORIGINAL, M4A, WAV or FLAC. */
    val audioFormat: String = "ORIGINAL",
    val processingMode: ProcessingMode = ProcessingMode.BALANCED,
    /** Persisted tree URI; when set, finished files are also copied there. */
    val exportFolder: String? = null,
    val keepScreenOn: Boolean = true,
    /** Finished exports are also saved to the device (the save location) without a second tap. */
    val autoSaveExports: Boolean = true,
    val theme: ThemeChoice = ThemeChoice.DARK,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val flow: StateFlow<AppSettings> = state
    val current: AppSettings get() = state.value

    private fun read(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            imageFormat = prefs.getString("imageFormat", d.imageFormat)!!,
            imageQuality = prefs.getInt("imageQuality", d.imageQuality),
            videoQuality = prefs.getString("videoQuality", d.videoQuality)!!,
            videoHevc = prefs.getBoolean("videoHevc", d.videoHevc),
            audioFormat = prefs.getString("audioFormat", d.audioFormat)!!,
            processingMode = ProcessingMode.entries.firstOrNull { it.name == prefs.getString("mode", null) }
                ?: d.processingMode,
            exportFolder = prefs.getString("exportFolder", null),
            keepScreenOn = prefs.getBoolean("keepScreenOn", d.keepScreenOn),
            autoSaveExports = prefs.getBoolean("autoSaveExports", d.autoSaveExports),
            theme = ThemeChoice.entries.firstOrNull { it.name == prefs.getString("theme", null) } ?: d.theme,
        )
    }

    fun update(change: (AppSettings) -> AppSettings) {
        val s = change(state.value)
        prefs.edit()
            .putString("imageFormat", s.imageFormat)
            .putInt("imageQuality", s.imageQuality)
            .putString("videoQuality", s.videoQuality)
            .putBoolean("videoHevc", s.videoHevc)
            .putString("audioFormat", s.audioFormat)
            .putString("theme", s.theme.name)
            .putString("mode", s.processingMode.name)
            .putString("exportFolder", s.exportFolder)
            .putBoolean("keepScreenOn", s.keepScreenOn)
            .putBoolean("autoSaveExports", s.autoSaveExports)
            .apply()
        state.value = s
    }

    fun throughput(workload: Workload): Double? =
        prefs.getFloat("speed_${workload.name}", 0f).takeIf { it > 0f }?.toDouble()

    fun recordThroughput(workload: Workload, units: Double, elapsedSeconds: Double) {
        val v = Estimator.blend(throughput(workload), units, elapsedSeconds) ?: return
        prefs.edit().putFloat("speed_${workload.name}", v.toFloat()).apply()
    }

    fun estimate(workload: Workload, units: Double): String {
        val measured = throughput(workload)
        return Estimator.describe(Estimator.seconds(units, measured ?: workload.unitsPerSecondGuess), measured != null)
    }
}
