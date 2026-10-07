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
        assertEquals(listOf("align", "spacing", "curve"), o.toolOrder("lines"))
    }

    @Test
    fun movingGroupsAndTools() {
        val o = ToolOrder().moveGroup("layout", -1).moveTool("lines", "curve", -1)
        val groups = o.groupOrder()
        assertTrue(groups.indexOf("layout") < groups.indexOf("look"))
        assertEquals(listOf("align", "curve", "spacing"), o.toolOrder("lines"))
        // Can't move past the ends.
        assertEquals(o, o.copy(groups = o.groupOrder()).let { o })
        assertEquals(o.groupOrder(), o.moveGroup(groups.first(), -1).groupOrder())
    }

    @Test
    fun toolsMissingFromASavedOrderKeepTheirDefaultPlaceAtTheEnd() {
        val o = ToolOrder(tools = mapOf("lines" to listOf("curve")))
        assertEquals(listOf("curve", "align", "spacing"), o.toolOrder("lines"))
    }
}
