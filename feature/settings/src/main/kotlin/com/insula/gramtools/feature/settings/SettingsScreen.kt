package com.insula.gramtools.feature.settings

import androidx.compose.animation.togetherWith
import com.insula.gramtools.core.ui.Pop
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.storage.AppSettings
import com.insula.gramtools.core.fonts.FontLibrary
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.insula.gramtools.core.storage.PerformanceLog
import com.insula.gramtools.core.storage.ThemeMode
import com.insula.gramtools.core.ui.SideButton
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.PopCard
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import com.insula.gramtools.core.ui.R as UiR

/** The pages of Settings: the main page and the longer lists it opens. */
private enum class SettingsPage(val title: String) {
    MAIN("Settings"), FONTS("Your fonts"), TOOLBAR("Toolbar order"), PERFORMANCE("Performance"),
    BACKUP("Back up and restore")
}

/**
 * Settings, in five groups: Your designs (backup), Look (theme), Your brand (Brand kits, fonts),
 * Editor (finger taps, toolbar order) and Help and about (tips, licenses, updates, version, performance). Longer lists open a
 * page of their own; Back returns to the main page.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    versionName: String,
    performance: PerformanceLog?,
    isDebugBuild: Boolean,
    onCreateTestProject: ((texts: Boolean) -> Unit)? = null,
    importedFonts: com.insula.gramtools.core.fonts.ImportedFonts? = null,
    backups: com.insula.gramtools.core.storage.Backups? = null,
    /** For how much space the designs take. */
    storage: com.insula.gramtools.core.storage.ProjectStorage? = null,
    /** Looks for newer versions of the app. */
    updates: com.insula.gramtools.core.storage.Updates? = null,
    /** Opens at Back up and restore (from Home's reminder); Back then leaves Settings. */
    openBackup: Boolean = false,
    onOpenLicenses: () -> Unit,
    onOpenBrandKits: () -> Unit = {},
    onBack: () -> Unit,
) {
    val theme by settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.LIGHT)
    val scope = rememberCoroutineScope()
    val snackbar = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(if (openBackup) SettingsPage.BACKUP else SettingsPage.MAIN) }
    fun leavePage() { if (page == SettingsPage.MAIN || openBackup) onBack() else page = SettingsPage.MAIN }
    androidx.activity.compose.BackHandler(enabled = page != SettingsPage.MAIN) { leavePage() }
    // A big title that folds into the bar as the page is scrolled, as in the phone's own settings.
    val topBar = androidx.compose.material3.TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    androidx.compose.runtime.LaunchedEffect(page) { topBar.state.heightOffset = 0f }
    Scaffold(
        modifier = Modifier.nestedScroll(topBar.nestedScrollConnection),
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
        topBar = {
            androidx.compose.material3.LargeTopAppBar(
                navigationIcon = {
                    com.insula.gramtools.core.ui.PopIconButton(
                        UiR.drawable.gt_arrow_back, "Back",
                        ::leavePage,
                    )
                },
                title = { Text(page.title) },
                scrollBehavior = topBar,
            )
        },
    ) { padding ->
        // Sub-pages slide in from the right and back out, like screens; the main page keeps its place.
        val mainScroll = rememberScrollState()
        androidx.compose.animation.AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize().padding(padding),
            transitionSpec = {
                val forward = targetState != SettingsPage.MAIN
                val motion = com.insula.gramtools.core.ui.Motion
                (androidx.compose.animation.slideInHorizontally(motion.medium()) { if (forward) it / 4 else -it / 4 } + androidx.compose.animation.fadeIn(motion.medium())) togetherWith
                    (androidx.compose.animation.slideOutHorizontally(motion.medium()) { if (forward) -it / 4 else it / 4 } + androidx.compose.animation.fadeOut(motion.quick()))
            },
            label = "settingsPage",
        ) { shown ->
        Column(
            Modifier.fillMaxSize().verticalScroll(if (shown == SettingsPage.MAIN) mainScroll else rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
        ) {
            when (shown) {
                SettingsPage.MAIN -> {
                    if (backups != null) {
                        val last by settings.lastBackup.collectAsStateWithLifecycle(initialValue = null)
                        GroupLabel("Your designs")
                        SettingsGroup {
                            Column(verticalArrangement = GAPS) {
                                SettingsRow("Back up and restore", lastBackupText(last), UiR.drawable.gt_upload_file, Pop.Sky, onClick = { page = SettingsPage.BACKUP })
                                if (storage != null) {
                                    val context = androidx.compose.ui.platform.LocalContext.current
                                    val space by androidx.compose.runtime.produceState<com.insula.gramtools.core.storage.ProjectStorage.Space?>(null) {
                                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { storage.space() }
                                    }
                                    fun size(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
                                    SettingsRow(
                                        "Space used",
                                        space?.let { s ->
                                            (if (s.designs > 0L) "Your designs take ${size(s.designs)}." else "No designs yet.") +
                                                if (s.deleted > 0L) " Recently deleted ones take ${size(s.deleted)}; clear them at the end of Home." else ""
                                        } ?: "Working it out\u2026",
                                        UiR.drawable.gt_folder, Pop.Sky,
                                        onClick = null, chevron = false,
                                    )
                                }
                            }
                        }
                    }

                    GroupLabel("Look")
                    SettingsGroup {
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
                            Text("Theme", style = MaterialTheme.typography.bodyLarge)
                            com.insula.gramtools.core.ui.SegmentedToggle(
                                ThemeMode.entries.map { it.label() }, ThemeMode.entries.indexOf(theme),
                                { i -> scope.launch { settings.setThemeMode(ThemeMode.entries[i]) } },
                            )
                        }
                    }

                    GroupLabel("Your brand")
                    SettingsGroup {
                        Column(verticalArrangement = GAPS) {
                            SettingsRow("Brand kits", "Your colors, fonts and logo for every design", UiR.drawable.gt_palette, Pop.Pink, onClick = onOpenBrandKits)
                            if (importedFonts != null) {
                                val count = remember(page) { importedFonts.list().size }
                                SettingsRow(
                                    "Your fonts",
                                    if (count == 0) "Add your own TTF or OTF fonts" else if (count == 1) "1 font added" else "$count fonts added",
                                    UiR.drawable.gt_title, Pop.Pink,
                                    onClick = { page = SettingsPage.FONTS },
                                )
                            }
                        }
                    }

                    GroupLabel("Editor")
                    SettingsGroup {
                        Column(verticalArrangement = GAPS) {
                            val fingerTaps by settings.fingerTaps.collectAsStateWithLifecycle(initialValue = false)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .toggleable(value = fingerTaps, role = Role.Switch) { on -> scope.launch { settings.setFingerTaps(on) } }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RowIcon(UiR.drawable.gt_undo, Pop.Lilac)
                                Column(Modifier.weight(1f)) {
                                    Text("Tap with fingers to undo", style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "Tap the design with two fingers to undo, three to redo",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                androidx.compose.material3.Switch(checked = fingerTaps, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
                            }
                            SettingsRow("Toolbar order", "Arrange the editor's tool groups and tools", UiR.drawable.gt_tune, Pop.Lilac, onClick = { page = SettingsPage.TOOLBAR })
                        }
                    }

                    GroupLabel("Help and about")
                    SettingsGroup {
                        Column(verticalArrangement = GAPS) {
                            SettingsRow("Show tips again", "Bring back the one-time tips", UiR.drawable.gt_auto_awesome, Pop.Mint, onClick = {
                                scope.launch {
                                    settings.resetTips()
                                    snackbar.showSnackbar("Tips will show again on Home and in the editor")
                                }
                            }, chevron = false)
                            SettingsRow("Licenses", "Fonts, icons and other parts used by GramTools", UiR.drawable.gt_edit_note, Pop.Mint, onClick = onOpenLicenses)
                            if (performance != null) {
                                SettingsRow("Performance", "Speed measurements, for testing", UiR.drawable.gt_timer, Pop.Mint, onClick = { page = SettingsPage.PERFORMANCE })
                            }
                            if (updates != null) UpdateRows(updates, settings) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
                            SettingsRow("Version", versionName, UiR.drawable.gt_smartphone, Pop.Mint, onClick = null, chevron = false)
                        }
                    }
                }
                SettingsPage.FONTS -> if (importedFonts != null) PopCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        FontsSection(importedFonts) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
                    }
                }
                SettingsPage.TOOLBAR -> PopCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(vertical = 8.dp)) { ToolbarOrderSection(settings) }
                }
                SettingsPage.BACKUP -> if (backups != null) BackupSection(backups, settings)
                SettingsPage.PERFORMANCE -> if (performance != null) PopCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(bottom = 16.dp)) { PerformanceSection(performance, isDebugBuild, onCreateTestProject) }
                }
            }
        }
        }
    }
}

