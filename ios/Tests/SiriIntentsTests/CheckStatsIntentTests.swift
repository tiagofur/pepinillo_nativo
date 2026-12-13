// CheckStatsIntentTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// The spoken summary must pluralize the session count with each language's
// own rule: an English "s" suffix said «3 sesións» / «3 sessãos».

import Foundation
import Testing
@testable import Pepinillo

@Suite("CheckStats spoken summary")
struct CheckStatsIntentTests {

    private func bundle(_ locale: String) throws -> Bundle {
        let path = try #require(Bundle.main.path(forResource: locale, ofType: "lproj"))
        return try #require(Bundle(path: path))
    }

    @Test("es and pt pluralize the session count", arguments: [
        ("es", 1, "Hoy te has enfocado 25 minutos en 1 sesión."),
        ("es", 3, "Hoy te has enfocado 25 minutos en 3 sesiones."),
        ("pt", 1, "Hoje você focou por 25 minutos em 1 sessão."),
        ("pt", 3, "Hoje você focou por 25 minutos em 3 sessões."),
    ])
    func sessionCountIsPluralized(locale: String, sessions: Int, expected: String) throws {
        let text = CheckStatsIntent.focusSummary(minutes: 25, sessions: sessions, bundle: try bundle(locale))
        #expect(text == expected)
    }
}
