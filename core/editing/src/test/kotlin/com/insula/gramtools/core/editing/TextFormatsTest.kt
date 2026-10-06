package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TextFormatsTest {
    private val measure = TextHeight { it.style.size * 1.2f }

    private fun text(): com.insula.gramtools.core.model.Project {
        val t = TextEdits.newText(Vec2(500f, 500f), 600f, 40f, measure, id = "t")
        return TextEdits.setText("t", "Big summer sale", measure).apply(project(listOf(t)))
    }

    private fun formats(p: com.insula.gramtools.core.model.Project) = (p.findNode("t") as TextNode).formats

    @Test
    fun boldAndUnderlineCombineOnSeparateWords() {
        var p = text()
        p = TextEdits.toggleFormat("t", 0, 3, TextEdits.FormatKind.BOLD).apply(p) // "Big"
        p = TextEdits.toggleFormat("t", 11, 15, TextEdits.FormatKind.BOLD).apply(p) // "sale"
        p = TextEdits.toggleFormat("t", 11, 15, TextEdits.FormatKind.UNDERLINE).apply(p) // "sale" also underlined
        val f = formats(p)
        assertEquals(listOf(0 to 3, 11 to 15), f.map { it.start to it.end })
        assertTrue(f[0].bold && !f[0].underline)
        assertTrue(f[1].bold && f[1].underline)
    }

    @Test
    fun togglingAgainRemovesAndFormatsFollowEdits() {
        var p = TextEdits.toggleFormat("t", 0, 15, TextEdits.FormatKind.ITALIC).apply(text())
        p = TextEdits.toggleFormat("t", 4, 10, TextEdits.FormatKind.ITALIC).apply(p) // "summer" back to normal
        assertEquals(listOf(0 to 4, 10 to 15), formats(p).map { it.start to it.end })
        p = TextEdits.setText("t", "The big summer sale", measure).apply(p)
        assertEquals(listOf(0 to 8, 14 to 19), formats(p).map { it.start to it.end }) // shifted with the words
    }
}
