// ServerDateParsingTests.swift
// Pepinillo — Deep Work Companion for Apple

import Testing
import Foundation
import SwiftData
@testable import Pepinillo

/// The backend echoes the timestamp each client wrote: Android and web send
/// milliseconds, server-stamped times carry Go's nanoseconds. The pull merge
/// used `ISO8601DateFormatter()` with default options, which rejects any
/// fractional seconds, so edits from those devices were silently dropped.
@Suite("Server date parsing")
@MainActor
struct ServerDateParsingTests {

    @Test("parses whole seconds, milliseconds and nanoseconds")
    func parsesFractionalSeconds() throws {
        let whole = try #require(ServerDate.parse("2026-07-22T08:33:32Z"))
        let millis = try #require(ServerDate.parse("2026-07-22T08:33:32.123Z"))
        let nanos = try #require(ServerDate.parse("2026-07-22T08:33:32.123456789Z"))
        let offset = try #require(ServerDate.parse("2026-07-22T10:33:32+02:00"))

        #expect(whole == offset)
        #expect(abs(millis.timeIntervalSince(whole) - 0.123) < 0.001)
        #expect(abs(nanos.timeIntervalSince(whole) - 0.123) < 0.001)
    }

    @Test("rejects empty and malformed values")
    func rejectsGarbage() {
        #expect(ServerDate.parse(nil) == nil)
        #expect(ServerDate.parse("") == nil)
        #expect(ServerDate.parse("   ") == nil)
        #expect(ServerDate.parse("not-a-date") == nil)
    }

    @Test("an edit from a device that sends milliseconds reaches the local task")
    func pullMergeAppliesMillisecondTimestamps() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pepinillo-server-date-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        let schema = Schema(versionedSchema: SchemaV8.self)
        let config = ModelConfiguration(schema: schema, url: dir.appendingPathComponent("test.sqlite"), cloudKitDatabase: .none)
        let container = try ModelContainer(for: schema, configurations: [config])
        let context = container.mainContext
        let service = SwiftDataPersistenceService(context: context)

        let local = TaskItem(title: "Before")
        local.syncId = "android-edit"
        local.updatedAt = try #require(ServerDate.parse("2026-11-18T10:00:00Z"))
        context.insert(local)
        try context.save()

        let dto = TaskSyncDTO(
            syncId: "android-edit",
            title: "After",
            isFinished: false,
            updatedAt: "2026-11-18T11:00:00.457Z"
        )
        try service.upsertTaskFromServer(dto)

        let tasks = try context.fetch(FetchDescriptor<TaskItem>())
        let task = try #require(tasks.first { $0.syncId == "android-edit" })
        #expect(task.title == "After")
    }
}
