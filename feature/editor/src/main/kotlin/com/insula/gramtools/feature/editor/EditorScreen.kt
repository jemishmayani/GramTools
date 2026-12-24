package com.insula.gramtools.feature.editor

import androidx.compose.ui.draw.clip
import com.insula.gramtools.core.ui.SliderRow
import com.insula.gramtools.core.ui.AngleRow
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import com.insula.gramtools.core.editing.geometry.pathTo
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.CompositionLocalProvider
import com.insula.gramtools.core.ui.LocalToolLabels
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.IntOffset
import com.insula.gramtools.core.editing.Arrange
import com.insula.gramtools.core.storage.AppSettings
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.insula.gramtools.core.editing.Edits
import com.insula.gramtools.core.editing.geometry.artboardBounds
import com.insula.gramtools.core.editing.geometry.collageOf
import com.insula.gramtools.core.editing.geometry.findNode
import com.insula.gramtools.core.editing.geometry.localToArtboard
import com.insula.gramtools.core.ui.GtToggleButton
import com.insula.gramtools.core.ui.NumberField
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.createSavedStateHandle
import com.insula.gramtools.core.model.Vec2
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import com.insula.gramtools.core.ui.popShadow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.insula.gramtools.core.editing.EditorStore
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.model.valueAt
import com.insula.gramtools.core.render.DocumentRenderer
import com.insula.gramtools.core.storage.PerformanceLog
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.storage.SessionLock
import com.insula.gramtools.core.ui.GtIconButton
import kotlinx.coroutines.CoroutineScope
import com.insula.gramtools.core.ui.R as UiR

@Composable
fun EditorScreen(
    projectId: String,
    storage: ProjectStorage,
    sessionLock: SessionLock,
    appScope: CoroutineScope,
    performance: PerformanceLog?,
    settings: AppSettings,
    fonts: com.insula.gramtools.core.fonts.FontLibrary,
    importedFonts: com.insula.gramtools.core.fonts.ImportedFonts,
    brandKits: com.insula.gramtools.core.storage.BrandKits? = null,
    templates: com.insula.gramtools.core.storage.Templates? = null,
    /** Opens the swipe preview of this project (carousels). */
    onPreview: (() -> Unit)? = null,
    /** Makes photos of the design (Export). */
    exporter: com.insula.gramtools.core.export.Exporter? = null,
    /** Opens the Resize sheet as soon as the design is ready (Resize… on Home). */
    openResize: Boolean = false,
    /** Photos and videos shared from another app, to add to this design once it's open. */
    shared: List<android.net.Uri> = emptyList(),
    /** [shared] has been taken in. */
    onSharedTaken: () -> Unit = {},
    onBack: () -> Unit,
) {
    val vm: EditorViewModel = viewModel(key = projectId) {
        EditorViewModel(
            projectId, storage, sessionLock, appScope, performance, createSavedStateHandle(),
            typefaces = com.insula.gramtools.core.render.TypefaceSource {
                // Imported fonts by id; a deleted one gives null, so the text falls back to Inter.
                if (it.source == com.insula.gramtools.core.model.FontSource.IMPORTED) importedFonts.typeface(it.family)
                else fonts.typeface(it.family, it.weight, it.italic)
            },
        )
    }
    if (performance != null) FrameMetricsRecorder(performance) { vm.interacting.value }
    val state by vm.state.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.returnToScreen() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.leaveScreen() }
    val resolver = androidx.compose.ui.platform.LocalContext.current.contentResolver
    LaunchedEffect(shared, state is EditorState.Ready) {
        if (shared.isNotEmpty() && state is EditorState.Ready) {
            onSharedTaken()
            vm.importShared(shared, resolver)
        }
    }
    LaunchedEffect(notice) {
        notice?.let {
            snackbar.showSnackbar(it)
            vm.noticeShown()
        }
    }

    // The design fades in when it's ready, rather than appearing all at once.
    AnimatedContent(
        targetState = state,
        contentKey = { it::class },
        transitionSpec = { fadeIn(com.insula.gramtools.core.ui.Motion.medium()) togetherWith fadeOut(com.insula.gramtools.core.ui.Motion.quick()) },
        label = "editorState",
    ) { s -> when (s) {
        // Most designs open at once; a slow one shows that it's coming after a moment.
        EditorState.Loading -> com.insula.gramtools.core.ui.LoadingBar(
            "Opening the design\u2026",
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            delayMs = SLOW_OPEN_MS,
        )
        is EditorState.Failed -> FailedContent(s.message, onBack)
        is EditorState.Ready -> ReadyContent(vm, s.store, settings, fonts, importedFonts, brandKits, templates, snackbar, onBack, onPreview, openResize, exporter)
    } }
}

