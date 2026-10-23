package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.editing.geometry.withCommon
import com.insula.gramtools.core.model.Animatable
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.Keyframe
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Vec2
import com.insula.gramtools.core.model.valueAt

/**
 * Keyframes: a layer's position, size, rotation and opacity at chosen moments, blended in between.
 * Once a property has keyframes, editing the layer changes the keyframe at the playhead (adding
 * one there if needed) instead of the whole path.
 */
object KeyframeEdits {
    /** Edits that pose a layer (gestures and the Position, Size, Rotate and Opacity tools). */
    val POSING = setOf("Move", "Resize", "Rotate", "Position", "Size", "Opacity", "Nudge", "Align", "Distribute")

    /** Easing of new keyframes. */
    private val EASE = Easing.SMOOTH

    fun hasKeyframes(n: Node): Boolean = n.transform.position.isAnimated || n.transform.scale.isAnimated ||
        n.transform.rotation.isAnimated || n.opacity.isAnimated

    /** Every moment the layer has a keyframe (any property), in order. */
    fun times(n: Node): List<Long> = (n.transform.position.keyframes.map { it.timeMs } + n.transform.scale.keyframes.map { it.timeMs } +
        n.transform.rotation.keyframes.map { it.timeMs } + n.opacity.keyframes.map { it.timeMs }).distinct().sorted()

    /** [a] with a keyframe at [t] holding [v] (replacing one already there). */
    fun <T> Animatable<T>.keyedAt(t: Long, v: T, easing: Easing = EASE): Animatable<T> {
        val others = keyframes.filter { it.timeMs != t }
        val kept = keyframes.firstOrNull { it.timeMs == t }?.easing ?: easing
        return copy(keyframes = (others + Keyframe(t, v, kept)).sortedBy { it.timeMs })
    }

    private fun <T> Animatable<T>.started(t: Long, v: T): Animatable<T> =
        if (isAnimated) keyedAt(t, v) else if (t == 0L) copy(keyframes = listOf(Keyframe(0L, value, EASE))) else copy(keyframes = listOf(Keyframe(0L, value, EASE), Keyframe(t, v, EASE)))

    private val lerpVec = { a: Vec2, b: Vec2, f: Float -> Vec2(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f) }
    private val lerpF = { a: Float, b: Float, f: Float -> a + (b - a) * f }

    /** Records layer [id]'s pose at [timeMs] as a keyframe of all four properties. */
    fun add(id: String, timeMs: Long) = Command { p ->
        p.updateNode(id) { n ->
            val t = n.transform
            val tr = t.copy(
                position = t.position.started(timeMs, t.position.valueAt(timeMs, lerpVec)),
                scale = t.scale.started(timeMs, t.scale.valueAt(timeMs, lerpVec)),
                rotation = t.rotation.started(timeMs, t.rotation.valueAt(timeMs, lerpF)),
            )
            n.withCommon(transform = tr, opacity = n.opacity.started(timeMs, n.opacity.valueAt(timeMs, lerpF)))
        }.let { q -> if (q.timeline.durationMs > 0L) q else q.copy(timeline = q.timeline.copy(durationMs = AnimationEdits.DEFAULT_LENGTH_MS)) }
    }

    /** Removes layer [id]'s keyframes at [timeMs]; a property left with one keyframe holds it as its value. */
    fun remove(id: String, timeMs: Long) = Command { p ->
        fun <T> Animatable<T>.without(): Animatable<T> {
            val rest = keyframes.filter { it.timeMs != timeMs }
            return when {
                rest.size == keyframes.size -> this
                rest.size <= 1 -> Animatable(rest.firstOrNull()?.value ?: value)
                else -> copy(keyframes = rest)
            }
        }
        p.updateNode(id) { n ->
            val t = n.transform
            n.withCommon(transform = t.copy(position = t.position.without(), scale = t.scale.without(), rotation = t.rotation.without()), opacity = n.opacity.without())
        }
    }

    /**
     * For [EditorStore.adjust]: an edit that changed a keyframed property of a layer lands on the
     * keyframe at [timeMs] instead (moves and turns by how much they moved it, sizes by how much
     * they scaled it, opacity as set). Properties without keyframes change as usual.
     */
    fun keep(label: String, before: Project, after: Project, timeMs: Long): Project {
        // Only direct posing lands on the playhead; moving slides, grouping and the like move whole paths.
        if (label !in POSING || after === before) return after
        val old = HashMap<String, Node>()
        fun index(n: Node) {
            old[n.id] = n
            when (n) {
                is GroupNode -> n.children.forEach(::index)
                is CollageNode -> n.cells.forEach(::index)
                else -> Unit
            }
        }
        before.layers.forEach(::index)
        var changed = false
        fun fix(n: Node): Node {
            val b = old[n.id]
            val inner = when (n) {
                is GroupNode -> n.children.map(::fix).let { if (it == n.children) n else n.copy(children = it) }
                else -> n
            }
            if (b == null || b === n || !hasKeyframes(b)) return inner
            val bt = b.transform
            val nt = inner.transform
            val pos = if (bt.position.isAnimated && nt.position.value != bt.position.value) {
                val d = Vec2(nt.position.value.x - bt.position.value.x, nt.position.value.y - bt.position.value.y)
                val at = bt.position.valueAt(timeMs, lerpVec)
                bt.position.keyedAt(timeMs, Vec2(at.x + d.x, at.y + d.y))
            } else if (bt.position.isAnimated) bt.position else nt.position
            val rot = if (bt.rotation.isAnimated && nt.rotation.value != bt.rotation.value) {
                bt.rotation.keyedAt(timeMs, bt.rotation.valueAt(timeMs, lerpF) + (nt.rotation.value - bt.rotation.value))
            } else if (bt.rotation.isAnimated) bt.rotation else nt.rotation
            val scl = if (bt.scale.isAnimated && nt.scale.value != bt.scale.value) {
                val at = bt.scale.valueAt(timeMs, lerpVec)
                fun ratio(new: Float, was: Float) = if (was == 0f) 1f else new / was
                bt.scale.keyedAt(timeMs, Vec2(at.x * ratio(nt.scale.value.x, bt.scale.value.x), at.y * ratio(nt.scale.value.y, bt.scale.value.y)))
            } else if (bt.scale.isAnimated) bt.scale else nt.scale
            val op = if (b.opacity.isAnimated && inner.opacity.value != b.opacity.value) b.opacity.keyedAt(timeMs, inner.opacity.value)
            else if (b.opacity.isAnimated) b.opacity else inner.opacity
            val tr = nt.copy(position = pos, rotation = rot, scale = scl)
            if (tr == nt && op == inner.opacity) return inner
            changed = true
            return inner.withCommon(transform = tr, opacity = op)
        }
        val layers = after.layers.map(::fix)
        return if (changed) after.copy(layers = layers) else after
    }
}
