package com.insula.gramtools.core.media

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.LruCache
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.render.VideoFrames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

/** Frame sizes kept (longer side, pixels): small for strips, larger for the canvas. */
internal fun frameSide(minWidth: Int, minHeight: Int): Int = when (max(minWidth, minHeight)) {
    in 0..240 -> 240
    in 241..540 -> 540
    in 541..1080 -> 1080
    else -> 1440
}

/** The size of a [side]-pixel frame of [asset], keeping its shape. */
internal fun frameSize(asset: Asset, side: Int): Pair<Int, Int> {
    val w = asset.width.coerceAtLeast(1)
    val h = asset.height.coerceAtLeast(1)
    val k = side.toFloat() / max(w, h)
    return if (k >= 1f) w to h else (w * k).toInt().coerceAtLeast(1) to (h * k).toInt().coerceAtLeast(1)
}

/** One exact frame of [file] at [ms], about [side] pixels on its longer side. */
internal fun MediaMetadataRetriever.frameAt(asset: Asset, ms: Long, side: Int): Bitmap? {
    val us = ms * 1000L
    val (w, h) = frameSize(asset, side)
    return if (android.os.Build.VERSION.SDK_INT >= 27) {
        getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, w, h)
    } else {
        getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)?.let { full ->
            if (full.width <= w && full.height <= h) full else Bitmap.createScaledBitmap(full, w, h, true).also { full.recycle() }
        }
    }
}

