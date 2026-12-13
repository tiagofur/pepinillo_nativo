package dev.creapolis.pepinillo.wear

import android.content.Intent
import android.util.Log
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Node
import com.google.android.gms.wearable.WearableListenerService
import dagger.hilt.android.AndroidEntryPoint
import dev.creapolis.pepinillo.core.auth.AuthStore
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.core.network.UpdateProfileRequest
import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.data.repository.UserRepository
import dev.creapolis.pepinillo.data.sync.WidgetRefreshWorker
import dev.creapolis.pepinillo.domain.streak.StreakProtectionService
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.service.FocusTimerService
import dev.creapolis.pepinillo.service.ForegroundServiceStarter
import dev.creapolis.pepinillo.ui.theme.AppTheme
import dev.creapolis.pepinillo.widget.WidgetTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets
import java.util.Calendar
import javax.inject.Inject
import dev.creapolis.pepinillo.domain.tasks.TaskPlanning

private const val TAG = "PhoneWearListener"

/** Capability the watch advertises (wear/src/main/res/xml/wear.xml). */
private const val CAPABILITY_WATCH = "pepinillo_wear"

@AndroidEntryPoint
class PhoneWearListenerService : WearableListenerService() {

    @Inject lateinit var focusEngine: FocusEngine
    @Inject lateinit var taskRepository: TaskRepository
    @Inject lateinit var sessionRepository: SessionRepository
    @Inject lateinit var prefsRepo: UserPreferencesRepository
    @Inject lateinit var featureGate: FeatureGate
    @Inject lateinit var authStore: AuthStore
    @Inject lateinit var userRepository: UserRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * E5: modern reconnect signal. Fires when a nearby node advertising CAPABILITY_WATCH
     * becomes reachable (the manifest CAPABILITY_CHANGED filter is already declared).
     * When a watch (re)appears we re-push every DataItem surface so it converges without
     * waiting for its next fetch/request_sync.
     */
    override fun onCapabilityChanged(capabilityInfo: CapabilityInfo) {
        super.onCapabilityChanged(capabilityInfo)
        if (capabilityInfo.name != CAPABILITY_WATCH) return
        if (capabilityInfo.nodes.isEmpty()) return // watch went away — nothing to push

        Log.d(
            TAG,
            "Watch reachable via capability: ${capabilityInfo.nodes.joinToString { it.displayName }}",
        )
        onWatchReachable()
    }

    /**
     * Kept as a fallback for GMS versions that do not deliver onCapabilityChanged.
     * Both paths are idempotent urgent DataItem puts, so an overlap is harmless.
     */
    @Suppress("DEPRECATION")
    override fun onPeerConnected(peer: Node) {
        super.onPeerConnected(peer)
        Log.d(TAG, "Watch connected (legacy onPeerConnected): ${peer.displayName}")
        onWatchReachable()
    }

    /** Re-pushes every watch-facing DataItem surface (timer, tasks+stats, theme, user). */
    private fun onWatchReachable() {
        val state = focusEngine.state.value
        scope.launch {
            val linkedTaskName = state.linkedTaskId
                ?.takeIf { it.isNotBlank() }
                ?.let { taskRepository.getTaskById(it)?.title }
            WearDataLayerHelper.pushTimer(this@PhoneWearListenerService, state, linkedTaskName)
        }

        // Push tasks + stats directly (bypass WorkManager)
        pushTasksAndStatsDirectly()

        // Push current theme to watch
        pushThemeDirectly()

        // Push entitlement + pomodoro cycle length (isPro gates the wear UI)
        pushUserStatusDirectly()

        // Also trigger widget refresh
        WorkManager.getInstance(this).enqueue(
            OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build(),
        )
    }

