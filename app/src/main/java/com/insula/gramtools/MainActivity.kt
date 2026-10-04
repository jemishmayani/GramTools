package com.insula.gramtools

import android.graphics.Color
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.insula.gramtools.core.storage.ThemeMode
import com.insula.gramtools.core.ui.GramToolsTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        val container = (application as GramToolsApp).container
        if (container.isColdStart && savedInstanceState == null) {
            container.performance?.let { measureColdStart(it::recordColdStart) }
        }
        container.isColdStart = false

        setContent {
            val mode by container.settings.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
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
            GramToolsTheme(darkTheme = dark) {
                AppNavigation(container)
            }
        }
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
