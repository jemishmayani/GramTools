package com.insula.gramtools.feature.editor

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.TransitionEdits
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.MotionDirection
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.Transition
import com.insula.gramtools.core.model.TransitionKind
import com.insula.gramtools.core.model.Transitions
import com.insula.gramtools.core.ui.GtToggleButton
import com.insula.gramtools.core.ui.PopChip
import com.insula.gramtools.core.ui.SliderRow

/** What each kind is called. */
internal fun transitionName(kind: TransitionKind): String = when (kind) {
    TransitionKind.FADE -> "Fade"
    TransitionKind.DIP -> "Fade out and in"
    TransitionKind.SLIDE -> "Slide over"
    TransitionKind.PUSH -> "Push"
    TransitionKind.WIPE -> "Wipe"
    TransitionKind.ZOOM -> "Zoom"
    TransitionKind.BLUR -> "Blur"
    TransitionKind.CIRCLE -> "Circle"
}

/**
 * Transition: how the selected photo or clip comes in over the one before it. Picking a kind plays
 * it; its time and (for the kinds that travel) direction follow, and it can go between all of them.
 */
@Composable
fun TransitionPanel(project: Project, ids: List<String>, store: EditorStore, vm: EditorViewModel) = PanelSurface {
    val id = ids.singleOrNull() ?: return@PanelSurface
    val node = project.findNode(id) as? ImageNode ?: return@PanelSurface
    val before = Transitions.before(project, id)
    if (before == null) {
        Text("A transition goes between two photos or clips. Select one that comes right after another.", style = MaterialTheme.typography.bodyMedium)
        return@PanelSurface
    }
    val current = node.transition
    val start = node.animation?.startMs ?: 0L

    fun play() {
        val t = (store.project.value.findNode(id) as? ImageNode)?.transition ?: return
        vm.playRange((start - LEAD_MS - if (t.kind == TransitionKind.DIP) t.durationMs / 2 else 0L).coerceAtLeast(0L), start + t.durationMs + LEAD_MS)
    }

    fun pick(t: Transition) {
        store.dispatch("Transition", TransitionEdits.set(id, t))
        play()
    }
    Text("From \u201c${before.name}\u201d to \u201c${node.name}\u201d", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PopChip("None", { store.dispatch("Transition", TransitionEdits.set(id, null)) }, selected = current == null)
        TransitionKind.entries.forEach { kind ->
            PopChip(transitionName(kind), { pick(current?.copy(kind = kind) ?: Transition(kind)) }, selected = current?.kind == kind)
        }
    }
    if (current != null) {
        val live = LiveEdit(store, "Transition time")
        SliderRow(
            "Time", current.durationMs / 1000f, Transition.MIN_MS / 1000f..Transition.MAX_MS / 1000f, { "%.1f s".format(it) },
            { v -> live.update(TransitionEdits.set(id, current.copy(durationMs = (Math.round(v * 10f) * 100L).coerceIn(Transition.MIN_MS, Transition.MAX_MS)))) },
            { live.finish(); play() }, default = 0.5f,
        )
        if (current.travels) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Moves", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(end = 8.dp))
                MotionDirection.entries.forEach { d ->
                    GtToggleButton(directionIcon(d), directionName(d), current.direction == d, onCheckedChange = { pick(current.copy(direction = d)) })
                }
            }
        }
    }
    val joins = Transitions.joins(project)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (current != null) OutlinedButton(onClick = ::play) { Text("Play") }
        if (joins.size > 1 && joins.any { it.transition != current }) {
            OutlinedButton(onClick = { store.dispatch("Transitions", TransitionEdits.setAll(current)) }) {
                Text(if (current == null) "Remove all ${joins.count { it.transition != null }}" else "Use between all ${joins.size + 1}")
            }
        }
    }
}

/** How much plays before and after a transition when it's shown. */
private const val LEAD_MS = 600L
