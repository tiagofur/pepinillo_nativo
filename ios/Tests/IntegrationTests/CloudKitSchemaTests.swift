// CloudKitSchemaTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// Issue #1055: the Apple Cloud store never opened because SchemaV7 broke the
// rules Core Data enforces for CloudKit mirroring. These tests pin the rules on
// the current schema and prove a real V7 store reaches V8 without losing data.

import CoreData
import Foundation
import SwiftData
import Testing
@testable import Pepinillo

@Suite("CloudKit-compatible schema (#1055)", .serialized)
struct CloudKitSchemaTests {

    // MARK: - S1: the current schema satisfies CloudKit's rules

    private static func currentModel() throws -> NSManagedObjectModel {
        try #require(NSManagedObjectModel.makeManagedObjectModel(for: SchemaV8.models))
    }

    @Test("no entity declares a uniqueness constraint")
    func noUniqueConstraints() throws {
        for entity in try Self.currentModel().entities {
            #expect(entity.uniquenessConstraints.isEmpty, "\(entity.name ?? "?") is constrained")
        }
    }

    @Test("every attribute is optional or has a default value")
    func attributesAreOptionalOrDefaulted() throws {
        var offenders: [String] = []
        for entity in try Self.currentModel().entities {
            for (name, attribute) in entity.attributesByName
            where !attribute.isOptional && attribute.defaultValue == nil {
                offenders.append("\(entity.name ?? "?").\(name)")
            }
        }
        #expect(offenders.isEmpty, "non-optional without default: \(offenders.sorted())")
    }

    @Test("every relationship is optional, unordered, non-deny and has an inverse")
    func relationshipsFollowCloudKitRules() throws {
        var offenders: [String] = []
        for entity in try Self.currentModel().entities {
            for (name, relationship) in entity.relationshipsByName {
                let label = "\(entity.name ?? "?").\(name)"
                if !relationship.isOptional { offenders.append("\(label) not optional") }
                if relationship.isOrdered { offenders.append("\(label) ordered") }
                if relationship.deleteRule == .denyDeleteRule { offenders.append("\(label) deny") }
                if relationship.inverseRelationship == nil { offenders.append("\(label) no inverse") }
            }
        }
        #expect(offenders.isEmpty, "\(offenders.sorted())")
    }

    // MARK: - S2: a real V7 store migrates to V8 with every row intact

    @MainActor
    @Test("V7 store migrates to V8 keeping every entity, value and relationship")
    func v7StoreMigratesToV8() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pepinillo-cloudkit-v7-v8-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let storeURL = dir.appendingPathComponent("test.sqlite")

        let taskID = UUID()
        let sessionID = UUID()
        let planned = Calendar.current.startOfDay(for: Date(timeIntervalSince1970: 1_790_000_000))
        let day = Calendar.current.startOfDay(for: Date(timeIntervalSince1970: 1_789_000_000))

        // 1. Seed a genuine V7 store through the frozen snapshot.
        do {
            let schema = Schema(versionedSchema: SchemaV7.self)
            let config = ModelConfiguration(schema: schema, url: storeURL, cloudKitDatabase: .none)
            let container = try ModelContainer(for: schema, configurations: [config])
            let ctx = container.mainContext

            let task = SchemaV7.TaskItem(title: "Write chapter", priority: .high, energyLevel: .deep, estimatedPomodoros: 3)
            task.id = taskID
            task.plannedDate = planned
            task.syncId = "sync-1"
            task.serverId = 42
            ctx.insert(task)

            let sub = SchemaV7.SubTask(title: "Outline", sortOrder: 1)
            ctx.insert(sub)
            sub.parent = task

            let session = SchemaV7.FocusSessionRecord()
            session.id = sessionID
            session.mode = "pomodoro"
            session.phase = "work"
            session.actualDuration = 1500
            session.wasCompleted = true
            session.journalNote = "Good run"
            ctx.insert(session)
            session.task = task

            let stats = SchemaV7.DailyStats(date: day)
            stats.totalFocusSeconds = 1500
            stats.sessionsCompleted = 1
            ctx.insert(stats)

            let prefs = SchemaV7.UserPreferences()
            prefs.themeName = "forest"
            prefs.pomodoroDuration = 50 * 60
            ctx.insert(prefs)

            let report = SchemaV7.ProductivityReport()
            report.title = "Week 47"
            ctx.insert(report)

            let user = SchemaV7.CachedUser()
            user.id = "user-1"
            user.email = "a@b.c"
            ctx.insert(user)

            ctx.insert(SchemaV7.AchievementRecord(achievementID: "firstFocus", progress: 1, unlockedAt: day))
            try ctx.save()
        }

