package com.insula.gramtools.feature.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Handing finished files to other apps: content links to the private copies, read-only, in order. */
object Sharing {
    const val INSTAGRAM = "com.instagram.android"

    /** The app's one file provider (declared with the camera's in the editor). */
    private fun authority(context: Context) = "${context.packageName}.files"

    /** Whether Instagram is installed. */
    fun hasInstagram(context: Context): Boolean = context.packageManager.getLaunchIntentForPackage(INSTAGRAM) != null

    /**
     * A send of [files] (one, or several in order) of type [mime]; to [toPackage] when given,
     * otherwise through the share sheet.
     */
    fun intent(context: Context, files: List<File>, mime: String, toPackage: String?): Intent {
        val uris = files.map { FileProvider.getUriForFile(context, authority(context), it) }
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        send.type = mime
        // The clip carries the read grant for every file.
        send.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return if (toPackage != null) {
            send.setPackage(toPackage).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
