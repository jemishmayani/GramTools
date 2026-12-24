package com.insula.gramtools.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A time that runs without shaking: every digit has the same room, whatever the font gives it, so
 * nothing in it or beside it moves as it counts.
 */
@Composable
fun SteadyTime(time: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalContentColor.current) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val cell = remember(style, density) { with(density) { ('0'..'9').maxOf { measurer.measure(it.toString(), style).size.width }.toDp() } }
    Row(modifier.clearAndSetSemantics { text = AnnotatedString(time) }) {
        time.forEach { c ->
            if (c.isDigit()) Box(Modifier.width(cell), contentAlignment = Alignment.Center) { Text(c.toString(), style = style, color = color, softWrap = false) }
            else Text(c.toString(), style = style, color = color)
        }
    }
}

/** "1:05.33"-style time, to the hundredth: for stepping through a design a frame at a time. */
fun clockTimeFine(ms: Long): String {
    val hundredths = (ms.coerceAtLeast(0L) + 5L) / 10L
    val s = hundredths / 100L
    return "${s / 60L}:${(s % 60L).toString().padStart(2, '0')}.${(hundredths % 100L).toString().padStart(2, '0')}"
}

/** The round Play button, big enough for a thumb; Pause while [playing]. */
@Composable
fun PlayButton(playing: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 56.dp) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier.size(size)
            .popShadow(CircleShape)
            .popPress(press, sink = Pop.Shadow, scale = 1f)
            .clip(CircleShape)
            .background(Pop.Butter)
            .popBorder(CircleShape)
            .clickable(interactionSource = press, indication = androidx.compose.foundation.LocalIndication.current, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(if (playing) R.drawable.gt_pause else R.drawable.gt_play_arrow), if (playing) "Pause" else "Play",
            Modifier.size(size * 0.55f), tint = Pop.Ink,
        )
    }
}

/** A button that does its thing once when it's tapped, and again and again while it's held. */
@Composable
fun HoldButton(@androidx.annotation.DrawableRes icon: Int, label: String, onStep: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val step by rememberUpdatedState(onStep)
    val scope = rememberCoroutineScope()
    var down by remember { mutableStateOf(false) }
    val ink = MaterialTheme.colorScheme.onSurface
    Box(
        modifier.size(44.dp).clip(CircleShape)
            .background(if (down) ink.copy(alpha = 0.12f) else Color.Transparent)
            .clearAndSetSemantics {
                role = Role.Button
                contentDescription = label
                if (enabled) onClick { step(); true } else disabled()
            }
            .pointerInput(enabled) {
                if (enabled) detectTapGestures(onPress = {
                    down = true
                    step()
                    val again = scope.launch {
                        delay(400)
                        while (true) {
                            step()
                            delay(70)
                        }
                    }
                    tryAwaitRelease()
                    again.cancel()
                    down = false
                })
            },
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), null, tint = ink.copy(alpha = if (enabled) 1f else 0.38f)) }
}
