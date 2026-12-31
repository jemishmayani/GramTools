package com.insula.gramtools.feature.settings

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color as UiColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.fonts.FontLibrary
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.ColorRole
import com.insula.gramtools.core.model.FontRef
import com.insula.gramtools.core.storage.BrandColor
import com.insula.gramtools.core.storage.BrandKit
import com.insula.gramtools.core.storage.BrandKits
import com.insula.gramtools.core.ui.Choice
import com.insula.gramtools.core.ui.SideButton
import com.insula.gramtools.core.ui.ColorPicker
import com.insula.gramtools.core.ui.GtIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.insula.gramtools.core.ui.R as UiR

private val RoleNames = mapOf(
    ColorRole.PRIMARY to "Primary",
    ColorRole.SECONDARY to "Secondary",
    ColorRole.ACCENT to "Accent",
    ColorRole.BACKGROUND to "Background",
    ColorRole.TEXT to "Text",
)

/**
 * Brand Kits: the list (one active, used everywhere in the editor) and the kit editor.
 * Every change saves immediately.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrandKitsScreen(kits: BrandKits, fonts: FontLibrary, onBack: () -> Unit) {
    val all by kits.kits.collectAsStateWithLifecycle()
    val active by kits.active.collectAsStateWithLifecycle()
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    // One after the other: while typing a name, an earlier letter's save must not land last.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val saving = remember { Dispatchers.IO.limitedParallelism(1) }
    fun io(block: () -> Unit) = scope.launch {
        try {
            withContext(saving) { block() }
        } catch (e: java.io.IOException) {
            snackbar.showSnackbar("Couldn't save the Brand Kit. Check the phone has free space and try again.")
        }
    }
    val editing = all.firstOrNull { it.id == editingId }
    // Back goes from a kit to the list, as the arrow does.
    androidx.activity.compose.BackHandler(enabled = editing != null) { editingId = null }

    Scaffold(
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(if (editing != null) "Edit Brand Kit" else "Brand Kits") },
                navigationIcon = { com.insula.gramtools.core.ui.PopIconButton(UiR.drawable.gt_arrow_back, "Back", { if (editing != null) editingId = null else onBack() }) },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (editing != null) {
                KitEditor(editing, kits, fonts, onSave = { kit -> io { kits.save(kit) } })
            } else {
                KitList(
                    all = all,
                    activeId = active?.id,
                    fonts = fonts,
                    onNew = {
                        val kit = BrandKit(name = "Brand ${all.size + 1}")
                        io { kits.save(kit) }
                        editingId = kit.id
                    },
                    onEdit = { editingId = it.id },
                    onActivate = { io { kits.setActive(it?.id) } },
                    onDuplicate = { io { kits.save(it.copy(id = com.insula.gramtools.core.model.newId(), name = "${it.name} copy")) } },
                    onDelete = { io { kits.delete(it.id) } },
                )
            }
        }
    }
}

@Composable
private fun KitList(
    all: List<BrandKit>,
    activeId: String?,
    fonts: FontLibrary,
    onNew: () -> Unit,
    onEdit: (BrandKit) -> Unit,
    /** null turns Brand Kits off. */
    onActivate: (BrandKit?) -> Unit,
    onDuplicate: (BrandKit) -> Unit,
    onDelete: (BrandKit) -> Unit,
) {
    var deleting by remember { mutableStateOf<BrandKit?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "Optional. Turn a kit on to see its colors in pickers, its fonts first in the font browser, and to use Apply brand. " +
                "With no kit on, color suggestions come from each design itself.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(if (activeId == null) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                .clickable { onActivate(null) }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = activeId == null, onClick = { onActivate(null) })
            Column(Modifier.weight(1f)) {
                Text("No Brand Kit", style = MaterialTheme.typography.titleMedium)
                Text("Designs keep their own colors and fonts.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        all.forEach { kit ->
            var menu by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(20.dp)
            Box {
                Row(
                    Modifier.fillMaxWidth().clip(shape)
                        .background(if (kit.id == activeId) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
                        .clickable { onEdit(kit) }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = kit.id == activeId, onClick = { onActivate(kit) })
                    Column(Modifier.weight(1f)) {
                        Text(kit.name, style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            kit.allColors.take(8).forEach { c -> Swatch(c, 20.dp) }
                        }
                        FontLine(kit.headingFont, fonts, "Heading", 18.sp)
                        FontLine(kit.bodyFont, fonts, "Body text", 14.sp)
                    }
                    GtIconButton(UiR.drawable.gt_more_vert, "More", { menu = true })
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, onClick = { menu = false; onEdit(kit) })
                    DropdownMenuItem(text = { Text("Use this kit") }, onClick = { menu = false; onActivate(kit) })
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; onDuplicate(kit) })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; deleting = kit })
                }
            }
        }
        if (all.isEmpty()) {
            Text(
                "A Brand Kit keeps your colors, fonts and logo in one place, ready for every new design.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
        SideButton(onClick = onNew, modifier = Modifier.fillMaxWidth()) { androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(UiR.drawable.gt_add), null); Text("New Brand Kit") }
    }
    deleting?.let { kit ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete \u201c${kit.name}\u201d?") },
            text = { Text("Designs already made keep their colors and fonts.") },
            confirmButton = { TextButton(onClick = { onDelete(kit); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun KitEditor(kit: BrandKit, kits: BrandKits, fonts: FontLibrary, onSave: (BrandKit) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Local copy while dragging color pickers; saved when a change finishes.
    var draft by remember(kit.id) { mutableStateOf(kit) }
    LaunchedEffect(kit) { if (kit != draft && kit.logos != draft.logos) draft = draft.copy(logos = kit.logos) }
    fun commit(k: BrandKit) { draft = k; onSave(k) }

    val addingLogo = remember { com.insula.gramtools.core.ui.WorkTracker() }
    val logoWork by addingLogo.current.collectAsState()
    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val logo = addingLogo.run("Adding the logo") { withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@runCatching null
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth <= 0) return@runCatching null
                    val ext = if (bounds.outMimeType == "image/png") "png" else if (bounds.outMimeType == "image/webp") "webp" else "jpg"
                    kits.addLogoFile(bytes, ext, bounds.outWidth, bounds.outHeight)
                }.getOrNull()
            } }
            if (logo != null) commit(draft.copy(logos = draft.logos + logo))
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = draft.name,
            onValueChange = { commit(draft.copy(name = it.take(40))) },
            label = { Text("Kit name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Section("Colors")
        // Named brand colors (like a brand book): swatch, hex, NAME, and how it's used.
        var openColor by rememberSaveable { mutableStateOf<String?>(null) }
        val named = draft.namedColors
        fun savePalette(list: List<BrandColor>) = commit(draft.copy(palette = list))
        BrandWarnings(draft)
        named.forEach { bc ->
            BrandColorRow(bc, open = openColor == bc.id, onToggle = { openColor = if (openColor == bc.id) null else bc.id })
            com.insula.gramtools.core.ui.Unfold(openColor == bc.id) {
                BrandColorEditor(
                    color = bc,
                    onDraft = { updated -> draft = draft.copy(palette = named.map { if (it.id == bc.id) updated else it }) },
                    onCommit = { updated ->
                        // A role belongs to one color: giving it here takes it from any other.
                        savePalette(named.map {
                            when {
                                it.id == bc.id -> updated
                                updated.role != null && it.role == updated.role -> it.copy(role = null)
                                else -> it
                            }
                        })
                    },
                    onDelete = { savePalette(named.filter { it.id != bc.id }); openColor = null },
                    onFinish = { onSave(draft) },
                )
            }
        }
        SideButton(onClick = {
            val added = BrandColor(name = "Color ${named.size + 1}", paint = com.insula.gramtools.core.model.Fill.Solid(Color.fromHex("#FF8B959C")))
            savePalette(named + added)
            openColor = added.id
        }, modifier = Modifier.fillMaxWidth()) { Text("+ Add color") }

        Section("Fonts")
        FontPicker("Heading", draft.headingFont, fonts, 22.sp) { commit(draft.copy(headingFont = it)) }
        FontPicker("Body", draft.bodyFont, fonts, 16.sp) { commit(draft.copy(bodyFont = it)) }

        Section("Logos")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            draft.logos.forEach { logo ->
                val bitmap by produceState<android.graphics.Bitmap?>(null, logo.id) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            BitmapFactory.decodeFile(kits.logoFile(logo).path, BitmapFactory.Options().apply { inSampleSize = maxOf(1, logo.width / 256) })
                        }.getOrNull()
                    }
                }
                Box(
                    Modifier.size(72.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    bitmap?.let { Image(it.asImageBitmap(), contentDescription = "Logo", Modifier.padding(6.dp).fillMaxSize(), contentScale = ContentScale.Fit) }
                    Box(Modifier.align(Alignment.TopEnd)) {
                        GtIconButton(UiR.drawable.gt_close, "Remove logo", { commit(draft.copy(logos = draft.logos - logo)) })
                    }
                }
            }
            SideButton(onClick = { pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, enabled = logoWork == null) { Text("+ Add logo") }
        }
        com.insula.gramtools.core.ui.WorkBanner(logoWork)
        Text(
            "PNG logos keep their transparency. Brand text styles are built from these fonts and colors, and appear first in the editor's Styles.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun Section(title: String) {
    HorizontalDivider(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Swatch(c: Color, size: androidx.compose.ui.unit.Dp, selected: Boolean = false) {
    Box(
        Modifier.size(size).clip(CircleShape).background(UiColor(c.argb))
            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant, CircleShape),
    )
}


@Composable
private fun FontLine(ref: FontRef, fonts: FontLibrary, sample: String, size: androidx.compose.ui.unit.TextUnit) {
    val family = remember(ref) { fonts.typeface(ref.family, ref.weight, ref.italic)?.let { FontFamily(androidx.compose.ui.text.font.Typeface(it)) } }
    val name = fonts.manifest.families.firstOrNull { it.id == ref.family }?.name ?: "Imported font"
    Text("$sample \u00b7 $name", fontFamily = family, fontSize = size, maxLines = 1)
}

/** A brand font: the family (from the bundled library) and its weight, previewed in place. */
@Composable
private fun FontPicker(label: String, ref: FontRef, fonts: FontLibrary, size: androidx.compose.ui.unit.TextUnit, onPick: (FontRef) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val family = fonts.manifest.families.firstOrNull { it.id == ref.family }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
        Box(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp)).clickable { open = true }.padding(12.dp)) {
                FontLine(ref, fonts, "Aa", size)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                fonts.manifest.families.forEach { f ->
                    val ff = remember(f.id) { fonts.typeface(f.id, 400)?.let { FontFamily(androidx.compose.ui.text.font.Typeface(it)) } }
                    DropdownMenuItem(
                        text = { Text(f.name, fontFamily = ff, fontSize = 18.sp) },
                        onClick = {
                            open = false
                            val w = f.weights.minByOrNull { kotlin.math.abs(it - ref.weight) } ?: 400
                            onPick(FontRef(family = f.id, weight = w))
                        },
                    )
                }
            }
        }
    }
    family?.weights?.takeIf { it.size > 1 }?.let { weights ->
        Row(Modifier.padding(start = 72.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            weights.forEach { w -> Choice(selected = ref.weight == w, onClick = { onPick(ref.copy(weight = w)) }, label = { Text("$w") }) }
        }
    }
}

