package com.insula.gramtools.feature.editor

import com.insula.gramtools.core.ui.SliderRow
import com.insula.gramtools.core.ui.AngleRow
import com.insula.gramtools.core.ui.FillEditor
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.remember
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.composed
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.Arrange
import com.insula.gramtools.core.editing.Command
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.Edits
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.updateNode
import com.insula.gramtools.core.model.Color
import com.insula.gramtools.core.model.Fill
import com.insula.gramtools.core.model.GradientStop
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.BlurType
import com.insula.gramtools.core.model.MaskShape
import com.insula.gramtools.core.model.ShapeNode
import com.insula.gramtools.core.model.ShapeType
import com.insula.gramtools.core.ui.ColorPicker
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.GtToggleButton
import kotlin.math.roundToInt
import com.insula.gramtools.core.ui.R as UiR

/**
 * Continuous edits from sliders and color drags: the first change opens a transaction and
 * the end of the drag commits it, so a whole drag is one undo step.
 */
class LiveEdit(private val store: EditorStore, private val label: String) {
    fun update(command: Command) {
        if (!store.isInTransaction) store.beginTransaction(label)
        store.update(command)
    }

    fun finish() {
        if (store.isInTransaction) store.commit()
    }
}

@Composable
fun PanelSurface(content: @Composable () -> Unit) {
    if (LocalWideEditor.current) {
        // Tablet: a full-height column beside the tool rail, scrolling when it's taller.
        Surface(
            modifier = Modifier.width(SIDE_PANEL_WIDTH).fillMaxHeight(),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = androidx.compose.foundation.BorderStroke(com.insula.gramtools.core.ui.Pop.Outline, com.insula.gramtools.core.ui.LocalPop.current.line),
        ) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)
                    .animateContentSize(androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow)),
            ) { content() }
        }
        return
    }
    val windowPx = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.height.toFloat()
    val fraction = LocalPanelHeight.current
    val maxHeight = with(androidx.compose.ui.platform.LocalDensity.current) { (windowPx * fraction.floatValue).toDp() }
    // Pastel Pop: a white (raised, on dark) panel with the ink outline.
    val panelShape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = panelShape,
        border = androidx.compose.foundation.BorderStroke(com.insula.gramtools.core.ui.Pop.Outline, com.insula.gramtools.core.ui.LocalPop.current.line),
    ) {
        // Sections that appear or disappear (e.g. a choice revealing more settings) glide instead of jumping.
        Column(Modifier.fillMaxWidth().animateContentSize(androidx.compose.animation.core.spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow))) {
            PanelGrabber(windowPx)
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            ) { content() }
        }
    }
}

/** True on a tablet: panels open as a column beside the tool rail rather than from the bottom. */
val LocalWideEditor = androidx.compose.runtime.staticCompositionLocalOf { false }

/** How wide a tablet's tool panel is. */
val SIDE_PANEL_WIDTH = 380.dp

/** A panel with its own surface: the side column's size on a tablet, unchanged on phones. */
@Composable
fun Modifier.sidePanel(): Modifier = if (LocalWideEditor.current) width(SIDE_PANEL_WIDTH).fillMaxHeight() else this

/** Share of the screen a tool panel may take; dragged with the grabber, shared by all panels. */
val LocalPanelHeight = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.MutableFloatState> {
    androidx.compose.runtime.mutableFloatStateOf(0.42f)
}

/** The bar at the top of a panel: drag up to give the panel more room, down for more canvas. */
@Composable
fun PanelGrabber(windowPx: Float) {
    val fraction = LocalPanelHeight.current
    val state = androidx.compose.foundation.gestures.rememberDraggableState { delta ->
        if (windowPx > 0f) fraction.floatValue = (fraction.floatValue - delta / windowPx).coerceIn(0.15f, 0.8f)
    }
    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxWidth()
            .height(22.dp)
            .draggable(state, androidx.compose.foundation.gestures.Orientation.Vertical)
            .semantics { contentDescription = "Resize panel" },
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(width = 36.dp, height = 4.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outline),
        )
    }
}

@Composable
fun IconRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
fun AddPanel(onAdd: (ShapeType) -> Unit, onGallery: () -> Unit, onCamera: () -> Unit, onText: () -> Unit, onLogo: (() -> Unit)? = null, onPhotoSpot: (() -> Unit)? = null, onCollage: (() -> Unit)? = null, onCollageLayout: (() -> Unit)? = null, onCollageAcross: (() -> Unit)? = null, onVideo: (() -> Unit)? = null, onVideoSpot: (() -> Unit)? = null) = PanelSurface {
    // Everything that can go on a slide, grouped like the toolbar: photos, video, collages, text, shapes.
    Text(
        "Add to this slide",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp),
    )
    IconRow {
        ToolGroup("Photos", com.insula.gramtools.core.ui.Pop.pastel(0)) {
            GtIconButton(UiR.drawable.gt_add_photo_alternate, "Photos", onGallery)
            GtIconButton(UiR.drawable.gt_photo_camera, "Camera", onCamera)
            onLogo?.let { GtIconButton(UiR.drawable.gt_palette, "Logo", it) }
            onPhotoSpot?.let { GtIconButton(UiR.drawable.gt_add_photo_alternate, "Photo spot", it) }
        }
        if (onVideo != null || onVideoSpot != null) {
            ToolDivider()
            ToolGroup("Video", com.insula.gramtools.core.ui.Pop.pastel(1)) {
                onVideo?.let { GtIconButton(UiR.drawable.gt_movie, "Videos", it) }
                onVideoSpot?.let { GtIconButton(UiR.drawable.gt_play_arrow, "Video spot", it) }
            }
        }
        if (onCollage != null || onCollageLayout != null || onCollageAcross != null) {
            ToolDivider()
            ToolGroup("Collage", com.insula.gramtools.core.ui.Pop.pastel(2)) {
                onCollage?.let { GtIconButton(UiR.drawable.gt_collage, "Collage", it) }
                onCollageLayout?.let { GtIconButton(UiR.drawable.gt_grid_on, "Empty collage", it) }
                onCollageAcross?.let { GtIconButton(UiR.drawable.gt_view_carousel, "Collage across slides", it) }
            }
        }
        ToolDivider()
        ToolGroup("Text", com.insula.gramtools.core.ui.Pop.pastel(3)) {
            GtIconButton(UiR.drawable.gt_title, "Text box", onText)
        }
        ToolDivider()
        ToolGroup("Shapes", com.insula.gramtools.core.ui.Pop.pastel(4)) {
            GtIconButton(UiR.drawable.gt_rectangle, "Rectangle", { onAdd(ShapeType.RECT) })
            GtIconButton(UiR.drawable.gt_circle, "Ellipse", { onAdd(ShapeType.ELLIPSE) })
            GtIconButton(UiR.drawable.gt_arrow_right_alt, "Arrow", { onAdd(ShapeType.ARROW) })
        }
    }
}

/** Solid fill color for the selected shapes. */
@Composable
fun FillPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val first = ids.firstNotNullOfOrNull { project.findNode(it) as? ShapeNode } ?: return@PanelSurface
    val live = LiveEdit(store, "Fill")
    FillEditor(
        fill = first.fill,
        onDrag = { live.update(Edits.setFill(ids, it)) },
        onDragEnd = live::finish,
        onSet = { store.dispatch("Fill", Edits.setFill(ids, it)) },
    )
}


