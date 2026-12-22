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

    /// Schedule a notification when a Pomodoro work phase ends (transition to break).
    var scheduleWorkPhaseEnd: @Sendable (_ pomodoroNumber: Int, _ isLongBreak: Bool, _ taskTitle: String?) async -> Void = { _, _, _ in }

    /// Schedule a break-end reminder after `minutes` minutes.
    var scheduleBreakEnd: @Sendable (_ minutes: Int) async -> Void = { _ in }

    /// Cancel the pending break-end reminder: the break was stopped or skipped.
    var cancelBreakEnd: @Sendable () async -> Void = {}

    /// Replace the pending daily reminders with `occurrences` (#1119). iOS
    /// notifications carry fixed content, so the app re-plans this window
    /// (`DailyReminderPlanner`) whenever tasks, focus or settings change.
    var scheduleDailyReminders: @Sendable (_ occurrences: [DailyReminderOccurrence]) async -> Void = { _ in }

    /// Update the active session notification with current timer display (fallback when Live Activity unavailable).
    var updateActiveSession: @Sendable (_ displayTime: String, _ mode: String, _ phase: String) async -> Void = { _, _, _ in }

    /// Clear the active session notification.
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

            scheduleWorkPhaseEnd: { pomodoroNumber, isLongBreak, taskTitle in
                let content = UNMutableNotificationContent()
                content.sound = .default

                if isLongBreak {
                    content.title = "🍅 \(String(localized: "Great cycle! Time for a long break"))"
                    content.body = taskTitle.map { String(localized: "You completed \(pomodoroNumber) pomodoros on \($0).") }
                        ?? String(localized: "You completed \(pomodoroNumber) pomodoros. Take a longer break.")
                } else {
                    content.title = "🍅 \(String(localized: "Pomodoro \(pomodoroNumber) done!"))"
                    content.body = String(localized: "Take a short break, you've earned it.")
                }

                content.categoryIdentifier = "SESSION_COMPLETE"
                content.interruptionLevel = .timeSensitive

                let trigger = UNTimeIntervalNotificationTrigger(timeInterval: 1, repeats: false)
                let request = UNNotificationRequest(
                    identifier: "phase-end-\(UUID().uuidString)",
                    content: content,
                    trigger: trigger
                )
                try? await center().add(request)
            },

            scheduleBreakEnd: { minutes in
                let content = UNMutableNotificationContent()
                content.title = "⏰ \(String(localized: "Break time's up!"))"
                content.body = String(localized: "Ready to dive back in? Your next session is waiting.")
                content.sound = .default
                content.categoryIdentifier = "BREAK_END"

                let trigger = UNTimeIntervalNotificationTrigger(
                    timeInterval: TimeInterval(minutes * 60),
                    repeats: false
                )
                let request = UNNotificationRequest(
                    identifier: "break-end",
                    content: content,
                    trigger: trigger
                )
                // Remove any existing break-end notification first
                center().removePendingNotificationRequests(withIdentifiers: ["break-end"])
                try? await center().add(request)
            },

            cancelBreakEnd: {
                center().removePendingNotificationRequests(withIdentifiers: ["break-end"])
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

            updateActiveSession: { displayTime, mode, phase in
                let content = UNMutableNotificationContent()

                let modeEmoji: String
                switch mode {
                case "pomodoro":  modeEmoji = "🍅"
                case "flowtime":  modeEmoji = "🌊"
                case "timeBlock": modeEmoji = "📦"
                case "stopwatch": modeEmoji = "⏱️"
                default:          modeEmoji = "🧠"
                }

                content.title = "\(modeEmoji) \(displayTime)"
                content.body = phase
                content.sound = nil
                content.interruptionLevel = .passive
                content.categoryIdentifier = "ACTIVE_SESSION"

                let request = UNNotificationRequest(
                    identifier: "active-session",
                    content: content,
                    trigger: nil
                )

                center().removeDeliveredNotifications(withIdentifiers: ["active-session"])
                try? await center().add(request)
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
            title: "Start Break Timer",
            options: []
        )
        let startSessionAction = UNNotificationAction(
            identifier: "START_SESSION",
            title: "Start Session",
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
            title: "End Session",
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

        let pauseAction = UNNotificationAction(
            identifier: "PAUSE_SESSION",
            title: "Pause",
            options: []
        )
        let activeSessionCategory = UNNotificationCategory(
            identifier: "ACTIVE_SESSION",
            actions: [pauseAction, stopAction],
            intentIdentifiers: [],
            options: []
        )

        UNUserNotificationCenter.current().setNotificationCategories([
            sessionCompleteWithStopCategory,
            breakEndCategory,
            activeSessionCategory
        ])
    }
}

// MARK: - Reminder Copy (pure, unit-testable)

/// Copy selection for the daily reminder (#732). ≥ 1 streak day speaks to the
/// user's real streak (loss aversion beats a generic pitch); 0 keeps the
/// neutral invitation. No plural rules needed: "Day 1" reads naturally.
enum NotificationCopy {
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

