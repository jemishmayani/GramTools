package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class V21Test {
    private fun load(version: Int) =
        ProjectJson.load(requireNotNull(javaClass.getResource("/fixtures/project-v$version.json")).readText()).project

    @Test
    fun constraintsBecomePinsOnlyWhereTheyWereSet() {
        val p = load(20)
        assertEquals(Pin(PinEdge.START, PinEdge.END, scale = true), p.layers.first { it.id == "rect-1" }.pin)
        // Everything left centered (the only thing any tool ever made) is placed automatically.
        p.layers.filter { it.id != "rect-1" }.forEach { assertNull(it.pin, it.id) }
        assertNull(p.resizedFrom)
    }

    @Test
    fun theOldScaleSettingIsACenteredPinThatScales() {
        val json = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"layers":[{"id":"a","constraints":{"horizontal":"SCALE","vertical":"CENTER"}},{"id":"b","constraints":{"horizontal":"STRETCH","vertical":"START"}}]}""",
        )
        val out = pinsFromConstraints(json).toString()
        assertEquals(
            """{"layers":[{"id":"a","pin":{"horizontal":"CENTER","vertical":"CENTER","scale":true}},{"id":"b","pin":{"horizontal":"STRETCH","vertical":"START","scale":true}}]}""",
            out,
        )
    }

    @Test
    fun aPinDefaultsToAutomaticAndScaling() {
        val pin = Pin()
        assertEquals(PinEdge.AUTO, pin.horizontal)
        assertEquals(PinEdge.AUTO, pin.vertical)
        assertEquals(true, pin.scale)
        assertEquals("project-0", load(21).resizedFrom)
    }
}
