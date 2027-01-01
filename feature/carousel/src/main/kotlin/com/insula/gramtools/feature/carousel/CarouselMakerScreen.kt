package com.insula.gramtools.feature.carousel

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.AnimationEdits
import com.insula.gramtools.core.editing.Brand
import com.insula.gramtools.core.editing.CarouselMaker
import com.insula.gramtools.core.model.Asset
import com.insula.gramtools.core.model.AssetType
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.newId
import com.insula.gramtools.core.render.DocumentRenderer
import com.insula.gramtools.core.render.ImageDecoding
import com.insula.gramtools.core.render.SyncImageSource
import com.insula.gramtools.core.render.Thumbnails
import com.insula.gramtools.core.render.TypefaceSource
import com.insula.gramtools.core.storage.AssetStore
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.ui.Choice
import com.insula.gramtools.core.ui.GtIconButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.insula.gramtools.core.ui.R as UiR

/** Which one-tap carousel to make. */
enum class CarouselMakerMode(val title: String) { PHOTO_DUMP("Photo dump"), PANORAMA("Panorama"), REEL("Photos to Reel") }

/**
 * Photo dump: pick up to 20 photos and videos, then one per slide or a collage per slide. Panorama:
 * pick one wide photo and spread it across slides. Reel: photos and videos one after another. Creates
 * a new project in the active brand and opens it. [shared] are used instead of picking, when another
 * app sent them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarouselMakerScreen(
    mode: CarouselMakerMode,
    storage: ProjectStorage,
    settings: com.insula.gramtools.core.storage.AppSettings,
    brand: Brand?,
    typefaces: TypefaceSource?,
    shared: List<Uri> = emptyList(),
    onCreated: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picked by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var aspect by rememberSaveable { mutableStateOf(CarouselAspect.PORTRAIT) }
    var perSlide by rememberSaveable { mutableIntStateOf(1) }
    var slides by rememberSaveable { mutableIntStateOf(3) }
    var working by remember { mutableStateOf(false) }
    // Copying photos, reading the song, making the carousel: shown as a bar under the top bar.
    val tracker = remember { com.insula.gramtools.core.ui.WorkTracker() }
    val work by tracker.current.collectAsState()
    var problem by remember { mutableStateOf<String?>(null) }
    // Brand Kits are optional: off unless chosen here.
    var useBrand by rememberSaveable { mutableStateOf(false) }
    // Photos are copied into the new project's folder as soon as they're picked (sizes are needed for options).
    val projectId = rememberSaveable { newId() }
    var items by remember { mutableStateOf<List<PickedItem>>(emptyList()) }
    val assets = remember(items) { items.map { it.asset } }
    // Each one's filter ("warm 0.8"), in the same order as [picked].
    var filters by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    /** The photos as they are now, in this order; turning the phone brings back the same. */
    fun keep(now: List<PickedItem>) {
        items = now
        picked = now.map { it.uri }
        filters = now.map { i -> i.filter?.let { "${it.id} ${it.strength}" }.orEmpty() }
    }
    // The one being looked at, big.
    var looking by remember { mutableStateOf<Int?>(null) }
    var created by remember { mutableStateOf(false) }
    // Leaving without making the carousel: the photos already copied for it are removed (they'd
    // otherwise stay on the phone in a folder no design uses). Not when the phone is only turned.
    androidx.compose.runtime.DisposableEffect(projectId) {
        onDispose {
            val turning = context.findActivity()?.isChangingConfigurations == true
            if (!created && !turning) discardDraft(storage, projectId)
        }
    }

    /** Copies [uris] in, after the ones already here, or in their place ([again]: the same ones, read in anew). */
    fun importPicked(uris: List<Uri>, again: Boolean = false) {
        if (uris.isEmpty()) return
        val before = if (again || mode == CarouselMakerMode.PANORAMA) emptyList() else items
        // Read in anew, each keeps its filter; ones added later get the filter the others share.
        val had = if (again) filters.map(::filterFrom) else null
        val same = before.map { it.filter }.distinct().singleOrNull()
        picked = before.map { it.uri } + uris.map { it.toString() }
        problem = null
        working = true
        scope.launch {
            val dir = storage.assetsDir(projectId).apply { mkdirs() }
            val imported = tracker.run(if (mode != CarouselMakerMode.PANORAMA) "Adding photos and videos" else "Adding the photo", if (uris.size > 1) uris.size else 0) {
                withContext(Dispatchers.IO) {
                    uris.mapIndexedNotNull { i, uri ->
                        val asset = if (isVideo(context, uri)) importVideo(context, uri, dir) else importPhoto(context, uri, dir)
                        step()
                        asset?.let { PickedItem(newId(), uri.toString(), it, if (had != null) had.getOrNull(i) else same) }
                    }
                }
            }
            keep((before + imported).take(MAX_PICKED))
            if (before.size + imported.size > MAX_PICKED) problem = "$MAX_PICKED fit, so the last ones were left out."
            else if (imported.size < uris.size) problem = (uris.size - imported.size).let { n -> if (n == 1) "1 file couldn't be added." else "$n files couldn't be added." }
            if (mode == CarouselMakerMode.PANORAMA) imported.firstOrNull()?.let { slides = CarouselMaker.suggestedPanoramaSlides(it.asset, aspect) }
            working = false
        }
    }
    val pickMany = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICKED)) { importPicked(it) }
    val pickOne = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { importPicked(listOf(it)) } }
    // Photos to Reel: an optional song.
    var song by remember { mutableStateOf<Asset?>(null) }
    var songUri by rememberSaveable { mutableStateOf<String?>(null) }
    // The part of the song that plays (from, to); chosen on the sheet right after picking.
    var songFrom by rememberSaveable { androidx.compose.runtime.mutableLongStateOf(-1L) }
    var songTo by rememberSaveable { androidx.compose.runtime.mutableLongStateOf(-1L) }
    var songName by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingPart by remember { mutableStateOf(false) }
    var pickingSong by rememberSaveable { mutableStateOf(false) }
    var suggest by remember { mutableStateOf(false) }
    fun importSongFrom(choice: com.insula.gramtools.feature.songs.SongChoice, choose: Boolean = true) {
        val uri = choice.uri
        songUri = uri.toString()
        working = true
        scope.launch {
            val dir = storage.assetsDir(projectId).apply { mkdirs() }
            song = tracker.run("Reading the song") {
                withContext(Dispatchers.IO) {
                    importSong(context, uri, dir)?.also { songName = choice.title ?: com.insula.gramtools.core.media.songName(context, File(dir, it.fileName), uri) }
                }
            }
            val s = song
            if (s == null) problem = "That file couldn't be used as music"
            else if (choose) {
                settings.songUsed(com.insula.gramtools.core.storage.UsedSong(s.fileName, songName ?: "Your song", choice.artist, s.durationMs))
                suggest = true
                choosingPart = true
            }
            working = false
        }
    }
    if (pickingSong) com.insula.gramtools.feature.songs.SongPicker(
        settings, storage,
        onPick = {
            pickingSong = false
            songFrom = -1L
            songTo = -1L
            importSongFrom(it)
        },
        onDismiss = { pickingSong = false },
    )
    fun pick() {
        if (mode == CarouselMakerMode.PANORAMA) pickOne.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        else pickMany.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }
    val songFile = song?.let { File(storage.assetsDir(projectId), it.fileName) }
    var unreadable by remember(songFile) { mutableStateOf(false) }
    val sound by androidx.compose.runtime.produceState<com.insula.gramtools.core.model.SongSound?>(null, songFile) {
        value = null
        value = songFile?.let { f -> withContext(Dispatchers.IO) { com.insula.gramtools.core.media.SongSounds.read(f) } }
        unreadable = songFile != null && value == null
    }
    val peaks = sound?.peaks
    // About as long as the photos would take at most; from the song's best part, once that's found.
    val fits = 4_000L * assets.size.coerceAtLeast(1)
    val best by androidx.compose.runtime.produceState<Long?>(null, sound, fits) {
        value = sound?.let { s -> withContext(Dispatchers.Default) { com.insula.gramtools.core.model.SongMoments.find(s, com.insula.gramtools.core.model.SongPart.initial(s.songMs, fits).lengthMs) } }?.firstOrNull()?.startMs
    }
    // The chosen part of the song, or the part offered.
    fun chosenPart(s: Asset): com.insula.gramtools.core.model.SongPart =
        if (songFrom >= 0L && songTo > songFrom) com.insula.gramtools.core.model.SongPart(songFrom, songTo).within(s.durationMs)
        else com.insula.gramtools.core.model.SongPart.initial(s.durationMs, fits).let { p -> best?.let { com.insula.gramtools.core.model.SongPart(it, it + p.lengthMs).within(s.durationMs) } ?: p }
    // Hearing the chosen part on this screen, without opening the sheet.
    val listen = remember(songFile) { songFile?.let { com.insula.gramtools.core.media.SongPreview(context, it) } }
    var hearing by remember(songFile) { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(listen) { onDispose { listen?.release() } }
    fun hush() {
        listen?.stop()
        hearing = false
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { hush() }
    if (choosingPart) song?.let { s ->
        val file = remember(s.fileName) { File(storage.assetsDir(projectId), s.fileName) }
        val preview = remember(file) { com.insula.gramtools.core.media.SongPreview(context, file) }
        androidx.compose.runtime.DisposableEffect(preview) { onDispose { preview.release() } }
        com.insula.gramtools.core.ui.SongPartSheet(
            songMs = s.durationMs.coerceAtLeast(1L), sound = sound,
            // As it was when the sheet opened: the sheet itself puts the best part in.
            initial = remember(s.fileName) { chosenPart(s) },
            // About 4 s a photo fits; the photos are paced to whatever part is picked (1.5 to 8 s each).
            designMs = fits,
            onPlay = preview::play, onStop = preview::stop, position = preview::positionMs,
            onUse = { part -> songFrom = part.fromMs; songTo = part.toMs; suggest = false; choosingPart = false },
            onCancel = { suggest = false; choosingPart = false },
            songName = songName,
            fitLabel = "Fit the photos",
            note = { ms -> reelNote(ms, assets) },
            suggest = suggest, unreadable = unreadable,
        )
    }
    // Open the picker right away the first time. After the phone is turned (or GramTools was
    // closed in the background), the photos and song already picked are read in again.
    LaunchedEffect(Unit) {
        if (picked.isEmpty()) { if (shared.isNotEmpty()) importPicked(shared) else pick() } else if (assets.isEmpty()) importPicked(picked.map(Uri::parse), again = true)
        if (song == null) songUri?.let(Uri::parse)?.let { importSongFrom(com.insula.gramtools.feature.songs.SongChoice(it, songName), choose = false) }
    }

    fun create() {
        // Two quick taps make one carousel.
        if (working || created) return
        hush()
        working = true
        problem = null
        scope.launch { try { tracker.run(if (mode == CarouselMakerMode.REEL) "Making your Reel" else "Making your carousel") {
            val now = System.currentTimeMillis()
            val made = when (mode) {
                CarouselMakerMode.PHOTO_DUMP -> CarouselMaker.photoDump(assets, aspect, perSlide, now, brand.takeIf { useBrand })
                CarouselMakerMode.PANORAMA -> CarouselMaker.panorama(assets.first(), aspect, slides, now, brand.takeIf { useBrand })
                CarouselMakerMode.REEL -> CarouselMaker.photosToReel(assets, song, now, part = song?.let { chosenPart(it) })
            }.let { p -> com.insula.gramtools.core.editing.FilterEdits.byFile(p, items.mapNotNull { i -> i.filter?.let { i.asset.id to it } }.toMap()) }.copy(id = projectId)
            withContext(Dispatchers.IO) {
                val saved = storage.save(made)
                runCatching {
                    val renderer = DocumentRenderer().apply {
                        fonts = typefaces
                        videos = com.insula.gramtools.core.media.SyncClipFrames(storage.assetsDir(projectId))
                    }
                    Thumbnails.write(Thumbnails.render(saved, renderer = renderer, images = SyncImageSource(storage.assetsDir(projectId))), storage.thumbnailFile(projectId))
                }
            }
            created = true
            onCreated(projectId)
        } } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            // A full phone, most likely. The picked photos stay, so Create can be tapped again.
            problem = "Couldn't make it. Check the phone has free space and try again."
            working = false
        } }
    }

    // Photos in their order, filters, a song and its part: a Back by accident asks before they go.
    var leaving by rememberSaveable { mutableStateOf(false) }
    val chosen = picked.isNotEmpty() && !created
    fun leave() {
        if (chosen) leaving = true else onBack()
    }
    androidx.activity.compose.BackHandler(enabled = chosen) { leaving = true }
    if (leaving) androidx.compose.material3.AlertDialog(
        onDismissRequest = { leaving = false },
        title = { Text(if (mode == CarouselMakerMode.REEL) "Leave without making the Reel?" else "Leave without making the carousel?") },
        text = { Text("What you picked here isn\u2019t kept.") },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { leaving = false; onBack() }) { Text("Leave") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { leaving = false }) { Text("Stay") } },
    )

    Scaffold(
        // What it will make, and the button that makes it: always in reach, however long the choices are.
        bottomBar = {
            val reel = if (mode == CarouselMakerMode.REEL && assets.isNotEmpty()) CarouselMaker.reelTimes(assets, song?.let { chosenPart(it).lengthMs }).sum().coerceAtMost(AnimationEdits.MAX_LENGTH_MS) else 0L
            CreateBar(
                countWords(assets).ifEmpty { "Nothing picked yet" },
                when {
                    assets.isEmpty() -> null
                    mode == CarouselMakerMode.REEL -> "A %.0f s Reel".format(reel / 1000f) + if (song == null) ", no song yet" else ""
                    mode == CarouselMakerMode.PHOTO_DUMP -> "${((assets.size + perSlide - 1) / perSlide).coerceIn(2, 20)} slides"
                    else -> "$slides slides"
                },
                if (mode == CarouselMakerMode.REEL) "Create Reel" else "Create", enabled = !working && assets.isNotEmpty(), onCreate = ::create,
            )
        },
        topBar = {
            Column {
                TopAppBar(title = { Text(mode.title) }, navigationIcon = { com.insula.gramtools.core.ui.PopIconButton(UiR.drawable.gt_arrow_back, "Back", ::leave) })
                com.insula.gramtools.core.ui.WorkBanner(work)
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
            if (assets.isEmpty()) Text(
                when {
                    working -> "Adding\u2026"
                    mode == CarouselMakerMode.PANORAMA -> "Pick one wide photo to spread across slides."
                    else -> "Pick up to 20 photos and videos."
                },
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(vertical = 12.dp),
            ) else Spacer(Modifier.height(8.dp))
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            val dir = remember(projectId) { storage.assetsDir(projectId) }
            if (mode == CarouselMakerMode.PANORAMA) {
                items.firstOrNull()?.let { WidePicture(File(dir, it.asset.fileName), it.asset, it.filter) }
                com.insula.gramtools.core.ui.PopButton({ pick() }, enabled = !working, color = MaterialTheme.colorScheme.primaryContainer) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(UiR.drawable.gt_add_photo_alternate), null)
                    Text(if (assets.isEmpty()) "Pick a photo" else "Pick another photo")
                }
            } else {
                PhotoGrid(
                    items, dir, enabled = !working, canAdd = items.size < MAX_PICKED,
                    onMove = { from, to -> keep(items.toMutableList().apply { add(to, removeAt(from)) }) },
                    onRemove = { i -> keep(items.toMutableList().apply { removeAt(i) }) },
                    onLook = { looking = it }, onAdd = { pick() },
                )
                if (items.size > 1) Text(
                    "Hold a picture, then drag it to another place. Tap it to see it big.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp),
                )
            }
            // One tap puts a filter on all of them; one picture's own is in its big view.
            com.insula.gramtools.core.ui.Unfold(items.isNotEmpty()) { Column {
                val first = items.firstOrNull() ?: return@Column
                Text("Filter", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))
                val small by picture(dir, first.asset, 240)
                val used = items.map { it.filter }.distinct()
                fun all(f: com.insula.gramtools.core.model.PhotoFilter?) = keep(items.map { it.with(f) })
                com.insula.gramtools.core.ui.FilterChooser(
                    small, first.filter, ::all, { v -> all(first.filter?.copy(strength = v)) }, {}, mixed = used.size > 1, enabled = !working,
                )
                if (items.size > 1) Text(
                    if (used.size > 1) "Your pictures have different filters. A tap here puts one on all of them." else "It goes on all of them. Tap a picture to give it its own.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                )
            } }
            Spacer(Modifier.height(18.dp))
            if (mode != CarouselMakerMode.REEL) Text("Slide shape", style = MaterialTheme.typography.titleMedium)
            if (mode != CarouselMakerMode.REEL) Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CarouselAspect.entries.forEach { a ->
                    Choice(selected = a == aspect, onClick = {
                        aspect = a
                        if (mode == CarouselMakerMode.PANORAMA) assets.firstOrNull()?.let { slides = CarouselMaker.suggestedPanoramaSlides(it, a) }
                    }, label = { Text(a.label) })
                }
            }
            if (mode == CarouselMakerMode.REEL) {
                Text("Music", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 10.dp))
                // The song and the part of it that plays, with what can be done with them.
                androidx.compose.animation.AnimatedContent(
                    song, contentKey = { it?.id }, label = "song",
                    transitionSpec = {
                        androidx.compose.animation.fadeIn(com.insula.gramtools.core.ui.Motion.medium()) togetherWith androidx.compose.animation.fadeOut(com.insula.gramtools.core.ui.Motion.quick()) using
                            androidx.compose.animation.SizeTransform(clip = false) { _, _ -> com.insula.gramtools.core.ui.Motion.size() }
                    },
                ) { s ->
                if (s == null) com.insula.gramtools.core.ui.AddSongCard("The photos change in time with the part you choose.", { pickingSong = true }, enabled = !working)
                else {
                    val part = chosenPart(s)
                    com.insula.gramtools.core.ui.SongCard(
                        songName ?: "Your song", s.durationMs.coerceAtLeast(1L), part.fromMs, part.toMs, peaks,
                        onPart = { hush(); choosingPart = true }, onChange = { hush(); pickingSong = true }, enabled = !working,
                        playing = hearing, onPlay = { if (hearing) hush() else { listen?.play(part.fromMs, part.toMs); hearing = true } },
                    )
                }
                }
                Spacer(Modifier.height(12.dp))
                if (assets.isNotEmpty()) {
                    val times = CarouselMaker.reelTimes(assets, song?.let { chosenPart(it).lengthMs })
                    val each = assets.indices.firstOrNull { assets[it].type == AssetType.IMAGE }?.let { times[it] }
                    val total = times.sum()
                    val videos = assets.any { it.type == AssetType.VIDEO }
                    Text(
                        listOfNotNull(
                            each?.let { "Each photo shows for %.1f s, with a slow zoom.".format(it / 1000f) },
                            if (!videos) null else if (song == null) "Videos play with their sound, up to 10 s each." else "Videos play without their own sound, under the song.",
                            if (total > AnimationEdits.MAX_LENGTH_MS) "That's longer than 3 minutes, so the last ones are left out." else "%.0f s in all.".format(total / 1000f),
                        ).joinToString(" "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (mode == CarouselMakerMode.PHOTO_DUMP) {
                Text("On each slide", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3, 4, 6, 9).forEach { n ->
                        Choice(selected = perSlide == n, onClick = { perSlide = n }, label = { Text(if (n == 1) "1 (full slide)" else "$n (collage)") })
                    }
                }
                if (assets.any { it.type == AssetType.VIDEO }) Text(
                    "Export saves the slides with videos as videos and the others as photos, for one post.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text("Slides", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GtIconButton(UiR.drawable.gt_remove, "Fewer slides", { slides-- }, enabled = slides > 2)
                    Text("$slides slides", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(96.dp).padding(horizontal = 8.dp))
                    GtIconButton(UiR.drawable.gt_add, "More slides", { slides++ }, enabled = slides < CarouselMaker.MAX_PANORAMA_SLIDES)
                }
                Text("Swiping reveals the photo piece by piece; it stays one layer you can move or crop.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (brand != null && mode != CarouselMakerMode.REEL) {
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Use my Brand Kit colors", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    androidx.compose.material3.Switch(checked = useBrand, onCheckedChange = { useBrand = it })
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    looking?.let { i ->
        BigPicture(
            items, i, storage.assetsDir(projectId), onLook = { looking = it }, onClose = { looking = null },
            // The same picture picked twice is one file, so both take it.
            onFilter = { f -> keep(items.map { if (it.asset.id == items[i].asset.id) it.with(f) else it }) },
            onMove = { to -> keep(items.toMutableList().apply { add(to, removeAt(i)) }); looking = to },
            onRemove = {
                val left = items.toMutableList().apply { removeAt(i) }
                keep(left)
                looking = if (left.isEmpty()) null else i.coerceAtMost(left.lastIndex)
            },
        )
    }
}

/** The bar under the choices: [what] is picked and what it [makes], beside the button that makes it. */
@Composable
internal fun CreateBar(what: String, makes: String?, button: String, enabled: Boolean, onCreate: () -> Unit) {
    androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(what, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    makes?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
                com.insula.gramtools.core.ui.PopButton(onCreate, enabled = enabled) { Text(button) }
            }
        }
    }
}

/** How many photos and videos can be picked: as many as Instagram takes in a post. */
private const val MAX_PICKED = 20

/** Copies a picked song into [dir] (named by its content), or null if it has no sound. */
private fun importSong(context: android.content.Context, uri: Uri, dir: File): Asset? = runCatching {
    val ext = com.insula.gramtools.feature.songs.songEnding(context, uri)
    val file = context.contentResolver.openInputStream(uri)?.use { AssetStore.importMedia(it, dir, ext) } ?: return null
    val info = com.insula.gramtools.core.media.ClipProbe.probe(file)?.takeIf { it.hasAudio } ?: return null
    Asset(id = file.nameWithoutExtension, type = AssetType.AUDIO, fileName = file.name, sha256 = file.nameWithoutExtension, durationMs = info.durationMs, hasAudio = true)
}.getOrNull()

/** Copies one picked photo into [dir] (named by its content), or null if it can't be read. */
private fun importPhoto(context: android.content.Context, uri: Uri, dir: File): Asset? = runCatching {
    val stored = context.contentResolver.openInputStream(uri)?.use { AssetStore.import(it, dir) } ?: return null
    val info = ImageDecoding.probe(File(dir, stored.fileName)) ?: return null
    Asset(id = stored.sha256, type = AssetType.IMAGE, fileName = stored.fileName, sha256 = stored.sha256, width = info.width, height = info.height)
}.getOrNull()

private fun isVideo(context: android.content.Context, uri: Uri): Boolean =
    runCatching { context.contentResolver.getType(uri)?.startsWith("video/") == true }.getOrDefault(false)

/** Copies one picked video into [dir] (named by its content), or null if this phone can't play it. */
private fun importVideo(context: android.content.Context, uri: Uri, dir: File): Asset? = runCatching {
    val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(context.contentResolver.getType(uri)) ?: "mp4"
    val file = context.contentResolver.openInputStream(uri)?.use { AssetStore.importMedia(it, dir, ext) } ?: return null
    val info = com.insula.gramtools.core.media.ClipProbe.probe(file)?.takeIf { it.hasVideo } ?: return null
    Asset(
        id = file.nameWithoutExtension, type = AssetType.VIDEO, fileName = file.name, sha256 = file.nameWithoutExtension,
        width = info.width, height = info.height, durationMs = info.durationMs, hasAudio = info.hasAudio,
    )
}.getOrNull()

/** A filter as it's kept while the phone is turned ("warm 0.8"), or null for none. */
private fun filterFrom(words: String): com.insula.gramtools.core.model.PhotoFilter? =
    words.split(' ').takeIf { it.size == 2 }?.let { (id, s) -> com.insula.gramtools.core.model.PhotoFilter(id, (s.toFloatOrNull() ?: 1f).coerceIn(0f, 1f)) }

/** "3 photos and 1 video". */
private fun countWords(items: List<Asset>): String {
    val videos = items.count { it.type == AssetType.VIDEO }
    val photos = items.size - videos
    return listOfNotNull(
        if (photos == 1) "1 photo" else if (photos > 1) "$photos photos" else null,
        if (videos == 1) "1 video" else if (videos > 1) "$videos videos" else null,
    ).joinToString(" and ")
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Removes the folder of a carousel that was never made (in the background). */
private fun discardDraft(storage: ProjectStorage, projectId: String) {
    val dir = storage.projectDir(projectId)
    Thread({ runCatching { dir.deleteRecursively() } }, "discard-draft").start()
}

/** What a [partMs]-long part of the song makes of a Reel of [items]. */
private fun reelNote(partMs: Long, items: List<Asset>): String? {
    if (items.isEmpty()) return null
    val times = CarouselMaker.reelTimes(items, partMs)
    val reel = times.sum()
    fun s(ms: Long) = if (ms % 1000L == 0L) "${ms / 1000L} s" else "%.1f s".format(ms / 1000f)
    val each = items.indices.firstOrNull { items[it].type == AssetType.IMAGE }?.let { times[it] }
    val base = countWords(items) + (each?.let { ", ${s(it)} a photo" } ?: "") + ": a ${s(reel)} Reel."
    return when {
        reel < partMs - 50L -> "$base The song stops there (8 s a photo at most). Add photos or pick a shorter part."
        reel > partMs + 50L -> "$base The music ends ${s(reel - partMs)} before the photos (1.5 s a photo at least)."
        else -> base
    }
}
