package com.insula.gramtools.feature.export

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.export.Destination
import com.insula.gramtools.core.export.ExportState
import com.insula.gramtools.core.export.Exporter
import com.insula.gramtools.core.export.MixedRequest
import com.insula.gramtools.core.export.PhotoExport
import com.insula.gramtools.core.export.PhotoFormat
import com.insula.gramtools.core.export.PhotoRequest
import com.insula.gramtools.core.editing.Resize
import com.insula.gramtools.core.editing.SlideMotion
import com.insula.gramtools.core.export.VideoOptions
import com.insula.gramtools.core.export.VideoQuality
import com.insula.gramtools.core.export.VideoRequest
import com.insula.gramtools.core.export.VideoResolution
import com.insula.gramtools.core.export.VideoSettings
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.Project
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.draw.rotate
import com.insula.gramtools.core.ui.Choice
import com.insula.gramtools.core.ui.MainButton
import com.insula.gramtools.core.ui.SideButton
import com.insula.gramtools.core.ui.Pop
import com.insula.gramtools.core.ui.SegmentedToggle
import com.insula.gramtools.core.ui.R as UiR

/** What Export makes: photos, videos, or (a carousel where only some slides move) each slide as what it is. */
private enum class Kind { PHOTO, VIDEO, MIXED }

/** Width of the slide pictures at the top of the sheet. */
private const val PREVIEW_PX = 360

