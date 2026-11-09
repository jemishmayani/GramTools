package com.insula.gramtools.core.export

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.RequiresApi
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.render.VideoFrames
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Clip frames for video export: each clip is decoded once, moving forward with the export, instead
 * of being looked up frame by frame (which takes a tenth of a second each). Jumps back (a looping
 * clip starting again) seek to the nearest key frame and decode forward from there. Frames come
 * out upright, as graphics-chip bitmaps for the encoder's canvas. Android 10 and later.
 */
/** Clip frames that hold decoders open until closed. */
internal interface ClipSource : VideoFrames, AutoCloseable

@RequiresApi(29)
internal class ExportClipFrames(private val assetsDir: File) : ClipSource {
    private val decoders = HashMap<String, ClipDecoder>()
    private val broken = HashSet<String>()

    override fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap? {
        if (asset.fileName in broken) return null
        val decoder = decoders[asset.fileName] ?: runCatching { ClipDecoder(File(assetsDir, asset.fileName)) }
            .getOrNull()?.also { decoders[asset.fileName] = it }
        if (decoder == null) {
            broken += asset.fileName
            return null
        }
        return runCatching { decoder.frameAt(sourceMs) }.getOrElse {
            broken += asset.fileName
            decoders.remove(asset.fileName)?.close()
            null
        }
    }

    override fun close() {
        decoders.values.forEach { runCatching { it.close() } }
        decoders.clear()
    }
}

/** One clip's decoder, rendering chosen frames into an image queue the canvas can draw from. */
@RequiresApi(29)
private class ClipDecoder(file: File) : AutoCloseable {
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private val reader: ImageReader
    private val thread = HandlerThread("export-clip").apply { start() }
    private val arrived = Semaphore(0)
    private val held = ArrayDeque<Image>()
    private val info = MediaCodec.BufferInfo()
    private var inputDone = false
    private var outputDone = false
    /** A decoded frame later than the last moment asked for, kept for the next one. */
    private var pending: Pair<Int, Long>? = null
    private var shownPtsUs = -1L
    private var current: Bitmap? = null

    init {
        extractor.setDataSource(file.path)
        val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        var w = format.getInteger(MediaFormat.KEY_WIDTH)
        var h = format.getInteger(MediaFormat.KEY_HEIGHT)
        if (rotation % 180 != 0) w = h.also { h = w }
        // At most 1920 on the long side: plenty for a 1080-wide export, half the memory of 4K.
        val k = minOf(1f, MAX_SIDE / max(w, h).toFloat())
        reader = ImageReader.newInstance(
            even(w * k), even(h * k), PixelFormat.RGBA_8888, MAX_IMAGES,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
        )
        reader.setOnImageAvailableListener({ arrived.release() }, Handler(thread.looper))
        codec = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
        // The decoder turns sideways phone videos upright as it draws them.
        codec.configure(format, reader.surface, null, 0)
        codec.start()
    }

    private fun even(v: Float) = (v.roundToInt() / 2 * 2).coerceAtLeast(2)

    /** The frame showing at [ms] into the file: the last one starting at or before it. */
    fun frameAt(ms: Long): Bitmap? {
        val target = ms * 1000
        if (shownPtsUs >= 0 && target + BACK_US < shownPtsUs) seek(target)
        var candidate: Pair<Int, Long>? = null
        while (true) {
            val next = pending ?: nextOutput() ?: break
            pending = null
            if (next.second > target) {
                pending = next
                break
            }
            candidate?.let { codec.releaseOutputBuffer(it.first, false) }
            candidate = next
        }
        // Before the clip's first frame (or a gap): show the next one rather than nothing.
        if (candidate == null && current == null) candidate = pending.also { pending = null }
        candidate?.let { show(it) }
        return current
    }

    private fun show(frame: Pair<Int, Long>) {
        codec.releaseOutputBuffer(frame.first, true)
        shownPtsUs = frame.second
        if (!arrived.tryAcquire(WAIT_MS, TimeUnit.MILLISECONDS)) return
        val image = reader.acquireLatestImage() ?: return
        val buffer = image.hardwareBuffer
        val bmp = buffer?.let { Bitmap.wrapHardwareBuffer(it, ColorSpace.get(ColorSpace.Named.SRGB)) }
        buffer?.close()
        if (bmp == null) {
            image.close()
            return
        }
        current = bmp
        held.addLast(image)
        // The newest frames stay open while the graphics chip may still be drawing them.
        while (held.size > MAX_IMAGES - 2) held.removeFirst().close()
    }

    /** The next decoded frame (buffer index and time), or null at the end of the clip. */
    private fun nextOutput(): Pair<Int, Long>? {
        var tries = 0
        while (!outputDone && tries++ < MAX_TRIES) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(TIMEOUT_US)
                if (i >= 0) {
                    val buf = requireNotNull(codec.getInputBuffer(i))
                    val n = extractor.readSampleData(buf, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            if (o >= 0) {
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                if (info.size > 0) return o to info.presentationTimeUs
                codec.releaseOutputBuffer(o, false)
            }
        }
        return null
    }

    private fun seek(targetUs: Long) {
        codec.flush()
        pending = null
        extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        inputDone = false
        outputDone = false
        shownPtsUs = -1L
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        extractor.release()
        reader.setOnImageAvailableListener(null, null)
        held.forEach { runCatching { it.close() } }
        held.clear()
        current = null
        reader.close()
        thread.quitSafely()
    }

    companion object {
        private const val MAX_SIDE = 1920
        private const val MAX_IMAGES = 5
        private const val TIMEOUT_US = 5_000L
        /** About 2 s of trying before giving up on a stuck decoder. */
        private const val MAX_TRIES = 400
        private const val WAIT_MS = 500L
        /** A jump back further than this (a loop starting over) seeks instead of decoding on. */
        private const val BACK_US = 50_000L
    }
}
