package com.insula.gramtools.core.media

import android.media.MediaMetadataRetriever
import java.io.File

/** What a video or audio file holds: length, upright picture size (0 for audio) and whether it has sound. */
data class ClipInfo(val durationMs: Long, val width: Int, val height: Int, val hasAudio: Boolean, val hasVideo: Boolean)

/** Reads a clip's facts without decoding it. Null when the file isn't a playable video or audio file. */
object ClipProbe {
    fun probe(file: File): ClipInfo? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            fun meta(key: Int) = r.extractMetadata(key)
            val duration = meta(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
            val hasVideo = meta(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            val hasAudio = meta(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            var w = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var h = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            // Phone videos are often stored sideways with a rotation flag: report the upright size.
            val rotation = meta(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation % 180 != 0) w = h.also { h = w }
            if (duration <= 0L || (!hasVideo && !hasAudio)) null else ClipInfo(duration, w, h, hasAudio, hasVideo)
        } finally {
            r.release()
        }
    }.getOrNull()
}
