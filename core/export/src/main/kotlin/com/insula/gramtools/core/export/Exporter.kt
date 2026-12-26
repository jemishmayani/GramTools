package com.insula.gramtools.core.export

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.insula.gramtools.core.editing.SlideMotion
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.media.SyncClipFrames
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.render.DocumentRenderer
import com.insula.gramtools.core.render.RenderQuality
import com.insula.gramtools.core.render.SyncImageSource
import com.insula.gramtools.core.render.TypefaceSource
import com.insula.gramtools.core.storage.ProjectStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where finished files go: the Gallery, or a private folder for handing to another app. */
enum class Destination {
    GALLERY, SHARE, INSTAGRAM,
    /** A folder the user picked (Android 8 and 9, where the Gallery needs a permission). */
    FOLDER,
    /** One ZIP of all the files, through the share sheet (for a computer or Drive). */
    ZIP,
}

/** Photos to make: which [slides] (in this order), as [format], at moment [timeMs]. */
data class PhotoRequest(val slides: List<Int>, val format: PhotoFormat, val timeMs: Long)

/**
 * Videos to make: one for each of [slides], the design's whole length, with [sound] when it has any.
 * With [coverMs], a picture of each at that moment too, to choose as its cover in Instagram.
 */
data class VideoRequest(val slides: List<Int>, val sound: Boolean = true, val options: VideoOptions = VideoOptions(), val coverMs: Long? = null)

/**
 * A carousel's slides as Instagram takes them in one post: a video for each of [slides] that moves,
 * as long as that slide needs, and a photo (as [format]) for each that doesn't.
 */
data class MixedRequest(val slides: List<Int>, val format: PhotoFormat, val sound: Boolean = true, val options: VideoOptions = VideoOptions())

/** What the exporter is doing, for one design at a time. */
sealed interface ExportState {
    data object Idle : ExportState

    /**
     * [done] of [total] steps so far (files for photos, frames for videos); [etaMs] is the time
     * left, once there's enough to tell.
     */
    data class Working(val projectId: String, val done: Int, val total: Int, val video: Boolean = false, val etaMs: Long? = null) : ExportState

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
        /** Something that isn't in the finished files but should be, for people. */
        val warning: String? = null,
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
    /** The newest export, running or not. The next one waits for it to let go of the phone's encoder. */
    private var job: Job? = null
    /**
     * Which export is current. A cancelled export can still be finishing its last frame on another
     * thread; anything it reports after that is ignored, so it can't overwrite the next export.
     */
    @Volatile private var generation = 0L

    /** Sets the state, but only for the export that's still current. */
    private fun report(gen: Long, state: ExportState) {
        synchronized(this) { if (gen == generation) _state.value = state }
    }

    /** Claims the exporter for a new export (false if one is already running). */
    private fun begin(state: ExportState.Working): Long? {
        synchronized(this) {
            if (_state.value is ExportState.Working) return null
            generation++
            _state.value = state
            return generation
        }
    }

    /** Android 10 or later: the Gallery takes files without a permission. */
    @get:androidx.annotation.ChecksSdkIntAtLeast(api = android.os.Build.VERSION_CODES.Q)
    val canSaveToGallery: Boolean get() = gallery.canSave