@Composable
fun CornerPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val shapes = ids.mapNotNull { project.findNode(it) as? ShapeNode }.filter { it.shape == ShapeType.RECT }
    val first = shapes.firstOrNull() ?: return@PanelSurface
    val max = shapes.minOf { minOf(it.size.width, it.size.height) } / 2f
    val live = LiveEdit(store, "Corner radius")
    SliderRow("Corners", first.cornerRadius.coerceAtMost(max), 0f..max.coerceAtLeast(1f), { "${it.roundToInt()}" },
        { live.update(Edits.setCornerRadius(shapes.map { s -> s.id }, it)) }, live::finish)
}

@Composable
fun OpacityPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val first = ids.firstNotNullOfOrNull { project.findNode(it) } ?: return@PanelSurface
    val live = LiveEdit(store, "Opacity")
    SliderRow("Opacity", first.opacity.value, 0f..1f, { "${(it * 100).roundToInt()}%" },
        { live.update(Edits.setOpacity(ids, it)) }, live::finish)
    Text(
        "Blend mode",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        com.insula.gramtools.core.model.BlendMode.entries.forEach { mode ->
            FilterChip(
                selected = first.blend == mode,
                onClick = { store.dispatch("Blend", Edits.setBlend(ids, mode)) },
                label = { Text(mode.label()) },
            )
        }
    }
}

/** Blend mode names as photo editors show them. */
fun com.insula.gramtools.core.model.BlendMode.label(): String =
    name.lowercase().split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }

@Composable
fun ArrangePanel(onArrange: (Arrange) -> Unit) = PanelSurface {
    IconRow {
        GtIconButton(UiR.drawable.gt_flip_to_front, "Bring to front", { onArrange(Arrange.TO_FRONT) })
        GtIconButton(UiR.drawable.gt_arrow_upward, "Bring forward", { onArrange(Arrange.FORWARD) })
        GtIconButton(UiR.drawable.gt_arrow_downward, "Send backward", { onArrange(Arrange.BACKWARD) })
        GtIconButton(UiR.drawable.gt_flip_to_back, "Send to back", { onArrange(Arrange.TO_BACK) })
    }
}

private enum class BgMode(val label: String) { SOLID("Solid"), LINEAR("Linear"), RADIAL("Radial") }

/** Canvas background: solid, linear or radial gradient (two colors). */
@Composable
fun BackgroundPanel(
    project: Project,
    store: EditorStore,
    /** For carousels: the slide being given its own background, or null for the shared one (all slides). */
    slide: Int? = null,
    onTarget: (Int?) -> Unit = {},
    onPickImage: () -> Unit,
) = PanelSurface {
    val target = slide?.takeIf { it in project.slides.indices && project.slides.size > 1 }
    val own = target?.let { project.slides[it].background }
    val bg = own ?: project.background
    val live = LiveEdit(store, "Background")
    fun set(f: Fill) = if (target != null) com.insula.gramtools.core.editing.SlideEdits.setSlideBackground(target, f) else Edits.setBackground(f)
    if (project.slides.size > 1) {
        // Which background this changes: the one every slide shares, or just the slide in view.
        val current = slide?.coerceIn(0, project.slides.lastIndex) ?: 0
        com.insula.gramtools.core.ui.SegmentedToggle(
            listOf("All slides", "Slide ${current + 1} only"),
            selected = if (target == null) 0 else 1,
            onSelect = { i -> onTarget(if (i == 0) null else current) },
            modifier = Modifier.padding(bottom = 6.dp),
        )
        if (target != null && own == null) {
            Text("Slide ${target + 1} shows the shared background. Change anything to give it its own.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (target != null && own != null) {
            androidx.compose.material3.TextButton(onClick = { store.dispatch("Background", com.insula.gramtools.core.editing.SlideEdits.setSlideBackground(target, null)) }) {
                Text("Use the shared background")
            }
        }
        val others = project.slides.count { it.background != null }
        if (target == null && others > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$others slide${if (others == 1) " has" else "s have"} its own background.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                androidx.compose.material3.TextButton(onClick = { store.dispatch("Background", com.insula.gramtools.core.editing.SlideEdits.setAllBackgrounds(project.background)) }) {
                    Text("Use shared on all")
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(selected = bg !is Fill.ImageFill, onClick = {
            if (bg is Fill.ImageFill) store.dispatch("Background", set(Fill.Solid(Color.White)))
        }, label = { Text("Color") })
        FilterChip(selected = bg is Fill.ImageFill, onClick = onPickImage, label = { Text("Photo") })
    }
    if (bg is Fill.ImageFill) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = bg.fit == com.insula.gramtools.core.model.ImageFit.COVER, onClick = {
                store.dispatch("Background", set(bg.copy(fit = com.insula.gramtools.core.model.ImageFit.COVER)))
            }, label = { Text("Fill") })
            FilterChip(selected = bg.fit == com.insula.gramtools.core.model.ImageFit.CONTAIN, onClick = {
                store.dispatch("Background", set(bg.copy(fit = com.insula.gramtools.core.model.ImageFit.CONTAIN)))
            }, label = { Text("Fit") })
        }
        SliderRow("Blur", bg.blurRadius, 0f..120f, { "${it.roundToInt()}" }, { live.update(set(bg.copy(blurRadius = it))) }, live::finish)
        return@PanelSurface
    }
    androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
    FillEditor(
        fill = bg,
        onDrag = { live.update(set(it)) },
        onDragEnd = live::finish,
        onSet = { store.dispatch("Background", set(it)) },
    )
}

private fun contrastFor(c: Color): Color =
    if (c == Color.White) Color.fromHex("#FF1E3A8A") else Color.White


