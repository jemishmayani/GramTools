package com.insula.gramtools.core.storage

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TemplatesTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun designWithPhoto(): Pair<com.insula.gramtools.core.model.Project, File> {
        val assets = tmp.newFolder("source-assets")
        File(assets, "a.jpg").writeBytes(byteArrayOf(1, 2, 3))
        File(assets, "unused.jpg").writeBytes(byteArrayOf(9))
        val photo = ImageNode(
            id = "i", assetId = "a", size = Size(100f, 100f), transform = Transform(position = Animatable(Vec2(50f, 50f))), placeholder = true,
        )
        val project = testProject().copy(
            layers = listOf(photo),
            assets = mapOf("a" to Asset("a", AssetType.IMAGE, "a.jpg", "a", 10, 10), "u" to Asset("u", AssetType.IMAGE, "unused.jpg", "u", 1, 1)),
        )
        return project to assets
    }

    @Test
    fun saveListAndStartAProjectFromATemplate() {
        val templates = Templates(tmp.root)
        val storage = ProjectStorage(tmp.root, clock = { 5L })
        val (design, assets) = designWithPhoto()
        val info = templates.save(design, "Launch post", "Announcement", assets, now = 100L)
        assertEquals(listOf(info), templates.list())
        assertEquals("Announcement", info.category)

        val project = assertNotNull(templates.instantiate(info.id, storage, now = 200L))
        assertNotEquals(design.id, project.id) // a fresh copy
        assertEquals("Launch post", project.name)
        assertTrue((project.layers.single() as ImageNode).placeholder) // placeholders kept
        assertTrue(File(storage.assetsDir(project.id), "a.jpg").isFile) // photo copied in
        assertEquals(setOf("a"), project.assets.keys) // unused photos left behind
    }

    @Test
    fun importedFontsAreNeverCopiedIntoATemplate() {
        val templates = Templates(tmp.root)
        val (design, assets) = designWithPhoto()
        File(assets, "MyFont.ttf").writeBytes(byteArrayOf(0, 1, 0, 0)) // an imported font lying around
        val text = com.insula.gramtools.core.model.TextNode(
            id = "t", size = Size(100f, 40f), transform = Transform(position = Animatable(Vec2(50f, 20f))), text = "Hi",
            style = com.insula.gramtools.core.model.TypeStyle(font = com.insula.gramtools.core.model.FontRef(source = com.insula.gramtools.core.model.FontSource.IMPORTED, family = "MyFont")),
        )
        val info = templates.save(design.copy(layers = design.layers + text), "Fonts", "Other", assets, now = 1L)
        val files = File(tmp.root, "templates/${info.id}").walkTopDown().filter { it.isFile }.map { it.name }.toSet()
        assertTrue(files.none { it.endsWith(".ttf") || it.endsWith(".otf") }, "no font files in $files")
        assertEquals(setOf("info.json", "design.json", "a.jpg"), files)
    }

    @Test
    fun renameAndDelete() {
        val templates = Templates(tmp.root)
        val (design, assets) = designWithPhoto()
        val info = templates.save(design, "One", "Other", assets, now = 1L)
        templates.rename(info.id, "Two")
        assertEquals("Two", templates.list().single().name)
        templates.delete(info.id)
        assertTrue(templates.list().isEmpty())
    }

    @Test
    fun aTemplateThatCantBeSavedLeavesNothingBehind() {
        val templates = Templates(tmp.root)
        val (design, assets) = designWithPhoto()
        // A folder where the design's file should be written stands for a phone with no room: it fails once the photos are copied.
        File(tmp.newFolder("design.json.tmp"), "b.jpg").writeBytes(byteArrayOf(4))
        val broken = design.copy(assets = mapOf("a" to design.assets.getValue("a").copy(fileName = "../design.json.tmp/b.jpg")))
        assertTrue(runCatching { templates.save(broken, "Half", "Other", assets, now = 1L) }.isFailure)
        assertEquals(emptyList(), File(tmp.root, "templates").list().orEmpty().toList(), "no half templates")
    }
}
