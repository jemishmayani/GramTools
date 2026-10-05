package com.insula.gramtools.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ProjectJsonTest {

    @Test
    fun fullProjectRoundTripsExactly() {
        val original = fullFixtureProject()
        assertEquals(original, ProjectJson.decode(ProjectJson.encode(original)))
    }

    @Test
    fun minimalProjectRoundTripsExactly() {
        val original = minimalProject()
        assertEquals(original, ProjectJson.decode(ProjectJson.encode(original)))
    }

    @Test
    fun everyFillTypeRoundTrips() {
        val fills = listOf(
            Fill.Solid(Color.Black),
            Fill.LinearGradient(listOf(GradientStop(0f, Color.Black), GradientStop(1f, Color.White)), 90f),
            Fill.RadialGradient(listOf(GradientStop(0f, Color.Black), GradientStop(1f, Color.White))),
            Fill.ImageFill("a1", ImageFit.CONTAIN, blurRadius = 12f),
        )
        for (fill in fills) {
            val project = minimalProject().copy(background = fill)
            assertEquals(project, ProjectJson.decode(ProjectJson.encode(project)), "Fill $fill")
        }
    }

    @Test
    fun encodingWritesSchemaVersionAndDefaults() {
        val obj = Json.parseToJsonElement(ProjectJson.encode(minimalProject())).jsonObject
        assertEquals(ProjectJson.CURRENT_SCHEMA_VERSION, obj["schemaVersion"]!!.jsonPrimitive.int)
        assertTrue("layers" in obj && "assets" in obj && "timeline" in obj)
    }

    @Test
    fun nodesAndFillsUseTypeDiscriminators() {
        val obj = Json.parseToJsonElement(ProjectJson.encode(fullFixtureProject())).jsonObject
        val layers = obj["layers"]!!.jsonArray
        assertEquals("shape", layers[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("group", layers[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("linear", obj["background"]!!.jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun colorsAreStoredAsHexStrings() {
        val obj = Json.parseToJsonElement(ProjectJson.encode(minimalProject())).jsonObject
        assertEquals("#FFFFFFFF", obj["background"]!!.jsonObject["color"]!!.jsonPrimitive.content)
    }

    @Test
    fun unknownNodeTypeFailsWithClearError() {
        val text = mutate(ProjectJson.encode(fullFixtureProject())) { root ->
            val layers = root["layers"]!!.jsonArray
            val badLayer = JsonObject(layers[0].jsonObject + ("type" to JsonPrimitive("hologram")))
            root + ("layers" to JsonArray(listOf(badLayer) + layers.drop(1)))
        }
        val error = assertFailsWith<ProjectFormatException> { ProjectJson.decode(text) }
        assertTrue("hologram" in error.message.orEmpty(), "Message should name the unknown type: ${error.message}")
    }

    @Test
    fun unknownKeyFails() {
        val text = mutate(ProjectJson.encode(minimalProject())) { it + ("surprise" to JsonPrimitive(1)) }
        assertFailsWith<ProjectFormatException> { ProjectJson.decode(text) }
    }

    @Test
    fun invalidColorFails() {
        val text = ProjectJson.encode(minimalProject()).replace("#FFFFFFFF", "white")
        assertFailsWith<ProjectFormatException> { ProjectJson.decode(text) }
    }

    @Test
    fun invalidDataFails() {
        val text = mutate(ProjectJson.encode(minimalProject())) {
            it + ("slides" to JsonArray(emptyList()))
        }
        assertFailsWith<ProjectFormatException> { ProjectJson.decode(text) }
    }

    @Test
    fun malformedJsonFails() {
        assertFailsWith<ProjectFormatException> { ProjectJson.decode("{not json") }
    }

    private fun mutate(text: String, change: (JsonObject) -> Map<String, JsonElement>): String =
        JsonObject(change(Json.parseToJsonElement(text).jsonObject)).toString()

    @Test
    fun projectsWithAnOddNumberStillSave() {
        // A NaN anywhere (e.g. from a division by zero) must not block saving.
        val odd = minimalProject().copy(timeline = Timeline(durationMs = 0, fps = 30), layers = listOf(
            ShapeNode(
                id = "s", size = Size(10f, 10f), transform = Transform(position = Animatable(Vec2(Float.NaN, 5f))),
                fill = Fill.Solid(Color.Black),
            ),
        ))
        val back = ProjectJson.decode(ProjectJson.encode(odd))
        assertTrue(back.layers.single().transform.position.value.x.isNaN())
    }
}
