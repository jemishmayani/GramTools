package com.insula.gramtools.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.fonts.ImportSummary
import com.insula.gramtools.core.fonts.ImportedFont
import com.insula.gramtools.core.fonts.ImportedFonts
import com.insula.gramtools.core.storage.AppSettings
import com.insula.gramtools.core.storage.ToolCatalog
import com.insula.gramtools.core.storage.ToolOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.R as UiR

/** File types offered when importing fonts: font files and zips of fonts. */
private val FONT_TYPES = arrayOf(
    "font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt",
    "application/zip", "application/x-zip-compressed", "application/octet-stream",
)

/**
 * Fonts: import TTF/OTF files or zips of them (several at once), and remove imported ones.
 * Imported fonts appear under "Imported" in the editor's font list.
 */
@Composable
internal fun FontsSection(fonts: ImportedFonts, onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var list by remember { mutableStateOf(emptyList<ImportedFont>()) }
    val tracker = remember { com.insula.gramtools.core.ui.WorkTracker() }
    val work by tracker.current.collectAsState()
    val busy = work != null
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(reload) { list = withContext(Dispatchers.IO) { fonts.list() } }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val all = tracker.run("Importing fonts", if (uris.size > 1) uris.size else 0) { withContext(Dispatchers.IO) {
                val parts = uris.map { uri ->
                    (runCatching { context.contentResolver.openInputStream(uri)?.use { fonts.importAll(it, uri.lastPathSegment ?: "font") } }.getOrNull()
                        ?: ImportSummary(emptyList(), emptyList(), listOf("Couldn't open that file."))).also { step() }
                }
                ImportSummary(parts.flatMap { it.added }, parts.flatMap { it.already }, parts.flatMap { it.problems })
            } }
            reload++
            onMessage(all.message)
        }
    }
    Column(Modifier.padding(horizontal = 24.dp)) {
        Text(
            "Add your own fonts: pick TTF or OTF files, or a ZIP of fonts (as font sites provide them). Only import fonts you're allowed to use.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            OutlinedButton(enabled = !busy, onClick = { picker.launch(FONT_TYPES) }) {
                Icon(painterResource(UiR.drawable.gt_upload_file), contentDescription = null)
                Text(if (busy) "  Importing…" else "  Import fonts")
            }
            if (list.isNotEmpty()) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text("${list.size} imported")
                    Icon(painterResource(UiR.drawable.gt_expand_more), contentDescription = null, modifier = Modifier.rotate(if (expanded) 180f else 0f))
                }
            }
        }
        com.insula.gramtools.core.ui.WorkBanner(work, color = com.insula.gramtools.core.ui.Pop.Lilac, delayMs = 0L)
        AnimatedVisibility(expanded && list.isNotEmpty()) {
            Column {
                list.forEach { f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.displayName, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        GtIconButton(UiR.drawable.gt_delete, "Remove ${f.displayName}", {
                            scope.launch {
                                withContext(Dispatchers.IO) { fonts.delete(f.id) }
                                reload++
                                onMessage("Removed ${f.displayName}")
                            }
                        })
                    }
                }
            }
        }
    }
}

/**
 * Toolbar order: move whole groups (Text, Box, Layout…) up or down, and open a group to move the
 * tools inside it. The editor's toolbar follows this order for every kind of object.
 */
@Composable
internal fun ToolbarOrderSection(settings: AppSettings) {
    val scope = rememberCoroutineScope()
    val flow = remember(settings) { settings.toolOrder }
    val order by flow.collectAsStateWithLifecycle(ToolOrder())
    var open by remember { mutableStateOf<String?>(null) }
    fun save(o: ToolOrder) = scope.launch { settings.setToolOrder(o) }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Tap a group to arrange its tools. Arrows move things earlier or later.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
            )
            TextButton(enabled = !order.isDefault, onClick = { save(ToolOrder()) }) { Text("Reset") }
        }
        val groups = order.groupOrder()
        groups.forEachIndexed { gi, gid ->
            val group = ToolCatalog.groups.first { it.id == gid }
            Row(
                Modifier.fillMaxWidth().clickable { open = if (open == gid) null else gid }.padding(start = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painterResource(UiR.drawable.gt_expand_more), contentDescription = null,
                    modifier = Modifier.rotate(if (open == gid) 0f else -90f),
                )
                Text(group.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).padding(start = 8.dp))
                MoveButtons(gi > 0, gi < groups.lastIndex, group.label, { save(order.moveGroup(gid, -1)) }, { save(order.moveGroup(gid, 1)) })
            }
            AnimatedVisibility(open == gid) {
                Column(Modifier.padding(start = 40.dp)) {
                    val tools = order.toolOrder(gid)
                    tools.forEachIndexed { ti, tid ->
                        val label = group.tools.first { it.id == tid }.label
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            MoveButtons(ti > 0, ti < tools.lastIndex, label, { save(order.moveTool(gid, tid, -1)) }, { save(order.moveTool(gid, tid, 1)) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoveButtons(canUp: Boolean, canDown: Boolean, what: String, onUp: () -> Unit, onDown: () -> Unit) {
    GtIconButton(UiR.drawable.gt_arrow_upward, "Move $what earlier", onUp, enabled = canUp)
    GtIconButton(UiR.drawable.gt_arrow_downward, "Move $what later", onDown, enabled = canDown)
}
