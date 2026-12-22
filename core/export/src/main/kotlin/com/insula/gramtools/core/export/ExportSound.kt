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
import java.io.RandomAccessFile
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
     * The sound for [slide] of [project] (null when nothing in it makes a sound). Decoded sound
     * waits in [workDir] rather than in memory, so long songs and clips don't fill the phone up.
     * Sound this phone can't read is left out and told to [onMissing]. [keepGoing] false stops it early.
     */
    fun make(project: Project, slide: Int, assetsDir: File, workDir: File, onMissing: (MissingSound) -> Unit, keepGoing: () -> Boolean): EncodedAudio? {
        val total = SoundMix.frameAt(project.timeline.durationMs)
        if (total <= 0L) return null
        val slideRect = project.slideRect(slide)
        val clips = clipSlots(project)
            .filter { it.asset.hasAudio && !it.clip.silent }
            // Only clips on this slide (a carousel's other slides make their own videos).
            .filter { s -> project.slides.size == 1 || onSlide(project, s.layerId, slideRect) }
            .mapNotNull { s ->
                val clipMs = s.asset.durationMs.coerceAtLeast(1L)
                val window = (s.endMs - s.startMs).coerceAtLeast(0L)
                // No more of the clip than plays while it's on screen (a little over, so rounding never repeats its start).
                val sourceMs = minOf(s.clip.usedMs(clipMs), (window * s.clip.speed).toLong() + SPARE_MS)
                val pcm = read(File(assetsDir, s.asset.fileName), s.clip.trimStartMs, s.clip.trimStartMs + sourceMs, s.clip.speed, workDir, keepGoing) {
                    onMissing(MissingSound.Clip(s.startMs))
                } ?: return@mapNotNull null
                MixClip(pcm, SoundMix.frameAt(s.startMs), SoundMix.frameAt(s.endMs), s.clip.loop) { local -> s.clip.loudnessAt(local, clipMs, window) }
            }
        // Recordings are heard on every slide, like the music, and it goes quieter under them as under clips.
        val voices = project.voice.filter { !it.silent && it.startMs < project.timeline.durationMs }.mapNotNull { v ->
            val asset = project.assets[v.assetId] ?: return@mapNotNull null
            val length = minOf(v.playMs(asset.durationMs), project.timeline.durationMs - v.startMs)
            val pcm = read(File(assetsDir, asset.fileName), v.trimStartMs, v.trimStartMs + length, 1f, workDir, keepGoing) {
                onMissing(MissingSound.Voice(v.startMs))
            } ?: return@mapNotNull null
            MixClip(pcm, SoundMix.frameAt(v.startMs), SoundMix.frameAt(v.startMs + length), loop = false) { local -> v.loudnessAt(v.startMs + local, asset.durationMs, clipSound = false) }
        }
        val track = project.audio.firstOrNull()?.takeIf { !it.silent }
        val song = track?.let { project.assets[it.assetId] }
        val music = if (track != null && song != null) {
            val songMs = song.durationMs.coerceAtLeast(1L)
            val length = minOf(track.playMs(songMs), (project.timeline.durationMs - track.startMs).coerceAtLeast(0L))
            read(File(assetsDir, song.fileName), track.trimStartMs, track.trimStartMs + length, 1f, workDir, keepGoing) { onMissing(MissingSound.Music) }?.let { pcm ->
                MixMusic(pcm, SoundMix.frameAt(track.startMs)) { t, clipSound -> track.loudnessAt(t, songMs, clipSound) }
            }
        } else {
            null
        }
        val heard = clips + voices
        if (heard.isEmpty() && music == null) return null
        return encode(total, keepGoing) { from, count, out -> SoundMix.mix(heard, music, from, count, out) }
    }

    private fun onSlide(project: Project, layerId: String, slide: com.insula.gramtools.core.model.Rect): Boolean {
        val b = project.artboardBounds(layerId, 0L) ?: return false
        return b.right > slide.left && b.left < slide.right
    }

    /** [decode], with sound that can't be read (or stops before its end) told to [onMissing]. A full phone still stops the export. */
    private fun read(file: File, fromMs: Long, toMs: Long, speed: Float, workDir: File, keepGoing: () -> Boolean, onMissing: () -> Unit): ShortBuffer? {
        if (toMs <= fromMs) return null
        val heard = try {
            decode(file, fromMs, toMs, speed, workDir, keepGoing)
        } catch (e: Exception) {
            if (isNoSpace(e)) throw e
            android.util.Log.w("GramTools", "Couldn't read the sound of ${file.name}", e)
            onMissing()
            return null
        }
        if (heard != null && !heard.complete) onMissing()
        return heard?.pcm
    }

    /** Decoded sound: [pcm] is stereo 16-bit at [SoundMix.RATE]; not [complete] when the decoder stopped before the end. */
    class Heard(val pcm: ShortBuffer, val complete: Boolean)

    /**
     * The audio of [file] from [fromMs] to [toMs] (ms into the file) as stereo 16-bit frames at
     * [SoundMix.RATE], played at [speed] with its pitch kept. Null when stopped early.
     *
     * @throws Exception when the file has no sound GramTools can read.
     */
    fun decode(file: File, fromMs: Long, toMs: Long, speed: Float, workDir: File, keepGoing: () -> Boolean): Heard? {
        val extractor = MediaExtractor()
        val out = PcmFile(File.createTempFile("sound", ".pcm", workDir))
        try {
            extractor.setDataSource(file.path)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw java.io.IOException("No sound track")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            extractor.seekTo(fromMs * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val codec = MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
            var ended = false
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
                        // Sound already at the video's rate and played at its own speed is used as it is:
                        // the processor isn't running then, and refuses to be given any.
                        if (rate == SoundMix.RATE && speed == 1f) out.add(stereo)
                        else {
                            val p = sonic ?: makeSonic(rate, speed).also { sonic = it }
                            p.queueInput(stereo)
                            drain(p, out)
                        }
                    }
                    codec.releaseOutputBuffer(o, false)
                    if (end) {
                        ended = true
                        break
                    }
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
            val wanted = SoundMix.frameAt(((toMs - fromMs) / speed).toLong()).coerceAtLeast(1L) * 2
            return Heard(out.finish(wanted), complete = ended || out.size >= wanted)
        } finally {
            out.close()
            extractor.release()
        }
    }

    /** A clip's sound is read this much past the time it's on screen (ms of clip). */
    private const val SPARE_MS = 100L

    private const val MAX_IDLE = 300

    private fun skipFrames(ptsUs: Long, fromMs: Long, rate: Int): Int =
        if (ptsUs >= fromMs * 1000) 0 else ((fromMs * 1000 - ptsUs) * rate / 1_000_000).toInt()

    // Flushing starts the processor. It has to be the flush that takes stream details: the plain one
    // only throws for this processor in the Media3 used now, which left every such sound out of the video.
    private fun makeSonic(rate: Int, speed: Float): SonicAudioProcessor = SonicAudioProcessor().apply {
        setSpeed(speed)
        setPitch(1f)
        setOutputSampleRateHz(SoundMix.RATE)
        configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
        flush(AudioProcessor.StreamMetadata.DEFAULT)
    }

    private fun drain(p: SonicAudioProcessor, out: PcmFile) = out.add(p.output)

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
     * [total] frames. The encoded samples are kept in memory (about 1 MB a minute) to be woven into the file.
     */
    private fun encode(total: Long, keepGoing: () -> Boolean, mix: (Long, Int, ShortArray) -> Unit): EncodedAudio? {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SoundMix.RATE, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK * 4)
        }
        val codec = runCatching { MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC) }
            .getOrElse { throw FriendlyException(NO_ENCODER) }
        val samples = ArrayList<Pair<ByteBuffer, MediaCodec.BufferInfo>>()
        var outFormat: MediaFormat? = null
        try {
            runCatching {
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
            }.onFailure { throw FriendlyException(NO_ENCODER) }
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
        return EncodedAudio(outFormat ?: throw FriendlyException(NO_ENCODER), samples)
    }

    private const val NO_ENCODER = "This phone couldn't make the video's sound. Turn Sound off and try again."

    /** Decoded sound written to [file] as it comes, then read back from there. The file goes with [close]. */
    private class PcmFile(private val file: File) : AutoCloseable {
        private val io = RandomAccessFile(file, "rw")

        /** 16-bit samples so far. */
        val size: Long get() = io.length() / 2L

        fun add(src: ByteBuffer) {
            while (src.hasRemaining()) io.channel.write(src)
        }

        /** Exactly [length] samples: cut off, or padded with silence. They stay readable after [close]. */
        fun finish(length: Long): ShortBuffer {
            io.setLength(length * 2L)
            return io.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0L, length * 2L).order(ByteOrder.nativeOrder()).asShortBuffer()
        }

        override fun close() {
            io.close()
            file.delete()
        }
    }
}

