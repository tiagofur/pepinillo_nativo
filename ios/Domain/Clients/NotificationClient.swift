// NotificationClient.swift
// Pepinillo — Deep Work Companion for Apple
//
// TCA dependency wrapping UNUserNotificationCenter.
// Handles scheduling session-completion, break, and streak-reminder notifications.

import Foundation
import UserNotifications
import ComposableArchitecture

// MARK: - Notification Client

@DependencyClient
struct NotificationClient: Sendable {
    /// Request notification authorization (alert + sound + badge).
    var requestAuthorization: @Sendable () async -> Bool = { false }

    /// Check current authorization status (.authorized, .denied, .notDetermined, .provisional).
    var authorizationStatus: @Sendable () async -> UNAuthorizationStatus = { .notDetermined }

    /// Schedule a notification when a focus session completes.
    var scheduleSessionComplete: @Sendable (_ mode: String, _ taskTitle: String?) async -> Void = { _, _ in }

    /// Queue the "time's up" alert of the running phase, `after` seconds from now.
    /// Work and break use separate identifiers: with auto-start on, the next
    /// phase queues its alert while the previous one is being delivered.
    var schedulePhaseEnd: @Sendable (_ alert: PhaseEndAlert, _ after: TimeInterval) async -> Void = { _, _ in }

    /// Drop the queued phase-end alert: the phase was paused, skipped or stopped.
    var cancelPhaseEnd: @Sendable () async -> Void = {}

    /// Replace the pending daily reminders with `occurrences` (#1119). iOS
    /// notifications carry fixed content, so the app re-plans this window
    /// (`DailyReminderPlanner`) whenever tasks, focus or settings change.
    var scheduleDailyReminders: @Sendable (_ occurrences: [DailyReminderOccurrence]) async -> Void = { _ in }

    /// Clear the running-session notification that versions before this one posted.
    var clearActiveSession: @Sendable () async -> Void = {}

    /// Observe notification action taps (START_BREAK, START_SESSION, etc.).
    var observeActions: @Sendable () -> AsyncStream<NotificationAction> = { .finished }

    /// Cancel all pending Pepinillo notifications.
    var cancelAll: @Sendable () async -> Void = {}

    /// Cancel only the daily reminders (#225).
    var cancelDailyReminder: @Sendable () async -> Void = {}

    /// Schedule the opt-in weekly recap for the next Sunday 18:00 local with the
    /// week's real numbers. One-time trigger re-scheduled in cascade by the app
    /// (foreground / session completion / toggle) — content must stay fresh
    /// (#735). The unique identifier dedupes; Android's 6-day guard exists for
    /// WorkManager retries, which have no iOS equivalent.
    var scheduleWeeklyRecap: @Sendable (_ minutes: Int, _ sessionCount: Int) async -> Void = { _, _ in }

    /// Cancel the pending weekly recap (toggle off).
    var cancelWeeklyRecap: @Sendable () async -> Void = {}
}

// MARK: - Dependency Keys

extension NotificationClient: DependencyKey {
    static let liveValue = NotificationClient.live
    static let testValue = NotificationClient()
}

extension DependencyValues {
    var notificationClient: NotificationClient {
        get { self[NotificationClient.self] }
        set { self[NotificationClient.self] = newValue }
    }
}

// MARK: - Live Implementation

private enum PhaseEndID {
    static let focus = "phase-end"
    static let rest = "break-end"
}

