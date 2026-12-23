// FocusFeatureReducerTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// TCA reducer tests for the FocusFeature.
// Tests state transitions for all 4 modes.

import Testing
import Foundation
import ComposableArchitecture
@testable import Pepinillo

@Suite("FocusFeatureReducer", .serialized, .appGroupDefaultsSerialized)
@MainActor
struct FocusFeatureReducerTests {

    // MARK: - Mode Selection

    @Test func selectingModeUpdatesState() async {
        var state = FocusFeature.State()
        state.isProUser = true

        let store = TestStore(initialState: state) {
            FocusFeature()
        }

        await store.send(.modeSelected(.flowtime)) {
            $0.selectedMode = .flowtime
            $0.modeIcon = "wind"
            $0.displayTime = "0:00"
            $0.remainingSeconds = nil
            $0.phase = .flow
            $0.phaseLabel = FocusPhase.idle.displayName
        }
    }

    @Test func selectingProModeWithoutSubscriptionShowsPaywall() async {
        var state = FocusFeature.State()
        state.isProUser = false

        let store = TestStore(initialState: state) {
            FocusFeature()
        }

        // Flowtime is pro-only — mode must not change but paywall must be shown
        await store.send(.modeSelected(.flowtime)) {
            $0.showPaywall = true
            // selectedMode stays .pomodoro (unchanged)
        }
    }

    @Test func startPremiumModeWithoutSubscriptionShowsPaywall() async {
        var state = FocusFeature.State()
        state.isProUser = false
        state.selectedMode = .flowtime

        let store = TestStore(initialState: state) {
            FocusFeature()
        }

        await store.send(.startTapped()) {
            $0.showPaywall = true
        }
    }

    @Test func startPremiumModeAfterProExpiryShowsPaywall() async {
        var state = FocusFeature.State()
        state.isProUser = false
        state.selectedMode = .timeBlock

        let store = TestStore(initialState: state) {
            FocusFeature()
        }

        await store.send(.startTapped()) {
            $0.showPaywall = true
        }
    }

    @Test func selectingProModeWithSubscriptionWorks() async {
        var state = FocusFeature.State()
        state.isProUser = true

        let store = TestStore(initialState: state) {
            FocusFeature()
        }

        await store.send(.modeSelected(.flowtime)) {
            $0.selectedMode = .flowtime
            $0.modeIcon = "wind"
            $0.displayTime = "0:00"
            $0.remainingSeconds = nil
            $0.phase = .flow
            $0.phaseLabel = FocusPhase.idle.displayName
        }
    }

    // MARK: - Starting Sessions

    @Test func startSessionStartsLiveActivityAfterEngineStart() async {
        let liveActivityStarted = LockIsolated(false)
        let engineSession = FocusSessionState(
            id: UUID(),
            mode: .pomodoro,
            phase: .work(number: 1, total: 4),
            startedAt: .now,
            elapsedSeconds: 0,
            targetDuration: 25 * 60,
            remainingSeconds: 25 * 60,
            progress: 0,
            pomodoroNumber: 1,
            totalPomodoros: 4
        )

        let store = TestStore(
            initialState: FocusFeature.State(selectedMode: .pomodoro)
        ) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.currentState = { engineSession }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.liveActivityClient.isAvailable = { true }
            $0.liveActivityClient.start = { _, _ in
                liveActivityStarted.setValue(true)
            }
            $0.soundscapeClient.play = { _, _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.startTapped())
        await store.finish()

        #expect(liveActivityStarted.value == true)
    }

    /// The widget is only reloaded at the start, so a placeholder "1" stayed on it
    /// for the whole third Pomodoro of the day.
    @Test func startPublishesTheRealCyclePositionToTheWidget() async {
        AppGroupDefaults.clearActiveSession()
        defer { AppGroupDefaults.clearActiveSession() }
        let engineSession = FocusSessionState(
            id: UUID(),
            mode: .pomodoro,
            phase: .work(number: 3, total: 4),
            startedAt: .now,
            elapsedSeconds: 0,
            targetDuration: 25 * 60,
            remainingSeconds: 25 * 60,
            progress: 0,
            pomodoroNumber: 3,
            totalPomodoros: 4
        )
        let numberBeforeEngine = LockIsolated<Int?>(-1)
        let store = TestStore(
            initialState: FocusFeature.State(selectedMode: .pomodoro)
        ) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.start = { _, _, _, _, _, _, _ in
                numberBeforeEngine.setValue(AppGroupDefaults.activeSessionPomodoroNumber)
            }
            $0.focusClient.currentState = { engineSession }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.notificationClient.requestAuthorization = { false }
        }
        store.exhaustivity = .off

        await store.send(.startTapped())
        await store.finish()

