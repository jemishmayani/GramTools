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
        // Unknown photo size or an empty frame: show the whole photo rather than divide by zero.
        if (assetW <= 0 || assetH <= 0 || !(frameW > 0f) || !(frameH > 0f)) return ImageCrop.Full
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

    /**
     * Photo frames behave like windows, never stretching the photo. After the frame changes from
     * [start]'s size to [resized]'s, the photo keeps its scale (more or less of it shows); when there
     * isn't enough photo to fill the new shape, it scales up evenly to cover. [anchorX]/[anchorY]:
     * -1 = the frame's left/top edge keeps showing the same part of the photo (dragging the
     * opposite side), 1 = the right/bottom edge, 0 = stay centered.
     */
    fun keepPhotoScale(start: ImageNode, resized: ImageNode, anchorX: Int, anchorY: Int): ImageNode {
        // Work on the crop as seen in the frame, so flipped photos follow the edge you drag.
        val c = shown(start.crop, start.flipX, start.flipY)
        val photoW = start.size.width / c.width
        val photoH = start.size.height / c.height
        var cw = resized.size.width / photoW
        var ch = resized.size.height / photoH
        val over = maxOf(cw, ch)
        if (over > 1f) { cw /= over; ch /= over } // not enough photo: scale it up evenly to cover
        fun place(from: Float, to: Float, size: Float, anchor: Int): Pair<Float, Float> {
            val startAt = when {
                anchor < 0 -> from
                anchor > 0 -> to - size
                else -> (from + to) / 2f - size / 2f
            }
            val clamped = startAt.coerceIn(0f, 1f - size)
            return clamped to clamped + size
        }
        val (l, r) = place(c.left, c.right, cw.coerceIn(MIN_CROP, 1f), anchorX)
        val (t, b) = place(c.top, c.bottom, ch.coerceIn(MIN_CROP, 1f), anchorY)
        return resized.copy(crop = shown(ImageCrop(l, t, r, b), start.flipX, start.flipY))
    }

    /** Resizes a photo's frame to [width] × [height] without stretching the photo (see [keepPhotoScale]). */
    fun resizeFrame(id: String, width: Float, height: Float) = Command { p ->
        val start = p.findNode(id) as? ImageNode ?: return@Command p
        val sized = Edits.setFrame(id, width = width, height = height).apply(p)
        val after = sized.findNode(id) as? ImageNode ?: return@Command sized
        sized.updateNode(id) { keepPhotoScale(start, after, 0, 0) }
    }

    /**
     * Makes the frame square (side = its shorter side), centered where it was, keeping the photo's
     * scale: the shape then sits exactly on the frame and its handles. Used for 1:1 shapes.
     */
    fun squareFrame(node: ImageNode): ImageNode {
        val w = node.size.width
        val h = node.size.height
        if (w == h) return node
        val side = min(w, h)
        val sized = keepPhotoScale(node, node.copy(size = Size(side, side)), 0, 0)
        val t = node.transform
        // Keep the center still: the pivot sits at a fraction of the box, which shrank.
        val sx = (0.5f - t.pivot.x) * (w - side)
        val sy = (0.5f - t.pivot.y) * (h - side)
        val s = t.scale.value
        val shift = com.insula.gramtools.core.editing.geometry.Affine.rotateDegrees(t.rotation.value.toDouble())
            .mapVector(com.insula.gramtools.core.model.Vec2(sx * s.x, sy * s.y))
        return sized.copy(transform = t.copy(position = t.position.copy(
            value = com.insula.gramtools.core.model.Vec2(t.position.value.x + shift.x, t.position.value.y + shift.y),
        )))
    }

    /** Smallest crop, as a fraction of the photo, so a frame never collapses. */
    const val MIN_CROP = 0.02f

    /**
     * Applies [newCrop] while the photo stays exactly where it is on the canvas: the frame grows or
     * shrinks to reveal or hide photo, and moves so untouched edges stay put. Rotation and scale
     * are respected.
     */
    fun withCrop(node: ImageNode, newCrop: ImageCrop): ImageNode {
        val c = node.crop
        val photoW = node.size.width / c.width // layer pixels per whole photo
        val photoH = node.size.height / c.height
        val dL = (newCrop.left - c.left) * photoW
        val dR = (newCrop.right - c.right) * photoW
        val dT = (newCrop.top - c.top) * photoH
        val dB = (newCrop.bottom - c.bottom) * photoH
        val newW = node.size.width - dL + dR
        val newH = node.size.height - dT + dB
        val t = node.transform
        // Where the pivot lands in the old box's coordinates, minus where it was.
        val sx = dL + t.pivot.x * newW - t.pivot.x * node.size.width
        val sy = dT + t.pivot.y * newH - t.pivot.y * node.size.height
        val scale = t.scale.value
        val shift = com.insula.gramtools.core.editing.geometry.Affine.rotateDegrees(t.rotation.value.toDouble())
            .mapVector(com.insula.gramtools.core.model.Vec2(sx * scale.x, sy * scale.y))
        return node.copy(
            size = Size(newW, newH),
            crop = newCrop,
            transform = t.copy(position = t.position.copy(
                value = com.insula.gramtools.core.model.Vec2(t.position.value.x + shift.x, t.position.value.y + shift.y),
            )),
        )
    }

    /**
     * Drags one crop edge or corner by ([dx], [dy]) layer pixels (the frame's own axes). Moving an
     * edge outward reveals more photo, inward trims it; it can't go past the photo or collapse.
     */
    fun cropEdge(node: ImageNode, hx: Int, hy: Int, dx: Float, dy: Float): ImageNode =
        asShown(node) { rawCropEdge(it, hx, hy, dx, dy) }

    /** The crop as it appears in the frame: mirrored when the photo is flipped. Applying it twice undoes it. */
    fun shown(c: ImageCrop, flipX: Boolean, flipY: Boolean) = ImageCrop(
        if (flipX) 1f - c.right else c.left,
        if (flipY) 1f - c.bottom else c.top,
        if (flipX) 1f - c.left else c.right,
        if (flipY) 1f - c.top else c.bottom,
    )

    /** Runs [edit] on the crop as seen in the frame, then maps the result back to the photo's own crop. */
    private inline fun asShown(node: ImageNode, edit: (ImageNode) -> ImageNode): ImageNode {
        if (!node.flipX && !node.flipY) return edit(node)
        val result = edit(node.copy(crop = shown(node.crop, node.flipX, node.flipY)))
        return result.copy(crop = shown(result.crop, node.flipX, node.flipY))
    }

    private fun rawCropEdge(node: ImageNode, hx: Int, hy: Int, dx: Float, dy: Float): ImageNode {
        val c = node.crop
        val photoW = node.size.width / c.width
        val photoH = node.size.height / c.height
        var left = c.left
        var right = c.right
        var top = c.top
        var bottom = c.bottom
        if (hx < 0) left = (c.left + dx / photoW).coerceIn(0f, c.right - MIN_CROP)
        if (hx > 0) right = (c.right + dx / photoW).coerceIn(c.left + MIN_CROP, 1f)
        if (hy < 0) top = (c.top + dy / photoH).coerceIn(0f, c.bottom - MIN_CROP)
        if (hy > 0) bottom = (c.bottom + dy / photoH).coerceIn(c.top + MIN_CROP, 1f)
        return withCrop(node, ImageCrop(left, top, right, bottom))
    }

    /** Exact crop from the panel: how much of the photo is trimmed from each side, in percent. */
    fun trimPercent(node: ImageNode, left: Float, top: Float, right: Float, bottom: Float): ImageNode = asShown(node) { shownNode ->
        rawTrim(shownNode, left, top, right, bottom)
    }

    private fun rawTrim(node: ImageNode, left: Float, top: Float, right: Float, bottom: Float): ImageNode {
        val l = (left / 100f).coerceIn(0f, 1f - MIN_CROP)
        val t = (top / 100f).coerceIn(0f, 1f - MIN_CROP)
        val r = (1f - right / 100f).coerceIn(l + MIN_CROP, 1f)
        val b = (1f - bottom / 100f).coerceIn(t + MIN_CROP, 1f)
        return withCrop(node, ImageCrop(l, t, r, b))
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
            // Filling a placeholder makes it a normal photo.
            // A photo in place of a clip is a still photo (no clip left behind).
            node.copy(
                assetId = asset.id, crop = CropMath.cover(asset.width, asset.height, node.size.width, node.size.height), placeholder = false, cutFrom = null,
                video = node.video.takeIf { asset.type == com.insula.gramtools.core.model.AssetType.VIDEO },
            )
        }
    }

    /** Marks photos as placeholders (tap to fill, in templates) or back to normal photos. */
    fun setPlaceholder(ids: Collection<String>, placeholder: Boolean) = update(ids) { it.copy(placeholder = placeholder) }

    /** An empty photo spot: a square placeholder in the middle of [center], [size] wide. */
    fun photoSpot(center: com.insula.gramtools.core.model.Vec2, size: Float, id: String = com.insula.gramtools.core.model.newId()) = ImageNode(
        id = id,
        name = "Photo spot",
        assetId = "",
        size = com.insula.gramtools.core.model.Size(size, size),
        transform = com.insula.gramtools.core.model.Transform(position = com.insula.gramtools.core.model.Animatable(center)),
        placeholder = true,
    )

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
