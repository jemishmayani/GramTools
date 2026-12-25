package com.insula.gramtools.core.media

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** A song on the phone: where it is, and what it says about itself. */
data class PhoneSong(val uri: Uri, val title: String, val artist: String?, val lengthMs: Long)

/** The music kept on the phone, as the phone itself lists it. Only with the person's yes ([PERMISSION]). */
object PhoneSongs {
    val PERMISSION: String = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun allowed(context: Context): Boolean = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Every song of at least [SHORTEST_MS], newest first; ringtones and the like left out. Blocking. */
    fun read(context: Context): List<PhoneSong> = runCatching {
        val audio = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DISPLAY_NAME)
        context.contentResolver.query(
            audio, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= $SHORTEST_MS", null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { c ->
            buildList {
                while (c.moveToNext() && size < MOST) {
                    val file = c.getString(4)?.substringBeforeLast('.')
                    add(
                        PhoneSong(
                            ContentUris.withAppendedId(audio, c.getLong(0)),
                            c.getString(1)?.trim()?.takeIf { it.isNotEmpty() } ?: file ?: "Song",
                            c.getString(2)?.trim()?.takeIf { it.isNotEmpty() && it != MediaStore.UNKNOWN_STRING },
                            c.getLong(3),
                        ),
                    )
                }
            }
        }
    }.getOrNull().orEmpty()

    private const val SHORTEST_MS = 20_000L
    private const val MOST = 5_000
}
