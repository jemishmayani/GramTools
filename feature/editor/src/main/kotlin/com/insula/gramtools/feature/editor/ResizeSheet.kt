package com.insula.gramtools.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.Resize
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.ui.MainButton
import com.insula.gramtools.core.ui.R as UiR

/** Marks a format whose result is worth a look. */
private val Amber = Color(0xFFF59E0B)

/**
 * Resize: the design in every other format, each preview made by the same layout as the result.
 * Pick one or more and make copies (the default), or change this design itself to one of them.
 * An amber dot says something needed help there; tap it to see what.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResizeSheet(
    current: CanvasFormat?,
    slideCount: Int,
    previews: Map<CanvasFormat, ResizePreview>,
    onMakeCopies: (Set<CanvasFormat>) -> Unit,
    onChange: (CanvasFormat) -> Unit,
    onDismiss: () -> Unit,
) {
    var picked by remember { mutableStateOf(emptySet<CanvasFormat>()) }
    var details by remember { mutableStateOf<CanvasFormat?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 12.dp)) {
            Text("Resize", style = MaterialTheme.typography.titleLarge)
            Text(
                "Pick the formats you want. Each preview is what you'll get.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            CanvasFormat.entries.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { f ->
                        FormatCard(
                            format = f, isCurrent = f == current, picked = f in picked, preview = previews[f],
                            onToggle = { picked = if (f in picked) picked - f else picked + f },
                            onDetails = { details = if (details == f) null else f },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            details?.let { f ->
                previews[f]?.notes?.takeIf { it.isNotEmpty() }?.let { notes ->
                    Text(
                        "${Resize.label(f)}: " + notes.joinToString("; ") + ". You can fix it after making it.",
                        style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            val apart = slideCount > 1 && picked.any { it.kind != ProjectKind.POST }
            if (apart) {
                Text(
                    "Stories and Reels are made one per slide ($slideCount designs each).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Changing this design works for one format; a carousel can't become several Stories in place.
                val one = picked.singleOrNull()
                TextButton(
                    onClick = { one?.let(onChange) },
                    enabled = one != null && !(slideCount > 1 && one.kind != ProjectKind.POST),
                ) { Text("Change this design") }
                Spacer(Modifier.weight(1f))
                MainButton(onClick = { onMakeCopies(picked) }, enabled = picked.isNotEmpty()) {
                    Text(if (picked.size > 1) "Make ${picked.size} copies" else "Make a copy")
                }
            }
        }
    }
}

@Composable
private fun FormatCard(
    format: CanvasFormat,
    isCurrent: Boolean,
    picked: Boolean,
    preview: ResizePreview?,
    onToggle: () -> Unit,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val label = Resize.label(format)
    Column(
        modifier
            .alpha(if (isCurrent) 0.5f else 1f)
            .clip(RoundedCornerShape(12.dp))
            .border(BorderStroke(if (picked) 2.dp else 1.dp, if (picked) colors.primary else colors.outlineVariant), RoundedCornerShape(12.dp))
            .clickable(enabled = !isCurrent, role = Role.Checkbox, onClick = onToggle)
            .semantics { selected = picked; contentDescription = if (isCurrent) "$label, the current format" else label }
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.Center) {
            when {
                isCurrent -> Text("Current", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                preview == null -> com.insula.gramtools.core.ui.PopProgressBar(null, Modifier.padding(horizontal = 16.dp), height = 8.dp)
                preview.image == null -> Text("No preview", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                else -> {
                    // The preview fades in when it's ready.
                    val shown = remember(preview.image) { androidx.compose.animation.core.Animatable(0f) }
                    androidx.compose.runtime.LaunchedEffect(shown) { shown.animateTo(1f, com.insula.gramtools.core.ui.Motion.medium()) }
                    Image(
                        preview.image.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown.value },
                    )
                }
            }
            if (picked) {
                Box(Modifier.align(Alignment.TopStart).size(22.dp).clip(CircleShape).background(colors.primary), contentAlignment = Alignment.Center) {
                    Icon(painterResource(UiR.drawable.gt_check), contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(16.dp))
                }
            }
            if (preview != null && preview.notes.isNotEmpty()) {
                Box(
                    Modifier.align(Alignment.TopEnd).size(28.dp).clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDetails)
                        .semantics { contentDescription = "What needs a look in $label" },
                    contentAlignment = Alignment.Center,
                ) { Box(Modifier.size(12.dp).clip(CircleShape).background(Amber)) }
            }
        }
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 6.dp))
        Text(
            "${format.size.width} × ${format.size.height}",
            style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant,
        )
    }
}
