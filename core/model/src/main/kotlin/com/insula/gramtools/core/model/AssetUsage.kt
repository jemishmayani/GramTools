package com.insula.gramtools.core.model

/** Ids of assets the design actually uses: image layers (at any depth, collage cells too) and image backgrounds. */
fun Project.usedAssetIds(): Set<String> {
    val used = mutableSetOf<String>()
    fun walk(nodes: List<Node>) {
        nodes.forEach { n ->
            when (n) {
                is ImageNode -> {
                    used += n.assetId
                    n.cutFrom?.let { used += it } // v23: to put the background back
                }
                is GroupNode -> walk(n.children)
                is CollageNode -> walk(n.cells)
                is ShapeNode, is TextNode -> Unit
            }
        }
    }
    walk(layers)
    (background as? Fill.ImageFill)?.let { used += it.assetId }
    slides.forEach { slide -> (slide.background as? Fill.ImageFill)?.let { used += it.assetId } }
    audio.forEach { used += it.assetId } // v20: music
    voice.forEach { used += it.assetId } // v23: recordings
    used -= "" // empty photo spots
    return used
}

/** The project with unused asset entries removed (same instance if nothing changes). */
fun Project.withUsedAssetsOnly(): Project {
    val used = usedAssetIds()
    return if (assets.keys.all { it in used }) this else copy(assets = assets.filterKeys { it in used })
}
