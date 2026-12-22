package com.insula.gramtools.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.PixelFormat
import android.hardware.HardwareBuffer
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AudioTrack
import com.insula.gramtools.core.model.CollageNode
import com.insula.gramtools.core.model.GroupNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Node
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.VideoClip
import com.insula.gramtools.core.render.VideoFrames
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/** A video layer and its time on screen ([startMs] until [endMs] on the design). */
data class ClipSlot(val layerId: String, val asset: Asset, val clip: VideoClip, val startMs: Long, val endMs: Long)

/** Every video layer in [design] (in groups and collages too) with its time on screen, transitions included. */
fun clipSlots(design: Project): List<ClipSlot> {
    val p = com.insula.gramtools.core.model.Transitions.shown(design)
    val len = p.timeline.durationMs
    val out = ArrayList<ClipSlot>()
    fun walk(n: Node) {
        when (n) {
            is ImageNode -> {
                val clip = n.video ?: return
                val asset = p.assets[n.assetId] ?: return
                val a = n.animation
                out += ClipSlot(n.id, asset, clip, a?.startMs ?: 0L, a?.endMs ?: len)
            }
            is GroupNode -> n.children.forEach(::walk)
            is CollageNode -> n.cells.forEach(::walk)
            else -> Unit
        }
    }
    p.layers.forEach(::walk)
    return out
}

/**
 * Plays a design's clips and music in step with the editor's playhead. The playhead is the clock:
 * [sync] is called every display frame and nudges each player back when it drifts. Each clip
 * decodes straight into graphics memory, and [frames] hands those frames to the renderer. Players
 * are made on the first play and kept until [release].
 */
class MediaPlayback(private val context: Context, private val assetsDir: File) {
    private val clips = java.util.concurrent.ConcurrentHashMap<String, ClipPlayer>()
    private var music: ExoPlayer? = null
    private var musicKey: String? = null

    /** Frames from the clip players (Android 10 and later); null on older phones, where exact frames are read instead. */
    val frames: VideoFrames? = if (android.os.Build.VERSION.SDK_INT >= 29) Frames() else null

    /** Nothing is heard while this is on (recording a voice), so the phone's own sound isn't recorded too. */
    var muted = false

    /** Brings every player in line with design moment [timeMs]; [playing] false pauses them all. */
    fun sync(p: Project, timeMs: Long, playing: Boolean) {
        val slots = slotsOf?.takeIf { it.first === p }?.second ?: clipSlots(p).also { slotsOf = p to it }
        val live = slots.map { it.layerId }.toSet()
        // Layers removed since: let their players go.
        clips.keys.filter { it !in live }.forEach { clips.remove(it)?.release() }
        var clipSound = false
        for (s in slots) {
            val player = clips.getOrPut(s.layerId) { ClipPlayer(s) }
            player.update(s)
            val onScreen = timeMs >= s.startMs && timeMs < s.endMs
            val target = s.clip.sourceAt(timeMs - s.startMs, s.asset.durationMs.coerceAtLeast(1L))
            player.expectedMs = target
            player.loudness = if (s.asset.hasAudio && !muted) s.clip.loudnessAt(timeMs - s.startMs, s.asset.durationMs.coerceAtLeast(1L), s.endMs - s.startMs) else 0f
            player.follow(onScreen && playing, target - s.clip.trimStartMs, s.clip, ended = !s.clip.loop && (timeMs - s.startMs) * s.clip.speed >= s.clip.usedMs(s.asset.durationMs))
            if (onScreen && playing && s.asset.hasAudio && !s.clip.silent) clipSound = true
        }
        if (syncVoice(p, timeMs, playing)) clipSound = true
        syncMusic(p, p.audio.firstOrNull(), timeMs, playing, clipSound)
    }

    /** The design's clips as they were worked out last (the same for every frame until it's edited). */
    private var slotsOf: Pair<Project, List<ClipSlot>>? = null

    /** Voice recordings' players, by recording. */
    private val voices = HashMap<String, Pair<String, ExoPlayer>>()