    /** A renderer that draws exactly what's exported: real photos and clip frames, no editor marks. */
    private fun rendererFor(project: Project, forVideo: Boolean = false) = DocumentRenderer().apply {
        fonts = typefaces
        images = SyncImageSource(storage.assetsDir(project.id), forVideo)
        videos = storage.assetsDir(project.id).let { if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) StillClipFrames(it) else SyncClipFrames(it) }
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
    fun exportPhotos(project: Project, request: PhotoRequest, destination: Destination = Destination.GALLERY, folder: Uri? = null) {
        if (request.slides.isEmpty()) return
        val total = request.slides.size
        // Claimed before starting, so a quick second tap can't start a second export.
        val gen = begin(ExportState.Working(project.id, 0, total)) ?: return
        val before = job
        job = scope.launch {
            try {
                before?.join()
                withContext(Dispatchers.IO) { checkFiles(project, request.slides, music = false) }
                val what = if (total == 1) "1 photo" else "$total photos"
                report(gen, if (destination == Destination.GALLERY) {
                    val uris = withContext(Dispatchers.IO) { savePhotos(gen, project, request) }
                    ExportState.Finished(project.id, "Saved $what to ${GalleryFolder.PICTURES.label}", uris, request.format.mime)
                } else {
                    val files = withContext(Dispatchers.IO) { photoFiles(gen, project, request) }
                    withContext(Dispatchers.IO) { handOver(project, files, request.format.mime, what, destination, folder) }
                })
            } catch (e: CancellationException) {
                report(gen, ExportState.Idle)
                throw e
            } catch (e: Exception) {
                report(gen, ExportState.Failed(project.id, failureMessage(e)))
            } catch (_: OutOfMemoryError) {
                report(gen, ExportState.Failed(project.id, "The phone ran out of memory. Try fewer slides at a time."))
            }
        }
    }

    private suspend fun savePhotos(gen: Long, project: Project, request: PhotoRequest): List<Uri> {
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
                report(gen, ExportState.Working(project.id, i + 1, request.slides.size))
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
    private suspend fun photoFiles(gen: Long, project: Project, request: PhotoRequest): List<java.io.File> {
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
            report(gen, ExportState.Working(project.id, i + 1, request.slides.size))
            file
        }
    }

    /** Finished private files delivered anywhere but the Gallery: a picked folder, a ZIP, or as they are for sharing. */
    private fun handOver(project: Project, files: List<java.io.File>, mime: String, what: String, destination: Destination, folder: Uri?): ExportState.Finished =
        when {
            destination == Destination.FOLDER && folder != null ->
                ExportState.Finished(project.id, "Saved $what to the folder you picked", toFolder(files, folder), ExportNames.mimeOf(files.first().name))
            destination == Destination.ZIP -> {
                val zip = java.io.File(files.first().parentFile, "${ExportNames.safe(project.name)}.zip")
                ExportZip.write(files, zip)
                files.forEach { it.delete() }
                ExportState.Finished(project.id, "$what in one ZIP, ready", emptyList(), ZIP_MIME, destination, listOf(zip))
            }
            else -> ExportState.Finished(project.id, "$what ready", emptyList(), mime, destination, files)
        }

    /**
     * [project] made in [format] by Resize, for exporting in another format without making a copy
     * of the design first.
     */
    suspend fun resized(project: Project, format: com.insula.gramtools.core.model.CanvasFormat): Project = withContext(Dispatchers.Default) {
        val measurer = com.insula.gramtools.core.render.TextMeasurer(typefaces)
        com.insula.gramtools.core.editing.Resize.to(project, format) { measurer.height(it) }.project
    }

    /**
     * About how big the photos of [slides] will be, in bytes: each slide's small preview is
     * compressed the same way and scaled up by its pixel count (larger pictures compress a little
     * better, which the [LARGER_COMPRESSES_BETTER] factor allows for).
     */
    suspend fun estimatedPhotoBytes(project: Project, previews: List<Bitmap?>, slides: List<Int>, format: PhotoFormat): Long = withContext(Dispatchers.Default) {
        val (w, h) = PhotoExport.pixelSize(project)
        slides.sumOf { i ->
            val p = previews.getOrNull(i) ?: return@sumOf 0L
            val out = java.io.ByteArrayOutputStream()
            PhotoExport.write(p, format, out)
            val scale = w.toDouble() * h / (p.width.toDouble() * p.height)
            (out.size() * scale * LARGER_COMPRESSES_BETTER).toLong()
        }
    }

