package dev.creapolis.pepinillo.domain.timer

import android.os.SystemClock
import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.di.ApplicationScope
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.platform.feedback.FeedbackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import dev.creapolis.pepinillo.domain.tasks.FocusGaps
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FocusEngine @Inject constructor(
    private val sessionRepository: SessionRepository,
    private val taskRepository: TaskRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val feedbackManager: FeedbackManager,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(FocusTimerState())
    val state: StateFlow<FocusTimerState> = _state.asStateFlow()

    private val phaseCompleteMutex = Mutex()

    /** Emits whenever a work session is recorded (not breaks), stopped early or not. */
    private val _workSessionCompleted = MutableSharedFlow<WorkSessionEnd>(extraBufferCapacity = 1)
    val workSessionCompleted: SharedFlow<WorkSessionEnd> = _workSessionCompleted.asSharedFlow()

    /** Emits a snapshot of a work session that failed to persist, so the UI can offer retry. */
    private val _sessionSaveFailed = MutableSharedFlow<FailedSession>(extraBufferCapacity = 1)
    val sessionSaveFailed: SharedFlow<FailedSession> = _sessionSaveFailed.asSharedFlow()

    private var timerJob: Job? = null
    private var startJob: Job? = null
    private var prefsObserverJob: Job? = null

    // Cached preferences for use in the tick loop (avoids reading DataStore every 250ms)
    private var cachedPrefs: UserPreferences = UserPreferences()

    init {
        // Observe preference changes while idle so the displayed time
        // reflects the latest settings without waiting for play to be pressed.
        startIdlePrefsObserver()
    }

    /**
     * Keeps totalMillis in sync with user preferences while the timer is idle.
     * This runs for the entire lifetime of the singleton and only acts when
     * the timer is NOT running/paused (the active-session observer handles those states).
     */
    private fun startIdlePrefsObserver() {
        scope.launch {
            var lastPrefs: UserPreferences? = null
            prefsRepo.preferences.collect { newPrefs ->
                val oldPrefs = lastPrefs
                lastPrefs = newPrefs
                if (oldPrefs == null) return@collect
                dropReplacedAdjustments(oldPrefs, newPrefs)

                val s = _state.value
                if (s.status != TimerStatus.Idle && s.status != TimerStatus.WaitingForNext) return@collect

                val oldTotalMillis = getTotalMillis(s.mode, s.phase, oldPrefs)
                val newTotalMillis = getTotalMillis(s.mode, s.phase, newPrefs)
                if (oldTotalMillis != newTotalMillis) {
                    _state.update { it.copy(totalMillis = newTotalMillis) }
                }
            }
        }
    }

    // Pause / interruption tracking (internal, not exposed in FocusTimerState)
    private var pauseCount: Int = 0
    private var pauseStartTime: Long = 0L
    private var totalPauseMillis: Long = 0L
    private var interruptionCount: Int = 0
    private var pomodoroNumber: Int = 1

    init {
        // Observe preference changes and update the active timer's totalMillis in real-time.
        // This ensures that when the user changes Pomodoro/Block duration in Settings while
        // a timer is running or paused, the displayed remaining time updates immediately.
        scope.launch {
            var lastPrefs: UserPreferences? = null
            prefsRepo.preferences.collect { prefs ->
                val oldPrefs = lastPrefs
                lastPrefs = prefs
                cachedPrefs = prefs
                if (oldPrefs == null) return@collect
                val s = _state.value
                if (s.status != TimerStatus.Running && s.status != TimerStatus.Paused) return@collect
                // Only a change to this phase's own duration moves the timer: any other
                // setting must leave an adjusted session (#1158) at the length it started with.
                val newTotalMillis = getTotalMillis(s.mode, s.phase, prefs)
                if (newTotalMillis != getTotalMillis(s.mode, s.phase, oldPrefs)) {
                    _state.update { it.copy(totalMillis = newTotalMillis) }
                }
            }
        }
    }

    // Day-change tracking for mid-session midnight crossing
    @Volatile private var currentDayStartMillis: Long = SessionRepository.startOfDay(System.currentTimeMillis())
    @Volatile private var nextDayStartMillis: Long = calculateNextDayStart(currentDayStartMillis)

    private fun calculateNextDayStart(dayStartMillis: Long): Long {
        val cal = java.util.Calendar.getInstance().apply {
            timeInMillis = dayStartMillis
            add(java.util.Calendar.DAY_OF_YEAR, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /**
     * Resets daily counters when the calendar day changes.
     * Safe to call from the main thread (BroadcastReceiver) or from the timer coroutine.
     * Does NOT interrupt an in-progress session — the current session completes normally
     * and is counted as #1 of the new day.
     */
    fun onDayChanged() {
        val newDayStart = SessionRepository.startOfDay(System.currentTimeMillis())
        if (newDayStart == currentDayStartMillis) return
        currentDayStartMillis = newDayStart
        nextDayStartMillis = calculateNextDayStart(newDayStart)
        _state.update { it.copy(completedSessions = 0) }
        pomodoroNumber = 1
        sessionRepository.notifyDayChanged()
    }

    suspend fun selectMode(mode: FocusMode) {
        if (_state.value.status != TimerStatus.Idle) return
        val prefs = prefsRepo.preferences.first()
        _state.value = FocusTimerState(
            mode = mode,
            totalMillis = getTotalMillis(mode, FocusPhase.Work, prefs),
            linkedTaskId = _state.value.linkedTaskId,
        )
    }

    /** Restores timer state after process death (START_STICKY service restart). */
    suspend fun restoreState(
        mode: FocusMode,
        phase: FocusPhase,
        elapsedMillis: Long,
        totalMillis: Long,
        completedSessions: Int,
        sessionStartTime: Long,
        status: TimerStatus = TimerStatus.Running,
        savedDayStart: Long = 0L,
        linkedTaskId: String? = null,
        pomodoroNumber: Int = 1,
        pauseCount: Int = 0,
        totalPauseMillis: Long = 0L,
    ) {
        this.pomodoroNumber = pomodoroNumber
        this.pauseCount = pauseCount
        this.totalPauseMillis = totalPauseMillis

        // If the day changed since the last save, reset the cycle counter
        val effectiveCompletedSessions = if (savedDayStart != 0L) {
            val currentDay = SessionRepository.startOfDay(System.currentTimeMillis())
            if (savedDayStart != currentDay) {
                currentDayStartMillis = currentDay
                nextDayStartMillis = calculateNextDayStart(currentDay)
                this.pomodoroNumber = 1
                sessionRepository.notifyDayChanged()
                0
            } else completedSessions
        } else completedSessions

        val prefs = prefsRepo.preferences.first()
        cachedPrefs = prefs
        val resolvedTotal = if (totalMillis > 0L) totalMillis else getTotalMillis(mode, phase, prefs)

        // Restore WaitingForNext without starting timer loop
        if (status == TimerStatus.WaitingForNext) {
            _state.value = FocusTimerState(
                mode = mode,
                phase = phase,
                status = TimerStatus.WaitingForNext,
                totalMillis = resolvedTotal,
                completedSessions = effectiveCompletedSessions,
                linkedTaskId = linkedTaskId,
            )
            return
        }

        // Restore Paused without starting timer loop (pause wall time must not advance elapsed)
        if (status == TimerStatus.Paused) {
            // The pause went on while the process was dead: everything since the start that is
            // not work is pause. Keep counting it, or the next recovery takes it for work.
            val now = System.currentTimeMillis()
            pauseStartTime = now
            if (sessionStartTime > 0L) {
                this.totalPauseMillis = (now - sessionStartTime - elapsedMillis).coerceAtLeast(totalPauseMillis)
            }
            _state.value = FocusTimerState(
                mode = mode,
                phase = phase,
                status = TimerStatus.Paused,
                elapsedMillis = elapsedMillis,
                totalMillis = resolvedTotal,
                completedSessions = effectiveCompletedSessions,
                sessionStartTime = sessionStartTime,
                linkedTaskId = linkedTaskId,
            )
            return
        }

        // #513: recompute elapsed from wall-clock on recovery. The saved elapsedMillis is a
        // ≤1s-stale snapshot; after a long reboot the real elapsed (sessionStart → now, minus the
        // accumulated pause time) can be much larger — and may have already crossed total. Using
        // the stale value would rewind the countdown (and could resurrect a session that already
        // completed while the process was dead). sessionStartTime == 0 means we never anchored the
        // session to wall-clock (e.g. legacy/edge state) — fall back to the saved snapshot.
        val effectiveElapsed = if (sessionStartTime > 0L) {
            val now = System.currentTimeMillis()
            val wallClockElapsed = now - sessionStartTime - totalPauseMillis
            // Never rewind below the persisted snapshot — guards against clock skew / NTP jumps
            // that would make `now` appear older than sessionStartTime.
            wallClockElapsed.coerceAtLeast(elapsedMillis).coerceAtLeast(0L)
        } else {
            elapsedMillis
        }

        // If the phase already completed while the process was dead, handle it
        if (mode != FocusMode.Flow && mode != FocusMode.Chrono && effectiveElapsed >= resolvedTotal) {
            _state.value = FocusTimerState(
                mode = mode,
                phase = phase,
                status = TimerStatus.Running,
                elapsedMillis = resolvedTotal,
                totalMillis = resolvedTotal,
                completedSessions = effectiveCompletedSessions,
                sessionStartTime = sessionStartTime,
                linkedTaskId = linkedTaskId,
            )
            onPhaseComplete(lateMillis = effectiveElapsed - resolvedTotal)
        } else {
            _state.value = FocusTimerState(
                mode = mode,
                phase = phase,
                status = TimerStatus.Running,
                elapsedMillis = effectiveElapsed,
                totalMillis = resolvedTotal,
                completedSessions = effectiveCompletedSessions,
                sessionStartTime = sessionStartTime,
                linkedTaskId = linkedTaskId,
            )
            startTimerLoop()
        }
    }

    fun start() {
        val current = _state.value
        if (current.status == TimerStatus.Running) return

        // Accumulate pause duration when resuming from Paused
        if (current.status == TimerStatus.Paused && pauseStartTime > 0L) {
            totalPauseMillis += System.currentTimeMillis() - pauseStartTime
            pauseStartTime = 0L
        }

        // Reset tracking fields when starting a fresh session
        if (current.status == TimerStatus.Idle || current.status == TimerStatus.WaitingForNext) {
            pauseCount = 0
            pauseStartTime = 0L
            totalPauseMillis = 0L
            interruptionCount = 0
        }        // Seed completedSessions from DB if starting fresh (Idle or WaitingForNext with 0 sessions)
        if (current.mode == FocusMode.Pomodoro && current.status == TimerStatus.Idle) {
            _state.update {
                it.copy(
                    status = TimerStatus.Running,
                    sessionStartTime = if (it.sessionStartTime == 0L) System.currentTimeMillis() else it.sessionStartTime,
                )
            }
            startJob?.cancel()
            val job = scope.launch {
                val todayCount = sessionRepository.getTodayPomodoroWorkCount()
                if (!isActive || startJob != coroutineContext[Job]) return@launch
                pomodoroNumber = todayCount + 1
                _state.update { s ->
                    if (s.status == TimerStatus.Running) s.copy(completedSessions = todayCount) else s
                }
            }
            startJob = job
            startTimerLoop()
            return
        }

        _state.update {
            it.copy(
                status = TimerStatus.Running,
                sessionStartTime = if (it.sessionStartTime == 0L) System.currentTimeMillis() else it.sessionStartTime,
            )
        }

        startTimerLoop()
    }

    /**
     * Starts observing preference changes during an active timer session.
     * Updates cachedPrefs and recalculates remaining time if necessary.
     */
    private fun startPrefsObserver() {
        prefsObserverJob?.cancel()
        prefsObserverJob = scope.launch {
            prefsRepo.preferences.collect { newPrefs ->
                val oldPrefs = cachedPrefs
                cachedPrefs = newPrefs

                val s = _state.value
                if (s.status != TimerStatus.Running) return@collect

                // If we're in a timed mode (not Flow/Chrono) and the relevant duration changed,
                // recalculate the total time and check if timer should complete
                if (s.mode != FocusMode.Flow && s.mode != FocusMode.Chrono) {
                    val oldTotalMillis = getTotalMillis(s.mode, s.phase, oldPrefs)
                    val newTotalMillis = getTotalMillis(s.mode, s.phase, newPrefs)

                    // Only update if the settings duration actually changed
                    if (oldTotalMillis != newTotalMillis) {
                        _state.update { it.copy(totalMillis = newTotalMillis) }

                        // If elapsed time already exceeds new duration, complete the phase immediately
                        if (s.elapsedMillis >= newTotalMillis) {
                            onPhaseComplete()
                        }
                    }
                }

                // Also handle Flow mode min minutes changes
                if (s.mode == FocusMode.Flow) {
                    val oldMinMillis = oldPrefs.flowtimeMinMinutes * 60 * 1000L
                    val newMinMillis = newPrefs.flowtimeMinMinutes * 60 * 1000L
                    if (oldMinMillis != newMinMillis && !s.breakSuggested && s.elapsedMillis >= newMinMillis) {
                        _state.update { it.copy(breakSuggested = true) }
                        feedbackManager.onFeedbackPulse()
                    }
                }
            }
        }
    }

    /**
     * Creates a new timer tick loop. Called by start() for user actions, and directly
     * by onPhaseComplete()/restoreState() to bypass the Running guard in start().
     *
     * @param cancelPrevious When false, skips cancelling the current timerJob. Used when
     *   called from within onPhaseComplete() (which runs inside the current timerJob)
     *   to avoid self-cancellation. The old coroutine exits naturally via break.
     */
    private fun startTimerLoop(cancelPrevious: Boolean = true) {
        if (cancelPrevious) timerJob?.cancel()
        timerJob = scope.launch {
            // Cache prefs at session start
            cachedPrefs = prefsRepo.preferences.first()

            // Start observing preference changes during the active session
            startPrefsObserver()

            // 4 Hz tick rate — matches iOS; wall-clock anchoring keeps elapsed accurate regardless
            val tickInterval = 250L
            // Use wall-clock anchoring to avoid drift from delay() imprecision
            val loopStartRealtime = SystemClock.elapsedRealtime()
            val initialElapsed = _state.value.elapsedMillis

            // Tracks the last whole-minute boundary crossed for the periodic tick-pulse haptic.
            // Fires feedbackManager.onTimerTickPulse() every 60s of real elapsed time (opt-in).
            var lastTickPulseSecond = (initialElapsed / 1000L).toInt()

            while (true) {
                delay(tickInterval)
                val s = _state.value
                if (s.status != TimerStatus.Running) break

                val newElapsed = initialElapsed + (SystemClock.elapsedRealtime() - loopStartRealtime)
                _state.update { it.copy(elapsedMillis = newElapsed) }

                // Backstop: detect midnight crossing in case the broadcast was missed
                if (System.currentTimeMillis() >= nextDayStartMillis) {
                    onDayChanged()
                }

                // Periodic haptic tick: fire once each time a new 60s boundary is crossed.
                if (cachedPrefs.hapticTimerTickEnabled) {
                    val currentSecond = (newElapsed / 1000L).toInt()
                    if (currentSecond / 60 > lastTickPulseSecond / 60) {
                        lastTickPulseSecond = currentSecond
                        feedbackManager.onTimerTickPulse()
                    }
                }

                // Flowtime: suggest break after minimum session time
                if (s.mode == FocusMode.Flow && !s.breakSuggested) {
                    val minMillis = cachedPrefs.flowtimeMinMinutes * 60 * 1000L
                    if (newElapsed >= minMillis) {
                        _state.update { it.copy(breakSuggested = true) }
                        feedbackManager.onFeedbackPulse()
                    }
                }

                // Blocks: midpoint check-in
                if (s.mode == FocusMode.Blocks && cachedPrefs.midpointCheckIn && !s.midpointTriggered) {
                    if (s.totalMillis > 0 && newElapsed >= s.totalMillis / 2) {
                        _state.update { it.copy(midpointTriggered = true) }
                        feedbackManager.onFeedbackPulse()
                    }
                }

                // Check completion for countdown modes
                if (s.mode != FocusMode.Flow && s.mode != FocusMode.Chrono) {
                    if (newElapsed >= s.totalMillis) {
                        onPhaseComplete(lateMillis = newElapsed - s.totalMillis)
                        break
                    }
                }
            }
        }
    }

    /**
     * Milliseconds until the running session next has something to announce, or null.
     * The CPU sleeps with the screen off, so someone has to wake it up for that.
     */
    fun millisToNextAlert(s: FocusTimerState): Long? {
        if (s.status != TimerStatus.Running) return null
        val at = when (s.mode) {
            FocusMode.Chrono -> return null
            FocusMode.Flow -> if (s.breakSuggested) return null else cachedPrefs.flowtimeMinMinutes * 60 * 1000L
            FocusMode.Blocks ->
                if (cachedPrefs.midpointCheckIn && !s.midpointTriggered) s.totalMillis / 2 else s.totalMillis
            else -> s.totalMillis
        }
        return (at - s.elapsedMillis).coerceAtLeast(0L)
    }

    fun pause() {
        if (_state.value.status != TimerStatus.Running) return
        startJob?.cancel()
        startJob = null
        timerJob?.cancel()
        prefsObserverJob?.cancel()
        pauseCount++
        pauseStartTime = System.currentTimeMillis()
        _state.update { it.copy(status = TimerStatus.Paused) }
    }

    /** Skip the current phase and advance to the next one (e.g. skip break → start work). */
    fun skipPhase() {
        val s = _state.value
        if (s.status != TimerStatus.Running && s.status != TimerStatus.WaitingForNext) return
        // Only allow skip during break phases (matches iOS behavior)
        if (s.phase != FocusPhase.ShortBreak && s.phase != FocusPhase.LongBreak) return
        timerJob?.cancel()
        // The user ended the break themselves: announcing "Break is over!" back is noise.
        scope.launch { onPhaseComplete(announce = false) }
    }

    fun stop() {
        startJob?.cancel()
        startJob = null
        timerJob?.cancel()
        prefsObserverJob?.cancel()
        // If paused at the time of stop, accumulate remaining pause duration
        if (pauseStartTime > 0L) {
            totalPauseMillis += System.currentTimeMillis() - pauseStartTime
            pauseStartTime = 0L
        }
        val snapshot = _state.value
        blockDurationOverrideMillis = null
        // Reset synchronously so a racing startJob cannot leave the timer Running.
        _state.value = FocusTimerState(
            mode = snapshot.mode,
            totalMillis = getTotalMillis(snapshot.mode, FocusPhase.Work, cachedPrefs),
            linkedTaskId = snapshot.linkedTaskId,
            completedSessions = snapshot.completedSessions,
        )
        scope.launch {
            if (snapshot.elapsedMillis > 0 && snapshot.sessionStartTime > 0) {
                recordSession(
                    snapshot,
                    wasCompleted = ManualStopRule.countsAsCompleted(snapshot.mode, snapshot.phase, snapshot.elapsedMillis),
                )
            }
        }
    }

    fun linkTask(taskId: String?) {
        _state.update { it.copy(linkedTaskId = taskId) }
    }

    /**
     * Per-launch duration override for Time Block (#1031): «dónde cabe foco»
     * launches clamp the block to the calendar gap (min(user duration, gap, 480)
     * computed by the caller) instead of the configured timeBlockMinutes. The
     * override applies to THIS start only and clears on stop/phase-complete so
     * every later Blocks start returns to the user's configured duration.
     */
    @Volatile
    private var blockDurationOverrideMillis: Long? = null

    fun startBlockWithDuration(durationMinutes: Int) {
        val clamped = durationMinutes.coerceIn(1, FocusGaps.MAX_BLOCK_MINUTES)
        blockDurationOverrideMillis = clamped * 60_000L
        // selectMode already stamped the configured duration into the state —
        // this launch starts from the override, so restamp it now.
        _state.update {
            if (it.status != TimerStatus.Running && it.status != TimerStatus.Paused) {
                it.copy(totalMillis = clamped * 60_000L)
            } else {
                it
            }
        }
        start()
    }

    /**
     * Duration set with the −/+ buttons on Focus (#1158, parity with iOS #848).
     * Held in memory until the user changes that duration in Settings, which is
     * why it remembers the [settingMinutes] it was made against.
     */
    private data class DurationAdjustment(val settingMinutes: Int, val minutes: Int)

    @Volatile
    private var pomodoroAdjustment: DurationAdjustment? = null

    @Volatile
    private var blockAdjustment: DurationAdjustment? = null

    /** Changes the next session's length while idle; ignored past the mode's limits. */
    fun adjustDuration(deltaMinutes: Int) {
        val s = _state.value
        if (s.status != TimerStatus.Idle) return
        val range = durationRange(s.mode) ?: return
        val minutes = (s.totalMillis / 60_000L).toInt() + deltaMinutes
        if (minutes !in range) return
        when (s.mode) {
            FocusMode.Pomodoro ->
                pomodoroAdjustment = DurationAdjustment(cachedPrefs.pomodoroMinutes, minutes)
            else ->
                blockAdjustment = DurationAdjustment(cachedPrefs.timeBlockMinutes, minutes)
        }
        _state.update {
            if (it.status == TimerStatus.Idle && it.mode == s.mode) it.copy(totalMillis = minutes * 60_000L) else it
        }
    }

    private fun dropReplacedAdjustments(old: UserPreferences, new: UserPreferences) {
        if (old.pomodoroMinutes != new.pomodoroMinutes) pomodoroAdjustment = null
        if (old.timeBlockMinutes != new.timeBlockMinutes) blockAdjustment = null
    }

    private fun DurationAdjustment?.minutesFor(settingMinutes: Int): Int =
        this?.takeIf { it.settingMinutes == settingMinutes }?.minutes ?: settingMinutes

    /**
     * @param lateMillis how long ago the phase really ended: the phone can sleep through
     *   the end, and that time is neither focus nor part of the session.
     */
    private suspend fun onPhaseComplete(announce: Boolean = true, lateMillis: Long = 0L) {
        if (!phaseCompleteMutex.tryLock()) return
        try {
            blockDurationOverrideMillis = null
            val s = _state.value.let {
                if (lateMillis > 0L) it.copy(elapsedMillis = it.elapsedMillis.coerceAtMost(it.totalMillis)) else it
            }

            // Sound/haptic/notification feedback on phase completion
            if (announce) feedbackManager.onPhaseComplete(s.mode, s.phase)

            // Record the completed phase as a session
            val saveSuccessful = recordSession(s, wasCompleted = true, endedAt = System.currentTimeMillis() - lateMillis)

            val prefs = prefsRepo.preferences.first()

            when {
                // Pomodoro mode: cycle through work → break → work → ... → long break
                s.mode == FocusMode.Pomodoro && s.phase == FocusPhase.Work -> {
                    val newCompleted = if (saveSuccessful) s.completedSessions + 1 else s.completedSessions
                    val isLongBreak = prefs.sessionsBeforeLongBreak > 0 &&
                        newCompleted > 0 && newCompleted % prefs.sessionsBeforeLongBreak == 0
                    val breakMillis = if (isLongBreak) {
                        prefs.longBreakMinutes * 60 * 1000L
                    } else {
                        prefs.shortBreakMinutes * 60 * 1000L
                    }
                    _state.value = FocusTimerState(
                        mode = FocusMode.Pomodoro,
                        phase = if (isLongBreak) FocusPhase.LongBreak else FocusPhase.ShortBreak,
                        status = if (prefs.autoStartBreaks) TimerStatus.Running else TimerStatus.WaitingForNext,
                        totalMillis = breakMillis,
                        completedSessions = newCompleted,
                        linkedTaskId = s.linkedTaskId,
                        sessionStartTime = if (prefs.autoStartBreaks) System.currentTimeMillis() else 0L,
                    )
                    if (prefs.autoStartBreaks) startTimerLoop(cancelPrevious = false)
                }

                s.mode == FocusMode.Pomodoro && (s.phase == FocusPhase.ShortBreak || s.phase == FocusPhase.LongBreak) -> {
                    pomodoroNumber = s.completedSessions + 1
                    // Reset pause/interruption tracking for the new work session
                    pauseCount = 0
                    pauseStartTime = 0L
                    totalPauseMillis = 0L
                    interruptionCount = 0
                    _state.value = FocusTimerState(
                        mode = FocusMode.Pomodoro,
                        phase = FocusPhase.Work,
                        status = if (prefs.autoStartNextPomodoro) TimerStatus.Running else TimerStatus.WaitingForNext,
                        totalMillis = getTotalMillis(FocusMode.Pomodoro, FocusPhase.Work, prefs),
                        completedSessions = s.completedSessions,
                        linkedTaskId = s.linkedTaskId,
                        sessionStartTime = if (prefs.autoStartNextPomodoro) System.currentTimeMillis() else 0L,
                    )
                    if (prefs.autoStartNextPomodoro) startTimerLoop(cancelPrevious = false)
                }

                // Blocks mode: just stop when done
                s.mode == FocusMode.Blocks -> {
                    _state.value = FocusTimerState(
                        mode = FocusMode.Blocks,
                        totalMillis = getTotalMillis(FocusMode.Blocks, FocusPhase.Work, prefs),
                        completedSessions = if (saveSuccessful) s.completedSessions + 1 else s.completedSessions,
                        linkedTaskId = s.linkedTaskId,
                    )
                }

                else -> {
                    _state.value = FocusTimerState(
                        mode = s.mode,
                        totalMillis = getTotalMillis(s.mode, FocusPhase.Work, prefs),
                        linkedTaskId = s.linkedTaskId,
                    )
                }
            }
        } finally {
            phaseCompleteMutex.unlock()
        }
    }

    private suspend fun recordSession(
        s: FocusTimerState,
        wasCompleted: Boolean = true,
        endedAt: Long = System.currentTimeMillis(),
    ): Boolean {
        if (s.elapsedMillis < 1000) return true // ignore sessions shorter than 1 second

        val targetMillis = if (s.mode == FocusMode.Flow || s.mode == FocusMode.Chrono) null else s.totalMillis
        val sessionId = sessionRepository.recordSession(
            mode = s.mode.name,
            startTime = s.sessionStartTime,
            endTime = endedAt,
            durationMillis = s.elapsedMillis,
            linkedTaskId = s.linkedTaskId,
            phase = s.phase.name,
            wasCompleted = wasCompleted,
            interruptions = interruptionCount,
            pauseCount = pauseCount,
            totalPauseMillis = totalPauseMillis,
            pomodoroNumber = if (s.mode == FocusMode.Pomodoro && s.phase == FocusPhase.Work) pomodoroNumber else null,
            targetDurationMillis = targetMillis,
        )

        if (sessionId == null) {
            // Persistence failed (DB I/O, constraint, disk full). Surface it so the UI can offer retry,
            // instead of silently losing the session. Pomodoro count is NOT incremented on failure
            // to preserve consistency (no +1 pomodoro without a recorded session).
            _sessionSaveFailed.tryEmit(
                FailedSession(
                    mode = s.mode.name,
                    startTime = s.sessionStartTime,
                    endTime = endedAt,
                    durationMillis = s.elapsedMillis,
                    linkedTaskId = s.linkedTaskId,
                    phase = s.phase.name,
                    wasCompleted = wasCompleted,
                    interruptions = interruptionCount,
                    pauseCount = pauseCount,
                    totalPauseMillis = totalPauseMillis,
                    pomodoroNumber = if (s.mode == FocusMode.Pomodoro && s.phase == FocusPhase.Work) pomodoroNumber else null,
                    targetDurationMillis = targetMillis,
                ),
            )
            return false
        }

        // Emit event for work session completion (for journal UI)
        if (s.phase == FocusPhase.Work) {
            _workSessionCompleted.tryEmit(WorkSessionEnd(sessionId, s.linkedTaskId, wasCompleted, s.elapsedMillis))
        }

        // Increment pomodoro count on linked task only after a successful save (consistency).
        if (s.linkedTaskId != null && countsAsTaskPomodoro(s.mode.name, s.phase.name, wasCompleted)) {
            taskRepository.incrementPomodoros(s.linkedTaskId)
        }
        return true
    }

    /** Re-attempt persisting a [FailedSession]. Returns the new session id, or null if it failed again. */
    suspend fun retrySaveSession(failed: FailedSession): String? {
        val sessionId = sessionRepository.recordSession(
            mode = failed.mode,
            startTime = failed.startTime,
            endTime = failed.endTime,
            durationMillis = failed.durationMillis,
            linkedTaskId = failed.linkedTaskId,
            phase = failed.phase,
            wasCompleted = failed.wasCompleted,
            interruptions = failed.interruptions,
            pauseCount = failed.pauseCount,
            totalPauseMillis = failed.totalPauseMillis,
            pomodoroNumber = failed.pomodoroNumber,
            targetDurationMillis = failed.targetDurationMillis,
        )
        if (sessionId != null && failed.linkedTaskId != null &&
            countsAsTaskPomodoro(failed.mode, failed.phase, failed.wasCompleted)
        ) {
            taskRepository.incrementPomodoros(failed.linkedTaskId)
        }
        return sessionId
    }

    /** Only a finished Pomodoro counts on its task, as in `saveSession` on iOS. */
    private fun countsAsTaskPomodoro(mode: String, phase: String, wasCompleted: Boolean): Boolean =
        wasCompleted && mode == FocusMode.Pomodoro.name && phase == FocusPhase.Work.name

    /**
     * Snapshot of the internal pause/interruption counters so they can be persisted across process
     * death (#504). These fields are not part of [FocusTimerState] (they are session-scoped engine
     * bookkeeping), so recovery state must request them explicitly via this method.
     *
     * [pauseStartTime] is folded into [totalPauseMillis] when the timer is currently paused so the
     * restored total reflects the pause in flight at the moment of death.
     */
    fun snapshotPauseMetrics(): PauseMetrics {
        val effectiveTotalPause = if (pauseStartTime > 0L) {
            totalPauseMillis + (System.currentTimeMillis() - pauseStartTime)
        } else totalPauseMillis
        return PauseMetrics(
            pauseCount = pauseCount,
            totalPauseMillis = effectiveTotalPause,
        )
    }

    private fun getTotalMillis(mode: FocusMode, phase: FocusPhase, prefs: UserPreferences): Long = when {
        mode == FocusMode.Pomodoro && phase == FocusPhase.Work ->
            pomodoroAdjustment.minutesFor(prefs.pomodoroMinutes) * 60 * 1000L
        mode == FocusMode.Pomodoro && phase == FocusPhase.ShortBreak -> prefs.shortBreakMinutes * 60 * 1000L
        mode == FocusMode.Pomodoro && phase == FocusPhase.LongBreak -> prefs.longBreakMinutes * 60 * 1000L
        mode == FocusMode.Blocks -> blockDurationOverrideMillis
            ?: (blockAdjustment.minutesFor(prefs.timeBlockMinutes) * 60 * 1000L)
        else -> 0L
    }

    /**
     * Test-only hook: forces the engine status without driving the full timer loop, so lifecycle
     * collectors (e.g. the soundscape fade policy in FocusViewModel, #525) can be exercised against
     * `WaitingForNext` / `Idle` without waiting for a 25-minute Pomodoro to elapse. Preserves the
     * current mode/phase/metrics so downstream `copy` logic stays consistent.
     */
    @androidx.annotation.VisibleForTesting
    fun setStatusForTesting(status: TimerStatus) {
        timerJob?.cancel()
        _state.update { it.copy(status = status) }
    }
}

/**
 * Persistable snapshot of the engine's pause counters (#504). See [FocusEngine.snapshotPauseMetrics].
 */
data class PauseMetrics(
    val pauseCount: Int = 0,
    val totalPauseMillis: Long = 0L,
)

/** Minutes the −/+ buttons can reach, or null for modes with no set duration (#1158). */
fun durationRange(mode: FocusMode): IntRange? = when (mode) {
    FocusMode.Pomodoro -> 5..120
    FocusMode.Blocks -> 5..480
    else -> null
}

/** A recorded work session: the task it was linked to and whether it counted as completed. */
data class WorkSessionEnd(
    val sessionId: String,
    val linkedTaskId: String?,
    val wasCompleted: Boolean,
    val elapsedMillis: Long,
) {
    /** Stopped within the first minute: an accidental start, not worth a reflection. */
    val isAccidental: Boolean
        get() = !wasCompleted && elapsedMillis < ManualStopRule.MIN_COMPLETED_MILLIS
}

/** Snapshot of a session whose persistence failed, retained so the UI can offer retry. */
data class FailedSession(
    val mode: String,
    val startTime: Long,
    val endTime: Long,
    val durationMillis: Long,
    val linkedTaskId: String?,
    val phase: String,
    val wasCompleted: Boolean,
    val interruptions: Int,
    val pauseCount: Int,
    val totalPauseMillis: Long,
    val pomodoroNumber: Int?,
    val targetDurationMillis: Long?,
)
