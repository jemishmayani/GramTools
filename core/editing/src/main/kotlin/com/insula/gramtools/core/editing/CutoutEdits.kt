package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.ImageNode

/** Taking a photo's background away, and putting it back. The photo as it was picked is always kept. */
object CutoutEdits {
    /** Photo [id] shows [cut] (the same picture, see-through where its background was) instead of the photo it was made from. */
    fun remove(id: String, cut: Asset) = Command { p ->
        val n = p.findNode(id) as? ImageNode ?: return@Command p
        if (n.isVideo || n.assetId.isEmpty()) return@Command p
        p.copy(assets = p.assets + (cut.id to cut)).updateNode(id) { n.copy(assetId = cut.id, cutFrom = n.cutFrom ?: n.assetId) }
    }

    /** Photo [id] with its background again. Its crop, look and place stay as they are now. */
    fun putBack(id: String) = Command { p ->
        val n = p.findNode(id) as? ImageNode ?: return@Command p
        val whole = n.cutFrom ?: return@Command p
        if (whole !in p.assets) p else p.updateNode(id) { n.copy(assetId = whole, cutFrom = null) }
    }
}
