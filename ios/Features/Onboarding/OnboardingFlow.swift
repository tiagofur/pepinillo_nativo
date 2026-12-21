// OnboardingFlow.swift
// Pepinillo — Deep Work Companion for Apple
//
// Steps and outcome of the first-launch onboarding (#1138). Same script as
// Android (`OnboardingStep` in OnboardingFlow.kt): keep both in step.

import Foundation

enum OnboardingStep: Int, CaseIterable {
    case welcome
    case firstTask
    case mode
    case reminder

    var next: OnboardingStep? { OnboardingStep(rawValue: rawValue + 1) }
    var previous: OnboardingStep? { OnboardingStep(rawValue: rawValue - 1) }
}

/// What the user chose before entering the app.
struct OnboardingResult: Equatable, Sendable {
    let mode: FocusMode
    /// Trimmed title of the first task; `nil` when the step was skipped.
    let firstTaskTitle: String?

    init(mode: FocusMode = .pomodoro, firstTaskTitle: String? = nil) {
        self.mode = mode
        let title = firstTaskTitle?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        self.firstTaskTitle = title.isEmpty ? nil : title
    }
}
