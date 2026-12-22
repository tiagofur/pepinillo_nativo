// CatalogCompletenessTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// Every live entry of Localizable.xcstrings must ship translated to es and
// pt. Auth errors, iCloud states, widget labels and the paywall's legal
// disclosure all rendered in English on Spanish and Portuguese devices
// because nothing checked the catalog as a whole.

import Foundation
import Testing

@Suite("String catalog completeness")
struct CatalogCompletenessTests {

    private static let catalogURL = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent()   // IntegrationTests
        .deletingLastPathComponent()   // Tests
        .deletingLastPathComponent()   // ios
        .appendingPathComponent("Shared/Resources/Localizable.xcstrings")

    private static let requiredLocales = ["es", "pt"]

    /// Keys of live entries that hold text a person reads (at least one letter).
    private static func liveEntries() throws -> [String: [String: Any]] {
        let data = try Data(contentsOf: catalogURL)
        let root = try #require(JSONSerialization.jsonObject(with: data) as? [String: Any])
        let strings = try #require(root["strings"] as? [String: [String: Any]])
        return strings.filter { key, entry in
            if entry["shouldTranslate"] as? Bool == false { return false }
            if entry["extractionState"] as? String == "stale" { return false }
            return key.unicodeScalars.contains { CharacterSet.letters.contains($0) }
        }
    }

    private static func placeholders(_ text: String) -> [String] {
        let regex = try! NSRegularExpression(pattern: "%(?:[0-9]+\\$)?(lld|ld|d|@)")
        let range = NSRange(text.startIndex..., in: text)
        return regex.matches(in: text, range: range)
            .compactMap { Range($0.range(at: 1), in: text).map { String(text[$0]) } }
            .sorted()
    }

    /// #1196: Spanish named two of the five ratings «Bien».
    @Test("the journal ratings have different names", arguments: ["en", "es", "pt"])
    func journalRatingsAreDistinct(locale: String) throws {
        let entries = try Self.liveEntries()
        let keys = ["Rough", "Meh", "Okay", "sessionjournal.rating.good", "sessionjournal.rating.great"]
        let names = try keys.map { key -> String in
            let entry = try #require(entries[key])
            let localizations = entry["localizations"] as? [String: [String: Any]]
            let unit = localizations?[locale]?["stringUnit"] as? [String: Any]
            return unit?["value"] as? String ?? key
        }
        #expect(Set(names).count == keys.count, "\(names)")
    }

    @Test("every live entry is translated to es and pt")
    func everyEntryIsTranslated() throws {
        var missing: [String] = []
        for (key, entry) in try Self.liveEntries() {
            let localizations = entry["localizations"] as? [String: Any] ?? [:]
            for locale in Self.requiredLocales {
                let unit = (localizations[locale] as? [String: Any])?["stringUnit"] as? [String: Any]
                let hasVariations = (localizations[locale] as? [String: Any])?["variations"] != nil
                if unit?["value"] as? String == nil && !hasVariations {
                    missing.append("\(locale): \(key)")
                }
            }
        }
        #expect(missing.isEmpty, "untranslated catalog entries:\n\(missing.sorted().joined(separator: "\n"))")
    }

    @Test("translations keep the source placeholders")
    func translationsKeepPlaceholders() throws {
        var mismatched: [String] = []
        for (key, entry) in try Self.liveEntries() {
            let localizations = entry["localizations"] as? [String: Any] ?? [:]
            let english = ((localizations["en"] as? [String: Any])?["stringUnit"] as? [String: Any])?["value"] as? String ?? key
            let expected = Self.placeholders(english)
            for locale in Self.requiredLocales {
                guard let value = ((localizations[locale] as? [String: Any])?["stringUnit"] as? [String: Any])?["value"] as? String
                else { continue }
                if Self.placeholders(value) != expected {
                    mismatched.append("\(locale): \(key)")
                }
            }
        }
        #expect(mismatched.isEmpty, "placeholder mismatch:\n\(mismatched.sorted().joined(separator: "\n"))")
    }
}
