package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.ui.SliderRow
import com.insula.gramtools.core.ui.FillEditor
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.clickable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color as UiColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.TextEdits
import com.insula.gramtools.core.editing.TextHeight
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.fonts.FontLibrary
import com.insula.gramtools.core.model.Border
import com.insula.gramtools.core.model.BorderPosition
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.TextAlign
import com.insula.gramtools.core.model.TextBackground
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TypeStyle
import com.insula.gramtools.core.storage.AppSettings
import com.insula.gramtools.core.storage.SavedTextStyle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Built-in text styles, designed on a 1080-px-wide slide. */
val TextPresets: List<Pair<String, TypeStyle>> = listOf(
    "Heading" to TypeStyle(font = FontRef(family = "anton"), size = 120f, lineHeight = 1.0f, letterSpacing = 0.01f, fill = Fill.Solid(Color.fromHex("#FF141418"))),
    "Subheading" to TypeStyle(font = FontRef(family = "montserrat", weight = 600), size = 64f, lineHeight = 1.15f, fill = Fill.Solid(Color.fromHex("#FF141418"))),
    "Body" to TypeStyle(font = FontRef(family = "inter"), size = 40f, lineHeight = 1.45f, align = TextAlign.START, fill = Fill.Solid(Color.fromHex("#FF2A2A31"))),
    "Caption" to TypeStyle(font = FontRef(family = "inter", weight = 500), size = 28f, letterSpacing = 0.08f, fill = Fill.Solid(Color.fromHex("#FF5A5A64"))),
    "Call to action" to TypeStyle(
        font = FontRef(family = "poppins", weight = 700), size = 44f, fill = Fill.Solid(Color.White),
        background = TextBackground(Color.fromHex("#FF141418"), padding = 28f, cornerRadius = 48f),
    ),
    "Quote" to TypeStyle(font = FontRef(family = "dmserifdisplay"), size = 72f, lineHeight = 1.1f, fill = Fill.Solid(Color.fromHex("#FF141418"))),
    "Script" to TypeStyle(font = FontRef(family = "greatvibes"), size = 96f, fill = Fill.Solid(Color.fromHex("#FF141418"))),
    "Outlined" to TypeStyle(
        font = FontRef(family = "bebasneue"), size = 120f, fill = Fill.Solid(Color.White),
        stroke = Border(6f, Color.fromHex("#FF141418"), BorderPosition.OUTSIDE),
    ),
)

/** A style made on a [fromWidth]-px slide, resized for a [toWidth]-px slide (text, padding, outline, shadow). */
fun TypeStyle.scaledFor(fromWidth: Int, toWidth: Int): TypeStyle {
    val k = toWidth.toFloat() / fromWidth.coerceAtLeast(1)
    if (kotlin.math.abs(k - 1f) < 0.001f) return this
    return copy(
        size = size * k,
        stroke = stroke?.let { it.copy(width = it.width * k) },
        shadow = shadow?.let { it.copy(blur = it.blur * k, offset = com.insula.gramtools.core.model.Vec2(it.offset.x * k, it.offset.y * k)) },
        background = background?.let { b ->
            b.copy(
                padding = b.padding * k, cornerRadius = b.cornerRadius * k,
                paddingLeft = b.paddingLeft?.times(k), paddingTop = b.paddingTop?.times(k),
                paddingRight = b.paddingRight?.times(k), paddingBottom = b.paddingBottom?.times(k),
            )
        },
        highlight = highlight?.let { it.copy(padding = it.padding * k) },
    )
}

