// FocusSessionRecovery.swift
// Pepinillo — what to do at launch with a session whose process died

import ComposableArchitecture
import Foundation
import SwiftUI

/// Launch decision for the session snapshot a dead process left in the App
/// Group. Shared by the iPhone and Mac entry points so both recover the same way.
struct FocusSessionRecovery: Equatable {
    /// Session that can still continue: ask the person.
    var offer: PendingGhostOffer?
    /// Sessions that already ended: save them now.
    var records: [FocusSessionResult] = []
    /// True when a snapshot was cleared, so widgets must redraw.
    var clearedSnapshot = false

    /// Reads AND clears the snapshot, so a second call finds nothing and no
    /// interval can be saved twice. Call it once, before Live Activities
    /// reconcile: they adopt activities while `isSessionActive` is true (#173).
    static func takeAtLaunch(now: Date = .now) -> FocusSessionRecovery {
        typealias Policy = AppGroupDefaults.SessionReconcilePolicy
        var recovery = FocusSessionRecovery()

        // A stale external start goes first: it is not a ghost of our process.
        let staleStart = Policy.takeStaleExternalStartBackfill(now: now)
        if let staleStart { recovery.records.append(FocusSessionResult(ghost: staleStart)) }

        if let snapshot = Policy.ghostSnapshotIfNeeded(engineIsRunning: false, now: now) {
            if let offer = offer(for: snapshot, now: now) {
                // The record waits for Discard; saving now would count twice on Resume.
                recovery.offer = offer
            } else if let record = snapshot.focusRecord {
                recovery.records.append(record)
            }
        }

        recovery.clearedSnapshot = Policy.clearGhostSessionIfNeeded(engineIsRunning: false)
            || staleStart != nil
        return recovery
    }

    private static func offer(for snapshot: GhostSessionSnapshot, now: Date) -> PendingGhostOffer? {
        guard !snapshot.wasCompleted,
              var spec = FocusEngine.resolveGhostResume(
                  modeName: AppGroupDefaults.activeModeName,
                  timerStart: AppGroupDefaults.activeSessionTimerStart,
                  timerEnd: AppGroupDefaults.activeSessionTimerEnd,
                  elapsedAnchor: AppGroupDefaults.activeSessionElapsed,
                  pausedRemaining: AppGroupDefaults.activeSessionIsPaused
                      ? AppGroupDefaults.activeSessionRemaining
                      : nil,
                  isBreak: AppGroupDefaults.activeSessionPhaseIsBreak,
                  isLongBreak: AppGroupDefaults.activeSessionPhaseIsLongBreak,
                  pomodoroNumber: AppGroupDefaults.activeSessionPomodoroNumber,
                  taskID: AppGroupDefaults.activeTaskID,
                  now: now
              )
        else { return nil }
        spec.prior = PriorFocus(
            seconds: AppGroupDefaults.activeSessionPriorFocus,
            sessionStartedAt: AppGroupDefaults.activeSessionStartedAt
        )
        return PendingGhostOffer(spec: spec, snapshot: snapshot)
    }
}

extension GhostSessionSnapshot {
    /// The record to save, or nil for a break: breaks are never focus time.
    var focusRecord: FocusSessionResult? {
        isBreak ? nil : FocusSessionResult(ghost: self)
    }
}

// MARK: - Session durations vs saved settings

extension FocusConfig {
    /// Settings re-sends the whole saved config whenever it opens or saves.
    /// A running session may use another duration (the − / + buttons), so each
    /// one only changes when the saved setting itself changed (#1182).
    func keepingDurations(of running: FocusConfig, savedBefore previous: FocusConfig) -> FocusConfig {
        var merged = self
        for duration in [
            \FocusConfig.pomodoroDuration,
            \FocusConfig.shortBreakDuration,
            \FocusConfig.longBreakDuration,
            \FocusConfig.defaultBlockDuration
        ] where self[keyPath: duration] == previous[keyPath: duration] {
            merged[keyPath: duration] = running[keyPath: duration]
        }
        return merged
    }

    /// The config a resumed session continues with: its phase keeps the
    /// duration it started with, not the saved default (#1180).
    func resuming(_ phase: FocusPhase, target: TimeInterval?) -> FocusConfig {
        guard let target else { return self }
        var config = self
        switch phase {
        case .work: config.pomodoroDuration = target
        case .shortBreak: config.shortBreakDuration = target
        case .longBreak: config.longBreakDuration = target
        case .block: config.defaultBlockDuration = target
        default: break
        }
        return config
    }
}

// MARK: - Resume offer

extension View {
    /// Asks whether to continue the session the last process left unfinished.
    func resumeSessionSheet(store: StoreOf<AppFeature>) -> some View {
        sheet(
            isPresented: Binding(
                get: { store.pendingGhostOffer != nil },
                set: { if !$0 { store.send(.ghostDiscardTapped) } }
            )
        ) {
            if let offer = store.pendingGhostOffer {
                ResumeSessionView(
                    spec: offer.spec,
                    onResume: { store.send(.ghostResumeTapped) },
                    onDiscard: { store.send(.ghostDiscardTapped) }
                )
            }
        }
    }
}

private struct ResumeSessionView: View {
    let spec: FocusEngine.GhostResumeSpec
    let onResume: () -> Void
    let onDiscard: () -> Void

    var body: some View {
        // Scrolls only when large text does not fit; it used to be cut.
        ViewThatFits(in: .vertical) {
            content
            ScrollView { content }
        }
        .pepinilloSheetStyle()
    }

    private var content: some View {
        VStack(spacing: 20) {
            Image(systemName: "timer")
                .font(.system(size: 44))
                .foregroundStyle(Color.accentColor)
            Text(String(localized: "Resume Focus Session?"))
                .font(.title2.bold())
                .multilineTextAlignment(.center)
            if let remaining = spec.remaining {
                let minutes = Int(remaining) / 60
                let seconds = Int(remaining) % 60
                Text(String(localized: "\(spec.mode.displayName) · \(minutes):\(String(format: "%02d", seconds)) left"))
                    .font(.headline)
                    .multilineTextAlignment(.center)
            } else {
                Text(String(localized: "\(spec.mode.displayName) · open session"))
                    .font(.headline)
                    .multilineTextAlignment(.center)
            }
            Text(String(localized: "Your last session ended unexpectedly."))
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
            VStack(spacing: 12) {
                Button(action: onResume) {
                    Text(String(localized: "Resume")).frame(maxWidth: 280)
                }
                .buttonStyle(.borderedProminent)
                Button(action: onDiscard) {
                    Text(String(localized: "Discard")).frame(maxWidth: 280)
                }
                .buttonStyle(.bordered)
            }
            #if os(macOS)
            .controlSize(.extraLarge)
            #else
            .controlSize(.large)
            #endif
        }
        .padding(24)
    }
}
