package dev.creapolis.pepinillo.service

import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Starts the focus timer service from paths that can run while the app is in the
 * background (a watch command, the engine collector of a backgrounded activity).
 *
 * Android 12+ throws ForegroundServiceStartNotAllowedException (an
 * IllegalStateException) for a background `startForegroundService`, and Android 8+
 * throws IllegalStateException for a background `startService` on a stopped
 * service. Unguarded, a «start» tapped on the watch crashed the phone app. A denied
 * start is logged and reported as false; the watch's command watchdog reverts its
 * optimistic state.
 */
object ForegroundServiceStarter {
    private const val TAG = "FgsStarter"

    fun startForeground(context: Context, intent: Intent): Boolean = attempt(intent) {
        context.startForegroundService(intent)
    }

    fun startBackground(context: Context, intent: Intent): Boolean = attempt(intent) {
        context.startService(intent)
    }

    private inline fun attempt(intent: Intent, start: () -> Unit): Boolean =
        try {
            start()
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Service start not allowed now (${intent.action})", e)
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "Service start denied (${intent.action})", e)
            false
        }
}
