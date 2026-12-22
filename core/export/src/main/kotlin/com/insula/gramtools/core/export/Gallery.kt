package com.insula.gramtools.core.export

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import java.io.IOException
import java.io.OutputStream

/** Where in the Gallery a file goes. */
enum class GalleryFolder(val label: String) {
    PICTURES("Pictures/GramTools"),
    MOVIES("Movies/GramTools"),
}

/**
 * Saves files to the phone's Gallery through MediaStore, which needs no permission on Android 10
 * and later. Each file stays hidden ("pending") until it's completely written, and a file that
 * fails half-way is removed, so the Gallery never shows a broken one.
 */
class Gallery(private val resolver: ContentResolver) {
    /** Android 10 or later: saving needs no permission. */
    @get:ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
    val canSave: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** Saves one file named [displayName] of type [mime] in [folder], written by [write]. */
    fun save(folder: GalleryFolder, displayName: String, mime: String, write: (OutputStream) -> Unit): Uri {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw IOException("Saving to the Gallery needs Android 10 or later")
        return saveQ(folder, displayName, mime, write)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveQ(folder: GalleryFolder, displayName: String, mime: String, write: (OutputStream) -> Unit): Uri {
        // By what the file is: a carousel's videos can sit in Pictures, beside its photos.
        val collection = if (mime.startsWith("video/")) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder.label)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("The Gallery didn't take the file")
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Couldn't open the new file")
            out.use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Throwable) {
            delete(uri)
            throw e
        }
    }

    /** Removes a file this app saved (a half-made one, or the rest of a set that failed). */
    fun delete(uri: Uri) {
        runCatching { resolver.delete(uri, null, null) }
    }
}
