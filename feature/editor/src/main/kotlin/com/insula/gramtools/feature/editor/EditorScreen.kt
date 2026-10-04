package com.insula.gramtools.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.createSavedStateHandle
import com.insula.gramtools.core.model.Vec2
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.storage.SessionLock
import com.insula.gramtools.core.ui.GtIconButton
import kotlinx.coroutines.CoroutineScope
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
        EditorViewModel(projectId, storage, sessionLock, appScope, performance, createSavedStateHandle())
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
        is EditorState.Ready -> ReadyContent(vm, s.store, snackbar, onBack)
    }
}

@Composable
private fun ReadyContent(
    vm: EditorViewModel,
    store: EditorStore,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
) {
    val project by store.project.collectAsStateWithLifecycle()
    val canUndo by store.canUndo.collectAsStateWithLifecycle()
    val canRedo by store.canRedo.collectAsStateWithLifecycle()
    val viewport by vm.viewport.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            EditorTopBar(
                title = project.name,
                onBack = onBack,
                actions = {
                    GtIconButton(UiR.drawable.gt_palette, "Change background", vm::cycleBackground)
                    GtIconButton(UiR.drawable.gt_undo, "Undo", store::undo, enabled = canUndo)
                    GtIconButton(UiR.drawable.gt_redo, "Redo", store::redo, enabled = canRedo)
                },
            )
        },
        bottomBar = {
            EditorBottomBar {
                GtIconButton(UiR.drawable.gt_fit_screen, "Fit to screen", vm::fit)
                TextButton(onClick = vm::actualSize) {
                    Text(viewport?.let { "${(it.zoom * 100).roundToInt()}%" } ?: "", style = MaterialTheme.typography.labelLarge)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        EditorCanvas(project, viewport, vm, Modifier.fillMaxSize().padding(padding))
    }
}

@Composable
private fun EditorTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GtIconButton(UiR.drawable.gt_arrow_back, "Back", onBack)
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            )
            actions()
        }
    }
}

@Composable
private fun EditorBottomBar(content: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().height(56.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/**
 * The editable canvas: the artboard drawn by the shared renderer, then editor-only overlays
 * (slide boundaries), which never reach thumbnails or exports.
 */
@android.annotation.SuppressLint("UseKtx") // plain save/restore avoids a core-ktx dependency
@Composable
private fun EditorCanvas(project: Project, viewport: Viewport?, vm: EditorViewModel, modifier: Modifier) {
    val renderer = remember { DocumentRenderer() }
    val density = LocalDensity.current
    val margin = with(density) { 24.dp.toPx() }
    val artboardEdge = MaterialTheme.colorScheme.outlineVariant
    val slideLine = MaterialTheme.colorScheme.secondary
    val dash = remember(density) {
        with(density) { PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) }
    }
    val handler = remember(vm) { ViewportGestures(vm) }

    Canvas(
        modifier
            .clipToBounds()
            .onSizeChanged { vm.onViewSize(it.width.toFloat(), it.height.toFloat(), margin) }
            .canvasGestures(handler),
    ) {
        val v = viewport ?: return@Canvas
        val art = project.artboardRect()
        val tl = v.toScreen(Vec2(art.left, art.top))
        val artSize = Size(art.width * v.zoom, art.height * v.zoom)

        val region = v.visibleRegion(size.width, size.height, art)
        if (region != null) {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                val count = native.save()
                native.translate(v.panX + region.left * v.zoom, v.panY + region.top * v.zoom)
                native.scale(v.zoom, v.zoom)
                renderer.render(native, project, region)
                native.restoreToCount(count)
            }
        }
        drawRect(artboardEdge, Offset(tl.x, tl.y), artSize, style = Stroke(1f))
        for (i in 1 until project.slides.size) {
            val x = v.toScreen(Vec2(project.slideRect(i).left, 0f)).x
            drawLine(slideLine, Offset(x, tl.y), Offset(x, tl.y + artSize.height), strokeWidth = 1.5f, pathEffect = dash)
        }
    }
}

/** Step 2 gestures: pinch and two-finger pan, one-finger pan, double-tap fit/100%. */
private class ViewportGestures(private val vm: EditorViewModel) : CanvasGestureHandler {
    override fun onTap(position: Offset) = Unit
    override fun onDoubleTap(position: Offset) = vm.toggleFitAndActualSize(Vec2(position.x, position.y))
    override fun onLongPress(position: Offset) = Unit
    override fun onTransform(centroid: Offset, pan: Offset, zoom: Float) =
        vm.transformViewport(Vec2(centroid.x, centroid.y), pan.x, pan.y, zoom)

    override fun onDragStart(position: Offset): DragSession = object : DragSession {
        var last = position
        override fun onDrag(position: Offset) {
            vm.panViewport(position.x - last.x, position.y - last.y)
            last = position
        }
        override fun onEnd() = Unit
        override fun onCancel() = Unit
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
