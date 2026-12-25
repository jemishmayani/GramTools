package com.insula.gramtools.core.ui

import androidx.annotation.DrawableRes
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription

/**
 * When true, icon buttons show their name in small text underneath. The editor's toolbar and
 * panels turn this on; top bars stay icon-only.
 */
val LocalToolLabels = staticCompositionLocalOf { false }

/**
 * The tools, by the name on their button, that already do something to what's selected (or to the
 * design): their tiles carry a small check mark, so it shows what a one-tap maker has set up.
 */
val LocalToolsInUse = androidx.compose.runtime.compositionLocalOf { emptySet<String>() }

/** How wide a tool with a long name may be, so its name isn't cut off: the editor's toolbar gives more room than a panel. */
val LocalToolNameWidth = staticCompositionLocalOf { 64.dp }

/** Names are shown, with room for the longest. In a panel a long one can be cut off, and holding it tells it. */
@Composable
private fun nameInFull() = LocalToolLabels.current && LocalToolNameWidth.current >= 100.dp

/** Puts [label] under [button] when tool labels are on. */
@Composable
private fun Labeled(label: String, enabled: Boolean, onClick: () -> Unit, button: @Composable () -> Unit) {
    if (!LocalToolLabels.current) {
        button()
        return
    }
    Column(
        Modifier.widthIn(64.dp, LocalToolNameWidth.current),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp),
    ) {
        button()
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            // Tapping the name works like tapping the tile above it. Screen readers have the tile.
            modifier = Modifier
                .clearAndSetSemantics {}
                .clickable(interactionSource = null, indication = null, enabled = enabled, onClick = onClick)
                .padding(horizontal = 2.dp),
        )
    }
}

/**
 * A toolbar tile (Pastel Pop): its group's pastel ([LocalToolTint]) with an ink outline; filled ink
 * with a light icon when active. Used when tool labels are on (the editor's toolbar and panels).
 */
@Composable
private fun ToolTile(
    @DrawableRes icon: Int,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val tint = LocalToolTint.current
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)
    // A tool turning on or off fades between its colours rather than snapping.
    val fill by androidx.compose.animation.animateColorAsState(
        when {
            selected -> colors.primary
            tint != null -> tint
            else -> colors.surfaceContainerLow
        }.let { it.copy(alpha = if (enabled) 1f else 0.5f) },
        Motion.quick(), label = "tool",
    )
    val ink by androidx.compose.animation.animateColorAsState(
        when {
            selected -> colors.onPrimary
            tint != null -> Pop.Ink
            else -> colors.onSurface
        },
        Motion.quick(), label = "toolInk",
    )
    val press = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val inUse = label in LocalToolsInUse.current
    androidx.compose.foundation.layout.Box {
    androidx.compose.foundation.layout.Box(
        Modifier
            .size(48.dp)
            .then(if (inUse) Modifier.semantics { stateDescription = "In use" } else Modifier)
            .popPress(press, scale = 0.9f)
            .clip(shape)
            .background(fill)
            .popBorder(shape, if (enabled) Pop.Outline else 1.dp)
            .clickable(
                interactionSource = press, indication = androidx.compose.foundation.LocalIndication.current,
                enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = label, onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = label,
            tint = ink.copy(alpha = if (enabled) 1f else 0.4f),
            modifier = Modifier.size(22.dp),
        )
    }
    if (inUse) {
        // Over the tile's corner, outside its own clipping.
        androidx.compose.foundation.layout.Box(
            Modifier.align(Alignment.TopEnd).offset(x = 5.dp, y = (-5).dp).size(18.dp)
                .clip(androidx.compose.foundation.shape.CircleShape).background(Pop.Mint)
                .border(1.5.dp, Pop.Ink, androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.gt_check), contentDescription = null, tint = Pop.Ink, modifier = Modifier.size(12.dp))
        }
    }
    }
}

/** Icon-first button. Long-press shows [label]; screen readers announce it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GtIconButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    // In the toolbar its whole name is under it already, so there's nothing for a long press to add
    // (and a row of these is put together faster without).
    if (nameInFull()) {
        Labeled(label, enabled, onClick) { Box(modifier) { ToolTile(icon, label, selected = false, enabled = enabled, onClick = onClick) } }
        return
    }
    Labeled(label, enabled, onClick) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { PlainTooltip { Text(label) } },
            state = rememberTooltipState(),
            modifier = modifier,
        ) {
            if (LocalToolLabels.current) {
                ToolTile(icon, label, selected = false, enabled = enabled, onClick = onClick)
            } else {
                IconButton(onClick = onClick, enabled = enabled) {
                    Icon(painterResource(icon), contentDescription = label)
                }
            }
        }
    }
}

/** Icon button that shows an on/off state: a filled tile when on. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GtToggleButton(
    @DrawableRes icon: Int,
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    // A tool that turns on (also from elsewhere, like after "To text box") scrolls into view in its toolbar.
    val bring = androidx.compose.runtime.remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    androidx.compose.runtime.LaunchedEffect(checked) { if (checked) bring.bringIntoView() }
    if (nameInFull()) {
        Labeled(label, enabled, { onCheckedChange(!checked) }) {
            Box(modifier.bringIntoViewRequester(bring)) { ToolTile(icon, label, selected = checked, enabled = enabled, onClick = { onCheckedChange(!checked) }) }
        }
        return
    }
    Labeled(label, enabled, { onCheckedChange(!checked) }) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { PlainTooltip { Text(label) } },
            state = rememberTooltipState(),
            modifier = modifier.bringIntoViewRequester(bring),
        ) {
            if (LocalToolLabels.current) {
                ToolTile(icon, label, selected = checked, enabled = enabled, onClick = { onCheckedChange(!checked) })
            } else {
                // Plain while off, like the buttons beside it; lilac with an outline while on.
                androidx.compose.material3.OutlinedIconToggleButton(
                    checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
                    colors = androidx.compose.material3.IconButtonDefaults.outlinedIconToggleButtonColors(checkedContainerColor = Pop.Lilac, checkedContentColor = Pop.Ink),
                    border = if (checked) androidx.compose.foundation.BorderStroke(1.5.dp, LocalPop.current.line) else null,
                ) {
                    Icon(painterResource(icon), contentDescription = label)
                }
            }
        }
    }
}