/** One brand color: swatch, name and hex, the usage note underneath, and its role. */
@Composable
private fun BrandColorRow(bc: BrandColor, open: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (open) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f) else UiColor.Transparent)
            .clickable(onClick = onToggle).padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Over a checkerboard, so a see-through color looks see-through.
        Box(Modifier.size(width = 44.dp, height = 30.dp).clip(shape).checkerboard().background(brushOf(bc.paint)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape))
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(bc.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                Text(
                    if (bc.paint is com.insula.gramtools.core.model.Fill.Solid) {
                        val a = (bc.mainColor.argb ushr 24) * 100 / 255
                        "  #%06X".format(bc.mainColor.argb and 0xFFFFFF) + if (a < 100) " \u00b7 $a%" else ""
                    } else "  Gradient",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
            if (bc.note.isNotBlank()) Text(bc.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
        }
        bc.role?.let { r ->
            Text(
                RoleNames.getValue(r),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

/** Editing one brand color: name, usage note, role, and its Solid or Gradient paint. */
@Composable
private fun BrandColorEditor(
    color: BrandColor,
    onDraft: (BrandColor) -> Unit,
    onCommit: (BrandColor) -> Unit,
    onDelete: () -> Unit,
    onFinish: () -> Unit,
) {
    var roleMenu by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(color.name, { onCommit(color.copy(name = it.take(24))) }, label = { Text("Name") }, singleLine = true, modifier = Modifier.weight(1f))
            Box {
                SideButton(onClick = { roleMenu = true }) { Text(color.role?.let { RoleNames.getValue(it) } ?: "No role") }
                DropdownMenu(expanded = roleMenu, onDismissRequest = { roleMenu = false }) {
                    DropdownMenuItem(text = { Text("No role") }, onClick = { roleMenu = false; onCommit(color.copy(role = null)) })
                    ColorRole.entries.forEach { r ->
                        DropdownMenuItem(text = { Text(RoleNames.getValue(r)) }, onClick = { roleMenu = false; onCommit(color.copy(role = r)) })
                    }
                }
            }
        }
        OutlinedTextField(
            color.note, { onCommit(color.copy(note = it.take(200))) },
            label = { Text("How it's used") },
            placeholder = { Text("e.g. Every slide background. Never pure black.") },
            minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth(),
        )
        com.insula.gramtools.core.ui.FillEditor(
            fill = color.paint,
            onDrag = { f -> onDraft(color.copy(paint = f)) },
            onDragEnd = onFinish,
            onSet = { f -> onCommit(color.copy(paint = f)) },
        )
        SideButton(onClick = onDelete) { Text("Delete this color") }
    }
}

/** Previews any paint (solid or gradient) in a swatch. */
private fun brushOf(f: com.insula.gramtools.core.model.Fill): androidx.compose.ui.graphics.Brush = when (f) {
    is com.insula.gramtools.core.model.Fill.Solid -> androidx.compose.ui.graphics.SolidColor(UiColor(f.color.argb))
    is com.insula.gramtools.core.model.Fill.LinearGradient -> androidx.compose.ui.graphics.Brush.horizontalGradient(f.stops.map { UiColor(it.color.argb) })
    is com.insula.gramtools.core.model.Fill.RadialGradient -> androidx.compose.ui.graphics.Brush.radialGradient(f.stops.map { UiColor(it.color.argb) })
    is com.insula.gramtools.core.model.Fill.SweepGradient -> androidx.compose.ui.graphics.Brush.sweepGradient(f.stops.map { UiColor(it.color.argb) })
    else -> androidx.compose.ui.graphics.SolidColor(UiColor(0xFFCCCCCC))
}

/** A light checkerboard behind see-through colors. */
private fun Modifier.checkerboard(): Modifier = drawBehind {
    val cell = 5.dp.toPx()
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < size.width) {
            drawRect(UiColor(0xFFDADADF), androidx.compose.ui.geometry.Offset(x, y), androidx.compose.ui.geometry.Size(cell, cell))
            x += 2 * cell
        }
        y += cell
        row++
    }
}

