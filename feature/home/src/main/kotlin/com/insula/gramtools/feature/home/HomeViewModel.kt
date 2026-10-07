package com.insula.gramtools.feature.home

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.newId
import com.insula.gramtools.core.render.SyncImageSource
import com.insula.gramtools.core.render.Thumbnails
import com.insula.gramtools.core.storage.LoadResult
import com.insula.gramtools.core.storage.ProjectMeta
import com.insula.gramtools.core.storage.ProjectStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProjectItem(val meta: ProjectMeta, val thumbnail: ImageBitmap?)

/** A saved template with its decoded thumbnail. */
data class TemplateItem(val info: com.insula.gramtools.core.storage.TemplateInfo, val thumbnail: ImageBitmap?)

data class HomeState(
    val loading: Boolean = true,
    val projects: List<ProjectItem> = emptyList(),
    val templates: List<TemplateItem> = emptyList(),
)

class HomeViewModel(
    private val storage: ProjectStorage,
    private val typefaces: com.insula.gramtools.core.render.TypefaceSource? = null,
    private val templates: com.insula.gramtools.core.storage.Templates? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(HomeState())
    val state: StateFlow<HomeState> = _state.asStateFlow()

    /** Thumbnails decoded so far, keyed by project id and updatedAt. */
    private val thumbCache = mutableMapOf<Pair<String, Long>, ImageBitmap?>()

    fun refresh() {
        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                storage.list().map { meta ->
                    val key = meta.id to meta.updatedAt
                    val thumb = thumbCache.getOrPut(key) {
                        BitmapFactory.decodeFile(storage.thumbnailFile(meta.id).path)?.asImageBitmap()
                    }
                    ProjectItem(meta, thumb)
                }
            }
            val templateItems = withContext(Dispatchers.IO) {
                templates?.list()?.map { t ->
                    TemplateItem(t, runCatching { BitmapFactory.decodeFile(templates.thumbnailFile(t.id).path)?.asImageBitmap() }.getOrNull())
                }.orEmpty()
            }
            _state.value = HomeState(loading = false, projects = items, templates = templateItems)
            redrawOldCarouselThumbnails(items)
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
                    thumbCache[item.meta.id to item.meta.updatedAt] = bmp
                    item.meta.id to bmp
                }.getOrNull()
            }.toMap()
        }
        val current = _state.value
        _state.value = current.copy(projects = current.projects.map { p -> redrawn[p.meta.id]?.let { p.copy(thumbnail = it) } ?: p })
    }

    /** Starts a new project from a template (a fresh copy with its photos), then reports its id. */
    fun createFromTemplate(id: String, onCreated: (String) -> Unit) {
        val t = templates ?: return
        viewModelScope.launch {
            val project = withContext(Dispatchers.IO) {
                t.instantiate(id, storage, System.currentTimeMillis())?.also { saveWithThumbnail(it) }
            } ?: return@launch
            onCreated(project.id)
        }
    }

    fun renameTemplate(id: String, name: String) {
        viewModelScope.launch { withContext(Dispatchers.IO) { templates?.rename(id, name) }; refresh() }
    }

    fun deleteTemplate(id: String) {
        viewModelScope.launch { withContext(Dispatchers.IO) { templates?.delete(id) }; refresh() }
    }

    /** Saves a new project with its thumbnail, then reports its id. */
    fun create(project: Project, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { saveWithThumbnail(project) }
            onCreated(project.id)
        }
    }

    fun rename(id: String, name: String) = editProject(id) { it.copy(name = name.trim()) }

    fun duplicate(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val source = (storage.load(id) as? LoadResult.Loaded)?.project ?: return@withContext
                val now = System.currentTimeMillis()
                val copy = source.copy(id = newId(), name = "${source.name} copy", createdAt = now)
                storage.copyAssets(source.id, copy.id)
                saveWithThumbnail(copy)
            }
            refresh()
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
            withContext(Dispatchers.IO) {
                val project = (storage.load(id) as? LoadResult.Loaded)?.project ?: return@withContext
                storage.save(change(project))
            }
            refresh()
        }
    }

    private fun saveWithThumbnail(project: Project) {
        val saved = storage.save(project)
        runCatching { Thumbnails.write(Thumbnails.render(saved, renderer = com.insula.gramtools.core.render.DocumentRenderer().apply { fonts = typefaces }, images = SyncImageSource(storage.assetsDir(saved.id))), storage.thumbnailFile(saved.id)) }
    }
}
