package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.LayerAnimation
import com.insula.gramtools.core.model.Motion
import com.insula.gramtools.core.model.MotionDirection
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TextSplit

/** Any layer with [a] as its animation (null when nothing is left in it). */
fun Node.withAnimation(a: LayerAnimation?): Node {
    val next = a?.takeUnless { it.isEmpty }
    if (next == animation) return this
    return when (this) {
        is ShapeNode -> copy(animation = next)
        is ImageNode -> copy(animation = next)
        is TextNode -> copy(animation = next)
        is GroupNode -> copy(animation = next)
        is CollageNode -> copy(animation = next)
    }
}

/** Animation commands. Each is one undo step; the first animation in a still design gives it a length. */
object AnimationEdits {
    /** A design's length when it first gets an animation: one Story frame. */
    const val DEFAULT_LENGTH_MS = 5_000L
    const val MIN_LENGTH_MS = 1_000L
    const val MAX_LENGTH_MS = 180_000L

    private fun LayerAnimation?.with(slot: MotionSlot, m: Motion?): LayerAnimation {
        val a = this ?: LayerAnimation()
        return when (slot) {
            MotionSlot.IN -> a.copy(enter = m)
            MotionSlot.OUT -> a.copy(exit = m)
            MotionSlot.LOOP -> a.copy(loop = m, loopOffsetMs = if (m?.preset == a.loop?.preset) a.loopOffsetMs else 0L)
        }
    }

    fun LayerAnimation?.motion(slot: MotionSlot): Motion? = when (slot) {
        MotionSlot.IN -> this?.enter
        MotionSlot.OUT -> this?.exit
        MotionSlot.LOOP -> this?.loop
    }

    /** A still design that now has animation gets [DEFAULT_LENGTH_MS]. */
    private fun Project.timed(): Project =
        if (timeline.durationMs > 0L || !anyAnimated()) this else copy(timeline = timeline.copy(durationMs = DEFAULT_LENGTH_MS))

    private fun Project.anyAnimated(): Boolean {
        fun any(n: Node): Boolean = n.animation != null || when (n) {
            is GroupNode -> n.children.any(::any)
            is CollageNode -> n.cells.any(::any)
            else -> false
        }
        return layers.any(::any)
    }

    /** Sets (or with null removes) the In, Out or Loop of layers [ids]. */
    fun set(ids: Collection<String>, slot: MotionSlot, motion: Motion?) = Command { p ->
        ids.fold(p) { acc, id -> acc.updateNode(id) { n -> n.withAnimation(n.animation.with(slot, motion)) } }.timed()
    }

    /** Delay between layers when several get a motion at once (In only), in reading order. */
    const val STAGGER_MS = 120L

    /**
     * Gives each of layers [ids] [preset], tuned to that layer ([MotionCatalog.smart]): its own
     * direction, speed and strength. Several layers arriving together are staggered in reading
     * order; [keepDelay] keeps each layer's current delay instead. Out flips the direction so the
     * layer leaves the way it came.
     */
    fun setSmart(ids: Collection<String>, slot: MotionSlot, preset: MotionPreset, keepDelay: Boolean = false) = Command { p ->
        val nodes = ids.mapNotNull { p.findNode(it) }
            .sortedWith(compareBy({ p.artboardBounds(it.id)?.top ?: 0f }, { p.artboardBounds(it.id)?.left ?: 0f }))
        nodes.foldIndexed(p) { i, acc, n ->
            var m = MotionCatalog.smart(preset, n, p)
            if (slot == MotionSlot.OUT) m = m.copy(direction = m.direction?.let(::opposite))
            val current = n.animation.motion(slot)
            m = when {
                keepDelay && current != null -> m.copy(delayMs = current.delayMs)
                slot == MotionSlot.IN && nodes.size > 1 -> m.copy(delayMs = i * STAGGER_MS)
                else -> m
            }
            acc.updateNode(n.id) { it.withAnimation(it.animation.with(slot, m)) }
        }.timed()
    }

