package com.insula.gramtools

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import com.insula.gramtools.core.storage.AppSettings
import com.insula.gramtools.core.storage.PerformanceLog
import java.io.File
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.storage.SessionLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class GramToolsApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build(),
            )
        }
        container = AppContainer(this)
    }
}

/** Manual dependency wiring: one instance of each shared object. */
class AppContainer(app: Application) {
    val storage = ProjectStorage(app.filesDir)
    val sessionLock = SessionLock(app.filesDir)
    val settings = AppSettings.create(app)
    /** Bundled font library; the manifest loads on first use. */
    val fonts = com.insula.gramtools.core.fonts.FontLibrary(app.assets)
    /** The user's own fonts, kept privately in app storage. */
    val importedFonts = com.insula.gramtools.core.fonts.ImportedFonts(app.filesDir)
    /** Brand Kits: app-wide, the active one used throughout the editor. */
    val brandKits = com.insula.gramtools.core.storage.BrandKits(app.filesDir)
    /** Saved templates: app-wide, offered in New project. */
    val templates = com.insula.gramtools.core.storage.Templates(app.filesDir)

    /** Outlives screens, so final saves always complete. Runs on the main thread. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Bundled fonts by family and weight; imported fonts by id (a deleted one falls back to Inter). */
    val typefaces = com.insula.gramtools.core.render.TypefaceSource {
        if (it.source == com.insula.gramtools.core.model.FontSource.IMPORTED) importedFonts.typeface(it.family)
        else fonts.typeface(it.family, it.weight, it.italic)
    }

    /** Makes photos and videos of designs; outlives screens, so leaving the editor doesn't stop it. */
    val exporter = com.insula.gramtools.core.export.Exporter(app, storage, typefaces, appScope)

    val performance: PerformanceLog? =
        if (BuildConfig.SHOW_PERFORMANCE) PerformanceLog(File(app.filesDir, "performance.json"), appScope) else null

    val isDebugBuild = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** True until the first activity is created in this process (cold start). */
    var isColdStart = true

    val versionName: String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull() ?: "?"
}