@Composable
private fun ReadyContent(
    vm: EditorViewModel,
    store: EditorStore,
    settings: AppSettings,
    fonts: com.insula.gramtools.core.fonts.FontLibrary,
    importedFonts: com.insula.gramtools.core.fonts.ImportedFonts,
    brandKits: com.insula.gramtools.core.storage.BrandKits?,
    templates: com.insula.gramtools.core.storage.Templates?,
    snackbar: SnackbarHostState,
    onBack: () -> Unit,
    onPreview: (() -> Unit)? = null,
    openResize: Boolean = false,
    exporter: com.insula.gramtools.core.export.Exporter? = null,
) {
    // Per-frame values (the document during a drag, the viewport during a pinch) are passed down as
    // State and read where they're drawn, so a drag redraws the canvas without rebuilding the screen.
    SideEffect { PerfProbe.count("Editor screen rebuild") }
    val projectState = store.project.collectAsStateWithLifecycle()
    val gestureState = vm.interacting.collectAsStateWithLifecycle()
    val panelProject = remember {
        var held: Project? = null
        derivedStateOf { held.takeIf { gestureState.value } ?: projectState.value.also { held = it } }
    }
    val rawSelectionState = store.selection.collectAsStateWithLifecycle()
    // What's already set on the selection (or the design), marked on the toolbar.
    val toolsInUse by remember { derivedStateOf { com.insula.gramtools.core.editing.ToolsInUse.of(panelProject.value, rawSelectionState.value) } }
    val viewportState = vm.viewport.collectAsStateWithLifecycle()
    val title by remember { derivedStateOf { projectState.value.name } }
    val selection by remember { derivedStateOf { projectState.value.liveSelection(rawSelectionState.value) } }
    val kind by remember { derivedStateOf { selectionKind(projectState.value, selection) } }
    val hasRect by remember { derivedStateOf { hasRectangle(projectState.value, selection) } }
    val canUndo by store.canUndo.collectAsStateWithLifecycle()
    val canRedo by store.canRedo.collectAsStateWithLifecycle()
    val multiSelect by vm.multiSelect.collectAsStateWithLifecycle()
    val guides by vm.guides.collectAsStateWithLifecycle()
    val snapping by vm.snapping.collectAsStateWithLifecycle()
    val hintSeen by settings.editorHintSeen.collectAsStateWithLifecycle(initialValue = true)
    val tipsSeen by settings.tipsSeen.collectAsStateWithLifecycle(initialValue = setOf(TIP_ANIMATION, TIP_TIMELINE))
    val fingerTapsState = settings.fingerTaps.collectAsStateWithLifecycle(initialValue = false)
    val savedLooks by settings.savedLooks.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val ids = selection.toList()
    var panel by rememberSaveable { mutableStateOf(Panel.NONE) }
    // The Timeline view: tracks under the canvas and the timeline's actions in place of the toolbar.
    var timelineMode by rememberSaveable { mutableStateOf(false) }
    var ripple by rememberSaveable { mutableStateOf(true) }
    var musicPicked by remember { mutableStateOf(false) }
    var totalOpen by remember { mutableStateOf(false) }
    var menuAt by remember { mutableStateOf<Offset?>(null) }
    var showLayers by rememberSaveable { mutableStateOf(false) }
    // Resize: opened from the top bar, or straight away when Home asked for it (once).
    var resizing by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    // The moment an animated design is exported at: the playhead when Export was tapped.
    var exportMoment by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    var resizeAsked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(openResize) {
        if (openResize && !resizeAsked) {
            resizeAsked = true
            vm.prepareResize()
            resizing = true
        }
    }
    // The active Brand Kit: its colors first in pickers, fonts first in the font browser, logos in
    // Add, brand styles in Styles, and Apply brand.
    val kit = brandKits?.active?.collectAsStateWithLifecycle()?.value
    val brandSwatches = remember(kit) {
        kit?.namedColors?.map { com.insula.gramtools.core.ui.BrandSwatch(it.name, it.paint, it.role) }.orEmpty()
    }
    var confirmBrand by remember { mutableStateOf(false) }
    // Carousel Studio.
    val canPaste by vm.canPaste.collectAsStateWithLifecycle()
    var movingToSlide by remember { mutableStateOf(false) }
    var pickTemplateAt by remember { mutableStateOf<Int?>(null) }
    var showStrip by rememberSaveable { mutableStateOf(true) }
    var backgroundSlide by rememberSaveable { mutableStateOf<Int?>(null) }
    SideEffect { vm.backgroundSlide = backgroundSlide }
    // Read through derived state: these update only when their answer changes, never on every
    // drag frame (reading projectState directly here would rebuild the whole toolbar per frame).
    val slideCount by remember { androidx.compose.runtime.derivedStateOf { projectState.value.slides.size } }
    val selectedIsArrow by remember(ids) {
        androidx.compose.runtime.derivedStateOf {
            ids.isNotEmpty() && ids.all { (projectState.value.findNode(it) as? com.insula.gramtools.core.model.ShapeNode)?.shape == com.insula.gramtools.core.model.ShapeType.ARROW }
        }
    }
    // A video layer (a photo layer playing a clip): the Clip tools show too.
    val selectedIsVideo by remember(ids) {
        androidx.compose.runtime.derivedStateOf {
            ids.size == 1 && (projectState.value.findNode(ids[0]) as? com.insula.gramtools.core.model.ImageNode)?.isVideo == true
        }
    }
    // Where the selected clip sits in its slide's run of clips (index, count); null when it isn't in one.
    val clipRun by remember(ids) {
        androidx.compose.runtime.derivedStateOf {
            ids.singleOrNull()?.let { id -> vm.clipRunPosition(projectState.value, id) }
        }
    }
    // The selected photo had its background removed: it can be put back.
    val selectedIsCut by remember(ids) {
        androidx.compose.runtime.derivedStateOf { (ids.singleOrNull()?.let { projectState.value.findNode(it) } as? com.insula.gramtools.core.model.ImageNode)?.cutFrom != null }
    }
    // The selected photo or clip comes right after another one: a transition can go between them.
    val follows by remember(ids) {
        androidx.compose.runtime.derivedStateOf {
            ids.singleOrNull()?.let { com.insula.gramtools.core.model.Transitions.before(projectState.value, it) } != null
        }
    }
    // A collage cell: photo tools only (its frame comes from the layout), plus collage tools.
    val inCell by remember(ids) {
        androidx.compose.runtime.derivedStateOf { ids.size == 1 && projectState.value.collageOf(ids[0]) != null }
    }
    // The user's toolbar arrangement (Settings → Toolbar order).
    val toolOrderFlow = remember(settings) { settings.toolOrder }
    val toolOrder by toolOrderFlow.collectAsStateWithLifecycle(com.insula.gramtools.core.storage.ToolOrder())
    val selectedHasBox by remember(ids) {
        androidx.compose.runtime.derivedStateOf {
            ids.any { (projectState.value.findNode(it) as? com.insula.gramtools.core.model.TextNode)?.style?.background != null }
        }
    }
    val selectedIsPlaceholder by remember(ids) {
        androidx.compose.runtime.derivedStateOf {
            when (val n = ids.firstOrNull()?.let { projectState.value.findNode(it) }) {
                is com.insula.gramtools.core.model.ImageNode -> n.placeholder
                is com.insula.gramtools.core.model.TextNode -> n.placeholder
                else -> false
            }
        }
    }
    var savingTemplate by remember { mutableStateOf(false) }
    var pickLogo by remember { mutableStateOf(false) }
    // How tall tool panels may grow (dragged with each panel's grabber), shared by every panel.
    val panelHeight = rememberSaveable(saver = androidx.compose.runtime.saveable.Saver<androidx.compose.runtime.MutableFloatState, Float>(
        save = { it.floatValue }, restore = { androidx.compose.runtime.mutableFloatStateOf(it) },
    )) { androidx.compose.runtime.mutableFloatStateOf(0.42f) }
    val context = LocalContext.current
    // Survive the activity being recreated while the camera app is open.
    var cameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraUri by rememberSaveable { mutableStateOf<String?>(null) }
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        vm.importImages(uris, context.contentResolver)
    }
    // Video clips (Photo Picker, videos only: no permission needed).
    val pickVideos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        vm.importVideos(uris, context.contentResolver)
    }
    LaunchedEffect(vm) { vm.attachMedia(context) }
    // Leaving the app (or turning the screen off) stops playback, sound included.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) vm.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // Tapping an empty video spot opens the video picker.
    LaunchedEffect(vm) {
        vm.videoFill.collect { pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }
    }
    // Music from Files (the system picker: no permission needed).
    val pickMusic = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.importMusic(uri, context.contentResolver)
    }
    // The microphone is asked for only here, the first time a voice is recorded.
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) vm.startRecording(context)
        else scope.launch { snackbar.showSnackbar("Recording needs the microphone. You can allow it for GramTools in the phone's settings.") }
    }
    // The screen going off would end a recording.
    val recording by vm.recording.collectAsStateWithLifecycle()
    val isRecording = recording != null
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(isRecording) {
        view.keepScreenOn = isRecording
        onDispose { view.keepScreenOn = false }
    }
    // Back ends a recording (and keeps it) instead of leaving the design.
    androidx.activity.compose.BackHandler(enabled = isRecording) { vm.stopRecording() }
    val pickCollagePhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICK)) { uris ->
        vm.fillCollage(uris, context.contentResolver)
    }
    LaunchedEffect(vm) {
        vm.collageFill.collect { pickCollagePhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    }
    val cropTarget by vm.cropTarget.collectAsStateWithLifecycle()
    val replacePhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.replaceImage(uri, context.contentResolver)
    }
    // Tapping an empty photo spot opens the picker; the chosen photo fills it.
    LaunchedEffect(vm) {
        vm.photoFill.collect { orVideo ->
            replacePhoto.launch(PickVisualMediaRequest(if (orVideo) ActivityResultContracts.PickVisualMedia.ImageAndVideo else ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    }
    val pickBackground = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.setBackgroundImage(uri, context.contentResolver)
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = cameraUri?.let(android.net.Uri::parse)
        val file = cameraFile?.let { java.io.File(it) }
        if (saved && uri != null) vm.importImages(listOf(uri), context.contentResolver, deleteAfter = file) else file?.delete()
        cameraFile = null
        cameraUri = null
    }
    // On-canvas blur controls follow the open Blur panel.
    LaunchedEffect(panel, ids) { vm.setBlurTarget(if (panel == Panel.BLUR && ids.size == 1) ids.single() else null) }
    LaunchedEffect(panel, ids) { vm.setPinTargets(if (panel == Panel.PIN) ids else emptyList()) }
    LaunchedEffect(panel, ids) { vm.setArrowTarget(if (panel == Panel.ARROW && ids.size == 1) ids.single() else null) }
    // On-canvas gradient handles follow the open fill panel.
    LaunchedEffect(panel, ids) {
        vm.setGradientTarget(
            when {
                panel == Panel.BACKGROUND -> GradientTarget.Background
                panel == Panel.FILL && ids.size == 1 -> GradientTarget.ShapeFill(ids.single())
                panel == Panel.TEXT_COLOR && ids.size == 1 -> GradientTarget.TextFill(ids.single())
                panel == Panel.TEXT_BACKGROUND && ids.size == 1 -> GradientTarget.TextBox(ids.single())
                panel == Panel.TEXT_OUTLINE && ids.size == 1 -> GradientTarget.TextOutline(ids.single())
                panel == Panel.BORDER && ids.size == 1 -> GradientTarget.Border(ids.single())
                else -> null
            },
        )
    }
    // Close a panel that no longer fits the selection.
    if (panel !in panelsFor(kind)) panel = Panel.NONE
    if ((panel == Panel.TEXT_BOX_BORDER || panel == Panel.TEXT_BOX_SHADOW) && !selectedHasBox) panel = Panel.NONE
    fun toggle(p: Panel) = { on: Boolean -> panel = if (on) p else Panel.NONE }

    val playing by vm.playing.collectAsStateWithLifecycle()
    val animated by remember { derivedStateOf { projectState.value.timeline.durationMs > 0L } }
    // Playback clock: moves the playhead on by each display frame's time while playing.
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        var last = androidx.compose.runtime.withFrameNanos { it }
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                vm.advance((now - last) / 1_000_000L)
                last = now - (now - last) % 1_000_000L
            }
        }
    }

    // Tablets (and phones held sideways): the Lightroom-style layout, tools on the right.
    val wide = rememberWideEditor()
    val dock: @Composable () -> Unit = {
            // Lift the panels and toolbar above the keyboard (the app draws edge to edge). On a
            // tablet they sit in a column on the right: the open tool's panel, then the tool rail.
            DockContainer(wide) {
              // Panels and the toolbar show the design as it was when a canvas drag began and catch up
              // when the finger lifts, so nothing here is worked out again on every frame of a drag.
              val designColors by vm.suggestions.collectAsStateWithLifecycle()
              // Smart suggestions first: fitted to the open tool (text, box, outline, shadow, fill,
              // background) and to what the selection sits on, from the colors of its slide.
              val purpose = colorPurposeFor(panel)
              val smart by remember(panel, ids) {
                  derivedStateOf { if (panel == Panel.NONE) emptyList() else vm.smartColors(panelProject.value, ids, purpose) }
              }
              val suggestions = remember(smart, designColors) { (smart + designColors).distinct() }
              CompositionLocalProvider(
                  LocalToolLabels provides true,
                  com.insula.gramtools.core.ui.LocalToolsInUse provides toolsInUse,
                  LocalPanelHeight provides panelHeight,
                  LocalWideEditor provides wide,
                  com.insula.gramtools.core.ui.LocalBrandSwatches provides brandSwatches,
                  com.insula.gramtools.core.ui.LocalColorSuggestions provides suggestions,
              ) {
                // Own update scope: a slider drag redraws only the open panel, not the whole toolbar.
                PanelHost {
                    val editingId = vm.editingText.collectAsStateWithLifecycle().value
                    if (editingId != null) {
                        TextEditPanel(panelProject.value, editingId, vm::typeText, vm::finishTextEdit)
                    } else AnimatedContent(
                        targetState = panel,
                        // Opening a tool slides its panel up; switching tools crossfades; height changes glide.
                        transitionSpec = {
                            (fadeIn(tween(200)) + slideInVertically(tween(240)) { it / 5 }) togetherWith
                                fadeOut(tween(120)) using SizeTransform(clip = false) { _, _ -> tween(240) }
                        },
                        label = "panel",
                    ) { target -> when (target) {
                        Panel.TEXT_FONT -> panelProject.value.findNode(ids.first()).let { n ->
                            if (n is com.insula.gramtools.core.model.TextNode) FontBrowserPanel(
                                fonts = fonts, imported = importedFonts, settings = settings, current = n.style.font, sample = n.text,
                                brandFonts = kit?.let {
                                    listOf(
                                        "Heading" to it.headingFont.copy(role = com.insula.gramtools.core.model.FontRole.HEADING),
                                        "Body" to it.bodyFont.copy(role = com.insula.gramtools.core.model.FontRole.BODY),
                                    )
                                }.orEmpty(),
                                onPick = { ref -> store.dispatch("Font", com.insula.gramtools.core.editing.TextEdits.setStyle(ids, vm.measure) { it.copy(font = ref) }) },
                                onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
                            )
                        }
                        Panel.TEXT_STYLES -> {
                          val p = panelProject.value
                          val styleContext = remember(p.layers, p.background, p.slides, ids) { ids.firstOrNull()?.let { vm.styleContext(p, it) } }
                          TextStylesPanel(
                            panelProject.value, ids, store, vm.measure, fonts, { vm.typefaces?.typeface(it) }, settings,
                            brandStyles = kit?.let { brandTextStyles(it) }.orEmpty(),
                            fit = { style ->
                                // Styles fit where they land: readable on what's behind, boxes that stand out.
                                styleContext?.let { (behind, theme) -> com.insula.gramtools.core.editing.StyleFit.fit(style, behind, theme) } ?: style
                            },
                            backdrop = styleContext?.first?.argb,
                            onAnimated = { m ->
                                val start = ids.firstOrNull()?.let { store.project.value.findNode(it) }?.animation?.startMs ?: 0L
                                vm.playRange(start, start + m.delayMs + m.durationMs + 500L)
                            },
                            onEditTextColor = { panel = Panel.TEXT_COLOR },
                            onEditBox = { panel = Panel.TEXT_BACKGROUND },
                            onEditOutline = { panel = Panel.TEXT_OUTLINE },
                            onEditFont = { panel = Panel.TEXT_FONT },
                        )
                        }
                        Panel.TEXT_MARKER -> if (ids.size == 1) HighlightPanel(panelProject.value, ids.single(), store)
                        Panel.TEXT_FORMAT -> if (ids.size == 1) FormatPanel(panelProject.value, ids.single(), store)
                        Panel.TEXT_SIZE -> TextSizePanel(panelProject.value, ids, store, vm.measure)
                        Panel.TEXT_COLOR -> TextColorPanel(panelProject.value, ids, store, vm.measure)
                        Panel.TEXT_ALIGN -> TextAlignPanel(panelProject.value, ids, store, vm.measure)
                        Panel.TEXT_SPACING -> TextSpacingPanel(panelProject.value, ids, store, vm.measure)
                        Panel.TEXT_OUTLINE -> TextOutlinePanel(panelProject.value, ids, store, vm.measure)
                        Panel.TEXT_SHADOW -> TextShadowPanel(panelProject.value, ids, store, vm.measure)
                        Panel.TEXT_BACKGROUND -> TextBackgroundPanel(panelProject.value, ids, store, vm.measure)
                        Panel.TEXT_CURVE -> TextCurvePanel(panelProject.value, ids, store, vm.measure)
                        Panel.ADD -> AddPanel(
                            onAdd = { vm.addShape(it); panel = Panel.NONE },
                            onGallery = { panel = Panel.NONE; pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            onCamera = {
                                panel = Panel.NONE
                                val (file, uri) = vm.newCameraTarget(context)
                                cameraFile = file.path
                                cameraUri = uri.toString()
                                runCatching { takePhoto.launch(uri) }.onFailure { scope.launch { snackbar.showSnackbar("No camera app found. Add a photo from your gallery instead.") } }
                            },
                            onLogo = if (kit?.logos.isNullOrEmpty()) null else ({ panel = Panel.NONE; pickLogo = true }),
                            onPhotoSpot = { panel = Panel.NONE; vm.addPhotoSpot() },
                            onVideo = { panel = Panel.NONE; pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                            onVideoSpot = { panel = Panel.NONE; vm.addVideoSpot() },
                            onCollage = { panel = Panel.NONE; vm.requestCollageFill(EditorViewModel.CollagePick.NEW) },
                            onCollageLayout = { panel = Panel.COLLAGE_ADD },
                            onCollageAcross = if (slideCount > 1 || panelProject.value.kind == com.insula.gramtools.core.model.ProjectKind.CAROUSEL) ({
                                panel = Panel.NONE
                                vm.requestCollageFill(EditorViewModel.CollagePick.ACROSS_SLIDES)
                            }) else null,
                                onText = { panel = Panel.NONE; vm.addText() },
                        )
                        Panel.BACKGROUND -> BackgroundPanel(panelProject.value, store, slide = backgroundSlide, onTarget = { backgroundSlide = it }) {
                            pickBackground.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                        Panel.GUIDES -> GuidesPanel(guides, snapping, vm::setGuides, vm::setSnapping)
                        Panel.FILL -> FillPanel(panelProject.value, ids, store)
                        Panel.CORNER -> CornerPanel(panelProject.value, ids, store)
                        Panel.ARROW -> ArrowPanel(panelProject.value, ids, store, vm)
                        Panel.COLLAGE_ADD -> CollageLayoutPanel(null) { layout -> panel = Panel.NONE; vm.addCollage(layout) }
                        Panel.COLLAGE_LAYOUT -> {
                            val p = panelProject.value
                            val collage = vm.selectedCollage()?.let { p.findNode(it) } as? com.insula.gramtools.core.model.CollageNode
                            // Layouts ranked for the photos in this collage (seamless ones too when it spans slides).
                            val suggested = remember(collage?.cells, collage?.size, p.assets) {
                                collage?.let { c ->
                                    val photos = com.insula.gramtools.core.editing.SmartCollage.photosIn(p, c)
                                    if (photos.size < 2) emptyList()
                                    else com.insula.gramtools.core.editing.SmartCollage.rank(
                                        photos, c.size, com.insula.gramtools.core.editing.SeamlessLayouts.forSize(c.size, p.slideSize.width.toFloat()),
                                    ).take(6)
                                }.orEmpty()
                            }
                            CollageLayoutPanel(collage?.layout, suggested) { vm.setCollageLayout(it) }
                        }
                        Panel.COLLAGE_SPACING -> vm.selectedCollage()?.let { id ->
                            val p = panelProject.value
                            val theme = remember(p.layers, p.background, id) { vm.slideTheme(p, com.insula.gramtools.core.editing.SlideEdits.slideOf(p, id)) }
                            CollageStylePanel(p, id, store, theme)
                        }
                        Panel.LOOKS -> LooksPanel(
                            panelProject.value, ids, store, savedLooks,
                            theme = ids.firstOrNull()?.let { id -> remember(panelProject.value.layers, id) { vm.slideTheme(panelProject.value, com.insula.gramtools.core.editing.SlideEdits.slideOf(panelProject.value, id)) } }.orEmpty(),
                            onSave = { look -> scope.launch { val ok = settings.saveLook(look); snackbar.showSnackbar(if (ok) "Saved \u201c${look.name}\u201d" else "Couldn't save the look. Check the phone has free space and try again.") } },
                            onDelete = { id -> scope.launch { settings.deleteLook(id) } },
                        )
                        Panel.OPACITY -> OpacityPanel(panelProject.value, ids, store)
                        Panel.ANIMATE -> AnimatePanel(panelProject.value, ids, store, vm)
                        Panel.MUSIC -> MusicPanel(panelProject.value, store, vm, onPick = { pickMusic.launch("audio/*") })
                        Panel.VOICE -> VoicePanel(panelProject.value, store, vm, onRecord = {
                            if (context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) vm.startRecording(context)
                            else askMicrophone.launch(android.Manifest.permission.RECORD_AUDIO)
                        })
                        Panel.SUBTITLES -> SubtitlePanel(panelProject.value, store, vm)
                        Panel.TRANSITION -> TransitionPanel(panelProject.value, ids, store, vm)
                        Panel.CLIP -> ClipPanel(panelProject.value, ids, store, vm, onReplace = {
                            pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        })
                        Panel.TRIM -> TrimPanel(panelProject.value, ids, store, vm)
                        Panel.LENGTH -> LengthPanel(panelProject.value, ids, store)
                        Panel.CELL_PHOTO -> if (ids.size == 1) CellPhotoPanel(panelProject.value, ids.single(), store, vm::resetCellPhoto)
                        // The Timeline is its own view now (top bar), not a panel.
                        Panel.TIMELINE -> Unit
                        Panel.ARRANGE -> ArrangePanel(vm::arrangeSelection)
                        Panel.PIN -> PinPanel(panelProject.value, ids, store)
                        Panel.ALIGN -> AlignPanel(ids.size, vm::alignSelection, vm::distributeSelection)
                        Panel.FRAME -> if (ids.size == 1) FramePanel(panelProject.value, ids.single(), store)
                        Panel.PHOTO_BACKGROUND -> PhotoBackgroundPanel(panelProject.value, ids, store, vm::setPhotoBackground)
                        Panel.SIZE -> if (ids.size == 1) SizePanel(panelProject.value, ids.single(), store, vm.measure)
                        Panel.ROTATE -> if (ids.size == 1) RotatePanel(panelProject.value, ids.single(), store)
                        Panel.MASK -> MaskPanel(panelProject.value, ids, store)
                        Panel.FLIP -> FlipPanel(ids, store)
                        Panel.BLUR -> BlurPanel(panelProject.value, ids, store)
                        Panel.ADJUST -> AdjustPanel(panelProject.value, ids, store)
                        Panel.BORDER -> BorderPanel(panelProject.value, ids, store)
                        Panel.SHADOW -> ShadowPanel(panelProject.value, ids, store)
                        Panel.TEXT_BOX_BORDER -> BorderPanel(panelProject.value, ids, store, box = true)
                        Panel.TEXT_BOX_SHADOW -> ShadowPanel(panelProject.value, ids, store, box = true)
                        Panel.NONE -> Unit
                    } }
                }
                // The photo being cropped no longer exists (e.g. removed from Layers): leave crop mode.
                cropTarget?.let { id ->
                    if (panelProject.value.findNode(id) == null) LaunchedEffect(id) { vm.finishCrop(false) }
                }
                if (cropTarget != null) {
                    CropPanel(
                        node = panelProject.value.findNode(cropTarget!!) as? com.insula.gramtools.core.model.ImageNode,
                        onTrim = vm::cropTrim,
                        onAspect = vm::cropAspect,
                        onCancel = { vm.finishCrop(false) },
                        onDone = { vm.finishCrop(true) },
                    )
                } else if (timelineMode) TimelineActions(
                    panelProject.value, ids, store, vm, ripple, musicPicked, { musicPicked = it },
                    panel, { panel = it }, onTotal = { totalOpen = true }, onCanvas = { timelineMode = false; musicPicked = false },
                ) else EditorBottomBar {
                    SideEffect { PerfProbe.count("Toolbar contents rebuild") }
                    AnimatedContent(
                        targetState = kind,
                        // A new selection brings its own tools: they rise in as the old ones fade.
                        transitionSpec = {
                            (fadeIn(com.insula.gramtools.core.ui.Motion.medium()) + slideInVertically(com.insula.gramtools.core.ui.Motion.medium()) { it / 3 }) togetherWith
                                fadeOut(com.insula.gramtools.core.ui.Motion.quick()) using SizeTransform(clip = false) { _, _ -> com.insula.gramtools.core.ui.Motion.medium() }
                        },
                        label = "toolbar",
                    ) { shownKind -> ToolStrip { when (shownKind) {
                        SelectionKind.NONE -> {
                            // Adds anything: photos, video, collages, text and shapes (the panel groups them).
                            GtToggleButton(UiR.drawable.gt_add, "Add", panel == Panel.ADD, onCheckedChange = toggle(Panel.ADD))
                            GtToggleButton(UiR.drawable.gt_wallpaper, "Background", panel == Panel.BACKGROUND, onCheckedChange = toggle(Panel.BACKGROUND))
                            if (canPaste) GtIconButton(UiR.drawable.gt_content_paste, "Paste", vm::paste)
                            GtToggleButton(UiR.drawable.gt_animation, "Animate", panel == Panel.ANIMATE, onCheckedChange = toggle(Panel.ANIMATE))
                            GtToggleButton(UiR.drawable.gt_music_note, "Music", panel == Panel.MUSIC, onCheckedChange = toggle(Panel.MUSIC))
                            GtToggleButton(UiR.drawable.gt_mic, "Voice", panel == Panel.VOICE, onCheckedChange = toggle(Panel.VOICE))
                            if (com.insula.gramtools.core.editing.SubtitleEdits.fits(panelProject.value)) GtToggleButton(UiR.drawable.gt_subtitles, "Subtitles", panel == Panel.SUBTITLES, onCheckedChange = toggle(Panel.SUBTITLES))
                            GtToggleButton(UiR.drawable.gt_grid_on, "Grid and guides", panel == Panel.GUIDES, onCheckedChange = toggle(Panel.GUIDES))
                            GtToggleButton(
                                if (multiSelect) UiR.drawable.gt_check_box else UiR.drawable.gt_check_box_outline_blank,
                                "Select multiple", multiSelect, onCheckedChange = vm::setMultiSelect,
                            )
                            GtIconButton(UiR.drawable.gt_fit_screen, "Fit to screen", vm::fit)
                            androidx.compose.material3.OutlinedButton(onClick = vm::actualSize) {
                                ZoomLabel(viewportState)
                            }
                        }
                        else -> {
                            // Labeled groups of related tools. Their order, and the order of the tools in
                            // each, follow Settings → Toolbar order (most used first by default).
                            GtIconButton(UiR.drawable.gt_deselect, "Deselect", { store.setSelection(emptySet()) })
                            ToolDivider()
                            val groups = buildList {
                                val isImage = kind == SelectionKind.IMAGE
                                val isShape = kind == SelectionKind.SHAPE || kind == SelectionKind.SHAPES
                                if (isImage && selectedIsVideo) {
                                    // Clip: everything about the clip's time, like a simple video editor.
                                    val run = clipRun
                                    add(ToolGroupSpec("clip", "Clip", listOfNotNull(
                                        ToolSpec("clip_length") { GtToggleButton(UiR.drawable.gt_timer, "Length", panel == Panel.LENGTH, onCheckedChange = toggle(Panel.LENGTH)) },
                                        ToolSpec("clip_trim") { GtToggleButton(UiR.drawable.gt_trim, "Trim", panel == Panel.TRIM, onCheckedChange = toggle(Panel.TRIM)) },
                                        if (!inCell) ToolSpec("clip_cut") { GtIconButton(UiR.drawable.gt_content_cut, "Cut at playhead", vm::splitClip) } else null,
                                        if (run != null) ToolSpec("clip_add_after") {
                                            GtIconButton(UiR.drawable.gt_add_after, "Add clips after", {
                                                vm.requestAddAfter()
                                                pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                            })
                                        } else null,
                                        ToolSpec("clip_edit") { GtToggleButton(UiR.drawable.gt_movie, "Speed & sound", panel == Panel.CLIP, onCheckedChange = toggle(Panel.CLIP)) },
                                        if (run != null && run.second > 1) ToolSpec("clip_earlier") { GtIconButton(UiR.drawable.gt_chevron_left, "Move clip earlier", { vm.moveClip(-1) }, enabled = run.first > 0) } else null,
                                        if (run != null && run.second > 1) ToolSpec("clip_later") { GtIconButton(UiR.drawable.gt_chevron_right, "Move clip later", { vm.moveClip(1) }, enabled = run.first < run.second - 1) } else null,
                                        if (run != null) ToolSpec("clip_delete") { GtIconButton(UiR.drawable.gt_delete, "Delete clip (closes the gap)", vm::deleteClip) } else null,
                                        ToolSpec("clip_cover") { GtIconButton(UiR.drawable.gt_bookmark_add, "Use as cover", vm::setCover) },
                                    )))
                                }
                                if (kind == SelectionKind.COLLAGE || inCell) {
                                    add(ToolGroupSpec("collage", "Collage", listOfNotNull(
                                        ToolSpec("collage_layout") { GtToggleButton(UiR.drawable.gt_collage, "Layout", panel == Panel.COLLAGE_LAYOUT, onCheckedChange = toggle(Panel.COLLAGE_LAYOUT)) },
                                        ToolSpec("collage_fill") { GtIconButton(UiR.drawable.gt_add_photo_alternate, "Add photos or videos", { vm.requestCollageFill() }) },
                                        ToolSpec("collage_shuffle") { GtIconButton(UiR.drawable.gt_shuffle, "Shuffle layout", vm::shuffleCollage) },
                                        ToolSpec("collage_arrange") { GtIconButton(UiR.drawable.gt_auto_awesome, "Best fit", vm::arrangeCollage) },
                                        ToolSpec("collage_spacing") { GtToggleButton(UiR.drawable.gt_style, "Style", panel == Panel.COLLAGE_SPACING, onCheckedChange = toggle(Panel.COLLAGE_SPACING)) },
                                        if (inCell) ToolSpec("collage_swap") { GtIconButton(UiR.drawable.gt_swap_vert, "Swap with\u2026", vm::startSwap) } else null,
                                        if (inCell) ToolSpec("collage_reset") { GtIconButton(UiR.drawable.gt_center_focus_strong, "Reset in its cell", vm::resetCellPhoto) } else null,
                                        if (inCell) ToolSpec("collage_remove") { GtIconButton(UiR.drawable.gt_delete, "Remove from the cell", vm::deleteSelection) } else null,
                                        if (inCell) ToolSpec("collage_select") { GtIconButton(UiR.drawable.gt_collage, "Whole collage", vm::selectCollage) } else null,
                                        if (kind == SelectionKind.COLLAGE) ToolSpec("collage_ungroup") { GtIconButton(UiR.drawable.gt_ad_group_off, "Ungroup into photos", vm::ungroupCollage) } else null,
                                    )))
                                }
                                if (isImage) {
                                    // Edit: what the picture is and which part of it shows.
                                    add(ToolGroupSpec("edit", "Edit", listOfNotNull(
                                        ToolSpec("replace") {
                                            GtIconButton(UiR.drawable.gt_find_replace, if (selectedIsVideo) "Replace clip" else "Replace", {
                                                if (selectedIsVideo) pickVideos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                                                else replacePhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                            })
                                        },
                                        if (ids.size == 1 && !selectedIsVideo) ToolSpec("cutout") { GtIconButton(UiR.drawable.gt_cutout, "Remove background", { panel = Panel.NONE; vm.beginCutout(context) }) } else null,
                                        if (selectedIsCut) ToolSpec("cutout_back") { GtIconButton(UiR.drawable.gt_undo, "Put background back", vm::putBackgroundBack) } else null,
                                        // In a collage the frame comes from the layout: the photo is moved, zoomed or reset in it.
                                        ToolSpec("crop") {
                                            if (inCell) GtToggleButton(UiR.drawable.gt_crop, "Photo in frame", panel == Panel.CELL_PHOTO, onCheckedChange = toggle(Panel.CELL_PHOTO))
                                            else GtIconButton(UiR.drawable.gt_crop, "Crop", { panel = Panel.NONE; vm.beginCrop(ids.single()) })
                                        },
                                        ToolSpec("flip") { GtToggleButton(UiR.drawable.gt_flip, "Flip", panel == Panel.FLIP, onCheckedChange = toggle(Panel.FLIP)) },
                                        ToolSpec("mask") { GtToggleButton(UiR.drawable.gt_hexagon, "Mask", panel == Panel.MASK, onCheckedChange = toggle(Panel.MASK)) },
                                    )))
                                }
                                if (kind == SelectionKind.TEXT) {
                                    add(ToolGroupSpec("text", "Text", listOfNotNull(
                                        // Typing goes into one text at a time.
                                        if (ids.size == 1) ToolSpec("edit") { GtIconButton(UiR.drawable.gt_edit, "Edit text", { vm.startTextEdit(ids.first()) }) } else null,
                                        ToolSpec("styles") { GtToggleButton(UiR.drawable.gt_style, "Styles", panel == Panel.TEXT_STYLES, onCheckedChange = toggle(Panel.TEXT_STYLES)) },
                                        ToolSpec("font") { GtToggleButton(UiR.drawable.gt_font_download, "Font", panel == Panel.TEXT_FONT, onCheckedChange = toggle(Panel.TEXT_FONT)) },
                                        ToolSpec("size") { GtToggleButton(UiR.drawable.gt_format_size, "Text size", panel == Panel.TEXT_SIZE, onCheckedChange = toggle(Panel.TEXT_SIZE)) },
                                        ToolSpec("format") { GtToggleButton(UiR.drawable.gt_format_bold, "Format", panel == Panel.TEXT_FORMAT, onCheckedChange = toggle(Panel.TEXT_FORMAT)) },
                                    )))
                                    add(ToolGroupSpec("text_color", "Text color", listOf(
                                        ToolSpec("color") { GtToggleButton(UiR.drawable.gt_format_color_text, "Color", panel == Panel.TEXT_COLOR, onCheckedChange = toggle(Panel.TEXT_COLOR)) },
                                        ToolSpec("highlight") { GtToggleButton(UiR.drawable.gt_ink_highlighter, "Highlight", panel == Panel.TEXT_MARKER, onCheckedChange = toggle(Panel.TEXT_MARKER)) },
                                        ToolSpec("outline") { GtToggleButton(UiR.drawable.gt_border_color, "Outline", panel == Panel.TEXT_OUTLINE, onCheckedChange = toggle(Panel.TEXT_OUTLINE)) },
                                        ToolSpec("shadow") { GtToggleButton(UiR.drawable.gt_shadow, "Shadow", panel == Panel.TEXT_SHADOW, onCheckedChange = toggle(Panel.TEXT_SHADOW)) },
                                    )))
                                    add(ToolGroupSpec("paragraph", "Paragraph", listOf(
                                        ToolSpec("align") { GtToggleButton(UiR.drawable.gt_format_align_center, "Text align", panel == Panel.TEXT_ALIGN, onCheckedChange = toggle(Panel.TEXT_ALIGN)) },
                                        ToolSpec("spacing") { GtToggleButton(UiR.drawable.gt_format_line_spacing, "Spacing", panel == Panel.TEXT_SPACING, onCheckedChange = toggle(Panel.TEXT_SPACING)) },
                                        ToolSpec("curve") { GtToggleButton(UiR.drawable.gt_line_curve, "Curve", panel == Panel.TEXT_CURVE, onCheckedChange = toggle(Panel.TEXT_CURVE)) },
                                    )))
                                    // The box behind the text: its own fill, size, shape, border and shadow.
                                    add(ToolGroupSpec("box", "Box", listOfNotNull(
                                        ToolSpec("fill") { GtToggleButton(UiR.drawable.gt_format_color_fill, if (selectedHasBox) "Fill & size" else "Add box", panel == Panel.TEXT_BACKGROUND, onCheckedChange = toggle(Panel.TEXT_BACKGROUND)) },
                                        if (selectedHasBox) ToolSpec("border") { GtToggleButton(UiR.drawable.gt_border_style, "Box border", panel == Panel.TEXT_BOX_BORDER, onCheckedChange = toggle(Panel.TEXT_BOX_BORDER)) } else null,
                                        if (selectedHasBox) ToolSpec("shadow") { GtToggleButton(UiR.drawable.gt_shadow, "Box shadow", panel == Panel.TEXT_BOX_SHADOW, onCheckedChange = toggle(Panel.TEXT_BOX_SHADOW)) } else null,
                                    )))
                                }
                                if (isShape) {
                                    add(ToolGroupSpec("shape", if (selectedIsArrow) "Arrow" else "Shape", listOfNotNull(
                                        if (kind == SelectionKind.SHAPE && selectedIsArrow) ToolSpec("arrow") { GtToggleButton(UiR.drawable.gt_arrow_right_alt, "Arrow", panel == Panel.ARROW, onCheckedChange = toggle(Panel.ARROW)) } else null,
                                        // Becomes a text box that keeps the shape's look; its box tools open right away.
                                        if (kind == SelectionKind.SHAPE && !selectedIsArrow) ToolSpec("to_text") { GtIconButton(UiR.drawable.gt_title, "To text box", { vm.shapeToText(); panel = Panel.TEXT_BACKGROUND }) } else null,
                                    )))
                                }
                                if (isImage) {
                                    // Color: the picture's own colors and focus.
                                    add(ToolGroupSpec("color", "Color", listOf(
                                        ToolSpec("adjust") { GtToggleButton(UiR.drawable.gt_tune, "Adjust", panel == Panel.ADJUST, onCheckedChange = toggle(Panel.ADJUST)) },
                                        ToolSpec("blur") { GtToggleButton(UiR.drawable.gt_blur_circular, "Blur", panel == Panel.BLUR, onCheckedChange = toggle(Panel.BLUR)) },
                                    )))
                                }
                                // Style: how the layer looks from outside (fill, saved looks, border, corners, shadow, see-through).
                                val looksFit = (isShape || isImage) && !selectedIsArrow
                                add(ToolGroupSpec("style", "Style", listOfNotNull(
                                    if (isShape) ToolSpec("fill") { GtToggleButton(UiR.drawable.gt_format_color_fill, if (selectedIsArrow) "Color" else "Fill", panel == Panel.FILL, onCheckedChange = toggle(Panel.FILL)) } else null,
                                    if (looksFit) ToolSpec("looks") { GtToggleButton(UiR.drawable.gt_auto_awesome, "Looks", panel == Panel.LOOKS, onCheckedChange = toggle(Panel.LOOKS)) } else null,
                                    if (looksFit) ToolSpec("border") { GtToggleButton(UiR.drawable.gt_border_style, "Border", panel == Panel.BORDER, onCheckedChange = toggle(Panel.BORDER)) } else null,
                                    if (looksFit && hasRect) ToolSpec("corners") { GtToggleButton(UiR.drawable.gt_rounded_corner, "Corners", panel == Panel.CORNER, onCheckedChange = toggle(Panel.CORNER)) } else null,
                                    if (looksFit) ToolSpec("shadow") { GtToggleButton(UiR.drawable.gt_shadow, "Shadow", panel == Panel.SHADOW, onCheckedChange = toggle(Panel.SHADOW)) } else null,
                                    if (!inCell) ToolSpec("opacity") { GtToggleButton(UiR.drawable.gt_opacity, "Opacity", panel == Panel.OPACITY, onCheckedChange = toggle(Panel.OPACITY)) } else null,
                                )))
                                add(ToolGroupSpec("motion", "Motion", listOfNotNull(
                                    ToolSpec("animate") { GtToggleButton(UiR.drawable.gt_animation, "Animate", panel == Panel.ANIMATE, onCheckedChange = toggle(Panel.ANIMATE)) },
                                    // How it comes in over the photo or clip before it.
                                    if (follows) ToolSpec("transition") { GtToggleButton(UiR.drawable.gt_transition, "Transition", panel == Panel.TRANSITION, onCheckedChange = toggle(Panel.TRANSITION)) } else null,
                                    // How long it's on screen (clips have their own, in Clip).
                                    if (animated && ids.size == 1 && !selectedIsVideo) ToolSpec("length") {
                                        GtToggleButton(UiR.drawable.gt_timer, "Length", panel == Panel.LENGTH, onCheckedChange = toggle(Panel.LENGTH))
                                    } else null,
                                )))
                                // Arrange: where it sits, how big, which way up, against what, and in front of what.
                                add(ToolGroupSpec("arrange", "Arrange", listOfNotNull(
                                    if (ids.size == 1) ToolSpec("position") { GtToggleButton(UiR.drawable.gt_open_with, "Position", panel == Panel.FRAME, onCheckedChange = toggle(Panel.FRAME)) } else null,
                                    if (ids.size == 1) ToolSpec("size") { GtToggleButton(UiR.drawable.gt_aspect_ratio, "Size", panel == Panel.SIZE, onCheckedChange = toggle(Panel.SIZE)) } else null,
                                    if (ids.size == 1) ToolSpec("rotate") { GtToggleButton(UiR.drawable.gt_rotate_right, "Rotate", panel == Panel.ROTATE, onCheckedChange = toggle(Panel.ROTATE)) } else null,
                                    ToolSpec("align") { GtToggleButton(UiR.drawable.gt_align_horizontal_center, "Align", panel == Panel.ALIGN, onCheckedChange = toggle(Panel.ALIGN)) },
                                    ToolSpec("arrange") { GtToggleButton(UiR.drawable.gt_flip_to_front, "Layer order", panel == Panel.ARRANGE, onCheckedChange = toggle(Panel.ARRANGE)) },
                                    ToolSpec("pin") { GtToggleButton(UiR.drawable.gt_anchor, "Pin", panel == Panel.PIN, onCheckedChange = toggle(Panel.PIN)) },
                                )))
                                add(ToolGroupSpec("object", "Object", listOfNotNull(
                                    ToolSpec("duplicate") { GtIconButton(UiR.drawable.gt_content_copy, "Duplicate", vm::duplicateSelection) },
                                    ToolSpec("copy") { GtIconButton(UiR.drawable.gt_content_paste, "Copy (paste on any slide)", vm::copySelection) },
                                    ToolSpec("delete") { GtIconButton(UiR.drawable.gt_delete, "Delete", vm::deleteSelection) },
                                    if (ids.size >= 2) ToolSpec("group") { GtIconButton(UiR.drawable.gt_ad_group, "Group", vm::groupSelection) } else null,
                                    if (kind == SelectionKind.GROUP) ToolSpec("ungroup") { GtIconButton(UiR.drawable.gt_ad_group_off, "Ungroup", vm::ungroupSelection) } else null,
                                    ToolSpec("select_multiple") {
                                        GtToggleButton(
                                            if (multiSelect) UiR.drawable.gt_check_box else UiR.drawable.gt_check_box_outline_blank,
                                            "Select multiple", multiSelect, onCheckedChange = vm::setMultiSelect,
                                        )
                                    },
                                    if (slideCount > 1) ToolSpec("move_slide") { GtIconButton(UiR.drawable.gt_view_carousel, "Move to slide", { movingToSlide = true }) } else null,
                                )))
                                if (kind == SelectionKind.TEXT || isImage) {
                                    add(ToolGroupSpec("template", "Template", listOfNotNull(
                                        if (isImage) ToolSpec("use_background") {
                                            GtToggleButton(UiR.drawable.gt_wallpaper, "Use as background", panel == Panel.PHOTO_BACKGROUND, onCheckedChange = toggle(Panel.PHOTO_BACKGROUND))
                                        } else null,
                                        // Placeholder: shown faded/outlined; people replace it when the design is used as a template.
                                        ToolSpec("placeholder") {
                                            GtToggleButton(
                                                if (isImage) UiR.drawable.gt_add_photo_alternate else UiR.drawable.gt_edit_note,
                                                "Placeholder", selectedIsPlaceholder,
                                            ) { on ->
                                                if (isImage) {
                                                    store.dispatch("Placeholder", com.insula.gramtools.core.editing.ImageEdits.setPlaceholder(ids, on))
                                                    if (on) scope.launch {
                                                        snackbar.showSnackbar("Placeholder photo: marked with a dashed outline. When this design is used as a template, people tap it to put in their own photo.")
                                                    }
                                                } else {
                                                    store.dispatch("Placeholder", com.insula.gramtools.core.editing.TextEdits.setPlaceholder(ids, on))
                                                    if (on) scope.launch {
                                                        snackbar.showSnackbar("Placeholder text: shown faded with a dashed outline. When this design is used as a template, people type over it.")
                                                    }
                                                }
                                            }
                                        },
                                    )))
                                }
                            }
                            // In a collage cell, moving, sizing, arranging and copying belong to the whole collage.
                            val byId = (if (inCell) groups.filter { it.id in setOf("clip", "collage", "edit", "color", "style", "motion") } else groups).associateBy { it.id }
                            toolOrder.groupOrder().mapNotNull { byId[it] }.filter { it.tools.isNotEmpty() }.forEachIndexed { i, g ->
                                if (i > 0) ToolDivider()
                                ToolGroup(g.label, com.insula.gramtools.core.ui.Pop.pastel(i)) {
                                    toolOrder.toolOrder(g.id).mapNotNull { id -> g.tools.firstOrNull { it.id == id } }.forEach { t ->
                                        androidx.compose.runtime.key(g.id, t.id) { t.content() }
                                    }
                                }
                            }
                        }
                    } } }
                }
              }
            }
    }
    Scaffold(
        topBar = {
            EditorTopBar(
                title = title,
                onBack = onBack,
                actions = {
                    // The Timeline view, for any design (a still one gets a length there).
                    GtToggleButton(UiR.drawable.gt_timeline, "Timeline", timelineMode, onCheckedChange = { on ->
                        vm.endModes()
                        panel = Panel.NONE
                        musicPicked = false
                        timelineMode = on
                    })
                    if (exporter != null) {
                        // The one action that finishes a design: butter, raised like the option you picked.
                        com.insula.gramtools.core.ui.PopIconButton(
                            UiR.drawable.gt_ios_share, "Export",
                            { vm.pause(); vm.endModes(); exportMoment = vm.playhead.value; exporting = true },
                            modifier = Modifier.padding(horizontal = 4.dp).popShadow(RoundedCornerShape(14.dp)),
                            color = com.insula.gramtools.core.ui.Pop.Butter,
                        )
                    }
                    GtIconButton(UiR.drawable.gt_layers, "Layers", { vm.endModes(); showLayers = true })
                    GtIconButton(UiR.drawable.gt_undo, "Undo", vm::undo, enabled = canUndo || cropTarget != null)
                    GtIconButton(UiR.drawable.gt_redo, "Redo", vm::redo, enabled = canRedo)
                    // Whole-design actions, in a menu so the bar fits narrow phones. They finish typing or
                    // cropping first, so their edits stay separate steps.
                    Box {
                        var more by remember { mutableStateOf(false) }
                        GtIconButton(UiR.drawable.gt_more_vert, "More", { more = true })
                        androidx.compose.material3.DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                            // Swipe preview: saved first, so it shows the latest edits.
                            if (onPreview != null && (slideCount > 1 || animated)) {
                                DesignMenuItem("Preview", UiR.drawable.gt_visibility) { more = false; vm.pause(); vm.endModes(); vm.flushThen(onPreview) }
                            }
                            DesignMenuItem("Resize", UiR.drawable.gt_aspect_ratio) { more = false; vm.pause(); vm.endModes(); vm.prepareResize(); resizing = true }
                            if (templates != null) DesignMenuItem("Save as template", UiR.drawable.gt_bookmark_add) { more = false; vm.endModes(); savingTemplate = true }
                            if (kit != null) DesignMenuItem("Apply brand", UiR.drawable.gt_palette) { more = false; vm.endModes(); confirmBrand = true }
                        }
                    }
                },
            )
        },
        // Phones: panels and the toolbar at the bottom. Tablets: beside the canvas (see the content).
        bottomBar = { if (!wide) dock() },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) { padding ->
        SideEffect { PerfProbe.count("Canvas area rebuild") }
        val textMeasurer = rememberTextMeasurer()
        val rulerLabel = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 9.sp)
        val tick = MaterialTheme.colorScheme.onSurfaceVariant
        val rulerBg = MaterialTheme.colorScheme.surface
        Row(Modifier.fillMaxSize().padding(padding)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (guides.rulers) {
                Row(Modifier.fillMaxWidth().height(RulerSize)) {
                    Box(Modifier.size(RulerSize).background(rulerBg))
                    Ruler(true, viewportState, textMeasurer, rulerLabel, tick, rulerBg, Modifier.weight(1f).fillMaxHeight())
                }
            }
            Row(Modifier.fillMaxWidth().weight(1f)) {
                if (guides.rulers) Ruler(false, viewportState, textMeasurer, rulerLabel, tick, rulerBg, Modifier.width(RulerSize).fillMaxHeight())
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    EditorCanvas(
                        projectState, viewportState, selection, guides, vm, store, { menuAt = it }, fingerTapsState,
                        // TalkBack can't pick shapes inside the drawing: Layers lists every layer by name.
                        Modifier.fillMaxSize().semantics { contentDescription = "Design canvas. To choose a layer with TalkBack, open Layers in the top bar." },
                    )
                    EditorWorkBanner(vm, Modifier.align(Alignment.TopCenter).padding(12.dp))
                    menuAt?.let { at ->
                        Box(Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }) {
                            ObjectMenu(
                                onDismiss = { menuAt = null },
                                onDuplicate = vm::duplicateSelection,
                                onDelete = vm::deleteSelection,
                                onLock = vm::lockSelection,
                                onHide = vm::hideSelection,
                                onArrange = vm::arrangeSelection,
                                onCopy = vm::copySelection,
                                onPaste = if (canPaste) vm::paste else null,
                                onMoveToSlide = if (slideCount > 1) ({ movingToSlide = true }) else null,
                            )
                        }
                    }
                    run {
                        SlideNavigator(
                            slideCount = slideCount,
                            viewport = viewportState,
                            vm = vm,
                            hasSelection = selection.isNotEmpty(),
                            stripShown = showStrip,
                            onToggleStrip = if (slideCount > 1 || projectState.value.kind == com.insula.gramtools.core.model.ProjectKind.CAROUSEL) ({ showStrip = !showStrip }) else null,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                        )
                    }
                    // Play the design's animation on the canvas (any touch stops it), where a thumb reaches:
                    // over the canvas's corner, clear of the slide buttons. The Timeline has its own, under its tracks.
                    if (animated && !timelineMode) com.insula.gramtools.core.ui.PlayButton(
                        playing, vm::togglePlay,
                        Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = if (slideCount > 1) 72.dp else 14.dp),
                    )
                    if (movingToSlide) {
                        val from = remember { vm.currentSlide() }
                        AlertDialog(
                            onDismissRequest = { movingToSlide = false },
                            title = { Text("Move to slide") },
                            text = {
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    (0 until slideCount).forEach { i ->
                                        androidx.compose.material3.FilterChip(
                                            selected = i == from, enabled = i != from,
                                            onClick = { movingToSlide = false; vm.moveSelectionToSlide(i) },
                                            label = { Text("${i + 1}") },
                                        )
                                    }
                                }
                            },
                            confirmButton = {},
                            dismissButton = { TextButton(onClick = { movingToSlide = false }) { Text("Cancel") } },
                        )
                    }
                    pickTemplateAt?.let { at ->
                        val brand = kit?.let { k ->
                            com.insula.gramtools.core.editing.Brand(
                                colors = com.insula.gramtools.core.model.ColorRole.entries.mapNotNull { r -> k.roleColor(r)?.let { r to it } }.toMap(),
                                heading = k.headingFont, body = k.bodyFont,
                            )
                        }
                        // A slide from a template takes this design's own palette when it has one (so it
                        // matches the slides around it), else the Brand Kit if one is on, else its own colors.
                        val designPalette = projectState.value.palette
                        fun branded(p: com.insula.gramtools.core.model.Project) = when {
                            designPalette.size >= 3 -> com.insula.gramtools.core.editing.BrandEdits.applyColors(designPalette).apply(p)
                            brand != null -> com.insula.gramtools.core.editing.BrandEdits.apply(brand).apply(p)
                            else -> p
                        }
                        val choices = remember(templates, brand, designPalette) {
                            val store = templates
                            val saved = store?.list().orEmpty().map { t ->
                                TemplateChoice(t.id, t.name, t.slideCount) { store?.load(t.id)?.let { branded(it) to store.assetsDir(t.id) } }
                            }
                            saved + com.insula.gramtools.core.editing.BuiltInTemplates.all.map { t ->
                                TemplateChoice(t.id, t.name, t.slideCount) { branded(t.build()) to null }
                            }
                        }
                        val previewRenderer = remember { com.insula.gramtools.core.render.DocumentRenderer().apply { this.fonts = vm.typefaces } }
                        TemplateSlidePicker(
                            choices = choices,
                            draw = { design, i ->
                                runCatching {
                                    val r = design.slideRect(i)
                                    val k = 240f / r.height
                                    androidx.core.graphics.createBitmap((r.width * k).toInt().coerceAtLeast(1), 240).also { bmp ->
                                        val c = android.graphics.Canvas(bmp)
                                        c.scale(k, k)
                                        synchronized(previewRenderer) { previewRenderer.render(c, design, r, pixelScale = k) }
                                    }
                                }.getOrNull()
                            },
                            onPick = { design, slide, assetsDir -> pickTemplateAt = null; vm.addSlideFrom(design, slide, at, assetsDir) },
                            onDismiss = { pickTemplateAt = null },
                        )
                    }
                    if (savingTemplate && templates != null) {
                        var name by remember { mutableStateOf(projectState.value.name) }
                        var category by remember { mutableStateOf(com.insula.gramtools.core.storage.TemplateCategories.first { it != "Animated" && it != "Reel" }) }
                        AlertDialog(
                            onDismissRequest = { savingTemplate = false },
                            title = { Text("Save as template") },
                            text = {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    androidx.compose.material3.OutlinedTextField(name, { name = it.take(40) }, label = { Text("Name") }, singleLine = true)
                                    Text("Category", style = MaterialTheme.typography.labelMedium)
                                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        com.insula.gramtools.core.storage.TemplateCategories.forEach { c ->
                                            androidx.compose.material3.FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) })
                                        }
                                    }
                                    Text(
                                        "Tip: mark photos and words to replace as placeholders first (Placeholder and Sample text switches).",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            confirmButton = {
                                TextButton(enabled = name.isNotBlank(), onClick = {
                                    savingTemplate = false
                                    vm.saveAsTemplate(templates, name.trim(), category)
                                }) { Text("Save") }
                            },
                            dismissButton = { TextButton(onClick = { savingTemplate = false }) { Text("Cancel") } },
                        )
                    }
                    if (confirmBrand && kit != null) {
                        AlertDialog(
                            onDismissRequest = { confirmBrand = false },
                            title = { Text("Apply \u201c${kit.name}\u201d?") },
                            text = { Text("Brand colors replace the colors picked from a brand or set by a template, and heading and body fonts switch to the kit's pairing. Photos and other colors stay as they are. You can undo this.") },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmBrand = false
                                    val brand = com.insula.gramtools.core.editing.Brand(
                                        colors = com.insula.gramtools.core.model.ColorRole.entries.mapNotNull { r -> kit.roleColor(r)?.let { r to it } }.toMap(),
                                        heading = kit.headingFont,
                                        body = kit.bodyFont,
                                    )
                                    store.dispatch("Apply brand", com.insula.gramtools.core.editing.BrandEdits.apply(brand))
                                }) { Text("Apply") }
                            },
                            dismissButton = { TextButton(onClick = { confirmBrand = false }) { Text("Cancel") } },
                        )
                    }
                    if (pickLogo && kit != null) {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        AlertDialog(
                            onDismissRequest = { pickLogo = false },
                            title = { Text("Add a logo") },
                            text = {
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    kit.logos.forEach { logo ->
                                        val file = brandKits.logoFile(logo)
                                        val bmp = remember(logo.id) {
                                            runCatching {
                                                android.graphics.BitmapFactory.decodeFile(file.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = maxOf(1, logo.width / 256) })
                                            }.getOrNull()
                                        }
                                        Box(
                                            Modifier.size(84.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                                .clickable {
                                                    pickLogo = false
                                                    vm.importImages(listOf(android.net.Uri.fromFile(file)), context.contentResolver)
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), contentDescription = "Logo", Modifier.padding(8.dp)) }
                                        }
                                    }
                                }
                            },
                            confirmButton = { TextButton(onClick = { pickLogo = false }) { Text("Cancel") } },
                        )
                    }
                    if (showLayers) LayersSheet(projectState.value, selection, store, vm) { showLayers = false }
                    if (exporting && exporter != null) {
                        com.insula.gramtools.feature.export.ExportSheet(projectState.value, exporter, exportMoment, onCaption = vm::setCaption) { exporting = false }
                    }
                    // A picked song: choose the part that plays before it goes under the design.
                    val songPick by vm.songPick.collectAsStateWithLifecycle()
                    songPick?.let { pick ->
                        val file = remember(pick.song.fileName) { vm.assetFile(pick.song) }
                        val preview = remember(file) { com.insula.gramtools.core.media.SongPreview(context, file) }
                        DisposableEffect(preview) { onDispose { preview.release() } }
                        val peaks by androidx.compose.runtime.produceState<FloatArray?>(null, file) {
                            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.insula.gramtools.core.media.Waveforms.read(file) }
                        }
                        val songName by androidx.compose.runtime.produceState<String?>(null, file) {
                            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { com.insula.gramtools.core.media.songName(context, file, pick.picked) }
                        }
                        com.insula.gramtools.core.ui.SongPartSheet(
                            songMs = pick.song.durationMs.coerceAtLeast(1L), peaks = peaks, initial = pick.part,
                            designMs = projectState.value.timeline.durationMs,
                            onPlay = preview::play, onStop = preview::stop, position = preview::positionMs,
                            onUse = vm::useSongPart, onCancel = vm::cancelSongPart, songName = songName,
                        )
                    }
                    if (resizing) {
                        val previews by vm.resizePreviews.collectAsStateWithLifecycle()
                        ResizeSheet(
                            current = vm.currentFormat(),
                            slideCount = projectState.value.slides.size,
                            previews = previews,
                            onMakeCopies = { formats -> resizing = false; vm.makeResizedCopies(formats) },
                            onChange = { format -> resizing = false; vm.changeFormat(format) },
                            onDismiss = { resizing = false; vm.cancelResize() },
                        )
                    }
                    if (!hintSeen) {
                        FirstUseHint(Modifier.align(Alignment.TopCenter).padding(12.dp)) {
                            scope.launch { settings.markEditorHintSeen() }
                        }
                    } else if (inCell && cropTarget == null) {
                        // A collage photo: how to move it in its frame, and the way back to the whole collage.
                        Column(Modifier.align(Alignment.TopCenter).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            if (TIP_CELL !in tipsSeen) {
                                com.insula.gramtools.core.ui.TipCard(
                                    "Drag to move the photo in its frame \u00b7 pinch to zoom",
                                    onDismiss = { scope.launch { settings.markTipSeen(TIP_CELL) } },
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                            com.insula.gramtools.core.ui.PopChip("Whole collage", vm::selectCollage)
                        }
                    } else if (animated && TIP_ANIMATION !in tipsSeen) {
                        // The first animated design: where to watch it and where its timing lives.
                        com.insula.gramtools.core.ui.TipCard(
                            "Tap Play to watch it move \u00b7 Timeline sets when each layer comes and goes",
                            onDismiss = { scope.launch { settings.markTipSeen(TIP_ANIMATION) } },
                            modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
                        )
                    }
                }
            }
            // Carousel Studio: the slide strip (carousels only; folds away from the slide navigator).
            if (showStrip && (slideCount > 1 || projectState.value.kind == com.insula.gramtools.core.model.ProjectKind.CAROUSEL)) {
                val thumbs by vm.slideThumbs.collectAsStateWithLifecycle()
                val currentSlide by remember { derivedStateOf { vm.slideAtCenter(viewportState.value) } }
                val aspect by remember { derivedStateOf { projectState.value.slideSize.let { it.width.toFloat() / it.height } } }
                SlideStrip(
                    thumbs = thumbs,
                    slideCount = slideCount,
                    current = currentSlide,
                    aspect = aspect,
                    actions = SlideActions(
                        go = vm::fitSlide,
                        move = vm::moveSlide,
                        duplicate = vm::duplicateSlide,
                        addBlank = vm::addBlankSlide,
                        delete = { i ->
                            val crossing = com.insula.gramtools.core.editing.SlideEdits.spanningLayers(projectState.value)
                            vm.deleteSlide(i)
                            scope.launch {
                                val r = snackbar.showSnackbar(
                                    "Slide ${i + 1} deleted" + if (crossing.isNotEmpty()) " (layers across slides kept)" else "",
                                    actionLabel = "Undo", duration = androidx.compose.material3.SnackbarDuration.Short,
                                )
                                if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) vm.undo()
                            }
                        },
                        background = { i -> backgroundSlide = i; store.setSelection(emptySet()); panel = Panel.BACKGROUND },
                        fromTemplate = { at -> pickTemplateAt = at },
                    ),
                )
            }
            // The Timeline view: the tracks under the canvas (the canvas stays live above them).
            if (timelineMode) {
                TimelineEditor(
                    panelProject.value, ids, store, vm, ripple, { ripple = it }, musicPicked, { musicPicked = it },
                    onTotal = { totalOpen = true },
                    modifier = Modifier.weight(1.3f),
                    onTipSeen = { scope.launch { settings.markTipSeen(TIP_TIMELINE) }; Unit }.takeIf { TIP_TIMELINE !in tipsSeen },
                )
            }
            vm.cutting.collectAsStateWithLifecycle().value?.let { CutoutScreen(it, vm) }
            if (totalOpen) TotalLengthDialog(projectState.value, store) { totalOpen = false }
        }
        if (wide) dock()
        }
    }
}

