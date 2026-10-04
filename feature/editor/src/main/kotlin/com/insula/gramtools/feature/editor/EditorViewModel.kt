package com.insula.gramtools.feature.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.editing.geometry.findNode
import androidx.lifecycle.viewModelScope
import com.insula.gramtools.core.editing.Command
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.render.Thumbnails
import com.insula.gramtools.core.storage.Autosaver
import com.insula.gramtools.core.storage.LoadResult
import com.insula.gramtools.core.storage.PerformanceLog
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.storage.SessionLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface EditorState {
    data object Loading : EditorState
    data class Ready(val store: EditorStore) : EditorState
    data class Failed(val message: String) : EditorState
}

/**
 * Opens one project, autosaves it, and marks the session open so a crash can be detected.
 * [appScope] outlives this ViewModel so the final save always completes.
 */
class EditorViewModel(
    private val projectId: String,
    private val storage: ProjectStorage,
    private val sessionLock: SessionLock,
    private val appScope: CoroutineScope,
    private val performance: PerformanceLog? = null,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val openStartedAt = android.os.SystemClock.elapsedRealtime()

    private val _state = MutableStateFlow<EditorState>(EditorState.Loading)
    val state: StateFlow<EditorState> = _state.asStateFlow()

    /** A one-time message for the user, such as a recovery notice. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    private var autosaver: Autosaver? = null

    init {
        viewModelScope.launch { open() }
    }

    private suspend fun open() {
        val (result, crashedHere) = withContext(Dispatchers.IO) {
            val crashed = sessionLock.previousSessionProjectId() == projectId
            storage.load(projectId) to crashed
        }
        when (result) {
            is LoadResult.Loaded -> {
                val store = EditorStore(result.project)
                val saver = Autosaver(
                    scope = viewModelScope,
                    ioDispatcher = Dispatchers.IO,
                    onError = { _notice.value = "Couldn't save. Will retry." },
                ) { project -> saveWithThumbnail(project) }
                autosaver = saver
                withContext(Dispatchers.IO) { sessionLock.markOpen(projectId) }
                viewModelScope.launch { store.project.drop(1).collect { saver.onChanged(it) } }
                _state.value = EditorState.Ready(store)
                trackSelection(store)
                performance?.recordProjectOpen(android.os.SystemClock.elapsedRealtime() - openStartedAt)
                if (result.recoveredFromPrevious || crashedHere) _notice.value = "Recovered your last edits"
            }
            is LoadResult.NewerVersion ->
                _state.value = EditorState.Failed("Made with a newer version of GramTools. Update the app to open it.")
            is LoadResult.Corrupt ->
                _state.value = EditorState.Failed("This project couldn't be opened. Its files were left untouched.")
            LoadResult.NotFound ->
                _state.value = EditorState.Failed("This project no longer exists.")
        }
    }

    fun noticeShown() {
        _notice.value = null
    }

    /** Phase 0 test action: proves commands, undo, autosave and rendering work end to end. */
    fun cycleBackground() {
        val store = (state.value as? EditorState.Ready)?.store ?: return
        store.dispatch("Background", Command { p ->
            val current = (p.background as? Fill.Solid)?.color
            val next = TestColors[(TestColors.indexOf(current) + 1) % TestColors.size]
            p.copy(background = Fill.Solid(next))
        })
    }

    /** Saves pending changes now (app going to background). */
    fun flush() {
        val saver = autosaver ?: return
        appScope.launch { saver.flush() }
    }

    override fun onCleared() {
        val saver = autosaver ?: return
        appScope.launch {
            saver.flush()
            withContext(Dispatchers.IO) { sessionLock.markClosed() }
        }
    }

    // --- Selection and gesture visuals (editor-only) ---

    /** Multi-select mode: taps add to the selection and drags on empty canvas draw a marquee. */
    private val _multiSelect = MutableStateFlow(false)
    val multiSelect: StateFlow<Boolean> = _multiSelect.asStateFlow()

    private val _snapping = MutableStateFlow(savedState[KEY_SNAPPING] ?: true)
    val snapping: StateFlow<Boolean> = _snapping.asStateFlow()

    /** Snap lines, marquee and rotation angle shown while a gesture is in progress. */
    private val _visuals = MutableStateFlow(GestureVisuals.None)
    val visuals: StateFlow<GestureVisuals> = _visuals.asStateFlow()

    private val _guides = MutableStateFlow(
        GuideSettings(
            grid = savedState.get<String>(KEY_GRID)?.let { runCatching { GridMode.valueOf(it) }.getOrNull() } ?: GridMode.OFF,
            rulers = savedState[KEY_RULERS] ?: false,
            safeZones = savedState[KEY_SAFE_ZONES] ?: false,
        ),
    )
    val guides: StateFlow<GuideSettings> = _guides.asStateFlow()

    fun setGuides(settings: GuideSettings) {
        _guides.value = settings
        savedState[KEY_GRID] = settings.grid.name
        savedState[KEY_RULERS] = settings.rulers
        savedState[KEY_SAFE_ZONES] = settings.safeZones
    }

    fun setMultiSelect(enabled: Boolean) {
        _multiSelect.value = enabled
    }

    fun setSnapping(enabled: Boolean) {
        _snapping.value = enabled
        savedState[KEY_SNAPPING] = enabled
    }

    fun setVisuals(visuals: GestureVisuals) {
        _visuals.value = visuals
    }

    /** Restores the saved selection once the project is loaded, then keeps saving it. */
    private fun trackSelection(store: com.insula.gramtools.core.editing.EditorStore) {
        val saved = savedState.get<ArrayList<String>>(KEY_SELECTION).orEmpty()
        val existing = saved.filter { id -> store.project.value.findNode(id) != null }
        if (existing.isNotEmpty()) store.setSelection(existing.toSet())
        viewModelScope.launch {
            store.selection.collect { savedState[KEY_SELECTION] = ArrayList(it) }
        }
    }

    // --- Viewport (editor-only; survives rotation and process death) ---

    private val _viewport = MutableStateFlow(
        savedState.get<FloatArray>(KEY_VIEWPORT)?.takeIf { it.size == 3 }?.let { Viewport(it[0], it[1], it[2]) },
    )
    val viewport: StateFlow<Viewport?> = _viewport.asStateFlow()

    /** While true, the viewport re-fits whenever the view size changes. */
    private var fitted: Boolean = savedState[KEY_FITTED] ?: true
    private var viewW = 0f
    private var viewH = 0f
    private var fitMargin = 0f

    private fun currentProject(): Project? = (state.value as? EditorState.Ready)?.store?.project?.value

    fun onViewSize(width: Float, height: Float, margin: Float) {
        if (width <= 0f || height <= 0f) return
        val oldW = viewW
        val oldH = viewH
        viewW = width
        viewH = height
        fitMargin = margin
        val v = _viewport.value
        when {
            v == null || fitted -> fit()
            oldW > 0f -> {
                // Keep the artboard point that was at the old center at the new center.
                val center = v.toArtboard(Vec2(oldW / 2f, oldH / 2f))
                setViewport(v.copy(panX = width / 2f - center.x * v.zoom, panY = height / 2f - center.y * v.zoom), fitted = false)
            }
        }
    }

    fun fit() {
        val p = currentProject() ?: return
        if (viewW <= 0f) return
        setViewport(Viewport.fit(p.artboardWidth.toFloat(), p.artboardHeight.toFloat(), viewW, viewH, fitMargin), fitted = true)
    }

    /** Double-tap on empty canvas: fitted ↔ 100% around the tapped point. */
    fun toggleFitAndActualSize(focus: Vec2) {
        val v = _viewport.value ?: return
        if (fitted) setViewport(Viewport.actualSize(v, focus), fitted = false) else fit()
    }

    fun actualSize() {
        val v = _viewport.value ?: return
        setViewport(Viewport.actualSize(v, Vec2(viewW / 2f, viewH / 2f)), fitted = false)
    }

    fun transformViewport(centroid: Vec2, panX: Float, panY: Float, zoom: Float) {
        val v = _viewport.value ?: return
        setViewport(v.panBy(panX, panY).zoomAround(centroid, zoom), fitted = false)
    }

    fun panViewport(dx: Float, dy: Float) {
        val v = _viewport.value ?: return
        setViewport(v.panBy(dx, dy), fitted = false)
    }

    private fun setViewport(v: Viewport, fitted: Boolean) {
        _viewport.value = v
        this.fitted = fitted
        savedState[KEY_VIEWPORT] = floatArrayOf(v.zoom, v.panX, v.panY)
        savedState[KEY_FITTED] = fitted
    }

    private fun saveWithThumbnail(project: Project) {
        val saved = storage.save(project)
        runCatching { Thumbnails.write(Thumbnails.render(saved), storage.thumbnailFile(saved.id)) }
    }

    private companion object {
        const val KEY_VIEWPORT = "viewport"
        const val KEY_FITTED = "fitted"
        const val KEY_SELECTION = "selection"
        const val KEY_SNAPPING = "snapping"
        const val KEY_GRID = "grid"
        const val KEY_RULERS = "rulers"
        const val KEY_SAFE_ZONES = "safe_zones"
        val TestColors = listOf(
            "#FFFFFFFF", "#FF111111", "#FFF4E1D2", "#FF1E3A8A", "#FFE11D48", "#FF0F766E", "#FFFACC15",
        ).map(Color::fromHex)
    }
}
