package dev.creapolis.pepinillo.data.sync

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.creapolis.pepinillo.core.billing.FeatureGate

import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.domain.streak.StreakProtectionService
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.feature.tasks.model.EnergyLevel
import dev.creapolis.pepinillo.wear.WearDataLayerHelper
import dev.creapolis.pepinillo.widget.WidgetStateManager
import dev.creapolis.pepinillo.widget.TimerWidgetTaskSync
import dev.creapolis.pepinillo.widget.WidgetTask
import dev.creapolis.pepinillo.widget.WidgetTaskStateManager
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit
import dev.creapolis.pepinillo.domain.tasks.TaskPlanning

private const val TAG = "WidgetRefreshWorker"
private const val WORK_NAME = "widget_refresh_periodic"
private const val ONE_TIME_WORK_NAME = "widget_refresh_one_time"

@HiltWorker
class WidgetRefreshWorker @AssistedInject constructor(
    @Assisted private val appContext: Context,
    @Assisted params: WorkerParameters,
    private val sessionRepository: SessionRepository,
    private val taskRepository: TaskRepository,
    private val featureGate: FeatureGate,
    private val focusEngine: FocusEngine,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return runCatching {
            // Issue #551: refresh the FocusEngine day marker + "today" flows so
            // widgets and Wear reflect the new day even if the user never reopens
            // the app. The midnight job (MidnightWidgetRefreshScheduler) fires
            // here, but without this call the repository's _currentDayStart would
            // still hold yesterday's value and getTodayStats() would re-emit stale
            // data. onDayChanged() is idempotent (no-op if same day), so this is
            // also safe for the 15-minute periodic schedule.
            focusEngine.onDayChanged()

            // ── 1. Focus stats ──────────────────────────────────────────────
            // ── 1. Focus stats ──────────────────────────────────────────────
            val stats = sessionRepository.getTodayStats().first()
            val allDays = sessionRepository.getAllDaysWithSessions().first()
            val streak = StreakProtectionService.computeProtectedStreak(
                history = allDays,
                isPro = featureGate.isPro,
            ).days
            val totalMinutes = stats?.totalMinutes ?: 0
            val sessions = stats?.sessionsCompleted ?: 0

            // ── 2. Tasks ────────────────────────────────────────────────────
            val activeTasks = taskRepository.getActiveTasks().first()
            Log.d(TAG, "Active tasks from DB: ${activeTasks.size} (${activeTasks.map { it.title }})")
            val startOfDay = SessionRepository.startOfDay(System.currentTimeMillis())
            val completedToday = taskRepository.getCompletedTodayCount(startOfDay)

            // Issue #991 (S7): the widget fallback and the Wear tile show the
            // unified «Hoy» list — same resolver as the app lists (every push
            // path must agree; flagged by the PR-c judge).
            val todayTasks = activeTasks.filter {
                TaskPlanning.bucket(
                    plannedDate = it.plannedDate,
                    dueDate = it.dueDate,
                    scheduledForToday = it.scheduledForToday,
                    isCompleted = it.isCompleted,
                ) is TaskPlanning.Bucket.Today
            }

            val widgetTasks = todayTasks.take(5).map { task ->
                val energyEmoji = when (task.energyLevel) {
                    EnergyLevel.Deep -> "\uD83D\uDD25" // 🔥
                    EnergyLevel.Regular -> "\u26A1"     // ⚡
                    EnergyLevel.Light -> "\uD83D\uDCA7" // 💧
                }
                val pomodoroProgress = if (task.estimatedPomodoros > 0) {
                    "${task.completedPomodoros}/${task.estimatedPomodoros} \uD83C\uDF45"
                } else {
                    ""
                }
                WidgetTask(
                    id = task.id,
                    title = task.title,
                    energyEmoji = energyEmoji,
                    pomodoroProgress = pomodoroProgress,
                )
            }

            // ── 3. Push to widgets ──────────────────────────────────────────
            WidgetStateManager.updateDailyStats(
                context = appContext,
                totalMinutes = totalMinutes,
                sessions = sessions,
                streak = streak,
                completedTasksToday = completedToday,
            )

            WidgetTaskStateManager.updateTasks(
                context = appContext,
                tasks = widgetTasks,
                activeCount = todayTasks.size,
                completedToday = completedToday,
            )
            TimerWidgetTaskSync.sync(appContext, focusEngine, taskRepository)

            // ── 4. Push to wear (independent — failure must not affect widgets) ──
            runCatching {
                WearDataLayerHelper.pushTasksAndStats(
                    context = appContext,
                    tasks = widgetTasks,
                    totalMinutes = totalMinutes,
                    sessions = sessions,
                    streak = streak,
                    completedTasksToday = completedToday,
                    pendingTasksToday = todayTasks.size,
                )
            }.onFailure { e ->
                Log.e(TAG, "Wear push failed (tasks=${widgetTasks.size})", e)
            }

            MidnightWidgetRefreshScheduler.schedule(appContext)

            Log.d(TAG, "Widget refresh done — ${totalMinutes}m focus, $sessions sessions, $streak streak, $completedToday tasks done")
            Result.success()
        }.getOrElse { e ->
            Log.e(TAG, "Widget refresh failed", e)
            Result.retry()
        }
    }

    companion object {
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().build()) // no network required
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )

            // Also run once immediately so widgets show real data right away.
            // P2i: unique + REPLACE so repeated schedule() calls (app start, boot,
            // worker reschedules) collapse into one pending one-time refresh instead
            // of piling up duplicates.
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONE_TIME_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build(),
            )
            MidnightWidgetRefreshScheduler.schedule(context)
        }
    }
}
