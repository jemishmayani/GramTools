package com.insula.gramtools.core.render

import com.insula.gramtools.core.editing.BuiltInTemplates
import com.insula.gramtools.core.editing.TextEdits
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every built-in template measures and draws as a thumbnail, in its own proportions, and isn't blank. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class BuiltInTemplatesRenderTest {
    @Test
    fun everyBuiltInTemplateDraws() {
        val measurer = TextMeasurer(null)
        BuiltInTemplates.all.forEach { t ->
            val p = TextEdits.remeasureAll(t.build()) { measurer.height(it) }
            val bmp = Thumbnails.render(p, widthPx = 120)
            assertEquals((120f * t.height / t.width).roundToInt(), bmp.height, t.id)
            val pixels = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
            assertTrue(pixels.toSet().size > 2, "${t.id} draws something")
        }
    }
}
