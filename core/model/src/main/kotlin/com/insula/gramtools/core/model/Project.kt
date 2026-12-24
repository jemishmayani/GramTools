package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * A GramTools design: one artboard split into equal-width slides.
 * A single post, story or reel is a one-slide artboard.
 */
@Serializable
data class Project(
    val schemaVersion: Int = ProjectJson.CURRENT_SCHEMA_VERSION,
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val kind: ProjectKind,
    val slideSize: PixelSize,
    val slides: List<Slide>,
    /** Spans the whole artboard. */
    val background: Fill,
    /** Bottom to top. */
    val layers: List<Node> = emptyList(),
    val assets: Map<String, Asset> = emptyMap(),
    val timeline: Timeline = Timeline(),
    /** v9: the design's brand colors by role (empty when the design has none). */
    val palette: Map<ColorRole, Color> = emptyMap(),
    /** v20: music under the design (one track for now). */
    val audio: List<AudioTrack> = emptyList(),
    /** v20: the moment used for the design's thumbnail and its Reel cover. */
    val coverMs: Long = 0,
    /** v21: the design this one was resized from, when it was. */
    val resizedFrom: String? = null,
    /** v22: the words to post with it: caption and hashtags. */
    val caption: String = "",
    /** v23: voice recordings over the design, each playing once from its own moment. */
    val voice: List<AudioTrack> = emptyList(),
    /** v24: words shown over it, line after line. */
    val subtitles: Subtitles? = null,
    /** v24: the folder Home keeps it in; empty = none. */
    val folder: String = "",
) {
    init {
        require(slides.isNotEmpty()) { "A project needs at least one slide" }
        require(slides.map { it.id }.toSet().size == slides.size) { "Slide ids must be unique" }
    }

    val artboardWidth: Int get() = slideSize.width * slides.size
    val artboardHeight: Int get() = slideSize.height

    /** The rectangle slide [index] occupies on the artboard. */
    fun slideRect(index: Int): Rect {
        require(index in slides.indices) { "No slide at index $index" }
        val left = (index * slideSize.width).toFloat()
        return Rect(left, 0f, left + slideSize.width, slideSize.height.toFloat())
    }

    fun artboardRect(): Rect = Rect(0f, 0f, artboardWidth.toFloat(), artboardHeight.toFloat())
}

@Serializable
enum class ProjectKind { POST, STORY, REEL, CAROUSEL }

@Serializable
data class Slide(
    val id: String,
    /** v17: this slide's own background; null shows the project's shared [Project.background]. */
    val background: Fill? = null,
)

/** durationMs = 0 means a static design. */
@Serializable
data class Timeline(val durationMs: Long = 0, val fps: Int = 30) {
    init {
        require(durationMs >= 0) { "Duration cannot be negative" }
        require(fps > 0) { "FPS must be positive" }
    }
}

/** A media file copied into the project folder (used from Phase 2). */
@Serializable
data class Asset(
    val id: String,
    val type: AssetType,
    val fileName: String,
    val sha256: String,
    val width: Int = 0,
    val height: Int = 0,
    /** v20: a video or audio file's length. */
    val durationMs: Long = 0,
    /** v20: whether a video has sound. */
    val hasAudio: Boolean = false,
)

@Serializable
enum class AssetType { IMAGE, VIDEO, AUDIO }

/** Generates a new unique id. Ids are never reused. */
fun newId(): String = UUID.randomUUID().toString()
