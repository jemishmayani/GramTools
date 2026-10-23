package com.insula.gramtools.core.editing

import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.ImageCrop
import com.insula.gramtools.core.model.Size
import kotlin.math.sqrt

/** Collage changes that keep every cell's photo undistorted when its frame changes shape. */
object CollageEdits {

    /** [node] at a new [size]: cells re-flow, gaps stay even, and each photo still covers its cell. */
    fun resized(node: CollageNode, size: Size): CollageNode =
        relaid(node, node.copy(size = Size(size.width.coerceAtLeast(MIN_SIDE), size.height.coerceAtLeast(MIN_SIDE))))

    /**
     * [after] (same cells as [before], new layout, size, gap or margin) with each photo's crop
     * refitted from its old frame to its new one, and every cell's frame stored.
     */
    fun relaid(before: CollageNode, after: CollageNode): CollageNode {
        val cells = after.cells.mapIndexed { i, photo ->
            if (photo.assetId.isEmpty() || i >= before.cells.size || before.cells[i].id != photo.id) return@mapIndexed photo
            val old = before.cellFrame(i)
            val new = after.cellFrame(i)
            photo.copy(crop = refitCrop(photo.crop, Size(old.width, old.height), Size(new.width, new.height)))
        }
        return after.copy(cells = cells).withCellFrames()
    }

    /**
     * The crop for a frame that changed from [from] to [to], keeping the photo's zoom (the crop's
     * area) and center. The photo's own proportions follow from the old crop matching the old
     * frame, so no pixel size is needed. The result stays inside the photo.
     */
    fun refitCrop(crop: ImageCrop, from: Size, to: Size): ImageCrop {
        if (from.width <= 0f || from.height <= 0f || to.width <= 0f || to.height <= 0f) return crop
        val w = crop.right - crop.left
        val h = crop.bottom - crop.top
        if (w <= 0f || h <= 0f) return crop
        val oldAspect = from.width / from.height
        val newAspect = to.width / to.height
        if (kotlin.math.abs(oldAspect - newAspect) < 1e-4f) return crop
        // Crop width:height in photo fractions must change by the frame's change in proportions.
        val ratio = (w / h) * (newAspect / oldAspect)
        val area = w * h
        var nw = sqrt(area * ratio)
        var nh = sqrt(area / ratio)
        // Too big for the photo in one direction: shrink both to fit (zooms in a little).
        val over = maxOf(nw, nh, 1f)
        if (over > 1f) {
            nw /= over
            nh /= over
        }
        val cx = ((crop.left + crop.right) / 2f).coerceIn(nw / 2f, 1f - nw / 2f)
        val cy = ((crop.top + crop.bottom) / 2f).coerceIn(nh / 2f, 1f - nh / 2f)
        return ImageCrop(
            (cx - nw / 2f).coerceIn(0f, 1f),
            (cy - nh / 2f).coerceIn(0f, 1f),
            (cx + nw / 2f).coerceIn(0f, 1f),
            (cy + nh / 2f).coerceIn(0f, 1f),
        )
    }

    private const val MIN_SIDE = 8f
}
