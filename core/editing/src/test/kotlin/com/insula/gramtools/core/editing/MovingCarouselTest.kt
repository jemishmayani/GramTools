package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Keyframe
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Motion
import com.insula.gramtools.core.model.Motions
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.SongPart
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Photos and videos together: in a carousel (each slide a photo or a video), and in a Reel. */
class MovingCarouselTest {
    private fun photo(i: Int) = Asset("p$i", AssetType.IMAGE, "p$i.jpg", "p$i", 3000, 4000)
    private fun video(i: Int, ms: Long) = Asset("v$i", AssetType.VIDEO, "v$i.mp4", "v$i", 1080, 1920, durationMs = ms, hasAudio = true)
    private val song = Asset("song", AssetType.AUDIO, "song.mp3", "song", durationMs = 200_000, hasAudio = true)

    @Test
    fun aCarouselKnowsWhichSlidesMoveAndForHowLong() {
        val p = CarouselMaker.photoDump(listOf(photo(1), video(1, 5_000), photo(2), video(2, 12_000)), CarouselAspect.PORTRAIT, 1, 0L)
        assertEquals(12_000L, p.timeline.durationMs)
        assertEquals(listOf(false, true, false, true), p.slides.indices.map { SlideMotion.moves(p, it) })
        assertEquals(5_000L, SlideMotion.lengthOf(p, 1), "no still picture after the short clip")
        assertEquals(12_000L, SlideMotion.lengthOf(p, 3))
        assertEquals(p, ProjectJson.decode(ProjectJson.encode(p)))
    }

    @Test
    fun animationsKeyframesAndLoopsCountAsMoving() {
        val still = CarouselMaker.photoDump(listOf(photo(1), photo(2), photo(3)), CarouselAspect.PORTRAIT, 1, 0L)
        assertTrue(still.slides.indices.none { SlideMotion.moves(still, it) }, "a still design has no moving slides")
        val p = still.copy(timeline = still.timeline.copy(durationMs = 20_000))
        assertTrue(p.slides.indices.none { SlideMotion.moves(p, it) })
        fun animated(a: LayerAnimation) = p.copy(layers = p.layers.mapIndexed { i, n -> if (i == 1) n.withAnimation(a) else n })
        val arrives = animated(LayerAnimation(enter = Motion("rise", durationMs = 600, delayMs = 400)))
        assertEquals(listOf(false, true, false), arrives.slides.indices.map { SlideMotion.moves(arrives, it) })
        assertEquals(1_000L + TimelineEdits.HOLD_MS, SlideMotion.lengthOf(arrives, 1))
        assertEquals(20_000L, SlideMotion.lengthOf(animated(LayerAnimation(loop = Motion("float", durationMs = 2000))), 1), "a loop never finishes")
        assertEquals(20_000L, SlideMotion.lengthOf(animated(LayerAnimation(exit = Motion("fade", durationMs = 400))), 1))
        // A photo that slides over from slide 1 to slide 2 moves on both.
        val first = p.layers[0] as ImageNode
        val at = first.transform.position.value
        val across = first.copy(transform = first.transform.copy(position = Animatable(at, listOf(Keyframe(0, at), Keyframe(2000, Vec2(at.x + 1080f, at.y))))))
        val q = p.copy(layers = listOf(across) + p.layers.drop(1))
        assertEquals(listOf(true, true, false), q.slides.indices.map { SlideMotion.moves(q, it) })
        assertEquals(listOf(false, false, false), q.copy(layers = q.layers.map { if (it.id == across.id) across.copy(hidden = true) else it }).let { h -> h.slides.indices.map { SlideMotion.moves(h, it) } })
    }

    @Test
    fun videosInAPhotoDumpsCollagesLoopWithOneSound() {
        val p = CarouselMaker.photoDump(listOf(video(1, 4_000), video(2, 9_000), photo(1), photo(2)), CarouselAspect.SQUARE, 2, 0L)
        val cells = (p.layers[0] as CollageNode).cells
        assertTrue(cells.all { it.video?.loop == true })
        assertEquals(9_000L, p.timeline.durationMs)
        assertEquals(listOf(true, false), p.slides.indices.map { SlideMotion.moves(p, it) })
    }

    @Test
    fun aReelMixesPhotosAndVideos() {
        val p = CarouselMaker.photosToReel(listOf(photo(1), video(1, 6_000), photo(2), video(2, 30_000)), null, 0L)
        assertEquals(listOf(0L, 2_500L, 8_500L, 11_000L), p.layers.map { it.animation?.startMs ?: 0L })
        assertEquals(21_000L, p.timeline.durationMs)
        val first = assertNotNull((p.layers[1] as ImageNode).video)
        assertFalse(first.muted)
        assertEquals(400L, first.fadeInMs)
        assertNull(first.trimEndMs, "the whole clip")
        assertNull(p.layers[1].animation?.loop, "no zoom on a video")
        assertNotNull(p.layers[0].animation?.loop)
        assertEquals(10_000L, (p.layers[3] as ImageNode).video?.trimEndMs, "a long video is cut to ten seconds")
        assertEquals(p, ProjectJson.decode(ProjectJson.encode(p)))
    }

