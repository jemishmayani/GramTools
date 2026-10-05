package com.insula.gramtools.core.editing.geometry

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
    }
    return null
}

fun Project.findNode(id: String): Node? = pathTo(id)?.last()

/** The group containing [id], or null when it is a top-level layer (or missing). */
fun Project.parentOf(id: String): GroupNode? = pathTo(id)?.let { it.getOrNull(it.size - 2) as? GroupNode }

/** The sibling list that contains [id]: the project's layers or a group's children. */
fun Project.siblingsOf(id: String): List<Node>? {
    val path = pathTo(id) ?: return null
    return (path.getOrNull(path.size - 2) as? GroupNode)?.children ?: layers
}

/** Every node, depth-first, parents before children. */
fun Project.allNodes(): List<Node> = layers.flatten()

private fun List<Node>.flatten(): List<Node> = flatMap { n -> listOf(n) + ((n as? GroupNode)?.children?.flatten() ?: emptyList()) }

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
    }
    return this
}

/** Replaces the sibling list that contains [id] (top-level layers or a group's children). */
fun Project.updateSiblingsOf(id: String, change: (List<Node>) -> List<Node>): Project {
    val parent = parentOf(id)
    return if (parent == null) {
        val updated = change(layers)
        if (updated == layers) this else copy(layers = updated)
    } else {
        updateNode(parent.id) { (it as GroupNode).copy(children = change(it.children)) }
    }
}

/** Removes the nodes with [ids] wherever they are in the tree. */
fun Project.removeNodes(ids: Set<String>): Project {
    val newLayers = layers.removeAll(ids)
    return if (newLayers == layers) this else copy(layers = newLayers)
}

private fun List<Node>.removeAll(ids: Set<String>): List<Node> = mapNotNull { node ->
    when {
        node.id in ids -> null
        node is GroupNode -> node.copy(children = node.children.removeAll(ids))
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
}
