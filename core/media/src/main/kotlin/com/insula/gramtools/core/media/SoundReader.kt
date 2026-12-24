package com.insula.gramtools.core.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import java.nio.ShortBuffer

/** Decodes a file's sound from start to end, a piece at a time. Blocking: call it in the background. */
internal object SoundReader {
    /** One decoded piece: its 16-bit [samples], channels side by side. */
    class Piece(val samples: ShortBuffer, val startUs: Long, val channels: Int, val rate: Int)

    /** Gives [each] every piece, with the file's length in microseconds. False when it has no sound that can be read. */
    fun read(file: File, each: (Piece, Long) -> Unit): Boolean {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return false
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else return false
            if (durationUs <= 0L) return false
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            var rate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44_100
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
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
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (o < 0 && inputDone) idle++
                    if (o >= 0) {
                        idle = 0
                        if (info.size > 0) {
                            val out = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                            out.position(info.offset)
                            out.limit(info.offset + info.size)
                            each(Piece(out.asShortBuffer(), info.presentationTimeUs, channels.coerceAtLeast(1), rate.coerceAtLeast(1)), durationUs)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            return true
        } finally {
            extractor.release()
        }
    }

    private const val TIMEOUT_US = 10_000L

    /** Tries with no output after the input ran out (about 3 s) before giving up waiting for the end. */
    private const val MAX_IDLE = 300
}
