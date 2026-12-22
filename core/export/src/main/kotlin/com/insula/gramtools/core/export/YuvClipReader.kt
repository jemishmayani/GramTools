package com.insula.gramtools.core.export

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File

/**
 * Reads a clip's frames in one pass, in order, as plain pixels: the decoder writes ordinary YUV
 * pictures to memory (no graphics chip, no display surface), and only the pixels the export needs
 * are turned into colour ([YuvScale]), at the size the clip is drawn. This works for clips the graphics-chip
 * path can't show (10-bit and HDR phone videos, or when the chip's video memory is busy).
 */
internal class YuvClipReader(file: File) : AutoCloseable {
    private val extractor = MediaExtractor()
    private val codec: MediaCodec
    private val trackFormat: MediaFormat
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
        trackFormat = extractor.getTrackFormat(track)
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
        // A clip trimmed to start late isn't decoded from its beginning.
        wanted.firstOrNull()?.takeIf { it > 0L }?.let { extractor.seekTo(it * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC) }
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

    /** Made with the first picture, when the decoder has said which colours it gives. */
    private var scale: YuvScale? = null

    /** [image] (YUV, 8- or 10-bit) as an upright [outW] × [outH] picture. */
    private fun convert(image: Image, outW: Int, outH: Int): Bitmap {
        val crop = image.cropRect
        val scaler = scale ?: YuvScale(outW, outH, rotation, colours()).also { scale = it }
        // 10-bit (P010) keeps each sample in two bytes, the top eight bits in the second.
        val high = if (image.format == FORMAT_P010) 1 else 0
        fun plane(i: Int): YuvPlane {
            val p = image.planes[i]
            // The two colour planes have half as many samples each way.
            val half = if (i == 0) 1 else 2
            return YuvPlane(
                p.buffer, p.rowStride, p.pixelStride, high,
                crop.left / half, crop.top / half, (crop.width() + half - 1) / half, (crop.height() + half - 1) / half,
            )
        }
        return Bitmap.createBitmap(scaler.convert(plane(0), plane(1), plane(2)), outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun colours(): YuvColours {
        val out = runCatching { codec.outputFormat }.getOrNull()
        fun number(key: String) = listOfNotNull(out, trackFormat).firstNotNullOfOrNull { f ->
            if (f.containsKey(key)) runCatching { f.getInteger(key) }.getOrNull()?.takeIf { it > 0 } else null
        }
        return YuvColours.of(number(MediaFormat.KEY_COLOR_STANDARD), number(MediaFormat.KEY_COLOR_RANGE), width, height)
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
