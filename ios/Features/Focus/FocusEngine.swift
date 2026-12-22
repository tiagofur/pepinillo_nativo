// FocusEngine.swift
// Pepinillo — Deep Work Companion for Apple
//
// The unified focus engine that drives ALL 4 modes through a single actor.
// Uses Date arithmetic (not Timer.scheduledTimer) for drift-free accuracy.
//
// Architecture:
// - Receives a FocusModeStrategy at session start
// - Delegates all mode-specific logic to the strategy
// - Manages timing, pausing, phase transitions, and session lifecycle
// - Broadcasts state via AsyncStream for the TCA reducer to consume
//
// Why an Actor?
// - Timer state is mutable and accessed from multiple contexts (UI, background, Watch)
// - Actor isolation guarantees thread safety without manual locking
// - Swift 6 strict concurrency compatible

import Foundation

// MARK: - Engine Events
// FocusEngineEvent is defined in FocusModels.swift so it's available to all targets.

// MARK: - Focus Engine Actor

public actor FocusEngine {
    // MARK: - Private State

    private var strategy: (any FocusModeStrategy)?
    private var config: FocusConfig = .default
    private var timerTask: Task<Void, Never>?
    private var state: FocusSessionState?

    // Date-based timing (drift-free)
    private var phaseStartDate: Date?
    /// When the current phase began. Unlike `phaseStartDate` it never moves:
    /// it is the start time of a saved Pomodoro (#1193).
    private var phaseStartedAt: Date?
    /// Widget commands issued before this are leftovers. A resumed session keeps
    /// its original `startedAt`, so that date cannot tell them apart.
    private var commandsValidFrom: Date?
    private var totalPausedDuration: TimeInterval = 0

    // S1: accumulated focus-phase time across phase transitions within one session.
    // stop() reports it as FocusSessionResult.totalFocusSeconds.
    private var accumulatedFocusSeconds: TimeInterval = 0

    // For Pomodoro: track which number we're on across phase transitions
    private var currentPomodoroNumber: Int = 1

    // Waiting-for-next-phase gate (auto-start OFF)
    // When set, the tick loop is suspended and the user must call startNextPhase().
    private var pendingNextPhase: FocusPhase?

    // Pause tracking
    private var pauseCount: Int = 0

    // Flowtime: emit breakSuggested once per flow phase when threshold is reached
    private var breakSuggestionEmitted = false

    // Time Block: emit midpointReached once per block phase
    private var midpointEmitted = false

    /// Widget/intent anchor end — when set, remaining derives from this instead of target − elapsed.
    private var phaseTimerEnd: Date?

    // Event broadcasting
    private var eventContinuation: AsyncStream<FocusEngineEvent>.Continuation?
    private(set) var events: AsyncStream<FocusEngineEvent>?

    // MARK: - Lifecycle

    public init() {
        let (stream, continuation) = AsyncStream<FocusEngineEvent>.makeStream()
        self.events = stream
        self.eventContinuation = continuation
    }

    deinit {
        timerTask?.cancel()
        eventContinuation?.finish()
    }

    // MARK: - Public API

    /// Start a new focus session with the given mode and configuration.
    public func start(
        mode: FocusMode,
        config: FocusConfig = .default,
        linkedTaskID: UUID? = nil,
        customDuration: TimeInterval? = nil,
        timerStart: Date? = nil,
        timerEnd: Date? = nil,
        completedWorkSessionsToday: Int = 0
    ) {
        // Cancel any existing session
        stop(completed: false)

        // Create a fresh event stream for the new session.
        eventContinuation?.finish()
        let (stream, continuation) = AsyncStream<FocusEngineEvent>.makeStream()
        self.events = stream
        self.eventContinuation = continuation

        let strategy = mode.strategy
        self.strategy = strategy
        self.config = config

        // Use custom duration for Time Block if provided
        var effectiveConfig = config
        if let custom = customDuration, mode == .timeBlock {
            effectiveConfig.defaultBlockDuration = custom
        }
        self.config = effectiveConfig

        let seededPomodoroNumber = mode == .pomodoro
            ? effectiveConfig.nextPomodoroNumber(completedWorkSessionsToday: completedWorkSessionsToday)
            : 1
        self.currentPomodoroNumber = seededPomodoroNumber

        let initialPhase = strategy.initialPhase(config: effectiveConfig)
        let targetDuration = strategy.targetDuration(config: effectiveConfig, phase: initialPhase)

        // Pomodoro starts at work(N, total) where N reflects today's completed sessions.
        let phase: FocusPhase
        if case .work(_, let total) = initialPhase, mode == .pomodoro {
            phase = .work(number: seededPomodoroNumber, total: total)
        } else if case .work(_, let total) = initialPhase {
            phase = .work(number: 1, total: total)
        } else {
            phase = initialPhase
        }

        // Calculate initial elapsed/remaining if started from widget anchors
        let now = Date.now
        let effectiveStart = timerStart ?? now
        let effectiveElapsed = now.timeIntervalSince(effectiveStart)
        let effectiveRemaining: TimeInterval?
        if let end = timerEnd {
            effectiveRemaining = max(0, end.timeIntervalSince(now))
        } else if let target = targetDuration {
            effectiveRemaining = max(0, target - effectiveElapsed)
        } else {
            effectiveRemaining = nil
        }

        let progress: Double?
        if let target = targetDuration, target > 0, let remaining = effectiveRemaining {
            progress = min(max(1.0 - (remaining / target), 0), 1)
        } else if let target = targetDuration, target > 0 {
            progress = min(max(effectiveElapsed / target, 0), 1)
        } else {
            progress = nil
        }

        let sessionState = FocusSessionState(
            id: UUID(),
            mode: mode,
            phase: phase,
            startedAt: effectiveStart,
            elapsedSeconds: max(0, effectiveElapsed),
            targetDuration: targetDuration,
            remainingSeconds: effectiveRemaining,
            progress: progress,
            linkedTaskID: linkedTaskID,
            pomodoroNumber: mode == .pomodoro ? seededPomodoroNumber : nil,
            totalPomodoros: mode == .pomodoro ? effectiveConfig.pomodorosPerCycle : nil
        )

        self.state = sessionState
        self.phaseStartDate = effectiveStart
        self.phaseStartedAt = effectiveStart
        self.commandsValidFrom = effectiveStart
        self.phaseTimerEnd = timerEnd
        self.totalPausedDuration = 0
        self.accumulatedFocusSeconds = 0
        self.breakSuggestionEmitted = false
        self.midpointEmitted = false

        startTicking()
    }

    /// Adopt a killed session as live (Sprint-5 T1): rebuilds in-memory state
    /// from ghost anchors with wall-clock math. Only the focus observed from
    /// now on counts — absence is unmeasurable (no kill timestamp exists), so
    /// elapsed excludes it. `prior` brings back the focus of the phases before
    /// the ghost one (#1197). Emits nothing; ticking resumes below.
    /// Fail-closed: only an idle engine adopts (fresh-launch invariant).
    public func adoptGhostSession(
        mode: FocusMode,
        config: FocusConfig = .default,
        phase: FocusPhase,
        elapsed: TimeInterval,
        linkedTaskID: UUID? = nil,
        prior: PriorFocus = PriorFocus()
    ) {
        guard state == nil else { return }

        // Fresh event stream, like start().
        eventContinuation?.finish()
        let (stream, continuation) = AsyncStream<FocusEngineEvent>.makeStream()
        self.events = stream
        self.eventContinuation = continuation

        let strategy = mode.strategy
        self.strategy = strategy
        self.config = config

        let targetDuration = strategy.targetDuration(config: config, phase: phase)
        let effectiveElapsed = max(0, elapsed)
        let effectiveRemaining = targetDuration.map { max(0, $0 - effectiveElapsed) }

        let progress: Double?
        if let target = targetDuration, target > 0, let remaining = effectiveRemaining {
            progress = min(max(1.0 - (remaining / target), 0), 1)
        } else {
            progress = nil
        }

        let pomodoroNumber: Int?
        let totalPomodoros: Int?
        if case .work(let number, let total) = phase, mode == .pomodoro {
            pomodoroNumber = number
            totalPomodoros = total
            self.currentPomodoroNumber = number
        } else {
            pomodoroNumber = nil
            totalPomodoros = nil
            self.currentPomodoroNumber = 1
        }

        let now = Date.now
        var sessionState = FocusSessionState(
            id: UUID(),
            mode: mode,
            phase: phase,
            startedAt: prior.sessionStartedAt ?? now,
            elapsedSeconds: effectiveElapsed,
            targetDuration: targetDuration,
            remainingSeconds: effectiveRemaining,
            progress: progress,
            linkedTaskID: linkedTaskID,
            pomodoroNumber: pomodoroNumber,
            totalPomodoros: totalPomodoros
        )

        sessionState.priorFocusSeconds = prior.seconds

        self.state = sessionState
        self.phaseStartDate = now.addingTimeInterval(-effectiveElapsed)
        self.phaseStartedAt = self.phaseStartDate
        self.commandsValidFrom = now
        self.phaseTimerEnd = nil
        self.totalPausedDuration = 0
        self.accumulatedFocusSeconds = prior.seconds
        self.breakSuggestionEmitted = false
        self.midpointEmitted = false

        startTicking()
    }

    /// Resolve the ghost phase from the kind saved with the snapshot. Never guess
    /// it from the duration: a 5 or 15-minute Pomodoro lasts as long as a default
    /// break (#1180). Pure for testability.
    static func resolveGhostPhase(
        mode: FocusMode,
        phaseDuration: TimeInterval?,
        isBreak: Bool,
        isLongBreak: Bool,
        pomodoroNumber: Int?,
        config: FocusConfig
    ) -> FocusPhase {
        switch mode {
        case .pomodoro:
            if isLongBreak { return .longBreak }
            if isBreak { return .shortBreak }
            return .work(number: pomodoroNumber ?? 1, total: config.pomodorosPerCycle)
        case .flowtime:
            if let duration = phaseDuration {
                return .flowBreak(suggestedDuration: duration)
            }
            return .flow
        case .timeBlock:
            return .block
        case .stopwatch:
            return .freeform
        }
    }

    /// Resolved resume offer for a ghost snapshot (Sprint-5 T2): the exact inputs
    /// adoptGhostSession needs. Nil = ineligible (existing abandon path applies).
    struct GhostResumeSpec: Equatable, Sendable {
        let mode: FocusMode
        let phase: FocusPhase
        let elapsed: TimeInterval
        /// Wall-clock time left at resolve time; nil for open-ended modes.
        /// Drives the offer sheet and the widget-anchor rebuild on adopt.
        let remaining: TimeInterval?
        let linkedTaskID: UUID?
        /// Full duration the phase started with; nil for open-ended modes.
        var targetDuration: TimeInterval? = nil
        /// Focus done before this phase (Flowtime).
        var prior = PriorFocus()
    }

    /// Decide whether a ghost snapshot is resumable (Sprint-5 T2): wall-clock
    /// eligibility + phase/elapsed resolution. Pure for testability.
    /// - Timed ghosts (timerEnd present): eligible iff the end is still future
    ///   with >60s left and the phase started today. Elapsed = target − remaining.
    ///   A paused ghost uses its frozen remaining: its clock was stopped.
    /// - Open-ended ghosts (flow/stopwatch only): eligible iff started today;
    ///   elapsed = stale anchor as a lower bound (never over-claims).
    /// - Everything else (unknown mode, missing timerStart, timeBlock/pomodoro
    ///   without end): nil — corrupt or ambiguous, abandon path applies.
    static func resolveGhostResume(
        modeName: String?,
        timerStart: Date?,
        timerEnd: Date?,
        elapsedAnchor: TimeInterval,
        pausedRemaining: TimeInterval? = nil,
        isBreak: Bool = false,
        isLongBreak: Bool = false,
        pomodoroNumber: Int?,
        taskID: String?,
        now: Date = Date.now,
        calendar: Calendar = .current,
        config: FocusConfig = .default
    ) -> GhostResumeSpec? {
        guard let mode = modeName.flatMap({ FocusMode(rawValue: $0) }) else { return nil }
        guard let timerStart = timerStart else { return nil }
        guard calendar.isDate(timerStart, inSameDayAs: now) else { return nil }
        let linkedTaskID = taskID.flatMap({ UUID(uuidString: $0) })

        if let timerEnd {
            let remaining = pausedRemaining ?? timerEnd.timeIntervalSince(now)
            guard remaining > 60 else { return nil }
            let duration = pausedRemaining.map { max(0, elapsedAnchor) + $0 }
                ?? timerEnd.timeIntervalSince(timerStart)
            guard duration > 0 else { return nil }
            let phase = resolveGhostPhase(
                mode: mode,
                phaseDuration: duration,
                isBreak: isBreak,
                isLongBreak: isLongBreak,
                pomodoroNumber: pomodoroNumber,
                config: config
            )
            return GhostResumeSpec(
                mode: mode,
                phase: phase,
                elapsed: max(0, duration - remaining),
                remaining: remaining,
                linkedTaskID: linkedTaskID,
                targetDuration: duration
            )
        }

        guard mode == .flowtime || mode == .stopwatch else { return nil }
        let phase: FocusPhase = mode == .flowtime ? .flow : .freeform
        return GhostResumeSpec(mode: mode, phase: phase, elapsed: max(0, elapsedAnchor), remaining: nil, linkedTaskID: linkedTaskID)
    }

    /// Pause the current session.
    public func pause() {
        guard var current = state, !current.isPaused else { return }
        // FIX 4: During the waiting-for-next-phase hold the tick task is already
        // cancelled and no countdown is running. Pausing a hold has no meaningful
        // effect and would corrupt the hold bookkeeping (remaining = 0), causing
        // resume() → startTicking() → phaseComplete() to fire again (double
        // pomodoro increment). Guard here so pause is a no-op in this state.
        guard pendingNextPhase == nil else { return }
        current.isPaused = true
        current.pausedAt = Date.now
        // The timed phase is preserved across the pause: isPaused is the only
        // pause signal. Rewriting the phase to `.paused` would push "not a
        // break" down every consumer (app ring, widget, watch) and repaint a
        // paused break in work colors (issue: pause must keep break color).
        pauseCount += 1
        current.pauseCount = pauseCount
        state = current

        timerTask?.cancel()
        timerTask = nil

        emit(.tick(current))
    }

    /// Resume a paused session.
    public func resume() {
        // FIX 4: Mirror the pause() guard — if we somehow reach resume() while in the
        // waiting hold (e.g. Watch sends a resume after a pause that was itself a no-op),
        // do nothing. The hold is not a paused countdown; the CTA is the only exit.
        guard pendingNextPhase == nil else { return }
        guard var current = state, current.isPaused, let pauseStart = current.pausedAt else { return }

        let pauseDuration = Date.now.timeIntervalSince(pauseStart)
        totalPausedDuration += pauseDuration

        current.isPaused = false
        current.pausedAt = nil
        current.totalPausedDuration = totalPausedDuration

        // The timed phase survived the pause untouched — nothing to restore.

        // S2: shift a widget-adopted end anchor across the pause so the frozen
        // remaining time is preserved. Without this, tick() recomputes remaining
        // from the stale anchor and the pause is silently subtracted from the
        // phase (early completion + inflated stats). Only anchored sessions are
        // touched; anchorless sessions keep pure Date-arithmetic timing.
        if phaseTimerEnd != nil, let remaining = current.remainingSeconds {
            phaseTimerEnd = Date.now.addingTimeInterval(remaining)
        }

        state = current
        startTicking()
    }

    /// Stop the current session (user-initiated or completed).
    public func stop(completed: Bool = true) {
        guard let result = takeTerminalResult(completed: completed) else { return }
        emit(.sessionCompleted(result))
    }

    /// Stops without emitting to the event stream, returning the terminal result (S7).
    /// stopTapped uses this so the abandon no longer depends on the observation
    /// task surviving until delivery: a quick startTapped (or the AppFeature
    /// stop→start path) used to cancel it and drop the session. Nil when idle.
    public func abandonSession() -> FocusSessionResult? {
        // #1112: stopping Chrono or Flow is how they end, so a minute or more of
        // focus counts as completed; any other manual stop is an abandon. The
        // whole session counts, not just the phase it was stopped in (#1173).
        let completed = state.map {
            let current = $0.phase.isWork ? max(0, $0.elapsedSeconds) : 0
            return ManualStopRule.countsAsCompleted(mode: $0.mode, focusSeconds: accumulatedFocusSeconds + current)
        } ?? false
        return takeTerminalResult(completed: completed)
    }

    /// Shared terminal-result builder: cancels timing, folds the final phase into
    /// the session total (S1), marks hold stops (S4), resets state. Returns nil
    /// when no session is active.
    private func takeTerminalResult(completed: Bool) -> FocusSessionResult? {
        timerTask?.cancel()
        timerTask = nil

        guard let current = state, strategy != nil else {
            reset()
            return nil
        }

        // S1: fold the final phase into the session total so the reported total
        // covers every focus phase, not just the last one. Break phases never
        // accumulate. The phase survives pauses untouched, so stop-while-paused
        // keeps the work done before pausing without any remap.
        let effectivePhase = current.phase
        let phaseElapsed = max(0, current.elapsedSeconds)
        if effectivePhase.isWork {
            accumulatedFocusSeconds += phaseElapsed
        }

        let result = FocusSessionResult(
            id: current.id,
            mode: current.mode,
            phase: current.phase,
            // Each Pomodoro is saved on its own; the other modes save the session.
            startedAt: current.mode == .pomodoro ? (phaseStartedAt ?? current.startedAt) : current.startedAt,
            endedAt: current.phaseEndedAt ?? Date.now,
            targetDuration: current.targetDuration,
            actualDuration: phaseElapsed,
            wasCompleted: completed,
            interruptions: current.interruptions,
            pomodoroNumber: current.pomodoroNumber,
            linkedTaskID: current.linkedTaskID,
            pauseCount: pauseCount,
            totalPauseDuration: totalPausedDuration,
            totalFocusSeconds: accumulatedFocusSeconds,
            // S4: stopping from the waiting hold carries no new interval — the
            // completed phase was already accounted for (persisted or nothing
            // to persist). The hold never passes through applyPhaseTransition,
            // so folding here counts the phase exactly once.
            isHoldStop: pendingNextPhase != nil
        )

        reset()
        return result
    }

    /// Record an interruption (phone call, notification tap, etc.)
    public func recordInterruption() {
        guard var current = state else { return }
        current.interruptions += 1
        state = current
        emit(.interrupted)
    }

    /// Skip to the next phase (e.g., skip break in Pomodoro, or end Flowtime session).
    public func skipToNextPhase() {
        guard let current = state, strategy != nil else { return }
        // FIX 3: If we are in the waiting-for-next-phase hold (auto-start OFF),
        // a skip command (e.g. from the Watch) must advance into the already-resolved
        // pending phase and clear pendingNextPhase — exactly the same code path as
        // startNextPhase(). Re-deriving from the completed phase would double-advance
        // the Pomodoro number and leave pendingNextPhase dirty.
        if pendingNextPhase != nil {
            startNextPhase()
            return
        }
        advancePhase(from: current.phase, elapsed: current.elapsedSeconds)
    }

    /// Advance from the waiting-for-next-phase hold state into the pending next phase and
    /// start its countdown. Called when the user taps the CTA after auto-start is OFF.
    public func startNextPhase() {
        guard let pending = pendingNextPhase, let current = state else { return }
        pendingNextPhase = nil
        // Advance directly into the pending phase (already computed in phaseComplete).
        advancePhase(toResolved: pending, from: current)
    }

    /// From the waiting-for-next-phase hold after a completed work phase, run
    /// `minutes` more of work instead of advancing into the pending break (the
    /// notification "+5 min" action). The extension is a fresh work interval:
    /// when it completes, the strategy re-derives the normal next phase, so the
    /// Pomodoro cycle continues unchanged. No-op outside the hold or when the
    /// pending phase is not a break (e.g. after a completed break).
    public func extendWorkPhase(minutes: TimeInterval) {
        guard let current = state, pendingNextPhase?.isBreak == true else { return }
        pendingNextPhase = nil
        let extended = FocusPhase.work(
            number: currentPomodoroNumber,
            total: config.pomodorosPerCycle
        )
        advancePhase(toResolved: extended, from: current, targetOverride: minutes)
    }

    /// Get the current session state snapshot.
    public func currentState() -> FocusSessionState? {
        state
    }

    /// Update the focus configuration while a session is active.
    /// If the session is in a timed phase, adjusts targetDuration so
    /// remaining = newTarget - elapsed (timer keeps running, no restart).
    public func updateConfig(_ newConfig: FocusConfig) {
        let oldConfig = config
        config = newConfig

        guard var current = state, strategy != nil else { return }

        // The phase survives pauses untouched, so the timed phase is always direct.
        let timedPhase: FocusPhase = current.phase

        // Determine if the current phase is duration-sensitive (work phase uses pomodoroDuration).
        let phaseTargetChanged: Bool
        switch timedPhase {
        case .work:
            phaseTargetChanged = oldConfig.pomodoroDuration != newConfig.pomodoroDuration
        case .shortBreak:
            phaseTargetChanged = oldConfig.shortBreakDuration != newConfig.shortBreakDuration
        case .longBreak:
            phaseTargetChanged = oldConfig.longBreakDuration != newConfig.longBreakDuration
        case .block:
            phaseTargetChanged = oldConfig.defaultBlockDuration != newConfig.defaultBlockDuration
        default:
            phaseTargetChanged = false
        }

        guard phaseTargetChanged, let strategy = strategy else { return }

        // Recalculate target for current phase using new config.
        guard let updatedTarget = strategy.targetDuration(config: newConfig, phase: timedPhase) else { return }

        let elapsed = current.elapsedSeconds
        let newRemaining = max(0, updatedTarget - elapsed)

        current.targetDuration = updatedTarget
        current.remainingSeconds = newRemaining
        current.progress = elapsed / updatedTarget

        state = current
        emit(.tick(current))
    }

    /// Resets the Pomodoro cycle counter when the calendar day changes.
    /// The current session (if any) continues normally — it will count as #1 of the new day.
    public func resetForNewDay() {
        currentPomodoroNumber = 1
    }

    /// Sync with an external state change (e.g. from a widget) to align internal timing anchors.
    public func syncExternalState(elapsed: TimeInterval, remaining: TimeInterval?) {
        // During the hold the clock belongs to the finished phase: re-emitting it
        // would put its name and time back over the phase that waits to start.
        guard pendingNextPhase == nil else { return }
        guard var current = state else { return }
        
        if let start = phaseStartDate {
            let now = Date.now
            // effectiveElapsed = now - start - totalPausedDuration
            // totalPausedDuration = now - start - effectiveElapsed
            self.totalPausedDuration = max(0, now.timeIntervalSince(start) - elapsed)
            // Re-anchor the wall clock so subsequent ticks reproduce the
            // injected values instead of evaporating them within 250ms.
            // Continuous (no jump) when the injected values already agree
            // with the wall clock: then totalPausedDuration is unchanged and
            // phaseStartDate recomputes to the previous start.
            phaseStartDate = now.addingTimeInterval(-elapsed - self.totalPausedDuration)
            if phaseTimerEnd != nil, let remaining {
                phaseTimerEnd = now.addingTimeInterval(remaining)
            }
            current.elapsedSeconds = max(0, elapsed)
            current.totalPausedDuration = self.totalPausedDuration
            current.remainingSeconds = remaining
            if let target = current.targetDuration, let rem = remaining {
                current.progress = min(max(1.0 - (rem / target), 0), 1)
            } else {
                current.progress = nil
            }
            self.state = current
            emit(.tick(current))
        }
    }

    /// Apply an externally-triggered pause using the timestamp from the external process.
    /// This keeps elapsed time and future resume math anchored to the widget tap,
    /// not to the later moment when the app wakes up.
    public func applyExternalPause(elapsed: TimeInterval, remaining: TimeInterval?, pausedAt: Date) {
        // During a "waiting for next phase" hold the tick task is already cancelled and
        // there is no running timer — external pause must be a no-op to prevent
        // restoring a completed phase and triggering a double phaseComplete().
        guard pendingNextPhase == nil else { return }
        guard var current = state else { return }

        if !current.isPaused {
            pauseCount += 1
            current.pauseCount = pauseCount
        }

        current.isPaused = true
        current.pausedAt = pausedAt
        // Phase preserved — see pause().
        current.elapsedSeconds = max(0, elapsed)
        current.remainingSeconds = remaining
        if let target = current.targetDuration, let remaining {
            current.progress = min(max(1.0 - (remaining / target), 0), 1)
        } else {
            current.progress = nil
        }

        if let start = phaseStartDate {
            totalPausedDuration = max(0, pausedAt.timeIntervalSince(start) - current.elapsedSeconds)
        }
        current.totalPausedDuration = totalPausedDuration

        state = current
        timerTask?.cancel()
        timerTask = nil
        emit(.tick(current))
    }

    /// Apply an externally-triggered resume and align the engine with widget anchors.
    public func applyExternalResume(elapsed: TimeInterval, remaining: TimeInterval?) {
        // During a "waiting for next phase" hold the tick task is already cancelled and
        // there is no running timer — external resume must be a no-op to prevent
        // calling startTicking() with a completed phase (remainingSeconds == 0),
        // which would immediately re-fire phaseComplete() and double-count the interval.
        guard pendingNextPhase == nil else { return }
        guard var current = state else { return }

        if current.isPaused {
            current.isPaused = false
            current.pausedAt = nil
        }

        current.elapsedSeconds = max(0, elapsed)
        current.remainingSeconds = remaining
        if let target = current.targetDuration, let remaining {
            current.progress = min(max(1.0 - (remaining / target), 0), 1)
        } else {
            current.progress = nil
        }

        if let start = phaseStartDate {
            totalPausedDuration = max(0, Date.now.timeIntervalSince(start) - current.elapsedSeconds)
        }
        current.totalPausedDuration = totalPausedDuration

        // S2: same anchor shift as resume(), for externally-triggered resumes.
        if phaseTimerEnd != nil, let remaining = current.remainingSeconds {
            phaseTimerEnd = Date.now.addingTimeInterval(remaining)
        }

        state = current
        startTicking()
        emit(.tick(current))
    }

    // MARK: - Private: Timing Loop

    private func startTicking() {
        timerTask?.cancel()
        timerTask = Task { [weak self] in
            // Tick at 4Hz (250ms). All display modes show whole seconds, so sub-second
            // precision is not needed. The ring uses a linear SwiftUI animation to smooth
            // progress updates between ticks, so the visual is identical to 10Hz.
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(250))
                await self?.tick()
            }
        }
    }

    private func tick() {
        // Handle external pause requests (from widget) immediately, even in background.
        if AppGroupDefaults.externalPauseRequested,
           let current = state,
           current.isPaused == false {
            guard !isStaleExternalPauseCommand(for: current) else {
                AppGroupDefaults.externalPauseRequested = false
                return
            }

            let elapsed = AppGroupDefaults.activeSessionElapsed
            let remaining = AppGroupDefaults.activeSessionRemaining
            let pausedAt = AppGroupDefaults.activeSessionPausedAt ?? Date.now
            
            // Clear the flag so we don't re-pause repeatedly
            AppGroupDefaults.externalPauseRequested = false
            
            applyExternalPause(elapsed: elapsed, remaining: remaining, pausedAt: pausedAt)
            return
        }

        guard var current = state,
              !current.isPaused,
              let phaseStart = phaseStartDate,
              let strategy = strategy else { return }

        // Date arithmetic: immune to Timer drift and background suspension
        let rawElapsed = Date.now.timeIntervalSince(phaseStart)
        let effectiveElapsed = rawElapsed - totalPausedDuration
        current.elapsedSeconds = max(0, effectiveElapsed)

        // Flowtime: optionally suggest a break once the minimum session threshold is met.
        if current.mode == .flowtime,
           current.phase == .flow,
           config.flowtimeShowBreakSuggestion,
           !breakSuggestionEmitted {
            let minSeconds = TimeInterval(config.flowtimeMinSessionMinutes * 60)
            if effectiveElapsed >= minSeconds {
                breakSuggestionEmitted = true
                let duration = strategy.suggestedBreakDuration(afterFocusing: effectiveElapsed)
                emit(.breakSuggested(duration: duration))
            }
        }

        // Update remaining/progress for phases with a target (Pomodoro, TimeBlock, Flowtime break).
        if let target = current.targetDuration {
            let remaining: TimeInterval
            if let end = phaseTimerEnd {
                remaining = max(0, end.timeIntervalSince(Date.now))
                // Widget anchors: keep elapsed aligned with timerEnd so elapsed + remaining == target.
                current.elapsedSeconds = max(0, target - remaining)
            } else {
                remaining = max(0, target - effectiveElapsed)
                current.elapsedSeconds = max(0, effectiveElapsed)
            }
            current.remainingSeconds = remaining
            current.progress = 1.0 - (remaining / target)

            // Check for midpoint notification (Time Block) — fire once when crossed.
            if current.mode == .timeBlock,
               config.blockMidpointCheckIn,
               !midpointEmitted,
               effectiveElapsed >= target / 2 {
                midpointEmitted = true
                emit(.midpointReached)
            }

            // Phase complete?
            if remaining <= 0 {
                let lateBy = max(0, effectiveElapsed - target)
                current.phaseEndedAt = phaseTimerEnd ?? Date.now.addingTimeInterval(-lateBy)
                current.elapsedSeconds = target
                current.remainingSeconds = 0
                current.progress = 1.0
                state = current
                emit(.tick(current))
                phaseComplete()
                return
            }
        }

        state = current
        emit(.tick(current))
    }

    private func isStaleExternalPauseCommand(for current: FocusSessionState) -> Bool {
        let validFrom = commandsValidFrom ?? current.startedAt
        if let issuedAt = AppGroupDefaults.externalCommandIssuedAt {
            return issuedAt < validFrom
        }

        if let pausedAt = AppGroupDefaults.activeSessionPausedAt {
            return pausedAt < validFrom
        }

        return true
    }

    // MARK: - Private: Phase Management

    private func phaseComplete() {
        guard let current = state, let strategy = strategy else { return }

        emit(.phaseCompleted(current.phase))

        guard strategy.supportsAutoAdvance else {
            // Modes that don't auto-advance (e.g. TimeBlock) stop on completion.
            stop(completed: true)
            return
        }

        // Resolve the next phase before checking the gate so we can carry it in the event.
        guard let nextPhase = strategy.nextPhase(after: current.phase, elapsed: current.elapsedSeconds, config: config) else {
            // No more phases — full cycle complete.
            stop(completed: true)
            return
        }

        // Resolve the actual next phase (Pomodoro work number increment happens here).
        var resolvedNext = nextPhase
        if case .work(_, let total) = nextPhase, current.mode == .pomodoro {
            currentPomodoroNumber += 1
            resolvedNext = .work(number: currentPomodoroNumber, total: total)
        }

        // Gate: check whether auto-start is enabled for the UPCOMING phase type.
        let shouldAutoStart: Bool
        switch current.phase {
        case .work:
            // Work just finished → next is a break. Gate on autoStartBreaks.
            shouldAutoStart = config.autoStartBreaks
        case .shortBreak, .longBreak:
            // Break just finished → next is work. Gate on autoStartWork.
            shouldAutoStart = config.autoStartWork
        default:
            // Non-Pomodoro phases or unexpected cases: always auto-advance.
            shouldAutoStart = true
        }

        if shouldAutoStart {
            // Auto-start is ON: advance immediately (existing behavior).
            // A break follows the work it rewards: if the app was suspended when the
            // work ended, the rest has been running since then. Focus is never
            // backdated — nobody was working while the app slept.
            advancePhase(
                toResolved: resolvedNext,
                from: current,
                startedAt: resolvedNext.isBreak ? current.phaseEndedAt : nil
            )
        } else {
            // Auto-start is OFF: enter the waiting hold.
            // Cancel the tick timer so nothing counts down while we wait.
            timerTask?.cancel()
            timerTask = nil
            pendingNextPhase = resolvedNext
            emit(.waitingForNextPhase(resolvedNext))
        }
    }

    /// Advance to the next phase by re-deriving it from the strategy.
    /// Used by `skipToNextPhase()` (user-initiated skip) where we haven't pre-resolved the next phase.
    private func advancePhase(from phase: FocusPhase, elapsed: TimeInterval) {
        guard var current = state, let strategy = strategy else { return }

        guard let nextPhase = strategy.nextPhase(after: phase, elapsed: elapsed, config: config) else {
            // No more phases — session complete
            stop(completed: true)
            return
        }

        // S3: a skipped Pomodoro work phase is abandoned focus time. Emit a
        // partial-credit result (wasCompleted=false) so it persists without
        // tearing down the session. Other modes need nothing here: Flowtime
        // folds the elapsed time into the session total (S1), and single-phase
        // modes terminate via stop() above. Fresh UUID: the session continues
        // and stop() will emit its own record later.
        if case .work = phase, current.mode == .pomodoro {
            let partialElapsed = max(0, elapsed)
            let partial = FocusSessionResult(
                id: UUID(),
                mode: .pomodoro,
                phase: phase,
                startedAt: phaseStartedAt ?? Date.now.addingTimeInterval(-partialElapsed),
                endedAt: Date.now,
                targetDuration: current.targetDuration,
                actualDuration: partialElapsed,
                wasCompleted: false,
                interruptions: current.interruptions,
                pomodoroNumber: current.pomodoroNumber,
                linkedTaskID: current.linkedTaskID,
                pauseCount: pauseCount,
                totalPauseDuration: totalPausedDuration,
                totalFocusSeconds: partialElapsed
            )
            emit(.phaseSkipped(partial))
        }

        // For Pomodoro: increment the work number
        var resolvedPhase = nextPhase
        if case .work(_, let total) = nextPhase, current.mode == .pomodoro {
            currentPomodoroNumber += 1
            resolvedPhase = .work(number: currentPomodoroNumber, total: total)
            current.pomodoroNumber = currentPomodoroNumber
        }

        applyPhaseTransition(to: resolvedPhase, current: &current)
    }

    /// Advance into an already-resolved next phase.
    /// Used by `phaseComplete()` (which pre-resolves to avoid duplicate number increments)
    /// and by `startNextPhase()` (user taps CTA from waiting state).
    /// `targetOverride` replaces the strategy-derived duration (work extension).
    private func advancePhase(
        toResolved resolvedPhase: FocusPhase,
        from current: FocusSessionState,
        targetOverride: TimeInterval? = nil,
        startedAt: Date? = nil
    ) {
        var mutable = current
        if case .work = resolvedPhase {
            mutable.pomodoroNumber = currentPomodoroNumber
        }
        applyPhaseTransition(to: resolvedPhase, current: &mutable, targetOverride: targetOverride, startedAt: startedAt)
    }

    /// Shared phase-transition logic: reset timing state, start ticking, emit tick.
    private func applyPhaseTransition(
        to resolvedPhase: FocusPhase,
        current: inout FocusSessionState,
        targetOverride: TimeInterval? = nil,
        startedAt: Date? = nil
    ) {
        guard let strategy = strategy else { return }

        let newTarget = targetOverride ?? strategy.targetDuration(config: config, phase: resolvedPhase)
        // S1: fold the elapsed focus time of the outgoing phase into the session
        // total before its counters are reset below. Break phases never accumulate.
        if current.phase.isWork {
            accumulatedFocusSeconds += max(0, current.elapsedSeconds)
        }
        let now = Date.now
        let phaseStart = min(startedAt ?? now, now)
        let alreadyElapsed = min(now.timeIntervalSince(phaseStart), newTarget ?? .infinity)
        current.phase = resolvedPhase
        current.targetDuration = newTarget
        current.remainingSeconds = newTarget.map { $0 - alreadyElapsed }
        current.progress = newTarget.map { $0 > 0 ? alreadyElapsed / $0 : 0 }
        current.elapsedSeconds = alreadyElapsed
        current.priorFocusSeconds = accumulatedFocusSeconds
        current.phaseEndedAt = nil
        if current.mode == .pomodoro { pauseCount = 0 }
        current.pauseCount = pauseCount
        current.totalPausedDuration = 0

        state = current
        phaseStartDate = phaseStart
        phaseStartedAt = phaseStart
        phaseTimerEnd = nil
        totalPausedDuration = 0

        if current.mode == .flowtime, resolvedPhase == .flow {
            breakSuggestionEmitted = false
        }

        if current.mode == .timeBlock, resolvedPhase == .block {
            midpointEmitted = false
        }

        startTicking()
        emit(.tick(current))
    }

    // MARK: - Private: Helpers

    private func emit(_ event: FocusEngineEvent) {
        eventContinuation?.yield(event)
    }

    private func reset() {
        strategy = nil
        state = nil
        phaseStartDate = nil
        phaseStartedAt = nil
        totalPausedDuration = 0
        accumulatedFocusSeconds = 0
        currentPomodoroNumber = 1
        pauseCount = 0
        pendingNextPhase = nil
        breakSuggestionEmitted = false
        midpointEmitted = false
        phaseTimerEnd = nil
    }
}

// MARK: - Manual stop rule (#1112)

/// Whether a session the user stops by hand counts as completed.
///
/// Stopwatch (Chrono) and Flowtime have no target: stopping them is how they end,
/// so a work phase of at least `minimumCompletedSeconds` counts toward today's
/// sessions, the streak and milestones. Before, every manual stop was an abandon
/// and a stopwatch-only user never built a streak. Pomodoro and Time Block stopped
/// early are still abandoned; breaks never count. Mirrors `ManualStopRule` on Android.
public enum ManualStopRule {
    /// Shorter stops are treated as an accidental start.
    public static let minimumCompletedSeconds: TimeInterval = 60

    public static func countsAsCompleted(mode: FocusMode, focusSeconds: TimeInterval) -> Bool {
        mode.direction == .countUp && focusSeconds >= minimumCompletedSeconds
    }
}
