package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LookEditsTest {
    private fun at(x: Float, y: Float) = Transform(position = Animatable(Vec2(x, y)))
    private val card = ShapeNode(id = "card", size = Size(400f, 600f), transform = at(300f, 400f), fill = Fill.Solid(Color.White))
    private val photo = ImageNode(id = "photo", size = Size(800f, 800f), transform = at(500f, 500f), assetId = "")
    private val arrow = ShapeNode(id = "arrow", size = Size(300f, 40f), transform = at(200f, 200f), shape = ShapeType.ARROW, fill = Fill.Solid(Color.Black))
    private val p = Project(id = "p", name = "P", createdAt = 0, updatedAt = 0, kind = ProjectKind.POST, slideSize = PixelSize(1080, 1080),
        slides = listOf(Slide("s")), background = Fill.Solid(Color.White), layers = listOf(card, photo, arrow))

    private fun look(id: String) = LookEdits.builtIns(p).first { it.id == id }

    @Test
    fun looksScaleWithTheLayer() {
        val q = LookEdits.apply(listOf("card", "photo", "arrow"), look("polaroid")).apply(p)
        val c = q.findNode("card") as ShapeNode
        val ph = q.findNode("photo") as ImageNode
        assertEquals(0.05f * 400f, c.border!!.width, 0.01f)
        assertEquals(0.05f * 800f, ph.border!!.width, 0.01f)
        assertNotNull(ph.shadow)
        assertEquals(arrow, q.findNode("arrow"), "arrows have no looks")
    }

    @Test
    fun noneClearsTheLook() {
        val styled = LookEdits.apply(listOf("card"), look("floating")).apply(p)
        assertTrue((styled.findNode("card") as ShapeNode).cornerRadius > 0f)
        val q = LookEdits.apply(listOf("card"), look(LookEdits.NONE)).apply(styled)
        val c = q.findNode("card") as ShapeNode
        assertEquals(0f, c.cornerRadius)
        assertNull(c.border)
        assertNull(c.shadow)
    }

    @Test
    fun aCapturedLookFitsOtherLayers() {
        val styled = LookEdits.apply(listOf("card"), look("glow")).apply(p)
        val saved = LookEdits.capture(styled, "card", "  ", "id1")!!
        assertEquals("My look", saved.name)
        val q = LookEdits.apply(listOf("photo"), saved).apply(styled)
        val ph = q.findNode("photo") as ImageNode
        assertEquals(0.12f * 800f, ph.shadow!!.blur.coerceAtMost(160f), 0.5f)
        assertEquals(0.06f * 800f, ph.cornerRadius, 0.5f)
        assertNull(LookEdits.capture(p, "arrow", "x", "id2"))
    }

    @Test
    fun everyBuiltInLookIsRecognisedOnceApplied() {
        val all = LookEdits.builtIns(p)
        assertTrue(all.size >= 20)
        assertEquals(all.size, all.map { it.id }.toSet().size, "ids are unique")
        all.forEach { look ->
            val q = LookEdits.apply(listOf("card"), look).apply(p)
            assertTrue(LookEdits.matches(q, "card", look), "${look.id} is highlighted after applying it")
            val others = all.filter { it.id != look.id && LookEdits.matches(q, "card", it) }
            assertTrue(others.isEmpty(), "${look.id} also matches ${others.map { it.id }}")
        }
    }
}
