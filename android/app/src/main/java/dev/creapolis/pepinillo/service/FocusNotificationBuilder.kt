package dev.creapolis.pepinillo.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import dev.creapolis.pepinillo.MainActivity
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.FocusTimerState
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.domain.timer.displayTime
import dev.creapolis.pepinillo.domain.timer.phaseLabelRes
import dev.creapolis.pepinillo.domain.timer.progress
import dev.creapolis.pepinillo.feature.focus.FocusMode

data class FocusNotificationSpec(
    val title: String,
    val subtitle: String,
    val fallbackContentText: String,
    val isChronometerRunning: Boolean,
    val isCountDown: Boolean,
    val chronometerBaseElapsedRealtime: Long,
    val staticTimeText: String,
    val showWhenInHeader: Boolean,
    val showProgress: Boolean,
    val progressPerMil: Int,
    /**
     * Wall-clock `when` for the Android 16+ Live Update chronometer
     * ([Notification.Builder.setWhen] uses `System.currentTimeMillis`, unlike the
     * RemoteViews chronometer that uses `elapsedRealtime`).
     */
    val chronometerWhenWallClock: Long,
    /**
     * Status-bar chip text for Live Updates. `null` while running so the chip shows
     * the live chronometer; the frozen time when paused/waiting (no ticking clock).
     */
    val shortCriticalText: String?,
)

private data class FocusNotificationAction(val label: String, val intent: PendingIntent)

object FocusNotificationBuilder {

    /** Canonical route opened when tapping the ongoing focus timer notification (#1072 S1). */
    val OPEN_APP_ROUTE: String = dev.creapolis.pepinillo.navigation.TopLevelDestination.Focus.route
    private const val OPEN_APP_REQUEST_CODE = 10
    private const val PROGRESS_MAX = 1000

    /**
     * Value of `Notification.EXTRA_REQUEST_PROMOTED_ONGOING`. The constant is only
     * public from API 36.1, but Android 16 (API 36.0) already reads this extra.
     */
    internal const val EXTRA_REQUEST_PROMOTED_ONGOING = "android.requestPromotedOngoing"

    fun buildSpec(
        state: FocusTimerState,
        modeLabel: String,
        phaseLabel: String,
        statusLabel: String,
        taskTitle: String?,
        nowElapsedRealtime: Long = SystemClock.elapsedRealtime(),
        nowWallClock: Long = System.currentTimeMillis(),
    ): FocusNotificationSpec {
        val cleanTask = taskTitle?.trim()?.takeIf { it.isNotEmpty() }
        val subtitle = when {
            cleanTask == null -> statusLabel
            state.status == TimerStatus.Running -> cleanTask
            else -> "$statusLabel \u00b7 $cleanTask"
        }
        val fallbackContentText = cleanTask ?: statusLabel
        val isRunning = state.status == TimerStatus.Running
        val isCountdownMode = state.mode != FocusMode.Flow &&
            state.mode != FocusMode.Chrono &&
            state.totalMillis > 0L
        val remainingMs = (state.totalMillis - state.elapsedMillis).coerceAtLeast(0L)
        val chronometerOffset = if (isCountdownMode) remainingMs else -state.elapsedMillis

        return FocusNotificationSpec(
            title = "$modeLabel \u2014 $phaseLabel",
            subtitle = subtitle,
            fallbackContentText = fallbackContentText,
            isChronometerRunning = isRunning,
            isCountDown = isCountdownMode,
            chronometerBaseElapsedRealtime = nowElapsedRealtime + chronometerOffset,
            staticTimeText = state.displayTime,
            showWhenInHeader = false,
            showProgress = isCountdownMode,
            progressPerMil = (state.progress * 1000).toInt().coerceIn(0, 1000),
            chronometerWhenWallClock = nowWallClock + chronometerOffset,
            shortCriticalText = if (isRunning) null else state.displayTime,
        )
    }

