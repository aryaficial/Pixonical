package com.mediastudio.app.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.studio.video.ActionRow
import com.mediastudio.app.studio.video.GridAction
import com.mediastudio.app.ui.ChoiceTiles
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.IconPicture
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.Ui
import com.mediastudio.image.fx.DitherKind
import com.mediastudio.image.fx.MotionKind
import com.mediastudio.image.fx.PixelPalette
import com.mediastudio.image.fx.PixelStyle
import com.mediastudio.image.studio.Effect
import com.mediastudio.image.studio.EffectUse
import kotlin.math.roundToInt

@Composable
private fun PaletteSwatch(palette: PixelPalette, on: Boolean) {
    Box(
        Modifier.size(46.dp).background(if (on) Ui.AccentSoft else Ui.Raised, RoundedCornerShape(12.dp))
            .border(if (on) 2.dp else 0.dp, if (on) Ui.Accent else Color.Transparent, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val colors = if (palette.colors.isEmpty()) listOf(0xFFFF5A5F, 0xFF3DDC84, 0xFF4C8DFF) else palette.colors.map { it.toLong() and 0xFFFFFFFFL }
        Row(Modifier.size(30.dp, 22.dp)) { colors.forEach { Box(Modifier.weight(1f).size(10.dp, 22.dp).background(Color(it))) } }
    }
}

/**
 * The extra settings of the effects that have them, shown under the chosen effect in the photo and
 * the video editor alike. This is where motion blur, VHS and pixelate keep all their controls, so
 * they need no tools of their own.
 */
@Composable
fun FxExtras(use: EffectUse, set: (EffectUse) -> Unit, done: () -> Unit) {
    @Composable
    fun slide(label: String, index: Int, fallback: Float, range: ClosedFloatingPointRange<Float> = 0f..1f, text: String? = null) {
        val v = use.p(index, fallback)
        SliderRow(label, v, { x -> set(use.with(index, x, fallback)) }, range, text ?: "${(v * 100).roundToInt()}%", onDone = done)
    }
    when (use.effect) {
        Effect.MOTION -> {
            val kinds = MotionKind.entries.toList()
            val icons = listOf(R.drawable.ic_t_motion, R.drawable.ic_t_zoom, R.drawable.ic_t_rotate, R.drawable.ic_t_video)
            ChoiceTiles(kinds, kinds[use.mode.coerceIn(0, 3)], { it.label }, { k -> set(use.copy(mode = k.ordinal)); done() }) { k, on ->
                IconPicture(icons[k.ordinal], on)
            }
            when (use.mode) {
                0 -> slide("Direction", 0, 0f, 0f..180f, "${use.p(0, 0f).roundToInt()}°")
                3 -> slide("Light streaks", 3, 0.6f)
                else -> { slide("Centre across", 1, 0.5f); slide("Centre down", 2, 0.5f) }
            }
        }
        Effect.VHS -> {
            slide("Tracking lines", 0, 0.5f); slide("Tape noise", 1, 0.5f); slide("Color bleed", 2, 0.5f)
            slide("Distortion", 3, 0.4f); slide("Glitch", 4, 0.3f); slide("Scan lines", 5, 0.4f)
            ActionRow(GridAction(R.drawable.ic_t_reorder, "New pattern") { set(use.copy(seed = use.seed + 1)); done() })
        }
        Effect.PIXELATE -> {
            val styles = PixelStyle.entries.toList()
            val icons = mapOf(
                PixelStyle.BLOCKS to R.drawable.ic_t_pixel, PixelStyle.MOSAIC to R.drawable.ic_t_grid,
                PixelStyle.DOTS to R.drawable.ic_t_shape_circle, PixelStyle.BRICKS to R.drawable.ic_t_reorder,
            )
            ChoiceTiles(styles, PixelStyle.of(use.mode), { it.label }, { k -> set(use.copy(mode = k.ordinal)); done() }) { k, on ->
                IconPicture(icons.getValue(k), on)
            }
            slide("Gap", 0, 0f)
            Label("Colors", size = 12, color = Ui.Muted)
            val palette = PixelPalette.of(use.p(2, 0f).roundToInt())
            ChoiceTiles(PixelPalette.entries.toList(), palette, { it.label }, { p -> set(use.with(2, p.ordinal.toFloat(), 0f)); done() }) { p, on ->
                PaletteSwatch(p, on)
            }
            if (palette == PixelPalette.FULL) {
                val levels = use.p(3, 0f).roundToInt()
                SliderRow(
                    "Color levels", levels.toFloat(), { v -> set(use.with(3, if (v < 2f) 0f else v.roundToInt().toFloat(), 0f)) },
                    0f..16f, if (levels < 2) "All" else "$levels", onDone = done,
                )
            }
            Label("Dithering", size = 12, color = Ui.Muted)
            val dither = DitherKind.of(use.p(4, 0f).roundToInt())
            ChoiceTiles(DitherKind.entries.toList(), dither, { it.label }, { d -> set(use.with(4, d.ordinal.toFloat(), 0f)); done() }) { d, on ->
                IconPicture(if (d == DitherKind.NONE) R.drawable.ic_t_close else R.drawable.ic_t_dither, on)
            }
            if (dither != DitherKind.NONE) slide("Dither strength", 1, 0.7f)
            if (palette == PixelPalette.FULL && use.p(3, 0f) < 2f && dither != DitherKind.NONE) {
                Hint("Dithering needs fewer colors: lower the color levels or choose a palette.")
            }
        }
        else -> Unit
    }
}
