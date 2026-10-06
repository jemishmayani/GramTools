package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.FontRole
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TypeStyle
import kotlin.test.Test
import kotlin.test.assertEquals

class BrandEditsTest {
    private val void = Color.fromHex("#FF0D1114")
    private val cobalt = Color.fromHex("#FF7E9BFF")
    private val brand = Brand(
        colors = mapOf(ColorRole.BACKGROUND to void, ColorRole.PRIMARY to cobalt),
        heading = FontRef(family = "anton"),
        body = FontRef(family = "inter", weight = 500),
    )

    @Test
    fun onlyTaggedColorsAndFontsChange() {
        val tagged = rect("a", 100f, 100f, 50f, 50f).copy(fill = Fill.Solid(Color.White, role = ColorRole.PRIMARY))
        val untagged = rect("b", 200f, 100f, 50f, 50f).copy(fill = Fill.Solid(Color.White))
        val gradient = rect("c", 300f, 100f, 50f, 50f).copy(
            fill = Fill.LinearGradient(listOf(GradientStop(0f, Color.White, role = ColorRole.BACKGROUND), GradientStop(1f, Color.Black)), 0f),
        )
        val heading = TextNode(id = "t", size = com.insula.gramtools.core.model.Size(100f, 40f), transform = com.insula.gramtools.core.model.Transform(position = com.insula.gramtools.core.model.Animatable(com.insula.gramtools.core.model.Vec2(50f, 20f))), text = "Hi",
            style = TypeStyle(font = FontRef(family = "poppins", role = FontRole.HEADING)))
        val plainText = heading.copy(id = "u", style = TypeStyle(font = FontRef(family = "poppins")))
        val p = project(listOf(tagged, untagged, gradient, heading, plainText)).copy(background = Fill.Solid(Color.White, role = ColorRole.BACKGROUND))

        val q = BrandEdits.apply(brand).apply(p)
        assertEquals(cobalt, ((q.findNode("a") as ShapeNode).fill as Fill.Solid).color)
        assertEquals(Color.White, ((q.findNode("b") as ShapeNode).fill as Fill.Solid).color) // untagged: unchanged
        val stops = ((q.findNode("c") as ShapeNode).fill as Fill.LinearGradient).stops
        assertEquals(void, stops[0].color)
        assertEquals(Color.Black, stops[1].color)
        assertEquals(void, (q.background as Fill.Solid).color)
        assertEquals("anton", (q.findNode("t") as TextNode).style.font.family)
        assertEquals(FontRole.HEADING, (q.findNode("t") as TextNode).style.font.role) // stays a heading
        assertEquals("poppins", (q.findNode("u") as TextNode).style.font.family) // untagged: unchanged
        assertEquals(cobalt, q.palette[ColorRole.PRIMARY])
    }
}