/// Recursive once: an auto-started break is queued together with its work.
@Sendable private func liveSchedulePhaseEnd(_ alert: PhaseEndAlert, _ seconds: TimeInterval) async {
    let content = UNMutableNotificationContent()
    content.sound = .default
    content.interruptionLevel = .timeSensitive
    let copy = NotificationCopy.phaseEnd(alert)
    content.title = copy.title
    content.body = copy.body

    let identifier: String
    switch alert.kind {
    case .work:
        identifier = PhaseEndID.focus
        content.categoryIdentifier = "SESSION_COMPLETE"
    case .block:
        identifier = PhaseEndID.focus
    case .rest:
        identifier = PhaseEndID.rest
        content.categoryIdentifier = "BREAK_END"
    }

    let request = UNNotificationRequest(
        identifier: identifier,
        content: content,
        trigger: UNTimeIntervalNotificationTrigger(timeInterval: max(1, seconds), repeats: false)
    )
    // A cancelled effect must not queue the alert of a phase that is over.
    guard !Task.isCancelled else { return }
    // Adding with the same identifier replaces the pending request.
    try? await UNUserNotificationCenter.current().add(request)

    if let rest = alert.autoStartedBreak, !Task.isCancelled {
        await liveSchedulePhaseEnd(
            PhaseEndAlert(kind: .rest, taskTitle: alert.taskTitle), seconds + rest
        )
    } else if identifier == PhaseEndID.focus {
        // The break no longer starts by itself: its reminder may be queued already.
        UNUserNotificationCenter.current().removePendingNotificationRequests(withIdentifiers: [PhaseEndID.rest])
    }
}

extension NotificationClient {
    static let live: NotificationClient = {
        // Use a getter to avoid capturing a non-Sendable UNUserNotificationCenter in @Sendable closures
        @Sendable func center() -> UNUserNotificationCenter { UNUserNotificationCenter.current() }

        return NotificationClient(
            requestAuthorization: {
                do {
                    return try await center().requestAuthorization(options: [.alert, .sound, .badge])
                } catch {
                    return false
                }
            },

            authorizationStatus: {
                let settings = await center().notificationSettings()
                return settings.authorizationStatus
            },

            scheduleSessionComplete: { mode, taskTitle in
                let content = UNMutableNotificationContent()
                content.categoryIdentifier = "SESSION_COMPLETE"
                content.sound = .default

                let modeEmoji: String
                switch mode {
                case "pomodoro":  modeEmoji = "🍅"
                case "flowtime":  modeEmoji = "🌊"
                case "timeBlock": modeEmoji = "📦"
                case "stopwatch": modeEmoji = "⏱️"
                default:           modeEmoji = "🧠"
                }

                content.title = "\(modeEmoji) \(String(localized: "Session complete!"))"
                if let task = taskTitle, !task.isEmpty {
                    content.body = String(localized: "Great work on \(task). Take a well-deserved break.")
                } else {
                    content.body = String(localized: "Nice work! Time to step away for a bit.")
                }

                let trigger = UNTimeIntervalNotificationTrigger(timeInterval: 1, repeats: false)
                let request = UNNotificationRequest(
                    identifier: "session-complete-\(UUID().uuidString)",
                    content: content,
                    trigger: trigger
                )
                try? await center().add(request)
            },

            schedulePhaseEnd: { await liveSchedulePhaseEnd($0, $1) },

            cancelPhaseEnd: {
                center().removePendingNotificationRequests(withIdentifiers: [PhaseEndID.focus, PhaseEndID.rest])
            },

            scheduleDailyReminders: { occurrences in
                let notificationCenter = center()
                await removeDailyReminders(from: notificationCenter)

                let calendar = Calendar.current
                for occurrence in occurrences {
                    let content = UNMutableNotificationContent()
                    content.title = NotificationCopy.dailyReminderTitle(occurrence.message)
                    content.body = NotificationCopy.dailyReminderBody(occurrence.message)
                    content.sound = .default
                    content.categoryIdentifier = "DAILY_REMINDER"

                    let fireComponents = calendar.dateComponents(
                        [.year, .month, .day, .hour, .minute],
                        from: occurrence.fireDate
                    )
                    let trigger = UNCalendarNotificationTrigger(
                        dateMatching: fireComponents,
                        repeats: false
                    )
                    let request = UNNotificationRequest(
                        identifier: DailyReminderPlanner.identifier(for: occurrence.fireDate, calendar: calendar),
                        content: content,
                        trigger: trigger
                    )
                    try? await notificationCenter.add(request)
                }
            },

            clearActiveSession: {
                center().removeDeliveredNotifications(withIdentifiers: ["active-session"])
                center().removePendingNotificationRequests(withIdentifiers: ["active-session"])
            },

            observeActions: {
                NotificationDelegate.shared.actions
            },

            cancelAll: {
                center().removeAllPendingNotificationRequests()
                center().removeAllDeliveredNotifications()
            },

            cancelDailyReminder: {
                await removeDailyReminders(from: center())
            },

            scheduleWeeklyRecap: { minutes, sessionCount in
                // Next Sunday 18:00 local, DST-safe via Calendar fields
                // (never raw-millisecond math — Android scheduler lesson).
                let calendar = Calendar.current
                var components = DateComponents()
                components.hour = 18
                components.minute = 0
                // Calendar weekday is 1-based: SUNDAY = 1 … SATURDAY = 7.
                components.weekday = 1
                guard let fireDate = calendar.nextDate(
                    after: Date.now,
                    matching: components,
                    matchingPolicy: .nextTime
                ) else { return }

                let content = UNMutableNotificationContent()
                content.title = "🍅 \(String(localized: "Your week in Pepinillo"))"
                content.body = NotificationCopy.weeklyRecapBody(minutes: minutes, sessionCount: sessionCount)
                content.sound = .default
                content.interruptionLevel = .active
                content.categoryIdentifier = NotificationDelegate.weeklyRecapCategoryID

                let fireComponents = calendar.dateComponents(
                    [.year, .month, .day, .hour, .minute],
                    from: fireDate
                )
                let trigger = UNCalendarNotificationTrigger(
                    dateMatching: fireComponents,
                    repeats: false
                )
                let request = UNNotificationRequest(
                    identifier: "weekly-recap",
                    content: content,
                    trigger: trigger
                )
                // Remove-before-add: the unique identifier makes duplicate
                // dispatches impossible (replaces Android's retry guard).
                center().removePendingNotificationRequests(withIdentifiers: ["weekly-recap"])
                try? await center().add(request)
            },

            cancelWeeklyRecap: {
                center().removePendingNotificationRequests(withIdentifiers: ["weekly-recap"])
            }
        )
    }()
}

