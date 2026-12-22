package com.insula.gramtools.core.editing.geometry

import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.ShapeNode

/** Helpers for finding and replacing nodes anywhere in the layer tree. */

/** The nodes from a top-level layer down to [id], or null if it doesn't exist. */
fun Project.pathTo(id: String): List<Node>? = layers.pathTo(id)

private fun List<Node>.pathTo(id: String): List<Node>? {
    for (node in this) {
        if (node.id == id) return listOf(node)
        if (node is GroupNode) node.children.pathTo(id)?.let { return listOf(node) + it }
        // A collage's cells are found like a group's children, framed by its layout.
        if (node is CollageNode) node.laidOutCells().firstOrNull { it.id == id }?.let { return listOf(node, it) }
    }
    return null
}

fun Project.findNode(id: String): Node? = pathTo(id)?.last()

/** The group containing [id], or null when it is a top-level layer (or missing). */
fun Project.parentOf(id: String): GroupNode? = pathTo(id)?.let { it.getOrNull(it.size - 2) as? GroupNode }

/** The sibling list that contains [id]: the project's layers, a group's children or a collage's cells. */
fun Project.siblingsOf(id: String): List<Node>? {
    val path = pathTo(id) ?: return null
    return when (val parent = path.getOrNull(path.size - 2)) {
        is GroupNode -> parent.children
        is CollageNode -> parent.laidOutCells()
        else -> layers
    }
}

/** The collage holding cell [id], or null when [id] is not a collage cell. */
fun Project.collageOf(id: String): CollageNode? = pathTo(id)?.let { it.getOrNull(it.size - 2) as? CollageNode }

/** Every node, depth-first, parents before children. */
fun Project.allNodes(): List<Node> = layers.flatten()

private fun List<Node>.flatten(): List<Node> = flatMap { n ->
    listOf(n) + when (n) {
        is GroupNode -> n.children.flatten()
        is CollageNode -> n.laidOutCells()
        else -> emptyList()
    }
}

/** Replaces the node with [id] by [change]'s result. Returns the same instance if nothing changed. */
fun Project.updateNode(id: String, change: (Node) -> Node): Project {
    val newLayers = layers.updateIn(id, change)
    return if (newLayers === layers) this else copy(layers = newLayers)
}

private fun List<Node>.updateIn(id: String, change: (Node) -> Node): List<Node> {
    for ((i, node) in withIndex()) {
        if (node.id == id) {
            val updated = change(node)
            return if (updated == node) this else toMutableList().also { it[i] = updated }
        }
        if (node is GroupNode) {
            val children = node.children.updateIn(id, change)
            if (children !== node.children) return toMutableList().also { it[i] = node.copy(children = children) }
        }
        if (node is CollageNode) {
            val index = node.cells.indexOfFirst { it.id == id }
            if (index >= 0) {
                // A cell stays a photo, and its frame stays the layout's.
                val updated = change(node.laidOutCells()[index]) as? ImageNode ?: return this
                val collage = node.copy(cells = node.cells.toMutableList().also { it[index] = updated }).withCellFrames()
                return if (collage == node) this else toMutableList().also { it[i] = collage }
            }
        }
    }
    return this
}

/** Replaces the sibling list that contains [id] (top-level layers or a group's children). */
fun Project.updateSiblingsOf(id: String, change: (List<Node>) -> List<Node>): Project {
    // A collage's cells are fixed by its layout: no reordering, inserting or removing beside them.
    if (isCollageCell(id)) return this
    val parent = parentOf(id)
    return if (parent == null) {
        val updated = change(layers)
        if (updated == layers) this else copy(layers = updated)
    } else {
        updateNode(parent.id) { (it as GroupNode).copy(children = change(it.children)) }
    }
}

/** True when [id] is a collage cell (its frame comes from the layout; it can't be moved or reordered on its own). */
fun Project.isCollageCell(id: String): Boolean = collageOf(id) != null

/** Removes the nodes with [ids] wherever they are in the tree. */
fun Project.removeNodes(ids: Set<String>): Project {
    val newLayers = layers.removeAll(ids)
    return if (newLayers == layers) this else copy(layers = newLayers)
}

private fun List<Node>.removeAll(ids: Set<String>): List<Node> = mapNotNull { node ->
    when {
        node.id in ids -> null
        node is GroupNode -> node.copy(children = node.children.removeAll(ids))
        // Removing a collage cell's photo empties the cell (it becomes a photo spot); the cell stays.
        node is CollageNode && node.cells.any { it.id in ids } -> node.copy(
            cells = node.cells.map { c -> if (c.id in ids) c.copy(assetId = "", placeholder = true, cutFrom = null) else c },
        )
        else -> node
    }
}

/** Common-field copy for any node type (sealed hierarchy). */
fun Node.withCommon(
    name: String = this.name,
    locked: Boolean = this.locked,
    hidden: Boolean = this.hidden,
    size: com.insula.gramtools.core.model.Size = this.size,
    transform: com.insula.gramtools.core.model.Transform = this.transform,
    opacity: com.insula.gramtools.core.model.Animatable<Float> = this.opacity,
    blend: com.insula.gramtools.core.model.BlendMode = this.blend,
): Node = when (this) {
    is ShapeNode -> copy(name = name, locked = locked, hidden = hidden, size = size, transform = transform, opacity = opacity, blend = blend)
    is ImageNode -> copy(name = name, locked = locked, hidden = hidden, size = size, transform = transform, opacity = opacity, blend = blend)
    is com.insula.gramtools.core.model.TextNode -> copy(name = name, locked = locked, hidden = hidden, size = size, transform = transform, opacity = opacity, blend = blend)
    is GroupNode -> copy(name = name, locked = locked, hidden = hidden, size = size, transform = transform, opacity = opacity, blend = blend)
    is CollageNode -> copy(name = name, locked = locked, hidden = hidden, size = size, transform = transform, opacity = opacity, blend = blend).withCellFrames()
}
