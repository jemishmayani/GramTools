package com.insula.gramtools.core.export

import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** How sharp the video is: the shorter side, 1080 (Instagram's size) or 720 (smaller files). */
enum class VideoResolution(val shortSide: Int, val label: String) {
    FULL(1080, "1080p"),
    HD(720, "720p"),
}

/** How many bits each second gets: High is Instagram's recommendation, Standard about half the size. */
enum class VideoQuality(val factor: Float, val label: String) {
    HIGH(1f, "High"),
    STANDARD(0.5f, "Standard"),
}

/** The choices for a video, defaulting to Instagram's recommended Reel settings. */
data class VideoOptions(
    val resolution: VideoResolution = VideoResolution.FULL,
    val fps: Int = VideoSettings.FPS,
    val quality: VideoQuality = VideoQuality.HIGH,
) {
    init {
        require(fps in VideoSettings.FRAME_RATES) { "Frame rate must be one of ${VideoSettings.FRAME_RATES}" }
    }
}

/** Video settings. Pure, so they're tested on their own. */
object VideoSettings {
    const val FPS = 30
    val FRAME_RATES = listOf(30, 60)
    /** Bits per second for a 1080 × 1920 frame at 30 fps, High; other choices scale from it. */
    private const val FULL_BITRATE = 8_000_000
    private const val MIN_BITRATE = 2_000_000
    /** Sixty frames a second needs about half as much again to look as good. */
    private const val SIXTY_FPS_FACTOR = 1.5f
    private const val AUDIO_BITRATE = 128_000
    /** What the MP4 container adds around the video and sound. */
    private const val CONTAINER = 1.02
    /** The longest side the phone's encoder is sure to take. */
    const val MAX_SIDE = 1920

    /**
     * Encoded size for a slide of [width] × [height]: its shorter side at most [resolution]'s, the
     * longer within [MAX_SIDE], even numbers (encoders need them).
     */
    fun size(width: Int, height: Int, resolution: VideoResolution = VideoResolution.FULL): Pair<Int, Int> {
        val k = minOf(1f, resolution.shortSide / min(width, height).toFloat(), MAX_SIDE / max(width, height).toFloat())
        fun even(v: Float) = (v.roundToInt() / 2 * 2).coerceAtLeast(2)
        return even(width * k) to even(height * k)
    }

    fun bitrate(width: Int, height: Int, fps: Int = FPS, quality: VideoQuality = VideoQuality.HIGH): Int {
        val area = FULL_BITRATE.toDouble() * width * height / (1080.0 * 1920.0)
        val rate = area * (if (fps > FPS) SIXTY_FPS_FACTOR else 1f) * quality.factor
        return rate.toInt().coerceAtLeast((MIN_BITRATE * quality.factor).toInt())
    }

    /** About how big the MP4 of a [durationMs]-long design will be, in bytes. */
    fun estimatedBytes(durationMs: Long, width: Int, height: Int, options: VideoOptions, sound: Boolean): Long {
        val bits = bitrate(width, height, options.fps, options.quality).toLong() + if (sound) AUDIO_BITRATE else 0
        return (bits * durationMs / 8_000.0 * CONTAINER).toLong()
    }

    /** Frames in a design [durationMs] long at [fps], at least one. */
    fun frameCount(durationMs: Long, fps: Int = FPS): Int = max(1, ceil(durationMs * fps / 1000.0).toInt())

    /** The design moment (ms) frame [n] shows. */
    fun frameTimeMs(n: Int, fps: Int = FPS): Long = n * 1000L / fps

    /** Frame [n]'s presentation time in the file (µs). */
    fun frameTimeUs(n: Int, fps: Int = FPS): Long = n * 1_000_000L / fps
}

/** Encoded sound ready to go into the file: its format and its samples, in order. */
class EncodedAudio(val format: MediaFormat, val samples: List<Pair<ByteBuffer, MediaCodec.BufferInfo>>)

/**
 * Writes an MP4: [frameCount] frames, each drawn by [draw] straight onto the H.264 encoder's input
 * with the graphics chip, plus [audio] when given. Frames are timed by their number (1/fps s
 * apart) whatever time drawing takes. [onFrame] reports progress; [keepGoing] false stops it, and
 * the half-made file is deleted.
 */
internal class Mp4Writer(
    private val file: File,
    private val width: Int,
    private val height: Int,
    private val audio: EncodedAudio?,
    private val options: VideoOptions = VideoOptions(),
) {
    @Volatile private var failure: Throwable? = null
    /** Set by the drain thread once the file has its tracks; read when closing. */
    @Volatile private var started = false

    fun write(frameCount: Int, draw: (Canvas, Int) -> Unit, onFrame: (Int) -> Unit, keepGoing: () -> Boolean) {
        val format = format(width, height, options)
        val codec = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC) }
            .getOrElse { throw FriendlyException("This phone has no video encoder GramTools can use. Try exporting a photo instead.") }
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var drain: Thread? = null
        var finished = false
        try {
            val surface = try {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.createInputSurface().also { codec.start() }
            } catch (_: RuntimeException) {
                throw FriendlyException("This phone's video encoder can't make a $width × $height video. Close other apps that use video, or try 720p.")
            }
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
                if (drain.isAlive) throw FriendlyException("The phone's video encoder stopped responding. Restart GramTools and try again, or try 720p.")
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
                            info.presentationTimeUs = VideoSettings.frameTimeUs(frame++, options.fps)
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
        private fun format(width: Int, height: Int, options: VideoOptions) = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, VideoSettings.bitrate(width, height, options.fps, options.quality))
            setInteger(MediaFormat.KEY_FRAME_RATE, options.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            // Frames must come out in the order they go in (they're timed by their number).
            setInteger("max-bframes", 0)
        }

        /** Whether this phone's encoder starts at this size and frame rate (tried for real, then let go). */
        fun takes(width: Int, height: Int, options: VideoOptions): Boolean {
            val codec = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC) }.getOrNull() ?: return true
            return try {
                codec.configure(format(width, height, options), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.createInputSurface().release()
                true
            } catch (_: RuntimeException) {
                false
            } finally {
                codec.release()
            }
        }

        private const val DRAIN_TIMEOUT_US = 10_000L
        private const val STOP_WAIT_MS = 3_000L
        /** How long the encoder may take to finish after the last frame. */
        private const val EOS_WAIT_MS = 15_000L
    }
}
