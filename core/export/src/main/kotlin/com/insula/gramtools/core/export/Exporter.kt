package com.insula.gramtools.core.export

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.insula.gramtools.core.media.SyncClipFrames
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.render.DocumentRenderer
import com.insula.gramtools.core.render.SyncImageSource
import com.insula.gramtools.core.render.TypefaceSource
import com.insula.gramtools.core.storage.ProjectStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where finished files go: the Gallery, or a private folder for handing to another app. */
enum class Destination { GALLERY, SHARE, INSTAGRAM }

/** Photos to make: which [slides] (in this order), as [format], at moment [timeMs]. */
data class PhotoRequest(val slides: List<Int>, val format: PhotoFormat, val timeMs: Long)

/** What the exporter is doing, for one design at a time. */
sealed interface ExportState {
    data object Idle : ExportState

    /** [done] of [total] files made so far. */
    data class Working(val projectId: String, val done: Int, val total: Int) : ExportState

    /**
     * Finished: [message] says what was made and where. For the Gallery [uris] are the saved
     * files; for sharing [files] are private copies to hand over (in order). [id] tells one
     * result from the next, so each is handed over once.
     */
    data class Finished(
        val projectId: String,
        val message: String,
        val uris: List<Uri>,
        val mime: String,
        val destination: Destination = Destination.GALLERY,
        val files: List<java.io.File> = emptyList(),
        val id: Long = System.nanoTime(),
    ) : ExportState

    data class Failed(val projectId: String, val message: String) : ExportState
}

/**
 * Makes finished files from designs. It outlives screens (it runs in the app's scope), so leaving
 * the editor doesn't stop an export. One export at a time.
 */
