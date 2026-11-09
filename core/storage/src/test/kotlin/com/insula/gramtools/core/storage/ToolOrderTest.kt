package com.insula.gramtools.core.storage

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ToolOrderTest {
    @Test
    fun defaultFollowsTheCatalog() {
        val o = ToolOrder()
        assertTrue(o.isDefault)
        assertEquals(ToolCatalog.groups.map { it.id }, o.groupOrder())
        assertEquals(listOf("align", "spacing", "curve"), o.toolOrder("paragraph"))
    }

    @Test
    fun movingGroupsAndTools() {
        val o = ToolOrder().moveGroup("arrange", -1).moveTool("paragraph", "curve", -1)
        val groups = o.groupOrder()
        assertTrue(groups.indexOf("arrange") < groups.indexOf("motion"))
        assertEquals(listOf("align", "curve", "spacing"), o.toolOrder("paragraph"))
        // Can't move past the ends.
        assertEquals(o, o.copy(groups = o.groupOrder()).let { o })
        assertEquals(o.groupOrder(), o.moveGroup(groups.first(), -1).groupOrder())
    }

    @Test
    fun toolsMissingFromASavedOrderKeepTheirDefaultPlaceAtTheEnd() {
        val o = ToolOrder(tools = mapOf("paragraph" to listOf("curve")))
        assertEquals(listOf("curve", "align", "spacing"), o.toolOrder("paragraph"))
    }

    @Test
    fun similarToolsShareAGroup() {
        fun groupOf(tool: String, among: Set<String>) = ToolCatalog.groups.filter { it.id in among }.single { g -> g.tools.any { it.id == tool } }.id
        val photo = setOf("clip", "edit", "color", "style", "motion", "arrange", "object", "template")
        // Photo look tools sit together; placing tools sit together.
        assertEquals(setOf("style"), setOf("looks", "border", "corners", "shadow", "opacity").map { groupOf(it, photo) }.toSet())
        assertEquals(setOf("arrange"), setOf("position", "size", "rotate", "align", "pin").map { groupOf(it, photo) }.toSet())
        assertEquals(setOf("edit"), setOf("replace", "crop", "flip", "mask").map { groupOf(it, photo) }.toSet())
        val text = setOf("text", "text_color", "paragraph", "box", "style", "motion", "arrange", "object", "template")
        assertEquals(setOf("text_color"), setOf("color", "highlight", "outline").map { groupOf(it, text) }.toSet())
        // No tool appears twice in a group, and every group has a name.
        ToolCatalog.groups.forEach { g ->
            assertEquals(g.tools.size, g.tools.map { it.id }.toSet().size, g.id)
            assertTrue(g.label.isNotBlank())
        }
    }
}
