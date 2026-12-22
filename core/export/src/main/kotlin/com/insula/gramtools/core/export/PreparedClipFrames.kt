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
 * pass of the renderer that draws nothing but records what it asks for. Call [beginFrame] before
 * each frame of that pass.
 */
internal class ClipNeeds : VideoFrames {
    val assets = HashMap<String, Asset>()
    val moments = HashMap<String, MutableSet<Long>>()
    val pixels = HashMap<String, Pair<Int, Int>>()

    /**
     * Clips that are on screen with another one (or with a second moment of their own) in some
     * frame, like a collage's. Clips that only follow each other aren't here.
     */
    val together = HashSet<String>()
    private val lastFrame = HashMap<String, Int>()
    private val shown = HashSet<Pair<String, Long>>()
    private var frame = 0

    fun beginFrame(n: Int) {
        frame = n
        shown.clear()
    }

    override fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap? {
        val name = asset.fileName
        assets[name] = asset
        moments.getOrPut(name) { HashSet() } += sourceMs
        val (w, h) = pixels[name] ?: (0 to 0)
        pixels[name] = max(w, minWidth) to max(h, minHeight)
        lastFrame[name] = frame
        shown += name to sourceMs
        if (shown.size > 1) shown.forEach { together += it.first }
        return null
    }

    /** How many frames of clips [names] to decode. */
    fun count(names: Set<String>): Int = names.sumOf { moments[it]?.size ?: 0 }

    /** The clips last drawn in frame [n]. */
    fun lastDrawnIn(n: Int): List<String> = lastFrame.filterValues { it == n }.keys.toList()

    /**
     * Space the pictures of clips [names] take while a video at [fps] is made, in bytes: the least it
     * could be, and what's likely. A 60-frame video of a 30-frame clip shows each picture twice.
     */
    fun space(names: Set<String>, fps: Int): Pair<Long, Long> {
        val px = names.sumOf { n ->
            val (w, h) = pixels[n] ?: (0 to 0)
            (moments[n]?.size ?: 0).toLong() * w * h
        } / (fps / 30).coerceAtLeast(1)
        return (px * LEAST_BYTES_PER_PIXEL).toLong() to (px * LIKELY_BYTES_PER_PIXEL).toLong()
    }

    private companion object {
        const val LEAST_BYTES_PER_PIXEL = 0.1
        const val LIKELY_BYTES_PER_PIXEL = 0.3
    }
}

/**
 * Clip frames decoded before the video is made, one clip at a time, at the size each clip is drawn
 * (a collage cell's pixels, the clip's own shape kept), and kept as small pictures on disk. Making
 * the video then only reads pictures: no decoders compete with each other or with the encoder, so
 * a collage of 4K clips exports about as fast as one clip. Only for clips that need it (on screen
 * together, or ones the graphics-chip decoder can't show): it takes space, and compresses each
 * picture once more. Clips are read as plain pixels first
 * ([YuvClipReader], which handles 10-bit and HDR phone videos); anything missed goes through the
 * graphics-chip decoder; a moment that still couldn't be prepared is looked up in [backup].
 */
@RequiresApi(29)
internal class PreparedClipFrames(private val dir: File, private val backup: ClipSource) : ClipSource {
    private val files = HashMap<String, HashMap<Long, File>>()
    private val last = HashMap<String, Pair<File, Bitmap>>()

    /** Decodes everything clips [names] need ([needs]) from [assetsDir], reporting each frame done; stops when [keepGoing] says so. */
    fun prepare(assetsDir: File, needs: ClipNeeds, names: Set<String>, onFrame: () -> Unit, keepGoing: () -> Boolean) {
        dir.mkdirs()
        var index = 0
        for ((name, wanted) in needs.moments) {
            if (name !in names) continue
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
                        var previousMs = 0L
                        reader.read(wanted, tw, th, keepGoing) { ms, picture ->
                            onFrame()
                            // The same picture for several moments is kept once.
                            if (previous === picture) made[ms] = made.getValue(previousMs) else {
                                save(ms, picture)
                                previous?.recycle()
                                previous = picture
                                previousMs = ms
                            }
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
        val f = files[name]?.get(sourceMs) ?: return backup.frame(asset, sourceMs, minWidth, minHeight)
        last[name]?.let { (file, bmp) -> if (file == f) return bmp }
        val bmp = BitmapFactory.decodeFile(f.path) ?: return backup.frame(asset, sourceMs, minWidth, minHeight)
        last[name] = f to bmp
        return bmp
    }

    override fun release(name: String) {
        last.remove(name)
        backup.release(name)
    }

    override fun close() {
        backup.close()
        last.clear()
        dir.deleteRecursively()
    }

    private companion object {
        const val JPEG_QUALITY = 95
    }
}
