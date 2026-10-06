package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.MarkStyle
import com.insula.gramtools.core.model.TextMark
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextMarksTest {
    private val measure = TextHeight { it.style.size * 1.2f }

    @Test
    fun marksFollowTheirWordsWhenTextChanges() {
        val old = "Big summer sale"
        val sale = TextMark(id = "m", start = 11, end = 15) // "sale"
        val big = TextMark(id = "b", start = 0, end = 3) // "Big"
        // Typing before the marked word shifts it; the mark before the edit stays.
        val inserted = TextEdits.marksAfterEdit(listOf(big, sale), old, "Big hot summer sale")
        assertEquals(0 to 3, inserted[0].start to inserted[0].end)
        assertEquals("sale", "Big hot summer sale".substring(inserted[1].start, inserted[1].end))
        // Deleting the marked word drops its mark.
        val removed = TextEdits.marksAfterEdit(listOf(big, sale), old, "Big summer ")
        assertEquals(listOf("b"), removed.map { it.id })
    }

    @Test
    fun addChangeAndRemoveMarks() {
        val t = TextEdits.newText(Vec2(500f, 500f), 600f, 40f, measure, id = "t")
        var p = TextEdits.setText("t", "Hello world", measure).apply(project(listOf(t)))
        p = TextEdits.addMark("t", TextMark(id = "m", start = 6, end = 11)).apply(p)
        p = TextEdits.updateMark("t", "m") { it.copy(style = MarkStyle.UNDERLINE, angle = -3f) }.apply(p)
        val mark = (p.findNode("t") as TextNode).marks.single()
        assertEquals(MarkStyle.UNDERLINE, mark.style)
        assertEquals(-3f, mark.angle)
        p = TextEdits.removeMark("t", "m").apply(p)
        assertTrue((p.findNode("t") as TextNode).marks.isEmpty())
    }
}
