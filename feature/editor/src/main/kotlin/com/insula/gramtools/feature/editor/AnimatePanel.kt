package com.insula.gramtools.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableLongState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.AnimationEdits
import com.insula.gramtools.core.editing.AnimationEdits.motion
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.MotionCatalog
import com.insula.gramtools.core.editing.MotionPreset
import com.insula.gramtools.core.editing.MotionSetting
import com.insula.gramtools.core.editing.MotionSlot
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Easing
import com.insula.gramtools.core.model.Motion
import com.insula.gramtools.core.model.MotionDirection
import com.insula.gramtools.core.model.MotionState
import com.insula.gramtools.core.model.Motions
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.TextNode
import com.insula.gramtools.core.model.TextSplit
import com.insula.gramtools.core.ui.GtToggleButton
import com.insula.gramtools.core.ui.SegmentedToggle
import com.insula.gramtools.core.ui.SliderRow
import com.insula.gramtools.core.ui.R as UiR

/**
 * Animate: with layers selected, their In, Out and Loop (preset tiles that play, then the
 * settings that matter for the chosen preset); with nothing selected, Animate design and the
 * design's length.
 */
@Composable
fun AnimatePanel(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel) = PanelSurface {
    // One clock for every tile's little preview, read only while drawing (no rebuilds per frame).
    val clock = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { clock.longValue = (it - start) / 1_000_000L }
    }
    if (ids.isEmpty()) DesignAnimation(project, store, vm, clock) else LayerMotion(project, ids, store, vm, clock)
}

@Composable
private fun LayerMotion(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel, clock: MutableLongState) {
    val first = AnimationEdits.first(project, ids) ?: return
    val nodes = ids.mapNotNull { project.findNode(it) }
    val isText = nodes.all { it is TextNode }
    // Each kind of layer gets its own motions, best first: arrows draw on, lines unroll, photos zoom...
    val kind = MotionCatalog.kindOf(nodes)
    var tab by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    val slot = MotionSlot.entries[tab]
    SegmentedToggle(listOf("In", "Out", "Loop"), selected = tab, onSelect = { tab = it }, modifier = Modifier.padding(bottom = 8.dp))
    val current = first.animation.motion(slot)
    val presets = MotionCatalog.presetsFor(slot, kind)

    fun preview(m: Motion?) {
        if (m == null) return
        val p = store.project.value
        val len = p.timeline.durationMs
        val a = p.findNode(ids.first())?.animation ?: return
        val start = a.startMs
        val end = a.endMs ?: len
        when (slot) {
            MotionSlot.IN -> vm.playRange(start, start + m.delayMs + m.durationMs + 400L)
            MotionSlot.OUT -> vm.playRange((end - m.delayMs - m.durationMs - 300L).coerceAtLeast(start), end)
            MotionSlot.LOOP -> vm.playRange(start, (start + m.durationMs * 2).coerceAtMost(end))
        }
    }

    Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PresetTile("None", null, slot, current == null, clock, kind) { store.dispatch("Animation", AnimationEdits.set(ids, slot, null)) }
        presets.forEach { preset ->
            val name = if (slot == MotionSlot.OUT) preset.outName ?: preset.inName else preset.inName
            PresetTile(name, preset, slot, current?.preset == preset.id, clock, kind) {
                // Each layer gets the preset tuned to itself (direction from where it sits, speed from its
                // size); several layers are staggered in reading order. One layer keeps its delay.
                store.dispatch("Animation", AnimationEdits.setSmart(ids, slot, preset, keepDelay = ids.size == 1))
                preview(store.project.value.findNode(ids.first())?.animation.motion(slot))
            }
        }
    }
    val m = current ?: return
    val preset = MotionCatalog.preset(m.preset) ?: return
    MotionSettings(m, preset, slot, isText, ids, store, project, onReplay = { preview(store.project.value.findNode(ids.first())?.animation.motion(slot)) })
}

