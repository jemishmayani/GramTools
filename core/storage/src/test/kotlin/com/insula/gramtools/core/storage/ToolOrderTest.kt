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
        assertEquals(listOf("animate", "transition", "length"), o.toolOrder("motion"))
    }

    @Test
    fun movingGroupsAndTools() {
        val o = ToolOrder().moveGroup("arrange", -1).moveTool("motion", "length", -1)
        val groups = o.groupOrder()
        assertTrue(groups.indexOf("arrange") < groups.indexOf("motion"))
        assertEquals(listOf("animate", "length", "transition"), o.toolOrder("motion"))
        // Can't move past the ends.
        assertEquals(o, o.copy(groups = o.groupOrder()).let { o })
        assertEquals(o.groupOrder(), o.moveGroup(groups.first(), -1).groupOrder())
    }

    @Test
    fun toolsMissingFromASavedOrderKeepTheirDefaultPlaceAtTheEnd() {
        val o = ToolOrder(tools = mapOf("motion" to listOf("length")))
        assertEquals(listOf("length", "animate", "transition"), o.toolOrder("motion"))
    }

    @Test
    fun similarToolsShareAGroup() {
        fun groupOf(tool: String, among: Set<String>) = ToolCatalog.groups.filter { it.id in among }.single { g -> g.tools.any { it.id == tool } }.id
        val photo = setOf("clip", "edit", "style", "motion", "arrange", "object")
        // What changes the picture sits together, what goes around it too, and what places it.
        assertEquals(setOf("edit"), setOf("filters", "adjust", "crop", "replace", "flip", "blur").map { groupOf(it, photo) }.toSet())
        assertEquals(setOf("style"), setOf("looks", "border", "corners", "shadow", "mask", "opacity").map { groupOf(it, photo) }.toSet())
        assertEquals(setOf("arrange"), setOf("position", "size", "rotate", "align", "arrange", "pin").map { groupOf(it, photo) }.toSet())
        val text = setOf("text", "effects", "motion", "arrange", "object")
        assertEquals(setOf("text"), setOf("styles", "font", "color", "format", "spacing").map { groupOf(it, text) }.toSet())
        assertEquals(setOf("effects"), setOf("highlight", "outline", "shadow", "fill").map { groupOf(it, text) }.toSet())
        // No tool appears twice in a group, and every group has a name.
        ToolCatalog.groups.forEach { g ->
            assertEquals(g.tools.size, g.tools.map { it.id }.toSet().size, g.id)
            assertTrue(g.label.isNotBlank())
        }
    }
}