/**
 * Video frames for the editor while it isn't playing (the frame at the playhead, picture strips):
 * exact frames read from the file in the background, newest request first, kept in memory.
 * Never blocks: [frame] gives the closest frame it has. [version] changes when a new one is ready.
 * While playing, [playback] supplies the frames instead.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ClipFrames(private val assetsDir: File, private val scope: CoroutineScope) : VideoFrames {
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()), com.insula.gramtools.core.render.MemoryPressure.Trimmable {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024

        // Frames are quick to read again: give them back when Android asks.
        override fun trim(severe: Boolean) = if (severe) evictAll() else trimToSize(maxSize() / 2)
    }.also { com.insula.gramtools.core.render.MemoryPressure.register(it) }
    /** Used only on [worker]: one reader per clip, kept open. */
    private val readers = HashMap<String, MediaMetadataRetriever>()
    private val worker = Dispatchers.IO.limitedParallelism(1)
    private class Want(val asset: Asset, val ms: Long, val side: Int, val key: String)
    /** The latest frame asked for, per clip (older asks are dropped: scrubbing only needs the newest). */
    private val wanted = ConcurrentHashMap<String, Want>()
    private val nearest = ConcurrentHashMap<String, Bitmap>()
    private val busy = AtomicBoolean(false)
    /** Files that couldn't be opened: not tried again on every frame. */
    private val unreadable = ConcurrentHashMap.newKeySet<String>()
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /** Frames from the players while the design plays. */
    @Volatile var playback: VideoFrames? = null

    override fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap? {
        playback?.frame(asset, sourceMs, minWidth, minHeight)?.let { return it }
        val side = frameSide(minWidth, minHeight)
        val key = "${asset.fileName}@${sourceMs / STEP_MS}@$side"
        cache.get(key)?.let { nearest[asset.fileName] = it; return it }
        if (asset.fileName in unreadable) return nearest[asset.fileName]
        wanted[asset.fileName] = Want(asset, (sourceMs / STEP_MS) * STEP_MS, side, key)
        pump()
        return nearest[asset.fileName]
    }

    /**
     * Reads a first frame of every clip in [slots] that hasn't shown one yet, in the background: if its
     * player is slow to start, that frame stands in for it rather than an empty box.
     */
    fun ready(slots: List<ClipSlot>) {
        for (s in slots) {
            val name = s.asset.fileName
            if (nearest[name] != null || name in unreadable) continue
            val ms = s.clip.trimStartMs / STEP_MS
            wanted.putIfAbsent(name, Want(s.asset, ms * STEP_MS, READY_SIDE, "$name@$ms@$READY_SIDE"))
        }
        if (wanted.isNotEmpty()) pump()
    }

    private fun pump() {
        if (!busy.compareAndSet(false, true)) return
        scope.launch(worker) {
            try {
                while (true) {
                    val entry = wanted.entries.firstOrNull() ?: break
                    wanted.remove(entry.key, entry.value)
                    val w = entry.value
                    if (cache.get(w.key) != null) continue
                    val reader = readers[w.asset.fileName] ?: runCatching { open(w.asset.fileName) }.getOrNull()?.also { readers[w.asset.fileName] = it }
                    if (reader == null) {
                        unreadable += w.asset.fileName
                        continue
                    }
                    val bmp = runCatching { reader.frameAt(w.asset, w.ms, w.side) }.getOrNull() ?: continue
                    cache.put(w.key, bmp)
                    nearest[w.asset.fileName] = bmp
                    _version.value++
                }
            } finally {
                busy.set(false)
                if (wanted.isNotEmpty()) pump()
            }
        }
    }

    /** A reader for [fileName]; one that can't open the file is let go at once. */
    private fun open(fileName: String): MediaMetadataRetriever {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(File(assetsDir, fileName).path)
        } catch (e: Exception) {
            runCatching { r.release() }
            throw e
        }
        return r
    }

    private val strips = ConcurrentHashMap<String, List<Bitmap>>()
    private val waves = ConcurrentHashMap<String, FloatArray>()
    private val stripsWanted = ConcurrentHashMap.newKeySet<String>()

    /**
     * [count] small frames spread evenly over [asset] (a picture strip for the timeline), or null
     * until they're read in the background ([version] changes when they're ready).
     */
    fun strip(asset: Asset, count: Int): List<Bitmap>? {
        val key = "${asset.fileName}#$count"
        strips[key]?.let { return it }
        if (stripsWanted.add(key)) {
            scope.launch(worker) {
                val frames = runCatching {
                    val r = readers[asset.fileName] ?: open(asset.fileName).also { readers[asset.fileName] = it }
                    (0 until count).mapNotNull { i -> r.frameAt(asset, asset.durationMs * (2 * i + 1) / (2 * count), STRIP_SIDE) }
                }.getOrNull()
                if (!frames.isNullOrEmpty()) {
                    strips[key] = frames
                    _version.value++
                }
            }
        }
        return null
    }

    /** A small picture of photo [asset] for the timeline, or null until it's read in the background ([version] changes then). */
    fun photo(asset: Asset): Bitmap? {
        val key = "photo:${asset.fileName}"
        strips[key]?.let { return it.firstOrNull() }
        if (stripsWanted.add(key)) {
            scope.launch(worker) {
                val sample = com.insula.gramtools.core.render.ImageDecoding.sampleSize(asset.width, asset.height, STRIP_SIDE, STRIP_SIDE)
                runCatching { com.insula.gramtools.core.render.ImageDecoding.decode(File(assetsDir, asset.fileName), sample) }.getOrNull()?.let {
                    strips[key] = listOf(it)
                    _version.value++
                }
            }
        }
        return null
    }

    /** A song's (or clip's) loudness over its length for a waveform, or null until it's read. */
    fun waveform(asset: Asset): FloatArray? {
        waves[asset.fileName]?.let { return it }
        if (stripsWanted.add("wave:${asset.fileName}")) {
            scope.launch(Dispatchers.IO) {
                val file = File(assetsDir, asset.fileName)
                (if (asset.type == com.insula.gramtools.core.model.AssetType.AUDIO) SongSounds.read(file)?.peaks else Waveforms.read(file))?.let {
                    waves[asset.fileName] = it
                    _version.value++
                }
            }
        }
        return null
    }

    /**
     * Lets go of the open clip readers (the editor closed). Runs in a scope of its own: the
     * editor's scope is already cancelled by then, and its readers would otherwise stay open.
     */
    fun release() {
        kotlinx.coroutines.CoroutineScope(worker).launch {
            readers.values.forEach { runCatching { it.release() } }
            readers.clear()
        }
    }

    private companion object {
        /** Frames are fetched at most every 33 ms of clip time (30 per second). */
        const val STEP_MS = 33L

        /** The longer side of the frames that stand in for a player, pixels: there can be one for every clip. */
        const val READY_SIDE = 540

        /** Strip frames' longer side, pixels. */
        const val STRIP_SIDE = 160
    }
}

/** Reads frames on the calling thread: for thumbnails and other background drawing. */
class SyncClipFrames(private val assetsDir: File) : VideoFrames {
    override fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(File(assetsDir, asset.fileName).path)
            r.frameAt(asset, sourceMs, frameSide(minWidth, minHeight))
        } finally {
            r.release()
        }
    }.getOrNull()
}

/**
 * Exact frames read straight from each clip's file, one reader kept open per clip until [close]:
 * slower than decoding in order, but it reads anything the phone's gallery can show (HDR, clips a
 * hardware decoder won't open while others are open). The export's backup for a clip its fast
 * decoder can't handle.
 */
class HeldClipFrames(private val assetsDir: File) : VideoFrames, AutoCloseable {
    private val readers = HashMap<String, MediaMetadataRetriever>()

    override fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap? = runCatching {
        val r = readers.getOrPut(asset.fileName) { MediaMetadataRetriever().apply { setDataSource(File(assetsDir, asset.fileName).path) } }
        r.frameAt(asset, sourceMs, frameSide(minWidth, minHeight))
    }.getOrNull()

    override fun close() {
        readers.values.forEach { runCatching { it.release() } }
        readers.clear()
    }
}
