package com.insula.gramtools.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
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

    /**
     * Things that change place or size (panels, the Timeline, a new row): a spring that never
     * overshoots. Changed halfway, it carries on from where it is at the speed it has, so quick
     * taps don't make it jerk as a fixed time does.
     */
    fun <T> glide(threshold: T? = null): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f, visibilityThreshold = threshold)

    /** [glide] for sizes, done once it's within a pixel. */
    fun size(): FiniteAnimationSpec<IntSize> = glide(IntSize.VisibilityThreshold)

    /** A press: quick, with a small bounce on release. */
    fun <T> press(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow * 2f)
}

/** While [interaction] is pressed the element shrinks a little, to [scale], and springs back on release. */
@Composable
fun Modifier.popPress(interaction: InteractionSource, scale: Float = 0.97f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val t by animateFloatAsState(if (pressed) 1f else 0f, Motion.press(), label = "press")
    return graphicsLayer {
        val s = 1f - (1f - scale) * t
        scaleX = s
        scaleY = s
    }
}

/** A button's corners, as Android's own buttons have them: [rest], and squarer under the finger. */
@Composable
fun pressShape(interaction: InteractionSource, rest: Dp, pressed: Dp = 10.dp): RoundedCornerShape {
    val down by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(if (down) pressed else rest, Motion.press(), label = "corner")
    return RoundedCornerShape(corner.coerceAtLeast(0.dp))
}

/** [content] that unfolds into place, pushing what's around it aside smoothly, and folds away again. */
@Composable
fun Unfold(visible: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) = AnimatedVisibility(
    visible, modifier,
    enter = expandVertically(Motion.size(), expandFrom = Alignment.Top) + fadeIn(Motion.medium()),
    exit = shrinkVertically(Motion.size(), shrinkTowards = Alignment.Top) + fadeOut(Motion.quick()),
) { content() }

/**
 * As tall as it likes, whatever room is left. A part next to something that glides is offered
 * different room on every frame, and would be laid out again each time though nothing in it changes;
 * with this it's offered the same, so it only moves. Not for what scrolls up and down or fills the height.
 */
fun Modifier.ownHeight(): Modifier = layout { measurable, room ->
    val p = measurable.measure(room.copy(minHeight = 0, maxHeight = Constraints.Infinity))
    layout(p.width, p.height) { p.place(0, 0) }
}
