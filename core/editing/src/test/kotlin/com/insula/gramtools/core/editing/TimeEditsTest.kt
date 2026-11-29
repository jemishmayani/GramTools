package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Vec2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Typed lengths and starts (the Length tool) and keyframe moves, eases and per-property removal. */
class TimeEditsTest {
    private val reel = Rect(0f, 0f, 1080f, 1920f)
    private fun clip(id: String, ms: Long) = Asset(id, AssetType.VIDEO, "$id.mp4", id, 1080, 1920, durationMs = ms, hasAudio = true)
    private fun Project.window(id: String) = findNode(id)!!.animation.let { (it?.startMs ?: 0L) to it?.endMs }

    /** Three clips in a run: 12 s, 5 s and 8 s (25 s in all). */
    private fun clips(): Project =
        ClipRuns.add(listOf(clip("a", 12_000), clip("b", 5_000), clip("c", 8_000)), reel, listOf("a", "b", "c"), 0)
            .apply(project(slide = PixelSize(1080, 1920)))

    /** Photos one after another, like a Reel from photos: 2 s each, the last holding to the end (6 s). */
    private fun photos(): Project = project(
        listOf(
            rect("a", 0f, 0f, 10f, 10f).copy(animation = LayerAnimation(startMs = 0, endMs = 2_000)),
            rect("b", 0f, 0f, 10f, 10f).copy(animation = LayerAnimation(startMs = 2_000, endMs = 4_000)),
            rect("c", 0f, 0f, 10f, 10f).copy(animation = LayerAnimation(startMs = 4_000)),
        ),
    ).let { it.copy(timeline = it.timeline.copy(durationMs = 6_000)) }

    @Test
    fun aShorterClipPullsTheRestOfTheRunAlong() {
        val p = ClipRuns.setLength("b", 3_000).apply(clips())
        assertEquals(12_000L to 15_000L, p.window("b"))
        assertEquals(3_000L, (p.findNode("b") as ImageNode).video?.trimEndMs)
        assertEquals(15_000L to null, p.window("c"))
        assertEquals(23_000L, p.timeline.durationMs)
        assertEquals(3_000L, ClipRuns.lengthOf(p, "b"))
    }

    @Test
    fun aClipThatDoesNotLoopCanOnlyBeAsLongAsItsFile() {
        val p = clips()
        assertEquals(5_000L, ClipRuns.maxLengthMs(p, "b"))
        val longer = ClipRuns.setLength("b", 9_000).apply(p)
        assertEquals(12_000L to 17_000L, longer.window("b"), "no change: it already plays all of its file")
        assertNull((longer.findNode("b") as ImageNode).video?.trimEndMs)
        // Looping, it can be any length.
        val looping = VideoEdits.change(listOf("b")) { it.copy(loop = true) }.apply(p)
        assertEquals(AnimationEdits.MAX_LENGTH_MS - 12_000L, ClipRuns.maxLengthMs(looping, "b"))
    }

    @Test
    fun aLongerPhotoPushesTheNextOnesLater() {
        val p = ClipRuns.setLength("b", 3_500).apply(photos())
        assertEquals(0L to 2_000L, p.window("a"))
        assertEquals(2_000L to 5_500L, p.window("b"))
        assertEquals(5_500L to null, p.window("c"))
        assertEquals(7_500L, p.timeline.durationMs)
    }

    @Test
    fun theLastPhotoSetsTheDesignsEnd() {
        val p = ClipRuns.setLength("c", 1_000).apply(photos())
        assertEquals(4_000L to null, p.window("c"), "still holds to the end")
        assertEquals(5_000L, p.timeline.durationMs)
        assertEquals(1_000L, ClipRuns.lengthOf(p, "c"))
    }

    @Test
    fun aLayerWithNothingAfterItOnlyChangesItself() {
        val titled = project(
            listOf(
                rect("bg", 0f, 0f, 10f, 10f),
                rect("t", 0f, 0f, 10f, 10f).copy(animation = LayerAnimation(startMs = 500, endMs = 1_500)),
            ),
        ).let { it.copy(timeline = it.timeline.copy(durationMs = 5_000)) }
        val p = ClipRuns.setLength("t", 2_000).apply(titled)
        assertEquals(500L to 2_500L, p.window("t"))
        assertEquals(5_000L, p.timeline.durationMs)
        // Past the end, the design gets longer.
        val q = ClipRuns.setLength("t", 6_000).apply(titled)
        assertEquals(6_500L, q.timeline.durationMs)
    }