        // 2. Re-open through the full plan as the app does.
        let schema = Schema(versionedSchema: SchemaV8.self)
        let config = ModelConfiguration(schema: schema, url: storeURL, cloudKitDatabase: .none)
        let container = try ModelContainer(
            for: schema,
            migrationPlan: PepinilloMigrationPlan.self,
            configurations: [config]
        )
        let ctx = container.mainContext

        let task = try #require(try ctx.fetch(FetchDescriptor<TaskItem>()).first)
        #expect(task.id == taskID)
        #expect(task.title == "Write chapter")
        #expect(task.priority == .high)
        #expect(task.estimatedPomodoros == 3)
        #expect(task.plannedDate == planned)
        #expect(task.syncId == "sync-1")
        #expect(task.serverId == 42)
        #expect(task.subtasks?.map(\.title) == ["Outline"])
        #expect(task.sessions?.map(\.id) == [sessionID])

        let session = try #require(try ctx.fetch(FetchDescriptor<FocusSessionRecord>()).first)
        #expect(session.actualDuration == 1500)
        #expect(session.journalNote == "Good run")
        #expect(session.task?.id == taskID)

        let stats = try #require(try ctx.fetch(FetchDescriptor<DailyStats>()).first)
        #expect(stats.date == day)
        #expect(stats.totalFocusSeconds == 1500)

        let prefs = try #require(try ctx.fetch(FetchDescriptor<UserPreferences>()).first)
        #expect(prefs.themeName == "forest")
        #expect(prefs.pomodoroDuration == 50 * 60)

