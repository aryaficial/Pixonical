package com.mediastudio.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset

/**
 * How far the user has zoomed into editable media and where it sits. Every editing surface uses
 * this one class, so zooming behaves the same everywhere: the picture can be pinched a little
 * smaller than its fitted size while the fingers are down, and when they lift it springs back to
 * the fitted size and the middle of the view.
 */
class ViewState {
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)

    /** Changed whenever the fingers lift, to start [settle]. */
    var released by mutableIntStateOf(0)
        private set

    fun reset() {
        zoom = 1f
        pan = Offset.Zero
    }

    /** Applies one pinch step. [centre] is the point between the fingers, [middle] the view's centre. */
    fun pinch(factor: Float, centre: Offset, middle: Offset, drag: Offset) {
        val old = zoom
        val next = (old * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        zoom = next
        // Below the fitted size the picture stays in the middle; above it the point under the fingers stays put.
        pan = if (next <= 1f) Offset.Zero else centre - middle - (centre - middle - pan) * (next / old) + drag
    }

    /** Called when the fingers lift. */
    fun lift() {
        if (zoom < 1f) released++
        else if (zoom == 1f) pan = Offset.Zero
    }

    /** Springs from the current framing back to the fitted one. */
    suspend fun settle() {
        val z0 = zoom
        val p0 = pan
        if (z0 >= 1f && p0 == Offset.Zero) return
        val target = if (z0 < 1f) 1f else z0
        Animatable(0f).animateTo(1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) {
            zoom = z0 + (target - z0) * value
            pan = if (z0 < 1f) Offset.Zero else p0 * (1f - value)
        }
        zoom = target
        if (target <= 1f) pan = Offset.Zero
    }

    companion object {
        const val MIN_ZOOM = 0.6f
        const val MAX_ZOOM = 10f
    }
}

/** Runs the spring-back whenever the fingers lift from [state]. Place it beside the zoomable surface. */
@Composable
fun SettleEffect(state: ViewState) {
    LaunchedEffect(state.released) { if (state.released > 0) state.settle() }
}
