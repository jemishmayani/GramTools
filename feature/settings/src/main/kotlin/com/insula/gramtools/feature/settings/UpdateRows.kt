package com.insula.gramtools.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.storage.AppSettings
import com.insula.gramtools.core.storage.UpdateState
import com.insula.gramtools.core.storage.Updates
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.UpdateDialog
import com.insula.gramtools.core.ui.R as UiR
import kotlinx.coroutines.launch

/** "Check for updates", what the last look said, and the switch for looking once a day. */
@Composable
internal fun UpdateRows(updates: Updates, settings: AppSettings, onMessage: (String) -> Unit) {
    val state by updates.state.collectAsStateWithLifecycle()
    val daily by settings.checkUpdates.collectAsStateWithLifecycle(initialValue = true)
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf(false) }
    // A new version that was just found shows by itself; afterwards a tap on the row brings it back.
    LaunchedEffect(state) { if (state is UpdateState.Found) reading = true }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { updates.clear() } }
    val now = state
    SettingsRow(
        "Check for updates",
        when (now) {
            UpdateState.Idle -> "See if a newer GramTools is out"
            UpdateState.Checking -> "Checking\u2026"
            UpdateState.UpToDate -> "You have the newest version"
            is UpdateState.Found -> "${now.release.version} is out. Tap to see what's new"
            is UpdateState.Failed -> now.why
        },
        UiR.drawable.gt_arrow_downward, Pop.Mint,
        onClick = { if (now is UpdateState.Found) reading = true else updates.check() },
        chevron = now is UpdateState.Found,
    )
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .toggleable(value = daily, role = Role.Switch) { on -> scope.launch { settings.setCheckUpdates(on) } }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(UiR.drawable.gt_replay, Pop.Mint)
        Column(Modifier.weight(1f)) {
            Text("Check once a day", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Home tells you when there's a new version. Nothing about you or your designs is sent",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = daily, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
    }
    if (reading && now is UpdateState.Found) {
        val r = now.release
        UpdateDialog(r.version, r.notes, r.download, r.bytes, onDismiss = { reading = false }, onNoBrowser = { onMessage("No browser on this phone could open the download") })
    }
}
