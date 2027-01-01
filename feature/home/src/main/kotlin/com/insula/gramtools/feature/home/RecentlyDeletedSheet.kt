package com.insula.gramtools.feature.home

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.storage.ProjectStorage

/** Designs deleted in the last 30 days: put one back, or delete them all permanently to free their space. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecentlyDeletedSheet(vm: HomeViewModel, deleted: List<ProjectStorage.Trashed>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var confirming by remember { mutableStateOf(false) }
    val bytes by produceState<Long?>(null, deleted) { value = vm.deletedSize() }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Text("Recently deleted", style = MaterialTheme.typography.titleLarge)
            Text(
                if (deleted.isEmpty()) "Nothing here. Deleted designs are kept for ${ProjectStorage.KEEP_DELETED_DAYS} days."
                else "Kept for ${ProjectStorage.KEEP_DELETED_DAYS} days, then deleted permanently." + (bytes?.let { " They take ${Formatter.formatShortFileSize(context, it)}." } ?: ""),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
            )
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(deleted, key = { it.meta.id }) { d ->
                    val picture by produceState<ImageBitmap?>(null, d.meta.id) { value = vm.deletedThumbnail(d.meta.id) }
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                            picture?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(48.dp)) }
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(d.meta.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "Deleted " + DateUtils.getRelativeTimeSpanString(d.deletedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                                    .toString().replaceFirstChar { it.lowercase() },
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { vm.restore(d.meta.id) }) { Text("Put back") }
                    }
                }
            }
            if (deleted.isNotEmpty()) TextButton(onClick = { confirming = true }) { Text("Delete all permanently") }
        }
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text("Delete permanently?") },
        text = { Text(if (deleted.size == 1) "1 design will be gone, with its photos and videos." else "${deleted.size} designs will be gone, with their photos and videos.") },
        confirmButton = { TextButton(onClick = { confirming = false; vm.emptyDeleted(); onDismiss() }) { Text("Delete permanently") } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
    )
}
