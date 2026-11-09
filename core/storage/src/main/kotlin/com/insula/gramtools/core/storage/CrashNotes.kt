package com.insula.gramtools.core.storage

import java.io.File

/**
 * What happened when GramTools last closed unexpectedly, kept on the phone only: the app version,
 * Android version and phone model, and where in the code it stopped. No designs, photos or text
 * from designs. The next launch offers to share it; nothing is ever sent by itself.
 */
class CrashNotes(filesDir: File) {
    private val file = File(filesDir, FILE_NAME)

    /** Keeps a note of [error] (on [thread]); [about] says which app version, Android and phone. */
    fun record(about: String, thread: String, error: Throwable) {
        runCatching { file.writeText(format(about, thread, error)) }
    }

    /** The last note, once: it's removed as it's read. Null when the app hasn't crashed since. */
    fun take(): String? {
        if (!file.exists()) return null
        val text = runCatching { file.readText() }.getOrNull()
        file.delete()
        return text?.takeIf { it.isNotBlank() }
    }

    companion object {
        private const val FILE_NAME = "crash-note.txt"
        private const val MAX_CHARS = 16_000

        fun format(about: String, thread: String, error: Throwable): String =
            ("GramTools $about\nThread: $thread\n\n" + error.stackTraceToString()).take(MAX_CHARS)
    }
}
