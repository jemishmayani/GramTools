package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoCollageTest {
    private fun photo(id: String) = Asset(id, AssetType.IMAGE, "$id.jpg", id, 3000, 4000)
    private fun video(id: String, ms: Long) = Asset(id, AssetType.VIDEO, "$id.mp4", id, 1080, 1920, durationMs = ms, hasAudio = true)

    private fun made() = SmartCollage.create(
        "c", Vec2(540f, 960f), Size(1080f, 1920f), listOf(photo("p1"), video("v1", 6_000), photo("p2"), video("v2", 10_000)),
    ).apply(project(slide = PixelSize(1080, 1920)))

    @Test
    fun aCollageOfPhotosAndVideosPlaysTheVideosAsClips() {
        val p = made()
        val c = p.findNode("c") as CollageNode
        val clips = c.cells.filter { it.video != null }
        assertEquals(setOf("v1", "v2"), clips.map { it.assetId }.toSet())
        assertTrue(c.cells.filter { it.assetId.startsWith("p") }.all { it.video == null }, "photos stay photos")
        assertTrue(clips.all { it.video!!.loop }, "shorter clips loop until the longest ends")
        assertEquals(1, clips.count { !it.video!!.muted }, "one sound at a time")
        assertEquals(10_000L, p.timeline.durationMs, "as long as the longest clip")
    }

    @Test
    fun aVideoPutInAnEmptyCellLoopsQuietly() {
        val two = CollageEdits.create("c", Vec2(540f, 960f), Size(1080f, 1920f), CollageLayouts.forPhotos(2).first().layout, listOf(video("v1", 6_000)))
            .apply(project(slide = PixelSize(1080, 1920)))
        val empty = (two.findNode("c") as CollageNode).cells.first { it.assetId.isEmpty() }
        val p = VideoEdits.fill(empty.id, video("v2", 8_000)).apply(two)
        val cell = (p.findNode("c") as CollageNode).cells.first { it.assetId == "v2" }
        assertTrue(cell.video!!.loop)
        assertTrue(cell.video!!.muted, "the first clip already has the sound")
        assertEquals(8_000L, p.timeline.durationMs)
        // A photo in its place leaves no clip behind.
        val back = ImageEdits.replace(cell.id, photo("p9")).apply(p)
        assertNull((back.findNode("c") as CollageNode).cells.first { it.id == cell.id }.video)
    }
}
