package com.mediastudio.image.bg

import android.graphics.Bitmap
import com.mediastudio.core.MediaException
import com.mediastudio.core.ProcessingMode
import com.mediastudio.core.Progress
import com.mediastudio.image.Dimensions
import com.mediastudio.image.ImageScaler
import com.mediastudio.image.OpenCv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Point
import org.opencv.core.Rect
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Classical (non-AI) background removal. A first mask comes from the box the user drew (or from an
 * automatic colour analysis) and GrabCut; hints refine it; defects are cleaned; a colour guided
 * filter rebuilds a soft edge against the picture; exact brush and tap corrections are applied
 * last. Results depend on how distinct the subject is from its background.
 */
class BackgroundRemover(private val source: Bitmap, private val mode: ProcessingMode) {
    private val lock = Mutex()
    private val work: Bitmap
    private val guide: Bitmap

    /** Size of the pictures returned by [preview]. */
    val previewWidth get() = guide.width
    val previewHeight get() = guide.height

    /** Description of how the current mask was initialised. */
    var strategy: String = ""
        private set

    init {
        OpenCv.ensure()
        guide = scaled(if (mode == ProcessingMode.FAST) 960 else 1400)
        work = scaled(
            when (mode) {
                ProcessingMode.FAST -> 480
                ProcessingMode.BALANCED -> 640
                ProcessingMode.QUALITY -> 800
            }
        )
    }

    private fun scaled(side: Int): Bitmap {
        val scale = minOf(1f, side.toFloat() / max(source.width, source.height))
        return ImageScaler.resize(
            source,
            Dimensions(
                (source.width * scale).roundToInt().coerceAtLeast(16),
                (source.height * scale).roundToInt().coerceAtLeast(16),
            ),
        )
    }

    private val iterations = when (mode) {
        ProcessingMode.FAST -> 3
        ProcessingMode.BALANCED -> 4
        ProcessingMode.QUALITY -> 6
    }

    private class Base(
        val labels: ByteArray,
        /** Each pixel's colour distance from the estimated background, when known. */
        val distance: FloatArray?,
        val holeLimit: Float,
        val strategy: String,
    )

    private class Segmented(val base: Base, val labels: ByteArray, val protect: ByteArray?)

    private class Maps(
        val ar: FloatArray, val ag: FloatArray, val ab: FloatArray, val b: FloatArray,
        val hard: FloatArray, val band: FloatArray,
        val background: Array<FloatArray>,
    )

    private var baseCache: Pair<SubjectBox?, Base>? = null
    private var segmentCache: Pair<Pair<SubjectBox?, List<Stroke>>, Segmented>? = null
    private var mapCache: Pair<Pair<Segmented, RefineParams>, Maps>? = null
    private var wholeCache: Pair<Float, Maps>? = null

    /** Transparent preview at [previewWidth] x [previewHeight]. */
    suspend fun preview(spec: CutoutSpec, params: RefineParams, progress: Progress = Progress.NONE): Bitmap =
        lock.withLock { render(guide, spec, params, progress) }

    /** Full-resolution result. */
    suspend fun export(spec: CutoutSpec, params: RefineParams, progress: Progress = Progress.NONE): Bitmap =
        lock.withLock { render(source, spec, params, progress) }

