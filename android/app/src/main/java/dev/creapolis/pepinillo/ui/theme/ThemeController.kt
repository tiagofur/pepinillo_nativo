package dev.creapolis.pepinillo.ui.theme

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    System("System"),
    Light("Light"),
    Dark("Dark"),
}

/**
 * App-wide theme state. Backed by DataStore via [seedFrom], which the Application
 * calls at startup so persisted theme prefs are applied before the first frame —
 * preventing a theme flash on cold start for users with non-default prefs.
 */
object ThemeController {
    private val _reduceMotion = MutableStateFlow(false)

    /**
     * Issue #1065 (S2, review r1): the system "Remove animations" flag lives here
     * as app-scoped state — ONE ContentObserver for the whole process, registered
     * once from [dev.creapolis.pepinillo.PepinilloApplication] — instead of one
     * observer per composable call site (which multiplied on every list row).
     */
    val reduceMotion: StateFlow<Boolean> = _reduceMotion.asStateFlow()
    private var reduceMotionObserverRegistered = false

    /** Register the process-wide observer. Idempotent; safe on previews/tests
     *  without a full ContentResolver (the last read stands). */
    fun registerReduceMotionObserver(context: Context) {
        if (reduceMotionObserverRegistered) return
        reduceMotionObserverRegistered = true
        _reduceMotion.value = readReduceMotionSetting(context.contentResolver)
        try {
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
                /* notifyForDescendants = */ false,
                object : ContentObserver(Handler(Looper.getMainLooper())) {
                    override fun onChange(selfChange: Boolean) {
                        _reduceMotion.value = readReduceMotionSetting(context.contentResolver)
                    }
                },
            )
        } catch (_: Exception) {
            // No live resolver (preview/test context): the one-shot read stands.
        }
    }

    private val _themeMode = MutableStateFlow(ThemeMode.System)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _dynamicColor = MutableStateFlow(true)
    val dynamicColor: StateFlow<Boolean> = _dynamicColor.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        _themeMode.value = mode
    }

    fun setDynamicColor(enabled: Boolean) {
        _dynamicColor.value = enabled
    }

    private val _selectedTheme = MutableStateFlow("materialYou")
    val selectedTheme: StateFlow<String> = _selectedTheme.asStateFlow()

    fun setSelectedTheme(id: String) {
        _selectedTheme.value = id
        _dynamicColor.value = (id == "materialYou")
    }

    /**
     * Whether [seedFrom] has applied persisted preferences at least once.
     * The splash screen waits on this to avoid showing the default theme before
     * the user's saved theme is active.
     */
    private val _isSeeded = MutableStateFlow(false)
    val isSeeded: StateFlow<Boolean> = _isSeeded.asStateFlow()

    /**
     * Apply a snapshot of persisted preferences. Marked seeded on first call.
     * Subsequent calls (e.g. from the Settings screen's collector) refresh state
     * but don't need to gate the splash again.
     */
    fun seedFrom(mode: ThemeMode, dynamic: Boolean, themeId: String) {
        // Preserve explicit dynamicColor relationship used by setSelectedTheme.
        _themeMode.value = mode
        _selectedTheme.value = themeId
        _dynamicColor.value = if (themeId == "materialYou") true else dynamic
        _isSeeded.value = true
    }
}

/**
 * Whether the app should use dark colors, respecting the user's explicit [ThemeMode] choice.
 *
 * Use this instead of `isSystemInDarkTheme()` everywhere except the single sanctioned call site
 * in MainActivity that resolves `ThemeMode.System`. Leaf components that call `isSystemInDarkTheme()`
 * directly ignore a user who explicitly picked Light or Dark (#397).
 */
@Composable
fun isAppInDarkTheme(): Boolean {
    val themeMode by ThemeController.themeMode.collectAsState()
    return when (themeMode) {
        ThemeMode.System -> isSystemInDarkTheme()
        ThemeMode.Light -> false
        ThemeMode.Dark -> true
    }
}

/**
 * Whether the user has enabled "Remove animations" / "Reduce motion" in system accessibility
 * settings. When true, infinite animations (breathe, shimmer) should fall back to
 * static visuals, and bouncy springs should use non-bouncy specs (#401).
 *
 * Issue #1065 (S2): backed by [ThemeController.reduceMotion] — one process-wide
 * ContentObserver (registered by the Application), so call sites never multiply
 * observers and every reader recomposes the moment the user flips the toggle.
 */
@Composable
fun isReduceMotionEnabled(): Boolean =
    ThemeController.reduceMotion.collectAsState().value

private fun readReduceMotionSetting(resolver: ContentResolver): Boolean = try {
    Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
} catch (_: Exception) {
    false
}
