package com.mediastudio.app.camera

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType

/**
 * A leaf shutter over the viewfinder: two black blades close and open in 130 ms with a faint white flash.
 * Only drawing changes, so the preview is not laid out again and touches pass through.
 */
@Composable
internal fun ShutterBlink(exposures: Int, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(1f) }
    // Remembered so that returning to the viewfinder does not replay the last shot.
    val first = remember { exposures }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(exposures) {
        if (exposures == first) return@LaunchedEffect
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        progress.snapTo(0f)
        progress.animateTo(1f, tween(130, easing = LinearEasing))
    }
    Canvas(modifier) {
        val p = progress.value
        if (p >= 1f) return@Canvas
        // Closed at the middle of the animation.
        val closed = 1f - kotlin.math.abs(p * 2f - 1f)
        val blade = size.height / 2f * closed
        drawRect(Color.Black, size = size.copy(height = blade))
        drawRect(Color.Black, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - blade), size = size.copy(height = blade))
        if (p > 0.5f) drawRect(Color.White.copy(alpha = 0.35f * (1f - p) * 2f))
    }
}
