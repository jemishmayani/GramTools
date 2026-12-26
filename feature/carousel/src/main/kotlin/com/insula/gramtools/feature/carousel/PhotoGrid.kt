package com.insula.gramtools.feature.carousel

import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.PhotoFilter
import com.insula.gramtools.core.render.ImageDecoding
import com.insula.gramtools.core.ui.FilterChooser
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.Motion
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.PopButton
import com.insula.gramtools.core.ui.PopCard
import com.insula.gramtools.core.ui.PopIconButton
import com.insula.gramtools.core.ui.asColorFilter
import com.insula.gramtools.core.ui.popBorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.insula.gramtools.core.ui.R as UiR

/** A photo or video picked for a carousel: where it came from and the copy of it. [key] tells two of the same picture apart. */
internal class PickedItem(val key: String, val uri: String, val asset: Asset, /** Its colors in what's made. */ val filter: PhotoFilter? = null) {
    val video: Boolean get() = asset.type == AssetType.VIDEO

    fun with(filter: PhotoFilter?) = PickedItem(key, uri, asset, filter)
}

/** A small picture of [asset] (a video's first moment), or null until it's read. */
@Composable
internal fun picture(dir: File, asset: Asset, side: Int): State<Bitmap?> = produceState<Bitmap?>(null, asset.fileName, side) {
    value = withContext(Dispatchers.IO) {
        if (asset.type == AssetType.VIDEO) com.insula.gramtools.core.media.SyncClipFrames(dir).frame(asset, 0L, side, side)
        else runCatching { ImageDecoding.decode(File(dir, asset.fileName), ImageDecoding.sampleSize(asset.width, asset.height, side, side)) }.getOrNull()
    }
}

/** [picture], fading in when it has been read, and over the one before it rather than after a gap. */
@Composable
private fun FadingPicture(picture: Bitmap?, says: String?, scale: ContentScale, filter: PhotoFilter?) {
    var shown by remember { mutableStateOf(picture) }
    if (picture != null) shown = picture
    val colors = remember(filter) { filter.asColorFilter() }
    Crossfade(shown, animationSpec = Motion.medium(), label = "picture") { b ->
        if (b != null) Image(remember(b) { b.asImageBitmap() }, says, Modifier.fillMaxSize(), contentScale = scale, colorFilter = colors)
    }
}

/**
 * The picked photos and videos in the order they'll play, numbered. Hold one, then drag it to another
 * place: the others make room ([onMove] when it's let go). Tap one to see it big ([onLook]), or its
 * cross to leave it out ([onRemove]). The last tile adds more ([onAdd]) while [canAdd].
 */
@Composable
internal fun PhotoGrid(
    items: List<PickedItem>, dir: File, enabled: Boolean, canAdd: Boolean,
    onMove: (Int, Int) -> Unit, onRemove: (Int) -> Unit, onLook: (Int) -> Unit, onAdd: () -> Unit,
) {
    // Nothing picked yet: one wide button.
    if (items.isEmpty()) {
        PopCard(Modifier.fillMaxWidth(), color = Pop.Sky, onClick = onAdd.takeIf { enabled }) {
            Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(UiR.drawable.gt_add_photo_alternate), null, Modifier.size(32.dp))
                Text("Pick photos and videos", style = MaterialTheme.typography.titleMedium)
            }
        }
        return
    }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / 92.dp).toInt().coerceIn(3, 8)
        val gap = 8.dp
        val tileW = (maxWidth - gap * (columns - 1)) / columns
        val tileH = tileW * 4 / 3
        val stepX = with(density) { (tileW + gap).toPx() }
        val stepY = with(density) { (tileH + gap).toPx() }
        // The order while one is held: the others move out of its way at once.
        var shown by remember(items) { mutableStateOf(items) }
        var held by remember { mutableStateOf<String?>(null) }
        var finger by remember { mutableStateOf(Offset.Zero) }
        var grasp by remember { mutableStateOf(Offset.Zero) }
        // Letting go of a held one isn't a tap on it.
        var justHeld by remember { mutableStateOf(false) }
        val latest by rememberUpdatedState(items)
        val move by rememberUpdatedState(onMove)
        val spots = items.size + if (canAdd) 1 else 0
        val rows = (spots + columns - 1) / columns
        fun spot(i: Int) = IntOffset(((i % columns) * stepX).toInt(), ((i / columns) * stepY).toInt())
        // A new row makes room for itself smoothly.
        val tall by animateDpAsState(tileH * rows + gap * (rows - 1), Motion.glide(), label = "rows")
        Box(
            Modifier.fillMaxWidth().height(tall).pointerInput(columns, stepX, enabled) {
                fun slot(o: Offset) = (o.y / stepY).toInt().coerceAtLeast(0) * columns + (o.x / stepX).toInt().coerceIn(0, columns - 1)
                fun drop(keep: Boolean) {
                    val k = held ?: return
                    val from = latest.indexOfFirst { it.key == k }
                    val to = shown.indexOfFirst { it.key == k }
                    held = null
                    scope.launch { delay(120); justHeld = false }
                    if (keep && from >= 0 && to >= 0 && from != to) move(from, to) else shown = latest
                }
                if (enabled) detectDragGesturesAfterLongPress(
                    onDragStart = { o ->
                        latest.getOrNull(slot(o))?.let {
                            val i = slot(o)
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            justHeld = true
                            finger = o
                            grasp = o - Offset(spot(i).x.toFloat(), spot(i).y.toFloat())
                            held = it.key
                        }
                    },
                    onDragEnd = { drop(true) },
                    onDragCancel = { drop(false) },
                ) { change, _ ->
                    val k = held ?: return@detectDragGesturesAfterLongPress
                    change.consume()
                    finger = change.position
                    val from = shown.indexOfFirst { it.key == k }
                    val to = slot(finger).coerceIn(0, shown.lastIndex)
                    if (from >= 0 && to != from) {
                        shown = shown.toMutableList().apply { add(to, removeAt(from)) }
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            },
        ) {
            shown.forEachIndexed { i, item ->
                key(item.key) {
                    val up = held == item.key
                    val at by animateIntOffsetAsState(spot(i), Motion.glide(), label = "place")
                    val lift by animateFloatAsState(if (up) 1.08f else 1f, Motion.press(), label = "lift")
                    val kind = if (item.video) "Video" else "Photo"
                    Box(
                        Modifier.zIndex(if (up) 1f else 0f)
                            .offset { if (up) IntOffset((finger.x - grasp.x).toInt(), (finger.y - grasp.y).toInt()) else at }
                            .size(tileW, tileH)
                            .graphicsLayer { scaleX = lift; scaleY = lift }
                            .clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .popBorder(RoundedCornerShape(12.dp))
                            .clickable(enabled = enabled, onClickLabel = "See it big", role = Role.Button) { if (!justHeld) onLook(i) }
                            .semantics {
                                contentDescription = "$kind ${i + 1} of ${items.size}"
                                customActions = listOfNotNull(
                                    if (i > 0) CustomAccessibilityAction("Move earlier") { move(i, i - 1); true } else null,
                                    if (i < items.lastIndex) CustomAccessibilityAction("Move later") { move(i, i + 1); true } else null,
                                    CustomAccessibilityAction("Remove") { onRemove(i); true },
                                )
                            },
                    ) {
                        FadingPicture(picture(dir, item.asset, 240).value, null, ContentScale.Crop, item.filter)
                        Badge(Modifier.align(Alignment.BottomStart)) {
                            Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = Pop.Ink)
                            if (item.video) Icon(painterResource(UiR.drawable.gt_movie), null, Modifier.size(14.dp), tint = Pop.Ink)
                        }
                        if (enabled && held == null) Box(
                            Modifier.align(Alignment.TopEnd).size(36.dp).clickable(role = Role.Button) { onRemove(i) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(22.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) {
                                Icon(painterResource(UiR.drawable.gt_close), "Remove ${kind.lowercase()} ${i + 1}", Modifier.size(14.dp), tint = Color.White)
                            }
                        }
                    }
                }
            }
            if (canAdd) Column(
                Modifier.offset { spot(items.size) }.size(tileW, tileH).clip(RoundedCornerShape(12.dp)).background(Pop.Sky)
                    .clickable(enabled = enabled, role = Role.Button, onClick = onAdd),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(UiR.drawable.gt_add), null, tint = Pop.Ink)
                Text("Add more", style = MaterialTheme.typography.labelMedium, color = Pop.Ink, maxLines = 1)
            }
        }
    }
}

