package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Project
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One undoable step: the document and selection as they were before the edit. */
data class HistoryEntry(
    val label: String,
    val before: Project,
    val selection: Set<String>,
    /** Node the edit targeted; used to merge rapid repeated edits. */
    val targetId: String?,
    val timeMs: Long,
)

/**
 * Holds the open document and its undo/redo history. Not thread-safe: call from the main thread.
 *
 * Undo stores snapshots of the immutable Project. Unchanged nodes are shared between
 * snapshots, so each entry costs only what changed.
 */
class EditorStore(
    initial: Project,
    private val historyLimit: Int = DEFAULT_HISTORY_LIMIT,
    private val mergeWindowMs: Long = DEFAULT_MERGE_WINDOW_MS,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val _project = MutableStateFlow(initial)
    val project: StateFlow<Project> = _project.asStateFlow()

    /** Selected node ids. Not part of the document, but restored by undo/redo. */
    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private val undoStack = ArrayDeque<HistoryEntry>()
    private val redoStack = ArrayDeque<HistoryEntry>()
    private var transaction: Transaction? = null

    val isInTransaction: Boolean get() = transaction != null
    val undoLabel: String? get() = undoStack.lastOrNull()?.label
    val redoLabel: String? get() = redoStack.lastOrNull()?.label

    init {
        require(historyLimit > 0) { "History limit must be positive" }
    }

    /**
     * Applied to every edit before it lands: (label, before, after) -> what to keep. The editor
     * uses it to turn moves, resizes, turns and fades of keyframed layers into a keyframe at the
     * playhead. Undo and redo don't pass through it.
     */
    var adjust: ((String, Project, Project) -> Project)? = null

    fun setSelection(ids: Set<String>) {
        _selection.value = ids
    }

    /**
     * Applies a one-shot edit as one undo step. Repeated edits with the same [label] and
     * [targetId] within the merge window become a single step (for example a slider).
     */
    fun dispatch(label: String, command: Command, targetId: String? = null) {
        // An edit while a gesture or typing session is still open ends that session first (as its own
        // undo step) instead of failing: the app must never crash because two things overlapped.
        if (transaction != null) commit()
        val before = _project.value
        val after = command.apply(before).let { a -> if (a === before) a else adjust?.invoke(label, before, a) ?: a }
        // Nothing changed (the same choice tapped again, say): not a step, or Undo would seem to do nothing.
        if (after == before) return

        val now = clock()
        val top = undoStack.lastOrNull()
        val merge = top != null && targetId != null && redoStack.isEmpty() &&
            top.label == label && top.targetId == targetId &&
            now - top.timeMs <= mergeWindowMs
        if (merge) {
            undoStack[undoStack.lastIndex] = top.copy(timeMs = now)
        } else {
            push(HistoryEntry(label, before, _selection.value, targetId, now))
        }
        _project.value = after
        redoStack.clear()
        refreshFlags()
    }

    /** Starts a continuous gesture (drag, resize, rotate). Intermediate updates make no history. */
    fun beginTransaction(label: String, targetId: String? = null) {
        // A new gesture while another is open (e.g. a second finger): the first one is kept as its own step.
        if (transaction != null) commit()
        transaction = Transaction(label, targetId, _project.value, _selection.value)
    }

    fun update(command: Command) {
        // A late update after its gesture already ended becomes a normal, undoable edit.
        if (transaction == null) {
            dispatch("Edit", command)
            return
        }
        val before = _project.value
        val applied = command.apply(before)
        _project.value = if (applied === before) applied else adjust?.invoke(transaction!!.label, before, applied) ?: applied
    }

    /** Ends the gesture as one undo step, or none if the document ended unchanged. */
    fun commit() {
        val t = transaction ?: return
        transaction = null
        if (_project.value === t.start) return
        push(HistoryEntry(t.label, t.start, t.selection, t.targetId, clock()))
        redoStack.clear()
        refreshFlags()
    }

    /** Abandons the gesture and restores the document to how it was when it began. */
    fun cancel() {
        val t = transaction ?: return
        transaction = null
        _project.value = t.start
        _selection.value = t.selection
    }

    /** During a transaction, undo cancels the gesture instead of stepping back. */
    fun undo() {
        if (transaction != null) {
            cancel()
            return
        }
        val entry = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(entry.copy(before = _project.value, selection = _selection.value))
        restore(entry)
    }

    fun redo() {
        if (transaction != null) return
        val entry = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(entry.copy(before = _project.value, selection = _selection.value))
        restore(entry)
    }

    private fun restore(entry: HistoryEntry) {
        _project.value = entry.before
        _selection.value = entry.selection
        refreshFlags()
    }

    private fun push(entry: HistoryEntry) {
        undoStack.addLast(entry)
        while (undoStack.size > historyLimit) undoStack.removeFirst()
    }

    private fun refreshFlags() {
        _canUndo.value = undoStack.isNotEmpty()
        _canRedo.value = redoStack.isNotEmpty()
    }

    private class Transaction(
        val label: String,
        val targetId: String?,
        val start: Project,
        val selection: Set<String>,
    )

    companion object {
        const val DEFAULT_HISTORY_LIMIT = 100
        const val DEFAULT_MERGE_WINDOW_MS = 500L
    }
}
