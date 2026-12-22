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

data class ProjectItem(val meta: ProjectMeta, val thumbnail: ImageBitmap?)

/** A template (saved by you, or [builtIn] with the app) with its thumbnail. */
data class TemplateItem(val info: com.insula.gramtools.core.storage.TemplateInfo, val thumbnail: ImageBitmap?, val builtIn: Boolean = false)

data class HomeState(
    val loading: Boolean = true,
    val projects: List<ProjectItem> = emptyList(),
    val templates: List<TemplateItem> = emptyList(),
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
     * Thumbnails decoded so far, keyed by project id and updatedAt. Only touched under its own
     * lock: refreshes read it on background threads. Old versions are dropped on each refresh.
     */
    private val thumbCache = HashMap<Pair<String, Long>, ImageBitmap>()

    /** The refresh in progress: a newer one replaces it, so an older list never lands last. */
    private var refreshJob: kotlinx.coroutines.Job? = null

    fun refresh() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                val list = storage.list().map { meta ->
                    val key = meta.id to meta.updatedAt
                    val thumb = synchronized(thumbCache) { thumbCache[key] }
                        ?: BitmapFactory.decodeFile(storage.thumbnailFile(meta.id).path)?.asImageBitmap()
                            // A missing thumbnail isn't remembered: it may be written a moment later.
                            ?.also { bmp -> synchronized(thumbCache) { thumbCache[key] = bmp } }
                    ProjectItem(meta, thumb)
                }
                // Edited and deleted designs' older thumbnails would otherwise pile up in memory.
                val current = list.mapTo(HashSet()) { it.meta.id to it.meta.updatedAt }
                synchronized(thumbCache) { thumbCache.keys.retainAll(current) }
                list
            }
            val templateItems = withContext(Dispatchers.IO) {
                templates?.list()?.map { t ->
                    TemplateItem(t, runCatching { BitmapFactory.decodeFile(templates.thumbnailFile(t.id).path)?.asImageBitmap() }.getOrNull())
                }.orEmpty()
            }
            val brand = activeBrand()
            val builtIns = BuiltInTemplates.all.map { t -> TemplateItem(builtInInfo(t), builtInThumbs[t.id to brand], builtIn = true) }
            _state.value = HomeState(
                loading = false, projects = items, templates = templateItems + builtIns,
                hasBrandKit = brandKits?.active?.value != null, useBrand = useBrand && brandKits?.active?.value != null,
            )
            redrawOldCarouselThumbnails(items)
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
                val renderer = com.insula.gramtools.core.render.DocumentRenderer().apply { fonts = typefaces }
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
    private suspend fun redrawOldCarouselThumbnails(items: List<ProjectItem>) {
        val stale = items.filter { item ->
            val t = item.thumbnail ?: return@filter false
            val slideAspect = item.meta.slideSize.width.toFloat() / item.meta.slideSize.height
            item.meta.slideCount > 1 && kotlin.math.abs(t.width.toFloat() / t.height - slideAspect) > 0.02f
        }
        if (stale.isEmpty()) return
        val redrawn = withContext(Dispatchers.IO) {
            stale.mapNotNull { item ->
                val project = (storage.load(item.meta.id) as? LoadResult.Loaded)?.project ?: return@mapNotNull null
                runCatching {
                    val file = storage.thumbnailFile(project.id)
                    Thumbnails.write(
                        Thumbnails.render(project, renderer = com.insula.gramtools.core.render.DocumentRenderer().apply { fonts = typefaces }, images = SyncImageSource(storage.assetsDir(project.id))),
                        file,
                    )
                    val bmp = BitmapFactory.decodeFile(file.path)?.asImageBitmap()
                    if (bmp != null) synchronized(thumbCache) { thumbCache[item.meta.id to item.meta.updatedAt] = bmp }
                    item.meta.id to bmp
                }.getOrNull()
            }.toMap()
        }
        val current = _state.value
        _state.value = current.copy(projects = current.projects.map { p -> redrawn[p.meta.id]?.let { p.copy(thumbnail = it) } ?: p })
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
                }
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
                    val copy = post.copy(id = newId(), name = "${source.name} \u00b7 ${i + 1}", createdAt = now + i, updatedAt = now + i)
                    runCatching { storage.making(copy.id) { storage.copyAssets(source.id, copy.id); saveWithThumbnail(copy) } }.isSuccess.also { step() }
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

    fun delete(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { storage.delete(id) }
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
    }

    private fun saveWithThumbnail(project: Project) {
        val saved = storage.save(project)
        runCatching { Thumbnails.write(Thumbnails.render(saved, renderer = com.insula.gramtools.core.render.DocumentRenderer().apply { fonts = typefaces }, images = SyncImageSource(storage.assetsDir(saved.id))), storage.thumbnailFile(saved.id)) }
    }
}
