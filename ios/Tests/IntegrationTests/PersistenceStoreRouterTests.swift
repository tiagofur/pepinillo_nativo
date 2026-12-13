// PersistenceStoreRouterTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// Integration tests for tier/capability transitions in PersistenceStoreRouter.

import Testing
import Foundation
import ComposableArchitecture
import SwiftData
@testable import Pepinillo

@Suite("PersistenceStoreRouter Integration Tests", .serialized, .appGroupDefaultsSerialized)
struct PersistenceStoreRouterTests {

    private let migrationKey = LocalToCloudStoreMigrator.appleCloudInitialMigrationCompleteKey

    @MainActor
    private func saveSyncDefaults() -> (
        mode: AppGroupDefaults.SyncMode,
        status: AppGroupDefaults.SyncStatus,
        error: String?
    ) {
        (
            AppGroupDefaults.activeSyncMode,
            AppGroupDefaults.syncStatus,
            AppGroupDefaults.lastAppleCloudActivationError
        )
    }

    @MainActor
    private func restoreSyncDefaults(
        _ snapshot: (
            mode: AppGroupDefaults.SyncMode,
            status: AppGroupDefaults.SyncStatus,
            error: String?
        )
    ) {
        AppGroupDefaults.activeSyncMode = snapshot.mode
        AppGroupDefaults.syncStatus = snapshot.status
        AppGroupDefaults.lastAppleCloudActivationError = snapshot.error
    }

    private func makeOnDiskContainer(
        directory: URL,
        fileName: String
    ) throws -> ModelContainer {
        let schema = Schema(versionedSchema: SchemaV8.self)
        let config = ModelConfiguration(
            schema: schema,
            url: directory.appendingPathComponent(fileName),
            cloudKitDatabase: .none
        )
        return try ModelContainer(
            for: schema,
            migrationPlan: PepinilloMigrationPlan.self,
            configurations: [config]
        )
    }

    private func makeTempDirectory() throws -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pepinillo-router-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    @MainActor
    private func fetchTaskTitles(in container: ModelContainer) throws -> [String] {
        let context = container.mainContext
        let tasks = try context.fetch(FetchDescriptor<TaskItem>())
        return tasks.map(\.title).sorted()
    }

    @Test("Demotion awaits cloud→local export before swapping to local store")
    @MainActor
    func demotionExportsCloudDataBeforeLocalSwap() async throws {
        let syncSnapshot = saveSyncDefaults()
        defer { restoreSyncDefaults(syncSnapshot) }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")
        let cloudContainer = try makeOnDiskContainer(directory: dir, fileName: "cloud.sqlite")

        let cloudContext = cloudContainer.mainContext
        let cloudTask = TaskItem(title: "Cloud-only task")
        cloudContext.insert(cloudTask)
        try cloudContext.save()

        let savedMigrationFlag = UserDefaults.standard.bool(forKey: migrationKey)
        defer {
            UserDefaults.standard.set(savedMigrationFlag, forKey: migrationKey)
            PersistenceStoreRouterTesting.migrationOverride = nil
        }
        UserDefaults.standard.set(true, forKey: migrationKey)

        let router = PersistenceStoreRouter(localContainer: localContainer)
        router.activateAppleCloudContainerForTesting(cloudContainer)

        await router.reconcile(capabilities: .free)

        #expect(AppGroupDefaults.activeSyncMode == .local)
        #expect(AppGroupDefaults.syncStatus == .localOnly)
        #expect(router.activeContainer === localContainer)
        #expect(try fetchTaskTitles(in: localContainer) == ["Cloud-only task"])
        #expect(UserDefaults.standard.bool(forKey: migrationKey) == false)
    }

