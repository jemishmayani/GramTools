package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.valueAt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KeyframeEditsTest {
    private val base = project(listOf(rect("a", 100f, 100f, 50f, 50f)))

    private fun store(): EditorStore {
        var playhead = 0L
        val s = EditorStore(base)
        s.adjust = { label, b, a -> KeyframeEdits.keep(label, b, a, playhead) }
        playheadSetter = { playhead = it }
        return s
    }
    private var playheadSetter: (Long) -> Unit = {}

    @Test
    fun aFirstKeyframeHoldsThePoseAtTheStartAndAtThePlayhead() {
        val p = KeyframeEdits.add("a", 2000).apply(base)
        val pos = p.findNode("a")!!.transform.position
        assertEquals(listOf(0L, 2000L), pos.keyframes.map { it.timeMs })
        assertEquals(AnimationEdits.DEFAULT_LENGTH_MS, p.timeline.durationMs)
        assertTrue(KeyframeEdits.hasKeyframes(p.findNode("a")!!))
    }

    @Test
    fun movingAKeyframedLayerMovesOnlyTheKeyframeAtThePlayhead() {
        val s = store()
        s.dispatch("Keyframe", KeyframeEdits.add("a", 2000))
        playheadSetter(2000)
        s.dispatch("Move", Edits.moveBy(listOf("a"), Vec2(300f, 0f)))
        val pos = s.project.value.findNode("a")!!.transform.position
        assertEquals(Vec2(100f, 100f), pos.valueAt(0))
        assertEquals(Vec2(400f, 100f), pos.valueAt(2000))
        assertTrue(pos.valueAt(1000).x in 101f..399f, "in between, it travels")
        // A move at a moment with no keyframe adds one there.
        playheadSetter(4000)
        s.dispatch("Move", Edits.moveBy(listOf("a"), Vec2(0f, 50f)))
        val next = s.project.value.findNode("a")!!.transform.position
        assertEquals(listOf(0L, 2000L, 4000L), next.keyframes.map { it.timeMs })
        assertEquals(Vec2(400f, 150f), next.valueAt(4000))
        // Undo puts it back as it was.
        s.undo()
        assertEquals(listOf(0L, 2000L), s.project.value.findNode("a")!!.transform.position.keyframes.map { it.timeMs })
    }

    @Test
    fun layersWithoutKeyframesMoveAsUsual() {
        val s = store()
        playheadSetter(1500)
        s.dispatch("Move", Edits.moveBy(listOf("a"), Vec2(10f, 0f)))
        val n = s.project.value.findNode("a")!!
        assertFalse(KeyframeEdits.hasKeyframes(n))
        assertEquals(Vec2(110f, 100f), n.transform.position.value)
    }

    @Test
    fun removingAKeyframeLeavesTheOthers() {
        val p = KeyframeEdits.add("a", 2000).apply(base).let { KeyframeEdits.add("a", 4000).apply(it) }
        val q = KeyframeEdits.remove("a", 2000).apply(p)
        assertEquals(listOf(0L, 4000L), q.findNode("a")!!.transform.position.keyframes.map { it.timeMs })
        val r = KeyframeEdits.remove("a", 4000).apply(q)
        assertFalse(KeyframeEdits.hasKeyframes(r.findNode("a")!!), "one left: it becomes the layer's value")
    }
}

class KeyframeScopeTest {
    @Test
    fun onlyPosingEditsLandOnThePlayhead() {
        val base = project(listOf(rect("a", 100f, 100f, 50f, 50f)))
        val keyed = KeyframeEdits.add("a", 2000).apply(base)
        val moved = Edits.moveBy(listOf("a"), com.insula.gramtools.core.model.Vec2(1080f, 0f)).apply(keyed)
        // A slide move (not posing) shifts the whole path.
        val whole = KeyframeEdits.keep("Move slide", keyed, moved, 2000)
        assertEquals(listOf(1180f, 1180f), whole.findNode("a")!!.transform.position.keyframes.map { it.value.x })
    }
}
