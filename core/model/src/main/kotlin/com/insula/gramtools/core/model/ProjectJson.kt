package com.insula.gramtools.core.model

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Converts projects to and from the project.json file format. */
object ProjectJson {
    /**
     * Bump on ANY change to the file format, add a migration to [ProjectMigrator.Default]
     * and add a frozen fixture file for the new version.
     */
    const val CURRENT_SCHEMA_VERSION = 17

    const val VERSION_KEY = "schemaVersion"

    val json: Json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = false
        classDiscriminator = "type"
        // A stray NaN or infinity (say, from a division by zero in an edit) must never stop a project
        // from saving: losing work is worse than one odd value, which loads back the same way.
        allowSpecialFloatingPointValues = true
    }

    fun encode(project: Project): String = json.encodeToString(Project.serializer(), project)

    /**
     * Reads a project file of any supported version, migrating older files in memory.
     * Nothing is written; the caller backs up the original before saving a migrated project.
     *
     * @throws NewerSchemaVersionException if the file was made by a newer GramTools.
     * @throws ProjectFormatException if the file is not a valid project.
     */
    fun load(text: String, migrator: ProjectMigrator = ProjectMigrator.Default): LoadedProject {
        val root = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: SerializationException) {
            throw ProjectFormatException("Invalid project file: ${e.message}", e)
        } ?: throw ProjectFormatException("Invalid project file: top level is not an object")

        val fileVersion = (root[VERSION_KEY] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            ?: throw ProjectFormatException("Invalid project file: missing or invalid $VERSION_KEY")
        if (fileVersion < 1) throw ProjectFormatException("Invalid project file: $VERSION_KEY $fileVersion")
        if (fileVersion > migrator.currentVersion) {
            throw NewerSchemaVersionException(fileVersion, migrator.currentVersion)
        }

        // A damaged older file can break a migration step: report it as unreadable, never crash.
        val current = try {
            if (fileVersion < migrator.currentVersion) migrator.migrate(root, fileVersion) else root
        } catch (e: RuntimeException) {
            throw ProjectFormatException("Invalid project file (could not update from version $fileVersion): ${e.message}", e)
        }
        val project = try {
            json.decodeFromJsonElement(Project.serializer(), current)
        } catch (e: SerializationException) {
            throw ProjectFormatException("Invalid project file: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw ProjectFormatException("Invalid project data: ${e.message}", e)
        }
        return LoadedProject(project, fileVersion)
    }

    /** Shortcut for [load] when only the project is needed. */
    fun decode(text: String): Project = load(text).project
}

/** A loaded project and the schema version its file was written with. */
data class LoadedProject(val project: Project, val fileVersion: Int) {
    val wasMigrated: Boolean get() = fileVersion < project.schemaVersion
}

open class ProjectFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** The file was made by a newer GramTools. It must not be opened or written. */
class NewerSchemaVersionException(val fileVersion: Int, val supportedVersion: Int) :
    ProjectFormatException("Made with a newer version of GramTools (file v$fileVersion, this app supports up to v$supportedVersion)")
