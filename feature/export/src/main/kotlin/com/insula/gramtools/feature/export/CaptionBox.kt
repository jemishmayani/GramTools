package com.insula.gramtools.feature.export

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** The most characters Instagram takes in a caption. */
internal const val CAPTION_LIMIT = 2_200

private val hashtag = Regex("#[\\p{L}\\p{N}\\p{M}_]+")

/** "312 of 2,200 characters, 4 hashtags": what's left to write, for Instagram. */
internal fun captionCount(text: String): String {
    // Counted as Instagram does: an emoji is one character, not two.
    val length = text.codePointCount(0, text.length)
    val tags = hashtag.findAll(text).count()
    return String.format(java.util.Locale.ROOT, "%,d of %,d characters", length, CAPTION_LIMIT) +
        if (tags == 0) "" else if (tags == 1) ", 1 hashtag" else ", $tags hashtags"
}

/**
 * The design's caption and hashtags: typed here, kept with the design ([onChange], a moment after
 * typing stops and when the sheet closes), and copied in one tap to paste into Instagram.
 */
@Composable
internal fun CaptionBox(saved: String, onChange: (String) -> Unit) {
    val context = LocalContext.current
    var text by rememberSaveable { mutableStateOf(saved) }
    var copied by remember { mutableStateOf(false) }
    var kept by remember { mutableStateOf(saved) }
    val change by rememberUpdatedState(onChange)
    fun keep() {
        if (text != kept) {
            kept = text
            change(text)
        }
    }
    LaunchedEffect(text) {
        delay(800)
        keep()
    }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000)
            copied = false
        }
    }
    DisposableEffect(Unit) { onDispose { keep() } }
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        OutlinedTextField(
            value = text, onValueChange = { text = it },
            label = { Text("Caption and hashtags") },
            placeholder = { Text("Kept with this design, ready to paste") },
            isError = text.codePointCount(0, text.length) > CAPTION_LIMIT,
            minLines = 1, maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
        )
        if (text.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    captionCount(text), style = MaterialTheme.typography.bodySmall,
                    color = if (text.codePointCount(0, text.length) > CAPTION_LIMIT) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    keep()
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Caption", text))
                    copied = true
                }) { Text(if (copied) "Copied" else "Copy caption") }
            }
        }
    }
}
