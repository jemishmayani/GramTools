package com.insula.gramtools.core.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.PhotoFilter
import com.insula.gramtools.core.model.PhotoFilters

/** How a picture is drawn with this filter, or null when it changes nothing. */
fun PhotoFilter?.asColorFilter(): ColorFilter? = this?.matrix?.let { ColorFilter.colorMatrix(ColorMatrix(it)) }

/**
 * Every filter on the [picture] itself, in a row to slide along: one tap puts it on ([onPick]; null
 * for "None"). [selected] is the id of the one in use, null for none, "" when it's not one for all.
 */
@Composable
fun FilterStrip(picture: Bitmap?, selected: String?, onPick: (String?) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val image = remember(picture) { picture?.asImageBitmap() }
    val list = rememberLazyListState()
    val all = PhotoFilters.all
    // The one in use is in sight from the start.
    LaunchedEffect(Unit) { all.indexOfFirst { it.id == selected }.let { if (it > 2) list.scrollToItem(it - 1) } }
    LazyRow(modifier.fillMaxWidth(), list, contentPadding = PaddingValues(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(listOf<PhotoFilters.Filter?>(null) + all, key = { _, f -> f?.id ?: "none" }) { _, f ->
            val on = selected == f?.id
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier.width(72.dp).clip(shape)
                    .selectable(on, enabled = enabled, role = Role.RadioButton) { onPick(f?.id) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(72.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(if (on) 3.dp else Pop.Outline, if (on) MaterialTheme.colorScheme.primary else LocalPop.current.line, shape),
                ) {
                    if (image != null) Image(
                        image, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                        colorFilter = remember(f) { f?.let { PhotoFilter(it.id).asColorFilter() } },
                    )
                    if (on) Box(
                        Modifier.align(Alignment.BottomEnd).padding(5.dp).size(20.dp).background(Pop.Mint, CircleShape).border(1.5.dp, Pop.Ink, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Icon(painterResource(R.drawable.gt_check), null, Modifier.size(13.dp), tint = Pop.Ink) }
                }
                Text(
                    f?.name ?: "None", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
        }
    }
}

/** The strip, with how strong the filter is under it once one is on. */
@Composable
fun FilterChooser(
    picture: Bitmap?,
    filter: PhotoFilter?,
    onPick: (PhotoFilter?) -> Unit,
    onStrength: (Float) -> Unit,
    onStrengthDone: () -> Unit,
    modifier: Modifier = Modifier,
    /** The photos have different filters: none is marked. */
    mixed: Boolean = false,
    enabled: Boolean = true,
) = Column(modifier.fillMaxWidth()) {
    // Another filter starts as strong as the last one was.
    FilterStrip(picture, if (mixed) "" else filter?.id, { id -> onPick(id?.let { PhotoFilter(it, filter?.strength ?: 1f) }) }, enabled = enabled)
    // The last one's strength stays while its row folds away.
    var last by remember { mutableStateOf(1f) }
    if (filter != null) last = filter.strength
    Unfold(filter != null && !mixed) {
        SliderRow("Strength", last, 0f..1f, { "${(it * 100).toInt()}%" }, onStrength, onStrengthDone, default = 1f)
    }
}