@Composable
private fun Badge(modifier: Modifier, content: @Composable () -> Unit) = Row(
    modifier.padding(5.dp).background(Color.White.copy(alpha = 0.9f), RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 1.dp),
    horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically,
) { content() }

/** The wide photo a panorama is made of. */
@Composable
internal fun WidePicture(file: File, asset: Asset, filter: PhotoFilter?) {
    val b by picture(requireNotNull(file.parentFile), asset, 720)
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.fillMaxWidth().padding(bottom = 10.dp).aspectRatio((asset.width.toFloat() / asset.height.coerceAtLeast(1)).coerceIn(1f, 5f))
            .clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).popBorder(shape),
    ) { b?.let { Image(remember(it) { it.asImageBitmap() }, "Your photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = filter.asColorFilter()) } }
}

/** One picked photo or video, big: go through them, give it a filter of its own ([onFilter]), move it earlier or later, or leave it out. */
@Composable
internal fun BigPicture(
    items: List<PickedItem>, index: Int, dir: File, onLook: (Int) -> Unit, onFilter: (PhotoFilter?) -> Unit, onMove: (Int) -> Unit, onRemove: () -> Unit, onClose: () -> Unit,
) {
    val item = items.getOrNull(index) ?: return
    androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        PopCard(Modifier.fillMaxWidth().padding(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1} of ${items.size}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    PopIconButton(UiR.drawable.gt_close, "Close", onClose)
                }
                val b by picture(dir, item.asset, 900)
                Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(12.dp)).background(Pop.Ink)) {
                    FadingPicture(b, if (item.video) "The video's first picture" else "The photo", ContentScale.Fit, item.filter)
                }
                // Tapping a filter shows it on the big picture at once.
                val small by picture(dir, item.asset, 240)
                key(item.key) { FilterChooser(small, item.filter, onFilter, { v -> onFilter(item.filter?.copy(strength = v)) }, {}) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GtIconButton(UiR.drawable.gt_chevron_left, "Previous picture", { onLook(index - 1) }, enabled = index > 0)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        PopButton(onRemove, color = Pop.Pink, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                            Icon(painterResource(UiR.drawable.gt_delete), null, Modifier.size(20.dp))
                            Text("Leave out")
                        }
                    }
                    GtIconButton(UiR.drawable.gt_chevron_right, "Next picture", { onLook(index + 1) }, enabled = index < items.lastIndex)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PopButton({ onMove(index - 1) }, Modifier.weight(1f), color = MaterialTheme.colorScheme.primaryContainer, enabled = index > 0, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) { Text("Move earlier", maxLines = 1) }
                    PopButton({ onMove(index + 1) }, Modifier.weight(1f), color = MaterialTheme.colorScheme.primaryContainer, enabled = index < items.lastIndex, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) { Text("Move later", maxLines = 1) }
                }
            }
        }
    }
}
