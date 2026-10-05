package com.insula.gramtools.core.model

/** Ids of assets the design actually uses: image layers (at any depth) and an image background. */
fun Project.usedAssetIds(): Set<String> {
    val used = mutableSetOf<String>()
    fun walk(nodes: List<Node>) {
        nodes.forEach { n ->
            when (n) {
                is ImageNode -> used += n.assetId
                is GroupNode -> walk(n.children)
                is ShapeNode, is TextNode -> Unit
            }
        }
    }
    walk(layers)
    (background as? Fill.ImageFill)?.let { used += it.assetId }
    return used
}

/** The project with unused asset entries removed (same instance if nothing changes). */
fun Project.withUsedAssetsOnly(): Project {
    val used = usedAssetIds()
    return if (assets.keys.all { it in used }) this else copy(assets = assets.filterKeys { it in used })
}