class Exporter(
    private val context: Context,
    private val storage: ProjectStorage,
    private val typefaces: TypefaceSource?,
    private val scope: CoroutineScope,
) {
    private val gallery = Gallery(context.applicationContext.contentResolver)
    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()
    private var job: Job? = null

    /** Android 10 or later: the Gallery takes files without a permission. */
    @get:androidx.annotation.ChecksSdkIntAtLeast(api = android.os.Build.VERSION_CODES.Q)
    val canSaveToGallery: Boolean get() = gallery.canSave

    /** A renderer that draws exactly what's exported: real photos and clip frames, no editor marks. */
    private fun rendererFor(project: Project) = DocumentRenderer().apply {
        fonts = typefaces
        images = SyncImageSource(storage.assetsDir(project.id))
        videos = SyncClipFrames(storage.assetsDir(project.id))
        showPlaceholders = false
    }

    /** Small pictures of [project]'s slides at [timeMs], as they'll be exported (for the Export sheet). */
    suspend fun previews(project: Project, timeMs: Long, widthPx: Int): List<Bitmap?> = withContext(Dispatchers.IO) {
        val renderer = rendererFor(project)
        project.slides.indices.map { i ->
            ensureActive()
            runCatching { preview(project, i, renderer, timeMs, widthPx) }.getOrNull()
        }
    }

    private fun preview(project: Project, slide: Int, renderer: DocumentRenderer, timeMs: Long, widthPx: Int): Bitmap {
        val r = project.slideRect(slide)
        val k = widthPx / r.width
        val bmp = Bitmap.createBitmap(widthPx, (r.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.WHITE)
        val c = android.graphics.Canvas(bmp)
        c.scale(k, k)
        renderer.render(c, project, r, timeMs = timeMs, pixelScale = k, animate = project.timeline.durationMs > 0L)
        return bmp
    }

    /** Photos of [project], saved to the Gallery or made ready to hand to another app. */
    fun exportPhotos(project: Project, request: PhotoRequest, destination: Destination = Destination.GALLERY) {
        if (request.slides.isEmpty() || _state.value is ExportState.Working) return
        job = scope.launch {
            val total = request.slides.size
            _state.value = ExportState.Working(project.id, 0, total)
            try {
                val what = if (total == 1) "1 photo" else "$total photos"
                _state.value = if (destination == Destination.GALLERY) {
                    val uris = withContext(Dispatchers.IO) { savePhotos(project, request) }
                    ExportState.Finished(project.id, "Saved $what to ${GalleryFolder.PICTURES.label}", uris, request.format.mime)
                } else {
                    val files = withContext(Dispatchers.IO) { photoFiles(project, request) }
                    ExportState.Finished(project.id, "$what ready", emptyList(), request.format.mime, destination, files)
                }
            } catch (e: CancellationException) {
                _state.value = ExportState.Idle
                throw e
            } catch (e: Exception) {
                _state.value = ExportState.Failed(project.id, failureMessage(e))
            } catch (_: OutOfMemoryError) {
                _state.value = ExportState.Failed(project.id, "The phone ran out of memory. Try fewer slides at a time.")
            }
        }
    }

    private suspend fun savePhotos(project: Project, request: PhotoRequest): List<Uri> {
        val renderer = rendererFor(project)
        val names = ExportNames.photos(project.name, request.slides, project.slides.size, request.format)
        val saved = mutableListOf<Uri>()
        try {
            request.slides.forEachIndexed { i, slide ->
                currentCoroutineContext().ensureActive()
                val bmp = PhotoExport.render(project, slide, renderer, request.timeMs, request.format)
                try {
                    saved += gallery.save(GalleryFolder.PICTURES, names[i], request.format.mime) { out -> PhotoExport.write(bmp, request.format, out) }
                } finally {
                    bmp.recycle()
                }
                _state.value = ExportState.Working(project.id, i + 1, request.slides.size)
            }
            return saved
        } catch (e: Throwable) {
            // All or nothing: a carousel missing a slide is worse than none.
            saved.forEach(gallery::delete)
            throw e
        }
    }

    /**
     * Photos written to a private folder (only the newest share's files are kept), for handing to
     * another app through a content link.
     */
    private suspend fun photoFiles(project: Project, request: PhotoRequest): List<java.io.File> {
        val dir = freshShareFolder()
        val renderer = rendererFor(project)
        val names = ExportNames.photos(project.name, request.slides, project.slides.size, request.format)
        return request.slides.mapIndexed { i, slide ->
            currentCoroutineContext().ensureActive()
            val bmp = PhotoExport.render(project, slide, renderer, request.timeMs, request.format)
            val file = java.io.File(dir, names[i])
            try {
                file.outputStream().use { PhotoExport.write(bmp, request.format, it) }
            } catch (e: Throwable) {
                dir.deleteRecursively()
                throw e
            } finally {
                bmp.recycle()
            }
            _state.value = ExportState.Working(project.id, i + 1, request.slides.size)
            file
        }
    }

    /** An empty folder for the next share; the previous share's files are removed. */
    private fun freshShareFolder(): java.io.File {
        val root = java.io.File(context.cacheDir, SHARE_FOLDER)
        root.deleteRecursively()
        val dir = java.io.File(root, System.currentTimeMillis().toString())
        if (!dir.mkdirs()) throw java.io.IOException("Couldn't make a folder for sharing")
        return dir
    }

    /** Stops the export in progress; anything half-made is removed. */
    fun cancel() {
        job?.cancel()
        job = null
        _state.value = ExportState.Idle
    }

    /** Back to idle once the result has been shown. */
    fun clear() {
        if (_state.value !is ExportState.Working) _state.value = ExportState.Idle
    }

    companion object {
        /** The private folder (in the app's cache) whose files are handed to other apps. */
        const val SHARE_FOLDER = "exports"
    }

    private fun failureMessage(e: Exception): String = when {
        e.message?.contains("ENOSPC") == true || e.message?.contains("No space", ignoreCase = true) == true ->
            "Not enough space on the phone. Free some up and try again."
        else -> "Couldn't export: ${e.message ?: "something went wrong"}"
    }
}
