package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Transition
import com.insula.gramtools.core.model.TransitionKind
import com.insula.gramtools.core.model.Transitions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Transitions, cut-out photos and voice recordings: the edits. */
class NewLayersTest {
    private fun clip(n: Int) = Asset("clip$n", AssetType.VIDEO, "clip$n.mp4", "clip$n", 1080, 1920, durationMs = 4000, hasAudio = true)
    private fun photo(n: Int) = Asset("photo$n", AssetType.IMAGE, "photo$n.jpg", "photo$n", 1200, 900)
    private fun rec(ms: Long) = Asset("rec$ms", AssetType.AUDIO, "rec$ms.m4a", "rec$ms", durationMs = ms, hasAudio = true)
    private val t = Transition(TransitionKind.WIPE, 400)

    private fun reel() = with(com.insula.gramtools.core.model.NewProjects.format(com.insula.gramtools.core.model.CanvasFormat.REEL, 1L)) {
        ClipRuns.add(listOf(clip(1), clip(2), clip(3)), slideRect(0), listOf("a", "b", "c"), 0).apply(this)
    }

    private fun com.insula.gramtools.core.model.Project.image(id: String) = findNode(id) as ImageNode

    @Test
    fun transitionsGoBetweenClipsAndLeaveTheTimingAlone() {
        val p = reel()
        assertSame(p, TransitionEdits.set("a", t).apply(p), "nothing comes before the first")
        val one = TransitionEdits.set("b", t).apply(p)
        assertEquals(t, one.image("b").transition)
        val all = TransitionEdits.setAll(t).apply(p)
        assertEquals(listOf(null, t, t), listOf("a", "b", "c").map { all.image(it).transition })
        assertEquals(p.timeline, all.timeline)
        assertEquals(p, TransitionEdits.setAll(null).apply(all))
    }

    @Test
    fun transitionsSurviveEditsAroundThem() {
        val p = TransitionEdits.setAll(t).apply(reel())
        val shorter = ClipRuns.trim("a", 0, 1500).apply(p)
        assertEquals(1500L, ClipRuns.startOf(shorter, "b"))
        assertEquals("a", Transitions.before(shorter, "b")?.id)
        val without = ClipRuns.delete("b").apply(p)
        assertEquals("a", Transitions.before(without, "c")?.id, "the next one comes in over the first")
        // A cut inside a clip is a plain cut.
        val split = TimelineEdits.split("b", 6000, "b2").apply(p)
        assertEquals(t, split.image("b").transition)
        assertNull(split.image("b2").transition)
        assertNull(TimelineEdits.duplicateAfter("b", "b3").apply(p).image("b3").transition)
    }

    @Test
    fun aBackgroundComesOffAndGoesBack() {
        val base = com.insula.gramtools.core.model.NewProjects.format(com.insula.gramtools.core.model.CanvasFormat.PORTRAIT, 1L)
        val p = CarouselMaker.onePhoto(base, photo(1))
        val id = p.layers.single().id
        val cut = CutoutEdits.remove(id, photo(2)).apply(p)
        assertEquals("photo2" to "photo1", cut.image(id).let { it.assetId to it.cutFrom })
        assertEquals("photo1", CutoutEdits.remove(id, photo(3)).apply(cut).image(id).cutFrom, "cut again: still the photo as picked")
        assertEquals(p.layers, CutoutEdits.putBack(id).apply(cut).layers)
        assertNull(ImageEdits.replace(id, photo(4)).apply(cut).image(id).cutFrom)
        assertSame(p, CutoutEdits.putBack(id).apply(p))
    }

    @Test
    fun recordingsStayInTheDesign() {
        val p = reel()
        val said = VoiceEdits.add("v1", rec(3000), 2000).apply(p)
        assertEquals(p.timeline, said.timeline)
        val longer = VoiceEdits.add("v2", rec(9000), 10_000).apply(said)
        assertEquals(19_000L, longer.timeline.durationMs)
        assertEquals(listOf("v2", "v1"), VoiceEdits.moveTo("v2", 0).apply(longer).voice.map { it.id })
        assertTrue(VoiceEdits.moveTo("v1", 99_000).apply(longer).voice.last().startMs < 19_000)
        assertEquals(AnimationEdits.MAX_LENGTH_MS, VoiceEdits.add("v3", rec(600_000), 0).apply(p).timeline.durationMs)
        assertEquals(said.voice, VoiceEdits.remove("v2").apply(longer).voice)
        assertEquals(19_000L, TimelineEdits.contentEnd(longer))
        assertTrue(5000L in TimelineEdits.editPoints(said))
    }
}
