// DailyReminderPlanner.swift
// Pepinillo — Deep Work Companion for Apple
//
// What the daily reminder says and on which days it fires (#1119). Android
// decides when its worker runs (`DailyReminderContent.kt`); iOS notifications
// carry fixed content, so the same rules are applied at schedule time over a
// rolling window of one-shot notifications that the app re-plans whenever
// tasks, focus or settings change, and on every foreground.

import Foundation

/// The fields of a task the reminder needs: its «Hoy» bucket and whether it
/// was completed today.
struct DailyReminderTask: Equatable, Sendable {
    var plannedDate: Date?
    var dueDate: Date?
    var scheduledForToday: Bool
    var isCompleted: Bool
    var completedAt: Date?
}

/// What one reminder says.
enum DailyReminderMessage: Equatable, Sendable {
    /// Tasks in «Hoy» on that day: name how many.
    case todayTasks(Int)
    /// No tasks planned, live streak: protect it.
    case streak(Int)
    /// Nothing planned and no streak: invite to plan the day.
    case planInvite
}

/// One scheduled reminder.
struct DailyReminderOccurrence: Equatable, Sendable {
    var fireDate: Date
    var message: DailyReminderMessage
}

enum DailyReminderPlanner {

    /// Days scheduled ahead. Keeps reminding for a week even if the app is not
    /// opened again (each foreground re-plans the window).
    static let horizonDays = 7

    /// Prefix of every reminder's notification identifier.
    static let identifierPrefix = "daily-reminder-"

    /// Identifier of the pre-#1119 repeating reminder, removed when re-planning.
    static let legacyIdentifier = "daily-reminder"

    /// The reminders to schedule from `now`.
    ///
    /// - Any activity today — a focus session or a completed task — skips today.
    /// - Each day counts the active tasks that will sit in «Hoy» at fire time.
    /// - The streak copy is used only for the next reminder that can still keep
    ///   the current streak alive (today, or tomorrow after activity today).
    static func occurrences(
        now: Date,
        hour: Int,
        minute: Int,
        tasks: [DailyReminderTask],
        focusedToday: Bool,
        streakDays: Int,
        calendar: Calendar = .current
    ) -> [DailyReminderOccurrence] {
        let activeToday = focusedToday || tasks.contains { task in
            guard task.isCompleted, let completedAt = task.completedAt else { return false }
            return calendar.isDate(completedAt, inSameDayAs: now)
        }
        let activeTasks = tasks.filter { !$0.isCompleted }
        let startOfToday = calendar.startOfDay(for: now)

        var result: [DailyReminderOccurrence] = []
        for offset in 0..<horizonDays {
            guard let day = calendar.date(byAdding: .day, value: offset, to: startOfToday),
                  let fireDate = calendar.date(bySettingHour: hour, minute: minute, second: 0, of: day),
                  fireDate > now
            else { continue }
            if offset == 0, activeToday { continue }

            let todayCount = activeTasks.filter { task in
                if case .today = TaskPlanning.bucket(
                    plannedDate: task.plannedDate,
                    dueDate: task.dueDate,
                    scheduledForToday: task.scheduledForToday,
                    isCompleted: false,
                    now: fireDate,
                    calendar: calendar
                ) {
                    return true
                }
                return false
            }.count

            let streakStillAlive = offset == 0 || (offset == 1 && activeToday)
            let message: DailyReminderMessage
            if todayCount > 0 {
                message = .todayTasks(todayCount)
            } else if streakDays >= 1, streakStillAlive {
                message = .streak(streakDays)
            } else {
                message = .planInvite
            }
            result.append(DailyReminderOccurrence(fireDate: fireDate, message: message))
        }
        return result
    }

    /// Stable identifier per day, so re-planning replaces instead of duplicating.
    static func identifier(for fireDate: Date, calendar: Calendar = .current) -> String {
        let parts = calendar.dateComponents([.year, .month, .day], from: fireDate)
        return identifierPrefix + String(
            format: "%04d%02d%02d",
            parts.year ?? 0,
            parts.month ?? 0,
            parts.day ?? 0
        )
    }
}