/**
 * Export: the design as finished files. The pictures at the top are drawn by the export renderer
 * itself; a carousel's slides each have a tick (all ticked to start). JPEG or PNG, then Save to
 * Gallery. An animated design is exported as a video, or a photo of [momentMs] (the playhead). A
 * carousel where only some slides move can be photos and videos together, as Instagram takes them.
 * The caption is kept with the design ([onCaption]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(design: Project, exporter: Exporter, momentMs: Long, onCaption: ((String) -> Unit)? = null, onDismiss: () -> Unit) {
    val state by exporter.state.collectAsStateWithLifecycle()
    // Export as: the design as it is, or made in another format by Resize (no copy is saved).
    var preset by rememberSaveable { mutableStateOf<String?>(null) }
    // Without its caption, so typing one doesn't draw the pictures again.
    val drawn = remember(design) { design.copy(caption = "") }
    val project by produceState(drawn, drawn, preset) {
        value = preset?.let { name -> runCatching { exporter.resized(drawn, CanvasFormat.valueOf(name)) }.getOrNull() } ?: drawn
    }
    val animated = project.timeline.durationMs > 0L
    val timeMs = if (animated) momentMs else project.coverMs
    var picked by remember(project.id) { mutableStateOf(project.slides.indices.toSet()) }
    var format by rememberSaveable { mutableIntStateOf(0) }
    // Which slides move: a carousel with both kinds is best as photos and videos together.
    val moving = remember(project) { project.slides.indices.filter { SlideMotion.moves(project, it) }.toSet() }
    val canMix = project.slides.size > 1 && moving.isNotEmpty() && moving.size < project.slides.size
    // Animated designs: a video (default), a photo of the moment Export was opened at, or a mix.
    var chosen by rememberSaveable { mutableStateOf<Kind?>(null) }
    val kind = chosen?.takeIf { it != Kind.MIXED || canMix } ?: if (!animated) Kind.PHOTO else if (canMix) Kind.MIXED else Kind.VIDEO
    val asVideo = kind != Kind.PHOTO
    val hasSound = project.audio.any { !it.muted } || project.assets.values.any { it.hasAudio }
    var sound by rememberSaveable { mutableStateOf(true) }
    var cover by rememberSaveable { mutableStateOf(false) }
    // The moment picked with Use as cover, or where the playhead is.
    val coverMs = if (project.coverMs > 0L) project.coverMs else momentMs
    var resolution by rememberSaveable { mutableIntStateOf(0) }
    var fps by rememberSaveable { mutableIntStateOf(0) }
    var quality by rememberSaveable { mutableIntStateOf(0) }
    // Whether the choices of quality are open.
    var details by rememberSaveable { mutableStateOf(false) }
    val options = VideoOptions(VideoResolution.entries[resolution], VideoSettings.FRAME_RATES[fps], VideoQuality.entries[quality])
    val previews by produceState<List<Bitmap?>?>(null, project, timeMs) { value = exporter.previews(project, timeMs, PREVIEW_PX) }
    val photoBytes by produceState<Long?>(null, previews, picked, format) {
        value = previews?.let { exporter.estimatedPhotoBytes(project, it, picked.sorted(), PhotoFormat.entries[format]) }
    }
    val mixedPhotoBytes by produceState<Long?>(null, previews, picked, format, kind) {
        value = if (kind != Kind.MIXED) null else previews?.let { exporter.estimatedPhotoBytes(project, it, picked.filter { i -> i !in moving }.sorted(), PhotoFormat.entries[format]) }
    }
    val mine = when (val s = state) {
        is ExportState.Working -> s.projectId == project.id
        is ExportState.Finished -> s.projectId == project.id
        is ExportState.Failed -> s.projectId == project.id
        ExportState.Idle -> false
    }
    val working = state is ExportState.Working
    val context = LocalContext.current
    val instagram = remember { Sharing.hasInstagram(context) }
    // Files made for Instagram or the share sheet are handed over once, as soon as they're ready
    // (kept across turning the phone, so the share sheet doesn't open a second time).
    var handed by rememberSaveable { mutableLongStateOf(-1L) }
    fun handOver(done: ExportState.Finished) {
        handed = done.id
        val target = if (done.destination == Destination.INSTAGRAM) Sharing.INSTAGRAM else null
        runCatching { context.startActivity(Sharing.intent(context, done.files, done.mime, target)) }
            // Instagram didn't take that kind of files straight away: the share sheet offers what does.
            .recoverCatching { context.startActivity(Sharing.intent(context, done.files, done.mime, null)) }
            .onFailure { exporter.clear() }
    }
    LaunchedEffect(state) {
        val done = state as? ExportState.Finished ?: return@LaunchedEffect
        if (done.projectId != project.id || done.destination == Destination.GALLERY || done.id == handed || done.files.isEmpty()) return@LaunchedEffect
        // Something's missing from it: they read that first, then share it anyway or not.
        if (done.warning == null) handOver(done)
    }
    ModalBottomSheet(
        onDismissRequest = {
            exporter.clear()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
      // The choices scroll; Save, Instagram and Share stay under the thumb, whatever else is open.
      Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            Text("Export", style = MaterialTheme.typography.titleLarge)
            val (pw, ph) = PhotoExport.pixelSize(project)
            val slides = project.slides.size
            Text(
                buildString {
                    if (kind == Kind.MIXED) {
                        val videos = picked.count { it in moving }
                        val photos = picked.size - videos
                        append(listOfNotNull(
                            if (photos > 0) "$photos photo${if (photos == 1) "" else "s"}" else null,
                            if (videos > 0) "$videos video${if (videos == 1) "" else "s"}" else null,
                        ).joinToString(" and ").ifEmpty { "Nothing picked" })
                    } else if (asVideo) {
                        val (vw, vh) = VideoSettings.size(project.slideSize.width, project.slideSize.height, options.resolution)
                        append(if (slides > 1) "$slides videos" else "Video")
                        append(" · ${seconds(project.timeline.durationMs)} · $vw × $vh")
                    } else {
                        append(if (slides > 1) "$slides slides" else "1 photo")
                        append(" · $pw × $ph")
                        if (animated) append(" · the moment at ${seconds(timeMs)}")
                    }
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().height(150.dp)) {
                items(project.slides.indices.toList()) { i ->
                    SlidePicture(
                        image = previews?.getOrNull(i),
                        number = i + 1,
                        aspect = project.slideSize.width.toFloat() / project.slideSize.height,
                        tickable = slides > 1,
                        ticked = i in picked,
                        video = kind == Kind.VIDEO || (kind == Kind.MIXED && i in moving),
                        onToggle = { picked = if (i in picked) picked - i else picked + i },
                    )
                }
            }
            // Export as another format (Instagram's sizes), made by the same layout as Resize.
            val current = Resize.formatOf(design)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                item {
                    Choice(selected = preset == null, onClick = { preset = null }, label = { Text(current?.let { "${Resize.label(it)} (as designed)" } ?: "As designed") })
                }
                items(CanvasFormat.entries.filter { it != current }) { f ->
                    Choice(selected = preset == f.name, onClick = { preset = f.name }, label = { Text(Resize.label(f)) })
                }
            }
            Spacer(Modifier.height(12.dp))
            if (animated) {
                val kinds = listOfNotNull(Kind.MIXED.takeIf { canMix }, Kind.VIDEO, Kind.PHOTO)
                SegmentedToggle(
                    kinds.map {
                        when (it) {
                            Kind.MIXED -> "Photos and videos"
                            Kind.VIDEO -> if (canMix) "All videos" else "Video"
                            Kind.PHOTO -> if (canMix) "All photos" else "Photo of this moment"
                        }
                    },
                    selected = kinds.indexOf(kind), onSelect = { chosen = kinds[it] },
                )
                if (kind == Kind.MIXED) Text(
                    "Slides that move are saved as videos, each as long as it needs. The others are saved as photos.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(8.dp))
            }
            val estimate = if (asVideo) {
                val (vw, vh) = VideoSettings.size(project.slideSize.width, project.slideSize.height, options.resolution)
                val clips = if (kind == Kind.MIXED) picked.filter { it in moving }.map { SlideMotion.lengthOf(project, it) } else picked.map { project.timeline.durationMs }
                clips.sumOf { VideoSettings.estimatedBytes(it, vw, vh, options, sound && hasSound) } +
                    if (kind == Kind.MIXED) mixedPhotoBytes ?: 0L else 0L
            } else {
                photoBytes
            }
            // How the files are made is set well already: one line says it, and a tap opens the choices.
            DetailsRow(
                listOfNotNull(
                    if (asVideo) "${options.resolution.label}, ${options.fps} fps, ${options.quality.label}" else null,
                    if (kind != Kind.VIDEO) PhotoFormat.entries[format].name else null,
                    estimate?.takeIf { picked.isNotEmpty() }?.let { "about ${sizeText(it)}" },
                ).joinToString(" \u00b7 "),
                open = details,
            ) { details = !details }
            com.insula.gramtools.core.ui.Unfold(details) {
                Column(Modifier.padding(top = 8.dp)) {
                    if (kind != Kind.VIDEO) {
                        SegmentedToggle(listOf("JPEG", "PNG"), selected = format, onSelect = { format = it })
                        Text(
                            if (format == 0) "JPEG: small files, what Instagram uses." else "PNG: every pixel kept, larger files.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                        )
                    }
                    if (asVideo) {
                        VideoChoice("Resolution", VideoResolution.entries.map { it.label }, resolution) { resolution = it }
                        VideoChoice("Frame rate", VideoSettings.FRAME_RATES.map { "$it fps" }, fps) { fps = it }
                        VideoChoice("Quality", VideoQuality.entries.map { it.label }, quality) { quality = it }
                        Text(
                            "1080p, 30 fps and High are Instagram's Reel settings. You can use other apps while it's made: a notification shows how far it is.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 12.dp),
                        )
                    }
                }
            }
            if (asVideo) {
                if (hasSound) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text("Sound", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        androidx.compose.material3.Switch(checked = sound, onCheckedChange = { sound = it })
                    }
                }
                if (kind == Kind.VIDEO && slides == 1) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Save the cover too", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                "A picture of the moment at ${seconds(coverMs)}, to choose as the cover in Instagram.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.Switch(checked = cover, onCheckedChange = { cover = it })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            if (onCaption != null) CaptionBox(design.caption, onCaption)
        }
            if (mine) ExportProgress(state, exporter, ::handOver)
            val activity = androidx.activity.compose.LocalActivity.current
            // Whatever they answer, the video is made: without notifications it just doesn't say how far it is.
            val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
            fun askOnce() {
                if (android.os.Build.VERSION.SDK_INT < 33 || activity == null) return
                val permission = android.Manifest.permission.POST_NOTIFICATIONS
                val asked = activity.shouldShowRequestPermissionRationale(permission)
                if (!asked && activity.checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) askNotifications.launch(permission)
            }
            fun export(to: Destination, folder: android.net.Uri? = null) = if (kind == Kind.MIXED) {
                askOnce()
                exporter.exportMixed(project, MixedRequest(picked.sorted(), PhotoFormat.entries[format], sound = sound && hasSound, options = options), to, folder)
            } else if (asVideo) {
                askOnce()
                exporter.exportVideo(project, VideoRequest(picked.sorted(), sound = sound && hasSound, options = options, coverMs = coverMs.takeIf { cover && slides == 1 }), to, folder)
            } else {
                exporter.exportPhotos(project, PhotoRequest(picked.sorted(), PhotoFormat.entries[format], timeMs), to, folder)
            }
            // Android 8 and 9: the Gallery would need a permission, so the files go to a folder picked in Android's own picker.
            val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
                if (folder != null) export(Destination.FOLDER, folder)
            }
            MainButton(
                onClick = { if (exporter.canSaveToGallery) export(Destination.GALLERY) else pickFolder.launch(null) },
                enabled = picked.isNotEmpty() && !working,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val what = when (kind) {
                    Kind.MIXED -> "files"
                    Kind.VIDEO -> "videos"
                    Kind.PHOTO -> "photos"
                }
                Text(
                    when {
                        !exporter.canSaveToGallery -> "Save to a folder\u2026"
                        picked.size > 1 -> "Save ${picked.size} $what to Gallery"
                        else -> "Save to Gallery"
                    },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                if (instagram) {
                    SideButton(onClick = { export(Destination.INSTAGRAM) }, enabled = picked.isNotEmpty() && !working, modifier = Modifier.weight(1f)) {
                        Text("Instagram")
                    }
                }
                SideButton(onClick = { export(Destination.SHARE) }, enabled = picked.isNotEmpty() && !working, modifier = Modifier.weight(1f)) {
                    Icon(painterResource(UiR.drawable.gt_ios_share), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share\u2026")
                }
                if (picked.size > 1) {
                    SideButton(onClick = { export(Destination.ZIP) }, enabled = !working, modifier = Modifier.weight(1f)) {
                        Text("ZIP")
                    }
                }
            }
      }
    }
}

/** "Quality" with what it's set to; the arrow turns as the choices open. */
@Composable
private fun DetailsRow(says: String, open: Boolean, onClick: () -> Unit) {
    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, com.insula.gramtools.core.ui.Motion.medium(), label = "turn")
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = if (open) "Close" else "Change", onClick = onClick)
            .heightIn(min = 48.dp).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Quality", style = MaterialTheme.typography.titleSmall)
            Text(says, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(painterResource(UiR.drawable.gt_expand_more), contentDescription = null, modifier = Modifier.padding(horizontal = 4.dp).rotate(turn))
    }
}