private enum class SelectionKind { NONE, SHAPE, SHAPES, IMAGE, TEXT, GROUP, COLLAGE, MIXED }

private fun selectionKind(project: Project, selection: Set<String>): SelectionKind {
    val nodes = selection.mapNotNull { project.findNode(it) }
    return when {
        nodes.isEmpty() -> SelectionKind.NONE
        nodes.size == 1 && nodes[0] is com.insula.gramtools.core.model.GroupNode -> SelectionKind.GROUP
        nodes.size == 1 && nodes[0] is com.insula.gramtools.core.model.CollageNode -> SelectionKind.COLLAGE
        nodes.size == 1 && nodes[0] is com.insula.gramtools.core.model.ImageNode -> SelectionKind.IMAGE
        nodes.all { it is com.insula.gramtools.core.model.TextNode } -> SelectionKind.TEXT
        nodes.size == 1 -> SelectionKind.SHAPE
        nodes.all { it is com.insula.gramtools.core.model.ShapeNode } -> SelectionKind.SHAPES
        else -> SelectionKind.MIXED
    }
}

private fun hasRectangle(project: Project, selection: Set<String>) = selection.any {
    (project.findNode(it) as? com.insula.gramtools.core.model.ShapeNode)?.shape == com.insula.gramtools.core.model.ShapeType.RECT
}

