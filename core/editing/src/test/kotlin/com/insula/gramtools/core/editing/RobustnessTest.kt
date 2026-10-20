package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.Affine
import com.insula.gramtools.core.editing.geometry.Handle
import com.insula.gramtools.core.editing.geometry.allNodes
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.resized
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.ArrowHead
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TextMark
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Throws thousands of random edits (including odd values: tiny, huge, zero-size, out-of-range
 * selections) at varied designs. Every edit must succeed, leave only finite numbers, and survive
 * saving and loading unchanged. Fixed seeds keep failures reproducible.
 */
class RobustnessTest {
    private val measure = TextHeight { n -> maxOf(1, (n.text.length + 9) / 10) * n.style.size * n.style.lineHeight }

    private val photo = Asset("a1", AssetType.IMAGE, "a1.jpg", "sha", 1600, 900)
    private val unknownSize = Asset("a2", AssetType.IMAGE, "a2.jpg", "sha2", 0, 0)

    private fun Random.f(from: Float, to: Float) = from + nextFloat() * (to - from)

    /** A value that is sometimes ordinary and sometimes awkward. */
    private fun Random.wild(): Float = when (nextInt(8)) {
        0 -> 0f
        1 -> 0.0001f
        2 -> -f(0f, 500f)
        3 -> f(2000f, 50000f)
        else -> f(1f, 1000f)
    }

    private fun Random.at() = Vec2(f(-200f, 1300f), f(-200f, 1600f))

    private fun startProject(r: Random): Project {
        val layers = mutableListOf<Node>()
        repeat(r.nextInt(3, 9)) { i ->
            layers += when (r.nextInt(5)) {
                0 -> Edits.newShape(ShapeType.entries[r.nextInt(ShapeType.entries.size)], r.at(), r.f(10f, 600f), Fill.Solid(Color.Black), id = "s$i")
                1 -> TextEdits.newText(r.at(), r.f(50f, 800f), r.f(8f, 200f), measure, id = "t$i").let { t ->
                    t.copy(text = "Hello big world number $i", marks = listOf(TextMark(start = 0, end = 5)))
                }
                2 -> ImageNode(
                    id = "i$i", size = Size(r.f(20f, 800f), r.f(20f, 800f)),
                    transform = Transform(position = Animatable(r.at()), rotation = Animatable(r.f(-180f, 180f))),
                    assetId = if (r.nextBoolean()) photo.id else unknownSize.id,
                    mask = MaskShape.entries[r.nextInt(MaskShape.entries.size)],
                    crop = ImageCrop(0.1f, 0.05f, 0.9f, 0.95f),
                    flipX = r.nextBoolean(),
                    maskSquare = r.nextBoolean(),
                )
                3 -> TextEdits.shapeToText("x$i", measure).apply(
                    project(listOf(Edits.newShape(ShapeType.ELLIPSE, r.at(), r.f(40f, 500f), Fill.Solid(Color.White), id = "x$i"))),
                ).layers.single()
                else -> GroupNode(
                    id = "g$i", size = Size(300f, 300f),
                    transform = Transform(position = Animatable(r.at()), rotation = Animatable(r.f(-45f, 45f)), scale = Animatable(Vec2(r.f(0.5f, 2f), r.f(0.5f, 2f)))),
                    children = listOf(
                        rect("g${i}a", 50f, 50f, 80f, 40f, rotation = r.f(0f, 90f)),
                        rect("g${i}b", 200f, 150f, 60f, 60f),
                    ),
                )
            }
        }
        return project(layers, slides = r.nextInt(1, 4)).copy(assets = mapOf(photo.id to photo, unknownSize.id to unknownSize))
    }

