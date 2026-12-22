package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.ProjectMigrator
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What a backup holds, or what a restore did with it. */
data class BackupCount(
    val designs: Int = 0,
    val templates: Int = 0,
    val brandKits: Int = 0,
    val fonts: Int = 0,
    /** Designs and templates a restore left alone because they're already on this phone. */
    val alreadyHere: Int = 0,
    /** Designs and templates that couldn't be read. */
    val unreadable: Int = 0,
    /** A restore came to the end of the file. False: the file is cut short, and what it did hold was restored. */
    val complete: Boolean = true,
    /** Saved looks, text styles and font collections found in the file, for [AppSettings.restore]. */
    val settings: String? = null,
) {
    val isEmpty: Boolean get() = designs + templates + brandKits + fonts == 0
}

/** The user's own fonts, as a backup sees them (they live in another module). */
interface BackupFonts {
    fun files(): List<File>

    /** Adds the font in [file]; false when it's already there or can't be used. */
    fun add(file: File): Boolean
}

/** The picked file isn't a GramTools backup. */
class NotABackupException : IOException("Not a GramTools backup")

/** The backup was made with a newer GramTools. */
class NewerBackupException : IOException("Made with a newer GramTools")

/**
 * Everything the user made, as one ZIP file: designs with their photos, videos and songs, templates,
 * Brand Kits, imported fonts, and saved looks and text styles.
 *
 * ```
 * backup.json                       format, when it was made (always first)
 * designs/{id}/project.json, thumb.webp, assets/
 * templates/{id}/info.json, design.json, thumb.webp, assets/
 * brand/kits.json, logos/
 * fonts/, settings.json
 * end.json                          always last: without it, the file was cut short
 * ```
 *
 * Restoring only ever adds. A design already on the phone is left as it is; when the two differ, the
 * backup's comes in beside it as "… (from backup)". Restoring the same file twice adds nothing new.
 * Blocking: call off the main thread.
 */
