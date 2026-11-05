package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.Resize.inside
import com.insula.gramtools.core.editing.Resize.overlaps
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Pin
import com.insula.gramtools.core.model.PinEdge
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.model.Vec2
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResizeTest {
    /** The same rough measure the templates are drawn with. */
    private val measure = TextHeight { n ->
        val perLine = max(1f, n.size.width / (n.style.size * 0.55f))
        n.text.split('\n').sumOf { max(1, ceil(it.length / perLine).toInt()) } * n.style.size * n.style.lineHeight
    }

    private fun frame(p: Project, slide: Int?): Rect {
        val w = p.slideSize.width.toFloat()
        val h = p.slideSize.height.toFloat()
        return if (slide == null) Rect(0f, 0f, w * p.slides.size, h) else Rect(slide * w, 0f, (slide + 1) * w, h)
    }

    private fun clearOf(p: Project, slide: Int?): Rect {
        val c = SafeZones.clearArea(p.kind, p.slideSize.width.toFloat(), p.slideSize.height.toFloat())
        val f = frame(p, slide)
        return Rect(f.left + c.left, c.top, f.right - (p.slideSize.width - c.right), c.bottom)
    }

    private fun bounds(n: Node) = Resize.boundsOf(n)

    @Test
    fun everyTemplateFitsEveryFormat() {
        val failures = mutableListOf<String>()
        var results = 0
        for (t in BuiltInTemplates.all) {
            val p = t.build()
            for (f in CanvasFormat.entries) {
                if (Resize.formatOf(p) == f) continue
                val r = Resize.to(p, f, measure)
                results++
                val q = r.project
                fun noted(id: String, c: Resize.Concern) = r.notes.any { it.layerId == id && it.concern == c }
                val where = "${t.id} → $f"
                assertEquals(p.layers.map { it.id }, q.layers.map { it.id }, "$where: same layers in the same order")
                val texts = mutableListOf<Triple<String, Rect, Rect>>()
                for ((before, after) in p.layers.zip(q.layers)) {
                    val slide = Resize.homeSlide(p, before)
                    val old = bounds(before)
                    val new = bounds(after)
                    if (old.inside(frame(p, slide)) && !new.inside(frame(q, slide), 1.5f)) failures += "$where: ${before.name} (${before.id}) leaves the slide: $new"
                    if (before is TextNode && after is TextNode) {
                        if (after.style.size < before.style.size * Resize.MIN_TEXT - 0.01f && !noted(before.id, Resize.Concern.TOO_SMALL)) {
                            failures += "$where: ${before.id} text shrank to ${after.style.size / before.style.size}"
                        }
                        if (old.inside(frame(p, slide)) && slide != null) {
                            if (!new.inside(clearOf(q, slide), 1.5f)) failures += "$where: ${before.id} text outside the clear area: $new vs ${clearOf(q, slide)}"
                            texts += Triple(before.id, old, new)
                        }
                    }
                }
                for ((i, a) in texts.withIndex()) for (b in texts.drop(i + 1)) {
                    if (!a.second.overlaps(b.second) && a.third.overlaps(b.third) && !noted(a.first, Resize.Concern.TEXT_OVERLAPS) && !noted(b.first, Resize.Concern.TEXT_OVERLAPS)) {
                        failures += "$where: ${a.first} and ${b.first} now overlap"
                    }
                }
                // Animation timing never changes.
                assertEquals(p.layers.map { it.animation }, q.layers.map { it.animation }, "$where: animation")
                assertEquals(p.timeline, q.timeline)
            }
        }
        assertTrue(results > 100, "resized $results designs")
        assertTrue(failures.isEmpty(), "${failures.size} problems:\n" + failures.take(40).joinToString("\n"))
    }

    @Test
    fun pinnedLayersComeBackWhereTheyWere() {
        val logo = rect("logo", 1080f - 40f - 60f, 1350f - 40f - 60f, 120f, 120f).copy(pin = Pin(PinEdge.END, PinEdge.END))
        val tag = rect("tag", 40f + 100f, 40f + 30f, 200f, 60f).copy(pin = Pin(PinEdge.START, PinEdge.START))
        val mid = rect("mid", 540f, 675f, 300f, 300f).copy(pin = Pin(PinEdge.CENTER, PinEdge.CENTER))
        val p = project(listOf(logo, tag, mid), slide = PixelSize(1080, 1350))
        val there = Resize.to(p, CanvasFormat.LANDSCAPE, measure).project
        val l = bounds(there.layers[0])
        // In the corner, at the scaled distance.
        assertTrue(abs(1080f - l.right - 40f * 566f / 1080f) < 1f, "right gap $l")
        assertTrue(abs(566f - l.bottom - 40f * 566f / 1080f) < 1f, "bottom gap $l")
        val back = Resize.to(there, CanvasFormat.PORTRAIT, measure).project
        for ((a, b) in p.layers.zip(back.layers)) {
            val ra = bounds(a)
            val rb = bounds(b)
            assertTrue(abs(ra.left - rb.left) < 2f && abs(ra.top - rb.top) < 2f && abs(ra.right - rb.right) < 2f && abs(ra.bottom - rb.bottom) < 2f, "${a.id}: $ra → $rb")
        }
        assertEquals(p.layers.first().pin, back.layers.first().pin, "the pin travels with the layer")
    }

    @Test
    fun aFullPhotoFillsTheNewSlideFromItsMiddle() {
        val asset = Asset("a", AssetType.IMAGE, "a.jpg", "a", 3000, 2000)
        val photo = ImageNode(
            id = "bg", size = Size(1080f, 1080f), transform = Transform(position = Animatable(Vec2(540f, 540f))),
            assetId = "a", crop = CropMath.cover(3000, 2000, 1080f, 1080f),
        )
        val p = project(listOf(photo)).copy(assets = mapOf("a" to asset))
        val story = Resize.to(p, CanvasFormat.STORY, measure).project.layers.single() as ImageNode
        val b = bounds(story)
        assertTrue(b.inside(Rect(0f, 0f, 1080f, 1920f)) && b.width > 1079f && b.height > 1919f, "covers the Story: $b")
        // The crop has the Story's proportions (no stretching) and the same middle.
        val shown = story.crop.width * 3000f / (story.crop.height * 2000f)
        assertTrue(abs(shown - 1080f / 1920f) < 0.01f, "proportions $shown")
        assertTrue(abs((story.crop.left + story.crop.right) / 2f - 0.5f) < 0.001f)
    }

    @Test
    fun storyTextStaysClearOfTheButtons() {
        val title = text("title", "Big news today", left = 90f, top = 30f, width = 900f, size = 80f)
        val r = Resize.to(project(listOf(title)), CanvasFormat.STORY, measure)
        val b = bounds(r.project.layers.single())
        assertTrue(b.top >= 250f - 0.5f, "below the top bar: $b")
        val reel = Resize.to(project(listOf(title)), CanvasFormat.REEL, measure).project.layers.single()
        val rb = bounds(reel)
        assertTrue(rb.left >= 60f - 0.5f && rb.right <= 1080f - 120f + 0.5f && rb.top >= 250f - 0.5f, "inside the Reel's clear area: $rb")
    }

    @Test
    fun textThatNowOverlapsIsStackedWithItsGap() {
        // On a 4:5 post the title sits just above the body; on a wide post they'd meet.
        val title = text("title", "A headline", left = 90f, top = 380f, width = 900f, size = 110f)
        val body = text("body", "Some words under it that run for a couple of lines", left = 90f, top = 540f, width = 900f, size = 54f)
        val p = project(listOf(title, body), slide = PixelSize(1080, 1350))
        val r = Resize.to(p, CanvasFormat.LANDSCAPE, measure)
        val t = bounds(r.project.layers[0])
        val b = bounds(r.project.layers[1])
        assertTrue(!t.overlaps(b), "no overlap: $t / $b")
        assertTrue(b.top >= t.bottom - 1f, "the body stays under the title")
        assertTrue(b.bottom <= 566f + 1f && t.top >= -1f, "both on the slide")
        val sizes = r.project.layers.map { (it as TextNode).style.size }
        assertTrue(sizes[0] >= 110f * Resize.MIN_TEXT - 0.01f && sizes[1] >= 54f * Resize.MIN_TEXT - 0.01f, "readable: $sizes")
    }

    @Test
    fun theOriginalIsUntouchedAndCarouselsStayCarousels() {
        val p = BuiltInTemplates.all.first { it.kind == ProjectKind.CAROUSEL }.build()
        val copy = p.copy()
        val square = Resize.to(p, CanvasFormat.SQUARE, measure).project
        assertEquals(copy, p)
        assertEquals(if (p.slideSize == CanvasFormat.SQUARE.size) p.kind else ProjectKind.CAROUSEL, square.kind)
        assertEquals(p.slides, square.slides)
        val story = Resize.to(p, CanvasFormat.STORY, measure).project
        assertEquals(ProjectKind.STORY, story.kind)
        assertEquals(PixelSize(1080, 1920), story.slideSize)
        val named = Resize.asCopy(p, story, "new", "${p.name} · Story", 5L)
        assertEquals(p.id, named.resizedFrom)
        assertEquals("new", named.id)
        assertEquals(CanvasFormat.STORY, Resize.formatOf(named))
    }

    @Test
    fun scalingKeepsTheLookInProportion() {
        val shape = rect("r", 100f, 100f, 200f, 100f, corner = 20f)
        val big = shape.scaledBy(2f) as com.insula.gramtools.core.model.ShapeNode
        assertEquals(Size(400f, 200f), big.size)
        assertEquals(40f, big.cornerRadius)
        assertEquals(shape.transform.position, big.transform.position, "it stays where it is")
        val style = TypeStyle(size = 40f).scaled(1.5f)
        assertEquals(60f, style.size)
    }

    @Test
    fun aCarouselComesApartIntoOneDesignPerSlide() {
        val left = rect("a", 540f, 540f, 200f, 200f)
        val right = rect("b", 1080f + 540f, 540f, 200f, 200f)
        val across = rect("c", 1080f, 540f, 400f, 100f)
        val p = project(listOf(left, right, across), slides = 2)
        val parts = Resize.slidesApart(p)
        assertEquals(2, parts.size)
        assertEquals(listOf("a", "c"), parts[0].layers.map { it.id })
        assertEquals(listOf("b", "c"), parts[1].layers.map { it.id })
        // Moved onto the first slide; the layer across the edge shows its own half on each.
        assertEquals(540f, bounds(parts[1].layers[0]).centerX)
        assertEquals(0f, bounds(parts[1].layers[1]).centerX)
        assertTrue(parts.all { it.slides.size == 1 })
    }

    @Test
    fun postsJoinIntoACarouselAndComeApartAgain() {
        val one = project(listOf(rect("a", 540f, 540f, 200f, 200f))).copy(id = "one")
        val two = project(listOf(rect("a", 300f, 300f, 100f, 100f))).copy(id = "two", background = com.insula.gramtools.core.model.Fill.Solid(com.insula.gramtools.core.model.Color.Black))
        val c = Resize.joined(listOf(one, two), "c", "Both", 7L)!!
        assertEquals(ProjectKind.CAROUSEL, c.kind)
        assertEquals(2, c.slides.size)
        assertEquals(2, c.layers.map { it.id }.toSet().size, "fresh ids: nothing clashes")
        assertEquals(1080f + 300f, bounds(c.layers[1]).centerX)
        assertEquals(two.background, c.slides[1].background, "each keeps its own background")
        val posts = Resize.postsOf(c)
        assertEquals(listOf(ProjectKind.POST, ProjectKind.POST), posts.map { it.kind })
        assertEquals(300f, bounds(posts[1].layers.single()).centerX)
        assertEquals(null, Resize.joined(listOf(one), "x", "x", 0L), "one isn't enough")
        assertEquals(null, Resize.joined(listOf(one, two.copy(slideSize = PixelSize(1080, 1350))), "x", "x", 0L), "sizes must match")
    }

    private val Rect.centerX get() = (left + right) / 2f

    private fun text(id: String, words: String, left: Float, top: Float, width: Float, size: Float): TextNode {
        val draft = TextNode(id = id, size = Size(width, 10f), transform = Transform(position = Animatable(Vec2(0f, 0f)), pivot = Vec2(0f, 0f)), text = words, style = TypeStyle(size = size))
        val h = measure.of(draft)
        return draft.copy(size = Size(width, h), transform = draft.transform.copy(position = Animatable(Vec2(left, top))))
    }
}