        #expect(numberBeforeEngine.value == nil)
        #expect(AppGroupDefaults.activeSessionPomodoroNumber == 3)
    }

    @Test func startPomodoroSetsCorrectState() async {
        let store = TestStore(
            initialState: FocusFeature.State(selectedMode: .pomodoro)
        ) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.startTapped()) {
            $0.isRunning = true
            $0.isPaused = false
            $0.activeMode = .pomodoro
            $0.phase = .work(number: 1, total: 4)
            $0.pomodoroNumber = 1
            $0.remainingSeconds = 25 * 60
            $0.progress = 0.0
            $0.elapsedSeconds = 0
            $0.displayTime = "25:00"
            $0.phaseLabel = FocusPhase.work(number: 1, total: 4).displayName
        }
    }

    @Test func startFlowtimeSetsOpenEndedState() async {
        var state = FocusFeature.State()
        state.selectedMode = .flowtime
        state.isProUser = true

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.startTapped()) {
            $0.isRunning = true
            $0.isPaused = false
            $0.activeMode = .flowtime
            $0.phase = .flow
            $0.remainingSeconds = nil
            $0.progress = nil
            $0.elapsedSeconds = 0
            $0.displayTime = "0:00"
            $0.phaseLabel = FocusPhase.flow.displayName
        }
    }

    @Test func startTimeBlockUsesCustomDuration() async {
        var state = FocusFeature.State()
        state.selectedMode = .timeBlock
        state.customDurationMinutes = 90
        state.isProUser = true
        state.config.defaultBlockDuration = 90 * 60

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.startTapped()) {
            $0.isRunning = true
            $0.activeMode = .timeBlock
            $0.phase = .block
            $0.remainingSeconds = 90 * 60
            $0.progress = 0.0
            $0.displayTime = "90:00"
            $0.isPaused = false
            $0.elapsedSeconds = 0
            $0.phaseLabel = FocusPhase.block.displayName
        }
    }

    // MARK: - Pause / Resume

    @Test func pauseAndResume() async {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .work(number: 1, total: 4)

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.pause = { }
            $0.focusClient.resume = { }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.update = { _, _ in }
        }

        store.exhaustivity = .off

        await store.send(.pauseTapped) {
            $0.isPaused = true
            $0.phaseLabel = FocusPhase.paused.displayName
        }

        await store.send(.resumeTapped) {
            $0.isPaused = false
            // phaseLabel is NOT updated here — the engine's next tick restores the correct phase.
            // state.phase kept the timed phase across the pause, so the label snaps back cleanly.
        }
    }

    // MARK: - Transient phase-label hold (S5, #1038)

    /// Small-delta tick: no significant change, so the reducer's throttled
    /// widget/Live-Activity effects stay quiet and the test asserts label state only.
    private func ticking(elapsed: TimeInterval) -> FocusSessionState {
        let target: TimeInterval = 25 * 60
        return FocusSessionState(
            id: UUID(),
            mode: .pomodoro,
            phase: .work(number: 1, total: 4),
            startedAt: .now,
            elapsedSeconds: elapsed,
            targetDuration: target,
            remainingSeconds: target - elapsed,
            progress: 0,
            pomodoroNumber: 1,
            totalPomodoros: 4
        )
    }

    @Test("midpoint label holds across ticks and expires after the window (S5 #1038)")
    func midpointLabelHoldsAndExpires() async {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .work(number: 1, total: 4)

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
        }
        store.exhaustivity = .off

        let halfway = String(localized: "Halfway there!")
        await store.send(.midpointReached) {
            $0.phaseLabel = halfway
            $0.transientLabelTicks = 12
        }

        // Ticks inside the window consume it without touching the label.
        await store.send(.timerTicked(ticking(elapsed: 47))) {
            $0.transientLabelTicks = 11
        }
        #expect(store.state.phaseLabel == halfway)

        // Burn the rest of the window (11 more ticks keep it; the next one overwrites).
        for ticksLeft in stride(from: 10, through: 0, by: -1) {
            await store.send(.timerTicked(ticking(elapsed: 47.25))) {
                $0.transientLabelTicks = ticksLeft
            }
        }
        await store.send(.timerTicked(ticking(elapsed: 47.5))) {
            $0.phaseLabel = FocusPhase.work(number: 1, total: 4).displayName
        }
        #expect(store.state.phaseLabel == FocusPhase.work(number: 1, total: 4).displayName)
    }

    @Test("pause clears the transient label hold (S5 #1038)")
    func pauseClearsTransientHold() async {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .work(number: 1, total: 4)

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.pause = { }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.update = { _, _ in }
        }
        store.exhaustivity = .off

        await store.send(.midpointReached) {
            $0.phaseLabel = String(localized: "Halfway there!")
            $0.transientLabelTicks = 12
        }

        await store.send(.pauseTapped) {
            $0.isPaused = true
            $0.phaseLabel = FocusPhase.paused.displayName
            $0.transientLabelTicks = 0
        }

        // A tick while paused neither revives the hold nor overwrites the label.
        await store.send(.timerTicked(ticking(elapsed: 47)))
        #expect(store.state.phaseLabel == FocusPhase.paused.displayName)
        #expect(store.state.transientLabelTicks == 0)
    }

    // MARK: - Stop

    @Test func stopResetsToIdle() async {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .flowtime
        state.phase = .flow
        state.elapsedSeconds = 1800

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.focusClient.abandonSession = { nil }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
            $0.notificationClient.cancelPhaseEnd = {}
        }

        store.exhaustivity = .off

        await store.send(.stopTapped) {
            $0.isRunning = false
            $0.isPaused = false
            $0.activeMode = nil
            // resetState calls updateIdleDisplay which sets phase to the
            // initial phase for selectedMode (pomodoro → work(1,4))
            $0.phase = .work(number: 1, total: 4)
            $0.elapsedSeconds = 0
            $0.pomodoroNumber = nil
            $0.progress = nil
            $0.linkedTaskID = nil
            $0.linkedTaskTitle = nil
            $0.displayTime = "25:00"
            $0.remainingSeconds = 25 * 60
            $0.phaseLabel = FocusPhase.idle.displayName
            $0.modeIcon = "timer"
        }
    }

    // MARK: - Task Linking

    @Test func linkTaskUpdatesState() async {
        let store = TestStore(
            initialState: FocusFeature.State()
        ) {
            FocusFeature()
        } withDependencies: {
            $0.persistenceClient.fetchSessions = { _, _ in [] }
        }

        store.exhaustivity = .off

        let taskID = UUID()
        await store.send(.linkTask(taskID, "Write blog post", "brain.head.profile")) {
            $0.linkedTaskID = taskID
            $0.linkedTaskTitle = "Write blog post"
            $0.linkedTaskIcon = "brain.head.profile"
            $0.modeSuggestion = nil
        }
    }

    @Test func suggestionForTheChosenModeIsNotShown() async {
        let store = TestStore(initialState: FocusFeature.State()) { FocusFeature() }
        await store.send(.modeSuggested(ModeSuggestion(suggestedMode: .pomodoro, confidence: 1, reason: "")))
    }

    @Test func suggestionLeavesWhenItsModeIsChosen() async {
        var state = FocusFeature.State()
        state.isProUser = true
        let store = TestStore(initialState: state) { FocusFeature() }
        store.exhaustivity = .off
        let suggestion = ModeSuggestion(suggestedMode: .flowtime, confidence: 1, reason: "")
        await store.send(.modeSuggested(suggestion)) { $0.modeSuggestion = suggestion }
        await store.send(.modeSelected(.flowtime)) { $0.modeSuggestion = nil }
    }

    @Test func suggestionIsIgnoredDuringASession() async {
        var state = FocusFeature.State()
        state.isRunning = true
        let store = TestStore(initialState: state) { FocusFeature() }
        await store.send(.modeSuggested(ModeSuggestion(suggestedMode: .flowtime, confidence: 1, reason: "")))
    }

    /// Issue #799: dropping a Plan task on the Mac sidebar's Focus row while
    /// a session is in flight only re-links — the running timer is untouched.
    @Test func linkTaskDuringRunningSessionKeepsTheTimer() async {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .work(number: 1, total: 4)
        state.elapsedSeconds = 300
        state.remainingSeconds = 20 * 60
        state.displayTime = "20:00"

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
        }
        store.exhaustivity = .off

        let taskID = UUID()
        await store.send(.linkTask(taskID, "Ship the dial", "bolt.fill")) {
            $0.linkedTaskID = taskID
            $0.linkedTaskTitle = "Ship the dial"
        }

        #expect(store.state.isRunning)
        #expect(!store.state.isPaused)
        #expect(store.state.activeMode == .pomodoro)
        #expect(store.state.phase == .work(number: 1, total: 4))
        #expect(store.state.elapsedSeconds == 300)
        #expect(store.state.remainingSeconds == TimeInterval(20 * 60))
        #expect(store.state.displayTime == "20:00")
    }

    // MARK: - Soundscape (issue #798: Mac popover drives these actions)

    @Test func soundscapeVolumeIsClampedAndSilentWhileIdle() async {
        let setVolumeCalls = LockIsolated<[Float]>([])
        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.soundscapeClient.setVolume = { volume in setVolumeCalls.withValue { $0.append(volume) } }
        }

        await store.send(.soundscapeVolumeChanged(1.7)) { $0.soundscapeVolume = 1 }
        await store.send(.soundscapeVolumeChanged(-0.3)) { $0.soundscapeVolume = 0 }
        await store.send(.soundscapeVolumeChanged(0.25)) { $0.soundscapeVolume = 0.25 }

        // Idle: the level is remembered for Start, the engine is not touched.
        #expect(setVolumeCalls.value.isEmpty)
    }

    @Test func soundscapeVolumeReachesTheEngineDuringASession() async {
        let setVolumeCalls = LockIsolated<[Float]>([])
        var state = FocusFeature.State()
        state.isRunning = true
        state.selectedSoundscape = .rain

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.soundscapeClient.setVolume = { volume in setVolumeCalls.withValue { $0.append(volume) } }
        }

        await store.send(.soundscapeVolumeChanged(0.8)) { $0.soundscapeVolume = 0.8 }
        await store.finish()

        #expect(setVolumeCalls.value == [0.8])
    }

    @Test func soundscapeSelectedWhileIdleIsRememberedWithoutPlaying() async {
        let played = LockIsolated<[Soundscape]>([])
        let stops = LockIsolated(0)
        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.soundscapeClient.play = { soundscape, _ in played.withValue { $0.append(soundscape) } }
            $0.soundscapeClient.stop = { stops.withValue { $0 += 1 } }
        }

        await store.send(.soundscapeSelected(.forest)) { $0.selectedSoundscape = .forest }
        await store.finish()

        #expect(played.value.isEmpty)
        // Silences a picker preview that may still be looping (the "first
        // sound keeps playing" bug).
        #expect(stops.value == 1)
    }

    @Test func soundscapeSwitchDuringASessionPlaysTheNewChoice() async {
        let played = LockIsolated<[Soundscape]>([])
        let stops = LockIsolated(0)
        var state = FocusFeature.State()
        state.isRunning = true
        state.selectedSoundscape = .rain

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.soundscapeClient.play = { soundscape, _ in played.withValue { $0.append(soundscape) } }
            $0.soundscapeClient.stop = { stops.withValue { $0 += 1 } }
        }

        await store.send(.soundscapeSelected(.forest)) { $0.selectedSoundscape = .forest }
        await store.send(.soundscapeSelected(.none)) { $0.selectedSoundscape = .none }
        await store.finish()

        #expect(played.value == [.forest])
        #expect(stops.value == 1)
    }

    @Test func soundscapePreviewEndedRestoresTheSessionSoundscape() async {
        let played = LockIsolated<[Soundscape]>([])
        var state = FocusFeature.State()
        state.isRunning = true
        state.selectedSoundscape = .rain

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.soundscapeClient.play = { soundscape, _ in played.withValue { $0.append(soundscape) } }
        }

        await store.send(.soundscapePreviewEnded)
        await store.finish()

        #expect(played.value == [.rain])
    }

    @Test func soundscapePreviewEndedWhileIdleStopsTheAudio() async {
        let stops = LockIsolated(0)
        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.soundscapeClient.stop = { stops.withValue { $0 += 1 } }
        }

        await store.send(.soundscapePreviewEnded)
        await store.finish()

        #expect(stops.value == 1)
    }

    // MARK: - Custom Duration

    @Test func startPomodoroPassesCompletedWorkCountToEngine() async {
        let completedSessions = (0..<3).map { _ in
            SessionRecordDTO(
                id: UUID(),
                startedAt: Date.now,
                endedAt: Date.now,
                mode: "pomodoro",
                phase: "work",
                targetDuration: 25 * 60,
                actualDuration: 25 * 60,
                wasCompleted: true,
                interruptions: 0,
                taskID: nil
            )
        }

        let receivedCompletedCount = LockIsolated<Int?>(nil)
        let store = TestStore(
            initialState: FocusFeature.State(selectedMode: .pomodoro)
        ) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.start = { _, _, _, _, _, _, completedCount in
                receivedCompletedCount.setValue(completedCount)
            }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in completedSessions }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.startTapped())
        #expect(receivedCompletedCount.value == 3)
    }

    // MARK: - Session Completion / Abandon (issue #170)

    private func makeSessionResult(
        mode: FocusMode,
        phase: FocusPhase,
        wasCompleted: Bool,
        actualDuration: TimeInterval = 600,
        totalFocusSeconds: TimeInterval? = nil,
        isHoldStop: Bool = false
    ) -> FocusSessionResult {
        FocusSessionResult(
            id: UUID(),
            mode: mode,
            phase: phase,
            startedAt: Date.now.addingTimeInterval(-actualDuration),
            endedAt: Date.now,
            targetDuration: nil,
            actualDuration: actualDuration,
            wasCompleted: wasCompleted,
            interruptions: 0,
            pomodoroNumber: mode == .pomodoro ? 1 : nil,
            linkedTaskID: nil,
            totalFocusSeconds: totalFocusSeconds ?? actualDuration,
            isHoldStop: isHoldStop
        )
    }

    @Test func abandonedFlowtimeSessionPersistsWithoutCompleteNotification() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])
        let scheduledComplete = LockIsolated(false)
        let loggedMindfulMinutes = LockIsolated(false)
        let liveActivityEndCompleted = LockIsolated<Bool?>(nil)

        let store = TestStore(
            initialState: {
                var state = FocusFeature.State()
                state.isRunning = true
                state.activeMode = .flowtime
                state.phase = .flow
                return state
            }()
        ) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.scheduleSessionComplete = { _, _ in
                scheduledComplete.setValue(true)
            }
            $0.healthClient.isAuthorized = { true }
            $0.healthClient.logMindfulMinutes = { _, _ in
                loggedMindfulMinutes.setValue(true)
            }
            $0.liveActivityClient.end = { completed in
                liveActivityEndCompleted.setValue(completed)
            }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
        }

        store.exhaustivity = .off

        let result = makeSessionResult(mode: .flowtime, phase: .flow, wasCompleted: false)
        await store.send(.sessionCompleted(result)) {
            $0.isRunning = false
            $0.activeMode = nil
            $0.elapsedSeconds = 0
            $0.pomodoroNumber = nil
            $0.progress = nil
            $0.linkedTaskID = nil
            $0.linkedTaskTitle = nil
            $0.phase = .work(number: 1, total: 4)
            $0.displayTime = "25:00"
            $0.remainingSeconds = 25 * 60
            $0.phaseLabel = FocusPhase.idle.displayName
            $0.modeIcon = "timer"
        }

        await store.receive(.delegate(.sessionPersisted))

        #expect(savedSessions.value.count == 1)
        #expect(savedSessions.value.first?.wasCompleted == false)
        #expect(scheduledComplete.value == false)
        #expect(loggedMindfulMinutes.value == false)
        #expect(liveActivityEndCompleted.value == false)
    }

    @Test func completedFlowtimeSessionSchedulesCompleteNotification() async {
        let scheduledComplete = LockIsolated<(String, String?)?>(nil)
        let donatedMode = LockIsolated<String?>(nil)

        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.scheduleSessionComplete = { mode, taskTitle in
                scheduledComplete.setValue((mode, taskTitle))
            }
            // #1122: the Siri donation must go through the client. A raw
            // StartFocusIntent().donate() hit the real intents service and hung CI.
            $0.intentDonationClient.donateStartFocus = { mode in
                donatedMode.setValue(mode)
            }
            $0.healthClient.isAuthorized = { false }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
        }

        store.exhaustivity = .off

        let result = makeSessionResult(mode: .flowtime, phase: .flow, wasCompleted: true)
        await store.send(.sessionCompleted(result))
        await store.receive(.delegate(.sessionPersisted))

        #expect(scheduledComplete.value?.0 == "flowtime")
        #expect(scheduledComplete.value?.1 == nil)
        await store.finish()
        #expect(donatedMode.value == "flowtime")
    }

    @Test func completedFlowtimeSessionPersistsTotalFocusAcrossPhases() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])

        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.scheduleSessionComplete = { _, _ in }
            $0.healthClient.isAuthorized = { true }
            $0.healthClient.logMindfulMinutes = { _, _ in }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
        }

        store.exhaustivity = .off

        // Engine-reported result for: 40 min flow → break → 10 min flow, stopped mid second flow.
        // actualDuration carries only the last phase; totalFocusSeconds carries the session total.
        let result = makeSessionResult(
            mode: .flowtime,
            phase: .flow,
            wasCompleted: true,
            actualDuration: 600,
            totalFocusSeconds: 3000
        )
        await store.send(.sessionCompleted(result))
        await store.receive(.delegate(.sessionPersisted))

        #expect(savedSessions.value.count == 1)
        #expect(savedSessions.value.first?.actualDuration == 3000)
    }

    @Test func skippedWorkPhasePersistsPartialCreditWithoutTeardown() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])

        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
        }

        store.exhaustivity = .off

        // Partial credit for a pomodoro work phase skipped at 10 min.
        let partial = makeSessionResult(
            mode: .pomodoro,
            phase: .work(number: 1, total: 4),
            wasCompleted: false,
            actualDuration: 600
        )
        await store.send(.phaseSkipped(partial))
        await store.receive(.delegate(.sessionPersisted))

        #expect(savedSessions.value.count == 1)
        #expect(savedSessions.value.first?.wasCompleted == false)
        #expect(savedSessions.value.first?.actualDuration == 600)
    }

    @Test func staleBackfillReceivedPersistsHistoricalRecord() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])

        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
        }

        store.exhaustivity = .off

        // Backfilled record for a fully served 25-min widget pomodoro.
        let backfill = makeSessionResult(
            mode: .pomodoro,
            phase: .work(number: 1, total: 4),
            wasCompleted: true,
            actualDuration: 1500
        )
        await store.send(.staleBackfillReceived(backfill))
        await store.receive(.delegate(.sessionPersisted))

        #expect(savedSessions.value.count == 1)
        #expect(savedSessions.value.first?.wasCompleted == true)
        #expect(savedSessions.value.first?.actualDuration == 1500)
    }

    @Test func stoppingInAFlowBreakPersistsTheFocusNotTheBreak() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])
        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
        }
        store.exhaustivity = .off

        await store.send(.stopAbandoned(makeSessionResult(
            mode: .flowtime,
            phase: .flowBreak(suggestedDuration: 480),
            wasCompleted: true,
            actualDuration: 240,
            totalFocusSeconds: 1500
        )))
        await store.receive(.delegate(.sessionPersisted))
        #expect(savedSessions.value.map(\.actualDuration) == [1500])
        #expect(savedSessions.value.map(\.phase) == [.flow])

        // A Pomodoro break has no focus of its own to save.
        await store.send(.stopAbandoned(makeSessionResult(
            mode: .pomodoro, phase: .shortBreak, wasCompleted: false, actualDuration: 180
        )))
        await store.finish()
        #expect(savedSessions.value.count == 1)
    }

    /// Chrono and Flow only end when the user stops them, so without this their
    /// journal never appeared.
    @Test func stoppingACountedChronoOpensItsJournal() async {
        let result = makeSessionResult(mode: .stopwatch, phase: .freeform, wasCompleted: true, actualDuration: 125)
        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.persistenceClient.saveSession = { _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
        }
        store.exhaustivity = .off

        await store.send(.stopAbandoned(result))
        await store.receive(\.showJournalSheet)
        #expect(store.state.journal?.sessionID == result.id)
        #expect(store.state.journal?.durationFormatted == "2:05")
        await store.finish()
    }

    @Test func aFinishedPomodoroKeepsItsRealStartAndPauses() async throws {
        let saved = LockIsolated<[FocusSessionResult]>([])
        let end = Date(timeIntervalSince1970: 1_800_000_000)
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.elapsedSeconds = 300
        state.phaseEndedAt = end
        state.pauseCount = 2
        state.pausedSeconds = 40
        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.persistenceClient.saveSession = { result in saved.withValue { $0.append(result) } }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.healthClient.isAuthorized = { false }
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
        }
        store.exhaustivity = .off

        await store.send(.phaseCompleted(.work(number: 1, total: 4)))
        await store.finish()

        let session = try #require(saved.value.first)
        #expect(session.startedAt == end.addingTimeInterval(-340))
        #expect(session.pauseCount == 2)
        #expect(session.totalPauseDuration == 40)
        #expect(session.actualDuration == 300)
    }

    @Test func stopTappedPersistsAbandonWithoutStreamEvent() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])
        let abandonedResult = makeSessionResult(mode: .flowtime, phase: .flow, wasCompleted: false, actualDuration: 900)

        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .flowtime
        state.phase = .flow

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            // NOTE: no events stream is stubbed: the abandon must arrive via
            // abandonSession(), never via .sessionCompleted (S7). Pre-fix this
            // test fails — stopTapped calls focusClient.stop and persists nothing.
            $0.focusClient.abandonSession = { abandonedResult }
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
            $0.notificationClient.cancelPhaseEnd = {}
        }

        store.exhaustivity = .off

        await store.send(.stopTapped) {
            $0.isRunning = false
            $0.activeMode = nil
            $0.elapsedSeconds = 0
            $0.pomodoroNumber = nil
            $0.progress = nil
            $0.linkedTaskID = nil
            $0.linkedTaskTitle = nil
            $0.phase = .work(number: 1, total: 4)
            $0.displayTime = "25:00"
            $0.remainingSeconds = 25 * 60
            $0.phaseLabel = FocusPhase.idle.displayName
            $0.modeIcon = "timer"
        }
        await store.receive(.stopAbandoned(abandonedResult))
        await store.receive(.delegate(.sessionPersisted))

        #expect(savedSessions.value.count == 1)
        #expect(savedSessions.value.first?.wasCompleted == false)
        #expect(savedSessions.value.first?.actualDuration == 900)

        // A hold-stop abandon carries no new interval and persists nothing (S4).
        let holdAbandon = makeSessionResult(
            mode: .pomodoro,
            phase: .work(number: 1, total: 4),
            wasCompleted: false,
            actualDuration: 1500,
            isHoldStop: true
        )
        await store.send(.stopAbandoned(holdAbandon))
        #expect(savedSessions.value.count == 1)
    }

    // MARK: - Ghost adopt (Sprint-5 T3)