/// Removes every daily reminder — the rolling window (#1119) and the legacy
/// repeating `daily-reminder` — pending or already delivered.
private func removeDailyReminders(from notificationCenter: UNUserNotificationCenter) async {
    let isDailyReminder: (String) -> Bool = {
        $0 == DailyReminderPlanner.legacyIdentifier
            || $0.hasPrefix(DailyReminderPlanner.identifierPrefix)
    }
    let pending = await notificationCenter.pendingNotificationRequests()
        .map(\.identifier)
        .filter(isDailyReminder)
    let delivered = await notificationCenter.deliveredNotifications()
        .map(\.request.identifier)
        .filter(isDailyReminder)
    notificationCenter.removePendingNotificationRequests(
        withIdentifiers: pending + [DailyReminderPlanner.legacyIdentifier]
    )
    notificationCenter.removeDeliveredNotifications(
        withIdentifiers: delivered + [DailyReminderPlanner.legacyIdentifier]
    )
}

// MARK: - Notification Categories (call once at app launch)

extension NotificationClient {
    static func registerCategories() {
        let completeAction = UNNotificationAction(
            identifier: "START_BREAK",
            title: String(localized: "Start break"),
            options: []
        )
        let startSessionAction = UNNotificationAction(
            identifier: "START_SESSION",
            title: String(localized: "focus.waiting.start.work", defaultValue: "Start focus"),
            options: [.foreground]
        )
        let breakEndCategory = UNNotificationCategory(
            identifier: "BREAK_END",
            actions: [startSessionAction],
            intentIdentifiers: [],
            options: []
        )

        let stopAction = UNNotificationAction(
            identifier: "STOP_SESSION",
            title: String(localized: "End Session"),
            options: [.destructive]
        )
        let extendAction = UNNotificationAction(
            identifier: "EXTEND_SESSION",
            title: String(localized: "+5 min"),
            options: []
        )
        let sessionCompleteWithStopCategory = UNNotificationCategory(
            identifier: "SESSION_COMPLETE",
            actions: [completeAction, extendAction, stopAction],
            intentIdentifiers: [],
            options: .customDismissAction
        )

        UNUserNotificationCenter.current().setNotificationCategories([
            sessionCompleteWithStopCategory,
            breakEndCategory
        ])
    }
}

