package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.FontSource
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TypeStyle
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class TextPresetsTest {
    /** Family ids from the bundled font manifest (the module's working directory is feature/editor). */
    private val bundledIds: Set<String> by lazy {
        val manifest = File("../../core/fonts/src/main/assets/fonts/fonts.json").readText()
        Regex("\"id\"\\s*:\\s*\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toSet()
    }

    @Test
    fun everyPresetUsesABundledFont() {
        assertTrue(bundledIds.size > 20, "manifest should list the bundled families")
        (TextPresets + AnimatedTextPresets.map { it.first to it.second }).forEach { (name, style) ->
            assertEquals(FontSource.BUNDLED, style.font.source, name)
            assertTrue(style.font.family in bundledIds, "$name uses '${style.font.family}', which isn't bundled")
        }
    }

    @Test
    fun stylesScaleToTheSlideWidth() {
        val style = TypeStyle(
            size = 100f,
            stroke = Border(6f, Color.Black),
            background = TextBackground(Color.White, padding = 20f, cornerRadius = 10f, paddingLeft = 40f),
        )
        val half = style.scaledFor(1080, 540)
        assertEquals(50f, half.size)
        assertEquals(3f, half.stroke!!.width)
        assertEquals(10f, half.background!!.padding)
        assertEquals(20f, half.background!!.paddingLeft)
        assertSame(style, style.scaledFor(1080, 1080)) // same width: untouched
    }

    @Test
    fun aCopyOfAPresetNeverTakesTheNameOfOneYouHave() {
        assertEquals("My Heading", freeName("My Heading", listOf("Title")))
        // The first look was deleted: the second keeps its name.
        assertEquals("My look 1", newLookName(listOf("My look 2")))
        assertEquals("My look 3", newLookName(listOf("My look 2", "My look 1")))
        assertEquals("My Heading 3", freeName("My Heading", listOf("my heading", "My Heading 2")))
    }
}