class BackupFile(
    private val root: File,
    private val storage: ProjectStorage,
    private val templates: Templates,
    private val brandKits: BrandKits,
    private val fonts: BackupFonts?,
    private val migrator: ProjectMigrator = ProjectMigrator.Default,
) {
    @Serializable
    private data class Header(val format: Int, val schema: Int, val createdAt: Long, val designs: Int = 0, val templates: Int = 0)

    /** The header is read before anything is known about the file, so a newer one's extra fields are fine. */
    private val headerJson = Json { ignoreUnknownKeys = true }
    private val staging = File(root, "restore.tmp")

    /**
     * Writes everything to [out] (closed at the end). [step] is called as each design or template is
     * done, with how many there are in all; it may throw to stop.
     */
    fun write(out: OutputStream, now: Long, settings: String? = null, step: (done: Int, total: Int) -> Unit = { _, _ -> }): BackupCount {
        val designs = storage.list()
        val mine = templates.list()
        val total = designs.size + mine.size
        var written = 0
        var saved = 0
        var unreadable = 0
        ZipOutputStream(out.buffered(BUFFER)).use { zip ->
            zip.text(HEADER, headerJson.encodeToString(Header.serializer(), Header(FORMAT, ProjectJson.CURRENT_SCHEMA_VERSION, now, designs.size, mine.size)))
            step(0, total)
            designs.forEach { meta ->
                val project = (storage.load(meta.id) as? LoadResult.Loaded)?.project
                if (project == null) unreadable++ else {
                    val at = "$DESIGNS/${meta.id}"
                    zip.text("$at/$PROJECT", ProjectJson.encode(project))
                    zip.file("$at/$THUMB", storage.thumbnailFile(meta.id))
                    zip.assets(at, project, storage.assetsDir(meta.id))
                    saved++
                }
                step(++written, total)
            }
            var kept = 0
            mine.forEach { info ->
                val design = templates.load(info.id)
                if (design == null) unreadable++ else {
                    val at = "$TEMPLATES/${info.id}"
                    zip.text("$at/$INFO", ProjectJson.json.encodeToString(TemplateInfo.serializer(), info))
                    zip.text("$at/$DESIGN", ProjectJson.encode(design))
                    zip.file("$at/$THUMB", templates.thumbnailFile(info.id))
                    zip.assets(at, design, templates.assetsDir(info.id))
                    kept++
                }
                step(++written, total)
            }
            val kits = brandKits.kits.value
            if (kits.isNotEmpty()) {
                zip.text("$BRAND/$KITS", brandKits.asText())
                kits.flatMap { it.logos }.distinctBy { it.fileName }.forEach { zip.file("$BRAND/$LOGOS/${it.fileName}", brandKits.logoFile(it)) }
            }
            val own = fonts?.files().orEmpty().filter { it.isFile }
            own.forEach { zip.file("$FONTS/${it.name}", it) }
            settings?.let { zip.text(SETTINGS, it) }
            zip.text(END, "{}")
            return BackupCount(saved, kept, kits.size, own.size, unreadable = unreadable)
        }
    }

    /**
     * Adds what's in the backup [input] (closed at the end) to this phone. Files are read into a
     * private folder first and moved into place one whole design at a time, so a restore that stops
     * half-way never leaves a half design. [step] as in [write].
     */
    fun restore(input: InputStream, step: (done: Int, total: Int) -> Unit = { _, _ -> }): BackupCount {
        clearLeftovers()
        try {
            ZipInputStream(input.buffered(BUFFER)).use { zip -> return Restore(zip, step).run() }
        } finally {
            clearLeftovers()
        }
    }

    /** Removes what a restore that was killed left behind. */
    fun clearLeftovers() {
        staging.deleteRecursively()
    }

    private inner class Restore(private val zip: ZipInputStream, private val step: (Int, Int) -> Unit) {
        private var count = BackupCount(complete = false)
        private var total = 0
        private var done = 0

        /** The design or template being read: its folder in the file, and where it's kept meanwhile (null = not wanted). */
        private var item: String? = null
        private var itemDir: File? = null

        fun run(): BackupCount {
            val first = try { zip.nextEntry } catch (e: ZipException) { throw NotABackupException() }
            if (first?.name != HEADER) throw NotABackupException()
            val header = runCatching { headerJson.decodeFromString(Header.serializer(), zip.text()) }.getOrElse { throw NotABackupException() }
            if (header.format > FORMAT || header.schema > ProjectJson.CURRENT_SCHEMA_VERSION) throw NewerBackupException()
            total = header.designs + header.templates
            step(0, total)
            try {
                while (true) {
                    val e = zip.nextEntry ?: break
                    if (e.name == END) {
                        count = count.copy(complete = true)
                        break
                    }
                    if (!e.isDirectory) read(e.name.split('/'))
                }
                finishItem()
            } catch (e: ZipException) {
                itemDir = null // cut short in the middle of this one
            } catch (e: java.io.EOFException) {
                itemDir = null
            }
            brand()
            fontsIn()
            return count.copy(settings = File(staging, SETTINGS).takeIf { it.isFile }?.readText())
        }

        private fun read(path: List<String>) {
            // Names that could point anywhere but their own folder are never used.
            if (path.any { !it.isSafeName() }) return
            when (path.first()) {
                DESIGNS, TEMPLATES -> {
                    if (path.size !in 3..4 || (path.size == 4 && path[2] != ASSETS)) return
                    val of = path[0] + "/" + path[1]
                    if (of != item) {
                        finishItem()
                        item = of
                        itemDir = if (path[0] == TEMPLATES && templates.exists(path[1])) {
                            count = count.copy(alreadyHere = count.alreadyHere + 1)
                            null
                        } else File(staging, of)
                    }
                    val dir = itemDir ?: return
                    zip.into(File(dir, path.drop(2).joinToString("/")))
                    // The design itself comes first: one that's already here is known before its videos are copied.
                    if (path[0] == DESIGNS && path[2] == PROJECT) itemDir = placed(dir)
                }
                else -> if (path.size <= 3) zip.into(File(staging, path.joinToString("/")))
            }
        }

        /**
         * The design just read into [dir], ready to go in: up to date, and under the id and name it
         * gets here. Null when it isn't wanted (already here, or unreadable).
         */
        private fun placed(dir: File): File? {
            val file = File(dir, PROJECT)
            val project = try {
                ProjectJson.load(file.readText(), migrator).project
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                null
            }
            // The folder and the design inside it must agree on which design this is.
            if (project == null || project.id != dir.name) {
                count = count.copy(unreadable = count.unreadable + 1)
                return null
            }
            val here = storage.load(project.id)
            val wanted = when {
                here is LoadResult.NotFound -> project
                here is LoadResult.Loaded && here.project == project -> null
                // Changed since (here or in the backup): both are kept. The id is made from the
                // design's id and date, so restoring this file again finds it already here.
                else -> project.copy(
                    id = UUID.nameUUIDFromBytes("${project.id}@${project.updatedAt}".toByteArray()).toString(),
                    name = "${project.name} (from backup)",
                ).takeUnless { storage.projectDir(it.id).exists() }
            }
            if (wanted == null) {
                count = count.copy(alreadyHere = count.alreadyHere + 1)
                return null
            }
            AtomicFiles.write(file, ProjectJson.encode(wanted))
            val named = File(dir.parentFile, wanted.id)
            if (named != dir && !dir.renameTo(named)) throw IOException("Could not store the design")
            return named
        }

        /** Moves the item just read into place, whole. */
        private fun finishItem() {
            val of = item ?: return
            val dir = itemDir
            item = null
            itemDir = null
            if (dir != null) {
                if (of.startsWith("$DESIGNS/")) {
                    if (File(dir, PROJECT).isFile) {
                        dir.moveTo(storage.projectDir(dir.name))
                        count = count.copy(designs = count.designs + 1)
                    }
                } else if (templates.adopt(dir)) {
                    count = count.copy(templates = count.templates + 1)
                } else {
                    count = count.copy(unreadable = count.unreadable + 1)
                }
            }
            File(staging, of).deleteRecursively()
            step(++done, maxOf(total, done))
        }

        private fun brand() {
            val kits = File(staging, "$BRAND/$KITS").takeIf { it.isFile } ?: return
            count = count.copy(brandKits = brandKits.addMissing(kits.readText(), File(staging, "$BRAND/$LOGOS")))
        }

        private fun fontsIn() {
            val files = File(staging, FONTS).listFiles()?.filter { it.isFile } ?: return
            count = count.copy(fonts = files.count { f -> fonts?.add(f) == true })
        }
    }

    private fun ZipOutputStream.text(name: String, text: String) {
        setLevel(Deflater.DEFAULT_COMPRESSION)
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    /** Photos, videos, songs and fonts are already as small as they get: stored without squeezing them again. */
    private fun ZipOutputStream.file(name: String, file: File) {
        if (!file.isFile) return
        setLevel(Deflater.NO_COMPRESSION)
        putNextEntry(ZipEntry(name))
        file.inputStream().use { it.copyTo(this, BUFFER) }
        closeEntry()
    }

    private fun ZipOutputStream.assets(at: String, project: Project, from: File) {
        project.assets.values.map { it.fileName }.distinct().filter { it.isSafeName() }.forEach { file("$at/$ASSETS/$it", File(from, it)) }
    }

    private fun ZipInputStream.text(): String = readBytes().toString(Charsets.UTF_8)

    private fun ZipInputStream.into(target: File) {
        target.parentFile?.mkdirs()
        target.outputStream().use { copyTo(it, BUFFER) }
    }

    companion object {
        const val FORMAT = 1
        private const val BUFFER = 256 * 1024
        private const val HEADER = "backup.json"
        private const val END = "end.json"
        private const val SETTINGS = "settings.json"
        private const val DESIGNS = "designs"
        private const val TEMPLATES = "templates"
        private const val BRAND = "brand"
        private const val KITS = "kits.json"
        private const val LOGOS = "logos"
        private const val FONTS = "fonts"
        private const val ASSETS = "assets"
        private const val PROJECT = ProjectStorage.PROJECT
        private const val THUMB = ProjectStorage.THUMB
        private const val INFO = "info.json"
        private const val DESIGN = "design.json"
    }
}

/** A plain file or folder name: nothing that leads out of the folder it's put in. */
internal fun String.isSafeName(): Boolean = isNotBlank() && this != "." && this != ".." && none { it == '/' || it == '\\' || it.code < 32 }

/** This folder moved to [target], which must not exist (same storage, so it's one quick step). */
internal fun File.moveTo(target: File) {
    target.parentFile?.mkdirs()
    if (target.exists() || !renameTo(target)) throw IOException("Could not store ${target.name}")
}