    private suspend fun segment(box: SubjectBox?, hints: List<Stroke>, progress: Progress): Segmented {
        segmentCache?.let { if (it.first == box to hints) return it.second }
        val rgb = workRgb()
        try {
            Core.setRNGSeed(1)
            val base = baseCache?.takeIf { it.first == box }?.second
                ?: (if (box != null) boxMask(rgb, box, progress) else automaticMask(rgb, progress))
                    .also { baseCache = box to it }
            val result = if (hints.isEmpty()) {
                Segmented(base, base.labels, null)
            } else {
                progress.stage("Applying hints")
                val mask = Mat(work.height, work.width, CvType.CV_8UC1)
                val painted = Mat.zeros(work.height, work.width, CvType.CV_8UC1)
                try {
                    mask.put(0, 0, base.labels)
                    hints.forEach {
                        draw(mask, it, if (it.keep) Imgproc.GC_FGD else Imgproc.GC_BGD)
                        draw(painted, it, if (it.keep) 1 else 2)
                    }
                    runGrabCut(rgb, mask, 3, progress)
                    val labels = ByteArray(work.width * work.height).also { mask.get(0, 0, it) }
                    val protect = ByteArray(labels.size).also { painted.get(0, 0, it) }
                    Segmented(base, labels, protect)
                } finally {
                    mask.release()
                    painted.release()
                }
            }
            segmentCache = (box to hints) to result
            return result
        } finally {
            rgb.release()
        }
    }

    private fun workRgb(): Mat {
        val rgba = Mat()
        val rgb = Mat()
        Utils.bitmapToMat(work, rgba)
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        rgba.release()
        return rgb
    }

    private fun draw(mat: Mat, stroke: Stroke, value: Int) {
        val radius = (stroke.radius * mat.cols()).roundToInt().coerceAtLeast(1)
        val points = stroke.points.map { Point(it.first.toDouble() * mat.cols(), it.second.toDouble() * mat.rows()) }
        val color = Scalar(value.toDouble())
        points.firstOrNull()?.let { Imgproc.circle(mat, it, radius, color, -1) }
        for (i in 1 until points.size) {
            Imgproc.line(mat, points[i - 1], points[i], color, radius * 2)
            Imgproc.circle(mat, points[i], radius, color, -1)
        }
    }

    /** Lab pixels as three floats each. */
    private fun labPixels(rgb: Mat, blur: Boolean): FloatArray {
        val input = Mat()
        val lab = Mat()
        try {
            if (blur) Imgproc.GaussianBlur(rgb, input, Size(0.0, 0.0), 0.8) else rgb.copyTo(input)
            Imgproc.cvtColor(input, lab, Imgproc.COLOR_RGB2Lab)
            val bytes = ByteArray(rgb.cols() * rgb.rows() * 3)
            lab.get(0, 0, bytes)
            return FloatArray(bytes.size) { (bytes[it].toInt() and 255).toFloat() }
        } finally {
            input.release()
            lab.release()
        }
    }

    private fun gather(lab: FloatArray, indices: IntArray): FloatArray =
        FloatArray(indices.size * 3) { lab[indices[it / 3] * 3 + it % 3] }

    private fun distances(lab: FloatArray, model: ColorClusters.Model): FloatArray =
        FloatArray(lab.size / 3) { model.distance(lab[it * 3], lab[it * 3 + 1], lab[it * 3 + 2]) }

    private suspend fun boxMask(rgb: Mat, box: SubjectBox, progress: Progress): Base {
        val w = rgb.cols()
        val h = rgb.rows()
        if (!box.isUsable) throw MediaException("Draw a larger box around the subject.")
        // GrabCut needs some background outside the rectangle.
        val x0 = (box.left * w).roundToInt().coerceIn(1, w - 10)
        val y0 = (box.top * h).roundToInt().coerceIn(1, h - 10)
        val x1 = (box.right * w).roundToInt().coerceIn(x0 + 8, w - 1)
        val y1 = (box.bottom * h).roundToInt().coerceIn(y0 + 8, h - 1)
        val mask = Mat.zeros(h, w, CvType.CV_8UC1)
        val bgModel = Mat()
        val fgModel = Mat()
        try {
            progress.stage("Finding the subject")
            val rect = Rect(x0, y0, x1 - x0, y1 - y0)
            for (i in 0 until iterations) {
                coroutineContext.ensureActive()
                progress.update(i.toFloat() / iterations)
                Imgproc.grabCut(
                    rgb, mask, rect, bgModel, fgModel, 1,
                    if (i == 0) Imgproc.GC_INIT_WITH_RECT else Imgproc.GC_EVAL,
                )
            }
            val labels = ByteArray(w * h).also { mask.get(0, 0, it) }
            val outside = IntArray(w * h - (x1 - x0) * (y1 - y0))
            var n = 0
            for (i in 0 until w * h) {
                val x = i % w
                val y = i / w
                if (x < x0 || x >= x1 || y < y0 || y >= y1) outside[n++] = i
            }
            var distance: FloatArray? = null
            if (n > 500) {
                val lab = labPixels(rgb, false)
                distance = distances(lab, ColorClusters.fit(gather(lab, outside), 8))
            }
            return Base(labels, distance, 0.02f, "Using your box")
        } finally {
            mask.release()
            bgModel.release()
            fgModel.release()
        }
    }

