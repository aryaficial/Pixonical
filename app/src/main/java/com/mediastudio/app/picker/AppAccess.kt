package com.mediastudio.app.picker

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.AppDialog
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label

/**
 * One place that knows what the app may read. Photos, videos and sounds are asked for together, so a single
 * answer covers every picker; documents such as PDFs need the separate "all files" switch on Android 11 and later.
 */
object AppAccess {
    /** Everything the media pickers need, in one request. */
    fun mediaPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        )
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO,
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun granted(context: Context, name: String) =
        ContextCompat.checkSelfPermission(context, name) == PackageManager.PERMISSION_GRANTED

    /** True when photos, videos and sounds can all be listed in full. */
    fun mediaGranted(context: Context): Boolean = when {
        // "All files" access already lets the app list every photo, video and sound.
        Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager() -> true
        Build.VERSION.SDK_INT >= 33 -> listOf(
            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO,
        ).all { granted(context, it) }
        else -> granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** True when documents anywhere on the phone can be listed. Below Android 11 the storage permission covers them. */
    fun filesGranted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else granted(context, Manifest.permission.READ_EXTERNAL_STORAGE)

    fun allGranted(context: Context) = mediaGranted(context) && filesGranted(context)

    /** Asks for access the way this Android version allows: the one all-files page, or the storage permission. */
    fun ask(context: Context, launcher: androidx.activity.compose.ManagedActivityResultLauncher<Array<String>, *>) {
        if (Build.VERSION.SDK_INT >= 30) openFilesSettings(context) else launcher.launch(mediaPermissions())
    }

    /** Opens the system page where "all files" is switched on for this app. */
    fun openFilesSettings(context: Context) {
        if (Build.VERSION.SDK_INT < 30) return
        try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}

/**
 * Asks once, the first time the app opens, for everything it reads: on Android 11+ the single all-files
 * switch, below that the storage permission. After that every picker lists files without asking again.
 * If something is declined the pickers still offer the system file chooser and a button to allow it later.
 */
@Composable
fun FirstRunAccess() {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("access", Context.MODE_PRIVATE) }
    var step by remember { mutableStateOf(if (preferences.getBoolean("asked", false)) 3 else 0) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        step = if (!AppAccess.filesGranted(context) && android.os.Build.VERSION.SDK_INT >= 30) 2 else 3
    }
    LaunchedEffect(step) {
        if (step == 0) {
            when {
                AppAccess.filesGranted(context) -> step = 3
                // Android 11 and later: the one "all files" switch covers photos, videos, sounds and documents.
                android.os.Build.VERSION.SDK_INT >= 30 -> step = 2
                else -> {
                    step = 1
                    request.launch(AppAccess.mediaPermissions())
                }
            }
        }
        if (step == 3) preferences.edit().putBoolean("asked", true).apply()
    }
    // Coming back from the settings page ends the question whatever was chosen there.
    LifecycleResumeEffect(step) {
        if (step == 2 && AppAccess.filesGranted(context)) step = 3
        onPauseOrDispose {}
    }
    if (step == 2) AppDialog("Allow access to your files", { step = 3 }) {
        Label("Pixonical works offline and never uploads anything.", size = 14)
        Hint(
            "Switch on \"Allow access to all files\" for Pixonical on the next screen. That one permission covers photos, videos, sounds and documents. " +
                "You can skip this and still choose files with the system file chooser."
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier) {
            AppButton("Not now", { step = 3 })
            AppButton("Open settings", { AppAccess.openFilesSettings(context) }, primary = true)
        }
    }
}