    /**
     * An empty folder for the next share. The last share's files stay a while (up to [KEEP_SHARED_MS]),
     * since the app they were handed to may still be reading them; older ones, and anything an
     * export that was cut short left half-made, are removed.
     */
    private fun freshShareFolder(): java.io.File {
        val root = java.io.File(context.cacheDir, SHARE_FOLDER)
        val now = System.currentTimeMillis()
        val shared = root.listFiles().orEmpty().sortedByDescending { it.name.toLongOrNull() ?: 0L }
        shared.forEachIndexed { i, old ->
            val made = old.name.toLongOrNull() ?: 0L
            if (i > 0 || now - made !in 0L..KEEP_SHARED_MS) old.deleteRecursively()
            else old.listFiles().orEmpty().filter { it.isDirectory || it.extension == "pcm" }.forEach { it.deleteRecursively() }
        }
        val dir = java.io.File(root, now.toString())
        if (!dir.mkdirs()) throw java.io.IOException("Couldn't make a folder for sharing")
        return dir
    }

    /**
     * Videos of [project]: the design's whole length, one MP4 for each slide asked for, saved to
     * the Gallery or made ready to hand to another app.
     */
    fun exportVideo(project: Project, asked: VideoRequest, destination: Destination = Destination.GALLERY, folder: Uri? = null) {
        if (asked.slides.isEmpty()) return
        val gen = begin(ExportState.Working(project.id, 0, VideoSettings.frameCount(project.timeline.durationMs, asked.options.fps) * asked.slides.size, video = true)) ?: return
        val before = job
        job = scope.launch {
            try {
                before?.join()
                withContext(Dispatchers.IO) { checkFiles(project, asked.slides, music = asked.sound) }
                val request = asked.copy(options = withContext(Dispatchers.IO) { usable(project, asked.options) })
                val frames = VideoSettings.frameCount(project.timeline.durationMs, request.options.fps)
                val total = frames * request.slides.size
                val missing = LinkedHashSet<MissingSound>()
                val files = withContext(Dispatchers.IO) { videoFiles(gen, project, request, frames, total, missing::add) }
                val warning = listOfNotNull(MissingSound.words(missing), smallerWords(asked.options, request.options)).joinToString(" ").ifEmpty { null }
                val covers = withContext(Dispatchers.IO) { coverFiles(project, request, files) }
                val what = (if (files.size == 1) "1 video" else "${files.size} videos") + if (covers.isEmpty()) "" else if (covers.size == 1) " and its cover" else " and their covers"
                report(gen, if (destination == Destination.GALLERY) {
                    val uris = withContext(Dispatchers.IO) { saveFiles(files + covers) { if (it in covers) GalleryFolder.PICTURES else GalleryFolder.MOVIES } }
                    val where = GalleryFolder.MOVIES.label + if (covers.isEmpty()) "" else " and ${GalleryFolder.PICTURES.label}"
                    ExportState.Finished(project.id, "Saved $what to $where", uris, VIDEO_MIME, warning = warning)
                } else if (destination == Destination.INSTAGRAM && covers.isNotEmpty() && canSaveToGallery) {
                    // A cover is picked from the Gallery there, so only the video goes over.
                    withContext(Dispatchers.IO) { covers.forEach { c -> gallery.save(GalleryFolder.PICTURES, c.name, PhotoFormat.JPEG.mime) { out -> c.inputStream().use { it.copyTo(out) } } } }
                    withContext(Dispatchers.IO) { handOver(project, files, VIDEO_MIME, what, destination, folder) }.copy(warning = warning)
                } else {
                    withContext(Dispatchers.IO) { handOver(project, files + covers, if (covers.isEmpty()) VIDEO_MIME else ANY_MIME, what, destination, folder) }.copy(warning = warning)
                })
            } catch (e: CancellationException) {
                report(gen, ExportState.Idle)
                throw e
            } catch (e: Exception) {
                report(gen, ExportState.Failed(project.id, failureMessage(e)))
            } catch (_: OutOfMemoryError) {
                report(gen, ExportState.Failed(project.id, "The phone ran out of memory making the video."))
            }
        }
    }

