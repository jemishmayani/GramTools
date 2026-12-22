package com.insula.gramtools.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.PopButton
import com.insula.gramtools.core.ui.PopCard
import com.insula.gramtools.core.ui.R as UiR

/** "Your designs", with search and sorting once there are [several]. [query] is null while the search field is closed. */
@Composable
internal fun DesignsHeader(query: String?, sort: HomeSort, several: Boolean, onQuery: (String?) -> Unit, onSort: (HomeSort) -> Unit, modifier: Modifier = Modifier) {
    var choosing by remember { mutableStateOf(false) }
    // The keyboard comes up when search is opened, not when Home comes back with it still open.
    var opened by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your designs", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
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
    PopCard(modifier, color = Pop.Sky) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(words, style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PopButton(onBackUp) { Text("Back up") }
                TextButton(onClick = onLater) { Text("Later", color = Pop.Ink) }
            }
        }
    }
}
