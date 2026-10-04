package com.insula.gramtools

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import com.insula.gramtools.core.storage.AppSettings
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

    /** Outlives screens, so final saves always complete. Runs on the main thread. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val versionName: String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull() ?: "?"
}
