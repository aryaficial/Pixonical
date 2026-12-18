package com.mediastudio.app.studio.video

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.CropDrag
import com.mediastudio.image.Region
import com.mediastudio.video.timeline.AnimKind
import com.mediastudio.video.timeline.Loop
import com.mediastudio.video.timeline.LoopKind
import com.mediastudio.video.timeline.Motion
import com.mediastudio.video.timeline.TransitionType

/** Tiles in equal columns; a plain column so that it can sit inside a scrolling panel. */
@Composable
internal fun <T> TileGrid(items: List<T>, columns: Int, tile: @Composable (T, Modifier) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                line.forEach { tile(it, Modifier.weight(1f)) }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A choice with a moving or drawn sample above its name. */
@Composable
internal fun LibraryTile(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit, sample: @Composable () -> Unit) {
    Column(
        modifier.selectable(selected, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(52.dp).clip(Ui.Corner).background(if (selected) Ui.AccentSoft else Ui.Raised)
                .border(2.dp, if (selected) Ui.Accent else Color.Transparent, Ui.Corner).clipToBounds(),
            contentAlignment = Alignment.Center,
        ) { sample() }
        Label(label, size = 10, color = if (selected) Ui.Accent else Ui.Muted, maxLines = 1)
    }
}

/** One clock for a whole library: 0 to 1 is the movement, the rest of the loop holds the end. */
@Composable
internal fun rememberLoop(): State<Float> = rememberInfiniteTransition(label = "samples").animateFloat(
    0f, 1.6f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "clock",
)

/** Moves a small block exactly as the exported video moves the item. Read only while drawing. */
@Composable
internal fun AnimationSample(kind: AnimKind, leaving: Boolean, clock: State<Float>) {
    fun progress(): Float {
        val p = clock.value.coerceAtMost(1f)
        return if (leaving) 1f - p else p
    }
    Box(
        Modifier.size(28.dp).graphicsLayer {
            val s = Motion.state(kind, progress())
            val away = if (leaving && kind.name.startsWith("SLIDE")) -1f else 1f
            alpha = s.alpha.coerceIn(0f, 1f)
            translationX = s.dx * away * size.width * 1.6f
            translationY = s.dy * away * size.height * 1.6f
            scaleX = s.scale * s.scaleX
            scaleY = s.scale
            rotationZ = s.rotation
            transformOrigin = TransformOrigin.Center
        }.drawWithContent {
            val contentScope = this
            val reveal = Motion.state(kind, progress()).reveal
            clipRect(right = size.width * reveal.coerceIn(0f, 1f)) {
                contentScope.drawContent()
            }
        }.clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).background(Ui.AccentFill),
        contentAlignment = Alignment.Center,
    ) { Label("A", size = 15, bold = true, color = Color.White) }
}

/** A small block that moves as the exported video moves the item. Read only while drawing. */
@Composable
internal fun LoopSample(kind: LoopKind, clock: State<Float>) {
    Box(
        Modifier.size(28.dp).graphicsLayer {
            val s = Motion.loop(Loop(kind, 1.2f), clock.value)
            alpha = s.alpha.coerceIn(0f, 1f)
            translationX = s.dx * size.width * 1.6f
            translationY = s.dy * size.height * 1.6f
            scaleX = s.scale * s.scaleX
            scaleY = s.scale
            rotationZ = s.rotation
            transformOrigin = TransformOrigin.Center
        }.clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).background(Ui.AccentFill),
        contentAlignment = Alignment.Center,
    ) { Label("A", size = 15, bold = true, color = Color.White) }
}

/** A sketch of how one picture gives way to the next: grey is the old clip, blue the new one. */
@Composable
internal fun TransitionSample(type: TransitionType?, clock: State<Float>) {
    val old = Ui.Line
    val new = Ui.AccentFill
    Canvas(Modifier.size(width = 44.dp, height = 32.dp).clipToBounds()) {
        val p = clock.value.coerceIn(0f, 1f)
        val w = size.width
        val h = size.height
        val name = type?.name
        drawRect(old)
        if (name == null) return@Canvas
        when {
            name == "FADE_BLACK" || name == "FADE_WHITE" -> {
                if (p >= 0.5f) drawRect(new)
                drawRect(if (name == "FADE_BLACK") Color.Black else Color.White, alpha = 1f - kotlin.math.abs(p * 2 - 1))
            }
            name == "SLIDE_LEFT" -> drawRect(new, Offset(w * (1 - p), 0f))
            name == "SLIDE_RIGHT" -> drawRect(new, Offset(-w * (1 - p), 0f))
            name == "SLIDE_UP" -> drawRect(new, Offset(0f, h * (1 - p)))
            name == "SLIDE_DOWN" -> drawRect(new, Offset(0f, -h * (1 - p)))
            name == "WIPE_LEFT" -> drawRect(new, Offset(w * (1 - p), 0f), Size(w * p, h))
            name == "WIPE_RIGHT" -> drawRect(new, size = Size(w * p, h))
            name == "WIPE_UP" -> drawRect(new, Offset(0f, h * (1 - p)), Size(w, h * p))
            name == "WIPE_DOWN" -> drawRect(new, size = Size(w, h * p))
            name == "ZOOM" -> drawRect(new, Offset(w * (1 - p) / 2, h * (1 - p) / 2), Size(w * p, h * p))
            name == "CIRCLE" -> drawCircle(new, radius = w * 0.65f * p)
            name == "SPIN" -> rotate(360f * p) {
                drawRect(new, Offset(w * (1 - p) / 2, h * (1 - p) / 2), Size(w * p, h * p))
            }
            name == "PIXELATE" -> for (i in 0 until 24) {
                if ((i * 7) % 24 < p * 24) drawRect(new, Offset((i % 6) * w / 6, (i / 6) * h / 4), Size(w / 6, h / 4))
            }
            name == "GLITCH" -> for (i in 0 until 5) {
                val shift = if (p < 1f) w * (1 - p) * (if (i % 2 == 0) 1 else -1) * (0.3f + i * 0.15f) else 0f
                drawRect(new, Offset(shift, i * h / 5), Size(w, h / 5), alpha = p)
            }
            else -> drawRect(new, alpha = p)
        }
    }
}

