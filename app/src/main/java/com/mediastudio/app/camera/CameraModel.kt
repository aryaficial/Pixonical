package com.mediastudio.app.camera

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediastudio.app.MediaStudioApp
import com.mediastudio.video.applyLook
import com.mediastudio.core.Errors
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.camera.Adjust
import com.mediastudio.image.camera.CameraMath
import com.mediastudio.image.camera.CameraShape
import com.mediastudio.image.camera.DateStamp
import com.mediastudio.image.camera.Cameras
import com.mediastudio.image.camera.DigicamCamera
import com.mediastudio.image.camera.BorderStyle
import com.mediastudio.image.camera.StampFormat
import com.mediastudio.image.camera.LightKind
import com.mediastudio.image.camera.Stamp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.media.MediaActionSound
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

enum class SaveTarget(val label: String) {
    DEVICE("Phone gallery"), APP("Digicam gallery inside the app"),
}

data class CameraOptions(
    val camera: String = Cameras.all[0].id,
    val strength: Float = 1f,
    val shape: CameraShape = CameraShape.CLASSIC,
    val timer: Int = 0,
    val flash: Int = ImageCapture.FLASH_MODE_OFF,
    val front: Boolean = false,
    val grid: Boolean = false,
    val mirrorSelfie: Boolean = true,
    val size: String = "5mp",
    val keepOriginal: Boolean = false,
    val saveTo: SaveTarget = SaveTarget.DEVICE,
    val shutterSound: Boolean = false,
    /** Video mode, in cameras that record. */
    val video: Boolean = false,
    /** Set by hand for this session only. */
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val smooth: Float = 0f,
    val glow: Float = 0f,
) {
    val adjust get() = Adjust(temperature, tint, smooth, glow)
}

/** A photo that was imported and waits to be saved: the untouched picture and a smaller copy for the looks. */
class Shot(
    val full: Bitmap,
    val small: Bitmap,
    val pixels: IntArray,
    val date: Long,
    val seed: Int,
    val taken: Long,
)

/** One photo or video of a batch: a small thumbnail and the camera chosen for it. The picture itself is read when shown. */
class BatchItem(
    val id: Long, val uri: Uri, val thumb: Bitmap, val video: Boolean, val camera: String, val glow: Float = 0f,
    /** The border, light effect, date stamp and the rest, for this photo's camera. */
    val setup: CameraSetup,
    val strength: Float = 1f,
) {
    val key get() = "$id:$camera:$glow:$strength:$setup"
    fun copy(
        camera: String = this.camera, glow: Float = this.glow, setup: CameraSetup = this.setup, strength: Float = this.strength,
    ) = BatchItem(id, uri, thumb, video, camera, glow, setup, strength)
}

/** How far the opening of the chosen photos has got, for the importing animation. */
class ImportProgress(val done: Int, val total: Int) {
    val fraction get() = if (total <= 0) 0f else done.toFloat() / total
}

private const val MAX_BATCH = 60
private const val PREVIEW_PIXELS = 1_000_000
/** Videos are developed at this long side: sharp enough for a phone, and several times faster than full size. */
private const val VIDEO_SIDE = 1280

class CameraModel(app: Application) : AndroidViewModel(app) {
    private val services = (app as MediaStudioApp).services
    private val preferences = app.getSharedPreferences("camera", Context.MODE_PRIVATE)
    val controller = CameraController(app)

    var options by mutableStateOf(load())
        private set
    /** The options of the chosen camera. */
    var setup by mutableStateOf(loadSetup(Cameras.of(options.camera)))
        private set
    /** An imported photo being worked on; null while the viewfinder is shown. */
    var shot by mutableStateOf<Shot?>(null)
        private set
    /** The small copy of the imported photo with the chosen camera. */
    var developed by mutableStateOf<Bitmap?>(null)
        private set
    /** Shown only for work the person asked for, such as opening an imported photo. */
    var busy by mutableStateOf<String?>(null)
        private set
    var countdown by mutableStateOf(0)
        private set
    var message by mutableStateOf<String?>(null)
    var saved by mutableStateOf<Uri?>(null)
        private set
    /** The newest picture taken, shown on the gallery button. */
    var lastPhoto by mutableStateOf<Bitmap?>(null)
        private set
    /** The filters kept in the quick row of the filter sheet. */
    var frequent by mutableStateOf(loadFrequent())
        private set
    var recording by mutableStateOf(false)
        private set
    var recordSeconds by mutableStateOf(0)
        private set
    /** Photos chosen together, each with its own camera; null when no batch is open. */
    var batch by mutableStateOf<List<BatchItem>?>(null)
        private set
    /** Set while chosen photos are being opened; drives the importing animation. */
    var importing by mutableStateOf<ImportProgress?>(null)
        private set
    var batchAt by mutableStateOf(0)
        private set
    /** The current batch photo developed with its camera. */
    var batchPreview by mutableStateOf<Bitmap?>(null)
        private set
    /** Counts finished saves of a batch, so the screen can open the Digicam gallery. */
    var galleryRequest by mutableStateOf(0)
        private set
    /** The current batch item as it was, for the compare button. */
    var batchOriginal by mutableStateOf<Bitmap?>(null)
        private set
    private val previews = object : android.util.LruCache<String, Bitmap>(10) {}
    private val originals = object : android.util.LruCache<Long, Bitmap>(5) {}
    private val batchRenders = MutableStateFlow(0)
    private var batchJob: Job? = null
    private var action: Job? = null
    private var timerJob: Job? = null
    @Volatile private var working = false
    private val renders = MutableStateFlow(0)
    private var sound: MediaActionSound? = null