    /** Several layers' In delays spaced [staggerMs] apart in reading order, starting from the first one's. */
    fun restagger(ids: Collection<String>, slot: MotionSlot, staggerMs: Long) = Command { p ->
        val nodes = ids.mapNotNull { p.findNode(it) }.filter { it.animation.motion(slot) != null }
            .sortedWith(compareBy({ p.artboardBounds(it.id)?.top ?: 0f }, { p.artboardBounds(it.id)?.left ?: 0f }))
        val base = nodes.minOfOrNull { it.animation.motion(slot)!!.delayMs } ?: return@Command p
        nodes.foldIndexed(p) { i, acc, n ->
            acc.updateNode(n.id) { it.withAnimation(it.animation.with(slot, it.animation.motion(slot)!!.copy(delayMs = base + i * staggerMs))) }
        }
    }

    /** The spacing between several layers' delays (reading order), or null for one layer. */
    fun staggerOf(p: Project, ids: Collection<String>, slot: MotionSlot): Long? {
        val delays = ids.mapNotNull { p.findNode(it) }
            .sortedWith(compareBy({ p.artboardBounds(it.id)?.top ?: 0f }, { p.artboardBounds(it.id)?.left ?: 0f }))
            .mapNotNull { it.animation.motion(slot)?.delayMs }
        if (delays.size < 2) return null
        return ((delays.last() - delays.first()) / (delays.size - 1)).coerceAtLeast(0L)
    }

    fun opposite(d: MotionDirection) = when (d) {
        MotionDirection.UP -> MotionDirection.DOWN
        MotionDirection.DOWN -> MotionDirection.UP
        MotionDirection.LEFT -> MotionDirection.RIGHT
        MotionDirection.RIGHT -> MotionDirection.LEFT
    }

    /** Changes one setting of the In, Out or Loop of layers [ids] (each keeps its other settings). */
    fun change(ids: Collection<String>, slot: MotionSlot, change: (Motion) -> Motion) = Command { p ->
        ids.fold(p) { acc, id ->
            acc.updateNode(id) { n -> n.animation.motion(slot)?.let { n.withAnimation(n.animation.with(slot, change(it))) } ?: n }
        }
    }

    /** When layer [id] is on screen: from [startMs] to [endMs] (null = the design's end). */
    fun setWindow(id: String, startMs: Long, endMs: Long?) = Command { p ->
        val len = p.timeline.durationMs
        if (len <= 100L) return@Command p
        val start = startMs.coerceIn(0L, len - 100L)
        val end = endMs?.coerceIn(start + 100L, len)?.takeIf { it < len }
        p.updateNode(id) { n -> n.withAnimation((n.animation ?: LayerAnimation()).copy(startMs = start, endMs = end)) }
    }

    /** The design's length; layers' times on screen are kept inside it. */
    fun setLength(ms: Long) = Command { p ->
        val len = ms.coerceIn(MIN_LENGTH_MS, MAX_LENGTH_MS)
        if (len == p.timeline.durationMs) p else p.keptWithin(len)
    }

    /** The design [len] long, with every layer's time on screen inside it (a layer past the end is kept at the end). */
    internal fun Project.keptWithin(len: Long): Project {
        if (len <= 100L) return copy(timeline = timeline.copy(durationMs = len))
        fun fit(n: Node): Node {
            val inner = when (n) {
                is GroupNode -> n.copy(children = n.children.map(::fit))
                is CollageNode -> n.copy(cells = n.cells.map { fit(it) as ImageNode })
                else -> n
            }
            val a = inner.animation ?: return inner
            val start = a.startMs.coerceAtMost(len - 100L)
            val end = a.endMs?.coerceIn(start + 100L, len)?.takeIf { it < len }
            return inner.withAnimation(a.copy(startMs = start, endMs = end))
        }
        return copy(timeline = timeline.copy(durationMs = len), layers = layers.map(::fit))
    }

    /** Removes all animation from layers [ids]. */
    fun clear(ids: Collection<String>) = Command { p -> ids.fold(p) { acc, id -> acc.updateNode(id) { it.withAnimation(null) } } }

