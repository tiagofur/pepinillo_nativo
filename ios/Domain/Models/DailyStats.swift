// DailyStats.swift
// Pepinillo — Deep Work Companion for Apple
//
// Aggregated daily statistics. One record per day.
// Includes per-mode breakdown for the analytics dashboard.
// Syncs via CloudKit for cross-device analytics.

import Foundation
import SwiftData

@Model
public final class DailyStats {
    public var id: UUID = UUID()
    public var date: Date = Date.now // Normalized to start of day (midnight)

    // Totals
    public var totalFocusSeconds: Int = 0
    public var sessionsCompleted: Int = 0
    public var tasksCompleted: Int = 0
    public var longestStreak: Int = 0 // Consecutive completed sessions without interruption

    // Per-mode breakdown (Deep Work pivot: this is what makes our analytics unique)
    public var pomodoroSeconds: Int = 0
    public var flowtimeSeconds: Int = 0
    public var timeBlockSeconds: Int = 0
    public var stopwatchSeconds: Int = 0
    public var pomodoroCount: Int = 0
    public var flowtimeCount: Int = 0
    public var timeBlockCount: Int = 0
    public var stopwatchCount: Int = 0

    // Streak tracking
    public var hadFocusSession: Bool = false // Did the user complete a session today?

    public init(date: Date) {
        self.id = UUID()
        self.date = Calendar.current.startOfDay(for: date)
        self.totalFocusSeconds = 0
        self.sessionsCompleted = 0
        self.tasksCompleted = 0
        self.longestStreak = 0
        self.pomodoroSeconds = 0
        self.flowtimeSeconds = 0
        self.timeBlockSeconds = 0
        self.stopwatchSeconds = 0
        self.pomodoroCount = 0
        self.flowtimeCount = 0
        self.timeBlockCount = 0
        self.stopwatchCount = 0
        self.hadFocusSession = false
    }

    // MARK: - Update Methods

    /// Counting rule shared with Android (#1169): time includes abandoned
    /// sessions, but only completed ones count as sessions or keep the streak.
    public func recordSession(_ result: FocusSessionResult) {
        let seconds = Int(result.actualDuration)
        let completed = result.wasCompleted ? 1 : 0
        totalFocusSeconds += seconds
        sessionsCompleted += completed
        hadFocusSession = hadFocusSession || result.wasCompleted

        // Per-mode breakdown
        switch result.mode {
        case .pomodoro:
            pomodoroSeconds += seconds
            pomodoroCount += completed
        case .flowtime:
            flowtimeSeconds += seconds
            flowtimeCount += completed
        case .timeBlock:
            timeBlockSeconds += seconds
            timeBlockCount += completed
        case .stopwatch:
            stopwatchSeconds += seconds
            stopwatchCount += completed
        }
    }

    // MARK: - Computed

    public var totalFocusMinutes: Int { totalFocusSeconds / 60 }
    public var totalFocusHours: Double { Double(totalFocusSeconds) / 3600.0 }

    /// Returns the dominant mode for this day (most seconds).
    public var dominantMode: FocusMode? {
        let modes: [(FocusMode, Int)] = [
            (.pomodoro, pomodoroSeconds),
            (.flowtime, flowtimeSeconds),
            (.timeBlock, timeBlockSeconds),
            (.stopwatch, stopwatchSeconds)
        ]
        return modes.max(by: { $0.1 < $1.1 })?.0
    }

    /// Mode distribution as percentages.
    public var modeDistribution: [FocusMode: Double] {
        guard totalFocusSeconds > 0 else { return [:] }
        let total = Double(totalFocusSeconds)
        return [
            .pomodoro: Double(pomodoroSeconds) / total,
            .flowtime: Double(flowtimeSeconds) / total,
            .timeBlock: Double(timeBlockSeconds) / total,
            .stopwatch: Double(stopwatchSeconds) / total
        ]
    }
}

// MARK: - Per-day merge (#1055)

extension DailyStats {
    /// One value per calendar day, oldest first.
    ///
    /// Each device keeps its own row per day; once Apple Cloud sync mirrors
    /// them, a store can hold several rows for the same day, each counting the
    /// sessions recorded on one device. Reading only `.first` showed a single
    /// device's share, so readers fold the rows here instead. Merging on read
    /// never writes: two devices deduplicating rows at once could delete each
    /// other's data. A day with one row returns that row untouched; a day with
    /// several returns an unmanaged sum (never insert or save it).
    public static func mergedByDay(_ rows: [DailyStats], calendar: Calendar = .current) -> [DailyStats] {
        var order: [Date] = []
        var groups: [Date: [DailyStats]] = [:]
        for row in rows {
            let day = calendar.startOfDay(for: row.date)
            if groups[day] == nil { order.append(day) }
            groups[day, default: []].append(row)
        }
        return order.sorted().compactMap { day in
            guard let group = groups[day] else { return nil }
            guard group.count > 1 else { return group.first }
            let merged = DailyStats(date: day)
            for row in group {
                merged.totalFocusSeconds += row.totalFocusSeconds
                merged.sessionsCompleted += row.sessionsCompleted
                merged.tasksCompleted += row.tasksCompleted
                merged.longestStreak = max(merged.longestStreak, row.longestStreak)
                merged.pomodoroSeconds += row.pomodoroSeconds
                merged.flowtimeSeconds += row.flowtimeSeconds
                merged.timeBlockSeconds += row.timeBlockSeconds
                merged.stopwatchSeconds += row.stopwatchSeconds
                merged.pomodoroCount += row.pomodoroCount
                merged.flowtimeCount += row.flowtimeCount
                merged.timeBlockCount += row.timeBlockCount
                merged.stopwatchCount += row.stopwatchCount
                merged.hadFocusSession = merged.hadFocusSession || row.hadFocusSession
            }
            return merged
        }
    }
}
