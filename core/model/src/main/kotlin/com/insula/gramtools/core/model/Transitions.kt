package com.insula.gramtools.core.model

import kotlinx.serialization.Serializable

/** The ways one photo or clip gives way to the next. */
@Serializable
enum class TransitionKind {
    /** The next one fades in over the last. */
    FADE,

    /** The last fades out, then the next fades in. */
    DIP,

    /** The next slides in over the last. */
    SLIDE,

    /** The next pushes the last out of the frame. */
    PUSH, WIPE, ZOOM, BLUR,

    /** A circle opens onto the next. */
    CIRCLE,
}

/** v23: how a photo or clip comes in over the one before it. [direction] is which way it moves, for the kinds that travel. */
@Serializable
data class Transition(val kind: TransitionKind, val durationMs: Long = 500, val direction: MotionDirection = MotionDirection.LEFT) {
    init {
        require(durationMs > 0) { "Duration must be positive" }
    }

    val travels: Boolean get() = kind == TransitionKind.SLIDE || kind == TransitionKind.PUSH || kind == TransitionKind.WIPE

    companion object {
        const val MIN_MS = 200L
        const val MAX_MS = 2_000L
    }
}

/**
 * Transitions between photos and clips that follow each other. A transition is only a note on the
 * second one: nothing in the design's timing changes when it's added, so trimming, moving and
 * deleting work as they always do. [shown] turns the notes into what's drawn and heard.
 */
object Transitions {
    /** How far apart the end of one and the start of the next may be and still count as following. */
    private const val JOIN_MS = 60L

    /** One that overlaps the next by more than this is just a layer over it, not the one before. */
    private const val MAX_OVERLAP_MS = 1_000L

    private fun start(n: Node): Long = n.animation?.startMs ?: 0L

    /** When photo or clip [n] leaves the screen. */
    private fun end(p: Project, n: ImageNode): Long = minOf(n.animation?.endMs ?: p.timeline.durationMs, p.timeline.durationMs)

    private fun slide(p: Project, n: Node): Int = (n.transform.position.value.x / p.slideSize.width).toInt().coerceIn(0, p.slides.lastIndex)

    /** The photo or clip that [id] follows on its slide: the one that ends as it starts (or a moment into it), or null. */
    fun before(p: Project, id: String): ImageNode? {
        if (p.timeline.durationMs <= 0L) return null
        val n = p.layers.firstOrNull { it.id == id } as? ImageNode ?: return null
        val s = start(n)
        if (n.hidden || s <= 0L) return null
        val on = slide(p, n)
        return p.layers.filterIsInstance<ImageNode>()
            .filter { it.id != id && !it.hidden && start(it) < s && slide(p, it) == on && end(p, it) in s - JOIN_MS..s + MAX_OVERLAP_MS && end(p, it) < end(p, n) }
            .maxByOrNull { start(it) }
    }

    /** The photos and clips of [p] that follow another one, in playing order: where a transition can go. */
    fun joins(p: Project): List<ImageNode> = p.layers.filterIsInstance<ImageNode>().filter { before(p, it.id) != null }.sortedBy { start(it) }

    /**
     * [p] as it's drawn and heard: at each transition the one before stays on (its clip playing on
     * where there's more of it, otherwise holding its last picture) while the next comes in, and
     * their sounds cross over. The same instance when there are no transitions.
     */
    fun shown(p: Project): Project {
        if (p.timeline.durationMs <= 0L || p.layers.none { it is ImageNode && it.transition != null }) return p
        val changed = HashMap<String, ImageNode>()
        for (n in joins(p)) {
            val t = n.transition ?: continue
            val a = before(p, n.id) ?: continue
            val (first, second) = joined(p, changed[a.id] ?: a, changed[n.id] ?: n, t, onTop = p.layers.indexOfFirst { it.id == n.id } > p.layers.indexOfFirst { it.id == a.id })
            changed[a.id] = first
            changed[n.id] = second
        }
        return if (changed.isEmpty()) p else p.copy(
            // Worked out now: the notes go, so doing this again changes nothing.
            layers = p.layers.map { n -> (changed[n.id] ?: n).let { if (it is ImageNode && it.transition != null) it.copy(transition = null) else it } },
        )
    }

