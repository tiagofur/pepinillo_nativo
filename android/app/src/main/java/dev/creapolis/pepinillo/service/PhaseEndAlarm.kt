package dev.creapolis.pepinillo.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.FocusTimerState
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.feature.focus.FocusMode

/**
 * Wakes the phone for the engine's next alert: the end of a phase, the break that Flow
 * suggests or the halfway check of a block.
 *
 * A foreground service keeps the process alive but not the CPU: with the screen off
 * the phone sleeps, the engine stops ticking, and the end of the Pomodoro was only
 * announced when something else woke the phone up.
 *
 * With the exact-alarm permission one alarm is enough. Without it (the default on
 * Android 14+) an exact alarm with a listener needs no permission while the service
 * is alive; a second, inexact one covers Doze and a process that was killed.
 */
object PhaseEndAlarm {
    private const val TAG = "PhaseEndAlarm"
    private const val REQUEST_CODE = 7301
    private const val WAKE_LOCK_MILLIS = 20_000L

    /** Lands just after the end, so the engine's next tick already completes the phase. */
    private const val MARGIN_MILLIS = 100L

    private var listener: AlarmManager.OnAlarmListener? = null

    /** What decides when the next alert is due; it does not change from one tick to the next. */
    data class Key(
        val status: TimerStatus,
        val mode: FocusMode,
        val phase: FocusPhase,
        val totalMillis: Long,
        val sessionStartTime: Long,
        val breakSuggested: Boolean,
        val midpointTriggered: Boolean,
    )

    fun keyOf(state: FocusTimerState) = Key(
        state.status, state.mode, state.phase, state.totalMillis,
        state.sessionStartTime, state.breakSuggested, state.midpointTriggered,
    )

    /** Replaces the pending alarm with one in [remaining] ms, or with none when null. */
    @Synchronized
    fun update(context: Context, remaining: Long?) {
        cancel(context)
        if (remaining == null) return
        val appContext = context.applicationContext ?: context
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        val triggerAt = SystemClock.elapsedRealtime() + remaining + MARGIN_MILLIS
        val type = AlarmManager.ELAPSED_REALTIME_WAKEUP
        val operation = pendingIntent(appContext)
        try {
            if (DailyReminderScheduler.canUseExactAlarms(appContext)) {
                alarmManager.setExactAndAllowWhileIdle(type, triggerAt, operation)
            } else {
                alarmManager.setAndAllowWhileIdle(type, triggerAt, operation)
                val onAlarm = AlarmManager.OnAlarmListener { wake(appContext) }
                listener = onAlarm
                alarmManager.setExact(type, triggerAt, TAG, onAlarm, Handler(Looper.getMainLooper()))
            }
        } catch (e: SecurityException) {
            // The permission can be revoked between the check and the call.
            Log.w(TAG, "Exact alarm denied", e)
            alarmManager.setAndAllowWhileIdle(type, triggerAt, operation)
        }
    }

    @Synchronized
    fun cancel(context: Context) {
        val appContext = context.applicationContext ?: context
        val alarmManager = appContext.getSystemService(AlarmManager::class.java) ?: return
        alarmManager.cancel(pendingIntent(appContext))
        listener?.let(alarmManager::cancel)
        listener = null
    }

    /** Keeps the CPU on while the engine ends the phase, saves it and plays the alert. */
    internal fun wake(context: Context) {
        context.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pepinillo:phase-end")
            ?.acquire(WAKE_LOCK_MILLIS)
        // A live engine just ticks. If the process was killed, this restores the
        // session, which completes the phase.
        ForegroundServiceStarter.startForeground(
            context,
            Intent(context, FocusTimerService::class.java).setAction(FocusTimerService.ACTION_RECOVER),
        )
    }

    private fun pendingIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, PhaseEndAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

class PhaseEndAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // The inexact alarm can arrive after the phase was stopped or paused.
        val recovery = FocusTimerService.readRecoveryState(context)
        if (recovery?.status == TimerStatus.Running) PhaseEndAlarm.wake(context)
    }
}
