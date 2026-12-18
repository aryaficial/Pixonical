package com.mediastudio.app

import android.app.Application
import android.net.Uri
import com.mediastudio.audio.AudioTools
import com.mediastudio.core.DeviceProfile
import com.mediastudio.core.HistoryStore
import com.mediastudio.core.JobController
import com.mediastudio.core.SettingsStore
import com.mediastudio.core.Workspace
import com.mediastudio.image.ImageEditor
import com.mediastudio.image.ImageTools
import com.mediastudio.image.draw.Stickers
import com.mediastudio.pdf.ImagesToPdf
import com.mediastudio.pdf.PdfMerge
import com.mediastudio.pdf.PdfStudio
import com.mediastudio.pdf.PdfToImages
import com.mediastudio.video.VideoTools
import java.io.File
import kotlin.concurrent.thread

/** Single place where the engines are created and shared. */
class Services(app: Application) {
    val workspace = Workspace(app)
    val settings = SettingsStore(app)
    val history = HistoryStore(app)
    val device = DeviceProfile(app)
    val jobs = JobController(app, workspace, history, settings, device)
    val imageTools = ImageTools(app, device)
    val imageEditor = ImageEditor(app, device)
    val imagesToPdf = ImagesToPdf(app, device)
    val pdfToImages = PdfToImages(app, device)
    val pdfMerge = PdfMerge(app)
    val pdfStudio = PdfStudio(app, device, imagesToPdf, pdfMerge)
    val audioTools = AudioTools(app)
    val videoTools = VideoTools(app, audioTools)
    /** A picture the photo editor should open as soon as it appears. */
    var pendingPhoto: Uri? = null
    /** A video or sound a recent export should open in its editor. */
    var pendingVideo: Uri? = null
    var pendingAudio: Uri? = null
}

class MediaStudioApp : Application() {
    lateinit var services: Services
        private set

    override fun onCreate() {
        super.onCreate()
        // The emoji drawings ship inside the app; they are read when stickers are first used.
        Stickers.install {
            runCatching { assets.open("stickers/twemoji.txt").bufferedReader().use { it.readText() } }.getOrNull()
        }
        com.mediastudio.image.draw.CustomStickers.install(File(filesDir, "stickers/custom"))
        com.mediastudio.image.draw.PackStickers.install(assets)
        val sticker_fonts = com.mediastudio.image.draw.Typefaces(this)
        com.mediastudio.image.draw.StickerCanvas.fonts = { sticker_fonts.get(it) }
        services = Services(this)
        // Anything in the temp or editor folders belongs to a session that no longer exists.
        services.workspace.clearTemp()
        val editors = File(cacheDir, "editor")
        // A capture only survives here if the app was closed while developing it.
        val captures = File(cacheDir, "camera")
        // Only folders from before this start; an editor may already be creating a new one.
        val started = System.currentTimeMillis()
        thread(name = "clear-editor-cache") {
            listOf(editors, captures).flatMap { it.listFiles()?.toList().orEmpty() }
                .filter { it.lastModified() < started }.forEach { it.deleteRecursively() }
        }
    }
}
