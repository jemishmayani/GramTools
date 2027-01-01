package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.newId
import com.insula.gramtools.core.model.withUsedAssetsOnly
import kotlinx.serialization.Serializable
import java.io.File

/** Template categories offered when saving and browsing. */
val TemplateCategories = listOf("Reel", "Animated", "Announcement", "Quote", "Tips", "Health", "Product", "Event", "Before/after", "Personal", "Other")

/** What the browser shows about a template (the design itself is loaded only when used). */
@Serializable
data class TemplateInfo(
    val id: String,
    val name: String,
    val category: String,
    val kind: ProjectKind,
    val slideWidth: Int,
    val slideHeight: Int,
    val slideCount: Int,
    val createdAt: Long,
)

/**
 * Your saved templates, app-wide: `templates/<id>/` holds `info.json`, `design.json` (the
 * project, placeholders and roles included), its own copy of the photos in `assets/`, and a
 * thumbnail. Blocking file work: call off the main thread.
 */
class Templates(root: File) {
    private val dir = File(root, "templates")

    fun list(): List<TemplateInfo> =
        (dir.listFiles()?.toList() ?: emptyList())
            .mapNotNull { d -> runCatching { ProjectJson.json.decodeFromString(TemplateInfo.serializer(), File(d, INFO).readText()) }.getOrNull() }
            .sortedByDescending { it.createdAt }

    fun thumbnailFile(id: String) = File(File(dir, id), THUMB)

    /** Where template [id]'s own copies of its photos are kept. */
    fun assetsDir(id: String) = File(File(dir, id), ASSETS)

    /** Saves [project] as a template named [name]; its photos are copied from [assetsFrom]. */
    fun save(project: Project, name: String, category: String, assetsFrom: File, now: Long): TemplateInfo {
        val id = newId()
        val target = File(dir, id)
        try {
            return write(target, id, project, name, category, assetsFrom, now)
        } catch (e: Throwable) {
            // The phone is full, say: half a template would take space and never show.
            target.deleteRecursively()
            throw e
        }
    }

    private fun write(target: File, id: String, project: Project, name: String, category: String, assetsFrom: File, now: Long): TemplateInfo {
        target.mkdirs()
        // The caption belongs to that one post, not to every design made from the template.
        val design = project.withUsedAssetsOnly().copy(name = name, caption = "", folder = "")
        val assets = File(target, ASSETS).apply { mkdirs() }
        design.assets.values.forEach { a -> File(assetsFrom, a.fileName).takeIf { it.isFile }?.copyTo(File(assets, a.fileName), overwrite = true) }
        writeAtomically(File(target, DESIGN), ProjectJson.encode(design))
        val info = TemplateInfo(
            id = id, name = name.trim().ifBlank { "Template" }, category = category, kind = design.kind,
            slideWidth = design.slideSize.width, slideHeight = design.slideSize.height, slideCount = design.slides.size, createdAt = now,
        )
        writeAtomically(File(target, INFO), ProjectJson.json.encodeToString(TemplateInfo.serializer(), info))
        return info
    }

    fun load(id: String): Project? = runCatching { ProjectJson.decode(File(File(dir, id), DESIGN).readText()) }.getOrNull()

    fun exists(id: String): Boolean = File(File(dir, id), INFO).isFile

    /** Moves a whole template folder [from] (restored from a backup) in, under its own name. False when it can't be read. */
    internal fun adopt(from: File): Boolean {
        val ok = runCatching {
            ProjectJson.json.decodeFromString(TemplateInfo.serializer(), File(from, INFO).readText()).id == from.name &&
                ProjectJson.decode(File(from, DESIGN).readText()).id.isNotEmpty()
        }.getOrDefault(false)
        if (!ok) return false
        val target = File(dir, from.name)
        target.deleteRecursively() // only ever a leftover without its info: exists() is false for it
        from.moveTo(target)
        return true
    }

    fun rename(id: String, name: String) {
        val f = File(File(dir, id), INFO)
        val info = runCatching { ProjectJson.json.decodeFromString(TemplateInfo.serializer(), f.readText()) }.getOrNull() ?: return
        writeAtomically(f, ProjectJson.json.encodeToString(TemplateInfo.serializer(), info.copy(name = name.trim().ifBlank { info.name })))
    }

    fun delete(id: String) {
        File(dir, id).deleteRecursively()
    }

    /** A new project from template [id]: a fresh copy with its own id and copies of the photos. */
    fun instantiate(id: String, storage: ProjectStorage, now: Long): Project? {
        val design = load(id) ?: return null
        val project = design.copy(id = newId(), createdAt = now, updatedAt = now)
        return storage.making(project.id) {
            File(File(dir, id), ASSETS).takeIf { it.isDirectory }?.copyRecursively(storage.assetsDir(project.id), overwrite = true)
            storage.save(project)
        }
    }

    private fun writeAtomically(target: File, text: String) {
        AtomicFiles.write(target, text)
    }

    private companion object {
        const val INFO = "info.json"
        const val DESIGN = "design.json"
        const val ASSETS = "assets"
        const val THUMB = "thumb.webp"
    }
}