/**
 * Problems that make designs hard to read: a role color that is mostly see-through, or text
 * whose color is too close to the background's (contrast under 3:1).
 */
@Composable
private fun BrandWarnings(kit: BrandKit) {
    val warnings = buildList {
        kit.namedColors.filter { it.role != null && it.paint is com.insula.gramtools.core.model.Fill.Solid }.forEach { c ->
            val a = (c.mainColor.argb ushr 24) * 100 / 255
            if (a < 60) add("\u201c${c.name}\u201d (${RoleNames.getValue(c.role!!)}) is only $a% visible, so anything using it will be see-through.")
        }
        val text = kit.roleColor(ColorRole.TEXT)
        val bg = kit.roleColor(ColorRole.BACKGROUND)
        if (text != null && bg != null) {
            val ratio = contrast(text.argb, bg.argb)
            if (ratio < 3.0) add("Text and Background colors are hard to tell apart (contrast %.1f:1; aim for 4.5:1 or more).".format(ratio))
        }
    }
    warnings.forEach { w ->
        Text(
            w,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.errorContainer).padding(10.dp),
        )
    }
}

/** WCAG contrast ratio between two colors (opacity ignored). */
private fun contrast(a: Int, b: Int): Double {
    fun lum(c: Int): Double {
        fun ch(v: Int): Double { val x = v / 255.0; return if (x <= 0.03928) x / 12.92 else Math.pow((x + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch((c shr 16) and 0xFF) + 0.7152 * ch((c shr 8) and 0xFF) + 0.0722 * ch(c and 0xFF)
    }
    val l1 = lum(a)
    val l2 = lum(b)
    return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
}
