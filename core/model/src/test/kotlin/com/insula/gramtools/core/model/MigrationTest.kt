package com.insula.gramtools.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MigrationTest {

    private fun fixture(version: Int): String =
        requireNotNull(javaClass.getResource("/fixtures/project-v$version.json")) {
            "Missing frozen fixture for schema version $version"
        }.readText()

    private fun withVersion(text: String, version: JsonPrimitive?): String {
        val root = Json.parseToJsonElement(text).jsonObject
        val changed = if (version == null) root - ProjectJson.VERSION_KEY else root + (ProjectJson.VERSION_KEY to version)
        return JsonObject(changed).toString()
    }

    // --- Frozen fixtures ---

    @Test
    fun everyReleasedVersionFixtureLoads() {
        for (version in 1..ProjectJson.CURRENT_SCHEMA_VERSION) {
            val loaded = ProjectJson.load(fixture(version))
            assertEquals(version, loaded.fileVersion)
            assertEquals(ProjectJson.CURRENT_SCHEMA_VERSION, loaded.project.schemaVersion)
        }
    }

    @Test
    fun currentFixtureDecodesToFixtureProject() {
        val loaded = ProjectJson.load(fixture(ProjectJson.CURRENT_SCHEMA_VERSION))
        assertEquals(fullFixtureProject(), loaded.project)
        assertFalse(loaded.wasMigrated)
    }

    /** Fails if the file format changes without a schema version bump. */
    @Test
    fun encoderOutputMatchesCurrentFixture() {
        val encoded = Json.parseToJsonElement(ProjectJson.encode(fullFixtureProject()))
        val frozen = Json.parseToJsonElement(fixture(ProjectJson.CURRENT_SCHEMA_VERSION))
        assertEquals(frozen, encoded, "File format changed: bump CURRENT_SCHEMA_VERSION and add a migration")
    }

    // --- Version checks ---

    @Test
    fun newerVersionIsRefused() {
        val newer = ProjectJson.CURRENT_SCHEMA_VERSION + 1
        val text = withVersion(fixture(ProjectJson.CURRENT_SCHEMA_VERSION), JsonPrimitive(newer))
        val error = assertFailsWith<NewerSchemaVersionException> { ProjectJson.load(text) }
        assertEquals(newer, error.fileVersion)
        assertEquals(ProjectJson.CURRENT_SCHEMA_VERSION, error.supportedVersion)
        assertTrue("newer version of GramTools" in error.message.orEmpty())
    }

    @Test
    fun missingOrInvalidVersionIsRejected() {
        val base = fixture(ProjectJson.CURRENT_SCHEMA_VERSION)
        for (bad in listOf(null, JsonPrimitive("1"), JsonPrimitive(0), JsonPrimitive(-3), JsonPrimitive(1.5))) {
            assertFailsWith<ProjectFormatException>("schemaVersion = $bad") {
                ProjectJson.load(withVersion(base, bad))
            }
        }
        assertFailsWith<ProjectFormatException> { ProjectJson.load("[1, 2]") }
    }

    // --- Migration chain (fake versions, independent of the real schema) ---

    private fun logStep(step: Int) = Migration { json ->
        val log = json["log"]?.jsonArray ?: JsonArray(emptyList())
        JsonObject(json + ("log" to JsonArray(log + JsonPrimitive(step))))
    }

    private val fakeChain = ProjectMigrator(
        currentVersion = 4,
        migrations = mapOf(1 to logStep(1), 2 to logStep(2), 3 to logStep(3)),
    )

    @Test
    fun migrationsRunInOrderFromFileVersion() {
        val v1 = JsonObject(mapOf(ProjectJson.VERSION_KEY to JsonPrimitive(1)))
        val result = fakeChain.migrate(v1, fromVersion = 1)
        assertEquals(listOf(1, 2, 3), result["log"]!!.jsonArray.map { it.jsonPrimitive.int })
        assertEquals(4, result[ProjectJson.VERSION_KEY]!!.jsonPrimitive.int)

        val v3 = JsonObject(mapOf(ProjectJson.VERSION_KEY to JsonPrimitive(3)))
        assertEquals(listOf(3), fakeChain.migrate(v3, fromVersion = 3)["log"]!!.jsonArray.map { it.jsonPrimitive.int })
    }

    @Test
    fun currentVersionIsNotMigrated() {
        val v4 = JsonObject(mapOf(ProjectJson.VERSION_KEY to JsonPrimitive(4)))
        assertEquals(v4, fakeChain.migrate(v4, fromVersion = 4))
    }

    @Test
    fun chainWithGapsOrExtrasIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            ProjectMigrator(3, mapOf(1 to logStep(1)))
        }
        assertFailsWith<IllegalArgumentException> {
            ProjectMigrator(2, mapOf(1 to logStep(1), 2 to logStep(2)))
        }
    }

    @Test
    fun defaultChainIsComplete() {
        assertEquals(ProjectJson.CURRENT_SCHEMA_VERSION, ProjectMigrator.Default.currentVersion)
    }

    @Test
    fun loadAppliesMigrationsBeforeDecoding() {
        // Pretend version 1 called the field "title" and version 2 renamed it to "name".
        val renameTitle = Migration { json ->
            val title = json.getValue("title")
            JsonObject(json - "title" + ("name" to title))
        }
        val migrator = ProjectMigrator(currentVersion = 2, migrations = mapOf(1 to renameTitle))
        val current = Json.parseToJsonElement(ProjectJson.encode(minimalProject())).jsonObject
        val oldFile = JsonObject(
            current - "name" + ("title" to JsonPrimitive("Old name")) + (ProjectJson.VERSION_KEY to JsonPrimitive(1)),
        ).toString()

        val loaded = ProjectJson.load(oldFile, migrator)
        assertEquals("Old name", loaded.project.name)
        assertEquals(1, loaded.fileVersion)
        assertEquals(2, loaded.project.schemaVersion)
        assertTrue(loaded.wasMigrated)
    }
}