/**
 * Text styles: built-in presets and the user's saved styles, shown in their own fonts.
 * Applying one changes the selected text's look, never its words (one undo step).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TextStylesPanel(
    project: Project,
    ids: List<String>,
    store: EditorStore,
    measure: TextHeight,
    fonts: FontLibrary,
    typeface: (FontRef) -> android.graphics.Typeface?,
    settings: AppSettings,
    brandStyles: List<Pair<String, TypeStyle>> = emptyList(),
    onEditTextColor: () -> Unit,
    onEditBox: () -> Unit,
    onEditOutline: () -> Unit,
    onEditFont: () -> Unit,
) = PanelSurface {
    val scope = rememberCoroutineScope()
    val saved by settings.savedTextStyles.collectAsStateWithLifecycle(initialValue = emptyList())
    var saving by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SavedTextStyle?>(null) }
    var renaming by remember { mutableStateOf<SavedTextStyle?>(null) }
    var menuFor by remember { mutableStateOf<String?>(null) }
    /** Name of the saved style being edited, if any. */
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val current = ids.firstNotNullOfOrNull { project.findNode(it) as? TextNode }?.style ?: return@PanelSurface
    val slideWidth = project.slideSize.width
    /** The style picked from the cards, so its settings show below while you customize it. */
    var active by remember(ids) { mutableStateOf<String?>(null) }
    fun apply(name: String, style: TypeStyle) {
        active = name
        store.dispatch("Text style: $name", TextEdits.setStyle(ids, measure) { style })
    }

    // Editing a saved style: change the look below, then save it back into the style.
    editing?.let { name ->
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Editing \u201c$name\u201d", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { editing = null }) { Text("Cancel") }
            TextButton(onClick = {
                scope.launch { settings.saveTextStyle(SavedTextStyle(name, current, slideWidth)) }
                editing = null
            }) { Text("Save changes") }
        }
    }
    if (brandStyles.isNotEmpty()) {
        Text("Brand", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            brandStyles.forEach { (name, style) ->
                val scaled = style.scaledFor(1080, slideWidth)
                StyleCard(name, style, typeface, selected = active == name || scaled == current, onClick = { apply(name, scaled) })
            }
        }
    }
    Text("Presets", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextPresets.forEach { (name, style) ->
            val scaled = style.scaledFor(1080, slideWidth)
            Box {
                StyleCard(
                    name, style, typeface, selected = active == name || scaled == current,
                    onClick = { apply(name, scaled) },
                    onLongClick = { menuFor = "preset:$name" },
                )
                androidx.compose.material3.DropdownMenu(expanded = menuFor == "preset:$name", onDismissRequest = { menuFor = null }) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Edit a copy as my style") },
                        onClick = {
                            menuFor = null
                            scope.launch { settings.saveTextStyle(SavedTextStyle("My $name", style, 1080)) }
                            apply(name, scaled)
                            editing = "My $name"
                        },
                    )
                }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Your styles", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        TextButton(onClick = { saving = true }) { Text("Save current style") }
    }
    if (saved.isEmpty()) {
        Text(
            "Style some text the way you like, then tap Save current style to reuse it in any project. Long-press a saved style to edit, update, rename or delete it.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            saved.forEach { s ->
                val scaled = s.style.scaledFor(s.slideWidth, slideWidth)
                Box {
                    StyleCard(
                        s.name, s.style, typeface, selected = active == s.name || scaled == current,
                        onClick = { apply(s.name, scaled) },
                        onLongClick = { menuFor = "saved:${s.name}" },
                    )
                    androidx.compose.material3.DropdownMenu(expanded = menuFor == "saved:${s.name}", onDismissRequest = { menuFor = null }) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Edit") },
                            onClick = { menuFor = null; apply(s.name, scaled); editing = s.name },
                        )
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("Update to current look") },
                            onClick = {
                                menuFor = null
                                scope.launch { settings.saveTextStyle(SavedTextStyle(s.name, current, slideWidth)) }
                            },
                        )
                        androidx.compose.material3.DropdownMenuItem(text = { Text("Rename") }, onClick = { menuFor = null; renaming = s })
                        androidx.compose.material3.DropdownMenuItem(text = { Text("Delete") }, onClick = { menuFor = null; deleting = s })
                    }
                }
            }
        }
    }

    // The selected style's own settings, right under the styles: only what this look uses.
    StyleCustomizer(
        title = active ?: editing,
        style = current,
        fonts = fonts,
        ids = ids,
        store = store,
        measure = measure,
        onEditFont = onEditFont,
        onEditTextColor = onEditTextColor,
    )

    if (saving) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saving = false },
            title = { Text("Save text style") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("e.g. Brand headline") }) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    scope.launch { settings.saveTextStyle(SavedTextStyle(name.trim().take(40), current, slideWidth)) }
                    saving = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { saving = false }) { Text("Cancel") } },
        )
    }
    renaming?.let { s ->
        var name by remember(s.name) { mutableStateOf(s.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Rename style") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = {
                    val newName = name.trim().take(40)
                    scope.launch {
                        settings.deleteTextStyle(s.name)
                        settings.saveTextStyle(s.copy(name = newName))
                    }
                    renaming = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } },
        )
    }
    deleting?.let { s ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete “${s.name}”?") },
            text = { Text("Text already using it keeps its look.") },
            confirmButton = { TextButton(onClick = { scope.launch { settings.deleteTextStyle(s.name) }; deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** A small card showing a style's name in its own font, color and box. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StyleCard(
    name: String,
    style: TypeStyle,
    typeface: (FontRef) -> android.graphics.Typeface?,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val family = remember(style.font) { typeface(style.font)?.let { FontFamily(androidx.compose.ui.text.font.Typeface(it)) } }
    val textColor = when (val f = style.fill) {
        is Fill.Solid -> UiColor(f.color.argb)
        is Fill.LinearGradient -> UiColor(f.stops.first().color.argb)
        else -> UiColor(0xFF141418)
    }
    val bg = style.background?.color?.let { UiColor(it.argb) }
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .size(width = 120.dp, height = 88.dp)
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onClickLabel = name)
            .padding(8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .then(if (bg != null) Modifier.background(bg).padding(horizontal = 6.dp, vertical = 2.dp) else Modifier),
        ) {
            Text("Aa", fontFamily = family, fontSize = 28.sp, color = if (textColor == UiColor.White && bg == null) UiColor(0xFF141418) else textColor, maxLines = 1)
        }
        Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Settings for the selected style, shown under the style cards: size, weight and text color for
 * every style; box color, padding and corners when it has a box (Call to action); outline width
 * and color when it has an outline. Colors are compact swatch rows that open the full editor in place.
 */
@Composable
private fun StyleCustomizer(
    title: String?,
    style: TypeStyle,
    fonts: FontLibrary,
    ids: List<String>,
    store: EditorStore,
    measure: TextHeight,
    onEditFont: () -> Unit,
    onEditTextColor: () -> Unit,
) {
    val live = remember(ids) { com.insula.gramtools.feature.editor.LiveEdit(store, "Text style") }
    fun drag(change: (TypeStyle) -> TypeStyle) = live.update(TextEdits.setStyle(ids, measure, change))
    fun set(change: (TypeStyle) -> TypeStyle) = store.dispatch("Text style", TextEdits.setStyle(ids, measure, change))
    Column(
        Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            if (title != null) "Customize \u00b7 $title" else "Customize this look",
            style = MaterialTheme.typography.titleSmall,
        )
        // Text: font, weight, size, color.
        val family = fonts.manifest.families.firstOrNull { it.id == style.font.family }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(family?.name ?: "Imported font", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onEditFont) { Text("Font \u203a") }
        }
        family?.weights?.takeIf { it.size > 1 }?.let { weights ->
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                weights.forEach { w ->
                    androidx.compose.material3.FilterChip(
                        selected = style.font.weight == w,
                        onClick = { set { it.copy(font = it.font.copy(weight = w)) } },
                        label = { Text("$w") },
                    )
                }
            }
        }
        SliderRow("Size", style.size, 8f..400f, { "${it.roundToInt()}" }, { v -> drag { it.copy(size = v) } }, live::finish, default = 64f)
        ColorRow("Text", style.fill, { f -> drag { it.copy(fill = f) } }, live::finish, { f -> set { it.copy(fill = f) } }, more = onEditTextColor)

        // Box (e.g. Call to action).
        val box = style.background
        if (box != null) {
            ColorRow("Box", box.paint, { f -> drag { st -> st.copy(background = st.background?.withPaint(f)) } }, live::finish,
                { f -> set { st -> st.copy(background = st.background?.withPaint(f)) } })
            SliderRow("Padding", box.padding, 0f..120f, { "${it.roundToInt()}" },
                { v -> drag { st -> st.copy(background = st.background?.copy(padding = v, paddingLeft = null, paddingTop = null, paddingRight = null, paddingBottom = null)) } },
                live::finish, default = 24f)
            SliderRow("Corners", box.cornerRadius, 0f..200f, { "${it.roundToInt()}" }, { v -> drag { st -> st.copy(background = st.background?.copy(cornerRadius = v)) } }, live::finish)
        }
        // Outline (e.g. Outlined).
        val outline = style.stroke
        if (outline != null) {
            ColorRow("Outline", outline.paint, { f -> drag { st -> st.copy(stroke = st.stroke?.withPaint(f)) } }, live::finish,
                { f -> set { st -> st.copy(stroke = st.stroke?.withPaint(f)) } })
            SliderRow("Width", outline.width, 1f..30f, { "${it.roundToInt()}" }, { v -> drag { st -> st.copy(stroke = st.stroke?.copy(width = v)) } }, live::finish, default = 4f)
        }
        // Add or remove the optional parts.
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (box == null) TextButton(onClick = { set { it.copy(background = TextBackground(Color.fromHex("#FF141418"), padding = 24f, cornerRadius = 24f)) } }) { Text("+ Box") }
            else TextButton(onClick = { set { it.copy(background = null) } }) { Text("Remove box") }
            if (outline == null) TextButton(onClick = { set { it.copy(stroke = Border(4f, Color.White, BorderPosition.OUTSIDE)) } }) { Text("+ Outline") }
            else TextButton(onClick = { set { it.copy(stroke = null) } }) { Text("Remove outline") }
        }
    }
}

