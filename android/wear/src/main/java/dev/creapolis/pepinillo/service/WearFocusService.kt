package dev.creapolis.pepinillo.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import androidx.wear.tiles.TileService
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.tile.FocusTileService
import dev.creapolis.pepinillo.data.WearDataStore
import dev.creapolis.pepinillo.data.WearDayReset
import dev.creapolis.pepinillo.data.WearSnapshotStore
import dev.creapolis.pepinillo.data.WearTimerDisplay
import dev.creapolis.pepinillo.data.WearTimerState
import dev.creapolis.pepinillo.presentation.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Chronometer anchoring for the ongoing notification (P2: stale notification body).
 * `buildNotification` is only re-run when the timer state changes, so a static
 * content time freezes between pushes. These values let the system chronometer
 * tick the notification body instead.
 */
internal data class NotificationChronometer(
    val baseEpochMs: Long,
    val countDown: Boolean,
)

/**
 * Countdown modes anchor the chronometer at the phase end and count down; count-up
 * modes anchor at the phase start. Paused/idle/waiting states keep the static text
 * (their display time is genuinely frozen). Returns null when no chronometer applies.
 */
internal fun notificationChronometerFor(
    state: WearTimerState,
    nowMs: Long = System.currentTimeMillis(),
): NotificationChronometer? {
    if (state.status != "Running") return null
    return if (WearTimerDisplay.isCountUpMode(state.mode)) {
        state.phaseStartEpochMs
            .takeIf { it > 0L }
            ?.let { NotificationChronometer(baseEpochMs = it, countDown = false) }
    } else {
        state.phaseEndEpochMs
            // The system chronometer renders NEGATIVE once wall clock passes
            // its anchor. The phase-complete push can arrive late over the
            // Data Layer, so the countdown anchor is only used while it is
            // still in the future — after that the notification falls back to
            // the static (clamped-to-00:00) text until the real state lands
            // (#814 — the Wear twin of the iOS #785 lesson).
            .takeIf { it > nowMs }
            ?.let { NotificationChronometer(baseEpochMs = it, countDown = true) }
    }
}

