package com.insula.gramtools.core.media

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder

/**
 * A song's loudness over time, for drawing its waveform: [POINTS] values from 0 to 1, evenly
 * spread over the whole file (about 5 a second for a 3-minute song, enough to zoom in on). Loudness
 * is each moment's RMS in decibels against the loudest moment ([SongAnalysis.loudness]), so quiet
 * verses and loud choruses look different. Decodes the audio once; blocking (call in the background).
 */
object Waveforms {
    const val POINTS = 1000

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
            val sums = DoubleArray(POINTS)
            val counts = IntArray(POINTS)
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
                            // Every 8th sample is plenty for a picture of loudness.
                            var sum = 0.0
                            var k = 0
                            var n = 0
                            while (k < shorts.limit()) {
                                val v = shorts.get(k) / 32768.0
                                sum += v * v
                                n++
                                k += 8
                            }
                            sums[slot] += sum
                            counts[slot] += n
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            if (counts.all { it == 0 }) return null
            com.insula.gramtools.core.model.SongAnalysis.loudness(sums, counts)
        } finally {
            extractor.release()
        }
    }.getOrNull()

    private const val TIMEOUT_US = 10_000L
    /** Tries with no output after the input ran out (about 3 s) before giving up waiting for the end. */
    private const val MAX_IDLE = 300
}
