package com.insula.gramtools.core.model

import kotlinx.serialization.json.JsonElement

import kotlinx.serialization.json.JsonArray

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Upgrades a project file's JSON from version n to n + 1. Must be a pure function. */
fun interface Migration {
    fun migrate(project: JsonObject): JsonObject
}

/**
 * Runs migrations in sequence on raw JSON. [migrations] maps each "from" version
 * to the migration that upgrades it by one; every version below [currentVersion] needs one.
 * The migrator sets schemaVersion itself after each step.
 */
class ProjectMigrator(
    val currentVersion: Int,
    private val migrations: Map<Int, Migration>,
) {
    init {
        require(currentVersion >= 1) { "Current version must be at least 1" }
        val missing = (1 until currentVersion).filter { it !in migrations }
        require(missing.isEmpty()) { "Missing migrations from versions $missing" }
        val extra = migrations.keys.filter { it !in 1 until currentVersion }
        require(extra.isEmpty()) { "Unexpected migrations from versions $extra" }
    }

    fun migrate(project: JsonObject, fromVersion: Int): JsonObject {
        require(fromVersion in 1..currentVersion) { "Cannot migrate from version $fromVersion" }
        var json = project
        for (version in fromVersion until currentVersion) {
            json = migrations.getValue(version).migrate(json)
            json = JsonObject(json + (ProjectJson.VERSION_KEY to JsonPrimitive(version + 1)))
        }
        return json
    }

    companion object {
        /** The app's real migration chain. Add one entry per schema version bump. */
        val Default = ProjectMigrator(
            currentVersion = ProjectJson.CURRENT_SCHEMA_VERSION,
            migrations = mapOf(
                // v2 adds image layers and border/shadow on shapes. Every new field has a default,
                // so v1 data needs no rewriting; the step only marks the file as v2.
                1 to Migration { it },
                // v3 adds Border.position. Existing borders default to INSIDE, which is how v2 drew them.
                2 to Migration { it },
                // v4 adds text layers. Nothing in v3 data changes.
                3 to Migration { it },
                // v5 adds gradients on borders, outlines and text boxes, per-side text-box padding,
                // more mask shapes, aspect lock and Blur as its own effect. Only the blur moves:
                // a photo's Adjustments.blur becomes a SOFT BlurEffect of the same amount.
                4 to Migration { moveImageBlur(it) as JsonObject },
                // v6 adds a blend mode to every layer; existing layers are NORMAL, as they drew before.
                5 to Migration { it },
                // v7 adds optional start/end points to linear gradients; existing ones keep spanning the area.
                6 to Migration { it },
                // v8 adds TextBackground.keepSize; existing boxes keep hugging their text.
                7 to Migration { it },
                // v9 adds optional color/font roles, placeholders and a palette; existing designs have none.
                8 to Migration { it },
                // v10 lets shadows be gradients (optional fill); existing shadows stay solid.
                9 to Migration { it },
                // v11 adds markers on parts of text; existing text has none.
                10 to Migration { it },
                // v12: highlights only in marks (Line highlight and Box become highlights; Underline/Strike become formats).
                11 to Migration { splitMarksAndFormats(it) as JsonObject },
                // v13: underline and strike get their own color/thickness; masks can keep 1:1 (off for existing photos).
                12 to Migration { splitFormatLines(it) as JsonObject },
                // v14 adds the Arrow shape (shapes get an optional arrow style).
                13 to Migration { it },
                // v15: arrow heads become shapes of their own (size per end); arrows can follow a drawn path.
                14 to Migration { arrowHeadsAsShapes(it) as JsonObject },
                // v16: text boxes can have a border, a shadow and an oval shape; existing boxes have none.
                15 to Migration { it },
                // v17: slides may have their own background, and collage layers exist; existing files have neither.
                16 to Migration { it },
                // v18: shapes and photos remember their Look; collages gain a style, tilt and cell border/shadow. Existing designs have none.
                17 to Migration { it },
                // v19: layers may animate (in, out, loop, when they're on screen) and there are new easings. Existing designs stay still.
                18 to Migration { it },
                // v20: photo layers can be video clips; designs can have music and a cover moment; assets know their length. Existing designs have none.
                19 to Migration { it },
                // v21: the unused Phase 0 constraints become an optional pin (non-default ones are kept as one); designs can say what they were resized from.
                20 to Migration { pinsFromConstraints(it) as JsonObject },
                // v22: clip sound can fade in and out, music can be muted, a repeating motion can start part way, designs keep a caption. Existing designs have none.
                21 to Migration { it },
                // v23: photos and clips can have a transition from the one before, or their background removed; designs can have voice recordings. Existing designs have none.
                22 to Migration { it },
                // v24: designs can have subtitles and a folder, and songs the moments of their beats. Existing designs have none.
                23 to Migration { it },
                // v25: photos and clips can have a filter. Existing designs have none.
                24 to Migration { it },
            ),
        )
    }
}