    private fun randomCommand(r: Random, p: Project): Pair<String, Command> {
        val ids = p.allNodes().map { it.id }
        fun pick(): String = if (ids.isEmpty() || r.nextInt(12) == 0) "missing" else ids[r.nextInt(ids.size)]
        fun some(): List<String> = List(r.nextInt(0, 4)) { pick() }.distinct()
        val id = pick()
        return when (r.nextInt(26)) {
            0 -> "move" to Edits.moveBy(some(), Vec2(r.wild(), r.wild()))
            1 -> "frame" to Edits.setFrame(id, x = r.wild(), y = r.wild(), width = r.wild(), height = r.wild(), rotation = r.f(-720f, 720f))
            2 -> "delete" to Edits.delete(some())
            3 -> "duplicate" to some().let { s -> Edits.duplicate(s, s.map { "d" + r.nextLong() }) }
            4 -> "group" to Edits.group(some(), "G" + r.nextLong())
            5 -> "ungroup" to Edits.ungroup(id)
            6 -> "arrange" to Edits.arrange(some(), Arrange.entries[r.nextInt(4)])
            7 -> "align" to Edits.align(some(), Alignment.entries[r.nextInt(6)])
            8 -> "distribute" to Edits.distribute(some(), Axis.entries[r.nextInt(2)])
            9 -> "opacity" to Edits.setOpacity(some(), r.f(-1f, 2f))
            10 -> "corner" to Edits.setCornerRadius(some(), r.wild())
            11 -> "text" to TextEdits.setText(id, listOf("", "a", "Hello", "x".repeat(r.nextInt(0, 300)), "two\nlines").random(r), measure)
            12 -> "width" to TextEdits.setWidth(id, r.wild(), measure)
            13 -> "format" to TextEdits.toggleFormat(id, listOf(r.nextInt(-5, 40) to r.nextInt(-5, 60)), TextEdits.FormatKind.entries[r.nextInt(4)])
            14 -> "mark" to TextEdits.addMark(id, TextMark(start = r.nextInt(-3, 30), end = r.nextInt(-3, 40)))
            15 -> "box" to TextEdits.setBoxSizeKept(some(), r.nextBoolean(), measure)
            16 -> "style" to TextEdits.setStyle(some(), measure) {
                it.copy(
                    size = r.f(1f, 400f), curve = r.f(-1f, 1f), lineHeight = r.f(0.5f, 3f),
                    background = if (r.nextBoolean()) null else TextBackground(Color.White, padding = r.f(0f, 500f), keepSize = r.nextBoolean(), ellipse = r.nextBoolean()),
                )
            }
            17 -> "shapeToText" to TextEdits.shapeToText(id, measure)
            18 -> "resizeFrame" to CropMath.resizeFrame(id, r.wild(), r.wild())
            19 -> "squareFrame" to ImageEdits.update(listOf(id)) { CropMath.squareFrame(it).copy(maskSquare = true) }
            20 -> "replacePhoto" to ImageEdits.replace(id, if (r.nextBoolean()) photo else unknownSize)
            21 -> "border" to ImageEdits.setBorder(some(), if (r.nextBoolean()) null else Border(r.f(0f, 80f), Color.Black))
            22 -> "shadow" to ImageEdits.setShadow(some(), if (r.nextBoolean()) null else Shadow(Color.Black, blur = r.f(0f, 80f)))
            23 -> "resizeGesture" to Command { q ->
                val n = q.findNode(id) ?: return@Command q
                val handle = Handle.entries[r.nextInt(Handle.entries.size)]
                val sized = when (n) {
                    is TextNode -> TextEdits.resizedText(n, Affine.Identity, handle, r.at(), measure)
                    is ImageNode -> resized(n, Affine.Identity, handle, r.at(), keepAspect = r.nextBoolean()).let { s ->
                        if (n.inShape && !handle.isCorner) CropMath.keepPhotoScale(n, s as ImageNode, -handle.hx, -handle.hy) else s
                    }
                    else -> resized(n, Affine.Identity, handle, r.at(), keepAspect = r.nextBoolean())
                }
                Edits.replace(sized).apply(q)
            }
            24 -> "arrow" to ArrowEdits.update(some()) { a ->
                val drawn = ArrowEdits.customPath(a).copy(smoothness = r.f(0f, 1f))
                drawn.copy(end = drawn.end.copy(shape = ArrowHead.entries[r.nextInt(ArrowHead.entries.size)]))
            }
            else -> "crop" to Command { q ->
                val n = q.findNode(id) as? ImageNode ?: return@Command q
                val edged = CropMath.cropEdge(n, r.nextInt(-1, 2), r.nextInt(-1, 2), r.wild(), r.wild())
                val panned = edged.copy(crop = CropMath.pan(edged.crop, edged.size.width, edged.size.height, r.wild(), r.wild()))
                val zoomed = panned.copy(crop = CropMath.zoom(panned.crop, r.f(0.1f, 10f), r.nextFloat(), r.nextFloat()))
                q.updateNode(id) { CropMath.trimPercent(zoomed, r.f(0f, 60f), r.f(0f, 60f), r.f(0f, 60f), r.f(0f, 60f)) }
            }
        }
    }

