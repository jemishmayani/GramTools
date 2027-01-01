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

/**
 * Every video layer in [design] (in groups and collages too) with its time on screen, transitions
 * included. Hidden ones aren't drawn, so they aren't played or heard either.
 */
fun clipSlots(design: Project): List<ClipSlot> {
    val p = com.insula.gramtools.core.model.Transitions.shown(design)
    val len = p.timeline.durationMs
    val out = ArrayList<ClipSlot>()
    fun walk(n: Node) {
        if (n.hidden) return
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
 * Which of [slots] should have their file open at [timeMs] of a design [lengthMs] long: those on
 * screen, then those that come up within [AHEAD_MS] (after the end it starts over), soonest first,
 * up to [MOST_OPEN] in all. A phone can open only so many videos at once: with every clip of a long
 * Reel open, the later ones showed nothing and made no sound. A design with no more than that has
 * them all open from the start, so nothing is opened while it plays.
 */
internal fun openAt(slots: List<ClipSlot>, timeMs: Long, lengthMs: Long): Set<String> {
    if (slots.size <= MOST_OPEN) return slots.mapTo(HashSet()) { it.layerId }
    val (on, off) = slots.partition { timeMs >= it.startMs && timeMs < it.endMs }
    fun wait(s: ClipSlot): Long = (s.startMs - timeMs).let { if (it >= 0L) it else it + lengthMs }
    val next = off.filter { wait(it) in 0L..AHEAD_MS }.sortedBy(::wait).take((MOST_OPEN - on.size).coerceAtLeast(0))
    return (on + next).mapTo(HashSet()) { it.layerId }
}

/** How long before it's on screen a clip's file is opened (ms). */
internal const val AHEAD_MS = 2_500L

/** The most clips open at once, but for more than this on screen together (a collage of videos). */
internal const val MOST_OPEN = 4

/**
 * Plays a design's clips and music in step with the editor's playhead. One player leads: the music,
 * else a voice recording, else a clip with sound. The playhead goes at that sound's pace ([step]) and
 * waits for it to be heard, so the sound plays on without a gap; the other players are put back
 * when they drift. [sync] is called every display frame. Each clip decodes straight into graphics
 * memory, and [frames] hands those frames to the renderer. Players are made as their clip comes up
 * and kept until [release], but only the clips around the playhead have their file open ([openAt]).
 */
class MediaPlayback(private val context: Context, private val assetsDir: File) {
    private val clips = java.util.concurrent.ConcurrentHashMap<String, ClipPlayer>()
    private var music: Follower? = null
    private var musicKey: String? = null

    /** The player whose sound the playhead follows, and where on the design that sound is. */
    private class Lead(val by: Follower, val designMs: () -> Long)
    private var lead: Lead? = null
    /** Where the playhead was at the last [sync]; null when nothing plays. */
    private var lastMs: Long? = null
    /** Waiting for the leading sound since (real time), or null: nothing moves until it's heard. */
    private var waitingSince: Long? = null

    /** Frames from the clip players (Android 10 and later); null on older phones, where exact frames are read instead. */
    val frames: VideoFrames? = if (android.os.Build.VERSION.SDK_INT >= 29) Frames() else null

    private val main = Handler(android.os.Looper.getMainLooper())

    /** Nothing is heard while this is on (recording a voice), so the phone's own sound isn't recorded too. */
    var muted = false

    /**
     * How far the playhead moves on in a display frame [frameMs] long: at the leading sound's pace,
     * and not at all while that sound is about to start.
     */
    fun step(frameMs: Long): Long {
        val l = lead ?: return frameMs
        val at = lastMs ?: return frameMs
        waitingSince?.let { since ->
            if (!l.by.heard && !l.by.broken && now() - since < MAX_WAIT_MS) return 0L
            waitingSince = null
        }
        if (!l.by.running) return frameMs
        return com.insula.gramtools.core.model.SoundClock.step(frameMs, at, l.designMs())
    }

    /** The sound that leads at [timeMs]: the music, else a recording, else a clip's own sound. Its player isn't made yet the first time. */
    private fun leader(p: Project, slots: List<ClipSlot>, timeMs: Long): String? {
        p.audio.firstOrNull()?.let { t ->
            val a = p.assets[t.assetId]
            if (a != null && timeMs >= t.startMs && timeMs - t.startMs < t.playMs(a.durationMs)) return MUSIC
        }
        p.voice.firstOrNull { v -> p.assets[v.assetId]?.let { timeMs >= v.startMs && timeMs - v.startMs < v.playMs(it.durationMs) } == true }?.let { return it.id }
        return slots.firstOrNull { s ->
            s.asset.hasAudio && !s.clip.silent && !s.clip.loop && timeMs >= s.startMs && timeMs < s.endMs &&
                (timeMs - s.startMs) * s.clip.speed < s.clip.usedMs(s.asset.durationMs.coerceAtLeast(1L))
        }?.layerId
    }

    /**
     * Brings every player in line with design moment [timeMs]; [playing] false pauses them all. Not
     * [paced], the playhead keeps its own time (while a voice is recorded) and every player follows it.
     */
    fun sync(p: Project, timeMs: Long, playing: Boolean, paced: Boolean = true) {
        val slots = slotsOf?.takeIf { it.first === p }?.second ?: clipSlots(p).also { slotsOf = p to it }
        val live = slots.map { it.layerId }.toSet()
        // Layers removed since: let their players go.
        clips.keys.filter { it !in live }.forEach { clips.remove(it)?.release() }
        // Files are closed before others are opened, so there's never one too many.
        val open = openAt(slots, timeMs, p.timeline.durationMs)
        clips.forEach { (id, player) -> if (id !in open) player.close() }
        val was = lastMs
        val fresh = was == null || com.insula.gramtools.core.model.SoundClock.jumped(was, timeMs)
        lastMs = timeMs.takeIf { playing }
        val first = if (playing && paced) leader(p, slots, timeMs) else null
        // From the start, or from another moment: nothing moves until the leading sound is heard.
        if (fresh) waitingSince = if (first != null) now() else null
        val held = waitingSince != null
        var leads: Lead? = null
        var clipSound = false
        for (s in slots) {
            if (s.layerId !in open) continue
            val player = clips.getOrPut(s.layerId) { ClipPlayer(s) }
            player.update(s)
            val onScreen = timeMs >= s.startMs && timeMs < s.endMs
            val target = s.clip.sourceAt(timeMs - s.startMs, s.asset.durationMs.coerceAtLeast(1L))
            player.expectedMs = target
            player.loudness = if (s.asset.hasAudio && !muted) s.clip.loudnessAt(timeMs - s.startMs, s.asset.durationMs.coerceAtLeast(1L), s.endMs - s.startMs) else 0f
            val isLead = s.layerId == first
            player.follow(
                onScreen && playing && (isLead || !held), target - s.clip.trimStartMs, s.clip,
                ended = !s.clip.loop && (timeMs - s.startMs) * s.clip.speed >= s.clip.usedMs(s.asset.durationMs), jumped = fresh, leads = isLead,
            )
            if (!onScreen && playing) player.standBy()
            if (isLead) leads = Lead(player.follower) { s.startMs + (player.follower.positionMs / s.clip.speed).toLong() }
            if (onScreen && playing && s.asset.hasAudio && !s.clip.silent) clipSound = true
        }
        if (syncVoice(p, timeMs, playing, first, held, fresh)) clipSound = true
        syncMusic(p, p.audio.firstOrNull(), timeMs, playing, clipSound, first == MUSIC, held, fresh)
        if (first == MUSIC) leads = p.audio.firstOrNull()?.let { t -> music?.let { m -> Lead(m) { t.startMs + m.positionMs } } }
        else p.voice.firstOrNull { it.id == first }?.let { v -> leads = voices[v.id]?.second?.let { f -> Lead(f) { v.startMs + f.positionMs } } }
        lead = leads
    }

    /** The design's clips as they were worked out last (the same for every frame until it's edited). */
    private var slotsOf: Pair<Project, List<ClipSlot>>? = null

    /** Voice recordings' players, by recording. */
    private val voices = HashMap<String, Pair<String, Follower>>()

    /** Keeps the voice recordings in step; true while one is heard. */
    private fun syncVoice(p: Project, timeMs: Long, playing: Boolean, first: String?, held: Boolean, fresh: Boolean): Boolean {
        voices.keys.filter { id -> p.voice.none { it.id == id } }.forEach { voices.remove(it)?.second?.player?.release() }
        var heard = false
        for (v in p.voice) {
            val asset = p.assets[v.assetId] ?: continue
            val key = "${asset.fileName}:${v.trimStartMs}:${v.trimEndMs}"
            voices[v.id]?.let { (k, old) -> if (k != key) { old.player.release(); voices.remove(v.id) } }
            val follower = voices.getOrPut(v.id) {
                key to Follower(ExoPlayer.Builder(context).build().apply {
                    setMediaItem(clipped(File(assetsDir, asset.fileName), v.trimStartMs, v.trimEndMs))
                    prepare()
                })
            }.second
            val player = follower.player
            val loud = if (muted) 0f else v.loudnessAt(timeMs, asset.durationMs, clipSound = false)
            if (player.volume != loud) player.volume = loud
            val local = timeMs - v.startMs
            val inside = local >= 0L && local < v.playMs(asset.durationMs)
            if (playing && inside && (v.id == first || !held)) {
                follower.keepUp(local, jumped = fresh, leads = v.id == first)
                if (!v.silent) heard = true
            } else if (player.playWhenReady) player.pause()
        }
        return heard
    }

    private fun syncMusic(p: Project, track: AudioTrack?, timeMs: Long, playing: Boolean, clipSound: Boolean, leads: Boolean, held: Boolean, fresh: Boolean) {
        val asset = track?.let { p.assets[it.assetId] }
        val key = asset?.let { "${it.fileName}:${track.trimStartMs}:${track.trimEndMs}" }
        if (key != musicKey) {
            music?.player?.release()
            music = null
            musicKey = key
            if (asset != null) {
                music = Follower(ExoPlayer.Builder(context).build().apply {
                    setMediaItem(clipped(File(assetsDir, asset.fileName), track.trimStartMs, track.trimEndMs))
                    prepare()
                })
            }
        }
        val follower = music ?: return
        val m = follower.player
        if (track == null || asset == null) return
        val loud = if (muted) 0f else track.loudnessAt(timeMs, asset.durationMs, clipSound)
        if (m.volume != loud) m.volume = loud
        val local = timeMs - track.startMs
        val inside = local >= 0L && local < track.playMs(asset.durationMs)
        if (!playing || !inside || (held && !leads)) {
            if (m.playWhenReady) m.pause()
            return
        }
        follower.keepUp(local, jumped = fresh, leads = leads)
    }

    /** Pauses everything (editing again). Players stay ready for the next play. */
    fun pause() {
        clips.values.forEach { it.pause() }
        voices.values.forEach { it.second.player.pause() }
        music?.player?.pause()
        letGo()
    }

    private fun letGo() {
        lead = null
        lastMs = null
        waitingSince = null
    }

    /** Lets go of every player (the editor closed). */
    fun release() {
        clips.values.forEach { it.release() }
        clips.clear()
        voices.values.forEach { it.second.player.release() }
        voices.clear()
        slotsOf = null
        letGo()
        music?.player?.release()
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
        val follower = Follower(player)
        private var output: ClipOutput? = null
        @Volatile var expectedMs = 0L
        /** How loud the clip is now: its volume and fades (only changes are sent, this is set every frame). */
        var loudness: Float
            get() = player.volume
            set(value) { if (player.volume != value) player.volume = value }
        val asset: Asset get() = current.asset
        private var current = slot
        private var open = false
        /** When a file that couldn't be played was tried again, and how many times since it was opened. */
        private var triedAt = 0L
        private var tries = 0

        init {
            update(slot)
        }

        val latest: Bitmap? get() = output?.latest

        fun update(s: ClipSlot) {
            current = s
            val k = "${s.asset.fileName}:${s.clip.trimStartMs}:${s.clip.trimEndMs}"
            if (k != key) {
                key = k
                player.setMediaItem(clipped(File(assetsDir, s.asset.fileName), s.clip.trimStartMs, s.clip.trimEndMs))
                if (open) player.prepare()
            }
            if (!open) {
                open = true
                tries = 0
                if (android.os.Build.VERSION.SDK_INT >= 29) output = FrameOutput(s.asset).also { player.setVideoSurface(it.surface) }
                player.prepare()
            } else if (follower.broken && tries < MAX_TRIES && now() - triedAt > RETRY_MS) {
                // The phone had too many videos open, or another app had the decoder: it may play now.
                tries++
                triedAt = now()
                player.prepare()
            }
            applySettings(s.clip)
        }

        /** Its clip isn't near: the file, its decoder and its pictures are let go. [update] opens it again. */
        fun close() {
            if (!open) return
            open = false
            player.pause()
            player.stop()
            // At its start for the next time it comes up.
            player.seekTo(0L)
            // The decoder lets go of its pictures in its own time: waiting for it here would be a stutter.
            output?.let { old -> main.postDelayed(old::release, LET_GO_MS) }
            output = null
        }

        private fun applySettings(c: VideoClip) {
            // Only changes are sent: this runs every frame.
            val repeat = if (c.loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            if (player.repeatMode != repeat) player.repeatMode = repeat
            if (player.playbackParameters.speed != c.speed) player.playbackParameters = PlaybackParameters(c.speed)
        }

        /** Not on screen yet (or on screen again after the design starts over): it waits at its start. */
        fun standBy() {
            if (player.playWhenReady) player.pause()
            if (abs(player.currentPosition) > AT_START_MS) player.seekTo(0L)
        }

        /** Plays from [positionMs] (within the trimmed clip) when [active], staying within [DRIFT_MS] of it. */
        fun follow(active: Boolean, positionMs: Long, clip: VideoClip, ended: Boolean, jumped: Boolean, leads: Boolean) {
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
            follower.keepUp(pos, DRIFT_MS * max(1f, clip.speed), jumped, leads, loopMs = used.takeIf { clip.loop })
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

    /** A player that's kept with the playhead, or leads it. */
    private class Follower(val player: ExoPlayer) {
        /** Where it was last sent, and when (real time). */
        private var sentTo = 0L
        private var sentAt = 0L
        /** How much later than asked it turned out to play: it's sent that much further on (wireless headphones, slow files). */
        private var late = 0L
        private var tries = 0

        val positionMs: Long get() = player.currentPosition

        /** Its file can't be played: it isn't worth waiting for. */
        val broken: Boolean get() = player.playerError != null

        /** Playing, not loading or at its end: where it is says something. */
        val running: Boolean get() = player.playbackState == Player.STATE_READY

        /** True once it has moved on from where it was sent: its sound has started. */
        val heard: Boolean get() = player.isPlaying && player.currentPosition > sentTo + 20L

        private fun send(ms: Long) {
            sentTo = ms.coerceAtLeast(0L)
            sentAt = now()
            player.seekTo(sentTo)
        }

        /**
         * Starts at [positionMs] if it isn't playing yet, or goes there when the playhead [jumped].
         * After that the one that [leads] is left alone: the playhead follows it. Another one is put
         * back when it's more than [drift] ms out, once it has had time to settle, and only a few
         * times: each time is a gap that's heard. The leading one is only sent on when the playhead is far off. [loopMs]: it plays over and over, this long.
         */
        fun keepUp(positionMs: Long, drift: Float = DRIFT_MS.toFloat(), jumped: Boolean, leads: Boolean, loopMs: Long? = null) {
            // It finished a moment before the playhead got there: starting it again would only be a blip.
            if (!jumped && player.playWhenReady && player.playbackState == Player.STATE_ENDED && loopMs == null && positionMs > player.duration - SETTLE_MS) return
            // Not started yet, or it ran to its end (a song or clip that finished just before the design looped).
            if (!player.playWhenReady || player.playbackState == Player.STATE_ENDED || jumped) {
                tries = 0
                // Opened ahead and waiting right there: it starts at once, with no seek to wait for.
                if (!jumped && !player.playWhenReady && player.playbackState == Player.STATE_READY && abs(positionMs + late - player.currentPosition) < AT_START_MS) {
                    sentTo = player.currentPosition
                    sentAt = now()
                    player.play()
                    return
                }
                send(if (leads) positionMs else positionMs + late)
                player.play()
                return
            }
            if (player.playbackState != Player.STATE_READY || now() - sentAt < SETTLE_MS) return
            var out = positionMs - player.currentPosition
            // Around the end of a clip that loops, the short way round.
            if (loopMs != null && abs(out) > loopMs / 2) out -= if (out > 0) loopMs else -loopMs
            val far = com.insula.gramtools.core.model.SoundClock.JUMP_MS
            if (leads && tries >= MAX_TRIES) return
            if (abs(out) <= if (leads) far.toFloat() else if (tries < MAX_TRIES) drift else maxOf(drift, far / 2f)) return
            tries++
            if (player.volume > 0f) corrections++
            if (!leads) late = (late + out).coerceIn(0L, far)
            send(if (leads) positionMs else positionMs + late)
        }
    }

    companion object {
        /** How far a player may drift from the playhead before it's put back (ms). */
        private const val DRIFT_MS = 150L
        /** How long a player gets to start before where it is says anything (ms). */
        private const val SETTLE_MS = 700L
        private const val MAX_TRIES = 3
        /** How long between tries to open a file that didn't play (ms). */
        private const val RETRY_MS = 600L
        /** How long after a clip's file is closed its pictures are let go (ms). */
        private const val LET_GO_MS = 500L
        /** A player this close to where it should start is there already (ms). */
        private const val AT_START_MS = 50L
        /** The longest the playhead waits for sound (ms): a big song file can take a moment to get to its part. */
        private const val MAX_WAIT_MS = 4_000L
        private const val MUSIC = "music"

        /** How many times sound being heard was put back in step, each a gap in it (the phone tours check it stays low). */
        @Volatile var corrections = 0
            private set

        private fun now() = android.os.SystemClock.elapsedRealtime()
    }
}
