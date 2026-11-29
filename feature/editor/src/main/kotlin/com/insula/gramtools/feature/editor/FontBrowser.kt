package com.insula.gramtools.feature.editor

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.fonts.FontCategory
import com.insula.gramtools.core.fonts.FontLibrary
import com.insula.gramtools.core.fonts.ImportedFont
import com.insula.gramtools.core.fonts.ImportedFonts
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.FontSource
import com.insula.gramtools.core.storage.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.insula.gramtools.core.ui.R as UiR

private enum class FontTab(val label: String) { ALL("All"), FAVORITES("Favorites"), RECENT("Recent"), IMPORTED("Imported"), COLLECTIONS("Collections") }

/** One font in the browser, bundled or imported. [key] is used by favorites, recent and collections. */
private class FontEntry(
    val key: String,
    val name: String,
    val detail: String,
    val category: FontCategory?,
    val weights: List<Int>,
    val ref: FontRef,
    val imported: ImportedFont? = null,
    val load: () -> android.graphics.Typeface?,
)

/** Key for favorites, recent and collections: bundled family id, or "i:" + imported font id. */
fun fontKey(ref: FontRef) = if (ref.source == FontSource.IMPORTED) "i:${ref.family}" else ref.family

/**
 * Pick a font for the selected text. Every row previews the font in the layer's own words.
 * Picking applies immediately (one undo step) and keeps the panel open, so fonts can be compared.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FontBrowserPanel(
    fonts: FontLibrary,
    imported: ImportedFonts,
    settings: AppSettings,
    current: FontRef,
    sample: String,
    onPick: (FontRef) -> Unit,
    onMessage: (String) -> Unit,
    brandFonts: List<Pair<String, FontRef>> = emptyList(),
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val favorites by settings.favoriteFonts.collectAsStateWithLifecycle(initialValue = emptyList())
    val recent by settings.recentFonts.collectAsStateWithLifecycle(initialValue = emptyList())
    val collections by settings.fontCollections.collectAsStateWithLifecycle(initialValue = emptyList())
    val noticeSeen by settings.fontImportNoticeSeen.collectAsStateWithLifecycle(initialValue = true)
    var tab by rememberSaveable { mutableStateOf(FontTab.ALL) }
    var category by rememberSaveable { mutableStateOf<FontCategory?>(null) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var importedList by remember { mutableStateOf<List<ImportedFont>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var showNotice by remember { mutableStateOf(false) }
    var newCollection by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<FontEntry?>(null) }
    LaunchedEffect(reload) { importedList = withContext(Dispatchers.IO) { imported.list() } }

    val bundled = remember(fonts) {
        fonts.manifest.families.map { f ->
            FontEntry(f.id, f.name, f.category.label, f.category, f.weights, FontRef(family = f.id)) { fonts.typeface(f.id, 400) }
        }
    }
    val importedEntries = importedList.map { f ->
        FontEntry("i:${f.id}", f.displayName, "Imported", null, listOf(f.weight), FontRef(FontSource.IMPORTED, f.id, f.weight, f.italic), f) { imported.typeface(f.id) }
    }
    val everything = bundled + importedEntries
    fun byKey(keys: List<String>) = keys.mapNotNull { k -> everything.firstOrNull { it.key == k } }
    val shown = when (tab) {
        FontTab.ALL -> everything
        FontTab.FAVORITES -> byKey(favorites)
        FontTab.RECENT -> byKey(recent)
        FontTab.IMPORTED -> importedEntries
        FontTab.COLLECTIONS -> byKey(collections.firstOrNull { it.name == collection }?.members.orEmpty())
    }.filter { e ->
        (category == null || e.category == category) && (query.isBlank() || e.name.contains(query.trim(), ignoreCase = true))
    }
    val preview = sample.lineSequence().firstOrNull()?.take(40)?.ifBlank { null } ?: "Aa Bb Cc 123"
    val currentMissing = current.source == FontSource.IMPORTED && importedList.none { it.id == current.family } && reload >= 0

    fun pick(ref: FontRef) {
        onPick(ref)
        scope.launch { settings.markFontUsed(fontKey(ref)) }
    }

    // One or more font files, or zips of fonts, with a bar at the top of the panel while they're read.
    val importing = remember { com.insula.gramtools.core.ui.WorkTracker() }
    val importWork by importing.current.collectAsState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val summaries = importing.run("Importing fonts", if (uris.size > 1) uris.size else 0) { withContext(Dispatchers.IO) {
                uris.map { uri ->
                    (runCatching {
                        context.contentResolver.openInputStream(uri)?.use { imported.importAll(it, uri.lastPathSegment ?: "font") }
                    }.getOrNull() ?: com.insula.gramtools.core.fonts.ImportSummary(emptyList(), emptyList(), listOf("Couldn't open that file."))).also { step() }
                }
            } }
            val all = com.insula.gramtools.core.fonts.ImportSummary(
                summaries.flatMap { it.added }, summaries.flatMap { it.already }, summaries.flatMap { it.problems },
            )
            if (all.added.isNotEmpty()) {
                reload++
                tab = FontTab.IMPORTED
            }
            onMessage(all.message)
        }
    }
    fun startImport() {
        if (!noticeSeen) showNotice = true
        else picker.launch(FONT_TYPES)
    }

    // A fixed share of the screen, so the design stays visible above while fonts scroll.
    val windowHeightPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    // Same adjustable height as every tool panel (drag the grabber).
    val panelHeight = with(androidx.compose.ui.platform.LocalDensity.current) { (windowHeightPx * LocalPanelHeight.current.floatValue).toDp() }
    val wide = LocalWideEditor.current
    androidx.compose.material3.Surface(
        modifier = Modifier.sidePanel(),
        color = MaterialTheme.colorScheme.surface,
        shape = if (wide) androidx.compose.ui.graphics.RectangleShape else RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        shadowElevation = 8.dp,
    ) {
        // On a tablet it fills the side column; on a phone it takes the adjustable panel height.
        Column(if (wide) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().height(panelHeight)) {
            if (!wide) PanelGrabber(windowHeightPx.toFloat())
            com.insula.gramtools.core.ui.WorkBanner(importWork, color = com.insula.gramtools.core.ui.Pop.Lilac)
            PrimaryScrollableTabRow(selectedTabIndex = tab.ordinal, edgePadding = 8.dp) {
                FontTab.entries.forEach { t -> Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label) }) }
            }
            // The active Brand Kit's pairing first; picking one marks the text as heading or body.
            if (brandFonts.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Brand", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    brandFonts.forEach { (label, ref) ->
                        val name = fonts.manifest.families.firstOrNull { it.id == ref.family }?.name ?: "Imported font"
                        FilterChip(
                            selected = current.family == ref.family && current.role == ref.role,
                            onClick = { pick(ref) },
                            label = { Text("$label \u00b7 $name") },
                        )
                    }
                }
            }
            if (currentMissing) {
                Text(
                    "This text's font was deleted, so it shows in Inter. Pick another font, or re-import it.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search fonts") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                if (tab == FontTab.IMPORTED || tab == FontTab.ALL) {
                    androidx.compose.material3.OutlinedButton(onClick = ::startImport, modifier = Modifier.padding(start = 6.dp)) { Text("Import") }
                }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (tab == FontTab.COLLECTIONS) {
                    collections.forEach { c ->
                        FilterChip(selected = collection == c.name, onClick = { collection = c.name }, label = { Text("${c.name} (${c.members.size})") })
                    }
                    androidx.compose.material3.OutlinedButton(onClick = { newCollection = true }) { Text("+ New") }
                    collection?.let { name ->
                        androidx.compose.material3.OutlinedButton(onClick = { scope.launch { settings.deleteCollection(name) }; collection = null }) { Text("Delete collection") }
                    }
                } else {
                    FilterChip(selected = category == null, onClick = { category = null }, label = { Text("All") })
                    FontCategory.entries.forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c.label) })
                    }
                }
            }
            everything.firstOrNull { it.ref.source == current.source && it.ref.family == current.family }?.weights?.takeIf { it.size > 1 }?.let { weights ->
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Weight", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    weights.forEach { w ->
                        FilterChip(selected = current.weight == w, onClick = { pick(current.copy(weight = w)) }, label = { Text("$w") })
                    }
                }
            }
            if (shown.isEmpty()) {
                Text(
                    when (tab) {
                        FontTab.FAVORITES -> "Star a font to keep it here."
                        FontTab.RECENT -> "Fonts you use appear here."
                        FontTab.IMPORTED -> "Tap Import to add your own TTF or OTF fonts."
                        FontTab.COLLECTIONS -> if (collection == null) "Create a collection, then long-press any font to add it." else "Long-press any font to add it to this collection."
                        FontTab.ALL -> "No fonts match."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(shown, key = { it.key }) { entry ->
                    FontRow(
                        entry = entry,
                        preview = preview,
                        selected = entry.ref.source == current.source && entry.ref.family == current.family,
                        favorite = entry.key in favorites,
                        collections = collections.map { it.name to (entry.key in it.members) },
                        onPick = {
                            val weight = entry.weights.minByOrNull { kotlin.math.abs(it - current.weight) } ?: 400
                            pick(entry.ref.copy(weight = weight))
                        },
                        onFavorite = { scope.launch { settings.toggleFavoriteFont(entry.key) } },
                        onToggleCollection = { name -> scope.launch { settings.toggleInCollection(name, entry.key) } },
                        onDelete = if (entry.imported != null) ({ deleting = entry }) else null,
                    )
                }
            }
        }
    }

    if (showNotice) {
        AlertDialog(
            onDismissRequest = { showNotice = false },
            title = { Text("Your fonts, your license") },
            text = { Text("Imported fonts stay on this phone and are never shared by GramTools. Make sure your font's license allows the way you use your designs.") },
            confirmButton = {
                TextButton(onClick = {
                    showNotice = false
                    scope.launch { settings.markFontImportNoticeSeen() }
                    picker.launch(FONT_TYPES)
                }) { Text("Choose font") }
            },
            dismissButton = { TextButton(onClick = { showNotice = false }) { Text("Cancel") } },
        )
    }
    if (newCollection) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newCollection = false },
            title = { Text("New collection") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("e.g. Headlines") }) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch { settings.createCollection(name) }
                    collection = name.trim()
                    newCollection = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { newCollection = false }) { Text("Cancel") } },
        )
    }
    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${entry.name}?") },
            text = { Text("Text using this font will show in Inter until you pick another font.") },
            confirmButton = {
                TextButton(onClick = {
                    val id = entry.imported?.id
                    deleting = null
                    if (id != null) scope.launch {
                        withContext(Dispatchers.IO) { imported.delete(id) }
                        settings.forgetFont(entry.key)
                        reload++
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FontRow(
    entry: FontEntry,
    preview: String,
    selected: Boolean,
    favorite: Boolean,
    collections: List<Pair<String, Boolean>>,
    onPick: () -> Unit,
    onFavorite: () -> Unit,
    onToggleCollection: (String) -> Unit,
    onDelete: (() -> Unit)?,
) {
    // Loaded once per font and cached by the library.
    val composeFamily = remember(entry.key) {
        entry.load()?.let { FontFamily(androidx.compose.ui.text.font.Typeface(it)) }
    }
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
                .combinedClickable(onClick = onPick, onLongClick = { menu = true })
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(preview, fontFamily = composeFamily, fontSize = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${entry.name} · ${entry.detail}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onFavorite) {
                Icon(
                    painterResource(if (favorite) UiR.drawable.gt_star_filled else UiR.drawable.gt_star),
                    contentDescription = if (favorite) "Remove from favorites" else "Add to favorites",
                    tint = if (favorite) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (collections.isEmpty()) {
                DropdownMenuItem(text = { Text("Create a collection first (Collections tab)") }, onClick = { menu = false }, enabled = false)
            }
            collections.forEach { (name, inIt) ->
                DropdownMenuItem(
                    text = { Text(if (inIt) "Remove from $name" else "Add to $name") },
                    onClick = { menu = false; onToggleCollection(name) },
                )
            }
            onDelete?.let { del ->
                DropdownMenuItem(
                    text = { Text("Delete imported font") },
                    leadingIcon = { Icon(painterResource(UiR.drawable.gt_delete), contentDescription = null) },
                    onClick = { menu = false; del() },
                )
            }
        }
    }
}


/** File types offered when importing fonts: font files and zips of fonts. */
internal val FONT_TYPES = arrayOf(
    "font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt",
    "application/zip", "application/x-zip-compressed", "application/octet-stream",
)
