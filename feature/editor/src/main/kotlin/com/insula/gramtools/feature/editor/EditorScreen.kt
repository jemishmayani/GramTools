package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.render.DocumentRenderer
import com.insula.gramtools.core.storage.PerformanceLog
import com.insula.gramtools.core.storage.PerfLog
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.ui.FrameMonitor
import android.os.SystemClock
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.insula.gramtools.core.storage.SessionLock
import com.insula.gramtools.core.ui.GtIconButton
import kotlinx.coroutines.CoroutineScope
import kotlin.math.min
import com.insula.gramtools.core.ui.R as UiR

@Composable
fun EditorScreen(
    projectId: String,
    storage: ProjectStorage,
    sessionLock: SessionLock,
    appScope: CoroutineScope,
    performance: PerformanceLog?,
    onBack: () -> Unit,
) {
    val vm: EditorViewModel = viewModel(key = projectId) {
        EditorViewModel(projectId, storage, sessionLock, appScope, performance)
    }
    if (performance != null) FrameMetricsRecorder(performance)
    val state by vm.state.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.flush() }
    LaunchedEffect(notice) {
        notice?.let {
            snackbar.showSnackbar(it)
            vm.noticeShown()
        }
    }

    when (val s = state) {
        EditorState.Loading -> Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        is EditorState.Failed -> FailedContent(s.message, onBack)
        is EditorState.Ready -> {
            ReadyContent(s.store, snackbar, onBack, vm::cycleBackground)
            // Project open: screen opened until the loaded artboard is drawn.
            LaunchedEffect(Unit) {
                withFrameNanos { }
                val ms = SystemClock.uptimeMillis() - openedAt
                withContext(Dispatchers.IO) { perfLog.record(PerfLog.OPEN_PROJECT_MS, ms.toDouble()) }
            }
            if (monitorFrames) {
                FrameMonitor { frames, slow ->
                    if (frames >= 60) {
                        appScope.launch(Dispatchers.IO) {
                            perfLog.record(PerfLog.SLOW_FRAME_PCT, slow * 100.0 / frames)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReadyContent(
    store: EditorStore,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onCycleBackground: () -> Unit,
) {
    val project by store.project.collectAsStateWithLifecycle()
    val canUndo by store.canUndo.collectAsStateWithLifecycle()
    val canRedo by store.canRedo.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { GtIconButton(UiR.drawable.gt_arrow_back, "Back", onBack) },
                title = {
                    Text(project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                actions = {
                    GtIconButton(UiR.drawable.gt_palette, "Change background", onCycleBackground)
                    GtIconButton(UiR.drawable.gt_undo, "Undo", store::undo, enabled = canUndo)
                    GtIconButton(UiR.drawable.gt_redo, "Redo", store::redo, enabled = canRedo)
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        ArtboardView(project, Modifier.fillMaxSize().padding(padding).padding(24.dp))
    }
}

/** Shows the whole artboard fitted to the available space, drawn by the shared renderer. */
@android.annotation.SuppressLint("UseKtx") // plain save/restore avoids a core-ktx dependency
@Composable
private fun ArtboardView(project: Project, modifier: Modifier) {
    val renderer = remember { DocumentRenderer() }
    Canvas(modifier) {
        val artW = project.artboardWidth.toFloat()
        val artH = project.artboardHeight.toFloat()
        val scale = min(size.width / artW, size.height / artH)
        val left = (size.width - artW * scale) / 2f
        val top = (size.height - artH * scale) / 2f
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val count = native.save()
            native.translate(left, top)
            native.scale(scale, scale)
            renderer.render(native, project, project.artboardRect())
            native.restoreToCount(count)
        }
    }
}

@Composable
private fun FailedContent(message: String, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onBack) { Text("Back") }
    }
}

/** Counts editor frames slower than one 60 Hz frame while the editor is on screen. */
@Composable
private fun FrameMetricsRecorder(performance: PerformanceLog) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        var total = 0L
        var slow = 0L
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            total++
            if (metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION) > PerformanceLog.SLOW_FRAME_NS) slow++
        }
        window?.addOnFrameMetricsAvailableListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        onDispose {
            runCatching { window?.removeOnFrameMetricsAvailableListener(listener) }
            if (total > 0) performance.recordFrames(total, slow)
        }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
