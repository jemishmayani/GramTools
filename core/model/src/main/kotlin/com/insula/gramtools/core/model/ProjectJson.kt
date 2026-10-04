package com.insula.gramtools.core.model

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Converts projects to and from the project.json file format. */
object ProjectJson {
    /** Bump on any change to the file format (see the schema versioning rules). */
    const val CURRENT_SCHEMA_VERSION = 1

    val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        classDiscriminator = "type"
    }

    fun encode(project: Project): String = json.encodeToString(Project.serializer(), project)

    /** @throws ProjectFormatException if the text is not a valid current-version project. */
    fun decode(text: String): Project = try {
        json.decodeFromString(Project.serializer(), text)
    } catch (e: SerializationException) {
        throw ProjectFormatException("Invalid project file: ${e.message}", e)
    } catch (e: IllegalArgumentException) {
        throw ProjectFormatException("Invalid project data: ${e.message}", e)
    }
}

class ProjectFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)