    private fun joined(p: Project, a: ImageNode, b: ImageNode, t: Transition, onTop: Boolean): Pair<ImageNode, ImageNode> {
        val cut = start(b)
        val ms = t.durationMs.coerceIn(1L, (end(p, b) - cut).coerceAtLeast(1L)).coerceAtMost(Transition.MAX_MS)
        val aAnim = a.animation ?: LayerAnimation()
        val bAnim = b.animation ?: LayerAnimation()
        if (t.kind == TransitionKind.DIP) {
            val half = (ms / 2).coerceIn(1L, (cut - aAnim.startMs).coerceAtLeast(1L))
            return a.copy(
                animation = aAnim.copy(endMs = cut, exit = Motion("fade", half, easing = Easing.LINEAR)),
                video = a.video?.let { it.copy(fadeOutMs = maxOf(it.fadeOutMs, half)) },
            ) to b.copy(
                animation = bAnim.copy(enter = Motion("fade", half, easing = Easing.LINEAR)),
                video = b.video?.let { it.copy(fadeInMs = maxOf(it.fadeInMs, half)) },
            )
        }
        val stays = cut + ms
        // Along the slide's height, a push has to clear it: strength is in slide widths.
        val along = if (t.direction == MotionDirection.UP || t.direction == MotionDirection.DOWN) (p.slideSize.height.toFloat() / p.slideSize.width).coerceAtMost(2f) else 1f
        val back = when (t.direction) {
            MotionDirection.UP -> MotionDirection.DOWN
            MotionDirection.DOWN -> MotionDirection.UP
            MotionDirection.LEFT -> MotionDirection.RIGHT
            MotionDirection.RIGHT -> MotionDirection.LEFT
        }
        fun m(preset: String, easing: Easing = Easing.SMOOTH, direction: MotionDirection? = null, strength: Float = 1f) = Motion(preset, ms, easing = easing, direction = direction, strength = strength)
        // The one on top does the moving: normally the next one coming in, else the last one going.
        val incoming = when (t.kind) {
            TransitionKind.FADE, TransitionKind.DIP -> m("fade", Easing.LINEAR)
            TransitionKind.SLIDE, TransitionKind.PUSH -> m("push", direction = t.direction, strength = along)
            TransitionKind.WIPE -> m("wipe", Easing.EASE_IN_OUT, t.direction)
            TransitionKind.ZOOM -> m("zoom-out")
            TransitionKind.BLUR -> m("blur", Easing.LINEAR)
            TransitionKind.CIRCLE -> m("iris", Easing.EASE_IN_OUT)
        }
        val outgoing = when (t.kind) {
            TransitionKind.SLIDE, TransitionKind.PUSH -> incoming.copy(direction = back)
            TransitionKind.WIPE -> incoming.copy(direction = back)
            else -> incoming
        }
        val both = t.kind == TransitionKind.PUSH
        val clip = a.video
        val playsTo = clip?.let { c ->
            val clipMs = p.assets[a.assetId]?.durationMs?.coerceAtLeast(1L) ?: return@let null
            // Cut where its part of the file ends: a little more of it plays under the next one.
            val stopsAtCut = cut <= aAnim.startMs + c.playMs(clipMs) + JOIN_MS
            val to = c.trimEndMs?.takeIf { !c.loop && stopsAtCut } ?: return@let c.trimEndMs
            (to + (ms * c.speed).toLong()).takeIf { it < clipMs }
        }
        return a.copy(
            animation = aAnim.copy(endMs = maxOf(aAnim.endMs ?: 0L, stays).takeIf { it < p.timeline.durationMs }, exit = if (both || !onTop) outgoing else null),
            video = clip?.copy(trimEndMs = playsTo, fadeOutMs = maxOf(clip.fadeOutMs, ms)),
        ) to b.copy(
            animation = bAnim.copy(enter = if (both || onTop) incoming else null),
            video = b.video?.let { it.copy(fadeInMs = maxOf(it.fadeInMs, ms)) },
        )
    }
}
