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
        assertEquals(8, all.count { it.kind == ProjectKind.STORY })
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
    fun applyingABrandRestylesATemplate() {
        val brand = Brand(
            colors = ColorRole.entries.associateWith { Color.fromHex("#FF123456") },
            heading = FontRef(family = "oswald", weight = 700),
            body = FontRef(family = "nunito"),
        )
        all.forEach { t ->
            val p = BrandEdits.apply(brand).apply(t.build())
            flat(p.layers).filterIsInstance<TextNode>().forEach { n ->
                assertTrue(n.style.font.family in setOf("oswald", "nunito"))
                val c = (n.style.fill as Fill.Solid).color
                assertEquals(0xFF123456.toInt(), c.argb or 0xFF000000.toInt(), "${t.id}: text recolored")
                n.style.background?.let { b -> assertEquals(0xFF123456.toInt(), b.color.argb or 0xFF000000.toInt(), "${t.id}: text box recolored") }
            }
        }
    }
}
