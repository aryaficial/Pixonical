package com.mediastudio.app.camera

import android.graphics.Bitmap
import com.mediastudio.image.camera.Adjust
import com.mediastudio.image.camera.DigicamCamera
import com.mediastudio.image.camera.GpuLook
import com.mediastudio.image.camera.LightFx
import com.mediastudio.image.camera.LightKind
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/** Develops finished photos on the graphics processor, falling back to the processor if it cannot. */
object StillDeveloper {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "stills").apply { isDaemon = true } }
    private val dispatcher = thread.asCoroutineDispatcher()
    private var gpu: GpuRunner? = null
    private var broken = false

    /** Where the light of a photo is, found on a 64 wide copy of it. */
    private fun lightOf(source: Bitmap): com.mediastudio.image.camera.LightScene {
        val sw = 64
        val sh = maxOf(2, 64 * source.height / source.width)
        val small = Bitmap.createScaledBitmap(source, sw, sh, true)
        val pixels = IntArray(sw * sh)
        small.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        if (small !== source) small.recycle()
        return LightFx.analyse(pixels, sw, sh)
    }

    /** Returns a new bitmap; [source] is left untouched. */
    suspend fun develop(
        source: Bitmap, camera: DigicamCamera, setup: CameraSetup, strength: Float, adjust: Adjust,
        date: String?, seed: Int, compress: ((IntArray, Int, Int, Int) -> Unit)? = null,
    ): Bitmap = withContext(dispatcher) {
        val w = source.width
        val h = source.height
        // Very large pictures exceed what many graphics processors take in one piece.
        if (!broken && w <= 4096 && h <= 4096) {
            try {
                val scene = if (setup.light == LightKind.OFF) null else lightOf(source)
                val steps = GpuLook.plan(
                    camera.look, strength, adjust, camera.fisheye && setup.fisheye, w, h, seed,
                    setup.light, scene ?: com.mediastudio.image.camera.LightScene(), setup.lightAmount, 0.25f,
                )
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                if (steps.isEmpty()) {
                    val pixels = IntArray(w * h)
                    source.getPixels(pixels, 0, w, 0, 0, w, h)
                    out.setPixels(pixels, 0, w, 0, 0, w, h)
                } else {
                    val runner = gpu ?: GpuRunner().also { gpu = it }
                    runner.render(source, GpuLook.tables(camera.look), steps, out)
                }
                return@withContext Develop.finishBitmap(out, camera, setup, date)
            } catch (_: RuntimeException) {
                broken = true
                gpu?.close()
                gpu = null
            } catch (_: OutOfMemoryError) {
                // Too large for the graphics processor this time; the processor takes over for this picture.
            }
        }
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = Develop.run(pixels, w, h, camera, setup, strength, date, seed, compress, adjust, lightPhase = 0.25f)
        Bitmap.createBitmap(out.data, out.width, out.height, Bitmap.Config.ARGB_8888)
    }
}
