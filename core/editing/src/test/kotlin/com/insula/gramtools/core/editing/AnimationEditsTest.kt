package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Motion
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AnimationEditsTest {
    private fun text(id: String, y: Float, size: Float, words: String, box: Boolean = false) = TextNode(
        id = id, text = words, size = Size(800f, size * 1.4f),
        transform = Transform(position = Animatable(Vec2(540f, y))),
        style = TypeStyle(size = size, fill = Fill.Solid(Color.Black), background = if (box) TextBackground(Color.Black) else null),
    )

    @Test
    fun theFirstAnimationGivesAStillDesignALength() {
        val p = project(listOf(rect("a", 540f, 540f, 200f, 200f)))
        assertEquals(0L, p.timeline.durationMs)
        val q = AnimationEdits.set(listOf("a"), MotionSlot.IN, Motion("fade")).apply(p)
        assertEquals(AnimationEdits.DEFAULT_LENGTH_MS, q.timeline.durationMs)
        assertEquals("fade", q.findNode("a")!!.animation!!.enter!!.preset)
        // Nothing to change: the same project (no undo step).
        assertSame(q, AnimationEdits.set(listOf("a"), MotionSlot.IN, Motion("fade")).apply(q))
        // Removing the only motion leaves no animation on the layer.
        assertNull(AnimationEdits.set(listOf("a"), MotionSlot.IN, null).apply(q).findNode("a")!!.animation)
    }

    @Test
    fun changingASettingKeepsTheOthers() {
        val p = AnimationEdits.set(listOf("a"), MotionSlot.OUT, Motion("rise", durationMs = 600, strength = 1.5f)).apply(project(listOf(rect("a", 540f, 540f, 200f, 200f))))
        val q = AnimationEdits.change(listOf("a"), MotionSlot.OUT) { it.copy(durationMs = 300) }.apply(p)
        val m = q.findNode("a")!!.animation!!.exit!!
        assertEquals(300L, m.durationMs)
        assertEquals(1.5f, m.strength)
    }

    @Test
    fun lengthAndTimeOnScreen() {
        val p = AnimationEdits.set(listOf("a"), MotionSlot.IN, Motion("fade")).apply(project(listOf(rect("a", 540f, 540f, 200f, 200f))))
        val q = AnimationEdits.setWindow("a", 1000, 4000).apply(p)
        assertEquals(LayerAnimation(enter = Motion("fade"), startMs = 1000, endMs = 4000), q.findNode("a")!!.animation)
        // A shorter design keeps the layer inside it.
        val short = AnimationEdits.setLength(3000).apply(q)
        assertEquals(3000L, short.timeline.durationMs)
        assertEquals(1000L, short.findNode("a")!!.animation!!.startMs)
        assertNull(short.findNode("a")!!.animation!!.endMs, "runs to the (new) end")
        assertEquals(AnimationEdits.MAX_LENGTH_MS, AnimationEdits.setLength(999_999).apply(q).timeline.durationMs)
        // Remove all: still again.
        val still = AnimationEdits.clearAll.apply(q)
        assertEquals(0L, still.timeline.durationMs)
        assertNull(still.findNode("a")!!.animation)
    }

    @Test
    fun animateDesignStaggersEveryLayerInReadingOrder() {
        val p = project(listOf(
            rect("bg", 540f, 540f, 1080f, 1080f),
            text("cta", 950f, 40f, "Shop now", box = true),
            text("body", 600f, 36f, "A longer line of supporting text for the post"),
            text("title", 200f, 96f, "Big news"),
            rect("dot", 900f, 120f, 60f, 60f),
        ))
        for (style in AnimationEdits.DesignStyle.entries) {
            val q = AnimationEdits.animateDesign(style).apply(p)
            fun delay(id: String) = q.findNode(id)!!.animation!!.enter!!.delayMs
            assertEquals(0L, delay("bg"), "$style: the backdrop first")
            assertTrue(delay("dot") < delay("title") || delay("title") < delay("body"), "$style: top down")
            assertTrue(delay("title") < delay("body"), "$style: headline before body")
            assertTrue(delay("body") < delay("cta"), "$style: the button last")
            val lastIn = q.layers.maxOf { it.animation!!.enter!!.let { m -> m.delayMs + m.durationMs } }
            assertTrue(q.timeline.durationMs >= lastIn + 1000L, "$style: long enough to see everything arrive")
        }
        assertEquals(AnimationEdits.Role.HEADLINE, AnimationEdits.roleOf(p, p.findNode("title")!!))
        assertEquals(AnimationEdits.Role.BUTTON, AnimationEdits.roleOf(p, p.findNode("cta")!!))
        assertEquals(AnimationEdits.Role.BACKDROP, AnimationEdits.roleOf(p, p.findNode("bg")!!))
    }

    @Test
    fun theCatalogOffersTextPresetsOnlyForTextAndSkipsArrivalOnlyOnesWhenLeaving() {
        assertTrue(MotionCatalog.presetsFor(MotionSlot.IN, text = false).none { it.textOnly })
        assertTrue(MotionCatalog.presetsFor(MotionSlot.IN, text = true).any { it.id == "typewriter" })
        assertTrue(MotionCatalog.presetsFor(MotionSlot.OUT, text = true).none { it.id == "bounce" || it.id == "stamp" })
        assertTrue(MotionCatalog.presetsFor(MotionSlot.LOOP, text = true).none { it.id == "flow" || it.id == "point" })
    }
}