    private suspend fun automaticMask(rgb: Mat, progress: Progress): Base {
        progress.stage("Analysing the background")
        val w = rgb.cols()
        val h = rgb.rows()
        val lab = labPixels(rgb, true)
        val strips = Segmentation.borderStrips(w, h)
        val upper = strips[0] + strips[1] + strips[2] // the bottom edge often cuts through the subject

        val median = FloatArray(3) { c ->
            val values = FloatArray(upper.size) { lab[upper[it] * 3 + c] }
            values.sort()
            values[values.size / 2]
        }
        val plain = ColorClusters.Model(median, floatArrayOf(1f))
        val plainDistance = distances(lab, plain)
        val close = upper.map { plainDistance[it] }.filter { it < 14f }.sorted()
        if (close.size > upper.size * 0.85f) {
            val spread = close[(close.size * 95 / 100).coerceAtMost(close.size - 1)]
            val threshold = (spread * 1.6f + 4f).coerceIn(9f, 18f)
            val gradient = gradient(lab, w, h)
            val topGradient = FloatArray(strips[0].size) { gradient[strips[0][it]] }.also { it.sort() }
            val limit = max(6f, topGradient[(topGradient.size * 99 / 100).coerceAtMost(topGradient.size - 1)] * 1.5f)
            val mask = Segmentation.plainBackdrop(
                plainDistance, gradient, w, h, threshold, limit, max(threshold * 2.5f, 55f))
            if (MaskOps.foregroundRatio(mask) in 0.005f..0.97f) {
                val labels = ByteArray(mask.size) {
                    if (mask[it].toInt() == 1) Segmentation.PR_FGD else Segmentation.PR_BGD
                }
                return Base(labels, null, 0.01f, "Plain backdrop found")
            }
        }

        coroutineContext.ensureActive()
        // For each side, how far its colours are from those seen on the other sides.
        val sideDistance = strips.mapIndexed { side, strip ->
            val others = (0..2).filter { it != side }.fold(IntArray(0)) { all, i -> all + strips[i] }
            val model = ColorClusters.fit(gather(lab, others), 6)
            FloatArray(strip.size) {
                val p = strip[it] * 3
                model.distance(lab[p], lab[p + 1], lab[p + 2])
            }
        }
        var pool = IntArray(0)
        strips.forEachIndexed { side, strip ->
            val agreeing = strip.filterIndexed { j, _ -> sideDistance[side][j] < 18f }
            if (agreeing.size > 50) pool += agreeing.toIntArray()
        }
        if (pool.isEmpty()) pool = upper
        val background = ColorClusters.fit(gather(lab, pool), 8).significant(0.02f)
        val distance = distances(lab, background)
        val seed = Segmentation.detailedSeed(distance, sideDistance, w, h)
        val mask = Mat(h, w, CvType.CV_8UC1)
        try {
            mask.put(0, 0, seed)
            runGrabCut(rgb, mask, iterations, progress)
            val labels = ByteArray(w * h).also { mask.get(0, 0, it) }
            return Base(labels, distance, 0.02f, "Automatic guess: draw a box for a better result")
        } finally {
            mask.release()
        }
    }

