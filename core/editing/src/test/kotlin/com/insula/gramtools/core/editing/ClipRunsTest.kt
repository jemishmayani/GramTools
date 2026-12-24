package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Rect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClipRunsTest {
    private val reel = Rect(0f, 0f, 1080f, 1920f)
    private fun clip(id: String, ms: Long, w: Int = 1080, h: Int = 1920) =
        Asset(id, AssetType.VIDEO, "$id.mp4", id, w, h, durationMs = ms, hasAudio = true)
    private fun empty() = project(slide = PixelSize(1080, 1920))
    private fun Project.node(id: String) = findNode(id) as ImageNode
    private fun Project.window(id: String) = findNode(id)!!.animation.let { (it?.startMs ?: 0L) to it?.endMs }

    /** Three clips in a run: 12 s, 5 s and 8 s. */
    private fun three(): Project = ClipRuns.add(listOf(clip("a", 12_000), clip("b", 5_000), clip("c", 8_000)), reel, listOf("a", "b", "c"), 0).apply(empty())

    @Test
    fun aNewVideoKeepsItsOwnShape() {
        val portrait = ClipRuns.add(listOf(clip("p", 12_000)), reel, listOf("p"), 0).apply(empty()).node("p")
        assertEquals(1080f, portrait.size.width)
        assertEquals(1920f, portrait.size.height)
        assertNull(portrait.animation, "one clip: plays from the start and holds to the end")
        val wide = ClipRuns.add(listOf(clip("w", 12_000, 1920, 1080)), reel, listOf("w"), 0).apply(empty()).node("w")
        assertEquals(1080f, wide.size.width)
        assertEquals(607.5f, wide.size.height)
        assertEquals(960f, wide.transform.position.value.y, "centred on the slide")
        assertEquals(com.insula.gramtools.core.model.ImageCrop(), wide.crop, "nothing cropped")
        val square = ClipRuns.add(listOf(clip("s", 12_000, 1000, 1000)), reel, listOf("s"), 0).apply(empty()).node("s")
        assertEquals(1080f, square.size.width)
        assertEquals(1080f, square.size.height)
    }

    @Test
    fun clipsPickedTogetherPlayOneAfterAnother() {
        val p = three()
        assertEquals(0L to 12_000L, p.window("a"))
        assertEquals(12_000L to 17_000L, p.window("b"))
        assertEquals(17_000L to null, p.window("c"))
        assertEquals(25_000L, p.timeline.durationMs)
        // Adding more later carries on after the last clip.
        val more = ClipRuns.add(listOf(clip("d", 3_000)), reel, listOf("d"), 0).apply(p)
        assertEquals(17_000L to 25_000L, more.window("c"))
        assertEquals(25_000L to null, more.window("d"))
        assertEquals(28_000L, more.timeline.durationMs)
    }

    @Test
    fun addingAfterAClipMakesRoomForTheNewOnes() {
        val titled = three().let { p ->
            p.copy(layers = p.layers + com.insula.gramtools.core.model.TextNode(
                id = "t", size = com.insula.gramtools.core.model.Size(400f, 100f),
                transform = com.insula.gramtools.core.model.Transform(position = com.insula.gramtools.core.model.Animatable(com.insula.gramtools.core.model.Vec2(540f, 300f))),
                text = "Part two", animation = LayerAnimation(startMs = 12_000, endMs = 17_000),
            ))
        }
        val p = ClipRuns.addAfter("a", listOf(clip("x", 3_000, 1920, 1080)), listOf("x")).apply(titled)
        assertEquals(0L to 12_000L, p.window("a"))
        assertEquals(12_000L to 15_000L, p.window("x"))
        assertEquals(15_000L to 20_000L, p.window("b"))
        assertEquals(20_000L to null, p.window("c"))
        assertEquals(15_000L to 20_000L, p.window("t"), "the title of part two moves with it")
        assertEquals(28_000L, p.timeline.durationMs)
        // In the first clip's frame, its picture filling it.
        assertEquals(p.node("a").size, p.node("x").size)
        assertTrue(p.node("x").crop.right - p.node("x").crop.left < 1f, "a wide clip is cropped to the tall frame")
        // Just above the clip it follows.
        assertEquals(p.layers.indexOfFirst { it.id == "a" } + 1, p.layers.indexOfFirst { it.id == "x" })
    }

    @Test
    fun deletingAClipLeavesNoGap() {
        val p = ClipRuns.delete("b").apply(three())
        assertNull(p.findNode("b"))
        assertEquals(0L to 12_000L, p.window("a"))
        assertEquals(12_000L to null, p.window("c"))
        assertEquals(20_000L, p.timeline.durationMs)
    }

    @Test
    fun movingAClipSwapsItWithItsNeighbour() {
        val p = ClipRuns.move("c", -1).apply(three())
        assertEquals(0L to 12_000L, p.window("a"))
        assertEquals(12_000L to 20_000L, p.window("c"))
        assertEquals(20_000L to null, p.window("b"))
        assertEquals(25_000L, p.timeline.durationMs)
        val first = three()
        assertEquals(first, ClipRuns.move("a", -1).apply(first), "nothing before the first clip")
    }

    @Test
    fun trimmingAClipMovesWhatFollows() {
        val p = ClipRuns.trim("a", 2_000, 8_000).apply(three())
        assertEquals(2_000L, p.node("a").video!!.trimStartMs)
        assertEquals(0L to 6_000L, p.window("a"))
        assertEquals(6_000L to 11_000L, p.window("b"))
        assertEquals(11_000L to null, p.window("c"))
        assertEquals(19_000L, p.timeline.durationMs)
        // Back to the whole clip: as it was.
        val back = ClipRuns.trim("a", 0, null).apply(p)
        assertEquals(three().layers.map { it.animation }, back.layers.map { it.animation })
        assertEquals(25_000L, back.timeline.durationMs)
    }

    @Test
    fun aFasterClipPullsTheNextOnesIn() {
        val p = ClipRuns.retime("a") { it.copy(speed = 2f) }.apply(three())
        assertEquals(0L to 6_000L, p.window("a"))
        assertEquals(6_000L to 11_000L, p.window("b"))
        assertEquals(11_000L to null, p.window("c"))
        assertEquals(19_000L, p.timeline.durationMs)
    }

    @Test
    fun aReplacedClipTakesItsOwnLength() {
        val p = ClipRuns.replace("b", clip("n", 9_000, 1920, 1080)).apply(three())
        assertEquals("n", p.node("b").assetId)
        assertEquals(12_000L to 21_000L, p.window("b"))
        assertEquals(21_000L to null, p.window("c"))
        assertEquals(29_000L, p.timeline.durationMs)
        assertTrue(p.node("b").crop.bottom - p.node("b").crop.top < 1f || p.node("b").crop.right - p.node("b").crop.left < 1f, "fills its frame")
    }

    @Test
    fun trimmingTheLastClipShortensTheDesign() {
        val one = ClipRuns.add(listOf(clip("p", 12_000)), reel, listOf("p"), 0).apply(empty())
        val p = ClipRuns.trim("p", 0, 5_000).apply(one)
        assertEquals(5_000L, p.timeline.durationMs)
        assertEquals(12_000L, ClipRuns.trim("p", 0, null).apply(p).timeline.durationMs)
        // In a run, the last clip ends the design too.
        val run = ClipRuns.trim("c", 0, 2_000).apply(three())
        assertEquals(19_000L, run.timeline.durationMs)
    }

    private fun photo(id: String) = Asset(id, AssetType.IMAGE, "$id.jpg", id, 1080, 1920)

    /** The Reel's photos in playing order, by their pictures, with when each starts and ends. */
    private fun Project.played() = layers.filterIsInstance<ImageNode>().sortedBy { it.animation?.startMs ?: 0L }

    @Test
    fun aPhotoInAReelMovesToAnotherPlace() {
        val p = CarouselMaker.photosToReel(listOf("a", "b", "c", "d").map(::photo), null, 0L)
        val was = p.played()
        val row = was.map { it.id }
        for (from in 0..3) for (to in 0..3) {
            val q = ClipRuns.reorder(row, row[from], to).apply(p)
            val now = q.played()
            val want = was.map { it.assetId }.toMutableList().apply { add(to, removeAt(from)) }
            assertEquals(want, now.map { it.assetId }, "$from to $to")
            // The times and fades stay with the places, and the Reel is as long as before.
            assertEquals(was.map { it.animation?.startMs to it.animation?.endMs }, now.map { it.animation?.startMs to it.animation?.endMs }, "$from to $to")
            assertEquals(was.map { it.animation?.enter }, now.map { it.animation?.enter })
            assertEquals(p.timeline.durationMs, q.timeline.durationMs)
            // Each is still drawn over the one before, and they still share a row.
            assertEquals(now.map { it.id }, q.layers.map { it.id })
            assertEquals(1, TimelineEdits.rows(q).size)
        }
    }

    @Test
    fun photosOfDifferentLengthsKeepTheirs() {
        val p = CarouselMaker.photosToReel(listOf("a", "b", "c").map(::photo), null, 0L)
        val row = p.played().map { it.id }
        val longer = ClipRuns.setLength(row[1], 5_400).apply(p)
        val q = ClipRuns.reorder(row, row[1], 0).apply(longer)
        assertEquals(listOf("b", "a", "c"), q.played().map { it.assetId })
        assertEquals(listOf(0L, 5_000L, 7_500L), q.played().map { it.animation?.startMs ?: 0L })
        assertEquals(longer.timeline.durationMs, q.timeline.durationMs)
    }

    @Test
    fun aClipAmongClipsKeepsAllItPlays() {
        val p = three()
        val q = ClipRuns.reorder(listOf("a", "b", "c"), "c", 0).apply(p)
        assertEquals(0L to 8_000L, q.window("c"))
        assertEquals(8_000L to 20_000L, q.window("a"))
        assertEquals(20_000L to null, q.window("b"))
        assertEquals(25_000L, q.timeline.durationMs)
        assertEquals(p, ClipRuns.reorder(listOf("a", "b", "c"), "b", 1).apply(p), "to where it is already")
    }

    @Test
    fun photosAndClipsTogetherNeverLeaveAGap() {
        for (song in listOf(null, Asset("s", AssetType.AUDIO, "s.m4a", "s", durationMs = 60_000, hasAudio = true))) {
            val p = CarouselMaker.photosToReel(listOf(photo("a"), clip("v", 3_000), photo("b"), clip("w", 20_000), photo("c")), song, 0L)
            val row = p.played().map { it.id }
            for (from in row.indices) for (to in row.indices) {
                val q = ClipRuns.reorder(row, row[from], to).apply(p)
                val now = q.played()
                now.zipWithNext().forEach { (a, b) ->
                    val shared = TimelineEdits.endOf(q, a) - ClipRuns.start(b)
                    assertTrue(shared in 0L..500L, "$from to $to: ${a.assetId} and ${b.assetId} share $shared ms")
                }
                assertEquals(q.timeline.durationMs, TimelineEdits.endOf(q, now.last()), "$from to $to")
                assertTrue(kotlin.math.abs(q.timeline.durationMs - p.timeline.durationMs) <= 800L, "$from to $to: ${q.timeline.durationMs}")
                assertEquals(row.toSet(), now.map { it.id }.toSet())
            }
        }
    }
}
