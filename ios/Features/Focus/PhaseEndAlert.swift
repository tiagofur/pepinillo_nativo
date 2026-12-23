// PhaseEndAlert.swift
// Pepinillo — Deep Work Companion for Apple
//
// The "time's up" notification of a timed phase. iOS suspends the app a few
// seconds after the screen locks, so the alert has to be queued when the phase
// starts: posting it when the engine notices the end never reaches a locked phone.

import ComposableArchitecture
import Foundation

struct PhaseEndAlert: Equatable, Sendable {
    enum Kind: Equatable, Sendable {
        case work(number: Int, startsLongBreak: Bool)
        case block
        case rest
    }

    let kind: Kind
    let taskTitle: String?
    /// Length of the break that starts by itself when this phase ends. Its end
    /// has to be queued now too: a suspended app cannot do it later.
    var autoStartedBreak: TimeInterval? = nil
}

extension FocusFeature.State {
    /// Alert owed at the end of the running phase; nil when nothing counts down.
    var phaseEndAlert: PhaseEndAlert? {
        // `phaseEndedAt` stays set until the next phase ticks: in between, the
        // clock still belongs to the phase that ended.
        guard isRunning, !isPaused, !isWaitingForNextPhase,
              phaseEndedAt == nil, let remainingSeconds, remainingSeconds > 0 else { return nil }
        let kind: PhaseEndAlert.Kind
        switch phase {
        case .work(let number, let total):
            kind = .work(number: number, startsLongBreak: number >= total)
        case .block:
            kind = .block
        case .shortBreak, .longBreak, .flowBreak:
            kind = .rest
        default:
            return nil
        }
        return PhaseEndAlert(kind: kind, taskTitle: linkedTaskTitle, autoStartedBreak: autoStartedBreak)
    }

    private var autoStartedBreak: TimeInterval? {
        guard case .work(let number, let total) = phase, config.autoStartBreaks else { return nil }
        return number >= total ? config.longBreakDuration : config.shortBreakDuration
    }

    /// Full length of the phase. Constant while it runs, so a change means that
    /// the end moved (Settings, "+5 min").
    fileprivate var phaseLength: TimeInterval { elapsedSeconds + (remainingSeconds ?? 0) }
}

/// Keeps the queued alert in step with the timer, whatever moved it: the app, the
/// watch, a widget, Siri or a notification button.
///
/// A phase that ends by itself leaves its alert alone: it is due at that very
/// moment, and cancelling it there would race its delivery.
struct PhaseEndAlertReducer<Base: Reducer>: Reducer
where Base.State == FocusFeature.State, Base.Action == FocusFeature.Action {
    let base: Base

    @Dependency(\.notificationClient) var notificationClient

    private enum CancelID { case alert }

    func reduce(into state: inout Base.State, action: Base.Action) -> Effect<Base.Action> {
        let before = state
        // `_reduce`, as the library's own operators do: calling `reduce` on
        // another reducer is deprecated.
        let effect = base._reduce(into: &state, action: action)
        return .merge(effect, alertEffect(before: before, after: state, action: action))
    }

    private func alertEffect(
        before: Base.State, after: Base.State, action: Base.Action
    ) -> Effect<Base.Action> {
        if leavesPhaseEarly(before: before, after: after, action: action) {
            return .run { [notificationClient] _ in
                await notificationClient.cancelPhaseEnd()
            }
            .cancellable(id: CancelID.alert, cancelInFlight: true)
        }

        guard let alert = after.phaseEndAlert, let remaining = after.remainingSeconds else { return .none }
        let endMoved = abs(after.phaseLength - before.phaseLength) >= 1
        guard before.phaseEndAlert != alert || endMoved else { return .none }
        return .run { [notificationClient] _ in
            await notificationClient.schedulePhaseEnd(alert, remaining)
        }
        .cancellable(id: CancelID.alert, cancelInFlight: true)
    }

    private func leavesPhaseEarly(
        before: Base.State, after: Base.State, action: Base.Action
    ) -> Bool {
        switch action {
        case .stopTapped, .skipPhaseTapped:
            return before.isRunning
        case .sessionCompleted:
            return before.phaseEndedAt == nil
        default:
            return after.isPaused && !before.isPaused && !after.isWaitingForNextPhase
        }
    }
}

extension Reducer where State == FocusFeature.State, Action == FocusFeature.Action {
    func phaseEndAlerts() -> some Reducer<State, Action> {
        PhaseEndAlertReducer(base: self)
    }
}
