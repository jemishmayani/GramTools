package com.insula.gramtools

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.export.ExportState
import com.insula.gramtools.core.storage.BackupState
import com.insula.gramtools.core.storage.ThemeMode
import com.insula.gramtools.core.ui.GramToolsTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val container = (application as GramToolsApp).container
        if (container.isColdStart && savedInstanceState == null) {
            container.performance?.let { measureColdStart(it::recordColdStart) }
        }
        container.isColdStart = false
        smoothestScreen()
        // Not again when the phone is only turned: what was shared then has been dealt with.
        if (savedInstanceState == null) container.shared.receive(intent)

        setContent {
            val mode by container.settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.LIGHT)
            val dark = when (mode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            DisposableEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            // The screen stays on while an export, backup or restore runs: a screen that turned off would stall it.
            LaunchedEffect(Unit) {
                combine(container.exporter.state, container.backups.state) { export, backup ->
                    export is ExportState.Working || backup is BackupState.Working
                }.distinctUntilChanged().collect { working ->
                    if (working) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
            GramToolsTheme(darkTheme = dark) {
                AppNavigation(container)
            }
        }
    }

    /**
     * Some phones run apps they don't know at 60 pictures a second on a 90 or 120 screen: this asks
     * for the most the screen has at the size it's set to. A screen that sets its own pace (Android
     * 15 and later) is left to do that.
     */
    private fun smoothestScreen() {
        val screen = androidx.core.content.ContextCompat.getDisplayOrDefault(this)
        if (Build.VERSION.SDK_INT >= 36 && screen.hasArrSupport()) return
        val now = screen.mode
        val best = screen.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }.maxByOrNull { it.refreshRate } ?: return
        if (best.refreshRate > now.refreshRate + 1f) window.attributes = window.attributes.apply { preferredDisplayModeId = best.modeId }
    }

    override fun onStart() {
        super.onStart()
        (application as GramToolsApp).container.onScreen = true
        // "Your video is saved" has been seen by coming back.
        ExportService.notifications(this)?.cancel(ExportService.ENDED)
    }

    override fun onStop() {
        (application as GramToolsApp).container.onScreen = false
        super.onStop()
    }

    /** Something shared while GramTools was already open. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        (application as GramToolsApp).container.shared.receive(intent)
    }

    /** Process start to first drawn frame, the same span adb's "TotalTime" reports. */
    private fun measureColdStart(record: (Long) -> Unit) {
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            private var done = false
            override fun onDraw() {
                if (done) return
                done = true
                content.post {
                    record(SystemClock.uptimeMillis() - Process.getStartUptimeMillis())
                    content.viewTreeObserver.removeOnDrawListener(this)
                }
            }
        })
    }
}
