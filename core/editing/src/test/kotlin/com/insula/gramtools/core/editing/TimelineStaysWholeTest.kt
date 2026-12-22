package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.Rect
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Many timeline edits in a row never leave a layer where it can't be seen, and photos that fade into each other still do. */
class TimelineStaysWholeTest {
    private val area = Rect(0f, 0f, 1080f, 1920f)
    private fun video(id: String, ms: Long) = Asset(id, AssetType.VIDEO, "$id.mp4", id, 1080, 1920, durationMs = ms, hasAudio = true)
    private val song = Asset("song", AssetType.AUDIO, "song.mp3", "song", 0, 0, durationMs = 200_000, hasAudio = true)

    /** "Reel from photos": each photo fades in over the last 0.4 s of the one before it. */
    private fun reel(photos: Int, music: Boolean = false): Project = CarouselMaker.photosToReel(
        List(photos) { Asset("p$it", AssetType.IMAGE, "p$it.jpg", "p$it", 3000, 4000) }, if (music) song else null, 0L,
    )

    private fun Project.start(i: Int) = layers[i].animation?.startMs ?: 0L
    private fun Project.end(n: Node) = n.animation?.endMs ?: timeline.durationMs
    private fun Project.shown(i: Int) = end(layers[i]) - start(i)

    /** Every layer is on screen for a moment at least, inside the design. */
    private fun assertWhole(p: Project, what: String) {
        val len = p.timeline.durationMs
        assertTrue(len <= AnimationEdits.MAX_LENGTH_MS, "$what: $len ms long")
        p.layers.forEach { n ->
            val s = n.animation?.startMs ?: 0L
            assertTrue(s <= len - 100L, "$what: ${n.id} starts at $s of $len")
            // A clip cut very short and then sped up can be shorter than the shortest part.
            val least = if (n is ImageNode && n.isVideo) 1L else 100L
            assertTrue(p.end(n) in (s + least)..len, "$what: ${n.id} runs $s to ${p.end(n)} of $len")
        }
    }

    /** One photo after another with no empty moment, each fading in over the one before. */
    private fun assertRuns(p: Project, what: String) {
        assertWhole(p, what)
        assertEquals(0L, p.start(0), what)
        for (i in 1 until p.layers.size) {
            assertEquals(FADE, p.end(p.layers[i - 1]) - p.start(i), "$what: photo ${i + 1} and the one before")
        }
        assertEquals(p.timeline.durationMs, p.end(p.layers.last()), what)
    }

    @Test
    fun anyPhotoOfAReelCanBeDeleted() {
        for (i in 0 until 4) {
            val before = reel(4)
            val each = before.start(1)
            val p = TimelineEdits.deleteRippled(before.layers[i].id).apply(before)
            assertEquals(3, p.layers.size)
            if (i == 3) assertWhole(p, "last deleted") else {
                assertRuns(p, "photo ${i + 1} deleted")
                assertEquals(before.timeline.durationMs - each, p.timeline.durationMs)
            }
        }
    }

    @Test
    fun anyPhotoOfAReelCanBeDuplicated() {
        for (i in 0 until 3) {
            val before = reel(4)
            val p = TimelineEdits.duplicateAfter(before.layers[i].id, "copy").apply(before)
            assertRuns(p, "photo ${i + 1} duplicated")
            assertEquals("copy", p.layers[i + 1].id)
            assertEquals(before.shown(i), p.shown(i + 1), "the copy shows for as long")
        }
    }

    @Test
    fun duplicatingThenDeletingKeepsEveryPhoto() {
        val before = reel(4)
        val doubled = TimelineEdits.duplicateAfter(before.layers[0].id, "copy").apply(before)
        val p = TimelineEdits.deleteRippled(before.layers[1].id).apply(doubled)
        assertRuns(p, "first duplicated, second deleted")
        assertEquals(before.shown(3), p.shown(3), "the last photo shows for as long as before")
    }

    @Test
    fun aPhotoMadeLongerOrShorterMovesTheRest() {
        for (ms in listOf(1_500L, 10_000L)) {
            val before = reel(4)
            assertRuns(ClipRuns.setLength(before.layers[1].id, ms).apply(before), "second photo $ms ms long")
        }
        val long = reel(4).let { ClipRuns.setLength(it.layers[1].id, 10_000).apply(it) }
        assertRuns(TimelineEdits.deleteRippled(long.layers[2].id).apply(long), "10 s photo, the next deleted")
    }

    @Test
    fun aTitleOverACutDoesntOpenAGap() {
        val clips = ClipRuns.add(listOf(video("a", 5_000), video("b", 5_000)), area, listOf("a1", "b1"), 0).apply(NewProjects.format(CanvasFormat.REEL, 0L))
        val title = rect("title", 0f, 0f, 10f, 10f).withAnimation(com.insula.gramtools.core.model.LayerAnimation(startMs = 4_600, endMs = 9_000))
        val base = clips.copy(layers = clips.layers + title)
        for (p in listOf(TimelineEdits.deleteRippled("a1").apply(base), ClipRuns.delete("a1").apply(base))) {
            assertEquals(0L, p.findNode("b1")!!.animation?.startMs ?: 0L, "the next clip starts right away")
            assertEquals(0L to 4_000L, p.findNode("title")!!.animation!!.let { it.startMs to it.endMs })
            assertWhole(p, "first clip deleted")
        }
    }

