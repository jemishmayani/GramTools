package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ShapeNode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LookKnobsTest {
    private val p = project(listOf(rect("card", 500f, 500f, 400f, 600f)))

    @Test
    fun everyBuiltInLookHasItsOwnSettingsAndNoneHasNone() {
        assertEquals(emptyList(), LookKnobs.forLook(LookEdits.NONE))
        assertEquals(emptyList(), LookKnobs.forLook(null))
        assertNull(LookKnobs.forLook("a-saved-look"), "saved looks show all settings")
        val builtIns = LookEdits.builtIns(p).filter { it.id != LookEdits.NONE }
        builtIns.forEach { look -> assertTrue(LookKnobs.forLook(look.id)!!.isNotEmpty(), "${look.id} has settings") }
        // Different looks offer different settings.
        val labels = builtIns.map { l -> LookKnobs.forLook(l.id)!!.map { it.label } }.toSet()
        assertTrue(labels.size >= 8)
    }

    @Test
    fun applyingRemembersTheLookAndSettingsReadBackWhatTheyWrite() {
        LookEdits.builtIns(p).filter { it.id != LookEdits.NONE }.forEach { look ->
            val styled = LookEdits.apply(listOf("card"), look).apply(p)
            val node = styled.findNode("card") as ShapeNode
            assertEquals(look.id, node.look)
            LookKnobs.forLook(look.id)!!.forEach { k ->
                when (k) {
                    is Knob.Slider -> {
                        val v = (k.range.start + k.range.endInclusive) * 0.37f
                        assertEquals(v, k.get(k.set(node, v)), 0.002f, "${look.id} ${k.label}")
                    }
                    is Knob.Angle -> assertEquals(120f, k.get(k.set(node, 120f)), 0.5f, "${look.id} ${k.label}")
                    is Knob.Paint -> {
                        val f = Fill.Solid(Color.fromHex("#FF336699"))
                        val got = k.get(k.set(node, f)) as Fill.Solid
                        assertEquals(0x336699, got.color.argb and 0xFFFFFF, "${look.id} ${k.label}")
                    }
                    is Knob.Choice -> k.options.indices.forEach { i -> assertEquals(i, k.get(k.set(node, i)), "${look.id} ${k.label} ${k.options[i]}") }
                }
            }
        }
        val cleared = LookEdits.apply(listOf("card"), LookEdits.builtIns(p).first()).apply(p)
        assertNull((cleared.findNode("card") as ShapeNode).look)
    }

    @Test
    fun everyFrameCanSitInsideOnOrOutsideTheEdgeAndFramesAgreeByDefault() {
        val bordered = LookEdits.builtIns(p).filter { it.border != null }
        bordered.forEach { look ->
            assertTrue(LookKnobs.forLook(look.id)!!.any { it.id == "border-position" }, "${look.id} lets you place its frame")
        }
        // The Frames group wraps the photo: all of them sit outside it, so the photo stays whole.
        val frames = LookEdits.builtInGroups(p).single { it.name == "Frames" }.looks
        assertEquals(setOf(com.insula.gramtools.core.model.BorderPosition.OUTSIDE), frames.map { it.border!!.position }.toSet())
    }

    @Test
    fun aSoftShadowFallsStraightDownUntilItIsAngled() {
        val look = LookEdits.builtIns(p).single { it.id == "floating" }
        val node = LookEdits.apply(listOf("card"), look).apply(p).findNode("card") as ShapeNode
        val knobs = LookKnobs.forLook("floating")!!
        val falls = knobs.single { it.id == "shadow-falls" } as Knob.Choice
        val angle = knobs.single { it.id == "shadow-angle" } as Knob.Angle
        assertEquals(0, falls.get(node), "straight down by default")
        assertTrue(!angle.showWhen(node), "no direction to set while it falls straight down")
        val angled = falls.set(node, 1)
        assertTrue(angle.showWhen(angled))
        assertEquals(45f, angle.get(angled), 0.5f)
        val turned = angle.set(angled, 150f)
        assertEquals(150f, angle.get(turned), 0.5f)
        // Lifting it keeps its direction.
        val lift = knobs.single { it.id == "lift" } as Knob.Slider
        assertEquals(150f, angle.get(lift.set(turned, 0.2f)), 0.5f)
        assertEquals(0, falls.get(falls.set(turned, 0)))
    }
}
