// PhaseEndAlertTests.swift
// The "time's up" alert is queued when a phase starts, so it reaches a locked
// iPhone, and follows every change of the timer.

import ComposableArchitecture
import Foundation
import Testing
@testable import Pepinillo

@MainActor
@Suite("Phase-end alert", .serialized, AppGroupDefaultsSerialTrait())
struct PhaseEndAlertTests {

    private enum Call: Equatable {
        case schedule(PhaseEndAlert, Int)
        case cancel
    }

    private let work = FocusPhase.work(number: 1, total: 4)

    private func alert(_ kind: PhaseEndAlert.Kind, task: String? = nil) -> PhaseEndAlert {
        var rest: TimeInterval?
        if case .work(_, let long) = kind { rest = long ? 900 : 300 }
        return PhaseEndAlert(kind: kind, taskTitle: task, autoStartedBreak: rest)
    }

    private func store(
        _ calls: LockIsolated<[Call]>, configure: (inout FocusFeature.State) -> Void = { _ in }
    ) -> TestStoreOf<FocusFeature> {
        var state = FocusFeature.State()
        configure(&state)
        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { .finished }
            $0.focusClient.currentState = { nil }
            $0.focusClient.pause = {}
            $0.focusClient.applyExternalPause = { _, _, _ in }
            $0.focusClient.applyExternalResume = { _, _ in }
            $0.focusClient.resume = {}
            $0.focusClient.skipPhase = {}
            $0.focusClient.startNextPhase = {}
            $0.focusClient.abandonSession = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.liveActivityClient.end = { _ in }
            $0.liveActivityClient.update = { _, _ in }
            $0.soundscapeClient.play = { _, _ in }
            $0.soundscapeClient.fadeOut = {}
            $0.healthClient.isAuthorized = { false }
            $0.calendarClient.isAuthorized = { false }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.saveSession = { _ in }
            $0.notificationClient.requestAuthorization = { true }
            $0.notificationClient.clearActiveSession = {}
            $0.notificationClient.scheduleSessionComplete = { _, _ in }
            $0.notificationClient.schedulePhaseEnd = { alert, after in
                calls.withValue { $0.append(.schedule(alert, Int(after.rounded()))) }
            }
            $0.notificationClient.cancelPhaseEnd = { calls.withValue { $0.append(.cancel) } }
        }
        store.exhaustivity = .off
        return store
    }

    private func running(_ phase: FocusPhase, elapsed: TimeInterval, remaining: TimeInterval) -> (inout FocusFeature.State) -> Void {
        {
            $0.isRunning = true
            $0.activeMode = phase == .block ? .timeBlock : .pomodoro
            $0.phase = phase
            $0.elapsedSeconds = elapsed
            $0.remainingSeconds = remaining
        }
    }

    private func tick(
        _ phase: FocusPhase, elapsed: TimeInterval, remaining: TimeInterval, ended: Date? = nil
    ) -> FocusFeature.Action {
        var state = FocusSessionState(
            id: UUID(), mode: .pomodoro, phase: phase, startedAt: .now,
            elapsedSeconds: elapsed, targetDuration: elapsed + remaining,
            remainingSeconds: remaining, progress: 0
        )
        state.phaseEndedAt = ended
        return .timerTicked(state)
    }

    @Test func startingAPomodoroQueuesItsEnd() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls) { $0.linkedTaskTitle = "Informe" }
        await store.send(.startTapped())
        await store.finish()
        #expect(calls.value == [.schedule(alert(.work(number: 1, startsLongBreak: false), task: "Informe"), 1500)])
    }

    @Test func ticksOfTheSamePhaseQueueNothing() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls, configure: running(work, elapsed: 10, remaining: 1490))
        await store.send(tick(work, elapsed: 10.25, remaining: 1489.75))
        await store.send(tick(work, elapsed: 11, remaining: 1489))
        await store.finish()
        #expect(calls.value.isEmpty)
    }

    @Test func theFourthPomodoroAnnouncesTheLongBreak() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls, configure: running(work, elapsed: 0, remaining: 1500))
        await store.send(tick(.work(number: 4, total: 4), elapsed: 0.25, remaining: 1499.75))
        await store.finish()
        #expect(calls.value == [.schedule(alert(.work(number: 4, startsLongBreak: true)), 1500)])
    }

    @Test func pausingCancelsAndResumingQueuesTheRest() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls, configure: running(work, elapsed: 300, remaining: 1200))
        await store.send(.externalPauseApplied(elapsed: 300, remaining: 1200, pausedAt: .now))
        await store.finish()
        #expect(calls.value == [.cancel])
        await store.send(.externalResumeApplied(elapsed: 300, remaining: 1200))
        await store.finish()
        #expect(calls.value.last == .schedule(alert(.work(number: 1, startsLongBreak: false)), 1200))
    }

    /// A stale «Halfway there!» hold froze the label after a widget or watch
    /// pause (#1043).
    @Test func externalPauseAndResumeDropTheTransientCue() async {
        let store = store(LockIsolated<[Call]>([]), configure: running(work, elapsed: 750, remaining: 750))
        await store.send(.midpointReached)
        #expect(store.state.transientLabelTicks > 0)
        await store.send(.externalPauseApplied(elapsed: 750, remaining: 750, pausedAt: .now))
        #expect(store.state.transientLabelTicks == 0)
        await store.send(.externalResumeApplied(elapsed: 750, remaining: 750))
        #expect(store.state.transientLabelTicks == 0)
        await store.finish()
    }

    @Test(arguments: [FocusPhase.work(number: 1, total: 4), .shortBreak, .longBreak], [true, false])
    func leavingAPhaseEarlyCancelsItsAlert(phase: FocusPhase, stops: Bool) async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls, configure: running(phase, elapsed: 60, remaining: 240))
        await store.send(stops ? .stopTapped : .skipPhaseTapped)
        await store.finish()
        #expect(calls.value == [.cancel])
    }

    /// Cancelling here would race the delivery: the alert is due right now.
    @Test func aPhaseThatEndsByItselfKeepsItsAlert() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls, configure: running(work, elapsed: 1499.9, remaining: 0.1))
        await store.send(tick(work, elapsed: 1500, remaining: 0, ended: .now))
        await store.send(.phaseCompleted(work))
        await store.send(.waitingForNextPhase(.shortBreak))
        await store.finish()
        #expect(calls.value.isEmpty)
    }

    /// Between the tap and the first tick the clock still shows the old phase.
    @Test func startingTheBreakQueuesOnlyTheBreak() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls) {
            running(work, elapsed: 1500, remaining: 300)(&$0)
            $0.phaseEndedAt = .now
            $0.isWaitingForNextPhase = true
            $0.pendingNextPhase = .shortBreak
        }
        await store.send(.startNextPhaseTapped)
        await store.send(tick(.shortBreak, elapsed: 0.25, remaining: 299.75))
        await store.finish()
        #expect(calls.value == [.schedule(alert(.rest), 300)])
    }

    @Test func aNewLengthMovesTheAlert() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls, configure: running(.block, elapsed: 60, remaining: 1740))
        await store.send(tick(.block, elapsed: 61, remaining: 3539))
        await store.finish()
        #expect(calls.value == [.schedule(alert(.block), 3539)])
    }

    /// A suspended app cannot queue the end of a break that starts by itself.
    @Test func aBreakThatWaitsForTheUserIsNotQueuedWithTheWork() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls) {
            $0.config.autoStartBreaks = false
            running(.shortBreak, elapsed: 0, remaining: 300)(&$0)
        }
        await store.send(tick(work, elapsed: 0.25, remaining: 1499.75))
        await store.finish()
        let expected = PhaseEndAlert(kind: .work(number: 1, startsLongBreak: false), taskTitle: nil)
        #expect(calls.value == [.schedule(expected, 1500)])
    }

    /// The whole break went by while the app slept: its alert already rang.
    @Test func aBreakThatIsAlreadyOverQueuesNothing() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls, configure: running(work, elapsed: 1500, remaining: 0))
        await store.send(tick(.shortBreak, elapsed: 300, remaining: 0))
        await store.finish()
        #expect(calls.value.isEmpty)
    }

    @Test func openEndedModesQueueNothing() async {
        let calls = LockIsolated<[Call]>([])
        let store = store(calls) { $0.selectedMode = .stopwatch }
        await store.send(.startTapped())
        await store.finish()
        #expect(calls.value.isEmpty)
    }
}
