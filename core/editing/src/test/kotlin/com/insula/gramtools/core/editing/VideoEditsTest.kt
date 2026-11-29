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

    @Test
    fun draggingAClipsStartTrimsItWithoutMovingThePictures() {
        val p = VideoEdits.add(clip, slide, "a").apply(project(slide = com.insula.gramtools.core.model.PixelSize(1080, 1920)))
        val base = p.findNode("a") as ImageNode
        val q = VideoEdits.trimHead(base, 3000).apply(p)
        val a = q.findNode("a") as ImageNode
        assertEquals(3000L, a.animation!!.startMs)
        assertEquals(3000L, a.video!!.trimStartMs)
        // The same clip moment shows at every design moment it's still on screen.
        for (t in listOf(3000L, 7000L, 11_000L)) assertEquals(base.video!!.sourceAt(t, 12_000), a.video!!.sourceAt(t - 3000L, 12_000), "at $t")
        // Dragging back past the clip's first frame stops there; it can't pass the end either.
        val back = VideoEdits.trimHead(a, -500).apply(q).findNode("a") as ImageNode
        assertEquals(0L, back.video!!.trimStartMs)
        assertEquals(null, back.animation, "back to the start: no window left")
        val far = VideoEdits.trimHead(base, 20_000).apply(p).findNode("a") as ImageNode
        assertEquals(12_000L - VideoEdits.MIN_PART_MS, far.animation!!.startMs)
        // At double speed the clip skips twice as far.
        val fast = VideoEdits.change(listOf("a"), { it.copy(speed = 2f) }).apply(p)
        val f = VideoEdits.trimHead(fast.findNode("a") as ImageNode, 1000).apply(fast).findNode("a") as ImageNode
        assertEquals(2000L, f.video!!.trimStartMs)
    }

    @Test
    fun draggingAClipsEndStopsItThereOrHoldsItsLastFrame() {
        val long = VideoEdits.add(clip, slide, "a").apply(project(slide = com.insula.gramtools.core.model.PixelSize(1080, 1920)))
            .let { it.copy(timeline = it.timeline.copy(durationMs = 15_000)) }
        val base = long.findNode("a") as ImageNode
        val cut = VideoEdits.trimTail(base, 5000).apply(long).findNode("a") as ImageNode
        assertEquals(5000L, cut.animation!!.endMs)
        assertEquals(5000L, cut.video!!.trimEndMs)
        // Past the clip's end it just holds the last frame, up to the design's end.
        val held = VideoEdits.trimTail(base, 14_000).apply(long).findNode("a") as ImageNode
        assertEquals(14_000L, held.animation!!.endMs)
        assertEquals(null, held.video!!.trimEndMs)
        val toEnd = VideoEdits.trimTail(base, 99_000).apply(long).findNode("a") as ImageNode
        assertEquals(null, toEnd.animation)
        // A looping clip keeps its trim and just loops for longer or shorter.
        val looping = VideoEdits.change(listOf("a"), { it.copy(loop = true) }).apply(long)
        val l = VideoEdits.trimTail(looping.findNode("a") as ImageNode, 4000).apply(looping).findNode("a") as ImageNode
        assertEquals(4000L, l.animation!!.endMs)
        assertEquals(null, l.video!!.trimEndMs)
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

    @Test
    fun thePickedPartOfTheSongPlays() {
        val still = MusicEdits.setPart(song, "t", com.insula.gramtools.core.model.SongPart(30_000, 42_000)).apply(project())
        val t = still.audio.single()
        assertEquals(30_000L, t.trimStartMs)
        assertEquals(42_000L, t.trimEndMs)
        assertEquals(12_000L, still.timeline.durationMs, "a still design gets the part's length")
        assertEquals(12_000L, t.playMs(song.durationMs))
        // To the song's end: no end mark; past it: kept inside the song.
        val toEnd = MusicEdits.setPart(song, "t", com.insula.gramtools.core.model.SongPart(190_000, 260_000)).apply(project()).audio.single()
        assertEquals(null, toEnd.trimEndMs)
        assertTrue(toEnd.trimStartMs <= 190_000L)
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
        // A picked part of a longer song: the photos are paced to the part, which plays from its start.
        val long = song.copy(durationMs = 180_000)
        val fromPart = CarouselMaker.photosToReel((1..5).map(::photo), long, 0L, part = com.insula.gramtools.core.model.SongPart(60_000, 75_000))
        assertEquals(15_000L, fromPart.timeline.durationMs) // 5 × 3 s
        assertEquals(60_000L, fromPart.audio.single().trimStartMs)
        assertEquals(75_000L, fromPart.audio.single().trimEndMs)
        // A long part: the photos stay longer (up to 8 s each), so the Reel plays the whole part.
        val longPart = CarouselMaker.photosToReel((1..5).map(::photo), long, 0L, part = com.insula.gramtools.core.model.SongPart(60_000, 96_000))
        assertEquals(36_000L, longPart.timeline.durationMs) // 5 × 7.2 s
        assertEquals(8_000L, CarouselMaker.reelPhotoMs(60_000, 5))
        assertEquals(1_500L, CarouselMaker.reelPhotoMs(3_000, 5))
                // Without a song: 2.5 s each.
        assertEquals(5 * CarouselMaker.REEL_PHOTO_MS, CarouselMaker.photosToReel((1..5).map(::photo), null, 0L).timeline.durationMs)
    }
}