/** Settings for the chosen preset: only the ones that change it. */
@Composable
private fun MotionSettings(m: Motion, preset: MotionPreset, slot: MotionSlot, isText: Boolean, ids: List<String>, store: EditorStore, project: Project, onReplay: () -> Unit) {
    val live = LiveEdit(store, "Animation")
    fun change(f: (Motion) -> Motion) = live.update(AnimationEdits.change(ids, slot, f))
    val finish = { live.finish(); onReplay() }
    val s = preset.settings
    val loop = slot == MotionSlot.LOOP
    if (MotionSetting.SPEED in s) {
        val range = if (loop) 0.4f..10f else 0.15f..3f
        SliderRow(if (loop) "Cycle" else "Duration", m.durationMs / 1000f, range, { "%.1f s".format(it) },
            { v -> change { it.copy(durationMs = (v * 1000f).toLong().coerceAtLeast(50L)) } }, finish, default = preset.defaults.durationMs / 1000f)
    }
    if (MotionSetting.DELAY in s && !loop) {
        val stagger = AnimationEdits.staggerOf(project, ids, slot)
        if (stagger == null) {
            SliderRow("Delay", m.delayMs / 1000f, 0f..5f, { "%.1f s".format(it) }, { v -> change { it.copy(delayMs = (v * 1000f).toLong()) } }, finish)
        } else {
            // Several layers: each keeps its own motion; this spaces them out one after another.
            SliderRow("Stagger", stagger / 1000f, 0f..1f, { "%.2f s".format(it) }, { v -> live.update(AnimationEdits.restagger(ids, slot, (v * 1000f).toLong())) }, finish)
        }
    }
    if (MotionSetting.STRENGTH in s) {
        SliderRow("Strength", m.strength, 0f..2f, { "${(it * 100).toInt()}%" }, { v -> change { it.copy(strength = v) } }, finish, default = 1f)
    }
    val directions = MotionCatalog.directionsFor(preset, project.findNode(ids.first()))
    if (MotionSetting.DIRECTION in s && directions.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Direction", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
            // Out: the arrow shows which way the layer leaves.
            val shown = if (slot == MotionSlot.OUT) m.direction?.let(AnimationEdits::opposite) else m.direction
            directions.forEach { d ->
                GtToggleButton(directionIcon(d), directionName(d), shown == d) {
                    store.dispatch("Animation", AnimationEdits.change(ids, slot) { it.copy(direction = if (slot == MotionSlot.OUT) AnimationEdits.opposite(d) else d) })
                    onReplay()
                }
            }
        }
    }
    if (MotionSetting.BY in s && isText && !preset.textOnly) {
        ChipRow("Text", listOf(null, TextSplit.LETTER, TextSplit.WORD, TextSplit.LINE), m.by, { it?.let(::splitName) ?: "Whole" }) { by ->
            store.dispatch("Animation", AnimationEdits.change(ids, slot) { it.copy(by = by) })
            onReplay()
        }
    }
    if (MotionSetting.OVERLAP in s || (m.by != null && isText)) {
        SliderRow("Overlap", m.stagger, 0f..1f, { "${(it * 100).toInt()}%" }, { v -> change { it.copy(stagger = v) } }, finish, default = preset.defaults.stagger)
    }
    if (MotionSetting.EASING in s && !loop) {
        ChipRow("Feel", listOf(Easing.SMOOTH, Easing.SPRING, Easing.BACK_OUT, Easing.EASE_IN_OUT, Easing.LINEAR), m.easing, ::easingName) { e ->
            store.dispatch("Animation", AnimationEdits.change(ids, slot) { it.copy(easing = e) })
            onReplay()
        }
    }
}

@Composable
private fun <T> ChipRow(label: String, options: List<T>, selected: T, name: (T) -> String, onPick: (T) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(72.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            options.forEach { o -> FilterChip(selected = o == selected, onClick = { onPick(o) }, label = { Text(name(o)) }) }
        }
    }
}

