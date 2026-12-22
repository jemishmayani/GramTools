package com.insula.gramtools.core.export

import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Which clips are decoded ahead: only those on screen together. */
class ClipNeedsTest {
    private fun clip(name: String) = Asset(name, AssetType.VIDEO, "$name.mp4", name, 1920, 1080, durationMs = 10_000)
    private val a = clip("a")
    private val b = clip("b")

    @Test
    fun clipsOneAfterAnotherAreDecodedAsTheVideoIsMade() {
        val n = ClipNeeds()
        for (f in 0 until 60) {
            n.beginFrame(f)
            val now = if (f < 30) a else b
            n.frame(now, f * 33L, 1080, 608)
            n.frame(now, f * 33L, 1080, 608) // drawn twice (a soft blur in): still one picture
        }
        assertTrue(n.together.isEmpty())
        assertEquals(listOf("a.mp4"), n.lastDrawnIn(29))
        assertEquals(listOf("b.mp4"), n.lastDrawnIn(59))
        assertTrue(n.lastDrawnIn(10).isEmpty())
    }

    @Test
    fun aCollagesClipsAreDecodedAhead() {
        val n = ClipNeeds()
        val c = clip("c")
        for (f in 0 until 20) {
            n.beginFrame(f)
            n.frame(a, f * 33L, 540, 960)
            if (f < 10) n.frame(b, f * 33L, 540, 960)
        }
        n.beginFrame(20)
        n.frame(c, 0L, 1080, 1920)
        assertEquals(setOf("a.mp4", "b.mp4"), n.together, "the clip on its own isn't")
        assertEquals(30, n.count(n.together))
    }

    @Test
    fun oneClipAtTwoMomentsCountsAsTwo() {
        val n = ClipNeeds()
        n.beginFrame(0)
        n.frame(a, 0L, 540, 960)
        n.frame(a, 5_000L, 540, 960)
        assertEquals(setOf("a.mp4"), n.together)
    }

    @Test
    fun spaceGrowsWithSizeAndLength() {
        val n = ClipNeeds()
        for (f in 0 until 1_800) {
            n.beginFrame(f)
            n.frame(a, f * 33L, 1080, 1920)
        }
        val (least, likely) = n.space(setOf("a.mp4"), 30)
        assertTrue(least in 300_000_000L..500_000_000L && likely in 1_000_000_000L..1_300_000_000L, "a minute, full screen: $least to $likely")
        assertEquals(likely / 2, n.space(setOf("a.mp4"), 60).second, "60 frames a second show each picture twice")
        assertEquals(0L to 0L, n.space(emptySet(), 30))
    }
}
