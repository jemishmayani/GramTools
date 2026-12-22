package com.insula.gramtools.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class V23Test {
    private fun photo(id: String, start: Long, end: Long?, video: VideoClip? = null, t: Transition? = null, x: Float = 540f) = ImageNode(
        id = id, size = Size(1080f, 1920f), transform = Transform(Animatable(Vec2(x, 960f))), assetId = "asset-$id", video = video, transition = t,
        animation = LayerAnimation(startMs = start, endMs = end),
    )

    private fun design(vararg layers: ImageNode, ms: Long = 9_000) = NewProjects.format(CanvasFormat.REEL, 1L).copy(
        layers = layers.toList(), timeline = Timeline(ms),
        assets = layers.associate { it.assetId to Asset(it.assetId, if (it.isVideo) AssetType.VIDEO else AssetType.IMAGE, "f", "h", 1080, 1920, durationMs = if (it.isVideo) 10_000 else 0, hasAudio = it.isVideo) },
    )

    private fun Project.node(id: String) = layers.first { it.id == id } as ImageNode

    private fun Project.at(id: String, ms: Long) = Motions.stateAt(node(id).animation, ms, timeline.durationMs)

    @Test
    fun olderDesignsLoadWithPlainCuts() {
        val p = ProjectJson.load(requireNotNull(javaClass.getResource("/fixtures/project-v22.json")).readText()).project
        assertTrue(p.voice.isEmpty() && p.layers.filterIsInstance<ImageNode>().all { it.transition == null && it.cutFrom == null })
        assertSame(p, Transitions.shown(p))
    }

    @Test
    fun aTransitionGoesWhereOneFollowsAnother() {
        val p = design(photo("a", 0, 3000), photo("b", 3000, 6000), photo("c", 7000, null))
        assertNull(Transitions.before(p, "a"))
        assertEquals("a", Transitions.before(p, "b")?.id)
        assertNull(Transitions.before(p, "c"), "a gap comes before it")
        assertEquals(listOf("b"), Transitions.joins(p).map { it.id })
        val overlapping = design(photo("a", 0, 3400), photo("b", 3000, null))
        assertEquals("a", Transitions.before(overlapping, "b")?.id)
        val both = design(photo("a", 0, null), photo("b", 3000, null))
        assertNull(Transitions.before(both, "b"), "a layer that stays underneath isn't the one before")
    }

    @Test
    fun theOneBeforeStaysOnWhileTheNextComesIn() {
        for (kind in TransitionKind.entries.filter { it != TransitionKind.DIP }) {
            val p = design(photo("a", 0, 3000), photo("b", 3000, null, t = Transition(kind, 600)))
            assertNull(p.at("a", 3100))
            val s = Transitions.shown(p)
            assertEquals(MotionState.Rest, s.at("a", 2900), "$kind: untouched before the cut")
            assertTrue(s.at("a", 3300) != null && s.at("b", 3300)!! != MotionState.Rest, "$kind: both on screen")
            assertNull(s.at("a", 3700), "$kind: gone after")
            assertEquals(MotionState.Rest, s.at("b", 3700), "$kind: at rest after")
            assertEquals(p.timeline, s.timeline)
        }
    }

    @Test
    fun workedOutOnlyOnce() {
        val s = Transitions.shown(design(photo("a", 0, 3000), photo("b", 3000, null, t = Transition(TransitionKind.FADE, 600))))
        assertSame(s, Transitions.shown(s))
        // The one coming in still fades when it's drawn apart from the one before it, as it is while it's selected.
        assertEquals(0.5f, s.copy(layers = s.layers.filter { it.id == "b" }).at("b", 3300)!!.opacity, 0.01f)
    }

    @Test
    fun aPushMovesBothTogether() {
        for (d in MotionDirection.entries) {
            val s = Transitions.shown(design(photo("a", 0, 3000), photo("b", 3000, null, t = Transition(TransitionKind.PUSH, 600, d))))
            for (ms in 3000L..3590L step 60L) {
                val a = s.at("a", ms)!!
                val b = s.at("b", ms)!!
                val gap = kotlin.math.abs(a.dx - b.dx) + kotlin.math.abs(a.dy - b.dy)
                val full = if (d == MotionDirection.UP || d == MotionDirection.DOWN) 1920f else 1080f
                assertEquals(full, gap, 1f, "$d at $ms: edge to edge")
            }
        }
    }

    @Test
    fun aDipFadesOutThenIn() {
        val s = Transitions.shown(design(photo("a", 0, 3000), photo("b", 3000, null, t = Transition(TransitionKind.DIP, 800))))
        assertEquals(0.5f, s.at("a", 2800)!!.opacity, 0.01f)
        assertNull(s.at("a", 3000))
        assertEquals(0.5f, s.at("b", 3200)!!.opacity, 0.01f)
    }

    @Test
    fun theLowerOneLeavesWhenTheNextIsUnderIt() {
        val p = design(photo("b", 3000, null, t = Transition(TransitionKind.FADE, 600)), photo("a", 0, 3000))
        val s = Transitions.shown(p)
        assertEquals(0.5f, s.at("a", 3300)!!.opacity, 0.02f)
        assertEquals(MotionState.Rest, s.at("b", 3300))
    }

    @Test
    fun clipsPlayOnAndTheirSoundCrossesOver() {
        val a = photo("a", 0, 3000, VideoClip(trimEndMs = 3000))
        val b = photo("b", 3000, null, VideoClip(trimStartMs = 1000), Transition(TransitionKind.FADE, 600))
        val s = Transitions.shown(design(a, b))
        val shown = s.node("a").video!!
        assertEquals(3600L, shown.trimEndMs)
        assertEquals(3300L, shown.sourceAt(3300, 10_000), "still moving under the next one")
        assertEquals(0.5f, shown.loudnessAt(3300, 10_000, 3600), 0.01f)
        assertEquals(0.5f, s.node("b").video!!.loudnessAt(300, 10_000, 6000), 0.01f)
        assertEquals(1f, shown.loudnessAt(2900, 10_000, 3600), 0.01f)
        // Nothing left of its file: it holds its last picture.
        val ended = design(photo("a", 0, 3000, VideoClip(trimStartMs = 7000)), b)
        assertNull(Transitions.shown(ended).node("a").video!!.trimEndMs)
        assertEquals(9_999L, Transitions.shown(ended).node("a").video!!.sourceAt(3300, 10_000))
        // Already holding its last picture before the cut: it goes on holding it.
        val holding = design(photo("a", 0, 3000, VideoClip(trimEndMs = 1000)), b)
        assertEquals(1000L, Transitions.shown(holding).node("a").video!!.trimEndMs)
    }

    @Test
    fun oneAfterAnotherEachGetsItsOwn() {
        val t = Transition(TransitionKind.PUSH, 500)
        val s = Transitions.shown(design(photo("a", 0, 2000), photo("b", 2000, 4000, t = t), photo("c", 4000, null, t = t)))
        assertTrue(s.node("b").animation!!.let { it.enter != null && it.exit != null && it.endMs == 4500L })
        // A transition longer than the clip it leads to ends with it.
        val short = Transitions.shown(design(photo("a", 0, 2000), photo("b", 2000, 2300, t = t.copy(durationMs = 1500)), photo("c", 2300, null)))
        assertEquals(300L, short.node("b").animation!!.enter!!.durationMs)
    }

    @Test
    fun usedFilesIncludeRecordingsAndTheWholePhoto() {
        val p = design(photo("a", 0, null).copy(cutFrom = "whole")).let {
            it.copy(voice = listOf(AudioTrack("v", "rec")), assets = it.assets + listOf("whole", "rec", "gone").associateWith { id -> Asset(id, AssetType.IMAGE, id, id) })
        }
        assertEquals(setOf("asset-a", "whole", "rec"), p.withUsedAssetsOnly().assets.keys)
        assertEquals(p, ProjectJson.decode(ProjectJson.encode(p)))
    }
}
