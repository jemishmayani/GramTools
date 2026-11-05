package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Pin
import com.insula.gramtools.core.model.PinEdge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PinEditsTest {
    @Test
    fun pinsAreSetClearedAndTravelWithCopies() {
        val p = project(listOf(rect("a", 100f, 100f, 50f, 50f), rect("b", 300f, 300f, 50f, 50f)))
        val corner = Pin(PinEdge.END, PinEdge.END)
        val pinned = PinEdits.set(listOf("a", "b"), corner).apply(p)
        assertEquals(corner, pinned.findNode("a")!!.pin)
        assertEquals(corner, pinned.findNode("b")!!.pin)
        // Automatic everywhere is the same as no pin.
        assertNull(PinEdits.set(listOf("a"), Pin()).apply(pinned).findNode("a")!!.pin)
        assertNull(PinEdits.set(listOf("a"), null).apply(pinned).findNode("a")!!.pin)
        // A duplicate keeps it.
        val copy = Edits.duplicate(listOf("a"), listOf("c")).apply(pinned)
        assertEquals(corner, copy.findNode("c")?.pin)
    }
}
