package com.insula.gramtools.feature.settings

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.storage.AppSettings
import com.insula.gramtools.core.storage.BackupState
import com.insula.gramtools.core.storage.Backups
import com.insula.gramtools.core.ui.PopButton
import com.insula.gramtools.core.ui.PopCard
import com.insula.gramtools.core.ui.PopProgressBar
import java.time.LocalDate

/** "Last backed up 3 days ago", or that there's no backup yet. */
internal fun lastBackupText(at: Long?): String =
    if (at == null) "Not backed up yet. A lost phone would lose your designs."
    else if (System.currentTimeMillis() - at < DateUtils.MINUTE_IN_MILLIS) "Backed up just now"
    else "Last backed up " + DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
        .toString().replaceFirstChar { it.lowercase() }

/** Settings › Back up and restore: one file with everything, saved and picked through Android's own file picker. */
@Composable
internal fun BackupSection(backups: Backups, settings: AppSettings) {
    val state by backups.state.collectAsStateWithLifecycle()
    val last by settings.lastBackup.collectAsStateWithLifecycle(initialValue = null)
    // Phones without a file picker (rare) say so instead of closing the app.
    var noPicker by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri -> uri?.let(backups::backUp) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(backups::restore) }
    val working = state as? BackupState.Working
    // A result that's been seen isn't shown again on the next visit.
    DisposableEffect(Unit) { onDispose { backups.clear() } }

    fun pick(launch: () -> Unit) {
        backups.clear()
        noPicker = runCatching(launch).isFailure
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PopCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Back up", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Saves your designs with their photos, videos and songs, your templates, Brand Kits, fonts, looks and text styles as one file. " +
                        "Keep it off this phone, for example in Drive or on a computer.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(lastBackupText(last), style = MaterialTheme.typography.labelMedium)
                PopButton(
                    onClick = { pick { save.launch("GramTools backup ${LocalDate.now()}.zip") } },
                    enabled = working == null, modifier = Modifier.fillMaxWidth(),
                ) { Text("Back up everything") }
            }
        }
        PopCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Restore", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Adds everything in a backup to this phone. Nothing here is replaced or deleted.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    // Some file apps don't know a ZIP by its type, so any file can be picked; others are refused politely.
                    onClick = { pick { open.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) } },
                    enabled = working == null, modifier = Modifier.fillMaxWidth(),
                ) { Text("Restore from a backup") }
            }
        }
        if (working != null) {
            PopCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    val what = if (working.restoring) "Restoring" else "Backing up"
                    Text(
                        if (working.total > 0) "$what · ${(working.done + 1).coerceAtMost(working.total)} of ${working.total}" else "$what…",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    PopProgressBar(
                        if (working.total > 0) working.done / working.total.toFloat() else null,
                        Modifier.padding(vertical = 10.dp),
                    )
                    Text(
                        "The screen stays on. Keep GramTools open until it's done.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = backups::cancel) { Text("Cancel") }
                }
            }
        }
        val result = when (val s = state) {
            is BackupState.Finished -> s.message
            is BackupState.Failed -> s.message
            else -> if (noPicker) "This phone has no app for picking files." else null
        }
        if (result != null) {
            Text(
                result, style = MaterialTheme.typography.bodyMedium,
                color = if (state is BackupState.Finished) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}