/** Progress, or the result, of this design's export. */
@Composable
private fun ExportProgress(current: ExportState, exporter: Exporter, onShare: (ExportState.Finished) -> Unit) {
    val context = LocalContext.current
    // Progress and the result swap with a soft fade; the sheet's height glides to fit.
    androidx.compose.animation.AnimatedContent(
        targetState = current,
        modifier = Modifier.fillMaxWidth(),
        contentKey = { it::class },
        transitionSpec = {
            androidx.compose.animation.fadeIn(com.insula.gramtools.core.ui.Motion.medium()) togetherWith
                androidx.compose.animation.fadeOut(com.insula.gramtools.core.ui.Motion.quick()) using
                androidx.compose.animation.SizeTransform(clip = false) { _, _ -> com.insula.gramtools.core.ui.Motion.size() }
        },
        label = "export",
    ) { state -> when (state) {
        is ExportState.Working -> Column(Modifier.fillMaxWidth()) {
            val words = when {
                state.done >= state.total -> "Finishing…"
                state.video -> "Making the video: ${state.done * 100 / state.total.coerceAtLeast(1)}%" +
                    (state.etaMs?.let { " · about ${seconds(it).substringBefore('.')} left" } ?: "")
                else -> "Saving ${state.done + 1} of ${state.total}…"
            }
            Text(words, style = MaterialTheme.typography.bodyMedium)
            // Glides between frames rather than jumping; stripes drift while a slow step runs.
            com.insula.gramtools.core.ui.PopProgressBar(
                state.done / state.total.coerceAtLeast(1).toFloat(),
                Modifier.padding(vertical = 10.dp),
                color = com.insula.gramtools.core.ui.Pop.Butter,
            )
            TextButton(onClick = exporter::cancel) { Text("Cancel") }
        }
        is ExportState.Finished -> Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(state.message, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                if (state.uris.isNotEmpty()) TextButton(onClick = {
                    val first = state.uris.firstOrNull() ?: return@TextButton
                    val view = Intent(Intent.ACTION_VIEW).setDataAndType(first, state.mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(view) }
                }) { Text("Open") }
                if (state.warning != null && state.files.isNotEmpty()) TextButton(onClick = { onShare(state) }) { Text("Share anyway") }
            }
            state.warning?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
            }
        }
        is ExportState.Failed -> Text(
            state.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        ExportState.Idle -> Unit
    } }
}

