package com.insula.gramtools.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * A progress bar as Android draws them: a wave for what's done, a plain line for what's left.
 *
 * With a [progress] (0..1) the wave glides to each new value and keeps rolling, so it looks alive
 * even while one step takes a while. With null (amount not known) a piece of wave sweeps across.
 */
@Composable
fun PopProgressBar(progress: Float?, modifier: Modifier = Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    val rest = MaterialTheme.colorScheme.secondaryContainer
    val loop = rememberInfiniteTransition(label = "progress")
    val roll = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(ROLL_MS, easing = LinearEasing)), label = "roll")
    val sweep = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(SWEEP_MS, easing = Motion.Standard)), label = "sweep")
    val fill = animateFloatAsState(progress?.coerceIn(0f, 1f) ?: 0f, Motion.long(), label = "fill")
    val known = progress != null
    val wave = remember { Path() }
    Spacer(
        modifier
            .fillMaxWidth()
            .height(12.dp)
            .drawBehind {
                val thick = 4.dp.toPx()
                val end = thick / 2f
                val y = size.height / 2f
                // The room the line's round ends can move in.
                val w = size.width - thick
                val gap = thick * 2f
                val (from, to) = if (known) 0f to w * fill.value else {
                    val x = w * ((1f + SEGMENT) * sweep.value - SEGMENT)
                    x.coerceAtLeast(0f) to (x + w * SEGMENT).coerceAtMost(w)
                }
                fun line(a: Float, b: Float) {
                    if (b > a) drawLine(rest, Offset(end + a, y), Offset(end + b, y), strokeWidth = thick, cap = StrokeCap.Round)
                }
                if (from > gap) line(0f, from - gap)
                line(to + gap, w)
                if (to <= from) return@drawBehind
                val length = 32.dp.toPx()
                // Flat at the very start and end, so it doesn't stick out of the line.
                val tall = 3.dp.toPx() * if (known) (minOf(fill.value, 1f - fill.value) * 12f).coerceIn(0f, 1f) else 1f
                wave.rewind()
                var x = from
                while (true) {
                    val at = y + tall * sin((x / length - roll.value) * 2f * PI.toFloat())
                    if (x == from) wave.moveTo(end + x, at) else wave.lineTo(end + x, at)
                    if (x >= to) break
                    x = (x + 2.dp.toPx()).coerceAtMost(to)
                }
                drawPath(wave, accent, style = Stroke(thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            .semantics {
                progressBarRangeInfo = if (progress == null) ProgressBarRangeInfo.Indeterminate
                else ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f)
            },
    )
}

/**
 * What a screen is busy with, as a label over a [PopProgressBar]. Slides in when [work] has run for
 * [delayMs] (quick jobs don't flash), and when it ends the bar fills to the end before it slides away.
 * With [card] it floats as a card (over a canvas); otherwise it sits flat in a column.
 */
@Composable
fun WorkBanner(
    work: Work?,
    modifier: Modifier = Modifier,
    card: Boolean = false,
    delayMs: Long = SHOW_AFTER_MS,
) {
    val last = remember { LastWork() }
    if (work != null) last.value = work
    var visible by remember { mutableStateOf(false) }
    var finishing by remember { mutableStateOf(false) }
    val busy = work != null
    LaunchedEffect(busy) {
        if (busy) {
            finishing = false
            if (!visible) {
                delay(delayMs)
                visible = true
            }
        } else if (visible) {
            finishing = true
            delay(Motion.LONG + FINISH_HOLD_MS)
            visible = false
        }
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(Motion.medium()) + expandVertically(Motion.medium()),
        exit = fadeOut(Motion.medium()) + shrinkVertically(Motion.medium()),
        modifier = modifier,
    ) {
        val w = work ?: last.value ?: return@AnimatedVisibility
        val shape = MaterialTheme.shapes.medium
        val look = if (card) {
            Modifier.padding(4.dp).widthIn(max = 420.dp).shadow(3.dp, shape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow, shape).padding(horizontal = 14.dp, vertical = 10.dp)
        } else Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        Column(Modifier.fillMaxWidth().then(look)) {
            Text(
                if (finishing) w.label else w.text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            PopProgressBar(if (finishing) 1f else if (w.known) w.fraction else null)
        }
    }
}

/**
 * A whole screen waiting for something (opening a design, drawing slides): [label] over a bar, in
 * the middle of [modifier]. Fades in only after [delayMs], so a quick load shows nothing at all.
 */
@Composable
fun LoadingBar(
    label: String,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    delayMs: Long = SHOW_AFTER_MS,
) {
    var visible by remember { mutableStateOf(delayMs <= 0L) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        visible = true
    }
    androidx.compose.foundation.layout.Box(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
        AnimatedVisibility(visible, enter = fadeIn(Motion.medium()), exit = fadeOut(Motion.quick())) {
            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(bottom = 14.dp))
                PopProgressBar(progress, Modifier.widthIn(max = 220.dp))
            }
        }
    }
}

/** The last work shown, so the banner keeps its words while it slides away. */
private class LastWork {
    var value: Work? = null
}

private const val ROLL_MS = 1100
private const val SWEEP_MS = 1400
private const val SEGMENT = 0.35f
private const val SHOW_AFTER_MS = 300L
private const val FINISH_HOLD_MS = 150L
