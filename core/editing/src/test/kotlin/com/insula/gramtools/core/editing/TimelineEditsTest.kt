package com.insula.gramtools.core.editing

import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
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

    private fun reelOf(count: Int, song: Boolean = true): Project = CarouselMaker.photosToReel(
        (1..count).map { Asset("p$it", AssetType.IMAGE, "p$it.jpg", "p$it", width = 1200, height = 1600) },
        if (song) Asset("song", AssetType.AUDIO, "song.m4a", "song", durationMs = 200_000, hasAudio = true) else null, 0,
        part = com.insula.gramtools.core.model.SongPart(20_000, 56_000),
    )

    @Test
    fun thePhotosOfAReelShareOneRow() {
        val reel = reelOf(9)
        val rows = TimelineEdits.rows(reel)
        assertEquals(1, rows.size, "rows: ${rows.map { r -> r.map { it.name } }}")
        assertEquals(reel.layers.map { it.id }, rows.single().map { it.id }, "in the order they play")
        // A title over them all has a row of its own, in front.
        val title = rect("title", 0f, 0f, 10f, 10f)
        val titled = reel.copy(layers = reel.layers + title)
        assertEquals(listOf(listOf("title"), reel.layers.map { it.id }), TimelineEdits.rows(titled).map { r -> r.map { it.id } })
        // The last photo moved over the first two: nothing in a row covers another.
        val moved = AnimationEdits.setWindow(reel.layers.last().id, 1_000, 6_000).apply(reel)
        assertEquals(listOf(7, 2), TimelineEdits.rows(moved).map { it.size })
    }

    @Test
    fun layersOnScreenAtTheSameTimeKeepTheirOwnRows() {
        val p = photos()
        assertEquals(3, TimelineEdits.rows(p).size, "shapes aren't photos")
        val still = reelOf(3).let { r -> r.copy(layers = r.layers.map { it.withAnimation(null) }) }
        assertEquals(3, TimelineEdits.rows(still).size)
    }

    @Test
    fun aReelFromPhotosMarksTheToolsItUsed() {
        val reel = reelOf(3)
        assertEquals(setOf("Animate", "Music"), ToolsInUse.of(reel, emptyList()))
        assertEquals(setOf("Animate"), ToolsInUse.of(reelOf(3, song = false), emptyList()))
        val photo = ToolsInUse.of(reel, listOf(reel.layers[1].id))
        assertEquals(setOf("Animate", "Length", "Crop"), photo)
        assertEquals(emptySet(), ToolsInUse.of(photos().let { p -> p.copy(layers = listOf(rect("x", 0f, 0f, 10f, 10f))) }, listOf("x")))
    }

    /** A Reel from photos, 2 s each, the last to the end (6 s). */
    private fun photoReel(): Project = photos().let { p ->
        p.copy(layers = p.layers.map { com.insula.gramtools.core.model.ImageNode(id = it.id, size = com.insula.gramtools.core.model.Size(10f, 10f), assetId = "x", transform = it.transform, animation = it.animation) })
    }

    @Test
    fun aPhotoTakenOutOfAReelLeavesNoBlankMoment() {
        assertTrue(TimelineEdits.takesTurns(photoReel(), "b"))
        val middle = TimelineEdits.deleteFromTurns("b").apply(photoReel())
        assertEquals(2_000L to null, middle.window("c"))
        assertEquals(4_000L, middle.timeline.durationMs)
        // Without the last one, the design ends where the one before it does.
        val last = TimelineEdits.deleteFromTurns("c").apply(photoReel())
        assertEquals(listOf("a", "b"), last.layers.map { it.id })
        assertEquals(4_000L, last.timeline.durationMs)
        assertEquals(2_000L to null, last.window("b"))
    }

    @Test
    fun aLayerThatOthersNeedLongerKeepsTheDesignAsLong() {
        val title = rect("title", 0f, 0f, 10f, 10f).copy(animation = LayerAnimation(startMs = 0, endMs = 5_000))
        val p = photoReel().let { it.copy(layers = it.layers + title) }
        assertEquals(5_000L, TimelineEdits.deleteFromTurns("c").apply(p).timeline.durationMs)
        assertEquals(0L to 5_000L, p.window("title"))
    }

    @Test
    fun aPhotoOnItsOwnTakesNoTurns() {
        assertFalse(TimelineEdits.takesTurns(photoReel().let { it.copy(layers = it.layers.take(1)) }, "a"))
        assertFalse(TimelineEdits.takesTurns(photoReel().let { it.copy(timeline = it.timeline.copy(durationMs = 0)) }, "a"))
    }

    /** A Reel opened on its last photo, and a tap on the photo you saw picked the last one. */
    @Test
    fun aReelIsEditedOnThePhotoOfTheMoment() {
        val title = rect("title", 0f, 0f, 10f, 10f).copy(animation = LayerAnimation(startMs = 5_000))
        // All in the same place, as in a Reel; the title is its own row and always there.
        val p = photoReel().let { r -> r.copy(layers = r.layers.map { (it as com.insula.gramtools.core.model.ImageNode).copy(transform = r.layers.first().transform) } + title) }
        fun on(ms: Long, vararg picked: String) = TimelineEdits.restAt(p, ms, picked.toSet()).layers.map { it.id }
        assertEquals(listOf("a", "title"), on(0))
        assertEquals(listOf("b", "title"), on(p.layers[1].animation!!.startMs + 100))
        assertEquals(listOf("c", "title"), on(p.timeline.durationMs))
        // The picked one shows, wherever the playhead is.
        assertEquals(listOf("b", "title"), on(0, "b"))
        // Photos that come one after another in places of their own are all there to arrange.
        val apart = p.copy(layers = p.layers.take(3).mapIndexed { i, n -> n.movedBy(i * 50f, 0f) })
        assertSame(apart, TimelineEdits.restAt(apart, 0))
    }

    /** The Timeline can be open over a design that doesn't move yet: Duplicate there closed the app. */
    @Test
    fun duplicatingInAStillDesignIsAPlainCopy() {
        val still = project(listOf(rect("a", 0f, 0f, 10f, 10f)))
        val p = TimelineEdits.duplicateAfter("a", "a2").apply(still)
        assertEquals(listOf("a", "a2"), p.layers.map { it.id })
        assertEquals(0L, p.timeline.durationMs)
    }
}
