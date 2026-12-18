@file:Suppress("UnsafeOptInUsageError")
@file:androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)

package com.mediastudio.app.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.util.Range
import android.util.Size
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.mediastudio.core.MediaException
import com.mediastudio.image.camera.Adjust
import com.mediastudio.image.camera.BorderStyle
import com.mediastudio.image.camera.CameraMath
import com.mediastudio.image.camera.CameraShape
import com.mediastudio.image.camera.DigicamEngine
import com.mediastudio.image.camera.DigicamLook
import com.mediastudio.image.camera.Frame
import com.mediastudio.image.camera.GpuLook
import com.mediastudio.image.camera.LightFx
import com.mediastudio.image.camera.LightKind
import com.mediastudio.image.camera.LightScene
import com.mediastudio.image.camera.CameraEffects
import com.mediastudio.image.camera.Clock
import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.view.Surface
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min

/** What the live picture should look like. Read by the camera thread for every frame. */
data class LiveSettings(
    val camera: com.mediastudio.image.camera.DigicamCamera,
    val setup: CameraSetup,
    val strength: Float,
    val shape: CameraShape,
    val mirror: Boolean,
    val date: String?,
    val adjust: Adjust = Adjust(),
)

/** What the bound camera can do; controls it cannot do are not shown. */
data class CameraAbilities(
    val front: Boolean,
    val canSwitch: Boolean,
    val flash: Boolean,
    val minZoom: Float,
    val maxZoom: Float,
    val exposure: IntRange?,
    val exposureStep: Float,
    val sensorPixels: Int,
    /** Set only when the camera lets sensitivity and exposure time be chosen. */
    val iso: IntRange? = null,
    val shutter: LongRange? = null,
)

/** CameraX: filtered live frames from image analysis, and full size stills from image capture. */
class CameraController(private val context: Context) {
    var abilities by mutableStateOf<CameraAbilities?>(null)
        private set
    /** Only used when the graphics processor cannot be had: the picture then comes as bitmaps. */
    var frame by mutableStateOf<Bitmap?>(null)
        private set
    /** The shape of the live picture (width over height), once the first frame is drawn. */
    var aspect by mutableFloatStateOf(0f)
        private set
    /** True when frames are drawn by the graphics processor straight onto the view. */
    var onScreen by mutableStateOf(true)
        private set
    /** A small copy of the finished picture, refreshed while recording, for the clip's thumbnail. */
    @Volatile var thumbnail: Bitmap? = null
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var zoom by mutableFloatStateOf(1f)
        private set
    var exposure by mutableIntStateOf(0)
        private set
    /** Chosen sensitivity and exposure time (nanoseconds); null leaves both to the camera. */
    var iso by mutableStateOf<Int?>(null)
        private set
    var shutter by mutableStateOf<Long?>(null)
        private set
    /** What the camera last chose by itself, the starting point for choosing by hand. */
    @Volatile var autoIso = 400
        private set
    @Volatile var autoShutter = 16_666_666L
        private set
    private var frameRate: Range<Int>? = null
    /** A small unfiltered square of the scene, for the look thumbnails. */
    var sample by mutableStateOf<Frame?>(null)
        private set

    @Volatile var live: LiveSettings? = null
    @Volatile private var wantSample = true
    @Volatile private var generation = 0

    private val thread = Executors.newSingleThreadExecutor()
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var analysis: ImageAnalysis? = null
    private var captureRotation = 0
    private var videoMode = false
    private var wantedSize: Size? = null
    private var recorder: androidx.camera.video.VideoCapture<androidx.camera.video.Recorder>? = null
    private var recording: androidx.camera.video.Recording? = null

