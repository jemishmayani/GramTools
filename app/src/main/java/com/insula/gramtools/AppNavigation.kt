package com.insula.gramtools

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.currentStateAsState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.insula.gramtools.feature.editor.EditorScreen
import com.insula.gramtools.feature.home.HomeScreen
import com.insula.gramtools.feature.settings.LicensesScreen
import com.insula.gramtools.feature.settings.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable data class EditorRoute(val projectId: String, val resize: Boolean = false)
@Serializable data class SettingsRoute(val backup: Boolean = false)
@Serializable object LicensesRoute
@Serializable object BrandKitsRoute
@Serializable data class CarouselPreviewRoute(val projectId: String)
@Serializable data class CarouselMakerRoute(val mode: String)

@Composable
fun AppNavigation(container: AppContainer) {
    val nav = rememberNavController()
    val typefaces = container.typefaces
    // A note from the last crash, if there was one: offered once on Home. Kept until answered, so
    // turning the phone doesn't lose it and coming back to Home doesn't offer it again.
    val shared by container.shared.waiting.collectAsState()
    var crashNote by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(container.crashNotes.take()) }
    // Quick, gentle screen changes: the new screen slides in a little while fading in (the default
    // was a slow 0.7 s fade that felt laggy).
    val ease = androidx.compose.animation.core.CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val enterSpec = androidx.compose.animation.core.tween<Float>(280, easing = ease)
    val slideSpec = androidx.compose.animation.core.tween<androidx.compose.ui.unit.IntOffset>(280, easing = ease)
    NavHost(
        navController = nav,
        startDestination = HomeRoute,
        enterTransition = {
            androidx.compose.animation.fadeIn(enterSpec) + androidx.compose.animation.slideInHorizontally(slideSpec) { it / 8 }
        },
        exitTransition = { androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(180)) },
        popEnterTransition = { androidx.compose.animation.fadeIn(enterSpec) },
        popExitTransition = {
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)) +
                androidx.compose.animation.slideOutHorizontally(slideSpec) { it / 8 }
        },
    ) {
        composable<HomeRoute> { entry ->
            OnlyWhenActive(entry) {
            HomeScreen(
                storage = container.storage,
                fonts = container.fonts,
                importedFonts = container.importedFonts,
                templates = container.templates,
                brandKits = container.brandKits,
                onOpenProject = { id -> nav.navigate(EditorRoute(id)) { launchSingleTop = true } },
                onResizeProject = { id -> nav.navigate(EditorRoute(id, resize = true)) { launchSingleTop = true } },
                exporter = container.exporter,
                crashNote = crashNote,
                onCrashNoteDone = { crashNote = null },
                settings = container.settings,
                restores = container.backups.restores,
                onOpenSettings = { nav.navigate(SettingsRoute()) { launchSingleTop = true } },
                onOpenBackup = { nav.navigate(SettingsRoute(backup = true)) { launchSingleTop = true } },
                onOpenBrandKits = { nav.navigate(BrandKitsRoute) { launchSingleTop = true } },
                shared = shared,
                onSharedDone = container.shared::dismiss,
                onAddSharedTo = { id ->
                    container.shared.choose()
                    nav.navigate(EditorRoute(id)) { launchSingleTop = true }
                },
                onMakeCarousel = { mode ->
                    // Photos shared from another app go along (from Home's own buttons there are none).
                    container.shared.choose()
                    nav.navigate(CarouselMakerRoute(mode)) { launchSingleTop = true }
                },
            )
            }
        }
        composable<EditorRoute> { entry ->
            OnlyWhenActive(entry) {
            var incoming by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(container.shared.take()) }
            EditorScreen(
                projectId = entry.toRoute<EditorRoute>().projectId,
                storage = container.storage,
                sessionLock = container.sessionLock,
                appScope = container.appScope,
                performance = container.performance,
                settings = container.settings,
                fonts = container.fonts,
                importedFonts = container.importedFonts,
                brandKits = container.brandKits,
                templates = container.templates,
                onPreview = { nav.navigate(CarouselPreviewRoute(entry.toRoute<EditorRoute>().projectId)) { launchSingleTop = true } },
                exporter = container.exporter,
                openResize = entry.toRoute<EditorRoute>().resize,
                shared = incoming,
                onSharedTaken = { incoming = emptyList() },
                onBack = { nav.popBackStack() },
            )
            }
        }
        composable<CarouselPreviewRoute> { entry ->
            OnlyWhenActive(entry) {
                com.insula.gramtools.feature.carousel.CarouselPreviewScreen(
                    projectId = entry.toRoute<CarouselPreviewRoute>().projectId,
                    storage = container.storage,
                    typefaces = typefaces,
                    onBack = { nav.popBackStack() },
                )
            }
        }
        composable<CarouselMakerRoute> { entry ->
            OnlyWhenActive(entry) {
                val kit by container.brandKits.active.collectAsState()
                val brand = kit?.let { k ->
                    com.insula.gramtools.core.editing.Brand(
                        colors = com.insula.gramtools.core.model.ColorRole.entries.mapNotNull { r -> k.roleColor(r)?.let { r to it } }.toMap(),
                        heading = k.headingFont, body = k.bodyFont,
                    )
                }
                val opened: (String) -> Unit = { id -> nav.navigate(EditorRoute(id)) { popUpTo<CarouselMakerRoute> { inclusive = true } } }
                if (entry.toRoute<CarouselMakerRoute>().mode == "text") {
                    com.insula.gramtools.feature.carousel.CarouselTextScreen(container.storage, brand, typefaces, onCreated = opened, onBack = { nav.popBackStack() })
                } else com.insula.gramtools.feature.carousel.CarouselMakerScreen(
                    mode = when (entry.toRoute<CarouselMakerRoute>().mode) {
                        "panorama" -> com.insula.gramtools.feature.carousel.CarouselMakerMode.PANORAMA
                        "reel" -> com.insula.gramtools.feature.carousel.CarouselMakerMode.REEL
                        else -> com.insula.gramtools.feature.carousel.CarouselMakerMode.PHOTO_DUMP
                    },
                    storage = container.storage,
                    settings = container.settings,
                    brand = brand,
                    typefaces = typefaces,
                    shared = androidx.compose.runtime.remember { container.shared.take() },
                    // The new carousel opens in the editor; Back from there goes Home, not to the maker.
                    onCreated = opened,
                    onBack = { nav.popBackStack() },
                )
            }
        }
        composable<SettingsRoute> { entry ->
            OnlyWhenActive(entry) {
            SettingsScreen(
                settings = container.settings,
                versionName = container.versionName,
                performance = container.performance,
                isDebugBuild = container.isDebugBuild,
                importedFonts = container.importedFonts,
                backups = container.backups,
                storage = container.storage,
                openBackup = entry.toRoute<SettingsRoute>().backup,
                onCreateTestProject = { texts ->
                    container.appScope.launch {
                        val project = (if (texts) PerfTestProject.createText(System.currentTimeMillis()) else PerfTestProject.create(System.currentTimeMillis()))
                        withContext(Dispatchers.IO) { container.storage.save(project) }
                        nav.navigate(EditorRoute(project.id)) { launchSingleTop = true }
                    }
                },
                onOpenLicenses = { nav.navigate(LicensesRoute) { launchSingleTop = true } },
                onOpenBrandKits = { nav.navigate(BrandKitsRoute) { launchSingleTop = true } },
                onBack = { nav.popBackStack() },
            )
            }
        }
        composable<BrandKitsRoute> { entry ->
            OnlyWhenActive(entry) {
                com.insula.gramtools.feature.settings.BrandKitsScreen(container.brandKits, container.fonts, onBack = { nav.popBackStack() })
            }
        }
        composable<LicensesRoute> { entry ->
            OnlyWhenActive(entry) { LicensesScreen(fonts = container.fonts, onBack = { nav.popBackStack() }) }
        }
    }
    // Shared while another screen was open: Home asks where it should go (a design that was open is saved as it closes).
    androidx.compose.runtime.LaunchedEffect(shared) {
        if (shared.isNotEmpty()) nav.popBackStack<HomeRoute>(inclusive = false)
    }
}

/**
 * Takes touches only while this screen is the active one. During the slide between screens the
 * leaving screen is still drawn; without this, a tap meant for the new screen could land on the
 * old one (e.g. on a Theme choice in Settings while going back Home), or press Back twice.
 */
@Composable
private fun OnlyWhenActive(entry: androidx.navigation.NavBackStackEntry, content: @Composable () -> Unit) {
    val state by entry.lifecycle.currentStateAsState()
    androidx.compose.foundation.layout.Box {
        content()
        if (!state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            androidx.compose.foundation.layout.Box(
                Modifier.matchParentSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() }
                    }
                },
            )
        }
    }
}