/** Align to the slide (one object) or to each other (several); distribute needs 3 or more. */
@Composable
fun AlignPanel(count: Int, onAlign: (com.insula.gramtools.core.editing.Alignment) -> Unit, onDistribute: (com.insula.gramtools.core.editing.Axis) -> Unit) = PanelSurface {
    Text(
        if (count == 1) "Align to slide" else "Align to selection",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    IconRow {
        GtIconButton(UiR.drawable.gt_align_horizontal_left, "Align left", { onAlign(com.insula.gramtools.core.editing.Alignment.LEFT) })
        GtIconButton(UiR.drawable.gt_align_horizontal_center, "Align centers horizontally", { onAlign(com.insula.gramtools.core.editing.Alignment.CENTER_H) })
        GtIconButton(UiR.drawable.gt_align_horizontal_right, "Align right", { onAlign(com.insula.gramtools.core.editing.Alignment.RIGHT) })
        GtIconButton(UiR.drawable.gt_align_vertical_top, "Align top", { onAlign(com.insula.gramtools.core.editing.Alignment.TOP) })
        GtIconButton(UiR.drawable.gt_align_vertical_center, "Align middles", { onAlign(com.insula.gramtools.core.editing.Alignment.CENTER_V) })
        GtIconButton(UiR.drawable.gt_align_vertical_bottom, "Align bottom", { onAlign(com.insula.gramtools.core.editing.Alignment.BOTTOM) })
        if (count >= 3) {
            GtIconButton(UiR.drawable.gt_horizontal_distribute, "Distribute horizontally", { onDistribute(com.insula.gramtools.core.editing.Axis.HORIZONTAL) })
            GtIconButton(UiR.drawable.gt_vertical_distribute, "Distribute vertically", { onDistribute(com.insula.gramtools.core.editing.Axis.VERTICAL) })
        }
    }
}

// --- Phase 2: image and effect panels ---

private fun Project.image(ids: List<String>) = ids.firstNotNullOfOrNull { findNode(it) as? com.insula.gramtools.core.model.ImageNode }

@Composable
fun MaskPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val img = project.image(ids) ?: return@PanelSurface
    val live = LiveEdit(store, "Mask")
    fun set(change: (com.insula.gramtools.core.model.ImageNode) -> com.insula.gramtools.core.model.ImageNode) =
        store.dispatch("Mask", com.insula.gramtools.core.editing.ImageEdits.update(ids, change))
    fun drag(change: (com.insula.gramtools.core.model.ImageNode) -> com.insula.gramtools.core.model.ImageNode) =
        live.update(com.insula.gramtools.core.editing.ImageEdits.update(ids, change))
    // Shape tiles with icons (labels underneath come from the panel's tool-label setting).
    IconRow {
        listOf(
            Triple(MaskShape.RECT, UiR.drawable.gt_crop_square, "Rectangle"),
            Triple(MaskShape.ELLIPSE, UiR.drawable.gt_circle, "Ellipse"),
            Triple(MaskShape.ARCH, UiR.drawable.gt_arch, "Arch"),
            Triple(MaskShape.POLYGON, UiR.drawable.gt_pentagon, "Polygon"),
            Triple(MaskShape.HEXAGON, UiR.drawable.gt_hexagon, "Hexagon"),
            Triple(MaskShape.STAR, UiR.drawable.gt_star, "Star"),
            Triple(MaskShape.HEART, UiR.drawable.gt_favorite, "Heart"),
            Triple(MaskShape.SPEECH, UiR.drawable.gt_chat_bubble, "Bubble"),
        ).forEach { (m, icon, label) ->
            GtToggleButton(icon, label, img.mask == m) {
                set { it.copy(mask = m, maskSides = if (m == MaskShape.POLYGON && it.mask != MaskShape.POLYGON) 6 else it.maskSides) }
            }
        }
    }
    // 1:1 makes the frame square (centered, photo kept at its scale, never stretched) and keeps it
    // square while resizing, so a circle stays a true circle and the handles hug the shape.
    com.insula.gramtools.core.ui.SegmentedToggle(
        listOf("Fit the frame", "1:1 shape"),
        selected = if (img.maskSquare) 1 else 0,
        onSelect = { i ->
            set { if (i == 1) com.insula.gramtools.core.editing.CropMath.squareFrame(it).copy(maskSquare = true) else it.copy(maskSquare = false) }
        },
        modifier = Modifier.padding(vertical = 6.dp),
    )
    when (img.mask) {
        MaskShape.RECT, MaskShape.SPEECH -> {
            val max = minOf(img.size.width, img.size.height) / 2f
            SliderRow("Corners", img.cornerRadius.coerceAtMost(max), 0f..max.coerceAtLeast(1f), { "${it.roundToInt()}" },
                { r -> drag { it.copy(cornerRadius = r) } }, live::finish)
        }
        MaskShape.POLYGON -> SliderRow("Sides", img.maskSides.toFloat(), 3f..12f, { "${it.roundToInt()}" },
            { v -> drag { it.copy(maskSides = v.roundToInt()) } }, live::finish)
        MaskShape.STAR -> {
            SliderRow("Points", img.maskSides.toFloat(), 3f..12f, { "${it.roundToInt()}" },
                { v -> drag { it.copy(maskSides = v.roundToInt()) } }, live::finish)
            SliderRow("Depth", img.maskInner, 0.1f..0.95f, { "${(it * 100).roundToInt()}%" },
                { v -> drag { it.copy(maskInner = v) } }, live::finish)
        }
        else -> Unit
    }
}

@Composable
fun FlipPanel(ids: List<String>, store: EditorStore) = PanelSurface {
    IconRow {
        GtIconButton(UiR.drawable.gt_flip_h, "Flip horizontally", {
            store.dispatch("Flip", com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(flipX = !it.flipX) })
        })
        GtIconButton(UiR.drawable.gt_flip_v, "Flip vertically", {
            store.dispatch("Flip", com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(flipY = !it.flipY) })
        })
    }
}

@Composable
fun AdjustPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val img = project.image(ids) ?: return@PanelSurface
    val a = img.adjust
    val live = LiveEdit(store, "Adjust")
    fun set(change: (com.insula.gramtools.core.model.Adjustments) -> com.insula.gramtools.core.model.Adjustments) =
        live.update(com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(adjust = change(it.adjust)) })
    fun pct(v: Float) = "${(v * 100).roundToInt()}"
    SliderRow("Brightness", a.brightness, -1f..1f, ::pct, { v -> set { it.copy(brightness = v) } }, live::finish)
    SliderRow("Contrast", a.contrast, -1f..1f, ::pct, { v -> set { it.copy(contrast = v) } }, live::finish)
    SliderRow("Saturation", a.saturation, -1f..1f, ::pct, { v -> set { it.copy(saturation = v) } }, live::finish)
    SliderRow("Warmth", a.warmth, -1f..1f, ::pct, { v -> set { it.copy(warmth = v) } }, live::finish)
    androidx.compose.material3.TextButton(onClick = {
        store.dispatch("Reset adjustments", com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(adjust = com.insula.gramtools.core.model.Adjustments()) })
    }) { Text("Reset") }
}

/** Filters on the selected photos and clips, shown on the first of them, and one tap to put the same on all. */
@Composable
internal fun FiltersPanel(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel) = PanelSurface {
    val img = project.image(ids) ?: return@PanelSurface
    val edits = com.insula.gramtools.core.editing.FilterEdits
    val live = LiveEdit(store, "Filter")
    val asset = project.assets[img.assetId]
    val version by vm.clipFrames.version.collectAsState()
    val picture = remember(version, img.assetId, img.video?.trimStartMs) {
        asset?.let { a -> if (img.isVideo) vm.clipFrames.frame(a, img.video?.trimStartMs ?: 0L, 240, 240) else vm.clipFrames.photo(a) }
    }
    com.insula.gramtools.core.ui.FilterChooser(
        picture, img.filter,
        onPick = { f -> store.dispatch(if (f == null) "Remove filter" else "Filter", edits.set(ids, f)) },
        onStrength = { v -> live.update(edits.strength(ids, v)) }, onStrengthDone = live::finish,
    )
    val others = remember(project.layers, ids, img.filter) { edits.others(project, ids, img.filter) }
    if (others > 0) androidx.compose.material3.TextButton(onClick = { store.dispatch("Filter on all", edits.setAll(img.filter)) }) {
        Text(if (img.filter == null) "Take it off every photo" else "Use on every photo")
    }
}

private fun Project.textBoxOf(ids: List<String>) =
    ids.firstNotNullOfOrNull { (findNode(it) as? com.insula.gramtools.core.model.TextNode)?.style?.background }

private fun Project.borderOf(ids: List<String>) = ids.firstNotNullOfOrNull {
    when (val n = findNode(it)) {
        is com.insula.gramtools.core.model.ImageNode -> n.border ?: Unit
        is ShapeNode -> n.border ?: Unit
        is com.insula.gramtools.core.model.TextNode -> n.style.stroke ?: Unit
        else -> null
    }
} as? com.insula.gramtools.core.model.Border

private fun Project.shadowOf(ids: List<String>) = ids.firstNotNullOfOrNull {
    when (val n = findNode(it)) {
        is com.insula.gramtools.core.model.ImageNode -> n.shadow ?: Unit
        is ShapeNode -> n.shadow ?: Unit
        is com.insula.gramtools.core.model.TextNode -> n.style.shadow ?: Unit
        else -> null
    }
} as? com.insula.gramtools.core.model.Shadow