private fun panelsFor(kind: SelectionKind): Set<Panel> = when (kind) {
    SelectionKind.NONE -> setOf(Panel.NONE, Panel.ANIMATE, Panel.TIMELINE, Panel.MUSIC, Panel.VOICE, Panel.SUBTITLES, Panel.ADD, Panel.COLLAGE_ADD, Panel.BACKGROUND, Panel.GUIDES)
    SelectionKind.COLLAGE -> setOf(Panel.NONE, Panel.ANIMATE, Panel.TIMELINE, Panel.LENGTH, Panel.COLLAGE_LAYOUT, Panel.COLLAGE_SPACING, Panel.OPACITY, Panel.ARRANGE, Panel.ALIGN, Panel.FRAME, Panel.SIZE, Panel.ROTATE)
    SelectionKind.SHAPE -> setOf(Panel.NONE, Panel.ANIMATE, Panel.TIMELINE, Panel.LENGTH, Panel.ARROW, Panel.LOOKS, Panel.FILL, Panel.CORNER, Panel.OPACITY, Panel.ARRANGE, Panel.ALIGN, Panel.FRAME, Panel.SIZE, Panel.ROTATE, Panel.BORDER, Panel.SHADOW)
    SelectionKind.SHAPES -> setOf(Panel.NONE, Panel.ANIMATE, Panel.TIMELINE, Panel.LOOKS, Panel.FILL, Panel.CORNER, Panel.OPACITY, Panel.ARRANGE, Panel.ALIGN, Panel.BORDER, Panel.SHADOW)
    SelectionKind.IMAGE -> setOf(Panel.NONE, Panel.ANIMATE, Panel.TRANSITION, Panel.TIMELINE, Panel.LENGTH, Panel.CELL_PHOTO, Panel.CLIP, Panel.TRIM, Panel.LOOKS, Panel.COLLAGE_LAYOUT, Panel.COLLAGE_SPACING, Panel.PHOTO_BACKGROUND, Panel.MASK, Panel.FLIP, Panel.ADJUST, Panel.BLUR, Panel.BORDER, Panel.SHADOW, Panel.OPACITY, Panel.ARRANGE, Panel.ALIGN, Panel.FRAME, Panel.SIZE, Panel.ROTATE)
    SelectionKind.TEXT -> setOf(
        Panel.NONE, Panel.ANIMATE, Panel.TIMELINE, Panel.LENGTH, Panel.TEXT_FONT, Panel.TEXT_FORMAT, Panel.TEXT_MARKER, Panel.TEXT_STYLES, Panel.TEXT_SIZE, Panel.TEXT_COLOR, Panel.TEXT_ALIGN, Panel.TEXT_SPACING, Panel.TEXT_OUTLINE,
        Panel.TEXT_SHADOW, Panel.TEXT_BACKGROUND, Panel.TEXT_BOX_BORDER, Panel.TEXT_BOX_SHADOW, Panel.TEXT_CURVE,
        Panel.OPACITY, Panel.ARRANGE, Panel.ALIGN, Panel.FRAME, Panel.SIZE, Panel.ROTATE,
    )
    SelectionKind.GROUP -> setOf(Panel.NONE, Panel.ANIMATE, Panel.TIMELINE, Panel.LENGTH, Panel.OPACITY, Panel.ARRANGE, Panel.ALIGN, Panel.FRAME, Panel.SIZE, Panel.ROTATE)
    SelectionKind.MIXED -> setOf(Panel.NONE, Panel.ANIMATE, Panel.TIMELINE, Panel.OPACITY, Panel.ARRANGE, Panel.ALIGN)
}

