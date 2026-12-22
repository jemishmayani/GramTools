package com.insula.gramtools.feature.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.ColumnScope
import com.insula.gramtools.core.ui.keepSheetStill
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.R as UiR

private enum class Mode { FORMATS, CAROUSEL, CUSTOM, TEMPLATES }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewProjectSheet(
    onDismiss: () -> Unit,
    onCreate: (Project) -> Unit,
    templates: List<TemplateItem> = emptyList(),
    onTemplate: (String) -> Unit = {},
    onRenameTemplate: (String, String) -> Unit = { _, _ -> },
    onDeleteTemplate: (String) -> Unit = {},
    onMakeCarousel: (String) -> Unit = {},
    hasBrandKit: Boolean = false,
    useBrand: Boolean = false,
    onUseBrand: (Boolean) -> Unit = {},
) {
    var mode by rememberSaveable { mutableStateOf(Mode.FORMATS) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // The full template list fills the sheet and scrolls inside it; the other pages fit their content.
        val fill = if (mode == Mode.TEMPLATES) Modifier.fillMaxHeight() else Modifier
        Column(fill.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding()) {
            when (mode) {
                Mode.FORMATS -> {
                    FormatGrid(
                        onFormat = { onCreate(NewProjects.format(it, System.currentTimeMillis())) },
                        onCarousel = { mode = Mode.CAROUSEL },
                        onCustom = { mode = Mode.CUSTOM },
                    )
                    TemplateStrip(templates, onTemplate, onSeeAll = { mode = Mode.TEMPLATES })
                    if (hasBrandKit) BrandSwitch(useBrand, onUseBrand)
                }
                Mode.TEMPLATES -> {
                    TemplateBrowser(templates, onBack = { mode = Mode.FORMATS }, onTemplate, onRenameTemplate, onDeleteTemplate)
                    if (hasBrandKit) BrandSwitch(useBrand, onUseBrand)
                }
                Mode.CAROUSEL -> CarouselOptions(onBack = { mode = Mode.FORMATS }, onCreate = onCreate, onMake = onMakeCarousel)
                Mode.CUSTOM -> CustomOptions(onBack = { mode = Mode.FORMATS }, onCreate = onCreate)
            }
        }
    }
}

/** Shows (and creates) templates in the Brand Kit that's on, or in their own designed colors. */
@Composable
private fun BrandSwitch(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Use my Brand Kit", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (on) "Templates take your brand's colors and fonts." else "Templates keep the colors they were designed with.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.material3.Switch(checked = on, onCheckedChange = onChange)
    }
}

