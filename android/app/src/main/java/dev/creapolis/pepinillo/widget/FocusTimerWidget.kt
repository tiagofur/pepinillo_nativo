package dev.creapolis.pepinillo.widget

import android.content.Context
import android.util.Log
import android.content.Intent
import android.content.res.Configuration
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import android.os.SystemClock
import android.os.Build
import android.widget.RemoteViews
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.action.actionStartService
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.LocalSize
import androidx.compose.ui.unit.DpSize
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import dev.creapolis.pepinillo.ui.theme.AppTheme
import dev.creapolis.pepinillo.ui.theme.breakVariant
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.MainActivity
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.service.FocusTimerService
import androidx.glance.LocalContext
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

import dagger.hilt.android.EntryPointAccessors
import dev.creapolis.pepinillo.core.billing.SubscriptionManager

import androidx.glance.appwidget.SizeMode

class FocusTimerWidget : GlanceAppWidget() {
    override val stateDefinition = PreferencesGlanceStateDefinition
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Fetch fresh subscription status
        try {
            val entryPoint = EntryPointAccessors.fromApplication(
                context.applicationContext, WidgetEntryPoint::class.java,
            )
            val isPro = entryPoint.subscriptionManager().subscriptionState.value.hasLocalPremium
            val linkedTaskId = entryPoint.focusEngine().state.value.linkedTaskId
            val linkedTitle = TimerWidgetTaskSync.linkedTitle(linkedTaskId, entryPoint.taskRepository())
            updateAppWidgetState(context, PreferencesGlanceStateDefinition, id) { prefs ->
                TimerWidgetTaskSync.withTask(prefs, linkedTaskId, linkedTitle).toMutablePreferences().apply {
                    this[FocusTimerWidgetKeys.FOCUS_IS_PRO] = isPro
                }
            }
        } catch (e: Exception) {
            // Ignore
        }

        provideContent {
            val size = LocalSize.current
            val prefs = currentState<Preferences>()
            val state = prefsToTimerState(context, prefs)
            
            // Wrap in GlanceTheme to support dynamic colors
            GlanceTheme {
                DashboardWidget(context, state, size)
            }
        }
    }
}



data class TimerWidgetState(
    val mode: FocusMode = FocusMode.Pomodoro,
    val selectedMode: FocusMode? = null,
    val displayTime: String = "25:00",
    val finishTimestamp: Long? = null,
    val phaseLabel: String = "Focus",
    val status: TimerStatus = TimerStatus.Idle,
    val progress: Float = 1f,
    val linkedTaskName: String? = null,
    val isPro: Boolean = false,
    val linkedSessions: Int = 0,
    val streak: Int = 0,
    val sessionsToday: Int = 0,
    val linkedTaskTitle: String? = null,
    val themeId: String = "materialYou",
    val phase: FocusPhase = FocusPhase.Work,
    val elapsedMillis: Long = 0L,
    val themeMode: String = "System",
    /** Monotonic clock reading (SystemClock.elapsedRealtime) taken when [elapsedMillis] was persisted; keeps the count-up widget chronometer off mixed clocks (P2g). */
    val elapsedRealtimeAnchor: Long? = null,
)

suspend fun updateWidgetState(context: Context, state: TimerWidgetState) {
    val manager = GlanceAppWidgetManager(context)
    val glanceIds = manager.getGlanceIds(FocusTimerWidget::class.java)
    glanceIds.forEach { glanceId ->
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                this[FocusTimerWidgetKeys.MODE] = state.mode.name
                if (state.selectedMode != null) {
                    this[FocusTimerWidgetKeys.SELECTED_MODE] = state.selectedMode.name
                }
                this[FocusTimerWidgetKeys.DISPLAY] = state.displayTime
                this[FocusTimerWidgetKeys.PHASE] = state.phaseLabel
                this[FocusTimerWidgetKeys.STATUS] = state.status.name
                this[FocusTimerWidgetKeys.PROGRESS] = state.progress
                if (state.finishTimestamp != null) {
                    this[FocusTimerWidgetKeys.FINISH_TIMESTAMP] = state.finishTimestamp.toString()
                } else {
                    remove(FocusTimerWidgetKeys.FINISH_TIMESTAMP)
                }
                if (state.linkedTaskName != null) {
                    this[FocusTimerWidgetKeys.LINKED_TASK] = state.linkedTaskName
                } else {
                    remove(FocusTimerWidgetKeys.LINKED_TASK)
                }
                this[FocusTimerWidgetKeys.ELAPSED] = state.elapsedMillis.toString()
                this[FocusTimerWidgetKeys.ELAPSED_REALTIME_ANCHOR] = SystemClock.elapsedRealtime().toString()
                this[FocusTimerWidgetKeys.STREAK] = state.streak
                this[FocusTimerWidgetKeys.SESSIONS] = state.sessionsToday
                if (state.linkedTaskTitle != null) {
                    this[FocusTimerWidgetKeys.LINKED_TASK_TITLE] = state.linkedTaskTitle
                } else {
                    remove(FocusTimerWidgetKeys.LINKED_TASK_TITLE)
                }
                this[FocusTimerWidgetKeys.THEME_ID] = state.themeId
                this[FocusTimerWidgetKeys.PHASE_ENUM] = state.phase.name
                this[FocusTimerWidgetKeys.THEME_MODE] = state.themeMode
            }
        }
    }
}