    fun buildNotification(
        context: Context,
        state: FocusTimerState,
        sessionsBeforeLongBreak: Int,
        taskTitle: String? = null,
    ): Notification {
        val openApp = PendingIntent.getActivity(
            context,
            OPEN_APP_REQUEST_CODE,
            dev.creapolis.pepinillo.platform.DeepLinkRouter.buildAppRouteIntent(
                context = context,
                route = OPEN_APP_ROUTE,
            ),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val phaseLabel = if (state.mode == FocusMode.Pomodoro &&
            state.phase == FocusPhase.Work &&
            (state.status == TimerStatus.Running ||
                state.status == TimerStatus.Paused ||
                state.status == TimerStatus.WaitingForNext)
        ) {
            val focusWord = context.getString(R.string.phase_focus)
            "$focusWord ${state.completedSessions + 1}/$sessionsBeforeLongBreak"
        } else {
            context.getString(state.phaseLabelRes)
        }

        val statusLabel = when (state.status) {
            TimerStatus.Paused -> context.getString(R.string.notification_status_paused)
            TimerStatus.WaitingForNext -> context.getString(R.string.notification_status_waiting)
            else -> context.getString(R.string.notification_status_running)
        }

        val spec = buildSpec(
            state = state,
            modeLabel = context.getString(state.mode.labelRes),
            phaseLabel = phaseLabel,
            statusLabel = statusLabel,
            taskTitle = taskTitle,
        )

        val actions = buildActions(context, state)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            return buildLiveUpdateNotification(context, spec, openApp, actions)
        }

        val collapsedRv = populateRemoteViews(
            RemoteViews(context.packageName, R.layout.notification_focus_timer_collapsed),
            spec = spec,
            includeProgressBar = false,
        )
        val expandedRv = populateRemoteViews(
            RemoteViews(context.packageName, R.layout.notification_focus_timer_expanded),
            spec = spec,
            includeProgressBar = true,
        )

        val builder = NotificationCompat.Builder(context, FocusTimerService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(spec.title)
            .setContentText(spec.fallbackContentText)
            .setShowWhen(spec.showWhenInHeader)
            .setUsesChronometer(false)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(collapsedRv)
            .setCustomBigContentView(expandedRv)
            .setCustomHeadsUpContentView(collapsedRv)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        actions.forEach { builder.addAction(0, it.label, it.intent) }

        return builder.build()
    }

    /**
     * Android 16+ Live Update (promoted ongoing notification): status-bar chip,
     * always-expanded card on lock screen and shade. Promotion rules
     * (developer.android.com/develop/ui/views/notifications/live-update): no
     * custom RemoteViews, not colorized, not a group summary, ongoing, content
     * title set, channel above IMPORTANCE_MIN (focus channel is IMPORTANCE_LOW),
     * POST_PROMOTED_NOTIFICATIONS declared, and the promotion extra requested.
     */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun buildLiveUpdateNotification(
        context: Context,
        spec: FocusNotificationSpec,
        openApp: PendingIntent,
        actions: List<FocusNotificationAction>,
    ): Notification {
        val builder = Notification.Builder(context, FocusTimerService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(spec.title)
            .setContentText(spec.subtitle)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setColorized(false)
            .setGroupSummary(false)
            // Setter exists only from API 36.1; the extra is honoured on 36.0 too.
            .addExtras(Bundle().apply { putBoolean(EXTRA_REQUEST_PROMOTED_ONGOING, true) })

        if (spec.isChronometerRunning) {
            builder
                .setWhen(spec.chronometerWhenWallClock)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(spec.isCountDown)
        } else {
            builder
                .setShowWhen(false)
                .setUsesChronometer(false)
        }
        spec.shortCriticalText?.let { builder.setShortCriticalText(it) }

        if (spec.showProgress) {
            builder.setStyle(
                Notification.ProgressStyle()
                    .setProgressSegments(listOf(Notification.ProgressStyle.Segment(PROGRESS_MAX)))
                    .setProgress(spec.progressPerMil),
            )
        }

        actions.forEach {
            builder.addAction(Notification.Action.Builder(null, it.label, it.intent).build())
        }

        return builder.build()
    }

    private fun buildActions(context: Context, state: FocusTimerState): List<FocusNotificationAction> {
        val actions = mutableListOf<FocusNotificationAction>()
        when (state.status) {
            TimerStatus.Running -> actions += FocusNotificationAction(
                context.getString(R.string.btn_pause),
                servicePending(context, 1, FocusTimerService.ACTION_PAUSE),
            )
            TimerStatus.Paused -> actions += FocusNotificationAction(
                context.getString(R.string.btn_resume),
                servicePending(context, 2, FocusTimerService.ACTION_RESUME),
            )
            TimerStatus.WaitingForNext -> {
                val actionLabel = when (state.phase) {
                    FocusPhase.ShortBreak -> context.getString(R.string.btn_start_break)
                    FocusPhase.LongBreak -> context.getString(R.string.btn_start_long_break)
                    else -> context.getString(R.string.btn_start_focus)
                }
                actions += FocusNotificationAction(
                    actionLabel,
                    servicePending(context, 2, FocusTimerService.ACTION_RESUME),
                )
            }
            else -> Unit
        }
        actions += FocusNotificationAction(
            context.getString(R.string.btn_stop),
            servicePending(context, 3, FocusTimerService.ACTION_STOP),
        )
        return actions
    }

    private fun populateRemoteViews(
        rv: RemoteViews,
        spec: FocusNotificationSpec,
        includeProgressBar: Boolean,
    ): RemoteViews {
        rv.setTextViewText(R.id.notif_phase_title, spec.title)
        rv.setTextViewText(R.id.notif_task_subtitle, spec.subtitle)

        if (spec.isChronometerRunning) {
            rv.setViewVisibility(R.id.notif_chronometer, View.VISIBLE)
            rv.setViewVisibility(R.id.notif_static_time, View.GONE)
            rv.setChronometerCountDown(R.id.notif_chronometer, spec.isCountDown)
            rv.setChronometer(
                R.id.notif_chronometer,
                spec.chronometerBaseElapsedRealtime,
                null,
                true,
            )
        } else {
            rv.setViewVisibility(R.id.notif_chronometer, View.GONE)
            rv.setViewVisibility(R.id.notif_static_time, View.VISIBLE)
            rv.setTextViewText(R.id.notif_static_time, spec.staticTimeText)
        }

        if (includeProgressBar) {
            rv.setViewVisibility(
                R.id.notif_progress_bar,
                if (spec.showProgress) View.VISIBLE else View.GONE,
            )
            if (spec.showProgress) {
                rv.setProgressBar(R.id.notif_progress_bar, 1000, spec.progressPerMil, false)
            }
        }

        return rv
    }

    private fun servicePending(context: Context, code: Int, action: String): PendingIntent =
        PendingIntent.getService(
            context,
            code,
            Intent(context, FocusTimerService::class.java).apply { this.action = action },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