/**
 * A compact color setting: label, the current color, a few quick swatches (colors from the design
 * first), and an expand button that opens the full Solid/Gradient editor in place.
 */
@Composable
private fun ColorRow(
    label: String,
    fill: Fill,
    onDrag: (Fill) -> Unit,
    onDragEnd: () -> Unit,
    onSet: (Fill) -> Unit,
    more: (() -> Unit)? = null,
) {
    var open by rememberSaveable(label) { mutableStateOf(false) }
    val suggestions = com.insula.gramtools.core.ui.LocalColorSuggestions.current
    val quick = (suggestions.take(4) + listOf(0xFF141418.toInt(), 0xFFFFFFFF.toInt(), 0xFF2F6BFF.toInt(), 0xFFE11D48.toInt())).distinct().take(7)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
        Box(
            Modifier.size(30.dp).clip(androidx.compose.foundation.shape.CircleShape).background(fillBrush(fill))
                .border(2.dp, MaterialTheme.colorScheme.primary, androidx.compose.foundation.shape.CircleShape),
        )
        Row(Modifier.weight(1f).padding(start = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            quick.forEach { c ->
                Box(
                    Modifier.size(26.dp).clip(androidx.compose.foundation.shape.CircleShape).background(UiColor(c))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, androidx.compose.foundation.shape.CircleShape)
                        .clickable { onSet(Fill.Solid(Color(c))) },
                )
            }
        }
        // Dropdown arrow: opens the full Solid/Gradient editor in place, turns over when open.
        val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, label = "arrow")
        androidx.compose.material3.IconButton(onClick = { open = !open }) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(com.insula.gramtools.core.ui.R.drawable.gt_expand_more),
                contentDescription = if (open) "Hide $label color options" else "Show $label color options",
                modifier = Modifier.graphicsLayer { rotationZ = turn },
            )
        }
    }
    androidx.compose.animation.AnimatedVisibility(open) {
        Column {
            FillEditor(fill, onDrag = onDrag, onDragEnd = onDragEnd, onSet = onSet)
            more?.let { TextButton(onClick = it) { Text("Open the full Color tool \u203a") } }
        }
    }
}

/** A brush that previews any fill in a small swatch. */
private fun fillBrush(fill: Fill): androidx.compose.ui.graphics.Brush = when (fill) {
    is Fill.Solid -> androidx.compose.ui.graphics.SolidColor(UiColor(fill.color.argb))
    is Fill.LinearGradient -> androidx.compose.ui.graphics.Brush.linearGradient(fill.stops.map { UiColor(it.color.argb) })
    is Fill.RadialGradient -> androidx.compose.ui.graphics.Brush.radialGradient(fill.stops.map { UiColor(it.color.argb) })
    is Fill.SweepGradient -> androidx.compose.ui.graphics.Brush.sweepGradient(fill.stops.map { UiColor(it.color.argb) })
    else -> androidx.compose.ui.graphics.SolidColor(UiColor(0xFFCCCCCC))
}
