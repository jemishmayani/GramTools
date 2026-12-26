package com.insula.gramtools.core.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** What backing up or restoring is doing. */
sealed interface BackupState {
    data object Idle : BackupState
    data class Working(val restoring: Boolean, val done: Int = 0, val total: Int = 0) : BackupState
    data class Finished(val message: String, val restoring: Boolean) : BackupState
    data class Failed(val message: String) : BackupState
}

/**
 * Backs everything up to a file the user picks, and restores from one, through Android's own file
 * picker (so no permission is needed). Runs in the app's scope: leaving Settings doesn't stop it.
 * One at a time.
 */
class Backups(
    private val context: Context,
    private val file: BackupFile,
    private val settings: AppSettings,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<BackupState>(BackupState.Idle)
    val state: StateFlow<BackupState> = _state.asStateFlow()

    /** Goes up each time a restore ends, so lists of designs can be read again. */
    private val _restores = MutableStateFlow(0)
    val restores: StateFlow<Int> = _restores.asStateFlow()

    private var job: Job? = null

    /** A restore that was killed can leave copied videos behind: removed as the app starts. */
    private val tidied = scope.launch(Dispatchers.IO) { runCatching { file.clearLeftovers() } }

    /** Backs up to the new, empty document [to]. */
    fun backUp(to: Uri) = start(restoring = false) {
        val count = try {
            val saved = settings.forBackup()
            withContext(Dispatchers.IO) {
                val out = context.contentResolver.openOutputStream(to) ?: throw IOException("No file")
                file.write(Watched(out) { ensureActive() }, System.currentTimeMillis(), saved) { done, total -> progress(false, done, total) }
            }
        } catch (e: Throwable) {
            // A half-written file would look like a backup: it's removed.
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, to) }
            }
            throw e
        }
        settings.markBackedUp(System.currentTimeMillis())
        BackupState.Finished(BackupMessages.backedUp(count), restoring = false)
    }

    /** Adds what's in the backup [from] to this phone. */
    fun restore(from: Uri) = start(restoring = true) {
        tidied.join()
        try {
            val size = withContext(Dispatchers.IO) { sizeOf(from) }
            // Room that's free now is what counts: other apps' caches aren't cleared for it.
            //noinspection UsableSpace
            if (size != null && size > context.filesDir.usableSpace) throw NoRoomException()
            val count = withContext(Dispatchers.IO) {
                val input = context.contentResolver.openInputStream(from) ?: throw IOException("No file")
                file.restore(WatchedInput(input) { ensureActive() }) { done, total -> progress(true, done, total) }
            }
            count.settings?.let { settings.restore(it) }
            BackupState.Finished(BackupMessages.restored(count), restoring = true)
        } finally {
            _restores.value++
        }
    }

    fun cancel() {
        job?.cancel()
    }

    /** The result has been read: back to nothing going on. */
    fun clear() {
        if (_state.value !is BackupState.Working) _state.value = BackupState.Idle
    }

    private fun progress(restoring: Boolean, done: Int, total: Int) {
        _state.value = BackupState.Working(restoring, done, total)
    }

    /** Called from the main thread, so two quick taps start one. */
    private fun start(restoring: Boolean, work: suspend CoroutineScope.() -> BackupState) {
        if (_state.value is BackupState.Working) return
        _state.value = BackupState.Working(restoring)
        job = scope.launch {
            _state.value = try {
                work()
            } catch (e: CancellationException) {
                BackupState.Idle
            } catch (e: NotABackupException) {
                BackupState.Failed("That file isn't a GramTools backup. Pick one made with Back up everything.")
            } catch (e: NewerBackupException) {
                BackupState.Failed("That backup was made with a newer GramTools. Update the app, then restore it.")
            } catch (e: NoRoomException) {
                BackupState.Failed("There isn't enough free space on the phone for that backup.")
            } catch (e: Exception) {
                BackupState.Failed(
                    if (restoring) "Couldn't finish restoring. Check the phone has free space and try again: designs already restored won't be added twice."
                    else "Couldn't make the backup. Check there's free space where you're saving it and try again.",
                )
            }
        }
    }

    private fun sizeOf(uri: Uri): Long? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
    }.getOrNull()

    /** Checks before every piece whether Cancel was tapped, so a long video doesn't hold it up. */
    private class Watched(private val to: OutputStream, private val check: () -> Unit) : OutputStream() {
        override fun write(b: Int) = to.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) {
            check()
            to.write(b, off, len)
        }
        override fun flush() = to.flush()
        override fun close() = to.close()
    }

    private class WatchedInput(private val from: InputStream, private val check: () -> Unit) : InputStream() {
        override fun read(): Int = from.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            check()
            return from.read(b, off, len)
        }
        override fun close() = from.close()
    }

    private class NoRoomException : IOException("Not enough space")
}
