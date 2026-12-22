package com.insula.gramtools.feature.home

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.popBorder
import com.insula.gramtools.core.ui.R as UiR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Designs offered to add shared photos and videos to: the latest ones. */
private const val OFFERED = 12

/** What to do with photos and videos sent here from another app (Share): a new design, or one that's here already. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedSheet(
    shared: List<Uri>,
    designs: List<ProjectItem>,
    vm: HomeViewModel,
    onNewPost: (Uri) -> Unit,
    onMake: (String) -> Unit,
    onAddTo: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    val videos by produceState<Int?>(null, shared) { value = withContext(Dispatchers.IO) { shared.count { resolver.getType(it)?.startsWith("video/") == true } } }
    val v = videos ?: return
    val photos = shared.size - v
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                listOfNotNull(
                    if (photos == 1) "1 photo" else if (photos > 1) "$photos photos" else null,
                    if (v == 1) "1 video" else if (v > 1) "$v videos" else null,
                ).joinToString(" and ") + " to use",
                style = MaterialTheme.typography.titleLarge,
            )
            if (photos == 1 && v == 0) MakerRow("New post", "The photo fills a portrait post", Pop.Lilac, UiR.drawable.gt_add) { onNewPost(shared.first()) }
            MakerRow("Carousel", if (shared.size == 1) "A slide of its own, ready for more" else "One to a slide, or as collages", Pop.Pink, UiR.drawable.gt_view_carousel) { onMake("photo_dump") }
            MakerRow("Reel", "One after another, with music if you like", Pop.Mint, UiR.drawable.gt_movie) { onMake("reel") }
            if (designs.isNotEmpty()) {
                Text("Or add to a design", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(designs.take(OFFERED), key = { it.meta.id }) { d ->
                        val picture by produceState(vm.thumbnailNow(d), d.thumbKey) { vm.thumbnail(d)?.let { value = it } }
                        Column(Modifier.width(96.dp).clickable(role = Role.Button) { onAddTo(d.meta.id) }) {
                            val shape = RoundedCornerShape(12.dp)
                            Box(Modifier.width(96.dp).height(120.dp).clip(shape).background(Pop.Sky).popBorder(shape)) {
                                picture?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                            }
                            Text(d.meta.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
}
