package com.insula.gramtools.core.ui

import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * A new version of GramTools: what's in it, and Download, which hands [address] to the phone's browser.
 * Putting it on the phone stays with Android and the person. [onNoBrowser] when nothing could open it.
 */
@Composable
fun UpdateDialog(version: String, notes: String, address: String, bytes: Long, onDismiss: () -> Unit, onNoBrowser: () -> Unit = {}) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("GramTools $version is out") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (notes.isNotBlank()) Text(notes, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "It downloads in your browser. Open the file when it's done and choose Update. Your designs stay as they are.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                val open = Intent(Intent.ACTION_VIEW, Uri.parse(address)).addCategory(Intent.CATEGORY_BROWSABLE)
                if (runCatching { context.startActivity(open) }.isFailure) onNoBrowser()
            }) { Text(if (bytes > 0) "Download (${Formatter.formatShortFileSize(context, bytes)})" else "Download") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}