private inline fun <reified T : Enum<T>> safeEnumValueOf(name: String?, default: T): T {
    if (name == null) return default
    return enumValues<T>().find { it.name == name } ?: default
}

private inline fun <reified T : Enum<T>> safeEnumValueOfOrNull(name: String?): T? {
    if (name == null) return null
    return enumValues<T>().find { it.name == name }
}

private fun prefsToTimerState(context: Context, prefs: Preferences): TimerWidgetState {
    val mode = safeEnumValueOf(prefs[FocusTimerWidgetKeys.MODE], FocusMode.Pomodoro)
    return TimerWidgetState(
        mode = mode,
        selectedMode = prefs[FocusTimerWidgetKeys.SELECTED_MODE]?.let { safeEnumValueOfOrNull<FocusMode>(it) },
        displayTime = prefs[FocusTimerWidgetKeys.DISPLAY] ?: mode.defaultDisplayTime,
        finishTimestamp = prefs[FocusTimerWidgetKeys.FINISH_TIMESTAMP]?.toLongOrNull(),
        phaseLabel = prefs[FocusTimerWidgetKeys.PHASE] ?: context.getString(mode.labelRes),
        status = safeEnumValueOf(prefs[FocusTimerWidgetKeys.STATUS], TimerStatus.Idle),
        progress = prefs[FocusTimerWidgetKeys.PROGRESS] ?: 1f,
        isPro = prefs[FocusTimerWidgetKeys.FOCUS_IS_PRO] ?: false,
        elapsedMillis = prefs[FocusTimerWidgetKeys.ELAPSED]?.toLongOrNull() ?: 0L,
        elapsedRealtimeAnchor = prefs[FocusTimerWidgetKeys.ELAPSED_REALTIME_ANCHOR]?.toLongOrNull(),
        streak = prefs[FocusTimerWidgetKeys.STREAK] ?: 0,
        sessionsToday = prefs[FocusTimerWidgetKeys.SESSIONS] ?: 0,
        linkedTaskTitle = prefs[FocusTimerWidgetKeys.LINKED_TASK_TITLE],
        themeId = prefs[FocusTimerWidgetKeys.THEME_ID] ?: "materialYou",
        phase = safeEnumValueOf(prefs[FocusTimerWidgetKeys.PHASE_ENUM], FocusPhase.Work),
        themeMode = prefs[FocusTimerWidgetKeys.THEME_MODE] ?: "System"
    )
}

