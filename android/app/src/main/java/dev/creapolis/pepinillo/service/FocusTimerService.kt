package dev.creapolis.pepinillo.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.glance.appwidget.updateAll
import dagger.hilt.android.AndroidEntryPoint
import dev.creapolis.pepinillo.MainActivity
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.domain.streak.StreakProtectionService
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.FocusTimerState
import dev.creapolis.pepinillo.domain.timer.PauseMetrics
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.domain.timer.displayTime
import dev.creapolis.pepinillo.domain.timer.phaseLabelRes
import dev.creapolis.pepinillo.domain.timer.progress
import dev.creapolis.pepinillo.data.sync.WidgetRefreshWorker
import dev.creapolis.pepinillo.feature.focus.FocusMode
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dev.creapolis.pepinillo.wear.WearDataLayerHelper
import dev.creapolis.pepinillo.widget.FocusTimerRecovery
import dev.creapolis.pepinillo.widget.FocusTimerWidget
import dev.creapolis.pepinillo.widget.TimerWidgetState
import dev.creapolis.pepinillo.widget.WidgetStateManager
import dev.creapolis.pepinillo.widget.WidgetTaskStateManager
import dev.creapolis.pepinillo.widget.FocusTimerWidgetLogic
import dev.creapolis.pepinillo.widget.updateWidgetState
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.data.local.entity.DailyStatsEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import javax.inject.Inject

private data class TimerWidgetUpdateData(
    val state: dev.creapolis.pepinillo.domain.timer.FocusTimerState,
    val streak: Int,
    val sessionsToday: Int,
    val themeId: String,
    val themeMode: String,
)

@AndroidEntryPoint
class FocusTimerService : Service() {

    @Inject lateinit var focusEngine: FocusEngine
    @Inject lateinit var sessionRepository: SessionRepository
    @Inject lateinit var taskRepository: dev.creapolis.pepinillo.data.repository.TaskRepository
    @Inject lateinit var userPreferencesRepository: UserPreferencesRepository
    @Inject lateinit var featureGate: FeatureGate

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var isCollecting = false
    private var sessionsBeforeLongBreak = 4
    private var dayChangeReceiver: BroadcastReceiver? = null

    // D1: while a stop-triggered widget reset is in flight, the ACTION_STOP coroutine
    // owns service teardown — set until the reset (and the stop) complete.
    @Volatile private var stopResetInFlight = false

