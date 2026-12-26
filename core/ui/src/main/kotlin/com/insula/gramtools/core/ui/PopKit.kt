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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/** The pastel behind tool tiles in the current group of tools (null: plain). */
val LocalToolTint = staticCompositionLocalOf<Color?> { null }

/** A hair's breadth around a picture or a colour, so a white one doesn't run into what it lies on. */
@Composable
fun Modifier.popBorder(shape: Shape = MaterialTheme.shapes.medium): Modifier =
    border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)

/** What's written on [color]: ink on a pastel, white on the accent, else the usual. */
@Composable
internal fun inkOn(color: Color): Color = when (color) {
    in Pop.pastels -> Pop.Ink
    MaterialTheme.colorScheme.primary -> MaterialTheme.colorScheme.onPrimary
    MaterialTheme.colorScheme.primaryContainer -> MaterialTheme.colorScheme.onPrimaryContainer
    else -> MaterialTheme.colorScheme.onSurface
}

/** A filled button: [color] (the accent by default), round at the ends, squarer while pressed. At least 48 dp tall. */
@Composable
fun PopButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = inkOn(color),
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val fill by animateColorAsState(if (enabled) color else scheme.onSurface.copy(alpha = 0.1f), Motion.quick(), label = "fill")
    Row(
        modifier
            .clip(pressShape(press, rest = 24.dp))
            .background(fill)
            .clickable(interactionSource = press, indication = LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 48.dp)
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (enabled) contentColor else scheme.onSurface.copy(alpha = 0.38f),
            LocalTextStyle provides MaterialTheme.typography.labelLarge,
        ) { content() }
    }
}

/** A card: [color] (white on light, a lighter panel on dark), flat, told apart by its tone. */
@Composable
fun PopCard(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    shape: Shape = MaterialTheme.shapes.large,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier
            .then(if (onClick != null) Modifier.popPress(press, scale = 0.98f) else Modifier)
            .clip(shape)
            .background(color)
            .then(
                if (onClick != null) Modifier.clickable(interactionSource = press, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
                else Modifier,
            ),
    ) {
        CompositionLocalProvider(LocalContentColor provides inkOn(color)) { content() }
    }
}

/** Something short to tap or choose: its [color] (a pastel, or a quiet tone), the accent when [selected]. */
@Composable
fun PopChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    selected: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (selected) scheme.primary else color, Motion.quick(), label = "chip")
    val ink by animateColorAsState(if (selected) scheme.onPrimary else inkOn(color), Motion.quick(), label = "chipInk")
    val press = remember { MutableInteractionSource() }
    Box(
        modifier
            .clip(choiceShape(press, selected))
            .background(fill)
            .clickable(interactionSource = press, indication = LocalIndication.current, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 42.dp)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = ink)
    }
}

/** Round while it's one of the choices, squarer once it's the chosen one: told apart by more than colour. */
@Composable
internal fun choiceShape(press: MutableInteractionSource, selected: Boolean) = pressShape(press, rest = if (selected) 13.dp else 21.dp)

/** An icon to tap, as in any app's top bar; with a [color] it stands on a disc of it. Long-press shows [label]. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PopIconButton(
    @androidx.annotation.DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = Color.Transparent,
    enabled: Boolean = true,
) {
    val press = remember { MutableInteractionSource() }
    androidx.compose.material3.TooltipBox(
        positionProvider = androidx.compose.material3.TooltipDefaults.rememberTooltipPositionProvider(androidx.compose.material3.TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(label) } },
        state = androidx.compose.material3.rememberTooltipState(),
        modifier = modifier,
    ) {
        Box(
            Modifier
                .size(48.dp)
                .padding(if (color == Color.Transparent) 0.dp else 3.dp)
                .clip(pressShape(press, rest = 24.dp, pressed = 14.dp))
                .background(color)
                .clickable(
                    interactionSource = press, indication = LocalIndication.current,
                    enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.material3.Icon(
                androidx.compose.ui.res.painterResource(icon), contentDescription = label,
                tint = inkOn(color).copy(alpha = if (enabled) 1f else 0.38f), modifier = Modifier.size(24.dp),
            )
        }
    }
}
