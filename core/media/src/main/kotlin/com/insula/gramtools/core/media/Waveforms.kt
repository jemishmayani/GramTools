package com.insula.gramtools.core.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max

/**
 * A song's loudness over time, for drawing its waveform: [POINTS] values from 0 to 1, evenly
 * spread over the whole file. Decodes the audio once; blocking (call in the background).
 */
object Waveforms {
    const val POINTS = 400

    fun read(file: File): FloatArray? = runCatching {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else return null
            if (durationUs <= 0L) return null
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            val peaks = FloatArray(POINTS)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                // Some decoders never mark the end: stop once nothing has come out for a while.
                var idle = 0
                while (!outputDone && idle < MAX_IDLE) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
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
                    if (o < 0 && inputDone) idle++
                    if (o >= 0) {
                        idle = 0
                        if (info.size > 0) {
                            val out = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                            out.position(info.offset)
                            out.limit(info.offset + info.size)
                            val shorts = out.asShortBuffer()
                            val slot = ((info.presentationTimeUs.toDouble() / durationUs) * POINTS).toInt().coerceIn(0, POINTS - 1)
                            var peak = 0
                            // Every 8th sample is plenty for a picture of loudness.
                            var k = 0
                            while (k < shorts.limit()) {
                                peak = max(peak, abs(shorts.get(k).toInt()))
                                k += 8
                            }
                            peaks[slot] = max(peaks[slot], peak / 32768f)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            // Fill gaps between decoded chunks so the line has no holes.
            for (i in 1 until POINTS) if (peaks[i] == 0f) peaks[i] = peaks[i - 1] * 0.9f
            peaks
        } finally {
            extractor.release()
        }
    }.getOrNull()

    private const val TIMEOUT_US = 10_000L
    /** Tries with no output after the input ran out (about 3 s) before giving up waiting for the end. */
    private const val MAX_IDLE = 300
}