/** Sound the export had to leave out, because this phone couldn't read it. */
internal sealed interface MissingSound {
    /** The clip that comes on screen at [atMs]. */
    data class Clip(val atMs: Long) : MissingSound
    data object Music : MissingSound

    /** The voice recording that starts at [atMs]. */
    data class Voice(val atMs: Long) : MissingSound

    companion object {
        /** What's [missing] from the finished video, for people (null when nothing is). */
        fun words(missing: Collection<MissingSound>): String? {
            val clips = missing.filterIsInstance<Clip>().map { it.atMs }.distinct().sorted()
            val which = when (clips.size) {
                0 -> null
                1 -> "the clip that starts at ${clock(clips[0])}"
                in 2..3 -> "the clips that start at " + clips.dropLast(1).joinToString { clock(it) } + " and " + clock(clips.last())
                else -> "${clips.size} clips"
            }
            val parts = listOfNotNull(which, "the music".takeIf { Music in missing }, "a voice recording".takeIf { missing.any { it is Voice } })
            if (parts.isEmpty()) return null
            return "This phone couldn't read all the sound of ${if (parts.size > 2) parts.dropLast(1).joinToString() + " and " + parts.last() else parts.joinToString(" and ")}, so some of it is missing from the video."
        }

        private fun clock(ms: Long) = "%d:%02d".format(java.util.Locale.ROOT, ms / 60_000, ms / 1000 % 60)
    }
}
