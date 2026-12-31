package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.NewerSchemaVersionException
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectFormatException
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.ProjectMigrator
import com.insula.gramtools.core.model.usedAssetIds
import java.io.File
import java.io.IOException

/** Result of opening a project. */
sealed interface LoadResult {
    /**
     * @param recoveredFromPrevious the current file was unreadable; the previous save was used.
     * @param migratedFrom the file's older schema version, or null if it was current.
     */
    data class Loaded(
        val project: Project,
        val recoveredFromPrevious: Boolean,
        val migratedFrom: Int?,
    ) : LoadResult

    /** Made with a newer GramTools. Must not be opened or written. */
    data class NewerVersion(val fileVersion: Int, val supportedVersion: Int) : LoadResult

    /** Neither the current nor the previous file could be read. All files are left untouched. */
    data class Corrupt(val message: String) : LoadResult

    data object NotFound : LoadResult
}

/**
 * Stores projects in app-private storage. All functions block: call them off the main thread.
 *
 * ```
 * root/projects/{id}/project.json, project.prev.json, meta.json, thumb.webp, assets/
 * root/deleted/{id}/ (the same, for designs deleted in the last 30 days)
 * ```
 */
class ProjectStorage(
    private val root: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val migrator: ProjectMigrator = ProjectMigrator.Default,
) {
    private val projectsDir = File(root, "projects")

    fun projectDir(id: String): File {
        require(id.isNotBlank() && id.none { it == '/' || it == '\\' } && id != "." && id != "..") {
            "Invalid project id \"$id\""
        }
        return File(projectsDir, id)
    }

    fun thumbnailFile(id: String) = File(projectDir(id), THUMB)
    fun assetsDir(id: String) = File(projectDir(id), "assets")

    /**
     * Saves the project with a fresh updatedAt, keeping the previous save as project.prev.json.
     * @return the project as saved.
     */
    @Throws(IOException::class)
    fun save(project: Project): Project = write(project.copy(updatedAt = clock()))

    /** Puts design [id] in [folder] (empty = in none). It counts as the same design: its last edit stays when it was. */
    fun setFolder(id: String, folder: String) {
        val project = (load(id) as? LoadResult.Loaded)?.project ?: throw java.io.IOException("Can't read the design")
        if (project.folder != folder) write(project.copy(folder = folder))
    }

    private fun write(saved: Project): Project {
        val dir = projectDir(saved.id)
        AtomicFiles.write(File(dir, PROJECT), ProjectJson.encode(saved), previous = File(dir, PREVIOUS))
        writeMeta(dir, ProjectMeta.of(saved))
        return saved
    }

    fun load(id: String): LoadResult {
        val dir = projectDir(id)
        if (!dir.isDirectory) return LoadResult.NotFound
        // A leftover from an interrupted save. Only an old one: a fresh one may be a save happening
        // right now (the editor's last save as Home reads the design), which deleting would break.
        AtomicFiles.tmpFor(File(dir, PROJECT)).let { tmp ->
            if (tmp.exists() && System.currentTimeMillis() - tmp.lastModified() > STALE_TMP_MS) tmp.delete()
        }

        val currentError = when (val first = read(File(dir, PROJECT))) {
            is Attempt.Ok -> return first.toLoaded(dir, recovered = false)
            is Attempt.Newer -> return first.result
            is Attempt.Failed -> first.message
        }
        return when (val second = read(File(dir, PREVIOUS))) {
            is Attempt.Ok -> second.toLoaded(dir, recovered = true)
            is Attempt.Newer -> second.result
            is Attempt.Failed -> LoadResult.Corrupt(currentError)
        }
    }

    /** Projects for the home screen, newest first. Reads only meta.json, rebuilding it if missing. */
    fun list(): List<ProjectMeta> {
        val dirs = projectsDir.listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir -> readMeta(dir) ?: rebuildMeta(dir) }
            .sortedByDescending { it.updatedAt }
    }

    /** Removes design [id]'s files for good. */
    fun delete(id: String): Boolean = projectDir(id).deleteRecursively()

    // --- Recently deleted ---

    private val trashDir = File(root, "deleted")

    /** A deleted design that can still be put back, and when it was deleted. */
    data class Trashed(val meta: ProjectMeta, val deletedAt: Long)

    /**
     * Takes design [id] off the list but keeps its files for [KEEP_DELETED_MS], so it can be put
     * back ([restore]). False when it couldn't be moved (nothing has changed then).
     */
    fun trash(id: String): Boolean {
        val from = projectDir(id)
        if (!from.isDirectory) return false
        val to = File(trashDir, from.name)
        to.deleteRecursively()
        trashDir.mkdirs()
        return runCatching {
            File(from, DELETED_AT).writeText(clock().toString())
            java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        }.onFailure { File(from, DELETED_AT).delete() }.isSuccess
    }

    /** Puts deleted design [id] back as it was. False when it's gone, or a design with its id is there again. */
    fun restore(id: String): Boolean {
        val to = projectDir(id)
        val from = File(trashDir, to.name)
        if (!from.isDirectory || to.exists()) return false
        projectsDir.mkdirs()
        return runCatching {
            java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE)
            File(to, DELETED_AT).delete()
        }.isSuccess
    }

    /** Deleted designs that can be put back, the latest first. Ones kept for [KEEP_DELETED_MS] are removed for good. */
    fun trashed(): List<Trashed> {
        val now = clock()
        return trashDir.listFiles { f -> f.isDirectory }.orEmpty().mapNotNull { dir ->
            val at = runCatching { File(dir, DELETED_AT).readText().trim().toLong() }.getOrDefault(dir.lastModified())
            if (now - at > KEEP_DELETED_MS) {
                dir.deleteRecursively()
                return@mapNotNull null
            }
            readMeta(dir)?.let { Trashed(it, at) }
        }.sortedByDescending { it.deletedAt }
    }

    fun trashedThumbnail(id: String) = File(File(trashDir, projectDir(id).name), THUMB)

    /** Removes every deleted design for good. */
    fun emptyTrash() {
        trashDir.deleteRecursively()
    }

    /** Space used on the phone, in bytes: by the designs, and by deleted ones not removed yet. */
    data class Space(val designs: Long, val deleted: Long)

    fun space() = Space(sizeOf(projectsDir), sizeOf(trashDir))

    /** How much space design [id]'s files take. */
    fun sizeOf(id: String): Long = sizeOf(projectDir(id))

    private fun sizeOf(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    // --- Saves still finishing after their editor has closed ---

    private val closing = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()

    /** [save] is design [id]'s last save, running after its editor closed. */
    fun finishing(id: String, save: kotlinx.coroutines.Job) {
        closing[id] = save
        save.invokeOnCompletion { closing.remove(id, save) }
    }

    /** Waits for design [id]'s last save, so opening it again right away never reads the one before. */
    suspend fun awaitSaved(id: String) {
        closing[id]?.join()
    }

    /** Waits for every last save. False when there was nothing to wait for. */
    suspend fun awaitAllSaved(): Boolean {
        val jobs = closing.values.toList()
        jobs.forEach { it.join() }
        return jobs.isNotEmpty()
    }

    /** Deletes asset files that [project] no longer lists. Returns how many were removed. */
    fun cleanUnusedAssetFiles(project: Project): Int {
        val keep = project.assets.values.map { it.fileName }.toSet()
        val files = assetsDir(project.id).listFiles() ?: return 0
        return files.count { f -> f.isFile && f.name !in keep && f.delete() }
    }

    /**
     * Makes a new design's files with [block]. When that fails (a full phone, most likely), whatever
     * was written for [id] is removed, so a half-made design never takes up space unseen, and the
     * failure is thrown on. Only for a design that didn't exist before.
     */
    fun <T> making(id: String, block: () -> T): T = try {
        block()
    } catch (e: Throwable) {
        runCatching { delete(id) }
        throw e
    }

    /** Copies a project's assets folder (used when duplicating a project), or just the files that [only] uses. */
    fun copyAssets(fromId: String, toId: String, only: Project? = null) {
        val from = assetsDir(fromId)
        if (!from.isDirectory) return
        val to = assetsDir(toId)
        if (only == null) {
            from.copyRecursively(to, overwrite = true)
            return
        }
        to.mkdirs()
        val used = only.usedAssetIds()
        only.assets.filterKeys { it in used }.values.map { it.fileName }.distinct().forEach { name ->
            File(from, name).takeIf { it.isFile }?.copyTo(File(to, name), overwrite = true)
        }
    }

    private fun Attempt.Ok.toLoaded(dir: File, recovered: Boolean): LoadResult.Loaded {
        val migratedFrom = loaded.fileVersion.takeIf { loaded.wasMigrated }
        if (migratedFrom != null) {
            val backup = File(dir, "project.v$migratedFrom.bak.json")
            // No room for the backup copy: the design still opens (a half copy would pass for a whole one).
            if (!backup.exists()) runCatching { source.copyTo(backup) }.onFailure { backup.delete() }
        }
        return LoadResult.Loaded(loaded.project, recovered, migratedFrom)
    }

    private fun read(file: File): Attempt {
        if (!file.isFile) return Attempt.Failed("${file.name} is missing")
        return try {
            Attempt.Ok(ProjectJson.load(file.readText(), migrator), file)
        } catch (e: NewerSchemaVersionException) {
            Attempt.Newer(LoadResult.NewerVersion(e.fileVersion, e.supportedVersion))
        } catch (e: ProjectFormatException) {
            Attempt.Failed(e.message ?: "Invalid project file")
        } catch (e: IOException) {
            Attempt.Failed(e.message ?: "Could not read ${file.name}")
        } catch (e: RuntimeException) {
            // Anything else unexpected in a file: treat it as unreadable (the previous save is tried next).
            Attempt.Failed(e.message ?: "Invalid project file")
        }
    }

    private fun readMeta(dir: File): ProjectMeta? = try {
        ProjectMeta.json.decodeFromString(ProjectMeta.serializer(), File(dir, META).readText())
    } catch (e: Exception) {
        null
    }

    private fun rebuildMeta(dir: File): ProjectMeta? {
        val loaded = load(dir.name) as? LoadResult.Loaded ?: return null
        val meta = ProjectMeta.of(loaded.project)
        runCatching { writeMeta(dir, meta) }
        return meta
    }

    private fun writeMeta(dir: File, meta: ProjectMeta) {
        AtomicFiles.write(File(dir, META), ProjectMeta.json.encodeToString(ProjectMeta.serializer(), meta))
    }

    private sealed interface Attempt {
        class Ok(val loaded: com.insula.gramtools.core.model.LoadedProject, val source: File) : Attempt
        class Newer(val result: LoadResult.NewerVersion) : Attempt
        class Failed(val message: String) : Attempt
    }

    companion object {
        const val PROJECT = "project.json"
        private const val STALE_TMP_MS = 60_000L
        const val PREVIOUS = "project.prev.json"
        const val META = "meta.json"
        const val THUMB = "thumb.webp"
        private const val DELETED_AT = "deleted-at.txt"
        /** How long a deleted design can be put back. */
        const val KEEP_DELETED_DAYS = 30
        private const val KEEP_DELETED_MS = KEEP_DELETED_DAYS * 24L * 60L * 60L * 1000L
    }
}