    /** Keeps the voice recordings in step; true while one is heard. */
    private fun syncVoice(p: Project, timeMs: Long, playing: Boolean): Boolean {
        voices.keys.filter { id -> p.voice.none { it.id == id } }.forEach { voices.remove(it)?.second?.release() }
        var heard = false
        for (v in p.voice) {
            val asset = p.assets[v.assetId] ?: continue
            val key = "${asset.fileName}:${v.trimStartMs}:${v.trimEndMs}"
            voices[v.id]?.let { (k, old) -> if (k != key) { old.release(); voices.remove(v.id) } }
            val (_, player) = voices.getOrPut(v.id) {
                key to ExoPlayer.Builder(context).build().apply {
                    setMediaItem(clipped(File(assetsDir, asset.fileName), v.trimStartMs, v.trimEndMs))
                    prepare()
                }
            }
            val loud = if (muted) 0f else v.loudnessAt(timeMs, asset.durationMs, clipSound = false)
            if (player.volume != loud) player.volume = loud
            val local = timeMs - v.startMs
            val inside = local >= 0L && local < v.playMs(asset.durationMs)
            if (playing && inside) {
                player.keepUp(local)
                if (!v.silent) heard = true
            } else if (player.isPlaying) player.pause()
        }
        return heard
    }

    private fun syncMusic(p: Project, track: AudioTrack?, timeMs: Long, playing: Boolean, clipSound: Boolean) {
        val asset = track?.let { p.assets[it.assetId] }
        val key = asset?.let { "${it.fileName}:${track.trimStartMs}:${track.trimEndMs}" }
        if (key != musicKey) {
            music?.release()
            music = null
            musicKey = key
            if (asset != null) {
                music = ExoPlayer.Builder(context).build().apply {
                    setMediaItem(clipped(File(assetsDir, asset.fileName), track.trimStartMs, track.trimEndMs))
                    prepare()
                }
            }
        }
        val m = music ?: return
        if (track == null || asset == null) return
        val loud = if (muted) 0f else track.loudnessAt(timeMs, asset.durationMs, clipSound)
        if (m.volume != loud) m.volume = loud
        val local = timeMs - track.startMs
        val inside = local >= 0L && local < track.playMs(asset.durationMs)
        if (!playing || !inside) {
            if (m.isPlaying) m.pause()
            return
        }
        m.keepUp(local)
    }

    /** Pauses everything (editing again). Players stay ready for the next play. */
    fun pause() {
        clips.values.forEach { it.pause() }
        voices.values.forEach { it.second.pause() }
        music?.pause()
    }

    /** Lets go of every player (the editor closed). */
    fun release() {
        clips.values.forEach { it.release() }
        clips.clear()
        voices.values.forEach { it.second.release() }
        voices.clear()
        slotsOf = null
        music?.release()
        music = null
        musicKey = null
    }

