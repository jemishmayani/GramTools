package com.insula.gramtools.feature.editor

import androidx.lifecycle.ViewModel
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

    private fun saveWithThumbnail(project: Project) {
        val saved = storage.save(project)
        runCatching { Thumbnails.write(Thumbnails.render(saved), storage.thumbnailFile(saved.id)) }
    }

    private companion object {
        val TestColors = listOf(
            "#FFFFFFFF", "#FF111111", "#FFF4E1D2", "#FF1E3A8A", "#FFE11D48", "#FF0F766E", "#FFFACC15",
        ).map(Color::fromHex)
    }
}
