package com.insula.gramtools.feature.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.storage.HomeSort
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.PopCard
import com.insula.gramtools.core.ui.PopChip
import com.insula.gramtools.core.ui.R as UiR

/** "Your designs", with search and sorting once there are [several]. [query] is null while the search field is closed. */
@Composable
internal fun DesignsHeader(query: String?, sort: HomeSort, several: Boolean, onQuery: (String?) -> Unit, onSort: (HomeSort) -> Unit, modifier: Modifier = Modifier) {
    var choosing by remember { mutableStateOf(false) }
    // The keyboard comes up when search is opened, not when Home comes back with it still open.
    var opened by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your designs", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f).padding(start = 4.dp))
            if (several || query != null) {
                if (query == null) GtIconButton(UiR.drawable.gt_search, "Search designs", { opened = true; onQuery("") })
                Box {
                    GtIconButton(UiR.drawable.gt_sort, "Sort designs", { choosing = true })
                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        HomeSort.entries.forEach { s ->
                            DropdownMenuItem(
                                text = { Text(s.label) },
                                leadingIcon = { if (s == sort) Icon(painterResource(UiR.drawable.gt_check), contentDescription = "Chosen") },
                                onClick = {
                                    choosing = false
                                    onSort(s)
                                },
                            )
                        }
                    }
                }
            }
        }
        if (query != null) {
            val focus = remember { FocusRequester() }
            val keyboard = LocalFocusManager.current
            LaunchedEffect(Unit) {
                if (opened) runCatching { focus.requestFocus() }
                opened = false
            }
            OutlinedTextField(
                query, onQuery, singleLine = true,
                placeholder = { Text("Name or format, like reel") },
                trailingIcon = { GtIconButton(UiR.drawable.gt_close, "Close search", { onQuery(null) }) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { keyboard.clearFocus() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        }
    }
}

/** Offers to back up when designs would be lost with the phone. */
@Composable
internal fun BackupCard(words: String, onBackUp: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    // One row, so it takes little room from the designs under it.
    PopCard(modifier, color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(words, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(end = 10.dp))
            TextButton(onClick = onBackUp) { Text("Back up") }
            GtIconButton(UiR.drawable.gt_close, "Later", onLater)
        }
    }
}

/** Says a newer GramTools is out. */
@Composable
internal fun UpdateCard(version: String, onSee: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    PopCard(modifier, color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("GramTools $version is out", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f).padding(end = 10.dp))
            TextButton(onClick = onSee) { Text("See what's new") }
            GtIconButton(UiR.drawable.gt_close, "Later", onLater)
        }
    }
}

/** The folders as pills, with how many designs are in each; under them, what can be done with the one that's [shown] (empty = all designs). */
@Composable
internal fun FolderRow(folders: List<Pair<String, Int>>, all: Int, shown: String, onPick: (String) -> Unit, onRename: () -> Unit, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(bottom = 4.dp, end = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PopChip("All ($all)", { onPick("") }, selected = shown.isEmpty())
            folders.forEach { (name, count) -> PopChip("$name ($count)", { onPick(name) }, selected = name == shown) }
        }
        if (shown.isNotEmpty()) Row {
            TextButton(onClick = onRename) { Text("Rename folder") }
            TextButton(onClick = onRemove) { Text("Remove folder") }
        }
    }
}

/** Where to put a design: one of [folders], a new one, or none. */
@Composable
internal fun FolderDialog(now: String, folders: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var typed by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to folder") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (folders.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (now.isNotEmpty()) PopChip("No folder", { onPick("") })
                    folders.forEach { f -> PopChip(f, { onPick(f) }, selected = f == now) }
                }
                OutlinedTextField(
                    typed, { typed = it.take(com.insula.gramtools.core.storage.HomeOrder.FOLDER_NAME) }, singleLine = true,
                    label = { Text("New folder") }, placeholder = { Text("Like Migraine series") }, modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = typed.isNotBlank(), onClick = { onPick(com.insula.gramtools.core.storage.HomeOrder.folderName(typed, folders)) }) { Text("Move") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
