package com.insula.gramtools.core.model

/**
 * This design as a still picture of moment [ms]: only the layers on screen then, each at rest (a
 * layer just coming in counts as there). For small pictures of a design: with every layer drawn, a
 * Reel made of photos would show its last one, whatever its cover is. When nothing is on screen at
 * that moment, it's the design with everything in it. The same instance when nothing is left out.
 */
fun Project.stillAt(ms: Long): Project {
    val length = timeline.durationMs
    if (length <= 0L) return this
    fun shows(n: Node): Boolean {
        val a = n.animation ?: return true
        // The very end of the design still shows what it ends on.
        val end = (a.endMs ?: length).let { if (it >= length) Long.MAX_VALUE else it }
        return ms >= a.startMs && ms < end
    }
    fun kept(nodes: List<Node>): List<Node> {
        var same = true
        val out = nodes.mapNotNull { n ->
            when {
                !shows(n) -> { same = false; null }
                n is GroupNode -> {
                    val inside = kept(n.children)
                    if (inside === n.children) n else { same = false; n.copy(children = inside).takeIf { inside.isNotEmpty() } }
                }
                else -> n
            }
        }
        return if (same) nodes else out
    }
    val on = kept(layers)
    if (on === layers || on.none { !it.hidden }) return this
    return copy(layers = on)
}
