package com.insula.gramtools.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class V12Test {
    @Test
    fun lineHighlightAndUnderlineMarksConvert() {
        val v11 = Json.parseToJsonElement(
            """{"layers":[{"type":"text","id":"t","text":"Hello world",
               "style":{"highlight":{"color":"#FFFACC15","padding":12.0}},
               "marks":[{"id":"u","start":6,"end":11,"style":"UNDERLINE","fill":{"type":"solid","color":"#FFFF0000"},"size":2.0},
                        {"id":"h","start":0,"end":5,"style":"HIGHLIGHT"}]}]}""",
        ).jsonObject
        val text = (splitMarksAndFormats(v11) as JsonObject)["layers"]!!.jsonArray[0].jsonObject
        val marks = text["marks"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("hl-t", "h"), marks.map { it["id"]!!.jsonPrimitive.content }) // whole-text highlight first
        assertEquals(11, marks[0]["end"]!!.jsonPrimitive.content.toInt())
        assertTrue(marks.none { "style" in it })
        val format = text["formats"]!!.jsonArray.single().jsonObject
        assertEquals("true", format["underline"]!!.jsonPrimitive.content)
        assertEquals("\"#FFFF0000\"", format["lineColor"].toString())
        assertEquals("null", text["style"]!!.jsonObject["highlight"].toString())
    }

    @Test
    fun sharedLineSettingsSplitIntoUnderlineAndStrike() {
        val v12 = Json.parseToJsonElement("""{"formats":[{"id":"f","start":0,"end":3,"underline":true,"lineColor":"#FFFF0000","lineThickness":2.0}]}""").jsonObject
        val f = (splitFormatLines(v12) as JsonObject)["formats"]!!.jsonArray[0].jsonObject
        assertEquals("\"#FFFF0000\"", f["underlineColor"].toString())
        assertEquals("\"#FFFF0000\"", f["strikeColor"].toString())
        assertEquals("2.0", f["underlineThickness"].toString())
        assertTrue("lineColor" !in f && "lineThickness" !in f)
    }
}