    @Test
    fun aLayerOnAnotherSlideKeepsItsTime() {
        val a = rect("a", 0f, 0f, 10f, 10f).withAnimation(com.insula.gramtools.core.model.LayerAnimation(startMs = 0, endMs = 5_000))
        val b = rect("b", 0f, 0f, 10f, 10f).withAnimation(com.insula.gramtools.core.model.LayerAnimation(startMs = 5_000))
        val far = rect("far", 1_200f, 0f, 10f, 10f).withAnimation(com.insula.gramtools.core.model.LayerAnimation(startMs = 9_000))
        val base = project(listOf(a, b, far)).let { it.copy(timeline = it.timeline.copy(durationMs = 10_000)) }
        assertWhole(TimelineEdits.deleteRippled("a").apply(base), "slide 1's photo deleted")
    }

    @Test
    fun clipsPastTheLongestDesignStayInsideIt() {
        val p = ClipRuns.add(listOf(video("a", 200_000), video("b", 10_000)), area, listOf("a1", "b1"), 0).apply(NewProjects.format(CanvasFormat.REEL, 0L))
        assertEquals(AnimationEdits.MAX_LENGTH_MS, p.timeline.durationMs)
        assertWhole(p, "a clip longer than 3 minutes")
    }

    @Test
    fun dragsStayInsideTheDesign() {
        val far = 1_000_000L
        for (grip in TimelineEdits.Grip.entries) for (by in listOf(-far, -300L, 0L, 300L, far)) {
            // The last two are from older designs: a layer that runs, or lies, past the end.
            for ((s, e) in listOf(0L to 4_000L, 1_000L to 2_000L, 0L to 9_000L, 5_000L to 9_000L)) {
                val (ns, ne) = TimelineEdits.dragged(grip, s, e, by, 4_000L)
                assertTrue(ns >= 0L && ne <= 4_000L && ne - ns >= 100L, "$grip $s..$e by $by gives $ns..$ne")
            }
        }
        assertEquals(1_300L to 2_300L, TimelineEdits.dragged(TimelineEdits.Grip.MOVE, 1_000, 2_000, 300, 4_000))
        assertEquals(1_300L to 2_000L, TimelineEdits.dragged(TimelineEdits.Grip.START, 1_000, 2_000, 300, 4_000))
        assertEquals(1_000L to 2_300L, TimelineEdits.dragged(TimelineEdits.Grip.END, 1_000, 2_000, 300, 4_000))
    }

    @Test
    fun manyEditsInARowNeverLoseALayer() {
        for (seed in 0 until 500) {
            val r = Random(seed)
            var p = reel(r.nextInt(2, 7), r.nextBoolean())
            if (r.nextBoolean()) p = ClipRuns.add(listOf(video("v", r.nextLong(500, 60_000))), area, listOf("vv"), 0).apply(p)
            val done = mutableListOf<String>()
            repeat(14) { step ->
                val id = p.layers.randomOrNull(r)?.id ?: return@repeat
                val at = r.nextLong(0, p.timeline.durationMs + 1)
                val (name, edit) = when (r.nextInt(12)) {
                    0 -> "split at $at" to TimelineEdits.split(id, at, "n$step")
                    1 -> "cut before $at" to TimelineEdits.cutBefore(id, at)
                    2 -> "cut after $at" to TimelineEdits.cutAfter(id, at)
                    3 -> "move to $at" to TimelineEdits.moveTo(id, at)
                    4, 5 -> "delete" to TimelineEdits.deleteRippled(id)
                    6 -> "duplicate" to TimelineEdits.duplicateAfter(id, "n$step")
                    7 -> r.nextLong(100, 200_000).let { "total $it" to TimelineEdits.setTotal(it) }
                    8 -> "fit" to if (r.nextBoolean()) TimelineEdits.fitToContent else TimelineEdits.fitToMusic
                    9 -> r.nextLong(100, 20_000).let { "length $it" to ClipRuns.setLength(id, it) }
                    10 -> listOf(.25f, .5f, 2f, 4f).random(r).let { "speed $it" to ClipRuns.retime(id) { c -> c.copy(speed = it) } }
                    else -> "delete clip" to ClipRuns.delete(id)
                }
                done += "$name ($id)"
                p = edit.apply(p)
                assertWhole(p, "seed $seed, $done")
            }
            assertNotNull(ProjectJson.decode(ProjectJson.encode(p)))
            p.layers.forEach { assertNotNull(p.findNode(it.id)) }
        }
    }

    private companion object {
        const val FADE = 400L
    }
}