    companion object {
        const val CHANNEL_ID = "focus_timer_channel"
        const val NOTIFICATION_ID = 1
        const val ACTION_PAUSE = "dev.creapolis.pepinillo.PAUSE"
        const val ACTION_RESUME = "dev.creapolis.pepinillo.RESUME"
        const val ACTION_STOP = "dev.creapolis.pepinillo.STOP"
        const val ACTION_START_MODE = "dev.creapolis.pepinillo.START_MODE"
        const val ACTION_SELECT_MODE = "dev.creapolis.pepinillo.SELECT_MODE"
        const val ACTION_SKIP = "dev.creapolis.pepinillo.SKIP"
        const val ACTION_RECOVER = "dev.creapolis.pepinillo.RECOVER"
        const val EXTRA_MODE = "mode"

        // Recovery SharedPrefs keys
        private const val RECOVERY_PREFS = "focus_timer_recovery"
        private const val KEY_R_MODE = "r_mode"
        private const val KEY_R_PHASE = "r_phase"
        private const val KEY_R_START = "r_start"
        private const val KEY_R_TOTAL = "r_total"
        private const val KEY_R_COMPLETED = "r_completed"
        private const val KEY_R_ACTIVE = "r_active"
        private const val KEY_R_STATUS = "r_status"
        private const val KEY_R_DAY_START = "r_day_start"
        private const val KEY_R_ELAPSED = "r_elapsed"
        private const val KEY_R_LINKED_TASK_ID = "linked_task_id"
        private const val KEY_R_POMODORO_NUMBER = "r_pomodoro_number"
        private const val KEY_R_PAUSE_COUNT = "r_pause_count"
        private const val KEY_R_TOTAL_PAUSE_MILLIS = "r_total_pause_millis"

        fun start(context: Context) {
            ForegroundServiceStarter.startForeground(context, Intent(context, FocusTimerService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FocusTimerService::class.java))
        }

        fun saveRecoveryState(
            context: Context,
            state: FocusTimerState,
            pauseMetrics: PauseMetrics = PauseMetrics(),
        ) {
            // W-8: persist linkedTaskId so restored sessions keep the task link.
            // putString(key, null) removes the key, which reads back as the null default.
            // #504: also persist pauseCount/totalPauseMillis — readRecoveryState already expected
            // them (KEY_R_PAUSE_COUNT / KEY_R_TOTAL_PAUSE_MILLIS) but they were never written, so
            // restored sessions always resumed with zeroed pause analytics.
            context.getSharedPreferences(RECOVERY_PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_R_MODE, state.mode.name)
                .putString(KEY_R_PHASE, state.phase.name)
                .putLong(KEY_R_START, state.sessionStartTime)
                .putLong(KEY_R_ELAPSED, state.elapsedMillis)
                .putLong(KEY_R_TOTAL, state.totalMillis)
                .putInt(KEY_R_COMPLETED, state.completedSessions)
                .putString(KEY_R_STATUS, state.status.name)
                .putString(KEY_R_LINKED_TASK_ID, state.linkedTaskId)
                .putBoolean(KEY_R_ACTIVE, true)
                .putLong(KEY_R_DAY_START, SessionRepository.startOfDay(System.currentTimeMillis()))
                .putInt(KEY_R_POMODORO_NUMBER, state.completedSessions + 1)
                .putInt(KEY_R_PAUSE_COUNT, pauseMetrics.pauseCount)
                .putLong(KEY_R_TOTAL_PAUSE_MILLIS, pauseMetrics.totalPauseMillis)
                .apply()
        }

        fun clearRecoveryState(context: Context) {
            context.getSharedPreferences(RECOVERY_PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }

        fun readRecoveryState(context: Context): RecoveryState? {
            val prefs = context.getSharedPreferences(RECOVERY_PREFS, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_R_ACTIVE, false)) return null
            val modeName = prefs.getString(KEY_R_MODE, null) ?: return null
            val phaseName = prefs.getString(KEY_R_PHASE, FocusPhase.Work.name) ?: FocusPhase.Work.name
            val statusName = prefs.getString(KEY_R_STATUS, TimerStatus.Running.name) ?: TimerStatus.Running.name
            val status = TimerStatus.entries.find { it.name == statusName } ?: TimerStatus.Running
            val startTime = prefs.getLong(KEY_R_START, 0L)
            // Allow startTime == 0 for WaitingForNext (timer not ticking)
            if (startTime == 0L && status != TimerStatus.WaitingForNext) return null
            return RecoveryState(
                mode = FocusMode.entries.find { it.name == modeName } ?: return null,
                phase = FocusPhase.entries.find { it.name == phaseName } ?: FocusPhase.Work,
                status = status,
                sessionStartTime = startTime,
                elapsedMillis = prefs.getLong(KEY_R_ELAPSED, 0L),
                totalMillis = prefs.getLong(KEY_R_TOTAL, 0L),
                completedSessions = prefs.getInt(KEY_R_COMPLETED, 0),
                linkedTaskId = prefs.getString(KEY_R_LINKED_TASK_ID, null),
                savedDayStart = prefs.getLong(KEY_R_DAY_START, 0L),
                pomodoroNumber = prefs.getInt(KEY_R_POMODORO_NUMBER, 1),
                pauseCount = prefs.getInt(KEY_R_PAUSE_COUNT, 0),
                totalPauseMillis = prefs.getLong(KEY_R_TOTAL_PAUSE_MILLIS, 0L),
            )
        }
    }

    data class RecoveryState(
        val mode: FocusMode,
        val phase: FocusPhase,
        val status: TimerStatus = TimerStatus.Running,
        val sessionStartTime: Long,
        val elapsedMillis: Long = 0L,
        val totalMillis: Long,
        val completedSessions: Int,
        val linkedTaskId: String? = null,
        val savedDayStart: Long = 0L,
        val pomodoroNumber: Int = 1,
        val pauseCount: Int = 0,
        val totalPauseMillis: Long = 0L,
    )

