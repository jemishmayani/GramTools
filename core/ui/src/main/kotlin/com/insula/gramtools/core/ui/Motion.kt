package com.insula.gramtools.core.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One set of timings, so the whole app moves the same way. */
object Motion {
    /** Colour changes, a tool turning on or off. */
    const val QUICK = 150

    /** Panels, sheet content, page swaps. */
    const val MEDIUM = 250

    /** The progress bar catching up, cards arriving. */
    const val LONG = 400

    /** Standard: starts and ends gently. */
    val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    /** Emphasised slow-down: arrives quickly, settles softly. */
    val Settle = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

    fun <T> quick(): TweenSpec<T> = tween(QUICK, easing = Standard)
    fun <T> medium(): TweenSpec<T> = tween(MEDIUM, easing = Settle)
    fun <T> long(): TweenSpec<T> = tween(LONG, easing = Settle)

    /** A press: quick, with a small bounce on release. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow * 2f)
}

/**
 * Pastel Pop press: while [interaction] is pressed the element sinks by [sink] (down and right, into
 * its hard shadow) and shrinks to [scale], then springs back on release.
 */
@Composable
fun Modifier.popPress(interaction: InteractionSource, sink: Dp = 0.dp, scale: Float = 0.94f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val t by animateFloatAsState(if (pressed) 1f else 0f, Motion.press(), label = "press")
    return graphicsLayer {
        val s = 1f - (1f - scale) * t
        scaleX = s
        scaleY = s
        val d = sink.toPx() * t
        translationX = d
        translationY = d
    }
}