@Composable
private fun ObjectMenu(
    onDismiss: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onLock: () -> Unit,
    onHide: () -> Unit,
    onArrange: (Arrange) -> Unit,
    onCopy: () -> Unit = {},
    onPaste: (() -> Unit)? = null,
    onMoveToSlide: (() -> Unit)? = null,
) {
    DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
        @Composable
        fun item(text: String, icon: Int, action: () -> Unit) = DropdownMenuItem(
            text = { Text(text) },
            leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
            onClick = { onDismiss(); action() },
        )
        item("Duplicate", UiR.drawable.gt_content_copy, onDuplicate)
        item("Copy", UiR.drawable.gt_content_paste, onCopy)
        onPaste?.let { item("Paste", UiR.drawable.gt_content_paste, it) }
        onMoveToSlide?.let { item("Move to slide\u2026", UiR.drawable.gt_view_carousel, it) }
        item("Bring forward", UiR.drawable.gt_arrow_upward) { onArrange(Arrange.FORWARD) }
        item("Send backward", UiR.drawable.gt_arrow_downward) { onArrange(Arrange.BACKWARD) }
        item("Lock", UiR.drawable.gt_lock, onLock)
        item("Hide", UiR.drawable.gt_visibility_off, onHide)
        item("Delete", UiR.drawable.gt_delete, onDelete)
    }
}

/** Shown once: the gestures that aren't visible as buttons. */
@Composable
private fun FirstUseHint(modifier: Modifier, onDismiss: () -> Unit) = com.insula.gramtools.core.ui.TipCard(
    "Pinch to zoom \u00b7 two fingers to pan\nLong-press an object for more \u00b7 long-press icons for names",
    onDismiss, modifier,
)

/** One-time tip ids (see AppSettings.tipsSeen). */
private const val TIP_ANIMATION = "editor_animation"
private const val TIP_CELL = "editor_collage_photo"
private const val TIP_TIMELINE = "editor_timeline_line"
private const val SLOW_OPEN_MS = 300L

private val RulerSize = 20.dp
private const val MAX_PICK = 20

private enum class Panel {
    NONE, ANIMATE, TRANSITION, VOICE, SUBTITLES, TIMELINE, CLIP, TRIM, LENGTH, CELL_PHOTO, MUSIC, ARROW, LOOKS, COLLAGE_ADD, COLLAGE_LAYOUT, COLLAGE_SPACING, SIZE, ROTATE, PHOTO_BACKGROUND, ADD, BACKGROUND, GUIDES, FILL, CORNER, OPACITY, ARRANGE, PIN, ALIGN, FRAME, MASK, FLIP, ADJUST, BLUR, BORDER, SHADOW,
    TEXT_BOX_BORDER, TEXT_BOX_SHADOW, TEXT_FONT, TEXT_FORMAT, TEXT_MARKER, TEXT_STYLES, TEXT_SIZE, TEXT_COLOR, TEXT_ALIGN, TEXT_SPACING, TEXT_OUTLINE, TEXT_SHADOW, TEXT_BACKGROUND, TEXT_CURVE,
}

@Composable
private fun GuidesPanel(
    guides: GuideSettings,
    snapping: Boolean,
    onGuides: (GuideSettings) -> Unit,
    onSnapping: (Boolean) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.sidePanel()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            GtToggleButton(UiR.drawable.gt_anchor, "Snapping", snapping, onCheckedChange = onSnapping)
            GtToggleButton(UiR.drawable.gt_straighten, "Rulers", guides.rulers) { onGuides(guides.copy(rulers = it)) }
            GtToggleButton(UiR.drawable.gt_padding, "Safe zones", guides.safeZones) { onGuides(guides.copy(safeZones = it)) }
            GtToggleButton(UiR.drawable.gt_grid_3x3, "Thirds grid", guides.grid == GridMode.THIRDS) {
                onGuides(guides.copy(grid = if (it) GridMode.THIRDS else GridMode.OFF))
            }
            GtToggleButton(UiR.drawable.gt_grid_4x4, "Fine grid", guides.grid == GridMode.FINE) {
                onGuides(guides.copy(grid = if (it) GridMode.FINE else GridMode.OFF))
            }
        }
    }
}

/** Exact position, size and rotation of one object, in its parent's pixels. */
@Composable
private fun FramePanel(project: Project, id: String, store: EditorStore) {
    val node = project.findNode(id) ?: return
    val t = node.transform
    val s = t.scale.value
    val w = node.size.width * s.x
    val h = node.size.height * s.y
    val x = t.position.value.x - t.pivot.x * w
    val y = t.position.value.y - t.pivot.y * h
    var step by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(1f) }
    PanelSurface {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField("X", x, { store.dispatch("Position", Edits.setFrame(id, x = it)) }, Modifier.weight(1f))
            NumberField("Y", y, { store.dispatch("Position", Edits.setFrame(id, y = it)) }, Modifier.weight(1f))
        }
        NudgeRow(step, listOf(1f, 5f, 10f, 50f), "Step px", { step = it }) { dx, dy ->
            store.dispatch("Nudge", Edits.moveBy(listOf(id), Vec2(dx * step, dy * step)), id)
        }
    }
}

/**
 * Width and height, with sliders and an aspect-ratio lock. Text: the width sets where lines wrap
 * and the height always follows the text.
 */
@Composable
private fun SizePanel(project: Project, id: String, store: EditorStore, measure: com.insula.gramtools.core.editing.TextHeight) {
    val node = project.findNode(id) ?: return
    val sc = node.transform.scale.value
    val w = node.size.width * sc.x
    val h = node.size.height * sc.y
    var lockChoice by rememberSaveable(id) { mutableStateOf(true) } // ratio lock is the default
    // A photo with a 1:1 shape always keeps its square frame.
    val forcedSquare = (node as? com.insula.gramtools.core.model.ImageNode)?.maskSquare == true
    val locked = lockChoice || forcedSquare
    // Text whose box hugs it: width only. A fixed-size text box sizes like a shape.
    val isText = node is com.insula.gramtools.core.model.TextNode && node.autoHeight
    val ratio = if (w > 0f) h / w else 1f
    val live = LiveEdit(store, "Size")
    fun sizeCommand(newW: Float?, newH: Float?): com.insula.gramtools.core.editing.Command {
        if (isText) return com.insula.gramtools.core.editing.TextEdits.setWidth(id, newW ?: w, measure)
        val fw = (newW ?: if (locked && newH != null) newH / ratio else w).coerceAtLeast(1f)
        val fh = (newH ?: if (locked && newW != null) newW * ratio else h).coerceAtLeast(1f)
        // Photos in a shape: changing the frame's proportions shows more or less photo instead of stretching it.
        if (node is com.insula.gramtools.core.model.ImageNode && !locked && node.inShape) return com.insula.gramtools.core.editing.CropMath.resizeFrame(id, fw, fh)
        return Edits.setFrame(id, width = fw, height = fh)
    }
    val maxW = maxOf(project.slideSize.width * 2f, w * 1.5f)
    val maxH = maxOf(project.slideSize.height * 2f, h * 1.5f)
    PanelSurface {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            NumberField(if (isText) "Line width" else "W", w, { store.dispatch("Size", sizeCommand(it, null), id) }, Modifier.weight(1f))
            if (!isText) {
                NumberField("H", h, { store.dispatch("Size", sizeCommand(null, it), id) }, Modifier.weight(1f))
                GtToggleButton(
                    if (locked) UiR.drawable.gt_lock else UiR.drawable.gt_lock_open,
                    if (forcedSquare) "1:1 shape" else if (locked) "Ratio locked" else "Ratio free",
                    locked,
                ) { if (!forcedSquare) lockChoice = it }
            }
        }
        SliderRow(if (isText) "Width" else "W", w, 1f..maxW, { "${it.roundToInt()}" }, { v -> live.update(sizeCommand(v, null)) }, live::finish)
        if (isText) {
            Text(
                "The height follows the text. Change the text size with Size in the text tools.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            SliderRow("H", h, 1f..maxH, { "${it.roundToInt()}" }, { v -> live.update(sizeCommand(null, v)) }, live::finish)
        }
    }
}

/** Angle field and slider, quick turns, and fine steps. */
@Composable
private fun RotatePanel(project: Project, id: String, store: EditorStore) {
    val node = project.findNode(id) ?: return
    val angle = node.transform.rotation.value
    var step by rememberSaveable { androidx.compose.runtime.mutableFloatStateOf(1f) }
    fun set(a: Float) = store.dispatch("Rotate", Edits.setFrame(id, rotation = a), id)
    val live = LiveEdit(store, "Rotate")
    PanelSurface {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            NumberField("Angle °", angle, { set(it) }, Modifier.weight(1f), decimals = 1)
            androidx.compose.material3.OutlinedButton(onClick = { set(angle - 90f) }) { Text("−90°") }
            androidx.compose.material3.OutlinedButton(onClick = { set(0f) }) { Text("0°") }
            androidx.compose.material3.OutlinedButton(onClick = { set(angle + 90f) }) { Text("+90°") }
        }
        AngleRow("Angle", angle, { a -> live.update(Edits.setFrame(id, rotation = a)) }, live::finish, range = -180f..180f)
        NudgeRow(step, listOf(1f, 5f, 15f, 45f), "Step °", { step = it }, horizontalOnly = true, stepRange = 0.5f..90f) { dx, _ ->
            val cur = store.project.value.findNode(id) ?: return@NudgeRow
            set(cur.transform.rotation.value + dx * step)
        }
    }
}

/** Step chips on their own row, then a direction pad below (tap to nudge, hold to repeat). */
@Composable
private fun NudgeRow(
    step: Float,
    steps: List<Float>,
    stepLabel: String,
    onStep: (Float) -> Unit,
    horizontalOnly: Boolean = false,
    stepRange: ClosedFloatingPointRange<Float> = 1f..200f,
    onNudge: (dx: Int, dy: Int) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stepLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        steps.forEach { v ->
            androidx.compose.material3.FilterChip(
                selected = step == v,
                onClick = { onStep(v) },
                label = { Text("${v.toInt()}", maxLines = 1, softWrap = false) },
            )
        }
    }
    // Any step size: drag the slider or type it exactly.
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        androidx.compose.material3.Slider(
            step.coerceIn(stepRange.start, stepRange.endInclusive),
            { v -> onStep(if (v >= 2f) kotlin.math.round(v) else kotlin.math.round(v * 10f) / 10f) },
            Modifier.weight(1f),
            valueRange = stepRange,
        )
        com.insula.gramtools.core.ui.NumberField(
            "Custom", step, { onStep(it.coerceIn(0.1f, stepRange.endInclusive * 5f)) },
            Modifier.width(104.dp), decimals = if (step % 1f == 0f) 0 else 1,
        )
    }
    Box(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (!horizontalOnly) RepeatIconButton(UiR.drawable.gt_arrow_upward, "Up") { onNudge(0, -1) }
            Row {
                RepeatIconButton(UiR.drawable.gt_chevron_left, "Left") { onNudge(-1, 0) }
                if (!horizontalOnly) Spacer(Modifier.size(44.dp)) else Spacer(Modifier.size(16.dp))
                RepeatIconButton(UiR.drawable.gt_chevron_right, "Right") { onNudge(1, 0) }
            }
            if (!horizontalOnly) RepeatIconButton(UiR.drawable.gt_arrow_downward, "Down") { onNudge(0, 1) }
        }
    }
}

/** Tap once to act; hold to repeat quickly (after a short pause), like PixelLab's arrows. */
@Composable
private fun RepeatIconButton(icon: Int, label: String, action: () -> Unit) {
    val current by androidx.compose.runtime.rememberUpdatedState(action)
    val source = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    LaunchedEffect(pressed) {
        if (pressed) {
            kotlinx.coroutines.delay(400)
            while (true) {
                current()
                kotlinx.coroutines.delay(70)
            }
        }
    }
    androidx.compose.material3.FilledTonalIconButton(onClick = { current() }, interactionSource = source, modifier = Modifier.size(44.dp)) {
        Icon(painterResource(icon), contentDescription = label)
    }
}

@Composable
private fun DesignMenuItem(text: String, icon: Int, onClick: () -> Unit) {
    androidx.compose.material3.DropdownMenuItem(
        text = { Text(text) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        onClick = onClick,
    )
}

/** The editor's progress banner, floating over the top of the canvas (its own update scope). */
@Composable
private fun EditorWorkBanner(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val work by vm.work.collectAsStateWithLifecycle()
    com.insula.gramtools.core.ui.WorkBanner(work, modifier, card = true)
}

@Composable
private fun EditorTopBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
      Column {
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.width(6.dp))
            com.insula.gramtools.core.ui.PopIconButton(UiR.drawable.gt_arrow_back, "Back", onBack)
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            )
            actions()
        }
        androidx.compose.material3.HorizontalDivider(thickness = com.insula.gramtools.core.ui.Pop.Outline, color = com.insula.gramtools.core.ui.LocalPop.current.line)
      }
    }
}

/** One toolbar tool: its id (as in [com.insula.gramtools.core.storage.ToolCatalog]) and its button. */
private class ToolSpec(val id: String, val content: @Composable () -> Unit)

/** A toolbar group: its id, the label shown above it, and the tools that apply to the selection. */
private class ToolGroupSpec(val id: String, val label: String, val tools: List<ToolSpec>)

