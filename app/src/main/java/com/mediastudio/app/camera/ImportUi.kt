package com.mediastudio.app.camera

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mediastudio.app.R
import com.mediastudio.app.ui.Label
import kotlin.math.cos
import kotlin.math.sin

/** The "Photos or Videos" question, in the Digicam's own look: two big tiles on a dark sheet. */
@Composable
internal fun ImportChooser(onPhotos: () -> Unit, onVideos: () -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(30.dp)).background(Cam.Sheet)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Aperture(0.55f, Modifier.size(34.dp), spinning = false)
                    Column {
                        Label("Develop from this phone", size = 19, bold = true, color = Color.White)
                        Label("Up to 60 at a time, photos or videos, not both", size = 13, color = Cam.Dim)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ImportTile(R.drawable.ic_t_gallery, "Photos", "Pick several", Modifier.weight(1f), onPhotos)
                    ImportTile(R.drawable.ic_t_video, "Videos", "Pick several", Modifier.weight(1f), onVideos)
                }
                Box(
                    Modifier.fillMaxWidth().clip(CircleShape).background(Cam.Tile)
                        .clickable(role = Role.Button, onClickLabel = "Cancel", onClick = onDismiss).padding(vertical = 13.dp),
                    contentAlignment = Alignment.Center,
                ) { Label("Cancel", size = 16, color = Color.White) }
            }
        }
    }
}

@Composable
private fun ImportTile(icon: Int, title: String, hint: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xFF2A2A2A)).border(1.dp, Cam.Edge, RoundedCornerShape(24.dp))
            .clickable(role = Role.Button, onClickLabel = title, onClick = onClick).padding(vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(60.dp).clip(CircleShape).background(Cam.Yellow), contentAlignment = Alignment.Center) { CamIcon(icon, Color.Black, 30) }
        Label(title, size = 18, bold = true, color = Color.White)
        Label(hint, size = 12, color = Cam.Dim)
    }
}

/** A lens aperture: six blades that turn and open as [open] grows from 0 to 1. */
@Composable
internal fun Aperture(open: Float, modifier: Modifier = Modifier, spinning: Boolean = true) {
    val turn = rememberInfiniteTransition(label = "aperture")
    val spin by turn.animateFloat(0f, 360f, infiniteRepeatable(tween(5200, easing = LinearEasing), RepeatMode.Restart), label = "spin")
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = Offset(size.width / 2, size.height / 2)
        val disc = Path().apply { addOval(androidx.compose.ui.geometry.Rect(c, r)) }
        val hole = r * (0.14f + 0.62f * open.coerceIn(0f, 1f))
        clipPath(disc) {
            drawCircle(Color(0xFF0B0B0B), r, c)
            val base = if (spinning) spin else 0f
            for (i in 0 until 6) {
                fun p(radius: Float, deg: Float): Offset {
                    val a = Math.toRadians((base + deg).toDouble())
                    return Offset(c.x + (cos(a) * radius).toFloat(), c.y + (sin(a) * radius).toFloat())
                }
                val a = i * 60f
                val blade = Path().apply {
                    moveTo(p(r * 1.2f, a).x, p(r * 1.2f, a).y)
                    lineTo(p(r * 1.2f, a + 75f).x, p(r * 1.2f, a + 75f).y)
                    lineTo(p(hole, a + 128f).x, p(hole, a + 128f).y)
                    lineTo(p(hole, a + 52f).x, p(hole, a + 52f).y)
                    close()
                }
                drawPath(blade, Color(if (i % 2 == 0) 0xFF3A3A3A else 0xFF2E2E2E))
                drawPath(blade, Color(0xFF555555), style = Stroke(r * 0.03f))
            }
            drawCircle(Color(0xFF05070C), hole * 0.96f, c)
        }
        drawCircle(Cam.Yellow, r - r * 0.04f, c, style = Stroke(r * 0.08f))
    }
}

/**
 * Shown while chosen photos are being opened: dimmed editor behind, a turning aperture that opens as the work
 * goes on, the percentage, a yellow bar and Cancel.
 */
@Composable
internal fun ImportOverlay(progress: ImportProgress, onCancel: () -> Unit) {
    val smooth by animateFloatAsState(progress.fraction, tween(280), label = "import")
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                Modifier.padding(horizontal = 36.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Color(0xF2262626)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.padding(horizontal = 26.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Aperture(smooth, Modifier.size(76.dp))
                    Label("Importing… (${(smooth * 100).toInt()}%)", size = 19, color = Color.White)
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(Color(0xFF4A4A4A))) {
                        Box(Modifier.fillMaxWidth(smooth.coerceIn(0.02f, 1f)).height(6.dp).clip(CircleShape).background(Cam.Yellow))
                    }
                    Label("${progress.done} of ${progress.total}", size = 13, color = Cam.Dim)
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFF3A3A3A)))
                Box(
                    Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Cancel importing", onClick = onCancel).padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) { Label("Cancel", size = 19, color = Color(0xFFB8B8B8)) }
            }
        }
    }
}
