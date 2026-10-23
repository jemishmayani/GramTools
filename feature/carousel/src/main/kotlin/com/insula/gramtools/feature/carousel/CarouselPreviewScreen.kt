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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.Project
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

private class Preview(val project: Project, val slides: List<Bitmap?>)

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
    val preview by produceState<Preview?>(null, projectId) {
        value = withContext(Dispatchers.IO) {
            val project = (storage.load(projectId) as? LoadResult.Loaded)?.project ?: return@withContext null
            val renderer = DocumentRenderer().apply {
                fonts = typefaces
                images = SyncImageSource(storage.assetsDir(projectId))
                showPlaceholders = false
            }
            Preview(project, project.slides.indices.map { i -> runCatching { draw(renderer, project, i) }.getOrNull() })
        }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Preview") },
                navigationIcon = { GtIconButton(UiR.drawable.gt_arrow_back, "Back", onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            SegmentedToggle(listOf("Swipe", "Profile grid"), selected = tab, onSelect = { tab = it }, modifier = Modifier.padding(vertical = 8.dp))
            val p = preview
            if (p == null) {
                Text("Drawing slides…", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(16.dp))
                return@Column
            }
            val aspect = p.project.slideSize.width.toFloat() / p.project.slideSize.height
            if (tab == 0) SwipeView(p, aspect) else GridView(p, aspect)
        }
    }
}

private fun draw(renderer: DocumentRenderer, project: Project, index: Int): Bitmap {
    val r = project.slideRect(index)
    val k = minOf(1f, PREVIEW_PX / r.width)
    val bmp = androidx.core.graphics.createBitmap((r.width * k).toInt().coerceAtLeast(1), (r.height * k).toInt().coerceAtLeast(1))
    val c = android.graphics.Canvas(bmp)
    c.scale(k, k)
    renderer.render(c, project, r, pixelScale = k)
    return bmp
}

@Composable
private fun SwipeView(p: Preview, aspect: Float) {
    val pager = rememberPagerState { p.slides.size }
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().aspectRatio(aspect)) { i ->
            SlideImage(p.slides.getOrNull(i), "Slide ${i + 1}", Modifier.fillMaxSize())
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

@Composable
private fun SlideImage(bmp: Bitmap?, description: String, modifier: Modifier) {
    if (bmp == null) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
        return
    }
    val image = remember(bmp) { bmp.asImageBitmap() }
    Image(image, contentDescription = description, modifier = modifier, contentScale = ContentScale.Crop)
}
