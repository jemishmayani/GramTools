package com.insula.gramtools.core.export

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.media.clipSlots
import com.insula.gramtools.core.model.Project
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer

/**
 * The design's sound for a video: each clip with sound on and the music, decoded, trimmed, sped
 * up or slowed down with the pitch kept, mixed as the preview plays them, and encoded as AAC.
 */
@OptIn(markerClass = [UnstableApi::class])
internal object ExportSound {
    private const val BITRATE = 128_000
    private const val CHUNK = 4096
    private const val TIMEOUT_US = 10_000L

    /**
     * The sound for [slide] of [project] (null when nothing in it makes a sound). [keepGoing]
     * false stops it early.
     */
    fun make(project: Project, slide: Int, assetsDir: File, keepGoing: () -> Boolean): EncodedAudio? {
        val total = SoundMix.frameAt(project.timeline.durationMs)
        if (total <= 0L) return null
        val slideRect = project.slideRect(slide)
        val clips = clipSlots(project)
            .filter { it.asset.hasAudio && !it.clip.muted && it.clip.volume > 0f }
            // Only clips on this slide (a carousel's other slides make their own videos).
            .filter { s -> project.slides.size == 1 || onSlide(project, s.layerId, slideRect) }
            .mapNotNull { s ->
                val clipMs = s.asset.durationMs.coerceAtLeast(1L)
                val window = (s.endMs - s.startMs).coerceAtLeast(0L)
                // A clip that doesn't loop plays once; one that loops needs one pass of its used part.
                val sourceMs = if (s.clip.loop) s.clip.usedMs(clipMs) else minOf(s.clip.usedMs(clipMs), (window * s.clip.speed).toLong())
                val pcm = decode(File(assetsDir, s.asset.fileName), s.clip.trimStartMs, s.clip.trimStartMs + sourceMs, s.clip.speed, keepGoing) ?: return@mapNotNull null
                MixClip(pcm, SoundMix.frameAt(s.startMs), SoundMix.frameAt(s.endMs), s.clip.loop, s.clip.volume.coerceIn(0f, 1f))
            }
        val track = project.audio.firstOrNull()
        val song = track?.let { project.assets[it.assetId] }
        val music = if (track != null && song != null) {
            val songMs = song.durationMs.coerceAtLeast(1L)
            val length = minOf(track.playMs(songMs), (project.timeline.durationMs - track.startMs).coerceAtLeast(0L))
            decode(File(assetsDir, song.fileName), track.trimStartMs, track.trimStartMs + length, 1f, keepGoing)?.let { pcm ->
                MixMusic(pcm, SoundMix.frameAt(track.startMs)) { t, clipSound -> track.loudnessAt(t, songMs, clipSound) }
            }
        } else {
            null
        }
        if (clips.isEmpty() && music == null) return null
        return encode(total, keepGoing) { from, count, out -> SoundMix.mix(clips, music, from, count, out) }
    }

    private fun onSlide(project: Project, layerId: String, slide: com.insula.gramtools.core.model.Rect): Boolean {
        val b = project.artboardBounds(layerId, 0L) ?: return false
        return b.right > slide.left && b.left < slide.right
    }

    /**
     * The audio of [file] from [fromMs] to [toMs] (ms into the file) as stereo 16-bit frames at
     * [SoundMix.RATE], played at [speed] with its pitch kept. Null when the file has no sound
     * GramTools can read.
     */
    fun decode(file: File, fromMs: Long, toMs: Long, speed: Float, keepGoing: () -> Boolean): ShortArray? = runCatching {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            extractor.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val codec = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
            val out = ShortCollector()
            var sonic: SonicAudioProcessor? = null
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var floatPcm = false
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var idle = 0
                while (keepGoing() && idle < MAX_IDLE) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(TIMEOUT_US)
                        if (i >= 0) {
                            val buf = requireNotNull(codec.getInputBuffer(i))
                            val n = extractor.readSampleData(buf, 0)
                            if (n < 0 || extractor.sampleTime > toMs * 1000) {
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
                        val f = codec.outputFormat
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        floatPcm = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        continue
                    }
                    if (o < 0) {
                        if (inputDone) idle++
                        continue
                    }
                    idle = 0
                    val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.size > 0) {
                        val buf = requireNotNull(codec.getOutputBuffer(o)).order(ByteOrder.nativeOrder())
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        // The decoder starts at the key frame before the trim: skip what's before it.
                        val stereo = stereo16(buf, channels, floatPcm, skipFrames(info.presentationTimeUs, fromMs, rate))
                        val p = sonic ?: makeSonic(rate, speed).also { sonic = it }
                        p.queueInput(stereo)
                        drain(p, out)
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (end) break
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
            sonic?.let { p ->
                p.queueEndOfStream()
                while (!p.isEnded) {
                    val before = out.size
                    drain(p, out)
                    if (out.size == before) break
                }
            }
            if (!keepGoing()) return null
            // Exactly the length asked for, at its speed.
            val wanted = (SoundMix.frameAt(((toMs - fromMs) / speed).toLong()) * 2).toInt()
            out.toArray(wanted)
        } finally {
            extractor.release()
        }
    }.getOrNull()

