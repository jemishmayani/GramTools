package com.insula.gramtools.core.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
 * Choose the part of a song that plays.
 *
 * Up close ([SongScroller]) the part sits in a fixed window and the song slides under it; below, the
 * whole song ([RangeStrip]) with the part's handles to move it or change its length. Highlights
 * (the loudest stretches, where a chorus or drop comes in) are one tap away and play straight
 * away; lengths can be picked (one that fits the design first, named by [fitLabel]). ± nudge the
 * start by half a second. [note] says what the part means for the design (e.g. how long each photo
 * shows); by default, how it fits [designMs]. Play loops the part ([onPlay], [onStop], with
 * [position] polled for the moving line). Use picks it; Cancel adds nothing.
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
    fitLabel: String = "Fit the design",
    note: ((partMs: Long) -> String?)? = null,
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
    fun play() {
        onPlay(part.fromMs, part.toMs)
        playing = true
    }
    /** A new part: heard at once when it's playing (or when [audition], e.g. a highlight tapped). */
    fun choose(p: SongPart, audition: Boolean = false) {
        part = p.within(songMs)
        if (playing || audition) play()
    }
    val highlights = remember(peaks, part.lengthMs, songMs) {
        peaks?.let { com.insula.gramtools.core.model.SongAnalysis.highlights(it, songMs, part.lengthMs) }.orEmpty()
    }
    ModalBottomSheet(
        onDismissRequest = { stop(); onCancel() },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(bottom = 12.dp),
        ) {
            Text("Choose the part that plays", style = MaterialTheme.typography.titleLarge)
            Text(
                "Start from a highlight, or slide the song under the window.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
            )
            // Highlights: where the song gets loudest for the part's length. Tapping one plays it.
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PopChip("From the start", { choose(SongPart(0L, part.lengthMs), audition = true) }, selected = part.fromMs == 0L)
                highlights.forEachIndexed { i, t ->
                    PopChip(
                        (if (i == 0) "\u2605 Highlight " else "Highlight ") + clockTime(t).substringBefore('.'),
                        { choose(SongPart(t, t + part.lengthMs), audition = true) },
                        color = Pop.Butter, selected = part.fromMs == t,
                    )
                }
                if (peaks != null && highlights.isEmpty() && part.lengthMs < songMs) {
                    Text("No clear highlight in this song", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            SongScroller(
                songMs = songMs, loudness = peaks, part = part, markMs = mark,
                onMoved = { part = it }, onDone = { if (playing) play() },
            )
            // The waveform takes a moment to work out for a long song: a sweeping bar until it's there.
            androidx.compose.animation.AnimatedVisibility(
                peaks == null,
                enter = androidx.compose.animation.fadeIn(Motion.quick()),
                exit = androidx.compose.animation.fadeOut(Motion.medium()) + androidx.compose.animation.shrinkVertically(Motion.medium()),
            ) {
                PopProgressBar(null, Modifier.padding(top = 8.dp), color = Pop.Sky, height = 8.dp)
            }
            // Where it starts, to the half second, and how long it plays.
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                GtIconButton(R.drawable.gt_chevron_left, "Start half a second earlier", { choose(SongPart(part.fromMs - NUDGE_MS, part.toMs - NUDGE_MS)) }, enabled = part.fromMs > 0L)
                Text(clockTime(part.fromMs), style = MaterialTheme.typography.titleMedium)
                GtIconButton(R.drawable.gt_chevron_right, "Start half a second later", { choose(SongPart(part.fromMs + NUDGE_MS, part.toMs + NUDGE_MS)) }, enabled = part.toMs < songMs)
                Spacer(Modifier.weight(1f))
                Text(
                    mark?.let { "playing ${clockTime(it)}" } ?: "plays for ${clockTime(part.lengthMs)}",
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // The whole song: drag the part along it, or its handles to change its length.
            Text(
                "Whole song \u00b7 ${clockTime(songMs).substringBefore('.')}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
            val wave = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
            RangeStrip(
                totalMs = songMs, fromMs = part.fromMs, toMs = part.toMs,
                onChange = { a, b, _ -> part = SongPart(a, b).within(songMs) },
                // Hear the new part as soon as the finger lifts, if it was playing.
                onDone = { if (playing) play() },
                label = "Part of the song",
                minMs = SongPart.MIN_MS,
                movable = true,
                markMs = mark,
                height = 48.dp,
                background = { drawWaveform(peaks, wave) },
            )
            // Lengths: the one that fits the design first, then the usual Reel lengths.
            val lengths = buildList {
                if (designMs > 0L) add(designMs.coerceAtMost(songMs) to "$fitLabel (${seconds(designMs)})")
                listOf(15_000L, 30_000L, 60_000L).filter { it < songMs && it != designMs }.forEach { add(it to seconds(it)) }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Length", style = MaterialTheme.typography.labelLarge)
                lengths.forEach { (ms, words) ->
                    PopChip(words, { choose(SongPart(part.fromMs, part.fromMs + ms)) }, selected = part.lengthMs == ms)
                }
            }
            val said = note?.invoke(part.lengthMs) ?: designNote(designMs, part.lengthMs)
            if (said != null) {
                Text(
                    said, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(onClick = { if (playing) stop() else play() }) { Text(if (playing) "Stop" else "Play this part") }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { stop(); onCancel() }) { Text("Cancel") }
                Button(onClick = { stop(); onUse(part) }) { Text("Use") }
            }
        }
    }
}

/** How far the ‹ and › buttons move the start. */
private const val NUDGE_MS = 500L

/** "15 s", "7.5 s". */
private fun seconds(ms: Long): String = if (ms % 1000L == 0L) "${ms / 1000L} s" else "%.1f s".format(ms / 1000f)

/** What a part means for a design of [designMs] (0: none, nothing to say). */
private fun designNote(designMs: Long, partMs: Long): String? = when {
    designMs <= 0L -> null
    partMs > designMs + 50L -> "The design is ${seconds(designMs)}, so the song stops after ${seconds(designMs)} of this part."
    partMs < designMs - 50L -> "The design is ${seconds(designMs)}: the music ends ${seconds(designMs - partMs)} before it does."
    else -> null
}
