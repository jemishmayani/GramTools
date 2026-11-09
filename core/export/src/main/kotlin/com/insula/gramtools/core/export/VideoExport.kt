package com.insula.gramtools.core.export

import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Video settings: Instagram's recommended Reel settings. Pure, so they're tested on their own. */
object VideoSettings {
    const val FPS = 30
    /** Bits per second for a 1080 × 1920 frame; other sizes scale with their area. */
    private const val FULL_BITRATE = 8_000_000
    private const val MIN_BITRATE = 2_000_000
    /** The longest side the phone's encoder is sure to take. */
    const val MAX_SIDE = 1920

    /** Encoded size for a slide of [width] × [height]: within [MAX_SIDE], even numbers (encoders need them). */
    fun size(width: Int, height: Int): Pair<Int, Int> {
        val k = min(1f, MAX_SIDE / max(width, height).toFloat())
        fun even(v: Float) = (v.roundToInt() / 2 * 2).coerceAtLeast(2)
        return even(width * k) to even(height * k)
    }

    fun bitrate(width: Int, height: Int): Int =
        (FULL_BITRATE.toLong() * width * height / (1080L * 1920L)).toInt().coerceAtLeast(MIN_BITRATE)

    /** Frames in a design [durationMs] long: one every 1/30 s, at least one. */
    fun frameCount(durationMs: Long): Int = max(1, ceil(durationMs * FPS / 1000.0).toInt())

    /** The design moment (ms) frame [n] shows. */
    fun frameTimeMs(n: Int): Long = n * 1000L / FPS

    /** Frame [n]'s presentation time in the file (µs). */
    fun frameTimeUs(n: Int): Long = n * 1_000_000L / FPS
}

/** Encoded sound ready to go into the file: its format and its samples, in order. */
class EncodedAudio(val format: MediaFormat, val samples: List<Pair<ByteBuffer, MediaCodec.BufferInfo>>)

/**
 * Writes an MP4: [frameCount] frames, each drawn by [draw] straight onto the H.264 encoder's input
 * with the graphics chip, plus [audio] when given. Frames are timed by their number (1/30 s
 * apart) whatever time drawing takes. [onFrame] reports progress; [keepGoing] false stops it, and
 * the half-made file is deleted.
 */
internal class Mp4Writer(
    private val file: File,
    private val width: Int,
    private val height: Int,
    private val audio: EncodedAudio?,
) {
    @Volatile private var failure: Throwable? = null
    /** Set by the drain thread once the file has its tracks; read when closing. */
    @Volatile private var started = false

    fun write(frameCount: Int, draw: (Canvas, Int) -> Unit, onFrame: (Int) -> Unit, keepGoing: () -> Boolean) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, VideoSettings.bitrate(width, height))
            setInteger(MediaFormat.KEY_FRAME_RATE, VideoSettings.FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // Frames must come out in the order they go in (they're timed by their number).
            setInteger("max-bframes", 0)
        }
        val codec = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC) }
            .getOrElse { throw IOException("This phone has no video encoder GramTools can use") }
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var drain: Thread? = null
        var finished = false
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val surface = codec.createInputSurface()
            codec.start()
            drain = Thread({ drainLoop(codec, muxer) }, "export-mux").apply { start() }
            try {
                for (n in 0 until frameCount) {
                    if (!keepGoing()) return
                    failure?.let { throw it }
                    val canvas = surface.lockHardwareCanvas()
                    try {
                        draw(canvas, n)
                    } finally {
                        surface.unlockCanvasAndPost(canvas)
                    }
                    onFrame(n + 1)
                }
                codec.signalEndOfInputStream()
                drain.join(EOS_WAIT_MS)
                if (drain.isAlive) throw IOException("The phone's video encoder stopped responding")
                drain = null
                failure?.let { throw it }
                finished = true
            } finally {
                surface.release()
            }
        } finally {
            if (drain != null) {
                // Stopping early: let the drain thread see the end, then wait for it.
                runCatching { codec.signalEndOfInputStream() }
                drain.join(STOP_WAIT_MS)
            }
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { if (started) muxer.stop() }
            runCatching { muxer.release() }
            if (!finished) file.delete()
        }
    }

    /** Moves encoded frames into the file, the sound woven in by time, until the encoder ends. */
    private fun drainLoop(codec: MediaCodec, muxer: MediaMuxer) {
        try {
            val info = MediaCodec.BufferInfo()
            var videoTrack = -1
            var audioTrack = -1
            var frame = 0
            var nextAudio = 0
            val samples = audio?.samples.orEmpty()
            while (true) {
                val o = codec.dequeueOutputBuffer(info, DRAIN_TIMEOUT_US)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        videoTrack = muxer.addTrack(codec.outputFormat)
                        if (audio != null) audioTrack = muxer.addTrack(audio.format)
                        muxer.start()
                        started = true
                    }
                    o >= 0 -> {
                        val buf = requireNotNull(codec.getOutputBuffer(o))
                        val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!config && info.size > 0 && started) {
                            info.presentationTimeUs = VideoSettings.frameTimeUs(frame++)
                            // Sound up to this frame goes in first, so the file is evenly woven.
                            while (audioTrack >= 0 && nextAudio < samples.size && samples[nextAudio].second.presentationTimeUs <= info.presentationTimeUs) {
                                val (data, at) = samples[nextAudio++]
                                muxer.writeSampleData(audioTrack, data.duplicate(), at)
                            }
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            muxer.writeSampleData(videoTrack, buf, info)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            // Sound running past the last frame.
            while (audioTrack >= 0 && nextAudio < samples.size) {
                val (data, at) = samples[nextAudio++]
                muxer.writeSampleData(audioTrack, data.duplicate(), at)
            }
        } catch (e: Throwable) {
            failure = e
        }
    }

    companion object {
        private const val DRAIN_TIMEOUT_US = 10_000L
        private const val STOP_WAIT_MS = 3_000L
        /** How long the encoder may take to finish after the last frame. */
        private const val EOS_WAIT_MS = 15_000L
    }
}
