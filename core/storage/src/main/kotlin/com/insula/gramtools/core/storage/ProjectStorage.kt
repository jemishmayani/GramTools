package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.NewerSchemaVersionException
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectFormatException
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.ProjectMigrator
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
    fun save(project: Project): Project {
        val saved = project.copy(updatedAt = clock())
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

    fun delete(id: String): Boolean = projectDir(id).deleteRecursively()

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

    /** Copies a project's assets folder (used when duplicating a project). */
    fun copyAssets(fromId: String, toId: String) {
        val from = assetsDir(fromId)
        if (from.isDirectory) from.copyRecursively(assetsDir(toId), overwrite = true)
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
    }
}
