package com.insula.gramtools.core.fonts

/** What a font file says about itself. */
data class FontNames(val family: String, val style: String, val weight: Int, val italic: Boolean)

/**
 * Reads TrueType / OpenType files without Android, so it can be tested on its own.
 * Only plain TTF and OTF are accepted: the header decides, never the file name.
 */
object FontFiles {
    enum class Kind { TRUETYPE, OPENTYPE }

    const val MAX_BYTES = 30 * 1024 * 1024

    fun kindOf(bytes: ByteArray): Kind? {
        if (bytes.size < 12) return null
        return when (u32(bytes, 0)) {
            0x00010000L, 0x74727565L /* 'true' */ -> Kind.TRUETYPE
            0x4F54544FL /* 'OTTO' */ -> Kind.OPENTYPE
            else -> null // collections (ttcf), WOFF, images, anything else
        }
    }

    /** Family, style, weight and italic from the 'name' and 'OS/2' tables; null if the file is malformed. */
    fun readNames(bytes: ByteArray): FontNames? = runCatching {
        if (kindOf(bytes) == null) return null
        val tables = tables(bytes)
        val name = tables["name"] ?: return null
        val names = nameRecords(bytes, name)
        val family = (names[16] ?: names[1])?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val style = (names[17] ?: names[2])?.trim()?.takeIf { it.isNotEmpty() } ?: "Regular"
        var weight = 400
        var italic = style.contains("italic", ignoreCase = true) || style.contains("oblique", ignoreCase = true)
        tables["OS/2"]?.let { (off, len) ->
            if (len >= 6) weight = u16(bytes, off + 4).coerceIn(1, 1000)
            if (len >= 64) italic = italic || (u16(bytes, off + 62) and 1) != 0
        }
        FontNames(family, style, weight, italic)
    }.getOrNull()

    private fun tables(b: ByteArray): Map<String, Pair<Int, Int>> {
        val count = u16(b, 4)
        val out = HashMap<String, Pair<Int, Int>>()
        for (i in 0 until count) {
            val rec = 12 + i * 16
            if (rec + 16 > b.size) break
            val tag = String(b, rec, 4, Charsets.ISO_8859_1)
            val offset = u32(b, rec + 8).toInt()
            val length = u32(b, rec + 12).toInt()
            if (offset >= 0 && length >= 0 && offset.toLong() + length <= b.size) out[tag] = offset to length
        }
        return out
    }

    /** Best string per name ID: Windows English, then any Windows/Unicode, then Mac Roman. */
    private fun nameRecords(b: ByteArray, table: Pair<Int, Int>): Map<Int, String> {
        val (base, length) = table
        val count = u16(b, base + 2)
        val strings = base + u16(b, base + 4)
        val best = HashMap<Int, Pair<Int, String>>() // nameID -> (score, text)
        for (i in 0 until count) {
            val rec = base + 6 + i * 12
            if (rec + 12 > base + length) break
            val platform = u16(b, rec)
            val encoding = u16(b, rec + 2)
            val language = u16(b, rec + 4)
            val nameId = u16(b, rec + 6)
            val len = u16(b, rec + 8)
            val start = strings + u16(b, rec + 10)
            if (nameId !in setOf(1, 2, 16, 17) || start + len > b.size || len == 0) continue
            val (score, text) = when {
                platform == 3 && (encoding == 1 || encoding == 10) ->
                    (if (language == 0x0409) 3 else 2) to String(b, start, len, Charsets.UTF_16BE)
                platform == 0 -> 2 to String(b, start, len, Charsets.UTF_16BE)
                platform == 1 && encoding == 0 -> 1 to String(b, start, len, Charsets.ISO_8859_1)
                else -> continue
            }
            if ((best[nameId]?.first ?: -1) < score) best[nameId] = score to text
        }
        return best.mapValues { it.value.second }
    }

    private fun u16(b: ByteArray, i: Int): Int = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)

    private fun u32(b: ByteArray, i: Int): Long =
        ((b[i].toLong() and 0xFF) shl 24) or ((b[i + 1].toLong() and 0xFF) shl 16) or
            ((b[i + 2].toLong() and 0xFF) shl 8) or (b[i + 3].toLong() and 0xFF)
}