/** Nothing selected: one-tap motion for the whole design, its length, and removing it all. */
@Composable
private fun DesignAnimation(project: Project, store: EditorStore, vm: EditorViewModel, clock: MutableLongState) {
    Text("Animate design", style = MaterialTheme.typography.titleSmall)
    Text(
        "Every layer arrives in reading order: backgrounds first, then from the top down. Each one stays editable.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 8.dp),
    )
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimationEdits.DesignStyle.entries.forEach { style ->
            OutlinedCard(
                onClick = {
                    store.dispatch("Animate design", AnimationEdits.animateDesign(style))
                    vm.seek(0L)
                    vm.play()
                },
                modifier = Modifier.width(132.dp),
            ) {
                Column(Modifier.padding(10.dp)) {
                    StylePreview(style, clock)
                    Text(style.label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
                    Text(style.blurb, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    val len = project.timeline.durationMs
    if (len > 0L) {
        val live = LiveEdit(store, "Design length")
        SliderRow("Length", len / 1000f, 1f..60f, { "${it.toInt()} s" }, { v -> live.update(AnimationEdits.setLength((v * 1000f).toLong() / 500L * 500L)) }, live::finish, default = 5f)
        OutlinedButton(onClick = { vm.pause(); store.dispatch("Remove animation", AnimationEdits.clearAll) }, modifier = Modifier.padding(top = 4.dp)) {
            Text("Remove all animation")
        }
    } else {
        Text(
            "Or select a layer and pick how it comes in, goes out or moves while it's shown.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** A preset tile: a small square (or "Aa" for text presets) playing the motion over and over. */
@Composable
private fun PresetTile(name: String, preset: MotionPreset?, slot: MotionSlot, selected: Boolean, clock: MutableLongState, kind: MotionCatalog.ObjectKind, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = colors.primary
    val shape = RoundedCornerShape(12.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(72.dp).clickable(onClick = onClick)) {
        Canvas(
            Modifier.size(64.dp).clip(shape).background(colors.surfaceContainerHigh)
                .border(BorderStroke(if (selected) 2.dp else 1.dp, if (selected) accent else colors.outlineVariant), shape),
        ) {
            val m = preset?.defaults ?: return@Canvas
            val cycle = (if (slot == MotionSlot.LOOP) m.durationMs else m.durationMs + 700L).coerceAtLeast(400L)
            val t = clock.longValue % cycle
            val state = when (slot) {
                MotionSlot.LOOP -> Motions.loop(m, t.toFloat() / m.durationMs, density / 3f)
                else -> {
                    val p = (t.toFloat() / m.durationMs).coerceIn(0f, 1f)
                    val r = m.easing.transform(p).let { if (slot == MotionSlot.OUT) 1f - it else it }
                    Motions.preset(m, r, density / 3f, raw = if (slot == MotionSlot.OUT) 1f - p else p)
                }
            }
            when {
                preset.textOnly -> drawBars(state, accent)
                kind == MotionCatalog.ObjectKind.ARROW || kind == MotionCatalog.ObjectKind.DASHED_ARROW ->
                    drawArrowGlyph(state, accent, dashed = kind == MotionCatalog.ObjectKind.DASHED_ARROW)
                kind == MotionCatalog.ObjectKind.LINE -> drawSquare(state, accent, bar = true)
                else -> drawSquare(state, accent, round = kind == MotionCatalog.ObjectKind.PHOTO || preset.id == "iris")
            }
        }
        Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
    }
}

/** A square (or a bar for lines) showing a motion: moves, turns, scales (from an edge when unrolling), wipes, iris, trace. */
private fun DrawScope.drawSquare(s: MotionState, color: Color, bar: Boolean = false, round: Boolean = false) {
    val w = if (bar) size.minDimension * 0.7f else size.minDimension * 0.42f
    val h = if (bar) size.minDimension * 0.1f else w
    val c = Offset(size.width / 2f + s.dx, size.height / 2f + s.dy)
    val tint = color.copy(alpha = color.alpha * s.opacity.coerceIn(0f, 1f))
    translate(c.x, c.y) {
        rotate(s.rotation, Offset.Zero) {
            val pivot = when (s.edge) {
                MotionDirection.LEFT -> Offset(-w / 2f, 0f)
                MotionDirection.RIGHT -> Offset(w / 2f, 0f)
                MotionDirection.UP -> Offset(0f, -h / 2f)
                MotionDirection.DOWN -> Offset(0f, h / 2f)
                null -> Offset.Zero
            }
            scale(s.scaleX, s.scaleY, pivot) {
                val f = s.reveal?.fraction ?: 1f
                val irisR = s.iris?.let { it * kotlin.math.hypot(w, h) / 2f }
                val path = androidx.compose.ui.graphics.Path().apply {
                    if (irisR != null) addOval(androidx.compose.ui.geometry.Rect(Offset.Zero, irisR)) else addRect(androidx.compose.ui.geometry.Rect(-w, -h, -w / 2f + w * f, h))
                }
                clipPath(path) {
                    val trim = s.trim
                    val corner = if (round) CornerRadius(w / 2f) else CornerRadius(minOf(w, h) * 0.18f)
                    if (trim != null && trim < 1f) {
                        // Trace: the outline goes round, then the fill comes in.
                        val outline = androidx.compose.ui.graphics.Path().apply {
                            addRoundRect(androidx.compose.ui.geometry.RoundRect(-w / 2f, -h / 2f, w / 2f, h / 2f, corner))
                        }
                        val measure = androidx.compose.ui.graphics.PathMeasure().apply { setPath(outline, true) }
                        val seg = androidx.compose.ui.graphics.Path()
                        measure.getSegment(0f, measure.length * (trim / 0.7f).coerceIn(0f, 1f), seg, true)
                        drawPath(seg, tint, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
                        val fillIn = ((trim - 0.6f) / 0.4f).coerceIn(0f, 1f)
                        if (fillIn > 0f) drawRoundRect(tint.copy(alpha = tint.alpha * fillIn), Offset(-w / 2f, -h / 2f), Size(w, h), corner)
                    } else {
                        drawRoundRect(tint, Offset(-w / 2f, -h / 2f), Size(w, h), corner)
                    }
                }
            }
        }
    }
}

/** An arrow showing a motion: drawn on from its start, pointing (nudging forward), dashes flowing. */
private fun DrawScope.drawArrowGlyph(s: MotionState, color: Color, dashed: Boolean) {
    val tint = color.copy(alpha = color.alpha * s.opacity.coerceIn(0f, 1f))
    val x0 = size.width * 0.18f
    val x1 = size.width * 0.82f
    val y = size.height / 2f
    val stroke = 3.dp.toPx()
    translate(s.dx + s.nudge, s.dy) {
        rotate(s.rotation, Offset(size.width / 2f, y)) {
            scale(s.scaleX, s.scaleY, if (s.edge == MotionDirection.LEFT) Offset(x0, y) else if (s.edge == MotionDirection.RIGHT) Offset(x1, y) else Offset(size.width / 2f, y)) {
                val f = s.reveal?.fraction ?: 1f
                clipRect(0f, 0f, x0 + (x1 - x0 + 20.dp.toPx()) * f, size.height) {
                    val tip = x0 + (x1 - x0) * (s.trim ?: 1f).coerceIn(0f, 1f)
                    val dash = 6.dp.toPx()
                    val effect = if (dashed) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(dash, dash * 0.7f), -s.dashPhase * dash * 1.7f) else null
                    drawLine(tint, Offset(x0, y), Offset(tip - 4.dp.toPx(), y), strokeWidth = stroke, pathEffect = effect, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    if (tip > x0 + 8.dp.toPx()) {
                        val head = androidx.compose.ui.graphics.Path().apply {
                            moveTo(tip, y); lineTo(tip - 10.dp.toPx(), y - 7.dp.toPx()); lineTo(tip - 10.dp.toPx(), y + 7.dp.toPx()); close()
                        }
                        drawPath(head, tint)
                    }
                }
            }
        }
    }
}

/** Text presets: three short bars as words, each with its own piece state. */
private fun DrawScope.drawBars(s: MotionState, color: Color) {
    val n = 3
    val bw = size.width * 0.2f
    val bh = size.height * 0.14f
    val y = size.height / 2f - bh / 2f
    for (k in 0 until n) {
        val st = s.pieces?.stateOf(k, n) ?: s
        val x = size.width * 0.14f + k * (bw + size.width * 0.06f)
        translate(st.dx, st.dy) {
            val f = st.reveal?.fraction ?: 1f
            clipRect(x, y - bh, x + bw * f, y + bh * 2f) {
                scale(st.scaleX, st.scaleY, Offset(x + bw / 2f, y + bh / 2f)) {
                    drawRoundRect(color.copy(alpha = color.alpha * st.opacity.coerceIn(0f, 1f)), Offset(x, y), Size(bw, bh), CornerRadius(bh / 2f))
                }
            }
        }
    }
}

/** Animate design styles: a small stack (backdrop, picture, lines) arriving in that style. */
@Composable
private fun StylePreview(style: AnimationEdits.DesignStyle, clock: MutableLongState) {
    val colors = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().size(72.dp).clip(RoundedCornerShape(8.dp)).background(colors.surfaceContainerHigh)) {
        val t = clock.longValue % 3200L
        val parts = listOf(
            Triple(Offset(0.1f, 0.12f), Size(0.8f, 0.42f), AnimationEdits.Role.PHOTO),
            Triple(Offset(0.1f, 0.62f), Size(0.6f, 0.1f), AnimationEdits.Role.HEADLINE),
            Triple(Offset(0.1f, 0.78f), Size(0.45f, 0.08f), AnimationEdits.Role.BODY),
        )
        val gap = when (style) { AnimationEdits.DesignStyle.SNAPPY -> 90L; AnimationEdits.DesignStyle.EDITORIAL -> 210L; else -> 150L }
        val ms = when (style) { AnimationEdits.DesignStyle.SNAPPY -> 450L; AnimationEdits.DesignStyle.EDITORIAL -> 900L; else -> 780L }
        parts.forEachIndexed { i, (o, sz, role) ->
            val m = when (style) {
                AnimationEdits.DesignStyle.CALM -> Motion(if (role == AnimationEdits.Role.PHOTO) "zoom-out" else "rise", ms, strength = 0.4f)
                AnimationEdits.DesignStyle.SNAPPY -> Motion(if (role == AnimationEdits.Role.PHOTO) "pop" else "slide", ms, easing = Easing.BACK_OUT, strength = 0.3f)
                AnimationEdits.DesignStyle.BOUNCY -> Motion("pop", ms, easing = Easing.SPRING)
                AnimationEdits.DesignStyle.EDITORIAL -> Motion("wipe", ms, direction = MotionDirection.RIGHT)
            }
            val p = ((t - 200L - i * gap).toFloat() / ms).coerceIn(0f, 1f)
            val st = Motions.preset(m, m.easing.transform(p), density / 3f, raw = p)
            val left = o.x * size.width
            val top = o.y * size.height
            val w = sz.width * size.width
            val h = sz.height * size.height
            translate(st.dx, st.dy) {
                scale(st.scaleX, st.scaleY, Offset(left + w / 2f, top + h / 2f)) {
                    clipRect(left, top, left + w * (st.reveal?.fraction ?: 1f), top + h) {
                        drawRoundRect(colors.primary.copy(alpha = (if (i == 0) 0.45f else 0.85f) * st.opacity.coerceIn(0f, 1f)), Offset(left, top), Size(w, h), CornerRadius(4.dp.toPx()))
                    }
                }
            }
        }
    }
}

internal fun directionIcon(d: MotionDirection) = when (d) {
    MotionDirection.UP -> UiR.drawable.gt_arrow_upward
    MotionDirection.DOWN -> UiR.drawable.gt_arrow_downward
    MotionDirection.LEFT -> UiR.drawable.gt_chevron_left
    MotionDirection.RIGHT -> UiR.drawable.gt_chevron_right
}

internal fun directionName(d: MotionDirection) = when (d) {
    MotionDirection.UP -> "Up"
    MotionDirection.DOWN -> "Down"
    MotionDirection.LEFT -> "Left"
    MotionDirection.RIGHT -> "Right"
}

private fun splitName(s: TextSplit) = when (s) {
    TextSplit.LETTER -> "Letters"
    TextSplit.WORD -> "Words"
    TextSplit.LINE -> "Lines"
}

private fun easingName(e: Easing) = when (e) {
    Easing.SMOOTH -> "Smooth"
    Easing.SPRING -> "Spring"
    Easing.BACK_OUT -> "Overshoot"
    Easing.EASE_IN_OUT -> "Ease"
    Easing.LINEAR -> "Steady"
    Easing.EASE_IN -> "Ease in"
    Easing.EASE_OUT -> "Ease out"
    Easing.HOLD -> "Hold"
}
