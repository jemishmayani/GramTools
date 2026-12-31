package com.insula.gramtools.feature.carousel

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.withScale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.stillAt
import com.insula.gramtools.core.render.DocumentRenderer
import com.insula.gramtools.core.render.SyncImageSource
import com.insula.gramtools.core.render.TypefaceSource
import com.insula.gramtools.core.storage.LoadResult
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.SegmentedToggle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.insula.gramtools.core.ui.R as UiR

/** Slides drawn for the preview, at most this wide (pixels). */
private const val PREVIEW_PX = 1080f

private class Preview(val project: Project, val slides: List<Bitmap?>, val renderer: DocumentRenderer) {
    val animated: Boolean get() = project.timeline.durationMs > 0L
}

/**
 * Swipe preview: the carousel as Instagram shows it, one slide at a time with page dots, drawn
 * exactly as it will be shared (no placeholder marks). A second tab shows the first slide as it
 * appears on the profile grid (its center 3:4).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarouselPreviewScreen(
    projectId: String,
    storage: ProjectStorage,
    typefaces: TypefaceSource?,
    onBack: () -> Unit,
) {
    // Slides drawn so far, of how many, for the bar while the preview is being made.
    val drawn = remember { androidx.compose.runtime.mutableStateOf(0 to 0) }
    val preview by produceState<Preview?>(null, projectId) {
        value = withContext(Dispatchers.IO) {
            val project = (storage.load(projectId) as? LoadResult.Loaded)?.project ?: return@withContext null
            val renderer = DocumentRenderer().apply {
                fonts = typefaces
                images = SyncImageSource(storage.assetsDir(projectId))
                videos = com.insula.gramtools.core.media.SyncClipFrames(storage.assetsDir(projectId))
                showPlaceholders = false
            }
            val count = project.slides.size
            drawn.value = 0 to count
            // Slides that aren't playing, and the profile grid, show the cover's moment.
            val still = project.stillAt(project.coverMs)
            Preview(project, project.slides.indices.map { i -> runCatching { draw(renderer, still, i) }.getOrNull().also { drawn.value = i + 1 to count } }, renderer)
        }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    // Clips and music play in step with the preview (frames from the players while playing).
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val media = remember(projectId) { com.insula.gramtools.core.media.MediaPlayback(context.applicationContext, storage.assetsDir(projectId)) }
    val frames = remember(projectId) { com.insula.gramtools.core.media.ClipFrames(storage.assetsDir(projectId), scope) }
    androidx.compose.runtime.DisposableEffect(media) {
        onDispose {
            media.release()
            frames.release()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Preview") },
                navigationIcon = { com.insula.gramtools.core.ui.PopIconButton(UiR.drawable.gt_arrow_back, "Back", onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            SegmentedToggle(listOf("Swipe", "Profile grid"), selected = tab, onSelect = { tab = it }, modifier = Modifier.padding(vertical = 8.dp))
            val p = preview
            if (p == null) {
                val (done, total) = drawn.value
                com.insula.gramtools.core.ui.LoadingBar(
                    if (total > 1) "Drawing slides \u00b7 ${(done + 1).coerceAtMost(total)} of $total" else "Drawing the preview\u2026",
                    Modifier.fillMaxWidth().weight(1f),
                    progress = if (total > 1) done / total.toFloat() else null,
                )
                return@Column
            }
            val aspect = p.project.slideSize.width.toFloat() / p.project.slideSize.height
            if (tab == 0) SwipeView(p, aspect, media, frames) else GridView(p, aspect)
        }
    }
}

private fun draw(renderer: DocumentRenderer, project: Project, index: Int): Bitmap {
    val r = project.slideRect(index)
    val k = minOf(1f, PREVIEW_PX / r.width)
    val bmp = androidx.core.graphics.createBitmap((r.width * k).toInt().coerceAtLeast(1), (r.height * k).toInt().coerceAtLeast(1))
    val c = android.graphics.Canvas(bmp)
    c.scale(k, k)
    renderer.render(c, project, r, timeMs = project.coverMs, pixelScale = k)
    return bmp
}

@Composable
private fun SwipeView(p: Preview, aspect: Float, media: com.insula.gramtools.core.media.MediaPlayback, frames: com.insula.gramtools.core.media.ClipFrames) {
    val pager = rememberPagerState { p.slides.size }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        // Animated designs play live, from the start each time a slide comes into view, looping.
        val time = remember { androidx.compose.runtime.mutableLongStateOf(0L) }
        var paused by remember { androidx.compose.runtime.mutableStateOf(false) }
        if (p.animated) {
            androidx.compose.runtime.LaunchedEffect(pager.currentPage, paused) {
                if (paused) return@LaunchedEffect
                var last = androidx.compose.runtime.withFrameNanos { it }
                while (true) {
                    androidx.compose.runtime.withFrameNanos { now ->
                        // At the pace of the sound, as in the editor: the picture waits for it to start and never runs ahead.
                        time.longValue = (time.longValue + media.step((now - last) / 1_000_000L)) % (p.project.timeline.durationMs + 1)
                        last = now - (now - last) % 1_000_000L
                        media.sync(p.project, time.longValue, playing = true)
                    }
                }
            }
            androidx.compose.runtime.LaunchedEffect(pager.currentPage) { time.longValue = 0L }
            androidx.compose.runtime.LaunchedEffect(paused) {
                frames.playback = if (paused) null else media.frames
                if (paused) media.pause()
            }
            androidx.compose.runtime.DisposableEffect(Unit) { onDispose { media.pause() } }
            // Leaving the app pauses the preview, sound included.
            val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
            androidx.compose.runtime.DisposableEffect(lifecycle) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) paused = true }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().aspectRatio(aspect)) { i ->
            if (p.animated && i == pager.currentPage) LiveSlide(p, i, time, frames, Modifier.fillMaxSize())
            else SlideImage(p.slides.getOrNull(i), "Slide ${i + 1}", Modifier.fillMaxSize())
        }
        if (p.animated) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                GtIconButton(if (paused) UiR.drawable.gt_play_arrow else UiR.drawable.gt_pause, if (paused) "Play" else "Pause", { paused = !paused })
                GtIconButton(UiR.drawable.gt_replay, "Play from the start", { time.longValue = 0L; paused = false })
            }
        }
        Spacer(Modifier.height(12.dp))
        // Page dots, as on Instagram.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(p.slides.size) { i ->
                Box(
                    Modifier.size(if (i == pager.currentPage) 8.dp else 6.dp).clip(CircleShape)
                        .background(if (i == pager.currentPage) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
        Text("${pager.currentPage + 1} / ${p.slides.size}", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
    }
}

/** The profile grid: tiles are 3:4, so the first slide shows its middle (sides or top and bottom trimmed). */
@Composable
private fun GridView(p: Preview, aspect: Float) {
    Text(
        "On your profile, the first slide appears as a 3:4 tile (its middle). The other tiles are your earlier posts.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 12.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        repeat(3) { i ->
            Box(Modifier.weight(1f).aspectRatio(3f / 4f).background(MaterialTheme.colorScheme.surfaceVariant)) {
                if (i == 0) SlideImage(p.slides.firstOrNull(), "First slide on the profile grid", Modifier.fillMaxSize())
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    Text("Full first slide (${if (aspect > 0.75f) "sides" else "top and bottom"} trimmed in the grid)", style = MaterialTheme.typography.labelMedium)
    Box(Modifier.padding(top = 6.dp).fillMaxWidth(0.6f).aspectRatio(aspect)) {
        SlideImage(p.slides.firstOrNull(), "First slide", Modifier.fillMaxSize())
    }
}

/** One slide drawn live at [time] (animation playing). */
@Composable
private fun LiveSlide(p: Preview, index: Int, time: androidx.compose.runtime.State<Long>, frames: com.insula.gramtools.core.media.ClipFrames, modifier: Modifier) {
    // Redraw when a paused clip's exact frame arrives.
    val frameVersion = frames.version.collectAsState()
    androidx.compose.foundation.Canvas(modifier) {
        if (frameVersion.value < 0) return@Canvas
        val r = p.project.slideRect(index)
        val k = size.width / r.width
        drawIntoCanvas { c ->
            c.nativeCanvas.withScale(k, k) {
                p.renderer.videos = frames
                p.renderer.render(this, p.project, r, timeMs = time.value, pixelScale = k, interactive = true, animate = true)
            }
        }
    }
}

@Composable
private fun SlideImage(bmp: Bitmap?, description: String, modifier: Modifier) {
    if (bmp == null) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        return
    }
    val image = remember(bmp) { bmp.asImageBitmap() }
    Image(image, contentDescription = description, modifier = modifier, contentScale = ContentScale.Crop)
}
