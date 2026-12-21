// StreakTextTests.swift
// Pepinillo — Deep Work Companion for Apple

import Foundation
import Testing
@testable import Pepinillo

@MainActor
@Suite("Streak label")
struct StreakTextTests {
    @Test("One day is singular; zero and many are plural (#1159)")
    func singularOnlyForOne() {
        func text(_ days: Int) -> String {
            var state = AnalyticsFeature.State()
            state.currentStreakDays = days
            return state.currentStreakText
        }

        #expect(text(1) == String(localized: "1 day streak"))
        #expect(text(0) == String(localized: "\(0) days streak"))
        #expect(text(5) == String(localized: "\(5) days streak"))
    }
}
