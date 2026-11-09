package com.insula.gramtools.core.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/**
 * Plays one part of a song, over and over, while a part is being picked. Use it from the main
 * thread and [release] it when done.
 */
class SongPreview(context: Context, private val file: File) {
    private val player = ExoPlayer.Builder(context.applicationContext).build().apply { repeatMode = Player.REPEAT_MODE_ONE }
    private var fromMs = 0L
    private var toMs = 0L

    /** Plays [fromMs]..[toMs] of the song, looping. */
    fun play(fromMs: Long, toMs: Long) {
        if (player.isPlaying && fromMs == this.fromMs && toMs == this.toMs) return
        this.fromMs = fromMs
        this.toMs = toMs
        val item = MediaItem.Builder()
            .setUri(Uri.fromFile(file))
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(fromMs).setEndPositionMs(toMs).build())
            .build()
        player.setMediaItem(item)
        player.prepare()
        player.play()
    }

    fun stop() {
        player.stop()
    }

    /** Where it's playing, in song time; null when stopped. */
    fun positionMs(): Long? = if (player.playWhenReady && player.playbackState != Player.STATE_IDLE) (fromMs + player.currentPosition).coerceAtMost(toMs) else null

    fun release() {
        player.release()
    }
}
