package com.insula.gramtools.core.render

import android.graphics.Bitmap
import com.insula.gramtools.core.model.Asset

/**
 * Supplies frames of video clips to [DocumentRenderer]. Never blocks drawing in the editor: it
 * returns the closest frame it already has (or null) and fetches the right one.
 */
interface VideoFrames {
    /** The frame of [asset] at [sourceMs] (ms into the file), upright, at least about [minWidth] × [minHeight]. */
    fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap?
}
