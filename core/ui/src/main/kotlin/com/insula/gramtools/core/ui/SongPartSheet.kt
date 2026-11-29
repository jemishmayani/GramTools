package com.insula.gramtools.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.SongPart

/**
 * Choose the part of a song that plays: the whole song's waveform ([peaks]) with the part between
 * two handles. Drag inside the part to slide it along the song (it keeps its length, which starts as
 * the design's), or drag a handle to make it longer or shorter. Play plays just that part, looping
 * ([onPlay], [onStop], with [position] polled for the moving line). Use picks it; Cancel adds nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongPartSheet(
    songMs: Long,
    peaks: FloatArray?,
    initial: SongPart,
    designMs: Long,
    onPlay: (fromMs: Long, toMs: Long) -> Unit,
    onStop: () -> Unit,
    position: () -> Long?,
    onUse: (SongPart) -> Unit,
    onCancel: () -> Unit,
) {
    var part by remember(initial) { mutableStateOf(initial.within(songMs)) }
    var playing by remember { mutableStateOf(false) }
    var mark by remember { mutableStateOf<Long?>(null) }
    // The moving line follows playback, a display frame at a time.
    LaunchedEffect(playing) {
        if (!playing) {
            mark = null
            return@LaunchedEffect
        }
        while (true) withFrameNanos { mark = position() }
    }
    fun stop() {
        if (playing) onStop()
        playing = false
    }
    ModalBottomSheet(
        onDismissRequest = { stop(); onCancel() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            Text("Choose the part that plays", style = MaterialTheme.typography.titleLarge)
            Text(
                "Slide the part along the song, or drag its edges.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            val wave = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            RangeStrip(
                totalMs = songMs, fromMs = part.fromMs, toMs = part.toMs,
                onChange = { a, b, _ -> part = SongPart(a, b).within(songMs) },
                // Hear the new part as soon as the finger lifts, if it was playing.
                onDone = { if (playing) onPlay(part.fromMs, part.toMs) },
                label = "Part of the song",
                minMs = SongPart.MIN_MS,
                movable = true,
                markMs = mark,
                height = 72.dp,
                background = { drawWaveform(peaks, wave) },
            )
            // The waveform takes a moment to work out for a long song: a sweeping bar until it's there.
            androidx.compose.animation.AnimatedVisibility(
                peaks == null,
                enter = androidx.compose.animation.fadeIn(Motion.quick()),
                exit = androidx.compose.animation.fadeOut(Motion.medium()) + androidx.compose.animation.shrinkVertically(Motion.medium()),
            ) {
                PopProgressBar(null, Modifier.padding(top = 8.dp), color = Pop.Sky, height = 8.dp)
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(clockTime(part.fromMs), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text(
                    "plays for ${clockTime(part.lengthMs)}",
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(clockTime(part.toMs), style = MaterialTheme.typography.labelMedium)
            }
            if (designMs > 0L && part.lengthMs != designMs.coerceAtMost(songMs)) {
                TextButton(onClick = { part = SongPart(part.fromMs, part.fromMs + designMs).within(songMs) }) {
                    Text("Match the design (${clockTime(designMs)})")
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = {
                    if (playing) stop() else {
                        onPlay(part.fromMs, part.toMs)
                        playing = true
                    }
                }) { Text(if (playing) "Stop" else "Play this part") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { stop(); onCancel() }) { Text("Cancel") }
                Button(onClick = { stop(); onUse(part) }) { Text("Use") }
            }
        }
    }
}