@Suite("FocusFeature — Ghost adopt")
@MainActor
struct FocusGhostAdoptTests {

    @Test func adoptGhostSessionStartsObservation() async throws {
        let adopted = LockIsolated<FocusEngine.GhostResumeSpec?>(nil)
        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.adoptGhostSession = { mode, config, phase, elapsed, linkedTaskID, prior in
                adopted.setValue(FocusEngine.GhostResumeSpec(
                    mode: mode,
                    phase: phase,
                    elapsed: elapsed,
                    remaining: nil,
                    linkedTaskID: linkedTaskID,
                    prior: prior
                ))
            }
            $0.liveActivityClient.isAvailable = { false }
            $0.focusClient.currentState = { nil }
            $0.focusClient.events = { .finished }
            $0.soundscapeClient.play = { _, _ in }
        }
        store.exhaustivity = .off

        let spec = FocusEngine.GhostResumeSpec(
            mode: .pomodoro,
            phase: .work(number: 2, total: 4),
            elapsed: 300,
            remaining: 1200,
            linkedTaskID: nil,
            prior: PriorFocus(seconds: 900)
        )
        await store.send(.adoptGhostSession(spec)) {
            $0.isRunning = true
            $0.activeMode = .pomodoro
            $0.selectedMode = .pomodoro
            $0.phase = .work(number: 2, total: 4)
            $0.linkedTaskID = nil
            $0.linkedTaskTitle = nil
            $0.pomodoroNumber = 2
        }

