package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.allNodes
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.MotionDirection
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.PhotoFilter
import com.insula.gramtools.core.model.Pin
import com.insula.gramtools.core.model.PinEdge
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ProjectJson
import com.insula.gramtools.core.model.Rect
import com.insula.gramtools.core.model.Size
import com.insula.gramtools.core.model.SongPart
import com.insula.gramtools.core.model.Transition
import com.insula.gramtools.core.model.TransitionKind
import com.insula.gramtools.core.model.Transitions
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.stillAt
import com.insula.gramtools.core.model.usedAssetIds
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Slides, collages, clips, music, recordings, subtitles, transitions, keyframes, motions, filters
 * and resizing, one after another in every order, on designs from each maker: nothing fails, no
 * layer is lost in time, no file is forgotten, and what's saved is what was made.
 */
class EveryEditTogetherTest {
    private val measure = TextHeight { n -> maxOf(1, (n.text.length + 9) / 10) * n.style.size * n.style.lineHeight }
    private fun photo(i: Int) = Asset("p$i", AssetType.IMAGE, "p$i.jpg", "p$i", 1200 + i * 100, 1600 - i * 90)
    private fun video(i: Int, ms: Long) = Asset("v$i", AssetType.VIDEO, "v$i.mp4", "v$i", 1080, if (i % 2 == 0) 1920 else 600, durationMs = ms, hasAudio = i % 3 != 0)
    private fun sound(i: Int, ms: Long) = Asset("s$i", AssetType.AUDIO, "s$i.m4a", "s$i", 0, 0, durationMs = ms, hasAudio = true)

    private fun start(r: Random): Project {
        val photos = List(r.nextInt(2, 6)) { photo(it) }
        return when (r.nextInt(6)) {
            0 -> CarouselMaker.photosToReel(photos, if (r.nextBoolean()) sound(0, 90_000) else null, 0L)
            1 -> CarouselMaker.photoDump(photos, CarouselAspect.entries.random(r), 1, 0L)
            2 -> CarouselMaker.panorama(photo(0), CarouselAspect.entries.random(r), r.nextInt(2, 6), 0L)
            3 -> BuiltInTemplates.all.random(r).build()
            4 -> ClipRuns.add(List(3) { video(it, r.nextLong(400, 20_000)) }, Rect(0f, 0f, 1080f, 1920f), List(3) { "c$it" }, 0).apply(NewProjects.format(CanvasFormat.REEL, 0L))
            else -> NewProjects.format(CanvasFormat.entries.random(r), 0L)
        }.copy(id = "p", name = "T")
    }

