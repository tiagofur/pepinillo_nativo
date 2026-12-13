package dev.creapolis.pepinillo.data

import android.content.Context

object WearSnapshotStore {
    private const val PREFS_NAME = "wear_snapshot"
    private const val KEY_MODE = "mode"
    private const val KEY_PHASE = "phase"
    private const val KEY_STATUS = "status"
    private const val KEY_DISPLAY_TIME = "display_time"
    private const val KEY_PHASE_LABEL = "phase_label"
    private const val KEY_PROGRESS = "progress"
    private const val KEY_IS_CONNECTED = "is_connected"
    private const val KEY_TASKS_JSON = "tasks_json"
    private const val KEY_TOTAL_MINUTES = "total_minutes"
    private const val KEY_SESSIONS = "sessions"
    private const val KEY_STREAK = "streak"
    private const val KEY_COMPLETED_TASKS = "completed_tasks"
    private const val KEY_PENDING_TASKS = "pending_tasks"
    /** Start-of-day of the stats snapshot; see [WearDayReset.statsForToday]. */
    private const val KEY_STATS_DAY_START_MILLIS = "stats_day_start_millis"
    private const val KEY_LAST_SYNC_AT_MILLIS = "last_sync_at_millis"
    private const val KEY_LINKED_TASK_ID = "linked_task_id"
    private const val KEY_LINKED_TASK_NAME = "linked_task_name"
    private const val KEY_COMPLETED_SESSIONS = "completed_sessions"
    /**
     * Epoch millis (start-of-day, local tz) of the day whose `completedSessions`
     * is currently persisted. Lets the watch reset the counter on its own when
     * the calendar day changes without phone connectivity. See [WearDayReset].
     */
    private const val KEY_DAY_START_MILLIS = "day_start_millis"
    private const val KEY_THEME_ID = "theme_id"
    private const val KEY_POMODORO_COLOR = "pomodoro_color"
    private const val KEY_FLOWTIME_COLOR = "flowtime_color"
    private const val KEY_TIMEBLOCK_COLOR = "timeblock_color"
    private const val KEY_STOPWATCH_COLOR = "stopwatch_color"
    private const val KEY_STREAK_COLOR = "streak_color"
    private const val KEY_PHASE_END_EPOCH_MS = "phase_end_epoch_ms"
    private const val KEY_PHASE_START_EPOCH_MS = "phase_start_epoch_ms"
    private const val KEY_REMAINING_DURATION_MS = "remaining_duration_ms"
    private const val KEY_TOTAL_DURATION_MS = "total_duration_ms"
    private const val KEY_IS_PRO = "is_pro"
    private const val KEY_SESSIONS_BEFORE_LONG_BREAK = "sessions_before_long_break"

    fun bootstrap(context: Context) {
        // Day-change reset (mechanism A): runs at every process entry point that
        // calls bootstrap() (MainActivity, WearFocusService). If the persisted
        // day differs from today, completedSessions is zeroed in prefs BEFORE we
        // read it back into the in-memory store, so the UI never sees yesterday's
        // counter on a fresh launch.
        WearDayReset.maybeResetForNewDay(context)
        WearDataStore.updateTimer(readTimerState(context))
        WearDataStore.updateTasks(readTasks(context))
        WearDataStore.updateStats(readStats(context))
        WearDataStore.updateLastSyncAtMillis(readLastSyncAtMillis(context))
        WearDataStore.updateThemeColors(readThemeColors(context))
        WearDataStore.updateIsPro(readIsPro(context))
    }

