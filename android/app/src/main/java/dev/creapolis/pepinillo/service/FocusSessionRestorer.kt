package dev.creapolis.pepinillo.service

import android.content.Context
import android.util.Log
import dev.creapolis.pepinillo.di.ApplicationScope
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Restores the engine from the recovery snapshot at most once per process.
 *
 * The restore runs in the application scope, not in the service that asks for it:
 * restoring a phase that ended while the app was dead also saves that session, and
 * a service destroyed halfway cancelled the save and left the timer at 00:00 (#1176).
 *
 * An action intent (pause, stop…) can be the very reason the process came back, so
 * every service entry point waits for [restoreOnce] before touching the engine (#808).
 */
@Singleton
class FocusSessionRestorer @Inject constructor(
    private val focusEngine: FocusEngine,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private var restore: Deferred<Boolean>? = null

    /** True when this process restored a session from the snapshot. */
    suspend fun restoreOnce(context: Context): Boolean {
        val pending = synchronized(this) {
            restore ?: startRestore(context.applicationContext ?: context).also { restore = it }
        }
        return pending.await()
    }

    private fun startRestore(context: Context): Deferred<Boolean> {
        val recovery = FocusTimerService.readRecoveryState(context)
        return scope.async {
            // The user may have started a session before the snapshot was read: theirs wins.
            if (recovery == null || focusEngine.state.value.status != TimerStatus.Idle) return@async false
            try {
                focusEngine.restoreState(
                    mode = recovery.mode,
                    phase = recovery.phase,
                    elapsedMillis = if (recovery.status == TimerStatus.WaitingForNext) 0L else recovery.elapsedMillis,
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
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Could not restore the focus session", e)
                false
            }
        }
    }

    private companion object {
        const val TAG = "FocusSessionRestorer"
    }
}