/** The picture of a clip with a crop box: drag a corner to resize it, or the middle to move it. */
@Composable
internal fun CropBox(model: VideoModel, uri: String, width: Int, height: Int, region: Region, onChange: (Region) -> Unit) {
    val clip = model.clip ?: return
    val picture by produceState<Bitmap?>(null, uri, clip.inUs) {
        var tries = 0
        while (value == null && tries++ < 40) {
            value = model.art.picture(clip.media, clip.inUs)
            if (value == null) kotlinx.coroutines.delay(100)
        }
    }
    val current by rememberUpdatedState(region)
    val change by rememberUpdatedState(onChange)
    val ratio = if (width > 0 && height > 0) width.toFloat() / height else 1f
    val accent = Ui.Accent
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            Modifier.height(150.dp).aspectRatio(ratio, matchHeightConstraintsFirst = true).background(Ui.Raised)
                .pointerInput(uri) {
                    var held = CropDrag.MOVE
                    var box = floatArrayOf(0f, 0f, 1f, 1f)
                    var x = 0f
                    var y = 0f
                    detectDragGestures(
                        onDragStart = { at ->
                            box = floatArrayOf(current.left, current.top, current.right, current.bottom)
                            held = CropDrag.handle(box, at.x / size.width, at.y / size.height, 28.dp.toPx() / size.width, 28.dp.toPx() / size.height)
                            x = 0f
                            y = 0f
                        },
                    ) { touch, drag ->
                        touch.consume()
                        x += drag.x / size.width
                        y += drag.y / size.height
                        val next = CropDrag.apply(box, held, x, y)
                        change(current.copy(left = next[0], top = next[1], right = next[2], bottom = next[3]))
                    }
                },
        ) {
            picture?.let { Image(it.asImageBitmap(), "Picture to crop", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            Canvas(Modifier.fillMaxSize()) {
                val l = region.left * size.width
                val t = region.top * size.height
                val r = region.right * size.width
                val b = region.bottom * size.height
                val shade = Color.Black.copy(alpha = 0.55f)
                drawRect(shade, size = Size(size.width, t))
                drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
                drawRect(shade, Offset(0f, t), Size(l, b - t))
                drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
                drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(1.5.dp.toPx()))
                for (i in 1..2) {
                    val gx = l + (r - l) * i / 3
                    val gy = t + (b - t) * i / 3
                    drawLine(Color.White.copy(alpha = 0.4f), Offset(gx, t), Offset(gx, b))
                    drawLine(Color.White.copy(alpha = 0.4f), Offset(l, gy), Offset(r, gy))
                }
                listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b)).forEach { drawCircle(accent, 7.dp.toPx(), it) }
            }
        }
    }
}

/** An outline in the given shape, for ratio choices. */
@Composable
internal fun ShapeSample(ratio: Float?, selected: Boolean) {
    val color = if (selected) Ui.Accent else Ui.Text
    Canvas(Modifier.size(34.dp)) {
        val r = ratio ?: 1.25f
        val w = if (r >= 1f) size.width else size.width * r
        val h = if (r >= 1f) size.width / r else size.width
        drawRect(color, Offset((size.width - w) / 2, (size.height - h) / 2), Size(w, h), style = Stroke(2.dp.toPx()))
    }
}

/** An action as an icon over its name. */
@Composable
internal fun IconAction(
    @DrawableRes icon: Int, label: String, modifier: Modifier, on: Boolean = false, enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Column(
        modifier.clip(Ui.Corner).background(if (on) Ui.AccentSoft else Ui.Raised)
            .selectable(on, enabled = enabled, role = Role.Button, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, null, size = 20, color = if (on) Ui.Accent else if (enabled) Ui.Text else Ui.Muted)
        Label(label, size = 10, color = if (on) Ui.Accent else Ui.Muted, maxLines = 1)
    }
}

/** One action in an [ActionGrid]. */
internal class GridAction(
    @DrawableRes val icon: Int, val label: String, val on: Boolean = false, val enabled: Boolean = true,
    val run: () -> Unit,
)

/** Actions as equal tiles, each an icon over its name. */
@Composable
internal fun ActionGrid(actions: List<GridAction>, columns: Int = 4) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        actions.chunked(columns).forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.forEach { IconAction(it.icon, it.label, Modifier.weight(1f), it.on, it.enabled, it.run) }
                repeat(columns - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** A few actions side by side as equal icon tiles. */
@Composable
internal fun ActionRow(vararg actions: GridAction) = ActionGrid(actions.toList(), columns = actions.size.coerceIn(1, 4))