    /** A picture of each of [videos] at the asked-for moment, beside it (none when no cover was asked for). */
    private suspend fun coverFiles(project: Project, request: VideoRequest, videos: List<java.io.File>): List<java.io.File> {
        val at = request.coverMs ?: return emptyList()
        val renderer = rendererFor(project)
        return request.slides.zip(ExportNames.covers(videos.map { it.name })).mapIndexed { i, (slide, name) ->
            currentCoroutineContext().ensureActive()
            val bmp = PhotoExport.render(project, slide, renderer, at, PhotoFormat.JPEG)
            try {
                java.io.File(videos[i].parentFile, name).also { f -> f.outputStream().use { PhotoExport.write(bmp, PhotoFormat.JPEG, it) } }
            } finally {
                bmp.recycle()
            }
        }
    }

    /**
     * [project]'s slides as photos and videos together ([MixedRequest]), in order, saved side by side
     * in the Gallery or made ready to hand to another app.
     */
    fun exportMixed(project: Project, asked: MixedRequest, destination: Destination = Destination.GALLERY, folder: Uri? = null) {
        if (asked.slides.isEmpty()) return
        val moving = asked.slides.filter { SlideMotion.moves(project, it) }.toSet()
        // Each moving slide as a design as long as that slide needs.
        val own = moving.associateWith { project.copy(timeline = project.timeline.copy(durationMs = SlideMotion.lengthOf(project, it))) }
        fun framesOf(slide: Int, fps: Int) = own[slide]?.let { VideoSettings.frameCount(it.timeline.durationMs, fps) } ?: 1
        val gen = begin(ExportState.Working(project.id, 0, asked.slides.sumOf { framesOf(it, asked.options.fps) }, video = true)) ?: return
        val before = job
        job = scope.launch {
            try {
                before?.join()
                withContext(Dispatchers.IO) { checkFiles(project, asked.slides, music = asked.sound && moving.isNotEmpty()) }
                val options = if (moving.isEmpty()) asked.options else withContext(Dispatchers.IO) { usable(project, asked.options) }
                val total = asked.slides.sumOf { framesOf(it, options.fps) }
                val missing = LinkedHashSet<MissingSound>()
                val files = withContext(Dispatchers.IO) {
                    val dir = freshShareFolder()
                    val names = ExportNames.mixed(project.name, asked.slides, moving, project.slides.size, asked.format)
                    val renderer = rendererFor(project)
                    val started = android.os.SystemClock.elapsedRealtime()
                    var finished = 0
                    try {
                        asked.slides.mapIndexed { i, slide ->
                            currentCoroutineContext().ensureActive()
                            val file = java.io.File(dir, names[i])
                            val video = own[slide]
                            if (video != null) {
                                renderVideo(video, slide, file, VideoRequest(listOf(slide), asked.sound, options), missing::add) { n ->
                                    val done = finished + n
                                    val eta = if (done >= MIN_FRAMES_FOR_ETA) (android.os.SystemClock.elapsedRealtime() - started) * (total - done) / done else null
                                    report(gen, ExportState.Working(project.id, done, total, video = true, etaMs = eta))
                                }
                            } else {
                                val bmp = PhotoExport.render(project, slide, renderer, project.coverMs, asked.format)
                                try {
                                    file.outputStream().use { PhotoExport.write(bmp, asked.format, it) }
                                } finally {
                                    bmp.recycle()
                                }
                            }
                            finished += framesOf(slide, options.fps)
                            report(gen, ExportState.Working(project.id, finished, total, video = true))
                            file
                        }
                    } catch (e: Throwable) {
                        dir.deleteRecursively()
                        throw e
                    }
                }
                val warning = listOfNotNull(MissingSound.words(missing), smallerWords(asked.options, options)).joinToString(" ").ifEmpty { null }
                val photos = files.size - moving.size
                val what = listOfNotNull(
                    if (photos == 1) "1 photo" else if (photos > 1) "$photos photos" else null,
                    if (moving.size == 1) "1 video" else if (moving.size > 1) "${moving.size} videos" else null,
                ).joinToString(" and ")
                val mime = if (moving.isEmpty()) asked.format.mime else if (photos == 0) VIDEO_MIME else ANY_MIME
                report(gen, if (destination == Destination.GALLERY) {
                    val uris = withContext(Dispatchers.IO) { saveFiles(files) { GalleryFolder.PICTURES } }
                    ExportState.Finished(project.id, "Saved $what to ${GalleryFolder.PICTURES.label}", uris, ExportNames.mimeOf(files.first().name), warning = warning)
                } else {
                    withContext(Dispatchers.IO) { handOver(project, files, mime, what, destination, folder) }.copy(warning = warning)
                })
            } catch (e: CancellationException) {
                report(gen, ExportState.Idle)
                throw e
            } catch (e: Exception) {
                report(gen, ExportState.Failed(project.id, failureMessage(e)))
            } catch (_: OutOfMemoryError) {
                report(gen, ExportState.Failed(project.id, "The phone ran out of memory. Try fewer slides at a time."))
            }
        }
    }