@Composable
fun BorderPanel(project: Project, ids: List<String>, store: EditorStore, box: Boolean = false) = PanelSurface {
    // No on/off step: controls show a default border, and the first change creates it.
    // [box]: the border of the box behind text (a converted shape keeps its border there).
    val existing = if (box) project.textBoxOf(ids)?.border else project.borderOf(ids)
    val border = existing ?: DefaultBorder
    val live = LiveEdit(store, "Border")
    fun set(b: com.insula.gramtools.core.model.Border?) =
        if (box) com.insula.gramtools.core.editing.TextEdits.updateBox(ids) { it.copy(border = b) }
        else com.insula.gramtools.core.editing.ImageEdits.setBorder(ids, b)
    val positions = listOf(
        com.insula.gramtools.core.model.BorderPosition.INSIDE,
        com.insula.gramtools.core.model.BorderPosition.CENTER,
        com.insula.gramtools.core.model.BorderPosition.OUTSIDE,
    )
    // Title and Remove on one line; the position choice gets the full width below.
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (existing == null) "Pick a position, width or color to add a border" else if (box) "Box border" else "Border",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (existing != null) RemoveButton("Remove border") { store.dispatch("Border", set(null)) }
    }
    com.insula.gramtools.core.ui.SegmentedToggle(
        listOf("Inside", "Centre", "Outside"),
        selected = if (existing == null) -1 else positions.indexOf(border.position),
        onSelect = { i -> store.dispatch("Border", set(border.copy(position = positions[i]))) },
        modifier = Modifier.padding(vertical = 6.dp),
    )
    SliderRow("Width", border.width, 1f..60f, { "${it.roundToInt()}" }, { live.update(set(border.copy(width = it))) }, live::finish)
    FillEditor(
        fill = border.paint,
        onDrag = { live.update(set(border.withPaint(it))) },
        onDragEnd = live::finish,
        onSet = { store.dispatch("Border", set(border.withPaint(it))) },
    )
}

@Composable
fun ShadowPanel(project: Project, ids: List<String>, store: EditorStore, box: Boolean = false) = PanelSurface {
    // No on/off step: controls show a default shadow, and the first change creates it.
    // [box]: the shadow under the box behind text, not under the letters.
    val existing = if (box) project.textBoxOf(ids)?.shadow else project.shadowOf(ids)
    val shadow = existing ?: DefaultShadow
    val live = LiveEdit(store, "Shadow")
    fun set(s: com.insula.gramtools.core.model.Shadow?) =
        if (box) com.insula.gramtools.core.editing.TextEdits.updateBox(ids) { it.copy(shadow = s) }
        else com.insula.gramtools.core.editing.ImageEdits.setShadow(ids, s)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (existing == null) "Move a slider or pick a color to add a shadow" else if (box) "Box shadow" else "Shadow",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (existing != null) RemoveButton("Remove shadow") { store.dispatch("Shadow", set(null)) }
    }
    SliderRow("Softness", shadow.blur, 0f..80f, { "${it.roundToInt()}" }, { live.update(set(shadow.copy(blur = it))) }, live::finish)
    // Direction and distance, stored as an x/y offset.
    val dist = kotlin.math.hypot(shadow.offset.x, shadow.offset.y)
    val angle = shadowAngle(shadow.offset)
    SliderRow("Distance", dist, 0f..80f, { "${it.roundToInt()}" },
        { live.update(set(shadow.copy(offset = shadowOffset(it, angle)))) }, live::finish)
    AngleRow("Angle", angle, { live.update(set(shadow.copy(offset = shadowOffset(maxOf(dist, 1f), it)))) }, live::finish, default = 90f)
    FillEditor(
        fill = shadow.paint,
        onDrag = { f -> live.update(set(shadow.withPaint(f))) },
        onDragEnd = live::finish,
        onSet = { f -> store.dispatch("Shadow", set(shadow.withPaint(f))) },
    )
}

private val DefaultBorder = com.insula.gramtools.core.model.Border(8f, Color.White)
private val DefaultShadow = com.insula.gramtools.core.model.Shadow(Color.fromHex("#66000000"))

@Composable
private fun RemoveButton(label: String, onClick: () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick) {
        androidx.compose.material3.Icon(
            androidx.compose.ui.res.painterResource(UiR.drawable.gt_delete), contentDescription = null,
            modifier = Modifier.size(18.dp).padding(end = 4.dp),
        )
        Text(label.substringBefore(' '))
    }
}

/** Crop mode: the frame stays put; drag to move the photo inside it, pinch to scale it. */
@Composable
fun CropPanel(
    node: com.insula.gramtools.core.model.ImageNode?,
    onTrim: (left: Float, top: Float, right: Float, bottom: Float) -> Unit,
    onAspect: (Float?) -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
) = PanelSurface {
    // First, so they're always in sight however short the panel is.
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        androidx.compose.material3.OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text("Cancel") }
        androidx.compose.material3.Button(onClick = onDone, modifier = Modifier.weight(1f)) { Text("Done") }
    }
    Text(
        "Drag the corners or edges to crop · drag inside to move the photo · pinch to zoom",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Original" to null, "1:1" to 1f, "4:5" to 0.8f, "3:4" to 0.75f, "9:16" to 9f / 16f, "16:9" to 16f / 9f).forEach { (label, r) ->
            FilterChip(selected = false, onClick = { onAspect(r) }, label = { Text(label) })
        }
    }
    if (node != null) {
        // Exact trim, in percent of the photo, as seen in the frame.
        val c = com.insula.gramtools.core.editing.CropMath.shown(node.crop, node.flipX, node.flipY)
        val l = c.left * 100f
        val t = c.top * 100f
        val r = (1f - c.right) * 100f
        val b = (1f - c.bottom) * 100f
        Text("Trim (%)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 6.dp)) {
            com.insula.gramtools.core.ui.NumberField("Left", l, { onTrim(it, t, r, b) }, Modifier.weight(1f), decimals = 1)
            com.insula.gramtools.core.ui.NumberField("Top", t, { onTrim(l, it, r, b) }, Modifier.weight(1f), decimals = 1)
            com.insula.gramtools.core.ui.NumberField("Right", r, { onTrim(l, t, it, b) }, Modifier.weight(1f), decimals = 1)
            com.insula.gramtools.core.ui.NumberField("Bottom", b, { onTrim(l, t, r, it) }, Modifier.weight(1f), decimals = 1)
        }
    }
    // There's no toolbar below it while cropping, so it keeps itself clear of the phone's own buttons.
    if (!LocalWideEditor.current) Spacer(Modifier.navigationBarsPadding())
}