    private fun gradient(lab: FloatArray, w: Int, h: Int): FloatArray {
        val light = Mat(h, w, CvType.CV_32FC1)
        val gx = Mat()
        val gy = Mat()
        try {
            light.put(0, 0, FloatArray(w * h) { lab[it * 3] })
            Imgproc.Sobel(light, gx, CvType.CV_32F, 1, 0)
            Imgproc.Sobel(light, gy, CvType.CV_32F, 0, 1)
            val x = FloatArray(w * h).also { gx.get(0, 0, it) }
            val y = FloatArray(w * h).also { gy.get(0, 0, it) }
            return FloatArray(w * h) { sqrt(x[it] * x[it] + y[it] * y[it]) / 4f }
        } finally {
            light.release()
            gx.release()
            gy.release()
        }
    }

    private suspend fun runGrabCut(rgb: Mat, mask: Mat, count: Int, progress: Progress) {
        val check = ByteArray(mask.rows() * mask.cols())
        mask.get(0, 0, check)
        // GrabCut needs samples of both classes to build its colour models.
        if (check.none { Segmentation.isForeground(it) } || check.all { Segmentation.isForeground(it) }) return
        val bgModel = Mat()
        val fgModel = Mat()
        try {
            progress.stage("Finding the subject")
            for (i in 0 until count) {
                coroutineContext.ensureActive()
                progress.update(i.toFloat() / count)
                Imgproc.grabCut(
                    rgb, mask, Rect(), bgModel, fgModel, 1,
                    if (i == 0) Imgproc.GC_INIT_WITH_MASK else Imgproc.GC_EVAL,
                )
            }
        } finally {
            bgModel.release()
            fgModel.release()
        }
    }

    private fun cleanMask(segmented: Segmented, params: RefineParams): ByteArray {
        val w = work.width
        val h = work.height
        val area = w * h
        val binary = ByteArray(area) { if (Segmentation.isForeground(segmented.labels[it])) 1 else 0 }
        val protect = segmented.protect
        if (params.cleanup > 0.01f) {
            morphologicalClose(binary, w, h)
            if (protect != null) for (i in binary.indices) if (protect[i].toInt() == 2) binary[i] = 0
            val strength = params.cleanup / 0.4f
            MaskOps.cleanup(
                binary, w, h,
                minIsland = (area * 0.002f * strength).toInt(),
                maxHole = (area * segmented.base.holeLimit * strength).toInt(),
                protect = protect,
                relativeIsland = 0.06f * strength,
                holeDistance = segmented.base.distance,
            )
        }
        if (params.smoothing > 0.01f) smooth(binary, w, h, params.smoothing, protect)
        return binary
    }

    private fun morphologicalClose(binary: ByteArray, w: Int, h: Int) {
        val mat = Mat(h, w, CvType.CV_8UC1)
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
        try {
            mat.put(0, 0, binary)
            Imgproc.morphologyEx(mat, mat, Imgproc.MORPH_CLOSE, kernel)
            mat.get(0, 0, binary)
        } finally {
            mat.release()
            kernel.release()
        }
    }

    private fun smooth(binary: ByteArray, w: Int, h: Int, amount: Float, protect: ByteArray?) {
        val mat = Mat(h, w, CvType.CV_8UC1)
        val blurred = Mat()
        try {
            mat.put(0, 0, ByteArray(binary.size) { if (binary[it].toInt() == 1) -1 else 0 })
            Imgproc.GaussianBlur(mat, blurred, Size(0.0, 0.0), 0.4 + amount * 3.0 * max(w, h) / 640.0)
            val values = ByteArray(binary.size)
            blurred.get(0, 0, values)
            for (i in binary.indices) {
                // Never smooth away a user hint.
                if (protect != null && protect[i].toInt() != 0) continue
                binary[i] = if ((values[i].toInt() and 255) >= 128) 1 else 0
            }
        } finally {
            mat.release()
            blurred.release()
        }
    }

