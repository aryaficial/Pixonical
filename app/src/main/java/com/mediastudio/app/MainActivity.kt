package com.mediastudio.app

import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.mediastudio.app.camera.CameraScreen
import com.mediastudio.app.screens.HistoryScreen
import com.mediastudio.app.screens.HomeScreen
import com.mediastudio.app.screens.SettingsScreen
import com.mediastudio.app.screens.ToolRoute
import com.mediastudio.app.screens.ToolsScreen
import com.mediastudio.app.studio.audio.AudioScreen
import com.mediastudio.app.studio.collage.CollageScreen
import com.mediastudio.app.studio.pdf.PdfScreen
import com.mediastudio.app.studio.photo.PhotoScreen
import com.mediastudio.app.studio.video.VideoScreen
import com.mediastudio.app.studio.visual.VisualScreen
import com.mediastudio.app.ui.AppTheme
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.JobState
import com.mediastudio.core.ThemeChoice

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val services = (application as MediaStudioApp).services
        // Right for the first frame in every case except "follow device" on a light device.
        Ui.dark = services.settings.current.theme != ThemeChoice.LIGHT
        setContent {
            ApplyTheme(services)
            AppTheme {
                KeepScreenOn(services)
                Box(Modifier.fillMaxSize().background(Ui.Surface).safeDrawingPadding()) {
                    val picker = androidx.compose.runtime.remember { com.mediastudio.app.picker.PickerHost() }
                    androidx.compose.runtime.CompositionLocalProvider(com.mediastudio.app.picker.LocalPickerHost provides picker) {
                        AppNavigation(services)
                        com.mediastudio.app.picker.FirstRunAccess()
                        com.mediastudio.app.picker.PickerOverlay(picker)
                    }
                }
            }
        }
    }

    /** Keeps the colours and the system bars in step with the chosen theme. */
    @Composable
    private fun ApplyTheme(services: Services) {
        val settings by services.settings.flow.collectAsStateWithLifecycle()
        val device = isSystemInDarkTheme()
        val dark = when (settings.theme) {
            ThemeChoice.DARK -> true
            ThemeChoice.LIGHT -> false
            ThemeChoice.SYSTEM -> device
        }
        SideEffect { Ui.dark = dark }
        // Reading Ui.dark here runs this again once the colours have changed.
        val bars = Ui.Surface.toArgb()
        val light = !Ui.isDark
        SideEffect {
            window.setBackgroundDrawable(ColorDrawable(bars))
            // Ignored from Android 15, where the content behind the bars supplies their colour.
            @Suppress("DEPRECATION")
            window.statusBarColor = bars
            @Suppress("DEPRECATION")
            window.navigationBarColor = bars
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }
    }
}

@Composable
private fun KeepScreenOn(services: Services) {
    val state by services.jobs.state.collectAsStateWithLifecycle()
    val settings by services.settings.flow.collectAsStateWithLifecycle()
    val view = LocalView.current
    val keep = settings.keepScreenOn && state is JobState.Running
    DisposableEffect(keep) {
        view.keepScreenOn = keep
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
private fun AppNavigation(services: Services) {
    val navigation = rememberNavController()
    // Ignore repeated taps while a screen is already closing.
    val back: () -> Unit = { if (navigation.previousBackStackEntry != null) navigation.popBackStack() }
    val open: (String) -> Unit = { route -> navigation.navigate(route) { launchSingleTop = true } }
    NavHost(
        navigation,
        startDestination = "home",
        enterTransition = { fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 24 } },
        exitTransition = { fadeOut(tween(160)) },
        popEnterTransition = { fadeIn(tween(240)) },
        popExitTransition = { fadeOut(tween(160)) },
    ) {
        composable("home") { HomeScreen(services, open) }
        composable("camera") {
            CameraScreen(back) { photo ->
                services.pendingPhoto = photo
                open(Studio.PHOTO.route)
            }
        }
        composable("tools") { ToolsScreen(open, back) }
        composable("history") { HistoryScreen(services, back) }
        composable("settings") { SettingsScreen(services, back) }
        composable(Studio.PHOTO.route) { PhotoScreen(back) }
        composable(Studio.VIDEO.route) { VideoScreen(back) }
        composable(Studio.AUDIO.route) { AudioScreen(back) }
        composable(Studio.PDF.route) { PdfScreen(back) }
        composable(Studio.COLLAGE.route) { CollageScreen(back) }
        composable(Studio.ASCII.route) { com.mediastudio.app.studio.ascii.AsciiScreen(back) }
        composable(Studio.VISUAL.route) { VisualScreen(back) }
        composable("tool/{id}") { entry ->
            val tool = Tool.of(entry.arguments?.getString("id"))
            if (tool == null) back() else ToolRoute(tool, back)
        }
    }
}
