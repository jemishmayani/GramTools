package com.insula.gramtools.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.fonts.BundledFamily
import com.insula.gramtools.core.fonts.FontCategory
import com.insula.gramtools.core.fonts.FontLibrary
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.storage.AppSettings
import kotlinx.coroutines.launch
import com.insula.gramtools.core.ui.R as UiR

private enum class FontTab(val label: String) { ALL("All"), FAVORITES("Favorites"), RECENT("Recent") }

/**
 * Pick a font for the selected text. Every row previews the font in the layer's own words.
 * Picking applies immediately (one undo step) and keeps the sheet open, so fonts can be compared.
 */
@Composable
fun FontBrowserPanel(
    fonts: FontLibrary,
    settings: AppSettings,
    current: FontRef,
    sample: String,
    onPick: (FontRef) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val favorites by settings.favoriteFonts.collectAsStateWithLifecycle(initialValue = emptyList())
    val recent by settings.recentFonts.collectAsStateWithLifecycle(initialValue = emptyList())
    var tab by rememberSaveable { mutableStateOf(FontTab.ALL) }
    var category by rememberSaveable { mutableStateOf<FontCategory?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val families = fonts.manifest.families
    val preview = sample.lineSequence().firstOrNull()?.take(40)?.ifBlank { null } ?: "Aa Bb Cc 123"

    val shown = remember(tab, category, query, favorites, recent) {
        val base = when (tab) {
            FontTab.ALL -> families
            FontTab.FAVORITES -> favorites.mapNotNull { id -> families.firstOrNull { it.id == id } }
            FontTab.RECENT -> recent.mapNotNull { id -> families.firstOrNull { it.id == id } }
        }
        base.filter { (category == null || it.category == category) && (query.isBlank() || it.name.contains(query.trim(), ignoreCase = true)) }
    }
    fun pick(ref: FontRef) {
        onPick(ref)
        scope.launch { settings.markFontUsed(ref.family) }
    }

    // A fixed share of the screen, so the design stays visible above while fonts scroll.
    val windowHeightPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height
    val panelHeight = with(androidx.compose.ui.platform.LocalDensity.current) { (windowHeightPx * 0.42f).toDp() }
    androidx.compose.material3.Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        shadowElevation = 8.dp,
    ) {
        Column(Modifier.fillMaxWidth().height(panelHeight)) {
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                FontTab.entries.forEach { t -> Tab(selected = tab == t, onClick = { tab = t }, text = { Text(t.label) }) }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search fonts") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(selected = category == null, onClick = { category = null }, label = { Text("All") })
                FontCategory.entries.forEach { c ->
                    FilterChip(selected = category == c, onClick = { category = if (category == c) null else c }, label = { Text(c.label) })
                }
            }
            // Weights of the current family.
            families.firstOrNull { it.id == current.family }?.weights?.takeIf { it.size > 1 }?.let { weights ->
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
                        FontTab.ALL -> "No fonts match."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(shown, key = { it.id }) { family ->
                    FontRow(
                        family = family,
                        fonts = fonts,
                        preview = preview,
                        selected = family.id == current.family,
                        favorite = family.id in favorites,
                        onPick = {
                            val weight = family.weights.minByOrNull { kotlin.math.abs(it - current.weight) } ?: 400
                            pick(FontRef(family = family.id, weight = weight))
                        },
                        onFavorite = { scope.launch { settings.toggleFavoriteFont(family.id) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun FontRow(
    family: BundledFamily,
    fonts: FontLibrary,
    preview: String,
    selected: Boolean,
    favorite: Boolean,
    onPick: () -> Unit,
    onFavorite: () -> Unit,
) {
    // Loaded once per family and cached by the library.
    val composeFamily = remember(family.id) {
        fonts.typeface(family.id, 400)?.let { FontFamily(androidx.compose.ui.text.font.Typeface(it)) }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .clickable(onClick = onPick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(preview, fontFamily = composeFamily, fontSize = 24.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${family.name} · ${family.category.label}",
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
}
