package com.insula.gramtools.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** No song yet: one big button to pick one, saying what the song does ([why]). */
@Composable
fun AddSongCard(why: String, onPick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    PopCard(modifier.fillMaxWidth(), color = Pop.Mint, onClick = onPick.takeIf { enabled }) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            NoteTile(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f))
            Column(Modifier.weight(1f)) {
                Text("Add a song", style = MaterialTheme.typography.titleMedium)
                Text(why, style = MaterialTheme.typography.bodySmall)
            }
            Icon(painterResource(R.drawable.gt_add), null)
        }
    }
}

@Composable
private fun NoteTile(color: androidx.compose.ui.graphics.Color) = Box(
    Modifier.size(48.dp).clip(androidx.compose.foundation.shape.CircleShape).background(color),
    contentAlignment = Alignment.Center,
) { Icon(painterResource(R.drawable.gt_music_note), null, tint = Pop.Ink) }

/**
 * The song in use: its [name], and the part of it that plays ([fromMs] to [toMs] of [songMs]) lit up
 * on its waveform ([peaks]). Tapping the waveform or "Choose the part" picks the part ([onPart]);
 * "Change song" picks another ([onChange]). [playing] and [onPlay] hear the part, when there's a way to.
 */
@Composable
fun SongCard(
    name: String,
    songMs: Long,
    fromMs: Long,
    toMs: Long,
    peaks: FloatArray?,
    onPart: () -> Unit,
    onChange: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    playing: Boolean = false,
    onPlay: (() -> Unit)? = null,
) {
    fun at(ms: Long) = clockTime(ms).substringBefore('.')
    PopCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onPlay == null) NoteTile(Pop.Mint) else PlayButton(playing, onPlay, size = 48.dp)
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Plays ${at(fromMs)} to ${at(toMs)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            val on = Pop.Ink
            val off = MaterialTheme.colorScheme.outlineVariant
            Canvas(
                Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = enabled, onClickLabel = "Choose the part", role = Role.Button, onClick = onPart)
                    .semantics { contentDescription = "The song, with the part that plays marked" },
            ) {
                val a = fromMs.toFloat() / songMs.coerceAtLeast(1L) * size.width
                val b = toMs.toFloat() / songMs.coerceAtLeast(1L) * size.width
                drawRoundRect(Pop.Mint, Offset(a, 0f), Size((b - a).coerceAtLeast(4.dp.toPx()), size.height), CornerRadius(8.dp.toPx()))
                val step = 4.dp.toPx()
                val bars = (size.width / step).toInt().coerceAtLeast(1)
                for (i in 0 until bars) {
                    val x = i * step
                    val v = peaks?.let { p -> (i * p.size / bars until ((i + 1) * p.size / bars).coerceAtLeast(i * p.size / bars + 1)).maxOfOrNull { p[it.coerceIn(0, p.size - 1)] } } ?: 0.1f
                    val h = v.coerceIn(0.08f, 1f) * (size.height - 10.dp.toPx())
                    drawRoundRect(if (x + step / 2 in a..b) on else off, Offset(x, (size.height - h) / 2f), Size(2.5.dp.toPx(), h), CornerRadius(2.dp.toPx()))
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SongButton(R.drawable.gt_trim, "Choose the part", enabled, onPart, Modifier.weight(1f))
                SongButton(R.drawable.gt_find_replace, "Change song", enabled, onChange, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SongButton(@androidx.annotation.DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) =
    PopButton(onClick, modifier, color = MaterialTheme.colorScheme.primaryContainer, enabled = enabled, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)) {
        Icon(painterResource(icon), null, Modifier.size(20.dp))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
