package com.insula.gramtools.feature.home

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.insula.gramtools.core.editing.Brand
import com.insula.gramtools.core.editing.BrandEdits
import com.insula.gramtools.core.editing.BuiltInTemplates
import com.insula.gramtools.core.editing.TextEdits
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.newId
import com.insula.gramtools.core.model.withUsedAssetsOnly
import com.insula.gramtools.core.render.SyncImageSource
import com.insula.gramtools.core.render.Thumbnails
import com.insula.gramtools.core.storage.LoadResult
import com.insula.gramtools.core.storage.ProjectMeta
import com.insula.gramtools.core.storage.ProjectStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A design on Home. [thumbKey] names this version of its thumbnail (null when it has none yet), read as its card shows. */
data class ProjectItem(val meta: ProjectMeta, val thumbKey: String?)

/** A template (saved by you, or [builtIn] with the app) with its thumbnail. */
data class TemplateItem(val info: com.insula.gramtools.core.storage.TemplateInfo, val thumbnail: ImageBitmap?, val builtIn: Boolean = false)

data class HomeState(
    val loading: Boolean = true,
    val projects: List<ProjectItem> = emptyList(),
    val templates: List<TemplateItem> = emptyList(),
    /** Deleted designs that can still be put back, the latest first. */
    val deleted: List<ProjectStorage.Trashed> = emptyList(),
    /** A Brand Kit is on (Brand Kits screen), so templates can be shown in it. */
    val hasBrandKit: Boolean = false,
    /** Templates are previewed and created in the Brand Kit (off: in their own designed colors). */
    val useBrand: Boolean = false,
)

