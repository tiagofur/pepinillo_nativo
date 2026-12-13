// PersistenceStoreRouter.swift
// Pepinillo — Deep Work Companion for Apple
//
// Starts on the local store, or on the CloudKit-backed store when the last run
// already ended there, and switches stores after entitlement state proves that
// the user is Pepinillo+ and not Everywhere/AI+.

import Foundation
import SwiftData
import OSLog

private let syncRouterLogger = Logger(subsystem: "com.pepinillo.app", category: "sync-router")

#if DEBUG
/// Test hooks for integration tests that exercise reconcile without CloudKit.
enum PersistenceStoreRouterTesting {
    nonisolated(unsafe) static var migrationOverride: ((ModelContainer, ModelContainer) throws -> Void)?
    nonisolated(unsafe) static var openAppleCloudContainerOverride: (() throws -> ModelContainer)?
    /// Suspension hook for tests (S5). Awaited at the start of every reconcile
    /// round; lets tests park one round mid-flight. Never replaces behavior.
    nonisolated(unsafe) static var reconcileSuspension: (() async -> Void)?
    /// Observer fired when the router attempts a legacy-store import (S3).
    /// Unlike the overrides above it never replaces behavior.
    nonisolated(unsafe) static var legacyImportObserver: (() -> Void)?
}
#endif

/// Thread-safe holder for the currently-active BackgroundPersistenceActor.
/// The router updates it on the main actor when the active store swaps; the live
/// PersistenceClient reads it from arbitrary async contexts. The held value is
/// itself Sendable, so only the reference swap needs synchronization.
final class ActivePersistenceActorBox: @unchecked Sendable {
    private let lock = NSLock()
    private var actor: BackgroundPersistenceActor

    init(_ actor: BackgroundPersistenceActor) {
        self.actor = actor
    }

    var current: BackgroundPersistenceActor {
        lock.lock(); defer { lock.unlock() }
        return actor
    }

    func set(_ newActor: BackgroundPersistenceActor) {
        lock.lock(); defer { lock.unlock() }
        actor = newActor
    }
}

@MainActor
final class PersistenceStoreRouter: ObservableObject {
    private(set) var localContainer: ModelContainer
    @Published private(set) var activeContainer: ModelContainer

    private var appleCloudContainer: ModelContainer?
    /// Serialises overlapping `reconcile` calls so only one store swap runs at a time (#164).
    private var reconcileInFlight: Task<Void, Never>?
    /// Latest capabilities published while a reconcile runs (S5). A second
    /// reconcile arriving mid-flight waits, then the loop below re-runs with
    /// these instead of dropping them (subscription changes were lost until
    /// the next event). No lock needed: the router is @MainActor, so the
    /// take-check-create sequence never interleaves.
    private var pendingCapabilities: UserCapabilities?

    /// Background ModelActor that owns its own ModelContext for the active
    /// container. Recreated whenever the active container swaps so persistence
    /// always runs off the main thread against the correct store. Held in a
    /// thread-safe box so the live PersistenceClient can read it from any
    /// async context while the router swaps it on the main actor.
    private let actorBox: ActivePersistenceActorBox

    /// Whether launch should open the Apple Cloud store before the app shows.
    /// Starting on the local store and swapping seconds later left a window
    /// where the UI showed stale local data and saves landed in a store the
    /// one-time local→cloud seed never reads again. Only a run that already
    /// ended on Apple Cloud, with the seed done and Pepinillo+ (not
    /// Everywhere/AI+) still cached, opens it early; reconcile handles the rest.
    nonisolated static func shouldOpenAppleCloudAtLaunch(
        lastMode: AppGroupDefaults.SyncMode,
        cloudSeeded: Bool,
        capabilities: UserCapabilities?
    ) -> Bool {
        guard lastMode == .appleCloud, cloudSeeded, let capabilities else { return false }
        return capabilities.appleCloudSync && !capabilities.backendSync
    }

    /// `appleCloudContainer`: the Apple Cloud store opened during launch, if
    /// any. When present the router starts on it instead of the local store.
    init(localContainer: ModelContainer, appleCloudContainer: ModelContainer? = nil) {
        self.localContainer = localContainer
        let initial = appleCloudContainer ?? localContainer
        self.activeContainer = initial
        self.appleCloudContainer = appleCloudContainer
        self.actorBox = ActivePersistenceActorBox(BackgroundPersistenceActor(modelContainer: initial))
        if appleCloudContainer != nil {
            AppGroupDefaults.activeSyncMode = .appleCloud
            AppGroupDefaults.syncStatus = .appleCloudActive
        } else {
            AppGroupDefaults.activeSyncMode = .local
            AppGroupDefaults.syncStatus = .localOnly
        }
    }