    // Used by the camera thread only. Three bitmaps so that the one on screen is not overwritten (fallback only).
    private var raw = IntArray(0)
    private var turned: IntArray? = null
    private val bitmaps = arrayOfNulls<Bitmap>(3)
    private var next = 0
    private var maxLong = 960
    private val topLong get() = if (videoMode) 1280 else 960
    private var window: EGLSurface? = null
    private var windowSurface: Surface? = null
    @Volatile private var wanted: Surface? = null
    private var overlayKey: String? = null
    private var overlayPixels: IntArray? = null
    @Volatile private var overlayReady: Triple<String, java.nio.ByteBuffer, Int>? = null
    private val overlayBuffers = arrayOfNulls<java.nio.ByteBuffer>(2)
    private var overlayNext = 0
    private var overlayBusy = false
    private val painter = Executors.newSingleThreadExecutor()
    private var scene = LightScene()
    private var lightCount = 0
    private var liveWidth = 0
    private var liveHeight = 0
    private var liveRecorder: LiveRecorder? = null
    private var encoderWindow: EGLSurface? = null
    @Volatile private var pendingRecord: Triple<File, Boolean, (Boolean) -> Unit>? = null
    @Volatile private var stopRequested = false
    private var thumbAt = 0L
    private var lookTables: Pair<com.mediastudio.image.camera.DigicamLook, ByteArray>? = null
    private var average = 0f
    private var count = 0
    private var gpu: GpuRunner? = null
    private var gpuBroken = false

