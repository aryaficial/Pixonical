package com.mediastudio.app.camera

import android.graphics.Bitmap
import com.mediastudio.image.camera.Adjust
import com.mediastudio.image.camera.BorderStyle
import com.mediastudio.image.camera.DateStamp
import com.mediastudio.image.camera.CameraEffects
import com.mediastudio.image.camera.DigicamCamera
import com.mediastudio.image.camera.DigicamEngine
import com.mediastudio.image.camera.Pixels
import com.mediastudio.image.camera.Stamp
import com.mediastudio.image.camera.StampFormat
import com.mediastudio.image.camera.LightFx
import com.mediastudio.image.camera.LightKind
import com.mediastudio.image.camera.LightScene

/** The options of one camera, kept for each camera separately; only those it really has apply. */
data class CameraSetup(
    val stamp: Boolean,
    val stampColour: Stamp,
    val stampFormat: StampFormat = StampFormat.YEAR_FIRST,
    /** 0 bottom right, 1 bottom left, 2 top right, 3 top left, 4 bottom middle, 5 top middle. */
    val corner: Int = 0,
    val border: BorderStyle,
    val thickness: Float = 0.4f,
    val fisheye: Boolean = false,
    /** The light effect that follows the light of the scene, and how strong it is. */
    val light: LightKind = LightKind.OFF,
    val lightAmount: Float = 0.7f,
) {
    companion object {
        fun defaults(camera: DigicamCamera) = CameraSetup(
            stamp = camera.dateStamp,
            stampColour = if (camera.look.stamp == Stamp.NONE) Stamp.ORANGE else camera.look.stamp,
            border = camera.defaultBorder,
            light = camera.light,
            lightAmount = camera.lightAmount,
        )
    }
}

/** Puts a picture through one camera: lens, look, date and border, in that order. */
object Develop {
    fun run(
        source: IntArray, width: Int, height: Int, camera: DigicamCamera, setup: CameraSetup,
        strength: Float, date: String?, seed: Int,
        compress: ((IntArray, Int, Int, Int) -> Unit)? = null,
        adjust: Adjust = Adjust(),
        /** The light of the scene when it has been measured already, smoothed over frames. */
        lightScene: LightScene? = null,
        lightPhase: Float = 0.25f,
    ): Pixels {
        var input = Pixels(source, width, height)
        if (camera.fisheye && setup.fisheye) input = CameraEffects.fisheye(input, 0.8f)
        // The adjustments work on a copy when the input is still the caller's.
        if (!adjust.neutral) {
            val data = if (input.data === source) source.copyOf() else input.data
            input = Pixels(adjust.apply(data, input.width, input.height), input.width, input.height)
        }
        val stamped = if (setup.stamp) date else null
        val glow = setup.light != LightKind.OFF && setup.lightAmount > 0f
        val scene = if (glow) lightScene ?: LightFx.analyse(input.data, input.width, input.height) else null
        val out = DigicamEngine.apply(
            input.data, input.width, input.height, camera.look, strength, stamped, seed,
            setup.stampColour, setup.corner, compress,
        )
        if (scene != null) LightFx.apply(out, input.width, input.height, setup.light, scene, setup.lightAmount, lightPhase)
        return CameraEffects.border(Pixels(out, input.width, input.height), setup.border, setup.thickness)
    }

    /** Adds the date and border to a picture the graphics processor has already coloured. */
    fun finishBitmap(picture: Bitmap, camera: DigicamCamera, setup: CameraSetup, date: String?): Bitmap {
        val stamped = if (setup.stamp) date else null
        val style = setup.border
        if (stamped == null && style == BorderStyle.NONE) return picture
        val w = picture.width
        val h = picture.height
        val pixels = IntArray(w * h)
        picture.getPixels(pixels, 0, w, 0, 0, w, h)
        if (stamped != null) {
            val colour = setup.stampColour.takeIf { it != Stamp.NONE } ?: Stamp.ORANGE
            DateStamp.draw(pixels, w, h, stamped, colour, setup.corner)
        }
        if (style == BorderStyle.NONE) {
            picture.setPixels(pixels, 0, w, 0, 0, w, h)
            return picture
        }
        val framed = CameraEffects.border(Pixels(pixels, w, h), style, setup.thickness)
        picture.recycle()
        return Bitmap.createBitmap(framed.data, framed.width, framed.height, Bitmap.Config.ARGB_8888)
    }
}