    private suspend fun render(
        target: Bitmap, spec: CutoutSpec, params: RefineParams, progress: Progress,
    ): Bitmap = withContext(Dispatchers.Default) {
        val hints = spec.edits.filterIsInstance<MaskEdit.Hint>().map { it.stroke }
        val exact = spec.edits.filter { it !is MaskEdit.Hint }
        val maps = if (spec.manual) {
            // Everything is kept; only what is painted or tapped changes.
            wholeCache?.takeIf { it.first == params.edge }?.second
                ?: buildMaps(ByteArray(work.width * work.height) { 1 }, params.edge).also { wholeCache = params.edge to it }
        } else {
            val segmented = segment(spec.box, hints, progress)
            strategy = segmented.base.strategy
            coroutineContext.ensureActive()

            progress.stage("Refining edges")
            val key = segmented to params.copy(decontaminate = 0f)
            mapCache?.takeIf { it.first == key }?.second ?: run {
                val binary = cleanMask(segmented, params)
                if (MaskOps.foregroundRatio(binary) == 0f && exact.isEmpty()) {
                    throw MediaException("No subject was found. Draw a box around it, or use Restore.")
                }
                buildMaps(binary, params.edge).also { mapCache = key to it }
            }
        }
        val overrides = if (exact.isEmpty()) null else overrides(exact, maps, params)

        progress.stage("Compositing")
        val tw = target.width
        val th = target.height
        val output = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
        val rowsPerStrip = 256
        val workers = Runtime.getRuntime().availableProcessors().coerceIn(1, 6)
        var y = 0
        while (y < th) {
            coroutineContext.ensureActive()
            val rows = minOf(rowsPerStrip, th - y)
            val pixels = IntArray(tw * rows)
            target.getPixels(pixels, 0, tw, 0, y, tw, rows)
            val top = y
            coroutineScope {
                (0 until workers).map { worker ->
                    async {
                        for (row in worker until rows step workers) {
                            compositeRow(pixels, row, top + row, tw, th, maps, overrides, params)
                        }
                    }
                }.awaitAll()
            }
            output.setPixels(pixels, 0, tw, 0, y, tw, rows)
            y += rows
            progress.update(y.toFloat() / th)
        }
        output
    }

    /** Alpha from the guided filter (before exact corrections) at guide pixel [i]. */
    private fun baseAlpha(color: Int, hard: Float, band: Float, ar: Float, ag: Float, ab: Float, b: Float, edge: Float): Float {
        if (edge <= 0.01f || band <= 0.01f) return hard
        val q = (ar * ((color shr 16) and 255) + ag * ((color shr 8) and 255) + ab * (color and 255)) / 255f + b
        // Mild contrast keeps edges crisp and removes faint haze.
        return ((q - 0.5f) * 1.35f + 0.5f).coerceIn(0f, 1f)
    }

    private suspend fun overrides(edits: List<MaskEdit>, maps: Maps, params: RefineParams): Overrides {
        val gw = guide.width
        val gh = guide.height
        val result = Overrides(gw, gh)
        var pixels: IntArray? = null
        var base: FloatArray? = null
        for (edit in edits) {
            coroutineContext.ensureActive()
            when (edit) {
                is MaskEdit.Paint -> result.paint(edit.stroke)
                is MaskEdit.Tap -> {
                    val colors = pixels ?: IntArray(gw * gh).also {
                        guide.getPixels(it, 0, gw, 0, 0, gw, gh)
                        pixels = it
                    }
                    val alpha = base ?: FloatArray(gw * gh) {
                        baseAlpha(colors[it], maps.hard[it], maps.band[it], maps.ar[it], maps.ag[it], maps.ab[it], maps.b[it], params.edge)
                    }.also { base = it }
                    result.tap(colors, alpha, edit.x, edit.y, edit.tolerance, edit.keep)
                }
                is MaskEdit.Hint -> Unit
            }
        }
        return result
    }