    private fun assertSane(p: Project, after: String) {
        fun ok(v: Float, what: String) = assertTrue(v.isFinite(), "$what is $v after $after")
        p.allNodes().forEach { n ->
            ok(n.size.width, "${n.id} width"); ok(n.size.height, "${n.id} height")
            val t = n.transform
            ok(t.position.value.x, "${n.id} x"); ok(t.position.value.y, "${n.id} y")
            ok(t.rotation.value, "${n.id} rotation")
            ok(t.scale.value.x, "${n.id} scale"); ok(t.scale.value.y, "${n.id} scale")
            if (n is TextNode) {
                ok(n.style.size, "${n.id} text size")
                n.marks.forEach { m -> assertTrue(m.start in 0..n.text.length && m.end in 0..n.text.length || m.end <= m.start, "mark outside text after $after") }
            }
            if (n is ShapeNode) n.arrow?.points?.forEach { ok(it.x, "arrow point"); ok(it.y, "arrow point") }
        }
        val ids = p.allNodes().map { it.id }
        assertEquals(ids.size, ids.toSet().size, "duplicate ids after $after")
    }

    @Test
    fun randomEditsNeverBreakTheDesign() {
        for (seed in 1..40) {
            val r = Random(seed)
            var p = startProject(r)
            repeat(120) { step ->
                val (name, cmd) = randomCommand(r, p)
                p = try {
                    cmd.apply(p)
                } catch (e: Exception) {
                    throw AssertionError("seed $seed step $step: '$name' threw $e", e)
                }
                assertSane(p, "seed $seed step $step '$name'")
            }
            // Saving and loading gives back exactly the same design.
            val back = ProjectJson.load(ProjectJson.encode(p)).project
            assertEquals(p, back, "seed $seed: save/load changed the design")
        }
    }

    @Test
    fun gradientsAndStopsStayValidAfterRandomEdits() {
        val r = Random(7)
        repeat(500) {
            val n = r.nextInt(2, 8)
            val stops = List(n) { GradientStop(r.nextFloat(), Color(r.nextInt())) }.sortedBy { it.offset }
            val fill = Fill.LinearGradient(stops, angleDegrees = r.f(-720f, 720f))
            val json = ProjectJson.json.encodeToString(Fill.serializer(), fill)
            assertEquals(fill, ProjectJson.json.decodeFromString(Fill.serializer(), json))
        }
    }

    @Test
    fun cropsLandingAHairPastTheEdgeAreAccepted() {
        // 0.7 + 0.3 in floats can be 1.0000001; that must not crash.
        val c = ImageCrop(0.7f, 0f, 0.7f + 0.3f + 1e-6f, 1f)
        assertTrue(c.right > 1f || c.right == 1f)
        val n = ImageNode(id = "i", size = Size(300f, 900f), transform = Transform(position = Animatable(Vec2(0f, 0f))), assetId = "a", crop = ImageCrop(0.7f, 0f, 1f, 1f))
        val wider = CropMath.keepPhotoScale(n, n.copy(size = Size(301f, 900f)), 1, 0)
        assertTrue(wider.crop.right <= 1f + ImageCrop.EPSILON)
        assertEquals(ImageCrop.Full, CropMath.cover(0, 0, 100f, 100f)) // unknown photo size
    }
}
