package com.insula.gramtools.core.export

import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaFormat
import android.view.Surface
import androidx.annotation.RequiresApi

/** A number the clip or its decoder gives for [key], or null where it doesn't say. */
internal fun MediaFormat.number(key: String): Int? =
    if (containsKey(key)) runCatching { getInteger(key) }.getOrNull()?.takeIf { it > 0 } else null

/**
 * A decoder for a clip's [format]: one that says it can do exactly this kind (10-bit, say), else the
 * phone's usual one. iPhones' Dolby Vision has an ordinary HLG picture inside, which phones without
 * Dolby Vision can still show; [format] is then changed to that.
 */
@RequiresApi(29)
internal fun clipDecoder(format: MediaFormat): MediaCodec {
    val name = runCatching { MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(format) }.getOrNull()
    name?.let { n -> runCatching { MediaCodec.createByCodecName(n) }.getOrNull()?.let { return it } }
    if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_DOLBY_VISION) {
        format.setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_HEVC)
        format.removeKey(MediaFormat.KEY_PROFILE)
        format.removeKey(MediaFormat.KEY_LEVEL)
    }
    return MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
}

/**
 * Sets this decoder up for [format], asking for an HDR clip in ordinary colours where the phone may
 * be able to (Android 13+). True when it agreed; a decoder that can't simply drops the question, and
 * then its pictures are still HDR ([HdrCurve.left]).
 */
internal fun MediaCodec.configureForSdr(format: MediaFormat, surface: Surface?): Boolean {
    if (android.os.Build.VERSION.SDK_INT >= 33) {
        val asked = MediaFormat(format).apply { setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO) }
        if (runCatching { configure(asked, surface, null, 0) }.isSuccess) {
            return runCatching { inputFormat.number(MediaFormat.KEY_COLOR_TRANSFER_REQUEST) }.getOrNull() == MediaFormat.COLOR_TRANSFER_SDR_VIDEO
        }
        reset()
    }
    configure(format, surface, null, 0)
    return false
}
