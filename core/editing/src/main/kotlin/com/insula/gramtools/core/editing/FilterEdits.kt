package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.allNodes
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.PhotoFilter
import com.insula.gramtools.core.model.Project

/** Filters on photos and clips. */
object FilterEdits {
    fun set(ids: Collection<String>, filter: PhotoFilter?): Command = ImageEdits.update(ids) { it.copy(filter = filter) }

    /** How much of the filter each of [ids] has shows; one without a filter stays without. */
    fun strength(ids: Collection<String>, strength: Float): Command =
        ImageEdits.update(ids) { n -> n.copy(filter = n.filter?.copy(strength = strength.coerceIn(0f, 1f))) }

    /** Every photo and clip in the design gets [filter], the ones in groups and collages too. Empty spots don't. */
    fun setAll(filter: PhotoFilter?): Command = Command { p -> set(photos(p).map { it.id }, filter).apply(p) }

    /** How many photos and clips other than [ids] don't have just this [filter]. */
    fun others(p: Project, ids: Collection<String>, filter: PhotoFilter?): Int = photos(p).count { it.id !in ids && it.filter != filter }

    /** [p] with the filter each photo or clip was given when it was picked, by the id of its file. */
    fun byFile(p: Project, filters: Map<String, PhotoFilter>): Project =
        if (filters.isEmpty()) p else photos(p).groupBy { filters[it.assetId] }.entries.fold(p) { acc, (f, nodes) -> if (f == null) acc else set(nodes.map { it.id }, f).apply(acc) }

    private fun photos(p: Project): List<ImageNode> = p.allNodes().filterIsInstance<ImageNode>().filter { it.assetId in p.assets }
}
