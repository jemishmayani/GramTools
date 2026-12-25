package com.insula.gramtools.core.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

// The three things there are to press inside a panel or a sheet, so every screen looks like one app:
// a choice (one of several, or on and off), a side button, and the one main button.

/** The outline of the smaller things to press: a little finer than a card's, as several sit side by side. */
private val FINE = 1.5.dp

/** A pill to choose: ink when [selected], else white with an outline. */
@Composable
fun Choice(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(50)
    val scheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    val alpha = if (enabled) 1f else 0.4f
    val fill by animateColorAsState(if (selected) scheme.primary else scheme.surfaceContainerLow, Motion.quick(), label = "choice")
    val ink by animateColorAsState(if (selected) scheme.onPrimary else scheme.onSurface, Motion.quick(), label = "choiceInk")
    Row(
        modifier
            .popPress(press)
            .clip(shape)
            .background(fill)
            .border(FINE, LocalPop.current.line.copy(alpha = alpha), shape)
            .selectable(selected, press, LocalIndication.current, enabled, onClick = onClick)
            .semantics { role = Role.Checkbox }
            .defaultMinSize(minHeight = 40.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(LocalContentColor provides ink.copy(alpha = alpha), LocalTextStyle provides MaterialTheme.typography.labelLarge) {
            leadingIcon?.invoke()
            label()
        }
    }
}

/** Anything to do that isn't the main thing: a white button with an outline, lying flat. */
@Composable
fun SideButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val shape = MaterialTheme.shapes.small
    val press = remember { MutableInteractionSource() }
    val alpha = if (enabled) 1f else 0.4f
    Row(
        modifier
            .popPress(press, scale = 0.96f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(FINE, LocalPop.current.line.copy(alpha = alpha), shape)
            .clickable(press, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onSurface.copy(alpha = alpha), LocalTextStyle provides MaterialTheme.typography.labelLarge,
        ) { content() }
    }
}

/** The one main thing to do on a screen or a sheet: ink, with the app's hard edge. */
@Composable
fun MainButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) =
    PopButton(onClick, modifier, enabled = enabled, content = content)
