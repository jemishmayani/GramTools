package com.insula.gramtools.core.editing

import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.ImageFit
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Shadow
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.Size
import kotlin.math.max
import kotlin.math.min

/** Crop maths. Crops are 0..1 fractions of the upright photo; frames are layer sizes in pixels. */
object CropMath {

    /** The largest centered crop with the frame's proportions (like "cover"). */
    fun cover(assetW: Int, assetH: Int, frameW: Float, frameH: Float): ImageCrop {
        val photoAspect = assetW.toFloat() / assetH
        val frameAspect = frameW / frameH
        return if (photoAspect > frameAspect) {
            val cw = frameAspect / photoAspect
            ImageCrop((1f - cw) / 2f, 0f, (1f + cw) / 2f, 1f)
        } else {
            val ch = photoAspect / frameAspect
            ImageCrop(0f, (1f - ch) / 2f, 1f, (1f + ch) / 2f)
        }
    }

    /**
     * Moves the photo by ([dx], [dy]) layer pixels inside its frame: the crop shifts the other way.
     * Stays within the photo.
     */
    fun pan(crop: ImageCrop, frameW: Float, frameH: Float, dx: Float, dy: Float): ImageCrop {
        val fx = -dx / frameW * crop.width
        val fy = -dy / frameH * crop.height
        val left = (crop.left + fx).coerceIn(0f, 1f - crop.width)
        val top = (crop.top + fy).coerceIn(0f, 1f - crop.height)
        return ImageCrop(left, top, left + crop.width, top + crop.height)
    }

    /**
     * Zooms the photo by [factor] (>1 enlarges it) around [focusX]/[focusY] (0..1 of the frame),
     * keeping proportions. The crop can't grow past the photo.
     */
    fun zoom(crop: ImageCrop, factor: Float, focusX: Float = 0.5f, focusY: Float = 0.5f): ImageCrop {
        val maxGrow = min(1f / crop.width, 1f / crop.height)
        val k = (1f / factor).coerceIn(0.02f, maxGrow) // new size relative to old
        val w = crop.width * k
        val h = crop.height * k
        val px = crop.left + focusX * crop.width
        val py = crop.top + focusY * crop.height
        val left = (px - focusX * w).coerceIn(0f, 1f - w)
        val top = (py - focusY * h).coerceIn(0f, 1f - h)
        return ImageCrop(left, top, min(1f, left + w), min(1f, top + h))
    }

    /** Reshapes the frame to [aspect] (width/height) keeping its area-ish width, re-covering the photo. */
    fun reframe(node: ImageNode, asset: Asset, aspect: Float): ImageNode {
        val w = node.size.width
        val h = max(1f, w / aspect)
        return node.copy(size = Size(w, h), crop = cover(asset.width, asset.height, w, h))
    }
}

object ImageEdits {
    fun update(ids: Collection<String>, change: (ImageNode) -> ImageNode) = Command { p ->
        ids.fold(p) { acc, id -> acc.updateNode(id) { (it as? ImageNode)?.let(change) ?: it } }
    }

    fun setBorder(ids: Collection<String>, border: Border?) = Command { p ->
        ids.fold(p) { acc, id ->
            acc.updateNode(id) {
                when (it) {
                    is ImageNode -> it.copy(border = border)
                    is ShapeNode -> it.copy(border = border)
                    // A text "border" is its outline (stroke).
                    is com.insula.gramtools.core.model.TextNode -> it.copy(style = it.style.copy(stroke = border))
                    else -> it
                }
            }
        }
    }

    fun setShadow(ids: Collection<String>, shadow: Shadow?) = Command { p ->
        ids.fold(p) { acc, id ->
            acc.updateNode(id) {
                when (it) {
                    is ImageNode -> it.copy(shadow = shadow)
                    is ShapeNode -> it.copy(shadow = shadow)
                    is com.insula.gramtools.core.model.TextNode -> it.copy(style = it.style.copy(shadow = shadow))
                    else -> it
                }
            }
        }
    }

    /** Swaps the photo, keeping frame, mask and effects; the new photo covers the frame, centered. */
    fun replace(id: String, asset: Asset) = Command { p ->
        val node = p.findNode(id) as? ImageNode ?: return@Command p
        p.copy(assets = p.assets + (asset.id to asset)).updateNode(id) {
            node.copy(assetId = asset.id, crop = CropMath.cover(asset.width, asset.height, node.size.width, node.size.height))
        }
    }

    /** Uses a layer's photo as a soft, blurred canvas background. The layer stays. */
    fun useAsBackground(id: String, blur: Float = 40f) = Command { p ->
        val node = p.findNode(id) as? ImageNode ?: return@Command p
        p.copy(background = Fill.ImageFill(node.assetId, ImageFit.COVER, blur))
    }

    /** Adds a photo and makes it the background. */
    fun setBackgroundImage(asset: Asset, blur: Float = 0f) = Command { p: Project ->
        p.copy(assets = p.assets + (asset.id to asset), background = Fill.ImageFill(asset.id, ImageFit.COVER, blur))
    }
}
