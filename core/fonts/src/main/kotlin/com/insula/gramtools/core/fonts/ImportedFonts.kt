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

/** What happened when importing one pick (a font or a zip of fonts). */
data class ImportSummary(val added: List<ImportedFont>, val already: List<ImportedFont>, val problems: List<String>) {
    /** One line for a message, e.g. "Imported 4 fonts · 1 already there · 1 couldn't be read". */
    val message: String
        get() = buildList {
            when (added.size) {
                0 -> Unit
                1 -> add("Imported ${added.single().displayName}")
                else -> add("Imported ${added.size} fonts")
            }
            if (already.isNotEmpty()) add(if (already.size == 1 && added.isEmpty()) "${already.single().displayName} is already imported" else "${already.size} already there")
            if (problems.isNotEmpty()) add(if (problems.size == 1 && added.isEmpty() && already.isEmpty()) problems.single() else "${problems.size} couldn't be read")
        }.joinToString(" · ").ifEmpty { "No TTF or OTF fonts found there" }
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
    fun list(): List<ImportedFont> {
        if (!index.isFile) return emptyList()
        val fonts = runCatching { json.decodeFromString(ListSerializer(ImportedFont.serializer()), index.readText()) }
            .getOrNull() ?: fromFiles().also { runCatching { writeIndex(it) } }
        return fonts.sortedBy { it.displayName.lowercase() }
    }

    /** The list made again from the font files themselves, when the list's own file is damaged. */
    private fun fromFiles(): List<ImportedFont> =
        dir.listFiles().orEmpty().filter { it.extension == "ttf" || it.extension == "otf" }.mapNotNull { f ->
            val names = runCatching { FontFiles.readNames(f.readBytes()) }.getOrNull() ?: return@mapNotNull null
            ImportedFont(f.nameWithoutExtension, names.family, names.style, names.weight, names.italic, f.name, f.lastModified())
        }

    /** The font files themselves, for a backup of everything. */
    fun files(): List<File> = list().map { File(dir, it.fileName) }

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

    /** Imports a picked font file or every font in a picked zip. Blocking. */
    fun importAll(input: java.io.InputStream, name: String): ImportSummary {
        val added = mutableListOf<ImportedFont>()
        val already = mutableListOf<ImportedFont>()
        val problems = mutableListOf<String>()
        val found = runCatching { FontArchives.read(input, name) }.getOrElse { return ImportSummary(emptyList(), emptyList(), listOf("Couldn't read that file.")) }
        for (f in found) {
            val bytes = f.bytes
            if (bytes == null) { problems += "${f.name} is too large to be a font."; continue }
            when (val r = import(bytes, f.name)) {
                is ImportResult.Added -> added += r.font
                is ImportResult.AlreadyImported -> already += r.font
                is ImportResult.Rejected -> problems += r.reason
            }
        }
        return ImportSummary(added, already, problems)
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
