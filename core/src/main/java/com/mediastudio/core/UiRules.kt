package com.mediastudio.core

/** Which files in the phone's gallery are Digicam shots. */
object DigicamNames {
    private val shot = Regex("""Pixonical_\d{8}_\d{6}_.+""")

    /** True for a name the camera gives (without extension). Other exports in the same folder are not. */
    fun isShot(stem: String) = shot.matches(stem)
}

/** The three resting heights of an editing panel and how a drag moves between them. */
object PanelSnap {
    const val COLLAPSED = 0
    const val NORMAL = 1
    const val EXPANDED = 2
    const val DISMISS = -1

    /** [drag] is the distance in dp since the finger went down; positive is downwards. */
    fun target(from: Int, drag: Float, threshold: Float = 40f): Int = when {
        drag <= -threshold -> minOf(EXPANDED, from + if (drag <= -4 * threshold) 2 else 1)
        drag >= threshold -> if (from == COLLAPSED) DISMISS else maxOf(COLLAPSED, from - if (drag >= 5 * threshold) 2 else 1)
        else -> from
    }
}

/** Dragging a crop box. Edges are fractions of the picture: left, top, right, bottom. */
object CropDrag {
    const val MOVE = 4
    private const val LEAST = 0.05f

    /** The corner within [reach] of a touch (0 top left, 1 top right, 2 bottom left, 3 bottom right), else [MOVE]. */
    fun handle(box: FloatArray, x: Float, y: Float, reachX: Float, reachY: Float): Int {
        for (corner in 0..3) {
            val cx = if (corner % 2 == 0) box[0] else box[2]
            val cy = if (corner < 2) box[1] else box[3]
            if (kotlin.math.abs(x - cx) <= reachX && kotlin.math.abs(y - cy) <= reachY) return corner
        }
        return MOVE
    }

    fun apply(box: FloatArray, handle: Int, dx: Float, dy: Float): FloatArray {
        var (l, t, r, b) = box
        if (handle == MOVE) {
            val mx = dx.coerceIn(minOf(-l, 0f), maxOf(1f - r, 0f))
            val my = dy.coerceIn(minOf(-t, 0f), maxOf(1f - b, 0f))
            return floatArrayOf(l + mx, t + my, r + mx, b + my)
        }
        if (handle % 2 == 0) l = (l + dx).coerceIn(0f, r - LEAST) else r = (r + dx).coerceIn(l + LEAST, 1f)
        if (handle < 2) t = (t + dy).coerceIn(0f, b - LEAST) else b = (b + dy).coerceIn(t + LEAST, 1f)
        return floatArrayOf(l, t, r, b)
    }
}
