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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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
        // A crash leaves a note on the phone; the next launch offers to share it. Then Android's usual handling.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            container.crashNotes.record(
                "${container.versionName} on Android ${android.os.Build.VERSION.RELEASE} (${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL})",
                thread.name, error,
            )
            previous?.uncaughtException(thread, error)
        }
    }

    /** Android wants memory back: photo and clip caches shrink (half when hidden, all in the background). */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> com.insula.gramtools.core.render.MemoryPressure.trim(severe = true)
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> com.insula.gramtools.core.render.MemoryPressure.trim(severe = false)
        }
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
    /** A note left by the last crash, offered for sharing on the next launch. */
    val crashNotes = com.insula.gramtools.core.storage.CrashNotes(app.filesDir)
    /** Saved templates: app-wide, offered in New project. */
    val templates = com.insula.gramtools.core.storage.Templates(app.filesDir)

    /** Photos and videos shared from another app, until they've found a design. */
    val shared = SharedMedia(app.packageName)

    /** Outlives screens, so final saves always complete. Runs on the main thread. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** Bundled fonts by family and weight; imported fonts by id (a deleted one falls back to Inter). */
    val typefaces = com.insula.gramtools.core.render.TypefaceSource {
        if (it.source == com.insula.gramtools.core.model.FontSource.IMPORTED) importedFonts.typeface(it.family)
        else fonts.typeface(it.family, it.weight, it.italic)
    }

    /** Makes photos and videos of designs; outlives screens, so leaving the editor doesn't stop it. */
    val exporter = com.insula.gramtools.core.export.Exporter(app, storage, typefaces, appScope)

    /** GramTools is in front of the person right now (an export that ends then says so on its own sheet). */
    @Volatile var onScreen = false

    init {
        // A video keeps being made when they switch apps: see ExportService.
        appScope.launch {
            exporter.state.map { it is com.insula.gramtools.core.export.ExportState.Working && it.video }
                .distinctUntilChanged().collect { if (it) ExportService.start(app) }
        }
    }

    /** Backs everything the user made up to one file, and restores from it; outlives screens too. */
    val backups = com.insula.gramtools.core.storage.Backups(
        app,
        com.insula.gramtools.core.storage.BackupFile(
            app.filesDir, storage, templates, brandKits,
            object : com.insula.gramtools.core.storage.BackupFonts {
                override fun files() = importedFonts.files()
                override fun add(file: File) = importedFonts.import(file.readBytes(), file.name) is com.insula.gramtools.core.fonts.ImportResult.Added
            },
        ),
        settings, appScope,
    )

    val performance: PerformanceLog? =
        if (BuildConfig.SHOW_PERFORMANCE) PerformanceLog(File(app.filesDir, "performance.json"), appScope) else null

    val isDebugBuild = app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0

    /** True until the first activity is created in this process (cold start). */
    var isColdStart = true

    /** The version and which build of it this is, as Settings and crash notes say it. */
    val versionName: String = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER})"

    /** Looks for newer versions; outlives screens, so a look isn't lost when Settings closes. */
    val updates = com.insula.gramtools.core.storage.Updates(settings, BuildConfig.VERSION_NAME, appScope)
}
