package com.insula.gramtools.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The pastel behind tool tiles in the current group of tools (null: plain). */
val LocalToolTint = staticCompositionLocalOf<Color?> { null }

/** Pastel Pop's outline: 2 dp of ink (cream in dark). */
@Composable
fun Modifier.popBorder(shape: Shape = MaterialTheme.shapes.medium, width: Dp = Pop.Outline): Modifier =
    border(width, LocalPop.current.line, shape)

/** Pastel Pop's hard shadow: the shape again, [offset] down and right, no blur. */
@Composable
fun Modifier.popShadow(shape: Shape = MaterialTheme.shapes.medium, offset: Dp = Pop.Shadow): Modifier {
    val color = LocalPop.current.shadow
    return drawBehind {
        val o = offset.toPx()
        val outline = shape.createOutline(size, layoutDirection, this)
        translate(o, o) { drawOutline(outline, color) }
    }
}

/**
 * A Pastel Pop button: [color] fill (ink by default) with ink text on pastels, an outline and
 * (when [raised]) a hard shadow. At least 48 dp tall.
 */
@Composable
fun PopButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = if (color == MaterialTheme.colorScheme.primary) MaterialTheme.colorScheme.onPrimary else Pop.Ink,
    enabled: Boolean = true,
    raised: Boolean = true,
    shape: Shape = MaterialTheme.shapes.medium,
    contentPadding: PaddingValues = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val alpha = if (enabled) 1f else 0.45f
    val press = remember { MutableInteractionSource() }
    val fill by animateColorAsState(color.copy(alpha = color.alpha * alpha), Motion.quick(), label = "fill")
    Row(
        modifier
            .then(if (raised && enabled) Modifier.popShadow(shape) else Modifier)
            // Raised: sinks into its shadow. Flat: shrinks a little.
            .popPress(press, sink = if (raised) Pop.Shadow else 0.dp, scale = if (raised) 1f else 0.96f)
            .clip(shape)
            .background(fill)
            .popBorder(shape)
            .clickable(interactionSource = press, indication = LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides contentColor.copy(alpha = alpha),
            LocalTextStyle provides MaterialTheme.typography.labelLarge,
        ) { content() }
    }
}

/** A Pastel Pop card: [color] (white on light, raised panel on dark), outlined, optionally with the hard shadow. */
@Composable
fun PopCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    raised: Boolean = false,
    shape: Shape = MaterialTheme.shapes.large,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier
            .then(if (raised) Modifier.popShadow(shape, 4.dp) else Modifier)
            .then(if (onClick != null) Modifier.popPress(press, sink = if (raised) 4.dp else 0.dp, scale = if (raised) 1f else 0.98f) else Modifier)
            .clip(shape)
            .background(color)
            .popBorder(shape)
            .then(
                if (onClick != null) Modifier.clickable(interactionSource = press, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
                else Modifier,
            ),
    ) {
        val ink = if (color == MaterialTheme.colorScheme.surfaceContainerLow || color == MaterialTheme.colorScheme.surface) {
            MaterialTheme.colorScheme.onSurface
        } else Pop.Ink
        CompositionLocalProvider(LocalContentColor provides ink) { content() }
    }
}

/** A Pastel Pop pill: its [color] (a pastel, or the card color), filled ink when [selected]. */
@Composable
fun PopChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    selected: Boolean = false,
) {
    val shape = RoundedCornerShape(50)
    val scheme = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (selected) scheme.primary else color, Motion.quick(), label = "chip")
    val ink by animateColorAsState(
        when {
            selected -> scheme.onPrimary
            color == scheme.surfaceContainerLow -> scheme.onSurface
            else -> Pop.Ink
        },
        Motion.quick(), label = "chipInk",
    )
    val press = remember { MutableInteractionSource() }
    Box(
        modifier
            .popPress(press)
            .clip(shape)
            .background(fill)
            .popBorder(shape)
            .clickable(interactionSource = press, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 44.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = ink)
    }
}

/** A top-bar icon button in Pastel Pop: a 44 dp outlined tile. Long-press shows [label]. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PopIconButton(
    @androidx.annotation.DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    enabled: Boolean = true,
) {
    val shape = RoundedCornerShape(14.dp)
    val press = remember { MutableInteractionSource() }
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider(androidx.compose.material3.TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } },
        state = androidx.compose.material3.rememberTooltipState(),
        modifier = modifier,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .popPress(press, scale = 0.9f)
                .clip(shape)
                .background(color)
                .popBorder(shape)
                .clickable(
                    interactionSource = press, indication = LocalIndication.current,
                    enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            val ink = if (color == MaterialTheme.colorScheme.surfaceContainerLow) MaterialTheme.colorScheme.onSurface else Pop.Ink
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(icon), contentDescription = label,
                tint = ink.copy(alpha = if (enabled) 1f else 0.4f), modifier = Modifier.size(22.dp),
            )
        }
    }
}
