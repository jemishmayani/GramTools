package com.insula.gramtools.feature.songs

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleEventEffect
import com.insula.gramtools.core.media.PhoneSongs
import com.insula.gramtools.core.media.SongPreview
import com.insula.gramtools.core.storage.AppSettings
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.ui.PlayButton
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.PopButton
import com.insula.gramtools.core.ui.PopCard
import com.insula.gramtools.core.ui.PopIconButton
import com.insula.gramtools.core.ui.clockTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import com.insula.gramtools.core.ui.R as UiR

/** A song to pick: where it is, and what's known of it (its name is null when only its file is known). */
data class SongChoice(val uri: Uri, val title: String?, val artist: String? = null, val lengthMs: Long = 0L)

/**
 * Picks a song: the ones used before, then the phone's own, with a search and a Play button on each,
 * so it's heard before it's picked. One tap picks it. The phone's songs show once that's allowed;
 * "Browse files" picks any file, allowed or not.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongPicker(settings: AppSettings, storage: ProjectStorage, onPick: (SongChoice) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(PhoneSongs.allowed(context)) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    // Those whose copy is still in a design's folder.
    val used by produceState<List<SongChoice>>(emptyList()) {
        value = withContext(Dispatchers.IO) {
            val folders = storage.list().map { storage.assetsDir(it.id) }
            settings.usedSongs.first().mapNotNull { s ->
                folders.firstNotNullOfOrNull { d -> File(d, s.fileName).takeIf { it.exists() } }?.let { SongChoice(Uri.fromFile(it), s.title, s.artist, s.lengthMs) }
            }
        }
    }
    val phone by produceState<List<SongChoice>?>(null, allowed) {
        value = if (allowed) withContext(Dispatchers.IO) { PhoneSongs.read(context).map { SongChoice(it.uri, it.title, it.artist, it.lengthMs) } } else null
    }
    val browse = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { onPick(SongChoice(it, null)) } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes ->
        allowed = yes
        refused = !yes
    }
    // Allowed meanwhile in the phone's settings.
    LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { if (!allowed) allowed = PhoneSongs.allowed(context) }

    // One song is heard at a time.
    var hearing by remember { mutableStateOf<Uri?>(null) }
    var preview by remember { mutableStateOf<SongPreview?>(null) }
    fun hush() {
        preview?.release()
        preview = null
        hearing = null
    }
    fun hear(s: SongChoice) {
        val again = hearing == s.uri
        hush()
        if (again) return
        // From a quarter in, past the intro.
        val from = if (s.lengthMs > 60_000L) s.lengthMs / 4 else 0L
        preview = SongPreview(context, s.uri).also { it.play(from, s.lengthMs.coerceAtLeast(from + 1_000L)) }
        hearing = s.uri
    }
    DisposableEffect(Unit) { onDispose { preview?.release() } }
    LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { hush() }

    ModalBottomSheet(onDismissRequest = { hush(); onDismiss() }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), dragHandle = null) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.92f).navigationBarsPadding().padding(horizontal = 16.dp).padding(top = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pick a song", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                PopButton({ hush(); browse.launch("audio/*") }, color = Pop.Sky, raised = false, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)) {
                    Icon(painterResource(UiR.drawable.gt_folder), null)
                    Text("Browse files", maxLines = 1)
                }
                PopIconButton(UiR.drawable.gt_close, "Close", { hush(); onDismiss() })
            }
            if (used.isNotEmpty() || !phone.isNullOrEmpty()) OutlinedTextField(
                search, { search = it }, Modifier.fillMaxWidth().padding(top = 12.dp),
                placeholder = { Text("Search by name or artist") }, singleLine = true,
                leadingIcon = { Icon(painterResource(UiR.drawable.gt_search), null) },
                trailingIcon = if (search.isEmpty()) null else ({ PopIconButton(UiR.drawable.gt_close, "Clear the search", { search = "" }) }),
            )
            val words = search.trim().split(' ').filter { it.isNotEmpty() }
            fun List<SongChoice>.found() = if (words.isEmpty()) this else filter { s -> words.all { w -> s.title.orEmpty().contains(w, true) || s.artist.orEmpty().contains(w, true) } }
            val before = remember(used, search) { used.found() }
            // One that's under "Used before" isn't listed twice.
            val here = remember(phone, used, search) {
                phone?.filter { p -> used.none { it.title == p.title && kotlin.math.abs(it.lengthMs - p.lengthMs) < 1_000L } }?.found()
            }
            LazyColumn(Modifier.weight(1f).padding(top = 8.dp), contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (before.isNotEmpty()) {
                    item(key = "used") { Heading("Used before") }
                    items(before, key = { "used ${it.uri}" }) { s -> SongRow(s, hearing == s.uri, { hear(s) }) { hush(); onPick(s) } }
                }
                item(key = "phone") { Heading("On this phone") }
                when {
                    !allowed -> item(key = "allow") {
                        PopCard(Modifier.fillMaxWidth().padding(top = 6.dp), color = Pop.Mint) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    if (refused) "To list your songs here, allow music for GramTools under Permissions in the phone's settings. Browse files works without it."
                                    else "Let GramTools see the music on this phone to list, search and play your songs here. They stay on the phone.",
                                    style = MaterialTheme.typography.bodyMedium, color = Pop.Ink,
                                )
                                PopButton({
                                    if (!refused) ask.launch(PhoneSongs.PERMISSION)
                                    else runCatching {
                                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                                    }
                                }, color = Pop.Butter) { Text(if (refused) "Open settings" else "Show my songs") }
                            }
                        }
                    }
                    here == null -> item(key = "wait") { Row(Modifier.fillMaxWidth().padding(24.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() } }
                    here.isEmpty() -> item(key = "none") {
                        Text(
                            when {
                                words.isNotEmpty() -> "No song here matches that."
                                phone.isNullOrEmpty() -> "No songs are saved on this phone. Browse files can pick one from Drive or another app."
                                else -> "The songs on this phone are all in the list above."
                            },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                    else -> items(here, key = { it.uri.toString() }) { s -> SongRow(s, hearing == s.uri, { hear(s) }) { hush(); onPick(s) } }
                }
            }
        }
    }
}

@Composable
private fun Heading(words: String) = Text(words, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))

/** One song: hear it with its button, pick it with a tap anywhere else. */
@Composable
private fun SongRow(song: SongChoice, playing: Boolean, onHear: () -> Unit, onPick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Pick this song", onClick = onPick).padding(vertical = 8.dp, horizontal = 2.dp),
    horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
) {
    PlayButton(playing, onHear, size = 44.dp)
    Column(Modifier.weight(1f)) {
        Text(song.title ?: "Song", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(song.artist, clockTime(song.lengthMs).substringBefore('.').takeIf { song.lengthMs > 0L }).joinToString(" \u00b7 "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
    Icon(painterResource(UiR.drawable.gt_chevron_right), null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** The ending for a copy of the song at [uri]: from what kind of file it is, else its own name. */
fun songEnding(context: android.content.Context, uri: Uri): String =
    android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(context.contentResolver.getType(uri))
        ?: uri.lastPathSegment?.substringAfterLast('.', "")?.takeIf { uri.scheme == "file" && it.isNotEmpty() } ?: "m4a"
