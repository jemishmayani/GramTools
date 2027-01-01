package com.insula.gramtools.feature.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.insula.gramtools.core.model.ProjectKind
import com.insula.gramtools.core.storage.BackupReminder
import com.insula.gramtools.core.storage.HomeOrder
import com.insula.gramtools.core.storage.HomeSort
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.MainButton
import com.insula.gramtools.core.ui.Motion
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.PopCard
import com.insula.gramtools.core.ui.PopIconButton
import com.insula.gramtools.core.ui.popBorder
import com.insula.gramtools.core.ui.R as UiR
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    storage: ProjectStorage,
    fonts: com.insula.gramtools.core.fonts.FontLibrary? = null,
    importedFonts: com.insula.gramtools.core.fonts.ImportedFonts? = null,
    templates: com.insula.gramtools.core.storage.Templates? = null,
    brandKits: com.insula.gramtools.core.storage.BrandKits? = null,
    onOpenProject: (String) -> Unit,
    /** Opens a design with its Resize sheet showing. */
    onResizeProject: (String) -> Unit = {},
    /** Makes photos of a design without opening it (Export…). */
    exporter: com.insula.gramtools.core.export.Exporter? = null,
    /** What happened when the app last closed unexpectedly, to offer sharing it (null when it didn't). */
    crashNote: String? = null,
    /** The crash note was shared or put off: it isn't offered again. */
    onCrashNoteDone: () -> Unit = {},
    /** For one-time tips. */
    settings: com.insula.gramtools.core.storage.AppSettings? = null,
    /** Goes up when a backup has been restored: the designs are read again. */
    restores: kotlinx.coroutines.flow.StateFlow<Int>? = null,
    /** Says when a newer version of the app is out. */
    updates: com.insula.gramtools.core.storage.Updates? = null,
    onOpenSettings: () -> Unit,
    /** Opens Settings at Back up and restore. */
    onOpenBackup: () -> Unit = onOpenSettings,
    onOpenBrandKits: () -> Unit = {},
    /** Photos and videos shared from another app, waiting for a place to go. */
    shared: List<android.net.Uri> = emptyList(),
    /** [shared] was used here, or put off. */
    onSharedDone: () -> Unit = {},
    /** Opens design [id] and adds [shared] to it. */
    onAddSharedTo: (String) -> Unit = {},
    /** Opens Photo dump ("photo_dump"), Carousel from text ("text"), Panorama ("panorama") or Photos to Reel ("reel"). */
    onMakeCarousel: (String) -> Unit = {},
) {
    val vm: HomeViewModel = viewModel {
        HomeViewModel(
            storage,
            fonts?.let { f ->
                com.insula.gramtools.core.render.TypefaceSource {
                    if (it.source == com.insula.gramtools.core.model.FontSource.IMPORTED) importedFonts?.typeface(it.family)
                    else f.typeface(it.family, it.weight, it.italic)
                }
            },
            templates,
            brandKits,
        )
    }
    val state by vm.state.collectAsStateWithLifecycle()
    var showNewProject by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<ProjectItem?>(null) }
    var deleting by remember { mutableStateOf<ProjectItem?>(null) }
    var showDeleted by rememberSaveable { mutableStateOf(false) }
    // Join into a carousel: the posts picked so far, in order (null when not joining).
    var joining by remember { mutableStateOf<List<String>?>(null) }
    // Export… on a design: its contents, loaded from storage, while the Export sheet is open.
    var exportingProject by remember { mutableStateOf<com.insula.gramtools.core.model.Project?>(null) }
    val snackbar = remember { androidx.compose.material3.SnackbarHostState() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun tell(message: String) { scope.launch { snackbar.showSnackbar(message) } }
    val notice by vm.notice.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(notice) {
        notice?.let {
            tell(it)
            vm.noticeShown()
        }
    }
    // Looking for a design: what's typed (null when the search field is closed), and the order they're in.
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val sort by (settings?.homeSort ?: kotlinx.coroutines.flow.flowOf(HomeSort.EDITED)).collectAsStateWithLifecycle(initialValue = HomeSort.EDITED)
    // The folder shown; a search looks through all of them.
    var folderShown by rememberSaveable { mutableStateOf("") }
    val folders = remember(state.projects) { HomeOrder.folders(state.projects.map { it.meta }) }
    val folder = folderShown.takeIf { f -> query.isNullOrBlank() && folders.any { it.first == f } }.orEmpty()
    val designs = remember(state.projects, query, sort, folder) {
        HomeOrder.shown(if (folder.isEmpty()) state.projects else state.projects.filter { it.meta.folder == folder }, query.orEmpty(), sort) { it.meta }
    }
    var moving by remember { mutableStateOf<ProjectItem?>(null) }
    var renamingFolder by remember { mutableStateOf<String?>(null) }
    // Until the settings are read there's nothing to go by, so no reminder flashes up.
    val lastBackup by (settings?.lastBackup ?: kotlinx.coroutines.flow.flowOf(null)).collectAsStateWithLifecycle(initialValue = Long.MAX_VALUE)
    val putOff by (settings?.backupPutOff ?: kotlinx.coroutines.flow.flowOf(null)).collectAsStateWithLifecycle(initialValue = Long.MAX_VALUE)
    val backupWords = remember(state.projects, lastBackup, putOff) {
        if (settings == null) null else BackupReminder.words(state.projects.map { it.meta.updatedAt }, lastBackup, putOff, System.currentTimeMillis())
    }
    val newer by (updates?.waiting ?: kotlinx.coroutines.flow.flowOf(null)).collectAsStateWithLifecycle(initialValue = null)
    var readingUpdate by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(updates) { updates?.checkDaily() }
    androidx.activity.compose.BackHandler(enabled = folder.isNotEmpty() && query == null && joining == null) { folderShown = "" }
    androidx.activity.compose.BackHandler(enabled = query != null && joining == null) { query = null }
    // Back while picking posts to join stops picking instead of leaving the app.
    androidx.activity.compose.BackHandler(enabled = joining != null) { joining = null }

    androidx.compose.runtime.LaunchedEffect(restores) {
        // The first value is how things are now; Home reads the designs as it opens anyway.
        var seen = restores?.value
        restores?.collect { if (it != seen) { seen = it; vm.refresh() } }
    }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }

    // The top bar takes a tone of its own once the designs slide under it.
    val topBar = androidx.compose.material3.TopAppBarDefaults.pinnedScrollBehavior()
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    // The button says what it does until the designs are looked through, then makes way.
    val atTop by remember { androidx.compose.runtime.derivedStateOf { grid.firstVisibleItemIndex == 0 } }
    Scaffold(
        modifier = Modifier.nestedScroll(topBar.nestedScrollConnection),
        floatingActionButton = {
            androidx.compose.animation.AnimatedVisibility(
                joining == null && query == null && !state.loading,
                enter = androidx.compose.animation.scaleIn(Motion.medium()) + androidx.compose.animation.fadeIn(Motion.medium()),
                exit = androidx.compose.animation.scaleOut(Motion.medium()) + androidx.compose.animation.fadeOut(Motion.quick()),
            ) {
                androidx.compose.material3.ExtendedFloatingActionButton(
                    text = { Text("New design") },
                    // Always named here: this button keeps its own words from screen readers.
                    icon = { Icon(painterResource(UiR.drawable.gt_add), contentDescription = "New design") },
                    onClick = { showNewProject = true; folderShown = "" },
                    expanded = atTop,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
        topBar = {
          Column {
            TopAppBar(
                title = { Text("GramTools") },
                actions = {
                    PopIconButton(UiR.drawable.gt_palette, "Brand Kits", onOpenBrandKits)
                    PopIconButton(UiR.drawable.gt_settings, "Settings", onOpenSettings)
                },
                scrollBehavior = topBar,
            )
            // Duplicating, splitting, joining: a bar under the top bar while it runs.
            HomeWorkBanner(vm)
          }
        },
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbar) },
        bottomBar = {
            // The posts picked last, while the bar folds away.
            var last by remember { mutableStateOf(emptyList<String>()) }
            joining?.let { last = it }
            com.insula.gramtools.core.ui.Unfold(joining != null) {
                val picked = last
                JoinBar(
                    count = picked.size,
                    onCancel = { joining = null },
                    onJoin = {
                        joining = null
                        vm.joinIntoCarousel(picked) { ok -> tell(if (ok) "Made a carousel of ${picked.size} slides" else "Couldn't join those posts. They need to be the same size, and the phone needs free space.") }
                    },
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (state.loading) com.insula.gramtools.core.ui.LoadingBar("Getting your designs\u2026", Modifier.fillMaxSize())
            if (!state.loading) LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                state = grid,
                // Room at the end for the last design to come out from under the New design button.
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> androidx.compose.foundation.lazy.grid.GridItemSpan) =
                    { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }
                if (joining == null) {
                    // While searching only the designs show, so the search box stays above the keyboard.
                    val searching = query != null
                    if (!searching) item(key = "hero", span = full) {
                        QuickStart(
                            onFormat = { f -> folderShown = ""; vm.create(com.insula.gramtools.core.model.NewProjects.format(f, System.currentTimeMillis()), onOpenProject) },
                            onCarousel = {
                                folderShown = ""
                                vm.create(
                                    com.insula.gramtools.core.model.NewProjects.carousel(com.insula.gramtools.core.model.CarouselAspect.PORTRAIT, 3, System.currentTimeMillis()),
                                    onOpenProject,
                                )
                            },
                        )
                    }
                    if (!searching) item(key = "makers", span = full) { MakeForMe { folderShown = ""; onMakeCarousel(it) } }
                    newer?.takeIf { !searching }?.let { release ->
                        item(key = "update", span = full) {
                            UpdateCard(
                                release.version, onSee = { readingUpdate = true },
                                onLater = { scope.launch { settings?.putOffRelease(release.version) } },
                                modifier = Modifier.fillMaxWidth().animateItem(fadeInSpec = Motion.medium(), placementSpec = Motion.long(), fadeOutSpec = Motion.quick()),
                            )
                        }
                    }
                    if (!searching && backupWords != null) {
                        item(key = "backup", span = full) {
                            BackupCard(
                                backupWords, onBackUp = onOpenBackup,
                                onLater = { scope.launch { settings?.putOffBackup(System.currentTimeMillis() + BackupReminder.LATER_MS) } },
                                modifier = Modifier.fillMaxWidth().animateItem(fadeInSpec = Motion.medium(), placementSpec = Motion.long(), fadeOutSpec = Motion.quick()),
                            )
                        }
                    }
                    item(key = "designs", span = full) {
                        DesignsHeader(
                            query, sort, several = state.projects.size > 1,
                            onQuery = { query = it }, onSort = { s -> scope.launch { settings?.setHomeSort(s) } },
                            modifier = Modifier.padding(top = 4.dp).animateItem(placementSpec = Motion.long()),
                        )
                    }
                    if (folders.isNotEmpty() && query.isNullOrBlank()) item(key = "folders", span = full) {
                        FolderRow(
                            folders, state.projects.size, folder, onPick = { folderShown = it },
                            onRename = { renamingFolder = folder },
                            onRemove = {
                                vm.renameFolder(folder, "")
                                // Else a folder made later with this name would open by itself.
                                folderShown = ""
                                tell("Removed the folder. Its designs are still here.")
                            },
                            modifier = Modifier.animateItem(fadeInSpec = Motion.medium(), placementSpec = Motion.long(), fadeOutSpec = Motion.quick()),
                        )
                    }
                    if (designs.isEmpty() && state.projects.isNotEmpty()) {
                        item(key = "nothing-found", span = full) {
                            Text(
                                "No design has \u201c${query.orEmpty().trim()}\u201d in its name or format.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                    }
                    if (state.projects.isEmpty()) {
                        item(key = "none", span = full) {
                            Column(
                                Modifier.fillMaxWidth().padding(vertical = 28.dp)
                                    .animateItem(fadeInSpec = Motion.medium(), placementSpec = Motion.long(), fadeOutSpec = Motion.quick()),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    painterResource(UiR.drawable.gt_photo_library), contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp),
                                )
                                Text("No designs yet", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
                                Text(
                                    "Pick a size above to start one.",
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                        }
                    }
                }
                itemsIndexed(designs, key = { _, it -> it.meta.id }) { index, item ->
                  // A design added, deleted, split or joined fades in or out and the rest glide into place.
                  Box(Modifier.animateItem(fadeInSpec = Motion.medium(), placementSpec = Motion.long(), fadeOutSpec = Motion.quick())) {
                    val picked = joining
                    val firstSize = picked?.firstOrNull()?.let { id -> state.projects.firstOrNull { it.meta.id == id }?.meta?.slideSize }
                    val single = item.meta.kind == ProjectKind.POST && item.meta.slideCount == 1
                    // Read as the card comes on screen, and again when the design has changed.
                    val thumbnail by androidx.compose.runtime.produceState(vm.thumbnailNow(item), item.thumbKey) { vm.thumbnail(item)?.let { value = it } }
                    ProjectCard(
                        item = item,
                        thumbnail = thumbnail,
                        tint = Pop.pastel(index),
                        joinOrder = picked?.indexOf(item.meta.id)?.takeIf { it >= 0 }?.plus(1),
                        joinable = picked?.let { single && (firstSize == null || item.meta.slideSize == firstSize) },
                        onToggleJoin = {
                            val now = joining ?: return@ProjectCard
                            joining = when {
                                item.meta.id in now -> now - item.meta.id
                                now.size >= com.insula.gramtools.core.editing.SlideEdits.MAX_SLIDES -> now
                                else -> now + item.meta.id
                            }
                        },
                        onSplit = if (item.meta.kind == ProjectKind.CAROUSEL) {
                            { vm.splitIntoPosts(item.meta.id) { n -> tell(if (n > 0) "Made $n posts from the carousel" else "Couldn't split the carousel. Check the phone has free space and try again.") } }
                        } else null,
                        onJoin = if (single) {
                            { joining = listOf(item.meta.id); tell("Tap the other posts in the order you want them") }
                        } else null,
                        onOpen = { onOpenProject(item.meta.id) },
                        onRename = { renaming = item },
                        onMove = { moving = item },
                        onDuplicate = { vm.duplicate(item.meta.id) },
                        onResize = { onResizeProject(item.meta.id) },
                        onExport = if (exporter != null) {
                            { vm.load(item.meta.id) { p -> if (p != null) exportingProject = p else tell("Couldn't open that design. Tap it to see what's wrong.") } }
                        } else null,
                        onDelete = { deleting = item },
                    )
                  }
                }
                if (joining == null && state.deleted.isNotEmpty()) {
                    item(key = "deleted", span = full) {
                        TextButton(onClick = { showDeleted = true }) { Text("Recently deleted (${state.deleted.size})") }
                    }
                }
            }
        }
    }

    if (showNewProject) {
        NewProjectSheet(
            onDismiss = { showNewProject = false },
            onCreate = { project ->
                showNewProject = false
                vm.create(project, onOpenProject)
            },
            templates = state.templates,
            onTemplate = { id ->
                showNewProject = false
                vm.createFromTemplate(id, onOpenProject)
            },
            onRenameTemplate = vm::renameTemplate,
            onDeleteTemplate = vm::deleteTemplate,
            onMakeCarousel = { kind -> showNewProject = false; onMakeCarousel(kind) },
            hasBrandKit = state.hasBrandKit,
            useBrand = state.useBrand,
            onUseBrand = vm::setUseBrand,
        )
    }

    if (showDeleted) RecentlyDeletedSheet(vm, state.deleted) { showDeleted = false }

    if (shared.isNotEmpty()) {
        val resolver = androidx.compose.ui.platform.LocalContext.current.contentResolver
        SharedSheet(
            shared = shared, designs = state.projects, vm = vm,
            onNewPost = { uri -> onSharedDone(); vm.createFromPhoto(uri, resolver, onOpenProject) },
            onMake = onMakeCarousel,
            onAddTo = onAddSharedTo,
            onDismiss = onSharedDone,
        )
    }

    renaming?.let { item ->
        RenameDialog(
            initial = item.meta.name,
            onDismiss = { renaming = null },
            onConfirm = { name -> vm.rename(item.meta.id, name); renaming = null },
        )
    }

    moving?.let { item ->
        FolderDialog(
            item.meta.folder, folders.map { it.first }, onDismiss = { moving = null },
            onPick = { name ->
                moving = null
                vm.setFolder(item.meta.id, name)
                // It would go from under the finger that moved it.
                if (folder.isNotEmpty() && name != folder) tell(if (name.isEmpty()) "Taken out of $folder" else "Moved to $name")
            },
        )
    }
    renamingFolder?.let { from ->
        RenameDialog(from, onDismiss = { renamingFolder = null }, title = "Rename the folder") { typed ->
            renamingFolder = null
            val name = HomeOrder.folderName(typed, folders.map { it.first }.filter { it != from })
            if (name.isNotEmpty() && name != from) {
                vm.renameFolder(from, name)
                folderShown = name
            }
        }
    }

    newer?.takeIf { readingUpdate }?.let { r ->
        com.insula.gramtools.core.ui.UpdateDialog(
            r.version, r.notes, r.download, r.bytes, onDismiss = { readingUpdate = false },
            onNoBrowser = { tell("No browser on this phone could open the download") },
        )
    }
    if (crashNote != null) {
        val context = androidx.compose.ui.platform.LocalContext.current
        AlertDialog(
            onDismissRequest = onCrashNoteDone,
            title = { Text("GramTools closed unexpectedly") },
            text = {
                Text(
                    "Sorry about that. Designs are saved as you work, so at most the last few seconds of a change can be missing. You can send the technical details to the developer " +
                        "to help fix it. They don't include your designs or photos.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onCrashNoteDone()
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_SUBJECT, "GramTools crash details")
                        .putExtra(android.content.Intent.EXTRA_TEXT, crashNote)
                    runCatching { context.startActivity(android.content.Intent.createChooser(send, null)) }
                }) { Text("Share details") }
            },
            dismissButton = { TextButton(onClick = onCrashNoteDone) { Text("Not now") } },
        )
    }
    exportingProject?.let { p ->
        if (exporter != null) com.insula.gramtools.feature.export.ExportSheet(p, exporter, momentMs = p.coverMs, onCaption = { vm.setCaption(p.id, it) }) { exportingProject = null }
    }
    deleting?.let { item ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete design?") },
            text = { Text("You can put \"${item.meta.name}\" back for ${ProjectStorage.KEEP_DELETED_DAYS} days, from Recently deleted at the end of Home.") },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    vm.delete(item.meta.id) { ok ->
                        if (!ok) tell("Couldn't delete \"${item.meta.name}\". Try again.")
                        else scope.launch {
                            val r = snackbar.showSnackbar("Deleted \"${item.meta.name}\"", actionLabel = "Undo", duration = androidx.compose.material3.SnackbarDuration.Short)
                            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) vm.restore(item.meta.id)
                        }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** The sizes to start from in one tap. Templates and everything else are behind New design. */
@Composable
private fun QuickStart(onFormat: (com.insula.gramtools.core.model.CanvasFormat) -> Unit, onCarousel: () -> Unit) {
    PopCard(Modifier.fillMaxWidth()) { SizeRow(usualSizes(onFormat, onCarousel), Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) }
}

/** Ready-made starts, two by two, so your designs are still on the first screen. */
@Composable
private fun MakeForMe(onMake: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Make it for me", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp))
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MakerTile("Reel from photos", "Set to a song", Pop.Mint, UiR.drawable.gt_movie) { onMake("reel") }
            MakerTile("Photo dump", "Your photos as slides", Pop.Pink, UiR.drawable.gt_add_photo_alternate) { onMake("photo_dump") }
        }
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MakerTile("Carousel from text", "Paste your script", Pop.Lilac, UiR.drawable.gt_title) { onMake("text") }
            MakerTile("Panorama", "One wide photo, sliced", Pop.Sky, UiR.drawable.gt_view_carousel) { onMake("panorama") }
        }
    }
}

@Composable
private fun RowScope.MakerTile(title: String, line: String, tint: androidx.compose.ui.graphics.Color, icon: Int, onClick: () -> Unit) {
    PopCard(Modifier.weight(1f).fillMaxHeight(), color = tint, shape = MaterialTheme.shapes.medium, onClick = onClick) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(24.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 10.dp))
            Text(line, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun MakerRow(title: String, line: String, tint: androidx.compose.ui.graphics.Color, icon: Int, onClick: () -> Unit) {
    // In sheets, which are white themselves.
    PopCard(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium, onClick = onClick) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape).background(tint),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(icon), contentDescription = null, tint = Pop.Ink, modifier = Modifier.size(20.dp)) }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(painterResource(UiR.drawable.gt_chevron_right), contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(
    item: ProjectItem,
    thumbnail: androidx.compose.ui.graphics.ImageBitmap?,
    /** The pastel behind a design without a thumbnail yet. */
    tint: androidx.compose.ui.graphics.Color,
    /** Joining: its place in the new carousel (1 = first), null when not picked. */
    joinOrder: Int?,
    /** Joining: whether it can be picked; null when not joining. */
    joinable: Boolean?,
    onToggleJoin: () -> Unit,
    onSplit: (() -> Unit)?,
    onJoin: (() -> Unit)?,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDuplicate: () -> Unit,
    onResize: () -> Unit,
    onExport: (() -> Unit)?,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val meta = item.meta
    val shape = RoundedCornerShape(16.dp)
    // The whole card opens the design, its name included.
    Column(
        // Barely rounded at the bottom, so the words there keep their corners.
        Modifier.clip(RoundedCornerShape(16.dp, 16.dp, 4.dp, 4.dp)).then(
            if (joinable != null) Modifier.combinedClickable(enabled = joinable, onClick = onToggleJoin)
            else Modifier.combinedClickable(onClickLabel = "Open", onLongClickLabel = "More", onClick = onOpen, onLongClick = { menu = true }),
        ),
    ) {
        Box {
            val carousel = meta.kind == ProjectKind.CAROUSEL
            // Carousels: a small stack of cards (the cover in front, the next slides behind it,
            // drawn into the thumbnail), Instagram-style page dots on the cover and a slide count.
            // The card keeps the slide's own proportions; a carousel's stack of pages sits inside it.
            val aspect = meta.slideSize.width.toFloat() / meta.slideSize.height
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .alpha(if (joinable == false) 0.35f else 1f)
                    .clip(shape)
                    .background(if (carousel && thumbnail != null) androidx.compose.ui.graphics.Color.Transparent else tint)
                    .then(if (carousel && thumbnail != null) Modifier else Modifier.popBorder(shape)),
            ) {
                // Fades in when it has been read, and from the old one to the new after an edit.
                androidx.compose.animation.Crossfade(thumbnail, Modifier.fillMaxSize(), Motion.medium(), label = "thumbnail") { picture ->
                    // Older carousel thumbnails (wider, from before the stack) fit inside instead of being cut.
                    if (picture != null) Image(picture, contentDescription = null, Modifier.fillMaxSize(), contentScale = if (carousel) ContentScale.Fit else ContentScale.Crop)
                }
                if (carousel) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                    // Overlays sit on the cover page only.
                    val cover = com.insula.gramtools.core.render.Thumbnails.coverRect(maxWidth.value, maxHeight.value, meta.slideCount)
                    Box(
                        Modifier
                            .offset(cover.left.dp, cover.top.dp)
                            .size(cover.width().dp, cover.height().dp),
                    ) {
                        Row(
                            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f))
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            repeat(minOf(meta.slideCount, 5)) { i ->
                                Box(
                                    Modifier.size(if (i == 0) 6.dp else 5.dp).clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(androidx.compose.ui.graphics.Color.White.copy(alpha = if (i == 0) 1f else 0.5f)),
                                )
                            }
                        }
                        Row(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f))
                                .padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painterResource(UiR.drawable.gt_view_carousel), contentDescription = null,
                                tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(13.dp),
                            )
                            Text(
                                " ${meta.slideCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = androidx.compose.ui.graphics.Color.White,
                            )
                        }
                    }
                }
            }
            joinOrder?.let { n ->
                Box(
                    Modifier.align(Alignment.TopStart).padding(6.dp).size(26.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) { Text("$n", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimary) }
            }
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                Text(meta.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    meta.subtitle(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            // Everything else to do with it: here in plain sight, and by holding the card.
            if (joinable == null) Box {
                GtIconButton(UiR.drawable.gt_more_vert, "More for this design", { menu = true }, Modifier.size(40.dp))
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    MenuItem("Rename", UiR.drawable.gt_edit) { menu = false; onRename() }
                    MenuItem("Move to folder\u2026", UiR.drawable.gt_folder) { menu = false; onMove() }
                    MenuItem("Duplicate", UiR.drawable.gt_content_copy) { menu = false; onDuplicate() }
                    onExport?.let { export -> MenuItem("Export\u2026", UiR.drawable.gt_ios_share) { menu = false; export() } }
                    MenuItem("Resize\u2026", UiR.drawable.gt_aspect_ratio) { menu = false; onResize() }
                    onSplit?.let { split -> MenuItem("Split into posts", UiR.drawable.gt_view_carousel) { menu = false; split() } }
                    onJoin?.let { join -> MenuItem("Join into a carousel\u2026", UiR.drawable.gt_view_carousel) { menu = false; join() } }
                    MenuItem("Delete", UiR.drawable.gt_delete) { menu = false; onDelete() }
                }
            }
        }
    }
}