    /**
     * True once the engine has been restored (or nothing to restore) in this
     * process. Action intents (PAUSE/STOP/...) can be the VERY reason the
     * process was resurrected — the engine is still Idle and Application's
     * async ACTION_RECOVER has not run yet. Applying the action before the
     * restore silently no-ops it, the recovery then resurrects the session
     * Running, and the phase completes at its original wall-clock end while
     * the user believes it paused/stopped (#808). Every action path calls
     * [ensureEngineRestored] first; the RECOVER path skips a second restore.
     */
    @Volatile private var engineRestoredThisProcess = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        registerDayChangeReceiver()
    }

    private fun registerDayChangeReceiver() {
        dayChangeReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                focusEngine.onDayChanged()
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(this, dayChangeReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Restores the engine from the recovery snapshot exactly once per
     *  process (see [engineRestoredThisProcess]). */
    private suspend fun ensureEngineRestored() {
        if (engineRestoredThisProcess) return
        val recovery = readRecoveryState(this)
        if (recovery != null) {
            val elapsed = if (recovery.status == TimerStatus.WaitingForNext) 0L
            else recovery.elapsedMillis
            focusEngine.restoreState(
                mode = recovery.mode,
                phase = recovery.phase,
                elapsedMillis = elapsed,
                totalMillis = recovery.totalMillis,
                completedSessions = recovery.completedSessions,
                sessionStartTime = recovery.sessionStartTime,
                status = recovery.status,
                savedDayStart = recovery.savedDayStart,
                linkedTaskId = recovery.linkedTaskId,
                pomodoroNumber = recovery.pomodoroNumber,
                pauseCount = recovery.pauseCount,
                totalPauseMillis = recovery.totalPauseMillis,
            )
        }
        engineRestoredThisProcess = true
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // null intent = START_STICKY restart after process death — attempt recovery
        if (intent == null || intent.action == ACTION_RECOVER) {
            startForegroundCompat(buildNotification(focusEngine.state.value))
            if (engineRestoredThisProcess) {
                // An action intent already restored the engine in this process
                // (see ensureEngineRestored) — a second restore would resurrect
                // a stale Running snapshot over the action just applied (#808).
                startCollectingIfNeeded()
                return START_STICKY
            }
            val recovery = readRecoveryState(this)
            if (recovery != null) {
                serviceScope.launch {
                    val elapsed = if (recovery.status == TimerStatus.WaitingForNext) 0L
                    else recovery.elapsedMillis
                    focusEngine.restoreState(
                        mode = recovery.mode,
                        phase = recovery.phase,
                        elapsedMillis = elapsed,
                        totalMillis = recovery.totalMillis,
                        completedSessions = recovery.completedSessions,
                        sessionStartTime = recovery.sessionStartTime,
                        status = recovery.status,
                        savedDayStart = recovery.savedDayStart,
                        linkedTaskId = recovery.linkedTaskId,
                        pomodoroNumber = recovery.pomodoroNumber,
                        pauseCount = recovery.pauseCount,
                        totalPauseMillis = recovery.totalPauseMillis,
                    )
                }
                engineRestoredThisProcess = true
            } else {
                engineRestoredThisProcess = true
                if (intent?.action == ACTION_RECOVER) {
                    // Cold start with stale widget — recovery already cleared by bootstrap.
                    stopSelf()
                    return START_NOT_STICKY
                }
                // Nothing to restore — stop the service
                stopSelf()
                return START_NOT_STICKY
            }
            startCollectingIfNeeded()
            return START_STICKY
        }

        // A-C10/B-Cat5: Always call startForeground BEFORE any action-specific branching.
        // ACTION_PAUSE and ACTION_STOP can be delivered to a freshly-(re)created service
        // (system reclaimed it, or a Wear/widget click re-launches it after stopSelf). On
        // Android 12+ startForeground MUST be invoked within 5s of the service starting
        // regardless of which action triggered it, otherwise the system throws
        // ForegroundServiceDidNotStartInTimeException. Calling it here once up-front makes
        // every entry path compliant. stopForeground/stopSelf later in the same invocation
        // is still legal after startForeground has run.
        startForegroundCompat(buildNotification(focusEngine.state.value))

        when (intent.action) {
            ACTION_PAUSE -> serviceScope.launch {
                ensureEngineRestored()
                focusEngine.pause()
            }
            ACTION_SKIP -> serviceScope.launch {
                ensureEngineRestored()
                focusEngine.skipPhase()
            }
            ACTION_RESUME -> serviceScope.launch {
                ensureEngineRestored()
                focusEngine.start()
            }
            ACTION_STOP -> {
                serviceScope.launch {
                // The stop intent may be what resurrected this process (#808):
                // restore FIRST or stop() no-ops against an Idle engine and the
                // pending ACTION_RECOVER would bring the session back Running.
                ensureEngineRestored()
                // Capture the current mode before triggering the async stop coroutine,
                // then push the idle reset values immediately using the default display time
                // for that mode. This prevents the watch UI from freezing on the last
                // running timer value while focusEngine.stop() completes asynchronously.
                val currentMode = focusEngine.state.value.mode
                focusEngine.stop()
                val svc = this@FocusTimerService
                clearRecoveryState(svc)
                WearDataLayerHelper.pushIdleState(
                    context = svc,
                    mode = currentMode.name,
                    displayTime = "", // Empty string signals idle; watch resets display to full duration
                )
                // D1: stopping from the notification races service teardown — onDestroy
                // cancels serviceScope, which can kill the state collector before it resets
                // the widget (zombie Running widget) or abort the linked-task clear below.
                // Reset the widget to idle (keeping the user's mode — mirroring what the
                // widget's own StopAction reset does) and clear the linked-task highlight
                // BEFORE stopping the service. The collector stays the normal driver for
                // every other transition; it defers teardown while stopResetInFlight is set.
                stopResetInFlight = true
                try {
                    // Clear linked task highlight from tasks widget
                    WidgetTaskStateManager.updateLinkedTaskId(this@FocusTimerService, null)
                    FocusTimerRecovery.clearStaleWidgetState(this@FocusTimerService)
                    // Refresh tasks+stats on watch after session ends
                    WorkManager.getInstance(this@FocusTimerService).enqueue(
                        OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build()
                    )
                } finally {
                    stopResetInFlight = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                }
                return START_NOT_STICKY
            }

            ACTION_START_MODE -> {
                val modeName = intent.getStringExtra("mode") ?: "Pomodoro"
                val requestedMode = FocusMode.entries.find { it.name == modeName } ?: FocusMode.Pomodoro
                val effectiveMode = if (featureGate.canUseMode(requestedMode)) {
                    requestedMode
                } else {
                    Log.w("FocusTimerService", "Blocked mode $modeName for free tier — falling back to Pomodoro")
                    FocusMode.Pomodoro
                }
                startCollectingIfNeeded()
                serviceScope.launch {
                    focusEngine.selectMode(effectiveMode)
                    focusEngine.start()
                }
                // Push tasks+stats to watch immediately
                WorkManager.getInstance(this).enqueue(
                    OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build()
                )
                return START_STICKY
            }
            ACTION_SELECT_MODE -> {
                val modeName = intent.getStringExtra("mode") ?: "Pomodoro"
                val requestedMode = FocusMode.entries.find { it.name == modeName } ?: FocusMode.Pomodoro
                val effectiveMode = if (featureGate.canUseMode(requestedMode)) {
                    requestedMode
                } else {
                    Log.w("FocusTimerService", "Blocked mode selection $modeName for free tier — falling back to Pomodoro")
                    FocusMode.Pomodoro
                }
                startCollectingIfNeeded()
                serviceScope.launch { focusEngine.selectMode(effectiveMode) }
                return START_STICKY
            }
        }

        startCollectingIfNeeded()

        return START_STICKY
    }

    private fun startCollectingIfNeeded() {
        if (isCollecting) return
        isCollecting = true

        // Collect timer state — update notification + widget
        serviceScope.launch {
            var lastWidgetUpdate = 0L
            var lastNotificationUpdate = 0L
            var previousStatus: TimerStatus? = null
            var previousPhase: FocusPhase? = null
            var previousMode: dev.creapolis.pepinillo.feature.focus.FocusMode? = null
            var previousThemeId: String? = null
            var previousTaskTitle: String? = null
            // Recovery-write throttle: persist only on status/phase change or once per second.
            var lastRecoveryWriteMs = 0L
            var recoveryStatus: TimerStatus? = null
            var recoveryPhase: dev.creapolis.pepinillo.domain.timer.FocusPhase? = null

            combine(
                focusEngine.state,
                sessionRepository.getTodayStats(),
                sessionRepository.getAllDaysWithSessions(),
                userPreferencesRepository.preferences,
            ) { timerState: dev.creapolis.pepinillo.domain.timer.FocusTimerState, stats: DailyStatsEntity?, allDays: List<DailyStatsEntity>, userPrefs: UserPreferences ->
                val streak = StreakProtectionService.computeProtectedStreak(
                    history = allDays,
                    isPro = featureGate.isPro,
                ).days
                val sessionsToday = stats?.sessionsCompleted ?: 0
                val themeId = userPrefs.selectedTheme
                val themeMode = userPrefs.themeMode.name
                
                this@FocusTimerService.sessionsBeforeLongBreak = userPrefs.sessionsBeforeLongBreak
                TimerWidgetUpdateData(timerState, streak, sessionsToday, themeId, themeMode)
            }.collect { info: TimerWidgetUpdateData ->
                val state = info.state
                val streak = info.streak
                val sessionsToday = info.sessionsToday
                val themeId = info.themeId
                try {
                    // Resolve linked task title
                    val taskTitle = if (state.linkedTaskId != null) {
                        taskRepository.getTaskTitle(state.linkedTaskId)
                    } else null

                    // Detect changes to bypass throttle
                    val now = System.currentTimeMillis()
                    val statusChanged = state.status != previousStatus
                    val phaseChanged = state.phase != previousPhase
                    val modeChanged = state.mode != previousMode
                    val themeChanged = themeId != previousThemeId
                    val taskChanged = taskTitle != previousTaskTitle
                    val throttleMs = FocusTimerWidgetLogic.widgetUpdateThrottleMs(state.status)
                    val shouldUpdateWidget = statusChanged || modeChanged || themeChanged ||
                        (now - lastWidgetUpdate >= throttleMs)

                    // Update notification on state/task transitions or every 15s (to advance the
                    // expanded progress bar without 1Hz binder spam or resetting the Chronometer
                    // tick handler every second).
                    val notificationProgressDue = state.status == TimerStatus.Running &&
                        (now - lastNotificationUpdate >= 15_000L)
                    val shouldUpdateNotification = statusChanged || phaseChanged || modeChanged ||
                        themeChanged || taskChanged || notificationProgressDue
                    if (shouldUpdateNotification) {
                        lastNotificationUpdate = now
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(this@FocusTimerService, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                            getSystemService(NotificationManager::class.java)
                                .notify(NOTIFICATION_ID, buildNotification(state, taskTitle))
                        }
                    }

                    val phaseCompletedForWaiting = previousStatus == TimerStatus.Running &&
                        state.status == TimerStatus.WaitingForNext &&
                        previousPhase != null
                    val phaseChangedWhileRunning = previousStatus == TimerStatus.Running &&
                        state.status == TimerStatus.Running &&
                        previousPhase != null &&
                        state.phase != previousPhase
                    if (phaseCompletedForWaiting || phaseChangedWhileRunning) {
                        WearDataLayerHelper.pushPhaseComplete(
                            context = this@FocusTimerService,
                            mode = state.mode.name,
                            completedPhase = previousPhase!!.name,
                            scope = serviceScope,
                        )
                    }

                    previousStatus = state.status
                    previousPhase = state.phase
                    previousMode = state.mode
                    previousThemeId = themeId
                    previousTaskTitle = taskTitle
                    
                    // Persist recovery state when relevant state changes (status/phase transition)
                    // or at most once per second — cuts write rate ~99% while keeping fidelity
                    // within 1s of process death. Clear only on the first Idle emission.
                    if (state.status == TimerStatus.Running || state.status == TimerStatus.Paused || state.status == TimerStatus.WaitingForNext) {
                        val recoveryStatusChanged = state.status != recoveryStatus
                        val recoveryPhaseChanged = state.phase != recoveryPhase
                        val throttleElapsed = (now - lastRecoveryWriteMs) >= 1_000L
                        if (recoveryStatusChanged || recoveryPhaseChanged || throttleElapsed) {
                            saveRecoveryState(
                                this@FocusTimerService,
                                state,
                                focusEngine.snapshotPauseMetrics(),
                            )
                            lastRecoveryWriteMs = now
                            recoveryStatus = state.status
                            recoveryPhase = state.phase
                        }
                    } else if (state.status == TimerStatus.Idle && recoveryStatus != TimerStatus.Idle) {
                        // Clear once on transition to Idle, not on every subsequent Idle emission.
                        clearRecoveryState(this@FocusTimerService)
                        recoveryStatus = TimerStatus.Idle
                        recoveryPhase = null
                    }

                    if (shouldUpdateWidget) {
                        lastWidgetUpdate = now

                        val finishTimestamp = if (state.status == TimerStatus.Running &&
                            state.mode != FocusMode.Flow && state.mode != FocusMode.Chrono && state.totalMillis > 0L) {
                            val remainingMillis = (state.totalMillis - state.elapsedMillis).coerceAtLeast(0L)
                            System.currentTimeMillis() + remainingMillis
                        } else null

                        val widgetState = TimerWidgetState(
                            mode = state.mode,
                            selectedMode = state.mode,
                            displayTime = state.displayTime,
                            finishTimestamp = finishTimestamp,
                            phaseLabel = if (state.mode == FocusMode.Pomodoro && state.phase == FocusPhase.Work) {
                                this@FocusTimerService.getString(state.phaseLabelRes, state.completedSessions + 1)
                            } else {
                                this@FocusTimerService.getString(state.phaseLabelRes)
                            },
                            status = state.status,
                            progress = state.progress,
                            linkedTaskName = state.linkedTaskId,
                            linkedTaskTitle = taskTitle,
                            elapsedMillis = state.elapsedMillis,
                            streak = streak,
                            sessionsToday = sessionsToday,
                            themeId = themeId,
                            phase = state.phase,
                            themeMode = info.themeMode,
                        )
                        updateWidgetState(this@FocusTimerService, widgetState)
                        FocusTimerWidget().updateAll(context = this@FocusTimerService)

                        // Keep tasks widget in sync with linked task highlight
                        WidgetTaskStateManager.updateLinkedTaskId(this@FocusTimerService, state.linkedTaskId)
                        WearDataLayerHelper.pushTimer(this@FocusTimerService, state, taskTitle)
                    }

                    if (state.status == TimerStatus.Idle) {
                        // D1: when a stop-triggered reset is in flight, the ACTION_STOP
                        // coroutine owns teardown — stopping here first would cancel that
                        // reset mid-write through the dying scope.
                        if (!stopResetInFlight) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                } catch (e: Exception) {
                    android.util.Log.e("FocusTimerService", "Error in state collector", e)
                }
            }
        }

        // Collect daily stats for stats widget
        serviceScope.launch {
            combine(
                sessionRepository.getTodayStats(),
                sessionRepository.getAllDaysWithSessions(),
            ) { stats, allDays ->
                Pair(stats, allDays)
            }.collect { (stats, allDays) ->
                val startOfDay = SessionRepository.startOfDay(System.currentTimeMillis())
                val completedToday = runCatching { taskRepository.getCompletedTodayCount(startOfDay) }.getOrDefault(0)
                WidgetStateManager.updateDailyStats(
                    context = this@FocusTimerService,
                    totalMinutes = stats?.totalMinutes ?: 0,
                    sessions = stats?.sessionsCompleted ?: 0,
                    streak = StreakProtectionService.computeProtectedStreak(
                        history = allDays,
                        isPro = featureGate.isPro,
                    ).days,
                    completedTasksToday = completedToday,
                )
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (::focusEngine.isInitialized) {
            val state = focusEngine.state.value
            // If the timer is idle when destroyed, push idle state so the watch UI resets.
            // Otherwise push the current state (e.g. paused/waiting) for continuity.
            if (state.status == TimerStatus.Idle) {
                WearDataLayerHelper.pushIdleState(
                    context = this,
                    mode = state.mode.name,
                    displayTime = state.displayTime,
                )
            } else {
                WearDataLayerHelper.pushTimer(this, state, null)
            }
        }
        isCollecting = false
        serviceScope.cancel()
        dayChangeReceiver?.let { unregisterReceiver(it) }
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, getString(R.string.notification_channel_name), NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(
        state: dev.creapolis.pepinillo.domain.timer.FocusTimerState,
        taskTitle: String? = null,
    ): Notification = FocusNotificationBuilder.buildNotification(
        context = this,
        state = state,
        sessionsBeforeLongBreak = sessionsBeforeLongBreak,
        taskTitle = taskTitle,
    )
}
