// DailyReminderPlannerTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// Daily reminder window and copy rules (#1119). Same rules as Android's
// DailyReminderContentTest: activity today skips today, today's tasks come
// before the streak, and nothing planned invites to plan the day.

import Foundation
import Testing
@testable import Pepinillo

struct DailyReminderPlannerTests {

    private var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        return calendar
    }

    /// 2026-12-21 08:00 UTC (a Monday), before a 09:00 reminder.
    private func date(_ day: Int, _ hour: Int, _ minute: Int = 0) -> Date {
        calendar.date(from: DateComponents(year: 2026, month: 12, day: day, hour: hour, minute: minute))!
    }

    private func task(
        planned: Date? = nil,
        due: Date? = nil,
        completed: Bool = false,
        completedAt: Date? = nil
    ) -> DailyReminderTask {
        DailyReminderTask(
            plannedDate: planned.map { calendar.startOfDay(for: $0) },
            dueDate: due,
            scheduledForToday: false,
            isCompleted: completed,
            completedAt: completedAt
        )
    }

    private func plan(
        now: Date,
        tasks: [DailyReminderTask] = [],
        focusedToday: Bool = false,
        streakDays: Int = 0
    ) -> [DailyReminderOccurrence] {
        DailyReminderPlanner.occurrences(
            now: now,
            hour: 9,
            minute: 0,
            tasks: tasks,
            focusedToday: focusedToday,
            streakDays: streakDays,
            calendar: calendar
        )
    }

    @Test func schedulesAWeekStartingTodayBeforeTheReminderTime() {
        let occurrences = plan(now: date(21, 8))
        #expect(occurrences.count == DailyReminderPlanner.horizonDays)
        #expect(occurrences.first?.fireDate == date(21, 9))
        #expect(occurrences.last?.fireDate == date(27, 9))
    }

    @Test func startsTomorrowOnceTodaysTimeHasPassed() {
        let occurrences = plan(now: date(21, 10))
        #expect(occurrences.first?.fireDate == date(22, 9))
        #expect(occurrences.count == DailyReminderPlanner.horizonDays - 1)
    }

    @Test func focusTodaySkipsTodaysReminder() {
        let occurrences = plan(now: date(21, 8), focusedToday: true)
        #expect(occurrences.first?.fireDate == date(22, 9))
    }

    @Test func aTaskCompletedTodaySkipsTodaysReminder() {
        let done = task(completed: true, completedAt: date(21, 7, 30))
        let occurrences = plan(now: date(21, 8), tasks: [done])
        #expect(occurrences.first?.fireDate == date(22, 9))
    }

    @Test func aTaskCompletedYesterdayDoesNotSkipToday() {
        let done = task(completed: true, completedAt: date(20, 18))
        let occurrences = plan(now: date(21, 8), tasks: [done])
        #expect(occurrences.first?.fireDate == date(21, 9))
    }

    @Test func todaysTasksAreNamedBeforeTheStreak() {
        let tasks = [task(planned: date(21, 0)), task(due: date(21, 17)), task(planned: date(23, 0))]
        let occurrences = plan(now: date(21, 8), tasks: tasks, streakDays: 4)
        #expect(occurrences.first?.message == .todayTasks(2))
    }

    @Test func eachDayCountsTheTasksThatWillBeInToday() {
        // Planned for Wednesday: not in Monday's or Tuesday's «Hoy»; from
        // Wednesday on it stays there as a postponed task.
        let occurrences = plan(now: date(21, 8), tasks: [task(planned: date(23, 0))])
        #expect(occurrences[0].message == .planInvite)
        #expect(occurrences[1].message == .planInvite)
        #expect(occurrences[2].message == .todayTasks(1))
        #expect(occurrences[3].message == .todayTasks(1))
    }

    @Test func completedTasksAreNotCounted() {
        let tasks = [task(planned: date(21, 0), completed: true, completedAt: date(20, 12))]
        let occurrences = plan(now: date(21, 8), tasks: tasks)
        #expect(occurrences.first?.message == .planInvite)
    }

    @Test func streakIsUsedOnlyWhileItCanStillBeKept() {
        let occurrences = plan(now: date(21, 8), streakDays: 5)
        #expect(occurrences[0].message == .streak(5))
        #expect(occurrences[1].message == .planInvite)
    }

    @Test func afterActivityTodayTomorrowKeepsTheStreakCopy() {
        let occurrences = plan(now: date(21, 8), focusedToday: true, streakDays: 5)
        #expect(occurrences[0].fireDate == date(22, 9))
        #expect(occurrences[0].message == .streak(5))
        #expect(occurrences[1].message == .planInvite)
    }

    @Test func identifiersAreStablePerDay() {
        #expect(DailyReminderPlanner.identifier(for: date(21, 9), calendar: calendar) == "daily-reminder-20261221")
        #expect(DailyReminderPlanner.identifier(for: date(21, 9), calendar: calendar)
            != DailyReminderPlanner.legacyIdentifier)
    }

    @Test func copyDiffersPerMessageAndNamesTheCount() {
        let tasks = NotificationCopy.dailyReminderBody(.todayTasks(3))
        #expect(tasks.contains("3"))
        #expect(tasks != NotificationCopy.dailyReminderBody(.planInvite))
        #expect(NotificationCopy.dailyReminderBody(.streak(5)) == NotificationCopy.dailyReminderBody(streakDays: 5))
        #expect(NotificationCopy.dailyReminderTitle(.todayTasks(3)) != NotificationCopy.dailyReminderTitle(.planInvite))
    }
}