    /** Removes every animation; a design with no keyframes becomes still again. */
    val clearAll = Command { p ->
        fun strip(n: Node): Node = when (n) {
            is GroupNode -> n.copy(children = n.children.map(::strip))
            is CollageNode -> n.copy(cells = n.cells.map { strip(it) as ImageNode })
            else -> n
        }.withAnimation(null)
        val layers = p.layers.map(::strip)
        // Keyframes and video clips keep the design's length (a video design never becomes still).
        fun hasClip(n: Node): Boolean = (n is ImageNode && n.video != null) || (n is GroupNode && n.children.any(::hasClip)) || (n is CollageNode && n.cells.any(::hasClip))
        val keyframed = layers.any { hasKeyframes(it) || hasClip(it) }
        if (layers == p.layers && (keyframed || p.timeline.durationMs == 0L)) p
        else p.copy(layers = layers, timeline = if (keyframed) p.timeline else p.timeline.copy(durationMs = 0L))
    }

    private fun hasKeyframes(n: Node): Boolean = n.transform.position.isAnimated || n.transform.scale.isAnimated ||
        n.transform.rotation.isAnimated || n.opacity.isAnimated || when (n) {
            is GroupNode -> n.children.any(::hasKeyframes)
            else -> false
        }

    // --- Animate design ---

    /** One-tap motion styles for a whole design. */
    enum class DesignStyle(val label: String, val blurb: String) {
        CALM("Calm", "Soft fades and gentle rises"),
        SNAPPY("Snappy", "Quick pops and slides"),
        BOUNCY("Bouncy", "Playful springs and bounces"),
        EDITORIAL("Editorial", "Wipes and words in sequence"),
    }

    /** What a layer is in the design, which decides how it arrives and in what order. */
    enum class Role { BACKDROP, PHOTO, HEADLINE, BODY, BUTTON, ARROW, LINE, OTHER }

    fun roleOf(p: Project, n: Node): Role {
        val slideW = p.slideSize.width.toFloat()
        val slideArea = slideW * p.slideSize.height
        val b = p.artboardBounds(n.id)
        val area = b?.let { it.width * it.height } ?: 0f
        val kind = MotionCatalog.kindOf(n)
        return when {
            kind == MotionCatalog.ObjectKind.ARROW || kind == MotionCatalog.ObjectKind.DASHED_ARROW -> Role.ARROW
            kind == MotionCatalog.ObjectKind.LINE -> Role.LINE
            (n is ShapeNode || n is ImageNode) && area >= slideArea * 0.6f -> Role.BACKDROP
            n is ImageNode || n is CollageNode -> Role.PHOTO
            n is TextNode && n.style.background != null && n.text.length <= 30 -> Role.BUTTON
            n is TextNode && n.style.size >= slideW * 0.055f -> Role.HEADLINE
            n is TextNode -> Role.BODY
            else -> Role.OTHER
        }
    }

    private class Plan(val ms: Long, val gap: Long, val easing: Easing)

    private fun planOf(style: DesignStyle) = when (style) {
        DesignStyle.CALM -> Plan(800, 170, Easing.SMOOTH)
        DesignStyle.SNAPPY -> Plan(450, 90, Easing.BACK_OUT)
        DesignStyle.BOUNCY -> Plan(750, 130, Easing.SPRING)
        DesignStyle.EDITORIAL -> Plan(900, 210, Easing.SMOOTH)
    }

