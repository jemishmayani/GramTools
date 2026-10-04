package com.insula.gramtools.core.storage

import java.io.File
import java.io.FileOutputStream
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
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            out.fd.sync()
        }
        if (previous != null && target.exists()) {
            Files.move(target.toPath(), previous.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
        }
        Files.move(tmp.toPath(), target.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
    }
}