    @Test("Re-buy re-merges local deltas after demotion clears migration flag")
    @MainActor
    func rebuyMergesLocalDeltasAfterDemotion() async throws {
        let syncSnapshot = saveSyncDefaults()
        defer { restoreSyncDefaults(syncSnapshot) }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")
        let cloudContainer = try makeOnDiskContainer(directory: dir, fileName: "cloud.sqlite")

        let cloudContext = cloudContainer.mainContext
        let originalCloudTask = TaskItem(title: "Original cloud task")
        cloudContext.insert(originalCloudTask)
        try cloudContext.save()

        let savedMigrationFlag = UserDefaults.standard.bool(forKey: migrationKey)
        defer {
            UserDefaults.standard.set(savedMigrationFlag, forKey: migrationKey)
            PersistenceStoreRouterTesting.migrationOverride = nil
        }
        UserDefaults.standard.set(true, forKey: migrationKey)

        let router = PersistenceStoreRouter(localContainer: localContainer)
        router.activateAppleCloudContainerForTesting(cloudContainer)

        await router.reconcile(capabilities: .free)
        #expect(UserDefaults.standard.bool(forKey: migrationKey) == false)

        let localContext = localContainer.mainContext
        let localOnlyTask = TaskItem(title: "Local delta after demotion")
        localContext.insert(localOnlyTask)
        try localContext.save()

        await router.reconcile(capabilities: .pepinilloPlus)

        #expect(AppGroupDefaults.activeSyncMode == .appleCloud)
        #expect(AppGroupDefaults.syncStatus == .appleCloudActive)
        #expect(router.activeContainer === cloudContainer)
        #expect(
            try fetchTaskTitles(in: cloudContainer) == [
                "Local delta after demotion",
                "Original cloud task",
            ]
        )
        #expect(UserDefaults.standard.bool(forKey: migrationKey) == true)
    }

    @Test("Demotion export failure keeps Apple Cloud active and surfaces error")
    @MainActor
    func demotionExportFailureKeepsCloudActive() async throws {
        let syncSnapshot = saveSyncDefaults()
        defer { restoreSyncDefaults(syncSnapshot) }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")
        let cloudContainer = try makeOnDiskContainer(directory: dir, fileName: "cloud.sqlite")

        let cloudContext = cloudContainer.mainContext
        cloudContext.insert(TaskItem(title: "Should stay in cloud"))
        try cloudContext.save()

        let savedMigrationFlag = UserDefaults.standard.bool(forKey: migrationKey)
        let savedError = AppGroupDefaults.lastAppleCloudActivationError
        defer {
            UserDefaults.standard.set(savedMigrationFlag, forKey: migrationKey)
            AppGroupDefaults.lastAppleCloudActivationError = savedError
            PersistenceStoreRouterTesting.migrationOverride = nil
        }
        UserDefaults.standard.set(true, forKey: migrationKey)
        AppGroupDefaults.lastAppleCloudActivationError = nil

        struct ExportFailure: Error, CustomStringConvertible {
            var description: String { "simulated demotion export failure" }
        }
        PersistenceStoreRouterTesting.migrationOverride = { _, _ in
            throw ExportFailure()
        }

        let router = PersistenceStoreRouter(localContainer: localContainer)
        router.activateAppleCloudContainerForTesting(cloudContainer)

        await router.reconcile(capabilities: .free)

        #expect(AppGroupDefaults.activeSyncMode == .appleCloud)
        #expect(AppGroupDefaults.syncStatus == .appleCloudUnavailable)
        #expect(router.activeContainer === cloudContainer)
        #expect(AppGroupDefaults.lastAppleCloudActivationError == "simulated demotion export failure")
        #expect(try fetchTaskTitles(in: localContainer).isEmpty)
        #expect(UserDefaults.standard.bool(forKey: migrationKey) == true)
    }

    @Test("Backend export failure keeps Apple Cloud active instead of fire-and-forget swap")
    @MainActor
    func backendExportFailureKeepsCloudActive() async throws {
        let syncSnapshot = saveSyncDefaults()
        defer { restoreSyncDefaults(syncSnapshot) }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")
        let cloudContainer = try makeOnDiskContainer(directory: dir, fileName: "cloud.sqlite")

        let cloudContext = cloudContainer.mainContext
        cloudContext.insert(TaskItem(title: "Backend export source"))
        try cloudContext.save()

        let savedError = AppGroupDefaults.lastAppleCloudActivationError
        defer {
            AppGroupDefaults.lastAppleCloudActivationError = savedError
            PersistenceStoreRouterTesting.migrationOverride = nil
        }
        AppGroupDefaults.lastAppleCloudActivationError = nil

        struct ExportFailure: Error, CustomStringConvertible {
            var description: String { "simulated backend export failure" }
        }
        PersistenceStoreRouterTesting.migrationOverride = { _, _ in
            throw ExportFailure()
        }

        let router = PersistenceStoreRouter(localContainer: localContainer)
        router.activateAppleCloudContainerForTesting(cloudContainer)

        await router.reconcile(capabilities: .everywherePlus)

        #expect(AppGroupDefaults.activeSyncMode == .appleCloud)
        #expect(AppGroupDefaults.syncStatus == .appleCloudUnavailable)
        #expect(router.activeContainer === cloudContainer)
        #expect(AppGroupDefaults.lastAppleCloudActivationError == "simulated backend export failure")
        #expect(try fetchTaskTitles(in: localContainer).isEmpty)
    }

    @Test("Backend switch exports cloud data to local before swapping stores")
    @MainActor
    func backendSwitchExportsCloudDataToLocal() async throws {
        let syncSnapshot = saveSyncDefaults()
        defer { restoreSyncDefaults(syncSnapshot) }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")
        let cloudContainer = try makeOnDiskContainer(directory: dir, fileName: "cloud.sqlite")

        let cloudContext = cloudContainer.mainContext
        cloudContext.insert(TaskItem(title: "Export to backend local"))
        try cloudContext.save()

        let savedMigrationFlag = UserDefaults.standard.bool(forKey: migrationKey)
        defer {
            UserDefaults.standard.set(savedMigrationFlag, forKey: migrationKey)
            PersistenceStoreRouterTesting.migrationOverride = nil
        }
        UserDefaults.standard.set(true, forKey: migrationKey)

        let router = PersistenceStoreRouter(localContainer: localContainer)
        router.activateAppleCloudContainerForTesting(cloudContainer)

        await router.reconcile(capabilities: .everywherePlus)

        #expect(AppGroupDefaults.activeSyncMode == .backend)
        #expect(AppGroupDefaults.syncStatus == .backendActive)
        #expect(router.activeContainer === localContainer)
        #expect(try fetchTaskTitles(in: localContainer) == ["Export to backend local"])
    }

    @Test("Backend switch attempts legacy import before swapping stores")
    @MainActor
    func backendSwitchAttemptsLegacyImport() async throws {
        let syncSnapshot = saveSyncDefaults()
        defer { restoreSyncDefaults(syncSnapshot) }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")

        let importKey = LocalToCloudStoreMigrator.legacyImportCompleteKey
        let savedFlag = UserDefaults.standard.bool(forKey: importKey)
        defer {
            UserDefaults.standard.set(savedFlag, forKey: importKey)
            PersistenceStoreRouterTesting.legacyImportObserver = nil
        }

        // No legacy file is staged: the branch must still attempt the import
        // step (S3 RED — pre-fix this never fires). The real import no-ops.
        let importAttempted = LockIsolated(false)
        PersistenceStoreRouterTesting.legacyImportObserver = {
            importAttempted.setValue(true)
        }

        let router = PersistenceStoreRouter(localContainer: localContainer)
        await router.reconcile(capabilities: .everywherePlus)

        #expect(importAttempted.value == true)
        #expect(AppGroupDefaults.activeSyncMode == .backend)
        #expect(router.activeContainer === localContainer)
    }

    @Test("Reconcile arriving mid-flight reruns with latest capabilities")
    @MainActor
    func reconcileMidFlightRerunsLatest() async throws {
        actor ReconcileGate {
            private var continuation: CheckedContinuation<Void, Never>?
            private(set) var entered = false
            private var parkedOnce = false
            func parkOnce() async {
                if parkedOnce { return }
                parkedOnce = true
                entered = true
                await withCheckedContinuation { cont in
                    continuation = cont
                }
            }
            func release() {
                continuation?.resume()
                continuation = nil
            }
        }

        let syncSnapshot = saveSyncDefaults()
        defer {
            restoreSyncDefaults(syncSnapshot)
            PersistenceStoreRouterTesting.reconcileSuspension = nil
        }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")
        let router = PersistenceStoreRouter(localContainer: localContainer)
        let gate = ReconcileGate()
        PersistenceStoreRouterTesting.reconcileSuspension = {
            await gate.parkOnce()
        }

        let first = Task { @MainActor in await router.reconcile(capabilities: .everywherePlus) }
        for _ in 0..<500 {
            if await gate.entered { break }
            try? await Task.sleep(for: .milliseconds(10))
        }
        #expect(await gate.entered == true)

        let second = Task { @MainActor in await router.reconcile(capabilities: .free) }
        await gate.release()
        await first.value
        await second.value

        // S5 RED pre-fix: the second capabilities are dropped; mode stays backend.
        #expect(AppGroupDefaults.activeSyncMode == .local)
        #expect(AppGroupDefaults.syncStatus == .localOnly)
    }

    // MARK: - Launch store (#1105 follow-up)

    @Test("Launch opens the Apple Cloud store only when the last run ended on it")
    func launchOpensAppleCloudOnlyWhenItWasActive() {
        #expect(PersistenceStoreRouter.shouldOpenAppleCloudAtLaunch(
            lastMode: .appleCloud, cloudSeeded: true, capabilities: .pepinilloPlus
        ))
        #expect(!PersistenceStoreRouter.shouldOpenAppleCloudAtLaunch(
            lastMode: .local, cloudSeeded: true, capabilities: .pepinilloPlus
        ))
        #expect(!PersistenceStoreRouter.shouldOpenAppleCloudAtLaunch(
            lastMode: .appleCloud, cloudSeeded: false, capabilities: .pepinilloPlus
        ))
        #expect(!PersistenceStoreRouter.shouldOpenAppleCloudAtLaunch(
            lastMode: .appleCloud, cloudSeeded: true, capabilities: nil
        ))
        #expect(!PersistenceStoreRouter.shouldOpenAppleCloudAtLaunch(
            lastMode: .appleCloud, cloudSeeded: true, capabilities: .free
        ))
        #expect(!PersistenceStoreRouter.shouldOpenAppleCloudAtLaunch(
            lastMode: .appleCloud, cloudSeeded: true, capabilities: .everywherePlus
        ))
    }

    @Test("A router started on the Apple Cloud store writes there from the first save")
    @MainActor
    func routerStartedOnAppleCloudWritesThereFromLaunch() async throws {
        let syncSnapshot = saveSyncDefaults()
        defer { restoreSyncDefaults(syncSnapshot) }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")
        let cloudContainer = try makeOnDiskContainer(directory: dir, fileName: "cloud.sqlite")

        let router = PersistenceStoreRouter(localContainer: localContainer, appleCloudContainer: cloudContainer)

        #expect(router.activeContainer === cloudContainer)
        #expect(AppGroupDefaults.activeSyncMode == .appleCloud)
        #expect(AppGroupDefaults.syncStatus == .appleCloudActive)

        // A save in the launch window must land in the store that syncs: the
        // initial local→cloud seed runs once, so a local write here was lost.
        let actor = router.activeActorBox().current
        try await actor.saveTask(TaskItemDTO(id: UUID(), title: "Written at launch"))

        #expect(try fetchTaskTitles(in: cloudContainer) == ["Written at launch"])
        #expect(try fetchTaskTitles(in: localContainer).isEmpty)
    }

    @Test("Reconciling Pepinillo+ keeps a launch-opened Apple Cloud store")
    @MainActor
    func reconcileKeepsLaunchOpenedAppleCloudStore() async throws {
        let syncSnapshot = saveSyncDefaults()
        defer { restoreSyncDefaults(syncSnapshot) }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")
        let cloudContainer = try makeOnDiskContainer(directory: dir, fileName: "cloud.sqlite")

        let savedMigrationFlag = UserDefaults.standard.bool(forKey: migrationKey)
        var opened = 0
        defer {
            UserDefaults.standard.set(savedMigrationFlag, forKey: migrationKey)
            PersistenceStoreRouterTesting.openAppleCloudContainerOverride = nil
        }
        UserDefaults.standard.set(true, forKey: migrationKey)
        PersistenceStoreRouterTesting.openAppleCloudContainerOverride = {
            opened += 1
            return cloudContainer
        }

        let router = PersistenceStoreRouter(localContainer: localContainer, appleCloudContainer: cloudContainer)
        await router.reconcile(capabilities: .pepinilloPlus)

        #expect(opened == 0)
        #expect(router.activeContainer === cloudContainer)
        #expect(AppGroupDefaults.activeSyncMode == .appleCloud)
    }

    @Test("Apple Cloud activation failure surfaces error and keeps local store active")
    @MainActor
    func appleCloudActivationFailureSurfacesError() async throws {
        let syncSnapshot = saveSyncDefaults()
        defer { restoreSyncDefaults(syncSnapshot) }

        let dir = try makeTempDirectory()
        defer { try? FileManager.default.removeItem(at: dir) }

        let localContainer = try makeOnDiskContainer(directory: dir, fileName: "local.sqlite")

        let savedMigrationFlag = UserDefaults.standard.bool(forKey: migrationKey)
        let savedError = AppGroupDefaults.lastAppleCloudActivationError
        defer {
            UserDefaults.standard.set(savedMigrationFlag, forKey: migrationKey)
            AppGroupDefaults.lastAppleCloudActivationError = savedError
            PersistenceStoreRouterTesting.openAppleCloudContainerOverride = nil
        }
        UserDefaults.standard.set(false, forKey: migrationKey)
        AppGroupDefaults.lastAppleCloudActivationError = nil

        struct ActivationFailure: Error, CustomStringConvertible {
            var description: String { "simulated iCloud activation failure" }
        }
        PersistenceStoreRouterTesting.openAppleCloudContainerOverride = {
            throw ActivationFailure()
        }

        let router = PersistenceStoreRouter(localContainer: localContainer)
        await router.reconcile(capabilities: .pepinilloPlus)

        #expect(AppGroupDefaults.activeSyncMode == .local)
        #expect(AppGroupDefaults.syncStatus == .appleCloudUnavailable)
        #expect(router.activeContainer === localContainer)
        #expect(AppGroupDefaults.lastAppleCloudActivationError == "simulated iCloud activation failure")
    }
}