    private fun compositeRow(
        pixels: IntArray, row: Int, y: Int, tw: Int, th: Int,
        maps: Maps, overrides: Overrides?, params: RefineParams,
    ) {
        val gw = guide.width
        val gh = guide.height
        val my = (y + 0.5f) * gh / th - 0.5f
        val by = (y + 0.5f) * work.height / th - 0.5f
        fun sample(data: FloatArray, x: Float) = MaskOps.sample(data, gw, gh, x, my)
        for (x in 0 until tw) {
            val index = row * tw + x
            val color = pixels[index]
            var r = (color shr 16) and 255
            var g = (color shr 8) and 255
            var b = color and 255
            val mx = (x + 0.5f) * gw / tw - 0.5f
            val hard = sample(maps.hard, mx)
            val band = sample(maps.band, mx)
            var alpha = if (params.edge <= 0.01f || band <= 0.01f) hard else baseAlpha(
                color, hard, band, sample(maps.ar, mx), sample(maps.ag, mx), sample(maps.ab, mx),
                sample(maps.b, mx), params.edge,
            )
            if (overrides != null) {
                val weight = sample(overrides.weight, mx)
                if (weight > 0f) alpha += (sample(overrides.value, mx) - alpha) * weight
            }
            if (alpha > 0.02f && alpha < 0.98f && params.decontaminate > 0f) {
                val bx = (x + 0.5f) * work.width / tw - 0.5f
                fun behind(c: Int) = MaskOps.sample(maps.background[c], work.width, work.height, bx, by)
                r = MaskOps.decontaminate(r, behind(0), alpha, params.decontaminate)
                g = MaskOps.decontaminate(g, behind(1), alpha, params.decontaminate)
                b = MaskOps.decontaminate(b, behind(2), alpha, params.decontaminate)
            }
            val outAlpha = (alpha * (color ushr 24) + 0.5f).toInt().coerceIn(0, 255)
            pixels[index] = (outAlpha shl 24) or (r shl 16) or (g shl 8) or b
        }
    }

