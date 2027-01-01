package com.insula.gramtools.core.media

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.PixelSize
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Slide
import com.insula.gramtools.core.model.Timeline
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.VideoClip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Which clips of a design are played and heard, and which of them have their file open. */
class ClipSlotsTest {
    private fun clip(id: String, startMs: Long, endMs: Long, hidden: Boolean = false) = ImageNode(
        id = id, size = Size(10f, 10f), transform = Transform(position = Animatable(Vec2(5f, 5f))), assetId = "v", video = VideoClip(), hidden = hidden,
        animation = LayerAnimation(startMs = startMs, endMs = endMs),
    )

    private fun design(layers: List<Node>, length: Long) = Project(
        id = "p", name = "T", createdAt = 0, updatedAt = 0, kind = ProjectKind.POST, slideSize = PixelSize(100, 100),
        slides = listOf(Slide("s")), background = Fill.Solid(Color.White), layers = layers, timeline = Timeline(durationMs = length),
        assets = mapOf("v" to Asset("v", AssetType.VIDEO, "v.mp4", "v", 100, 100, durationMs = 60_000)),
    )

    @Test
    fun hiddenClipsArentPlayed() {
        val group = GroupNode(id = "g", size = Size(10f, 10f), transform = Transform(position = Animatable(Vec2(5f, 5f))), hidden = true, children = listOf(clip("in", 0, 1_000)))
        val p = design(listOf(clip("a", 0, 1_000), clip("b", 0, 1_000, hidden = true), group), 2_000)
        assertEquals(listOf("a"), clipSlots(p).map { it.layerId })
    }

    @Test
    fun aLongReelNeverHasAllItsFilesOpen() {
        val n = 30
        val p = design(List(n) { clip("c$it", it * 1_000L, (it + 1) * 1_000L) }, n * 1_000L)
        val slots = clipSlots(p)
        for (t in 0L until n * 1_000L step 100L) {
            val open = openAt(slots, t, n * 1_000L)
            assertTrue(open.size <= MOST_OPEN, "$open at $t")
            assertTrue("c${t / 1_000}" in open, "the one on screen at $t")
            assertTrue("c${(t / 1_000 + 1) % n}" in open, "the next one at $t, the first again after the last")
        }
    }

    @Test
    fun aShortReelKeepsItsFilesOpen() {
        val p = design(List(MOST_OPEN) { clip("c$it", it * 5_000L, (it + 1) * 5_000L) }, MOST_OPEN * 5_000L)
        assertEquals(MOST_OPEN, openAt(clipSlots(p), 0L, MOST_OPEN * 5_000L).size)
    }

    @Test
    fun everyClipOnScreenIsOpenHoweverMany() {
        val p = design(List(9) { clip("c$it", 0, 5_000) } + clip("later", 5_000, 8_000), 8_000)
        val open = openAt(clipSlots(p), 4_000, 8_000)
        assertEquals(9, open.size)
        assertTrue("later" !in open)
    }
}
