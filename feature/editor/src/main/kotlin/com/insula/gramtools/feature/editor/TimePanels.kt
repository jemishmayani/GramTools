package com.insula.gramtools.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.ClipRuns
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.editing.VideoEdits
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.model.ImageNode
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.VideoClip
import com.insula.gramtools.core.ui.Choice
import com.insula.gramtools.core.ui.SideButton
import com.insula.gramtools.core.ui.NumberField
import com.insula.gramtools.core.ui.R as UiR
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToLong

/**
 * Length: how long the selected clip or layer is on screen, typed or stepped, and when it starts.
 * The layers after it on its slide move along, so no gap or overlap is left; the design's length
 * follows. A clip that doesn't loop can only play what's left of its file.
 */
@Composable
fun LengthPanel(project: Project, ids: List<String>, store: EditorStore) = PanelSurface {
    val id = ids.singleOrNull() ?: return@PanelSurface
    val node = project.findNode(id) ?: return@PanelSurface
    val length = ClipRuns.lengthOf(project, id)
    val start = ClipRuns.startOf(project, id)
    val max = ClipRuns.maxLengthMs(project, id)
    val clip = (node as? ImageNode)?.takeIf { it.isVideo }?.video
    Text("Plays for", style = MaterialTheme.typography.labelLarge)
    TimeStepper(
        valueMs = length, minMs = VideoEdits.MIN_PART_MS, maxMs = max, label = "Length",
        store = store, editLabel = "Length", set = { ClipRuns.setLength(id, it) },
    )
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        QUICK_LENGTHS.filter { it <= max }.forEach { ms ->
            Choice(
                selected = length == ms,
                onClick = { store.dispatch("Length", ClipRuns.setLength(id, ms), id) },
                label = { Text("${ms / 1000} s") },
            )
        }
    }
    if (clip != null && !clip.loop) {
        Text(
            "Up to ${seconds(max)}: the rest of the clip at ${speedWords(clip)}. For longer, loop it or slow it down.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SideButton(onClick = { store.dispatch("Loop", VideoEdits.change(ids) { it.copy(loop = true) }) }) { Text("Loop it") }
            val slower = (clip.speed / 2f).coerceAtLeast(VideoClip.MIN_SPEED)
            if (slower < clip.speed) {
                SideButton(onClick = { store.dispatch("Speed", ClipRuns.retime(id) { it.copy(speed = slower) }) }) { Text("Half speed") }
            }
        }
    }
    Text("Starts at", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp))
    TimeStepper(
        valueMs = start, minMs = 0L, maxMs = (com.insula.gramtools.core.editing.AnimationEdits.MAX_LENGTH_MS - length).coerceAtLeast(0L),
        label = "Start", store = store, editLabel = "Start", set = { ClipRuns.setStart(id, it) },
    )
    Text(
        "Layers after it on this slide move along with it. The design is ${seconds(project.timeline.durationMs)} long.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

private val QUICK_LENGTHS = listOf(1_000L, 2_000L, 3_000L, 5_000L, 10_000L)

private fun seconds(ms: Long) = "%.1f s".format(ms / 1000f)

private fun speedWords(clip: VideoClip) = if (clip.speed == 1f) "normal speed" else "${clip.speed}× speed"

/**
 * A time in seconds to type, with − and + on either side (0.1 s a press; holding one keeps going
 * and is one undo step).
 */
@Composable
private fun TimeStepper(
    valueMs: Long,
    minMs: Long,
    maxMs: Long,
    label: String,
    store: EditorStore,
    editLabel: String,
    set: (Long) -> com.insula.gramtools.core.editing.Command,
) {
    val latest by rememberUpdatedState(valueMs)
    val live = LiveEdit(store, editLabel)
    fun step(by: Long) = live.update(set((latest + by).coerceIn(minMs, maxMs)))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
        RepeatButton(UiR.drawable.gt_remove, "Shorter by 0.1 s".takeIf { label == "Length" } ?: "Earlier by 0.1 s", enabled = valueMs > minMs, onStep = { step(-STEP_MS) }, onDone = live::finish)
        NumberField(
            "$label (s)", valueMs / 1000f,
            { s -> store.dispatch(editLabel, set((s * 1000f).roundToLong().coerceIn(minMs, maxMs))) },
            Modifier.width(120.dp), decimals = 1,
        )
        RepeatButton(UiR.drawable.gt_add, "Longer by 0.1 s".takeIf { label == "Length" } ?: "Later by 0.1 s", enabled = valueMs < maxMs, onStep = { step(STEP_MS) }, onDone = live::finish)
    }
}

private const val STEP_MS = 100L

/** A tile that steps once when tapped and keeps stepping while held. */
@Composable
private fun RepeatButton(@androidx.annotation.DrawableRes icon: Int, label: String, enabled: Boolean, onStep: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val step by rememberUpdatedState(onStep)
    val done by rememberUpdatedState(onDone)
    val on by rememberUpdatedState(enabled)
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.size(48.dp).clip(shape).background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh)
            .semantics {
                role = Role.Button
                contentDescription = label
                onClick { if (on) { step(); done() }; true }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown()
                    if (!on) return@awaitEachGesture
                    val job = scope.launch {
                        step()
                        delay(REPEAT_AFTER_MS)
                        while (isActive && on) {
                            step()
                            delay(REPEAT_EVERY_MS)
                        }
                    }
                    waitForUpOrCancellation()
                    job.cancel()
                    done()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon), contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.35f),
            modifier = Modifier.size(22.dp),
        )
    }
}

private const val REPEAT_AFTER_MS = 400L
private const val REPEAT_EVERY_MS = 80L
