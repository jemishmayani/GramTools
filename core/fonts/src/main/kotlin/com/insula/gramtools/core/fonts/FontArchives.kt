package com.insula.gramtools.core.fonts

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Reads what someone picked to import: a single font file, or a zip of fonts (as font sites ship
 * them, with licence texts and folders inside). Safe with odd or hostile archives: limits on how
 * many entries and bytes are read, and entry names are never used as paths.
 */
object FontArchives {
    const val MAX_ENTRIES = 500
    const val MAX_TOTAL_BYTES = 300L * 1024 * 1024

    /** One file found: its name (for messages) and contents, or null contents when it was too large. */
    data class Found(val name: String, val bytes: ByteArray?)

    /** Every font-looking file in [input]: the file itself, or each .ttf/.otf inside a zip. */
    fun read(input: InputStream, name: String): List<Found> {
        val buffered = BufferedInputStream(input)
        buffered.mark(4)
        val head = ByteArray(4)
        var n = 0
        // A stream may hand over fewer bytes than asked for: keep reading until 4 or the end.
        while (n < 4) {
            val r = buffered.read(head, n, 4 - n)
            if (r < 0) break
            n += r
        }
        buffered.reset()
        val isZip = n == 4 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() && head[2] == 3.toByte() && head[3] == 4.toByte()
        if (!isZip) return listOf(Found(name, readUpTo(buffered, FontFiles.MAX_BYTES)))
        val out = mutableListOf<Found>()
        var total = 0L
        var entries = 0
        ZipInputStream(buffered).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (++entries > MAX_ENTRIES || total > MAX_TOTAL_BYTES) break
                val entryName = entry.name.substringAfterLast('/')
                val lower = entryName.lowercase()
                // Folders, Mac resource forks and non-fonts (licences, previews) are skipped quietly.
                if (entry.isDirectory || entry.name.contains("__MACOSX") || entryName.startsWith("._")) continue
                if (!lower.endsWith(".ttf") && !lower.endsWith(".otf")) continue
                val bytes = readUpTo(zip, FontFiles.MAX_BYTES)
                total += bytes?.size?.toLong() ?: FontFiles.MAX_BYTES.toLong()
                out += Found(entryName, bytes)
            }
        }
        return out
    }

    /** Reads all of [input], or returns null as soon as it is larger than [limit]. */
    private fun readUpTo(input: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val r = input.read(buf)
            if (r < 0) break
            out.write(buf, 0, r)
            if (out.size() > limit) return null
        }
        return out.toByteArray()
    }
}
