package com.insula.gramtools.core.render

import android.graphics.Bitmap
import android.util.LruCache
import com.insula.gramtools.core.model.Asset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/** Supplies decoded photos to [DocumentRenderer]. */
interface ImageSource {
    /**
     * A bitmap of [asset] covering at least [minWidth] × [minHeight] pixels, or a smaller stand-in
     * while that loads, or null if nothing is available yet.
     */
    fun bitmap(asset: Asset, minWidth: Int, minHeight: Int): Bitmap?

    /** Called once at the start of every rendered frame. */
    fun beginFrame() {}
}

/** Memory cache keyed by file and reduction, measured in kilobytes. */
private class BitmapLru(maxKb: Int) : LruCache<String, Bitmap>(maxKb), MemoryPressure.Trimmable {
    init {
        MemoryPressure.register(this)
    }

    override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024

    override fun trim(severe: Boolean) = if (severe) evictAll() else trimToSize(maxSize() / 2)
}

/** A share of the app's memory limit, in kilobytes. Bitmap pixels live outside the Java heap on Android 8+. */
private fun memoryShareKb(divisor: Int) = (Runtime.getRuntime().maxMemory() / divisor / 1024).toInt()

/** How much memory [asset] takes at [sample] reduction (KB). */
private fun kbAt(asset: Asset, sample: Int): Long =
    (asset.width / sample).toLong() * (asset.height / sample) * 4L / 1024L

private fun key(fileName: String, sample: Int) = "$fileName@$sample"

/**
 * Decodes on the calling thread. For thumbnails and export, which run in the background.
 *
 * [forVideo]: the same photos are drawn frame after frame, so all of a frame's photos are kept
 * together (a photo that didn't fit would be decoded again for every frame). When a frame has more
 * large photos than the phone can hold, the last ones are made smaller until they fit.
 */
class SyncImageSource(private val assetsDir: File, private val forVideo: Boolean = false) : ImageSource {
    private val cache = BitmapLru(memoryShareKb(if (forVideo) 2 else 8))
    private var frameUsedKb = 0L

    override fun beginFrame() {
        frameUsedKb = 0L
    }

    override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int): Bitmap? {
        var sample = ImageDecoding.sampleSize(asset.width, asset.height, minWidth, minHeight, ImageDecoding.FULL_MAX_PIXELS)
        if (forVideo) {
            val budgetKb = cache.maxSize() * 8L / 10L
            while (frameUsedKb + kbAt(asset, sample) > budgetKb && sample < 64) sample *= 2
            frameUsedKb += kbAt(asset, sample)
        }
        val k = key(asset.fileName, sample)
        return cache.get(k) ?: ImageDecoding.decode(File(assetsDir, asset.fileName), sample)?.also { cache.put(k, it) }
    }
}

/**
 * For the editor: never blocks drawing. Returns the best bitmap already decoded and decodes the
 * right size in the background; [version] changes whenever a new bitmap is ready, so the canvas
 * redraws.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AsyncImageCache(private val assetsDir: File, private val scope: CoroutineScope) : ImageSource {
    private val cache = BitmapLru(memoryShareKb(4))
    private val inFlight = mutableSetOf<String>()
    /** Sizes that can't be decoded or kept. Never retried, so a bad photo can't cause endless decoding. */
    private val failed = mutableSetOf<String>()
    private val decoder = Dispatchers.IO.limitedParallelism(2)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /**
     * Memory already promised to photos drawn earlier in the current frame (KB). Each frame shares
     * one budget, smaller than the cache, so the photos on screen always fit together. Otherwise
     * each finished decode would push another visible photo out, which reloads and pushes out the
     * next: an endless loop that made photos flash between grey and sharp.
     */
    private var frameUsedKb = 0L
    private val frameBudgetKb: Long get() = cache.maxSize() * 6L / 10L

    override fun beginFrame() {
        frameUsedKb = 0
    }

    override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int): Bitmap? {
        var sample = ImageDecoding.sampleSize(asset.width, asset.height, minWidth, minHeight, ImageDecoding.PREVIEW_MAX_PIXELS)
        // Too many large photos at once: show this one a little softer rather than thrash the cache.
        while (frameUsedKb + kbAt(asset, sample) > frameBudgetKb && sample < 64) sample *= 2
        frameUsedKb += kbAt(asset, sample)
        cache.get(key(asset.fileName, sample))?.let { return it }
        request(asset.fileName, sample)
        // Meanwhile, any other size of the same photo (sharper or blurrier) beats a placeholder.
        var s = 1
        while (s <= 1024) {
            cache.get(key(asset.fileName, s))?.let { return it }
            s *= 2
        }
        return null
    }

    private fun request(fileName: String, sample: Int) {
        val k = key(fileName, sample)
        synchronized(inFlight) {
            if (k in failed || !inFlight.add(k)) return
        }
        scope.launch(decoder) {
            var stored = false
            try {
                val bitmap = ImageDecoding.decode(File(assetsDir, fileName), sample)
                when {
                    bitmap == null -> synchronized(inFlight) { failed += k }
                    // Too big to keep: an LruCache drops it immediately. Use a smaller size instead.
                    bitmap.byteCount / 1024 > cache.maxSize() / 2 -> {
                        synchronized(inFlight) { failed += k }
                        if (sample < 1024) request(fileName, sample * 2)
                    }
                    else -> {
                        cache.put(k, bitmap)
                        stored = true
                    }
                }
            } catch (_: OutOfMemoryError) {
                cache.evictAll()
                synchronized(inFlight) { failed += k }
                if (sample < 1024) request(fileName, sample * 2)
            } finally {
                synchronized(inFlight) { inFlight.remove(k) }
                // Redraw only when there is something new to show, so failures can't cause a redraw loop.
                if (stored) _version.value++
            }
        }
    }
}