/**
 * The Timeline view's actions, in place of the toolbar: for the selected layer (cut, time, motion,
 * clip), for the music when its track is picked, or for the whole design.
 */
@Composable
private fun TimelineActions(
    project: com.insula.gramtools.core.model.Project,
    ids: List<String>,
    store: EditorStore,
    vm: EditorViewModel,
    ripple: Boolean,
    musicPicked: Boolean,
    onMusicPicked: (Boolean) -> Unit,
    panel: Panel,
    onPanel: (Panel) -> Unit,
    onTotal: () -> Unit,
    onCanvas: () -> Unit,
) = EditorBottomBar {
    val t = com.insula.gramtools.core.editing.TimelineEdits
    fun at() = vm.playhead.value
    fun toggle(p: Panel): (Boolean) -> Unit = { on -> onPanel(if (on) p else Panel.NONE) }
    val id = ids.singleOrNull()?.takeIf { i -> project.layers.any { it.id == i } }
    val node = id?.let { i -> project.layers.first { it.id == i } }
    val voicePicked by vm.pickedVoice.collectAsStateWithLifecycle()
    val voice = project.voice.firstOrNull { it.id == voicePicked }
    val linePicked by vm.pickedLine.collectAsStateWithLifecycle()
    val line = project.subtitles?.lines?.firstOrNull { it.id == linePicked }
    ToolStrip {
        when {
            line != null -> {
                ToolGroup("Subtitles", com.insula.gramtools.core.ui.Pop.pastel(1)) {
                    GtToggleButton(UiR.drawable.gt_subtitles, "Words & style", panel == Panel.SUBTITLES, onCheckedChange = toggle(Panel.SUBTITLES))
                    GtIconButton(UiR.drawable.gt_trim_start, "Start here", { store.dispatch("Subtitle time", com.insula.gramtools.core.editing.SubtitleEdits.setStart(line.id, at())) })
                    GtIconButton(UiR.drawable.gt_delete, "Delete line", {
                        store.dispatch("Delete subtitle", com.insula.gramtools.core.editing.SubtitleEdits.removeLine(line.id))
                        vm.pickLine(null)
                    })
                }
            }
            voice != null -> {
                ToolGroup("Voice", com.insula.gramtools.core.ui.Pop.pastel(1)) {
                    GtIconButton(UiR.drawable.gt_move_here, "Move here", { store.dispatch("Move recording", com.insula.gramtools.core.editing.VoiceEdits.moveTo(voice.id, at())) })
                    GtToggleButton(UiR.drawable.gt_tune, "Volume", panel == Panel.VOICE, onCheckedChange = toggle(Panel.VOICE))
                    GtIconButton(UiR.drawable.gt_delete, "Delete", {
                        vm.pause()
                        store.dispatch("Delete recording", com.insula.gramtools.core.editing.VoiceEdits.remove(voice.id))
                        vm.pickVoice(null)
                    })
                }
            }
            musicPicked && project.audio.isNotEmpty() -> {
                ToolGroup("Music", com.insula.gramtools.core.ui.Pop.pastel(1)) {
                    GtIconButton(UiR.drawable.gt_trim_start, "Cut before", { store.dispatch("Cut music", t.cutMusicBefore(at())) })
                    GtIconButton(UiR.drawable.gt_trim_end, "Cut after", { store.dispatch("Cut music", t.cutMusicAfter(at())) })
                    GtIconButton(UiR.drawable.gt_move_here, "Move here", { store.dispatch("Move music", t.moveMusicTo(at())) })
                    GtToggleButton(UiR.drawable.gt_tune, "Volume & fades", panel == Panel.MUSIC, onCheckedChange = toggle(Panel.MUSIC))
                    if (project.audio.first().beats.isEmpty()) GtIconButton(UiR.drawable.gt_beat, "Find the beat", vm::findBeats)
                    else GtIconButton(UiR.drawable.gt_beat, "Cut on the beat", vm::cutToBeats)
                    GtIconButton(UiR.drawable.gt_delete, "Remove", {
                        store.dispatch("Remove music", com.insula.gramtools.core.editing.MusicEdits.remove)
                        onMusicPicked(false)
                    })
                }
            }
            id != null && node != null -> {
                ToolGroup("Cut", com.insula.gramtools.core.ui.Pop.pastel(0)) {
                    GtIconButton(UiR.drawable.gt_content_cut, "Split", {
                        val part = com.insula.gramtools.core.model.newId()
                        store.dispatch("Split", t.split(id, at(), part))
                    })
                    GtIconButton(UiR.drawable.gt_trim_start, "Cut before", { store.dispatch("Cut before", t.cutBefore(id, at())) })
                    GtIconButton(UiR.drawable.gt_trim_end, "Cut after", { store.dispatch("Cut after", t.cutAfter(id, at())) })
                    GtIconButton(UiR.drawable.gt_move_here, "Move here", { store.dispatch("Move to playhead", t.moveTo(id, at())) })
                }
                ToolDivider()
                ToolGroup("Time", com.insula.gramtools.core.ui.Pop.pastel(2)) {
                    GtToggleButton(UiR.drawable.gt_timer, "Length", panel == Panel.LENGTH, onCheckedChange = toggle(Panel.LENGTH))
                    GtIconButton(UiR.drawable.gt_content_copy, "Duplicate", {
                        val copy = com.insula.gramtools.core.model.newId()
                        store.dispatch("Duplicate", t.duplicateAfter(id, copy))
                        store.setSelection(setOf(copy))
                    })
                    GtIconButton(UiR.drawable.gt_delete, if (ripple) "Delete, close gap" else "Delete", {
                        store.dispatch("Delete", if (ripple) t.deleteRippled(id) else com.insula.gramtools.core.editing.Edits.delete(listOf(id)))
                        store.setSelection(emptySet())
                    })
                }
                ToolDivider()
                ToolGroup("Motion", com.insula.gramtools.core.ui.Pop.pastel(3)) {
                    GtToggleButton(UiR.drawable.gt_animation, "Animate", panel == Panel.ANIMATE, onCheckedChange = toggle(Panel.ANIMATE))
                    if (com.insula.gramtools.core.model.Transitions.before(project, id) != null) {
                        GtToggleButton(UiR.drawable.gt_transition, "Transition", panel == Panel.TRANSITION, onCheckedChange = toggle(Panel.TRANSITION))
                    }
                    GtIconButton(UiR.drawable.gt_keyframe, "Keyframe", { store.dispatch("Keyframe", com.insula.gramtools.core.editing.KeyframeEdits.add(id, at())) })
                }
                if ((node as? com.insula.gramtools.core.model.ImageNode)?.video != null) {
                    ToolDivider()
                    ToolGroup("Clip", com.insula.gramtools.core.ui.Pop.pastel(4)) {
                        GtToggleButton(UiR.drawable.gt_tune, "Speed & sound", panel == Panel.CLIP, onCheckedChange = toggle(Panel.CLIP))
                    }
                }
                ToolDivider()
                GtIconButton(UiR.drawable.gt_edit, "Edit on canvas", onCanvas)
            }
            else -> {
                ToolGroup("Design", com.insula.gramtools.core.ui.Pop.pastel(0)) {
                    GtIconButton(UiR.drawable.gt_timer, "Total length", onTotal)
                    GtIconButton(UiR.drawable.gt_fit_page, "Fit to content", { store.dispatch("Total length", t.fitToContent) })
                    if (project.audio.isNotEmpty()) GtIconButton(UiR.drawable.gt_music_note, "Fit to music", { store.dispatch("Total length", t.fitToMusic) })
                }
                ToolDivider()
                ToolGroup("Add", com.insula.gramtools.core.ui.Pop.pastel(1)) {
                    GtToggleButton(UiR.drawable.gt_add, "Add", panel == Panel.ADD, onCheckedChange = toggle(Panel.ADD))
                    GtToggleButton(UiR.drawable.gt_music_note, "Music", panel == Panel.MUSIC, onCheckedChange = toggle(Panel.MUSIC))
                    GtToggleButton(UiR.drawable.gt_mic, "Voice", panel == Panel.VOICE, onCheckedChange = toggle(Panel.VOICE))
                    if (com.insula.gramtools.core.editing.SubtitleEdits.fits(project)) GtToggleButton(UiR.drawable.gt_subtitles, "Subtitles", panel == Panel.SUBTITLES, onCheckedChange = toggle(Panel.SUBTITLES))
                }
                ToolDivider()
                GtIconButton(UiR.drawable.gt_edit, "Edit on canvas", onCanvas)
            }
        }
    }
}

/**
 * The design's total length: typed, stepped by half a second, a quick pick, or fitted to the
 * content or the music. Layers past a shorter end are cut there (it says how many).
 */
