package com.insula.gramtools.core.export

import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.annotation.RequiresApi
import com.insula.gramtools.core.media.SyncClipFrames
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.render.VideoFrames
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Single clip frames for photos, covers and the Export sheet's pictures. An HDR clip's come from the
 * reader the video uses, so a cover has the video's colours: phones' own frame readers each convert
 * HDR their own way, some of them much darker. Every other clip's come from the phone's.
 */
@RequiresApi(29)
internal class StillClipFrames(private val assetsDir: File) : VideoFrames {
    private val phone = SyncClipFrames(assetsDir)
    private val hdr = HashMap<String, Boolean>()

    override fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap? {
        val file = File(assetsDir, asset.fileName)
        if (hdr.getOrPut(asset.fileName) { isHdr(file) }) {
            runCatching { YuvClipReader(file).use { it.still(sourceMs, minWidth, minHeight) } }.getOrNull()?.let { return it }
        }
        return phone.frame(asset, sourceMs, minWidth, minHeight)
    }

    private fun YuvClipReader.still(ms: Long, minWidth: Int, minHeight: Int): Bitmap? {
        val k = minOf(1f, max(minWidth / width.toFloat(), minHeight / height.toFloat()))
        var picture: Bitmap? = null
        read(listOf(ms), (width * k).roundToInt().coerceAtLeast(2), (height * k).roundToInt().coerceAtLeast(2), { true }) { _, b -> picture = b }
        return picture
    }

    private fun isHdr(file: File): Boolean = runCatching {
        val x = MediaExtractor()
        try {
            x.setDataSource(file.path)
            (0 until x.trackCount).map(x::getTrackFormat).firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
                ?.number(MediaFormat.KEY_COLOR_TRANSFER).let { HdrCurve.of(it) != null }
        } finally {
            x.release()
        }
    }.getOrDefault(false)
}
