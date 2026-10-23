package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.TextNode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BuiltInTemplatesTest {
    private val all = BuiltInTemplates.all

    private fun flat(nodes: List<Node>): List<Node> = nodes.flatMap { if (it is GroupNode) listOf(it) + flat(it.children) else listOf(it) }

    @Test
    fun theLibraryHasPostsCarouselsAndStories() {
        assertEquals(12, all.count { it.kind == ProjectKind.POST })
        assertEquals(10, all.count { it.kind == ProjectKind.CAROUSEL })
        assertEquals(14, all.count { it.kind == ProjectKind.STORY }) // 8 stills + 6 in motion
        assertEquals(all.size, all.map { it.id }.toSet().size, "ids are unique")
        assertTrue(all.all { BuiltInTemplates.isBuiltIn(it.id) })
        assertTrue(all.any { it.kind == ProjectKind.POST && it.height == 1080 } && all.any { it.kind == ProjectKind.POST && it.height == 1350 })
    }

    @Test
    fun everyTemplateBuildsAndSurvivesSaving() {
        all.forEach { t ->
            val p = t.build()
            assertEquals(t.slideCount, p.slides.size, t.id)
            assertEquals(t.width, p.slideSize.width)
            assertEquals(t.height, p.slideSize.height)
            assertEquals(p, ProjectJson.decode(ProjectJson.encode(p)), "${t.id} round-trips")
            assertTrue(p.layers.isNotEmpty())
            val ids = flat(p.layers).map { it.id }
            assertEquals(ids.size, ids.toSet().size, "${t.id}: layer ids are unique")
            // Every slide has something on it.
            p.slides.indices.forEach { i ->
                val r = p.slideRect(i)
                assertTrue(p.layers.any { it.transform.position.value.x in r.left..r.right }, "${t.id} slide $i is empty")
            }
        }
    }

    @Test
    fun onlyBundledFontsAndEverythingIsBrandTagged() {
        val bundled = File("../fonts/src/main/assets/fonts").listFiles()!!.filter { it.isDirectory && it.name != "licenses" }.map { it.name }.toSet()
        assertTrue(bundled.size > 20)
        all.forEach { t ->
            flat(t.build().layers).forEach { n ->
                when (n) {
                    is TextNode -> {
                        assertTrue(n.style.font.family in bundled, "${t.id}: ${n.style.font.family} is bundled")
                        assertTrue(n.style.font.role != null, "${t.id}: text fonts carry a role")
                        assertTagged(n.style.fill, t.id)
                        n.style.background?.fill?.let { assertTagged(it, t.id) }
                    }
                    is ShapeNode -> assertTagged(n.fill, t.id)
                    is ImageNode -> assertTrue(n.placeholder && n.assetId.isEmpty(), "${t.id}: photos are spots")
                    is GroupNode, is com.insula.gramtools.core.model.CollageNode -> Unit
                }
            }
        }
    }

    private fun assertTagged(f: Fill, id: String) = when (f) {
        is Fill.Solid -> assertTrue(f.role != null, "$id: solid colors carry a role")
        is Fill.LinearGradient -> assertTrue(f.stops.all { it.role != null }, "$id: gradient stops carry a role")
        else -> Unit
    }

    @Test
    fun everyTextIsReadableOnWhatsBehindIt() {
        val problems = all.flatMap { t ->
            val p = t.build()
            flat(p.layers).filterIsInstance<TextNode>().filterNot { Legibility.isReadable(p, it) }.map { n ->
                val back = Legibility.textBackdrop(p, n)!!
                val c = ColorTheory.average(n.style.fill)!!
                "${t.id} \"${n.text.take(18)}\" ${"%.1f".format(ColorTheory.contrast(c, back))}"
            }
        }
        assertTrue(problems.isEmpty(), "Hard to read: $problems")
    }

    @Test
    fun applyingABrandRestylesATemplateAndKeepsTextReadable() {
        // A deliberately awkward brand: pale background, pale accent, mid-tone primary.
        val brand = Brand(
            colors = mapOf(
                ColorRole.PRIMARY to Color.fromHex("#FF2F6BFF"), ColorRole.SECONDARY to Color.fromHex("#FF0F766E"),
                ColorRole.ACCENT to Color.fromHex("#FFFACC15"), ColorRole.BACKGROUND to Color.fromHex("#FFFFFFFF"),
                ColorRole.TEXT to Color.fromHex("#FFFACC15"),
            ),
            heading = FontRef(family = "oswald", weight = 700),
            body = FontRef(family = "nunito"),
        )
        all.forEach { t ->
            val p = BrandEdits.apply(brand).apply(t.build())
            flat(p.layers).filterIsInstance<TextNode>().forEach { n ->
                assertTrue(n.style.font.family in setOf("oswald", "nunito"))
                assertTrue(Legibility.isReadable(p, n), "${t.id}: \"${n.text.take(18)}\" readable after Apply brand")
            }
        }
    }
}
