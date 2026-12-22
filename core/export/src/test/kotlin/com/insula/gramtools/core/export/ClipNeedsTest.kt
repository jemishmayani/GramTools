package com.insula.gramtools.core.export

import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the first pass over a design finds out about its clips ([ClipPlan] decides what to do about it). */
class ClipNeedsTest {
    private fun clip(name: String) = Asset(name, AssetType.VIDEO, "$name.mp4", name, 1920, 1080, durationMs = 10_000)
    private val a = clip("a")
    private val b = clip("b")

    @Test
    fun eachFramesClipsAreKept() {
        val n = ClipNeeds()
        for (f in 0 until 60) {
            n.beginFrame()
            val now = if (f < 30) a else b
            n.frame(now, f * 33L, 1080, 608)
            n.frame(now, f * 33L, 540, 960) // drawn twice (a soft blur in): still one picture
        }
        assertEquals(60, n.frames.size)
        assertTrue(n.frames.all { it.size == 1 })
        assertEquals(1080 to 960, n.pixels["a.mp4"])
        assertEquals(30, n.moments.getValue("b.mp4").size)
        assertTrue(ClipPlan(n.frames, 30).ahead.isEmpty())
    }

    @Test
    fun spaceGrowsWithSizeAndLength() {
        val n = ClipNeeds()
        for (f in 0 until 1_800) {
            n.beginFrame()
            n.frame(a, f * 33L, 1080, 1920)
        }
        val all = n.moments
        val (least, likely) = n.space(all, 30)
        assertTrue(least in 300_000_000L..500_000_000L && likely in 1_000_000_000L..1_300_000_000L, "a minute, full screen: $least to $likely")
        assertEquals(likely / 2, n.space(all, 60).second, "60 frames a second show each picture twice")
        assertEquals(0L to 0L, n.space(emptyMap(), 30))
    }
}
