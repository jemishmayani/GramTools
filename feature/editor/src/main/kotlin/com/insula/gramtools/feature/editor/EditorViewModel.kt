package com.insula.gramtools.feature.editor

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.collageOf
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.pathTo
import androidx.lifecycle.viewModelScope
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.withUsedAssetsOnly
import com.insula.gramtools.core.render.SyncImageSource
import com.insula.gramtools.core.render.Thumbnails
import com.insula.gramtools.core.storage.Autosaver
import com.insula.gramtools.core.storage.LoadResult
import com.insula.gramtools.core.storage.PerformanceLog
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.storage.SessionLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.debounce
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
    /** Bundled (and, from Phase 3 Step 5, imported) fonts for drawing and measuring text. */
    val typefaces: com.insula.gramtools.core.render.TypefaceSource? = null,
) : ViewModel() {
    /** Every design on the phone: songs used in one can be picked for another. */
    val designs: ProjectStorage get() = storage

    private val textMeasurer = com.insula.gramtools.core.render.TextMeasurer(typefaces)

    /** Height a text layer needs at its width; every text command re-measures with this. */
    val measure = com.insula.gramtools.core.editing.TextHeight { textMeasurer.height(it) }
    private val openStartedAt = android.os.SystemClock.elapsedRealtime()

    private val _state = MutableStateFlow<EditorState>(EditorState.Loading)
    val state: StateFlow<EditorState> = _state.asStateFlow()

    /** A one-time message for the user, such as a recovery notice. */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    /** What the editor is busy with (copying photos, reading a song…), for the progress banner. */
    private val tracker = com.insula.gramtools.core.ui.WorkTracker()
    val work: StateFlow<com.insula.gramtools.core.ui.Work?> = tracker.current

    /** Runs [block] as work the banner shows; several files are counted, one sweeps. */
    private suspend fun <T> busy(label: String, files: Int = 0, block: suspend com.insula.gramtools.core.ui.WorkTracker.Job.() -> T): T =
        tracker.run(label, if (files > 1) files else 0, block)

    private var autosaver: Autosaver? = null

    /** Decoded photos for the canvas; survives rotation with the ViewModel. */
    val images = com.insula.gramtools.core.render.AsyncImageCache(storage.assetsDir(projectId), viewModelScope)

    /** Video frames for the canvas: exact frames while editing, the players' frames while playing. */
    val clipFrames = com.insula.gramtools.core.media.ClipFrames(storage.assetsDir(projectId), viewModelScope)

    /** Plays clips and music in step with the playhead; made when the editor screen first shows. */
    private var media: com.insula.gramtools.core.media.MediaPlayback? = null

    fun attachMedia(context: android.content.Context) {
        if (media == null) media = com.insula.gramtools.core.media.MediaPlayback(context.applicationContext, storage.assetsDir(projectId))
    }

    /** Starts clips and music with playback (frames come from their players), or pauses them. */
    private fun syncMedia(playing: Boolean, paced: Boolean = true) {
        val m = media ?: return
        val p = store?.project?.value ?: return
        if (playing) {
            clipFrames.playback = m.frames
            m.sync(p, _playhead.value, true, paced)
        } else {
            m.pause()
            clipFrames.playback = null
        }
    }

    init {
        viewModelScope.launch { open() }
    }

    private suspend fun open() {
        // Closed a moment ago: its last save finishes first, so nothing edited then is missing now.
        storage.awaitSaved(projectId)
        val (result, crashedHere) = withContext(Dispatchers.IO) {
            val crashed = sessionLock.previousSessionProjectId() == projectId
            storage.load(projectId) to crashed
        }
        when (result) {
            is LoadResult.Loaded -> {
                val store = EditorStore(result.project)
                // Edits to keyframed layers land on the keyframe at the playhead.
                store.adjust = { label, before, after ->
                    if (before.timeline.durationMs > 0L) com.insula.gramtools.core.editing.KeyframeEdits.keep(label, before, after, _playhead.value) else after
                }
                val saver = Autosaver(
                    scope = viewModelScope,
                    ioDispatcher = Dispatchers.IO,
                    onError = { e ->
                        val full = e.message?.contains("ENOSPC") == true || e.message?.contains("No space", ignoreCase = true) == true
                        _notice.value = if (full) {
                            "The phone's storage is full, so changes aren't being saved. Free some space; GramTools keeps trying."
                        } else {
                            "Changes couldn't be saved just now. GramTools will try again in a moment."
                        }
                    },
                ) { project -> saveWithThumbnail(project) }
                autosaver = saver
                withContext(Dispatchers.IO) { sessionLock.markOpen(projectId) }
                viewModelScope.launch { store.project.drop(1).collect { saver.onChanged(it) } }
                // A design with very many layers gets slow: say so once, with what helps.
                viewModelScope.launch {
                    store.project.collect { p ->
                        val count = layerCount(p)
                        if (count > MANY_LAYERS && !warnedSlow) {
                            warnedSlow = true
                            _notice.value = "This design has $count layers, so it may feel slow. Grouping layers or splitting it into several designs helps."
                        }
                    }
                }
                _state.value = EditorState.Ready(store)
                trackClips(store)
                trackSelection(store)
                trackSuggestions(store)
                trackSlideThumbs(store)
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

    // --- Editing actions (each is one undo step) ---

    private val store: com.insula.gramtools.core.editing.EditorStore?
        get() = (state.value as? EditorState.Ready)?.store

    private fun selected(): List<String> {
        val st = store ?: return emptyList()
        return st.project.value.liveSelection(st.selection.value).toList()
    }

    /** Adds a shape in the middle of the visible area, 30% of the slide width, and selects it. */
    fun addShape(type: com.insula.gramtools.core.model.ShapeType) {
        val st = store ?: return
        val p = st.project.value
        val v = _viewport.value
        val center = if (v != null && viewW > 0f) v.toArtboard(Vec2(viewW / 2f, viewH / 2f)) else Vec2(p.slideSize.width / 2f, p.slideSize.height / 2f)
        val clamped = Vec2(center.x.coerceIn(0f, p.artboardWidth.toFloat()), center.y.coerceIn(0f, p.artboardHeight.toFloat()))
        val shape = com.insula.gramtools.core.editing.Edits.newShape(type, clamped, p.slideSize.width * 0.3f, Fill.Solid(NewShapeColor))
        val what = when (type) {
            com.insula.gramtools.core.model.ShapeType.RECT -> "rectangle"
            com.insula.gramtools.core.model.ShapeType.ELLIPSE -> "ellipse"
            com.insula.gramtools.core.model.ShapeType.ARROW -> "arrow"
        }
        st.dispatch("Add $what", com.insula.gramtools.core.editing.Edits.add(shape))
        st.setSelection(setOf(shape.id))
    }

    /** Adds "Your text" in the middle of the visible area, 70% of the slide wide, and opens editing. */
    fun addText() {
        val st = store ?: return
        val p = st.project.value
        val v = _viewport.value
        val center = if (v != null && viewW > 0f) v.toArtboard(Vec2(viewW / 2f, viewH / 2f)) else Vec2(p.slideSize.width / 2f, p.slideSize.height / 2f)
        val text = com.insula.gramtools.core.editing.TextEdits.newText(
            Vec2(center.x.coerceIn(0f, p.artboardWidth.toFloat()), center.y.coerceIn(0f, p.artboardHeight.toFloat())),
            width = p.slideSize.width * 0.7f, size = p.slideSize.width * 0.08f, measure = measure,
        )
        st.dispatch("Add text", com.insula.gramtools.core.editing.Edits.add(text))
        st.setSelection(setOf(text.id))
        startTextEdit(text.id)
    }

    /** Turns the selected shape into a text box with the shape's look, then opens typing. */
    fun shapeToText() {
        val st = store ?: return
        val id = selected().singleOrNull() ?: return
        if (st.project.value.findNode(id) !is com.insula.gramtools.core.model.ShapeNode) return
        st.dispatch("Shape to text", com.insula.gramtools.core.editing.TextEdits.shapeToText(id, measure))
        startTextEdit(id)
    }

    // --- On-canvas gradient handles ---

    /** Photo whose blur controls are shown on the canvas (while the Blur panel is open). */
    private val _blurTarget = MutableStateFlow<String?>(null)
    val blurTarget: StateFlow<String?> = _blurTarget.asStateFlow()

    fun setBlurTarget(id: String?) {
        if (_blurTarget.value != id) _blurTarget.value = id
    }

    /** Layers whose pins are shown on the canvas (while the Pin panel is open). */
    private val _pinTargets = MutableStateFlow<List<String>>(emptyList())
    val pinTargets: StateFlow<List<String>> = _pinTargets.asStateFlow()

    fun setPinTargets(ids: List<String>) {
        if (_pinTargets.value != ids) _pinTargets.value = ids
    }

    /** Arrow whose drawn-path points are shown and draggable on the canvas (while the Arrow panel is open). */
    private val _arrowTarget = MutableStateFlow<String?>(null)
    val arrowTarget: StateFlow<String?> = _arrowTarget.asStateFlow()

    fun setArrowTarget(id: String?) {
        if (_arrowTarget.value != id) _arrowTarget.value = id
        if (id == null || _drawingArrow.value != id) _drawingArrow.value = null
    }

    /** Arrow whose path the next one-finger drag on the canvas draws, or null. */
    private val _drawingArrow = MutableStateFlow<String?>(null)
    val drawingArrow: StateFlow<String?> = _drawingArrow.asStateFlow()

    fun startDrawingArrow(id: String) { _drawingArrow.value = id }

    fun stopDrawingArrow() { _drawingArrow.value = null }

    private val _gradientTarget = MutableStateFlow<GradientTarget?>(null)
    /** Whose gradient the canvas handles edit (set while a fill panel is open), or null. */
    val gradientTarget: StateFlow<GradientTarget?> = _gradientTarget.asStateFlow()

    fun setGradientTarget(target: GradientTarget?) {
        if (_gradientTarget.value != target) _gradientTarget.value = target
    }

    // --- Color suggestions from the design (photos and objects) ---

    private val _suggestions = MutableStateFlow<List<Int>>(emptyList())
    /** Colors from the current design, shown first in every color picker. */
    val suggestions: StateFlow<List<Int>> = _suggestions.asStateFlow()
    private val photoPalettes = java.util.concurrent.ConcurrentHashMap<String, List<Int>>()

    /** The clips that aren't on screen yet get a frame too, once the first one has drawn. */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun trackClips(st: com.insula.gramtools.core.editing.EditorStore) {
        viewModelScope.launch {
            st.project.debounce(CLIPS_READY_MS).collect { p -> clipFrames.ready(com.insula.gramtools.core.media.clipSlots(p)) }
        }
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun trackSuggestions(st: com.insula.gramtools.core.editing.EditorStore) {
        viewModelScope.launch(Dispatchers.Default) {
            st.project.debounce(600).collect { p -> _suggestions.value = suggestionsFor(p) }
        }
    }

    private fun suggestionsFor(p: Project): List<Int> {
        fun Fill.colors(): List<Int> = when (this) {
            is Fill.Solid -> listOf(color.argb)
            is Fill.LinearGradient -> stops.map { it.color.argb }
            is Fill.RadialGradient -> stops.map { it.color.argb }
            is Fill.SweepGradient -> stops.map { it.color.argb }
            else -> emptyList()
        }
        val objects = ArrayList<Int>()
        objects += p.background.colors()
        fun walk(nodes: List<com.insula.gramtools.core.model.Node>) {
            for (n in nodes) when (n) {
                is com.insula.gramtools.core.model.ShapeNode -> { objects += n.fill.colors(); n.border?.let { objects += it.color.argb } }
                is com.insula.gramtools.core.model.TextNode -> {
                    objects += n.style.fill.colors()
                    n.style.background?.let { objects += it.color.argb }
                    n.style.stroke?.let { objects += it.color.argb }
                }
                is com.insula.gramtools.core.model.ImageNode -> n.border?.let { objects += it.color.argb }
                is com.insula.gramtools.core.model.GroupNode -> walk(n.children)
                is com.insula.gramtools.core.model.CollageNode -> { n.background?.let { objects += it.colors() }; walk(n.cells) }
            }
        }
        p.slides.forEach { slide -> slide.background?.let { objects += it.colors() } }
        walk(p.layers)
        val photos = p.assets.values.map { asset ->
            photoPalettes.getOrPut(asset.fileName) {
                val file = java.io.File(storage.assetsDir(p.id), asset.fileName)
                val sample = com.insula.gramtools.core.render.ImageDecoding.sampleSize(asset.width, asset.height, 96, 96)
                com.insula.gramtools.core.render.ImageDecoding.decode(file, sample)
                    ?.let { com.insula.gramtools.core.render.Palette.dominant(it, 5) }
                    .orEmpty()
            }
        }
        // Photos first (their colors are the hardest to match by eye), then colors already used.
        return com.insula.gramtools.core.render.Palette.merge(photos + listOf(objects))
    }

    // --- Text editing: one editing session = one undo step ---

    private val _editingText = MutableStateFlow<String?>(null)
    /** Id of the text layer whose words are being typed, or null. */
    val editingText: StateFlow<String?> = _editingText.asStateFlow()

    fun startTextEdit(id: String) {
        store?.setSelection(setOf(id))
        _editingText.value = id
    }

    fun typeText(text: String) {
        val st = store ?: return
        val id = _editingText.value ?: return
        if (!st.isInTransaction) st.beginTransaction("Edit text", id)
        st.update(com.insula.gramtools.core.editing.TextEdits.setText(id, text, measure))
    }

    /**
     * Ends a typing session. Only commits when text is actually being typed: crop mode keeps its
     * own open transaction (Done/Cancel), which must never be closed from here.
     */
    fun finishTextEdit() {
        if (_editingText.value == null) return
        val st = store
        if (st != null && st.isInTransaction) st.commit()
        _editingText.value = null
    }

    /**
     * Undo: in crop mode it cancels the crop (and leaves crop mode, so nothing is left half-open);
     * while typing, the words typed so far are one step and are undone together.
     */
    fun undo() {
        val st = store ?: return
        if (_cropTarget.value != null) {
            finishCrop(false)
            return
        }
        finishTextEdit()
        st.undo()
    }

    fun redo() {
        endModes()
        store?.redo()
    }

    /** Ends typing and crop mode (keeping what was done), before an action on the whole design. */
    fun endModes() {
        finishTextEdit()
        finishCrop(true)
    }

    fun duplicateSelection() {
        val st = store ?: return
        val ids = selected().ifEmpty { return }
        val newIds = ids.map { com.insula.gramtools.core.model.newId() }
        st.dispatch("Duplicate", com.insula.gramtools.core.editing.Edits.duplicate(ids, newIds))
        st.setSelection(newIds.toSet())
    }

    fun deleteSelection() {
        val st = store ?: return
        val ids = selected().ifEmpty { return }
        val p = st.project.value
        val one = ids.singleOrNull()
        when {
            // One of the clips or photos that play one after another: no blank moment is left where it was.
            one != null && com.insula.gramtools.core.editing.ClipRuns.inRun(p, one) -> deleteClip()
            one != null && com.insula.gramtools.core.editing.TimelineEdits.takesTurns(p, one) -> {
                val start = p.findNode(one)?.animation?.startMs ?: 0L
                st.dispatch("Delete", com.insula.gramtools.core.editing.TimelineEdits.deleteFromTurns(one))
                st.setSelection(emptySet())
                setPlayhead(start.coerceAtMost(designLength()))
            }
            else -> {
                st.dispatch("Delete", com.insula.gramtools.core.editing.Edits.delete(ids))
                st.setSelection(emptySet())
            }
        }
    }

    /** Locking or hiding also deselects, since locked and hidden objects can't be picked on the canvas. */
    fun lockSelection() {
        val st = store ?: return
        val ids = selected().ifEmpty { return }
        st.dispatch("Lock", com.insula.gramtools.core.editing.Edits.setLocked(ids, true))
        st.setSelection(emptySet())
    }

    fun hideSelection() {
        val st = store ?: return
        val ids = selected().ifEmpty { return }
        st.dispatch("Hide", com.insula.gramtools.core.editing.Edits.setHidden(ids, true))
        st.setSelection(emptySet())
    }

    // --- Photos ---

    // --- Crop mode (one transaction: Done commits, Cancel restores) ---

    private val _cropTarget = MutableStateFlow<String?>(null)
    val cropTarget: StateFlow<String?> = _cropTarget.asStateFlow()

    fun beginCrop(id: String) {
        val st = store ?: return
        if (_cropTarget.value != null || st.isInTransaction) return
        st.beginTransaction("Crop", id)
        _cropTarget.value = id
    }

    fun finishCrop(apply: Boolean) {
        val st = store ?: return
        _cropTarget.value ?: return
        if (st.isInTransaction) { if (apply) st.commit() else st.cancel() }
        _cropTarget.value = null
    }

    /** Exact crop from the panel: percent trimmed from each side, as seen in the frame. */
    fun cropTrim(left: Float, top: Float, right: Float, bottom: Float) {
        val st = store ?: return
        val id = _cropTarget.value ?: return
        val node = st.project.value.findNode(id) as? com.insula.gramtools.core.model.ImageNode ?: return
        if (!st.isInTransaction) return
        st.update(com.insula.gramtools.core.editing.Edits.replace(com.insula.gramtools.core.editing.CropMath.trimPercent(node, left, top, right, bottom)))
    }

    /** Reshapes the crop frame: null means the photo's own proportions. */
    fun cropAspect(aspect: Float?) {
        val st = store ?: return
        val id = _cropTarget.value ?: return
        val node = st.project.value.findNode(id) as? com.insula.gramtools.core.model.ImageNode ?: return
        val asset = st.project.value.assets[node.assetId] ?: return
        val r = aspect ?: (asset.width.toFloat() / asset.height)
        if (!st.isInTransaction) return
        st.update(com.insula.gramtools.core.editing.Command { p ->
            com.insula.gramtools.core.editing.ImageEdits.update(listOf(id)) { com.insula.gramtools.core.editing.CropMath.reframe(it, asset, r) }.apply(p)
        })
    }

    /** Saves this design as a template (with its photos and a thumbnail). */
    fun saveAsTemplate(templates: com.insula.gramtools.core.storage.Templates, name: String, category: String) {
        val st = store ?: return
        val project = st.project.value
        viewModelScope.launch {
            val ok = busy("Saving the template") { withContext(Dispatchers.IO) {
                runCatching {
                    val info = templates.save(project, name, category, storage.assetsDir(projectId), System.currentTimeMillis())
                    val thumb = Thumbnails.render(
                        project,
                        renderer = com.insula.gramtools.core.render.DocumentRenderer().apply { fonts = typefaces; videos = com.insula.gramtools.core.media.SyncClipFrames(storage.assetsDir(projectId)) },
                        images = SyncImageSource(storage.assetsDir(projectId)),
                    )
                    Thumbnails.write(thumb, templates.thumbnailFile(info.id))
                }.isSuccess
            } }
            _notice.value = if (ok) "Saved as template \u201c$name\u201d" else "Couldn't save the template. Check the phone has free space and try again."
        }
    }

    /** Asks the screen to open the photo picker for the selected empty photo spot. */
    private val _photoFill = kotlinx.coroutines.flow.MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    /** Fires with true when the spot also takes a video (a collage cell). */
    val photoFill: kotlinx.coroutines.flow.SharedFlow<Boolean> = _photoFill

    private val _videoFill = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Fires when an empty video spot is tapped: the screen opens the video picker. */
    val videoFill: kotlinx.coroutines.flow.SharedFlow<Unit> = _videoFill

    fun requestPhotoFill() {
        // A video spot takes a clip; a photo spot a photo.
        val st = store
        val spot = st?.let { s -> selected().singleOrNull()?.let { s.project.value.findNode(it) } } as? com.insula.gramtools.core.model.ImageNode
        val inCollage = spot != null && st.project.value.collageOf(spot.id) != null
        if (spot?.video != null) _videoFill.tryEmit(Unit) else _photoFill.tryEmit(inCollage)
    }

    /** Adds an empty video spot (a placeholder that takes a clip) in the middle of the view. */
    fun addVideoSpot() {
        val st = store ?: return
        val p = st.project.value
        val v = _viewport.value
        val center = if (v != null && viewW > 0f) v.toArtboard(Vec2(viewW / 2f, viewH / 2f)) else Vec2(p.slideSize.width / 2f, p.slideSize.height / 2f)
        val spot = com.insula.gramtools.core.editing.ImageEdits.photoSpot(
            Vec2(center.x.coerceIn(0f, p.artboardWidth.toFloat()), center.y.coerceIn(0f, p.artboardHeight.toFloat())),
            size = p.slideSize.width * 0.5f,
        ).copy(name = "Video spot", video = com.insula.gramtools.core.model.VideoClip(loop = true))
        st.dispatch("Add video spot", com.insula.gramtools.core.editing.Edits.add(spot))
        st.setSelection(setOf(spot.id))
    }

    /** Adds an empty photo spot (a placeholder) in the middle of the view. */
    fun addPhotoSpot() {
        val st = store ?: return
        val p = st.project.value
        val v = _viewport.value
        val center = if (v != null && viewW > 0f) v.toArtboard(Vec2(viewW / 2f, viewH / 2f)) else Vec2(p.slideSize.width / 2f, p.slideSize.height / 2f)
        val spot = com.insula.gramtools.core.editing.ImageEdits.photoSpot(
            Vec2(center.x.coerceIn(0f, p.artboardWidth.toFloat()), center.y.coerceIn(0f, p.artboardHeight.toFloat())),
            size = p.slideSize.width * 0.5f,
        )
        st.dispatch("Add photo spot", com.insula.gramtools.core.editing.Edits.add(spot))
        st.setSelection(setOf(spot.id))
    }

    // --- Collages ---

    /** The collage the selection is about: a selected collage, or the collage of a selected cell. */
    fun selectedCollage(): String? {
        val st = store ?: return null
        val p = st.project.value
        val id = p.liveSelection(st.selection.value).singleOrNull() ?: return null
        return if (p.findNode(id) is com.insula.gramtools.core.model.CollageNode) id else p.collageOf(id)?.id
    }

    /** Adds a collage in [layout] filling the slide in view (a little inside its edges), selects it and asks for photos. */
    fun addCollage(layout: com.insula.gramtools.core.model.CollageLayout) {
        val st = store ?: return
        endModes()
        val p = st.project.value
        val r = p.slideRect(currentSlide())
        val inset = minOf(r.width, r.height) * 0.04f
        val id = com.insula.gramtools.core.model.newId()
        st.dispatch(
            "Add collage",
            com.insula.gramtools.core.editing.CollageEdits.create(
                id, Vec2((r.left + r.right) / 2f, (r.top + r.bottom) / 2f),
                com.insula.gramtools.core.model.Size(r.width - 2 * inset, r.height - 2 * inset), layout, gap = r.width * 0.012f,
            ),
        )
        st.setSelection(setOf(id))
        requestCollageFill()
    }

    /** What the multi-photo picker is for. */
    enum class CollagePick { FILL, NEW, ACROSS_SLIDES }
    private var collagePick = CollagePick.FILL

    /** Asks the screen to open the multi-photo picker (for [purpose]). */
    private val _collageFill = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val collageFill: kotlinx.coroutines.flow.SharedFlow<Unit> = _collageFill

    fun requestCollageFill(purpose: CollagePick = CollagePick.FILL) {
        collagePick = purpose
        _collageFill.tryEmit(Unit)
    }

    /** Picked photos: fill the selected collage, or make a new collage (or a seamless one across slides) from them. */
    fun fillCollage(uris: List<android.net.Uri>, resolver: android.content.ContentResolver) {
        val st = store ?: return
        if (uris.isEmpty()) return
        val purpose = collagePick
        collagePick = CollagePick.FILL
        val target = selectedCollage()
        viewModelScope.launch {
            // Collages take photos and videos (each video plays as a clip in its cell).
            val assets = busy("Filling the collage", uris.size) { importPhotosAndVideos(uris, resolver, this) }
            if (assets.isEmpty()) return@launch
            endModes()
            when (purpose) {
                CollagePick.FILL -> target?.let { st.dispatch("Fill collage", com.insula.gramtools.core.editing.CollageEdits.fill(it, assets)) }
                CollagePick.NEW -> {
                    val p = st.project.value
                    val r = p.slideRect(currentSlide())
                    val inset = minOf(r.width, r.height) * 0.04f
                    val id = com.insula.gramtools.core.model.newId()
                    st.dispatch(
                        "Add collage",
                        com.insula.gramtools.core.editing.SmartCollage.create(
                            id, Vec2((r.left + r.right) / 2f, (r.top + r.bottom) / 2f),
                            com.insula.gramtools.core.model.Size(r.width - 2 * inset, r.height - 2 * inset), assets, gap = r.width * 0.012f,
                        ),
                    )
                    st.setSelection(setOf(id))
                }
                CollagePick.ACROSS_SLIDES -> {
                    val id = com.insula.gramtools.core.model.newId()
                    val slides = com.insula.gramtools.core.editing.SeamlessLayouts.slidesFor(assets.size)
                    st.dispatch("Add collage across slides", com.insula.gramtools.core.editing.SmartCollage.createAcross(id, currentSlide(), slides, assets))
                    st.setSelection(setOf(id))
                    zoomToSelection()
                }
            }
        }
    }

    /** A new layout for the selected collage, its photos placed where their shapes fit best. */
    fun setCollageLayout(layout: com.insula.gramtools.core.model.CollageLayout) {
        val id = selectedCollage() ?: return
        store?.dispatch("Collage layout", com.insula.gramtools.core.editing.SmartCollage.relayout(id, layout))
    }

    /** Shuffle: the next best layout for the selected collage's photos. */
    fun shuffleCollage() {
        val st = store ?: return
        val id = selectedCollage() ?: return
        val next = com.insula.gramtools.core.editing.SmartCollage.next(st.project.value, id) ?: return
        st.dispatch("Shuffle collage", com.insula.gramtools.core.editing.SmartCollage.relayout(id, next))
    }

    /** Best fit: each photo moves to the cell that suits its shape. */
    fun arrangeCollage() {
        val id = selectedCollage() ?: return
        store?.dispatch("Best fit", com.insula.gramtools.core.editing.SmartCollage.arrange(id))
    }

    /** Turns the selected collage into separate photos, and selects nothing (they are new layers). */
    fun ungroupCollage() {
        val st = store ?: return
        val id = selectedCollage() ?: return
        st.dispatch("Ungroup collage", com.insula.gramtools.core.editing.CollageEdits.ungroup(id))
        st.setSelection(emptySet())
    }

    /** Swap mode: the collage cell whose photo is waiting to trade places (the next tap picks the other). */
    private val _swapFrom = MutableStateFlow<String?>(null)
    val swapFrom: StateFlow<String?> = _swapFrom.asStateFlow()

    fun startSwap() {
        val st = store ?: return
        val cell = st.project.value.liveSelection(st.selection.value).singleOrNull()?.takeIf { st.project.value.collageOf(it) != null } ?: return
        _swapFrom.value = cell
        _cellDropTarget.value = cell
        _notice.value = "Tap the photo to swap with"
    }

    /** Ends swap mode: if [target] is another cell of the same collage, the two photos trade places. */
    fun finishSwap(target: String?) {
        val st = store ?: return
        val from = _swapFrom.value ?: return
        _swapFrom.value = null
        _cellDropTarget.value = null
        val p = st.project.value
        val c = p.collageOf(from) ?: return
        val to = target?.takeIf { it != from && c.cells.any { cell -> cell.id == it } } ?: return
        val a = c.cells.indexOfFirst { it.id == from }
        val b = c.cells.indexOfFirst { it.id == to }
        st.dispatch("Swap photos", com.insula.gramtools.core.editing.CollageEdits.swap(c.id, a, b))
        (st.project.value.findNode(c.id) as? com.insula.gramtools.core.model.CollageNode)?.cells?.getOrNull(b)?.let { st.setSelection(setOf(it.id)) }
    }

    /** Puts the selected cell's photo back to filling its cell, centered. */
    fun resetCellPhoto() {
        val st = store ?: return
        val id = st.project.value.liveSelection(st.selection.value).singleOrNull() ?: return
        st.dispatch("Reset photo", com.insula.gramtools.core.editing.CollageEdits.recenter(id))
    }

    /** From a selected cell, selects its whole collage. */
    fun selectCollage() {
        val id = selectedCollage() ?: return
        store?.setSelection(setOf(id))
    }

    /** Replaces the selected image's photo, keeping frame, mask and effects. */
    fun replaceImage(uri: android.net.Uri, resolver: android.content.ContentResolver) {
        val st = store ?: return
        val id = selected().singleOrNull() ?: return
        viewModelScope.launch {
            val asset = busy("Swapping the photo") { importPhotosAndVideos(listOf(uri), resolver, this) }.firstOrNull() ?: return@launch
            if (asset.type == com.insula.gramtools.core.model.AssetType.VIDEO) {
                st.dispatch("Add video", com.insula.gramtools.core.editing.VideoEdits.fill(id, asset))
            } else {
                st.dispatch("Replace image", com.insula.gramtools.core.editing.ImageEdits.replace(id, asset))
            }
        }
    }

    /** A collage photo being carried by a long-press drag: its cell and where the finger is (screen pixels). */
    /** A collage photo being moved or zoomed inside its frame: the rest of the photo shows faintly. */
    private val _cellAdjust = MutableStateFlow<String?>(null)
    val cellAdjust: StateFlow<String?> = _cellAdjust.asStateFlow()
    fun setCellAdjust(id: String?) { _cellAdjust.value = id }

    private val _cellDrag = MutableStateFlow<Pair<String, Vec2>?>(null)
    val cellDrag: StateFlow<Pair<String, Vec2>?> = _cellDrag.asStateFlow()
    fun setCellDrag(cell: String, at: Vec2) { _cellDrag.value = cell to at }

    /** Lets go of a carried photo: over cell [to] it moves there (trading places with any photo in it). */
    fun dropCell(from: String, to: String?) {
        _cellDrag.value = null
        _cellDropTarget.value = null
        val st = store ?: return
        if (to == null || to == from) return
        st.dispatch("Move photo to cell", com.insula.gramtools.core.editing.CollageEdits.exchange(from, to))
        // The photo travels with its own cell, so it stays selected in its new place.
        st.setSelection(setOf(from))
    }

    /** While dragging a collage photo: the cell it would swap with (drawn highlighted). */
    private val _cellDropTarget = MutableStateFlow<String?>(null)
    val cellDropTarget: StateFlow<String?> = _cellDropTarget.asStateFlow()
    fun setCellDropTarget(id: String?) { _cellDropTarget.value = id }

    /** Which background the Background panel changes: a slide's own (its index), or null for the shared one. */
    var backgroundSlide: Int? = null

    fun setBackgroundImage(uri: android.net.Uri, resolver: android.content.ContentResolver) {
        val st = store ?: return
        val slide = backgroundSlide
        viewModelScope.launch {
            val asset = busy("Setting the background") { importAssets(listOf(uri), resolver) }.firstOrNull() ?: return@launch
            if (slide != null && st.project.value.slides.size > 1) {
                st.dispatch("Background", com.insula.gramtools.core.editing.Command { p ->
                    com.insula.gramtools.core.editing.SlideEdits.setSlideBackground(slide, com.insula.gramtools.core.model.Fill.ImageFill(asset.id))
                        .apply(p.copy(assets = p.assets + (asset.id to asset)))
                })
            } else {
                st.dispatch("Background", com.insula.gramtools.core.editing.ImageEdits.setBackgroundImage(asset))
            }
        }
    }

    /** The background before a photo was used as it, so switching off brings it back (this session). */
    private var backgroundBeforePhoto: com.insula.gramtools.core.model.Fill? = null

    /** Uses the selected photo as the background (on), or brings back the previous background (off). */
    fun setPhotoBackground(on: Boolean) {
        val st = store ?: return
        val id = selected().singleOrNull() ?: return
        val p = st.project.value
        if (on) {
            if (p.background !is com.insula.gramtools.core.model.Fill.ImageFill) backgroundBeforePhoto = p.background
            st.dispatch("Background", com.insula.gramtools.core.editing.ImageEdits.useAsBackground(id))
        } else {
            val previous = backgroundBeforePhoto ?: com.insula.gramtools.core.model.Fill.Solid(com.insula.gramtools.core.model.Color.White)
            st.dispatch("Background", com.insula.gramtools.core.editing.Edits.setBackground(previous))
        }
    }

    /** Copies photos into the project; failures are skipped with a notice. */
    private suspend fun importAssets(
        uris: List<android.net.Uri>,
        resolver: android.content.ContentResolver,
        deleteAfter: java.io.File? = null,
        job: com.insula.gramtools.core.ui.WorkTracker.Job? = null,
    ): List<com.insula.gramtools.core.model.Asset> {
        val dir = storage.assetsDir(projectId)
        val results = withContext(Dispatchers.IO) {
            uris.map { uri ->
                runCatching {
                    val stored = resolver.openInputStream(uri)?.use { com.insula.gramtools.core.storage.AssetStore.import(it, dir) }
                        ?: throw java.io.IOException("Can't open photo")
                    if (stored.format == com.insula.gramtools.core.storage.ImageFormat.HEIF && android.os.Build.VERSION.SDK_INT < 28) {
                        throw com.insula.gramtools.core.storage.UnsupportedImageException("HEIC needs Android 9")
                    }
                    val info = com.insula.gramtools.core.render.ImageDecoding.probe(java.io.File(dir, stored.fileName))
                        ?: throw com.insula.gramtools.core.storage.UnsupportedImageException("Unreadable photo")
                    com.insula.gramtools.core.model.Asset(
                        id = stored.sha256, type = com.insula.gramtools.core.model.AssetType.IMAGE,
                        fileName = stored.fileName, sha256 = stored.sha256, width = info.width, height = info.height,
                    )
                }.also { job?.step() }
            }.also { deleteAfter?.delete() }
        }
        val failed = results.count { it.isFailure }
        if (failed > 0) {
            val what = if (failed == 1) "1 photo couldn't be added" else "$failed photos couldn't be added"
            _notice.value = "$what. It may be damaged or in a format GramTools can't read."
        }
        return results.mapNotNull { it.getOrNull() }
    }

    /**
     * Copies picked video clips into the project and adds each as a video layer covering the slide
     * in view, or fills the selected photo or video spot with the first. Clips over 1 GB, or that
     * can't be played, are skipped with a notice.
     */
    /** Set by [requestAddAfter]: the next picked videos play after this clip. */
    private var addAfterId: String? = null

    /** The next videos picked play right after the selected clip (Add after). */
    fun requestAddAfter() {
        addAfterId = selected().singleOrNull()
    }

    /**
     * Copies picked video clips into the project. Clips over 1 GB, or that can't be played, are
     * skipped with a notice.
     */
    private suspend fun importVideoAssets(
        uris: List<android.net.Uri>,
        resolver: android.content.ContentResolver,
        job: com.insula.gramtools.core.ui.WorkTracker.Job? = null,
    ): List<com.insula.gramtools.core.model.Asset> {
        if (uris.isEmpty()) return emptyList()
        val dir = storage.assetsDir(projectId)
        var tooBig = 0
        val assets = withContext(Dispatchers.IO) {
            uris.mapNotNull { uri ->
                runCatching {
                    val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(resolver.getType(uri)) ?: "mp4"
                    val file = resolver.openInputStream(uri)?.use { com.insula.gramtools.core.storage.AssetStore.importMedia(it, dir, ext) }
                        ?: return@runCatching null
                    val info = com.insula.gramtools.core.media.ClipProbe.probe(file)?.takeIf { it.hasVideo } ?: return@runCatching null
                    val sha = file.nameWithoutExtension
                    com.insula.gramtools.core.model.Asset(
                        id = sha, type = com.insula.gramtools.core.model.AssetType.VIDEO, fileName = file.name, sha256 = sha,
                        width = info.width, height = info.height, durationMs = info.durationMs, hasAudio = info.hasAudio,
                    )
                }.onFailure { if (it is com.insula.gramtools.core.storage.TooLargeException) tooBig++ }.also { job?.step() }.getOrNull()
            }
        }
        val failed = uris.size - assets.size
        if (failed > 0) _notice.value = when {
            tooBig > 0 -> "Clips over 1 GB can't be added (phone storage)"
            failed == 1 -> "1 video couldn't be added. It may be damaged or not a video this phone can play."
            else -> "$failed videos couldn't be added. They may be damaged or not videos this phone can play."
        }
        return assets
    }

    /** Picked photos and videos copied in: photos first, then clips (each kind keeps its order). */
    private suspend fun importPhotosAndVideos(
        uris: List<android.net.Uri>,
        resolver: android.content.ContentResolver,
        job: com.insula.gramtools.core.ui.WorkTracker.Job? = null,
    ): List<com.insula.gramtools.core.model.Asset> {
        val (videos, photos) = uris.partition { resolver.getType(it)?.startsWith("video/") == true }
        return importAssets(photos, resolver, job = job) + importVideoAssets(videos, resolver, job)
    }

    fun importVideos(uris: List<android.net.Uri>, resolver: android.content.ContentResolver) {
        val st = store ?: return
        if (uris.isEmpty()) {
            addAfterId = null
            return
        }
        viewModelScope.launch {
            val assets = busy(if (uris.size == 1) "Adding the video" else "Adding videos", uris.size) { importVideoAssets(uris, resolver, this) }
            if (assets.isEmpty()) {
                addAfterId = null
                return@launch
            }
            val p = st.project.value
            val spot = selected().singleOrNull()?.takeIf { addAfterId == null }?.let { p.findNode(it) as? com.insula.gramtools.core.model.ImageNode }
                ?.takeIf { it.placeholder || it.isVideo }
            if (spot != null) {
                // A clip on its own (not a spot or a collage cell) takes the new clip's length in its run.
                val ownClip = spot.isVideo && !spot.placeholder && p.layers.any { it.id == spot.id }
                st.dispatch(
                    if (ownClip) "Replace clip" else "Add video",
                    if (ownClip) com.insula.gramtools.core.editing.ClipRuns.replace(spot.id, assets.first())
                    else com.insula.gramtools.core.editing.VideoEdits.fill(spot.id, assets.first()),
                )
                if (ownClip) tellIfCutByLimit(st.project.value, listOf(spot.id))
                return@launch
            }
            val ids = assets.map { com.insula.gramtools.core.model.newId() }
            val label = if (assets.size == 1) "Add video" else "Add videos"
            val after = addAfterId
            addAfterId = null
            if (after != null && p.findNode(after) != null) {
                // Add after: they play right after that clip, in its frame.
                st.dispatch(label, com.insula.gramtools.core.editing.ClipRuns.addAfter(after, assets, ids))
            } else {
                // Each at its own shape, fitted to the slide, one after another after the slide's last clip.
                val slide = currentSlide().coerceIn(0, p.slides.lastIndex)
                st.dispatch(label, com.insula.gramtools.core.editing.ClipRuns.add(assets, p.slideRect(slide), ids, slide))
            }
            st.setSelection(setOf(ids.first()))
            tellIfCutByLimit(st.project.value, ids)
            // Show where the first new clip starts.
            (st.project.value.findNode(ids.first())?.animation?.startMs)?.let { seek(it) }
        }
    }

    /** Says so when the design's longest length cut off clips [ids], which were just added. */
    private fun tellIfCutByLimit(p: Project, ids: List<String>) {
        val cut = com.insula.gramtools.core.editing.ClipRuns.cutByLimit(p, ids)
        if (cut == 0) return
        _notice.value = "A design can be up to 3 minutes long, so " +
            (if (cut == 1 && ids.size == 1) "the end of the video doesn't fit." else if (cut == 1) "the end of 1 video doesn't fit." else "$cut videos don't fit whole.") +
            " Trim or speed up a clip to make room."
    }

    /**
     * Photos and videos sent here from another app (Share), added to this design like picked ones:
     * the photos as layers, the videos as clips.
     */
    fun importShared(uris: List<android.net.Uri>, resolver: android.content.ContentResolver) {
        viewModelScope.launch {
            // Another app's files have no type until asked, which can be slow.
            val (videos, photos) = withContext(Dispatchers.IO) { uris.partition { resolver.getType(it)?.startsWith("video/") == true } }
            store?.setSelection(emptySet())
            importImages(photos, resolver)
            if (videos.isNotEmpty()) importVideos(videos, resolver)
        }
    }

    /** The words to post with the design (caption and hashtags). */
    fun setCaption(text: String) {
        val st = store ?: return
        st.dispatch("Caption", com.insula.gramtools.core.editing.Command { p -> if (p.caption == text) p else p.copy(caption = text) })
    }

    /** Copies a song picked from Files into the project and puts it under the design. */
    fun importMusic(context: android.content.Context, choice: com.insula.gramtools.feature.songs.SongChoice) {
        val st = store ?: return
        val app = context.applicationContext
        viewModelScope.launch {
            val dir = storage.assetsDir(projectId)
            val asset = busy("Adding the song") { withContext(Dispatchers.IO) {
                runCatching {
                    val file = app.contentResolver.openInputStream(choice.uri)?.use { com.insula.gramtools.core.storage.AssetStore.importMedia(it, dir, com.insula.gramtools.feature.songs.songEnding(app, choice.uri)) }
                        ?: return@runCatching null
                    val info = com.insula.gramtools.core.media.ClipProbe.probe(file)?.takeIf { it.hasAudio } ?: return@runCatching null
                    val sha = file.nameWithoutExtension
                    com.insula.gramtools.core.model.Asset(
                        id = sha, type = com.insula.gramtools.core.model.AssetType.AUDIO, fileName = file.name, sha256 = sha,
                        durationMs = info.durationMs, hasAudio = true,
                    )
                }.getOrNull()
            } }
            if (asset == null) {
                _notice.value = "That file couldn't be used as music. Try an MP3, M4A or WAV song."
                return@launch
            }
            // Next: choose the part that plays (the sheet), before it goes under the design. The
            // design stops so the part can be heard on its own.
            pause()
            val name = choice.title ?: withContext(Dispatchers.IO) { com.insula.gramtools.core.media.songName(app, assetFile(asset), choice.uri) }
            _songPick.value = SongPick(asset, com.insula.gramtools.core.model.SongPart.initial(asset.durationMs, st.project.value.timeline.durationMs), name, choice.artist, new = true)
        }
    }

    /** A song whose part is being chosen, the part offered first, and what it's called. [new]: just picked, not in the design yet. */
    data class SongPick(
        val song: com.insula.gramtools.core.model.Asset, val part: com.insula.gramtools.core.model.SongPart,
        val name: String? = null, val artist: String? = null, val new: Boolean = false,
    )

    private val _songPick = MutableStateFlow<SongPick?>(null)
    val songPick: StateFlow<SongPick?> = _songPick.asStateFlow()

    /** The file of [asset] in this design's folder. */
    fun assetFile(asset: com.insula.gramtools.core.model.Asset): java.io.File = java.io.File(storage.assetsDir(projectId), asset.fileName)

    /** Opens the part picker again for the design's song (Music → Choose part). */
    fun chooseSongPart() {
        val p = store?.project?.value ?: return
        val track = p.audio.firstOrNull() ?: return
        val song = p.assets[track.assetId] ?: return
        pause()
        _songPick.value = SongPick(song, com.insula.gramtools.core.model.SongPart(track.trimStartMs, track.trimEndMs ?: song.durationMs))
    }

    /** The part was chosen: the song goes under the design (or its part changes), as one step. */
    fun useSongPart(part: com.insula.gramtools.core.model.SongPart) {
        val st = store ?: return
        val pick = _songPick.value ?: return
        _songPick.value = null
        val p = st.project.value
        val current = p.audio.firstOrNull()
        if (current != null && current.assetId == pick.song.id) {
            val pt = part.within(pick.song.durationMs)
            st.dispatch("Music part", com.insula.gramtools.core.editing.MusicEdits.change {
                it.copy(trimStartMs = pt.fromMs, trimEndMs = pt.toMs.takeIf { e -> e < pick.song.durationMs })
            })
        } else {
            st.dispatch("Music", com.insula.gramtools.core.editing.MusicEdits.setPart(pick.song, com.insula.gramtools.core.model.newId(), part))
        }
    }

    fun cancelSongPart() {
        _songPick.value = null
    }

    /** Cuts the selected video layer at the playhead into two. */
    fun splitClip() {
        val st = store ?: return
        val id = selected().singleOrNull() ?: return
        val newId = com.insula.gramtools.core.model.newId()
        val before = st.project.value
        st.dispatch("Cut clip", com.insula.gramtools.core.editing.VideoEdits.split(id, _playhead.value, newId))
        if (st.project.value === before) _notice.value = "Move the playhead inside the clip (not on a looping clip) to cut it there"
        else st.setSelection(setOf(newId))
    }

    /** Removes the selected clip; what came after it moves up, so no gap is left. */
    fun deleteClip() {
        val st = store ?: return
        val id = selected().singleOrNull() ?: return
        val start = st.project.value.findNode(id)?.animation?.startMs ?: 0L
        st.dispatch("Delete clip", com.insula.gramtools.core.editing.ClipRuns.delete(id))
        st.setSelection(emptySet())
        seek(start.coerceAtMost(st.project.value.timeline.durationMs))
    }

    /** Swaps the selected clip with the one before ([by] = -1) or after it (+1). */
    fun moveClip(by: Int) {
        val st = store ?: return
        val id = selected().singleOrNull() ?: return
        st.dispatch(if (by < 0) "Move clip earlier" else "Move clip later", com.insula.gramtools.core.editing.ClipRuns.move(id, by))
        st.project.value.findNode(id)?.animation?.startMs?.let { seek(it) }
    }

    /** Where the selected clip is in its slide's run of clips (index, count), or null when it isn't in one. */
    fun clipRunPosition(p: Project, id: String): Pair<Int, Int>? {
        if (!com.insula.gramtools.core.editing.ClipRuns.inRun(p, id)) return null
        val run = com.insula.gramtools.core.editing.ClipRuns.run(p, com.insula.gramtools.core.editing.SlideEdits.slideOf(p, id))
        val i = run.indexOfFirst { it.id == id }
        return if (i < 0) null else i to run.size
    }

    /** Uses the moment at the playhead as the design's cover. */
    fun setCover() {
        val st = store ?: return
        val t = _playhead.value
        st.dispatch("Cover", com.insula.gramtools.core.editing.Command { p -> if (p.coverMs == t) p else p.copy(coverMs = t) })
        _notice.value = "Cover set to %.1f s".format(t / 1000f)
    }

    /**
     * Copies picked photos into the project and adds them as image layers in the visible area.
     * Unsupported or unreadable files are skipped with a notice.
     */
    fun importImages(uris: List<android.net.Uri>, resolver: android.content.ContentResolver, deleteAfter: java.io.File? = null) {
        val st = store ?: return
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val assets = busy(if (uris.size == 1) "Adding the photo" else "Adding photos", uris.size) { importAssets(uris, resolver, deleteAfter, this) }
            if (assets.isNotEmpty()) {
                val ids = assets.map { com.insula.gramtools.core.model.newId() }
                st.dispatch(if (assets.size == 1) "Add image" else "Add images", com.insula.gramtools.core.editing.Edits.addImages(assets, visibleSlideArea(st.project.value), ids))
                st.setSelection(ids.toSet())
            }
        }
    }

    /** A file in the private cache for the camera to write into, shared through the FileProvider. */
    fun newCameraTarget(context: android.content.Context): Pair<java.io.File, android.net.Uri> {
        val file = java.io.File(context.cacheDir, "camera/photo-${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        return file to uri
    }

    /** The slide under the middle of the screen, clipped to what's visible. */
    private fun visibleSlideArea(p: Project): com.insula.gramtools.core.model.Rect {
        val v = _viewport.value
        if (v == null || viewW <= 0f) return p.slideRect(0)
        val center = v.toArtboard(Vec2(viewW / 2f, viewH / 2f))
        val slide = p.slideRect((center.x / p.slideSize.width).toInt().coerceIn(0, p.slides.lastIndex))
        val visible = v.visibleRegion(viewW, viewH, slide) ?: return slide
        return if (visible.width < slide.width * 0.2f || visible.height < slide.height * 0.2f) slide else visible
    }

    /** Groups the selected objects (they must share a parent) and selects the new group. */
    fun groupSelection() {
        val st = store ?: return
        val ids = selected()
        if (ids.size < 2) return
        val groupId = com.insula.gramtools.core.model.newId()
        val before = st.project.value
        st.dispatch("Group", com.insula.gramtools.core.editing.Edits.group(ids, groupId))
        if (st.project.value !== before) st.setSelection(setOf(groupId))
    }

    /** Ungroups the selected group and selects its former children. */
    fun ungroupSelection() {
        val st = store ?: return
        val group = selected().singleOrNull()?.let { st.project.value.findNode(it) } as? com.insula.gramtools.core.model.GroupNode ?: return
        st.dispatch("Ungroup", com.insula.gramtools.core.editing.Edits.ungroup(group.id))
        st.setSelection(group.children.map { it.id }.toSet())
    }

    /** One object aligns to its slide; several align to their combined bounds. */
    fun alignSelection(alignment: com.insula.gramtools.core.editing.Alignment) {
        val st = store ?: return
        val ids = selected().ifEmpty { return }
        st.dispatch("Align", com.insula.gramtools.core.editing.Edits.align(ids, alignment))
    }

    fun distributeSelection(axis: com.insula.gramtools.core.editing.Axis) {
        val st = store ?: return
        val ids = selected()
        if (ids.size < 3) return
        st.dispatch("Distribute", com.insula.gramtools.core.editing.Edits.distribute(ids, axis))
    }

    fun select(ids: Set<String>) {
        store?.setSelection(ids)
    }

    fun arrangeSelection(action: com.insula.gramtools.core.editing.Arrange) {
        val st = store ?: return
        val ids = selected().ifEmpty { return }
        st.dispatch("Arrange", com.insula.gramtools.core.editing.Edits.arrange(ids, action))
    }

    /** True while GramTools is on screen with this design open. */
    private var onScreen = true

    /**
     * The app is going out of sight: pending changes are saved now. Once they are, nothing can be
     * lost, so closing the app from there isn't taken for a crash the next time the design opens.
     */
    fun leaveScreen() {
        onScreen = false
        val saver = autosaver ?: return
        appScope.launch {
            saver.flush()
            withContext(Dispatchers.IO) { if (!onScreen && !saver.isDirty) sessionLock.markClosed() }
        }
    }

    /** The app is back in sight with this design open. */
    fun returnToScreen() {
        if (onScreen) return
        onScreen = true
        if (autosaver != null) appScope.launch(Dispatchers.IO) { sessionLock.markOpen(projectId) }
    }

    /** Saves now, then runs [then] on the main thread (e.g. opening a screen that reads the saved file). */
    fun flushThen(then: () -> Unit) {
        val saver = autosaver ?: return then()
        viewModelScope.launch {
            withContext(appScope.coroutineContext) { saver.flush() }
            then()
        }
    }

    override fun onCleared() {
        stopViewAnimation()
        recorder?.let { it.stop(); it.file.delete() }
        recorder = null
        closeCutter()
        media?.release()
        clipFrames.release()
        val saver = autosaver ?: return
        val closing = store
        val lastSave = appScope.launch {
            saver.flush()
            // Drop photos the design no longer uses, from the project file and from disk.
            closing?.project?.value?.let { last ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        val pruned = last.withUsedAssetsOnly()
                        if (pruned !== last) saveWithThumbnail(pruned)
                        storage.cleanUnusedAssetFiles(pruned)
                    }
                }
            }
            withContext(Dispatchers.IO) { sessionLock.markClosed() }
        }
        storage.finishing(projectId, lastSave)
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

    // --- Playback (Phase 6) ---

    private val _playing = MutableStateFlow(false)
    /** True while the design plays on the canvas: layers animate and editing pauses. */
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    // The moment shown survives Android closing the app in the background (saved when it stops moving).
    private val _playhead = MutableStateFlow(savedState[KEY_PLAYHEAD] ?: 0L).also { com.insula.gramtools.core.editing.geometry.GeometryTime.timeMs = it.value }
    /** The moment shown, in ms from the design's start. */
    val playhead: StateFlow<Long> = _playhead.asStateFlow()

    /** Moves the playhead; handles and touch follow it, so keyframed layers are handled where they're drawn. */
    private fun setPlayhead(ms: Long) {
        _playhead.value = ms
        com.insula.gramtools.core.editing.geometry.GeometryTime.timeMs = ms
    }

    private val _moment = MutableStateFlow(false)
    /**
     * True while the canvas shows the design at the playhead (playing, or scrubbing the Timeline)
     * instead of every layer at rest. Touching the canvas goes back to editing at rest.
     */
    val moment: StateFlow<Boolean> = _moment.asStateFlow()

    /** The design's length (0 = a still design). */
    fun designLength(): Long = store?.project?.value?.timeline?.durationMs ?: 0L

    /** Plays from the playhead (from the start once it has reached the end), looping. */
    fun play() {
        if (designLength() <= 0L) return
        endModes()
        stopAt = null
        if (_playhead.value >= designLength()) setPlayhead(0L)
        _moment.value = true
        _playing.value = true
        syncMedia(true)
    }

    /** Where a short preview (one layer's motion) stops; null = loop the whole design. */
    private var stopAt: Long? = null

    /** The moment shown before a short preview, and whether it was shown as it plays: it's shown again afterwards. */
    private var returnTo: Pair<Long, Boolean> = 0L to false

    /** Plays [fromMs]..[toMs] once (a preset just picked), then shows the design as it was again. */
    fun playRange(fromMs: Long, toMs: Long) {
        val len = designLength()
        if (len <= 0L) return
        // Several presets tried in a row: back to where it was before the first.
        if (!_playing.value || stopAt == null) returnTo = _playhead.value to _moment.value
        setPlayhead(fromMs.coerceIn(0L, len))
        stopAt = toMs.coerceIn(_playhead.value, len)
        _moment.value = true
        _playing.value = true
        syncMedia(true)
    }

    // --- Removing a photo's background ---

    /**
     * A photo whose background is being removed: how it looks now ([cut], once something was
     * tapped) beside the photo itself, both small enough for the screen.
     */
    data class Cutting(
        val nodeId: String,
        val photo: android.graphics.Bitmap? = null,
        val cut: android.graphics.Bitmap? = null,
        val taps: Int = 0,
        val lastTap: Pair<Float, Float>? = null,
        val nothingLeft: Boolean = false,
        val working: Boolean = true,
    )

    private val _cutting = MutableStateFlow<Cutting?>(null)
    val cutting: StateFlow<Cutting?> = _cutting.asStateFlow()
    private var cutter: com.insula.gramtools.core.media.PhotoCutter? = null

    /** The mask after each tap, so the last one can be taken back; with where the tap was. */
    private val cutSteps = ArrayList<Pair<com.insula.gramtools.core.model.CutMask, Pair<Float, Float>>>()

    /** The model runs one tap at a time. */
    private val cutThread = Dispatchers.Default.limitedParallelism(1)

    /** Opens the selected photo to have its background removed (from the whole photo, also when some was removed before). */
    fun beginCutout(context: android.content.Context) {
        val p = store?.project?.value ?: return
        val node = selected().singleOrNull()?.let { p.findNode(it) } as? com.insula.gramtools.core.model.ImageNode ?: return
        val asset = p.assets[node.cutFrom ?: node.assetId] ?: p.assets[node.assetId] ?: return
        if (node.isVideo || _cutting.value != null) return
        pause()
        endModes()
        cutSteps.clear()
        _cutting.value = Cutting(node.id)
        val file = assetFile(asset)
        val app = context.applicationContext
        viewModelScope.launch {
            val opened = withContext(cutThread) {
                runCatching {
                    val decoding = com.insula.gramtools.core.render.ImageDecoding
                    val info = decoding.probe(file) ?: return@runCatching null
                    val photo = decoding.decode(file, decoding.sampleSize(info.width, info.height, CUT_PREVIEW, CUT_PREVIEW, CUT_PREVIEW_PIXELS)) ?: return@runCatching null
                    com.insula.gramtools.core.media.PhotoCutter.open(app, file)?.let { it to photo }
                }.getOrNull()
            }
            val now = _cutting.value
            if (opened == null) {
                if (now != null) {
                    _cutting.value = null
                    _notice.value = "This photo couldn't be opened to remove its background. Try replacing it."
                }
                return@launch
            }
            if (now?.nodeId != node.id) {
                // Closed while it was opening.
                withContext(cutThread) { opened.first.close() }
                return@launch
            }
            cutter = opened.first
            _cutting.value = now.copy(photo = opened.second, working = false)
        }
    }

    /** Keeps (or takes away) the whole of what's at ([x], [y]), as fractions of the photo. */
    fun tapCutout(x: Float, y: Float, keep: Boolean) {
        val now = _cutting.value ?: return
        val c = cutter ?: return
        if (now.working || (!keep && cutSteps.isEmpty())) return
        _cutting.value = now.copy(working = true, lastTap = x to y)
        viewModelScope.launch {
            val step = withContext(cutThread) {
                runCatching {
                    val found = c.find(x, y)
                    val before = cutSteps.lastOrNull()?.first
                    if (before == null) found else if (keep) before.with(found) else before.without(found)
                }.getOrNull()
            }
            if (_cutting.value?.nodeId != now.nodeId) return@launch
            if (step == null) {
                _cutting.value = now
                _notice.value = "That didn't work. Tap a little to the side and try again."
                return@launch
            }
            cutSteps += step to (x to y)
            showCut()
        }
    }

    fun undoCutoutTap() {
        if (_cutting.value?.working != false || cutSteps.isEmpty()) return
        cutSteps.removeAt(cutSteps.lastIndex)
        viewModelScope.launch { showCut() }
    }

    /** Draws the photo as the last tap left it. */
    private suspend fun showCut() {
        val now = _cutting.value ?: return
        val photo = now.photo ?: return
        val last = cutSteps.lastOrNull()
        _cutting.value = now.copy(working = true)
        val picture = last?.let { withContext(cutThread) { com.insula.gramtools.core.media.PhotoCutter.cut(photo, it.first) } }
        if (_cutting.value?.nodeId != now.nodeId) return
        _cutting.value = now.copy(cut = picture, taps = cutSteps.size, lastTap = last?.second, nothingLeft = last?.first?.isEmpty == true, working = false)
    }

    fun cancelCutout() {
        _cutting.value = null
        cutSteps.clear()
        closeCutter()
    }

    private fun closeCutter() {
        val c = cutter ?: return
        cutter = null
        // After whatever it's doing now, and also while the editor is closing.
        appScope.launch(cutThread) { c.close() }
    }

    /** Puts the photo without its background on the design. The whole photo is kept, for Put background back. */
    fun finishCutout() {
        val st = store ?: return
        val now = _cutting.value ?: return
        val c = cutter ?: return
        val mask = cutSteps.lastOrNull()?.first ?: return
        if (now.working) return
        _cutting.value = now.copy(working = true)
        viewModelScope.launch {
            val dir = storage.assetsDir(projectId)
            val asset = withContext(cutThread) {
                runCatching {
                    val tmp = java.io.File.createTempFile("cut", ".tmp", dir)
                    try {
                        if (!c.save(mask, tmp)) return@runCatching null
                        val stored = tmp.inputStream().use { com.insula.gramtools.core.storage.AssetStore.import(it, dir) }
                        val info = com.insula.gramtools.core.render.ImageDecoding.probe(java.io.File(dir, stored.fileName)) ?: return@runCatching null
                        com.insula.gramtools.core.model.Asset(
                            id = stored.sha256, type = com.insula.gramtools.core.model.AssetType.IMAGE,
                            fileName = stored.fileName, sha256 = stored.sha256, width = info.width, height = info.height,
                        )
                    } finally {
                        tmp.delete()
                    }
                }.getOrNull()
            }
            if (_cutting.value == null) return@launch // cancelled while it was saving
            cancelCutout()
            if (asset == null) _notice.value = "The photo couldn't be saved without its background. Check the phone has free space and try again."
            else st.dispatch("Remove background", com.insula.gramtools.core.editing.CutoutEdits.remove(now.nodeId, asset))
        }
    }

    /** The selected photo with its background again. */
    fun putBackgroundBack() {
        val id = selected().singleOrNull() ?: return
        store?.dispatch("Put background back", com.insula.gramtools.core.editing.CutoutEdits.putBack(id))
    }

    // --- Voice recording ---

    /** A recording being made: where on the design it starts, how long it is so far, and how loud it is now (0..1). */
    data class Recording(val fromMs: Long, val forMs: Long, val level: Float)

    private val _recording = MutableStateFlow<Recording?>(null)
    val recording: StateFlow<Recording?> = _recording.asStateFlow()
    private var recorder: com.insula.gramtools.core.media.VoiceRecorder? = null

    /** The voice recording picked on the timeline or in the Voice panel. */
    private val _pickedVoice = MutableStateFlow<String?>(null)
    val pickedVoice: StateFlow<String?> = _pickedVoice.asStateFlow()

    fun pickVoice(id: String?) {
        _pickedVoice.value = id
    }

    /** The subtitle line picked on the timeline or in the Subtitles panel. */
    private val _pickedLine = MutableStateFlow<String?>(null)
    val pickedLine: StateFlow<String?> = _pickedLine.asStateFlow()

    fun pickLine(id: String?) {
        _pickedLine.value = id
    }

    /**
     * Setting when subtitles show by tapping along: the design plays, and each tap starts the next
     * line. [starts] are the taps so far, the first for line [first].
     */
    data class Tapping(val first: Int, val starts: List<Long>)

    private val _tapping = MutableStateFlow<Tapping?>(null)
    val tapping: StateFlow<Tapping?> = _tapping.asStateFlow()

    /** Plays from just before line [first], waiting for taps. */
    fun startTapping(first: Int) {
        val line = store?.project?.value?.subtitles?.lines?.getOrNull(first) ?: return
        endModes()
        pause()
        setPlayhead(if (first == 0) 0L else (line.startMs - TAP_LEAD_MS).coerceAtLeast(0L))
        stopAt = null
        _tapping.value = Tapping(first, emptyList())
        _moment.value = true
        _playing.value = true
        syncMedia(true)
    }

    /** The next line starts now. After the last one it's done. */
    fun tapLine() {
        val t = _tapping.value ?: return
        val count = store?.project?.value?.subtitles?.lines?.size ?: return
        val next = t.copy(starts = t.starts + _playhead.value)
        _tapping.value = next
        if (next.first + next.starts.size >= count) pause()
    }

    /** Does [command] to the layer at the playhead, or says that the playhead has to be over it: a tap that does nothing says why. */
    fun atPlayhead(label: String, command: com.insula.gramtools.core.editing.Command, otherwise: String = "Move the playhead inside the layer to cut it there") {
        val st = store ?: return
        val before = st.project.value
        st.dispatch(label, command)
        if (st.project.value === before) _notice.value = if (designLength() <= 0L) "Give the design a length first: it doesn't move yet" else otherwise
    }

    /** Stops without changing any times. */
    fun cancelTapping() {
        _tapping.value = null
        pause()
    }

    private fun keepTaps() {
        val t = _tapping.value ?: return
        _tapping.value = null
        if (t.starts.isNotEmpty()) store?.dispatch("Subtitle times", com.insula.gramtools.core.editing.SubtitleEdits.tapped(t.first, t.starts))
    }

    /** Looks for the song's beat and marks it on the timeline. */
    fun findBeats() {
        val st = store ?: return
        val track = st.project.value.audio.firstOrNull() ?: return
        val song = st.project.value.assets[track.assetId] ?: return
        pause()
        viewModelScope.launch {
            val beats = busy("Listening for the beat") { withContext(Dispatchers.IO) { com.insula.gramtools.core.media.SongSounds.read(java.io.File(storage.assetsDir(projectId), song.fileName))?.beats } }
            // Another song may have been picked meanwhile.
            if (st.project.value.audio.firstOrNull()?.assetId != song.id) return@launch
            when {
                beats == null -> _notice.value = "This phone can't read that song's sound, so its beat can't be found."
                beats.isEmpty() -> _notice.value = "No steady beat was found in this song."
                else -> st.dispatch("Find the beat", com.insula.gramtools.core.editing.MusicEdits.setBeats(beats))
            }
        }
    }

    /** Moves every change of photo or clip to the nearest beat. */
    fun cutToBeats() {
        val st = store ?: return
        pause()
        val before = st.project.value
        if (com.insula.gramtools.core.editing.MusicEdits.cuts(before).isEmpty()) {
            _notice.value = "There are no changes of photo or clip to move yet."
            return
        }
        st.dispatch("Cut on the beat", com.insula.gramtools.core.editing.MusicEdits.cutToBeats)
        if (st.project.value == before) _notice.value = "Every cut is already as near a beat as it can be."
    }

    /**
     * Records the microphone from the playhead on, with the design playing along without sound (the
     * screen has the permission by now). Pausing in any way ends it and keeps the recording.
     */
    fun startRecording(context: android.content.Context) {
        if (store == null || recorder != null) return
        endModes()
        pause()
        val len = designLength()
        val from = if (_playhead.value >= len) 0L else _playhead.value
        val r = com.insula.gramtools.core.media.VoiceRecorder(context.applicationContext, java.io.File(context.cacheDir, "voice/recording-${System.currentTimeMillis()}.m4a"))
        if (!r.start()) {
            _notice.value = "The microphone can't be used right now. Close any app or call that's using it and try again."
            return
        }
        recorder = r
        _recording.value = Recording(from, 0L, 0f)
        val startedAt = android.os.SystemClock.elapsedRealtime()
        if (len > 0L) {
            media?.muted = true
            setPlayhead(from)
            stopAt = null
            _moment.value = true
            _playing.value = true
            syncMedia(true, paced = false)
        }
        viewModelScope.launch {
            while (recorder === r) {
                val ms = android.os.SystemClock.elapsedRealtime() - startedAt
                _recording.value = Recording(from, ms, r.level())
                if (from + ms >= com.insula.gramtools.core.editing.AnimationEdits.MAX_LENGTH_MS) stopRecording()
                delay(80)
            }
        }
    }

    /** Ends the recording and puts it on the design where it was started. */
    fun stopRecording() {
        if (recorder != null) pause()
    }

    private fun keepRecording() {
        val r = recorder ?: return
        val from = _recording.value?.fromMs ?: 0L
        recorder = null
        _recording.value = null
        media?.muted = false
        val ok = r.stop()
        val st = store ?: return
        viewModelScope.launch {
            val asset = if (!ok) null else busy("Keeping the recording") { withContext(Dispatchers.IO) {
                runCatching {
                    val file = r.file.inputStream().use { com.insula.gramtools.core.storage.AssetStore.importMedia(it, storage.assetsDir(projectId), "m4a") }
                    val info = com.insula.gramtools.core.media.ClipProbe.probe(file)?.takeIf { it.hasAudio && it.durationMs >= MIN_RECORDING_MS } ?: return@runCatching null
                    com.insula.gramtools.core.model.Asset(
                        id = file.nameWithoutExtension, type = com.insula.gramtools.core.model.AssetType.AUDIO, fileName = file.name,
                        sha256 = file.nameWithoutExtension, durationMs = info.durationMs, hasAudio = true,
                    )
                }.getOrNull()
            } }
            r.file.delete()
            if (asset == null) {
                _notice.value = "Nothing was recorded. Tap Record, speak, then tap Stop."
                return@launch
            }
            val id = com.insula.gramtools.core.model.newId()
            st.dispatch("Voice recording", com.insula.gramtools.core.editing.VoiceEdits.add(id, asset, from))
            _pickedVoice.value = id
            seek(from)
        }
    }

    fun pause() {
        keepRecording()
        keepTaps()
        _playing.value = false
        syncMedia(false)
        savedState[KEY_PLAYHEAD] = _playhead.value
    }

    fun togglePlay() = if (_playing.value) pause() else play()

    /** Moves the playback on by a display frame that took [frameMs], at the pace of the sound, looping at the end. */
    fun advance(frameMs: Long) {
        val len = designLength()
        if (!_playing.value || len <= 0L) return
        if (recorder != null) {
            // Recording runs on past the end: the design waits on its last moment instead of starting over.
            // It keeps real time, as the recording does.
            setPlayhead((_playhead.value + frameMs).coerceAtMost(len))
            syncMedia(true, paced = false)
            return
        }
        val ms = media?.step(frameMs) ?: frameMs
        if (_tapping.value != null && _playhead.value + ms >= len) {
            // The end came before the last line: what was tapped is kept.
            pause()
            return
        }
        val end = stopAt
        if (end != null && _playhead.value + ms >= end) {
            stopAt = null
            _playing.value = false
            _moment.value = returnTo.second
            setPlayhead(returnTo.first.coerceIn(0L, len))
            syncMedia(false)
            savedState[KEY_PLAYHEAD] = _playhead.value
            return
        }
        setPlayhead((_playhead.value + ms) % (len + 1))
        syncMedia(true)
    }

    fun seek(ms: Long) {
        setPlayhead(ms.coerceIn(0L, designLength().coerceAtLeast(0L)))
        savedState[KEY_PLAYHEAD] = _playhead.value
        if (designLength() > 0L) _moment.value = true
    }

    /** Back to editing with every layer at rest. */
    fun leaveMoment() {
        pause()
        _moment.value = false
    }

    /** True while a finger is on the canvas; the renderer then skips expensive effect work. */
    private val _interacting = MutableStateFlow(false)
    val interacting: StateFlow<Boolean> = _interacting.asStateFlow()

    fun setInteracting(value: Boolean) {
        // Touching the canvas stops playback, back to editing at rest.
        if (value) leaveMoment()
        PerfProbe.active = value
        if (_interacting.value != value) _interacting.value = value
        if (!value) _viewGesture.value = 0
    }

    /**
     * The id of the current pan/zoom gesture (moving the view, not an object), or 0. Only then may
     * the canvas show a still picture of the design instead of drawing it live. A new id per
     * gesture, so a picture taken during one pan is never shown during a later object drag.
     */
    private val _viewGesture = MutableStateFlow(0)
    val viewGesture: StateFlow<Int> = _viewGesture.asStateFlow()
    private var viewGestures = 0

    fun beginViewGesture() {
        if (_viewGesture.value == 0) _viewGesture.value = ++viewGestures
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
        if (oldW > 0f && (oldW != width || oldH != height)) resized()
        when {
            v == null || fitted -> fit(animate = false)
            oldW > 0f -> {
                // Keep the artboard point that was at the old center at the new center.
                val center = v.toArtboard(Vec2(oldW / 2f, oldH / 2f))
                setViewport(v.copy(panX = width / 2f - center.x * v.zoom, panY = height / 2f - center.y * v.zoom), fitted = false)
            }
        }
    }

    /**
     * True while the canvas is changing size (a panel, the slides or the Timeline gliding in or
     * out). It then slides and scales a still picture of the design, as in a pinch, instead of
     * drawing the whole design again at a new size on every frame, and draws it sharp at the end.
     */
    private val _resizing = MutableStateFlow(false)
    val resizing: StateFlow<Boolean> = _resizing.asStateFlow()
    private var resizeEnds: kotlinx.coroutines.Job? = null

    private fun resized() {
        // While it plays, the design keeps moving instead.
        if (_playing.value || _interacting.value && !_resizing.value) return
        beginViewGesture()
        _resizing.value = true
        resizeEnds?.cancel()
        resizeEnds = viewModelScope.launch {
            kotlinx.coroutines.delay(RESIZE_ENDS_MS)
            _resizing.value = false
            if (!_interacting.value) _viewGesture.value = 0
        }
    }

    /** The slide under the middle of the view. */
    fun slideAtCenter(v: Viewport?): Int {
        val p = currentProject() ?: return 0
        if (v == null || viewW <= 0f) return 0
        val x = v.toArtboard(Vec2(viewW / 2f, viewH / 2f)).x
        return (x / p.slideSize.width).toInt().coerceIn(0, p.slides.lastIndex)
    }

    /** Fits one slide to the screen (carousel navigation). */
    fun fitSlide(index: Int) {
        val p = currentProject() ?: return
        if (viewW <= 0f) return
        animateViewport(Viewport.fitRect(p.slideRect(index.coerceIn(0, p.slides.lastIndex)), viewW, viewH, fitMargin), fitted = false)
    }

    fun nextSlide() = fitSlide(slideAtCenter(_viewport.value) + 1)
    fun previousSlide() = fitSlide(slideAtCenter(_viewport.value) - 1)

    // --- Carousel Studio: slides (each action is one undo step) ---

    /** The slide in the middle of the view now. */
    fun currentSlide(): Int = slideAtCenter(_viewport.value)

    private fun slideAction(label: String, command: com.insula.gramtools.core.editing.Command, thenShow: Int?) {
        val st = store ?: return
        endModes()
        st.dispatch(label, command)
        // Layers on removed slides vanish; drop them from the selection.
        st.setSelection(st.project.value.liveSelection(st.selection.value))
        thenShow?.let { fitSlide(it) }
    }

    fun addBlankSlide(at: Int) = slideAction("Add slide", com.insula.gramtools.core.editing.SlideEdits.insert(at), at)
    fun duplicateSlide(index: Int) = slideAction("Duplicate slide", com.insula.gramtools.core.editing.SlideEdits.duplicate(index), index + 1)
    fun deleteSlide(index: Int) = slideAction("Delete slide", com.insula.gramtools.core.editing.SlideEdits.delete(index), (index - 1).coerceAtLeast(0))
    fun moveSlide(from: Int, to: Int) = slideAction("Move slide", com.insula.gramtools.core.editing.SlideEdits.move(from, to), to)

    /**
     * Adds a slide at [at] made from slide [index] of [design] (a template, already in the active
     * brand), copying the photos it uses from [assetsFrom].
     */
    fun addSlideFrom(design: Project, index: Int, at: Int, assetsFrom: java.io.File?) {
        val p = currentProject() ?: return
        viewModelScope.launch {
            val measured = com.insula.gramtools.core.editing.TextEdits.remeasureAll(design, measure)
            val layers = com.insula.gramtools.core.editing.SlideEdits.layersOfSlide(measured, index, p.slideSize)
            val background = design.slides.getOrNull(index)?.background ?: design.background.takeIf { it != p.background }
            val slide = com.insula.gramtools.core.model.Slide(com.insula.gramtools.core.model.newId(), background)
            // Its photos, the one behind it, and the whole ones of photos with their background removed.
            val assets = com.insula.gramtools.core.editing.SlideEdits.assetsOf(design, slide, layers)
            val ok = busy("Adding the slide") { withContext(Dispatchers.IO) {
                runCatching {
                    val target = storage.assetsDir(projectId).apply { mkdirs() }
                    assets.values.forEach { a ->
                        val from = assetsFrom?.let { java.io.File(it, a.fileName) }
                        val to = java.io.File(target, a.fileName)
                        // One that's here already is the same file: its name is its contents'.
                        if (from != null && from.isFile && to.length() != from.length()) com.insula.gramtools.core.storage.AssetStore.copyWhole(from, to)
                    }
                }.isSuccess
            } }
            if (!ok) {
                _notice.value = "Couldn't add the slide. Check the phone has free space and try again."
                return@launch
            }
            slideAction("Add slide", com.insula.gramtools.core.editing.SlideEdits.insertWith(at, slide, layers, assets), at)
        }
    }

    fun setSlideBackground(index: Int, fill: com.insula.gramtools.core.model.Fill?) {
        store?.dispatch("Slide background", com.insula.gramtools.core.editing.SlideEdits.setSlideBackground(index, fill))
    }

    /** What Copy holds: top-level layers and the slide they were copied from. */
    private var clipboard: Pair<List<com.insula.gramtools.core.model.Node>, Int>? = null
    private val _canPaste = MutableStateFlow(false)
    val canPaste: StateFlow<Boolean> = _canPaste.asStateFlow()

    /** The selected layers' top-level layers (a child inside a group copies or moves its whole group). */
    private fun selectedTopLevel(p: Project): List<String> {
        val st = store ?: return emptyList()
        return p.liveSelection(st.selection.value).mapNotNull { p.pathTo(it)?.firstOrNull()?.id }.distinct()
            .sortedBy { id -> p.layers.indexOfFirst { it.id == id } }
    }

    fun copySelection() {
        val p = currentProject() ?: return
        val ids = selectedTopLevel(p).ifEmpty { return }
        val nodes = ids.mapNotNull { id -> p.layers.firstOrNull { it.id == id } }
        clipboard = nodes to com.insula.gramtools.core.editing.SlideEdits.slideOf(p, ids.first())
        _canPaste.value = true
    }

    /** Pastes what was copied onto the slide in view, at the same place on it, and selects it. */
    fun paste() {
        val st = store ?: return
        val (nodes, from) = clipboard ?: return
        endModes()
        val newIds = nodes.map { com.insula.gramtools.core.model.newId() }
        st.dispatch("Paste", com.insula.gramtools.core.editing.SlideEdits.paste(nodes, from, currentSlide(), newIds))
        st.setSelection(newIds.toSet())
    }

    /** Sends the selection to slide [target] (same place on it), and shows that slide. */
    fun moveSelectionToSlide(target: Int) {
        val st = store ?: return
        val ids = selectedTopLevel(st.project.value).ifEmpty { return }
        endModes()
        st.dispatch("Move to slide", com.insula.gramtools.core.editing.SlideEdits.moveToSlide(ids, target))
        fitSlide(target)
    }

    // --- Smart colors ---

    /**
     * The colors of slide [slide], most visible first: its background, then shapes (largest
     * first), text, borders and collage backgrounds on it, then colors from its photos.
     */
    fun slideTheme(p: Project, slide: Int): List<com.insula.gramtools.core.model.Color> {
        val r = p.slideRect(slide.coerceIn(0, p.slides.lastIndex))
        val out = ArrayList<com.insula.gramtools.core.model.Color>()
        com.insula.gramtools.core.editing.ColorTheory.average(p.slides[slide.coerceIn(0, p.slides.lastIndex)].background ?: p.background)?.let { out += it }
        val onSlide = p.layers.filter { n -> p.artboardBounds(n.id)?.let { b -> b.right > r.left && b.left < r.right } ?: false }
        val shapes = onSlide.filterIsInstance<com.insula.gramtools.core.model.ShapeNode>().sortedByDescending { it.size.width * it.size.height }
        shapes.forEach { s -> com.insula.gramtools.core.editing.ColorTheory.average(s.fill)?.let { out += it } }
        onSlide.forEach { n ->
            when (n) {
                is com.insula.gramtools.core.model.TextNode -> {
                    com.insula.gramtools.core.editing.ColorTheory.average(n.style.fill)?.let { out += it }
                    n.style.background?.let { out += it.color }
                }
                is com.insula.gramtools.core.model.ShapeNode -> n.border?.let { out += it.color }
                is com.insula.gramtools.core.model.CollageNode -> n.background?.let { bg -> com.insula.gramtools.core.editing.ColorTheory.average(bg)?.let { out += it } }
                else -> Unit
            }
        }
        // Photos: their main colors (worked out in the background for color suggestions).
        val photos = onSlide.flatMap { n ->
            when (n) {
                is com.insula.gramtools.core.model.ImageNode -> listOf(n)
                is com.insula.gramtools.core.model.CollageNode -> n.cells
                else -> emptyList()
            }
        }
        photos.mapNotNull { p.assets[it.assetId] }.forEach { a ->
            photoPalettes[a.fileName]?.take(3)?.forEach { out += com.insula.gramtools.core.model.Color(it or 0xFF000000.toInt()) }
        }
        return out
    }

    /**
     * Color suggestions for [purpose] on the selection: from the theme of its slide, fitted to what
     * the layer sits on (readable text, boxes that keep text readable, shadows from the theme hue).
     */
    fun smartColors(p: Project, ids: List<String>, purpose: com.insula.gramtools.core.editing.ColorTheory.Purpose): List<Int> {
        val id = ids.singleOrNull()
        val slide = id?.let { com.insula.gramtools.core.editing.SlideEdits.slideOf(p, it) } ?: currentSlide()
        val theme = slideTheme(p, slide)
        val node = id?.let { p.findNode(it) }
        val slideBack = com.insula.gramtools.core.editing.Legibility.slideBackground(p, p.slideRect(slide.coerceIn(0, p.slides.lastIndex)).let { (it.left + it.right) / 2f })
        val behind = when {
            purpose == com.insula.gramtools.core.editing.ColorTheory.Purpose.BACKGROUND -> slideBack
            purpose == com.insula.gramtools.core.editing.ColorTheory.Purpose.TEXT && node is com.insula.gramtools.core.model.TextNode ->
                com.insula.gramtools.core.editing.Legibility.textBackdrop(p, node)
            id != null -> com.insula.gramtools.core.editing.Legibility.behind(p, id)
            else -> null
        } ?: slideBack ?: com.insula.gramtools.core.model.Color.White
        val own = when (node) {
            is com.insula.gramtools.core.model.TextNode -> com.insula.gramtools.core.editing.ColorTheory.average(node.style.fill)
            is com.insula.gramtools.core.model.ShapeNode -> com.insula.gramtools.core.editing.ColorTheory.average(node.fill)
            else -> null
        }
        return com.insula.gramtools.core.editing.ColorTheory.suggest(theme, behind, purpose, own).map { it.argb }
    }

    /** What a text style should be fitted to: what the selected text sits on, and its slide's colors. */
    fun styleContext(p: Project, id: String): Pair<com.insula.gramtools.core.model.Color, List<com.insula.gramtools.core.model.Color>> {
        val slide = com.insula.gramtools.core.editing.SlideEdits.slideOf(p, id)
        val behind = com.insula.gramtools.core.editing.Legibility.behind(p, id)
            ?: com.insula.gramtools.core.editing.Legibility.slideBackground(p, p.slideRect(slide).let { (it.left + it.right) / 2f })
            ?: com.insula.gramtools.core.model.Color.White
        return behind to slideTheme(p, slide)
    }

    /** Small pictures of every slide for the slide strip, redrawn in the background shortly after changes. */
    private val _slideThumbs = MutableStateFlow<List<android.graphics.Bitmap?>>(emptyList())
    val slideThumbs: StateFlow<List<android.graphics.Bitmap?>> = _slideThumbs.asStateFlow()
    private val stripImages by lazy { SyncImageSource(storage.assetsDir(projectId)) }
    private val stripRenderer by lazy { com.insula.gramtools.core.render.DocumentRenderer().apply { fonts = typefaces; images = stripImages; videos = com.insula.gramtools.core.media.SyncClipFrames(storage.assetsDir(projectId)) } }
    /** What each drawn thumbnail showed (slide and the layers over it), so unchanged slides aren't redrawn. */
    private var stripKeys: List<Any?> = emptyList()

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    private fun trackSlideThumbs(st: com.insula.gramtools.core.editing.EditorStore) {
        viewModelScope.launch(Dispatchers.Default) {
            st.project.debounce(300).collect { p ->
                if (p.slides.size < 2 && p.kind != com.insula.gramtools.core.model.ProjectKind.CAROUSEL) {
                    _slideThumbs.value = emptyList()
                    return@collect
                }
                val w = p.slideSize.width.toFloat()
                val keys = p.slides.indices.map { i ->
                    // Layers reaching onto slide i (by their bounds), compared by identity: unchanged layers are shared.
                    val over = p.layers.filter { n ->
                        val b = p.artboardBounds(n.id) ?: return@filter false
                        b.right > i * w && b.left < (i + 1) * w
                    }
                    listOf(p.slides[i].background, p.background, p.slideSize, over)
                }
                val old = _slideThumbs.value
                val thumbs = p.slides.indices.map { i ->
                    val reuse = stripKeys.indexOfFirst { it == keys[i] }
                    if (reuse >= 0 && reuse < old.size && old[reuse] != null) old[reuse]
                    else runCatching { drawSlide(p, i) }.getOrNull()
                }
                stripKeys = keys
                _slideThumbs.value = thumbs
            }
        }
    }

    private fun drawSlide(p: Project, index: Int): android.graphics.Bitmap {
        val r = p.slideRect(index)
        val scale = STRIP_THUMB_PX / r.height
        val bmp = androidx.core.graphics.createBitmap((r.width * scale).toInt().coerceAtLeast(1), STRIP_THUMB_PX.toInt())
        val c = android.graphics.Canvas(bmp)
        c.scale(scale, scale)
        stripRenderer.render(c, p, r, pixelScale = scale)
        return bmp
    }

    /** Zooms to the selected objects, with room around them. */
    fun zoomToSelection() {
        val st = store ?: return
        val p = st.project.value
        val b = p.artboardBounds(p.liveSelection(st.selection.value)) ?: return
        if (viewW <= 0f) return
        val pad = maxOf(b.width, b.height) * 0.15f
        animateViewport(Viewport.fitRect(com.insula.gramtools.core.model.Rect(b.left - pad, b.top - pad, b.right + pad, b.bottom + pad), viewW, viewH, fitMargin), fitted = false)
    }

    /** Fits the whole design; [animate] glides there (buttons), otherwise jumps (screen size changes). */
    fun fit(animate: Boolean = true) {
        val p = currentProject() ?: return
        if (viewW <= 0f) return
        val target = Viewport.fit(p.artboardWidth.toFloat(), p.artboardHeight.toFloat(), viewW, viewH, fitMargin)
        if (animate && _viewport.value != null) animateViewport(target, fitted = true) else setViewport(target, fitted = true)
    }

    /** Double-tap on empty canvas: fitted ↔ 100% around the tapped point. */
    fun toggleFitAndActualSize(focus: Vec2) {
        val v = _viewport.value ?: return
        if (fitted) animateViewport(Viewport.actualSize(v, focus), fitted = false) else fit()
    }

    fun actualSize() {
        val v = _viewport.value ?: return
        animateViewport(Viewport.actualSize(v, Vec2(viewW / 2f, viewH / 2f)), fitted = false)
    }

    fun transformViewport(centroid: Vec2, panX: Float, panY: Float, zoom: Float) {
        stopViewAnimation()
        val v = _viewport.value ?: return
        setViewport(v.panBy(panX, panY).zoomAround(centroid, zoom), fitted = false)
    }

    fun panViewport(dx: Float, dy: Float) {
        stopViewAnimation()
        val v = _viewport.value ?: return
        setViewport(v.panBy(dx, dy), fitted = false)
    }

    private var viewAnimation: android.animation.ValueAnimator? = null

    /**
     * Glides the view to [target] (fit, zoom to selection, next/previous slide, 100%): the point in
     * the middle of the screen travels smoothly while the zoom changes evenly. While it moves, the
     * canvas slides a still picture of the design (like a pinch), then draws it sharp at the end.
     */
    private fun animateViewport(target: Viewport, fitted: Boolean) {
        stopViewAnimation()
        val from = _viewport.value
        if (from == null || viewW <= 0f || from == target) { setViewport(target, fitted); return }
        val cx = viewW / 2f
        val cy = viewH / 2f
        val a = from.toArtboard(Vec2(cx, cy))
        val b = target.toArtboard(Vec2(cx, cy))
        val logFrom = kotlin.math.ln(from.zoom)
        val logTo = kotlin.math.ln(target.zoom)
        _interacting.value = true
        beginViewGesture()
        viewAnimation = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 340
            interpolator = android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)
            addUpdateListener { anim ->
                val t = anim.animatedValue as Float
                val zoom = kotlin.math.exp(logFrom + (logTo - logFrom) * t)
                val mx = a.x + (b.x - a.x) * t
                val my = a.y + (b.y - a.y) * t
                _viewport.value = Viewport(zoom, cx - mx * zoom, cy - my * zoom)
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (viewAnimation === animation) viewAnimation = null
                    if (cancelled) return // a finger took over: the gesture owns the view now
                    setViewport(target, fitted)
                    _interacting.value = false
                    _viewGesture.value = 0
                }
            })
            start()
        }
        this.fitted = fitted
    }

    private fun stopViewAnimation() {
        viewAnimation?.cancel()
        viewAnimation = null
    }

    private fun setViewport(v: Viewport, fitted: Boolean) {
        _viewport.value = v
        this.fitted = fitted
        savedState[KEY_VIEWPORT] = floatArrayOf(v.zoom, v.panX, v.panY)
        savedState[KEY_FITTED] = fitted
    }

    /** The design in each other format (as Resize would make it) and what's worth a look there, filled in as each is ready. */
    /** The slow-design warning is given once per visit. */
    private var warnedSlow = false

    private fun layerCount(p: Project): Int {
        fun count(n: com.insula.gramtools.core.model.Node): Int = 1 + when (n) {
            is com.insula.gramtools.core.model.GroupNode -> n.children.sumOf(::count)
            is com.insula.gramtools.core.model.CollageNode -> n.cells.size
            else -> 0
        }
        return p.layers.sumOf(::count)
    }

    private val _resizePreviews = MutableStateFlow<Map<com.insula.gramtools.core.model.CanvasFormat, ResizePreview>>(emptyMap())
    val resizePreviews: StateFlow<Map<com.insula.gramtools.core.model.CanvasFormat, ResizePreview>> = _resizePreviews.asStateFlow()
    private var resizeJob: kotlinx.coroutines.Job? = null

    /** The format the design is in now (null for a custom size). */
    fun currentFormat(): com.insula.gramtools.core.model.CanvasFormat? = currentProject()?.let { com.insula.gramtools.core.editing.Resize.formatOf(it) }

    /** Slides in the design. */
    fun slideCount(): Int = currentProject()?.slides?.size ?: 1

    /** Works out a preview of the design in every other format, in the background. */
    fun prepareResize() {
        val p = currentProject() ?: return
        resizeJob?.cancel()
        _resizePreviews.value = emptyMap()
        resizeJob = viewModelScope.launch {
            val measure = backgroundMeasure()
            val renderer = com.insula.gramtools.core.render.DocumentRenderer().apply {
                fonts = typefaces
                videos = com.insula.gramtools.core.media.SyncClipFrames(storage.assetsDir(projectId))
            }
            for (f in com.insula.gramtools.core.model.CanvasFormat.entries) {
                if (com.insula.gramtools.core.editing.Resize.formatOf(p) == f) continue
                val preview = withContext(Dispatchers.Default) {
                    runCatching {
                        val r = com.insula.gramtools.core.editing.Resize.to(p, f, measure)
                        val image = Thumbnails.render(r.project, renderer = renderer, widthPx = RESIZE_PREVIEW_PX, images = SyncImageSource(storage.assetsDir(projectId)))
                        ResizePreview(image, resizeNotes(r))
                    }.getOrNull()
                    // No picture (it couldn't be drawn): the card says so instead of loading for ever.
                } ?: ResizePreview(null, emptyList())
                _resizePreviews.value = _resizePreviews.value + (f to preview)
            }
        }
    }

    /** Stops working out previews (the sheet closed). */
    fun cancelResize() {
        resizeJob?.cancel()
        _resizePreviews.value = emptyMap()
    }

    /**
     * New designs from this one in [formats], saved next to it on Home with its photos. A carousel
     * made into Stories or Reels gives one design per slide.
     */
    fun makeResizedCopies(formats: Collection<com.insula.gramtools.core.model.CanvasFormat>) {
        val p = currentProject() ?: return
        if (formats.isEmpty()) return
        cancelResize()
        viewModelScope.launch {
            val made = withContext(Dispatchers.IO) {
                val measure = backgroundMeasure()
                val now = System.currentTimeMillis()
                var count = 0
                for (f in formats) {
                    val resized = com.insula.gramtools.core.editing.Resize.to(p, f, measure).project
                    val apart = resized.slides.size > 1 && f.kind != com.insula.gramtools.core.model.ProjectKind.POST
                    val parts = if (apart) com.insula.gramtools.core.editing.Resize.slidesApart(resized) else listOf(resized)
                    parts.forEachIndexed { i, part ->
                        val id = com.insula.gramtools.core.model.newId()
                        val label = com.insula.gramtools.core.editing.Resize.label(f)
                        val name = if (parts.size > 1) "${p.name} \u00b7 $label ${i + 1}" else "${p.name} \u00b7 $label"
                        val ok = runCatching {
                            storage.making(id) {
                                storage.copyAssets(projectId, id)
                                saveWithThumbnail(com.insula.gramtools.core.editing.Resize.asCopy(p, part, id, name, now + count))
                            }
                        }.isSuccess
                        if (ok) count++
                    }
                }
                count
            }
            _notice.value = when (made) {
                0 -> "Couldn't make the new designs. Check the phone has free space and try again."
                1 -> "Made 1 new design. It's on Home."
                else -> "Made $made new designs. They're on Home."
            }
        }
    }

    /** Changes this design itself to [format] (one undo step). */
    fun changeFormat(format: com.insula.gramtools.core.model.CanvasFormat) {
        val st = store ?: return
        cancelResize()
        endModes()
        st.dispatch(
            "Resize to ${com.insula.gramtools.core.editing.Resize.label(format)}",
            com.insula.gramtools.core.editing.Command { p -> com.insula.gramtools.core.editing.Resize.to(p, format, measure).project },
        )
        fit()
    }

    /** A text measurer of its own for work off the main thread. */
    private fun backgroundMeasure(): com.insula.gramtools.core.editing.TextHeight {
        val m = com.insula.gramtools.core.render.TextMeasurer(typefaces)
        return com.insula.gramtools.core.editing.TextHeight { m.height(it) }
    }

    private fun resizeNotes(r: com.insula.gramtools.core.editing.Resize.Result): List<String> {
        val by = r.notes.groupBy { it.concern }.mapValues { (_, v) -> v.map { it.layerId }.distinct().size }
        return listOfNotNull(
            by[com.insula.gramtools.core.editing.Resize.Concern.TOO_SMALL]?.let { "Text made much smaller to fit" + times(it) },
            by[com.insula.gramtools.core.editing.Resize.Concern.TEXT_SMALLER]?.let { "Text made smaller" + times(it) },
            by[com.insula.gramtools.core.editing.Resize.Concern.TEXT_OVERLAPS]?.let { "Some text still overlaps" + times(it) },
            by[com.insula.gramtools.core.editing.Resize.Concern.PHOTO_CROPPED]?.let { "A photo is cropped more" + times(it) },
        )
    }

    private fun times(n: Int) = if (n > 1) " ($n)" else ""

    private fun saveWithThumbnail(project: Project) {
        val saved = storage.save(project)
        runCatching { Thumbnails.write(Thumbnails.render(saved, renderer = com.insula.gramtools.core.render.DocumentRenderer().apply { fonts = typefaces; videos = com.insula.gramtools.core.media.SyncClipFrames(storage.assetsDir(projectId)) }, images = SyncImageSource(storage.assetsDir(saved.id))), storage.thumbnailFile(saved.id)) }
    }

    private companion object {
        /** A photo being cut out is shown at about this size, never over [CUT_PREVIEW_PIXELS]. */
        const val CUT_PREVIEW = 900

        /** The canvas has settled this long after it last changed size. */
        const val RESIZE_ENDS_MS = 120L

        /** See [CUT_PREVIEW]. */
        const val CUT_PREVIEW_PIXELS = 3_000_000L

        /** A recording shorter than this is a slip of the finger. */
        const val MIN_RECORDING_MS = 300L

        /** Tapping along starts this much before the line it begins with. */
        const val TAP_LEAD_MS = 1_500L

        /** Width of each format's preview in the Resize sheet. */
        const val RESIZE_PREVIEW_PX = 360
        /** Height of a slide strip thumbnail, in pixels. */
        const val STRIP_THUMB_PX = 180f
        val NewShapeColor = Color.fromHex("#FF4F7CFF")
        const val KEY_VIEWPORT = "viewport"
        const val KEY_FITTED = "fitted"
        const val KEY_SELECTION = "selection"
        /** Past this many layers (counting those inside groups and collages) a design may feel slow. */
        const val MANY_LAYERS = 300
        const val KEY_PLAYHEAD = "playhead"

        /** How long after the design opens or changes its other clips' first frames are read (ms). */
        const val CLIPS_READY_MS = 600L
        const val KEY_SNAPPING = "snapping"
        const val KEY_GRID = "grid"
        const val KEY_RULERS = "rulers"
        const val KEY_SAFE_ZONES = "safe_zones"
    }
}

/** A design as it would be in another format: how it looks, and what's worth a look. */
class ResizePreview(val image: android.graphics.Bitmap?, val notes: List<String>)