    /// The thread-safe holder for the active background persistence actor. The
    /// live PersistenceClient captures this box and reads `current` on every op.
    func activeActorBox() -> ActivePersistenceActorBox {
        actorBox
    }

    /// Point the active container (and the background actor) at a new container.
    private func setActiveContainer(_ container: ModelContainer) {
        activeContainer = container
        actorBox.set(BackgroundPersistenceActor(modelContainer: container))
    }

    func reconcile(capabilities: UserCapabilities) async {
        // Publish first: a concurrent caller may supersede us before we run.
        pendingCapabilities = capabilities

        while true {
            if reconcileInFlight == nil, let pending = pendingCapabilities {
                pendingCapabilities = nil
                let task = Task { @MainActor in
                    defer { reconcileInFlight = nil }
                    await performReconcile(capabilities: pending)
                }
                reconcileInFlight = task
                await task.value
            } else if let inFlight = reconcileInFlight {
                await inFlight.value
            } else {
                // Nothing in flight and nothing pending: our capabilities ran
                // (or were superseded by newer ones, which also ran).
                return
            }
        }
    }

    private func performReconcile(capabilities: UserCapabilities) async {
        #if DEBUG
        await PersistenceStoreRouterTesting.reconcileSuspension?()
        #endif
        if capabilities.backendSync {
            do {
                // S3: import the legacy CloudKit store here too — the Apple
                // Cloud seed (the only previous caller) never runs on this
                // branch, leaving previous history invisible. Best-effort: a
                // corrupt legacy file must not block paid-tier activation.
                do {
                    try await Self.importLegacyStoreIfNeeded(into: localContainer)
                } catch {
                    syncRouterLogger.error("Legacy store import failed, continuing without it: \(String(describing: error), privacy: .public)")
                }
                try await exportAppleCloudDataToLocalIfNeeded(markDirtyForBackend: true)
                appleCloudContainer = nil
                switchToLocal(mode: .backend, status: .backendActive)
            } catch {
                handleAppleCloudExportFailure(error, context: "backend export")
            }
            return
        }

        guard capabilities.appleCloudSync else {
            await demoteToLocalIfNeeded()
            return
        }

        await activateAppleCloud()
    }

    func switchToLocal(
        mode: AppGroupDefaults.SyncMode = .local,
        status: AppGroupDefaults.SyncStatus = .localOnly
    ) {
        setActiveContainer(localContainer)
        AppGroupDefaults.activeSyncMode = mode
        AppGroupDefaults.syncStatus = status
    }

    private func demoteToLocalIfNeeded() async {
        let wasOnAppleCloud = AppGroupDefaults.activeSyncMode == .appleCloud && appleCloudContainer != nil

        do {
            try await exportAppleCloudDataToLocalIfNeeded()
            // Keep the cached CloudKit container for re-buy (#164). Release only when
            // switching to backend VPS sync, where Apple Cloud is permanently demoted.
            if wasOnAppleCloud {
                clearAppleCloudMigrationState()
            }
            switchToLocal(mode: .local, status: .localOnly)
        } catch {
            handleAppleCloudExportFailure(error, context: "demotion export")
        }
    }

    private func activateAppleCloud() async {
        if let appleCloudContainer {
            AppGroupDefaults.lastAppleCloudActivationError = nil

            do {
                try await seedAppleCloudFromLocalIfNeeded(into: appleCloudContainer)
                setActiveContainer(appleCloudContainer)
                AppGroupDefaults.activeSyncMode = .appleCloud
                AppGroupDefaults.syncStatus = .appleCloudActive
            } catch {
                handleAppleCloudActivationFailure(error)
            }
            return
        }

        AppGroupDefaults.syncStatus = .activatingAppleCloud
        AppGroupDefaults.lastAppleCloudActivationError = nil

        do {
            let container = try await openAppleCloudContainerWithTimeout()
            try await seedAppleCloudFromLocalIfNeeded(into: container)

            appleCloudContainer = container
            setActiveContainer(container)
            AppGroupDefaults.activeSyncMode = .appleCloud
            AppGroupDefaults.syncStatus = .appleCloudActive
        } catch {
            handleAppleCloudActivationFailure(error)
        }
    }

    private func exportAppleCloudDataToLocalIfNeeded(markDirtyForBackend: Bool = false) async throws {
        guard AppGroupDefaults.activeSyncMode == .appleCloud, let appleCloudContainer else { return }

        let source = appleCloudContainer
        let target = localContainer
        try await Self.migrateDataOffMain(
            from: source,
            to: target,
            markDirtyForBackend: markDirtyForBackend
        )
    }