/** While joining posts: how many are picked, Cancel, and Join. */
@Composable
private fun JoinBar(count: Int, onCancel: () -> Unit, onJoin: () -> Unit) {
    androidx.compose.material3.Surface(tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (count < 2) "Pick at least 2 posts, in order" else "$count posts picked",
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onCancel) { Text("Cancel") }
            MainButton(onClick = onJoin, enabled = count >= 2) { Text("Join") }
        }
    }
}

@Composable
private fun MenuItem(text: String, icon: Int, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        onClick = onClick,
    )
}

private fun com.insula.gramtools.core.storage.ProjectMeta.subtitle(): String {
    val format = when (kind) {
        ProjectKind.CAROUSEL -> "$slideCount slides"
        ProjectKind.STORY -> "Story"
        ProjectKind.REEL -> "Reel"
        ProjectKind.POST -> "${slideSize.width}×${slideSize.height}"
    }
    val ago = android.text.format.DateUtils.getRelativeTimeSpanString(
        updatedAt, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS,
    )
    return "$format · $ago"
}

@Composable
private fun RenameDialog(initial: String, onDismiss: () -> Unit, title: String = "Rename", onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Home's progress banner (its own update scope, so the list doesn't redraw as counts change). */
@Composable
private fun HomeWorkBanner(vm: HomeViewModel) {
    val work by vm.work.collectAsStateWithLifecycle()
    com.insula.gramtools.core.ui.WorkBanner(work)
}