        // S5-T3 RED pre-fix: no adopt path exists (compile error).
        // The client forwards mode/phase/elapsed/linkedTaskID (what the engine
        // needs); remaining stays in the spec for the sheet/widget anchors.
        let adoptedSpec = try #require(adopted.value)
        #expect(adoptedSpec.mode == spec.mode)
        #expect(adoptedSpec.phase == spec.phase)
        #expect(adoptedSpec.elapsed == spec.elapsed)
        #expect(adoptedSpec.linkedTaskID == spec.linkedTaskID)
        #expect(adoptedSpec.prior == spec.prior)
    }
}

    @Test func stopDuringWaitingHoldDoesNotDuplicatePersistedWork() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])

        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.scheduleSessionComplete = { _, _ in }
            $0.healthClient.isAuthorized = { false }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
        }

        store.exhaustivity = .off

        // Hold-stop after a completed pomodoro work phase: the interval was
        // already persisted via phaseCompleted under a different UUID.
        let result = makeSessionResult(
            mode: .pomodoro,
            phase: .work(number: 1, total: 4),
            wasCompleted: false,
            actualDuration: 1500,
            isHoldStop: true
        )
        await store.send(.sessionCompleted(result))

        #expect(savedSessions.value.isEmpty)
    }

    @Test func stopTappedAllowsSessionCompletedToPersistAbandonedSession() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])
        let abandonedResult = makeSessionResult(mode: .flowtime, phase: .flow, wasCompleted: false, actualDuration: 900)

        var state = FocusFeature.State()
        state.selectedMode = .flowtime
        state.isProUser = true

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.abandonSession = { abandonedResult }
            $0.focusClient.currentState = { nil }
            $0.focusClient.events = { .finished }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.notificationClient.requestAuthorization = { false }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
            $0.notificationClient.cancelPhaseEnd = {}
            $0.healthClient.isAuthorized = { false }
        }

        store.exhaustivity = .off

        await store.send(.startTapped()) {
            $0.isRunning = true
            $0.activeMode = .flowtime
            $0.phase = .flow
        }

        await store.send(.stopTapped) {
            $0.isRunning = false
            $0.activeMode = nil
            $0.elapsedSeconds = 0
            $0.pomodoroNumber = nil
            $0.progress = nil
            $0.linkedTaskID = nil
            $0.linkedTaskTitle = nil
            $0.displayTime = "0:00"
            $0.remainingSeconds = nil
            $0.phaseLabel = FocusPhase.idle.displayName
            $0.modeIcon = "wind"
        }

        await store.receive(.stopAbandoned(abandonedResult))
        await store.receive(.delegate(.sessionPersisted))

        #expect(savedSessions.value.count == 1)
        #expect(savedSessions.value.first?.mode == .flowtime)
        #expect(savedSessions.value.first?.wasCompleted == false)
    }

    @Test func abandonedPomodoroWorkPhasePersistsPartialProgress() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])

        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.scheduleSessionComplete = { _, _ in }
            $0.healthClient.isAuthorized = { false }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
        }

        store.exhaustivity = .off

        let result = makeSessionResult(
            mode: .pomodoro,
            phase: .work(number: 2, total: 4),
            wasCompleted: false,
            actualDuration: 420
        )
        await store.send(.sessionCompleted(result))
        await store.receive(.delegate(.sessionPersisted))

        #expect(savedSessions.value.count == 1)
        #expect(savedSessions.value.first?.actualDuration == 420)
        #expect(savedSessions.value.first?.wasCompleted == false)
    }

    /// #1203: the record uses the real end, not the moment the app woke up.
    @Test func intervalEndedWhileSuspendedIsSavedAtItsRealEnd() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])
        let realEnd = Date.now.addingTimeInterval(-600)

        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.elapsedSeconds = 300
        state.phaseEndedAt = realEnd

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
        }
        store.exhaustivity = .off

        await store.send(.phaseCompleted(.work(number: 1, total: 4)))
        await store.finish()

        #expect(savedSessions.value.count == 1)
        #expect(savedSessions.value.first?.endedAt == realEnd)
        #expect(savedSessions.value.first?.startedAt == realEnd.addingTimeInterval(-300))
        #expect(savedSessions.value.first?.actualDuration == 300)
    }

    // MARK: - Pomodoro Journal Linkage (issue #171)

    @Test func phaseCompletedWorkIntervalTracksPersistedSessionForJournal() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])

        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .work(number: 2, total: 4)
        state.elapsedSeconds = 25 * 60

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
        }

        store.exhaustivity = .off

        let workDuration = TimeInterval(25 * 60)

        await store.send(.phaseCompleted(.work(number: 2, total: 4)))
        await store.finish()

        #expect(savedSessions.value.count == 1)
        let persisted = savedSessions.value[0]
        #expect(store.state.lastPersistedPomodoroSessionID == persisted.id)
        #expect(store.state.lastPersistedPomodoroDuration == workDuration)
        #expect(persisted.actualDuration == workDuration)
        #expect(persisted.phase == .work(number: 2, total: 4))
    }

    @Test func completedPomodoroCycleJournalUsesPersistedWorkIntervalID() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])
        let persistedWorkID = UUID()
        let workDuration: TimeInterval = 25 * 60
        let breakDuration: TimeInterval = 15 * 60
        let engineSessionID = UUID()

        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .longBreak
        state.lastPersistedPomodoroSessionID = persistedWorkID
        state.lastPersistedPomodoroDuration = workDuration

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.scheduleSessionComplete = { _, _ in }
            $0.healthClient.isAuthorized = { false }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
        }

        store.exhaustivity = .off

        let result = makeSessionResult(
            mode: .pomodoro,
            phase: .longBreak,
            wasCompleted: true,
            actualDuration: breakDuration
        )
        // Override engine session id — journal must not use this UUID.
        let engineResult = FocusSessionResult(
            id: engineSessionID,
            mode: result.mode,
            phase: result.phase,
            startedAt: result.startedAt,
            endedAt: result.endedAt,
            targetDuration: result.targetDuration,
            actualDuration: result.actualDuration,
            wasCompleted: result.wasCompleted,
            interruptions: result.interruptions,
            pomodoroNumber: result.pomodoroNumber,
            linkedTaskID: result.linkedTaskID,
            pauseCount: result.pauseCount,
            totalPauseDuration: result.totalPauseDuration
        )

        await store.send(.sessionCompleted(engineResult)) {
            $0.isRunning = false
            $0.activeMode = nil
            $0.lastPersistedPomodoroSessionID = nil
            $0.lastPersistedPomodoroDuration = nil
        }

        await store.receive(.showJournalSheet(
            sessionID: persistedWorkID,
            modeName: "pomodoro",
            actualDuration: workDuration
        )) {
            $0.journal = SessionJournalFeature.State(
                sessionID: persistedWorkID,
                modeName: "pomodoro",
                durationFormatted: "25:00"
            )
        }

        #expect(savedSessions.value.isEmpty)
        #expect(engineSessionID != persistedWorkID)
    }

    @Test func completedPomodoroCycleDoesNotDoublePersist() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])

        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.notificationClient.scheduleSessionComplete = { _, _ in }
            $0.healthClient.isAuthorized = { false }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
        }

        store.exhaustivity = .off

        let result = makeSessionResult(
            mode: .pomodoro,
            phase: .shortBreak,
            wasCompleted: true
        )
        await store.send(.sessionCompleted(result))

        #expect(savedSessions.value.isEmpty)
    }

    // MARK: - S2 Focus Production Readiness (#175-177)

    @Test func extendSessionTappedRunsFiveMoreMinutesFromHold() async {
        let extendCalled = LockIsolated(false)

        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .work(number: 1, total: 4)
        state.pomodoroNumber = 1
        state.isWaitingForNextPhase = true
        state.pendingNextPhase = .shortBreak

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.focusClient.extendNextPhase = { _ in extendCalled.setValue(true) }
        }

        store.exhaustivity = .off

        await store.send(.extendSessionTapped) {
            $0.isWaitingForNextPhase = false
            $0.pendingNextPhase = nil
        }
        await store.finish()

        #expect(extendCalled.value == true)
    }

    @Test func extendSessionTappedIsNoOpWhenPendingPhaseIsWork() async {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.isWaitingForNextPhase = true
        // Break finished and work is pending: there is nothing to extend.
        state.pendingNextPhase = .work(number: 2, total: 4)

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.focusClient.extendNextPhase = { _ in Issue.record("extend must not run") }
        }

        store.exhaustivity = .off

        await store.send(.extendSessionTapped)
    }

    @Test func waitingForNextPhaseSeedsDisplayFromPendingTarget() async {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .work(number: 1, total: 4)
        state.config.shortBreakDuration = 5 * 60

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.liveActivityClient.update = { _, _ in }
        }

        store.exhaustivity = .off

        await store.send(.waitingForNextPhase(.shortBreak)) {
            $0.isWaitingForNextPhase = true
            $0.pendingNextPhase = .shortBreak
            $0.phaseLabel = FocusPhase.shortBreak.displayName
            $0.displayTime = "5:00"
            $0.remainingSeconds = 5 * 60
            $0.progress = 0.0
        }
    }

    @Test func configUpdatedWhileRunningPropagatesToEngine() async {
        let updateConfigCalled = LockIsolated(false)

        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.focusClient.updateConfig = { _ in
                updateConfigCalled.setValue(true)
            }
        }

        store.exhaustivity = .off

        var updated = FocusConfig.default
        updated.pomodoroDuration = 30 * 60
        await store.send(.configUpdated(updated)) {
            $0.config = updated
        }

        #expect(updateConfigCalled.value == true)
    }

    /// #1182: only a setting that really changed reaches the running session.
    @Test func settingsOnlyChangeTheRunningSessionWhenTheyChanged() async {
        let sent = LockIsolated<[FocusConfig]>([])
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.config.pomodoroDuration = 5 * 60 // chosen with − / +

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.focusClient.updateConfig = { config in sent.withValue { $0.append(config) } }
        }
        store.exhaustivity = .off

        // Settings opens and closes without changes.
        await store.send(.configUpdated(.default))
        #expect(store.state.config.pomodoroDuration == 5 * 60)

        // Another setting changes.
        var saved = FocusConfig.default
        saved.shortBreakDuration = 8 * 60
        await store.send(.configUpdated(saved))
        #expect(store.state.config.pomodoroDuration == 5 * 60)
        #expect(store.state.config.shortBreakDuration == 8 * 60)

        // The Pomodoro duration itself changes.
        saved.pomodoroDuration = 30 * 60
        await store.send(.configUpdated(saved))
        #expect(store.state.config.pomodoroDuration == 30 * 60)

        await store.finish()
        let durations: [TimeInterval] = sent.value.map(\.pomodoroDuration)
        #expect(durations == [300, 300, 1800])
    }

    /// #1180: a resumed 15-minute Pomodoro continues as 15 minutes of work.
    @Test func resumedSessionKeepsItsOwnDuration() async {
        let adopted = LockIsolated<FocusConfig?>(nil)
        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.adoptGhostSession = { _, config, _, _, _, _ in adopted.setValue(config) }
            $0.liveActivityClient.isAvailable = { false }
            $0.focusClient.currentState = { nil }
            $0.focusClient.events = { .finished }
            $0.soundscapeClient.play = { _, _ in }
        }
        store.exhaustivity = .off

        await store.send(.adoptGhostSession(FocusEngine.GhostResumeSpec(
            mode: .pomodoro, phase: .work(number: 1, total: 4), elapsed: 84,
            remaining: 816, linkedTaskID: nil, targetDuration: 900
        )))
        await store.finish()

        #expect(store.state.phase == .work(number: 1, total: 4))
        #expect(store.state.displayTime == "13:36")
        #expect(adopted.value?.pomodoroDuration == 900)
        #expect(adopted.value?.longBreakDuration == FocusConfig.default.longBreakDuration)
    }

    /// configUpdated must keep Time Block's start duration in sync with the
    /// config: startTapped reads customDurationMinutes, so a hydrated or
    /// settings-changed block length has to flow through it.
    @Test func configUpdatedSyncsCustomBlockDuration() async {
        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        }

        store.exhaustivity = .off

        var updated = FocusConfig.default
        updated.defaultBlockDuration = 90 * 60
        await store.send(.configUpdated(updated)) {
            $0.config = updated
            $0.customDurationMinutes = 90
        }
    }

    /// The launch hydration path: while idle, an incoming config must repaint
    /// the stage with the saved durations instead of the compiled defaults.
    @Test func configUpdatedWhileIdleAppliesSavedDurationsToDisplay() async {
        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        }

        store.exhaustivity = .off

        var updated = FocusConfig.default
        updated.pomodoroDuration = 50 * 60
        updated.shortBreakDuration = 8 * 60
        await store.send(.configUpdated(updated)) {
            $0.config = updated
            $0.customDurationMinutes = 60
            $0.displayTime = "50:00"
            $0.remainingSeconds = 50 * 60
        }
    }

    @Test func phaseCompletedUsesSoundAndHapticPreferences() async {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.config.soundEnabled = false
        state.config.hapticEnabled = false

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
        }

        store.exhaustivity = .off

        // Should not crash when both sound and haptic are disabled.
        await store.send(.phaseCompleted(.work(number: 1, total: 4)))
    }

    @Test("A finished Pomodoro interval opens the journal for it (#1135)")
    func pomodoroIntervalOpensJournal() async {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.elapsedSeconds = 25 * 60

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
        }
        store.exhaustivity = .off

        await store.send(.phaseCompleted(.work(number: 1, total: 4)))
        await store.receive(\.showJournalSheet)
        #expect(store.state.journal?.sessionID == store.state.lastPersistedPomodoroSessionID)
    }

    @Test("The same session never opens the journal twice (#1135)")
    func journalNotShownTwiceForSameSession() async {
        let id = UUID()
        var state = FocusFeature.State()
        state.lastJournaledSessionID = id

        let store = TestStore(initialState: state) {
            FocusFeature()
        }

        await store.send(.showJournalSheet(sessionID: id, modeName: "pomodoro", actualDuration: 1500))
        #expect(store.state.journal == nil)
    }

    @Test func customDurationIsClamped() async {
        let store = TestStore(
            initialState: FocusFeature.State(selectedMode: .timeBlock)
        ) {
            FocusFeature()
        }

        // Normal value
        await store.send(.customDurationChanged(120)) {
            $0.customDurationMinutes = 120
            $0.config.defaultBlockDuration = 7200
            $0.displayTime = "120:00"
            $0.remainingSeconds = 7200
            $0.phase = .block
            $0.modeIcon = "rectangle.split.3x1"
            $0.phaseLabel = FocusPhase.idle.displayName
        }

        // Below minimum → clamped to 1
        await store.send(.customDurationChanged(0)) {
            $0.customDurationMinutes = 1
            $0.config.defaultBlockDuration = 60
            $0.displayTime = "1:00"
            $0.remainingSeconds = 60
        }

        // Above maximum → clamped to 480
        await store.send(.customDurationChanged(999)) {
            $0.customDurationMinutes = 480
            $0.config.defaultBlockDuration = 28800
            $0.displayTime = "480:00"
            $0.remainingSeconds = 28800
        }
    }

    // MARK: - Pomodoro Duration Dial (issue #848)

    /// The Pomodoro twin of `customDurationIsClamped`: the ring dial (and the
    /// ±5 steppers) override the next session's work length, clamped to the
    /// same 5…120 range Settings uses.
    @Test func pomodoroDurationIsClamped() async {
        let store = TestStore(
            initialState: FocusFeature.State(selectedMode: .pomodoro)
        ) {
            FocusFeature()
        }

        store.exhaustivity = .off

        // Normal value
        await store.send(.pomodoroDurationChanged(40)) {
            $0.config.pomodoroDuration = 40 * 60
            $0.displayTime = "40:00"
            $0.remainingSeconds = 40 * 60
        }

        // Below minimum → clamped to 5
        await store.send(.pomodoroDurationChanged(3)) {
            $0.config.pomodoroDuration = 5 * 60
            $0.displayTime = "5:00"
            $0.remainingSeconds = 5 * 60
        }

        // Above maximum → clamped to 120
        await store.send(.pomodoroDurationChanged(200)) {
            $0.config.pomodoroDuration = 120 * 60
            $0.displayTime = "120:00"
            $0.remainingSeconds = 120 * 60
        }
    }

    /// The dialled Pomodoro length is what `startTapped` actually starts with.
    @Test func startPomodoroUsesDialedDuration() async {
        var state = FocusFeature.State()
        state.selectedMode = .pomodoro
        state.isProUser = true

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.pomodoroDurationChanged(40)) {
            $0.config.pomodoroDuration = 40 * 60
            $0.displayTime = "40:00"
            $0.remainingSeconds = 40 * 60
        }

        await store.send(.startTapped()) {
            $0.isRunning = true
            $0.activeMode = .pomodoro
            $0.phase = .work(number: 1, total: 4)
            $0.remainingSeconds = 40 * 60
            $0.progress = 0.0
            $0.displayTime = "40:00"
            $0.isPaused = false
            $0.elapsedSeconds = 0
        }
    }

    /// Documents the dial's semantics (#848): the in-memory Pomodoro override
    /// is intentionally transient — the next `configUpdated` hydration from
    /// Settings overwrites it, exactly like the Time Block dial.
    @Test func configUpdatedOverwritesDialedPomodoroDuration() async {
        let store = TestStore(
            initialState: FocusFeature.State(selectedMode: .pomodoro)
        ) {
            FocusFeature()
        }

        store.exhaustivity = .off

        await store.send(.pomodoroDurationChanged(50)) {
            $0.config.pomodoroDuration = 50 * 60
            $0.displayTime = "50:00"
            $0.remainingSeconds = 50 * 60
        }

        var hydrated = FocusConfig.default
        hydrated.pomodoroDuration = 25 * 60
        await store.send(.configUpdated(hydrated)) {
            $0.config = hydrated
            $0.displayTime = "25:00"
            $0.remainingSeconds = 25 * 60
        }
    }

    // MARK: - Health logging (#227)

    @Test func pomodoroPhaseCompletedLogsMindfulMinutesNotFullSession() async {
        let loggedIntervals = LockIsolated<[(Date, Date)]>([])
        let sessionLogged = LockIsolated(false)

        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .work(number: 1, total: 4)
        state.elapsedSeconds = 25 * 60

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.persistenceClient.saveSession = { _ in }
            $0.persistenceClient.fetchPreferences = {
                var prefs = UserPreferencesDTO()
                prefs.healthLoggingEnabled = true
                return prefs
            }
            $0.healthClient.isAuthorized = { true }
            $0.healthClient.logMindfulMinutes = { start, end in
                loggedIntervals.withValue { $0.append((start, end)) }
            }
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
            $0.notificationClient.scheduleSessionComplete = { _, _ in }
        }
        store.exhaustivity = .off

        await store.send(.phaseCompleted(.work(number: 1, total: 4)))
        try? await Task.sleep(for: .milliseconds(100))

        #expect(loggedIntervals.value.count == 1)

        await store.send(.sessionCompleted(
            makeSessionResult(mode: .pomodoro, phase: .longBreak, wasCompleted: true, actualDuration: 2 * 60 * 60)
        ))
        try? await Task.sleep(for: .milliseconds(100))

        #expect(loggedIntervals.value.count == 1)
        sessionLogged.setValue(true)
        #expect(sessionLogged.value == true)
    }

    @Test func completedFlowtimeLogsActualFocusedDuration() async throws {
        let loggedIntervals = LockIsolated<[(Date, Date)]>([])

        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.persistenceClient.saveSession = { _ in }
            $0.persistenceClient.fetchPreferences = {
                var prefs = UserPreferencesDTO()
                prefs.healthLoggingEnabled = true
                return prefs
            }
            $0.healthClient.isAuthorized = { true }
            $0.healthClient.logMindfulMinutes = { start, end in
                loggedIntervals.withValue { $0.append((start, end)) }
            }
            $0.notificationClient.scheduleSessionComplete = { _, _ in }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
        }
        store.exhaustivity = .off

        let endedAt = Date.now
        let actualDuration: TimeInterval = 45 * 60
        let result = FocusSessionResult(
            id: UUID(),
            mode: .flowtime,
            phase: .flow,
            startedAt: endedAt.addingTimeInterval(-actualDuration),
            endedAt: endedAt,
            targetDuration: nil,
            actualDuration: actualDuration,
            wasCompleted: true,
            interruptions: 0,
            pomodoroNumber: nil,
            linkedTaskID: nil,
            pauseCount: 0,
            totalPauseDuration: 0,
            totalFocusSeconds: actualDuration
        )

        await store.send(.sessionCompleted(result))
        try? await Task.sleep(for: .milliseconds(100))

        #expect(loggedIntervals.value.count == 1)
        let interval = try #require(loggedIntervals.value.first)
        #expect(abs(interval.1.timeIntervalSince(interval.0) - actualDuration) < 1)
    }
}