class AnimatedTemplatesTest {
    @Test
    fun animatedTemplatesArriveAndPlay() {
        val animated = BuiltInTemplates.all.filter { it.category == BuiltInTemplates.ANIMATED }
        assertEquals(8, animated.size)
        for (t in animated) {
            val p = t.build()
            assertTrue(p.timeline.durationMs >= AnimationEdits.MIN_LENGTH_MS, "${t.name} has a length")
            assertTrue(p.layers.all { it.animation?.enter != null }, "${t.name}: every layer arrives")
        }
    }
}

class SmartMotionTest {
    private val line = rect("line", 300f, 200f, 400f, 10f)
    private val arrow = com.insula.gramtools.core.model.ShapeNode(
        id = "arrow", size = com.insula.gramtools.core.model.Size(500f, 80f), shape = com.insula.gramtools.core.model.ShapeType.ARROW,
        transform = com.insula.gramtools.core.model.Transform(position = com.insula.gramtools.core.model.Animatable(com.insula.gramtools.core.model.Vec2(540f, 700f))),
        fill = com.insula.gramtools.core.model.Fill.Solid(com.insula.gramtools.core.model.Color.Black),
        arrow = com.insula.gramtools.core.model.ArrowStyle(line = com.insula.gramtools.core.model.LineStyle.DASHED),
    )
    private val leftBox = rect("left", 200f, 540f, 120f, 120f)
    private val rightBox = rect("right", 880f, 540f, 120f, 120f)
    private val p = project(listOf(line, arrow, leftBox, rightBox))

    @Test
    fun eachKindOfLayerGetsMotionsThatSuitIt() {
        assertEquals(MotionCatalog.ObjectKind.LINE, MotionCatalog.kindOf(line))
        assertEquals(MotionCatalog.ObjectKind.DASHED_ARROW, MotionCatalog.kindOf(arrow))
        assertEquals("unroll", MotionCatalog.presetsFor(MotionSlot.IN, MotionCatalog.ObjectKind.LINE).first().id)
        assertEquals("draw", MotionCatalog.presetsFor(MotionSlot.IN, MotionCatalog.ObjectKind.ARROW).first().id)
        assertEquals("flow", MotionCatalog.presetsFor(MotionSlot.LOOP, MotionCatalog.ObjectKind.DASHED_ARROW).first().id)
        assertTrue(MotionCatalog.presetsFor(MotionSlot.LOOP, MotionCatalog.ObjectKind.ARROW).none { it.id == "flow" }, "a solid arrow has no dashes to flow")
        assertEquals("ken-burns", MotionCatalog.presetsFor(MotionSlot.LOOP, MotionCatalog.ObjectKind.PHOTO).first().id)
        // A horizontal line unrolls sideways only.
        val unroll = MotionCatalog.preset("unroll")!!
        assertEquals(listOf(com.insula.gramtools.core.model.MotionDirection.LEFT, com.insula.gramtools.core.model.MotionDirection.RIGHT), MotionCatalog.directionsFor(unroll, line))
    }

    @Test
    fun eachLayerGetsItsOwnTunedMotion() {
        val slide = MotionCatalog.preset("slide")!!
        val q = AnimationEdits.setSmart(listOf("left", "right"), MotionSlot.IN, slide).apply(p)
        val l = q.findNode("left")!!.animation!!.enter!!
        val r = q.findNode("right")!!.animation!!.enter!!
        assertEquals(com.insula.gramtools.core.model.MotionDirection.RIGHT, l.direction, "the left one comes in from the left")
        assertEquals(com.insula.gramtools.core.model.MotionDirection.LEFT, r.direction, "the right one from the right")
        assertTrue(l.delayMs != r.delayMs, "staggered")
        // Leaving, each goes back out its own side.
        val out = AnimationEdits.setSmart(listOf("left"), MotionSlot.OUT, slide).apply(p).findNode("left")!!.animation!!.exit!!
        assertEquals(com.insula.gramtools.core.model.MotionDirection.LEFT, out.direction)
        // Restagger spaces them out evenly.
        val spaced = AnimationEdits.restagger(listOf("left", "right"), MotionSlot.IN, 300).apply(q)
        assertEquals(300L, AnimationEdits.staggerOf(spaced, listOf("left", "right"), MotionSlot.IN))
    }

    @Test
    fun animateDesignDrawsArrowsAndUnrollsLines() {
        val q = AnimationEdits.animateDesign(AnimationEdits.DesignStyle.CALM).apply(p)
        assertEquals("draw", q.findNode("arrow")!!.animation!!.enter!!.preset)
        assertEquals("unroll", q.findNode("line")!!.animation!!.enter!!.preset)
    }
}
