package com.mediastudio.image.bg

/** A brush stroke in coordinates relative to the image: x and y in 0..1, radius relative to width. */
data class Stroke(val points: List<Pair<Float, Float>>, val radius: Float, val keep: Boolean)

/** A rectangle around the subject, in fractions of the image size. */
data class SubjectBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val isUsable get() = right - left > 0.03f && bottom - top > 0.03f
}

sealed interface MaskEdit {
    /** A rough hint: the segmentation is recalculated and snaps to nearby edges. */
    data class Hint(val stroke: Stroke) : MaskEdit

    /** An exact correction: the painted pixels are kept or erased as painted. */
    data class Paint(val stroke: Stroke) : MaskEdit

    /** Keeps or erases the connected area with a colour similar to the tapped point. */
    data class Tap(val x: Float, val y: Float, val tolerance: Float, val keep: Boolean) : MaskEdit
}

/** Everything the user has chosen for one cut-out. */
data class CutoutSpec(
    val box: SubjectBox? = null,
    val edits: List<MaskEdit> = emptyList(),
    /** False keeps the whole picture until a box or a smart stroke asks for the subject to be found. */
    val auto: Boolean = true,
) {
    /** Only painting and tapping by hand: no subject finding is run. */
    val manual: Boolean get() = !auto && box == null && edits.none { it is MaskEdit.Hint }
}

/** All values are in 0..1. */
data class RefineParams(
    val edge: Float = 0.5f,
    val smoothing: Float = 0.1f,
    val cleanup: Float = 0.4f,
    val decontaminate: Float = 0.7f,
)