/** Blur as its own tool: soft, motion (with direction), zoom (from a point) or tilt-shift (sharp band). */
@Composable
fun BlurPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val img = project.image(ids) ?: return@PanelSurface
    val blur = img.blur ?: com.insula.gramtools.core.model.BlurEffect(amount = 0f)
    val live = LiveEdit(store, "Blur")
    fun set(b: com.insula.gramtools.core.model.BlurEffect?) =
        store.dispatch("Blur", com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(blur = b) })
    fun drag(b: com.insula.gramtools.core.model.BlurEffect) =
        live.update(com.insula.gramtools.core.editing.ImageEdits.update(ids) { it.copy(blur = b) })
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(BlurType.SOFT to "Soft", BlurType.MOTION to "Motion", BlurType.ZOOM to "Zoom", BlurType.TILT_SHIFT to "Tilt-shift").forEach { (t, label) ->
                FilterChip(selected = img.blur != null && blur.type == t, onClick = {
                    set(blur.copy(type = t, amount = if (blur.amount < 1f) 16f else blur.amount))
                }, label = { Text(label) })
            }
        }
        if (img.blur != null) RemoveButton("Remove blur") { set(null) }
    }
    SliderRow("Amount", blur.amount, 0f..120f, { "${it.roundToInt()}" }, { v -> drag(blur.copy(amount = v)) }, live::finish)
    when (blur.type) {
        BlurType.MOTION -> AngleRow("Direction", blur.angle, { v -> drag(blur.copy(angle = v)) }, live::finish)
        BlurType.ZOOM -> {
            SliderRow("Center X", blur.center.x, 0f..1f, { "${(it * 100).roundToInt()}%" }, { v -> drag(blur.copy(center = com.insula.gramtools.core.model.Vec2(v, blur.center.y))) }, live::finish, default = 0.5f)
            SliderRow("Center Y", blur.center.y, 0f..1f, { "${(it * 100).roundToInt()}%" }, { v -> drag(blur.copy(center = com.insula.gramtools.core.model.Vec2(blur.center.x, v))) }, live::finish, default = 0.5f)
        }
        BlurType.TILT_SHIFT -> {
            SliderRow("Focus at", blur.center.y, 0f..1f, { "${(it * 100).roundToInt()}%" }, { v -> drag(blur.copy(center = com.insula.gramtools.core.model.Vec2(blur.center.x, v))) }, live::finish, default = 0.5f)
            SliderRow("Focus size", blur.focusSize, 0f..1f, { "${(it * 100).roundToInt()}%" }, { v -> drag(blur.copy(focusSize = v)) }, live::finish, default = 0.3f)
            AngleRow("Angle", blur.angle, { v -> drag(blur.copy(angle = v)) }, live::finish)
        }
        BlurType.SOFT -> Unit
    }
}

/** Shadow direction in degrees: 0 = right, 90 = down (Android's y points down). Straight down when there's no offset. */
fun shadowAngle(o: com.insula.gramtools.core.model.Vec2): Float =
    if (o.x == 0f && o.y == 0f) 90f
    else ((Math.toDegrees(kotlin.math.atan2(o.y.toDouble(), o.x.toDouble())).toFloat() + 360f) % 360f)

fun shadowOffset(distance: Float, angleDegrees: Float): com.insula.gramtools.core.model.Vec2 {
    val r = Math.toRadians(angleDegrees.toDouble())
    return com.insula.gramtools.core.model.Vec2((kotlin.math.cos(r) * distance).toFloat(), (kotlin.math.sin(r) * distance).toFloat())
}

/**
 * Use the selected photo as the background: an on/off switch, then how it fills the canvas, how
 * soft it is, and whether the photo itself still shows on top.
 */
