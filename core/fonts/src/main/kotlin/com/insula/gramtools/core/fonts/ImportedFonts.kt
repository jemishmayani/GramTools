package com.insula.gramtools.core.fonts

import android.graphics.Typeface
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** A font the user imported. [id] is the file's SHA-256, so the same font is stored once. */
@Serializable
data class ImportedFont(
    val id: String,
    val family: String,
    val style: String,
    val weight: Int,
    val italic: Boolean,
    val fileName: String,
    val importedAt: Long,
) {
    val displayName: String get() = if (style.equals("Regular", ignoreCase = true)) family else "$family $style"
}

sealed interface ImportResult {
    data class Added(val font: ImportedFont) : ImportResult
    data class AlreadyImported(val font: ImportedFont) : ImportResult
    data class Rejected(val reason: String) : ImportResult
}

/**
 * The user's own fonts, kept privately in app storage (never shared or bundled into anything
 * exported as a template). Blocking calls: use off the main thread, except [typeface] after first load.
 */
class ImportedFonts(root: File, private val clock: () -> Long = System::currentTimeMillis) {
    private val dir = File(root, "fonts")
    private val index = File(dir, "index.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val typefaces = ConcurrentHashMap<String, Typeface>()

    @Synchronized
    fun list(): List<ImportedFont> = runCatching {
        if (!index.isFile) emptyList() else json.decodeFromString(ListSerializer(ImportedFont.serializer()), index.readText())
    }.getOrDefault(emptyList()).sortedBy { it.displayName.lowercase() }

    fun font(id: String): ImportedFont? = list().firstOrNull { it.id == id }

    @Synchronized
    fun import(bytes: ByteArray, originalName: String): ImportResult {
        if (bytes.size > FontFiles.MAX_BYTES) return ImportResult.Rejected("That file is too large to be a font.")
        val kind = FontFiles.kindOf(bytes) ?: return ImportResult.Rejected("Only TTF and OTF fonts can be imported.")
        val names = FontFiles.readNames(bytes) ?: return ImportResult.Rejected("This font file looks damaged.")
        val id = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        list().firstOrNull { it.id == id }?.let { return ImportResult.AlreadyImported(it) }
        dir.mkdirs()
        val fileName = "$id." + if (kind == FontFiles.Kind.OPENTYPE) "otf" else "ttf"
        val target = File(dir, fileName)
        val tmp = File(dir, "$fileName.tmp")
        tmp.writeBytes(bytes)
        tmp.renameTo(target)
        // Android must be able to load it too.
        if (runCatching { Typeface.Builder(target).build() }.getOrNull() == null) {
            target.delete()
            return ImportResult.Rejected("Android can't read this font.")
        }
        val font = ImportedFont(id, names.family, names.style, names.weight, names.italic, fileName, clock())
        writeIndex(list() + font)
        return ImportResult.Added(font)
    }

    @Synchronized
    fun delete(id: String) {
        val font = list().firstOrNull { it.id == id } ?: return
        File(dir, font.fileName).delete()
        typefaces.remove(id)
        writeIndex(list().filter { it.id != id })
    }

    /** The typeface for an imported font, or null if it has been deleted (callers fall back to Inter). */
    fun typeface(id: String): Typeface? {
        typefaces[id]?.let { return it }
        val font = font(id) ?: return null
        val made = runCatching { Typeface.Builder(File(dir, font.fileName)).build() }.getOrNull() ?: return null
        typefaces[id] = made
        return made
    }

    private fun writeIndex(fonts: List<ImportedFont>) {
        dir.mkdirs()
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(json.encodeToString(ListSerializer(ImportedFont.serializer()), fonts))
        tmp.renameTo(index)
    }
}
