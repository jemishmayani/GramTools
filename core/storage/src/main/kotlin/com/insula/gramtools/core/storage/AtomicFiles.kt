package com.insula.gramtools.core.storage

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/** Crash-safe file writes: a reader only ever sees the old or the new complete file. */
internal object AtomicFiles {

    fun tmpFor(target: File) = File(target.parentFile, target.name + ".tmp")

    /**
     * Writes [text] to a temp file, syncs it to disk, optionally moves the current file to
     * [previous], then renames the temp file over [target].
     */
    fun write(target: File, text: String, previous: File? = null) {
        target.parentFile?.mkdirs()
        val tmp = tmpFor(target)
        try {
            FileOutputStream(tmp).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
        } catch (e: IOException) {
            // Out of space: the half-written file is only in the way. The current one is untouched.
            tmp.delete()
            throw e
        }
        if (previous != null && target.exists()) {
            Files.move(target.toPath(), previous.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        }
        Files.move(tmp.toPath(), target.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
    }

    /**
     * Reads [target], or the copy from the save before it when it's damaged or gone (null when
     * neither can be read). A damaged file is set aside as "name.damaged", so the next save can't
     * write over the good copy with it. Pair it with [writeKept].
     */
    fun <T> readKept(target: File, decode: (String) -> T): T? {
        fun read(f: File): T? = if (f.isFile) runCatching { decode(f.readText()) }.getOrNull() else null
        read(target)?.let { return it }
        if (target.isFile) runCatching {
            Files.move(target.toPath(), File(target.parentFile, target.name + ".damaged").toPath(), REPLACE_EXISTING)
        }
        return read(previousOf(target))
    }

    /** [write], keeping the file as it was before this save for [readKept]. */
    fun writeKept(target: File, text: String) = write(target, text, previous = previousOf(target))

    private fun previousOf(target: File) = File(target.parentFile, target.name + ".prev")
}