    override fun onMessageReceived(messageEvent: MessageEvent) {
        when (messageEvent.path) {
            WearDataLayerHelper.CMD_TIMER_START -> {
                val modeName = messageEvent.data.toString(StandardCharsets.UTF_8).ifBlank { "Pomodoro" }
                val mode = FocusMode.entries.find { it.name == modeName } ?: FocusMode.Pomodoro
                if (!featureGate.canUseMode(mode)) {
                    Log.w(TAG, "Blocked timer start for mode $modeName — not available on current plan")
                    return
                }
                ForegroundServiceStarter.startForeground(
                    this,
                    Intent(this, FocusTimerService::class.java).apply {
                        action = FocusTimerService.ACTION_START_MODE
                        putExtra("mode", modeName)
                    },
                )
            }

            WearDataLayerHelper.CMD_TIMER_PAUSE -> {
                ForegroundServiceStarter.startBackground(
                    this,
                    Intent(this, FocusTimerService::class.java).apply {
                        action = FocusTimerService.ACTION_PAUSE
                    },
                )
            }

            WearDataLayerHelper.CMD_TIMER_RESUME -> {
                ForegroundServiceStarter.startForeground(
                    this,
                    Intent(this, FocusTimerService::class.java).apply {
                        action = FocusTimerService.ACTION_RESUME
                    },
                )
            }

            WearDataLayerHelper.CMD_TIMER_STOP -> {
                ForegroundServiceStarter.startBackground(
                    this,
                    Intent(this, FocusTimerService::class.java).apply {
                        action = FocusTimerService.ACTION_STOP
                    },
                )
            }

            WearDataLayerHelper.CMD_TIMER_SKIP -> {
                Log.d(TAG, "Skip phase from watch")
                // Skip the current break phase and advance to the next work phase.
                focusEngine.skipPhase()
            }

            WearDataLayerHelper.CMD_TASK_COMPLETE -> {
                val taskId = messageEvent.data.toString(StandardCharsets.UTF_8)
                if (taskId.isNotBlank()) {
                    Log.d(TAG, "Completing task $taskId from watch")
                    scope.launch {
                        runCatching {
                            taskRepository.completeTaskFromWear(taskId)
                            Log.d(TAG, "Task $taskId completed — pushing updated tasks")
                            pushTasksAndStatsDirectly()
                        }.onFailure { e ->
                            Log.e(TAG, "Failed to complete task $taskId", e)
                        }
                    }
                }
            }

            WearDataLayerHelper.CMD_TASK_LINK -> {
                val taskId = messageEvent.data.toString(StandardCharsets.UTF_8)
                if (taskId.isNotBlank()) {
                    Log.d(TAG, "Linking task $taskId from watch")
                    scope.launch {
                        focusEngine.linkTask(taskId)
                        val taskName = taskRepository.getTaskById(taskId)?.title
                        WearDataLayerHelper.pushTimer(
                            this@PhoneWearListenerService,
                            focusEngine.state.value,
                            taskName,
                        )
                    }
                }
            }

            WearDataLayerHelper.CMD_TASK_UNLINK -> {
                Log.d(TAG, "Unlinking task from watch")
                scope.launch {
                    focusEngine.linkTask(null)
                    WearDataLayerHelper.pushTimer(
                        this@PhoneWearListenerService,
                        focusEngine.state.value,
                        null,
                    )
                }
            }

            WearDataLayerHelper.CMD_REQUEST_SYNC -> {
                Log.d(TAG, "Watch requested sync — pushing directly")
                pushTasksAndStatsDirectly()
                pushUserStatusDirectly()
            }

            WearDataLayerHelper.PATH_CMD_SET_METRICS_OPT_IN -> {
                val payload = messageEvent.data.toString(StandardCharsets.UTF_8).trim()
                val enabled = payload.toBooleanStrictOrNull() ?: return
                Log.d(TAG, "Watch requested metricsOptIn=$enabled")
                scope.launch {
                    val isLoggedIn = authStore.getAccessToken() != null
                    val prefs = runCatching { prefsRepo.preferences.first() }.getOrNull()
                    val sessions = prefs?.sessionsBeforeLongBreak ?: 4
                    if (!isLoggedIn) {
                        WearDataLayerHelper.pushUserStatus(
                            this@PhoneWearListenerService,
                            featureGate.isPro,
                            sessions,
                            isLoggedIn = false,
                            metricsOptIn = false,
                            metricsOptInError = getString(R.string.settings_metrics_opt_in_requires_account),
                        )
                        return@launch
                    }
                    val previousOptIn = userRepository.metricsOptIn.value
                    userRepository.updateProfile(UpdateProfileRequest(metricsOptIn = enabled))
                        .onSuccess {
                            WearDataLayerHelper.pushUserStatus(
                                this@PhoneWearListenerService,
                                featureGate.isPro,
                                sessions,
                                isLoggedIn = true,
                                metricsOptIn = userRepository.metricsOptIn.value,
                                metricsOptInError = null,
                            )
                        }
                        .onFailure { e ->
                            Log.e(TAG, "Failed to update metricsOptIn from watch", e)
                            WearDataLayerHelper.pushUserStatus(
                                this@PhoneWearListenerService,
                                featureGate.isPro,
                                sessions,
                                isLoggedIn = true,
                                metricsOptIn = previousOptIn,
                                metricsOptInError = getString(R.string.metrics_opt_in_error_generic),
                            )
                        }
                }
            }

            else -> {
                Log.d(TAG, "Ignored path: ${messageEvent.path}")
            }
        }
    }