        #expect(try ctx.fetch(FetchDescriptor<ProductivityReport>()).first?.title == "Week 47")
        #expect(try ctx.fetch(FetchDescriptor<CachedUser>()).first?.email == "a@b.c")
        let achievement = try #require(try ctx.fetch(FetchDescriptor<AchievementRecord>()).first)
        #expect(achievement.id == "firstFocus")
        #expect(achievement.unlockedAt == day)
    }

    // MARK: - One row per device and day

    @Test("mergedByDay sums the rows of a day and leaves single rows untouched")
    func mergedByDaySumsDeviceRows() {
        let calendar = Calendar.current
        let day = calendar.startOfDay(for: Date(timeIntervalSince1970: 1_790_000_000))
        let nextDay = calendar.date(byAdding: .day, value: 1, to: day)!

        let iphone = DailyStats(date: day)
        iphone.totalFocusSeconds = 1500
        iphone.sessionsCompleted = 1
        iphone.pomodoroSeconds = 1500
        iphone.longestStreak = 1
        iphone.hadFocusSession = true
        let mac = DailyStats(date: day)
        mac.totalFocusSeconds = 3000
        mac.sessionsCompleted = 2
        mac.flowtimeSeconds = 3000
        mac.longestStreak = 2
        let alone = DailyStats(date: nextDay)
        alone.totalFocusSeconds = 600

        let merged = DailyStats.mergedByDay([alone, mac, iphone], calendar: calendar)
        #expect(merged.count == 2)
        #expect(merged[0].date == day)
        #expect(merged[0].totalFocusSeconds == 4500)
        #expect(merged[0].sessionsCompleted == 3)
        #expect(merged[0].pomodoroSeconds == 1500)
        #expect(merged[0].flowtimeSeconds == 3000)
        #expect(merged[0].longestStreak == 2)
        #expect(merged[0].hadFocusSession == true)
        #expect(merged[1] === alone)
    }

    @MainActor
    @Test("seeding the cloud keeps another device's row for the same day")
    func seedKeepsOtherDeviceRows() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pepinillo-cloudkit-seed-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        func open(_ name: String) throws -> ModelContainer {
            let schema = Schema(versionedSchema: SchemaV8.self)
            let config = ModelConfiguration(schema: schema, url: dir.appendingPathComponent(name), cloudKitDatabase: .none)
            return try ModelContainer(for: schema, migrationPlan: PepinilloMigrationPlan.self, configurations: [config])
        }
        let local = try open("local.sqlite")
        let cloud = try open("cloud.sqlite")
        let day = Calendar.current.startOfDay(for: Date(timeIntervalSince1970: 1_790_000_000))

        let mine = DailyStats(date: day)
        mine.totalFocusSeconds = 1500
        mine.sessionsCompleted = 1
        local.mainContext.insert(mine)
        try local.mainContext.save()

        // Already mirrored from another device, with a higher total.
        let theirs = DailyStats(date: day)
        theirs.totalFocusSeconds = 6000
        theirs.sessionsCompleted = 4
        cloud.mainContext.insert(theirs)
        try cloud.mainContext.save()

        try LocalToCloudStoreMigrator.migrate(from: local, to: cloud)
        // Re-seeding the same rows must not count them twice.
        try LocalToCloudStoreMigrator.migrate(from: local, to: cloud)

        let rows = try ModelContext(cloud).fetch(FetchDescriptor<DailyStats>())
        #expect(rows.count == 2)
        let total = try #require(DailyStats.mergedByDay(rows).first)
        #expect(total.totalFocusSeconds == 7500)
        #expect(total.sessionsCompleted == 5)
    }

    // MARK: - One settings row across devices

    @Test("canonical settings prefer an onboarded row, then the lowest id")
    func canonicalPreferencesIsDeterministic() throws {
        let fresh = UserPreferences()
        fresh.id = UUID(uuidString: "00000000-0000-0000-0000-000000000001")!
        let onboardedHigh = UserPreferences()
        onboardedHigh.id = UUID(uuidString: "FFFFFFFF-0000-0000-0000-000000000000")!
        onboardedHigh.hasCompletedOnboarding = true
        let onboardedLow = UserPreferences()
        onboardedLow.id = UUID(uuidString: "11111111-0000-0000-0000-000000000000")!
        onboardedLow.hasCompletedOnboarding = true

        #expect(UserPreferences.canonical([]) == nil)
        #expect(UserPreferences.canonical([fresh, onboardedHigh, onboardedLow]) === onboardedLow)
        #expect(UserPreferences.canonical([onboardedLow, onboardedHigh, fresh]) === onboardedLow)
        #expect(UserPreferences.canonical([fresh]) === fresh)
    }

    @MainActor
    @Test("seeding the cloud never deletes another device's settings")
    func seedKeepsOtherDeviceSettings() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pepinillo-cloudkit-prefs-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }

        func open(_ name: String) throws -> ModelContainer {
            let schema = Schema(versionedSchema: SchemaV8.self)
            let config = ModelConfiguration(schema: schema, url: dir.appendingPathComponent(name), cloudKitDatabase: .none)
            return try ModelContainer(for: schema, migrationPlan: PepinilloMigrationPlan.self, configurations: [config])
        }
        let local = try open("local.sqlite")
        let cloud = try open("cloud.sqlite")

        let mine = UserPreferences()
        mine.themeName = "ocean"
        local.mainContext.insert(mine)
        try local.mainContext.save()
        let theirs = UserPreferences()
        theirs.themeName = "forest"
        theirs.hasCompletedOnboarding = true
        cloud.mainContext.insert(theirs)
        try cloud.mainContext.save()
        let theirID = theirs.id

        try LocalToCloudStoreMigrator.migrate(from: local, to: cloud)
        try LocalToCloudStoreMigrator.migrate(from: local, to: cloud)

        let rows = try ModelContext(cloud).fetch(FetchDescriptor<UserPreferences>())
        #expect(rows.count == 2)
        #expect(rows.first { $0.id == theirID }?.themeName == "forest")
        #expect(rows.contains { $0.themeName == "ocean" })
    }
}
