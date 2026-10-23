package com.insula.gramtools.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.insula.gramtools.core.editing.SlideEdits
import com.insula.gramtools.core.model.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import com.insula.gramtools.core.ui.R as UiR

/** What the slide strip can ask the editor to do. */
internal class SlideActions(
    val go: (Int) -> Unit,
    val move: (Int, Int) -> Unit,
    val duplicate: (Int) -> Unit,
    val addBlank: (Int) -> Unit,
    val delete: (Int) -> Unit,
    val background: (Int) -> Unit,
    val fromTemplate: (Int) -> Unit,
)

private val ThumbHeight = 64.dp

/**
 * Carousel Studio's slide strip: a live thumbnail per slide (the one in view outlined). Tap to go
 * to a slide, long-press and drag to reorder, ⋯ on the current slide for its actions, + to add.
 */
@Composable
internal fun SlideStrip(
    thumbs: List<Bitmap?>,
    slideCount: Int,
    current: Int,
    aspect: Float,
    actions: SlideActions,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // Keep the slide in view visible in the strip.
    LaunchedEffect(current) { if (current in 0 until slideCount) listState.animateScrollToItem(maxOf(0, current - 1)) }
    val itemWidth = ThumbHeight * aspect
    val stepPx = with(LocalDensity.current) { (itemWidth + 8.dp).toPx() }
    var dragging by remember { mutableStateOf<Int?>(null) }
    var dragX by remember { mutableFloatStateOf(0f) }
    val canAdd = slideCount < SlideEdits.MAX_SLIDES
    Surface(modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        LazyRow(
            state = listState,
            modifier = Modifier.height(ThumbHeight + 16.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items(slideCount, key = { it }) { i ->
                var menu by remember { mutableStateOf(false) }
                val lifted = dragging == i
                Box(
                    Modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            if (lifted) {
                                translationX = dragX
                                scaleX = 1.08f
                                scaleY = 1.08f
                                shadowElevation = 12f
                            }
                        }
                        .size(itemWidth, ThumbHeight)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(
                            if (i == current) 2.dp else 1.dp,
                            if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(8.dp),
                        )
                        .pointerInput(i, slideCount) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragging = i; dragX = 0f },
                                onDrag = { change, amount -> change.consume(); dragX += amount.x },
                                onDragEnd = {
                                    val to = (i + (dragX / stepPx).roundToInt()).coerceIn(0, slideCount - 1)
                                    dragging = null
                                    dragX = 0f
                                    if (to != i) actions.move(i, to)
                                },
                                onDragCancel = { dragging = null; dragX = 0f },
                            )
                        }
                        .clickable(onClickLabel = "Go to slide ${i + 1}") { if (i == current) menu = true else actions.go(i) },
                ) {
                    thumbs.getOrNull(i)?.let { bmp ->
                        val image = remember(bmp) { bmp.asImageBitmap() }
                        Image(image, contentDescription = "Slide ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Text(
                        "${i + 1}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.align(Alignment.BottomStart).padding(3.dp)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 5.dp),
                    )
                    if (i == current) {
                        Icon(
                            painterResource(UiR.drawable.gt_more_horiz), contentDescription = "Slide ${i + 1} actions",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(18.dp)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.85f), RoundedCornerShape(50)),
                        )
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (canAdd) DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; actions.duplicate(i) })
                        if (canAdd) DropdownMenuItem(text = { Text("Add slide before") }, onClick = { menu = false; actions.addBlank(i) })
                        if (canAdd) DropdownMenuItem(text = { Text("Add slide after") }, onClick = { menu = false; actions.addBlank(i + 1) })
                        if (i > 0) DropdownMenuItem(text = { Text("Move left") }, onClick = { menu = false; actions.move(i, i - 1) })
                        if (i < slideCount - 1) DropdownMenuItem(text = { Text("Move right") }, onClick = { menu = false; actions.move(i, i + 1) })
                        DropdownMenuItem(text = { Text("Background for this slide") }, onClick = { menu = false; actions.background(i) })
                        if (slideCount > 1) DropdownMenuItem(text = { Text("Delete slide") }, onClick = { menu = false; actions.delete(i) })
                    }
                }
            }
            item(key = "add") {
                var menu by remember { mutableStateOf(false) }
                Box(
                    Modifier.size(ThumbHeight * 0.75f, ThumbHeight).clip(RoundedCornerShape(8.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        .clickable(enabled = canAdd, onClickLabel = "Add slide") { menu = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(UiR.drawable.gt_add), contentDescription = if (canAdd) "Add slide" else "${SlideEdits.MAX_SLIDES} slides is the most",
                        tint = if (canAdd) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    )
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Blank slide") }, onClick = { menu = false; actions.addBlank(slideCount) })
                        DropdownMenuItem(text = { Text("Copy of slide ${current + 1}") }, onClick = { menu = false; actions.duplicate(current) })
                        DropdownMenuItem(text = { Text("From a template…") }, onClick = { menu = false; actions.fromTemplate(slideCount) })
                    }
                }
            }
        }
    }
}

/** A template shown in the "From a template" picker. */
internal class TemplateChoice(val id: String, val name: String, val slides: Int, val load: suspend () -> Pair<Project, java.io.File?>?)

/**
 * "Add slide → From a template": pick a template, then one of its slides (shown in the active
 * brand). [onPick] gets the design (already in the brand), the slide and where its photos are.
 */
@Composable
internal fun TemplateSlidePicker(
    choices: List<TemplateChoice>,
    draw: (Project, Int) -> Bitmap?,
    onPick: (Project, Int, java.io.File?) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by remember { mutableStateOf<TemplateChoice?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(chosen?.let { "Pick a slide from “${it.name}”" } ?: "Add a slide from a template") },
        text = {
            val c = chosen
            if (c == null) {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    choices.forEach { t ->
                        Text(
                            t.name + if (t.slides > 1) "  ·  ${t.slides} slides" else "",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable { chosen = t }.padding(vertical = 10.dp),
                        )
                    }
                }
            } else {
                val loaded by produceState<Pair<Project, java.io.File?>?>(null, c) { value = withContext(Dispatchers.IO) { c.load() } }
                val design = loaded
                if (design == null) Text("Loading…")
                else {
                    val pictures by produceState<List<Bitmap?>>(emptyList(), design) {
                        value = withContext(Dispatchers.Default) { design.first.slides.indices.map { draw(design.first, it) } }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        design.first.slides.indices.forEach { i ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.width(96.dp).aspectRatio(design.first.slideSize.width.toFloat() / design.first.slideSize.height)
                                        .clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                        .clickable { onPick(design.first, i, design.second) },
                                ) {
                                    pictures.getOrNull(i)?.let { bmp ->
                                        val image = remember(bmp) { bmp.asImageBitmap() }
                                        Image(image, contentDescription = "Slide ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    }
                                }
                                Text("${i + 1}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { if (chosen != null) chosen = null else onDismiss() }) { Text(if (chosen != null) "Back" else "Cancel") }
        },
    )
}
