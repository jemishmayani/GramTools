package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.AudioTrack
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.Timeline
import com.insula.gramtools.core.model.Transform
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.VideoClip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SubtitlesTest {
    private val reel = NewProjects.format(CanvasFormat.STORY, 0).copy(timeline = Timeline(durationMs = 10_000))
    private val script = "Migraine is more than a bad headache. It can start with flashing lights, neck pain or yawning, up to a day before the pain begins.\n\nKeep a diary."

    private fun Project.texts() = subtitles!!.lines.map { it.text }

    @Test
    fun wordsAreCutWhereTheyreSaid() {
        val lines = SubtitleText.read(script).lines
        assertTrue(lines.all { it.length <= SubtitleText.LONGEST }, "$lines")
        assertEquals(script.split(Regex("\\s+")), lines.joinToString(" ").split(" "), "no word lost")
        assertEquals("Keep a diary.", lines.last())
        assertTrue(lines.any { it.endsWith("headache.") }, "$lines")
        assertTrue(lines.all { it.length >= 10 }, "no scraps: $lines")
        // Not at every full stop.
        assertEquals(listOf("Ask Dr. Shah about 3.5 mg."), SubtitleText.read("Ask Dr. Shah about 3.5 mg.").lines)
        // Hindi: the danda ends a sentence.
        assertEquals("सिरदर्द हर बार माइग्रेन नहीं होता।", SubtitleText.read("सिरदर्द हर बार माइग्रेन नहीं होता। डॉक्टर से मिलें और अपनी दवा समय पर लें।").lines.first())
        val long = "x".repeat(70)
        assertEquals(listOf(long), SubtitleText.read(long).lines)
        assertTrue(SubtitleText.read(" \n \n").lines.isEmpty())
    }

    @Test
    fun aSubtitleFileKeepsItsTimes() {
        val srt = "1\r\n00:00:01,000 --> 00:00:02,500\r\n<i>First</i>\r\nline\r\n\r\n2\r\n00:00:02,000 --> 00:00:04,000\r\nSecond\r\n"
        val p = SubtitleEdits.setWords(srt).apply(reel)
        assertEquals(listOf("First line", "Second"), p.texts())
        assertEquals(listOf(1000L to 2000L, 2000L to 4000L), p.subtitles!!.lines.map { it.startMs to it.endMs }, "never two at once")
        val vtt = SubtitleText.read("WEBVTT\n\n00:01.200 --> 00:03.000\nHello\n2\n00:03.000 --> 00:05.000\nThere")
        assertEquals(listOf("Hello", "There"), vtt.lines)
        assertEquals(1200L, vtt.times!!.first().first)
    }

    @Test
    fun linesFillTheDesignInTurn() {
        val p = SubtitleEdits.setWords(script).apply(reel)
        val lines = p.subtitles!!.lines
        assertEquals(0L, lines.first().startMs)
        assertEquals(10_000L, lines.last().endMs)
        lines.zipWithNext { a, b -> assertEquals(a.endMs, b.startMs) }
        val long = lines.maxBy { it.text.length }
        val short = lines.minBy { it.text.length }
        assertTrue(long.endMs - long.startMs > short.endMs - short.startMs)
        // A still design becomes as long as the words take.
        val still = SubtitleEdits.setWords(script).apply(reel.copy(timeline = Timeline()))
        assertTrue(still.timeline.durationMs in 5_000..20_000, "${still.timeline.durationMs}")
        assertSame(reel, SubtitleEdits.setWords("  ").apply(reel))
    }

    @Test
    fun wordsGoWhereSomeoneSpeaks() {
        val rec = Asset("rec", AssetType.AUDIO, "rec", "rec", durationMs = 3000)
        val p = reel.copy(assets = mapOf("rec" to rec), voice = listOf(AudioTrack("a", "rec", startMs = 1000), AudioTrack("b", "rec", startMs = 6000), AudioTrack("off", "rec", startMs = 4500, muted = true)))
        assertEquals(listOf(1000L..4000L, 6000L..9000L), SubtitleEdits.spoken(p))
        val lines = SubtitleEdits.setWords(script).apply(p).subtitles!!.lines
        assertEquals(1000L, lines.first().startMs)
        assertEquals(9000L, lines.last().endMs)
        lines.zipWithNext { a, b -> assertTrue(a.endMs <= b.startMs) }
        assertTrue(lines.none { it.startMs in 4000 until 6000 }, "nothing starts in the silence: $lines")
    }

    @Test
    fun aLineKeepsBetweenItsNeighbours() {
        val p = SubtitleEdits.setWords("One\nTwo\nThree").apply(reel)
        val (a, b, c) = p.subtitles!!.lines
        val moved = SubtitleEdits.setStart(b.id, a.startMs - 500).apply(p).subtitles!!.lines
        assertEquals(a.startMs + SubtitleText.SHORTEST_MS, moved[1].startMs)
        assertEquals(moved[1].startMs, moved[0].endMs, "the words change at one moment")
        val wide = SubtitleEdits.setTimes(b.id, 0, 99_000).apply(p).subtitles!!.lines
        assertEquals(a.endMs to c.startMs, wide[1].startMs to wide[1].endMs)
        val less = SubtitleEdits.setTimes(b.id, b.startMs + 500, b.endMs - 500).apply(p).subtitles!!.lines
        assertEquals(b.startMs + 500 to b.endMs - 500, less[1].startMs to less[1].endMs)
        val later = SubtitleEdits.moveAll(300).apply(p)
        assertEquals(300L, later.subtitles!!.lines.first().startMs)
        assertEquals(p.subtitles, SubtitleEdits.moveAll(-5000).apply(later).subtitles)
    }

    @Test
    fun tappingAlongSetsWhenEachBegins() {
        val p = SubtitleEdits.setWords("One\nTwo\nThree\nFour").apply(reel)
        val was = p.subtitles!!.lines
        val all = SubtitleEdits.tapped(0, listOf(500, 1500, 1500, 4000)).apply(p).subtitles!!.lines
        assertEquals(listOf(500L, 1500L, 1600L, 4000L), all.map { it.startMs })
        assertEquals(listOf(1500L, 1600L, 4000L), all.map { it.endMs }.take(3))
        // Stopped after two: the rest follow on, never over them.
        val part = SubtitleEdits.tapped(1, listOf(4000, 7000)).apply(p).subtitles!!.lines
        assertEquals(was[0], part[0])
        assertEquals(listOf(4000L, 7000L), part.subList(1, 3).map { it.startMs })
        part.zipWithNext { x, y -> assertTrue(x.endMs <= y.startMs) }
        assertEquals(4, part.size)
    }

    @Test
    fun linesNotTappedStayInsideTheVideo() {
        val p = SubtitleEdits.setWords("One\nTwo\nThree\nFour").apply(reel)
        val end = p.timeline.durationMs
        for (late in listOf(end / 2, end - 4_000L, end - 2_000L, end - 800L)) {
            val lines = SubtitleEdits.tapped(0, listOf(late)).apply(p).subtitles!!.lines
            assertEquals(late, lines[0].startMs)
            assertTrue(lines.last().endMs <= end, "tapped at $late: $lines")
            assertTrue(lines.all { it.endMs > it.startMs }, "tapped at $late: $lines")
            lines.zipWithNext { x, y -> assertTrue(x.endMs <= y.startMs, "tapped at $late: $lines") }
        }
        assertEquals(end, SubtitleEdits.tapped(3, listOf(end - 500L)).apply(p).subtitles!!.lines.last().endMs)
    }

    @Test
    fun wordsInOnlyBracketsAndQuotesDontStopIt() {
        val said = SubtitleText.read("Then the doctor said )))) \"\"\"\" and [[]] )]\"' that it was only a very long headache.").lines
        assertTrue(said.size > 1)
        assertTrue(said.joinToString(" ").endsWith("headache."))
    }

    @Test
    fun aLineDraggedPastAnotherLeavesItAlone() {
        val p = SubtitleEdits.setWords("1\n00:00:01,000 --> 00:00:02,000\nOne\n\n2\n00:00:05,000 --> 00:00:06,000\nTwo").apply(reel)
        val (one, two) = p.subtitles!!.lines
        // Two's start dragged back past the end of One, and on.
        val q = listOf(4000L, 2000L, 1500L).fold(p) { q, ms -> SubtitleEdits.setStart(two.id, ms, together = false).apply(q) }
        assertEquals(listOf(one.copy(), two.copy(startMs = 2000)), q.subtitles!!.lines)
        // Lines that follow straight on still change at one moment.
        val r = SubtitleEdits.setStart(two.id, 1500, together = true).apply(q)
        assertEquals(1500L, r.subtitles!!.lines[0].endMs)
        assertEquals(1500L, r.subtitles!!.lines[1].startMs)
    }

    @Test
    fun subtitlesStayWithTheFirstSlide() {
        val p = SubtitleEdits.setWords("One\nTwo").apply(reel)
        val two = SlideEdits.insert(1).apply(p)
        assertTrue(SubtitleEdits.fits(two), "they can still be changed")
        assertTrue(!SubtitleEdits.fits(two.copy(subtitles = null)))
        assertTrue(SlideMotion.moves(two, 0), "words that change make it a video")
        assertTrue(!SlideMotion.moves(two, 1))
        assertEquals(two.subtitles!!.lines.last().endMs, SlideMotion.lengthOf(two, 0))
        assertEquals(listOf(true, false), Resize.slidesApart(two).map { it.subtitles != null })
    }

    @Test
    fun anotherPartOfTheSongKeepsItsBeats() {
        val p = cutTo(listOf(1000, 2000, 3000), photo("a", 0, null))
        val song = p.assets.getValue("song")
        val part = MusicEdits.setPart(song, "t2", com.insula.gramtools.core.model.SongPart(500, 20_000)).apply(p)
        assertEquals(listOf(1000L, 2000L, 3000L), part.audio.single().beats)
        assertEquals(listOf(500L, 1500L, 2500L), MusicEdits.beats(part))
        assertEquals(emptyList(), MusicEdits.set(song.copy(id = "other"), "t3").apply(p).audio.single().beats, "another song has its own")
    }

    @Test
    fun linesAreAddedAndRemoved() {
        val p = SubtitleEdits.setWords("1\n00:00:01,000 --> 00:00:02,000\nOne\n\n2\n00:00:05,000 --> 00:00:06,000\nTwo").apply(reel)
        val added = SubtitleEdits.addLine("new", "Hi", 3000).apply(p)
        assertEquals(listOf("One", "Hi", "Two"), added.texts())
        assertEquals(5000L, added.subtitles!!.lines[1].endMs)
        assertSame(p, SubtitleEdits.addLine("new", "Hi", 1500).apply(p))
        val one = p.subtitles!!.lines.fold(p) { q, l -> SubtitleEdits.removeLine(l.id).apply(q) }
        assertNull(one.subtitles, "none left")
    }

    @Test
    fun theirLookFollowsTheBrand() {
        val p = SubtitleEdits.setWords("One").apply(reel)
        assertEquals(SubtitleLook.BRAND, SubtitleEdits.lookOf(p, p.subtitles!!))
        val yellow = Color(0xFFFFE135.toInt())
        val brand = Brand(mapOf(ColorRole.PRIMARY to yellow), FontRef(family = "poppins", weight = 700), FontRef(family = "inter"))
        val b = BrandEdits.apply(brand).apply(p)
        assertEquals(yellow, (b.subtitles!!.style.background!!.paint as Fill.Solid).color)
        assertEquals("poppins", b.subtitles!!.style.font.family)
        assertTrue(ColorTheory.contrast((b.subtitles!!.style.fill as Fill.Solid).color, yellow) > 4.5f)
        assertEquals(SubtitleLook.BRAND, SubtitleEdits.lookOf(b, b.subtitles!!))
        SubtitleLook.entries.forEach { look ->
            val q = SubtitleEdits.setSize(80f).apply(SubtitleEdits.setLook(look).apply(b))
            assertEquals(look, SubtitleEdits.lookOf(q, q.subtitles!!))
            assertEquals(80f, q.subtitles!!.style.size)
        }
        // New words keep the look and the place.
        val again = SubtitleEdits.setWords("Two").apply(SubtitleEdits.setPlace(0.3f).apply(SubtitleEdits.setLook(SubtitleLook.OUTLINE).apply(b)))
        assertEquals(0.3f, again.subtitles!!.place)
        assertEquals(SubtitleLook.OUTLINE, SubtitleEdits.lookOf(again, again.subtitles!!))
    }

    // --- Cuts on the beat ---

    private fun photo(id: String, from: Long, to: Long?, video: VideoClip? = null) = ImageNode(
        id = id, assetId = "a-$id", size = Size(100f, 100f), transform = Transform(position = Animatable(Vec2(540f, 960f))), video = video,
        animation = LayerAnimation(startMs = from, endMs = to),
    )

    private fun cutTo(beats: List<Long>, vararg n: ImageNode): Project {
        val song = Asset("song", AssetType.AUDIO, "song", "song", durationMs = 60_000)
        val clips = n.associate { it.assetId to Asset(it.assetId, if (it.video != null) AssetType.VIDEO else AssetType.IMAGE, it.assetId, it.assetId, 100, 100, durationMs = if (it.video != null) 4_000 else 0) }
        return reel.copy(layers = n.toList(), assets = clips + ("song" to song), audio = listOf(AudioTrack("t", "song", beats = beats)))
    }

    private fun Project.window(id: String) = layers.first { it.id == id }.let { ClipRuns.start(it) to TimelineEdits.endOf(this, it) }

    @Test
    fun photosChangeOnTheBeat() {
        val p = cutTo(listOf(0, 1900, 2400, 4100, 6200), photo("a", 0, 2000), photo("b", 2000, 4000), photo("c", 4000, null))
        assertEquals(listOf(2000L, 4000L), MusicEdits.cuts(p).map { it.at })
        val q = MusicEdits.cutToBeats.apply(p)
        assertEquals(listOf(0L to 1900L, 1900L to 4100L, 4100L to 10_000L), listOf("a", "b", "c").map { q.window(it) })
        assertSame(q, MusicEdits.cutToBeats.apply(q), "already there")
        val none = cutTo(emptyList(), photo("a", 0, 2000), photo("b", 2000, null))
        assertSame(none, MusicEdits.cutToBeats.apply(none))
    }

    @Test
    fun photosFadingIntoEachOtherKeepTheirFade() {
        val p = cutTo(listOf(2000, 4500), photo("a", 0, 2700), photo("b", 2300, 5000), photo("c", 4600, null))
        assertEquals(listOf(2500L, 4800L), MusicEdits.cuts(p).map { it.at })
        val q = MusicEdits.cutToBeats.apply(p)
        assertEquals(listOf(0L to 2200L, 1800L to 4700L, 4300L to 10_000L), listOf("a", "b", "c").map { q.window(it) })
    }

    @Test
    fun aClipWithNothingLeftKeepsItsCut() {
        // a's clip is 4 s and used up to its end: it can't go on to the beat at 4.6 s, nor b start before its film does.
        val p = cutTo(listOf(4600), photo("a", 0, 4000, VideoClip(loop = false)), photo("b", 4000, null))
        assertEquals(p, MusicEdits.cutToBeats.apply(p))
        val early = cutTo(listOf(3500), photo("a", 0, 4000), photo("b", 4000, null, VideoClip(loop = false)))
        assertEquals(early, MusicEdits.cutToBeats.apply(early))
        // The next nearest beat will do.
        val later = MusicEdits.cutToBeats.apply(cutTo(listOf(3700, 4400), photo("a", 0, 4000), photo("b", 4000, null, VideoClip(loop = false))))
        assertEquals(listOf(4400L), MusicEdits.cuts(later).map { it.at })
        val room = cutTo(listOf(3500), photo("a", 0, 4000), photo("b", 4000, 6000, VideoClip(trimStartMs = 1000, loop = false)))
        val moved = MusicEdits.cutToBeats.apply(room)
        assertNotEquals(room, moved)
        assertEquals(500L, (moved.layers[1] as ImageNode).video!!.trimStartMs, "every picture stays at its moment")
    }
}
