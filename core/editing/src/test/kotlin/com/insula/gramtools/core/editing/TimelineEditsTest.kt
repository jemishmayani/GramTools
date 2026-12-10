package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.AudioTrack
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Motion
import com.insula.gramtools.core.model.Project
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Timeline view's edits: split, trim to the playhead, ripple delete, duplicate after, total length, music. */
class TimelineEditsTest {
    private fun Project.window(id: String) = findNode(id)!!.animation.let { (it?.startMs ?: 0L) to it?.endMs }

    /** Photos one after another, like a Reel: 2 s each, the last holding to the end (6 s). */
    private fun photos(): Project = project(
        listOf(
            rect("a", 0f, 0f, 10f, 10f).copy(animation = LayerAnimation(startMs = 0, endMs = 2_000)),
            rect("b", 0f, 0f, 10f, 10f).copy(animation = LayerAnimation(startMs = 2_000, endMs = 4_000)),
            rect("c", 0f, 0f, 10f, 10f).copy(animation = LayerAnimation(startMs = 4_000)),
        ),
    ).let { it.copy(timeline = it.timeline.copy(durationMs = 6_000)) }

    @Test
    fun anyLayerSplitsInTwoAtThePlayhead() {
        val base = photos().let { p ->
            p.copy(layers = p.layers.map { if (it.id == "b") it.withAnimation(it.animation!!.copy(enter = Motion("fade"), exit = Motion("fade"))) else it })
        }
        val p = TimelineEdits.split("b", 3_000, "b2").apply(base)
        assertEquals(listOf("a", "b", "b2", "c"), p.layers.map { it.id })
        assertEquals(2_000L to 3_000L, p.window("b"))
        assertEquals(3_000L to 4_000L, p.window("b2"))
        assertEquals(Motion("fade"), p.findNode("b")!!.animation!!.enter, "the first part keeps the In")
        assertNull(p.findNode("b")!!.animation!!.exit)
        assertNull(p.findNode("b2")!!.animation!!.enter)
        assertEquals(Motion("fade"), p.findNode("b2")!!.animation!!.exit, "the second keeps the Out")
        // Too near an end: no cut.
        assertEquals(base, TimelineEdits.split("b", 2_050, "x").apply(base))
    }

    @Test
    fun trimToThePlayhead() {
        val p = photos()
        assertEquals(2_500L to 4_000L, TimelineEdits.cutBefore("b", 2_500).apply(p).window("b"))
        assertEquals(2_000L to 3_200L, TimelineEdits.cutAfter("b", 3_200).apply(p).window("b"))
        assertEquals(p, TimelineEdits.cutAfter("b", 5_000).apply(p), "the playhead isn't on it")
    }

    @Test
    fun deletingClosesTheGap() {
        val p = TimelineEdits.deleteRippled("b").apply(photos())
        assertEquals(listOf("a", "c"), p.layers.map { it.id })
        assertEquals(2_000L to null, p.window("c"))
        assertEquals(4_000L, p.timeline.durationMs)
    }

    @Test
    fun aDuplicateGoesRightAfterAndTheRestMoveAlong() {
        val p = TimelineEdits.duplicateAfter("b", "b2").apply(photos())
        assertEquals(listOf("a", "b", "b2", "c"), p.layers.map { it.id })
        assertEquals(4_000L to 6_000L, p.window("b2"))
        assertEquals(6_000L to null, p.window("c"))
        assertEquals(8_000L, p.timeline.durationMs)
    }

    @Test
    fun theTotalLengthFitsTheContentOrTheMusic() {
        // The last photo holds to the end: it counts as a second.
        assertEquals(5_000L, TimelineEdits.contentEnd(photos()))
        assertEquals(5_000L, TimelineEdits.fitToContent.apply(photos()).timeline.durationMs)
        assertEquals(15_000L, TimelineEdits.setTotal(15_000).apply(photos()).timeline.durationMs)
        val song = Asset("s", AssetType.AUDIO, "s.m4a", "s", durationMs = 30_000)
        val withMusic = photos().copy(assets = mapOf("s" to song), audio = listOf(AudioTrack("t", "s", trimStartMs = 5_000, trimEndMs = 15_000)))
        assertEquals(10_000L, TimelineEdits.fitToMusic.apply(withMusic).timeline.durationMs)
        assertEquals(10_000L, TimelineEdits.contentEnd(withMusic))
    }

    @Test
    fun editPointsAreEveryEdge() {
        assertEquals(listOf(0L, 2_000L, 4_000L, 6_000L), TimelineEdits.editPoints(photos()))
    }

    @Test
    fun theMusicMovesAndTrims() {
        val song = Asset("s", AssetType.AUDIO, "s.m4a", "s", durationMs = 30_000)
        val p = photos().copy(assets = mapOf("s" to song), audio = listOf(AudioTrack("t", "s", trimStartMs = 5_000, trimEndMs = 15_000)))
        val later = TimelineEdits.moveMusicTo(1_000).apply(p).audio.single()
        assertEquals(1_000L, later.startMs)
        val cut = TimelineEdits.cutMusicBefore(2_000).apply(p).audio.single()
        assertEquals(2_000L, cut.startMs)
        assertEquals(7_000L, cut.trimStartMs, "the song skips ahead by the same")
        val ended = TimelineEdits.cutMusicAfter(4_000).apply(p).audio.single()
        assertEquals(9_000L, ended.trimEndMs)
    }
}