// MARK: - Mode suggestion failure (S1)

@Suite("FocusFeature — Mode suggestion")
@MainActor
struct FocusModeSuggestionTests {

    @Test func linkTaskFailureStillSuggestsNil() async throws {
        struct SuggestionError: Error {}
        let saved = AppGroupDefaultsSnapshot.capture()
        defer { saved.restore() }

        let store = TestStore(initialState: FocusFeature.State()) {
            FocusFeature()
        } withDependencies: {
            $0.persistenceClient.fetchSessions = { _, _ in throw SuggestionError() }
        }
        store.exhaustivity = .off

        let taskID = UUID()
        await store.send(.linkTask(taskID, "T", nil)) {
            $0.linkedTaskID = taskID
            $0.linkedTaskTitle = "T"
            $0.linkedTaskIcon = nil
            $0.modeSuggestion = nil
        }
        // S1 RED pre-fix: the effect dies unhandled, nothing is ever received.
        await store.receive(.modeSuggested(nil))
    }
}

// MARK: - Calendar event cleanup (S2)

@Suite("FocusFeature — Calendar cleanup")
@MainActor
struct FocusCalendarCleanupTests {

    @Test func stopTappedRemovesCalendarEventCreatedAtStart() async throws {
        let removedIDs = LockIsolated<[String]>([])
        var state = FocusFeature.State()
        state.isRunning = true
        state.calendarEventID = "evt-1"

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.focusClient.abandonSession = { nil }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
            $0.notificationClient.clearActiveSession = { }
            $0.notificationClient.cancelPhaseEnd = {}
            $0.calendarClient.removeFocusEvent = { id in
                removedIDs.withValue { $0.append(id) }
            }
        }
        store.exhaustivity = .off