@Composable
private fun SlidePicture(image: Bitmap?, number: Int, aspect: Float, tickable: Boolean, ticked: Boolean, video: Boolean, onToggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    val width = (150 * aspect).coerceIn(60f, 260f).dp
    Box(
        Modifier.width(width).height(150.dp).clip(shape)
            .background(colors.surfaceContainerHigh)
            .border(if (tickable && ticked) 2.dp else 1.dp, if (tickable && ticked) colors.primary else colors.outlineVariant, shape)
            .then(
                if (tickable) Modifier.clickable(role = Role.Checkbox, onClick = onToggle).semantics {
                    selected = ticked
                    contentDescription = "Slide $number" + if (video) ", video" else ", photo"
                } else Modifier,
            ),
    ) {
        if (image != null) {
            Image(
                image.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().height(150.dp).padding(2.dp),
            )
        }
        if (tickable && video) {
            Icon(
                painterResource(UiR.drawable.gt_movie), contentDescription = null, tint = Pop.Ink,
                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp).clip(RoundedCornerShape(6.dp)).background(Pop.Butter).padding(4.dp),
            )
        }
        if (tickable) {
            Box(
                Modifier.align(Alignment.TopStart).padding(6.dp).size(22.dp).clip(CircleShape)
                    .background(if (ticked) colors.primary else colors.surface)
                    .border(1.dp, colors.outline, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (ticked) Icon(painterResource(UiR.drawable.gt_check), contentDescription = null, tint = colors.onPrimary, modifier = Modifier.size(16.dp))
            }
        }
    }
}

// Locale.ROOT: always a full stop before the tenths, whatever the phone's language.
private fun seconds(ms: Long): String = String.format(java.util.Locale.ROOT, "%d:%04.1f", ms / 60_000, (ms % 60_000) / 1000f)

/** One video choice: its name and a few options side by side. */
@Composable
private fun VideoChoice(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(96.dp))
        SegmentedToggle(options, selected = selected, onSelect = onSelect, modifier = Modifier.weight(1f))
    }
}

/** A file size in the units people know: KB under a megabyte, MB with one decimal under ten. */
internal fun sizeText(bytes: Long): String = when {
    bytes < 1_000_000L -> "${(bytes / 1000L).coerceAtLeast(1L)} KB"
    bytes < 10_000_000L -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
    else -> "${bytes / 1_000_000L} MB"
}