class WearFocusService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var isStarted = false
    private var tileTickerStarted = false
    private var dayChangeReceiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        WearSnapshotStore.bootstrap(applicationContext)
        createNotificationChannel()
        // Mechanism B: system broadcast for date/time/timezone changes. Only
        // registered while this foreground service is alive (timer active).
        // Mirrors FocusTimerService.registerDayChangeReceiver() on the phone.
        registerDayChangeReceiver()
        // Mechanism C: backstop coroutine. ACTION_DATE_CHANGED is not in the
        // list of implicit broadcasts exempt from the background-delivery
        // restrictions on API 26+, so natural-midnight delivery is unreliable.
        // A 60s poll guarantees we still reset even if the broadcast is missed.
        startDayChangeBackstop()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        WearSnapshotStore.bootstrap(applicationContext)
        if (!isStarted) {
            isStarted = true
            startForegroundWithNotification()
            observeTimerState()
            startTileRefreshTicker()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = getString(R.string.notif_channel_focus_name)
            val descriptionText = getString(R.string.notif_channel_focus_desc)
            val importance = NotificationManager.IMPORTANCE_LOW
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
            }
            val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun startForegroundWithNotification() {
        val notification = buildNotification(WearDataStore.timerState.value)
        startForeground(NOTIFICATION_ID, notification)
    }

    private fun observeTimerState() {
        WearDataStore.timerState
            .onEach { timerState ->
                // Keep the Focus tile in step with every state change, including the
                // final transition to Idle right before the service stops itself.
                requestTileRefresh()
                if (!isForegroundServiceStatus(timerState.status)) {
                    stopSelf()
                } else {
                    val notification = buildNotification(timerState)
                    val notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                    notificationManager.notify(NOTIFICATION_ID, notification)
                }
            }
            .launchIn(serviceScope)
    }

    /**
     * Push a tile refresh so the countdown ticks between freshness intervals.
     * Best-effort: tiles are optional surfaces and must never crash the service.
     */
    private fun requestTileRefresh() {
        runCatching {
            TileService.getUpdater(applicationContext).requestUpdate(FocusTileService::class.java)
        }
    }

    /**
     * 5s ticker while the service is alive (timer active). The service only runs
     * for Running/Paused/WaitingForNext, so the ticker stops itself with it.
     */
    private fun startTileRefreshTicker() {
        if (tileTickerStarted) return
        tileTickerStarted = true
        serviceScope.launch {
            while (isActive) {
                delay(TILE_REFRESH_TICK_MS)
                val status = WearDataStore.timerState.value.status
                if (status == "Running" || status == "WaitingForNext") requestTileRefresh()
            }
        }
    }

    private fun buildNotification(state: WearTimerState): android.app.Notification {
        val title = when (state.phase) {
            "Work" -> getString(R.string.phase_focus)
            "ShortBreak", "LongBreak" -> getString(R.string.phase_break)
            else -> state.phaseLabel
        }
        val ticked = WearTimerDisplay.tick(state)
        val displayTime = ticked.displayTime
        // P2: when a chronometer drives the time display, drop the frozen string from the
        // body — only the linked task remains, so nothing in the notification goes stale.
        val chronometer = notificationChronometerFor(state)
        val text: String? = when {
            chronometer != null -> state.linkedTaskName
            state.linkedTaskName != null -> "${state.linkedTaskName} • $displayTime"
            else -> displayTime
        }

        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationBuilder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(dev.creapolis.pepinillo.R.mipmap.ic_launcher)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)

        if (chronometer != null) {
            notificationBuilder
                .setUsesChronometer(true)
                .setChronometerCountDown(chronometer.countDown)
                .setWhen(chronometer.baseEpochMs)
        }

        // Build OngoingActivity Status
        val statusBuilder = Status.Builder()
        if (state.status == "Running" && WearTimerDisplay.isCountUpMode(state.mode) && state.phaseStartEpochMs > 0L) {
            statusBuilder.addTemplate("#time# • $title")
            statusBuilder.addPart("time", Status.StopwatchPart(state.phaseStartEpochMs))
        } else if (state.status == "Running" && state.phaseEndEpochMs > 0L) {
            val now = System.currentTimeMillis()
            val remainingMs = state.phaseEndEpochMs - now
            if (remainingMs > 0) {
                statusBuilder.addTemplate("#time# • $title")
                statusBuilder.addPart("time", Status.TimerPart(state.phaseEndEpochMs))
            } else {
                statusBuilder.addTemplate(title)
            }
        } else {
            val pausedLabel = if (state.status == "Paused") getString(R.string.state_paused_suffix) else ""
            statusBuilder.addTemplate("$title$pausedLabel")
        }

        val ongoingActivity = OngoingActivity.Builder(applicationContext, NOTIFICATION_ID, notificationBuilder)
            .setStaticIcon(dev.creapolis.pepinillo.R.mipmap.ic_launcher)
            .setTouchIntent(pendingIntent)
            .setStatus(statusBuilder.build())
            .build()

        ongoingActivity.apply(applicationContext)

        return notificationBuilder.build()
    }

    override fun onDestroy() {
        dayChangeReceiver?.let { unregisterReceiver(it) }
        dayChangeReceiver = null
        tileTickerStarted = false
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun registerDayChangeReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                resetCompletedSessionsIfNewDay(context)
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        dayChangeReceiver = receiver
    }

    private fun startDayChangeBackstop() {
        serviceScope.launch {
            while (isActive) {
                // Cheap: reads one SharedPreferences Long and short-circuits if
                // the day is unchanged (no write, no state update).
                resetCompletedSessionsIfNewDay(applicationContext)
                delay(DAY_CHANGE_BACKSTOP_INTERVAL_MS)
            }
        }
    }

    /**
     * Applies the day-change reset policy: zero the persisted + in-memory
     * `completedSessions` if the calendar day differs from the persisted one.
     * No-op (returns false) when the day hasn't changed, so the backstop
     * coroutine polling at 60s is essentially free within a single day.
     */
    private fun resetCompletedSessionsIfNewDay(context: Context): Boolean {
        val reset = WearDayReset.maybeResetForNewDay(context)
        if (reset) {
            WearDataStore.resetCompletedSessions()
            WearDataStore.updateStats(WearSnapshotStore.readStats(context))
        }
        return reset
    }

    companion object {
        private const val NOTIFICATION_ID = 4201
        private const val CHANNEL_ID = "wear_focus_timer_channel"
        /** Polling interval for the day-change backstop coroutine. */
        private const val DAY_CHANGE_BACKSTOP_INTERVAL_MS = 60_000L
        /** Tile push cadence while the timer runs (matches tile freshness). */
        internal const val TILE_REFRESH_TICK_MS = 5_000L

        /**
         * Returns true if the given timer status should keep the foreground service alive.
         * Used by observeTimerState() to decide whether to call stopSelf().
         */
        fun isForegroundServiceStatus(status: String): Boolean {
            return status == "Running" || status == "Paused" || status == "WaitingForNext"
        }

        fun start(context: Context) {
            val intent = Intent(context, WearFocusService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, WearFocusService::class.java)
            context.stopService(intent)
        }
    }
}