        await store.send(.stopTapped) {
            $0.isRunning = false
            $0.activeMode = nil
            $0.elapsedSeconds = 0
            $0.pomodoroNumber = nil
            $0.progress = nil
            $0.linkedTaskID = nil
            $0.linkedTaskTitle = nil
            $0.phase = .work(number: 1, total: 4)
            $0.displayTime = "25:00"
            $0.remainingSeconds = 25 * 60
            $0.phaseLabel = FocusPhase.idle.displayName
            $0.modeIcon = "timer"
            $0.calendarEventID = nil
        }

        // S2 RED pre-fix: stopTapped never removes the calendar event.
        #expect(removedIDs.value == ["evt-1"])
    }
}

// MARK: - Watch/Widget anchor re-derivation (#880)

/// RC3 (#880): `startTapped` writes the persisted countdown anchor from the
/// reducer's `now`, but the engine's async start (behind a SwiftData fetch)
/// lands later — the baked-in delta makes the watch cross zero early and
/// drift from the phone the whole session. The throttled tick write must
/// re-derive both anchors from engine truth.
@Suite("FocusFeature — Anchor re-derivation", .serialized, .appGroupDefaultsSerialized)
@MainActor
struct FocusAnchorReDerivationTests {

    @Test func tickRewritesTimerAnchorsFromEngineTruth() async {
        let staleDelta: TimeInterval = 30
        let target: TimeInterval = 25 * 60
        let staleEnd = Date.now.addingTimeInterval(target - staleDelta)
        AppGroupDefaults.activeSessionTimerStart = staleEnd.addingTimeInterval(-target)
        AppGroupDefaults.activeSessionTimerEnd = staleEnd
        // Force the significant-change gate open for the first tick.
        AppGroupDefaults.activeSessionElapsed = 100

        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .pomodoro
        state.phase = .work(number: 1, total: 4)

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.liveActivityClient.update = { _, _ in }
        }
        store.exhaustivity = .off

