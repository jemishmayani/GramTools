package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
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
/** The properties a keyframe can hold, in the order the Timeline lists them. */
enum class KeyedProperty(val label: String) { POSITION("Position"), SIZE("Size"), ROTATION("Rotation"), OPACITY("Opacity") }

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

    /**
     * Removes layer [id]'s keyframes at [timeMs] ([property] only, or every property when null); a
     * property left with one keyframe holds it as its value.
     */
    fun remove(id: String, timeMs: Long, property: KeyedProperty? = null) = Command { p ->
        p.updateNode(id) { n ->
            n.mapKeyed(property, object : KeyframeChange {
                override fun <T> on(a: Animatable<T>): Animatable<T> {
                    val rest = a.keyframes.filter { it.timeMs != timeMs }
                    return when {
                        rest.size == a.keyframes.size -> a
                        rest.size <= 1 -> Animatable(rest.firstOrNull()?.value ?: a.value)
                        else -> a.copy(keyframes = rest)
                    }
                }
            })
        }
    }

    /** The properties of [n] that have keyframes, in a fixed order. */
    fun keyed(n: Node): List<KeyedProperty> = KeyedProperty.entries.filter { n.keyframeTimes(it).isNotEmpty() }

    /** The moments [property] of [n] has keyframes. */
    fun times(n: Node, property: KeyedProperty): List<Long> = n.keyframeTimes(property)

    /** The ease out of [n]'s keyframe at [timeMs] ([property], or the first property keyed there). */
    fun easingAt(n: Node, timeMs: Long, property: KeyedProperty? = null): Easing? =
        (property?.let { listOf(it) } ?: KeyedProperty.entries).firstNotNullOfOrNull { prop ->
            when (prop) {
                KeyedProperty.POSITION -> n.transform.position.keyframes.firstOrNull { it.timeMs == timeMs }?.easing
                KeyedProperty.SIZE -> n.transform.scale.keyframes.firstOrNull { it.timeMs == timeMs }?.easing
                KeyedProperty.ROTATION -> n.transform.rotation.keyframes.firstOrNull { it.timeMs == timeMs }?.easing
                KeyedProperty.OPACITY -> n.opacity.keyframes.firstOrNull { it.timeMs == timeMs }?.easing
            }
        }

    /**
     * How far layer [id]'s keyframe at [fromMs] may move: strictly between its neighbours (in every
     * property it moves with), and within 0..[lengthMs].
     */
    fun moveRange(n: Node, fromMs: Long, lengthMs: Long, property: KeyedProperty? = null): LongRange {
        var lo = 0L
        var hi = lengthMs.coerceAtLeast(0L)
        (property?.let { listOf(it) } ?: KeyedProperty.entries).forEach { prop ->
            val ts = n.keyframeTimes(prop)
            if (fromMs !in ts) return@forEach
            ts.lastOrNull { it < fromMs }?.let { lo = maxOf(lo, it + 1L) }
            ts.firstOrNull { it > fromMs }?.let { hi = minOf(hi, it - 1L) }
        }
        return lo..maxOf(lo, hi)
    }

    /**
     * Moves layer [id]'s keyframe at [fromMs] to [toMs] ([property] only, or that moment in every
     * property). It can't pass a neighbouring keyframe or leave the design, so the order stays.
     */
    fun move(id: String, fromMs: Long, toMs: Long, property: KeyedProperty? = null) = Command { p ->
        val n = p.findNode(id) ?: return@Command p
        val to = toMs.coerceIn(moveRange(n, fromMs, maxOf(p.timeline.durationMs, fromMs), property))
        if (to == fromMs) return@Command p
        p.updateNode(id) { node ->
            node.mapKeyed(property, object : KeyframeChange {
                override fun <T> on(a: Animatable<T>): Animatable<T> =
                    if (a.keyframes.none { it.timeMs == fromMs }) a
                    else a.copy(keyframes = a.keyframes.map { if (it.timeMs == fromMs) it.copy(timeMs = to) else it }.sortedBy { it.timeMs })
            })
        }
    }

    /** Sets the ease out of layer [id]'s keyframe at [timeMs] ([property] only, or every property). */
    fun setEasing(id: String, timeMs: Long, easing: Easing, property: KeyedProperty? = null) = Command { p ->
        p.updateNode(id) { node ->
            node.mapKeyed(property, object : KeyframeChange {
                override fun <T> on(a: Animatable<T>): Animatable<T> =
                    if (a.keyframes.none { it.timeMs == timeMs }) a
                    else a.copy(keyframes = a.keyframes.map { if (it.timeMs == timeMs) it.copy(easing = easing) else it })
            })
        }
    }

    private fun Node.keyframeTimes(property: KeyedProperty): List<Long> = when (property) {
        KeyedProperty.POSITION -> transform.position.keyframes.map { it.timeMs }
        KeyedProperty.SIZE -> transform.scale.keyframes.map { it.timeMs }
        KeyedProperty.ROTATION -> transform.rotation.keyframes.map { it.timeMs }
        KeyedProperty.OPACITY -> opacity.keyframes.map { it.timeMs }
    }

    /** Applies [f] to the animated properties [only] names (all four when null). */
    private fun Node.mapKeyed(only: KeyedProperty?, f: KeyframeChange): Node {
        fun on(prop: KeyedProperty) = only == null || only == prop
        val t = transform
        val tr = t.copy(
            position = if (on(KeyedProperty.POSITION)) f.on(t.position) else t.position,
            scale = if (on(KeyedProperty.SIZE)) f.on(t.scale) else t.scale,
            rotation = if (on(KeyedProperty.ROTATION)) f.on(t.rotation) else t.rotation,
        )
        val op = if (on(KeyedProperty.OPACITY)) f.on(opacity) else opacity
        if (tr == t && op == opacity) return this
        return withCommon(transform = tr, opacity = op)
    }

    /** A change to one property's keyframes, whatever its value type. */
    private interface KeyframeChange {
        fun <T> on(a: Animatable<T>): Animatable<T>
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
