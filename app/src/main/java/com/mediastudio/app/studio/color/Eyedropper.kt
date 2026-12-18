package com.mediastudio.app.studio.color

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onSizeChanged
import com.mediastudio.app.ui.AppButton
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

private fun Context.activity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

/**
 * A copy of everything on the screen right now, SurfaceViews such as the video preview included, so any colour
 * the person can see in the editor can be picked. Null if the screen cannot be copied.
 */
suspend fun captureWindow(context: Context, view: View): Bitmap? {
    val root = view.rootView
    val w = root.width
    val h = root.height
    if (w <= 0 || h <= 0) return null
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val window = context.activity()?.window
    if (window != null) {
        val ok = suspendCancellableCoroutine { go ->
            try {
                PixelCopy.request(window, bitmap, { result -> go.resume(result == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper()))
            } catch (_: Exception) {
                go.resume(false)
            }
        }
        if (ok) return bitmap
    }
    // Without a screen copy, draw the views; a video preview will be missing from it.
    return try {
        root.draw(AndroidCanvas(bitmap))
        bitmap
    } catch (_: Exception) {
        null
    }
}

/**
 * A frozen picture of the screen with a magnifier: press and drag to look closely, lift to take the colour
 * under the finger. [onPick] gets it, [onCancel] is the back button.
 */
@Composable
fun EyedropperOverlay(frame: Bitmap, onPick: (Int) -> Unit, onCancel: () -> Unit) {
    val image = remember(frame) { frame.asImageBitmap() }
    // The loupe is on screen from the start (in the middle) and moves with the finger; lifting the finger picks the colour.
    var at by remember { mutableStateOf<Offset?>(null) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val spot = at ?: Offset(box.width / 2f, box.height / 2f)
    // A dialog window of its own covers the whole screen from its corner, so what is drawn here lines up with
    // the picture of the screen. (A popup is placed relative to the panel it was opened from and did not.)
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        androidx.compose.runtime.SideEffect {
            window?.setDimAmount(0f)
            window?.setBackgroundDrawableResource(android.R.color.transparent)
        }
        Box(Modifier.fillMaxSize().onSizeChanged { box = it }) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(frame) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    at = down.position
                    var last = down.position
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        change.consume()
                        if (!change.pressed) break
                        last = change.position
                        at = last
                    }
                    // Lifting the finger drops the eyedropper there: that colour is taken.
                    val sx = frame.width / size.width.toFloat()
                    val sy = frame.height / size.height.toFloat()
                    onPick(
                        frame.getPixel((last.x * sx).toInt().coerceIn(0, frame.width - 1), (last.y * sy).toInt().coerceIn(0, frame.height - 1))
                            or (0xFF shl 24),
                    )
                }
            },
        ) {
            drawImage(image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            val p = spot
            val sx = frame.width / size.width
            val sy = frame.height / size.height
            fun colour(x: Float, y: Float) = frame.getPixel((x * sx).toInt().coerceIn(0, frame.width - 1), (y * sy).toInt().coerceIn(0, frame.height - 1)) or (0xFF shl 24)
            val radius = 54.dp.toPx()
            val zoom = 8
            // The loupe floats above the finger, or below it near the top edge.
            val centre = Offset(p.x.coerceIn(radius, size.width - radius), if (p.y - radius * 1.7f > 0) p.y - radius * 1.5f else p.y + radius * 1.5f)
            val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(centre, radius)) }
            clipPath(circle) {
                val src = (radius * 2 / zoom).toInt().coerceAtLeast(2)
                drawImage(
                    image,
                    srcOffset = IntOffset((p.x * sx).toInt() - src / 2, (p.y * sy).toInt() - src / 2),
                    srcSize = IntSize(src, src),
                    dstOffset = IntOffset((centre.x - radius).toInt(), (centre.y - radius).toInt()),
                    dstSize = IntSize((radius * 2).toInt(), (radius * 2).toInt()),
                    filterQuality = FilterQuality.None,
                )
            }
            drawCircle(Color.White, radius, centre, style = Stroke(3.dp.toPx()))
            drawCircle(Color.Black, radius + 1.5.dp.toPx(), centre, style = Stroke(1.dp.toPx()))
            val cell = zoom.toFloat()
            drawRect(Color.White, centre - Offset(cell / 2 + 1, cell / 2 + 1), Size(cell + 2, cell + 2), style = Stroke(1.5.dp.toPx()))
            val argb = colour(p.x, p.y)
            // The exact spot being read.
            drawCircle(Color.White, 7.dp.toPx(), p, style = Stroke(2.dp.toPx()))
            drawCircle(Color.Black, 8.5.dp.toPx(), p, style = Stroke(1.dp.toPx()))
            val text = hexOf(argb)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 13.dp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            }
            val w = paint.measureText(text) + 24.dp.toPx()
            val top = centre.y + radius + 8.dp.toPx()
            drawRoundRect(Color(0xE6000000), Offset(centre.x - w / 2, top), Size(w, 26.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(13.dp.toPx()))
            drawCircle(Color(argb), 7.dp.toPx(), Offset(centre.x - w / 2 + 14.dp.toPx(), top + 13.dp.toPx()))
            paint.color = android.graphics.Color.WHITE
            drawContext.canvas.nativeCanvas.drawText(text, centre.x + 8.dp.toPx(), top + 13.dp.toPx() + paint.textSize * 0.35f, paint)
        }
        }
    }
}
