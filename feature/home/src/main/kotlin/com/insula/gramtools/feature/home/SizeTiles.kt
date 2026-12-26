package com.insula.gramtools.feature.home

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.R as UiR
import com.insula.gramtools.core.ui.popPress

/** Something to start from: its name, its shape as width over height, and the shape as people say it. */
internal class StartSize(val name: String, val says: String, val shape: Float, val tint: Color, val icon: Int? = null, val pages: Int = 1, val start: () -> Unit)

/** The sizes used most, in the order Home and the New design sheet show them. */
internal fun usualSizes(onFormat: (CanvasFormat) -> Unit, onCarousel: () -> Unit): List<StartSize> = listOf(
    StartSize("Portrait", "4:5", 4f / 5, Pop.Mint) { onFormat(CanvasFormat.PORTRAIT) },
    StartSize("Square", "1:1", 1f, Pop.Lilac) { onFormat(CanvasFormat.SQUARE) },
    StartSize("Carousel", "Slides", 4f / 5, Pop.Butter, pages = 3, start = onCarousel),
    StartSize("Reel", "9:16", 9f / 16, Pop.Sky, UiR.drawable.gt_play_arrow) { onFormat(CanvasFormat.REEL) },
    StartSize("Story", "9:16", 9f / 16, Pop.Pink) { onFormat(CanvasFormat.STORY) },
)

/** A row of sizes, each drawn in its real shape, sharing the width evenly. */
@Composable
internal fun SizeRow(sizes: List<StartSize>, modifier: Modifier = Modifier) = Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    sizes.forEach { s -> SizeTile(s, Modifier.weight(1f)) }
}

@Composable
private fun SizeTile(size: StartSize, modifier: Modifier) {
    val press = remember { MutableInteractionSource() }
    Column(
        modifier
            .popPress(press)
            .clip(MaterialTheme.shapes.small)
            .clickable(press, LocalIndication.current, role = Role.Button, onClickLabel = "Start", onClick = size.start)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.height(TALL), contentAlignment = Alignment.Center) {
            val h = if (size.shape >= 1f) WIDE / size.shape else minOf(TALL, WIDE / size.shape)
            val w = h * size.shape
            // The pages behind show it's several slides.
            for (page in size.pages - 1 downTo 0) Shape(w, h - 5.dp * page, size.tint, size.pages > 1, Modifier.offset(x = 6.dp * page - 3.dp * (size.pages - 1)))
            size.icon?.let { Icon(painterResource(it), contentDescription = null, tint = Pop.Ink, modifier = Modifier.size(18.dp)) }
        }
        Text(size.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(size.says, style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current.copy(alpha = 0.7f), maxLines = 1)
    }
}

@Composable
private fun Shape(w: Dp, h: Dp, tint: Color, stacked: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(9.dp)
    // Pages that lie on each other are told apart by a sliver of the card between them.
    val edge = if (stacked) Modifier.border(1.5.dp, MaterialTheme.colorScheme.surfaceContainerLow, shape) else Modifier
    Box(modifier.size(w, h).clip(shape).background(tint).then(edge))
}

private val TALL = 52.dp
private val WIDE = 40.dp