@Composable
private fun TotalLengthDialog(project: com.insula.gramtools.core.model.Project, store: EditorStore, onDismiss: () -> Unit) {
    val t = com.insula.gramtools.core.editing.TimelineEdits
    val now = project.timeline.durationMs
    var ms by remember { mutableStateOf(if (now > 0L) now else 10_000L) }
    val effect = t.effectOf(project, ms)
    fun set(v: Long) {
        ms = v.coerceIn(com.insula.gramtools.core.editing.AnimationEdits.MIN_LENGTH_MS, com.insula.gramtools.core.editing.AnimationEdits.MAX_LENGTH_MS)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Design length") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GtIconButton(UiR.drawable.gt_remove, "Half a second shorter", { set(ms - 500L) })
                    com.insula.gramtools.core.ui.NumberField("Seconds", ms / 1000f, { s -> set((s * 1000f).toLong()) }, Modifier.width(120.dp), decimals = 1)
                    GtIconButton(UiR.drawable.gt_add, "Half a second longer", { set(ms + 500L) })
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5_000L, 10_000L, 15_000L, 30_000L, 60_000L, 90_000L).forEach { v ->
                        com.insula.gramtools.core.ui.PopChip("${v / 1000} s", { set(v) }, selected = ms == v)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    androidx.compose.material3.OutlinedButton(onClick = { set(t.contentEnd(project)) }) { Text("Fit to content") }
                    if (project.audio.isNotEmpty()) {
                        androidx.compose.material3.OutlinedButton(onClick = { set(t.musicEnd(project, project.audio.first())) }) { Text("Fit to music") }
                    }
                }
                val effects = lengthEffectWords(effect)
                if (effects != null) {
                    Text(
                        effects,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.Button(onClick = {
                store.dispatch("Total length", t.setTotal(ms))
                onDismiss()
            }) { Text("Set") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** What a shorter design does to its layers, in words (null when nothing). */
internal fun lengthEffectWords(e: com.insula.gramtools.core.editing.TimelineEdits.LengthEffect): String? {
    fun layers(n: Int) = if (n == 1) "1 layer" else "$n layers"
    return listOfNotNull(
        if (e.cut > 0) "${layers(e.cut)} will be cut short." else null,
        if (e.moved > 0) "${layers(e.moved)} start${if (e.moved == 1) "s" else ""} after this end and will be moved in." else null,
    ).joinToString(" ").ifEmpty { null }
}

/** True for the Lightroom-style editor: at least 840 dp wide, or 600 dp and wider than tall. */
@Composable
private fun rememberWideEditor(): Boolean {
    val size = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
    val density = androidx.compose.ui.platform.LocalDensity.current
    val w = with(density) { size.width.toDp() }
    val h = with(density) { size.height.toDp() }
    return w >= 840.dp || (w >= 600.dp && w > h)
}

/** Panels and toolbar: stacked at the bottom on phones, side by side on the right on tablets. */
@Composable
private fun DockContainer(wide: Boolean, content: @Composable () -> Unit) {
    if (wide) Row(Modifier.fillMaxHeight().imePadding()) { content() }
    else Column(Modifier.imePadding()) { content() }
}

/** The tools for the selection: a row on phones; on a tablet's rail, groups stacked two tiles a row. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ToolStrip(content: @Composable () -> Unit) {
    if (LocalToolRail.current) {
        androidx.compose.foundation.layout.FlowRow(
            Modifier.width(RAIL_WIDTH - 16.dp),
            maxItemsInEachRow = 2,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) { content() }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

/** True inside the tablet's tool rail. */
private val LocalToolRail = androidx.compose.runtime.staticCompositionLocalOf { false }

/** How wide the tablet's tool rail is: two tool tiles with their labels. */
private val RAIL_WIDTH = 184.dp

/** A labeled group of related tools in the toolbar (e.g. "Text", "Box", "Layout"). */
@Composable
internal fun ToolGroup(
    label: String,
    /** The group's pastel: its label pill and its tiles take it (Pastel Pop). */
    tint: androidx.compose.ui.graphics.Color? = null,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val rail = LocalToolRail.current
    Column(if (rail) Modifier.fillMaxWidth().padding(bottom = 4.dp) else Modifier) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold),
            color = if (tint != null) com.insula.gramtools.core.ui.Pop.Ink else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier
                .padding(start = 6.dp, bottom = 4.dp)
                .then(
                    if (tint != null) Modifier.clip(RoundedCornerShape(50)).background(tint).padding(horizontal = 8.dp, vertical = 2.dp)
                    else Modifier,
                ),
        )
        CompositionLocalProvider(com.insula.gramtools.core.ui.LocalToolTint provides tint) {
            if (rail) ToolGroupGrid(content)
            else Row(verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}

/** A tool group's tiles on the tablet rail: two a row. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ToolGroupGrid(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    androidx.compose.foundation.layout.FlowRow(
        maxItemsInEachRow = 2,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = { content() },
    )
}

/** A thin line between groups of related tools in the toolbar. */
@Composable
internal fun ToolDivider() = Box(
    if (LocalToolRail.current) Modifier.padding(vertical = 6.dp).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.outlineVariant)
    else Modifier.padding(horizontal = 6.dp).width(2.dp).height(40.dp).background(MaterialTheme.colorScheme.outlineVariant),
)

@Composable
private fun EditorBottomBar(content: @Composable RowScope.() -> Unit) {
    SideEffect { PerfProbe.count("Toolbar rebuild") }
    if (LocalWideEditor.current) {
        // Tablet: a rail down the right edge, groups stacked, scrolling when they don't fit.
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxHeight()) {
            Row {
                androidx.compose.material3.VerticalDivider(thickness = com.insula.gramtools.core.ui.Pop.Outline, color = com.insula.gramtools.core.ui.LocalPop.current.line)
                Column(
                    // The screen's padding already keeps it clear of the navigation bar.
                    Modifier.fillMaxHeight().width(RAIL_WIDTH).verticalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    CompositionLocalProvider(LocalToolRail provides true) { Row(content = content) }
                }
            }
        }
        return
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            androidx.compose.material3.HorizontalDivider(thickness = com.insula.gramtools.core.ui.Pop.Outline, color = com.insula.gramtools.core.ui.LocalPop.current.line)
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().heightIn(min = 72.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

/**
 * The editable canvas: the artboard drawn by the shared renderer, then editor-only overlays
 * (slide boundaries, selection, handles, snap lines), which never reach thumbnails or exports.
 */
@android.annotation.SuppressLint("UseKtx") // plain save/restore avoids a core-ktx dependency
@Composable
private fun EditorCanvas(
    projectState: State<Project>,
    viewportState: State<Viewport?>,
    selection: Set<String>,
    guides: GuideSettings,
    vm: EditorViewModel,
    store: EditorStore,
    onObjectMenu: (Offset) -> Unit,
    fingerTaps: State<Boolean>,
    modifier: Modifier,
) {
    val renderer = remember(vm) { DocumentRenderer().apply { images = vm.images; fonts = vm.typefaces; videos = vm.clipFrames } }
    val imagesVersion = vm.images.version.collectAsStateWithLifecycle()
    val clipVersion = vm.clipFrames.version.collectAsStateWithLifecycle()
    // Bumped (from a background thread) whenever a blur or shadow finishes computing.
    val effectsVersion = remember { mutableIntStateOf(0) }
    DisposableEffect(renderer) {
        renderer.onEffectReady = { effectsVersion.intValue++ }
        onDispose { renderer.onEffectReady = null }
    }
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()
    SideEffect { PerfProbe.count("Canvas rebuild") }
    val visualsState = vm.visuals.collectAsStateWithLifecycle()
    val dropTargetState = vm.cellDropTarget.collectAsStateWithLifecycle()
    val interactingState = vm.interacting.collectAsStateWithLifecycle()
    val viewGestureState = vm.viewGesture.collectAsStateWithLifecycle()
    val playingState = vm.playing.collectAsStateWithLifecycle()
    val playheadState = vm.playhead.collectAsStateWithLifecycle()
    val momentState = vm.moment.collectAsStateWithLifecycle()
    val cellDragState = vm.cellDrag.collectAsStateWithLifecycle()
    val cellAdjustState = vm.cellAdjust.collectAsStateWithLifecycle()
    val margin = with(density) { 24.dp.toPx() }
    val artboardEdge = MaterialTheme.colorScheme.outlineVariant
    val slideLine = MaterialTheme.colorScheme.secondary
    val labelStyle = MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSecondary)
    val labelBg = MaterialTheme.colorScheme.secondary
    val style = OverlayStyle(
        accent = MaterialTheme.colorScheme.secondary,
        handleFill = androidx.compose.ui.graphics.Color.White,
        marqueeFill = MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f),
        strokePx = with(density) { 1.5.dp.toPx() },
        handleRadiusPx = with(density) { 6.dp.toPx() },
        rotationOffsetPx = with(density) { 28.dp.toPx() },
        dash = with(density) { PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) },
    )
    val gridColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
    val zoneColor = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.28f)
    val cropColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.9f)
    val cropLabelStyle = MaterialTheme.typography.labelSmall.copy(color = androidx.compose.ui.graphics.Color.Black)
    val handler = remember(vm, store, density) {
        with(density) {
            EditorGestures(
                vm = vm,
                store = store,
                touchTolerancePx = 8.dp.toPx(),
                handleRadiusPx = 24.dp.toPx(),
                snapDistancePx = 8.dp.toPx(),
                rotationOffsetPx = 28.dp.toPx(),
                extraSnapLines = { guideSnapLines(store.project.value, vm.guides.value) },
                onSnapEngaged = { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) },
                onLongPressObject = { onObjectMenu(it) },
                fingerTaps = { fingerTaps.value },
                onFingerUndo = { haptics.performHapticFeedback(HapticFeedbackType.LongPress) },
            )
        }
    }

    // While something is selected, the design is drawn as three stacked layers: what's below the
    // selection, the selection, and what's above. The still layers don't change while the selection
    // is dragged or restyled, so the graphics chip keeps each as one picture and redraws only the
    // selection. The split is ready before a drag starts, so the first frame of a drag doesn't
    // redraw the whole design two more times (that frame used to be slow).
    // Transitions are worked out before it's split: a layer apart from the one it follows has none.
    val drawnState = remember {
        derivedStateOf { if (playingState.value || momentState.value) com.insula.gramtools.core.model.Transitions.shown(projectState.value) else projectState.value }
    }
    val split by remember(selection) {
        derivedStateOf { if (selection.isNotEmpty()) LayerSplit.of(drawnState.value, selection) else null }
    }
    val belowState = remember(selection) { derivedStateOf { split?.below(drawnState.value) ?: drawnState.value } }
    val movingState = remember(selection) { derivedStateOf { split?.moving(drawnState.value) } }
    val aboveState = remember(selection) { derivedStateOf { split?.above(drawnState.value) } }

    // Panning and zooming: the whole design is drawn once into a snapshot when the view starts to
    // move, then only the snapshot is slid and scaled each frame (big gradients and blurred photos
    // aren't redrawn 120 times a second). On release the design is drawn sharp again.
    val snapshot = remember { ViewSnapshot() }

    @Composable
    fun DesignLayer(slice: State<Project?>, cached: Boolean) {
        Canvas(
            Modifier.fillMaxSize().graphicsLayer {
                // A still layer during a drag: kept as a picture instead of being redrawn.
                compositingStrategy = if (cached && split != null) androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                else androidx.compose.ui.graphics.CompositingStrategy.Auto
            },
        ) {
            // Read everything this layer depends on first: Compose redraws a layer only when state it
            // actually read changes, so stepping aside before these reads would leave it blank later.
            val project = slice.value ?: return@Canvas
            val v = viewportState.value ?: return@Canvas
            val gesture = interactingState.value
            val viewGesture = viewGestureState.value
            // Reading these redraws when a photo finishes decoding or an effect is ready.
            if (imagesVersion.value < 0 || clipVersion.value < 0 || effectsVersion.intValue < 0) return@Canvas
            // Panning/zooming: the snapshot below is shown instead (never during an object drag).
            if (gesture && viewGesture != 0 && snapshot.active) return@Canvas
            if (project.layers.isEmpty() && project.background == LayerSplit.Clear && project.subtitles == null) return@Canvas
            val region = v.visibleRegion(size.width, size.height, project.artboardRect()) ?: return@Canvas
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                val count = native.save()
                native.translate(v.panX + region.left * v.zoom, v.panY + region.top * v.zoom)
                native.scale(v.zoom, v.zoom)
                // Playing: layers animate at the playhead. Editing: everything at rest (keyframes at the playhead).
                val playing = playingState.value
                val moment = momentState.value
                PerfProbe.time("Render") {
                    renderer.render(
                        native, project, region, timeMs = playheadState.value, pixelScale = v.zoom,
                        interactive = interactingState.value || playing, animate = playing || moment,
                    )
                }
                native.restoreToCount(count)
            }
        }
    }

    Box(
        modifier
            .clipToBounds()
            .onSizeChanged { vm.onViewSize(it.width.toFloat(), it.height.toFloat(), margin) }
            .canvasGestures(handler),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val v = viewportState.value ?: return@Canvas
            val viewGesture = viewGestureState.value
            if (!interactingState.value || viewGesture == 0) {
                snapshot.reset()
                return@Canvas
            }
            if (imagesVersion.value < 0 || clipVersion.value < 0 || effectsVersion.intValue < 0) return@Canvas
            snapshot.draw(this, projectState.value, v, renderer, viewGesture)
        }
        DesignLayer(belowState, cached = true)
        DesignLayer(movingState, cached = false)
        DesignLayer(aboveState, cached = true)
    Canvas(Modifier.fillMaxSize()) {
        PerfProbe.count("Canvas draw")
        // Read per-frame state here, in the draw phase: changes redraw without recomposing.
        val project = projectState.value
        val visuals = visualsState.value
        val v = viewportState.value ?: return@Canvas
        val art = project.artboardRect()
        val tl = v.toScreen(Vec2(art.left, art.top))
        val artSize = Size(art.width * v.zoom, art.height * v.zoom)
        drawRect(artboardEdge, Offset(tl.x, tl.y), artSize, style = Stroke(1f))
        for (i in 1 until project.slides.size) {
            val x = v.toScreen(Vec2(project.slideRect(i).left, 0f)).x
            drawLine(slideLine, Offset(x, tl.y), Offset(x, tl.y + artSize.height), strokeWidth = 1.5f, pathEffect = style.dash)
        }
        // While playing, only the design shows: no handles or guides over the moving layers.
        if (playingState.value || momentState.value) return@Canvas
        drawGuides(project, guides, v, gridColor, zoneColor, cropColor, style, textMeasurer, cropLabelStyle)
        drawGestureVisuals(project, visuals, v, style)
        vm.cropTarget.value?.let { id -> drawCropGhost(project, id, v, vm.images) }
        // A collage photo being moved or zoomed in its frame: the rest of it shows faintly too.
        cellAdjustState.value?.let { id -> drawCropGhost(project, id, v, vm.images) }
        // In crop mode the handles crop (no rotation handle); otherwise they resize and rotate.
        drawSelection(project, selection, v, style, showHandles = true, rotationHandle = vm.cropTarget.value == null, dropTarget = dropTargetState.value)
        drawPlaceholderOutlines(project, v, style)
        // A collage photo being carried: its cell dims, and a small copy of it follows the finger.
        cellDragState.value?.let { (id, at) ->
            val b = project.artboardBounds(id) ?: return@let
            val tl = v.toScreen(Vec2(b.left, b.top))
            val br = v.toScreen(Vec2(b.right, b.bottom))
            drawRect(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.35f), Offset(tl.x, tl.y), Size(br.x - tl.x, br.y - tl.y))
            val gw = ((br.x - tl.x) * 0.45f).coerceIn(48.dp.toPx(), 160.dp.toPx())
            val gh = gw * ((br.y - tl.y) / (br.x - tl.x).coerceAtLeast(1f)).coerceIn(0.5f, 2f)
            val corner = androidx.compose.ui.geometry.CornerRadius(10.dp.toPx())
            drawRoundRect(style.accent.copy(alpha = 0.35f), Offset(at.x - gw / 2f, at.y - gh / 2f), Size(gw, gh), corner)
            drawRoundRect(style.accent, Offset(at.x - gw / 2f, at.y - gh / 2f), Size(gw, gh), corner, style = Stroke(style.strokePx * 1.5f))
        }
        // Keyframed movement: the path the selected layer follows, with a dot per keyframe.
        selection.singleOrNull()?.let { id -> project.layers.firstOrNull { it.id == id } }?.transform?.position?.takeIf { it.isAnimated }?.let { path ->
            val kf = path.keyframes
            val from = kf.first().timeMs
            val to = kf.last().timeMs
            var prev: Offset? = null
            for (i in 0..48) {
                val pt = v.toScreen(path.valueAt(from + (to - from) * i / 48))
                val o = Offset(pt.x, pt.y)
                prev?.let { drawLine(style.accent, it, o, strokeWidth = style.strokePx, pathEffect = style.dash) }
                prev = o
            }
            kf.forEach { k -> val pt = v.toScreen(k.value); drawCircle(style.accent, style.handleRadiusPx * 0.8f, Offset(pt.x, pt.y)) }
        }
        vm.blurTarget.value?.let { id -> drawBlurGuides(project, id, v, style) }
        vm.pinTargets.value.takeIf { it.isNotEmpty() }?.let { pins -> drawPinMarks(project, pins, v, style) }
        vm.arrowTarget.value?.let { id -> drawArrowPoints(project, id, v, style, drawing = vm.drawingArrow.value == id) }
        vm.gradientTarget.value?.let { t -> drawGradientHandles(project, t, v, style) }
        visuals.angle?.let { angle ->
            val id = selection.singleOrNull() ?: return@let
            val layout = handleLayout(project, id, v, style.rotationOffsetPx) ?: return@let
            val text = textMeasurer.measure("${"%.0f".format(angle)}°", labelStyle)
            val pad = 6.dp.toPx()
            val topLeft = Offset(layout.rotation.x + 16.dp.toPx(), layout.rotation.y - text.size.height / 2f)
            drawRoundRect(
                labelBg, topLeft - Offset(pad, pad / 2),
                Size(text.size.width + 2 * pad, text.size.height + pad),
                androidx.compose.ui.geometry.CornerRadius(pad),
            )
            drawText(text, topLeft = topLeft)
        }
    }
    }
}

@Composable
private fun FailedContent(message: String, onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(message, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        androidx.compose.material3.OutlinedButton(onClick = onBack) { Text("Back") }
    }
}

/** Counts editor frames slower than one 60 Hz frame while the editor is on screen. */
@Composable
private fun FrameMetricsRecorder(performance: PerformanceLog, isGesture: () -> Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        var total = 0L
        var slow = 0L
        val causes = HashMap<String, Long>()
        var gestureTotal = 0L
        var gestureSlow = 0L
        val gestureCauses = HashMap<String, Long>()
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val gesture = isGesture()
            total++
            if (gesture) gestureTotal++
            if (metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION) > PerformanceLog.SLOW_FRAME_NS) {
                slow++
                // Blame the stage that took longest, so the readout shows where time goes.
                val stage = FrameStages.maxByOrNull { (metric, _) -> metrics.getMetric(metric) }?.second
                if (stage != null) causes[stage] = (causes[stage] ?: 0L) + 1
                if (gesture) {
                    gestureSlow++
                    if (stage != null) gestureCauses[stage] = (gestureCauses[stage] ?: 0L) + 1
                }
            }
        }
        window?.addOnFrameMetricsAvailableListener(listener, android.os.Handler(android.os.Looper.getMainLooper()))
        // Main-thread work outside drawing that holds up a frame during a canvas gesture ("Waiting"
        // in the readout): anything over 8 ms is timed under its own name.
        val looper = android.os.Looper.getMainLooper()
        var taskStart = 0L
        looper.setMessageLogging { line ->
            if (line.startsWith(">")) taskStart = System.nanoTime()
            else if (taskStart != 0L && PerfProbe.active) {
                val ns = System.nanoTime() - taskStart
                if (ns > STALL_NS) StallNames.of(line)?.let { PerfProbe.addTime("Stall $it", ns) }
            }
        }
        onDispose {
            looper.setMessageLogging(null)
            runCatching { window?.removeOnFrameMetricsAvailableListener(listener) }
            if (total > 0) {
                val (probeCounts, probeNanos) = PerfProbe.drain()
                performance.recordFrames(
                    PerformanceLog.FrameCounts(
                        total, slow, HashMap(causes), gestureTotal, gestureSlow, HashMap(gestureCauses),
                        probeCounts, probeNanos,
                    ),
                )
            }
        }
    }
}

private const val STALL_NS = 8_000_000L