// ─────────────────────────────────────────────────────────────
// Dashboard Widget — unified for Ready / Running / Paused
// Two-column layout matching the premium reference design
// ─────────────────────────────────────────────────────────────
@Composable
private fun DashboardWidget(context: Context, state: TimerWidgetState, size: DpSize) {
    val mode = state.mode
    val isRunning = state.status == TimerStatus.Running
    val isPaused = state.status == TimerStatus.Paused
    val isActive = FocusTimerWidgetLogic.isActiveSession(state.status)
    
    val isDark = when (state.themeMode) {
        "Dark" -> true
        "Light" -> false
        else -> (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    // Enforce MaterialYou if not PRO
    val themeId = (if (state.isPro) state.themeId else "materialYou").lowercase()

    val theme = AppTheme.named(themeId)
    val baseAccent = when (mode) {
        FocusMode.Pomodoro -> theme.pomodoroColor
        FocusMode.Flow -> theme.flowtimeColor
        FocusMode.Blocks -> theme.timeBlockColor
        FocusMode.Chrono -> theme.stopwatchColor
    }
    val accentColor = baseAccent.breakVariant(state.phase)
    val accentColorProvider = ColorProvider(accentColor)
    val onAccentColor = if (isDark) Color.Black else Color.White
    val onAccentColorProvider = ColorProvider(onAccentColor)

    // Match Focus Screen background logic: blend base surface with mode accent color when active
    val isIdle = state.status == TimerStatus.Idle
    // Use a slightly more neutral base for blending to avoid "yellowish" look
    val baseSurfaceColor = if (isDark) Color(0xFF12140E) else Color(0xFFFBFDF9)
    val finalSurfaceColor = if (!isIdle) {
        val alpha = if (isDark) 0.15f else 0.10f
        Color(
            red = accentColor.red * alpha + baseSurfaceColor.red * (1f - alpha),
            green = accentColor.green * alpha + baseSurfaceColor.green * (1f - alpha),
            blue = accentColor.blue * alpha + baseSurfaceColor.blue * (1f - alpha),
            alpha = 1f
        )
    } else {
        baseSurfaceColor
    }

    // Always use GlanceTheme colors when Idle for perfect system integration,
    // only use custom providers when we need the specific focus mode tint.
    val surfaceProvider = if (isIdle) GlanceTheme.colors.widgetBackground else ColorProvider(finalSurfaceColor)
    val onSurfaceProvider = if (isIdle) GlanceTheme.colors.onSurface else ColorProvider(if (isDark) Color(0xFFE2E3D8) else Color(0xFF1A1C18))
    val onSurfaceVariantProvider = if (isIdle) GlanceTheme.colors.onSurfaceVariant else ColorProvider(if (isDark) Color(0xFFC3C8BB) else Color(0xFF43483E))
    val surfaceVariantProvider = if (isIdle) GlanceTheme.colors.surfaceVariant else ColorProvider(if (isDark) Color(0xFF43483E) else Color(0xFFDFE4D7))

    Row(
        modifier = GlanceModifier.fillMaxSize()
            .appWidgetBackground()
            .background(surfaceProvider)
            .cornerRadius(24.dp)
            .clickable(actionStartActivity(WidgetNavIntents.openRoute(context, WidgetNavIntents.ROUTE_FOCUS))),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // ── Left Side: Timer (Balanced 50% weight) ──
        Box(
            modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            val availableWidth = size.width / 2
            val availableHeight = size.height
            val maxRingSize = minOf(availableWidth, availableHeight) - 24.dp
            val ringSize = maxRingSize.coerceAtLeast(80.dp)
            TimerRing(context, state, mode, isRunning, isDark, ringSize, accentColor)
        }

        // ── Right Side: Controls (Balanced 50% weight) ──
        Column(
            modifier = GlanceModifier.defaultWeight().fillMaxHeight().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Task info
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = state.linkedTaskTitle ?: context.getString(R.string.widget_no_task_linked),
                    style = TextStyle(
                        color = onSurfaceProvider,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 1,
                )
            }

            Spacer(GlanceModifier.height(16.dp))

            // Controls row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val primaryIcon = if (isRunning) R.drawable.ic_pause else R.drawable.ic_play
                val primaryControlCd = if (isRunning) {
                    context.getString(R.string.widget_pause)
                } else {
                    context.getString(R.string.widget_play)
                }

                val startIntent = Intent(context, FocusTimerService::class.java).apply {
                    action = FocusTimerService.ACTION_START_MODE
                    putExtra(FocusTimerService.EXTRA_MODE, (state.selectedMode ?: mode).name)
                }

                val controlAction = FocusTimerWidgetLogic.primaryControlAction(state.status)
                val controlIntent = Intent(context, FocusTimerService::class.java).apply {
                    action = controlAction
                    if (controlAction == FocusTimerService.ACTION_START_MODE) {
                        putExtra(FocusTimerService.EXTRA_MODE, (state.selectedMode ?: mode).name)
                    }
                }

                Box(
                    modifier = GlanceModifier
                        .background(accentColorProvider)
                        .cornerRadius(36.dp)
                        .size(72.dp)
                        .clickable(
                            if (isActive) {
                                actionStartService(controlIntent, isForegroundService = true)
                            } else {
                                actionStartService(startIntent, isForegroundService = true)
                            }
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.glance.Image(
                        provider = androidx.glance.ImageProvider(primaryIcon),
                        contentDescription = primaryControlCd,
                        colorFilter = androidx.glance.ColorFilter.tint(onAccentColorProvider),
                        modifier = GlanceModifier.size(36.dp)
                    )
                }

                // Nothing to stop while idle.
                if (!isIdle) Spacer(GlanceModifier.width(16.dp))

                if (!isIdle) Box(
                    modifier = GlanceModifier
                        .background(surfaceVariantProvider)
                        .cornerRadius(20.dp)
                        .size(40.dp)
                        .clickable(actionRunCallback<StopAction>()),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.glance.Image(
                        provider = androidx.glance.ImageProvider(R.drawable.ic_stop),
                        contentDescription = context.getString(R.string.widget_stop),
                        colorFilter = androidx.glance.ColorFilter.tint(onSurfaceVariantProvider),
                        modifier = GlanceModifier.size(20.dp)
                    )
                }
            }

            Spacer(GlanceModifier.height(8.dp))
            
            if (isActive) {
                // Stats row (only when running)
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Streak
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "\uD83D\uDD25", style = TextStyle(fontSize = 16.sp))
                        Spacer(GlanceModifier.width(4.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${state.streak}",
                                style = TextStyle(
                                    color = onSurfaceProvider,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                            Text(
                                text = context.getString(R.string.widget_streak_indicator),
                                style = TextStyle(
                                    color = onSurfaceVariantProvider,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
                    }

                    Spacer(GlanceModifier.width(12.dp))

                    // Sessions
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "\u2705", style = TextStyle(fontSize = 16.sp))
                        Spacer(GlanceModifier.width(4.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${state.sessionsToday}",
                                style = TextStyle(
                                    color = onSurfaceProvider,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                            Text(
                                text = context.getString(R.string.widget_sessions_indicator),
                                style = TextStyle(
                                    color = onSurfaceVariantProvider,
                                    fontSize = 12.sp,
                                ),
                            )
                        }
                    }
                }
            } else {
                // Mode selector (only when idle)
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FocusMode.entries
                        .filter { state.isPro || it.isFreeTier }
                        .forEach { m ->
                            val isSelected = m == mode
                            val emoji = when (m) {
                                FocusMode.Pomodoro -> "\u23F1\uFE0F" // ⏱️
                                FocusMode.Flow -> "\u267E\uFE0F"     // ♾️
                                FocusMode.Blocks -> "\uD83E\uDDF1"  // 🧱
                                FocusMode.Chrono -> "\u26A1"      // ⚡
                            }
                            val modeCd = when (m) {
                                FocusMode.Pomodoro -> context.getString(R.string.widget_mode_pomodoro)
                                FocusMode.Flow -> context.getString(R.string.widget_mode_flow)
                                FocusMode.Blocks -> context.getString(R.string.widget_mode_blocks)
                                FocusMode.Chrono -> context.getString(R.string.widget_mode_chrono)
                            }

                        Box(
                            modifier = GlanceModifier
                                .padding(horizontal = 4.dp)
                                .size(40.dp)
                                .cornerRadius(20.dp)
                                .background(if (isSelected) onSurfaceProvider else surfaceVariantProvider)
                                .semantics { contentDescription = modeCd }
                                .clickable(actionRunCallback<SelectModeAction>(actionParametersOf(ActionParameters.Key<String>("mode") to m.name))),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = emoji,
                                style = TextStyle(
                                    fontSize = 18.sp,
                                    color = if (isSelected) surfaceProvider else onSurfaceProvider
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// Timer Ring — RemoteViews-based determinate circular progress
// ─────────────────────────────────────────────────────────────
@Composable
private fun TimerRing(
    context: Context,
    state: TimerWidgetState,
    mode: FocusMode,
    isRunning: Boolean,
    isDark: Boolean,
    size: androidx.compose.ui.unit.Dp,
    accentColor: Color,
) {
    val rv = RemoteViews(context.packageName, R.layout.widget_timer_ring)

    // Set determinate progress using REMAINING polarity (JD-02).
    // 1.0 (start) = full ring (10000), 0.0 (done) = empty ring (0).
    // Note: The widget ring is intentionally always circular (no morph) due to Glance/RemoteViews
    // performance constraints compared to the phone's custom Canvas morphing (#527).
    val progressValue = (state.progress * 10000).toInt().coerceIn(0, 10000)
    rv.setProgressBar(R.id.progress_ring, 10000, progressValue, false)
    
    // Tint the progress ring using setColorStateList (API 31+) or setColorFilter (older)
    try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            rv.setColorStateList(
                R.id.progress_ring,
                "setProgressTintList",
                android.content.res.ColorStateList.valueOf(accentColor.toArgb())
            )
        } else {
            // Best effort for older versions: use setInt with "setColorFilter"
            // Note: Some ProgressBar implementations might not support this via RemoteViews
            rv.setInt(R.id.progress_ring, "setColorFilter", accentColor.toArgb())
        }
    } catch (e: Exception) {
        // Fallback or ignore if not supported
    }

    // Adapt text colors for dark/light mode
    val textColor = if (isDark) 0xFFE6E1E5.toInt() else 0xFF1C1B1F.toInt()
    val subtextColor = if (isDark) 0xFFCAC4D0.toInt() else 0xFF49454F.toInt()

    if (isRunning) {
        // Show native Chronometer for real-time ticking
        rv.setViewVisibility(R.id.timer_chronometer, View.VISIBLE)
        rv.setViewVisibility(R.id.timer_static_text, View.GONE)
        rv.setTextColor(R.id.timer_chronometer, textColor)

        val isCountDown = mode.defaultTotalSeconds != null
        if (isCountDown && state.finishTimestamp != null) {
            val remaining = (state.finishTimestamp - System.currentTimeMillis()).coerceAtLeast(0L)
            rv.setChronometer(
                R.id.timer_chronometer,
                SystemClock.elapsedRealtime() + remaining,
                null,
                true,
            )
            rv.setChronometerCountDown(R.id.timer_chronometer, true)
        } else {
            // Count-up modes (Flow/Chrono): anchor the base to the (anchor, elapsed) pair
            // persisted together so a re-render after deep sleep doesn't mix clocks and
            // drift/jump the widget timer (P2g).
            val base = FocusTimerWidgetLogic.countUpChronometerBase(
                elapsedMillis = state.elapsedMillis,
                anchorElapsedRealtime = state.elapsedRealtimeAnchor,
                nowElapsedRealtime = SystemClock.elapsedRealtime(),
            )
            rv.setChronometer(
                R.id.timer_chronometer,
                base,
                null,
                true,
            )
            rv.setChronometerCountDown(R.id.timer_chronometer, false)
        }
    } else {
        // Show static time text (ready or paused)
        rv.setViewVisibility(R.id.timer_chronometer, View.GONE)
        rv.setViewVisibility(R.id.timer_static_text, View.VISIBLE)
        rv.setTextViewText(R.id.timer_static_text, state.displayTime)
        rv.setTextColor(R.id.timer_static_text, textColor)
    }

    // Phase label — use persisted phaseLabel (breaks, focus #, etc.), not always mode name
    rv.setTextViewText(R.id.phase_label, state.phaseLabel)
    rv.setTextColor(R.id.phase_label, subtextColor)

    // Dynamic text sizing based on the ring size
    val timerTextSizeSp = size.value * 0.32f
    val labelTextSizeSp = size.value * 0.14f
    
    rv.setTextViewTextSize(R.id.timer_chronometer, android.util.TypedValue.COMPLEX_UNIT_SP, timerTextSizeSp)
    rv.setTextViewTextSize(R.id.timer_static_text, android.util.TypedValue.COMPLEX_UNIT_SP, timerTextSizeSp)
    rv.setTextViewTextSize(R.id.phase_label, android.util.TypedValue.COMPLEX_UNIT_SP, labelTextSizeSp)

    AndroidRemoteViews(rv, modifier = GlanceModifier.size(size))
}

// ─────────────────────────────────────────────────────────────
// Actions
// ─────────────────────────────────────────────────────────────

class SelectModeAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val modeName = parameters[ActionParameters.Key<String>("mode")] ?: return
        val mode = safeEnumValueOfOrNull<FocusMode>(modeName) ?: return

        val currentPrefs = getAppWidgetState<Preferences>(context, PreferencesGlanceStateDefinition, glanceId)
        val isPro = currentPrefs[FocusTimerWidgetKeys.FOCUS_IS_PRO] ?: false

        if (!isPro && !mode.isFreeTier) {
            // Not a pro user, can't select this mode. Redirect to app.
            context.startActivity(Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            })
            return
        }

        // P2c: route the selection through the service's ACTION_SELECT_MODE so the
        // engine applies its own gating (FeatureGate.canUseMode) and its collector
        // pushes the refreshed widget state — instead of writing widget prefs
        // directly and bypassing the engine. Uses startForegroundService like every
        // other widget control; the service calls startForeground up-front and stops
        // itself once the idle state settles.
        val selectIntent = Intent(context, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_SELECT_MODE
            putExtra(FocusTimerService.EXTRA_MODE, mode.name)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(selectIntent)
        } else {
            context.startService(selectIntent)
        }
    }
}

class StopAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val stopIntent = Intent(context, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_STOP
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(stopIntent)
        } else {
            context.startService(stopIntent)
        }

        val currentPrefs = getAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId)
        val mode = safeEnumValueOf(currentPrefs[FocusTimerWidgetKeys.MODE], FocusMode.Pomodoro)
        val selectedMode = currentPrefs[FocusTimerWidgetKeys.SELECTED_MODE]
            ?.let { safeEnumValueOfOrNull<FocusMode>(it) } ?: mode

        // Reset timer status only — keep the user's selected mode
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            prefs.toMutablePreferences().apply {
                this[FocusTimerWidgetKeys.MODE] = mode.name
                this[FocusTimerWidgetKeys.SELECTED_MODE] = selectedMode.name
                this[FocusTimerWidgetKeys.DISPLAY] = selectedMode.defaultDisplayTime
                this[FocusTimerWidgetKeys.PHASE] = context.getString(selectedMode.labelRes)
                this[FocusTimerWidgetKeys.STATUS] = TimerStatus.Idle.name
                this[FocusTimerWidgetKeys.PROGRESS] = 1f
                remove(FocusTimerWidgetKeys.FINISH_TIMESTAMP)
            }
        }
        FocusTimerWidget().update(context, glanceId)
    }
}

class FocusTimerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FocusTimerWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        // A Glance/DataStore failure while seeding the first widget must not crash
        // the app process from this unhandled IO coroutine.
        val onError = CoroutineExceptionHandler { _, e -> Log.e("FocusTimerWidget", "onEnabled seeding failed", e) }
        CoroutineScope(Dispatchers.IO).launch(onError) {
            updateAppWidgetState(context, PreferencesGlanceStateDefinition, GlanceAppWidgetManager(context).getGlanceIds(FocusTimerWidget::class.java).firstOrNull() ?: return@launch) { prefs ->
                prefs.toMutablePreferences().apply {
                    // P2e: preserve the user's mode — onEnabled fires when the first
                    // widget is (re)added, and unconditionally resetting MODE to Pomodoro
                    // would silently flip a Flow/Chrono user back. Only seed keys that
                    // are absent or unreadable (fresh install / legacy state).
                    val storedMode = safeEnumValueOfOrNull<FocusMode>(prefs[FocusTimerWidgetKeys.MODE])
                    val mode = storedMode ?: FocusMode.Pomodoro
                    val storedSelectedMode = safeEnumValueOfOrNull<FocusMode>(prefs[FocusTimerWidgetKeys.SELECTED_MODE])
                    val selectedMode = storedSelectedMode ?: mode
                    if (storedMode == null) {
                        this[FocusTimerWidgetKeys.MODE] = mode.name
                    }
                    if (storedSelectedMode == null) {
                        this[FocusTimerWidgetKeys.SELECTED_MODE] = selectedMode.name
                    }
                    if (prefs[FocusTimerWidgetKeys.DISPLAY] == null) {
                        this[FocusTimerWidgetKeys.DISPLAY] = selectedMode.defaultDisplayTime
                    }
                    if (prefs[FocusTimerWidgetKeys.PHASE] == null) {
                        this[FocusTimerWidgetKeys.PHASE] = context.getString(mode.labelRes)
                    }
                    this[FocusTimerWidgetKeys.STATUS] = TimerStatus.Idle.name
                    this[FocusTimerWidgetKeys.PROGRESS] = 1f
                }
            }
            FocusTimerWidget().updateAll(context)
        }
    }
}