/**
 * v20 → v21 for every layer: `constraints` is removed. Ones left at the default (centered, which
 * no tool ever changed) become no pin; any others become the matching pin, so nothing is lost.
 */
internal fun pinsFromConstraints(e: JsonElement): JsonElement = when (e) {
    is JsonArray -> JsonArray(e.map(::pinsFromConstraints))
    is JsonObject -> {
        val walked = JsonObject(e.mapValues { (_, v) -> pinsFromConstraints(v) })
        val c = walked["constraints"] as? JsonObject
        if (c == null) walked else {
            val h = (c["horizontal"] as? JsonPrimitive)?.content ?: "CENTER"
            val v = (c["vertical"] as? JsonPrimitive)?.content ?: "CENTER"
            // SCALE meant "grow with the slide": a centered pin that scales.
            fun edge(s: String) = JsonPrimitive(if (s in setOf("START", "END", "STRETCH")) s else "CENTER")
            val pin = if (h == "CENTER" && v == "CENTER") JsonNull else JsonObject(
                mapOf("horizontal" to edge(h), "vertical" to edge(v), "scale" to JsonPrimitive(true)),
            )
            JsonObject(walked - "constraints" + ("pin" to pin))
        }
    }
    else -> e
}

/**
 * v4 → v5: image layers' `adjust.blur` becomes the separate `blur` effect (SOFT, same amount).
 * The old field is removed from every layer, so nothing is left that no longer draws.
 */
internal fun moveImageBlur(e: JsonElement): JsonElement = when (e) {
    is JsonArray -> JsonArray(e.map(::moveImageBlur))
    is JsonObject -> {
        val walked = JsonObject(e.mapValues { (_, v) -> moveImageBlur(v) })
        val adjust = walked["adjust"] as? JsonObject
        if (adjust == null || "blur" !in adjust) {
            walked
        } else {
            val amount = (adjust["blur"] as? JsonPrimitive)?.content?.toFloatOrNull() ?: 0f
            val withoutOld = walked + ("adjust" to JsonObject(adjust - "blur"))
            val isImage = (walked["type"] as? JsonPrimitive)?.content == "image"
            JsonObject(
                if (isImage && amount > 0f) {
                    withoutOld + ("blur" to JsonObject(mapOf("type" to JsonPrimitive("SOFT"), "amount" to JsonPrimitive(amount))))
                } else {
                    withoutOld
                },
            )
        }
    }
    else -> e
}

/**
 * v11 → v12 for every text layer: a whole-text `style.highlight` becomes a highlight mark over
 * all the text; Underline/Strike marks become formats; Box marks become highlights; marks lose
 * their `style`; every text layer gets `formats`.
 */