    /** Colour guided filter coefficients at guide resolution. */
    private suspend fun buildMaps(binary: ByteArray, edge: Float): Maps {
        val gw = guide.width
        val gh = guide.height
        val n = gw * gh
        val mats = ArrayList<Mat>()
        fun mat() = Mat().also { mats.add(it) }
        try {
            val rgba = mat()
            Utils.bitmapToMat(guide, rgba)
            val rgb = mat()
            Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
            val channels = ArrayList<Mat>()
            Core.split(rgb, channels)
            mats.addAll(channels)
            val color = channels.map { c -> mat().also { c.convertTo(it, CvType.CV_32F, 1.0 / 255) } }

            val small = mat()
            small.create(work.height, work.width, CvType.CV_8UC1)
            small.put(0, 0, ByteArray(binary.size) { if (binary[it].toInt() == 1) -1 else 0 })
            val small32 = mat()
            small.convertTo(small32, CvType.CV_32F, 1.0 / 255)
            val hard = mat()
            Imgproc.resize(small32, hard, Size(gw.toDouble(), gh.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR)

            val ratio = max(gw, gh).toDouble() / max(work.width, work.height)
            val radius = ((2 + edge * 6) * ratio).roundToInt().coerceAtLeast(2)
            val window = Size(radius * 2.0 + 1, radius * 2.0 + 1)
            val epsilon = (0.0002 + (1 - edge) * 0.002).toFloat()

            fun box(src: Mat) = mat().also { Imgproc.boxFilter(src, it, -1, window) }
            fun covariance(x: Mat, y: Mat, meanX: Mat, meanY: Mat): Mat {
                val product = Mat()
                val means = Mat()
                Core.multiply(x, y, product)
                val result = box(product)
                Core.multiply(meanX, meanY, means)
                Core.subtract(result, means, result)
                product.release()
                means.release()
                return result
            }

            val meanI = color.map { box(it) }
            val meanP = box(hard)
            val pairs = listOf(0 to 0, 0 to 1, 0 to 2, 1 to 1, 1 to 2, 2 to 2)
            val variance = pairs.map { (i, j) -> covariance(color[i], color[j], meanI[i], meanI[j]) }
            val cross = (0..2).map { covariance(color[it], hard, meanI[it], meanP) }
            coroutineContext.ensureActive()

            val coefficients = List(4) { mat().also { m -> m.create(gh, gw, CvType.CV_32FC1) } }
            val chunk = 64
            var y = 0
            while (y < gh) {
                coroutineContext.ensureActive()
                val rows = minOf(chunk, gh - y)
                fun read(m: Mat) = FloatArray(gw * rows).also { m.get(y, 0, it) }
                val v = variance.map { read(it) }
                val c = cross.map { read(it) }
                val mi = meanI.map { read(it) }
                val mp = read(meanP)
                val a = Array(3) { FloatArray(gw * rows) }
                val bias = FloatArray(gw * rows)
                for (i in bias.indices) {
                    ColorGuide.solve(
                        v[0][i], v[1][i], v[2][i], v[3][i], v[4][i], v[5][i],
                        c[0][i], c[1][i], c[2][i], epsilon, a, i,
                    )
                    bias[i] = mp[i] - a[0][i] * mi[0][i] - a[1][i] * mi[1][i] - a[2][i] * mi[2][i]
                }
                for (k in 0..2) coefficients[k].put(y, 0, a[k])
                coefficients[3].put(y, 0, bias)
                y += rows
            }

            fun floats(m: Mat) = FloatArray(n).also { m.get(0, 0, it) }
            val smoothed = coefficients.map { floats(box(it)) }

            // Only pixels near the boundary receive soft alpha.
            val reach = (radius / 2).coerceAtLeast(2)
            val kernel = Imgproc.getStructuringElement(
                Imgproc.MORPH_ELLIPSE, Size(reach * 2.0 + 1, reach * 2.0 + 1)).also { mats.add(it) }
            val grown = mat()
            val shrunk = mat()
            Imgproc.dilate(hard, grown, kernel)
            Imgproc.erode(hard, shrunk, kernel)
            val band = mat()
            Core.subtract(grown, shrunk, band)
            val bandValues = floats(band)
            for (i in bandValues.indices) bandValues[i] = abs(bandValues[i])

            return Maps(
                smoothed[0], smoothed[1], smoothed[2], smoothed[3], floats(hard), bandValues,
                backgroundColours(binary),
            )
        } finally {
            mats.forEach { it.release() }
        }
    }

    /** Local background colour everywhere, by blurring confident background pixels outward. */
    private fun backgroundColours(binary: ByteArray): Array<FloatArray> {
        val w = work.width
        val h = work.height
        val pixels = IntArray(w * h)
        work.getPixels(pixels, 0, w, 0, 0, w, h)
        val size = Size((max(w, h) / 12 or 1).toDouble(), (max(w, h) / 12 or 1).toDouble())
        val weight = FloatArray(w * h) { if (binary[it].toInt() == 0) 1f else 0f }

        fun blur(values: FloatArray): FloatArray {
            val src = Mat(h, w, CvType.CV_32FC1)
            val dst = Mat()
            src.put(0, 0, values)
            Imgproc.boxFilter(src, dst, -1, size)
            val out = FloatArray(w * h)
            dst.get(0, 0, out)
            src.release()
            dst.release()
            return out
        }
        val total = blur(weight)
        return Array(3) { channel ->
            val shift = 16 - channel * 8
            val values = FloatArray(w * h) { weight[it] * ((pixels[it] shr shift) and 255) }
            val summed = blur(values)
            var mean = 0.0
            var count = 0.0
            for (i in values.indices) {
                mean += values[i]
                count += weight[i]
            }
            val fallback = if (count > 0) (mean / count).toFloat() else 127f
            FloatArray(w * h) { if (total[it] > 1e-3f) summed[it] / total[it] else fallback }
        }
    }

    suspend fun release() = lock.withLock {
        if (work !== source) work.recycle()
        if (guide !== source) guide.recycle()
        mapCache = null
    }
}