    private fun entrance(style: DesignStyle, role: Role, n: Node, plan: Plan, p: Project): Motion {
        // Arrows draw on and lines unroll along themselves, whatever the style (only the pace differs).
        if (role == Role.ARROW || role == Role.LINE) {
            val preset = MotionCatalog.preset(if (role == Role.ARROW) "draw" else "unroll")!!
            val m = MotionCatalog.smart(preset, n, p)
            return m.copy(durationMs = (m.durationMs * plan.ms / 800L).coerceAtLeast(300L), easing = if (style == DesignStyle.BOUNCY) Easing.BACK_OUT else Easing.SMOOTH)
        }
        val short = (n as? TextNode)?.text?.let { it.length <= 24 } ?: false
        fun mo(id: String, ms: Long = plan.ms, easing: Easing = plan.easing, dir: MotionDirection? = null, strength: Float = 1f, by: TextSplit? = null, stagger: Float = 0.5f) =
            Motion(id, durationMs = ms, easing = easing, direction = dir, strength = strength, by = by, stagger = stagger)
        return when (role) {
            Role.BACKDROP -> mo("fade", ms = (plan.ms * 0.8f).toLong(), easing = Easing.SMOOTH)
            Role.PHOTO -> when (style) {
                DesignStyle.CALM -> mo("zoom-out", strength = 0.4f, easing = Easing.SMOOTH)
                DesignStyle.SNAPPY -> mo("pop", strength = 0.6f)
                DesignStyle.BOUNCY -> mo("pop", strength = 0.8f)
                DesignStyle.EDITORIAL -> mo("wipe", dir = MotionDirection.RIGHT)
            }
            Role.HEADLINE -> when (style) {
                DesignStyle.CALM -> mo("rise-words", stagger = 0.6f)
                DesignStyle.SNAPPY -> mo("slide", dir = MotionDirection.LEFT, strength = 0.6f)
                DesignStyle.BOUNCY -> if (short) mo("pop-letters", stagger = 0.75f) else mo("rise-words", stagger = 0.6f)
                DesignStyle.EDITORIAL -> mo("rise-words", ms = plan.ms + 300, stagger = 0.7f)
            }
            Role.BODY -> when (style) {
                DesignStyle.SNAPPY -> mo("rise", dir = MotionDirection.UP, strength = 0.6f)
                DesignStyle.BOUNCY -> mo("rise", dir = MotionDirection.UP)
                else -> mo("fade-lines", stagger = 0.5f, easing = Easing.SMOOTH)
            }
            Role.BUTTON -> when (style) {
                DesignStyle.BOUNCY -> mo("bounce", easing = Easing.LINEAR, ms = 900)
                DesignStyle.EDITORIAL -> mo("fade", easing = Easing.SMOOTH)
                DesignStyle.SNAPPY -> mo("pop")
                DesignStyle.CALM -> mo("rise", dir = MotionDirection.UP, strength = 0.5f)
            }
            Role.ARROW, Role.LINE -> mo("fade")
            Role.OTHER -> when (style) {
                DesignStyle.CALM -> mo("fade")
                DesignStyle.SNAPPY -> mo("pop")
                DesignStyle.BOUNCY -> mo("pop", strength = 1.2f)
                DesignStyle.EDITORIAL -> mo("wipe", dir = MotionDirection.RIGHT)
            }
        }
    }

    /**
     * Gives every layer an entrance, staggered in reading order on each slide: backdrops first,
     * then the rest from the top down, buttons last. Exits and loops are kept.
     */
    fun animateDesign(style: DesignStyle) = Command { p ->
        val plan = planOf(style)
        val w = p.slideSize.width.toFloat()
        val layers = p.layers
        val slideOf = layers.associate { n -> n.id to (p.artboardBounds(n.id)?.let { ((it.left + it.right) / 2f / w).toInt() } ?: 0) }
        val roles = layers.associate { it.id to roleOf(p, it) }
        val delays = HashMap<String, Long>()
        layers.groupBy { slideOf[it.id] ?: 0 }.values.forEach { onSlide ->
            val backdrops = onSlide.filter { roles[it.id] == Role.BACKDROP }
            val rest = onSlide.filter { roles[it.id] != Role.BACKDROP }
                .sortedWith(compareBy<Node>({ roles[it.id] == Role.BUTTON }, { p.artboardBounds(it.id)?.top ?: 0f }, { p.artboardBounds(it.id)?.left ?: 0f }))
            backdrops.forEach { delays[it.id] = 0L }
            val first = if (backdrops.isEmpty()) 0L else plan.gap * 2
            rest.forEachIndexed { i, n -> delays[n.id] = first + i * plan.gap }
        }
        val next = p.copy(layers = layers.map { n ->
            val m = entrance(style, roles.getValue(n.id), n, plan, p).copy(delayMs = delays[n.id] ?: 0L)
            n.withAnimation((n.animation ?: LayerAnimation()).copy(enter = m))
        })
        val timed = next.timed()
        // Long enough for everything to arrive and be seen.
        val needed = timed.layers.maxOfOrNull { (it.animation?.enter?.let { m -> m.delayMs + m.durationMs } ?: 0L) } ?: 0L
        if (timed.timeline.durationMs < needed + 1500L) timed.copy(timeline = timed.timeline.copy(durationMs = (needed + 1500L).coerceAtMost(MAX_LENGTH_MS))) else timed
    }

    /** The first layer in [ids] that exists, for reading the current settings. */
    fun first(p: Project, ids: Collection<String>): Node? = ids.firstNotNullOfOrNull { p.findNode(it) }
}