    private fun edit(r: Random, p: Project, step: Int): Pair<String, Command> {
        val ids = p.allNodes().map { it.id }
        val id = ids.randomOrNull(r) ?: "none"
        val some = List(r.nextInt(1, 4)) { ids.randomOrNull(r) ?: "none" }.distinct()
        val at = r.nextLong(0, p.timeline.durationMs + 500)
        val slide = r.nextInt(0, p.slides.size + 1)
        val collage = p.allNodes().filterIsInstance<CollageNode>().randomOrNull(r)?.id ?: "none"
        val line = p.subtitles?.lines?.randomOrNull(r)?.id ?: "none"
        val area = p.slideRect(minOf(slide, p.slides.lastIndex))
        fun fresh(what: String) = "$what$step"
        return when (r.nextInt(48)) {
            0 -> "add slide" to SlideEdits.insert(slide)
            1 -> "duplicate slide" to SlideEdits.duplicate(slide)
            2 -> "delete slide" to SlideEdits.delete(slide)
            3 -> "move slide" to SlideEdits.move(slide, r.nextInt(0, p.slides.size + 1))
            4 -> "to slide" to SlideEdits.moveToSlide(some, slide)
            5 -> "paste" to p.layers.shuffled(r).take(2).let { n -> SlideEdits.paste(n, 0, slide, n.indices.map { fresh("paste$it-") }) }
            6 -> "slide background" to SlideEdits.setSlideBackground(slide, if (r.nextBoolean()) null else Fill.Solid(Color(r.nextInt())))
            7, 8 -> "collage" to CollageEdits.create(fresh("col"), Vec2(area.left + 300f, 400f), Size(600f, 600f), CollageLayouts.forPhotos(r.nextInt(2, 10)).random(r).layout, List(r.nextInt(0, 4)) { photo(it) })
            9 -> "collage layout" to CollageEdits.setLayout(collage, CollageLayouts.forPhotos(r.nextInt(2, 10)).random(r).layout)
            10 -> "collage fill" to CollageEdits.fill(collage, List(r.nextInt(1, 5)) { if (r.nextBoolean()) photo(it) else video(it, 5_000) })
            11 -> "collage swap" to CollageEdits.swap(collage, r.nextInt(0, 9), r.nextInt(0, 9))
            12 -> "collage ungroup" to CollageEdits.ungroup(collage)
            13 -> "collage style" to CollageStyles.apply(collage, CollageStyles.all.random(r))
            14 -> "divider" to CollageEdits.moveDivider(collage, r.nextBoolean(), r.nextInt(0, 3), r.nextFloat())
            15 -> "music" to MusicEdits.setPart(sound(0, 90_000), "m", SongPart(1_000, r.nextLong(2_000, 90_000)))
            16 -> "beats" to MusicEdits.setBeats(List(100) { it * 510L })
            17 -> "cut to beats" to MusicEdits.cutToBeats
            18 -> "voice" to VoiceEdits.add(fresh("voice"), sound(1, r.nextLong(300, 30_000)), at)
            19 -> "move voice" to VoiceEdits.moveTo(p.voice.randomOrNull(r)?.id ?: "none", at)
            20 -> "subtitles" to SubtitleEdits.setWords("One line here. And another one! Then the last words of all?\n\nA new part")
            21 -> "subtitle times" to SubtitleEdits.setTimes(line, at, at + r.nextLong(-500, 3_000))
            22 -> "subtitle start" to SubtitleEdits.setStart(line, at)
            23 -> "subtitle line" to SubtitleEdits.addLine(fresh("l"), "Hello", at)
            24 -> "tapped" to SubtitleEdits.tapped(0, List(r.nextInt(1, 4)) { at + it * 700L })
            25 -> "transition" to TransitionEdits.setAll(if (r.nextInt(4) == 0) null else Transition(TransitionKind.entries.random(r), r.nextLong(200, 2_000), MotionDirection.entries.random(r)))
            26, 27 -> "keyframe" to KeyframeEdits.add(id, at)
            28 -> "move keyframe" to (p.findNode(id)?.let { KeyframeEdits.times(it) }?.randomOrNull(r) ?: 0L).let { KeyframeEdits.move(id, it, at) }
            29 -> "remove keyframe" to KeyframeEdits.remove(id, at)
            30 -> "keyframe easing" to KeyframeEdits.setEasing(id, at, Easing.entries.random(r))
            31 -> "motion" to MotionSlot.entries.random(r).let { s -> AnimationEdits.setSmart(some, s, MotionCatalog.presetsFor(s, MotionCatalog.kindOf(some.mapNotNull { p.findNode(it) })).random(r)) }
            32 -> "animate design" to AnimationEdits.animateDesign(AnimationEdits.DesignStyle.entries.random(r))
            33 -> "length" to AnimationEdits.setLength(r.nextLong(100, 100_000))
            34 -> "clear animation" to if (r.nextInt(3) == 0) AnimationEdits.clearAll else AnimationEdits.clear(some)
            35, 36 -> "add clips" to List(r.nextInt(1, 4)) { video(it, r.nextLong(100, 30_000)) }.let { v ->
                ClipRuns.add(v, area, v.indices.map { fresh("clip$it-") }, minOf(slide, p.slides.lastIndex))
            }
            37 -> "split" to TimelineEdits.split(id, at, fresh("split"))
            38 -> "delete in turn" to TimelineEdits.deleteFromTurns(p.layers.randomOrNull(r)?.id ?: "none")
            39 -> "duplicate after" to TimelineEdits.duplicateAfter(id, fresh("after"))
            40 -> "move clip" to ClipRuns.move(id, if (r.nextBoolean()) 1 else -1)
            41 -> "speed" to ClipRuns.retime(id) { it.copy(speed = listOf(.25f, .5f, 1.5f, 4f).random(r), loop = r.nextInt(5) == 0) }
            42 -> "replace clip" to ClipRuns.replace(id, video(r.nextInt(4), r.nextLong(100, 30_000)))
            43 -> "filter" to FilterEdits.set(some, PhotoFilter("vivid", r.nextFloat()))
            44 -> "pin" to PinEdits.set(some, Pin(PinEdge.entries.random(r), PinEdge.entries.random(r)))
            45 -> "group" to Edits.group(some, fresh("g"))
            46 -> "cut out" to CutoutEdits.remove(id, photo(9))
            else -> "resize" to Command { q -> Resize.to(q, CanvasFormat.entries.random(r), measure).project }
        }
    }

    private fun check(p: Project, after: String) {
        val nodes = p.allNodes()
        assertEquals(nodes.size, nodes.map { it.id }.toSet().size, "the same id twice after $after")
        nodes.forEach { n ->
            val t = n.transform
            assertTrue(listOf(n.size.width, n.size.height, t.position.value.x, t.position.value.y, t.rotation.value, t.scale.value.x, t.scale.value.y).all { it.isFinite() }, "${n.id} isn't anywhere after $after")
        }
        assertTrue(p.usedAssetIds().all { it in p.assets }, "a file nobody knows after $after: ${p.usedAssetIds() - p.assets.keys}")
        val len = p.timeline.durationMs
        if (len > 0L) p.layers.forEach { n -> n.animation?.let { a -> assertTrue(a.startMs < len, "${n.id} starts at ${a.startMs} of $len after $after") } }
        // What's drawn, heard and shown small can always be worked out.
        Transitions.shown(p).also { s -> assertEquals(p.layers.map { it.id }, s.layers.map { it.id }) }
        p.stillAt(p.coverMs)
        TimelineEdits.rows(p).also { rows -> assertEquals(p.layers.size, rows.sumOf { it.size }) }
        p.slides.indices.forEach { SlideMotion.moves(p, it); SlideMotion.lengthOf(p, it).also { ms -> assertTrue(ms in 0..len) } }
    }

    private fun run(seeds: IntRange) {
        for (seed in seeds) {
            val r = Random(seed)
            val store = EditorStore(start(r))
            val states = mutableListOf(store.project.value)
            val done = mutableListOf<String>()
            repeat(25) { step ->
                val (name, cmd) = edit(r, store.project.value, step)
                done += name
                try {
                    store.dispatch(name, cmd)
                    check(store.project.value, "seed $seed: $done")
                } catch (e: Exception) {
                    throw AssertionError("seed $seed: $done failed: $e", e)
                }
                if (store.project.value !== states.last()) states += store.project.value
            }
            assertEquals(store.project.value, ProjectJson.decode(ProjectJson.encode(store.project.value)), "seed $seed: not saved as it was")
            // Undo goes back through every step to how it began.
            for (s in states.dropLast(1).asReversed()) {
                store.undo()
                assertEquals(s, store.project.value, "seed $seed: undo of $done")
            }
        }
    }

    @Test fun inAnyOrder() = run(1..150)
    @Test fun inAnyOtherOrder() = run(151..300)
}