    private func seedAppleCloudFromLocalIfNeeded(into cloudContainer: ModelContainer) async throws {
        let migrationKey = LocalToCloudStoreMigrator.appleCloudInitialMigrationCompleteKey
        guard UserDefaults.standard.bool(forKey: migrationKey) == false else { return }

        let source = localContainer
        try await Self.importLegacyStoreIfNeeded(into: source)
        try await Self.migrateDataOffMain(from: source, to: cloudContainer)
        UserDefaults.standard.set(true, forKey: migrationKey)
    }

    private func clearAppleCloudMigrationState() {
        UserDefaults.standard.set(false, forKey: LocalToCloudStoreMigrator.appleCloudInitialMigrationCompleteKey)
    }

    private func handleAppleCloudExportFailure(_ error: Error, context: String) {
        syncRouterLogger.error(
            "Apple Cloud \(context, privacy: .public) failed: \(String(describing: error), privacy: .public)"
        )
        AppGroupDefaults.lastAppleCloudActivationError = String(describing: error)
        if AppGroupDefaults.activeSyncMode == .appleCloud {
            AppGroupDefaults.syncStatus = .appleCloudUnavailable
        }
    }

    private func handleAppleCloudActivationFailure(_ error: Error) {
        syncRouterLogger.error("Apple Cloud activation failed: \(String(describing: error), privacy: .public)")
        AppGroupDefaults.activeSyncMode = .local
        AppGroupDefaults.syncStatus = .appleCloudUnavailable
        AppGroupDefaults.lastAppleCloudActivationError = String(describing: error)
        setActiveContainer(localContainer)
    }

    private func openAppleCloudContainerWithTimeout() async throws -> ModelContainer {
        try await Self.openAppleCloudContainer()
    }

    /// Opens the CloudKit-backed store off the main thread with a timeout. Also
    /// used by launch (see `shouldOpenAppleCloudAtLaunch`).
    nonisolated static func openAppleCloudContainer() async throws -> ModelContainer {
        #if DEBUG
        if let override = PersistenceStoreRouterTesting.openAppleCloudContainerOverride {
            return try override()
        }
        #endif
        return try await openModelContainerOffMainThread(
            label: "apple-cloud",
            timeout: 8,
            qos: .utility
        ) {
            try makeAppleCloudModelContainer()
        }
    }

    /// Performs a full data copy between two containers.
    /// This method is intentionally `static nonisolated` so it can be called from a
    /// background Task without hopping to the main actor. Both `SwiftDataPersistenceService`
    /// instances create fresh `ModelContext` objects inside the call, which is safe as
    /// long as they are not shared with any other thread.
    private nonisolated static func migrateDataOffMain(
        from sourceContainer: ModelContainer,
        to targetContainer: ModelContainer,
        markDirtyForBackend: Bool = false
    ) async throws {
        try await Task(priority: .utility) {
            try Task.checkCancellation()
            try Self._migrateDataSync(from: sourceContainer, to: targetContainer)
            if markDirtyForBackend {
                try Task.checkCancellation()
                try SwiftDataPersistenceService(container: targetContainer).markAllSyncableDataDirty()
            }
        }.value
    }

    private nonisolated static func importLegacyStoreIfNeeded(into localContainer: ModelContainer) async throws {
        try await Task(priority: .utility) {
            try Task.checkCancellation()
            #if DEBUG
            PersistenceStoreRouterTesting.legacyImportObserver?()
            #endif
            try LocalToCloudStoreMigrator.importLegacyStoreIfNeeded(into: localContainer)
        }.value
    }

    private nonisolated static func _migrateDataSync(
        from sourceContainer: ModelContainer,
        to targetContainer: ModelContainer
    ) throws {
        #if DEBUG
        if let override = PersistenceStoreRouterTesting.migrationOverride {
            try override(sourceContainer, targetContainer)
            return
        }
        #endif
        try LocalToCloudStoreMigrator.migrate(from: sourceContainer, to: targetContainer)
    }

    #if DEBUG
    /// Activates a pre-opened stand-in Cloud store without hitting CloudKit.
    func activateAppleCloudContainerForTesting(_ container: ModelContainer) {
        appleCloudContainer = container
        setActiveContainer(container)
        AppGroupDefaults.activeSyncMode = .appleCloud
        AppGroupDefaults.syncStatus = .appleCloudActive
    }
    #endif
}