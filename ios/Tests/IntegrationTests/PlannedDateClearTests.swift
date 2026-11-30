// PlannedDateClearTests.swift
// Pepinillo — Deep Work Companion for Apple

import Testing
import Foundation
import SwiftData
@testable import Pepinillo

/// Issue #1023 (S1/S4): «Quitar fecha» travels between devices. iOS leg of the
/// shared case table (contracts/fixtures/planned-date-clear-cases-1023.json):
/// the pull merge applies the server plan as is — null clears it — and the DTO
/// always encodes the plannedDate key, right after the user removed the plan.
@Suite("Issue #1023 planned date clear")
@MainActor
struct PlannedDateClearTests {

    private struct ClearCase {
        let name: String
        let local: String?
        let wire: String?
        let expected: String?
    }

    private static let repoRoot = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent() // Tests/IntegrationTests
        .deletingLastPathComponent() // Tests
        .deletingLastPathComponent() // ios
        .deletingLastPathComponent() // repo root

    private static func downloadCases() throws -> [ClearCase] {
        let raw = try Data(contentsOf: repoRoot.appendingPathComponent("contracts/fixtures/planned-date-clear-cases-1023.json"))
        let root = try #require(JSONSerialization.jsonObject(with: raw) as? [String: Any])
        let cases = try #require(root["cases"] as? [[String: Any]])
        return cases.compactMap { entry in
            guard entry["kind"] as? String == "download" else { return nil }
            return ClearCase(
                name: entry["name"] as? String ?? "",
                local: entry["local"] as? String,
                wire: entry["wire"] as? String,
                expected: entry["expected"] as? String
            )
        }
    }

    /// The fixture speaks calendar days; the wire carries a UTC noon instant.
    private static func noonUtc(_ day: String) -> Date {
        ISO8601DateFormatter().date(from: "\(day)T12:00:00Z")!
    }

    @Test("the shared table carries download cases")
    func tableHasDownloadCases() throws {
        #expect(try Self.downloadCases().isEmpty == false)
    }

    @Test("the pull merge follows the shared planned-date table")
    func pullMergeFollowsTable() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pepinillo-planned-date-clear-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let schema = Schema(versionedSchema: SchemaV7.self)
        let config = ModelConfiguration(schema: schema, url: dir.appendingPathComponent("test.sqlite"), cloudKitDatabase: .none)
        let container = try ModelContainer(for: schema, configurations: [config])
        let context = container.mainContext
        let service = SwiftDataPersistenceService(context: context)

        let cases = try Self.downloadCases()
        #expect(cases.isEmpty == false)
        for (index, testCase) in cases.enumerated() {
            let local = TaskItem(title: "Case \(index)")
            local.syncId = "clear-case-\(index)"
            local.updatedAt = ISO8601DateFormatter().date(from: "2026-11-18T10:00:00Z")!
            local.plannedDate = testCase.local.map(Self.noonUtc)
            context.insert(local)
        }
        try context.save()

        for (index, testCase) in cases.enumerated() {
            let dto = TaskSyncDTO(
                syncId: "clear-case-\(index)",
                title: "Server \(index)",
                plannedDate: testCase.wire.map { "\($0)T12:00:00Z" },
                isFinished: false,
                updatedAt: "2026-11-18T11:00:00Z"
            )
            try service.upsertTaskFromServer(dto)
        }

        let tasks = try context.fetch(FetchDescriptor<TaskItem>())
        for (index, testCase) in cases.enumerated() {
            let task = try #require(tasks.first { $0.syncId == "clear-case-\(index)" })
            let expected = testCase.expected.map(Self.noonUtc)
            switch (expected, task.plannedDate) {
            case (nil, nil):
                break
            case (let want?, let got?):
                #expect(Calendar.current.isDate(got, inSameDayAs: want), "case: \(testCase.name)")
            default:
                Issue.record("case \(testCase.name): plannedDate = \(String(describing: task.plannedDate)), want \(String(describing: expected))")
            }
        }
    }

    @Test("TaskSyncDTO encodes the plannedDate key as an explicit null")
    func dtoEncodesNilPlan() throws {
        let dto = TaskSyncDTO(syncId: "cleared", title: "Cleared", isFinished: false)
        let json = try JSONEncoder().encode(dto)
        let object = try #require(JSONSerialization.jsonObject(with: json) as? [String: Any])
        #expect(object["plannedDate"] is NSNull, "a client that knows the plan sends the key on every write")
    }
}
