package it.trenilive.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import it.trenilive.MainActivity
import it.trenilive.R
import it.trenilive.api.TreniRepository
import it.trenilive.data.AppPrefs
import it.trenilive.domain.TrainRef
import it.trenilive.domain.TrainStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps the favourite trains up to date in an ongoing notification, so they can be followed
 * with the app closed. Polls every [POLL_INTERVAL_MS]; the notification's Refresh action polls at once.
 */
class TrackingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wakeups = Channel<Unit>(Channel.CONFLATED)
    private var loop: Job? = null
    private var lines: List<String> = emptyList()
    private lateinit var repo: TreniRepository
    private lateinit var prefs: AppPrefs

    override fun onCreate() {
        super.onCreate()
        repo = TreniRepository()
        prefs = AppPrefs(this)
        val manager = getSystemService(NotificationManager::class.java)
        // Channel importance can't change once created, so the old low-importance channel is removed.
        manager.deleteNotificationChannel(OLD_CHANNEL_ID)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }
        // Must be called promptly after a foreground start, so it comes before the poll.
        startForeground(NOTIFICATION_ID, buildNotification())
        val running = loop
        if (running == null || !running.isActive) loop = scope.launch { pollUntilEmpty() } else wakeups.trySend(Unit)
        return START_NOT_STICKY
    }

    /** Android 15 caps how long a dataSync service may run per day; stop before the system kills it. */
    override fun onTimeout(startId: Int) {
        stopTracking()
    }

    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun pollUntilEmpty() {
        while (true) {
            val trains = prefs.favouriteTrains()
            if (trains.isEmpty()) {
                stopTracking()
                return
            }
            val results = coroutineScope {
                trains.map { ref -> async { ref to runCatching { repo.trainStatus(ref) } } }.map { it.await() }
            }
            lines = results.map { (ref, result) -> describe(ref, result.getOrNull()) }
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
            withTimeoutOrNull(POLL_INTERVAL_MS) { wakeups.receive() }
        }
    }

    private fun stopTracking() {
        prefs.setNotificationEnabled(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun describe(ref: TrainRef, status: TrainStatus?): String {
        val destination = status?.destination?.let { " → $it" }.orEmpty()
        val state = when {
            status == null -> getString(R.string.notif_failed)
            status.cancelled -> getString(R.string.train_cancelled)
            status.delayMin == null -> getString(R.string.not_available)
            status.delayMin <= 0 -> getString(R.string.delay_on_time)
            else -> getString(R.string.delay_minutes, status.delayMin)
        }
        val lastSeen = status?.lastStation?.let { " · " + getString(R.string.notif_last_seen, it) }.orEmpty()
        return "${ref.number}$destination · $state$lastSeen"
    }

    private fun buildNotification(): Notification {
        val text = lines.ifEmpty { listOf(getString(R.string.notif_loading)) }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_train)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text.joinToString("\n")))
            .setContentIntent(
                PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.notif_refresh), actionIntent(ACTION_REFRESH, 1))
            .addAction(0, getString(R.string.notif_stop), actionIntent(ACTION_STOP, 2))
            .build()
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent = PendingIntent.getService(
        this,
        requestCode,
        Intent(this, TrackingService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val ACTION_START = "it.trenilive.tracking.START"
        private const val ACTION_REFRESH = "it.trenilive.tracking.REFRESH"
        private const val ACTION_STOP = "it.trenilive.tracking.STOP"
        private const val CHANNEL_ID = "tracked_trains_default"
        private const val OLD_CHANNEL_ID = "tracked_trains"
        private const val NOTIFICATION_ID = 1
        private const val POLL_INTERVAL_MS = 2 * 60_000L

        /** Starts tracking, or, when already running, updates the list and polls now. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, TrackingService::class.java).setAction(ACTION_START))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, TrackingService::class.java).setAction(ACTION_STOP))
        }
    }
}