    // The photo click is a short sound of our own, kept ready in a sound pool so it starts at once.
    private var clickId = 0
    private var clickReady = false
    private val clicks: android.media.SoundPool by lazy {
        android.media.SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
        ).build().also { pool ->
            pool.setOnLoadCompleteListener { _, _, status -> clickReady = status == 0 }
            clickId = pool.load(getApplication<Application>(), com.mediastudio.app.R.raw.shutter_click, 1)
        }
    }

    val camera: DigicamCamera get() = Cameras.of(options.camera)

    init {
        clicks // load the click now, so the first photo has it too
        publish()
        // The gallery button shows the newest picture from the start.
        refreshLastPhoto()
        viewModelScope.launch(Dispatchers.Default) {
            batchRenders.collect {
                val list = batch ?: return@collect
                val item = list.getOrNull(batchAt) ?: return@collect
                try {
                    val small = originals.get(item.id) ?: openOriginal(item).also { originals.put(item.id, it) }
                    if (batch?.getOrNull(batchAt)?.id == item.id) batchOriginal = small
                    val key = item.key
                    previews.get(key)?.let { batchPreview = it; return@collect }
                    val chosen = Cameras.of(item.camera)
                    val setup = item.setup
                    val picture = StillDeveloper.develop(
                        small, chosen, setup, item.strength, Adjust(glow = item.glow),
                        DateStamp.text(item.id / 1000, setup.stampFormat), (item.id % 100_000).toInt(),
                    )
                    previews.put(key, picture)
                    if (batch?.getOrNull(batchAt)?.key == key) batchPreview = picture
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    message = Errors.describe(e)
                }
            }
        }
        // A state flow skips requests that arrive while one picture is being made.
        viewModelScope.launch(Dispatchers.Default) {
            renders.collect {
                val s = shot ?: return@collect
                val current = options
                val chosen = Cameras.of(current.camera)
                val chosenSetup = setup
                try {
                    // The graphics processor develops the preview; the processor only takes over if it cannot.
                    val picture = StillDeveloper.develop(
                        s.small, chosen, chosenSetup, current.strength, current.adjust,
                        DateStamp.text(s.date, chosenSetup.stampFormat), s.seed,
                    )
                    if (shot === s) developed = picture
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    message = Errors.describe(e)
                }
            }
        }
    }

    /** Reads the newest picture again, for the gallery button. Called after the gallery may have deleted it. */
    fun refreshLastPhoto() {
        viewModelScope.launch {
            try {
                val context = getApplication<Application>()
                val newest = DigicamStore.list(context).firstOrNull()
                lastPhoto = if (newest == null) null else withContext(Dispatchers.IO) {
                    val file = newest.file
                    when {
                        file == null -> ImageCodec.decode(context, newest.uri, 40_000).bitmap
                        newest.video -> videoFrame(file)
                        else -> BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 8 })
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                lastPhoto = null
            }
        }
    }

    /** Counts exposures, so the viewfinder can blink its shutter at the moment of each one. */
    var exposures by mutableStateOf(0)
        private set

    /** Favourite filters, the one added last first. */
    private fun loadFrequent(): List<String> =
        preferences.getString("favourites", null).orEmpty().split(',')
            .filter { id -> Cameras.all.any { it.id == id } }.distinct()

    /** Adds or removes a favourite. A new favourite goes to the front of the selector. */
    fun toggleFrequent(id: String) {
        val next = if (id in frequent) frequent - id else listOf(id) + frequent
        frequent = next
        preferences.edit().putString("favourites", next.joinToString(",")).apply()
    }

    /** 0 video, 1 photo. */
    fun setMode(mode: Int) {
        if (recording) return
        change { it.copy(video = mode != 1) }
    }

    private fun load(): CameraOptions {
        val d = CameraOptions()
        return CameraOptions(
            camera = (preferences.getString("camera", d.camera) ?: d.camera).takeIf { id -> Cameras.all.any { it.id == id } } ?: d.camera,
            strength = preferences.getFloat("strength", d.strength),
            shape = CameraShape.entries.firstOrNull { it.name == preferences.getString("shape", null) } ?: d.shape,
            timer = preferences.getInt("timer", d.timer),
            flash = preferences.getInt("flash", d.flash),
            front = preferences.getBoolean("front", d.front),
            grid = preferences.getBoolean("grid", d.grid),
            mirrorSelfie = preferences.getBoolean("mirror", d.mirrorSelfie),
            size = preferences.getString("size2", d.size) ?: d.size,
            keepOriginal = preferences.getBoolean("keepOriginal", d.keepOriginal),
            saveTo = SaveTarget.entries.firstOrNull { it.name == preferences.getString("saveTo", null) } ?: d.saveTo,
            shutterSound = preferences.getBoolean("shutterSound", d.shutterSound),
            video = false,
        )
    }

    private fun loadSetup(c: DigicamCamera): CameraSetup {
        val d = CameraSetup.defaults(c)
        val key = "cam.${c.id}."
        return CameraSetup(
            stamp = preferences.getBoolean(key + "stamp", d.stamp),
            stampColour = Stamp.entries.firstOrNull { it.name == preferences.getString(key + "colour", null) && it != Stamp.NONE } ?: d.stampColour,
            stampFormat = StampFormat.entries.firstOrNull { it.name == preferences.getString(key + "format", null) } ?: d.stampFormat,
            corner = preferences.getInt(key + "corner", d.corner).coerceIn(0, 5),
            border = BorderStyle.entries.firstOrNull { it.name == preferences.getString(key + "border", null) }
                ?.takeIf { it in c.borders } ?: d.border,
            thickness = preferences.getFloat(key + "thickness", d.thickness),
            fisheye = c.fisheye && preferences.getBoolean(key + "fisheye", d.fisheye),
            light = LightKind.entries.firstOrNull { it.name == preferences.getString(key + "light", null) } ?: d.light,
            lightAmount = preferences.getFloat(key + "lightAmount", d.lightAmount).coerceIn(0f, 1f),
        )
    }

    fun change(update: (CameraOptions) -> CameraOptions) {
        val next = update(options)
        if (next == options) return
        val cameraChanged = next.camera != options.camera
        val redraw = cameraChanged || next.strength != options.strength || next.adjust != options.adjust
        // A camera that does not record leaves video mode.
        val fixed = next
        val modeChanged = fixed.video != options.video
        val before = options
        options = fixed
        if (cameraChanged) setup = loadSetup(Cameras.of(fixed.camera))
        // Only what changed is written, so dragging a slider does not rewrite every setting on each step.
        val edit = preferences.edit()
        if (fixed.camera != before.camera) edit.putString("camera", fixed.camera)
        if (fixed.strength != before.strength) edit.putFloat("strength", fixed.strength)
        if (fixed.shape != before.shape) edit.putString("shape", fixed.shape.name)
        if (fixed.timer != before.timer) edit.putInt("timer", fixed.timer)
        if (fixed.flash != before.flash) edit.putInt("flash", fixed.flash)
        if (fixed.front != before.front) edit.putBoolean("front", fixed.front)
        if (fixed.grid != before.grid) edit.putBoolean("grid", fixed.grid)
        if (fixed.mirrorSelfie != before.mirrorSelfie) edit.putBoolean("mirror", fixed.mirrorSelfie)
        if (fixed.size != before.size) edit.putString("size2", fixed.size)
        if (fixed.keepOriginal != before.keepOriginal) edit.putBoolean("keepOriginal", fixed.keepOriginal)
        if (fixed.saveTo != before.saveTo) edit.putString("saveTo", fixed.saveTo.name)
        if (fixed.shutterSound != before.shutterSound) edit.putBoolean("shutterSound", fixed.shutterSound)
        edit.apply()
        publish()
        if (fixed.flash != before.flash) controller.setFlash(fixed.flash)
        if (modeChanged) videoModeChanged++
        if (redraw && shot != null) {
            saved = null
            renders.value++
        }
    }

    /** Counts mode changes, so the screen rebinds the camera for photos or video. */
    var videoModeChanged by mutableStateOf(0)
        private set

    /** Changes an option of the chosen camera only. */
    fun changeSetup(update: (CameraSetup) -> CameraSetup) {
        val next = update(setup)
        if (next == setup) return
        setup = next
        val key = "cam.${camera.id}."
        preferences.edit()
            .putBoolean(key + "stamp", next.stamp).putString(key + "colour", next.stampColour.name)
            .putString(key + "format", next.stampFormat.name).putInt(key + "corner", next.corner)
            .putString(key + "border", next.border.name).putFloat(key + "thickness", next.thickness)
            .putBoolean(key + "fisheye", next.fisheye)
            .putString(key + "light", next.light.name).putFloat(key + "lightAmount", next.lightAmount)
            .apply()
        publish()
        if (shot != null) {
            saved = null
            renders.value++
        }
    }

    /** Puts every option of the chosen camera back to how the camera came. */
    fun resetCamera() = changeSetup { CameraSetup.defaults(camera) }

    private fun publish() {
        controller.live = LiveSettings(
            camera, setup, options.strength, options.shape,
            mirror = controller.abilities?.front ?: options.front,
            date = DateStamp.text(System.currentTimeMillis(), setup.stampFormat),
            adjust = options.adjust,
        )
    }

    /** Called once a camera is bound, so the preview mirrors the right one. */
    fun cameraReady() = publish()

    private fun click(start: Boolean? = null) {
        if (!options.shutterSound) return
        if (start == null) {
            if (clickReady) { clicks.play(clickId, 1f, 1f, 1, 0, 1f); return }
            clicks // starts loading for the next time
        }
        val player = sound ?: MediaActionSound().also { sound = it }
        player.play(
            when (start) {
                null -> MediaActionSound.SHUTTER_CLICK
                true -> MediaActionSound.START_VIDEO_RECORDING
                false -> MediaActionSound.STOP_VIDEO_RECORDING
            },
        )
    }

    /** Photos are developed and saved one after another, so a quick second press never waits for the first. */
    private val pipeline = Mutex()

    /**
     * Takes a photo after the timer and saves it straight to the Digicam gallery. The viewfinder is never
     * left: a small copy reaches the gallery first, and the full size picture is developed behind it.
     * Pressing during a countdown stops it.
     */
    fun shutter() {
        if (countdown > 0) {
            action?.cancel()
            countdown = 0
            return
        }
        if (working || controller.abilities == null || options.video) return
        working = true
        action = viewModelScope.launch {
            try {
                for (second in options.timer downTo 1) {
                    countdown = second
                    delay(1000)
                }
                countdown = 0
                controller.reapply()
                click()
                val folder = File(getApplication<Application>().cacheDir, "camera").apply { mkdirs() }
                val file = File(folder, "capture-${System.nanoTime()}.jpg")
                val front = controller.abilities?.front == true
                val snapshot = options
                val snapshotSetup = setup
                val wanted = selectedPixels()
                try {
                    controller.takePicture(file) { exposures++ }
                } catch (e: Throwable) {
                    file.delete()
                    throw e
                }
                // The shutter is free again as soon as the sensor has delivered; the rest happens behind the scenes.
                val id = System.nanoTime()
                val mirror = front && snapshot.mirrorSelfie
                viewModelScope.launch {
                    // First a small version, so the shot is in the gallery at once.
                    showAtOnce(id, file, snapshot, snapshotSetup, mirror)
                    pipeline.withLock {
                        try {
                            withContext(Dispatchers.Default) {
                                val taken = decodeShot(Uri.fromFile(file), snapshot.shape, mirror, wanted, preview = false)
                                storeShot(taken, snapshot, snapshotSetup, review = false, pending = id)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            message = Errors.describe(e)
                        } finally {
                            file.delete()
                            DigicamStore.revision++
                            retire(id)
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                countdown = 0
                working = false
            }
        }
    }

    /** Drops a stand-in once the gallery has had time to read the saved picture. */
    private fun retire(id: Long) {
        viewModelScope.launch {
            delay(1500)
            DigicamStore.pending.removeAll { it.id == id }
        }
    }

    /** Develops a small copy of a fresh capture and puts it in the gallery while the full size one is made. */
    private suspend fun showAtOnce(id: Long, file: File, current: CameraOptions, currentSetup: CameraSetup, mirror: Boolean) {
        try {
            val picture = withContext(Dispatchers.Default) {
                val s = decodeShot(Uri.fromFile(file), current.shape, mirror, 500_000, preview = false)
                val out = StillDeveloper.develop(
                    s.full, Cameras.of(current.camera), currentSetup, current.strength, current.adjust,
                    DateStamp.text(s.date, currentSetup.stampFormat), s.seed,
                )
                s.full.recycle()
                out
            }
            DigicamStore.pending.add(0, PendingShot(id, picture))
            lastPhoto = picture
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // The full size picture is still made; only the early look at it is missing.
        }
    }

    /** Starts or stops recording a clip. Sound is recorded only when [audio] is allowed. */
    fun toggleRecording(audio: Boolean) {
        if (recording) {
            controller.stopRecording()
            return
        }
        if (working || controller.abilities == null || !options.video) return
        val folder = File(getApplication<Application>().cacheDir, "camera").apply { mkdirs() }
        val file = File(folder, "clip-${System.nanoTime()}.mp4")
        val chosen = camera
        val started = try {
            controller.startRecording(file, audio) { ok -> finishRecording(file, chosen, ok) }
        } catch (e: Exception) {
            message = Errors.describe(e)
            false
        }
        if (!started) return
        click(true)
        recording = true
        recordSeconds = 0
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                delay(1000)
                recordSeconds++
            }
        }
    }

    private fun finishRecording(file: File, chosen: DigicamCamera, ok: Boolean) {
        timerJob?.cancel()
        recording = false
        click(false)
        if (!ok || file.length() == 0L) {
            file.delete()
            message = "The video could not be recorded."
            return
        }
        // The clip is shown at once, with the last frame of the viewfinder standing in for it.
        val id = System.nanoTime()
        val still = (controller.thumbnail ?: controller.frame)?.let { frame ->
            val scale = 320f / max(frame.width, frame.height)
            Bitmap.createScaledBitmap(frame, max(1, (frame.width * scale).toInt()), max(1, (frame.height * scale).toInt()), true)
        }
        if (still != null) {
            DigicamStore.pending.add(0, PendingShot(id, still))
            lastPhoto = still
        }
        viewModelScope.launch {
            try {
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val uri = DigicamStore.saveVideo(getApplication(), file, "Pixonical_${stamp}_${chosen.id}")
                DigicamStore.pending.firstOrNull { it.id == id }?.uri = uri
                DigicamStore.revision++
                if (options.saveTo == SaveTarget.DEVICE) {
                    val stored = File(uri.path.orEmpty())
                    try {
                        val copy = Gallery.copyVideo(getApplication(), stored, stored.nameWithoutExtension)
                        DigicamStore.link(getApplication(), stored, copy)
                    } catch (e: Exception) {
                        message = Errors.describe(e)
                    }
                }
                if (still == null) lastPhoto = withContext(Dispatchers.IO) { videoFrame(File(uri.path.orEmpty())) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                retire(id)
            }
        }
    }

    private fun videoFrame(file: File): Bitmap? {
        val reader = android.media.MediaMetadataRetriever()
        return try {
            reader.setDataSource(file.absolutePath)
            reader.getFrameAtTime(0)?.let { frame ->
                val scale = 160f / max(frame.width, frame.height)
                Bitmap.createScaledBitmap(frame, max(1, (frame.width * scale).toInt()), max(1, (frame.height * scale).toInt()), true)
            }
        } catch (_: Exception) {
            null
        } finally {
            reader.release()
        }
    }

    /** Puts an existing photo through the cameras. Its shape is kept. */
    fun import(uri: Uri) {
        if (busy != null) return
        action = viewModelScope.launch {
            busy = "Opening photo"
            try {
                develop(uri, null, false, Int.MAX_VALUE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                busy = null
            }
        }
    }

    /** The picture of a batch item at preview size: a photo, or the frame of a video. */
    private suspend fun openOriginal(item: BatchItem): Bitmap = withContext(Dispatchers.IO) {
        val context = getApplication<Application>()
        if (!item.video) ImageCodec.decode(context, item.uri, PREVIEW_PIXELS).bitmap
        else {
            try {
                services.videoTools.frame(item.uri, 0.5f, 1280)
            } catch (_: Exception) {
                services.videoTools.frame(item.uri, 0f, 1280)
            }
        }
    }

    /** A small picture of a batch item, made without reading the whole file. */
    private suspend fun thumbOf(uri: Uri, video: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val base = if (video) services.videoTools.frame(uri, 0.5f, 240) else ImageCodec.decode(getApplication<Application>(), uri, 30_000).bitmap
            val k = 120f / max(base.width, base.height)
            if (k >= 1f) base else Bitmap.createScaledBitmap(base, max(1, (base.width * k).toInt()), max(1, (base.height * k).toInt()), true)
                .also { base.recycle() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Opens several photos, or several videos, each to be given its own camera. Photos and videos are never mixed:
     * what is open decides the kind, and the other kind is left out. Thumbnails are made two at a time.
     */
    fun importMany(uris: List<Uri>, video: Boolean = false) {
        if (uris.isEmpty()) return
        val open = batch
        if (open != null && open.first().video != video) {
            message = if (open.first().video) "Videos are open; add videos, or finish these first." else "Photos are open; add photos, or finish these first."
            return
        }
        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            if (open == null) { shot = null; developed = null }
            var skipped = 0
            importing = ImportProgress(0, uris.take(MAX_BATCH - (batch?.size ?: 0)).size)
            val room = MAX_BATCH - (batch?.size ?: 0)
            val wanted = uris.take(room)
            val gate = kotlinx.coroutines.sync.Semaphore(2)
            val thumbs = wanted.map { each -> async { gate.withPermit { thumbOf(each, video) } } }
            val stamp = System.currentTimeMillis() * 1000
            try {
                for (i in wanted.indices) {
                    val thumb = thumbs[i].await()
                    importing = ImportProgress(i + 1, wanted.size)
                    if (thumb == null) { skipped++; continue }
                    val now = batch ?: emptyList()
                    batch = now + BatchItem(
                        stamp + now.size, wanted[i], thumb, video, options.camera,
                        setup = loadSetup(Cameras.of(options.camera)), strength = options.strength,
                    )
                    if (batch!!.size == 1) { batchAt = 0; batchRenders.value++ }
                }
            } finally {
                importing = null
            }
            val kind = if (video) "video(s)" else "photo(s)"
            if (uris.size > room) message = "Up to $MAX_BATCH can be opened together."
            else if (skipped > 0) message = "$skipped $kind could not be opened."
            if (batch == null) message = message ?: "Nothing could be opened."
        }
    }

    /** Stops opening more photos; the ones already open stay. */
    fun cancelImport() {
        batchJob?.cancel()
        importing = null
        if (batch.isNullOrEmpty()) batchClose()
    }

    fun batchSelect(index: Int) {
        val size = batch?.size ?: return
        batchAt = index.coerceIn(0, size - 1)
        batchPreview = null
        batchOriginal = null
        batchRenders.value++
    }

    private fun batchEdit(index: Int, update: (BatchItem) -> BatchItem) {
        val list = batch ?: return
        if (index !in list.indices) return
        batch = list.toMutableList().also { it[index] = update(it[index]) }
        if (index == batchAt) batchRenders.value++
    }

    fun batchGlow(value: Float) = batchEdit(batchAt) { it.copy(glow = value) }

    /** A different camera brings its own saved border, light effect and date stamp, as on the viewfinder. */
    fun batchPick(id: String) = batchEdit(batchAt) { it.copy(camera = id, setup = loadSetup(Cameras.of(id))) }

    fun batchSetup(update: (CameraSetup) -> CameraSetup) = batchEdit(batchAt) { it.copy(setup = update(it.setup)) }

    fun batchStrength(value: Float) = batchEdit(batchAt) { it.copy(strength = value) }

    /** The camera and glow of the current photo go to every photo. */
    fun batchApplyAll() {
        val list = batch ?: return
        val now = list.getOrNull(batchAt) ?: return
        batch = list.map { it.copy(camera = now.camera, glow = now.glow, setup = now.setup, strength = now.strength) }
        batchRenders.value++
    }

    fun batchReset() = batchEdit(batchAt) { it.copy(camera = options.camera, glow = 0f, setup = loadSetup(Cameras.of(options.camera)), strength = options.strength) }

    fun batchRemove(index: Int) {
        val list = batch ?: return
        val next = list.filterIndexed { i, _ -> i != index }
        if (next.isEmpty()) { batchClose(); return }
        batch = next
        batchAt = batchAt.coerceAtMost(next.size - 1)
        batchPreview = null
        batchRenders.value++
    }

    fun batchClose() {
        batchJob?.cancel()
        batch = null
        batchAt = 0
        batchPreview = null
        batchOriginal = null
        previews.evictAll()
        originals.evictAll()
        controller.requestSample()
    }

    /**
     * Develops and saves every item, two at a time: while one is on the graphics processor the next is being
     * read and the last one written. Photos are developed at full size; videos frame by frame. Then the
     * Digicam gallery is shown.
     */
    fun batchSave() {
        val list = batch ?: return
        if (busy != null) return
        val current = options
        batchJob?.cancel()
        batchJob = viewModelScope.launch {
            var done = 0
            var failed = 0
            var finished = 0
            busy = "Saving 0 of ${list.size}"
            try {
                val gate = kotlinx.coroutines.sync.Semaphore(if (list.first().video) 1 else 2)
                list.map { item ->
                    async {
                        gate.withPermit {
                            val ok = try {
                                if (item.video) storeVideo(item, current) else storePhoto(item, current)
                                true
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                false
                            }
                            if (ok) done++ else failed++
                            finished++
                            busy = "Saving $finished of ${list.size}"
                        }
                    }
                }.forEach { it.await() }
                DigicamStore.revision++
                refreshLastPhoto()
                if (failed > 0) message = "$failed could not be saved."
                if (done > 0) {
                    batch = null
                    batchAt = 0
                    batchPreview = null
                    batchOriginal = null
                    previews.evictAll()
                    originals.evictAll()
                    controller.requestSample()
                    galleryRequest++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                busy = null
            }
        }
    }

    private suspend fun storePhoto(item: BatchItem, current: CameraOptions) {
        val full = withContext(Dispatchers.IO) { decodeShot(item.uri, null, false, Int.MAX_VALUE, preview = false) }
        storeShot(full, current.copy(camera = item.camera, glow = item.glow, strength = item.strength), item.setup, review = false)
    }

    /** A video with the camera's look on every frame, with its sound, saved into the Digicam gallery. */
    private suspend fun storeVideo(item: BatchItem, current: CameraOptions) {
        val context = getApplication<Application>()
        val chosen = Cameras.of(item.camera)
        val setup = item.setup
        val adjust = Adjust(glow = item.glow)
        val temp = File(context.cacheDir, "look-${item.id}.mp4")
        try {
            services.videoTools.applyLook(item.uri, temp, VIDEO_SIDE, com.mediastudio.core.Progress.NONE) { frame, n ->
                // Frames are developed one after another on the graphics processor; this thread waits for each.
                kotlinx.coroutines.runBlocking {
                    StillDeveloper.develop(
                        frame, chosen, setup, item.strength, adjust, DateStamp.text(System.currentTimeMillis(), setup.stampFormat), 7 + n % 97,
                    )
                }
            }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
            val uri = DigicamStore.saveVideo(context, temp, "Pixonical_${stamp}_${chosen.id}")
            if (current.saveTo == SaveTarget.DEVICE) {
                val stored = File(uri.path.orEmpty())
                DigicamStore.link(context, stored, Gallery.copyVideo(context, stored, stored.nameWithoutExtension))
            }
        } finally {
            temp.delete()
        }
    }

    private fun memoryLimit(): Int = min(
        CameraMath.memoryPixels(Runtime.getRuntime().maxMemory()),
        services.device.maxImagePixels(),
    )

    /** The sensor mode asked for, so that no more is captured than is kept. */
    fun captureSize(): android.util.Size? = when (options.size) {
        "5mp" -> android.util.Size(2592, 1944)
        "3mp" -> android.util.Size(2048, 1536)
        "1mp" -> android.util.Size(1280, 960)
        "vga" -> android.util.Size(640, 480)
        else -> null
    }

    private fun selectedPixels(): Int {
        val sensor = controller.abilities?.sensorPixels ?: 0
        if (sensor <= 0 || options.size == "full") return Int.MAX_VALUE
        return CameraMath.outputSizes(sensor).firstOrNull { it.id == options.size }?.maxPixels ?: Int.MAX_VALUE
    }

    private suspend fun develop(uri: Uri, shape: CameraShape?, mirror: Boolean, wanted: Int) {
        val next = decodeShot(uri, shape, mirror, wanted)
        developed = null
        saved = null
        shot = next
        renders.value++
    }

    /** Opens a picture at the size that is developed, cropped to the camera's shape. Touches no screen state. */
    private suspend fun decodeShot(
        uri: Uri, shape: CameraShape?, mirror: Boolean, wanted: Int, preview: Boolean = true,
    ): Shot {
        val context = getApplication<Application>()
        val limit = memoryLimit()
        val target = min(wanted, limit)
        // Decode at no more than twice the wanted width, then scale smoothly to the exact size. Bitmaps
        // live outside the Java heap, so the heap limit applies only to the size that is developed.
        val decodeLimit = min(services.device.maxImagePixels().toLong(), target.toLong() * 4).toInt()
        val decoded = ImageCodec.decode(context, uri, decodeLimit).bitmap
        val next = withContext(Dispatchers.Default) {
            var picture = decoded
            fun replace(other: Bitmap) {
                if (other !== picture) picture.recycle()
                picture = other
            }
            if (shape != null) {
                val box = CameraMath.crop(picture.width, picture.height, shape)
                replace(Bitmap.createBitmap(picture, box.x, box.y, box.width, box.height))
            }
            if (mirror) {
                val flip = Matrix().apply { postScale(-1f, 1f) }
                replace(Bitmap.createBitmap(picture, 0, 0, picture.width, picture.height, flip, true))
            }
            val (w, h) = CameraMath.limit(picture.width, picture.height, target)
            if (w != picture.width || h != picture.height) replace(Bitmap.createScaledBitmap(picture, w, h, true))
            ensureActive()
            val scale = if (preview) min(1f, 1440f / max(picture.width, picture.height)) else 1f
            val small = if (scale >= 1f) picture else Bitmap.createScaledBitmap(
                picture, max(1, (picture.width * scale).toInt()), max(1, (picture.height * scale).toInt()), true,
            )
            // The graphics processor reads the small copy as a bitmap, so no pixel array is made for it.
            val pixels = IntArray(0)
            val now = System.currentTimeMillis()
            Shot(picture, small, pixels, now, (now % 100_000).toInt(), now)
        }
        return next
    }

    fun retake() {
        action?.cancel()
        busy = null
        reset()
    }

    private fun reset() {
        shot = null
        developed = null
        saved = null
        controller.requestSample()
    }

    /** Develops the full size imported picture and saves it where the settings say. */
    fun save() {
        val reviewed = shot
        if (reviewed == null || busy != null) return
        val current = options
        val currentSetup = setup
        action = viewModelScope.launch {
            busy = "Saving"
            try {
                storeShot(reviewed, current, currentSetup, review = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                busy = null
            }
        }
    }

    private suspend fun write(context: Context, target: SaveTarget, bitmap: Bitmap, name: String, kept: (Uri) -> Unit): Uri {
        // Everything is kept in the Digicam gallery; the phone's gallery gets a copy when asked for.
        val own = DigicamStore.save(context, bitmap, name)
        kept(own)
        if (target == SaveTarget.DEVICE) {
            // The finished file is copied as it is, so the picture is compressed only once.
            val file = File(own.path.orEmpty())
            DigicamStore.link(context, file, Gallery.copyJpeg(context, file, file.nameWithoutExtension))
        }
        return own
    }

    /** Develops the shot at full size and saves it. A shot being [review]ed is marked saved; others just reach the gallery. */
    private suspend fun storeShot(
        s: Shot, current: CameraOptions, currentSetup: CameraSetup, review: Boolean, pending: Long? = null,
    ) {
        val context = getApplication<Application>()
        val chosen = Cameras.of(current.camera)
        val picture = StillDeveloper.develop(
            s.full, chosen, currentSetup, current.strength, current.adjust,
            DateStamp.text(s.date, currentSetup.stampFormat), s.seed, ::jpeg,
        )
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(s.taken))
        try {
            val uri = write(context, current.saveTo, picture, "Pixonical_${stamp}_${chosen.id}") { own ->
                // The gallery can show the finished file while the phone's copy is still being written.
                if (pending != null) {
                    DigicamStore.pending.firstOrNull { it.id == pending }?.uri = own
                    DigicamStore.revision++
                }
            }
            if (current.keepOriginal) DigicamStore.save(context, s.full, "Pixonical_${stamp}_original")
            // Only the last picture shown on the gallery button needs a thumbnail.
            if (review || DigicamStore.pending.size <= 1) {
                lastPhoto = withContext(Dispatchers.Default) {
                    val scale = 160f / max(picture.width, picture.height)
                    Bitmap.createScaledBitmap(picture, max(1, (picture.width * scale).toInt()), max(1, (picture.height * scale).toInt()), true)
                }
            }
            if (review) saved = uri
        } finally {
            picture.recycle()
            if (!review) {
                s.full.recycle()
                if (s.small !== s.full) s.small.recycle()
            }
        }
    }

    /** The compression a real camera would apply, at the size its sensor resolves. */
    private fun jpeg(pixels: IntArray, width: Int, height: Int, quality: Int) {
        val picture = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream()
        picture.compress(Bitmap.CompressFormat.JPEG, quality, bytes)
        picture.recycle()
        val data = bytes.toByteArray()
        val back = BitmapFactory.decodeByteArray(data, 0, data.size) ?: return
        back.getPixels(pixels, 0, width, 0, 0, width, height)
        back.recycle()
    }

    override fun onCleared() {
        sound?.release()
        if (clickId != 0) clicks.release()
        controller.shutdown()
    }
}
