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
import it.trenilive.data.withAppLanguage
import it.trenilive.domain.TrainRef
import it.trenilive.domain.TrainStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps the tracked trains up to date, one ongoing notification per train, so they can be followed
 * with the app closed. Polls every [POLL_INTERVAL_MS]; each notification's Refresh action polls at once.
 */
class TrackingService : Service() {
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base.withAppLanguage())
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val wakeups = Channel<Unit>(Channel.CONFLATED)
    private val results = ConcurrentHashMap<TrainRef, Result<TrainStatus>>()
    private var loop: Job? = null
    private var foreground = false
    private lateinit var repo: TreniRepository
    private lateinit var prefs: AppPrefs
    private lateinit var manager: NotificationManager

    override fun onCreate() {
        super.onCreate()
        repo = TreniRepository()
        prefs = AppPrefs(this)
        manager = getSystemService(NotificationManager::class.java)
        // Channel importance can't change once created, so the old low-importance channel is removed.
        manager.deleteNotificationChannel(OLD_CHANNEL_ID)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A foreground start must be followed by startForeground promptly, so placeholder until a train is posted.
        if (!foreground) {
            startForeground(FALLBACK_ID, fallbackNotification())
            foreground = true
        }
        when (intent?.action) {
            ACTION_UNTRACK -> untrack(intent)
            ACTION_REFRESH -> wakeups.trySend(Unit)
        }
        if (!sync()) return START_NOT_STICKY
        val running = loop
        if (running == null || !running.isActive) loop = scope.launch { pollLoop() } else wakeups.trySend(Unit)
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

    private suspend fun pollLoop() {
        while (true) {
            coroutineScope {
                prefs.trackedTrains().map { ref ->
                    async { results[ref] = runCatching { repo.trainStatus(ref) } }
                }.awaitAll()
            }
            if (!sync()) return
            withTimeoutOrNull(POLL_INTERVAL_MS) { wakeups.receive() }
        }
    }

    /**
     * Posts one notification per tracked train, and removes notifications of trains no longer tracked.
     * Returns false when nothing is tracked, after stopping the service.
     */
    @Synchronized
    private fun sync(): Boolean {
        val tracked = prefs.trackedTrains()
        tracked.forEachIndexed { index, ref ->
            val notification = buildNotification(ref)
            // The first train carries the foreground notification; the others are plain ongoing notifications.
            if (index == 0) startForeground(notificationId(ref), notification) else manager.notify(notificationId(ref), notification)
        }
        val wanted = tracked.map { notificationId(it) }.toSet()
        manager.activeNotifications
            .filter { it.id !in wanted && (it.id == FALLBACK_ID || it.id >= ID_BASE) }
            .forEach { manager.cancel(it.id) }
        if (tracked.isEmpty()) {
            stopTracking()
            return false
        }
        return true
    }

    /** Removes one train from the tracked list, from its notification's Stop action. */
    private fun untrack(intent: Intent) {
        val number = intent.getStringExtra(EXTRA_NUMBER) ?: return
        val origin = intent.getStringExtra(EXTRA_ORIGIN) ?: return
        val departure = intent.getLongExtra(EXTRA_DEPARTURE, 0L)
        val ref = TrainRef(number, origin, departure)
        prefs.saveTrackedTrains(prefs.trackedTrains() - ref)
        results.remove(ref)
    }

    private fun stopTracking() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    private fun buildNotification(ref: TrainRef): Notification {
        val result = results[ref]
        val title = listOfNotNull(ref.number, result?.getOrNull()?.destination).joinToString(" → ")
        val text = when {
            result == null -> getString(R.string.notif_loading)
            result.isFailure -> getString(R.string.notif_failed)
            else -> describe(result.getOrThrow())
        }
        val origin = result?.getOrNull()?.origin
        val expanded = listOfNotNull(text, origin?.let { getString(R.string.notif_from, it) }).joinToString("\n")
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notify_train)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(expanded))
            .setContentIntent(openTrainIntent(ref))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.notif_refresh), actionIntent(ACTION_REFRESH, REFRESH_REQUEST_CODE))
            .addAction(0, getString(R.string.notif_stop), untrackIntent(ref))
            // A swipe-away also untracks the train, so its bell turns off.
            .setDeleteIntent(untrackIntent(ref))
            .build()
    }

    private fun fallbackNotification(): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notify_train)
        .setContentTitle(getString(R.string.notif_title))
        .setOngoing(true)
        .build()

    private fun describe(status: TrainStatus): String {
        val delay = when {
            status.cancelled -> getString(R.string.train_cancelled)
            status.delayMin == null -> getString(R.string.not_available)
            // Same wording as DelayChip, so an arrived train doesn't read "on time".
            status.arrived && status.delayMin < 0 -> getString(R.string.delay_early, status.delayMin)
            status.delayMin <= 0 -> getString(R.string.delay_on_time)
            else -> getString(R.string.delay_minutes, status.delayMin)
        }
        val state = if (status.arrived) getString(R.string.arrived_with_delay, getString(R.string.arrived), delay) else delay
        val lastSeen = status.lastStation?.let { " · " + getString(R.string.notif_last_seen, it) }.orEmpty()
        return "$state$lastSeen"
    }

    /** Each train's notification has its own request code, so its Stop action carries that train's extras. */
    private fun notificationId(ref: TrainRef): Int = ID_BASE + (ref.hashCode() and 0x0FFFFFFF)

    /** Opens the app on this train's map, so the intent carries the train's ref. */
    private fun openTrainIntent(ref: TrainRef): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .putExtra(EXTRA_NUMBER, ref.number)
            .putExtra(EXTRA_ORIGIN, ref.originCode)
            .putExtra(EXTRA_DEPARTURE, ref.departureMillis)
        return PendingIntent.getActivity(this, notificationId(ref), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun untrackIntent(ref: TrainRef): PendingIntent {
        val intent = Intent(this, TrackingService::class.java)
            .setAction(ACTION_UNTRACK)
            .putExtra(EXTRA_NUMBER, ref.number)
            .putExtra(EXTRA_ORIGIN, ref.originCode)
            .putExtra(EXTRA_DEPARTURE, ref.departureMillis)
        return PendingIntent.getService(this, notificationId(ref), intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun actionIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, TrackingService::class.java).setAction(action)
        return PendingIntent.getService(this, requestCode, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        private const val ACTION_START = "it.trenilive.tracking.START"
        private const val ACTION_REFRESH = "it.trenilive.tracking.REFRESH"
        private const val ACTION_UNTRACK = "it.trenilive.tracking.UNTRACK"
        internal const val EXTRA_NUMBER = "number"
        internal const val EXTRA_ORIGIN = "origin"
        internal const val EXTRA_DEPARTURE = "departure"
        private const val CHANNEL_ID = "tracked_trains_default"
        private const val OLD_CHANNEL_ID = "tracked_trains"
        private const val FALLBACK_ID = 1
        private const val REFRESH_REQUEST_CODE = 2
        private const val ID_BASE = 100
        private const val POLL_INTERVAL_MS = 2 * 60_000L

        /** Starts the service for the tracked trains, or, when already running, updates them and polls now. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, TrackingService::class.java).setAction(ACTION_START))
        }
    }
}
