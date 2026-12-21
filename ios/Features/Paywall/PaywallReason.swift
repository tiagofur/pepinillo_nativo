import Foundation

/// Why the paywall opened (#1133). The header names the cause instead of a
/// generic pitch, so a new user understands what they hit and what stays free.
enum PaywallReason: String, Equatable, Sendable, CaseIterable {
    case general
    case focusMode
    case taskLimit
    case reviews
    case aiReport

    /// Headline for this trigger; `nil` keeps the general paywall header.
    var title: String? {
        switch self {
        case .general: nil
        case .focusMode: String(localized: "Flowtime and Time Block are part of Pepinillo+")
        case .taskLimit: String(localized: "You've reached \(TaskListFeature.freeActiveTaskLimit) active tasks")
        case .reviews: String(localized: "Weekly and monthly reviews are part of Pepinillo+")
        case .aiReport: String(localized: "AI reports come with Everywhere/AI+")
        }
    }

    /// One line on what stays free, under `title`.
    var subtitle: String? {
        switch self {
        case .general: nil
        case .focusMode: String(localized: "Pomodoro and Stopwatch stay free, always.")
        case .taskLimit: String(localized: "Complete or delete a task to add another, or get unlimited tasks with Pepinillo+.")
        case .reviews: String(localized: "Your free dashboard keeps showing this week's focus.")
        case .aiReport: String(localized: "A monthly analysis of how you focus, written for you.")
        }
    }
}
