package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Project
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Saves the document [debounceMs] after the last change, and immediately on [flush]
 * (call it when the app goes to background or the project closes).
 *
 * Call [onChanged] and [flush] from the thread that runs [scope] (the main thread in the app).
 */
class Autosaver(
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val debounceMs: Long = DEFAULT_DEBOUNCE_MS,
    private val onError: (Throwable) -> Unit = {},
    private val save: (Project) -> Unit,
) {
    private val mutex = Mutex()
    private var pending: Project? = null
    private var lastSaved: Project? = null
    private var timer: Job? = null
    /** The last save failed: further failures stay quiet until one succeeds (no repeated messages). */
    private var failing = false

    /** True when there are changes not yet written to disk. */
    val isDirty: Boolean get() = pending != null

    fun onChanged(project: Project) {
        if (project === lastSaved && pending == null) return
        pending = project
        timer?.cancel()
        timer = scope.launch {
            delay(debounceMs)
            saveNow()
        }
    }

    suspend fun flush() {
        timer?.cancel()
        timer = null
        saveNow()
    }

    /**
     * The whole save, including coming back from the background thread, is protected from
     * cancellation: a newer edit cancelling the timer must neither abandon a save half-way nor
     * report a save that actually succeeded as failed.
     */
    private suspend fun saveNow(): Unit = withContext(NonCancellable) {
        mutex.withLock {
            val project = pending ?: return@withLock
            pending = null
            if (project === lastSaved) return@withLock
            try {
                withContext(ioDispatcher) { save(project) }
                lastSaved = project
                failing = false
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (pending == null) pending = project // not a failure: try again with the next save
                throw e
            } catch (e: Exception) {
                if (pending == null) {
                    // Keep it, and try again by itself in a while (a full phone may be cleared up
                    // without another edit). A newer edit has its own timer already.
                    pending = project
                    timer?.cancel()
                    timer = scope.launch {
                        delay(RETRY_MS)
                        saveNow()
                    }
                }
                if (!failing) {
                    failing = true
                    onError(e)
                }
            }
        }
    }

    companion object {
        const val DEFAULT_DEBOUNCE_MS = 1_500L
        /** How long after a failed save it's tried again, with no further edits. */
        const val RETRY_MS = 10_000L
    }
}