    @Test
    fun withASongEverythingSharesItAndShortVideosGiveTheirRestAway() {
        val items = listOf(photo(1), video(1, 2_000), photo(2), video(2, 30_000))
        val times = CarouselMaker.reelTimes(items, 20_000)
        assertEquals(listOf(6_000L, 2_000L, 6_000L, 6_000L), times)
        val p = CarouselMaker.photosToReel(items, song, 0L, part = SongPart(10_000, 30_000))
        assertEquals(20_000L, p.timeline.durationMs)
        assertTrue(p.layers.filterIsInstance<ImageNode>().mapNotNull { it.video }.all { it.muted }, "the song plays, not the clips")
        // Only videos, all shorter than their share: the Reel is as long as they are.
        assertEquals(listOf(2_000L, 1_000L), CarouselMaker.reelTimes(listOf(video(1, 2_000), video(2, 1_000)), 60_000))
        assertTrue(CarouselMaker.photosToReel(emptyList(), null, 0L).timeline.durationMs >= AnimationEdits.MIN_LENGTH_MS)
    }

    @Test
    fun aSplitPhotoCarriesOnZoomingAndASplitClipFadesOnlyAtItsEnds() {
        val p = CarouselMaker.photosToReel(listOf(photo(1), video(1, 6_000)), null, 0L)
        val id = p.layers[0].id
        val cut = TimelineEdits.split(id, 1_000, "b").apply(p)
        val again = TimelineEdits.split("b", 1_900, "c").apply(cut)
        val len = p.timeline.durationMs
        fun zoom(q: Project, layer: String, t: Long) = Motions.stateAt(q.findNode(layer)!!.animation, t, len)
        for (t in 0L..2_800L step 100L) {
            val part = when { t < 1_000L -> id; t < 1_900L -> "b"; else -> "c" }
            assertEquals(zoom(p, id, t), zoom(again, part, t), "the zoom at $t")
        }
        val clip = p.layers[1].id
        val halves = TimelineEdits.split(clip, 5_000, "d").apply(p)
        val (a, b) = listOf(clip, "d").map { (halves.findNode(it) as ImageNode).video!! }
        assertEquals(400L to 0L, a.fadeInMs to a.fadeOutMs)
        assertEquals(0L to 400L, b.fadeInMs to b.fadeOutMs)
    }

    @Test
    fun videosPastTheLongestDesignAreCounted() {
        val still = com.insula.gramtools.core.model.NewProjects.format(com.insula.gramtools.core.model.CanvasFormat.REEL, 0L)
        val area = still.slideRect(0)
        val fits = ClipRuns.add(listOf(video(1, 60_000), video(2, 120_000)), area, listOf("a", "b"), 0).apply(still)
        assertEquals(0, ClipRuns.cutByLimit(fits, listOf("a", "b")))
        val long = ClipRuns.add(listOf(video(1, 100_000), video(2, 100_000), video(3, 5_000)), area, listOf("a", "b", "c"), 0).apply(still)
        assertEquals(AnimationEdits.MAX_LENGTH_MS, long.timeline.durationMs)
        assertEquals(2, ClipRuns.cutByLimit(long, listOf("a", "b", "c")))
    }

    @Test
    fun aShorterDesignSaysWhatItCuts() {
        val p = CarouselMaker.photosToReel(List(4) { photo(it) }, null, 0L)
        assertEquals(TimelineEdits.LengthEffect(cut = 0, moved = 0), TimelineEdits.effectOf(p, 10_000))
        // The last photo holds to the end, so it only holds less.
        assertEquals(TimelineEdits.LengthEffect(cut = 0, moved = 0), TimelineEdits.effectOf(p, 9_000))
        assertEquals(TimelineEdits.LengthEffect(cut = 1, moved = 1), TimelineEdits.effectOf(p, 6_000))
        assertEquals(TimelineEdits.LengthEffect(cut = 0, moved = 0), TimelineEdits.effectOf(p, 30_000))
    }

    @Test
    fun mutingKeepsTheVolume() {
        val p = CarouselMaker.photosToReel(listOf(video(1, 6_000)), song, 0L)
        val id = p.layers.single().id
        fun clip(q: Project) = (q.findNode(id) as ImageNode).video!!
        val quiet = VideoEdits.change(listOf(id)) { it.copy(volume = 0.3f) }.apply(p)
        val on = VideoEdits.setMuted(listOf(id), false).apply(quiet)
        assertEquals(0.3f, clip(on).volume)
        assertFalse(clip(on).silent)
        val off = VideoEdits.setMuted(listOf(id), true).apply(on)
        assertTrue(clip(off).silent)
        assertEquals(0.3f, clip(off).volume)
        // Turned all the way down in an older version: Unmute brings it back.
        assertEquals(1f, clip(VideoEdits.setMuted(listOf(id), false).apply(VideoEdits.change(listOf(id)) { it.copy(volume = 0f) }.apply(on))).volume)
        val music = MusicEdits.setMuted(true).apply(p).audio.single()
        assertTrue(music.silent && music.volume == 1f)
        assertFalse(MusicEdits.setMuted(false).apply(MusicEdits.setMuted(true).apply(p)).audio.single().silent)
    }
}
