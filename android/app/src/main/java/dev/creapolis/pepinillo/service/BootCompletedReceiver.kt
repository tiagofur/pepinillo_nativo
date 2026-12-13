package dev.creapolis.pepinillo.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.EntryPointAccessors
import dev.creapolis.pepinillo.data.sync.MidnightWidgetRefreshScheduler
import dev.creapolis.pepinillo.di.BootstrapEntryPoint
import dev.creapolis.pepinillo.widget.FocusTimerRecovery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Re-arms daily reminders and focus-timer recovery after reboot or app update.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        // Each step is isolated: an exception here (an unreadable
                        // DataStore, say) used to escape this unhandled IO coroutine,
                        // crash the process at boot or after an update, and skip
                        // every later step (timer recovery, midnight refresh).
                        val prefs = runCatching {
                            EntryPointAccessors.fromApplication(
                                context.applicationContext,
                                BootstrapEntryPoint::class.java,
                            ).userPreferencesRepository().preferences.first()
                        }.getOrNull()
                        runBootSteps(
                            "daily reminder" to {
                                prefs?.let { DailyReminderScheduler.restoreFromPreferences(context, it) }
                            },
                            "weekly recap" to {
                                prefs?.let { WeeklyRecapScheduler.restoreFromPreferences(context, it) }
                            },
                            "focus timer recovery" to { FocusTimerRecovery.restoreOnLaunch(context) },
                            "midnight widget refresh" to { MidnightWidgetRefreshScheduler.schedule(context) },
                        )
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }
}

private const val TAG = "BootCompletedReceiver"

/**
 * Runs every boot step even when an earlier one throws, and never lets an exception
 * escape (from an unhandled IO coroutine it would crash the process). Returns the
 * names of the steps that failed.
 */
internal suspend fun runBootSteps(vararg steps: Pair<String, suspend () -> Unit>): List<String> =
    steps.mapNotNull { (name, step) ->
        try {
            step()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "Boot step failed: $name", e)
            name
        }
    }