/** A short name for the main-thread task in a Looper log line, or null for drawing frames (timed separately). */
internal object StallNames {
    fun of(line: String): String? {
        // "<<<<< Finished to Handler (android.view.Choreographer$FrameHandler) {..} com.example.Task@1a2b"
        if ("Choreographer" in line) return null
        val handler = line.substringAfter("(", "").substringBefore(")").substringAfterLast('.')
        val callback = line.substringAfter("} ", "").substringBefore('@').substringBefore(':').trim().substringAfterLast('.')
        return listOf(handler, callback).filter { it.isNotEmpty() && it != "null" }.joinToString("/").ifEmpty { null }
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Current zoom as a percentage; tapping it goes to 100%. Recomposes on its own during a pinch. */
@Composable
private fun ZoomLabel(viewport: State<Viewport?>) {
    Text(viewport.value?.let { "${(it.zoom * 100).roundToInt()}%" } ?: "", style = MaterialTheme.typography.labelLarge)
}

/** FrameMetrics stages and the plain names shown in Settings → Performance. */
private val FrameStages: List<Pair<Int, String>> = buildList {
    add(android.view.FrameMetrics.UNKNOWN_DELAY_DURATION to "Waiting")
    add(android.view.FrameMetrics.INPUT_HANDLING_DURATION to "Touch handling")
    add(android.view.FrameMetrics.ANIMATION_DURATION to "Screen rebuild")
    add(android.view.FrameMetrics.LAYOUT_MEASURE_DURATION to "Layout")
    add(android.view.FrameMetrics.DRAW_DURATION to "Drawing")
    add(android.view.FrameMetrics.SYNC_DURATION to "Photo upload")
    add(android.view.FrameMetrics.COMMAND_ISSUE_DURATION to "GPU commands")
    add(android.view.FrameMetrics.SWAP_BUFFERS_DURATION to "Display swap")
    if (android.os.Build.VERSION.SDK_INT >= 31) add(android.view.FrameMetrics.GPU_DURATION to "GPU")
}

/** A separate recomposition scope for the open panel, so its per-frame updates stay inside it. */
@Composable
private fun PanelHost(content: @Composable () -> Unit) {
    SideEffect { PerfProbe.count("Panel rebuild") }
    // The marks are for the toolbar: inside a panel each control already shows its own value.
    CompositionLocalProvider(com.insula.gramtools.core.ui.LocalToolsInUse provides emptySet(), content = content)
}

/**
 * Carousel navigation, floating over the canvas: previous and next slide, the current slide
 * (tap to fit it), and zoom to the selection. Reads the viewport itself, so panning updates only it.
 */
@Composable
private fun SlideNavigator(
    slideCount: Int,
    viewport: State<Viewport?>,
    vm: EditorViewModel,
    hasSelection: Boolean,
    stripShown: Boolean = false,
    onToggleStrip: (() -> Unit)? = null,
    modifier: Modifier,
) {
    val current = vm.slideAtCenter(viewport.value)
    Surface(
        modifier = modifier,
        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 6.dp,
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // Slide arrows only when there are slides to move between; fit and zoom on every design.
            if (slideCount > 1) {
                GtIconButton(UiR.drawable.gt_chevron_left, "Previous slide", vm::previousSlide, enabled = current > 0)
                TextButton(onClick = { vm.fitSlide(current) }) {
                    Text("${current + 1} / $slideCount", style = MaterialTheme.typography.labelLarge)
                }
                GtIconButton(UiR.drawable.gt_chevron_right, "Next slide", vm::nextSlide, enabled = current < slideCount - 1)
            }
            GtIconButton(UiR.drawable.gt_fit_page, "Fit this slide", { vm.fitSlide(current) })
            if (slideCount > 1) GtIconButton(UiR.drawable.gt_fit_screen, "Show all slides", vm::fit)
            if (hasSelection) GtIconButton(UiR.drawable.gt_center_focus_strong, "Zoom to selection", vm::zoomToSelection)
            onToggleStrip?.let { GtToggleButton(UiR.drawable.gt_view_carousel, if (stripShown) "Hide slides" else "Show slides", stripShown, onCheckedChange = { _ -> it() }) }
        }
    }
}

/**
 * Crop mode: the parts of the photo outside the frame, drawn faintly, so you can see what you're
 * trimming or can reveal. Editor-only; never exported.
 */
@android.annotation.SuppressLint("UseKtx")
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCropGhost(
    project: Project,
    id: String,
    v: Viewport,
    images: com.insula.gramtools.core.render.ImageSource,
) {
    val node = project.findNode(id) as? com.insula.gramtools.core.model.ImageNode ?: return
    val asset = project.assets[node.assetId] ?: return
    val m = project.localToArtboard(id) ?: return
    val c = node.crop
    val photoW = node.size.width / c.width
    val photoH = node.size.height / c.height
    val bitmap = images.bitmap(asset, (photoW * v.zoom).toInt().coerceAtLeast(1), (photoH * v.zoom).toInt().coerceAtLeast(1)) ?: return
    val full = android.graphics.RectF(-c.left * photoW, -c.top * photoH, (1f - c.left) * photoW, (1f - c.top) * photoH)
    drawIntoCanvas { canvas ->
        val n = canvas.nativeCanvas
        val count = n.save()
        n.translate(v.panX, v.panY)
        n.scale(v.zoom, v.zoom)
        n.concat(android.graphics.Matrix().apply {
            setValues(floatArrayOf(m.a.toFloat(), m.c.toFloat(), m.tx.toFloat(), m.b.toFloat(), m.d.toFloat(), m.ty.toFloat(), 0f, 0f, 1f))
        })
        n.clipOutRect(0f, 0f, node.size.width, node.size.height)
        // Mirror like the renderer does for flipped photos.
        n.scale(if (node.flipX) -1f else 1f, if (node.flipY) -1f else 1f, node.size.width / 2f, node.size.height / 2f)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { alpha = 90 }
        n.drawBitmap(bitmap, null, full, paint)
        paint.alpha = 160
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 1.5f / v.zoom
        paint.color = android.graphics.Color.WHITE
        n.drawRect(full, paint)
        n.restoreToCount(count)
    }
}

/** Gradient handles on the canvas: a line between them, white dots with a dark ring. Editor-only. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGradientHandles(
    project: Project,
    target: GradientTarget,
    v: Viewport,
    style: OverlayStyle,
) {
    val fill = GradientHandles.fillOf(project, target) ?: return
    val area = GradientHandles.areaOf(project, target) ?: return
    val pts = GradientHandles.handles(fill, area.w, area.h).map { v.toScreen(area.toArtboard.map(it.local)) }
    if (pts.isEmpty()) return
    if (pts.size == 2) {
        drawLine(androidx.compose.ui.graphics.Color.White, Offset(pts[0].x, pts[0].y), Offset(pts[1].x, pts[1].y), style.strokePx * 2.2f)
        drawLine(androidx.compose.ui.graphics.Color(0xFF141418), Offset(pts[0].x, pts[0].y), Offset(pts[1].x, pts[1].y), style.strokePx)
    }
    pts.forEach { p ->
        drawCircle(androidx.compose.ui.graphics.Color.White, style.handleRadiusPx * 1.35f, Offset(p.x, p.y))
        drawCircle(androidx.compose.ui.graphics.Color(0xFF141418), style.handleRadiusPx * 1.35f, Offset(p.x, p.y), style = Stroke(style.strokePx * 1.4f))
    }
}

/**
 * Blur tool markers on the photo: motion direction, zoom center with spokes, or the tilt-shift
 * sharp band with its blurred areas shaded. Editor-only.
 */
/** The points of an arrow's drawn path, joined by a faint line, as grab handles. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawArrowPoints(project: Project, id: String, v: Viewport, style: OverlayStyle, drawing: Boolean) {
    if (drawing) return // the finger is drawing a new path
    val node = project.findNode(id) as? com.insula.gramtools.core.model.ShapeNode ?: return
    val a = node.arrow ?: return
    if (!a.usesPath) return
    val m = project.localToArtboard(id) ?: return
    val pts = a.points.map { p -> v.toScreen(m.map(Vec2(p.x * node.size.width, p.y * node.size.height))).let { Offset(it.x, it.y) } }
    for (i in 0 until pts.size - 1) drawLine(style.accent.copy(alpha = 0.5f), pts[i], pts[i + 1], style.strokePx, pathEffect = style.dash)
    val r = style.handleRadiusPx * 1.1f
    pts.forEachIndexed { i, p ->
        val end = i == 0 || i == pts.lastIndex
        drawCircle(if (end) style.accent else style.handleFill, if (end) r * 1.15f else r, p)
        drawCircle(style.accent, if (end) r * 1.15f else r, p, style = Stroke(style.strokePx * 1.5f))
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBlurGuides(project: Project, id: String, v: Viewport, style: OverlayStyle) {
    val node = project.findNode(id) as? com.insula.gramtools.core.model.ImageNode ?: return
    val e = node.blur ?: return
    val m = project.localToArtboard(id) ?: return
    val w = node.size.width
    val h = node.size.height
    fun sp(x: Float, y: Float): Offset = v.toScreen(m.map(Vec2(x, y))).let { Offset(it.x, it.y) }
    val accent = style.accent
    val thin = style.strokePx
    when (e.type) {
        com.insula.gramtools.core.model.BlurType.MOTION -> {
            val r = Math.toRadians(e.angle.toDouble())
            val dx = kotlin.math.cos(r).toFloat()
            val dy = kotlin.math.sin(r).toFloat()
            val len = minOf(w, h) * 0.35f
            // Streak lines across the photo show the direction.
            for (k in -2..2) {
                val ox = -dy * k * h * 0.15f
                val oy = dx * k * h * 0.15f
                drawLine(accent.copy(alpha = 0.45f), sp(w / 2 - dx * len + ox, h / 2 - dy * len + oy), sp(w / 2 + dx * len + ox, h / 2 + dy * len + oy), thin, pathEffect = style.dash)
            }
            drawLine(accent, sp(w / 2, h / 2), sp(w / 2 + dx * len, h / 2 + dy * len), thin * 2)
        }
        com.insula.gramtools.core.model.BlurType.ZOOM -> {
            val cx = e.center.x * w
            val cy = e.center.y * h
            val reach = maxOf(w, h) * 0.45f
            for (i in 0 until 12) {
                val a = i * Math.PI / 6
                val ex = cx + (kotlin.math.cos(a) * reach).toFloat()
                val ey = cy + (kotlin.math.sin(a) * reach).toFloat()
                drawLine(accent.copy(alpha = 0.45f), sp(cx + (ex - cx) * 0.25f, cy + (ey - cy) * 0.25f), sp(ex, ey), thin, pathEffect = style.dash)
            }
        }
        com.insula.gramtools.core.model.BlurType.TILT_SHIFT -> {
            // A band at any angle: shade the blurred sides, outline the sharp band, all clipped to the photo.
            val (c, d, n) = BlurHandles.band(e, w, h)
            val half = e.focusSize * h / 2f
            val long = w + h
            fun pt(across: Float, along: Float) = sp(c.x + n.x * across + d.x * along, c.y + n.y * across + d.y * along)
            val frame = androidx.compose.ui.graphics.Path().apply {
                sp(0f, 0f).let { moveTo(it.x, it.y) }
                sp(w, 0f).let { lineTo(it.x, it.y) }
                sp(w, h).let { lineTo(it.x, it.y) }
                sp(0f, h).let { lineTo(it.x, it.y) }
                close()
            }
            clipPath(frame) {
                listOf(-1f, 1f).forEach { side ->
                    val quad = androidx.compose.ui.graphics.Path().apply {
                        pt(side * half, -long).let { moveTo(it.x, it.y) }
                        pt(side * half, long).let { lineTo(it.x, it.y) }
                        pt(side * (half + long), long).let { lineTo(it.x, it.y) }
                        pt(side * (half + long), -long).let { lineTo(it.x, it.y) }
                        close()
                    }
                    drawPath(quad, accent.copy(alpha = 0.16f))
                    drawLine(accent, pt(side * half, -long), pt(side * half, long), thin * 1.5f)
                }
                drawLine(accent.copy(alpha = 0.6f), pt(0f, -long), pt(0f, long), thin, pathEffect = style.dash)
            }
            val along = minOf(w, h) * 0.3f * 1.4f
            drawLine(accent, sp(c.x, c.y), sp(c.x - d.x * along, c.y - d.y * along), thin * 1.5f)
        }
        com.insula.gramtools.core.model.BlurType.SOFT -> return
    }
    BlurHandles.handles(e, w, h).forEach { (_, p) ->
        val c = sp(p.x, p.y)
        drawCircle(style.handleFill, style.handleRadiusPx * 1.3f, c)
        drawCircle(accent, style.handleRadiusPx * 1.3f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(style.strokePx * 1.5f))
    }
}

/** True when this layer, or anything inside it, mixes with what's behind it. */
private fun com.insula.gramtools.core.model.Node.usesBlend(): Boolean =
    blend != com.insula.gramtools.core.model.BlendMode.NORMAL ||
        (this is com.insula.gramtools.core.model.GroupNode && children.any { it.usesBlend() })

/**
 * How the design is split while objects are dragged: top-level layers [lo]..[hi] hold every moving
 * object (and anything stacked between them); the rest is still.
 */
data class LayerSplit(val lo: Int, val hi: Int) {
    fun below(p: Project): Project = p.copy(layers = p.layers.subList(0, lo), subtitles = null)
    fun moving(p: Project): Project = p.copy(layers = p.layers.subList(lo, hi + 1), background = Clear, subtitles = null)
    fun above(p: Project): Project = p.copy(layers = p.layers.subList(hi + 1, p.layers.size), background = Clear)

    companion object {
        /** A see-through background, so stacked layers show what's below. */
        val Clear = com.insula.gramtools.core.model.Fill.Solid(com.insula.gramtools.core.model.Color(0))

        fun of(p: Project, selection: Set<String>): LayerSplit? {
            val indices = selection.mapNotNull { id ->
                val top = p.pathTo(id)?.firstOrNull()?.id ?: return@mapNotNull null
                p.layers.indexOfFirst { it.id == top }.takeIf { it >= 0 }
            }
            if (indices.isEmpty()) return null
            val lo = indices.min()
            // A layer with a blend mode (Overlay, Multiply...) mixes with what's behind it, so it can't
            // be drawn on its own: keep the whole design together when one moves or sits above.
            if (p.layers.subList(lo, p.layers.size).any { it.usesBlend() }) return null
            return LayerSplit(lo, indices.max())
        }
    }
}

/**
 * Brand text styles from the active kit: its heading and body fonts and role colors, tagged so
 * Apply brand keeps them in step with the kit later.
 */
/** What colors the open tool needs suggestions for. */
private fun colorPurposeFor(panel: Panel): com.insula.gramtools.core.editing.ColorTheory.Purpose = when (panel) {
    Panel.TEXT_COLOR, Panel.TEXT_STYLES -> com.insula.gramtools.core.editing.ColorTheory.Purpose.TEXT
    Panel.TEXT_BACKGROUND, Panel.TEXT_MARKER -> com.insula.gramtools.core.editing.ColorTheory.Purpose.BOX
    Panel.TEXT_OUTLINE, Panel.BORDER, Panel.TEXT_BOX_BORDER -> com.insula.gramtools.core.editing.ColorTheory.Purpose.LINE
    Panel.SHADOW, Panel.TEXT_SHADOW, Panel.TEXT_BOX_SHADOW -> com.insula.gramtools.core.editing.ColorTheory.Purpose.SHADOW
    Panel.BACKGROUND, Panel.COLLAGE_SPACING -> com.insula.gramtools.core.editing.ColorTheory.Purpose.BACKGROUND
    else -> com.insula.gramtools.core.editing.ColorTheory.Purpose.FILL
}

private fun brandTextStyles(kit: com.insula.gramtools.core.storage.BrandKit): List<Pair<String, com.insula.gramtools.core.model.TypeStyle>> {
    val roles = com.insula.gramtools.core.model.ColorRole.entries.associateWith { kit.roleColor(it) }
    // Text styles use the role color at full opacity: a see-through brand color (fine for an
    // overlay) would make the words invisible.
    fun fill(role: com.insula.gramtools.core.model.ColorRole, fallback: com.insula.gramtools.core.model.Color) =
        com.insula.gramtools.core.model.Fill.Solid(
            com.insula.gramtools.core.model.Color((roles[role] ?: fallback).argb or 0xFF000000.toInt()),
            role = role,
        )
    val heading = kit.headingFont.copy(role = com.insula.gramtools.core.model.FontRole.HEADING)
    val body = kit.bodyFont.copy(role = com.insula.gramtools.core.model.FontRole.BODY)
    val text = com.insula.gramtools.core.model.ColorRole.TEXT
    val black = com.insula.gramtools.core.model.Color.fromHex("#FF141418")
    return listOf(
        "Brand heading" to com.insula.gramtools.core.model.TypeStyle(font = heading, size = 120f, lineHeight = 1.0f, fill = fill(text, black)),
        "Brand subheading" to com.insula.gramtools.core.model.TypeStyle(font = heading, size = 64f, lineHeight = 1.15f, fill = fill(com.insula.gramtools.core.model.ColorRole.PRIMARY, black)),
        "Brand body" to com.insula.gramtools.core.model.TypeStyle(font = body, size = 40f, lineHeight = 1.45f, align = com.insula.gramtools.core.model.TextAlign.START, fill = fill(text, black)),
        "Brand caption" to com.insula.gramtools.core.model.TypeStyle(font = body, size = 28f, letterSpacing = 0.06f, fill = fill(com.insula.gramtools.core.model.ColorRole.SECONDARY, black)),
        "Brand button" to com.insula.gramtools.core.model.TypeStyle(
            font = heading, size = 44f, fill = fill(com.insula.gramtools.core.model.ColorRole.BACKGROUND, com.insula.gramtools.core.model.Color.White),
            background = com.insula.gramtools.core.model.TextBackground(roles[com.insula.gramtools.core.model.ColorRole.PRIMARY] ?: black, padding = 28f, cornerRadius = 48f),
        ),
    )
}

/** Dashed outlines on placeholders (sample text, photos with a sample): "this one gets replaced". */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPlaceholderOutlines(project: Project, v: Viewport, style: OverlayStyle) {
    fun visit(nodes: List<com.insula.gramtools.core.model.Node>) {
        nodes.forEach { n ->
            if (n is com.insula.gramtools.core.model.GroupNode) visit(n.children)
            val marked = (n is com.insula.gramtools.core.model.ImageNode && n.placeholder && project.assets[n.assetId] != null) ||
                (n is com.insula.gramtools.core.model.TextNode && n.placeholder)
            if (marked && !n.hidden) {
                val m = project.localToArtboard(n.id) ?: return@forEach
                fun sp(x: Float, y: Float) = v.toScreen(m.map(Vec2(x, y))).let { Offset(it.x, it.y) }
                val corners = listOf(sp(0f, 0f), sp(n.size.width, 0f), sp(n.size.width, n.size.height), sp(0f, n.size.height))
                corners.forEachIndexed { i, a ->
                    drawLine(style.accent, a, corners[(i + 1) % 4], style.strokePx * 1.5f, pathEffect = style.dash)
                }
            }
        }
    }
    visit(project.layers)
}

/**
 * The pan/zoom snapshot: at the first frame the view moves during a gesture, the design is drawn
 * once into a bitmap (the whole artboard when it fits within [MAX_PX], else the visible area plus
 * a screen of margin around it); afterwards each frame only draws that bitmap, moved and scaled.
 * Plain fields, not Compose state: it's private to the draw phase.
 */
class ViewSnapshot {
    private var startView: Viewport? = null
    private var bitmap: android.graphics.Bitmap? = null
    private var region: com.insula.gramtools.core.model.Rect? = null
    private val dst = android.graphics.RectF()
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

    /** True while the snapshot covers the screen and live layers should not draw. */
    var active = false
        private set

    fun reset() {
        startView = null
        bitmap = null
        region = null
        active = false
    }

    private var gesture = 0

    fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope, project: Project, v: Viewport, renderer: DocumentRenderer, gestureId: Int) {
        // A new pan/zoom gesture always starts from a fresh picture of the current design.
        if (gestureId != gesture) { reset(); gesture = gestureId }
        val start = startView ?: v.also { startView = it }
        if (v == start && bitmap == null) { active = false; return } // the view hasn't moved: an object drag, not a pan/zoom
        val w = scope.size.width
        val h = scope.size.height
        if (bitmap == null) create(project, v, w, h, renderer)
        val bmp = bitmap ?: run { active = false; return }
        val r = region ?: run { active = false; return }
        // Use it only while it covers everything on screen; otherwise draw live.
        val visible = v.visibleRegion(w, h, project.artboardRect())
        active = visible != null && visible.left >= r.left - 1f && visible.top >= r.top - 1f &&
            visible.right <= r.right + 1f && visible.bottom <= r.bottom + 1f
        if (!active) return
        dst.set(v.panX + r.left * v.zoom, v.panY + r.top * v.zoom, v.panX + r.right * v.zoom, v.panY + r.bottom * v.zoom)
        scope.drawIntoCanvas { it.nativeCanvas.drawBitmap(bmp, null, dst, paint) }
    }

    private fun create(project: Project, v: Viewport, w: Float, h: Float, renderer: DocumentRenderer) {
        val art = project.artboardRect()
        val whole = maxOf(art.width, art.height) * v.zoom <= MAX_PX
        val r = if (whole) art else {
            // The visible area plus one screen of margin on every side, within the artboard.
            val vis = v.visibleRegion(w, h, art) ?: return
            com.insula.gramtools.core.model.Rect(
                maxOf(art.left, vis.left - vis.width), maxOf(art.top, vis.top - vis.height),
                minOf(art.right, vis.right + vis.width), minOf(art.bottom, vis.bottom + vis.height),
            )
        }
        val scale = minOf(v.zoom, MAX_PX / maxOf(r.width, r.height))
        val bw = (r.width * scale).toInt().coerceAtLeast(1)
        val bh = (r.height * scale).toInt().coerceAtLeast(1)
        val bmp = runCatching { androidx.core.graphics.createBitmap(bw, bh) }.getOrNull() ?: return
        val c = android.graphics.Canvas(bmp)
        c.scale(scale, scale)
        renderer.render(c, project, r, pixelScale = scale, interactive = true)
        bitmap = bmp
        region = r
    }

    private companion object {
        const val MAX_PX = 2560f
    }
}