    /**
     * [options] if this phone's encoder takes them, otherwise the nearest smaller choice it does
     * take (720p, then 30 frames a second). Left as they are when nothing fits, so the writer's own
     * message says why.
     */
    private fun usable(project: Project, options: VideoOptions): VideoOptions =
        listOf(options, options.copy(resolution = VideoResolution.HD), options.copy(resolution = VideoResolution.HD, fps = VideoSettings.FPS))
            .distinct()
            .firstOrNull { o ->
                val (w, h) = VideoSettings.size(project.slideSize.width, project.slideSize.height, o.resolution)
                Mp4Writer.takes(w, h, o)
            } ?: options

    private fun smallerWords(asked: VideoOptions, used: VideoOptions): String? {
        if (asked == used) return null
        val made = listOfNotNull(used.resolution.label.takeIf { used.resolution != asked.resolution }, "${used.fps} fps".takeIf { used.fps != asked.fps })
        return "This phone can't make a video at ${asked.resolution.label} and ${asked.fps} fps, so it was made at ${made.joinToString(" and ")}."
    }

    private suspend fun videoFiles(gen: Long, project: Project, request: VideoRequest, frames: Int, total: Int, onMissing: (MissingSound) -> Unit): List<java.io.File> {
        val dir = freshShareFolder()
        val names = ExportNames.videos(project.name, request.slides, project.slides.size)
        val started = android.os.SystemClock.elapsedRealtime()
        try {
            return request.slides.mapIndexed { i, slide ->
                val file = java.io.File(dir, names[i])
                renderVideo(project, slide, file, request, onMissing) { n ->
                    val done = i * frames + n
                    val elapsed = android.os.SystemClock.elapsedRealtime() - started
                    // Enough frames to judge the pace before promising a time.
                    val eta = if (done >= MIN_FRAMES_FOR_ETA) elapsed * (total - done) / done else null
                    report(gen, ExportState.Working(project.id, done, total, video = true, etaMs = eta))
                }
                file
            }
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** Draws every frame of [slide] onto the encoder: the same renderer as the editor, clips decoded in order. */
    private suspend fun renderVideo(project: Project, slide: Int, file: java.io.File, request: VideoRequest, onMissing: (MissingSound) -> Unit, onFrame: (Int) -> Unit) {
        val context = currentCoroutineContext()
        val audio = if (request.sound) ExportSound.make(project, slide, storage.assetsDir(project.id), requireNotNull(file.parentFile), onMissing) { context.isActive } else null
        context.ensureActive()
        val options = request.options
        val (w, h) = VideoSettings.size(project.slideSize.width, project.slideSize.height, options.resolution)
        val region = project.slideRect(slide)
        // Android 10 and later decode each clip once, in order; older phones look frames up one by one.
        val frameCount = VideoSettings.frameCount(project.timeline.durationMs, options.fps)
        val sx = w / region.width
        val sy = h / region.height
        fun drawFrame(renderer: DocumentRenderer, canvas: android.graphics.Canvas, n: Int) {
            canvas.drawColor(android.graphics.Color.WHITE)
            canvas.scale(sx, sy)
            renderer.render(
                canvas, project, region,
                timeMs = VideoSettings.frameTimeMs(n, options.fps), quality = RenderQuality.EXPORT, pixelScale = sx, animate = true,
            )
        }
        var clips: ClipSource? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) ExportClipFrames(storage.assetsDir(project.id)) else null
        // Clips on screen together (a video collage, or for a moment in a transition), and clips this
        // phone's fast decoder can't show: decoded first, one at a time, at the size they're drawn; then making the video only reads
        // small pictures. Clips that play one after another are decoded as the video is made.
        var plan: ClipPlan? = null
        var ahead = 0
        if (clips != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q && hasVideo(project)) {
            val found = ClipNeeds()
            val probe = rendererFor(project).apply {
                videos = found
                images = NoImages
            }
            val picture = android.graphics.Picture()
            for (n in 0 until frameCount) {
                context.ensureActive()
                found.beginFrame()
                drawFrame(probe, picture.beginRecording(w, h), n)
                picture.endRecording()
            }
            val assets = storage.assetsDir(project.id)
            val side = ClipPlan(found.frames, options.fps)
            val broken = found.assets.keys.filterTo(HashSet<String>()) { name ->
                context.ensureActive()
                val all = found.moments.getValue(name)
                side.ahead[name]?.size != all.size && !ClipDecoder.works(java.io.File(assets, name), all.min())
            }
            val chosen = if (broken.isEmpty()) side else ClipPlan(found.frames, options.fps, broken)
            plan = chosen
            val first = chosen.ahead
            if (first.isNotEmpty()) {
                checkSpace(file, found.space(first, options.fps), VideoSettings.estimatedBytes(project.timeline.durationMs, w, h, options, audio != null))
                ahead = first.values.sumOf { it.size }
                val ready = PreparedClipFrames(java.io.File(file.parentFile, "clips-${file.nameWithoutExtension}"), clips)
                clips = ready
                var done = 0
                try {
                    ready.prepare(assets, found, first, onFrame = { onFrame(progress(++done, ahead, frameCount)) }, keepGoing = { context.isActive })
                    context.ensureActive()
                    // A clip nothing on this phone can read would be an empty grey box in the video.
                    val reader = SyncClipFrames(assets)
                    if (ready.empty.any { n -> reader.frame(found.assets.getValue(n), first.getValue(n).min(), 64, 64) == null }) {
                        throw FriendlyException("This phone can't read one of the videos in this design, so it would come out empty. Replace that video, or save it as an ordinary MP4 (H.264) first.")
                    }
                } catch (e: Throwable) {
                    ready.close()
                    throw e
                }
            }
        }
        val renderer = rendererFor(project, forVideo = true).apply { if (clips != null) videos = clips }
        try {
            Mp4Writer(file, w, h, audio, options).write(
                frameCount = frameCount,
                draw = { canvas, n ->
                    drawFrame(renderer, canvas, n)
                    // A little later than its last frame, which the graphics chip may still be drawing.
                    plan?.doneIn(n - RELEASE_AFTER)?.forEach { clips?.release(it) }
                },
                onFrame = { n -> onFrame(progress(ahead + n, ahead, frameCount)) },
                keepGoing = { context.isActive },
            )
        } finally {
            clips?.close()
        }
        context.ensureActive()
    }

    /** Frames finished out of [frames], when [ahead] pictures are prepared first and count as work too. */
    private fun progress(done: Int, ahead: Int, frames: Int): Int = (done.toLong() * frames / (ahead + frames)).toInt()

    /** Stops before starting when the phone surely hasn't room for the clips' pictures ([least] to likely) and the video. */
    private fun checkSpace(file: java.io.File, pictures: Pair<Long, Long>, video: Long) {
        val (least, likely) = pictures
        // Room that's free now is what counts: other apps' caches aren't cleared for it.
        //noinspection UsableSpace
        val free = file.parentFile?.usableSpace ?: return
        if (free < least + video) {
            throw FriendlyException("Not enough space on the phone: this video needs about ${ExportNames.size(likely + video)} free while it's made. Free some up and try again.")
        }
    }

    /** Photos aren't needed to find out which clip moments are drawn. */
    private object NoImages : com.insula.gramtools.core.render.ImageSource {
        override fun bitmap(asset: com.insula.gramtools.core.model.Asset, minWidth: Int, minHeight: Int): Bitmap? = null
    }

    /** True when [project] has a video layer, in groups and collages too. */
    private fun hasVideo(project: Project): Boolean {
        fun any(n: com.insula.gramtools.core.model.Node): Boolean = when (n) {
            is com.insula.gramtools.core.model.ImageNode -> n.video != null
            is com.insula.gramtools.core.model.GroupNode -> n.children.any(::any)
            is com.insula.gramtools.core.model.CollageNode -> n.cells.any(::any)
            else -> false
        }
        return project.layers.any(::any)
    }

    /** Copies finished files into the Gallery, each to its [folder], all or nothing; the private copies are removed. */
    private fun saveFiles(files: List<java.io.File>, folder: (java.io.File) -> GalleryFolder): List<Uri> {
        val saved = mutableListOf<Uri>()
        try {
            files.forEach { f ->
                saved += gallery.save(folder(f), f.name, ExportNames.mimeOf(f.name)) { out -> f.inputStream().use { it.copyTo(out) } }
            }
            return saved
        } catch (e: Throwable) {
            saved.forEach(gallery::delete)
            throw e
        } finally {
            files.firstOrNull()?.parentFile?.deleteRecursively()
        }
    }

    /**
     * Every photo, clip and song that [slides] (and the [music]) use is still on the phone. A missing
     * one would export as an empty grey box or silence, so the slide it's on is named instead. One
     * that's only on other slides, or on a hidden layer, doesn't stop these from being made.
     */
    private fun checkFiles(project: Project, slides: List<Int>, music: Boolean) {
        val dir = storage.assetsDir(project.id)
        val used = HashSet<String>()
        fun gone(ids: Collection<String>) = ids.mapNotNull { project.assets[it] }.firstOrNull { !java.io.File(dir, it.fileName).exists() }
        fun walk(n: com.insula.gramtools.core.model.Node) {
            if (n.hidden) return
            when (n) {
                is com.insula.gramtools.core.model.ImageNode -> if (!n.placeholder || n.assetId.isNotEmpty()) used += n.assetId
                is com.insula.gramtools.core.model.GroupNode -> n.children.forEach(::walk)
                is com.insula.gramtools.core.model.CollageNode -> n.cells.forEach(::walk)
                else -> Unit
            }
        }
        for (layer in project.layers) {
            used.clear()
            walk(layer)
            val asset = gone(used) ?: continue
            val on = slides.firstOrNull { reaches(project, layer, it) } ?: continue
            val kind = if (asset.durationMs > 0L) "A video" else "A photo"
            val where = if (project.slides.size > 1) "on slide ${on + 1}" else "in this design"
            throw MissingFileException("$kind $where is no longer on the phone. Replace it and try again.")
        }
        if (music && gone(project.voice.map { it.assetId }) != null) {
            throw MissingFileException("One of this design's voice recordings is no longer on the phone. Remove it and try again.")
        }
        if (music && gone(project.audio.map { it.assetId }) != null) {
            throw MissingFileException("This design's song is no longer on the phone. Replace it and try again.")
        }
    }

    /** True when top-level [layer] is on slide [slide] at any of its keyframes, or at rest. */
    private fun reaches(project: Project, layer: com.insula.gramtools.core.model.Node, slide: Int): Boolean {
        if (project.slides.size == 1) return true
        val r = project.slideRect(slide)
        val moments = listOf(0L) + com.insula.gramtools.core.editing.KeyframeEdits.times(layer)
        return moments.any { t ->
            val b = project.artboardBounds(layer.id, t) ?: return@any true
            b.right > r.left && b.left < r.right
        }
    }

    /**
     * Copies finished files into the folder [tree] the user picked (Android's own folder picker),
     * all or nothing; the private copies are removed.
     */
    private fun toFolder(files: List<java.io.File>, tree: Uri): List<Uri> {
        val resolver = context.contentResolver
        val parent = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree))
        val made = mutableListOf<Uri>()
        try {
            files.forEach { f ->
                val doc = android.provider.DocumentsContract.createDocument(resolver, parent, ExportNames.mimeOf(f.name), f.name)
                    ?: throw java.io.IOException("The folder didn't take the file")
                made += doc
                val out = resolver.openOutputStream(doc) ?: throw java.io.IOException("Couldn't open the new file")
                out.use { o -> f.inputStream().use { it.copyTo(o) } }
            }
            return made
        } catch (e: Throwable) {
            made.forEach { runCatching { android.provider.DocumentsContract.deleteDocument(resolver, it) } }
            throw e
        } finally {
            files.firstOrNull()?.parentFile?.deleteRecursively()
        }
    }

    /** Stops the export in progress; anything half-made is removed. */
    fun cancel() {
        job?.cancel()
        synchronized(this) {
            generation++
            _state.value = ExportState.Idle
        }
    }

    /** Back to idle once the result has been shown. */
    fun clear() {
        synchronized(this) { if (_state.value !is ExportState.Working) _state.value = ExportState.Idle }
    }

    companion object {
        /** The private folder (in the app's cache) whose files are handed to other apps. */
        const val SHARE_FOLDER = "exports"
        const val VIDEO_MIME = "video/mp4"
        const val ZIP_MIME = "application/zip"
        /** Photos and videos together. */
        const val ANY_MIME = "*/*"
        /** Full-size photos compress about this much better than their small previews. */
        private const val LARGER_COMPRESSES_BETTER = 0.75
        private const val MIN_FRAMES_FOR_ETA = 15
        /** How long the last share's files are kept for the app that got them. */
        private const val KEEP_SHARED_MS = 24L * 60L * 60L * 1000L
        /** Frames after a clip's last one before its decoder is closed. */
        private const val RELEASE_AFTER = 12
    }

    private fun failureMessage(e: Exception): String = when {
        e is MissingFileException -> e.message.orEmpty()
        isNoSpace(e) ->
            "Not enough space on the phone. Free some up and try again."
        // Messages GramTools wrote itself say what to do; the phone's own are too technical to show.
        e is FriendlyException -> e.message.orEmpty()
        else -> "Couldn't export. Try again; if it keeps happening, restart GramTools."
    }
}

/** True when [e] says the phone is full. */
internal fun isNoSpace(e: Throwable): Boolean =
    e.message?.contains("ENOSPC") == true || e.message?.contains("No space", ignoreCase = true) == true

/** A failure whose message is written for people and can be shown as it is. */
open class FriendlyException(message: String) : java.io.IOException(message)

/** A photo, clip or song the design uses has gone from the phone. */
class MissingFileException(message: String) : FriendlyException(message)