    private fun clipped(file: File, startMs: Long, endMs: Long?): MediaItem =
        MediaItem.Builder()
            .setUri(android.net.Uri.fromFile(file))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(startMs)
                    .apply { if (endMs != null) setEndPositionMs(endMs) }
                    .build(),
            )
            .build()

    /** One video layer's player: its sound, and (Android 10+) its frames decoded into graphics memory. */
    private inner class ClipPlayer(slot: ClipSlot) {
        private var key = ""
        private val player: ExoPlayer = ExoPlayer.Builder(context).build()
        private var output: ClipOutput? = null
        @Volatile var expectedMs = 0L
        /** How loud the clip is now: its volume and fades (only changes are sent, this is set every frame). */
        var loudness: Float
            get() = player.volume
            set(value) { if (player.volume != value) player.volume = value }
        val asset: Asset get() = current.asset
        private var current = slot

        init {
            update(slot)
        }

        val latest: Bitmap? get() = output?.latest

        fun update(s: ClipSlot) {
            current = s
            val k = "${s.asset.fileName}:${s.clip.trimStartMs}:${s.clip.trimEndMs}"
            if (k == key) {
                applySettings(s.clip)
                return
            }
            key = k
            player.setMediaItem(clipped(File(assetsDir, s.asset.fileName), s.clip.trimStartMs, s.clip.trimEndMs))
            if (android.os.Build.VERSION.SDK_INT >= 29 && output == null) {
                output = FrameOutput(s.asset).also { player.setVideoSurface(it.surface) }
            }
            player.prepare()
            applySettings(s.clip)
        }

        private fun applySettings(c: VideoClip) {
            // Only changes are sent: this runs every frame.
            val repeat = if (c.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            if (player.repeatMode != repeat) player.repeatMode = repeat
            if (player.playbackParameters.speed != c.speed) player.playbackParameters = PlaybackParameters(c.speed)
        }

        /** Plays from [positionMs] (within the trimmed clip) when [active], staying within [DRIFT_MS] of it. */
        fun follow(active: Boolean, positionMs: Long, clip: VideoClip, ended: Boolean) {
            if (!active || ended) {
                if (player.playWhenReady) player.pause()
                if (!active) return
            }
            val used = clip.usedMs(current.asset.durationMs.coerceAtLeast(1L))
            val pos = if (clip.loop) positionMs % used else positionMs.coerceAtMost(used - 1L)
            if (ended) {
                if (abs(player.currentPosition - pos) > DRIFT_MS) player.seekTo(pos)
                return
            }
            player.keepUp(pos, DRIFT_MS * max(1f, clip.speed))
        }

        fun pause() {
            player.pause()
        }

        fun release() {
            player.release()
            output?.release()
            output = null
        }
    }

    /**
     * Where a clip's frames land: an image queue in graphics memory. The newest frame is wrapped as a
     * bitmap without copying; the previous one stays open while it may still be on screen.
     */
    private interface ClipOutput {
        val latest: Bitmap?
        val surface: android.view.Surface
        fun release()
    }

    @androidx.annotation.RequiresApi(29)
    private class FrameOutput(asset: Asset) : ClipOutput {
        private val thread = HandlerThread("clip-frames").apply { start() }
        private val reader: ImageReader
        private val held = ArrayDeque<Image>()
        @Volatile override var latest: Bitmap? = null
        override val surface: android.view.Surface get() = reader.surface

        init {
            val (w, h) = frameSize(asset, 1080)
            reader = ImageReader.newInstance(
                w, h, PixelFormat.RGBA_8888, MAX_IMAGES,
                HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
            )
            reader.setOnImageAvailableListener({ r ->
                val image = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                val buffer = image.hardwareBuffer
                val bmp = buffer?.let { Bitmap.wrapHardwareBuffer(it, ColorSpace.get(ColorSpace.Named.SRGB)) }
                buffer?.close()
                if (bmp == null) {
                    image.close()
                    return@setOnImageAvailableListener
                }
                synchronized(held) {
                    if (released) {
                        image.close()
                        return@setOnImageAvailableListener
                    }
                    latest = bmp
                    held.addLast(image)
                    // Keep the newest two open (one may still be drawn); give older ones back to the queue.
                    while (held.size > 2) held.removeFirst().close()
                }
            }, Handler(thread.looper))
        }

        /** Set once released, so a frame arriving at that moment is given straight back. */
        private var released = false

        override fun release() {
            reader.setOnImageAvailableListener(null, null)
            synchronized(held) {
                released = true
                latest = null
                held.forEach { runCatching { it.close() } }
                held.clear()
            }
            reader.close()
            thread.quitSafely()
        }

        private companion object {
            const val MAX_IMAGES = 4
        }
    }

    /** Frames for the renderer while playing: the player of that clip whose moment is closest to the one asked for. */
    private inner class Frames : VideoFrames {
        override fun frame(asset: Asset, sourceMs: Long, minWidth: Int, minHeight: Int): Bitmap? =
            clips.values.filter { it.asset.fileName == asset.fileName && it.latest != null }
                .minByOrNull { abs(it.expectedMs - sourceMs) }?.latest
    }

    /**
     * Starts this player at [positionMs] if it isn't playing yet, and once it's running puts it back
     * when it drifts more than [drift] ms from where the playhead says it should be. (A player still
     * loading after a seek isn't sought again, or it would never start.)
     */
    private fun ExoPlayer.keepUp(positionMs: Long, drift: Float = DRIFT_MS.toFloat()) {
        // Not started yet, or it ran to its end (a song or clip that finished just before the design looped).
        if (!playWhenReady || playbackState == Player.STATE_ENDED) {
            seekTo(positionMs)
            play()
            return
        }
        if (playbackState == Player.STATE_READY && abs(currentPosition - positionMs) > drift) seekTo(positionMs)
    }

    private companion object {
        /** How far a player may drift from the playhead before it's put back (ms). */
        const val DRIFT_MS = 150L
    }
}
