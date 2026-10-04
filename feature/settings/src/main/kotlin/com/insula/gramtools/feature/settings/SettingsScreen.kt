package com.insula.gramtools.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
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
import com.insula.gramtools.core.storage.MetricSummary
import com.insula.gramtools.core.storage.PerfLog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    onOpenLicenses: () -> Unit,
    onBack: () -> Unit,
) {
    val theme by settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
    val scope = rememberCoroutineScope()
    Scaffold(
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
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(
                "Licenses",
                Modifier.fillMaxWidth().clickable(onClick = onOpenLicenses).padding(horizontal = 24.dp, vertical = 16.dp),
            )
            // Tapping the version 5 times reveals the performance readout (Phase 0 acceptance check).
            Text(
                "Version $versionName",
                Modifier
                    .fillMaxWidth()
                    .clickable { versionTaps++ }
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (versionTaps >= 5) PerformanceSection(perfLog)
            if (performance != null) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                PerformanceSection(performance, isDebugBuild)
            }
        }
    }
}

/** Phase 0 acceptance readout. Medians of the last 10 samples against the spec's targets. */
@Composable
private fun PerformanceSection(performance: PerformanceLog, isDebugBuild: Boolean) {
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
        val pct = data.slowFramePercent
        val framesOk = data.editorFrames > 0 && pct < 5.0
        Text(
            if (data.editorFrames == 0L) "Slow editor frames: no data yet"
            else "Slow editor frames: ${"%.1f".format(pct)}% of ${data.editorFrames} (target < 5%) ${if (framesOk) "✓" else "✗"}",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
        TextButton(onClick = performance::reset, modifier = Modifier.padding(top = 4.dp)) { Text("Reset measurements") }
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
fun LicensesScreen(onBack: () -> Unit) {
    val resources = LocalResources.current
    val interLicense = remember(resources) {
        resources.openRawResource(UiR.raw.inter_ofl).bufferedReader().use { it.readText() }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { GtIconButton(UiR.drawable.gt_arrow_back, "Back", onBack) },
                title = { Text("Licenses") },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text("Inter", style = MaterialTheme.typography.titleMedium)
            Text("SIL Open Font License 1.1", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(interLicense, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
            Text("Material Symbols", style = MaterialTheme.typography.titleMedium)
            Text(
                "Icons by Google, licensed under the Apache License, Version 2.0. https://www.apache.org/licenses/LICENSE-2.0",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

private data class Target(val label: String, val limit: Double, val unit: String)

private val Targets = mapOf(
    PerfLog.COLD_START_MS to Target("Cold start", 1500.0, "ms"),
    PerfLog.OPEN_PROJECT_MS to Target("Open project", 500.0, "ms"),
    PerfLog.SLOW_FRAME_PCT to Target("Slow editor frames", 5.0, "%"),
)

@Composable
private fun PerformanceSection(perfLog: PerfLog) {
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf<List<MetricSummary>>(emptyList()) }
    var monitorFrames by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    LaunchedEffect(refresh) {
        withContext(Dispatchers.IO) {
            summary = perfLog.summary()
            monitorFrames = perfLog.isFrameMonitoringEnabled
        }
    }

    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    SectionLabel("Performance (median of last 10)")
    Column(Modifier.padding(horizontal = 24.dp)) {
        Targets.forEach { (metric, target) ->
            val m = summary.firstOrNull { it.metric == metric }
            val text = if (m == null) {
                "${target.label}: no data yet"
            } else {
                val pass = if (m.median <= target.limit) "PASS" else "FAIL"
                "${target.label}: %.1f %s (target ≤ %.0f, max %.1f, %d runs) %s"
                    .format(m.median, target.unit, target.limit, m.max, m.samples, pass)
            }
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 4.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            Text("Measure editor frames", Modifier.weight(1f))
            Switch(checked = monitorFrames, onCheckedChange = { on ->
                monitorFrames = on
                scope.launch(Dispatchers.IO) { perfLog.setFrameMonitoring(on) }
            })
        }
        Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { refresh++ }) { Text("Refresh") }
            OutlinedButton(onClick = {
                scope.launch {
                    withContext(Dispatchers.IO) { perfLog.clear() }
                    refresh++
                }
            }) { Text("Clear") }
        }
    }
}
