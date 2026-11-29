package com.insula.gramtools.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Pastel Pop progress bar: an outlined pill with a pastel fill.
 *
 * With a [progress] (0..1) the fill glides to each new value and soft stripes drift inside it, so it
 * looks alive even while one step takes a while. With null (amount not known) a pastel segment
 * sweeps across, speeding up and slowing down.
 */
@Composable
fun PopProgressBar(
    progress: Float?,
    modifier: Modifier = Modifier,
    color: Color = Pop.Mint,
    height: Dp = 12.dp,
) {
    val shape = RoundedCornerShape(50)
    val track = MaterialTheme.colorScheme.surfaceContainerLow
    val line = LocalPop.current.line
    val loop = rememberInfiniteTransition(label = "progress")
    val stripes = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(STRIPE_MS, easing = LinearEasing)), label = "stripes")
    val sweep = loop.animateFloat(0f, 1f, infiniteRepeatable(tween(SWEEP_MS, easing = Motion.Standard)), label = "sweep")
    val fill = animateFloatAsState(progress?.coerceIn(0f, 1f) ?: 0f, Motion.long(), label = "fill")
    val known = progress != null
    Spacer(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(shape)
            .background(track)
            .drawBehind {
                val w = size.width
                val h = size.height
                val (from, to) = if (known) 0f to w * fill.value else {
                    val seg = w * SEGMENT
                    val x = -seg + (w + seg) * sweep.value
                    x to x + seg
                }
                val left = from.coerceAtLeast(0f)
                val right = to.coerceAtMost(w)
                if (right <= left) return@drawBehind
                clipRect(left, 0f, right, h) {
                    drawRect(color)
                    // Diagonal stripes, drifting right.
                    val gap = h * 1.6f
                    var x = -h - gap + stripes.value * gap
                    while (x < right) {
                        drawLine(STRIPE, Offset(x, h), Offset(x + h, 0f), strokeWidth = gap * 0.35f)
                        x += gap
                    }
                }
                // An ink edge where the fill ends, as the sticker look does.
                val edge = 1.5.dp.toPx()
                if (known && right < w - edge) drawLine(line, Offset(right, 0f), Offset(right, h), strokeWidth = edge)
            }
            .popBorder(shape)
            .semantics {
                progressBarRangeInfo = if (progress == null) ProgressBarRangeInfo.Indeterminate
                else ProgressBarRangeInfo(progress.coerceIn(0f, 1f), 0f..1f)
            },
    )
}

/**
 * What a screen is busy with, as a label over a [PopProgressBar]. Slides in when [work] has run for
 * [delayMs] (quick jobs don't flash), and when it ends the bar fills to the end before it slides away.
 */
@Composable
fun WorkBanner(work: Work?, modifier: Modifier = Modifier, color: Color = Pop.Mint, delayMs: Long = SHOW_AFTER_MS) {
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
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text(
                if (finishing) w.label else w.text,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
            )
            PopProgressBar(if (finishing) 1f else if (w.known) w.fraction else null, color = color)
        }
    }
}

/** The last work shown, so the banner keeps its words while it slides away. */
private class LastWork {
    var value: Work? = null
}

private const val STRIPE_MS = 900
private const val SWEEP_MS = 1400
private const val SEGMENT = 0.35f
private const val SHOW_AFTER_MS = 300L
private const val FINISH_HOLD_MS = 150L
private val STRIPE = Color.White.copy(alpha = 0.35f)
