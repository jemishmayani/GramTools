package com.insula.gramtools

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Photos and videos shared to GramTools from another app. They wait in [waiting] until Home has
 * asked where they should go; the screen chosen there gets them once, with [take].
 */
class SharedMedia(private val ownPackage: String) {
    private val _waiting = MutableStateFlow<List<Uri>>(emptyList())
    val waiting: StateFlow<List<Uri>> = _waiting.asStateFlow()
    private var chosen: List<Uri> = emptyList()

    /** Takes in what [intent] shares, if it's a share. */
    fun receive(intent: Intent?) {
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(streams(intent, several = false).firstOrNull())
            Intent.ACTION_SEND_MULTIPLE -> streams(intent, several = true)
            else -> return
        }
        // Only what the other app hands over itself: never a path into GramTools' own files.
        val usable = uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT && it.authority?.substringAfterLast('@')?.startsWith(ownPackage) != true }.distinct().take(MOST)
        if (usable.isNotEmpty()) _waiting.value = usable
    }

    /** They're going to the screen that opens next. */
    fun choose() {
        chosen = _waiting.value
        _waiting.value = emptyList()
    }

    /** What was chosen for this screen, once. */
    fun take(): List<Uri> = chosen.also { chosen = emptyList() }

    fun dismiss() {
        _waiting.value = emptyList()
    }

    private fun streams(intent: Intent, several: Boolean): List<Uri> = runCatching {
        if (several) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
        } else {
            val one = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            listOfNotNull(one)
        }
    }.getOrNull().orEmpty().filterNotNull()

    private companion object {
        /** A carousel's most slides. */
        const val MOST = 20
    }
}
