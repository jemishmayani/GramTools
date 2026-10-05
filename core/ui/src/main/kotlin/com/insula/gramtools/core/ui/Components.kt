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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource

/**
 * When true, icon buttons show their name in small text underneath. The editor's toolbar and
 * panels turn this on; top bars stay icon-only.
 */
val LocalToolLabels = staticCompositionLocalOf { false }

/** Puts [label] under [button] when tool labels are on. */
@Composable
private fun Labeled(label: String, enabled: Boolean, button: @Composable () -> Unit) {
    if (!LocalToolLabels.current) {
        button()
        return
    }
    Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        button()
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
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
    Labeled(label, enabled) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { PlainTooltip { Text(label) } },
            state = rememberTooltipState(),
            modifier = modifier,
        ) {
            IconButton(onClick = onClick, enabled = enabled) {
                Icon(painterResource(icon), contentDescription = label)
            }
        }
    }
}

/** Icon button that shows an on/off state with a tinted background. */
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
    Labeled(label, enabled) {
        TooltipBox(
            positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
            tooltip = { PlainTooltip { Text(label) } },
            state = rememberTooltipState(),
            modifier = modifier,
        ) {
            androidx.compose.material3.FilledTonalIconToggleButton(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled) {
                Icon(painterResource(icon), contentDescription = label)
            }
        }
    }
}
