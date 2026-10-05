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
}

/** Memory cache keyed by file and reduction, capped at one eighth of the app's memory. */
private class BitmapLru : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
}

private fun key(fileName: String, sample: Int) = "$fileName@$sample"

/** Decodes on the calling thread. For thumbnails and export, which run in the background. */
class SyncImageSource(private val assetsDir: File) : ImageSource {
    private val cache = BitmapLru()

    override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int): Bitmap? {
        val sample = ImageDecoding.sampleSize(asset.width, asset.height, minWidth, minHeight)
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
    private val cache = BitmapLru()
    private val inFlight = mutableSetOf<String>()
    private val decoder = Dispatchers.IO.limitedParallelism(2)
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    override fun bitmap(asset: Asset, minWidth: Int, minHeight: Int): Bitmap? {
        val sample = ImageDecoding.sampleSize(asset.width, asset.height, minWidth, minHeight)
        cache.get(key(asset.fileName, sample))?.let { return it }
        request(asset.fileName, sample)
        // Meanwhile, any other size of the same photo (sharper or blurrier) beats a placeholder.
        var s = 1
        while (s <= 256) {
            cache.get(key(asset.fileName, s))?.let { return it }
            s *= 2
        }
        return null
    }

    private fun request(fileName: String, sample: Int) {
        val k = key(fileName, sample)
        synchronized(inFlight) { if (!inFlight.add(k)) return }
        scope.launch(decoder) {
            try {
                ImageDecoding.decode(File(assetsDir, fileName), sample)?.let { cache.put(k, it) }
            } catch (_: OutOfMemoryError) {
                cache.evictAll()
            } finally {
                synchronized(inFlight) { inFlight.remove(k) }
                _version.value++
            }
        }
    }
}
