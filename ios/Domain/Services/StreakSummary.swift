// StreakSummary.swift
// Pepinillo — current and best streak, always computed from the daily history

import Foundation
import SwiftData

/// The one source for every screen and Siri. Reading it from the preferences
/// showed 0 days everywhere but the Dashboard, because nothing saved it (#1191).
struct StreakSummary: Equatable, Sendable {
    let current: Int
    /// Never below `current`, which Pro protection can stretch over a missed day.
    let best: Int

    init(history: [DailyStatsDTO], isPro: Bool, today: Date = .now, calendar: Calendar = .current) {
        current = StreakProtectionService.computeProtectedStreak(
            history: history, isPro: isPro, today: today, calendar: calendar
        ).days
        best = max(current, StreakRecordCelebration.previousBestExcludingToday(
            from: history, todayStart: calendar.startOfDay(for: today), calendar: calendar
        ))
    }

    /// For App Intents, which read the store without the persistence client.
    init(context: ModelContext, isPro: Bool) {
        let days = DailyStats.mergedByDay((try? context.fetch(FetchDescriptor<DailyStats>())) ?? [])
        self.init(history: days.map { DailyStatsDTO(from: $0) }, isPro: isPro)
    }
}

extension PersistenceClient {
    func streakSummary(isPro: Bool) async throws -> StreakSummary {
        StreakSummary(history: try await fetchDailyStatsRange(.distantPast, .now), isPro: isPro)
    }
}
