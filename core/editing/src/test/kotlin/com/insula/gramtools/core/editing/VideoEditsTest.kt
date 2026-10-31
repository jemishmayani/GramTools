package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class VideoEditsTest {
    private val clip = Asset("v", AssetType.VIDEO, "v.mp4", "v", 1080, 1920, durationMs = 12_000, hasAudio = true)
    private val slide = Rect(0f, 0f, 1080f, 1920f)

    @Test
    fun aClipCoversTheSlideAndGivesTheDesignItsLength() {
        val p = VideoEdits.add(clip, slide, "a").apply(project(slide = com.insula.gramtools.core.model.PixelSize(1080, 1920)))
        val n = p.findNode("a") as ImageNode
        assertTrue(n.isVideo)
        assertEquals(1080f, n.size.width)
        assertEquals(12_000L, p.timeline.durationMs)
        // Twice as fast: it still fits (the design never shrinks on its own).
        val fast = VideoEdits.change(listOf("a"), { it.copy(speed = 2f) }).apply(p)
        assertEquals(12_000L, fast.timeline.durationMs)
        // A very long clip stops at the longest design.
        val long = clip.copy(id = "l", fileName = "l.mp4", durationMs = 600_000)
        assertEquals(AnimationEdits.MAX_LENGTH_MS, VideoEdits.add(long, slide, "b").apply(p).timeline.durationMs)
    }

    @Test
    fun splittingMakesTwoLayersThatPlayAsOne() {
        val p = VideoEdits.add(clip, slide, "a").apply(project(slide = com.insula.gramtools.core.model.PixelSize(1080, 1920)))
        val q = VideoEdits.split("a", 4000, "b").apply(p)
        val a = q.findNode("a") as ImageNode
        val b = q.findNode("b") as ImageNode
        assertEquals(4000L, a.animation!!.endMs)
        assertEquals(4000L, a.video!!.trimEndMs)
        assertEquals(4000L, b.animation!!.startMs)
        assertEquals(4000L, b.video!!.trimStartMs)
        // Every moment shows the same clip moment as before the split.
        for (t in listOf(0L, 3999L, 4000L, 9000L)) {
            val before = (p.findNode("a") as ImageNode).video!!.sourceAt(t, 12_000)
            val layer = if (t < 4000L) a else b
            assertEquals(before, layer.video!!.sourceAt(t - (layer.animation?.startMs ?: 0L), 12_000), "at $t")
        }
        assertSame(p, VideoEdits.split("a", 50, "c").apply(p), "too close to the start")
    }
}

class MusicEditsTest {
    private val song = Asset("s", AssetType.AUDIO, "s.m4a", "s", durationMs = 200_000)

    @Test
    fun musicFitsTheDesignAndGivesAStillOneALength() {
        val still = MusicEdits.set(song, "t").apply(project())
        assertEquals(MusicEdits.STILL_LENGTH_MS, still.timeline.durationMs)
        assertEquals(MusicEdits.STILL_LENGTH_MS, still.audio.single().trimEndMs, "cut to the design")
        val louder = MusicEdits.change { it.copy(volume = 0.5f) }.apply(still)
        assertEquals(0.5f, louder.audio.single().volume)
        assertTrue(MusicEdits.remove.apply(louder).audio.isEmpty())
        assertTrue("s" in still.assets)
    }
}

class PhotosToReelTest {
    private fun photo(i: Int) = Asset("p$i", AssetType.IMAGE, "p$i.jpg", "p$i", 3000, 4000)

    @Test
    fun photosShareTheSongAndHandOverToEachOther() {
        val song = Asset("s", AssetType.AUDIO, "s.m4a", "s", durationMs = 20_000)
        val p = CarouselMaker.photosToReel((1..5).map(::photo), song, 0L)
        assertEquals(com.insula.gramtools.core.model.ProjectKind.REEL, p.kind)
        assertEquals(20_000L, p.timeline.durationMs) // 5 × 4 s
        val windows = p.layers.map { it.animation!!.startMs to it.animation!!.endMs }
        assertEquals(listOf(0L, 4000L, 8000L, 12_000L, 16_000L), windows.map { it.first })
        assertTrue(windows.dropLast(1).all { (s, e) -> e!! > s + 4000L }, "each stays until the next has faded in")
        assertEquals(null, windows.last().second)
        assertEquals("s", p.audio.single().assetId)
        // Without a song: 2.5 s each.
        assertEquals(5 * CarouselMaker.REEL_PHOTO_MS, CarouselMaker.photosToReel((1..5).map(::photo), null, 0L).timeline.durationMs)
    }
}
