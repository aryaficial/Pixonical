package com.mediastudio.app.studio

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediastudio.app.R
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.GuideKind
import com.mediastudio.core.Snap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The snapping preferences both editors share. The guides themselves live in core's SmartGuides; this
 * only remembers whether the person wants them.
 */
object Snapping {
    private const val FILE = "editor"
    private var loaded = false
    private var store: android.content.SharedPreferences? = null

    /** Objects snap to centres, edges, other objects and equal spacing while they are moved. */
    var enabled by mutableStateOf(true)
        private set

    /** Distances to neighbouring objects and to the canvas edges show while dragging. */
    var distances by mutableStateOf(true)
        private set

    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        store = prefs
        enabled = prefs.getBoolean("snap", true)
        distances = prefs.getBoolean("snapDistances", true)
    }

    fun updateEnabled(on: Boolean) {
        enabled = on
        store?.edit()?.putBoolean("snap", on)?.apply()
    }

    fun updateDistances(on: Boolean) {
        distances = on
        store?.edit()?.putBoolean("snapDistances", on)?.apply()
    }
}

/** Draws what [snap] found: guide lines, distances and the hint. [toScreen] maps canvas units to pixels. */
fun DrawScope.drawSnap(snap: Snap, toScreen: (Float, Float) -> Offset, density: Float, unit: Float = 1f) {
    val stroke = 1.2f * density
    for (line in snap.lines) {
        val a = if (line.vertical) toScreen(line.position, line.from) else toScreen(line.from, line.position)
        val b = if (line.vertical) toScreen(line.position, line.to) else toScreen(line.to, line.position)
        val colour = if (line.kind == GuideKind.OBJECT) Ui.Highlight else Color(0xFFFF4DA6)
        drawLine(colour, a, b, stroke)
        // A small diamond where the guide meets the object makes a centre or edge hit obvious.
        for (end in listOf(a, b)) drawCircle(colour, 2.5f * density, end)
    }
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f * density
        textAlign = android.graphics.Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    for (m in snap.measures) {
        val a = toScreen(m.x1, m.y1)
        val b = toScreen(m.x2, m.y2)
        val colour = if (m.equal) Ui.Warning else Ui.Highlight
        drawLine(colour, a, b, stroke)
        val horizontal = m.y1 == m.y2
        val tick = 4f * density
        for (end in listOf(a, b)) {
            if (horizontal) drawLine(colour, end - Offset(0f, tick), end + Offset(0f, tick), stroke)
            else drawLine(colour, end - Offset(tick, 0f), end + Offset(tick, 0f), stroke)
        }
        val text = (m.value * unit).roundToInt().toString()
        val mid = Offset((a.x + b.x) / 2, (a.y + b.y) / 2)
        val w = paint.measureText(text) + 10f * density
        val h = 16f * density
        // Short gaps get no label, it would cover the line it describes.
        if ((if (horizontal) kotlin.math.abs(b.x - a.x) else kotlin.math.abs(b.y - a.y)) < w * 0.9f && !m.equal) continue
        drawRoundRect(colour, mid - Offset(w / 2, h / 2), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
        paint.color = android.graphics.Color.WHITE
        drawContext.canvas.nativeCanvas.drawText(text, mid.x, mid.y + paint.textSize * 0.35f, paint)
    }
    val shown = snap.hints.take(2)
    if (shown.isNotEmpty()) {
        var top = 10f * density
        paint.textSize = 12f * density
        for (hint in shown) {
            val w = paint.measureText(hint) + 20f * density
            val h = 24f * density
            val x = (size.width - w) / 2
            drawRoundRect(Color(0xCC000000), Offset(x, top), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
            paint.color = android.graphics.Color.WHITE
            drawContext.canvas.nativeCanvas.drawText(hint, size.width / 2, top + h / 2 + paint.textSize * 0.35f, paint)
            top += h + 4f * density
        }
    }
}

/**
 * The nudge pad shown for a selected object: four arrows that move it a small, fixed step. Holding an
 * arrow repeats. [step] is a step in the editor's own units, [nudge] is told which way (-1, 0 or 1 for each
 * axis), and [finished] is called once the finger lifts so a whole burst is one edit.
 */
@Composable
fun NudgeBar(step: String, nudge: (Int, Int) -> Unit, finished: () -> Unit, close: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(72.dp)) {
            Text("Nudge", color = Ui.Text, fontSize = 13.sp)
            Text(step, color = Ui.Muted, fontSize = 11.sp)
        }
        Arrow(R.drawable.ic_t_left, "Nudge left", -1, 0, nudge, finished)
        Arrow(R.drawable.ic_t_up, "Nudge up", 0, -1, nudge, finished)
        Arrow(R.drawable.ic_t_down, "Nudge down", 0, 1, nudge, finished)
        Arrow(R.drawable.ic_t_right, "Nudge right", 1, 0, nudge, finished)
        Box(
            Modifier.height(44.dp).clip(Ui.Corner).background(Ui.Accent).clickable(onClick = close).padding(horizontal = 14.dp)
                .semantics { contentDescription = "Close nudge" },
            contentAlignment = Alignment.Center,
        ) { Text("Done", color = Color.White, fontSize = 13.sp) }
    }
}

@Composable
private fun Arrow(icon: Int, label: String, dx: Int, dy: Int, nudge: (Int, Int) -> Unit, finished: () -> Unit) {
    val scope = rememberCoroutineScope()
    val move = rememberUpdatedState(nudge)
    val end = rememberUpdatedState(finished)
    Box(
        Modifier.size(48.dp).clip(Ui.Corner).background(Ui.Raised)
            .semantics { contentDescription = label }
            .pointerInput(dx, dy) {
                detectTapGestures(onPress = {
                    move.value(dx, dy)
                    // One step at once, then a steady repeat for as long as the finger stays down.
                    val job = scope.launch {
                        delay(380)
                        while (true) {
                            move.value(dx, dy)
                            delay(55)
                        }
                    }
                    try { tryAwaitRelease() } finally {
                        job.cancel()
                        end.value()
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(Ui.Text))
    }
}