    private val results = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            if (iso != null || shutter != null) return
            result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { autoIso = it }
            result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { autoShutter = it }
        }
    }

    fun requestSample() {
        wantSample = true
    }

    fun bind(
        owner: LifecycleOwner, front: Boolean, flash: Int, rotation: Int, video: Boolean = false,
        photoSize: Size? = null,
    ) {
        videoMode = video
        wantedSize = photoSize
        val mine = ++generation
        error = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            // The screen may have gone while the camera service was starting.
            if (mine != generation) return@addListener
            try {
                start(future.get(), owner, front, flash, rotation, mine)
            } catch (_: Exception) {
                error = "The camera could not be started. Another app may be using it."
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun start(
        cameras: ProcessCameraProvider, owner: LifecycleOwner, front: Boolean, flash: Int, rotation: Int, mine: Int,
    ) {
        provider = cameras
        cameras.unbindAll()
        val hasBack = cameras.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
        val hasFront = cameras.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
        if (!hasBack && !hasFront) {
            error = "No camera was found on this device."
            return
        }
        val useFront = if (front) hasFront else !hasBack
        val selector = if (useFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val builder = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            if (videoMode) Size(1280, 960) else Size(960, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        )
                    )
                    .build()
            )
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setTargetRotation(rotation)
        Camera2Interop.Extender(builder).setSessionCaptureCallback(results)
        val frames = builder.build()
        frames.setAnalyzer(thread) { image -> analyse(image, mine) }
        // A capture no larger than the picture that is kept is much faster to take and to develop.
        val size4by3 = wantedSize
        val still = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                    .setResolutionStrategy(
                        if (size4by3 == null) ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY
                        else ResolutionStrategy(size4by3, ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                    )
                    .build()
            )
            .setTargetRotation(captureRotation)
            .build()
        // Photos and videos are bound one at a time: some phones cannot run both together with the live picture.
        val clip = if (videoMode) androidx.camera.video.VideoCapture.withOutput(
            androidx.camera.video.Recorder.Builder().setQualitySelector(
                androidx.camera.video.QualitySelector.from(
                    androidx.camera.video.Quality.HD,
                    androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(androidx.camera.video.Quality.SD),
                ),
            ).build(),
        ) else null
        val bound = if (clip != null) cameras.bindToLifecycle(owner, selector, frames, clip)
        else cameras.bindToLifecycle(owner, selector, frames, still)
        camera = bound
        recorder = clip
        capture = if (clip != null) null else still
        analysis = frames
        val hasFlash = bound.cameraInfo.hasFlashUnit()
        if (clip == null) still.flashMode = if (hasFlash) flash else ImageCapture.FLASH_MODE_OFF
        val light = bound.cameraInfo.exposureState
        val range = light.exposureCompensationRange
        val info = Camera2CameraInfo.from(bound.cameraInfo)
        val largest = info.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?.getOutputSizes(ImageFormat.JPEG)?.maxByOrNull { it.width.toLong() * it.height }
        val manual = info.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
            ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true
        // Many phones list the ranges without announcing the "manual sensor" ability, and still obey them.
        val isoRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val timeRange = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        if (!manual) android.util.Log.i("Camera", "manual sensor ability not listed; trying the ranges anyway")
        // A steady 30 frames a second, where the camera offers it, keeps motion smooth in dim light.
        frameRate = info.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            ?.filter { it.upper == 30 && it.lower >= 24 }?.maxByOrNull { it.lower }
        val zooming = bound.cameraInfo.zoomState.value
        zoom = zooming?.zoomRatio ?: 1f
        exposure = light.exposureCompensationIndex
        abilities = CameraAbilities(
            front = useFront,
            canSwitch = hasBack && hasFront,
            flash = hasFlash,
            minZoom = zooming?.minZoomRatio ?: 1f,
            maxZoom = zooming?.maxZoomRatio ?: 1f,
            exposure = if (light.isExposureCompensationSupported) range.lower..range.upper else null,
            exposureStep = light.exposureCompensationStep.toFloat(),
            sensorPixels = if (clip != null || largest == null) 0 else largest.width * largest.height,
            iso = isoRange?.let { it.lower..it.upper },
            // Slower than an eighth of a second would freeze the viewfinder.
            shutter = timeRange?.let {
                val from = maxOf(it.lower, 500_000L)
                val to = minOf(it.upper, 125_000_000L)
                if (from < to) from..to else null
            },
        )
        if (isoRange == null || timeRange == null) {
            iso = null
            shutter = null
        }
        applyRequest()
    }

    fun updateIso(value: Int?) {
        val range = abilities?.iso ?: return
        iso = value?.coerceIn(range.first, range.last)
        // Choosing one by hand holds the other where the camera had it.
        if (iso != null && shutter == null) {
            shutter = abilities?.shutter?.let { autoShutter.coerceIn(it.first, it.last) }
        }
        if (value == null) shutter = null
        applyRequest()
    }

    fun updateShutter(value: Long?) {
        val range = abilities?.shutter ?: return
        shutter = value?.coerceIn(range.first, range.last)
        if (shutter != null && iso == null) iso = abilities?.iso?.let { autoIso.coerceIn(it.first, it.last) }
        if (value == null) iso = null
        applyRequest()
    }

    /** Puts the chosen ISO and shutter speed on the camera again, e.g. just before a photo. */
    fun reapply() = applyRequest()

    private fun applyRequest() {
        val bound = camera ?: return
        val options = CaptureRequestOptions.Builder()
        val sensitivity = iso
        val time = shutter
        if (sensitivity != null && time != null && abilities?.iso != null && abilities?.shutter != null) {
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, sensitivity)
            options.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, time)
            // A frame lasts at least as long as its exposure; a steady 30 a second otherwise.
            options.setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(time, 33_333_333L))
            // Everything automatic that would fight the chosen exposure is left alone.
            options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, false)
            options.setCaptureRequestOption(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO)
        } else {
            frameRate?.let { options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        }
        Camera2CameraControl.from(bound.cameraControl).setCaptureRequestOptions(options.build())
    }

    /**
     * Starts recording a clip to [target]; [done] says whether a usable file was written. The clip is what the
     * screen shows, with the look, light and border, drawn once by the graphics processor.
     */
    fun startRecording(target: File, audio: Boolean, done: (Boolean) -> Unit): Boolean {
        if (isRecording) return false
        if (!gpuBroken && analysis != null) {
            stopRequested = false
            pendingRecord = Triple(target, audio, done)
            return true
        }
        // Without the graphics processor the plain camera recording is the fallback (no effects).
        val output = recorder?.output ?: return false
        var pending = output.prepareRecording(context, androidx.camera.video.FileOutputOptions.Builder(target).build())
        if (audio) pending = pending.withAudioEnabled()
        recording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            if (event is androidx.camera.video.VideoRecordEvent.Finalize) {
                recording = null
                done(!event.hasError() || target.length() > 0)
            }
        }
        return true
    }

    fun stopRecording() {
        recording?.stop()
        if (pendingRecord != null) pendingRecord = null else if (liveRecorder != null) stopRequested = true
    }

    val isRecording: Boolean
        get() = recording != null || pendingRecord != null || liveRecorder != null

    fun unbind() {
        generation++
        pendingRecord = null
        if (liveRecorder != null) stopRequested = true
        recording?.stop()
        recording = null
        recorder = null
        analysis?.clearAnalyzer()
        provider?.unbindAll()
        camera = null
        capture = null
        analysis = null
        abilities = null
        frame = null
        aspect = 0f
    }

    fun zoomTo(ratio: Float) {
        val can = abilities ?: return
        zoom = ratio.coerceIn(can.minZoom, can.maxZoom)
        camera?.cameraControl?.setZoomRatio(zoom)
    }

    fun exposeAt(index: Int) {
        val range = abilities?.exposure ?: return
        exposure = index.coerceIn(range.first, range.last)
        camera?.cameraControl?.setExposureCompensationIndex(exposure)
    }

    fun setFlash(mode: Int) {
        if (abilities?.flash == true) capture?.flashMode = mode
    }

    /** How the phone is being held, so that photos come out upright even with auto rotate off. */
    fun setCaptureRotation(rotation: Int) {
        captureRotation = rotation
        capture?.targetRotation = rotation
    }

    suspend fun takePicture(target: File, onExposure: () -> Unit = {}) = suspendCancellableCoroutine<Unit> { result ->
        val still = capture
        if (still == null) {
            result.resumeWithException(MediaException("The camera is not ready."))
        } else {
            val options = ImageCapture.OutputFileOptions.Builder(target).build()
            still.takePicture(
                options, ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onCaptureStarted() = onExposure()

                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        if (result.isActive) result.resume(Unit)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (result.isActive) {
                            result.resumeWithException(MediaException("The photo could not be taken.", exception))
                        }
                    }
                },
            )
        }
    }

    /** Called by the view when its surface is there (or gone: null). */
    fun showOn(surface: Surface?) {
        wanted = surface
        if (surface == null) {
            // The surface must not be released before the graphics thread has let go of it.
            thread.execute { dropWindow() }
        }
    }

    private fun dropWindow() {
        val runner = gpu
        val old = window
        if (runner != null && old != null) runner.destroyWindow(old)
        window = null
        windowSurface = null
    }

    private fun analyse(image: ImageProxy, mine: Int) {
        try {
            val settings = live ?: return
            if (mine != generation) return
            if (!gpuBroken) {
                if (drawLive(image, settings, mine)) return
            }
            drawFallback(image, settings, mine)
        } catch (_: RuntimeException) {
            // A frame that arrives while the camera is closing is simply dropped.
        } finally {
            image.close()
        }
    }

    /** The whole path on the graphics processor; false if this phone cannot do it. */
    private fun drawLive(image: ImageProxy, settings: LiveSettings, mine: Int): Boolean {
        val began = System.nanoTime()
        try {
            val runner = gpu ?: GpuRunner().also { gpu = it }
            val plane = image.planes[0]
            val stride = plane.rowStride / 4
            val degrees = ((image.imageInfo.rotationDegrees % 360) + 360) % 360
            val sideways = degrees == 90 || degrees == 270
            val uw = if (sideways) image.height else image.width
            val uh = if (sideways) image.width else image.height
            val box = CameraMath.crop(uw, uh, settings.shape)
            val long = maxOf(box.width, box.height)
            val limit = if (liveRecorder != null) liveWidth.coerceAtLeast(liveHeight) else maxLong
            val scale = if (long > limit) limit.toFloat() / long else 1f
            val w = maxOf(2, (box.width * scale).toInt() and 1.inv())
            val h = maxOf(2, (box.height * scale).toInt() and 1.inv())
            // While a clip is recorded its size stays what it was.
            val outW = if (liveRecorder != null) liveWidth else w
            val outH = if (liveRecorder != null) liveHeight else h
            val bytes = plane.buffer
            runner.upload(bytes, stride, image.width, image.height)
            runner.orient(
                degrees, settings.mirror, image.width.toFloat() / stride, 1f,
                box.x.toFloat() / uw, box.y.toFloat() / uh, box.width.toFloat() / uw, box.height.toFloat() / uh,
                outW, outH,
            )
            if (wantSample) {
                wantSample = false
                val small = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
                // The look list shows a square of the scene, unfiltered.
                runner.orient(
                    degrees, settings.mirror, image.width.toFloat() / stride, 1f,
                    (uw - minOf(uw, uh)) / 2f / uw, (uh - minOf(uw, uh)) / 2f / uh,
                    minOf(uw, uh).toFloat() / uw, minOf(uw, uh).toFloat() / uh, 112, 112,
                )
                runner.grabSource(112, 112, small)
                val ints = IntArray(112 * 112)
                small.getPixels(ints, 0, 112, 0, 0, 112, 112)
                small.recycle()
                sample = Frame(ints, 112, 112)
                runner.orient(
                    degrees, settings.mirror, image.width.toFloat() / stride, 1f,
                    box.x.toFloat() / uw, box.y.toFloat() / uh, box.width.toFloat() / uw, box.height.toFloat() / uh,
                    outW, outH,
                )
            }
            val camera = settings.camera
            val setup = settings.setup
            val lit = setup.light != com.mediastudio.image.camera.LightKind.OFF && setup.lightAmount > 0f
            if (lit && (lightCount++ % 4 == 0)) {
                val upright = { x: Int, y: Int -> sensorColour(bytes, stride, image.width, image.height, degrees, settings.mirror, uw, uh, box, w, h, x, y) }
                scene = scene.toward(LightFx.analyse(w, h, upright), if (scene.sources.isEmpty()) 1f else 0.5f)
            }
            val steps = GpuLook.plan(
                camera.look, settings.strength, settings.adjust, camera.fisheye && setup.fisheye,
                outW, outH, ++count, setup.light, scene, setup.lightAmount, lightPhase(),
            )
            var tables = lookTables
            if (tables == null || tables.first !== camera.look) {
                tables = camera.look to GpuLook.tables(camera.look)
                lookTables = tables
            }
            val picture = runner.develop(tables.second, steps)
            follow(runner, settings, outW, outH)
            // Frames before a surface exists are only developed.
            val surface = wanted
            if (surface != null && surface !== windowSurface) {
                dropWindow()
                window = runner.window(surface)
                windowSurface = surface
            }
            val now = System.nanoTime()
            window?.let { runner.present(it, picture) }
            record(runner, picture, outW, outH, settings, now)
            thumb(runner, picture, outW, outH)
            if (aspect != outW.toFloat() / outH) aspect = outW.toFloat() / outH
            if (!onScreen) onScreen = true
            if (liveRecorder == null) adapt((System.nanoTime() - began) / 1e6f)
            return true
        } catch (error: RuntimeException) {
            if (error is IllegalStateException || error is IllegalArgumentException || error is UnsupportedOperationException) {
                // This phone cannot do it; the bitmap path takes over, and a clip in progress ends.
                gpuBroken = true
                onScreen = false
                finishLive(true)
                runCatching { gpu?.close() }
                gpu = null
                window = null
                windowSurface = null
                return false
            }
            throw error
        }
    }

    /**
     * The overlay (border and date) is painted on its own thread, at a size that does not follow the live picture's
     * adaptive size, so changing the size never repaints it. It is converted to bytes there too; the graphics
     * thread only hands it over.
     */
    private fun follow(runner: GpuRunner, settings: LiveSettings, frameW: Int, frameH: Int) {
        val setup = settings.setup
        val stamped = if (setup.stamp) settings.date else null
        val framed = setup.border != BorderStyle.NONE
        val moving = framed && setup.border != BorderStyle.PHOTO_WHITE && setup.border != BorderStyle.PHOTO_BLACK &&
            setup.border != BorderStyle.INSTANT && setup.border != BorderStyle.FILM && setup.border != BorderStyle.SLIDE
        val second = if (moving) System.currentTimeMillis() / 1000L else 0L
        val long = maxOf(frameW, frameH)
        val scale = 1024f / long
        val w = maxOf(2, (frameW * scale).toInt() and 1.inv())
        val h = maxOf(2, (frameH * scale).toInt() and 1.inv())
        val key = if (!framed && stamped == null) "" else
            "${w}x$h|${setup.border}|${setup.thickness}|$stamped|${setup.stampColour}|${setup.corner}|$second"
        overlayReady?.let { (readyKey, bytes, size) ->
            overlayReady = null
            // A picture of the same shape is still right while the next second's one is being painted.
            if (readyKey == key || readyKey.startsWith("${w}x$h|")) {
                runner.setOverlay(bytes, size shr 16, size and 0xFFFF)
                overlayKey = readyKey
            }
        }
        if (key.isEmpty()) {
            if (overlayKey != "") {
                runner.setOverlay(null, 0, 0)
                overlayKey = ""
            }
            return
        }
        if (key != overlayKey && !overlayBusy) {
            overlayBusy = true
            val colour = setup.stampColour
            val slot = overlayNext
            overlayNext = 1 - overlayNext
            painter.execute {
                try {
                    val pixels = CameraEffects.overlay(
                        w, h, setup.border, setup.thickness, Clock.now(), stamped, colour, setup.corner,
                    )
                    var bytes = overlayBuffers[slot]
                    if (bytes == null || bytes.capacity() < w * h * 4) {
                        bytes = java.nio.ByteBuffer.allocateDirect(w * h * 4).order(java.nio.ByteOrder.nativeOrder())
                        overlayBuffers[slot] = bytes
                    }
                    bytes!!.clear()
                    val ints = bytes.asIntBuffer()
                    // Premultiplied ARGB to the byte order R, G, B, A of a little endian word: A B G R.
                    for (i in 0 until w * h) {
                        val c = pixels[i]
                        ints.put((c and 0xFF00FF00.toInt()) or ((c shr 16) and 0xFF) or ((c and 0xFF) shl 16))
                    }
                    overlayReady = Triple(key, bytes, w * 65536 + h)
                } catch (_: RuntimeException) {
                } finally {
                    overlayBusy = false
                }
            }
        }
    }

    /** Colour (0xRRGGBB) of the finished frame's pixel (x, y), read from the sensor's bytes. */
    private fun sensorColour(
        bytes: java.nio.ByteBuffer, stride: Int, width: Int, height: Int, degrees: Int, mirror: Boolean,
        uw: Int, uh: Int, box: com.mediastudio.image.camera.Box, w: Int, h: Int, x: Int, y: Int,
    ): Int {
        val ux = box.x + ((x + 0.5f) * box.width / w).toInt().coerceIn(0, box.width - 1)
        val uy = box.y + ((y + 0.5f) * box.height / h).toInt().coerceIn(0, box.height - 1)
        val fx = if (mirror) uw - 1 - ux else ux
        val col: Int
        val row: Int
        when (degrees) {
            90 -> { col = uy; row = height - 1 - fx }
            180 -> { col = width - 1 - fx; row = height - 1 - uy }
            270 -> { col = width - 1 - uy; row = fx }
            else -> { col = fx; row = uy }
        }
        val at = (row.coerceIn(0, height - 1) * stride + col.coerceIn(0, width - 1)) * 4
        if (at + 2 >= bytes.limit()) return 0
        return ((bytes.get(at).toInt() and 255) shl 16) or ((bytes.get(at + 1).toInt() and 255) shl 8) or (bytes.get(at + 2).toInt() and 255)
    }

    /** Starts and ends the recording from the frame loop, since only this thread may draw. */
    private fun record(runner: GpuRunner, picture: Int, w: Int, h: Int, settings: LiveSettings, now: Long) {
        pendingRecord?.let { (file, audio, done) ->
            pendingRecord = null
            try {
                val width = (w + 8) / 16 * 16
                val height = (h + 8) / 16 * 16
                val made = LiveRecorder(file, maxOf(16, width), maxOf(16, height), audio)
                liveRecorder = made
                liveWidth = w
                liveHeight = h
                finishCallback = done
                encoderWindow = runner.window(made.input)
                thumbAt = 0L
            } catch (_: Exception) {
                liveRecorder?.let { runCatching { it.finish() } }
                liveRecorder = null
                done(false)
            }
        }
        val made = liveRecorder ?: return
        if (stopRequested) {
            finishLive(false)
            return
        }
        val target = encoderWindow ?: return
        runner.present(target, picture, made.stamp(), made.width, made.height)
    }

    private var finishCallback: ((Boolean) -> Unit)? = null

    /** Closes the clip on its own thread, because the encoder takes a moment to finish. */
    private fun finishLive(abandon: Boolean) {
        val made = liveRecorder ?: return
        val callback = finishCallback
        liveRecorder = null
        finishCallback = null
        stopRequested = false
        val target = encoderWindow
        encoderWindow = null
        if (target != null) runCatching { gpu?.destroyWindow(target) }
        Thread({
            val ok = try { made.finish() } catch (_: Exception) { false }
            callback?.invoke(ok)
        }, "live-finish").start()
    }

    private fun thumb(runner: GpuRunner, picture: Int, w: Int, h: Int) {
        if (liveRecorder == null) return
        val now = System.nanoTime()
        if (now - thumbAt < 2_000_000_000L && thumbAt != 0L) return
        thumbAt = now
        val width = 160
        val height = maxOf(1, (160f * h / w).toInt())
        val small = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        runner.grab(picture, width, height, small)
        thumbnail = small
    }

    /** The bitmap path, for phones whose graphics processor will not do the work. */
    private fun drawFallback(image: ImageProxy, settings: LiveSettings, mine: Int) {
        val began = System.nanoTime()
        val plane = image.planes[0]
        val stride = plane.rowStride / 4
        val ints = plane.buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN).apply { rewind() }.asIntBuffer()
        val needed = stride * image.height
        if (raw.size != needed) raw = IntArray(needed)
        // The last row may come without its padding.
        ints.get(raw, 0, min(needed, ints.remaining()))
        val degrees = image.imageInfo.rotationDegrees
        if (wantSample) {
            wantSample = false
            val small = CameraMath.orient(
                raw, stride, image.width, image.height, degrees, settings.mirror, CameraShape.SQUARE, 112,
            )
            CameraMath.swapRedBlue(small.pixels)
            sample = small
        }
        val upright = CameraMath.orient(
            raw, stride, image.width, image.height, degrees, settings.mirror, settings.shape, maxLong, turned,
        )
        turned = upright.pixels
        val shown = developCpu(upright, settings)
        next = (next + 1) % bitmaps.size
        if (mine == generation) {
            frame = shown
            aspect = shown.width.toFloat() / shown.height
        }
        adapt((System.nanoTime() - began) / 1e6f)
    }

    /** A bitmap that is not the one on screen. */
    private fun spare(width: Int, height: Int): Bitmap {
        var bitmap = bitmaps[next]
        if (bitmap == null || bitmap.width != width || bitmap.height != height) {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            bitmaps[next] = bitmap
        }
        return bitmap
    }

    /** Goes round once every six seconds; the light shimmers with it. */
    private fun lightPhase(): Float = ((System.nanoTime() / 1_000_000L) % 6000L) / 6000f

    private fun developCpu(upright: Frame, settings: LiveSettings): Bitmap {
        CameraMath.swapRedBlue(upright.pixels)
        val lit = settings.setup.light != LightKind.OFF
        if (lit && lightCount++ % 4 == 0) {
            val measured = LightFx.analyse(upright.pixels, upright.width, upright.height)
            scene = scene.toward(measured, if (scene.sources.isEmpty()) 1f else 0.5f)
        }
        val shown = Develop.run(
            upright.pixels, upright.width, upright.height, settings.camera, settings.setup, settings.strength,
            settings.date, ++count, adjust = settings.adjust,
            lightScene = if (lit) scene else null,
            lightPhase = lightPhase(),
        )
        val bitmap = spare(shown.width, shown.height)
        bitmap.setPixels(shown.data, 0, shown.width, 0, 0, shown.width, shown.height)
        return bitmap
    }

    /** Trades preview detail for a steady frame rate on slower phones. */
    private fun adapt(milliseconds: Float) {
        average = if (average == 0f) milliseconds else average * 0.85f + milliseconds * 0.15f
        if (average > 30f && maxLong > 400) {
            // Over budget: drop fast (by more when far over), climb back slowly, so the preview stays smooth.
            maxLong = maxOf(400, maxLong - if (average > 55f) 200 else 120)
            average = 0f
        } else if (average < 14f && maxLong < topLong) {
            maxLong += 80
            average = 0f
        }
    }

    fun shutdown() {
        unbind()
        thread.execute {
            finishLive(true)
            gpu?.close()
            gpu = null
        }
        thread.shutdown()
        painter.shutdown()
    }
}