    private const val MAX_IDLE = 300

    private fun skipFrames(ptsUs: Long, fromMs: Long, rate: Int): Int =
        if (ptsUs >= fromMs * 1000) 0 else ((fromMs * 1000 - ptsUs) * rate / 1_000_000).toInt()

    // flush() starts the processor; newer Media3 versions prefer a variant taking stream details.
    @Suppress("DEPRECATION")
    private fun makeSonic(rate: Int, speed: Float): SonicAudioProcessor = SonicAudioProcessor().apply {
        setSpeed(speed)
        setPitch(1f)
        setOutputSampleRateHz(SoundMix.RATE)
        configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
        flush()
    }

    private fun drain(p: SonicAudioProcessor, out: ShortCollector) {
        val o = p.output.order(ByteOrder.nativeOrder())
        out.add(o.asShortBuffer())
    }

    /** Decoded audio as 16-bit stereo (mono doubled, extra channels dropped), [skip] frames left out at the start. */
    private fun stereo16(buf: ByteBuffer, channels: Int, float: Boolean, skip: Int): ByteBuffer {
        val ch = channels.coerceAtLeast(1)
        val frames = if (float) buf.remaining() / 4 / ch else buf.remaining() / 2 / ch
        val keep = (frames - skip).coerceAtLeast(0)
        val out = ByteBuffer.allocateDirect(keep * 4).order(ByteOrder.nativeOrder())
        val floats = if (float) buf.asFloatBuffer() else null
        val shorts = if (float) null else buf.asShortBuffer()
        for (f in skip until frames) {
            fun sample(c: Int): Short = if (floats != null) {
                (floats.get(f * ch + c).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            } else {
                requireNotNull(shorts).get(f * ch + c)
            }
            out.putShort(sample(0))
            out.putShort(sample(if (ch > 1) 1 else 0))
        }
        out.flip()
        return out
    }

    /**
     * The mixed sound encoded as AAC (44.1 kHz stereo, 128 kbit/s): [mix] fills each chunk of
     * [total] frames. The samples are kept in memory (about 1 MB a minute) to be woven into the file.
     */
    private fun encode(total: Long, keepGoing: () -> Boolean, mix: (Long, Int, ShortArray) -> Unit): EncodedAudio? {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SoundMix.RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK * 4)
        }
        val codec = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC) }
            .getOrElse { throw FriendlyException("This phone has no sound encoder GramTools can use. Turn Sound off and try again.") }
        val samples = ArrayList<Pair<ByteBuffer, MediaCodec.BufferInfo>>()
        var outFormat: MediaFormat? = null
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val chunk = ShortArray(CHUNK * 2)
            val info = MediaCodec.BufferInfo()
            var next = 0L
            var inputDone = false
            while (keepGoing()) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (i >= 0) {
                        val buf = requireNotNull(codec.getInputBuffer(i)).order(ByteOrder.nativeOrder())
                        if (next >= total) {
                            codec.queueInputBuffer(i, 0, 0, SoundMix.msAt(next) * 1000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val count = minOf(CHUNK.toLong(), total - next, (buf.capacity() / 4).toLong()).toInt()
                            mix(next, count, chunk)
                            buf.clear()
                            buf.asShortBuffer().put(chunk, 0, count * 2)
                            codec.queueInputBuffer(i, 0, count * 4, next * 1_000_000 / SoundMix.RATE, 0)
                            next += count
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, TIMEOUT_US)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    outFormat = codec.outputFormat
                } else if (o >= 0) {
                    val config = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                    if (!config && info.size > 0) {
                        val src = requireNotNull(codec.getOutputBuffer(o))
                        src.position(info.offset)
                        src.limit(info.offset + info.size)
                        val copy = ByteBuffer.allocate(info.size).put(src)
                        copy.flip()
                        val at = MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) }
                        samples += copy to at
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
        }
        if (!keepGoing()) return null
        return EncodedAudio(outFormat ?: return null, samples)
    }

    /** A growing list of 16-bit samples. */
    private class ShortCollector {
        private var data = ShortArray(1 shl 16)
        var size = 0
            private set

        fun add(src: ShortBuffer) {
            val n = src.remaining()
            if (size + n > data.size) data = data.copyOf(maxOf(data.size * 2, size + n))
            src.get(data, size, n)
            size += n
        }

        /** Exactly [length] samples: cut off, or padded with silence. */
        fun toArray(length: Int): ShortArray = data.copyOf(length.coerceAtLeast(0)).also { if (size < length) it.fill(0, size, length) }
    }
}