@Composable
private fun FormatGrid(onFormat: (CanvasFormat) -> Unit, onCarousel: () -> Unit, onCustom: () -> Unit) {
    val tiles: List<Triple<Int, String, () -> Unit>> = listOf(
        Triple(UiR.drawable.gt_crop_square, "1:1") { onFormat(CanvasFormat.SQUARE) },
        Triple(UiR.drawable.gt_crop_portrait, "4:5") { onFormat(CanvasFormat.PORTRAIT) },
        Triple(UiR.drawable.gt_crop_portrait, "3:4") { onFormat(CanvasFormat.PORTRAIT_3_4) },
        Triple(UiR.drawable.gt_crop_landscape, "1.91:1") { onFormat(CanvasFormat.LANDSCAPE) },
        Triple(UiR.drawable.gt_smartphone, "Story") { onFormat(CanvasFormat.STORY) },
        Triple(UiR.drawable.gt_movie, "Reel") { onFormat(CanvasFormat.REEL) },
        Triple(UiR.drawable.gt_view_carousel, "Carousel", onCarousel),
        Triple(UiR.drawable.gt_aspect_ratio, "Custom", onCustom),
    )
    tiles.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (icon, label, action) -> FormatTile(icon, label, action, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun FormatTile(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier) {
    OutlinedCard(onClick = onClick, modifier = modifier, border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(painterResource(icon), contentDescription = null, Modifier.size(28.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun SheetHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        GtIconButton(UiR.drawable.gt_arrow_back, "Back", onBack)
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun CarouselOptions(onBack: () -> Unit, onCreate: (Project) -> Unit, onMake: (String) -> Unit = {}) {
    var aspect by rememberSaveable { mutableStateOf(CarouselAspect.PORTRAIT) }
    var slides by rememberSaveable { mutableIntStateOf(3) }
    SheetHeader("Carousel", onBack)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CarouselAspect.entries.forEach { a ->
            FilterChip(selected = a == aspect, onClick = { aspect = a }, label = { Text(a.label) })
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        GtIconButton(UiR.drawable.gt_remove, "Fewer slides", { slides-- }, enabled = slides > NewProjects.MIN_SLIDES)
        Text("$slides slides", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(96.dp).padding(horizontal = 8.dp))
        GtIconButton(UiR.drawable.gt_add, "More slides", { slides++ }, enabled = slides < NewProjects.MAX_SLIDES)
    }
    Spacer(Modifier.height(16.dp))
    Button(
        onClick = { onCreate(NewProjects.carousel(aspect, slides, System.currentTimeMillis())) },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Create") }
    Spacer(Modifier.height(20.dp))
    Text("Or start from photos", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.OutlinedButton(onClick = { onMake("photo_dump") }, modifier = Modifier.weight(1f)) { Text("Photo dump") }
        androidx.compose.material3.OutlinedButton(onClick = { onMake("panorama") }, modifier = Modifier.weight(1f)) { Text("Panorama") }
    }
    androidx.compose.material3.OutlinedButton(onClick = { onMake("text") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Carousel from text") }
    androidx.compose.material3.OutlinedButton(onClick = { onMake("reel") }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Photos to Reel (with music)") }
    Text(
        "Photo dump: one photo per slide, or a collage per slide. Panorama: one wide photo spread across slides.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun CustomOptions(onBack: () -> Unit, onCreate: (Project) -> Unit) {
    var width by rememberSaveable { mutableStateOf("1080") }
    var height by rememberSaveable { mutableStateOf("1080") }
    val range = NewProjects.MIN_CUSTOM_PX..NewProjects.MAX_CUSTOM_PX
    val w = width.toIntOrNull()
    val h = height.toIntOrNull()
    val valid = w != null && h != null && w in range && h in range
    SheetHeader("Custom size", onBack)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SizeField("Width", width, { width = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f))
        SizeField("Height", height, { height = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f))
    }
    Text(
        "${range.first}–${range.last} px",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
    Spacer(Modifier.height(16.dp))
    Button(
        onClick = { onCreate(NewProjects.custom(w!!, h!!, System.currentTimeMillis())) },
        enabled = valid,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Create") }
}

@Composable
private fun SizeField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}

/** "Start from a template": your newest templates, then a few built-in ones, and a way to browse them all. */
@Composable
private fun TemplateStrip(templates: List<TemplateItem>, onTemplate: (String) -> Unit, onSeeAll: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        androidx.compose.ui.Modifier.fillMaxWidth().padding(top = 20.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Text("Start from a template", style = androidx.compose.material3.MaterialTheme.typography.titleSmall, modifier = androidx.compose.ui.Modifier.weight(1f))
        if (templates.isNotEmpty()) androidx.compose.material3.TextButton(onClick = onSeeAll) { androidx.compose.material3.Text("See all ${templates.size}") }
    }
    if (templates.isEmpty()) return
    val mine = templates.filter { !it.builtIn }.take(STRIP_MINE)
    // Built-ins take turns by format (post, carousel, story...), so the row shows a bit of each.
    val byKind = templates.filter { it.builtIn }.groupBy { it.info.kind }.values.toList()
    val mixed = (0 until (byKind.maxOfOrNull { it.size } ?: 0)).flatMap { i -> byKind.mapNotNull { it.getOrNull(i) } }
    val shown = mine + mixed.take(STRIP_TOTAL - mine.size)
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
        items(shown.size, key = { shown[it].info.id }) { i ->
            TemplateCard(shown[i], androidx.compose.ui.Modifier.width(110.dp), onClick = { onTemplate(shown[i].info.id) })
        }
    }
}

private const val STRIP_MINE = 6
private const val STRIP_TOTAL = 12
private const val MINE = "Mine"

/**
 * Every template, yours and the built-in ones: search, format and category filters (Mine shows only
 * yours); tap to start, long-press one of yours to rename or delete it.
 */
@Composable
private fun ColumnScope.TemplateBrowser(
    templates: List<TemplateItem>,
    onBack: () -> Unit,
    onTemplate: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var format by rememberSaveable { mutableStateOf<String?>(null) }
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<TemplateItem?>(null) }
    var deleting by remember { mutableStateOf<TemplateItem?>(null) }
    fun formatOf(t: com.insula.gramtools.core.storage.TemplateInfo) = when {
        t.kind == com.insula.gramtools.core.model.ProjectKind.CAROUSEL -> "Carousel"
        t.kind == com.insula.gramtools.core.model.ProjectKind.STORY || t.kind == com.insula.gramtools.core.model.ProjectKind.REEL -> "Story"
        t.slideWidth == t.slideHeight -> "Square"
        else -> "Post"
    }
    val shown = templates.filter { t ->
        (format == null || formatOf(t.info) == format) &&
            (category == null || (category == MINE && !t.builtIn) || t.info.category == category) &&
            (query.isBlank() || t.info.name.contains(query.trim(), ignoreCase = true))
    }
    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        GtIconButton(UiR.drawable.gt_arrow_back, "Back", onBack)
        androidx.compose.material3.Text("Templates", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
    }
    androidx.compose.material3.OutlinedTextField(query, { query = it }, placeholder = { androidx.compose.material3.Text("Search templates") }, singleLine = true, modifier = androidx.compose.ui.Modifier.fillMaxWidth())
    androidx.compose.foundation.layout.Row(
        androidx.compose.ui.Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(vertical = 6.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        listOf(null, "Post", "Square", "Story", "Carousel").forEach { f ->
            androidx.compose.material3.FilterChip(selected = format == f, onClick = { format = f }, label = { androidx.compose.material3.Text(f ?: "All formats") })
        }
    }
    androidx.compose.foundation.layout.Row(
        androidx.compose.ui.Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
    ) {
        (listOf<String?>(null, MINE) + com.insula.gramtools.core.storage.TemplateCategories).forEach { c ->
            androidx.compose.material3.FilterChip(selected = category == c, onClick = { category = c }, label = { androidx.compose.material3.Text(c ?: "All") })
        }
    }
    if (shown.isEmpty()) {
        androidx.compose.material3.Text(
            if (category == MINE && query.isBlank() && format == null) "Save any design as a template from the editor (the bookmark button) and it shows up here." else "No templates match.", style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant, modifier = androidx.compose.ui.Modifier.padding(16.dp),
        )
    }
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(130.dp),
        // Takes the rest of the sheet; its swipes never drag the sheet itself (that made it jump).
        modifier = androidx.compose.ui.Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp).keepSheetStill(),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp),
    ) {
        items(shown.size, key = { shown[it].info.id }) { i ->
            val t = shown[i]
            var menu by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.Box {
                TemplateCard(t, androidx.compose.ui.Modifier.fillMaxWidth(), onClick = { onTemplate(t.info.id) }, onLongClick = if (t.builtIn) null else ({ menu = true }))
                androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    androidx.compose.material3.DropdownMenuItem(text = { androidx.compose.material3.Text("Rename") }, onClick = { menu = false; renaming = t })
                    androidx.compose.material3.DropdownMenuItem(text = { androidx.compose.material3.Text("Delete") }, onClick = { menu = false; deleting = t })
                }
            }
        }
    }
    renaming?.let { t ->
        var name by remember(t.info.id) { mutableStateOf(t.info.name) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { renaming = null },
            title = { androidx.compose.material3.Text("Rename template") },
            text = { androidx.compose.material3.OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { onRename(t.info.id, name); renaming = null }) { androidx.compose.material3.Text("Save") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { renaming = null }) { androidx.compose.material3.Text("Cancel") } },
        )
    }
    deleting?.let { t ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleting = null },
            title = { androidx.compose.material3.Text("Delete \u201c${t.info.name}\u201d?") },
            text = { androidx.compose.material3.Text("Projects already made from it stay as they are.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { onDelete(t.info.id); deleting = null }) { androidx.compose.material3.Text("Delete") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { deleting = null }) { androidx.compose.material3.Text("Cancel") } },
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TemplateCard(t: TemplateItem, modifier: androidx.compose.ui.Modifier, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
    androidx.compose.foundation.layout.Column(modifier) {
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.fillMaxWidth()
                .aspectRatio(t.thumbnail?.let { it.width.toFloat() / it.height } ?: (t.info.slideWidth.toFloat() / t.info.slideHeight))
                .clip(shape)
                .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, androidx.compose.material3.MaterialTheme.colorScheme.outlineVariant, shape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            t.thumbnail?.let {
                androidx.compose.foundation.Image(it, contentDescription = null, androidx.compose.ui.Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            }
        }
        androidx.compose.material3.Text(t.info.name, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, maxLines = 1, modifier = androidx.compose.ui.Modifier.padding(top = 4.dp))
        androidx.compose.material3.Text(
            t.info.category, style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
    }
}
