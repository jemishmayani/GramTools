package com.insula.gramtools.core.render

import java.util.Collections
import java.util.WeakHashMap

/**
 * Caches that give memory back when Android asks: half when the app goes out of sight, all of it
 * once it's in the background. Caches register themselves and are held weakly, so a closed
 * screen's caches go away as usual.
 */
object MemoryPressure {
    fun interface Trimmable {
        /** Give memory back: some of it, or all of it when [severe]. */
        fun trim(severe: Boolean)
    }

    private val caches: MutableSet<Trimmable> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    fun register(cache: Trimmable) {
        caches += cache
    }

    fun trim(severe: Boolean) {
        val now = synchronized(caches) { caches.toList() }
        now.forEach { runCatching { it.trim(severe) } }
    }
}
