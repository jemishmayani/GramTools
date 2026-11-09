package com.insula.gramtools.core.export

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One ZIP of finished files, for sending a carousel to a computer or Drive in one go. */
object ExportZip {
    /** Writes [files] into [target], in order, under their own names. */
    fun write(files: List<File>, target: File) {
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            files.forEach { f ->
                val entry = ZipEntry(f.name).apply { time = f.lastModified() }
                zip.putNextEntry(entry)
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}
