// AppFeatureIntegrationTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// Integration tests for AppFeature: tab navigation, task→focus cross-feature
// coordination, and onboarding state persistence.

import Testing
import Foundation
import UserNotifications
import ComposableArchitecture
@testable import Pepinillo

@Suite(.serialized, .appGroupDefaultsSerialized)
@MainActor
struct AppFeatureIntegrationTests {

    @Test func tabSelectionUpdatesState() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.persistenceClient.fetchSessionCount = { _ in 0 }
            $0.persistenceClient.fetchEarlyBirdSessionCount = { _ in 0 }
            $0.persistenceClient.fetchCompletedPomodoroCount = { _ in 0 }
            $0.persistenceClient.fetchCompletedFlowtimeCount = { _ in 0 }
        }
        store.exhaustivity = .off

        await store.send(.tabSelected(.plan)) {
            $0.selectedTab = .plan
        }

        await store.send(.tabSelected(.dashboard)) {
            $0.selectedTab = .dashboard
        }
    }

    @Test func widgetDeepLinksSelectExpectedTabs() async throws {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.keychainClient.hasTokens = { true }
        }

        await store.send(.appURLReceived(try #require(URL(string: "pepinillo://plan")))) {
            $0.selectedTab = .plan
        }

        await store.send(.appURLReceived(try #require(URL(string: "pepinillo://focus")))) {
            $0.selectedTab = .focus
        }
    }

    // #634: the old version sent `.tasksLoaded` by hand while `.onAppear` was
    // loading too. The first load consumed the pending ID and the non-exhaustive
    // store skipped its `.taskTapped`, so the receive waited for nothing.
    private func deepLinkStore(
        _ state: AppFeature.State = .init(), stored: [TaskItemDTO]
    ) -> TestStoreOf<AppFeature> {
        let store = TestStore(initialState: state) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.generateRecurringTasks = { }
            $0.persistenceClient.fetchTasks = { stored }
            $0.watchConnectivityClient.sendTasks = { _ in }
        }
        store.exhaustivity = .off
        return store
    }

    private func taskURL(_ id: UUID) throws -> URL {
        try #require(URL(string: "pepinillo://task/\(id.uuidString)"))
    }

    @Test func spotlightTaskDeepLinkOpensTaskDetail() async throws {
        let task = TaskItemDTO(id: UUID(), title: "Spotlight task")
        let store = deepLinkStore(stored: [task])

        await store.send(.appURLReceived(try taskURL(task.id))) {
            $0.selectedTab = .plan
            $0.pendingDeepLinkTaskID = task.id
        }
        await store.receive(.tasks(.taskTapped(task.id)))

        #expect(store.state.pendingDeepLinkTaskID == nil)
        #expect(store.state.tasks.detail?.title == "Spotlight task")
    }

    /// The usual case: the app is already running with its list loaded, where
    /// the link only switched to Plan (#634).
    @Test func taskDeepLinkOpensDetailWhenTasksAreAlreadyLoaded() async throws {
        let task = TaskItemDTO(id: UUID(), title: "Loaded task")
        var state = AppFeature.State()
        state.tasks.tasks = [.from(task)]
        state.tasks.hasLoadedData = true
        let store = deepLinkStore(state, stored: [task])

        await store.send(.appURLReceived(try taskURL(task.id))) {
            $0.selectedTab = .plan
        }
        await store.receive(.tasks(.taskTapped(task.id)))

        #expect(store.state.pendingDeepLinkTaskID == nil)
        #expect(store.state.tasks.detail?.taskID == task.id)
    }

    @Test func taskDeepLinkReloadsForATaskCreatedOutsideTheApp() async throws {
        let task = TaskItemDTO(id: UUID(), title: "Created by Siri")
        var state = AppFeature.State()
        state.tasks.hasLoadedData = true
        let store = deepLinkStore(state, stored: [task])

        await store.send(.appURLReceived(try taskURL(task.id)))
        await store.receive(.tasks(.taskTapped(task.id)))

        #expect(store.state.tasks.detail?.taskID == task.id)
    }

    @Test func onboardingCompletedSetsFlag() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.onboardingCompleted) {
            $0.hasCompletedOnboarding = true
        }
    }

    @Test func startFocusOnTaskSwitchesTabAndLinksTask() async {
        var initialState = AppFeature.State()
        let taskID = UUID()
        initialState.tasks.tasks = [
            TaskListFeature.TaskItemState(
                id: taskID,
                title: "Code the feature",
                isCompleted: false,
                priority: .high,
                energyLevel: .deep,
                estimatedPomodoros: 3,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                isRecurringTemplate: false,
                scheduledForToday: false,
                sortOrder: 0,
                createdAt: .now
            )
        ]

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.currentState = { nil }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.soundscapeClient.play = { _, _ in }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.tasks(.startFocusOnTask(taskID))) {
            $0.selectedTab = .focus
        }

        await store.receive(.focus(.linkTask(taskID, "Code the feature", "brain.head.profile"))) {
            $0.focus.linkedTaskID = taskID
            $0.focus.linkedTaskTitle = "Code the feature"
            $0.focus.linkedTaskIcon = "brain.head.profile"
        }
    }

    @Test func sessionPersistedRefreshesPlanPomodoroProgress() async {
        var initialState = AppFeature.State()
        let taskID = UUID()
        initialState.tasks.tasks = [
            TaskListFeature.TaskItemState(
                id: taskID,
                title: "Code the feature",
                isCompleted: false,
                priority: .high,
                energyLevel: .deep,
                estimatedPomodoros: 5,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                isRecurringTemplate: false,
                scheduledForToday: true,
                sortOrder: 0,
                createdAt: .now
            )
        ]

        let refreshedTask = TaskItemDTO(
            id: taskID,
            title: "Code the feature",
            isCompleted: false,
            priority: .high,
            energyLevel: .deep,
            estimatedPomodoros: 5,
            completedPomodoros: 1,
            scheduledForToday: true
        )

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchTasks = { [refreshedTask] }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.persistenceClient.fetchSessionCount = { _ in 0 }
            $0.persistenceClient.fetchEarlyBirdSessionCount = { _ in 0 }
            $0.persistenceClient.fetchCompletedPomodoroCount = { _ in 0 }
            $0.persistenceClient.fetchCompletedFlowtimeCount = { _ in 0 }
            $0.watchConnectivityClient.sendTasks = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.focus(.delegate(.sessionPersisted)))

        await store.receive(.tasks(.tasksLoaded([.from(refreshedTask)]))) {
            $0.tasks.tasks[id: taskID]?.completedPomodoros = 1
            $0.focus.availableTasks[id: taskID]?.completedPomodoros = 1
        }
    }

    @Test func completedPomodoroWorkPhaseIncrementsLinkedTaskProgress() async {
        var initialState = AppFeature.State()
        let taskID = UUID()
        initialState.focus.linkedTaskID = taskID
        initialState.focus.linkedTaskTitle = "Code the feature"
        initialState.focus.activeMode = .pomodoro
        initialState.focus.isRunning = true
        initialState.focus.elapsedSeconds = 25 * 60  // completed work phase
        initialState.tasks.tasks = [
            TaskListFeature.TaskItemState(
                id: taskID,
                title: "Code the feature",
                isCompleted: false,
                priority: .high,
                energyLevel: .deep,
                estimatedPomodoros: 5,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                isRecurringTemplate: false,
                scheduledForToday: true,
                sortOrder: 0,
                createdAt: .now
            )
        ]

        let savedSessions = LockIsolated<[FocusSessionResult]>([])
        let refreshedTask = TaskItemDTO(
            id: taskID,
            title: "Code the feature",
            isCompleted: false,
            priority: .high,
            energyLevel: .deep,
            estimatedPomodoros: 5,
            completedPomodoros: 1,
            scheduledForToday: true
        )

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.saveSession = { result in savedSessions.withValue { $0.append(result) } }
            $0.persistenceClient.fetchTasks = { [refreshedTask] }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.persistenceClient.fetchSessionCount = { _ in 0 }
            $0.persistenceClient.fetchEarlyBirdSessionCount = { _ in 0 }
            $0.persistenceClient.fetchCompletedPomodoroCount = { _ in 0 }
            $0.persistenceClient.fetchCompletedFlowtimeCount = { _ in 0 }
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.watchConnectivityClient.sendTasks = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.focus(.phaseCompleted(.work(number: 1, total: 5))))

        await store.receive(.focus(.delegate(.sessionPersisted)))
        await store.receive(.tasks(.tasksLoaded([.from(refreshedTask)]))) {
            $0.tasks.tasks[id: taskID]?.completedPomodoros = 1
            $0.focus.availableTasks[id: taskID]?.completedPomodoros = 1
        }

        #expect(savedSessions.value.count == 1)
        #expect(savedSessions.value.first?.mode == .pomodoro)
        #expect(savedSessions.value.first?.wasCompleted == true)
        #expect(savedSessions.value.first?.linkedTaskID == taskID)
    }

    @Test func appLaunchSetsOnboardingFlagIfPreviouslyCompleted() async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }
        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()

        var prefs = UserPreferencesDTO()
        prefs.hasCompletedOnboarding = true
        let completedPrefs = prefs

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { completedPrefs }
            $0.signInWithAppleClient.observeCredentialRevocation = { AsyncStream { $0.finish() } }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchCachedUser = { nil }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.persistenceClient.generateRecurringTasks = { }
            $0.persistenceClient.fetchTasks = { [] }
            $0.subscriptionClient.checkEntitlement = { .free }
            $0.subscriptionClient.listenForTransactionUpdates = { AsyncStream { $0.finish() } }
            $0.notificationClient.requestAuthorization = { false }
            $0.notificationClient.observeActions = { .finished }
            $0.watchConnectivityClient.isSupported = { false }
            $0.watchConnectivityClient.sendTasks = { _ in }
            $0.signInWithAppleClient.checkCredentialState = { _ in false }
            $0.keychainClient.hasTokens = { false }
            $0.spotlightClient.indexTasks = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
        }

        store.exhaustivity = .off

        await store.send(.appLaunched)

        await store.receive(.onboardingCompleted) {
            $0.hasCompletedOnboarding = true
        }
    }

    @Test func appLaunchDoesNotSetOnboardingFlagForNewUser() async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }
        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchCachedUser = { nil }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.persistenceClient.generateRecurringTasks = { }
            $0.persistenceClient.fetchTasks = { [] }
            $0.subscriptionClient.checkEntitlement = { .free }
            $0.signInWithAppleClient.observeCredentialRevocation = { AsyncStream { $0.finish() } }
            $0.subscriptionClient.listenForTransactionUpdates = { AsyncStream { $0.finish() } }
            $0.notificationClient.requestAuthorization = { false }
            $0.notificationClient.observeActions = { .finished }
            $0.watchConnectivityClient.isSupported = { false }
            $0.watchConnectivityClient.sendTasks = { _ in }
            $0.signInWithAppleClient.checkCredentialState = { _ in false }
            $0.keychainClient.hasTokens = { false }
            $0.spotlightClient.indexTasks = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
        }

        store.exhaustivity = .off

        await store.send(.appLaunched)
        #expect(store.state.hasCompletedOnboarding == false)
    }

    /// Launch must hydrate persisted durations into the focus config, or the
    /// Focus stage opens with the compiled defaults (25 min) until Settings
    /// is opened — the launch-sync bug.
    @Test func appLaunchHydratesSavedDurationsIntoFocusConfig() async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }
        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()

        var prefs = UserPreferencesDTO()
        prefs.hasCompletedOnboarding = true
        prefs.pomodoroDuration = 50 * 60
        prefs.shortBreakDuration = 8 * 60
        prefs.longBreakDuration = 20 * 60
        prefs.defaultBlockDuration = 90 * 60
        prefs.pomodorosPerCycle = 3
        let savedPrefs = prefs

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { savedPrefs }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchCachedUser = { nil }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.persistenceClient.generateRecurringTasks = { }
            $0.persistenceClient.fetchTasks = { [] }
            $0.subscriptionClient.checkEntitlement = { .free }
            $0.signInWithAppleClient.observeCredentialRevocation = { AsyncStream { $0.finish() } }
            $0.subscriptionClient.listenForTransactionUpdates = { AsyncStream { $0.finish() } }
            $0.notificationClient.requestAuthorization = { false }
            $0.notificationClient.observeActions = { .finished }
            $0.watchConnectivityClient.isSupported = { false }
            $0.watchConnectivityClient.sendTasks = { _ in }
            $0.signInWithAppleClient.checkCredentialState = { _ in false }
            $0.keychainClient.hasTokens = { false }
            $0.spotlightClient.indexTasks = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.healthClient.isAuthorized = { false }
        }

        store.exhaustivity = .off

        await store.send(.appLaunched)

        await store.receive(.settings(.preferencesLoaded(
            SettingsFeature.SettingsSnapshot(from: savedPrefs)
        )))
        // The hydration cascade lands in the focus scope as a config update.
        await store.receive(.focus(.configUpdated(
            SettingsFeature.SettingsSnapshot(from: savedPrefs).focusConfig
        )))

        #expect(store.state.settings.pomodoroDurationMinutes == 50)
        #expect(store.state.focus.config.pomodoroDuration == 50 * 60)
        #expect(store.state.focus.config.shortBreakDuration == 8 * 60)
        #expect(store.state.focus.config.longBreakDuration == 20 * 60)
        #expect(store.state.focus.config.pomodorosPerCycle == 3)
        // Time Block's start duration must follow the saved block length,
        // not the compiled 60-minute default.
        #expect(store.state.focus.customDurationMinutes == 90)
        #expect(store.state.focus.config.defaultBlockDuration == 90 * 60)
        // The idle stage shows the saved focus time immediately.
        #expect(store.state.focus.displayTime == "50:00")
    }

    @Test func appleSignInSeedsProfileFromIdentityWhenBackendUserIsUnavailable() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchCachedUser = { nil }
            $0.persistenceClient.saveCachedUser = { _ in }
            $0.subscriptionClient.logIn = { _ in .free }
            $0.keychainClient.hasTokens = { false }
        }

        store.exhaustivity = .off

        await store.send(
            .signInWithAppleSucceeded(
                AppleUserInfo(
                    userID: "apple-user-123",
                    displayName: "Tiago",
                    email: "tiago@example.com"
                )
            )
        ) {
            $0.appleUserID = "apple-user-123"
            $0.displayName = "Tiago"
            $0.userEmail = "tiago@example.com"
        }

        await store.send(.showProfile) {
            $0.profile = ProfileFeature.State(
                user: CachedUserDTO(
                    id: "apple-user-123",
                    email: "tiago@example.com",
                    name: "Tiago",
                    subscriptionTier: "free",
                    // Never inferred from restored strings (#199): no cached
                    // user exists here, so the flag stays false even for Apple
                    // sign-in (the gate keys off appleUserID instead).
                    emailVerified: false,
                    appleId: "apple-user-123"
                )
            )
        }
    }

    @Test func showProfileMergesRestoredAppleIdentityWithCachedProfileFields() async {
        var initialState = AppFeature.State()
        initialState.appleUserID = "apple-user-123"
        initialState.displayName = "Tiago"
        initialState.userEmail = "tiago@example.com"

        let cachedUser = CachedUserDTO(
            id: "apple-user-123",
            email: "",
            name: "",
            imageUrl: nil,
            subscriptionTier: "free",
            emailVerified: false,
            appleId: "apple-user-123",
            createdAt: "",
            updatedAt: ""
        )

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
        }
        store.exhaustivity = .off

        await store.send(.cachedUserLoaded(cachedUser)) {
            $0.cachedUser = cachedUser
        }

        #expect(store.state.displayName == "Tiago")
        #expect(store.state.userEmail == "tiago@example.com")

        await store.send(.showProfile) {
            $0.profile = ProfileFeature.State(
                user: CachedUserDTO(
                    id: "apple-user-123",
                    email: "tiago@example.com",
                    name: "Tiago",
                    imageUrl: nil,
                    subscriptionTier: "free",
                    emailVerified: false,
                    appleId: "apple-user-123",
                    createdAt: "",
                    updatedAt: ""
                )
            )
        }
    }

    // MARK: - Watch Command Bridge (Watch → iOS)

    @Test func watchCommandPauseSessionDispatchesPauseTapped() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
        }

        store.exhaustivity = .off

        await store.send(.watchCommandReceived(.pauseSession))
        await store.receive(.focus(.pauseTapped))
    }

    @Test func watchCommandResumeSessionDispatchesResumeTapped() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
        }

        store.exhaustivity = .off

        await store.send(.watchCommandReceived(.resumeSession))
        await store.receive(.focus(.resumeTapped))
    }

    @Test func watchCommandStopSessionDispatchesStopTapped() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.persistenceClient.fetchSessionCount = { _ in 0 }
            $0.persistenceClient.fetchEarlyBirdSessionCount = { _ in 0 }
            $0.persistenceClient.fetchCompletedPomodoroCount = { _ in 0 }
            $0.persistenceClient.fetchCompletedFlowtimeCount = { _ in 0 }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
            $0.watchConnectivityClient.sendStats = { _, _, _ in }
            $0.focusClient.stop = { _ in }
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = { }
        }

        store.exhaustivity = .off

        await store.send(.watchCommandReceived(.stopSession))
        await store.receive(.focus(.stopTapped))
    }

    @Test func watchCommandStartSessionDispatchesModeSelectedAndStartTapped() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.watchCommandReceived(.startSession(mode: "pomodoro")))
        await store.receive(.focus(.modeSelected(.pomodoro)))
        await store.receive(.focus(.startTapped()))
    }

    @Test func watchCommandStartSessionWithUnknownModeUsesCurrentMode() async {
        var initialState = AppFeature.State()
        initialState.focus.selectedMode = .flowtime

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.watchCommandReceived(.startSession(mode: "unknown_mode")))
        // Unknown mode keeps the phone's current selection — no modeSelected side effect.
        await store.receive(.focus(.startTapped()))
    }

    // MARK: - Widget Command Reconciliation

    @Test func consumeExternalCommandsClearsGhostSessionAfterProcessKill() async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }

        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()

        let issuedAt = Date(timeIntervalSince1970: 1_800_300_000)
        AppGroupDefaults.isSessionActive = true
        AppGroupDefaults.activeModeName = "pomodoro"
        AppGroupDefaults.activeSessionTimerStart = issuedAt
        AppGroupDefaults.activeSessionTimerEnd = issuedAt.addingTimeInterval(25 * 60)
        AppGroupDefaults.activeSessionElapsed = 120
        AppGroupDefaults.externalStartRequested = false

        let liveActivityEnded = LockIsolated(false)
        let notificationsCleared = LockIsolated(false)

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.liveActivityClient.end = { _ in liveActivityEnded.withValue { $0 = true } }
            $0.notificationClient.clearActiveSession = { notificationsCleared.withValue { $0 = true } }
            $0.notificationClient.cancelPhaseEnd = {}
        }

        store.exhaustivity = .off

        await store.send(.consumeExternalCommands)

        #expect(AppGroupDefaults.isSessionActive == false)
        #expect(AppGroupDefaults.activeModeName == nil)
        #expect(AppGroupDefaults.activeSessionTimerStart == nil)
        #expect(liveActivityEnded.value == true)
        #expect(notificationsCleared.value == true)
        #expect(store.state.focus.isRunning == false)
    }

    @Test func consumeExternalCommandsAppliesWidgetTaskCompletion() async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }

        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()
        AppGroupDefaults.widgetSelectedMode = nil

        let taskID = UUID()
        AppGroupDefaults.externalCompleteTaskRequested = true
        AppGroupDefaults.externalCompleteTaskID = taskID.uuidString
        AppGroupDefaults.externalCommandID = UUID().uuidString
        AppGroupDefaults.externalCommandIssuedAt = Date.now

        let savedTask = LockIsolated<TaskItemDTO?>(nil)
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.date = .constant(Date(timeIntervalSince1970: 1_000))
            $0.persistenceClient.fetchTask = { _ in
                TaskItemDTO(id: taskID, title: "Widget task")
            }
            $0.persistenceClient.saveTask = { dto in
                savedTask.setValue(dto)
            }
        }
        store.exhaustivity = .off

        await store.send(.consumeExternalCommands)
        await store.receive(.tasks(.setTaskCompleted(taskID, true)))

        #expect(savedTask.value?.id == taskID)
        #expect(savedTask.value?.isCompleted == true)
        #expect(AppGroupDefaults.externalCompleteTaskRequested == false)
        #expect(AppGroupDefaults.externalCompleteTaskID == nil)
    }

    /// A plan that lapsed while the app was closed leaves a Pepinillo+ mode in
    /// the widget: opening the app must not greet the user with the paywall.
    @Test(arguments: [false, true])
    func widgetModeSyncNeverOpensPaywall(isPro: Bool) async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }

        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()
        AppGroupDefaults.widgetSelectedMode = FocusMode.flowtime.rawValue

        var initialState = AppFeature.State()
        initialState.focus.isProUser = isPro
        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.date = .constant(Date(timeIntervalSince1970: 1_000))
        }
        store.exhaustivity = .off

        await store.send(.consumeExternalCommands)
        await store.finish()
        await store.skipReceivedActions(strict: false)

        #expect(store.state.focus.showPaywall == false)
        #expect(store.state.focus.selectedMode == (isPro ? .flowtime : .pomodoro))
        // Kept for when they subscribe again.
        #expect(AppGroupDefaults.widgetSelectedMode == FocusMode.flowtime.rawValue)
    }

    @Test func consumeExternalCommandsRoutesCapturedShareTask() async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }

        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()
        AppGroupDefaults.widgetSelectedMode = nil

        AppGroupDefaults.queueExternalCapturedTask("Call the dentist")

        let testID = UUID(7)
        let testDate = Date(timeIntervalSince1970: 1_000_000)
        var initialState = AppFeature.State()
        initialState.tasks.hasLoadedData = true

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }
        store.exhaustivity = .off

        await store.send(.consumeExternalCommands)
        await store.receive(.tabSelected(.plan))
        await store.receive(.tasks(.capturedTaskReady))
        await store.receive(.tasks(.addTaskTapped))

        // Drained from the app group and created through the quick-add pipeline.
        #expect(AppGroupDefaults.takeExternalCapturedTaskTitle() == nil)
        #expect(store.state.tasks.pendingCapturedTaskTitle == nil)
        #expect(store.state.selectedTab == .plan)
        #expect(store.state.tasks.tasks.map(\.title) == ["Call the dentist"])
    }

    @Test func appBecameActiveConsumesWidgetStartedSessionWithAnchors() async throws {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }

        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()
        AppGroupDefaults.pomodoroDuration = 25 * 60
        let issuedAt = Date(timeIntervalSince1970: 1_800_000_000)
        AppGroupDefaults.startWidgetSession(modeID: "pomodoro", issuedAt: issuedAt)
        let timerStart = try #require(AppGroupDefaults.activeSessionTimerStart)
        let timerEnd = try #require(AppGroupDefaults.activeSessionTimerEnd)

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.appBecameActive)
        await store.receive(.consumeExternalCommands)
        await store.receive(.focus(.modeSelected(.pomodoro)))
        await store.receive(.focus(.startTapped(timerStart: timerStart, timerEnd: timerEnd)))

        #expect(AppGroupDefaults.externalStartRequested == false)
        #expect(AppGroupDefaults.externalCommandID == nil)
    }

    @Test func widgetStartedTaskSessionWaitsForTasksBeforeStartingFocus() async throws {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }

        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()
        AppGroupDefaults.pomodoroDuration = 25 * 60
        let taskID = UUID()
        let issuedAt = Date(timeIntervalSince1970: 1_800_000_100)
        AppGroupDefaults.startWidgetSession(
            modeID: "pomodoro",
            taskID: taskID.uuidString,
            taskTitle: "Review widget polish",
            issuedAt: issuedAt
        )
        let timerStart = try #require(AppGroupDefaults.activeSessionTimerStart)
        let timerEnd = try #require(AppGroupDefaults.activeSessionTimerEnd)

        let task = TaskListFeature.TaskItemState(
            id: taskID,
            title: "Review widget polish",
            isCompleted: false,
            priority: .medium,
            energyLevel: .deep,
            estimatedPomodoros: 2,
            completedPomodoros: 0,
            subtaskProgress: .init(completed: 0, total: 0),
            isRecurringTemplate: false,
            scheduledForToday: true,
            sortOrder: 0,
            createdAt: .now
        )
        let taskDTO = TaskItemDTO(
            id: taskID,
            title: task.title,
            isCompleted: task.isCompleted,
            priority: task.priority,
            energyLevel: task.energyLevel,
            estimatedPomodoros: task.estimatedPomodoros,
            completedPomodoros: task.completedPomodoros,
            sortOrder: task.sortOrder,
            scheduledForToday: task.scheduledForToday,
            createdAt: task.createdAt
        )

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.fetchTasks = { [taskDTO] }
            $0.persistenceClient.generateRecurringTasks = { }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
            $0.watchConnectivityClient.sendTasks = { _ in }
            $0.spotlightClient.indexTasks = { _ in }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.notificationClient.requestAuthorization = { false }
        }

        store.exhaustivity = .off

        await store.send(.consumeExternalCommands) {
            $0.pendingExternalStartModeID = "pomodoro"
            $0.pendingExternalStartTaskID = taskID.uuidString
            $0.pendingExternalStartTimerStart = timerStart
            $0.pendingExternalStartTimerEnd = timerEnd
        }
        await store.receive(.tasks(.onAppear)) {
            $0.tasks.isLoading = true
        }

        await store.receive(.tasks(.tasksLoaded([task]))) {
            $0.tasks.tasks = [task]
            $0.tasks.isLoading = false
            $0.focus.availableTasks = [task]
            $0.pendingExternalStartModeID = nil
            $0.pendingExternalStartTaskID = nil
            $0.pendingExternalStartTimerStart = nil
            $0.pendingExternalStartTimerEnd = nil
        }
        await store.receive(.focus(.linkTask(taskID, "Review widget polish", "brain.head.profile")))
        await store.receive(.focus(.modeSelected(.pomodoro)))
        await store.receive(.focus(.startTapped(timerStart: timerStart, timerEnd: timerEnd)))
    }

    // MARK: - Celebration Milestones

    @Test func celebrationTriggeredStoresMilestone() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            // Issue #986: sin este mock, efectos escapados de tests de
            // suscripción hermanos consultan hasTokens fuera de scope durante
            // este test (el suite dejó de correr en CI por el hueco de filtros).
            $0.keychainClient.hasTokens = { true }
        }

        await store.send(.celebrationTriggered(.streakDay(7))) {
            $0.pendingCelebration = .streakDay(7)
        }
    }

    @Test func celebrationDismissedClearsMilestone() async {
        var initialState = AppFeature.State()
        initialState.pendingCelebration = .streakDay(7)

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
        }

        await store.send(.celebrationDismissed) {
            $0.pendingCelebration = nil
        }
    }

    @Test func celebrationMilestoneCheckMatchesExpectedStreakValues() {
        let expectedMilestones = [3, 7, 14, 30, 60, 100]
        for day in expectedMilestones {
            #expect(CelebrationMilestone.checkStreak(day) != nil, "Expected milestone at \(day) days")
        }
        for day in [1, 2, 4, 5, 6, 8, 15, 25, 50] {
            #expect(CelebrationMilestone.checkStreak(day) == nil, "Expected no milestone at \(day) days")
        }
    }

    // MARK: - Subscription State

    // MARK: - UserCapabilities propagation to App Group

    @Test func subscriptionStateLoadedWritesCapabilitiesToAppGroup() async {
        let saved = AppGroupDefaultsSnapshot.capture()
        defer { saved.restore() }
        AppGroupDefaults.userCapabilities = nil

        // Neutralise the sticky -proMode flag that DemoDataSeeder reads from UserDefaults.standard;
        // if left set from a previous demo run the #if DEBUG guard in subscriptionStateLoaded
        // overrides whatever SubscriptionState the test sends, making assertions flaky.
        let proModeKey = "pepinillo.debug.simulatePro"
        let savedProMode = UserDefaults.standard.object(forKey: proModeKey)
        defer {
            if let v = savedProMode { UserDefaults.standard.set(v, forKey: proModeKey) }
            else { UserDefaults.standard.removeObject(forKey: proModeKey) }
        }
        UserDefaults.standard.set(false, forKey: proModeKey)

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
        }
        store.exhaustivity = .off

        await store.send(.subscriptionStateLoaded(.everywherePlus)) {
            $0.subscriptionState = .everywherePlus
            $0.focus.isProUser = true
            $0.settings.isProUser = true
            $0.analytics.isProUser = true
            $0.tasks.isProUser = true
        }

        // After subscriptionStateLoaded, userCapabilities should be written to App Group
        let caps = AppGroupDefaults.userCapabilities
        #expect(caps?.backendSync == true)
        #expect(caps?.hasAnyPremium == true)
        #expect(AppGroupDefaults.subscriptionTierIdentifier == "everywhere_plus")
    }

    @Test func subscriptionUpdatedWritesCapabilitiesToAppGroup() async {
        let saved = AppGroupDefaultsSnapshot.capture()
        defer { saved.restore() }
        AppGroupDefaults.userCapabilities = nil

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
        }
        store.exhaustivity = .off

        await store.send(.subscriptionUpdated(.pepinilloPlus)) {
            $0.subscriptionState = .pepinilloPlus
            $0.focus.isProUser = true
            $0.settings.isProUser = true
            $0.analytics.isProUser = true
            $0.tasks.isProUser = true
        }

        let caps = AppGroupDefaults.userCapabilities
        #expect(caps?.backendSync == false)
        #expect(caps?.localPremium == true)
        #expect(caps?.hasAnyPremium == true)
        #expect(AppGroupDefaults.subscriptionTierIdentifier == "pepinillo_plus")
    }

    @Test func subscriptionUpdatedFreeWritesFreeCapabilities() async {
        let saved = AppGroupDefaultsSnapshot.capture()
        defer { saved.restore() }
        AppGroupDefaults.userCapabilities = .everywherePlus

        // Same sticky-flag guard as subscriptionStateLoadedWritesCapabilitiesToAppGroup above.
        let proModeKey = "pepinillo.debug.simulatePro"
        let savedProMode = UserDefaults.standard.object(forKey: proModeKey)
        defer {
            if let v = savedProMode { UserDefaults.standard.set(v, forKey: proModeKey) }
            else { UserDefaults.standard.removeObject(forKey: proModeKey) }
        }
        UserDefaults.standard.set(false, forKey: proModeKey)

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
        }
        store.exhaustivity = .off

        await store.send(.subscriptionUpdated(.free)) {
            $0.subscriptionState = .free
            $0.focus.isProUser = false
            $0.settings.isProUser = false
            $0.analytics.isProUser = false
            $0.tasks.isProUser = false
        }

        let caps = AppGroupDefaults.userCapabilities
        #expect(caps?.backendSync == false)
        #expect(caps?.hasAnyPremium == false)
        #expect(AppGroupDefaults.subscriptionTierIdentifier == "free")
    }

    @Test func subscriptionStateLoadedUpdatesProStatus() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
        }
        store.exhaustivity = .off

        await store.send(.subscriptionStateLoaded(.pro)) {
            $0.subscriptionState = .pro
            $0.focus.isProUser = true
            $0.settings.isProUser = true
            $0.analytics.isProUser = true
            $0.tasks.isProUser = true
        }
    }

    @Test func subscriptionUpdatedHidesPaywallWhenPro() async {
        var initialState = AppFeature.State()
        initialState.focus.showPaywall = true

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
        }
        store.exhaustivity = .off

        await store.send(.subscriptionUpdated(.pro)) {
            $0.subscriptionState = .pro
            $0.focus.isProUser = true
            $0.settings.isProUser = true
            $0.analytics.isProUser = true
            $0.tasks.isProUser = true
            $0.focus.showPaywall = false
        }
    }

    @Test func analyticsPaywallRequestedShowsPaywall() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.syncModeClient.reconcile = { _ in }
            // #1042: opening the paywall sends `.paywall(.appeared)`, whose
            // effect resolves guest status through the keychain.
            $0.keychainClient.hasTokens = { false }
        }
        store.exhaustivity = .off

        await store.send(.analytics(.paywallRequested(.reviews))) {
            $0.paywall.reason = .reviews
            $0.focus.showPaywall = true
        }
    }

    @Test("A task-limit paywall says so, and a later upgrade tap resets it (#1133)")
    func paywallReasonFollowsTheTrigger() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
        }
        store.exhaustivity = .off

        await store.send(.tasks(.delegate(.showTaskLimitPaywall))) {
            $0.paywall.reason = .taskLimit
            $0.focus.showPaywall = true
        }
        await store.send(.upgradeTapped) {
            $0.paywall.reason = .general
        }
    }

    @Test("Choosing a locked focus mode opens the paywall about modes (#1133)")
    func lockedModePaywallReason() async {
        var initialState = AppFeature.State()
        initialState.focus.isProUser = false
        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
        }
        store.exhaustivity = .off

        await store.send(.focus(.modeSelected(.flowtime))) {
            $0.focus.showPaywall = true
            $0.paywall.reason = .focusMode
        }
    }

    @Test func settingsThemeChangeForFreeUserShowsPaywall() async {
        var initialState = AppFeature.State()
        initialState.settings.isProUser = false
        initialState.settings.themeName = "default"

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            // #887: shared-defaults pollution from earlier tests can steer the
            // launch soft-sync into the capabilities-changed path, whose
            // reconcile call would trap on the unimplemented test value.
            $0.syncModeClient.reconcile = { _ in }
            // #1042: opening the paywall sends `.paywall(.appeared)`, whose
            // effect resolves guest status through the keychain.
            $0.keychainClient.hasTokens = { false }
        }
        store.exhaustivity = .off

        await store.send(.settings(.themeChanged("ocean")))
        await store.receive(.settings(.upgradeTapped)) {
            $0.focus.showPaywall = true
        }
        // Settings emits upgradeTapped; AppFeature translates to focus.showPaywall = true
        #expect(store.state.focus.showPaywall == true)
        #expect(store.state.settings.themeName == "default")
    }

    @Test("Disabling daily reminder cancels only daily-reminder (#225)")
    func disablingDailyReminderCancelsOnlyDailyReminder() async {
        var initialState = AppFeature.State()
        initialState.settings.dailyReminderEnabled = true

        final class NotificationSpy: @unchecked Sendable {
            var cancelDailyReminderCalled = false
            var cancelAllCalled = false
        }
        let spy = NotificationSpy()

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.notificationClient.cancelDailyReminder = {
                spy.cancelDailyReminderCalled = true
            }
            $0.notificationClient.cancelAll = {
                spy.cancelAllCalled = true
            }
        }
        store.exhaustivity = .off

        await store.send(.settings(.dailyReminderToggled)) {
            $0.settings.dailyReminderEnabled = false
        }

        #expect(spy.cancelDailyReminderCalled == true)
        #expect(spy.cancelAllCalled == false)
    }

    // MARK: - #1128: a free user never leaves onboarding on a Pro-only mode

    @Test("Finishing onboarding with a Pro mode as a free user falls back to Pomodoro (#1128)")
    func onboardingProModeFallsBackToPomodoroForFreeUser() async {
        let savedMode = LockIsolated<String?>(nil)
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { prefs in savedMode.setValue(prefs.defaultMode) }
        }
        store.exhaustivity = .off

        await store.send(.onboardingFinished(OnboardingResult(mode: .flowtime), enableReminder: false))
        await store.finish()

        #expect(store.state.focus.selectedMode == .pomodoro)
        #expect(store.state.settings.defaultMode == .pomodoro)
        #expect(savedMode.value == FocusMode.pomodoro.rawValue)
    }

    @Test("A Pro user keeps the Pro mode chosen in onboarding (#1128)")
    func onboardingProModeKeptForProUser() async {
        var initialState = AppFeature.State()
        initialState.focus.isProUser = true
        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
        }
        store.exhaustivity = .off

        await store.send(.onboardingFinished(OnboardingResult(mode: .flowtime), enableReminder: false))
        await store.finish()

        #expect(store.state.focus.selectedMode == .flowtime)
    }

    // MARK: - #1119: daily reminder offered at the end of onboarding

    @Test("Accepting the onboarding reminder with permission enables and schedules it (#1119)")
    func onboardingReminderAcceptedEnablesAndSchedules() async {
        let scheduled = LockIsolated<[DailyReminderOccurrence]>([])
        var initialState = AppFeature.State()
        initialState.tasks.hasLoadedData = true

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.notificationClient.authorizationStatus = { .authorized }
            $0.notificationClient.scheduleDailyReminders = { occurrences in
                scheduled.setValue(occurrences)
            }
        }
        store.exhaustivity = .off

        await store.send(.onboardingDailyReminderAccepted(OnboardingResult()))
        await store.receive(\.onboardingDailyReminderAuthorized)
        await store.receive(\.settings.dailyReminderToggled) {
            $0.settings.dailyReminderEnabled = true
        }
        await store.finish()

        #expect(scheduled.value.count >= DailyReminderPlanner.horizonDays - 1)
        let fireTime = scheduled.value.first.map {
            Calendar.current.dateComponents([.hour, .minute], from: $0.fireDate)
        }
        #expect(fireTime?.hour == initialState.settings.dailyReminderHour)
        #expect(fireTime?.minute == initialState.settings.dailyReminderMinute)
    }

    @Test("Declining permission for the onboarding reminder leaves it off, without an alert (#1119)")
    func onboardingReminderDeniedLeavesItOff() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.notificationClient.authorizationStatus = { .denied }
            $0.notificationClient.scheduleDailyReminders = { _ in
                Issue.record("Reminder must not be scheduled without permission")
            }
        }
        store.exhaustivity = .off

        await store.send(.onboardingDailyReminderAccepted(OnboardingResult()))
        await store.receive(\.onboardingFinished)
        await store.finish()

        #expect(store.state.hasCompletedOnboarding)
        #expect(store.state.settings.dailyReminderEnabled == false)
        #expect(store.state.settings.showNotificationDeniedAlert == false)
    }

    // MARK: - Daily reminder offer after the first session

    private func celebrationStore(
        reminderEnabled: Bool = false,
        status: @escaping @Sendable () -> UNAuthorizationStatus,
        request: @escaping @Sendable () async -> Bool = { false },
        scheduled: LockIsolated<Int> = LockIsolated(0)
    ) -> TestStoreOf<AppFeature> {
        var state = AppFeature.State()
        state.tasks.hasLoadedData = true
        state.settings.dailyReminderEnabled = reminderEnabled
        let store = TestStore(initialState: state) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.notificationClient.authorizationStatus = { status() }
            $0.notificationClient.requestAuthorization = { await request() }
            $0.notificationClient.scheduleDailyReminders = { scheduled.setValue($0.count) }
        }
        store.exhaustivity = .off
        return store
    }

    @Test("The first session offers the daily reminder, and accepting schedules it")
    func firstSessionOffersReminder() async {
        let scheduled = LockIsolated(0)
        let store = celebrationStore(status: { .authorized }, scheduled: scheduled)

        await store.send(.celebrationTriggered(.firstSession))
        await store.receive(\.celebrationReminderOffered)
        #expect(store.state.celebrationOffersReminder)

        await store.send(.celebrationReminderAccepted)
        await store.receive(\.settings.dailyReminderToggled)
        await store.finish()

        #expect(store.state.pendingCelebration == nil)
        #expect(store.state.settings.dailyReminderEnabled)
        #expect(scheduled.value > 0)
    }

    @Test("No reminder offer when it is already on, blocked, or for another milestone")
    func reminderNotOffered() async {
        let cases: [(Bool, UNAuthorizationStatus, CelebrationMilestone)] = [
            (true, .authorized, .firstSession),
            (false, .denied, .firstSession),
            (false, .authorized, .streakDay(7)),
        ]
        for (enabled, status, milestone) in cases {
            let store = celebrationStore(reminderEnabled: enabled, status: { status })
            await store.send(.celebrationTriggered(milestone))
            await store.finish()
            #expect(store.state.pendingCelebration == milestone)
            #expect(!store.state.celebrationOffersReminder)
        }
    }

    @Test("Declining the system prompt leaves the reminder off, without an alert")
    func reminderOfferPermissionDeclined() async {
        let status = LockIsolated(UNAuthorizationStatus.notDetermined)
        let store = celebrationStore(
            status: { status.value },
            request: { status.setValue(.denied); return false }
        )
        await store.send(.celebrationTriggered(.firstSession))
        await store.receive(\.celebrationReminderOffered)
        await store.send(.celebrationReminderAccepted)
        await store.finish()

        #expect(store.state.pendingCelebration == nil)
        #expect(!store.state.settings.dailyReminderEnabled)
        #expect(!store.state.settings.showNotificationDeniedAlert)
    }

    // MARK: - #1138: shared onboarding script

    @Test("The onboarding task lands in Today, saved and linked to Focus (#1138)")
    func onboardingFirstTaskIsCreatedAndLinked() async {
        let saved = LockIsolated<[TaskItemDTO]>([])
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.uuid = .incrementing
            $0.date = .constant(Date())
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.saveTask = { task in saved.withValue { $0.append(task) } }
        }
        store.exhaustivity = .off

        await store.send(.onboardingFinished(
            OnboardingResult(mode: .stopwatch, firstTaskTitle: "  Call the bank "),
            enableReminder: false
        ))
        await store.receive(\.focus.linkTask)
        await store.finish()

        let task = store.state.tasks.tasks.first
        #expect(store.state.tasks.tasks.count == 1)
        #expect(task?.title == "Call the bank")
        #expect(task?.scheduledForToday == true)
        #expect(saved.value.map(\.title) == ["Call the bank"])
        #expect(store.state.focus.linkedTaskID == task?.id)
        #expect(store.state.focus.linkedTaskTitle == "Call the bank")
        #expect(store.state.focus.selectedMode == .stopwatch)
        #expect(store.state.selectedTab == .focus)
    }

    @Test("Skipping the task step creates nothing (#1138)")
    func onboardingWithoutTaskCreatesNothing() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.saveTask = { _ in Issue.record("No task was typed") }
        }
        store.exhaustivity = .off

        await store.send(.onboardingFinished(OnboardingResult(firstTaskTitle: "   "), enableReminder: false))
        await store.finish()

        #expect(store.state.hasCompletedOnboarding)
        #expect(store.state.tasks.tasks.isEmpty)
        #expect(store.state.focus.linkedTaskID == nil)
    }

    @Test("Onboarding stays on screen until the permission alert is answered (#1138)")
    func onboardingWaitsForPermissionAnswer() async {
        let status = LockIsolated(UNAuthorizationStatus.notDetermined)
        let (answers, answer) = AsyncStream<Bool>.makeStream()
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.notificationClient.authorizationStatus = { status.value }
            $0.notificationClient.requestAuthorization = {
                for await granted in answers { return granted }
                return false
            }
        }
        store.exhaustivity = .off

        await store.send(.onboardingDailyReminderAccepted(OnboardingResult()))
        #expect(store.state.hasCompletedOnboarding == false)

        status.setValue(.denied)
        answer.yield(false)
        await store.receive(\.onboardingFinished)
        await store.finish()

        #expect(store.state.hasCompletedOnboarding)
        #expect(store.state.settings.dailyReminderEnabled == false)
    }

    @Test("The watch gets today's finished tasks too, so the day ends «3/3» (#1028)")
    func watchTasksIncludeCompletedToday() async {
        let sent = LockIsolated<[WatchTaskItem]>([])
        let now = Date()
        var initialState = AppFeature.State()
        initialState.tasks.hasLoadedData = true
        var finished = (0..<3).map { i in
            TaskListFeature.TaskItemState.from(TaskItemDTO(title: "Done \(i)"))
        }
        for index in finished.indices {
            finished[index].plannedDate = Calendar.current.startOfDay(for: now)
            finished[index].isCompleted = true
            finished[index].completedAt = now
        }
        var yesterdayDone = TaskListFeature.TaskItemState.from(TaskItemDTO(title: "Old"))
        yesterdayDone.isCompleted = true
        yesterdayDone.completedAt = Calendar.current.date(byAdding: .day, value: -1, to: now)
        initialState.tasks.tasks = IdentifiedArrayOf(uniqueElements: finished + [yesterdayDone])

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.watchConnectivityClient.sendTasks = { tasks in sent.setValue(tasks) }
        }
        store.exhaustivity = .off

        await store.send(.watchCommandReceived(.requestTasks))
        await store.finish()

        // The complication reads «completed / total» from this list.
        #expect(sent.value.count == 3)
        #expect(sent.value.filter(\.isCompleted).count == 3)
        #expect(!sent.value.contains { $0.title == "Old" })
    }

    @Test("Completing a task re-plans the daily reminder without today's (#1119)")
    func completingTaskReplansReminderSkippingToday() async {
        let scheduled = LockIsolated<[DailyReminderOccurrence]?>(nil)
        let taskID = UUID()
        var initialState = AppFeature.State()
        initialState.settings.dailyReminderEnabled = true
        initialState.settings.dailyReminderHour = 23
        initialState.settings.dailyReminderMinute = 59
        initialState.tasks.hasLoadedData = true
        initialState.tasks.tasks = [
            TaskListFeature.TaskItemState.from(TaskItemDTO(id: taskID, title: "Write the report"))
        ]

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.date = .constant(Date())
            $0.persistenceClient.fetchTask = { _ in nil }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.notificationClient.scheduleDailyReminders = { occurrences in
                scheduled.setValue(occurrences)
            }
        }
        store.exhaustivity = .off

        await store.send(.tasks(.setTaskCompleted(taskID, true)))
        await store.finish()

        let occurrences = scheduled.value ?? []
        #expect(!occurrences.isEmpty)
        #expect(occurrences.allSatisfy { !Calendar.current.isDateInToday($0.fireDate) })
    }

    @Test("startBreak notification advances pending break phase (#175)")
    func startBreakNotificationAdvancesPendingBreak() async {
        let startNextPhaseCalled = LockIsolated(false)

        var initialState = AppFeature.State()
        initialState.focus.isRunning = true
        initialState.focus.isWaitingForNextPhase = true
        initialState.focus.pendingNextPhase = .shortBreak

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.focusClient.startNextPhase = {
                startNextPhaseCalled.setValue(true)
            }
            $0.liveActivityClient.update = { _, _ in }
        }
        store.exhaustivity = .off

        await store.send(.notificationActionReceived(.startBreak))

        await store.receive(.focus(.startNextPhaseTapped))
        await store.finish()

        #expect(startNextPhaseCalled.value == true)
    }

    @Test("extendSession notification runs five more minutes of work (+5 min)")
    func extendSessionNotificationExtendsWorkPhase() async {
        let extendCalled = LockIsolated(false)

        var initialState = AppFeature.State()
        initialState.focus.isRunning = true
        initialState.focus.isWaitingForNextPhase = true
        initialState.focus.pendingNextPhase = .shortBreak

        let store = TestStore(initialState: initialState) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.focusClient.extendNextPhase = { _ in
                extendCalled.setValue(true)
            }
            $0.liveActivityClient.update = { _, _ in }
        }
        store.exhaustivity = .off

        await store.send(.notificationActionReceived(.extendSession))

        await store.receive(.focus(.extendSessionTapped))
        await store.finish()

        #expect(extendCalled.value == true)
    }

    @Test("startSession notification starts the focus on hold after a break")
    func startSessionNotificationStartsPendingFocus() async {
        let started = LockIsolated(false)
        var initialState = AppFeature.State()
        initialState.focus.isRunning = true
        initialState.focus.isWaitingForNextPhase = true
        initialState.focus.pendingNextPhase = .work(number: 2, total: 4)
        let store = notificationButtonStore(initialState) {
            $0.focusClient.startNextPhase = { started.setValue(true) }
        }

        await store.send(.notificationActionReceived(.startSession))
        await store.receive(.focus(.startNextPhaseTapped))
        await store.finish()
        #expect(started.value)
    }

    /// iOS wakes the suspended app for the button before the engine ticks.
    @Test("A button tapped while the app was suspended waits for the end of the phase")
    func notificationButtonWaitsForSuspendedPhase() async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }
        AppGroupDefaults.activeSessionTimerEnd = Date.now.addingTimeInterval(-30)
        let started = LockIsolated(false)
        var initialState = AppFeature.State()
        initialState.focus.isRunning = true
        initialState.focus.activeMode = .pomodoro
        initialState.focus.phase = .work(number: 1, total: 4)
        let store = notificationButtonStore(initialState) {
            $0.focusClient.startNextPhase = { started.setValue(true) }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
        }

        await store.send(.notificationActionReceived(.startBreak))
        #expect(!started.value)
        await store.send(.focus(.waitingForNextPhase(.shortBreak)))
        await store.receive(.notificationActionReceived(.startBreak))
        await store.receive(.focus(.startNextPhaseTapped))
        await store.finish()
        #expect(started.value)
    }

    private func notificationButtonStore(
        _ state: AppFeature.State, dependencies: (inout DependencyValues) -> Void
    ) -> TestStoreOf<AppFeature> {
        let store = TestStore(initialState: state) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.liveActivityClient.update = { _, _ in }
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.notificationClient.cancelPhaseEnd = {}
            dependencies(&$0)
        }
        store.exhaustivity = .off
        return store
    }

    // MARK: - Phase 2 billing: offline grace + sequential identity (#214, #217)

    @Test("App launch seeds Everywhere+ from cache within offline grace when live check throws")
    func appLaunchSeedsCachedEverywhereWithinGraceOnEntitlementThrow() async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }
        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()
        AppGroupDefaults.userCapabilities = .everywherePlus
        AppGroupDefaults.lastVerifiedDate = Date().addingTimeInterval(-2 * 24 * 3600) // 2 days ago

        let proModeKey = "pepinillo.debug.simulatePro"
        let savedProMode = UserDefaults.standard.object(forKey: proModeKey)
        defer {
            if let v = savedProMode { UserDefaults.standard.set(v, forKey: proModeKey) }
            else { UserDefaults.standard.removeObject(forKey: proModeKey) }
        }
        UserDefaults.standard.set(false, forKey: proModeKey)

        struct OfflineBoom: Error {}

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.continuousClock = ImmediateClock()
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchCachedUser = { nil }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.generateRecurringTasks = { }
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.subscriptionClient.checkEntitlement = { throw OfflineBoom() }
            $0.subscriptionClient.listenForTransactionUpdates = { AsyncStream { $0.finish() } }
            $0.notificationClient.requestAuthorization = { false }
            $0.notificationClient.observeActions = { .finished }
            $0.watchConnectivityClient.isSupported = { false }
            $0.watchConnectivityClient.sendTasks = { _ in }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
            $0.signInWithAppleClient.checkCredentialState = { _ in false }
            $0.signInWithAppleClient.observeCredentialRevocation = { AsyncStream { $0.finish() } }
            $0.keychainClient.hasTokens = { false }
            $0.spotlightClient.indexTasks = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.networkClient.observeConnectivity = { AsyncStream { $0.finish() } }
        }

        store.exhaustivity = .off

        await store.send(.appLaunched)

        await store.receive(.subscriptionStateLoaded(.everywherePlus)) {
            $0.subscriptionState = .everywherePlus
            $0.focus.isProUser = true
            $0.settings.isProUser = true
            $0.analytics.isProUser = true
            $0.tasks.isProUser = true
        }

        #expect(store.state.subscriptionState == .everywherePlus)
    }

    @Test("App launch seeds Pepinillo+ from cache indefinitely offline when live check throws")
    func appLaunchSeedsCachedPepinilloPlusOfflineOnEntitlementThrow() async {
        let savedDefaults = AppGroupDefaultsSnapshot.capture()
        defer { savedDefaults.restore() }
        AppGroupDefaults.clearExternalCommands()
        AppGroupDefaults.clearActiveSession()
        AppGroupDefaults.userCapabilities = .pepinilloPlus
        AppGroupDefaults.lastVerifiedDate = nil

        let proModeKey = "pepinillo.debug.simulatePro"
        let savedProMode = UserDefaults.standard.object(forKey: proModeKey)
        defer {
            if let v = savedProMode { UserDefaults.standard.set(v, forKey: proModeKey) }
            else { UserDefaults.standard.removeObject(forKey: proModeKey) }
        }
        UserDefaults.standard.set(false, forKey: proModeKey)

        struct OfflineBoom: Error {}

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.continuousClock = ImmediateClock()
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.persistenceClient.fetchCachedUser = { nil }
            $0.persistenceClient.fetchSessions = { _, _ in [] }
            $0.persistenceClient.generateRecurringTasks = { }
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.fetchDailyStats = { _ in nil }
            $0.persistenceClient.fetchDailyStatsRange = { _, _ in [] }
            $0.subscriptionClient.checkEntitlement = { throw OfflineBoom() }
            $0.subscriptionClient.listenForTransactionUpdates = { AsyncStream { $0.finish() } }
            $0.notificationClient.requestAuthorization = { false }
            $0.notificationClient.observeActions = { .finished }
            $0.watchConnectivityClient.isSupported = { false }
            $0.watchConnectivityClient.sendTasks = { _ in }
            $0.watchConnectivityClient.sendSessionState = { _, _ in }
            $0.signInWithAppleClient.checkCredentialState = { _ in false }
            $0.signInWithAppleClient.observeCredentialRevocation = { AsyncStream { $0.finish() } }
            $0.keychainClient.hasTokens = { false }
            $0.spotlightClient.indexTasks = { _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.focusClient.start = { _, _, _, _, _, _, _ in }
            $0.focusClient.events = { AsyncStream { $0.finish() } }
            $0.focusClient.currentState = { nil }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
            $0.networkClient.observeConnectivity = { AsyncStream { $0.finish() } }
        }

        store.exhaustivity = .off

        await store.send(.appLaunched)

        await store.receive(.subscriptionStateLoaded(.pepinilloPlus)) {
            $0.subscriptionState = .pepinilloPlus
            $0.focus.isProUser = true
            $0.settings.isProUser = true
            $0.analytics.isProUser = true
            $0.tasks.isProUser = true
        }

        #expect(store.state.subscriptionState == .pepinilloPlus)
    }

    @Test("Cached user restore links RevenueCat identity and applies returned subscription state sequentially")
    func cachedUserRestoreAppliesLogInSubscriptionState() async {
        let saved = AppGroupDefaults.userCapabilities
        defer { AppGroupDefaults.userCapabilities = saved }

        let proModeKey = "pepinillo.debug.simulatePro"
        let savedProMode = UserDefaults.standard.object(forKey: proModeKey)
        defer {
            if let v = savedProMode { UserDefaults.standard.set(v, forKey: proModeKey) }
            else { UserDefaults.standard.removeObject(forKey: proModeKey) }
        }
        UserDefaults.standard.set(false, forKey: proModeKey)

        let loggedInUserIDs = LockIsolated<[String]>([])

        let user = CachedUserDTO(
            id: "user-seq-1",
            email: "seq@example.com",
            name: "Seq User",
            subscriptionTier: "everywhere_plus",
            emailVerified: true
        )

        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.persistenceClient.resolveAchievements = { derived in derived }
            $0.persistenceClient.fetchPreferences = { UserPreferencesDTO() }
            $0.persistenceClient.savePreferences = { _ in }
            $0.subscriptionClient.logIn = { userID in
                loggedInUserIDs.withValue { $0.append(userID) }
                return .everywherePlus
            }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
        }
        store.exhaustivity = .off

        await store.send(.cachedUserLoaded(user)) {
            $0.cachedUser = user
            $0.displayName = "Seq User"
            $0.userEmail = "seq@example.com"
        }

        await store.receive(.subscriptionStateLoaded(.everywherePlus)) {
            $0.subscriptionState = .everywherePlus
            $0.focus.isProUser = true
            $0.settings.isProUser = true
            $0.analytics.isProUser = true
            $0.tasks.isProUser = true
        }

        #expect(loggedInUserIDs.value == ["user-seq-1"])
        #expect(store.state.subscriptionState.isEverywhere)
    }

    @Test("Bootstrap cached state rejects Everywhere past grace")
    func bootstrapRejectsEverywherePastGrace() {
        let past = Date().addingTimeInterval(-8 * 24 * 3600)
        let seeded = AppSubscriptionBootstrap.cachedStateIfValid(
            capabilities: .everywherePlus,
            lastVerifiedDate: past
        )
        #expect(seeded == nil)
    }

    @Test("Bootstrap cached state keeps Everywhere within grace")
    func bootstrapKeepsEverywhereWithinGrace() {
        let recent = Date().addingTimeInterval(-1 * 24 * 3600)
        let seeded = AppSubscriptionBootstrap.cachedStateIfValid(
            capabilities: .everywherePlus,
            lastVerifiedDate: recent
        )
        #expect(seeded == .everywherePlus)
    }

    @Test("Bootstrap cached state keeps Pepinillo+ without lastVerifiedDate")
    func bootstrapKeepsPepinilloWithoutLastVerified() {
        let seeded = AppSubscriptionBootstrap.cachedStateIfValid(
            capabilities: .pepinilloPlus,
            lastVerifiedDate: nil
        )
        #expect(seeded == .pepinilloPlus)
    }

    @Test func ghostResumeTappedForwardsAdoptAndClearsOffer() async {
        let spec = FocusEngine.GhostResumeSpec(
            mode: .pomodoro,
            phase: .work(number: 1, total: 4),
            elapsed: 600,
            remaining: 900,
            linkedTaskID: nil
        )
        let snapshot = GhostSessionSnapshot(
            modeName: "pomodoro",
            startedAt: Date(timeIntervalSince1970: 1_800_000_000),
            endedAt: Date(timeIntervalSince1970: 1_800_000_600),
            targetDuration: 1500,
            actualDuration: 600,
            pomodoroNumber: 1,
            totalPomodoros: 4,
            taskID: nil
        )
        var state = AppFeature.State()
        state.pendingGhostOffer = PendingGhostOffer(spec: spec, snapshot: snapshot)

        let store = TestStore(initialState: state) {
            AppFeature()
        } withDependencies: {
            $0.notificationClient.cancelPhaseEnd = {}
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.focusClient.adoptGhostSession = { _, _, _, _, _, _ in }
            $0.focusClient.currentState = { nil }
            $0.focusClient.events = { .finished }
            $0.liveActivityClient.isAvailable = { false }
            $0.soundscapeClient.play = { _, _ in }
        }
        store.exhaustivity = .off

        await store.send(.ghostResumeTapped) {
            $0.pendingGhostOffer = nil
        }
        // S5-T3 RED pre-fix: no resume path exists (compile error).
        await store.receive(.focus(.adoptGhostSession(spec)))
    }

    @Test func ghostDiscardTappedPersistsAbandonAndClearsOffer() async {
        let savedSessions = LockIsolated<[FocusSessionResult]>([])
        let reminderCancelled = LockIsolated(false)
        let spec = FocusEngine.GhostResumeSpec(
            mode: .pomodoro,
            phase: .work(number: 1, total: 4),
            elapsed: 600,
            remaining: 900,
            linkedTaskID: nil
        )
        let snapshot = GhostSessionSnapshot(
            modeName: "pomodoro",
            startedAt: Date(timeIntervalSince1970: 1_800_000_000),
            endedAt: Date(timeIntervalSince1970: 1_800_000_600),
            targetDuration: 1500,
            actualDuration: 600,
            pomodoroNumber: 1,
            totalPomodoros: 4,
            taskID: nil
        )
        var state = AppFeature.State()
        state.pendingGhostOffer = PendingGhostOffer(spec: spec, snapshot: snapshot)

        let store = TestStore(initialState: state) {
            AppFeature()
        } withDependencies: {
            $0.syncModeClient.reconcile = { _ in }
            $0.keychainClient.hasTokens = { false }
            $0.syncClient.syncAll = { }
            $0.webSocketClient.connect = { }
            $0.webSocketClient.disconnect = { }
            $0.notificationClient.cancelPhaseEnd = { reminderCancelled.setValue(true) }
            $0.persistenceClient.saveSession = { result in
                savedSessions.withValue { $0.append(result) }
            }
        }
        store.exhaustivity = .off

        await store.send(.ghostDiscardTapped) {
            $0.pendingGhostOffer = nil
        }
        await store.finish()

        #expect(savedSessions.value.count == 1)
        #expect(reminderCancelled.value)
    }
}
