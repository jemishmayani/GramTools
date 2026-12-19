package com.insula.gramtools.core.export

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import kotlin.math.roundToInt

/**
 * Reads a clip's frames in one pass, in order, as plain pixels: the decoder writes ordinary YUV
 * pictures to memory (no graphics chip, no display surface), and only the pixels the export needs
 * are turned into colour, at the size the clip is drawn. This works for clips the graphics-chip
 * path can't show (10-bit and HDR phone videos, or when the chip's video memory is busy).
 */
internal class YuvClipReader(file: File) : AutoCloseable {
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private val rotation: Int
    private val info = MediaCodec.BufferInfo()

    /** The clip's upright size. */
    val width: Int
    val height: Int

    init {
        extractor.setDataSource(file.path)
        val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
        extractor.selectTrack(track)
        val format = extractor.getTrackFormat(track)
        rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        val w = format.getInteger(MediaFormat.KEY_WIDTH)
        val h = format.getInteger(MediaFormat.KEY_HEIGHT)
        width = if (rotation % 180 != 0) h else w
        height = if (rotation % 180 != 0) w else h
        codec = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        // HDR clips in ordinary colours where the phone can (Android 13+); otherwise as they are.
        val sdr = android.os.Build.VERSION.SDK_INT >= 33 && runCatching {
            MediaFormat(format).apply { setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO) }
                .let { codec.configure(it, null, null, 0) }
        }.isSuccess
        if (!sdr) {
            if (android.os.Build.VERSION.SDK_INT >= 33) codec.reset()
            codec.configure(format, null, null, 0)
        }
        codec.start()
    }

    /**
     * For each of [times] (ms into the clip, any order), the frame showing then, [outW] × [outH]
     * pixels, handed to [emit] in time order. Stops early when [keepGoing] says so.
     */
    fun read(times: Collection<Long>, outW: Int, outH: Int, keepGoing: () -> Boolean, emit: (Long, Bitmap) -> Unit) {
        val wanted = times.sorted()
        var next = 0
        var heldIndex = -1
        var inputDone = false
        var idle = 0
        fun give(index: Int, upToUs: Long?) {
            // Every wanted moment before the next frame shows this one.
            var picture: Bitmap? = null
            while (next < wanted.size && (upToUs == null || wanted[next] * 1000L < upToUs)) {
                if (picture == null) picture = codec.getOutputImage(index)?.use { convert(it, outW, outH) } ?: return
                emit(wanted[next], picture)
                next++
            }
        }
        while (next < wanted.size && keepGoing()) {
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
            if (o < 0) {
                if (++idle > MAX_IDLE) break
                continue
            }
            idle = 0
            val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            if (info.size > 0) {
                if (heldIndex >= 0) {
                    give(heldIndex, info.presentationTimeUs)
                    codec.releaseOutputBuffer(heldIndex, false)
                }
                heldIndex = o
            } else {
                codec.releaseOutputBuffer(o, false)
            }
            if (end) break
        }
        // The last frame shows to the end of the clip.
        if (heldIndex >= 0) {
            if (keepGoing()) give(heldIndex, null)
            codec.releaseOutputBuffer(heldIndex, false)
        }
    }

    /** [image] (YUV, 8- or 10-bit) as an upright [outW] × [outH] picture, sampled straight to that size. */
    private fun convert(image: Image, outW: Int, outH: Int): Bitmap {
        val crop = image.cropRect
        val planes = image.planes
        val y = planes[0]
        val u = planes[1]
        val v = planes[2]
        // 10-bit (P010) keeps each sample in two bytes, the top eight bits in the second.
        val wide = image.format == FORMAT_P010
        val hi = if (wide) 1 else 0
        val yBuf = y.buffer
        val uBuf = u.buffer
        val vBuf = v.buffer
        val srcW = crop.width()
        val srcH = crop.height()
        val px = IntArray(outW * outH)
        // Where each output column and row falls in the decoder's (unrotated) picture, worked out
        // once: sideways clips swap which output axis picks the source column.
        val swap = rotation % 180 != 0
        val flipX = rotation == 180 || rotation == 270
        val flipY = rotation == 180 || rotation == 90
        fun at(i: Int, n: Int, flip: Boolean, size: Int): Int {
            val f = (i + 0.5f) / n
            return ((if (flip) 1f - f else f) * size).toInt().coerceIn(0, size - 1)
        }
        // For 90°: source x from the output row, source y from the output column (flipped).
        val colToSrc = IntArray(outW) { ox -> if (swap) at(ox, outW, rotation == 90, srcH) else at(ox, outW, flipX, srcW) }
        val rowToSrc = IntArray(outH) { oy -> if (swap) at(oy, outH, rotation == 270, srcW) else at(oy, outH, flipY, srcH) }
        for (oy in 0 until outH) {
            val r0 = rowToSrc[oy]
            for (ox in 0 until outW) {
                val c0 = colToSrc[ox]
                val sx = crop.left + if (swap) r0 else c0
                val sy = crop.top + if (swap) c0 else r0
                val yy = yBuf.get(sy * y.rowStride + sx * y.pixelStride + hi).toInt() and 0xFF
                val cx = sx / 2
                val cy = sy / 2
                val uu = (uBuf.get(cy * u.rowStride + cx * u.pixelStride + hi).toInt() and 0xFF) - 128
                val vv = (vBuf.get(cy * v.rowStride + cx * v.pixelStride + hi).toInt() and 0xFF) - 128
                // Video range, BT.601-style: what phone videos look like in the gallery, closely enough.
                val c = (yy - 16) * 1.164f
                val r = (c + 1.596f * vv).roundToInt().coerceIn(0, 255)
                val g = (c - 0.392f * uu - 0.813f * vv).roundToInt().coerceIn(0, 255)
                val b = (c + 2.017f * uu).roundToInt().coerceIn(0, 255)
                px[oy * outW + ox] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(px, outW, outH, Bitmap.Config.ARGB_8888)
    }

    override fun close() {
        runCatching { codec.stop() }
        runCatching { codec.release() }
        extractor.release()
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        /** ImageFormat.YCBCR_P010: named from Android 12, but decoders on older phones use the same number. */
        const val FORMAT_P010 = 0x36
        /** About 3 s without a picture: the decoder is stuck. */
        const val MAX_IDLE = 300
    }
}
