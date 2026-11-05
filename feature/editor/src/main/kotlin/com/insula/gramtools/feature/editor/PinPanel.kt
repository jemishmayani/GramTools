package com.insula.gramtools.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.PinEdits
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.centerX
import com.insula.gramtools.core.editing.geometry.centerY
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.Pin
import com.insula.gramtools.core.model.PinEdge
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Vec2

private val Edges = listOf(PinEdge.START, PinEdge.CENTER, PinEdge.END)

/**
 * Pin: where the selected layers hold on when the design is resized to another format. A spot on
 * the 3×3 grid pins to that side or corner (the middle keeps its place across and down); Stretch
 * makes it span the same share of the slide; Scale off keeps its size. Auto (no pin) lets Resize
 * place it, which suits most layers.
 */
@Composable
fun PinPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val node = ids.firstNotNullOfOrNull { project.findNode(it) } ?: return@PanelSurface
    if (ids.none { id -> project.layers.any { it.id == id } }) {
        // Inside a group, a layer moves with its group: the group's pin is what counts.
        Text("This is inside a group, which moves as one when resized. Select the group to pin it.", style = MaterialTheme.typography.bodyMedium)
        return@PanelSurface
    }
    val pin = node.pin
    fun set(next: Pin?) = store.dispatch("Pin", PinEdits.set(ids, next))
    Text(
        "Where it stays when you resize the design to another format.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Edges.forEach { v ->
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Edges.forEach { h ->
                        val on = pin != null && pin.horizontal == h && pin.vertical == v
                        AnchorSpot(on, "Pin to the ${spotName(h, v)}") { set(Pin(h, v, pin?.scale ?: true)) }
                    }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FilterChip(selected = pin == null, onClick = { set(null) }, label = { Text("Auto") })
            FilterChip(
                selected = pin?.horizontal == PinEdge.STRETCH,
                onClick = { val p = pin ?: Pin(); set(p.copy(horizontal = if (p.horizontal == PinEdge.STRETCH) PinEdge.CENTER else PinEdge.STRETCH)) },
                label = { Text("Stretch across") },
            )
            FilterChip(
                selected = pin?.vertical == PinEdge.STRETCH,
                onClick = { val p = pin ?: Pin(); set(p.copy(vertical = if (p.vertical == PinEdge.STRETCH) PinEdge.CENTER else PinEdge.STRETCH)) },
                label = { Text("Stretch down") },
            )
            FilterChip(
                selected = pin?.scale ?: true,
                onClick = { val p = pin ?: Pin(); set(p.copy(scale = !p.scale)) },
                label = { Text("Grow with the slide") },
            )
        }
    }
}

@Composable
private fun AnchorSpot(on: Boolean, description: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.size(34.dp).clip(RoundedCornerShape(8.dp))
            .background(if (on) colors.primaryContainer else colors.surfaceContainerHigh)
            .border(1.dp, if (on) colors.primary else colors.outlineVariant, RoundedCornerShape(8.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = on; contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Box(Modifier.size(if (on) 12.dp else 6.dp).clip(CircleShape).background(if (on) colors.primary else colors.outline)) }
}

private fun spotName(h: PinEdge, v: PinEdge): String {
    val across = when (h) { PinEdge.START -> "left"; PinEdge.END -> "right"; else -> "" }
    val down = when (v) { PinEdge.START -> "top"; PinEdge.END -> "bottom"; else -> "" }
    return when {
        across.isEmpty() && down.isEmpty() -> "middle"
        across.isEmpty() -> "$down middle"
        down.isEmpty() -> "middle $across"
        else -> "$down $across"
    }
}

/**
 * While the Pin panel is open: an anchor mark on each pinned layer where it holds on, and a dashed
 * line from it to the slide edge it keeps its distance from (both edges when stretched).
 */
fun DrawScope.drawPinMarks(project: Project, ids: List<String>, v: Viewport, style: OverlayStyle) {
    val w = project.slideSize.width.toFloat()
    for (id in ids) {
        val pin = project.findNode(id)?.pin ?: continue
        val b = project.artboardBounds(id) ?: continue
        val slide = project.slideRect((b.centerX / w).toInt().coerceIn(0, project.slides.lastIndex))
        val x = when (pin.horizontal) { PinEdge.START -> b.left; PinEdge.END -> b.right; else -> b.centerX }
        val y = when (pin.vertical) { PinEdge.START -> b.top; PinEdge.END -> b.bottom; else -> b.centerY }
        fun line(from: Vec2, to: Vec2) {
            val a = v.toScreen(from)
            val c = v.toScreen(to)
            drawLine(style.accent, Offset(a.x, a.y), Offset(c.x, c.y), strokeWidth = style.strokePx, pathEffect = style.dash)
        }
        if (pin.horizontal == PinEdge.START || pin.horizontal == PinEdge.STRETCH) line(Vec2(b.left, y), Vec2(slide.left, y))
        if (pin.horizontal == PinEdge.END || pin.horizontal == PinEdge.STRETCH) line(Vec2(b.right, y), Vec2(slide.right, y))
        if (pin.vertical == PinEdge.START || pin.vertical == PinEdge.STRETCH) line(Vec2(x, b.top), Vec2(x, slide.top))
        if (pin.vertical == PinEdge.END || pin.vertical == PinEdge.STRETCH) line(Vec2(x, b.bottom), Vec2(x, slide.bottom))
        val m = v.toScreen(Vec2(x, y))
        drawCircle(style.handleFill, style.handleRadiusPx * 1.1f, Offset(m.x, m.y))
        drawCircle(style.accent, style.handleRadiusPx * 0.7f, Offset(m.x, m.y))
    }
}