    fun persistTimerState(context: Context, state: WearTimerState) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODE, state.mode)
            .putString(KEY_PHASE, state.phase)
            .putString(KEY_STATUS, state.status)
            .putString(KEY_DISPLAY_TIME, state.displayTime)
            .putString(KEY_PHASE_LABEL, state.phaseLabel)
            .putFloat(KEY_PROGRESS, state.progress)
            .putBoolean(KEY_IS_CONNECTED, state.isConnected)
            .putString(KEY_LINKED_TASK_ID, state.linkedTaskId)
            .putString(KEY_LINKED_TASK_NAME, state.linkedTaskName)
            .putInt(KEY_COMPLETED_SESSIONS, state.completedSessions)
            .putLong(KEY_PHASE_END_EPOCH_MS, state.phaseEndEpochMs)
            .putLong(KEY_PHASE_START_EPOCH_MS, state.phaseStartEpochMs)
            .putLong(KEY_REMAINING_DURATION_MS, state.remainingDurationMs)
            .putLong(KEY_TOTAL_DURATION_MS, state.totalDurationMs)
            .putInt(KEY_SESSIONS_BEFORE_LONG_BREAK, state.sessionsBeforeLongBreak)
            .apply()
    }

    /**
     * Writes only [completedSessions]. Used by [WearDayReset] to zero the
     * counter on a day change without rewriting the whole WearTimerState.
     */
    fun persistCompletedSessions(context: Context, completedSessions: Int) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_COMPLETED_SESSIONS, completedSessions)
            .apply()
    }

    /** @return the start-of-day millis of the persisted day, or 0 if never set. */
    fun readDayStartMillis(context: Context): Long {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getLong(KEY_DAY_START_MILLIS, 0L)
    }

    /** Persists the start-of-day marker used by [WearDayReset] for idempotency. */
    fun persistDayStartMillis(context: Context, dayStartMillis: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_DAY_START_MILLIS, dayStartMillis)
            .apply()
    }

    fun persistTasks(context: Context, tasks: List<WearTask>) {
        val tasksJson = WearSnapshotTaskCodec.serialize(tasks)

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_TASKS_JSON, tasksJson)
            .apply()
    }

    fun persistStats(context: Context, stats: WearStatsState, now: Long = System.currentTimeMillis()) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_STATS_DAY_START_MILLIS, WearDayReset.startOfDay(now))
            .putInt(KEY_TOTAL_MINUTES, stats.totalMinutes)
            .putInt(KEY_SESSIONS, stats.sessions)
            .putInt(KEY_STREAK, stats.streak)
            .putInt(KEY_COMPLETED_TASKS, stats.completedTasks)
            .putInt(KEY_PENDING_TASKS, stats.pendingTasks)
            .apply()
    }

    fun persistLastSyncAtMillis(context: Context, value: Long) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_SYNC_AT_MILLIS, value)
            .apply()
    }

    fun readTimerState(context: Context): WearTimerState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return WearTimerState(
            mode = prefs.getString(KEY_MODE, "Pomodoro") ?: "Pomodoro",
            phase = prefs.getString(KEY_PHASE, "Work") ?: "Work",
            status = prefs.getString(KEY_STATUS, "Disconnected") ?: "Disconnected",
            displayTime = prefs.getString(KEY_DISPLAY_TIME, "00:00") ?: "00:00",
            phaseLabel = prefs.getString(KEY_PHASE_LABEL, "Sincronizando") ?: "Sincronizando",
            progress = prefs.getFloat(KEY_PROGRESS, 0f),
            isConnected = prefs.getBoolean(KEY_IS_CONNECTED, false),
            linkedTaskId = prefs.getString(KEY_LINKED_TASK_ID, null),
            linkedTaskName = prefs.getString(KEY_LINKED_TASK_NAME, null),
            completedSessions = prefs.getInt(KEY_COMPLETED_SESSIONS, 0),
            phaseEndEpochMs = prefs.getLong(KEY_PHASE_END_EPOCH_MS, 0L),
            phaseStartEpochMs = prefs.getLong(KEY_PHASE_START_EPOCH_MS, 0L),
            remainingDurationMs = prefs.getLong(KEY_REMAINING_DURATION_MS, 0L),
            totalDurationMs = prefs.getLong(KEY_TOTAL_DURATION_MS, 0L),
            sessionsBeforeLongBreak = prefs.getInt(KEY_SESSIONS_BEFORE_LONG_BREAK, 4),
        )
    }

    fun readTasks(context: Context): List<WearTask> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val tasksJson = prefs.getString(KEY_TASKS_JSON, "[]") ?: "[]"
        return WearSnapshotTaskCodec.deserialize(tasksJson)
    }

    fun readStats(context: Context, now: Long = System.currentTimeMillis()): WearStatsState {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val stats = WearStatsState(
            totalMinutes = prefs.getInt(KEY_TOTAL_MINUTES, 0),
            sessions = prefs.getInt(KEY_SESSIONS, 0),
            streak = prefs.getInt(KEY_STREAK, 0),
            completedTasks = prefs.getInt(KEY_COMPLETED_TASKS, 0),
            pendingTasks = prefs.getInt(KEY_PENDING_TASKS, -1),
        )
        return WearDayReset.statsForToday(stats, prefs.getLong(KEY_STATS_DAY_START_MILLIS, 0L), now)
    }

    fun readLastSyncAtMillis(context: Context): Long? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return if (prefs.contains(KEY_LAST_SYNC_AT_MILLIS)) {
            prefs.getLong(KEY_LAST_SYNC_AT_MILLIS, 0L)
        } else {
            null
        }
    }

    fun persistThemeColors(context: Context, colors: WearThemeColors) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_ID, colors.themeId)
            .putLong(KEY_POMODORO_COLOR, colors.pomodoroColor)
            .putLong(KEY_FLOWTIME_COLOR, colors.flowtimeColor)
            .putLong(KEY_TIMEBLOCK_COLOR, colors.timeBlockColor)
            .putLong(KEY_STOPWATCH_COLOR, colors.stopwatchColor)
            .putLong(KEY_STREAK_COLOR, colors.streakColor)
            .apply()
    }

    fun readThemeColors(context: Context): WearThemeColors {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return WearThemeColors(
            themeId = prefs.getString(KEY_THEME_ID, "classic") ?: "classic",
            pomodoroColor = prefs.getLong(KEY_POMODORO_COLOR, 0xFFE84D3D),
            flowtimeColor = prefs.getLong(KEY_FLOWTIME_COLOR, 0xFF3385EB),
            timeBlockColor = prefs.getLong(KEY_TIMEBLOCK_COLOR, 0xFF8F45DD),
            stopwatchColor = prefs.getLong(KEY_STOPWATCH_COLOR, 0xFF2DB870),
            streakColor = prefs.getLong(KEY_STREAK_COLOR, 0xFFFF991A),
        )
    }

    fun persistIsPro(context: Context, isPro: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_IS_PRO, isPro)
            .apply()
    }

    fun readIsPro(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_IS_PRO, false)
    }
    }