internal fun splitMarksAndFormats(e: JsonElement): JsonElement = when (e) {
    is JsonArray -> JsonArray(e.map(::splitMarksAndFormats))
    is JsonObject -> {
        val walked = JsonObject(e.mapValues { (_, v) -> splitMarksAndFormats(v) })
        if ((walked["type"] as? JsonPrimitive)?.content != "text") walked else {
            val text = (walked["text"] as? JsonPrimitive)?.content ?: ""
            val marks = mutableListOf<JsonElement>()
            val formats = mutableListOf<JsonElement>()
            val style = walked["style"] as? JsonObject
            val hl = style?.get("highlight") as? JsonObject
            if (hl != null && text.isNotEmpty()) {
                val fill = (hl["fill"] as? JsonObject) ?: JsonObject(mapOf("type" to JsonPrimitive("solid"), "color" to (hl["color"] ?: JsonPrimitive("#FFFACC15"))))
                marks += JsonObject(mapOf(
                    "id" to JsonPrimitive("hl-" + ((walked["id"] as? JsonPrimitive)?.content ?: "text")),
                    "start" to JsonPrimitive(0), "end" to JsonPrimitive(text.length), "fill" to fill,
                    "padX" to (hl["padding"] ?: JsonPrimitive(8f)), "cornerRadius" to JsonPrimitive(0f),
                ))
            }
            (walked["marks"] as? JsonArray)?.forEach { m ->
                val mo = m as? JsonObject ?: return@forEach
                when ((mo["style"] as? JsonPrimitive)?.content) {
                    "UNDERLINE", "STRIKE" -> {
                        val solid = (mo["fill"] as? JsonObject)?.takeIf { (it["type"] as? JsonPrimitive)?.content == "solid" }?.get("color")
                        val under = (mo["style"] as JsonPrimitive).content == "UNDERLINE"
                        formats += JsonObject(buildMap {
                            put("id", mo["id"] ?: JsonPrimitive("f"))
                            put("start", mo["start"] ?: JsonPrimitive(0))
                            put("end", mo["end"] ?: JsonPrimitive(0))
                            put("underline", JsonPrimitive(under))
                            put("strike", JsonPrimitive(!under))
                            if (solid != null) put("lineColor", solid)
                            put("lineThickness", mo["size"] ?: JsonPrimitive(1f))
                        })
                    }
                    else -> marks += JsonObject(mo - "style")
                }
            }
            val newStyle = if (style != null && "highlight" in style) JsonObject(style + ("highlight" to JsonNull)) else style
            JsonObject(walked + buildMap {
                if (newStyle != null) put("style", newStyle)
                put("marks", JsonArray(marks))
                put("formats", JsonArray(formats))
            })
        }
    }
    else -> e
}

/** v12 → v13: a format's shared line color and thickness become separate underline and strike settings. */
internal fun splitFormatLines(e: JsonElement): JsonElement = when (e) {
    is JsonArray -> JsonArray(e.map(::splitFormatLines))
    is JsonObject -> {
        val walked = JsonObject(e.mapValues { (_, v) -> splitFormatLines(v) })
        val formats = walked["formats"] as? JsonArray
        if (formats == null) walked else JsonObject(walked + ("formats" to JsonArray(formats.map { f ->
            val fo = f as? JsonObject ?: return@map f
            val color = fo["lineColor"]
            val thick = fo["lineThickness"]
            JsonObject(fo - "lineColor" - "lineThickness" + buildMap {
                if (color != null) { put("underlineColor", color); put("strikeColor", color) }
                if (thick != null) { put("underlineThickness", thick); put("strikeThickness", thick) }
            })
        })))
    }
    else -> e
}

/** v14 → v15: an arrow's startHead/endHead/headSize become start/end head styles. */
internal fun arrowHeadsAsShapes(e: JsonElement): JsonElement = when (e) {
    is JsonArray -> JsonArray(e.map(::arrowHeadsAsShapes))
    is JsonObject -> {
        val walked = JsonObject(e.mapValues { (_, v) -> arrowHeadsAsShapes(v) })
        val arrow = walked["arrow"] as? JsonObject
        if (arrow == null) walked else {
            val size = arrow["headSize"] ?: JsonPrimitive(3.5f)
            fun head(key: String, default: String) = JsonObject(mapOf(
                "shape" to (arrow[key] ?: JsonPrimitive(default)),
                "size" to size,
            ))
            JsonObject(walked + ("arrow" to JsonObject(
                arrow - "startHead" - "endHead" - "headSize" +
                    mapOf("start" to head("startHead", "NONE"), "end" to head("endHead", "TRIANGLE")),
            )))
        }
    }
    else -> e
}
