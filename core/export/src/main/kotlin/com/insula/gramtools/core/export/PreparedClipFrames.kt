package com.insula.gramtools.core.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.annotation.RequiresApi
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.render.VideoFrames
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The clip moments an export will draw, and the most pixels each clip is drawn at: found by a quick
 * pass of the renderer that draws nothing but records what it asks for.
 */
internal class ClipNeeds : VideoFrames {
    val assets = HashMap<String, Asset>()
    val moments = HashMap<String, MutableSet<Long>>()
    val pixels = HashMap<String, Pair<Int, Int>>()

    override fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap? {
        val name = asset.fileName
        assets[name] = asset
        moments.getOrPut(name) { HashSet() } += sourceMs
        val (w, h) = pixels[name] ?: (0 to 0)
        pixels[name] = max(w, minWidth) to max(h, minHeight)
        return null
    }

    /** Every frame to decode, over all clips. */
    val count: Int get() = moments.values.sumOf { it.size }
}

/**
 * Clip frames decoded before the video is made, one clip at a time, at the size each clip is drawn
 * (a collage cell's pixels, the clip's own shape kept), and kept as small pictures on disk. Making
 * the video then only reads pictures: no decoders compete with each other or with the encoder, so
 * a collage of 4K clips exports about as fast as one clip. Clips are read as plain pixels first
 * ([YuvClipReader], which handles 10-bit and HDR phone videos); anything missed goes through the
 * graphics-chip decoder; a moment that still couldn't be prepared is looked up in [backup].
 */
@RequiresApi(29)
internal class PreparedClipFrames(private val dir: File, private val backup: ClipSource) : ClipSource {
    private val files = HashMap<String, HashMap<Long, File>>()
    private val last = HashMap<String, Pair<Long, Bitmap>>()

    /** Decodes everything in [needs] from [assetsDir], reporting each frame done; stops when [keepGoing] says so. */
    fun prepare(assetsDir: File, needs: ClipNeeds, onFrame: () -> Unit, keepGoing: () -> Boolean) {
        dir.mkdirs()
        var index = 0
        for ((name, wanted) in needs.moments) {
            if (name !in needs.assets) continue
            val (needW, needH) = needs.pixels[name] ?: continue
            val made = HashMap<Long, File>()
            val clip = index
            fun save(ms: Long, picture: Bitmap) {
                val f = File(dir, "c${clip}_$ms.jpg")
                f.outputStream().buffered().use { picture.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
                made[ms] = f
            }
            fun size(w: Int, h: Int): Pair<Int, Int> {
                // Only as many pixels as the clip is drawn at, keeping its shape.
                val k = minOf(1f, max(needW / w.toFloat(), needH / h.toFloat()))
                return (w * k).roundToInt().coerceAtLeast(2) to (h * k).roundToInt().coerceAtLeast(2)
            }
            try {
                runCatching {
                    YuvClipReader(File(assetsDir, name)).use { reader ->
                        val (tw, th) = size(reader.width, reader.height)
                        var previous: Bitmap? = null
                        reader.read(wanted, tw, th, keepGoing) { ms, picture ->
                            onFrame()
                            save(ms, picture)
                            if (previous !== picture) previous?.recycle()
                            previous = picture
                        }
                        previous?.recycle()
                    }
                }
                val rest = wanted.filter { it !in made }.sorted()
                if (rest.isNotEmpty() && keepGoing()) {
                    val decoder = runCatching { ClipDecoder(File(assetsDir, name)) }.getOrNull()
                    try {
                        for (ms in rest) {
                            if (!keepGoing()) return
                            onFrame()
                            val hw = decoder?.let { d -> runCatching { d.frameAt(ms) }.getOrNull() } ?: continue
                            val soft = hw.copy(Bitmap.Config.ARGB_8888, false) ?: continue
                            val (tw, th) = size(soft.width, soft.height)
                            val small = if (tw == soft.width && th == soft.height) soft else Bitmap.createScaledBitmap(soft, tw, th, true).also { soft.recycle() }
                            save(ms, small)
                            small.recycle()
                        }
                    } finally {
                        decoder?.close()
                    }
                }
            } finally {
                files[name] = made
                index++
            }
        }
    }

    override fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap? {
        val name = asset.fileName
        last[name]?.let { (ms, bmp) -> if (ms == sourceMs) return bmp }
        val f = files[name]?.get(sourceMs) ?: return backup.frame(asset, sourceMs, minWidth, minHeight)
        val bmp = BitmapFactory.decodeFile(f.path) ?: return backup.frame(asset, sourceMs, minWidth, minHeight)
        last[name] = sourceMs to bmp
        return bmp
    }

    override fun close() {
        backup.close()
        last.clear()
        dir.deleteRecursively()
    }

    private companion object {
        const val JPEG_QUALITY = 92
    }
}