        let tick = FocusSessionState(
            id: UUID(),
            mode: .pomodoro,
            phase: .work(number: 1, total: 4),
            startedAt: .now,
            elapsedSeconds: 0.4,
            targetDuration: target,
            remainingSeconds: target - 0.4,
            progress: 0
        )
        await store.send(.timerTicked(tick))

        // The anchor write is a fire-and-forget effect: poll until it moves
        // off the stale value (RED: it never does).
        var end = AppGroupDefaults.activeSessionTimerEnd
        for _ in 0..<40 {
            if let e = end, abs(e.timeIntervalSince(staleEnd)) > 1 { break }
            try? await Task.sleep(for: .milliseconds(50))
            end = AppGroupDefaults.activeSessionTimerEnd
        }

        let now = Date.now
        let expectedRemaining = target - 0.4
        let endDrift = end.map { $0.timeIntervalSince(now) } ?? -expectedRemaining
        #expect(abs(endDrift - expectedRemaining) < 5,
                "phaseEndDate must track the engine's remaining, got drift \(endDrift)s vs \(expectedRemaining)s")

        let start = AppGroupDefaults.activeSessionTimerStart
        let startDrift = start.map { $0.timeIntervalSince(now) } ?? 1
        #expect(abs(startDrift + 0.4) < 5,
                "phaseStartDate must track the engine's elapsed, got \(startDrift)s")
    }

    @Test func tickClearsTimerEndForCountUpModes() async {
        AppGroupDefaults.activeSessionTimerEnd = Date.now.addingTimeInterval(60)
        AppGroupDefaults.activeSessionElapsed = 100

        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = .stopwatch
        state.phase = .freeform

        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.liveActivityClient.update = { _, _ in }
        }
        store.exhaustivity = .off

        let tick = FocusSessionState(
            id: UUID(),
            mode: .stopwatch,
            phase: .freeform,
            startedAt: .now,
            elapsedSeconds: 5,
            targetDuration: nil,
            remainingSeconds: nil,
            progress: nil
        )
        await store.send(.timerTicked(tick))

        var end: Date? = Date.now
        for _ in 0..<40 {
            if end == nil { break }
            try? await Task.sleep(for: .milliseconds(50))
            end = AppGroupDefaults.activeSessionTimerEnd
        }
        #expect(end == nil, "count-up modes must not publish a countdown anchor")
    }
}