    @Test
    fun aNewStartKeepsTheLength() {
        val p = ClipRuns.setStart("b", 3_000).apply(photos())
        assertEquals(3_000L to 5_000L, p.window("b"))
        val late = ClipRuns.setStart("b", 5_500).apply(photos())
        assertEquals(5_500L to 7_500L, late.window("b"))
        assertEquals(7_500L, late.timeline.durationMs, "the design gets long enough")
        assertEquals(5_500L, ClipRuns.startOf(late, "b"))
    }

    private fun keyed(): Project {
        var p = project(listOf(rect("a", 100f, 100f, 50f, 50f)))
        p = KeyframeEdits.add("a", 1_000).apply(p)
        p = KeyframeEdits.add("a", 3_000).apply(p)
        return p
    }

    @Test
    fun aKeyframeMovesButNeverPastItsNeighbours() {
        val p = keyed()
        val moved = KeyframeEdits.move("a", 1_000, 2_000).apply(p)
        assertEquals(listOf(0L, 2_000L, 3_000L), moved.findNode("a")!!.transform.position.keyframes.map { it.timeMs })
        assertEquals(listOf(0L, 2_000L, 3_000L), KeyframeEdits.times(moved.findNode("a")!!))
        val tooFar = KeyframeEdits.move("a", 1_000, 4_500).apply(p)
        assertEquals(listOf(0L, 2_999L, 3_000L), tooFar.findNode("a")!!.transform.position.keyframes.map { it.timeMs }, "stops before the next one")
        assertEquals(1L..2_999L, KeyframeEdits.moveRange(p.findNode("a")!!, 1_000, p.timeline.durationMs))
    }

    @Test
    fun onePropertyCanMoveOnItsOwn() {
        val p = KeyframeEdits.move("a", 3_000, 4_000, KeyedProperty.OPACITY).apply(keyed())
        val n = p.findNode("a")!!
        assertEquals(listOf(0L, 1_000L, 4_000L), KeyframeEdits.times(n, KeyedProperty.OPACITY))
        assertEquals(listOf(0L, 1_000L, 3_000L), KeyframeEdits.times(n, KeyedProperty.POSITION))
        assertEquals(KeyedProperty.entries, KeyframeEdits.keyed(n))
    }

    @Test
    fun aKeyframesEaseChanges() {
        val p = KeyframeEdits.setEasing("a", 1_000, Easing.SPRING).apply(keyed())
        val n = p.findNode("a")!!
        assertEquals(Easing.SPRING, KeyframeEdits.easingAt(n, 1_000))
        assertEquals(Easing.SPRING, KeyframeEdits.easingAt(n, 1_000, KeyedProperty.ROTATION))
        assertEquals(Easing.SMOOTH, KeyframeEdits.easingAt(n, 3_000))
        val one = KeyframeEdits.setEasing("a", 3_000, Easing.HOLD, KeyedProperty.SIZE).apply(keyed())
        assertEquals(Easing.HOLD, KeyframeEdits.easingAt(one.findNode("a")!!, 3_000, KeyedProperty.SIZE))
        assertEquals(Easing.SMOOTH, KeyframeEdits.easingAt(one.findNode("a")!!, 3_000, KeyedProperty.POSITION))
    }

    @Test
    fun removingOnePropertysKeyframeLeavesTheOthers() {
        val p = KeyframeEdits.remove("a", 3_000, KeyedProperty.POSITION).apply(keyed())
        val n = p.findNode("a")!!
        assertEquals(listOf(0L, 1_000L), KeyframeEdits.times(n, KeyedProperty.POSITION))
        assertEquals(listOf(0L, 1_000L, 3_000L), KeyframeEdits.times(n, KeyedProperty.SIZE))
        // Down to one keyframe, the property just holds its value.
        val single = KeyframeEdits.remove("a", 1_000, KeyedProperty.POSITION).apply(p)
        val pos = single.findNode("a")!!.transform.position
        assertEquals(emptyList(), pos.keyframes)
        assertEquals(Vec2(100f, 100f), pos.value)
    }
}