/** A group's name above its card on the main page. */
@Composable
private fun GroupLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp).semantics { heading() },
    )
}

/** The rows that belong together: each on a tile of its own, a sliver apart, rounded as one. */
@Composable
private fun SettingsGroup(rows: @Composable () -> Unit) =
    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)) { rows() }

private val GAPS = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp)

/** One row of a Settings group: its name, a line about it, and an arrow when it opens something. */
@Composable
internal fun SettingsRow(title: String, subtitle: String?, icon: Int, tint: androidx.compose.ui.graphics.Color, onClick: (() -> Unit)?, chevron: Boolean = onClick != null) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(icon, tint)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (chevron) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(UiR.drawable.gt_chevron_right), contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

/** The disc that starts a row: rows are found by their picture before their words are read. */
@Composable
internal fun RowIcon(icon: Int, tint: androidx.compose.ui.graphics.Color) {
    androidx.compose.foundation.layout.Box(
        Modifier.padding(end = 16.dp).size(40.dp).clip(androidx.compose.foundation.shape.CircleShape).background(tint),
        contentAlignment = Alignment.Center,
    ) { androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(icon), contentDescription = null, tint = Pop.Ink, modifier = Modifier.size(20.dp)) }
}

/** Phase 0 acceptance readout. Medians of the last 10 samples against the spec's targets. */
@Composable
private fun PerformanceSection(performance: PerformanceLog, isDebugBuild: Boolean, onCreateTestProject: ((texts: Boolean) -> Unit)?) {
    val data by performance.data.collectAsStateWithLifecycle()
    SectionLabel("Performance")
    Column(Modifier.padding(horizontal = 24.dp)) {
        val device = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE}"
        Text(device, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            if (isDebugBuild) "Debug build: measure with the release build" else "Release build",
            style = MaterialTheme.typography.bodySmall,
            color = if (isDebugBuild) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        MetricRow("Cold start", PerformanceLog.median(data.coldStartsMs), data.coldStartsMs.size, targetMs = 1500)
        MetricRow("Open project", PerformanceLog.median(data.projectOpensMs), data.projectOpensMs.size, targetMs = 500)
        // The target (per the spec): smoothness while dragging, zooming and panning the canvas.
        val gesturePct = data.gestureSlowPercent
        val gestureOk = data.gestureFrames > 0 && gesturePct < 5.0
        Text(
            if (data.gestureFrames == 0L) "Slow frames while editing: no data yet"
            else "Slow frames while editing: ${"%.1f".format(gesturePct)}% of ${data.gestureFrames} (target < 5%) ${if (gestureOk) "✓" else "✗"}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (data.gestureSlowFrames > 0 && data.gestureSlowCauses.isNotEmpty()) CauseLine(data.gestureSlowCauses)
        if (data.gestureFrames > 0 && data.probeCounts.isNotEmpty()) ProbeLine(data.gestureFrames, data.probeCounts, data.probeNanos)
        // For transparency: every editor frame, including panels, sheets, the keyboard and pickers.
        if (data.editorFrames > 0L) {
            Text(
                "All editor frames (incl. panels and transitions): ${"%.1f".format(data.slowFramePercent)}% slow of ${data.editorFrames}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        SideButton(onClick = performance::reset, modifier = Modifier.padding(top = 4.dp)) { Text("Reset measurements") }
        onCreateTestProject?.let { create ->
            SideButton(onClick = { create(false) }) { Text("Create 50-shape test project") }
            SideButton(onClick = { create(true) }) { Text("Create 20-text test project") }
        }
    }
}

@Composable
private fun MetricRow(label: String, medianMs: Long?, samples: Int, targetMs: Long) {
    val text = if (medianMs == null) {
        "$label: no data yet"
    } else {
        "$label: $medianMs ms median of $samples (target ≤ $targetMs) ${if (medianMs <= targetMs) "✓" else "✗"}"
    }
    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp),
    )
}

private fun ThemeMode.label() = when (this) {
    ThemeMode.SYSTEM -> "System"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LicensesScreen(fonts: FontLibrary, onBack: () -> Unit) {
    val resources = LocalResources.current
    val interLicense = remember(resources) {
        resources.openRawResource(UiR.raw.inter_ofl).bufferedReader().use { it.readText() }
    }
    var expanded by remember { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { com.insula.gramtools.core.ui.PopIconButton(UiR.drawable.gt_arrow_back, "Back", onBack) },
                title = { Text("Licenses") },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text("Inter (the default font for designs)", style = MaterialTheme.typography.titleMedium)
            Text("SIL Open Font License 1.1", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(interLicense, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
            Text("Material Symbols", style = MaterialTheme.typography.titleMedium)
            Text(
                "Icons by Google, licensed under the Apache License, Version 2.0. https://www.apache.org/licenses/LICENSE-2.0",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            )
            Text("Removing backgrounds", style = MaterialTheme.typography.titleMedium)
            Text(
                "LiteRT and the MediaPipe interactive segmentation model by Google, licensed under the Apache License, Version 2.0. https://www.apache.org/licenses/LICENSE-2.0",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            )
            Text("Font library", style = MaterialTheme.typography.titleMedium)
            Text("Tap a font to read its license.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            fonts.manifest.families.sortedBy { it.name }.forEach { family ->
                Column(
                    Modifier.fillMaxWidth().clickable { expanded = if (expanded == family.id) null else family.id }.padding(vertical = 10.dp),
                ) {
                    Text(family.name, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        (if (family.license == "OFL-1.1") "SIL Open Font License 1.1" else "Apache License 2.0") +
                            (if (family.copyright.isNotBlank()) " · ${family.copyright}" else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (expanded == family.id) {
                        Text(fonts.licenseText(family), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CauseLine(causes: Map<String, Long>) {
    val total = causes.values.sum().toDouble()
    Text(
        "Slow frames mostly: " + causes.entries.sortedByDescending { it.value }.take(3)
            .joinToString(" · ") { "${it.key} ${(it.value * 100 / total).toInt()}%" },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/**
 * Per editing frame: how often each part rebuilt (ideally 0× for the screen and toolbar, 1× for
 * canvas draw) and the average time of timed work.
 */
@Composable
private fun ProbeLine(frames: Long, counts: Map<String, Long>, nanos: Map<String, Long>) {
    val parts = counts.entries.sortedBy { it.key }.map { (name, n) ->
        val ns = nanos[name]
        if (ns != null && n > 0) "$name ${"%.1f".format(ns / 1e6 / n)} ms" else "$name ${"%.2f".format(n.toDouble() / frames)}×/frame"
    }
    Text(
        "Per editing frame: " + parts.joinToString(" · "),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}