// MARK: - Reminder Copy (pure, unit-testable)

/// Copy selection for the daily reminder (#732). ≥ 1 streak day speaks to the
/// user's real streak (loss aversion beats a generic pitch); 0 keeps the
/// neutral invitation. No plural rules needed: "Day 1" reads naturally.
enum NotificationCopy {
    static func phaseEnd(_ alert: PhaseEndAlert) -> (title: String, body: String) {
        let task = alert.taskTitle.flatMap { $0.isEmpty ? nil : $0 }
        switch alert.kind {
        case .work(let number, startsLongBreak: true):
            return (
                "🍅 \(String(localized: "Great cycle! Time for a long break"))",
                task.map { String(localized: "You completed \(number) pomodoros on \($0).") }
                    ?? String(localized: "You completed \(number) pomodoros. Take a longer break.")
            )
        case .work(let number, startsLongBreak: false):
            return (
                "🍅 \(String(localized: "Pomodoro \(number) done!"))",
                String(localized: "Take a short break, you've earned it.")
            )
        case .block:
            return (
                "📦 \(String(localized: "Session complete!"))",
                task.map { String(localized: "Great work on \($0). Take a well-deserved break.") }
                    ?? String(localized: "Nice work! Time to step away for a bit.")
            )
        case .rest:
            return (
                "⏰ \(String(localized: "Break time's up!"))",
                String(localized: "Ready to dive back in? Your next session is waiting.")
            )
        }
    }

    static func dailyReminderBody(streakDays: Int) -> String {
        guard streakDays >= 1 else {
            return String(localized: "Haven't focused today yet. Open Pepinillo and get a session in.")
        }
        return String(localized: "Day \(streakDays) of your streak — one session today keeps it alive.")
    }

    /// Daily reminder title per message (#1119).
    static func dailyReminderTitle(_ message: DailyReminderMessage) -> String {
        switch message {
        case .todayTasks:
            return String(localized: "Your plan for today")
        case .streak:
            return "🔥 \(String(localized: "Keep your streak alive!"))"
        case .planInvite:
            return String(localized: "Plan your day")
        }
    }

    /// Daily reminder body per message (#1119): today's tasks first, then the
    /// streak, then an invitation to plan.
    static func dailyReminderBody(_ message: DailyReminderMessage) -> String {
        switch message {
        case .todayTasks(let count):
            return String(localized: "You have \(count) tasks for today. Pick one and start focusing.")
        case .streak(let days):
            return dailyReminderBody(streakDays: days)
        case .planInvite:
            return String(localized: "Add what you want to get done today and start your first focus session.")
        }
    }

    /// Weekly recap body (#735): data sentence, or a guilt-free re-activation
    /// invitation for empty weeks (Sunday evening is the best hook to return).
    /// No emoji in the body — the 🍅 lives in the notification title only.
    static func weeklyRecapBody(minutes: Int, sessionCount: Int) -> String {
        guard minutes > 0 else {
            return String(localized: "No sessions this week. One focused session today is enough to start again.")
        }
        return String(
            localized: "\(formatDuration(minutes)) of focus across \(sessionCount) sessions this week. Tap to see the details."
        )
    }

    /// "Xh Ym" / "Xh" / "Ym" — same compact format as the profile stats screen.
    static func formatDuration(_ totalMinutes: Int) -> String {
        let hours = totalMinutes / 60
        let minutes = totalMinutes % 60
        switch (hours > 0, minutes > 0) {
        case (true, true): return "\(hours)h \(minutes)m"
        case (true, false): return "\(hours)h"
        default: return "\(minutes)m"
        }
    }
}