@Composable
fun PhotoBackgroundPanel(project: Project, ids: List<String>, store: EditorStore, onSwitch: (Boolean) -> Unit) = PanelSurface {
    val img = project.image(ids) ?: return@PanelSurface
    val bg = (project.background as? Fill.ImageFill)?.takeIf { it.assetId == img.assetId } // this photo is the background
    com.insula.gramtools.core.ui.SegmentedToggle(listOf("Off", "On"), selected = if (bg != null) 1 else 0, onSelect = { onSwitch(it == 1) })
    if (bg == null) {
        Text(
            "Turn on to fill the whole canvas with this photo, behind everything.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        return@PanelSurface
    }
    val live = LiveEdit(store, "Background")
    fun withBg(change: (Fill.ImageFill) -> Fill.ImageFill) = com.insula.gramtools.core.editing.Command { p ->
        (p.background as? Fill.ImageFill)?.let { p.copy(background = change(it)) } ?: p
    }
    val fits = listOf(com.insula.gramtools.core.model.ImageFit.COVER, com.insula.gramtools.core.model.ImageFit.CONTAIN)
    Text("Fit", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
    com.insula.gramtools.core.ui.SegmentedToggle(
        listOf("Fill canvas", "Whole photo"),
        selected = fits.indexOf(bg.fit).coerceAtLeast(0),
        onSelect = { i -> store.dispatch("Background", withBg { it.copy(fit = fits[i]) }) },
    )
    SliderRow("Blur", bg.blurRadius, 0f..100f, { "${it.roundToInt()}" }, { v -> live.update(withBg { it.copy(blurRadius = v) }) }, live::finish, default = 40f)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Show this photo on top", style = MaterialTheme.typography.bodyMedium)
            Text(
                "Off shows only the background. Turn it back on from Layers.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.material3.Switch(
            checked = !img.hidden,
            onCheckedChange = { show -> store.dispatch("Hide", com.insula.gramtools.core.editing.Edits.setHidden(ids, !show)) },
        )
    }
}

/**
 * Arrow: the path (straight, bent or drawn by hand with smoothness and draggable points), each end
 * as a small shape of its own (shape, size, proportion, turn, outline, own color), and the line.
 */
@Composable
fun ArrowPanel(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel) = PanelSurface {
    val node = ids.firstNotNullOfOrNull { project.findNode(it) as? com.insula.gramtools.core.model.ShapeNode } ?: return@PanelSurface
    val a = node.arrow ?: com.insula.gramtools.core.model.ArrowStyle()
    val live = LiveEdit(store, "Arrow")
    val drawing by vm.drawingArrow.collectAsState()
    fun cmd(change: (com.insula.gramtools.core.model.ArrowStyle) -> com.insula.gramtools.core.model.ArrowStyle) =
        com.insula.gramtools.core.editing.ArrowEdits.update(ids, change)
    fun set(change: (com.insula.gramtools.core.model.ArrowStyle) -> com.insula.gramtools.core.model.ArrowStyle) = store.dispatch("Arrow", cmd(change))

    // --- Path ---
    SectionLabel("Path")
    val pathMode = when { a.custom -> 2; a.curve != 0f -> 1; else -> 0 }
    com.insula.gramtools.core.ui.SegmentedToggle(
        listOf("Straight", "Curved", "Drawn"),
        selected = pathMode,
        onSelect = { i ->
            when (i) {
                0 -> set { it.copy(custom = false, curve = 0f) }
                1 -> set { it.copy(custom = false, curve = if (it.curve == 0f) 0.5f else it.curve) }
                else -> {
                    val firstTime = a.points.size < 2
                    set { com.insula.gramtools.core.editing.ArrowEdits.customPath(it) }
                    if (firstTime && ids.size == 1) vm.startDrawingArrow(ids.single())
                }
            }
        },
    )
    when (pathMode) {
        1 -> SliderRow("Bend", a.curve, -1f..1f, { "${(it * 100).roundToInt()}" }, { v -> live.update(cmd { it.copy(curve = if (v == 0f) 0.01f else v) }) }, live::finish, default = 0.5f)
        2 -> {
            if (drawing != null) {
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Draw the path on the canvas with one finger, starting where the arrow begins.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        androidx.compose.material3.TextButton(onClick = vm::stopDrawingArrow) { Text("Cancel") }
                    }
                }
            } else {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.FilledTonalButton(onClick = { if (ids.size == 1) vm.startDrawingArrow(ids.single()) }) { Text("Draw new path") }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { set { com.insula.gramtools.core.editing.ArrowEdits.morePoints(it) } },
                        enabled = a.points.size * 2 - 1 <= com.insula.gramtools.core.editing.ArrowEdits.MAX_POINTS,
                    ) { Text("More points") }
                    androidx.compose.material3.OutlinedButton(
                        onClick = { set { com.insula.gramtools.core.editing.ArrowEdits.fewerPoints(it, node.size.width, node.size.height) } },
                        enabled = a.points.size > 2,
                    ) { Text("Fewer points") }
                }
                Text(
                    "${a.points.size} points. Drag the dots on the canvas to reshape the path.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SliderRow("Smoothness", a.smoothness * 100f, 0f..100f, { "${it.roundToInt()}" },
                { v -> live.update(cmd { it.copy(smoothness = v / 100f) }) }, live::finish, default = 60f)
        }
    }

    // --- Ends: each head is a shape of its own ---
    SectionLabel("Ends")
    var editingEnd by rememberSaveable { mutableIntStateOf(1) } // 0 = start, 1 = end
    com.insula.gramtools.core.ui.SegmentedToggle(listOf("Start", "End"), selected = editingEnd, onSelect = { editingEnd = it })
    val head = if (editingEnd == 0) a.start else a.end
    fun withHead(style: com.insula.gramtools.core.model.ArrowStyle, h: com.insula.gramtools.core.model.HeadStyle) =
        if (editingEnd == 0) style.copy(start = h) else style.copy(end = h)
    fun headOf(style: com.insula.gramtools.core.model.ArrowStyle) = if (editingEnd == 0) style.start else style.end
    fun setHead(change: (com.insula.gramtools.core.model.HeadStyle) -> com.insula.gramtools.core.model.HeadStyle) = set { withHead(it, change(headOf(it))) }
    fun dragHead(change: (com.insula.gramtools.core.model.HeadStyle) -> com.insula.gramtools.core.model.HeadStyle) = live.update(cmd { withHead(it, change(headOf(it))) })
    val shapes = com.insula.gramtools.core.model.ArrowHead.entries
    val shapeNames = mapOf(
        com.insula.gramtools.core.model.ArrowHead.NONE to "None",
        com.insula.gramtools.core.model.ArrowHead.TRIANGLE to "Triangle",
        com.insula.gramtools.core.model.ArrowHead.STEALTH to "Notched",
        com.insula.gramtools.core.model.ArrowHead.OPEN to "Open",
        com.insula.gramtools.core.model.ArrowHead.CIRCLE to "Circle",
        com.insula.gramtools.core.model.ArrowHead.SQUARE to "Square",
        com.insula.gramtools.core.model.ArrowHead.DIAMOND to "Diamond",
        com.insula.gramtools.core.model.ArrowHead.BAR to "Bar",
        com.insula.gramtools.core.model.ArrowHead.STAR to "Star",
        com.insula.gramtools.core.model.ArrowHead.HEART to "Heart",
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        shapes.forEach { h ->
            // Always drawn pointing the same way (right), for both ends, so the shapes are easy to compare.
            ArrowHeadTile(h, shapeNames[h] ?: h.name, atStart = false, selected = head.shape == h) { setHead { it.copy(shape = h) } }
        }
    }
    if (head.shape != com.insula.gramtools.core.model.ArrowHead.NONE) {
        SliderRow("Size", head.size, 1f..10f, { "%.1f\u00d7".format(it) }, { v -> dragHead { it.copy(size = v) } }, live::finish, default = 3.5f)
        SliderRow("Proportion", head.width * 100f, 30f..250f, { "${it.roundToInt()}%" }, { v -> dragHead { it.copy(width = v / 100f) } }, live::finish, default = 100f)
        SliderRow("Turn", head.angle, -180f..180f, { "${it.roundToInt()}\u00b0" }, { v -> dragHead { it.copy(angle = v) } }, live::finish, default = 0f)
        if (head.shape != com.insula.gramtools.core.model.ArrowHead.OPEN && head.shape != com.insula.gramtools.core.model.ArrowHead.BAR) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Outline only", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = head.hollow, onCheckedChange = { on -> setHead { it.copy(hollow = on) } })
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Same color as the line", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            androidx.compose.material3.Switch(
                checked = head.fill == null,
                onCheckedChange = { same -> setHead { it.copy(fill = if (same) null else node.fill) } },
            )
        }
        head.fill?.let { f ->
            FillEditor(
                fill = f,
                onDrag = { nf -> dragHead { it.copy(fill = nf) } },
                onDragEnd = live::finish,
                onSet = { nf -> setHead { it.copy(fill = nf) } },
            )
        }
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.OutlinedButton(onClick = { set { it.copy(start = it.end, end = it.start) } }) { Text("Swap ends") }
        androidx.compose.material3.OutlinedButton(onClick = {
            set { if (editingEnd == 0) it.copy(end = it.start) else it.copy(start = it.end) }
        }) { Text(if (editingEnd == 0) "Copy to end" else "Copy to start") }
    }

    // --- Line ---
    SectionLabel("Line")
    SliderRow("Thickness", a.thickness, 1f..60f, { "${it.roundToInt()}" }, { v -> live.update(cmd { it.copy(thickness = v) }) }, live::finish, default = 10f)
    val lines = com.insula.gramtools.core.model.LineStyle.entries
    com.insula.gramtools.core.ui.SegmentedToggle(listOf("Solid", "Dashed", "Dotted"), selected = lines.indexOf(a.line), onSelect = { i -> set { it.copy(line = lines[i]) } })
    if (a.line == com.insula.gramtools.core.model.LineStyle.DASHED) {
        SliderRow("Dash length", a.dash, 0.5f..10f, { "%.1f\u00d7".format(it) }, { v -> live.update(cmd { it.copy(dash = v) }) }, live::finish, default = 3f)
    }
    if (a.line != com.insula.gramtools.core.model.LineStyle.SOLID) {
        SliderRow("Gap", a.gap, 0.5f..10f, { "%.1f\u00d7".format(it) }, { v -> live.update(cmd { it.copy(gap = v) }) }, live::finish, default = 2f)
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Rounded ends", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        androidx.compose.material3.Switch(checked = a.roundEnds, onCheckedChange = { on -> set { it.copy(roundEnds = on) } })
    }
    Text(
        "Line color: use Fill (solid or gradient). Each end can have its own color above.",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SectionLabel(text: String) = Text(
    text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
)

/** A tile showing an arrow end's shape as a small picture (a line ending in that head), with its name under it. */
@Composable
private fun ArrowHeadTile(
    shape: com.insula.gramtools.core.model.ArrowHead,
    label: String,
    atStart: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tileShape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
    val ink = if (selected) colors.onPrimary else colors.onSurface
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(60.dp)) {
        androidx.compose.foundation.Canvas(
            Modifier
                .size(width = 56.dp, height = 44.dp)
                .clip(tileShape)
                .background(if (selected) colors.primary else colors.surfaceContainerHigh)
                .then(if (selected) Modifier else Modifier.border(1.dp, colors.outlineVariant, tileShape))
                .clickable(role = androidx.compose.ui.semantics.Role.RadioButton, onClickLabel = label, onClick = onClick)
                .semantics { contentDescription = label },
        ) {
            val t = 2.5.dp.toPx()
            val y = size.height / 2f
            val pad = 10.dp.toPx()
            // The line runs toward the end being edited: the start end sits on the left.
            val tipX = if (atStart) pad else size.width - pad
            val tailX = if (atStart) size.width - pad else pad
            val dir = if (atStart) -1f else 1f
            val s = 12.dp.toPx() // head length
            val hh = s * 0.55f
            val r = s * 0.4f
            val c = androidx.compose.ui.graphics.SolidColor(ink)
            val stroke = androidx.compose.ui.graphics.drawscope.Stroke(width = t, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            fun x(back: Float) = tipX - dir * back
            val lineEnd = when (shape) {
                com.insula.gramtools.core.model.ArrowHead.NONE, com.insula.gramtools.core.model.ArrowHead.OPEN,
                com.insula.gramtools.core.model.ArrowHead.BAR -> tipX
                else -> x(s * 0.6f)
            }
            drawLine(ink, androidx.compose.ui.geometry.Offset(tailX, y), androidx.compose.ui.geometry.Offset(lineEnd, y), t, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            val path = androidx.compose.ui.graphics.Path()
            when (shape) {
                com.insula.gramtools.core.model.ArrowHead.NONE -> Unit
                com.insula.gramtools.core.model.ArrowHead.TRIANGLE -> {
                    path.moveTo(tipX, y); path.lineTo(x(s), y - hh); path.lineTo(x(s), y + hh); path.close(); drawPath(path, c)
                }
                com.insula.gramtools.core.model.ArrowHead.STEALTH -> {
                    path.moveTo(tipX, y); path.lineTo(x(s), y - hh); path.lineTo(x(s * 0.7f), y); path.lineTo(x(s), y + hh); path.close(); drawPath(path, c)
                }
                com.insula.gramtools.core.model.ArrowHead.OPEN -> {
                    path.moveTo(x(s), y - hh); path.lineTo(tipX, y); path.lineTo(x(s), y + hh); drawPath(path, c, style = stroke)
                }
                com.insula.gramtools.core.model.ArrowHead.CIRCLE -> drawCircle(ink, r, androidx.compose.ui.geometry.Offset(x(r), y))
                com.insula.gramtools.core.model.ArrowHead.SQUARE -> drawRect(
                    ink, androidx.compose.ui.geometry.Offset(minOf(tipX, x(2 * r)), y - r), androidx.compose.ui.geometry.Size(2 * r, 2 * r),
                )
                com.insula.gramtools.core.model.ArrowHead.DIAMOND -> {
                    path.moveTo(tipX, y); path.lineTo(x(s / 2f), y - r); path.lineTo(x(s), y); path.lineTo(x(s / 2f), y + r); path.close(); drawPath(path, c)
                }
                com.insula.gramtools.core.model.ArrowHead.BAR -> drawLine(
                    ink, androidx.compose.ui.geometry.Offset(tipX, y - hh), androidx.compose.ui.geometry.Offset(tipX, y + hh), t * 1.4f,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
                com.insula.gramtools.core.model.ArrowHead.STAR -> {
                    val cx = x(r * 1.2f)
                    for (i in 0 until 10) {
                        val rr = if (i % 2 == 0) r * 1.2f else r * 0.5f
                        val a = Math.toRadians((i * 36 - 90).toDouble() + if (atStart) 180.0 else 0.0)
                        val px = cx + (kotlin.math.cos(a) * rr).toFloat()
                        val py = y + (kotlin.math.sin(a) * rr).toFloat()
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close(); drawPath(path, c)
                }
                com.insula.gramtools.core.model.ArrowHead.HEART -> {
                    // Two lobes and a point facing back along the line.
                    val cx = x(r * 1.1f)
                    val k = r * 1.1f
                    path.moveTo(cx - dir * k, y)
                    path.cubicTo(cx - dir * k * 0.2f, y - k * 1.3f, cx + dir * k * 1.2f, y - k * 0.9f, cx + dir * k * 0.6f, y)
                    path.cubicTo(cx + dir * k * 1.2f, y + k * 0.9f, cx - dir * k * 0.2f, y + k * 1.3f, cx - dir * k, y)
                    path.close(); drawPath(path, c)
                }
            }
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
}

/**
 * Looks: corners, border and shadow together in one tap, in groups (Soft, Bold, Glow, Frames, then
 * the ones you saved). The look the layer wears is highlighted. Customise fine-tunes it, in sizes
 * relative to the layer (so the same settings suit a sticker or a full-page photo), and applies
 * the result to every selected layer. "Save" keeps it to reuse; long-press a saved look to delete it.
 */
@Composable
fun LooksPanel(
    project: Project,
    ids: List<String>,
    store: EditorStore,
    saved: List<com.insula.gramtools.core.model.Look>,
    onSave: (com.insula.gramtools.core.model.Look) -> Unit,
    onDelete: (String) -> Unit,
    /** The slide's colors: glows, neon and colored shadows take them when the design has no palette. */
    theme: List<com.insula.gramtools.core.model.Color> = emptyList(),
) = PanelSurface {
    val looks = com.insula.gramtools.core.editing.LookEdits
    val targets = ids.filter { looks.applies(project.findNode(it)) }
    if (targets.isEmpty()) return@PanelSurface
    val first = targets.first()
    var naming by remember { androidx.compose.runtime.mutableStateOf(false) }
    var deleting by remember { androidx.compose.runtime.mutableStateOf<com.insula.gramtools.core.model.Look?>(null) }
    var group by rememberSaveable { androidx.compose.runtime.mutableStateOf("All") }
    var section by rememberSaveable { mutableIntStateOf(-1) }
    val groups = remember(project.palette, theme) { looks.builtInGroups(project, theme) }
    val none = remember { com.insula.gramtools.core.model.Look(com.insula.gramtools.core.editing.LookEdits.NONE, "None") }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Looks", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        androidx.compose.material3.TextButton(onClick = { naming = true }) { Text("Save look") }
    }
    val groupNames = listOf("All") + groups.map { it.name } + if (saved.isNotEmpty()) listOf("Saved") else emptyList()
    if (group !in groupNames) group = "All"
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        groupNames.forEach { g -> FilterChip(selected = group == g, onClick = { group = g }, label = { Text(g) }) }
    }
    val shown = when (group) {
        "All" -> listOf(none) + groups.flatMap { it.looks } + saved
        "Saved" -> saved
        else -> listOf(none) + groups.first { it.name == group }.looks
    }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { look ->
            val mine = saved.any { it.id == look.id }
            LookTile(
                look,
                selected = project.findNode(first).let { n ->
                    val worn = (n as? ShapeNode)?.look ?: (n as? com.insula.gramtools.core.model.ImageNode)?.look
                    if (worn != null) worn == look.id else looks.matches(project, first, look)
                },
                onClick = { store.dispatch("Look", looks.apply(targets, look)) },
                onLongClick = if (mine) ({ deleting = look }) else null,
            )
        }
    }

    // Customise: each look offers its own settings (a Glow its glow, a Polaroid its frame); None has none.
    // "All settings" opens corners, border and shadow in full; saved looks always show those.
    val node = project.findNode(first)
    val lookId = (node as? ShapeNode)?.look ?: (node as? com.insula.gramtools.core.model.ImageNode)?.look
    val knobs = com.insula.gramtools.core.editing.LookKnobs.forLook(lookId)
    var allSettings by rememberSaveable(lookId) { androidx.compose.runtime.mutableStateOf(false) }
    if (node != null && knobs != null && !allSettings) {
        val name = (groups.flatMap { it.looks } + saved).firstOrNull { it.id == lookId }?.name
        if (knobs.isEmpty()) {
            Text(
                "No look on this layer. Pick one above and its own settings appear here.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp),
            )
        } else {
            Text("$name settings", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            KnobControls(knobs, node, store, "Look") { change ->
                com.insula.gramtools.core.editing.Command { p -> targets.fold(p) { acc, id -> acc.updateNode(id) { n -> if (looks.applies(n)) change(n) else n } } }
            }
        }
        androidx.compose.material3.TextButton(onClick = { allSettings = true }) { Text("All settings (corners, border, shadow)") }
    } else run {
    // Customise: the look the first selected layer wears now, in sizes relative to the layer.
    val current = looks.capture(project, first, "", "")?.copy(id = lookId ?: com.insula.gramtools.core.editing.LookEdits.NONE) ?: return@run
    val live = LiveEdit(store, "Look")
    fun set(l: com.insula.gramtools.core.model.Look) = live.update(looks.apply(targets, l))
    fun setNow(l: com.insula.gramtools.core.model.Look) = store.dispatch("Look", looks.apply(targets, l))
    fun pct(v: Float) = "%.1f%%".format(v * 100f)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        Text("All settings", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (knobs != null) androidx.compose.material3.TextButton(onClick = { allSettings = false }) { Text("Fewer settings") }
    }
    com.insula.gramtools.core.ui.SegmentedToggle(
        listOf("Corners", "Border", "Shadow"), selected = section,
        onSelect = { section = if (section == it) -1 else it },
        modifier = Modifier.padding(vertical = 6.dp),
    )
    when (section) {
        0 -> {
            val node = project.findNode(first)
            val rounds = (node as? ShapeNode)?.shape == ShapeType.RECT ||
                (node as? com.insula.gramtools.core.model.ImageNode)?.mask == MaskShape.RECT
            if (rounds) {
                SliderRow("Roundness", current.corner, 0f..0.5f, ::pct, { set(current.copy(corner = it)) }, live::finish, default = 0f)
            } else {
                Text("This shape has no corners to round.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        1 -> {
            val border = current.border ?: com.insula.gramtools.core.model.Border(0.02f, Color.White)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (current.border == null) "Change anything to add a border" else "Border", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (current.border != null) RemoveButton("Remove border") { setNow(current.copy(border = null)) }
            }
            val positions = com.insula.gramtools.core.model.BorderPosition.entries
            com.insula.gramtools.core.ui.SegmentedToggle(
                listOf("Inside", "Centre", "Outside"),
                selected = if (current.border == null) -1 else positions.indexOf(border.position),
                onSelect = { i -> setNow(current.copy(border = border.copy(position = positions[i]))) },
                modifier = Modifier.padding(vertical = 4.dp),
            )
            SliderRow("Thickness", border.width, 0.002f..0.15f, ::pct, { set(current.copy(border = border.copy(width = it))) }, live::finish)
            FillEditor(
                fill = border.paint,
                onDrag = { f -> set(current.copy(border = border.withPaint(f))) },
                onDragEnd = live::finish,
                onSet = { f -> setNow(current.copy(border = border.withPaint(f))) },
            )
        }
        2 -> {
            val shadow = current.shadow ?: com.insula.gramtools.core.model.Shadow(Color.fromHex("#40000000"), blur = 0.08f, offset = com.insula.gramtools.core.model.Vec2(0f, 0.03f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (current.shadow == null) "Change anything to add a shadow" else "Shadow", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (current.shadow != null) RemoveButton("Remove shadow") { setNow(current.copy(shadow = null)) }
            }
            SliderRow("Softness", shadow.blur, 0f..0.3f, ::pct, { set(current.copy(shadow = shadow.copy(blur = it))) }, live::finish)
            val dist = kotlin.math.hypot(shadow.offset.x, shadow.offset.y)
            val angle = shadowAngle(shadow.offset)
            SliderRow("Distance", dist, 0f..0.2f, ::pct, { set(current.copy(shadow = shadow.copy(offset = shadowOffset(it, angle)))) }, live::finish)
            AngleRow("Direction", angle, { set(current.copy(shadow = shadow.copy(offset = shadowOffset(maxOf(dist, 0.01f), it)))) }, live::finish, default = 90f)
            FillEditor(
                fill = shadow.paint,
                onDrag = { f -> set(current.copy(shadow = shadow.withPaint(f))) },
                onDragEnd = live::finish,
                onSet = { f -> setNow(current.copy(shadow = shadow.withPaint(f))) },
            )
        }
        else -> Text(
            "Pick a look, then fine-tune its corners, border or shadow here.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    }

    if (naming) {
        var name by remember { androidx.compose.runtime.mutableStateOf("My look ${saved.size + 1}") }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text("Save look") },
            text = { androidx.compose.material3.OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    naming = false
                    looks.capture(project, first, name, com.insula.gramtools.core.model.newId())?.let(onSave)
                }) { Text("Save") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { naming = false }) { Text("Cancel") } },
        )
    }
    deleting?.let { look ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete “${look.name}”?") },
            text = { Text("Layers that already use it keep their look.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { onDelete(look.id); deleting = null }) { Text("Delete") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** The main color of a paint (a gradient's first stop), for small previews. */
/** The little "photo" in each look's tile: sky over mint, light enough to read on any panel. */
private val TILE_PHOTO_TOP = com.insula.gramtools.core.ui.Pop.Sky
private val TILE_PHOTO_BOTTOM = com.insula.gramtools.core.ui.Pop.Mint

private fun mainColor(f: Fill): Int = when (f) {
    is Fill.Solid -> f.color.argb
    is Fill.LinearGradient -> f.stops.first().color.argb
    is Fill.RadialGradient -> f.stops.first().color.argb
    is Fill.SweepGradient -> f.stops.first().color.argb
    else -> 0xFF000000.toInt()
}

/** A little card showing [look] on a 40 dp square: its corners, border and shadow, scaled down. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LookTile(look: com.insula.gramtools.core.model.Look, selected: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    val side = 40.dp
    val tileShape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    Column(
        Modifier.width(68.dp).clip(tileShape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent, tileShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onClickLabel = look.name)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        androidx.compose.foundation.layout.Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
            // A light "photo" (readable on light and dark panels) with the look's frame placed as the
            // look places it: covering its edge (inside), on it (centre) or around it (outside).
            val b = look.border
            val frame = b?.let { (side * it.width).coerceIn(1.dp, 6.dp) } ?: 0.dp
            val outer = when (b?.position) {
                com.insula.gramtools.core.model.BorderPosition.OUTSIDE -> side + frame * 2
                com.insula.gramtools.core.model.BorderPosition.CENTER -> side + frame
                else -> side
            }
            val photo = outer - frame * 2
            val round = outer * look.corner.coerceIn(0f, 0.5f)
            val shape = androidx.compose.foundation.shape.RoundedCornerShape(round)
            val inner = androidx.compose.foundation.shape.RoundedCornerShape((round - frame).coerceAtLeast(0.dp))
            val sh = look.shadow
            val shadowColor = androidx.compose.ui.graphics.Color(sh?.let { mainColor(it.paint) } ?: 0).copy(alpha = 1f)
            androidx.compose.foundation.layout.Box(
                Modifier.size(outer)
                    .then(
                        if (sh != null) Modifier.shadow(
                            elevation = (side * (sh.blur + kotlin.math.hypot(sh.offset.x, sh.offset.y)) * 1.6f).coerceIn(2.dp, 14.dp),
                            shape = shape, clip = false, ambientColor = shadowColor, spotColor = shadowColor,
                        ) else Modifier,
                    )
                    .background(if (b != null) androidx.compose.ui.graphics.Color(mainColor(b.paint)) else TILE_PHOTO_TOP, shape),
                contentAlignment = Alignment.Center,
            ) {
                Spacer(
                    Modifier.size(photo).background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(listOf(TILE_PHOTO_TOP, TILE_PHOTO_BOTTOM)),
                        if (b != null) inner else shape,
                    ),
                )
            }
        }
        Text(look.name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}