    private fun pushTasksAndStatsDirectly() {
        scope.launch {
            runCatching {
                val activeTasks = taskRepository.getActiveTasks().first()
                Log.d(TAG, "Direct push: ${activeTasks.size} active tasks")

                // Issue #991 (S7): same «Hoy» list as the app/widget — every
                // push path must agree (PR-c judge).
                val todayTasks = activeTasks.filter {
                    TaskPlanning.bucket(
                        plannedDate = it.plannedDate,
                        dueDate = it.dueDate,
                        scheduledForToday = it.scheduledForToday,
                        isCompleted = it.isCompleted,
                    ) is TaskPlanning.Bucket.Today
                }
                val widgetTasks = todayTasks.take(5).map { WidgetTask.fromTask(it) }

                val stats = sessionRepository.getTodayStats().first()
                val allDays = sessionRepository.getAllDaysWithSessions().first()
                val streak = StreakProtectionService.computeProtectedStreak(
                    history = allDays,
                    isPro = featureGate.isPro,
                ).days
                val cal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
                val completedToday = taskRepository.getCompletedTodayCount(cal.timeInMillis)

                WearDataLayerHelper.pushTasksAndStats(
                    context = this@PhoneWearListenerService,
                    tasks = widgetTasks,
                    totalMinutes = stats?.totalMinutes ?: 0,
                    sessions = stats?.sessionsCompleted ?: 0,
                    streak = streak,
                    completedTasksToday = completedToday,
                    pendingTasksToday = todayTasks.size,
                )
                Log.d(TAG, "Direct push completed: ${widgetTasks.size} tasks")
            }.onFailure { e ->
                Log.e(TAG, "Direct push failed", e)
            }
        }
    }

    private fun pushThemeDirectly() {
        scope.launch {
            runCatching {
                val prefs = prefsRepo.preferences.first()
                val themeId = prefs.selectedTheme
                val theme = AppTheme.named(themeId)
                WearDataLayerHelper.pushTheme(this@PhoneWearListenerService, themeId, theme)
                Log.d(TAG, "Theme pushed: $themeId")
            }.onFailure { e ->
                Log.e(TAG, "Failed to push theme", e)
            }
        }
    }

    /** Mirrors MainActivity's subscription/prefs sync so a reconnecting watch immediately
     *  learns the current entitlement, login state, metrics consent, and sessions-before-long-break. */
    private fun pushUserStatusDirectly() {
        scope.launch {
            runCatching {
                val prefs = prefsRepo.preferences.first()
                val isLoggedIn = authStore.getAccessToken() != null
                if (isLoggedIn) {
                    runCatching { userRepository.fetchAndCacheProfile() }
                }
                val metricsOptIn = if (isLoggedIn) userRepository.metricsOptIn.value else false
                WearDataLayerHelper.pushUserStatus(
                    this@PhoneWearListenerService,
                    featureGate.isPro,
                    prefs.sessionsBeforeLongBreak,
                    isLoggedIn = isLoggedIn,
                    metricsOptIn = metricsOptIn,
                )
                Log.d(
                    TAG,
                    "User status pushed: isPro=${featureGate.isPro}, sessions=${prefs.sessionsBeforeLongBreak}, isLoggedIn=$isLoggedIn, metricsOptIn=$metricsOptIn",
                )
            }.onFailure { e ->
                Log.e(TAG, "Failed to push user status", e)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
