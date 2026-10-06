package com.insula.gramtools

import androidx.compose.runtime.Composable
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
@Serializable data class EditorRoute(val projectId: String)
@Serializable object SettingsRoute
@Serializable object LicensesRoute
@Serializable object BrandKitsRoute

@Composable
fun AppNavigation(container: AppContainer) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreen(
                storage = container.storage,
                fonts = container.fonts,
                importedFonts = container.importedFonts,
                templates = container.templates,
                onOpenProject = { id -> nav.navigate(EditorRoute(id)) { launchSingleTop = true } },
                onOpenSettings = { nav.navigate(SettingsRoute) { launchSingleTop = true } },
                onOpenBrandKits = { nav.navigate(BrandKitsRoute) { launchSingleTop = true } },
            )
        }
        composable<EditorRoute> { entry ->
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
                onBack = { nav.popBackStack() },
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(
                settings = container.settings,
                versionName = container.versionName,
                performance = container.performance,
                isDebugBuild = container.isDebugBuild,
                onCreateTestProject = { texts ->
                    container.appScope.launch {
                        val project = (if (texts) PerfTestProject.createText(System.currentTimeMillis()) else PerfTestProject.create(System.currentTimeMillis()))
                        withContext(Dispatchers.IO) { container.storage.save(project) }
                        nav.navigate(EditorRoute(project.id)) { launchSingleTop = true }
                    }
                },
                onOpenLicenses = { nav.navigate(LicensesRoute) { launchSingleTop = true } },
                onBack = { nav.popBackStack() },
            )
        }
        composable<BrandKitsRoute> {
            com.insula.gramtools.feature.settings.BrandKitsScreen(container.brandKits, container.fonts, onBack = { nav.popBackStack() })
        }
        composable<LicensesRoute> {
            LicensesScreen(fonts = container.fonts, onBack = { nav.popBackStack() })
        }
    }
}
