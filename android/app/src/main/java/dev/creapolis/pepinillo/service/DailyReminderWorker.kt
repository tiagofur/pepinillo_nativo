package dev.creapolis.pepinillo.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dev.creapolis.pepinillo.MainActivity
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.domain.tasks.TaskPlanning
import dev.creapolis.pepinillo.navigation.TopLevelDestination
import dev.creapolis.pepinillo.platform.DeepLinkRouter
import dev.creapolis.pepinillo.domain.streak.StreakProtectionService
import kotlinx.coroutines.flow.first

@HiltWorker
class DailyReminderWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val sessionRepository: SessionRepository,
    private val taskRepository: TaskRepository,
    private val featureGate: FeatureGate,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prefs = userPreferencesRepository.preferences.first()
        if (!prefs.dailyReminderEnabled) {
            Log.d(TAG, "Daily reminder disabled in prefs — skipping notification")
            return Result.success()
        }

        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            Log.w(TAG, "System notifications disabled — skipping daily reminder")
            return Result.success()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "POST_NOTIFICATIONS not granted — skipping daily reminder")
            return Result.success()
        }

        // #1119: any activity today — a focus session or a completed task — keeps the
        // reminder quiet; otherwise it speaks to today's plan before the streak.
        val sessionsToday = sessionRepository.getTodayStats().first()?.sessionsCompleted ?: 0
        val startOfDay = SessionRepository.startOfDay(System.currentTimeMillis())
        val tasksCompletedToday = taskRepository.getCompletedTodayCount(startOfDay)
        val decision = DailyReminderContent.decide(
            sessionsToday = sessionsToday,
            tasksCompletedToday = tasksCompletedToday,
            todayTaskCount = countTodayTasks(),
            streakDays = computeCurrentStreak(),
        )
        if (decision is DailyReminderContent.Decision.Skip) {
            Log.d(
                TAG,
                "User already active today ($sessionsToday sessions, $tasksCompletedToday tasks) — skipping reminder",
            )
            rescheduleNext(prefs)
            return Result.success()
        }

        ensureNotificationChannel()
        showReminderNotification(decision)
        rescheduleNext(prefs)
        return Result.success()
    }

    /** Active tasks in «Hoy» — the same resolver as Plan, the widget and the Wear tile (#991). */
    private suspend fun countTodayTasks(): Int =
        runCatching {
            taskRepository.getActiveTasks().first().count {
                TaskPlanning.bucket(
                    plannedDate = it.plannedDate,
                    dueDate = it.dueDate,
                    scheduledForToday = it.scheduledForToday,
                    isCompleted = it.isCompleted,
                ) is TaskPlanning.Bucket.Today
            }
        }.onFailure { Log.e(TAG, "Error counting today's tasks", it) }
            .getOrDefault(0)

    /**
     * Current protected streak — the same computation the Dashboard streak hero uses —
     * so the reminder speaks to the user's real state instead of a generic pitch (#726).
     */
    private suspend fun computeCurrentStreak(): Int {
        val history = sessionRepository.getAllDaysWithSessions().first()
        return StreakProtectionService.computeProtectedStreak(
            history = history,
            isPro = featureGate.isPro,
        ).days
    }

    private fun rescheduleNext(prefs: dev.creapolis.pepinillo.data.local.preferences.UserPreferences) {
        if (prefs.dailyReminderEnabled) {
            DailyReminderScheduler.schedule(
                context,
                prefs.dailyReminderHour,
                prefs.dailyReminderMinute,
            )
        }
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.daily_reminder_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = context.getString(R.string.daily_reminder_channel_description)
        }
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(channel)
    }

    private fun showReminderNotification(decision: DailyReminderContent.Decision) {
        val route = when (decision) {
            is DailyReminderContent.Decision.Streak -> TopLevelDestination.Focus.route
            else -> TopLevelDestination.Plan.route
        }
        val intent = DeepLinkRouter.buildAppRouteIntent(
            context = context,
            route = route,
        )
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val (title, text) = when (decision) {
            is DailyReminderContent.Decision.TodayTasks ->
                context.getString(R.string.daily_reminder_title_today_tasks) to
                    context.resources.getQuantityString(
                        R.plurals.daily_reminder_text_today_tasks,
                        decision.count,
                        decision.count,
                    )
            is DailyReminderContent.Decision.Streak ->
                context.getString(R.string.daily_reminder_title) to
                    context.resources.getQuantityString(
                        R.plurals.daily_reminder_text_with_streak,
                        decision.days,
                        decision.days,
                    )
            else ->
                context.getString(R.string.daily_reminder_title_plan) to
                    context.getString(R.string.daily_reminder_text_plan)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        context.getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification)
    }

    companion object {
        const val CHANNEL_ID = "daily_reminder_channel"
        private const val NOTIFICATION_ID = 42
        private const val TAG = "DailyReminderWorker"
    }
}
