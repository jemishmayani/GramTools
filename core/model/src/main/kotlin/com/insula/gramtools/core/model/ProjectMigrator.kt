package com.insula.gramtools.core.model

import kotlinx.serialization.json.JsonElement

import kotlinx.serialization.json.JsonArray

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
            ),
        )
    }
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