class HomeViewModel(
    private val storage: ProjectStorage,
    private val typefaces: com.insula.gramtools.core.render.TypefaceSource? = null,
    private val templates: com.insula.gramtools.core.storage.Templates? = null,
    private val brandKits: com.insula.gramtools.core.storage.BrandKits? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    /** What Home is busy with (copying, splitting, joining…), for the progress banner. */
    private val tracker = com.insula.gramtools.core.ui.WorkTracker()
    val work: StateFlow<com.insula.gramtools.core.ui.Work?> = tracker.current

    /** Something that didn't work, to tell the user once ([noticeShown]). */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun noticeShown() {
        _notice.value = null
    }

    /** [block], or null with [problem] shown when it fails (a full phone must never close the app). */
    private suspend fun <T> orTell(problem: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        _notice.value = "$problem. Check the phone has free space and try again."
        null
    }

    /**
     * Thumbnails shown lately, by [ProjectItem.thumbKey]: at most an eighth of the app's memory, so
     * hundreds of designs never fill it. Ones scrolled past are read again when they come back.
     */
    private val thumbs = object : android.util.LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap) = (value.width * value.height * 4 / 1024).coerceAtLeast(1)
    }

    /** [item]'s thumbnail if it's in memory. */
    fun thumbnailNow(item: ProjectItem): ImageBitmap? = item.thumbKey?.let { thumbs.get(it) }

    /** [item]'s thumbnail, read from its file when it isn't in memory. */
    suspend fun thumbnail(item: ProjectItem): ImageBitmap? {
        val key = item.thumbKey ?: return null
        return thumbs.get(key) ?: withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(storage.thumbnailFile(item.meta.id).path)?.asImageBitmap()
        }?.also { thumbs.put(key, it) }
    }

    /** A deleted design's thumbnail. */
    suspend fun deletedThumbnail(id: String): ImageBitmap? = withContext(Dispatchers.IO) {
        BitmapFactory.decodeFile(storage.trashedThumbnail(id).path)?.asImageBitmap()
    }

    /** Named by when the file was written, so a redrawn thumbnail is never mistaken for the old one. */
    private fun item(meta: ProjectMeta): ProjectItem {
        val written = storage.thumbnailFile(meta.id).lastModified()
        return ProjectItem(meta, if (written == 0L) null else "${meta.id}@$written")
    }

    /** The refresh in progress: a newer one replaces it, so an older list never lands last. */
    private var refreshJob: kotlinx.coroutines.Job? = null

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val items = withContext(Dispatchers.IO) { storage.list().map(::item) }
            val deleted = withContext(Dispatchers.IO) { storage.trashed() }
            val templateItems = withContext(Dispatchers.IO) {
                templates?.list()?.map { t ->
                    TemplateItem(t, runCatching { BitmapFactory.decodeFile(templates.thumbnailFile(t.id).path)?.asImageBitmap() }.getOrNull())
                }.orEmpty()
            }
            val brand = activeBrand()
            val builtIns = BuiltInTemplates.all.map { t -> TemplateItem(builtInInfo(t), builtInThumbs[t.id to brand], builtIn = true) }
            _state.value = HomeState(
                loading = false, projects = items, templates = templateItems + builtIns, deleted = deleted,
                hasBrandKit = brandKits?.active?.value != null, useBrand = useBrand && brandKits?.active?.value != null,
            )
            // A design closed a moment ago may still be saving: once it has, its card shows how it is now.
            if (storage.awaitAllSaved()) {
                val now = withContext(Dispatchers.IO) { storage.list().map(::item) }
                _state.value = _state.value.copy(projects = now)
            }
            redrawOldCarouselThumbnails()
            drawBuiltInThumbnails(brand)
        }
    }

    /** Built-in previews drawn so far, by template and the brand they were drawn in. */
    private val builtInThumbs = mutableMapOf<Pair<String, Brand?>, ImageBitmap?>()

    private fun builtInInfo(t: com.insula.gramtools.core.editing.BuiltInTemplate) = com.insula.gramtools.core.storage.TemplateInfo(
        id = t.id, name = t.name, category = t.category, kind = t.kind,
        slideWidth = t.width, slideHeight = t.height, slideCount = t.slideCount, createdAt = 0L,
    )

    /** The active Brand Kit as a brand to apply, or null when there is none. */
    /** Off by default: templates keep the colors they were designed with. */
    private var useBrand = false

    fun setUseBrand(on: Boolean) {
        useBrand = on
        refresh()
    }

    private fun activeBrand(): Brand? = brandKits?.active?.value?.takeIf { useBrand }?.let { kit ->
        Brand(
            colors = com.insula.gramtools.core.model.ColorRole.entries.mapNotNull { r -> kit.roleColor(r)?.let { r to it } }.toMap(),
            heading = kit.headingFont,
            body = kit.bodyFont,
        )
    }

    /** A built-in design ready to use: in the active brand, with text measured in its real fonts. */
    private fun prepared(t: com.insula.gramtools.core.editing.BuiltInTemplate, brand: Brand?): Project {
        val branded = brand?.let { BrandEdits.apply(it).apply(t.build()) } ?: t.build()
        val measurer = com.insula.gramtools.core.render.TextMeasurer(typefaces)
        return TextEdits.remeasureAll(branded) { measurer.height(it) }
    }

    /** Draws the built-in previews (in the active brand) a few at a time, showing each batch as it's ready. */
    private suspend fun drawBuiltInThumbnails(brand: Brand?) {
        val missing = BuiltInTemplates.all.filter { (it.id to brand) !in builtInThumbs }
        missing.chunked(BUILT_IN_BATCH).forEach { batch ->
            val drawn = withContext(Dispatchers.Default) {
                val renderer = com.insula.gramtools.core.render.DocumentRenderer().apply { fonts = typefaces; faintSamples = false }
                batch.associate { t ->
                    t.id to runCatching { Thumbnails.render(prepared(t, brand), renderer = renderer).asImageBitmap() }.getOrNull()
                }
            }
            drawn.forEach { (id, bmp) -> builtInThumbs[id to brand] = bmp }
            val current = _state.value
            _state.value = current.copy(templates = current.templates.map { item -> if (item.builtIn) drawn[item.info.id]?.let { item.copy(thumbnail = it) } ?: item else item })
        }
    }

    /**
     * Carousel thumbnails made before the "stack of pages" look are wider than the slide. Redraws
     * those once (only the thumbnail; the project and its date are untouched), then shows them.
     */
    private suspend fun redrawOldCarouselThumbnails() {
        val items = _state.value.projects
        val redrawn = withContext(Dispatchers.IO) {
            val stale = items.filter { item ->
                if (item.meta.slideCount < 2 || item.thumbKey == null) return@filter false
                // Only the picture's size is read, not the picture.
                val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(storage.thumbnailFile(item.meta.id).path, size)
                val slideAspect = item.meta.slideSize.width.toFloat() / item.meta.slideSize.height
                size.outHeight > 0 && kotlin.math.abs(size.outWidth.toFloat() / size.outHeight - slideAspect) > 0.02f
            }
            stale.mapNotNull { item ->
                val project = (storage.load(item.meta.id) as? LoadResult.Loaded)?.project ?: return@mapNotNull null
                runCatching {
                    val file = storage.thumbnailFile(project.id)
                    Thumbnails.write(
                        Thumbnails.render(project, renderer = rendererFor(project.id), images = SyncImageSource(storage.assetsDir(project.id))),
                        file,
                    )
                    item.meta.id to item(item.meta)
                }.getOrNull()
            }.toMap()
        }
        if (redrawn.isEmpty()) return
        val current = _state.value
        _state.value = current.copy(projects = current.projects.map { p -> redrawn[p.meta.id] ?: p })
    }

    /** Starts a new project from a template (a fresh copy with its photos), then reports its id. */
    fun createFromTemplate(id: String, onCreated: (String) -> Unit) {
        BuiltInTemplates.byId(id)?.let { builtIn ->
            viewModelScope.launch {
                val project = orTell("Couldn't start the design") { tracker.run("Starting your design") { withContext(Dispatchers.IO) {
                    val now = System.currentTimeMillis()
                    prepared(builtIn, activeBrand()).copy(id = newId(), createdAt = now, updatedAt = now).also { p -> storage.making(p.id) { saveWithThumbnail(p) } }
                } } }
                project?.let { onCreated(it.id) }
            }
            return
        }
        val t = templates ?: return
        viewModelScope.launch {
            val project = orTell("Couldn't start the design") { tracker.run("Starting your design") { withContext(Dispatchers.IO) {
                t.instantiate(id, storage, System.currentTimeMillis())?.also { p -> storage.making(p.id) { saveWithThumbnail(p) } }
            } } } ?: return@launch
            onCreated(project.id)
        }
    }

    fun renameTemplate(id: String, name: String) {
        viewModelScope.launch { orTell("Couldn't rename the template") { withContext(Dispatchers.IO) { templates?.rename(id, name) } }; refresh() }
    }

    fun deleteTemplate(id: String) {
        viewModelScope.launch { withContext(Dispatchers.IO) { templates?.delete(id) }; refresh() }
    }

    /** Saves a new project with its thumbnail, then reports its id. */
    fun create(project: Project, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            orTell("Couldn't start the design") {
                tracker.run("Starting your design") { withContext(Dispatchers.IO) { storage.making(project.id) { saveWithThumbnail(project) } } }
            } ?: return@launch
            onCreated(project.id)
        }
    }

    fun rename(id: String, name: String) = editProject(id) { it.copy(name = name.trim()) }

    fun duplicate(id: String) {
        viewModelScope.launch {
            orTell("Couldn't duplicate the design") { tracker.run("Duplicating") { withContext(Dispatchers.IO) {
                val source = (storage.load(id) as? LoadResult.Loaded)?.project ?: return@withContext
                val now = System.currentTimeMillis()
                val copy = source.copy(id = newId(), name = "${source.name} copy", createdAt = now)
                storage.making(copy.id) {
                    storage.copyAssets(source.id, copy.id)
                    saveWithThumbnail(copy)
                    // The same picture as the original (drawn here, a video would be missing from it).
                    runCatching { storage.thumbnailFile(source.id).copyTo(storage.thumbnailFile(copy.id), overwrite = true) }
                }
                // A copy keeps its own photos and videos: worth knowing when that's a lot.
                val size = storage.sizeOf(copy.id)
                if (size > LARGE_COPY) _notice.value = "The copy takes ${com.insula.gramtools.core.export.ExportNames.size(size)}, because it has its own photos and videos."
            } } }
            refresh()
        }
    }

    /** Design [id] from storage, handed to [onLoaded] (null when it can't be read). */
    fun load(id: String, onLoaded: (com.insula.gramtools.core.model.Project?) -> Unit) {
        viewModelScope.launch {
            onLoaded(withContext(Dispatchers.IO) { (storage.load(id) as? LoadResult.Loaded)?.project })
        }
    }

    /** Every slide of carousel [id] as a post of its own (the carousel stays). */
    fun splitIntoPosts(id: String, onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val made = tracker.run("Splitting into posts") { withContext(Dispatchers.IO) {
                val source = (storage.load(id) as? LoadResult.Loaded)?.project ?: return@withContext 0
                if (source.slides.size < 2) return@withContext 0
                val now = System.currentTimeMillis()
                val posts = com.insula.gramtools.core.editing.Resize.postsOf(source)
                progress(0, posts.size)
                posts.mapIndexed { i, post ->
                    val copy = post.copy(id = newId(), name = "${source.name} \u00b7 ${i + 1}", createdAt = now + i, updatedAt = now + i).withUsedAssetsOnly()
                    runCatching { storage.making(copy.id) { storage.copyAssets(source.id, copy.id, only = copy); saveWithThumbnail(copy) } }.isSuccess.also { step() }
                }.count { it }
            } }
            refresh()
            onDone(made)
        }
    }

    /** One new carousel from posts [ids] (in that order, same size); the posts stay. */
    fun joinIntoCarousel(ids: List<String>, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = tracker.run("Joining into a carousel") { withContext(Dispatchers.IO) {
                val posts = ids.mapNotNull { (storage.load(it) as? LoadResult.Loaded)?.project }
                if (posts.size != ids.size) return@withContext false
                val now = System.currentTimeMillis()
                val name = "${posts.first().name} + ${posts.size - 1} more"
                val joined = com.insula.gramtools.core.editing.Resize.joined(posts, newId(), name, now) ?: return@withContext false
                runCatching {
                    storage.making(joined.id) {
                        posts.forEach { storage.copyAssets(it.id, joined.id) }
                        saveWithThumbnail(joined)
                    }
                }.isSuccess
            } }
            refresh()
            onDone(ok)
        }
    }

    /** Deletes design [id]; it can be put back for a while ([restore]). [onDone] says whether it worked. */
    fun delete(id: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            // One that's just been closed finishes saving first, or that save would bring it back.
            storage.awaitSaved(id)
            val ok = withContext(Dispatchers.IO) { storage.trash(id) }
            refresh()
            onDone(ok)
        }
    }

    /** Puts deleted design [id] back. */
    fun restore(id: String) {
        viewModelScope.launch {
            if (!withContext(Dispatchers.IO) { storage.restore(id) }) _notice.value = "Couldn't put that design back."
            refresh()
        }
    }

    /** Removes every deleted design for good. */
    fun emptyDeleted() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { storage.emptyTrash() }
            refresh()
        }
    }

    /** How much space the deleted designs take, in bytes. */
    suspend fun deletedSize(): Long = withContext(Dispatchers.IO) { storage.space().deleted }

    /** Keeps [text] as design [id]'s caption. */
    fun setCaption(id: String, text: String) = editProject(id) { it.copy(caption = text) }

    /** A new portrait post with [uri], a photo shared from another app, filling it; [onCreated] gets its id. */
    fun createFromPhoto(uri: android.net.Uri, resolver: android.content.ContentResolver, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val project = orTell("Couldn't use that photo") { tracker.run("Adding the photo") { withContext(Dispatchers.IO) {
                val base = com.insula.gramtools.core.model.NewProjects.format(com.insula.gramtools.core.model.CanvasFormat.PORTRAIT, System.currentTimeMillis())
                storage.making(base.id) {
                    val dir = storage.assetsDir(base.id).apply { mkdirs() }
                    val stored = resolver.openInputStream(uri)?.use { com.insula.gramtools.core.storage.AssetStore.import(it, dir) }
                        ?: throw java.io.IOException("Can't open the photo")
                    val info = com.insula.gramtools.core.render.ImageDecoding.probe(java.io.File(dir, stored.fileName))
                        ?: throw java.io.IOException("Can't read the photo")
                    val asset = com.insula.gramtools.core.model.Asset(
                        id = stored.sha256, type = com.insula.gramtools.core.model.AssetType.IMAGE,
                        fileName = stored.fileName, sha256 = stored.sha256, width = info.width, height = info.height,
                    )
                    com.insula.gramtools.core.editing.CarouselMaker.onePhoto(base, asset).also { saveWithThumbnail(it) }
                }
            } } } ?: return@launch
            onCreated(project.id)
        }
    }

    /** Puts design [id] in [folder]; empty takes it out of its folder. */
    fun setFolder(id: String, folder: String) = moveAll(listOf(id), folder)

    /** Every design in [from] goes to [to]: another name for the folder, or empty to do away with it. */
    fun renameFolder(from: String, to: String) = moveAll(_state.value.projects.map { it.meta }.filter { it.folder == from }.map { it.id }, to)

    private fun moveAll(ids: List<String>, folder: String) {
        viewModelScope.launch {
            orTell("Couldn't change the folder") { withContext(Dispatchers.IO) {
                // One just closed may still be saving.
                storage.awaitAllSaved()
                ids.forEach { storage.setFolder(it, folder) }
            } }
            refresh()
        }
    }

    private fun editProject(id: String, change: (Project) -> Project) {
        viewModelScope.launch {
            orTell("Couldn't save the change") { withContext(Dispatchers.IO) {
                val project = (storage.load(id) as? LoadResult.Loaded)?.project ?: return@withContext
                storage.save(change(project))
            } }
            refresh()
        }
    }

    private companion object {
        const val BUILT_IN_BATCH = 6
        const val LARGE_COPY = 500_000_000L
    }

    private fun saveWithThumbnail(project: Project) {
        val saved = storage.save(project)
        runCatching { Thumbnails.write(Thumbnails.render(saved, renderer = rendererFor(saved.id), images = SyncImageSource(storage.assetsDir(saved.id))), storage.thumbnailFile(saved.id)) }
    }

    /** Draws design [id] for its picture, its videos' frames included. */
    private fun rendererFor(id: String) = com.insula.gramtools.core.render.DocumentRenderer().apply {
        fonts = typefaces
        videos = com.insula.gramtools.core.media.SyncClipFrames(storage.assetsDir(id))
    }
}
