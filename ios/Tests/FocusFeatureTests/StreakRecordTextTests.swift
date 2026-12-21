// StreakRecordTextTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// The record celebration printed the catalog placeholder («Racha de %lld días»)
// because the key was looked up without its argument (#1165).

import Foundation
import Testing
@testable import Pepinillo

@Suite("Streak record text")
struct StreakRecordTextTests {

    private func bundle(_ locale: String) throws -> Bundle {
        let path = try #require(Bundle.main.path(forResource: locale, ofType: "lproj"))
        return try #require(Bundle(path: path))
    }

    @Test("The banner says how many days", arguments: [
        ("en", 1, "1 day streak"),
        ("en", 7, "7 day streak"),
        ("es", 1, "1 día de racha"),
        ("es", 7, "Racha de 7 días"),
        ("pt", 1, "1 dia de sequência"),
        ("pt", 7, "Sequência de 7 dias"),
    ])
    func bannerText(locale: String, days: Int, expected: String) throws {
        let text = StreakRecordCelebration.streakText(days: days, bundle: try bundle(locale))
        #expect(text == expected)
    }

    @Test("The journal block names the unit under its number", arguments: [
        ("en", 1, "day streak"),
        ("en", 7, "days streak"),
        ("es", 1, "día de racha"),
        ("es", 7, "días de racha"),
        ("pt", 1, "dia de sequência"),
        ("pt", 7, "dias de sequência"),
    ])
    func journalUnit(locale: String, days: Int, expected: String) throws {
        let text = StreakRecordCelebration.streakUnit(days: days, bundle: try bundle(locale))
        #expect(text == expected)
    }
}
