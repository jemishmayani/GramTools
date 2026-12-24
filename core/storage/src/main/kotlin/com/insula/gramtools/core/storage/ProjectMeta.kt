package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The small summary the home screen reads instead of the full document. */
@Serializable
data class ProjectMeta(
    val id: String,
    val name: String,
    val kind: ProjectKind,
    val slideSize: PixelSize,
    val slideCount: Int,
    val updatedAt: Long,
    /** The folder Home shows it in; empty = none. */
    val folder: String = "",
) {
    companion object {
        fun of(project: Project) = ProjectMeta(
            id = project.id,
            name = project.name,
            kind = project.kind,
            slideSize = project.slideSize,
            slideCount = project.slides.size,
            updatedAt = project.updatedAt,
            folder = project.folder,
        )

        /** meta.json is a rebuildable cache, so unknown keys are tolerated. */
        internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    }
}
