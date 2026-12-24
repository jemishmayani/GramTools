package com.insula.gramtools

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.insula.gramtools.core.export.ExportState
import com.insula.gramtools.core.ui.R as UiR
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps GramTools running while a video is made, so the person can switch apps or lock the phone.
 * The Exporter does the work and doesn't know about this: the service only shows how far it is, in
 * the notification Android asks for, and says when it's done if GramTools isn't on screen.
 */
class ExportService : Service() {
    private val container get() = (application as GramToolsApp).container
    private var showing: Job? = null
    private var awake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android wants the notification within seconds of every start, whatever happens next.
        val shown = runCatching { ServiceCompat.startForeground(this, WORKING, working(container.exporter.state.value), type()) }.isSuccess
        if (intent?.action == CANCEL) container.exporter.cancel()
        if (!shown) {
            // Not allowed right now: the export goes on as it would without this.
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (awake == null) {
            // A locked phone would otherwise put the processor to sleep halfway through a frame.
            awake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GramTools:export")
                ?.apply { setReferenceCounted(false); acquire(LONGEST_MS) }
        }
        showing?.cancel()
        showing = container.appScope.launch { follow(startId) }
        return START_NOT_STICKY
    }

    /** Shows the progress until the export ends, then says how it went. */
    private suspend fun follow(startId: Int) {
        val state = container.exporter.state
        state.takeWhile { it is ExportState.Working }
            .map { (it as ExportState.Working).let { w -> percent(w) to minutesLeft(w) } }
            .distinctUntilChanged().conflate()
            .collect {
                notifications(this@ExportService)?.notify(WORKING, working(state.value))
                // Android drops updates that come too fast.
                delay(UPDATE_MS)
            }
        val end = state.first { it !is ExportState.Working }
        ServiceCompat.stopForeground(this@ExportService, ServiceCompat.STOP_FOREGROUND_REMOVE)
        if (!container.onScreen) ended(end)?.let { notifications(this@ExportService)?.notify(ENDED, it) }
        stopSelf(startId)
    }

    /** Android's own limit on how long this may take (hours). The export goes on for as long as the app is left running. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        showing?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        showing?.cancel()
        awake?.takeIf { it.isHeld }?.release()
        awake = null
        super.onDestroy()
    }

    private fun working(state: ExportState): Notification {
        val w = state as? ExportState.Working
        val builder = NotificationCompat.Builder(this, WORKING_CHANNEL)
            .setSmallIcon(UiR.drawable.gt_movie)
            .setContentTitle(if (w != null && w.done >= w.total) "Finishing your video" else "Making your video")
            .setContentIntent(open())
            .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "Cancel", PendingIntent.getService(this, 1, Intent(this, ExportService::class.java).setAction(CANCEL), PendingIntent.FLAG_IMMUTABLE))
        if (w == null || w.done >= w.total) return builder.setProgress(0, 0, true).build()
        val left = minutesLeft(w)?.let { if (it <= 1) " · about a minute left" else " · about $it minutes left" } ?: ""
        return builder.setContentText("${percent(w)}%$left").setProgress(100, percent(w), false).build()
    }

    private fun ended(state: ExportState): Notification? {
        val (title, words) = when (state) {
            is ExportState.Finished -> when {
                state.warning != null -> state.message to state.warning.orEmpty()
                state.files.isNotEmpty() -> state.message to "Open GramTools to share it."
                else -> state.message to ""
            }
            is ExportState.Failed -> "Your video couldn't be made" to state.message
            else -> return null
        }
        return NotificationCompat.Builder(this, ENDED_CHANNEL)
            .setSmallIcon(UiR.drawable.gt_movie)
            .setContentTitle(title)
            .apply { if (words.isNotEmpty()) setContentText(words).setStyle(NotificationCompat.BigTextStyle().bigText(words)) }
            .setContentIntent(open()).setAutoCancel(true)
            .build()
    }

    /** Back to GramTools as it was left. */
    private fun open(): PendingIntent? = packageManager.getLaunchIntentForPackage(packageName)?.let {
        PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    companion object {
        private const val CANCEL = "com.insula.gramtools.CANCEL_EXPORT"
        private const val WORKING_CHANNEL = "making"
        private const val ENDED_CHANNEL = "made"
        private const val WORKING = 1
        const val ENDED = 2
        private const val UPDATE_MS = 1_000L
        /** The phone isn't kept awake longer than this, however slow the export. */
        private const val LONGEST_MS = 2 * 60 * 60_000L

        fun notifications(context: Context): NotificationManager? = context.getSystemService(NotificationManager::class.java)

        /** A video export has just begun (the app is on screen: they tapped the button). */
        fun start(context: Context) {
            notifications(context)?.createNotificationChannels(
                listOf(
                    NotificationChannel(WORKING_CHANNEL, "Videos being made", NotificationManager.IMPORTANCE_LOW),
                    NotificationChannel(ENDED_CHANNEL, "Finished videos", NotificationManager.IMPORTANCE_DEFAULT),
                ),
            )
            // Android can say no (a battery saver, say). The export still runs while GramTools is open.
            runCatching { ContextCompat.startForegroundService(context, Intent(context, ExportService::class.java)) }
        }

        private fun type(): Int = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            else -> 0
        }

        private fun percent(w: ExportState.Working): Int = (w.done * 100L / w.total.coerceAtLeast(1)).toInt().coerceIn(0, 100)

        private fun minutesLeft(w: ExportState.Working): Int? = w.etaMs?.let { ((it + 59_999L) / 60_000L).toInt() }
    }
}
