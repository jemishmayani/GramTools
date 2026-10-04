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
import kotlinx.serialization.Serializable

@Serializable object HomeRoute
@Serializable data class EditorRoute(val projectId: String)
@Serializable object SettingsRoute
@Serializable object LicensesRoute

@Composable
fun AppNavigation(container: AppContainer) {
    val nav = rememberNavController()
    NavHost(navController = nav, startDestination = HomeRoute) {
        composable<HomeRoute> {
            HomeScreen(
                storage = container.storage,
                perfLog = container.perfLog,
                onOpenProject = { id -> nav.navigate(EditorRoute(id)) { launchSingleTop = true } },
                onOpenSettings = { nav.navigate(SettingsRoute) { launchSingleTop = true } },
            )
        }
        composable<EditorRoute> { entry ->
            EditorScreen(
                projectId = entry.toRoute<EditorRoute>().projectId,
                storage = container.storage,
                sessionLock = container.sessionLock,
                appScope = container.appScope,
                perfLog = container.perfLog,
                performance = container.performance,
                onBack = { nav.popBackStack() },
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(
                settings = container.settings,
                versionName = container.versionName,
                perfLog = container.perfLog,
                performance = container.performance,
                isDebugBuild = container.isDebugBuild,
                onOpenLicenses = { nav.navigate(LicensesRoute) { launchSingleTop = true } },
                onBack = { nav.popBackStack() },
            )
        }
        composable<LicensesRoute> {
            LicensesScreen(onBack = { nav.popBackStack() })
        }
    }
}
