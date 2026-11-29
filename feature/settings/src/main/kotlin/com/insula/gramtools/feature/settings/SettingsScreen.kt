package com.insula.gramtools.feature.settings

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
import androidx.compose.material3.HorizontalDivider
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
import com.insula.gramtools.core.ui.GtIconButton
import kotlinx.coroutines.launch
import com.insula.gramtools.core.ui.R as UiR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    versionName: String,
    performance: PerformanceLog?,
    isDebugBuild: Boolean,
    onCreateTestProject: ((texts: Boolean) -> Unit)? = null,
    importedFonts: com.insula.gramtools.core.fonts.ImportedFonts? = null,
    onOpenLicenses: () -> Unit,
    onBack: () -> Unit,
) {
    val theme by settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.LIGHT)
    val scope = rememberCoroutineScope()
    val snackbar = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    Scaffold(
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                navigationIcon = { GtIconButton(UiR.drawable.gt_arrow_back, "Back", onBack) },
                title = { Text("Settings") },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
            SectionLabel("Theme")
            ThemeMode.entries.forEach { mode ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected = mode == theme, role = Role.RadioButton) {
                            scope.launch { settings.setThemeMode(mode) }
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = mode == theme, onClick = null, modifier = Modifier.padding(12.dp))
                    Text(mode.label())
                }
            }
            if (importedFonts != null) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionLabel("Fonts")
                FontsSection(importedFonts) { msg -> scope.launch { snackbar.showSnackbar(msg) } }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionLabel("Editing")
            val fingerTaps by settings.fingerTaps.collectAsStateWithLifecycle(initialValue = false)
            Row(
                Modifier
                    .fillMaxWidth()
                    .toggleable(value = fingerTaps, role = Role.Switch) { on -> scope.launch { settings.setFingerTaps(on) } }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Tap with fingers to undo")
                    Text(
                        "Tap the design with two fingers to undo, three to redo",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                androidx.compose.material3.Switch(checked = fingerTaps, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SectionLabel("Toolbar order")
            ToolbarOrderSection(settings)
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                "Licenses",
                Modifier.fillMaxWidth().clickable(onClick = onOpenLicenses).padding(horizontal = 24.dp, vertical = 16.dp),
            )
            Text(
                "Version $versionName",
                Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (performance != null) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                PerformanceSection(performance, isDebugBuild, onCreateTestProject)
            }
        }
    }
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
        androidx.compose.material3.OutlinedButton(onClick = performance::reset, modifier = Modifier.padding(top = 4.dp)) { Text("Reset measurements") }
        onCreateTestProject?.let { create ->
            androidx.compose.material3.OutlinedButton(onClick = { create(false) }) { Text("Create 50-shape test project") }
            androidx.compose.material3.OutlinedButton(onClick = { create(true) }) { Text("Create 20-text test project") }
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
    val bricolageLicense = remember(resources) {
        resources.openRawResource(UiR.raw.bricolage_ofl).bufferedReader().use { it.readText() }
    }
    var expanded by remember { mutableStateOf<String?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { GtIconButton(UiR.drawable.gt_arrow_back, "Back", onBack) },
                title = { Text("Licenses") },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text("Bricolage Grotesque (app interface)", style = MaterialTheme.typography.titleMedium)
            Text("SIL Open Font License 1.1", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(bricolageLicense, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
            Text("Inter (the default font for designs)", style = MaterialTheme.typography.titleMedium)
            Text("SIL Open Font License 1.1", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(interLicense, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
            Text("Material Symbols", style = MaterialTheme.typography.titleMedium)
            Text(
                "Icons by Google, licensed under the Apache License, Version 2.0. https://www.apache.org/licenses/LICENSE-2.0",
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
