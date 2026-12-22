package com.insula.gramtools.core.export

/** One picture of a clip: its file, and the moment (ms) into it. */
internal data class ClipMoment(val name: String, val ms: Long)

/**
 * Which clip pictures are decoded before a video is made, so that no two clips are ever decoded at
 * once while it's made: everything of clips that play side by side (a collage), but only the last
 * moments of one that a transition carries into the next. [frames] is what each video frame draws.
 */
internal class ClipPlan(private val frames: List<Set<ClipMoment>>, fps: Int, broken: Set<String> = emptySet()) {
    /** The moments to decode first, by clip. */
    val ahead: Map<String, Set<Long>>

    private val lastLive = HashMap<String, Int>()

    init {
        val moments = HashMap<String, MutableSet<Long>>()
        val count = HashMap<String, Int>()
        val shared = HashMap<String, Int>()
        frames.forEach { f ->
            val names = f.map { it.name }.toSet()
            f.forEach { moments.getOrPut(it.name) { HashSet() } += it.ms }
            names.forEach { count.merge(it, 1, Int::plus) }
            if (f.size > 1) names.forEach { shared.merge(it, 1, Int::plus) }
        }
        // Side by side most of the time, or for long: all of it. Otherwise only the moments they share.
        val whole = moments.keys.filterTo(HashSet()) { n ->
            val s = shared[n] ?: 0
            n in broken || s > MOST_SHARED * count.getValue(n) || s > BRIEF_SECONDS * fps
        }
        val last = HashMap<String, Int>()
        frames.forEachIndexed { i, f -> f.forEach { last[it.name] = i } }
        val out = HashMap<String, MutableSet<Long>>()
        whole.forEach { out[it] = moments.getValue(it) }
        frames.forEach { f ->
            val rest = f.filter { it.name !in whole }
            if (rest.size < 2) return@forEach
            // The clip that goes on longest is decoded as the video is made; the others were decoded
            // first. A clip shown at two moments at once can't be: it would jump back and forth.
            val live = rest.groupBy { it.name }.filterValues { it.size == 1 }.keys.maxByOrNull { last.getValue(it) }
            rest.forEach { if (it.name != live) out.getOrPut(it.name) { HashSet() } += it.ms }
        }
        ahead = out
        frames.forEachIndexed { i, f -> f.forEach { if (out[it.name]?.contains(it.ms) != true) lastLive[it.name] = i } }
    }

    /** The clips whose own decoder isn't needed after frame [n]. */
    fun doneIn(n: Int): List<String> = lastLive.filterValues { it == n }.keys.toList()

    private companion object {
        const val MOST_SHARED = 0.6f
        const val BRIEF_SECONDS = 5
    }
}
