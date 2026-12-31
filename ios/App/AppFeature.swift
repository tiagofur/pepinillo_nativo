// AppFeature.swift
// Pepinillo — Deep Work Companion for Apple
//
// Root TCA feature that composes all child features.
// Manages tab selection, subscription state, celebrations, Watch bridge,
// and Sign in with Apple state.
//
// Navigation: 4 tabs (Focus, Plan, Dashboard, Account/"...") with no lateral drawer.
// Account tab centralizes Profile, Settings, Subscription, Export, Help.

import Foundation
import ComposableArchitecture
import OSLog
import UserNotifications
import WidgetKit

private enum AppLaunchDefaults {
    static let hasCompletedOnboardingKey = "pepinillo.hasCompletedOnboarding"
}

private let appLaunchLogger = Logger(subsystem: "com.pepinillo.app", category: "app-launch")

/// Pending ghost-resume offer (Sprint-5 T2): adopt spec plus the abandon
/// snapshot (persisted only if the user discards the offer). A struct (not a
/// tuple) so AppFeature.State keeps its synthesized Equatable conformance.
struct PendingGhostOffer: Equatable, Sendable {
    var spec: FocusEngine.GhostResumeSpec
    var snapshot: GhostSessionSnapshot
}

// MARK: - Offline grace bootstrap (#214)

/// Resolves a launch-time subscription state from App Group cache + lastVerifiedDate.
/// Used so offline launches do not flash free / demote premium before RevenueCat answers.
enum AppSubscriptionBootstrap {
    static func cachedStateIfValid(
        capabilities: UserCapabilities?,
        lastVerifiedDate: Date?,
        now: Date = Date()
    ) -> SubscriptionState? {
        guard let capabilities, capabilities.hasAnyPremium else { return nil }
        // Reuse the same grace rules as SubscriptionClient offline path.
        return try? SubscriptionOfflineGraceChecker.check(
            error: URLError(.notConnectedToInternet),
            cachedCapabilities: capabilities,
            lastVerifiedDate: lastVerifiedDate,
            now: now
        )
    }
}

@Reducer
struct AppFeature {
    /// Legacy export scratch directories are an iOS-only concern. Keeping the
    /// platform gate in a single effect avoids conditional compilation inside
    /// the launch `merge`.
    private static var cleanupLegacyExports: Effect<Action> {
        #if os(iOS)
        .run { _ in
            ExportService.cleanLegacyExportDirectories()
        }
        #else
        .none
        #endif
    }

    @ObservableState
    struct State: Equatable {
        var selectedTab: Tab = .focus
        var focus = FocusFeature.State()
        var tasks = TaskListFeature.State()
        var analytics = AnalyticsFeature.State()
        var settings = SettingsFeature.State()
        var paywall = PaywallFeature.State()
        var hasCompletedOnboarding: Bool = false

        // Subscription
        var subscriptionState: SubscriptionState = .free
        /// Last capabilities the soft-sync was run for (issue #78). Avoids
        /// running the full reconcile/sync pipeline twice when
        /// `subscriptionStateLoaded` and `subscriptionUpdated` arrive in quick
        /// succession with identical capabilities.
        var lastSyncedCapabilities: UserCapabilities? = nil

        /// Connectivity state from NetworkClient (issue #89). `true` = offline.
        /// Drives the offline banner in AppView.
        var isOffline: Bool = false

        // Celebration overlay
        var pendingCelebration: CelebrationMilestone? = nil
        /// The first-session celebration also offers the daily reminder: whoever
        /// skipped it in onboarding has just seen what the app does for them.
        var celebrationOffersReminder: Bool = false
        /// Pending ghost-resume offer (Sprint-5 T2): adopt spec plus the abandon
        /// snapshot (persisted only if the user discards the offer). Set once at
        /// launch; nil when no ghost qualified.
        var pendingGhostOffer: PendingGhostOffer?

        /// Notification button tapped while the app was suspended, before the engine
        /// reached the end of the phase it acts on.
        var pendingNotificationAction: NotificationAction?

        @Presents var calendar: CalendarFeature.State?

        // Auth & Profile sheets
        @Presents var auth: AuthFeature.State?
        @Presents var profile: ProfileFeature.State?
        @Presents var emailVerification: EmailVerificationFeature.State?
        /// RC license bridge (#953): native purchase → web account claim sheet.
        @Presents var rcLink: RcLinkFeature.State?

        // Sign in with Apple
        var appleUserID: String? = nil
        var displayName: String? = nil
        var userEmail: String? = nil
        var cachedUser: CachedUserDTO? = nil
        var isSignedIn: Bool { cachedUser != nil || appleUserID != nil }
        /// Error surfaced when account deletion fails (#193). Non-nil presents an alert.
        var deleteAccountError: String? = nil
        /// True while the backend account-deletion request is in flight (#193).
        var isDeletingAccount: Bool = false
        /// Non-nil when Sign in with Apple fails for a real error (not user cancel) (#200).
        var signInWithAppleError: String? = nil
        var pendingExternalStartModeID: String?
        var pendingExternalStartTaskID: String?
        var pendingExternalStartTimerStart: Date?
        var pendingExternalStartTimerEnd: Date?
        /// Task ID from Spotlight / universal link, opened after tasks load.
        var pendingDeepLinkTaskID: UUID?

        // Watch bridge throttle — last elapsed value sent to Watch (1Hz gate)
        var lastWatchSentElapsed: TimeInterval = -1
        /// Phase carried by the last watch push — a change (auto-advanced
        /// break, session start) must publish applicationContext, not just
        /// the reachability-gated sendMessage, or an unreachable watch
        /// misses the new phase entirely (#785).
        var lastWatchSentPhase: FocusPhase? = nil
        var profileSummaryUser: CachedUserDTO? {
            func normalized(_ value: String?) -> String? {
                guard let value = value?.trimmingCharacters(in: .whitespacesAndNewlines), !value.isEmpty else {
                    return nil
                }
                return value
            }

            let cachedName = normalized(cachedUser?.name)
            let cachedEmail = normalized(cachedUser?.email)
            let restoredName = normalized(displayName)
            let restoredEmail = normalized(userEmail)
            let resolvedUserID = normalized(cachedUser?.id) ?? appleUserID
            let resolvedAppleID = normalized(cachedUser?.appleId) ?? appleUserID

            guard let resolvedUserID else {
                return nil
            }

            let resolvedEmail = cachedEmail ?? restoredEmail ?? ""

            let resolvedName: String
            if let cachedName, cachedName != "Apple User" && !cachedName.isEmpty {
                resolvedName = cachedName
            } else if let restoredName, restoredName != "Apple User" && !restoredName.isEmpty {
                resolvedName = restoredName
            } else if let emailPrefix = (cachedEmail ?? restoredEmail)?.split(separator: "@").first, !emailPrefix.isEmpty {
                resolvedName = String(emailPrefix)
            } else {
                resolvedName = "Apple User"
            }

            return CachedUserDTO(
                id: resolvedUserID,
                email: resolvedEmail,
                name: resolvedName,
                imageUrl: cachedUser?.imageUrl,
                subscriptionTier: normalized(cachedUser?.subscriptionTier) ?? subscriptionState.capabilities.tierIdentifier,
                subscriptionExpiresAt: cachedUser?.subscriptionExpiresAt,
                // Never infer verification from a restored email string (#199).
                emailVerified: cachedUser?.emailVerified ?? false,
                appleId: resolvedAppleID,
                createdAt: cachedUser?.createdAt ?? "",
                updatedAt: cachedUser?.updatedAt ?? "",
                metricsOptIn: cachedUser?.metricsOptIn ?? false
            )
        }
    }

    enum Tab: String, Equatable, CaseIterable {
        case focus
        case plan
        case dashboard
        case account

        var title: String {
            switch self {
            case .focus:     return String(localized: "Focus")
            case .plan:      return String(localized: "Plan")
            case .dashboard: return String(localized: "Dashboard")
            case .account:   return String(localized: "More")
            }
        }

        var systemImage: String {
            switch self {
            case .focus:     return "brain.head.profile"
            case .plan:      return "checklist"
            case .dashboard: return "chart.bar.fill"
            case .account:   return "ellipsis.circle"
            }
        }
    }

    enum Action: Equatable {
        case tabSelected(Tab)
        case focus(FocusFeature.Action)
        case tasks(TaskListFeature.Action)
        case analytics(AnalyticsFeature.Action)
        case settings(SettingsFeature.Action)
        case paywall(PaywallFeature.Action)
        case onboardingCompleted
        /// The user left onboarding with these choices (#1138).
        case onboardingFinished(OnboardingResult, enableReminder: Bool)
        /// Quick add ran for the onboarding task: link the new one to Focus.
        case onboardingFirstTaskAdded(existingIDs: Set<UUID>)
        /// The user accepted the daily reminder on the last onboarding step (#1119).
        case onboardingDailyReminderAccepted(OnboardingResult)
        /// Notification permission granted for the onboarding reminder.
        case onboardingDailyReminderAuthorized
        /// Re-plan the daily reminder window from the current state (#1119).
        case dailyReminderPlanRequested
        case appLaunched
        case appBecameActive
        case appWentToBackground
        case consumeExternalCommands
        case reconcileStaleExternalStart
        case ghostResumeTapped
        case ghostDiscardTapped
        case appURLReceived(URL)
        /// Home Screen quick action long-press (Start focus / Tasks) — #733.
        case quickActionSelected(Tab)

        // Subscription
        case subscriptionStateLoaded(SubscriptionState)
        case subscriptionUpdated(SubscriptionState)

        // Celebrations
        case celebrationTriggered(CelebrationMilestone)
        case celebrationDismissed
        case celebrationReminderOffered
        case celebrationReminderAccepted

        // Notification permission
        case requestNotificationPermission

        // Notification actions
        case notificationActionReceived(NotificationAction)

        // Watch bridge
        case watchCommandReceived(WatchCommand)

        // Calendar
        case calendarTapped
        case calendarSheetDismissed
        case calendar(PresentationAction<CalendarFeature.Action>)

        // Weekly Review
        case weeklyReviewTapped

        // Upgrade (from Account tab subscription row)
        case upgradeTapped

        // Auth & Profile
        case showAuth
        case showProfile
        case showRcLinkTapped
        case auth(PresentationAction<AuthFeature.Action>)
        case profile(PresentationAction<ProfileFeature.Action>)
        case emailVerification(PresentationAction<EmailVerificationFeature.Action>)
        case rcLink(PresentationAction<RcLinkFeature.Action>)
        case cachedUserLoaded(CachedUserDTO?)
        case tokenRefreshFailed

        // Connectivity (issue #89)
        case connectivityChanged(Bool)  // true = connected

        // Sign in with Apple
        case signInWithAppleSucceeded(AppleUserInfo)
        /// Cold-start restore of a still-authorized Apple credential — no fresh SIWA (#199).
        case appleIdentityRestored(AppleUserInfo)
        case signInWithAppleFailed(wasUserCancelled: Bool = false)
        /// Apple credential accepted locally, but backend `/auth/apple` failed.
        case signInWithAppleBackendFailed
        case signOutTapped
        case deleteAccountTapped
        case deleteAccountSucceeded
        case deleteAccountFailed(String)
        case dismissDeleteAccountError
        case dismissSignInWithAppleError
        case appleCredentialStateChecked(String, Bool)
        case appleCredentialRevoked

        // Day change
        case dayChanged

        // Handoff
        case handoffFocusReceived(modeID: String, isRunning: Bool, taskTitle: String?)
        case handoffAnalyticsReceived
    }

    @Dependency(\.persistenceClient) var persistence
    @Dependency(\.focusClient) var focusClient
    @Dependency(\.subscriptionClient) var subscriptionClient
    @Dependency(\.notificationClient) var notificationClient
    @Dependency(\.watchConnectivityClient) var watchClient
    @Dependency(\.signInWithAppleClient) var appleClient
    @Dependency(\.reviewClient) var reviewClient
    @Dependency(\.apiClient) var apiClient
    @Dependency(\.keychainClient) var keychain
    @Dependency(\.syncClient) var syncClient
    @Dependency(\.webSocketClient) var webSocketClient
    @Dependency(\.syncModeClient) var syncModeClient
    @Dependency(\.networkClient) var networkClient
    @Dependency(\.spotlightClient) var spotlightClient
    @Dependency(\.liveActivityClient) var liveActivityClient

    private enum CancelID {
        case dailyReminderPlan
        case transactionListener
        case watchCommandListener
        case notificationActionListener
        case externalCommandObserver
        case webSocket
        case softSync
        case networkConnectivity
        case appleCredentialRevocation
        /// Deduplicates rapid-fire taskProgressChanged + sessionPersisted refreshes.
        case sessionTaskRefresh
    }

    var body: some ReducerOf<Self> {
        Scope(state: \.focus, action: \.focus) {
            FocusFeature()
        }
        Scope(state: \.tasks, action: \.tasks) {
            TaskListFeature()
        }
        Scope(state: \.analytics, action: \.analytics) {
            AnalyticsFeature()
        }
        Scope(state: \.settings, action: \.settings) {
            SettingsFeature()
        }
        Scope(state: \.paywall, action: \.paywall) {
            PaywallFeature()
        }
        Reduce { state, action in
            let pushTasksToWatch: (State) -> Effect<Action> = { [watchClient] state in
                let watchTasks = state.tasks.tasks
                    .filter(AppFeature.isWatchTodayTask)
                    .map { task in
                        WatchTaskItem(
                            id: task.id,
                            title: task.title,
                            isCompleted: task.isCompleted,
                            priority: task.priority.rawValue,
                            estimatedPomodoros: task.estimatedPomodoros,
                            completedPomodoros: task.completedPomodoros
                        )
                    }
                return .run { _ in
                    await watchClient.sendTasks(watchTasks)
                }
            }
            
            let startFromExternalRequest: (inout State, String?, String?, Date?, Date?, Bool) -> Effect<Action> = { state, requestedModeID, requestedTaskID, timerStart, timerEnd, canDeferForTaskLoad in
                state.selectedTab = .focus

                var effects: [Effect<Action>] = []
                var shouldClearLinkedTask = requestedTaskID != nil

                if let taskIDString = requestedTaskID,
                   let taskID = UUID(uuidString: taskIDString) {
                    if let task = state.tasks.tasks[id: taskID] {
                        shouldClearLinkedTask = false
                        effects.append(.send(.focus(.linkTask(task.id, task.title, task.energyLevel.icon))))
                    } else if canDeferForTaskLoad && state.tasks.tasks.isEmpty {
                        state.pendingExternalStartModeID = requestedModeID
                        state.pendingExternalStartTaskID = requestedTaskID
                        state.pendingExternalStartTimerStart = timerStart
                        state.pendingExternalStartTimerEnd = timerEnd
                        return .send(.tasks(.onAppear))
                    }
                }

                if shouldClearLinkedTask {
                    effects.append(.send(.focus(.linkTask(nil, nil, nil))))
                }

                if let modeID = requestedModeID,
                   let mode = FocusMode(rawValue: modeID) {
                    guard mode.isFreeTier || state.focus.isProUser else {
                        state.paywall.reason = .focusMode
                        state.focus.showPaywall = true
                        return .concatenate(
                            .send(.focus(.modeSelected(mode))),
                            .send(.paywall(.appeared))
                        )
                    }
                    effects.append(.send(.focus(.modeSelected(mode))))
                }

                effects.append(.send(.focus(.startTapped(timerStart: timerStart, timerEnd: timerEnd))))
                return .concatenate(effects)
            }

            switch action {

            case .tabSelected(let tab):
                state.selectedTab = tab
                if tab == .dashboard {
                    return .send(.analytics(.onAppear))
                }
                return .none

            case .onboardingCompleted:
                state.hasCompletedOnboarding = true
                UserDefaults.standard.set(true, forKey: AppLaunchDefaults.hasCompletedOnboardingKey)
                return .run { send in
                    var prefs = try await persistence.fetchPreferences()
                    prefs.hasCompletedOnboarding = true
                    try await persistence.savePreferences(prefs)
                }

            case .onboardingDailyReminderAccepted(let result):
                // Ask while the reminder step is still on screen: onboarding
                // only finishes once the system alert is resolved (#1138), and
                // the Settings "denied" alert never shows up here (#1119).
                return .run { [notificationClient] send in
                    let isAuthorized = await Self.ensureNotificationAuthorized(
                        notificationClient: notificationClient
                    )
                    await send(.onboardingFinished(result, enableReminder: isAuthorized))
                }

            case .onboardingFinished(let result, let enableReminder):
                guard !state.hasCompletedOnboarding else { return .none }
                // #1128: a free user never leaves onboarding on a Pro-only mode —
                // their first «Start» would open the paywall instead of a session.
                let mode = result.mode.isFreeTier || state.focus.isProUser ? result.mode : .pomodoro
                state.hasCompletedOnboarding = true
                UserDefaults.standard.set(true, forKey: AppLaunchDefaults.hasCompletedOnboardingKey)
                state.settings.defaultMode = mode
                state.focus.selectedMode = mode
                state.selectedTab = .focus

                let savePreferences: Effect<Action> = .run { [mode] send in
                    do {
                        var prefs = try await persistence.fetchPreferences()
                        prefs.hasCompletedOnboarding = true
                        prefs.defaultMode = mode.rawValue
                        try await persistence.savePreferences(prefs)
                    } catch {
                        appLaunchLogger.error("Saving onboarding preferences failed: \(String(describing: error), privacy: .public)")
                    }
                    // After the save: enabling the reminder writes the same
                    // preferences record and must not race with it.
                    if enableReminder { await send(.onboardingDailyReminderAuthorized) }
                }

                guard let title = result.firstTaskTitle else { return savePreferences }
                // The first task goes through the regular quick add (Today,
                // default energy) and Focus opens with it linked (#1138).
                let existingIDs = Set(state.tasks.tasks.ids)
                state.tasks.selectedPlanFilter = .today
                state.tasks.newTaskTitle = title
                return .merge(
                    savePreferences,
                    .concatenate(
                        .send(.tasks(.addTaskTapped)),
                        .send(.onboardingFirstTaskAdded(existingIDs: existingIDs))
                    )
                )

            case .onboardingFirstTaskAdded(let existingIDs):
                guard let task = state.tasks.tasks.first(where: { !existingIDs.contains($0.id) }) else {
                    return .none
                }
                return .send(.focus(.linkTask(task.id, task.title, task.energyLevel.icon)))

            case .onboardingDailyReminderAuthorized:
                // Enable through the Settings path so persistence and scheduling
                // stay in one place (the toggle interceptor below schedules it).
                guard !state.settings.dailyReminderEnabled else { return .none }
                return .send(.settings(.dailyReminderToggled))

            case .dailyReminderPlanRequested:
                // Planned by the daily reminder reducer at the end of `body`.
                return .none

            case .appLaunched:
                // Launch contract:
                // 1. Load local data immediately so the app is useful after splash.
                // 2. Start RevenueCat early because Pro flags gate product behavior.
                // 3. Defer cloud/backend sync and heavyweight analytics until after
                //    the UI has had time to become interactive.
                return .merge(
                    // RevenueCat: configure in parallel. Entitlement checks wait
                    // internally for configure(), but none of this blocks UI taps.
                    .run { send in
                        let start = Date.now
                        let prefs = try await persistence.fetchPreferences()
                        let userID = prefs.appleUserID
                        let revenueCatKey = Bundle.main.object(forInfoDictionaryKey: "REVENUECAT_API_KEY") as? String ?? ""
                        await subscriptionClient.configure(revenueCatKey, userID)
                        appLaunchLogger.info("RevenueCat configure finished in \(Date.now.timeIntervalSince(start), privacy: .public)s")
                    },
                    // Onboarding check + Apple credential state check
                    .run { [appleClient] send in
                        let start = Date.now
                        let prefs = try await persistence.fetchPreferences()
                        if prefs.hasCompletedOnboarding {
                            await send(.onboardingCompleted)
                        }
                        if let userID = prefs.appleUserID {
                            let authorized = await appleClient.checkCredentialState(userID)
                            await send(.appleCredentialStateChecked(userID, authorized))
                        }
                        appLaunchLogger.info("Local preferences launch read finished in \(Date.now.timeIntervalSince(start), privacy: .public)s")
                    },
                    // Subscription entitlement (waits for configure internally).
                    // Seed offline-grace cache first so premium is not demoted while offline (#214).
                    .run { send in
                        let start = Date.now
                        let cached = AppSubscriptionBootstrap.cachedStateIfValid(
                            capabilities: AppGroupDefaults.userCapabilities,
                            lastVerifiedDate: AppGroupDefaults.lastVerifiedDate
                        )
                        if let cached {
                            await send(.subscriptionStateLoaded(cached))
                        }
                        do {
                            let sub = try await subscriptionClient.checkEntitlement()
                            appLaunchLogger.info("RevenueCat entitlement finished in \(Date.now.timeIntervalSince(start), privacy: .public)s")
                            await send(.subscriptionStateLoaded(sub))
                        } catch {
                            // Do not force .free on throw — preserve seeded cache when present (#214).
                            appLaunchLogger.info(
                                "RevenueCat entitlement failed after \(Date.now.timeIntervalSince(start), privacy: .public)s — preserving cache if available"
                            )
                        }
                    },
                    // RevenueCat customer info stream (waits for configure internally)
                    .run { send in
                        let stream = subscriptionClient.listenForTransactionUpdates()
                        for await sub in stream {
                            await send(.subscriptionUpdated(sub))
                        }
                    }
                    .cancellable(id: CancelID.transactionListener),
                    // Notification action taps
                    .run { [notificationClient] send in
                        let stream = notificationClient.observeActions()
                        for await action in stream {
                            await send(.notificationActionReceived(action))
                        }
                    }
                    .cancellable(id: CancelID.notificationActionListener),
                    // Load cached user from persistence
                    .run { send in
                        let user = try? await persistence.fetchCachedUser()
                        await send(.cachedUserLoaded(user))
                    },
                    // Refresh user profile from network (with 10s timeout, non-blocking)
                    .run { [keychain, apiClient, persistence] send in
                        try? await Task.sleep(for: .seconds(2))
                        guard await keychain.hasTokens() else { return }
                        do {
                            let apiUser = try await withThrowingTaskGroup(of: APIUser.self) { group in
                                group.addTask {
                                    try await apiClient.getMe()
                                }
                                group.addTask {
                                    try await Task.sleep(for: .seconds(10))
                                    throw CancellationError()
                                }
                                guard let result = try await group.next() else {
                                    throw CancellationError()
                                }
                                group.cancelAll()
                                return result
                            }
                             let prefs = try? await persistence.fetchPreferences()
                             let cachedUser = try? await persistence.fetchCachedUser()
                             let localName = prefs?.displayName ?? cachedUser?.name

                             let resolvedName: String
                             if !apiUser.name.isEmpty && apiUser.name != "Apple User" {
                                 resolvedName = apiUser.name
                             } else if let name = localName?.trimmingCharacters(in: .whitespacesAndNewlines), !name.isEmpty, name != "Apple User" {
                                 resolvedName = name
                             } else if let prefix = apiUser.email.components(separatedBy: "@").first, !prefix.isEmpty {
                                 resolvedName = String(prefix)
                             } else {
                                 resolvedName = "Apple User"
                             }

                             let dto = CachedUserDTO(
                                 id: apiUser.id, email: apiUser.email, name: resolvedName,
                                 imageUrl: apiUser.imageUrl,
                                 subscriptionTier: apiUser.subscriptionTier,
                                 subscriptionExpiresAt: apiUser.subscriptionExpiresAt,
                                 emailVerified: apiUser.emailVerified, appleId: apiUser.appleId,
                                 createdAt: apiUser.createdAt, updatedAt: apiUser.updatedAt,
                                 metricsOptIn: apiUser.metricsOptIn
                             )
                             try? await persistence.saveCachedUser(dto)
                             // Retroactive fix: sync the locally-resolved name when the server
                             // still holds an empty string or "Apple User" (accounts created
                             // before the name-forwarding fix was deployed).
                             let serverNameBlank = apiUser.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                                 || apiUser.name == "Apple User"
                             if serverNameBlank && resolvedName != "Apple User" {
                                 _ = try? await apiClient.updateMe(UpdateProfileRequest(name: resolvedName, imageUrl: nil))
                             }
                             await send(.cachedUserLoaded(dto))
                        } catch let error as APIClientError {
                            // Definitive session expiry (refresh rejected 401/403) — the
                            // APIClient already cleared keychain tokens as a silent side
                            // effect, so we MUST propagate this to the state layer,
                            // otherwise cachedUser/prefs/RevenueCat linger and the user
                            // stays "signed in" with dead credentials (#194).
                            if case .sessionExpired = error {
                                await send(.tokenRefreshFailed)
                            }
                            // Other errors (network, timeout, 5xx) — use cached data silently.
                        } catch {
                            // Network error or timeout — use cached data silently
                        }
                    },
                    // Watch: listen for commands from the Watch
                    .run { [watchClient] send in
                        guard watchClient.isSupported() else { return }
                        let stream = await watchClient.receiveMessages()
                        for await message in stream {
                            if case .command(let cmd) = message {
                                await send(.watchCommandReceived(cmd))
                            }
                        }
                    }
                    .cancellable(id: CancelID.watchCommandListener),
                    // Hydrate persisted settings into settings + focus state so
                    // the Focus stage opens with the saved durations instead of
                    // the compiled defaults. Without this the timer only picked
                    // up the saved times after Settings was opened.
                    .send(.settings(.onAppear)),
                    // Load tasks early so they are available for focus linking
                    .send(.tasks(.onAppear)),
                    // Reconcile widget/intent commands even if they arrived before bootstrap finished.
                    .concatenate(
                        .send(.reconcileStaleExternalStart),
                        .send(.consumeExternalCommands)
                    ),
                    pushWatchSessionSnapshot(from: state, publishContext: true),
                    // Observe network connectivity for the offline banner (issue #89)
                    .run { [networkClient] send in
                        for await isConnected in networkClient.observeConnectivity() {
                            await send(.connectivityChanged(isConnected))
                        }
                    }
                    .cancellable(id: CancelID.networkConnectivity),
                    // Observe Apple credential revocation mid-session (#195). Without this
                    // a revoke only surfaces on the next cold start's checkCredentialState,
                    // leaving the session alive for the rest of the foreground run.
                    .run { [appleClient] send in
                        let stream = await appleClient.observeCredentialRevocation()
                        for await _ in stream {
                            await send(.appleCredentialRevoked)
                        }
                    }
                    .cancellable(id: CancelID.appleCredentialRevocation),
                    Self.cleanupLegacyExports
                )

            case .requestNotificationPermission:
                return .run { _ in
                    _ = await notificationClient.requestAuthorization()
                }

            case .appBecameActive:
                return .merge(
                    .concatenate(
                        .send(.reconcileStaleExternalStart),
                        .send(.consumeExternalCommands)
                    ),
                    syncWatchStats(isPro: state.subscriptionState.isPro),
                    pushWatchSessionSnapshot(from: state, publishContext: true),
                    // Weekly recap cascade (#735): keep the next Sunday's copy as
                    // fresh as the app allows (schedule-time content).
                    Self.rescheduleWeeklyRecapIfEnabled(
                        enabled: state.settings.weeklyRecapEnabled,
                        persistence: persistence,
                        notificationClient: notificationClient
                    )
                )

            case .appURLReceived(let url):
                guard url.scheme == "pepinillo" else { return .none }
                switch url.host?.lowercased() {
                case "plan", "tasks":
                    state.selectedTab = .plan
                    return .none
                case "task":
                    guard let taskID = Self.taskID(from: url) else { return .none }
                    state.selectedTab = .plan
                    // Once the list is loaded `.onAppear` does nothing, so no
                    // `.tasksLoaded` would come to open the task (#634).
                    if state.tasks.tasks[id: taskID] != nil {
                        state.pendingDeepLinkTaskID = nil
                        return .send(.tasks(.taskTapped(taskID)))
                    }
                    state.pendingDeepLinkTaskID = taskID
                    // Loaded without it: another process (Siri, a widget) may
                    // have created it, so read the store again.
                    return .send(.tasks(state.tasks.hasLoadedData ? .refresh : .onAppear))
                case "focus":
                    state.selectedTab = .focus
                    return .none
                case "dashboard", "analytics":
                    state.selectedTab = .dashboard
                    return .none
                default:
                    break
                }
                return .none

            case .quickActionSelected(let tab):
                // Onboarding still covers the screen visually (AppView gates it),
                // same posture as appURLReceived — just switch the tab underneath.
                state.selectedTab = tab
                return .none

            case .reconcileStaleExternalStart:
                // S6: a widget/CC/Siri start fired while the app was away may have
                // gone stale (past the command TTL) with its optimistic countdown
                // already served and no engine to record it. take...() atomically
                // snapshots + clears it so it can neither late-adopt nor
                // double-apply; the focus scope persists the backfill below.
                // Skipped while the engine runs: the live session already covers
                // this wall-clock time (persisting would double-count it).
                guard !state.focus.isRunning,
                      let snapshot = AppGroupDefaults.SessionReconcilePolicy.takeStaleExternalStartBackfill() else {
                    return .none
                }
                return .send(.focus(.staleBackfillReceived(FocusSessionResult(ghost: snapshot))))

            case .ghostResumeTapped:
                // Sprint-5 T3: resume the pending ghost offer in the focus scope.
                guard let offer = state.pendingGhostOffer else { return .none }
                // A new session may have started (menu bar, widget) while the
                // offer waited: the old one can no longer continue.
                guard !state.focus.isRunning else { return .send(.ghostDiscardTapped) }
                state.pendingGhostOffer = nil
                return .send(.focus(.adoptGhostSession(offer.spec)))

            case .ghostDiscardTapped:
                // Sprint-5 T3: record the abandon deferred from launch (T2) and
                // clear the offer. The sheet's X-dismiss routes here too: the
                // pending state must always resolve, never linger.
                guard let offer = state.pendingGhostOffer else { return .none }
                state.pendingGhostOffer = nil
                // The dead session may have left its break reminder pending (#1195).
                // With a new session running, the pending one is not ours to cancel.
                let cancelBreakEnd: Effect<Action> = state.focus.isRunning
                    ? .none
                    : .run { [notificationClient] _ in await notificationClient.cancelPhaseEnd() }
                guard let record = offer.snapshot.focusRecord else { return cancelBreakEnd }
                return .merge(
                    cancelBreakEnd,
                    .run { [persistence] _ in
                        try? await persistence.saveSession(record)
                    }
                )

            case .consumeExternalCommands:
                AppGroupDefaults.discardStaleExternalCommandsIfNeeded()

                let ghostSessionClearedEffects: () -> Effect<Action> = { [liveActivityClient, notificationClient] in
                    .merge(
                        .run { _ in
                            WidgetSurfaceReload.reloadFocusTasksAndControlCenter()
                        },
                        .run { _ in
                            await liveActivityClient.end(false)
                            await notificationClient.clearActiveSession()
                            await notificationClient.cancelPhaseEnd()
                        }
                    )
                }

                // Check for external commands from Siri, widgets, or Control Center
                if AppGroupDefaults.externalStartRequested {
                    let requestedModeID = AppGroupDefaults.requestedMode ?? AppGroupDefaults.activeModeName
                    let requestedTaskID = AppGroupDefaults.requestedTaskID
                    let timerStart = AppGroupDefaults.activeSessionTimerStart
                    let timerEnd = AppGroupDefaults.activeSessionTimerEnd
                    
                    AppGroupDefaults.clearExternalCommands()
                    state.pendingExternalStartModeID = nil
                    state.pendingExternalStartTaskID = nil
                    
                    if state.focus.isRunning {
                        // Stop current session before starting a new one from an external request
                        return .concatenate(
                            .send(.focus(.stopTapped)),
                            startFromExternalRequest(&state, requestedModeID, requestedTaskID, timerStart, timerEnd, true)
                        )
                    } else {
                        return startFromExternalRequest(&state, requestedModeID, requestedTaskID, timerStart, timerEnd, true)
                    }
                }
                
                if AppGroupDefaults.externalStopRequested {
                    AppGroupDefaults.clearExternalCommands()
                    if state.focus.isRunning {
                        return .send(.focus(.stopTapped))
                    }
                    if AppGroupDefaults.SessionReconcilePolicy.clearGhostSessionIfNeeded(
                        engineIsRunning: state.focus.isRunning
                    ) {
                        return ghostSessionClearedEffects()
                    }
                    return .none
                }
                
                if AppGroupDefaults.externalResumeRequested {
                    let liveElapsed = AppGroupDefaults.activeSessionLiveElapsed()
                    let liveRemaining = AppGroupDefaults.activeSessionLiveRemaining()
                    AppGroupDefaults.clearExternalCommands()
                    guard state.focus.isRunning else { return .none }
                    return .send(.focus(.externalResumeApplied(
                        elapsed: liveElapsed,
                        remaining: liveRemaining
                    )))
                }
                
                if AppGroupDefaults.externalPauseRequested {
                    let frozenElapsed = AppGroupDefaults.activeSessionLiveElapsed()
                    let frozenRemaining = AppGroupDefaults.activeSessionLiveRemaining()
                    let pausedAt = AppGroupDefaults.activeSessionPausedAt ?? Date.now
                    AppGroupDefaults.clearExternalCommands()
                    guard state.focus.isRunning else { return .none }

                    return .send(.focus(.externalPauseApplied(
                        elapsed: frozenElapsed,
                        remaining: frozenRemaining,
                        pausedAt: pausedAt
                    )))
                }

                // Widget "start next phase" tap during the waiting hold.
                // Same guard as the app button; a tap outside the hold (stale
                // entry rendered late) is a safe no-op. Cheap idempotent action.
                if AppGroupDefaults.externalNextPhaseRequested {
                    AppGroupDefaults.clearExternalCommands()
                    guard state.focus.isRunning, state.focus.isWaitingForNextPhase else {
                        return .none
                    }
                    return .send(.focus(.startNextPhaseTapped))
                }

                // S7: drain task-completion commands (not time-sensitive — no TTL,
                // survives stale-discard by design since clearExternalCommands
                // doesn't know these keys). take...() reads + clears atomically;
                // early exits above leave it queued for the next round.
                var completeTaskEffect: Effect<Action> = .none
                if let completedTaskID = AppGroupDefaults.takeExternalCompleteTask() {
                    completeTaskEffect = .send(.tasks(.setTaskCompleted(completedTaskID, true)))
                }

                // S7: drain Share-Extension captures (#669) — same no-TTL
                // contract. The title parks on the tasks feature (created
                // immediately when the list is loaded, after `tasksLoaded`
                // otherwise). Plan opens so the capture is visible (the Mac
                // Quick Capture precedent).
                var capturedTaskEffect: Effect<Action> = .none
                if let capturedTitle = AppGroupDefaults.takeExternalCapturedTaskTitle() {
                    state.tasks.pendingCapturedTaskTitle = capturedTitle
                    capturedTaskEffect = .merge(
                        .send(.tabSelected(.plan)),
                        .send(.tasks(.capturedTaskReady))
                    )
                }
                AppGroupDefaults.clearExternalCommands()

                // Killed mid-session: App Group still says active but FocusEngine is idle.
                if AppGroupDefaults.SessionReconcilePolicy.clearGhostSessionIfNeeded(
                    engineIsRunning: state.focus.isRunning
                ) {
                    return .merge(completeTaskEffect, capturedTaskEffect, ghostSessionClearedEffects())
                }

                // Sync idle mode selection from widget to app if no session is running
                if !state.focus.isRunning, let widgetModeID = AppGroupDefaults.widgetSelectedMode,
                   let widgetMode = FocusMode(rawValue: widgetModeID),
                   widgetMode != state.focus.selectedMode,
                   // A plan that lapsed leaves a locked mode here; selecting it
                   // would open the paywall every time the app comes forward.
                   widgetMode.isFreeTier || state.focus.isProUser {
                    return .merge(completeTaskEffect, capturedTaskEffect, .send(.focus(.modeSelected(widgetMode))))
                }

                // Reconnect WebSocket if authenticated
                let timerSync: Effect<Action> = {
                    guard state.focus.isRunning, AppGroupDefaults.isSessionActive else { return .none }
                    let liveElapsed = AppGroupDefaults.activeSessionLiveElapsed()
                    let liveRemaining = AppGroupDefaults.activeSessionLiveRemaining()
                    return .run { [focusClient] _ in
                        await focusClient.syncExternalState(liveElapsed, liveRemaining)
                    }
                }()
                return .merge(
                    completeTaskEffect,
                    capturedTaskEffect,
                    timerSync,
                    .run { [keychain, webSocketClient, canBackendSync = state.subscriptionState.capabilities.backendSync] _ in
                        guard canBackendSync else { return }
                        guard await keychain.hasTokens() else { return }
                        await withTaskCancellationHandler {
                            await webSocketClient.connect()
                        } onCancel: {
                            webSocketClient.disconnect()
                        }
                    }
                    .cancellable(id: CancelID.webSocket, cancelInFlight: true)
                )

            case .appWentToBackground:
                webSocketClient.disconnect()
                return .none

            case .subscriptionStateLoaded(let sub):
                return applySubscriptionUpdate(sub, state: &state)

            case .subscriptionUpdated(let sub):
                return applySubscriptionUpdate(sub, state: &state)

            case .celebrationTriggered(let milestone):
                state.pendingCelebration = milestone
                state.celebrationOffersReminder = false
                guard milestone == .firstSession, !state.settings.dailyReminderEnabled else { return .none }
                return .run { [notificationClient] send in
                    // With notifications blocked the button could not keep its promise.
                    guard await notificationClient.authorizationStatus() != .denied else { return }
                    await send(.celebrationReminderOffered)
                }

            case .celebrationReminderOffered:
                state.celebrationOffersReminder = state.pendingCelebration == .firstSession
                return .none

            case .celebrationReminderAccepted:
                state.pendingCelebration = nil
                state.celebrationOffersReminder = false
                return .run { [notificationClient] send in
                    guard await Self.ensureNotificationAuthorized(
                        notificationClient: notificationClient
                    ) else { return }
                    await send(.onboardingDailyReminderAuthorized)
                }

            case .celebrationDismissed:
                state.pendingCelebration = nil
                state.celebrationOffersReminder = false
                return .none

            // MARK: - Upgrade (from Account tab)

            case .upgradeTapped:
                state.paywall.reason = .general
                state.focus.showPaywall = true
                return .send(.paywall(.appeared))

            case .paywall(.delegate(.proUnlocked(let sub))):
                return applySubscriptionUpdate(sub, state: &state)

            case .paywall(.delegate(.closeRequested)):
                // PaywallView's X button. The sheet is bound to this boolean, so
                // flipping it here is what actually dismisses the sheet (the
                // paywall's own `dismiss()` cannot close an isPresented sheet).
                state.focus.showPaywall = false
                return .none

            case .paywall(.delegate(.signInRequested)):
                // Guest tapped "Create account" on the post-purchase nudge:
                // dismiss the paywall and present auth. RevenueCat transfers
                // the entitlement on sign-in (transfer-on-login).
                state.focus.showPaywall = false
                return .send(.showAuth)

            // MARK: - Calendar & Weekly Review

            case .calendarTapped, .analytics(.calendarTapped):
                state.calendar = CalendarFeature.State()
                return .none

            case .weeklyReviewTapped:
                if state.subscriptionState.isPro {
                    state.analytics.weeklyReview = WeeklyReviewFeature.State()
                } else {
                    state.paywall.reason = .reviews
                    state.focus.showPaywall = true
                    return .send(.paywall(.appeared))
                }
                return .none

            case .calendarSheetDismissed:
                state.calendar = nil
                return .none

            case .calendar:
                return .none

            // MARK: - Auth & Profile

            case .showAuth:
                state.auth = AuthFeature.State()
                return .none

            case .showProfile:
                state.profile = ProfileFeature.State(user: state.profileSummaryUser)
                return .none

            case .cachedUserLoaded(let user):
                state.cachedUser = user
                if let user {
                    state.settings.hasBackendAccount = true
                    state.settings.metricsOptIn = user.metricsOptIn
                    state.settings.metricsOptInError = nil
                    let normalizedName = user.name.trimmingCharacters(in: .whitespacesAndNewlines)
                    let normalizedEmail = user.email.trimmingCharacters(in: .whitespacesAndNewlines)
                    let currentDisplayName = state.displayName?.trimmingCharacters(in: .whitespacesAndNewlines)
                    let finalName: String
                    if !normalizedName.isEmpty && normalizedName != "Apple User" {
                        finalName = normalizedName
                    } else if let currentDisplayName, !currentDisplayName.isEmpty, currentDisplayName != "Apple User" {
                        finalName = currentDisplayName
                    } else if let prefix = (normalizedEmail.isEmpty ? (state.userEmail ?? "") : normalizedEmail).components(separatedBy: "@").first, !prefix.isEmpty {
                        finalName = String(prefix)
                    } else {
                        finalName = "Apple User"
                    }
                    state.displayName = finalName
                    if !normalizedEmail.isEmpty {
                        state.userEmail = normalizedEmail
                    }
                    // Email verification gate on cold-start restore (#192).
                    // AuthFeature persists tokens + CachedUser BEFORE the verification
                    // sheet, so a force-quit during verification left an unverified
                    // session that bypassed the gate on relaunch. Re-present the
                    // verification sheet for unverified users — UNLESS they are signed
                    // in with Apple, whose credential state implies a verified account.
                    if !user.emailVerified && state.appleUserID == nil && state.emailVerification == nil {
                        state.emailVerification = EmailVerificationFeature.State(email: user.email)
                    }
                    // Re-link RevenueCat on cold-start session restore (#197).
                    return linkSubscriptionIdentity(user.id)
                }
                return .none

            case .auth(.presented(.delegate(.authenticated(let user)))):
                state.cachedUser = user
                state.displayName = user.name
                state.userEmail = user.email
                state.settings.hasBackendAccount = true
                state.settings.metricsOptIn = user.metricsOptIn
                state.settings.metricsOptInError = nil
                state.auth = nil  // dismiss auth sheet
                // Reload the task list: the account-only auth path runs
                // syncClient.wipeAndSync() (deleteAllTasks) before delegating here,
                // which leaves the in-memory list stale. `.refresh` bypasses the
                // hasLoadedData guard and refetches from the now-current store.
                // Backend sync is driven by linkSubscriptionIdentity → subscriptionStateLoaded
                // so capabilities after RevenueCat logIn are authoritative (#217).
                return .merge(
                    .send(.tasks(.refresh)),
                    linkSubscriptionIdentity(user.id),
                    .run { [watchClient] _ in
                        guard watchClient.isSupported() else { return }
                        await watchClient.sendMetricsOptInState(true, user.metricsOptIn, nil)
                    }
                )

            case .auth(.presented(.delegate(.emailVerificationRequired(let email)))):
                state.auth = nil  // dismiss auth sheet
                state.emailVerification = EmailVerificationFeature.State(email: email)
                return .none

            case .emailVerification(.presented(.delegate(.verificationSucceeded(let user)))):
                state.cachedUser = user
                state.displayName = user.name
                state.userEmail = user.email
                state.settings.hasBackendAccount = true
                state.settings.metricsOptIn = user.metricsOptIn
                state.settings.metricsOptInError = nil
                state.emailVerification = nil  // dismiss verification sheet
                // Sequential identity: logIn result drives soft-sync via applySubscriptionUpdate (#217).
                return .merge(
                    linkSubscriptionIdentity(user.id),
                    .run { [watchClient] _ in
                        guard watchClient.isSupported() else { return }
                        await watchClient.sendMetricsOptInState(true, user.metricsOptIn, nil)
                    }
                )

            case .emailVerification(.presented(.delegate(.signOutRequested))):
                // User tapped the escape hatch on the verification sheet. Clear the
                // unverified persisted session so the next launch presents AuthView
                // instead of bypassing the gate (#192).
                state.emailVerification = nil
                return performSignOutCleanup(&state)

            case .emailVerification:
                return .none

            case .showRcLinkTapped:
                state.rcLink = RcLinkFeature.State()
                return .none

            case .rcLink(.presented(.delegate(.claimSucceeded(let userID)))):
                // Same identity path as every auth flow: Purchases.logIn
                // fires SUBSCRIBER_ALIAS in RevenueCat (transferring the
                // purchase to the backend UUID) and soft-sync refreshes
                // capabilities with the granted tier.
                state.rcLink = nil
                return linkSubscriptionIdentity(userID)

            case .rcLink:
                return .none

            case .auth(.presented(.delegate(.guestModeSelected))):
                state.auth = nil  // dismiss auth sheet
                return .none

            case .auth:
                return .none

            case .profile(.presented(.delegate(.signedOut))):
                return performSignOutCleanup(&state, dismissProfile: true)

            case .profile(.presented(.delegate(.profileUpdated(let user)))):
                state.cachedUser = user
                state.displayName = user.name
                state.userEmail = user.email
                return .run { [user, persistence] _ in
                    var prefs = try await persistence.fetchPreferences()
                    prefs.displayName = user.name
                    prefs.userEmail = user.email
                    try await persistence.savePreferences(prefs)
                    try? await persistence.saveCachedUser(user)
                }

            case .profile:
                return .none

            case .tokenRefreshFailed:
                // Session expired (refresh rejected 401/403). Run the full sign-out
                // cleanup so the app returns to the signed-out state — previously this
                // handler only cleared in-memory fields while tokens/cachedUser/prefs/RC
                // lingered, and it was never even dispatched (#194).
                return performSignOutCleanup(&state)

            // MARK: - Connectivity (issue #89)

            case .connectivityChanged(let isConnected):
                state.isOffline = !isConnected
                return .none

            // MARK: - Sign in with Apple

            case .appleCredentialRevoked:
                // Mid-session Apple credential revocation notification (#195). Perform
                // a full sign-out without waiting for the next cold-start credential
                // check — otherwise the session lingers until the app is force-quit.
                return performSignOutCleanup(&state)

            case .appleCredentialStateChecked(let userID, let authorized):
                if authorized {
                    // Restore local Apple identity only — do not replay fresh SIWA (#199).
                    return .run { send in
                        let prefs = try await persistence.fetchPreferences()
                        if prefs.appleUserID == userID {
                            await send(.appleIdentityRestored(AppleUserInfo(
                                userID: userID,
                                displayName: prefs.displayName,
                                email: prefs.userEmail
                            )))
                        }
                    }
                } else {
                    // Credential revoked by user (Settings → Apple ID → Sign in with Apple → Stop)
                    // or system. This must be a full sign-out — previously only appleUserID and
                    // prefs were cleared, leaving cachedUser/tokens/RevenueCat alive so the user
                    // remained "signed in" (#195).
                    return performSignOutCleanup(&state)
                }

            case .appleIdentityRestored(let info):
                state.appleUserID = info.userID
                if let name = info.displayName { state.displayName = name }
                if let email = info.email { state.userEmail = email }
                // Dismiss a premature email-verification gate for Apple users (#192).
                state.emailVerification = nil
                return .none

            case .signInWithAppleSucceeded(let info):
                state.auth = nil  // dismiss auth sheet if open
                state.appleUserID = info.userID
                state.emailVerification = nil
                state.signInWithAppleError = nil

                let infoName = info.displayName?.trimmingCharacters(in: .whitespacesAndNewlines)
                let resolvedName: String
                if let infoName, !infoName.isEmpty, infoName != "Apple User" {
                    resolvedName = infoName
                } else if let cachedName = state.cachedUser?.name, !cachedName.isEmpty, cachedName != "Apple User" {
                    resolvedName = cachedName
                } else if let email = (info.email ?? state.userEmail), let prefix = email.components(separatedBy: "@").first, !prefix.isEmpty {
                    resolvedName = String(prefix)
                } else {
                    resolvedName = "Apple User"
                }

                state.displayName = resolvedName
                if let infoEmail = info.email, !infoEmail.isEmpty {
                    state.userEmail = infoEmail
                }

                return .merge(
                    .run { [info, resolvedName] _ in
                        var prefs = try await persistence.fetchPreferences()
                        prefs.appleUserID = info.userID
                        prefs.displayName = resolvedName
                        if let email = info.email { prefs.userEmail = email }
                        if let code = info.authorizationCode { prefs.appleAuthorizationCode = code }
                        try await persistence.savePreferences(prefs)
                    },
                    {
                        guard let idToken = info.identityToken,
                              let nonce = info.nonce,
                              !nonce.isEmpty else {
                            return .none
                        }
                        return .run { [apiClient, keychain, persistence, resolvedName] send in
                            do {
                                // Forward the name and email captured by the Apple credential
                                // on first authorization. Apple never includes these in the
                                // JWT identity token, so the backend cannot obtain them otherwise.
                                let appleProvidedName = info.displayName?.trimmingCharacters(in: .whitespacesAndNewlines)
                                let nameToSend = (appleProvidedName?.isEmpty == false && appleProvidedName != "Apple User")
                                    ? appleProvidedName
                                    : (resolvedName != "Apple User" ? resolvedName : nil)
                                let response = try await apiClient.loginWithApple(
                                    AppleLoginRequest(
                                        idToken: idToken,
                                        nonce: nonce,
                                        name: nameToSend,
                                        email: info.email
                                    )
                                )
                                try await keychain.saveTokens(response.tokens.accessToken, response.tokens.refreshToken)

                                let responseName = response.user.name.trimmingCharacters(in: .whitespacesAndNewlines)
                                let finalName: String
                                if !responseName.isEmpty && responseName != "Apple User" {
                                    finalName = responseName
                                } else if resolvedName != "Apple User" {
                                    finalName = resolvedName
                                } else if let prefix = response.user.email.components(separatedBy: "@").first, !prefix.isEmpty {
                                    finalName = String(prefix)
                                } else {
                                    finalName = "Apple User"
                                }

                                let finalEmail = !response.user.email.isEmpty ? response.user.email : (info.email ?? "")

                                let dto = CachedUserDTO(
                                    id: response.user.id, email: finalEmail, name: finalName,
                                    imageUrl: response.user.imageUrl,
                                    subscriptionTier: response.user.subscriptionTier,
                                    subscriptionExpiresAt: response.user.subscriptionExpiresAt,
                                    emailVerified: response.user.emailVerified, appleId: response.user.appleId,
                                    createdAt: response.user.createdAt, updatedAt: response.user.updatedAt,
                                    metricsOptIn: response.user.metricsOptIn
                                )
                                try? await persistence.saveCachedUser(dto)

                                // Sync resolved name to backend when the backend name is still
                                // empty or the "Apple User" fallback (handles existing accounts
                                // created before this fix shipped).
                                let serverNameBlank = responseName.isEmpty || responseName == "Apple User"
                                if serverNameBlank && finalName != "Apple User" {
                                    _ = try? await apiClient.updateMe(UpdateProfileRequest(name: finalName, imageUrl: nil))
                                }

                                await send(.cachedUserLoaded(dto))
                            } catch {
                                // Keep local Apple identity so UX does not hard-fail SIWA
                                // (Apple credential already accepted). Surface the failure
                                // via the existing signInWithAppleError alert channel.
                                appLaunchLogger.error(
                                    "Apple backend login failed: \(error.localizedDescription, privacy: .public)"
                                )
                                await send(.signInWithAppleBackendFailed)
                            }
                        }
                    }()
                )

            case .signInWithAppleFailed(let wasUserCancelled):
                guard !wasUserCancelled else { return .none }
                state.signInWithAppleError = String(
                    localized: "Could not sign in with Apple. Please try again."
                )
                return .none

            case .signInWithAppleBackendFailed:
                // Local SIWA identity is already applied; tell the user cloud sync failed.
                state.signInWithAppleError = String(
                    localized: "Signed in with Apple, but account sync failed. Some cloud features may be unavailable."
                )
                return .none

            case .signOutTapped:
                return performSignOutCleanup(&state, notifyBackendLogout: true)

            case .deleteAccountTapped:
                // Account deletion is a destructive, server-authoritative operation.
                // Previously the network call was wrapped in `try?`, so a backend failure
                // was silently swallowed and local state was cleared anyway — leaving the
                // user "signed out" with a live server account (#193, App Store 5.1.1(v)).
                // We now: (1) call the backend WITHOUT try? and surface hard errors,
                // (2) only clear local state on confirmed success, (3) wipe local user PII.
                state.isDeletingAccount = true
                state.deleteAccountError = nil
                return .run { [keychain, apiClient, persistence] send in
                    let refreshToken = await keychain.loadRefreshToken()
                    let prefs = try await persistence.fetchPreferences()
                    let appleAuthCode = prefs.appleAuthorizationCode
                    do {
                        try await apiClient.deleteAccount(
                            DeleteAccountRequest(
                                refreshToken: refreshToken,
                                appleAuthorizationCode: appleAuthCode
                            )
                        )
                        await send(.deleteAccountSucceeded)
                    } catch let error as APIClientError {
                        await send(.deleteAccountFailed(error.userMessage))
                    } catch {
                        await send(.deleteAccountFailed(String(localized: "Could not delete account. Check your connection and try again.")))
                    }
                }

            case .deleteAccountSucceeded:
                // Server confirmed deletion — now it is safe to wipe everything local.
                state.isDeletingAccount = false
                state.deleteAccountError = nil
                return performSignOutCleanup(&state, wipeLocalUserData: true)

            case .deleteAccountFailed(let message):
                // Backend rejected the delete — keep the session intact so the user can retry.
                state.isDeletingAccount = false
                state.deleteAccountError = message
                return .none

            case .dismissDeleteAccountError:
                state.deleteAccountError = nil
                return .none

            case .dismissSignInWithAppleError:
                state.signInWithAppleError = nil
                return .none

            // MARK: - Notification Action Bridge

            case .notificationActionReceived(let notifAction):
                // iOS wakes a suspended app to deliver the button, before the engine
                // has noticed that the phase ended. Keep it until the hold begins.
                if notifAction.advancesPhase, state.focus.isRunning, !state.focus.isPaused,
                   !state.focus.isWaitingForNextPhase,
                   let end = AppGroupDefaults.activeSessionTimerEnd, end <= Date.now {
                    state.pendingNotificationAction = notifAction
                    return .none
                }
                switch notifAction {
                case .startBreak:
                    // START_BREAK from work-phase-end notification: advance into the pending
                    // break when auto-start is OFF. Do not re-schedule break-end here —
                    // FocusFeature schedules it when the engine actually enters the break.
                    if state.focus.isWaitingForNextPhase,
                       state.focus.pendingNextPhase?.isBreak == true {
                        return .send(.focus(.startNextPhaseTapped))
                    }
                    return .none
                case .startSession:
                    // The break ended inside a session: its next focus is on hold,
                    // and a plain start is ignored while a session runs.
                    if state.focus.isWaitingForNextPhase {
                        return state.focus.pendingNextPhase?.isBreak == true
                            ? .none
                            : .send(.focus(.startNextPhaseTapped))
                    }
                    return .send(.focus(.startTapped()))
                case .pauseSession:
                    if state.focus.isPaused {
                        return .send(.focus(.resumeTapped))
                    } else {
                        return .send(.focus(.pauseTapped))
                    }
                case .stopSession:
                    return .send(.focus(.stopTapped))
                case .extendSession:
                    // "+5 min" from the session-complete notification: five more
                    // minutes of work instead of advancing into the pending break.
                    if state.focus.isWaitingForNextPhase,
                       state.focus.pendingNextPhase?.isBreak == true {
                        return .send(.focus(.extendSessionTapped))
                    }
                    return .none
                case .dismissed:
                    return .none
                }

            // MARK: - Watch Command Bridge (Watch → iOS)

            case .watchCommandReceived(let command):
                switch command {
                case .startSession(let modeID):
                    return startFromExternalRequest(&state, modeID, nil, nil, nil, false)
                case .pauseSession:
                    return .send(.focus(.pauseTapped))
                case .resumeSession:
                    return .send(.focus(.resumeTapped))
                case .stopSession:
                    return .send(.focus(.stopTapped))
                case .skipPhase:
                    return .send(.focus(.skipPhaseTapped))
                case .linkTask(let idStr):
                    guard let id = UUID(uuidString: idStr) else { return .none }
                    let task = state.tasks.tasks.first(where: { $0.id == id })
                    return .send(.focus(.linkTask(id, task?.title, task?.energyLevel.icon)))
                case .setMetricsOptIn(let enabled):
                    let hasAccount = state.settings.hasBackendAccount || state.cachedUser != nil
                    guard hasAccount else {
                        return .run { [watchClient] _ in
                            guard watchClient.isSupported() else { return }
                            await watchClient.sendMetricsOptInState(false, false, String(localized: "Sync account required"))
                        }
                    }
                    state.settings.hasBackendAccount = true
                    return .send(.settings(.setMetricsOptIn(enabled)))
                case .unlinkTask:
                    return .send(.focus(.linkTask(nil, nil, nil)))
                case .setTaskCompleted(let idStr, let isCompleted):
                    guard let id = UUID(uuidString: idStr) else { return .none }
                    return .send(.tasks(.setTaskCompleted(id, isCompleted)))
                case .requestTasks:
                    let tasks = state.tasks.tasks.filter(AppFeature.isWatchTodayTask)
                    let watchTasks = tasks.map { task in
                        WatchTaskItem(
                            id: task.id,
                            title: task.title,
                            isCompleted: task.isCompleted,
                            priority: task.priority.rawValue,
                            estimatedPomodoros: task.estimatedPomodoros,
                            completedPomodoros: task.completedPomodoros
                        )
                    }
                    return .run { [watchClient, watchTasks] _ in
                        await watchClient.sendTasks(watchTasks)
                    }
                case .startNextPhase:
                    return .send(.focus(.startNextPhaseTapped))

                case .requestDashboard:
                    return syncWatchStats(isPro: state.subscriptionState.isPro)

                case .requestSession:
                    return pushWatchSessionSnapshot(from: state, publishContext: true)
                }

            // MARK: - Watch State Bridge (iOS → Watch)

            case .focus(.timerTicked):
                // Throttle to 1Hz: only send when a full second of elapsed time has passed.
                // State transitions (pause/resume/stop/phaseCompleted) bypass this guard
                // and send immediately via their own dedicated cases below.
                let currentElapsed = state.focus.elapsedSeconds
                let lastSent = state.lastWatchSentElapsed
                // Elapsed is per-phase and restarts at 0 on every phase/session
                // boundary; without the wrap check the throttle stays silent for
                // the PREVIOUS phase's full duration after each boundary (#785 —
                // the watch froze at 0:00 through auto-started breaks and for the
                // first half hour of the next session).
                let elapsedWrapped = currentElapsed < lastSent
                guard elapsedWrapped || currentElapsed - lastSent >= 1.0 else { return .none }
                state.lastWatchSentElapsed = currentElapsed
                let watchState = WatchSessionState(from: state.focus)
                // A phase the watch has not seen yet (auto-advance, fresh start)
                // must also publish applicationContext: sendMessage alone only
                // lands when the watch is reachable this instant.
                let phaseChanged = state.lastWatchSentPhase != state.focus.phase
                state.lastWatchSentPhase = state.focus.phase
                return .run { [watchClient, watchState, phaseChanged] _ in
                    await watchClient.sendSessionState(watchState, phaseChanged)
                }

            case .focus(.startTapped):
                // A locked mode blocked the start (#1133).
                if state.focus.showPaywall { state.paywall.reason = .focusMode }
                // Phone-initiated start: push the fresh session immediately
                // with context so the watch leaves idle/waiting even if the
                // first tick races its reachability (#785).
                state.lastWatchSentElapsed = -1
                state.lastWatchSentPhase = nil
                return pushWatchSessionSnapshot(from: state, publishContext: true)

            case .focus(.phaseCompleted):
                var watchState = WatchSessionState(from: state.focus)
                watchState.isPhaseTransition = true
                return .run { [watchClient, watchState] _ in
                    await watchClient.sendSessionState(watchState, true)
                }

            case .focus(.pauseTapped), .focus(.resumeTapped),
                 .focus(.externalPauseApplied), .focus(.externalResumeApplied):
                let watchState = WatchSessionState(from: state.focus)
                return .run { [watchClient, watchState] _ in
                    await watchClient.sendSessionState(watchState, true)
                }

            case .focus(.waitingForNextPhase):
                // The tick loop is suspended during the hold, so this is the only trigger
                // that will push a watch state update when autoStart is OFF. Without this,
                // the watch never learns the engine entered the waiting state.
                let watchState = WatchSessionState(from: state.focus)
                let pushToWatch: Effect<Action> = .run { [watchClient, watchState] _ in
                    await watchClient.sendSessionState(watchState, true)
                }
                guard let button = state.pendingNotificationAction else { return pushToWatch }
                state.pendingNotificationAction = nil
                return .merge(pushToWatch, .send(.notificationActionReceived(button)))

            case .focus(.startNextPhaseTapped):
                // The phone is leaving the waiting hold — push fresh state so the watch
                // transitions away from the waiting view immediately.
                let watchState = WatchSessionState(from: state.focus)
                return .run { [watchClient, watchState] _ in
                    await watchClient.sendSessionState(watchState, true)
                }

            case .focus(.stopTapped), .focus(.sessionCompleted):
                state.pendingNotificationAction = nil
                state.lastWatchSentElapsed = -1
                state.lastWatchSentPhase = nil
                let watchState = WatchSessionState(from: state.focus)
                return .merge(
                    .run { [watchClient, watchState] _ in
                        await watchClient.sendSessionState(watchState, true)
                    },
                    { () -> Effect<Action> in
                        if case .focus(.sessionCompleted) = action {
                            // Task refresh after session completion is handled by the
                            // .focus(.delegate(.sessionPersisted)) path below — which fires
                            // reliably once the session is actually saved and has the
                            // correct pomodoro counts. Do not send .tasks(.onAppear) here:
                            // that path is guarded by hasLoadedData and would no-op anyway.
                            //
                            // Analytics refresh and Watch stats are sent from
                            // .focus(.delegate(.sessionPersisted)) so they read committed data.
                            let isPro = state.subscriptionState.isPro
                            let streakBookkeeping = Self.streakBookkeepingEffect(
                                isPro: isPro,
                                persistence: persistence
                            )
                            // A completed session skips today's reminder (#223, #1119).
                            let dailyReminderReschedule = dailyReminderPlanEffect(state, focusedToday: true)
                            // Weekly recap cascade (#735): refresh Sunday's copy.
                            let weeklyRecapRefresh = Self.rescheduleWeeklyRecapIfEnabled(
                                enabled: UserDefaults.standard.bool(forKey: "streak.weeklyRecap.enabled"),
                                persistence: persistence,
                                notificationClient: notificationClient
                            )
                            return Effect<Action>.merge(
                                streakBookkeeping,
                                dailyReminderReschedule,
                                weeklyRecapRefresh
                            )
                        }
                        // stopTapped: refresh analytics so the dashboard reflects the abandoned session
                        return .send(.analytics(.refresh))
                    }()
                )

            // MARK: - Watch Tasks Bridge (iOS → Watch)

            case .tasks(.undoTimerExpired),
                 .tasks(.taskScheduledForToday),
                 .tasks(.planTasksReordered):
                return pushTasksToWatch(state)

            // MARK: - Cross-feature: Tasks → Focus

            case .tasks(.tasksLoaded):
                state.focus.availableTasks = state.tasks.tasks
                if let pendingTaskID = state.pendingDeepLinkTaskID {
                    state.pendingDeepLinkTaskID = nil
                    if state.tasks.tasks[id: pendingTaskID] != nil {
                        return .merge(
                            pushTasksToWatch(state),
                            .send(.tasks(.taskTapped(pendingTaskID)))
                        )
                    }
                }
                if state.pendingExternalStartModeID != nil || state.pendingExternalStartTaskID != nil {
                    let requestedModeID = state.pendingExternalStartModeID
                    let requestedTaskID = state.pendingExternalStartTaskID
                    let timerStart = state.pendingExternalStartTimerStart
                    let timerEnd = state.pendingExternalStartTimerEnd
                    
                    state.pendingExternalStartModeID = nil
                    state.pendingExternalStartTaskID = nil
                    state.pendingExternalStartTimerStart = nil
                    state.pendingExternalStartTimerEnd = nil
                    
                    return .merge(
                        pushTasksToWatch(state),
                        startFromExternalRequest(&state, requestedModeID, requestedTaskID, timerStart, timerEnd, false)
                    )
                }
                return pushTasksToWatch(state)

            case .tasks(.startFocusOnTask(let taskID)):
                if let task = state.tasks.tasks[id: taskID] {
                    state.selectedTab = .focus
                    return .merge(
                        .send(.focus(.linkTask(taskID, task.title, task.energyLevel.icon))),
                        .send(.focus(.startTapped()))
                    )
                }
                return .none

            // #992 S3: a calendar-gap chip launches a Time Block sized to
            // the gap (the reducer already clamps custom duration 1…480).
            case .tasks(.delegate(.startFocusFromGap(let taskID, _, let minutes))):
                if let task = state.tasks.tasks[id: taskID] {
                    state.selectedTab = .focus
                    return .concatenate(
                        .send(.focus(.modeSelected(.timeBlock))),
                        .send(.focus(.customDurationChanged(minutes))),
                        .send(.focus(.linkTask(taskID, task.title, task.energyLevel.icon))),
                        .send(.focus(.startTapped()))
                    )
                }
                return .none

            // MARK: - Settings: paywall

            case .settings(.upgradeTapped):
                state.paywall.reason = .general
                state.focus.showPaywall = true
                return .send(.paywall(.appeared))

            case .settings(.paywallDismissed):
                state.focus.showPaywall = false
                return .none

            case .settings(.retryAppleCloudSyncTapped):
                guard state.settings.canAppleCloudSync else { return .none }
                state.settings.isRetryingAppleCloudSync = true
                AppGroupDefaults.lastAppleCloudActivationError = nil
                state.lastSyncedCapabilities = nil
                return .merge(
                    applySubscriptionUpdate(state.subscriptionState, state: &state),
                    .run { send in
                        try? await Task.sleep(for: .seconds(4))
                        await send(.settings(.appleCloudSyncRetryFinished(
                            status: AppGroupDefaults.syncStatus,
                            error: AppGroupDefaults.lastAppleCloudActivationError
                        )))
                    }
                )

            case .analytics(.paywallRequested(let reason)):
                state.paywall.reason = reason
                state.focus.showPaywall = true
                return .send(.paywall(.appeared))

            // MARK: - Settings: propagate config changes to active focus session

            case .settings(.settingsSaved):
                // Build a FocusConfig from current settings state and push it to the
                // FocusFeature so any active Pomodoro/TimeBlock timer updates in real-time.
                let s = state.settings
                let updatedConfig = FocusConfig(
                    pomodoroDuration: TimeInterval(s.pomodoroDurationMinutes * 60),
                    shortBreakDuration: TimeInterval(s.shortBreakMinutes * 60),
                    longBreakDuration: TimeInterval(s.longBreakMinutes * 60),
                    pomodorosPerCycle: s.pomodorosPerCycle,
                    autoStartBreaks: s.autoStartBreaks,
                    autoStartWork: s.autoStartWork,
                    defaultBlockDuration: TimeInterval(s.blockDurationMinutes * 60),
                    blockMidpointCheckIn: s.blockMidpointCheckIn,
                    flowtimeMinSessionMinutes: s.flowtimeMinMinutes,
                    flowtimeShowBreakSuggestion: true,
                    soundEnabled: s.soundEnabled,
                    hapticEnabled: s.hapticEnabled,
                    keepScreenOn: s.keepScreenOn
                )
                return .send(.focus(.configUpdated(updatedConfig)))

            // MARK: - Settings: hydrate persisted config into focus at launch

            case .settings(.preferencesLoaded(let snapshot)):
                // Launch-time hydration: the settings load triggered by
                // .appLaunched lands here and pushes the persisted durations
                // into the Focus stage so a fresh session uses the saved times.
                return .send(.focus(.configUpdated(snapshot.focusConfig)))

            // MARK: - Settings: theme sync phone → watch (#533)

            case .settings(.themeChanged):
                // Push the newly-selected theme to the Apple Watch so its accents
                // resolve via AppTheme.named(_:). Theme changes are rare user
                // events; the watch is idempotent and ignores unchanged names.
                let themeName = state.settings.themeName
                return .run { [watchClient] _ in
                    await watchClient.sendTheme(themeName)
                }

            case .settings(.metricsOptInLoaded(let hasAccount, let optIn)):
                state.cachedUser?.metricsOptIn = optIn
                return .run { [watchClient] _ in
                    guard watchClient.isSupported() else { return }
                    await watchClient.sendMetricsOptInState(hasAccount, optIn, nil)
                }

            case .settings(.metricsOptInUpdateResponse(.success(let user))):
                state.cachedUser?.metricsOptIn = user.metricsOptIn
                let hasAccount = state.settings.hasBackendAccount
                return .run { [persistence, watchClient] _ in
                    if var cached = try? await persistence.fetchCachedUser() {
                        cached.metricsOptIn = user.metricsOptIn
                        try? await persistence.saveCachedUser(cached)
                    }
                    guard watchClient.isSupported() else { return }
                    await watchClient.sendMetricsOptInState(hasAccount, user.metricsOptIn, nil)
                }

            case .settings(.metricsOptInUpdateResponse(.failure)):
                let hasAccount = state.settings.hasBackendAccount
                let optIn = state.settings.metricsOptIn
                let err = state.settings.metricsOptInError
                return .run { [watchClient] _ in
                    guard watchClient.isSupported() else { return }
                    await watchClient.sendMetricsOptInState(hasAccount, optIn, err)
                }

            case .settings(.weeklyRecapToggled):
                let enabled = state.settings.weeklyRecapEnabled
                return .run { [notificationClient, persistence] send in
                    guard enabled else {
                        await notificationClient.cancelWeeklyRecap()
                        return
                    }
                    guard await Self.ensureNotificationAuthorized(notificationClient: notificationClient) else {
                        await send(.settings(.weeklyRecapAuthorizationDenied))
                        return
                    }
                    await Self.scheduleWeeklyRecapNow(
                        persistence: persistence,
                        notificationClient: notificationClient
                    )
                }

            case .settings(.dailyReminderToggled), .settings(.dailyReminderTimeChanged):
                let enabled = state.settings.dailyReminderEnabled
                return .run { [notificationClient] send in
                    if enabled {
                        let status = await notificationClient.authorizationStatus()
                        switch status {
                        case .notDetermined:
                            _ = await notificationClient.requestAuthorization()
                            UserDefaults.standard.set(true, forKey: "pepinillo.hasRequestedNotificationPermission")
                            let updated = await notificationClient.authorizationStatus()
                            #if os(iOS)
                            let isAuthorized = updated == .authorized || updated == .provisional || updated == .ephemeral
                            #else
                            let isAuthorized = updated == .authorized || updated == .provisional
                            #endif
                            guard isAuthorized else {
                                await send(.settings(.notificationAuthorizationDenied))
                                return
                            }
                        case .authorized, .provisional, .ephemeral:
                            break
                        default:
                            await send(.settings(.notificationAuthorizationDenied))
                            return
                        }
                        // Plan from the reducer's current state (#1119): tasks, focus
                        // and streak decide each day's copy.
                        await send(.dailyReminderPlanRequested)
                    } else {
                        await notificationClient.cancelDailyReminder()
                    }
                }

            // MARK: - Day Change

            case .dayChanged:
                // Forward to focus for its own day-change logic and also refresh the
                // task list so recurring tasks are regenerated for the new day.
                return .merge(
                    .send(.focus(.dayChanged)),
                    .send(.tasks(.refresh)),
                    syncWatchStats(isPro: state.subscriptionState.isPro)
                )

            // MARK: - Handoff

            case .handoffFocusReceived(let modeID, let isRunning, _):
                if let mode = FocusMode(rawValue: modeID) {
                    state.selectedTab = .focus
                    var effects: [Effect<Action>] = [.send(.focus(.modeSelected(mode)))]
                    if isRunning && !state.focus.isRunning {
                        effects.append(.send(.focus(.startTapped())))
                    }
                    return .concatenate(effects)
                }
                state.selectedTab = .focus
                return .none

            case .handoffAnalyticsReceived:
                state.selectedTab = .dashboard
                return .none

            case .tasks(.addTaskTapped),
                 .tasks(.taskCompleted),
                 .tasks(.setTaskCompleted),
                 .tasks(.undoCompleteTask),
                 .tasks(.taskDeleted),
                 .tasks(.undoDeleteTask),
                 .tasks(.remindersImported),
                 .tasks(.detail(.presented(.delegate(.taskDeleted)))),
                 .tasks(.detail(.presented(.delegate(.taskCompletionChanged)))):
                // Keep focus task list in sync after mutations
                state.focus.availableTasks = state.tasks.tasks
                state.focus.dropAnsweredTaskPrompts()
                return pushTasksToWatch(state)

            case .focus(.delegate(.sessionPersisted)):
                // Single explicit refresh path for session events. cancelInFlight ensures
                // that when taskProgressChanged fires just before sessionPersisted (final
                // pomodoro), only one fetch runs — the second cancels the first.
                //
                // Also refresh analytics dashboard and push full Watch stats here so both
                // reads happen after saveSession has committed (FIX 1 + FIX 3).
                return .merge(
                    sessionEventRefreshEffects(&state),
                    sessionReviewGate(journalClosed: false)
                )

            case .focus(.journal(.dismiss)), .focus(.journal(.presented(.saved))):
                return sessionReviewGate(journalClosed: true)

            case .focus(.delegate(.taskProgressChanged)):
                // Same refresh path as sessionPersisted (deduped via cancelInFlight);
                // no review gate — task edits are not session completions.
                return sessionEventRefreshEffects(&state)

            case .focus(.delegate(.taskCompletionChanged(let id, let isCompleted))):
                // Same path as Plan: undo, reminders, sync and Watch follow (#1137).
                return .send(.tasks(.setTaskCompleted(id, isCompleted)))

            case .tasks(.delegate(.showPaywall)):
                state.paywall.reason = .general
                state.focus.showPaywall = true
                return .send(.paywall(.appeared))

            case .tasks(.delegate(.showTaskLimitPaywall)):
                state.paywall.reason = .taskLimit
                state.focus.showPaywall = true
                return .send(.paywall(.appeared))

            case .focus(.paywallTapped):
                state.paywall.reason = .general
                state.focus.showPaywall = true
                return .send(.paywall(.appeared))

            case .focus(.modeSelected):
                // FocusFeature opens the paywall itself for a locked mode (#1133).
                if state.focus.showPaywall { state.paywall.reason = .focusMode }
                return .none

            case .focus, .tasks, .analytics, .settings, .paywall:
                return .none
            }
        }
        .ifLet(\.$calendar, action: \.calendar) {
            CalendarFeature()
        }
        .ifLet(\.$auth, action: \.auth) {
            AuthFeature()
        }
        .ifLet(\.$profile, action: \.profile) {
            ProfileFeature()
        }
        .ifLet(\.$emailVerification, action: \.emailVerification) {
            EmailVerificationFeature()
        }
        .ifLet(\.$rcLink, action: \.rcLink) {
            RcLinkFeature()
        }
        // Daily reminder (#1119): its copy depends on today's tasks, so any
        // change to them — and every foreground — re-plans the window.
        Reduce { state, action in
            switch action {
            case .dailyReminderPlanRequested,
                 .appBecameActive,
                 .tasks(.tasksLoaded),
                 .tasks(.addTaskTapped),
                 .tasks(.setTaskCompleted),
                 .tasks(.undoCompleteTask),
                 .tasks(.taskDeleted),
                 .tasks(.undoDeleteTask),
                 .tasks(.taskScheduledForToday),
                 .tasks(.taskPlannedDateChanged),
                 .tasks(.undoParsedDateTask):
                return dailyReminderPlanEffect(state)
            default:
                return .none
            }
        }
    }

    // MARK: - Daily reminder

    /// Re-plans the rolling daily reminder window (#1119) from the tasks in
    /// state, today's focus and the protected streak. `focusedToday` forces
    /// "active today" when a session just completed and may not be counted yet.
    private func dailyReminderPlanEffect(_ state: State, focusedToday: Bool = false) -> Effect<Action> {
        guard state.settings.dailyReminderEnabled, state.tasks.hasLoadedData else { return .none }
        let hour = state.settings.dailyReminderHour
        let minute = state.settings.dailyReminderMinute
        let isPro = state.subscriptionState.isPro
        let tasks = state.tasks.tasks.map { task in
            DailyReminderTask(
                plannedDate: task.plannedDate,
                dueDate: task.dueDate,
                scheduledForToday: task.scheduledForToday,
                isCompleted: task.isCompleted,
                completedAt: task.completedAt
            )
        }
        return .run { [persistence, notificationClient] _ in
            let now = Date.now
            let sessionsToday = (try? await persistence.fetchDailyStats(now))?.sessionsCompleted ?? 0
            let allStats = (try? await persistence.fetchDailyStatsRange(Date.distantPast, now)) ?? []
            let streak = StreakProtectionService.computeProtectedStreak(
                history: allStats,
                isPro: isPro
            ).days
            let occurrences = DailyReminderPlanner.occurrences(
                now: now,
                hour: hour,
                minute: minute,
                tasks: tasks,
                focusedToday: focusedToday || sessionsToday > 0,
                streakDays: streak
            )
            await notificationClient.scheduleDailyReminders(occurrences)
        }
        .cancellable(id: CancelID.dailyReminderPlan, cancelInFlight: true)
    }

    // MARK: - Watch stats

    /// Push timer/complication stats (`sendStats`) and dashboard payload (#236).
    private func syncWatchStats(isPro: Bool) -> Effect<Action> {
        .run { [watchClient, persistence] _ in
            guard let stats = try? await persistence.fetchDailyStats(Date.now) else { return }
            let tasks = (try? await persistence.fetchTasks()) ?? []
            // S7 (#991) + #1028: today's work is the active «Hoy» tasks plus the
            // ones completed today — the same rule as the watch list and its
            // Tasks complication (`TaskPlanning.isTodaysWork`).
            let now = Date.now
            let startOfDay = Calendar.current.startOfDay(for: now)
            let todayTasks = tasks.filter { dto in
                TaskPlanning.isActiveToday(
                    plannedDate: dto.plannedDate,
                    dueDate: dto.dueDate,
                    scheduledForToday: dto.scheduledForToday,
                    isCompleted: dto.isCompleted,
                    now: now
                )
            }
            let completedToday = tasks.filter { dto in
                TaskPlanning.isCompletedToday(
                    isCompleted: dto.isCompleted,
                    completedAt: dto.completedAt,
                    plannedDate: dto.plannedDate,
                    scheduledForToday: dto.scheduledForToday,
                    now: now
                )
            }
            let sessions = (try? await persistence.fetchSessions(startOfDay, Date.now)) ?? []
            let longestMinutes = sessions.map { Int($0.actualDuration) / 60 }.max() ?? 0
            let allStats = (try? await persistence.fetchDailyStatsRange(Date.distantPast, Date.now)) ?? []
            let streakResult = StreakProtectionService.computeProtectedStreak(
                history: allStats,
                isPro: isPro
            )
            await watchClient.sendStats(
                stats.totalFocusMinutes,
                stats.sessionsCompleted,
                streakResult.days
            )
            let dashStats = WatchDashboardStats(
                todayMinutes: stats.totalFocusMinutes,
                sessionsCompleted: stats.sessionsCompleted,
                tasksCompleted: completedToday.count,
                // #1028: the total is today's work, finished included — the
                // active count alone drops to 0 as tasks complete («3/0»).
                tasksTotal: todayTasks.count + completedToday.count,
                streakDays: streakResult.days,
                pomodoroMinutes: stats.pomodoroMinutes,
                flowtimeMinutes: stats.flowtimeMinutes,
                timeBlockMinutes: stats.timeBlockMinutes,
                stopwatchMinutes: stats.stopwatchMinutes,
                longestSessionMinutes: longestMinutes
            )
            await watchClient.sendDashboardStats(dashStats)
        }
    }

    // MARK: - Retention helpers (#734/#735)

    /// Milestone overlay / record routing for a just-completed session.
    /// Post-session streak bookkeeping (#734): milestone overlay first (a record
    /// landing on a milestone day only consumes the latch — one celebration at a
    /// time), otherwise the record routes into the journal sheet or the 8 s
    /// banner via FocusFeature. Since the celebrations unlock, this also fires
    /// firstSession / total-session / personal-best overlays (latches in
    /// UserDefaults keep each one once-ever or once-per-threshold).
    private static func processSessionCompletionStreak(
        days: Int,
        history: [DailyStatsDTO],
        allTimeSessions: Int,
        longestTodayMinutes: Int,
        persistence: PersistenceClient,
        send: Send<Action>
    ) async {
        let recordEnabled = UserDefaults.standard.object(
            forKey: "streak.record.enabled"
        ) as? Bool ?? true
        let previousBest = StreakRecordCelebration.previousBestExcludingToday(
            from: history,
            todayStart: Calendar.current.startOfDay(for: .now)
        )
        let latch = UserDefaults.standard.integer(forKey: "streak.record.celebratedBest")
        let isRecord = StreakRecordCelebration.isEligible(
            currentStreak: days,
            previousBest: previousBest,
            lastCelebrated: latch,
            enabled: recordEnabled
        )

        // Personal-best latch: seed silently with the true all-time best the
        // first time an existing user completes a session, so nobody ever
        // celebrates a false record after updating.
        let bestKey = "celebration.lastBestMinutes"
        var bestLatch = UserDefaults.standard.integer(forKey: bestKey)
        if bestLatch == 0, allTimeSessions > 1 {
            let allSessions = (try? await persistence.fetchSessions(Date.distantPast, Date.now)) ?? []
            bestLatch = allSessions.map { Int($0.actualDuration) / 60 }.max() ?? 0
            UserDefaults.standard.set(bestLatch, forKey: bestKey)
        }

        let milestone = CelebrationMilestone.detect(
            allTimeSessions: allTimeSessions,
            streakDays: days,
            longestTodayMinutes: longestTodayMinutes,
            bestMinutesLatch: bestLatch,
            sessionCountLatch: UserDefaults.standard.integer(forKey: "celebration.lastSessionCount"),
            firstSessionLatch: UserDefaults.standard.bool(forKey: "celebration.firstSession")
        )

        // Persist the latches for whatever fired (before presenting, so a
        // crash mid-celebration can never re-fire it).
        switch milestone {
        case .firstSession:
            UserDefaults.standard.set(true, forKey: "celebration.firstSession")
        case .sessionCount:
            let threshold = CelebrationMilestone.sessionThresholds
                .last { allTimeSessions >= $0 } ?? 0
            UserDefaults.standard.set(threshold, forKey: "celebration.lastSessionCount")
        case .personalBest(let minutes):
            UserDefaults.standard.set(minutes, forKey: bestKey)
        default:
            break
        }

        if let milestone {
            await send(.celebrationTriggered(milestone))
            if isRecord {
                UserDefaults.standard.set(days, forKey: "streak.record.celebratedBest")
            }
        } else if isRecord {
            UserDefaults.standard.set(days, forKey: "streak.record.celebratedBest")
            await send(.focus(.streakRecordAchieved(newBest: days, previousBest: previousBest)))
        }
    }

    /// Milestone overlay + record routing evaluation for a completed session.
    private static func streakBookkeepingEffect(
        isPro: Bool,
        persistence: PersistenceClient
    ) -> Effect<Action> {
        .run { [persistence] send in
            let allStats = (try? await persistence.fetchDailyStatsRange(Date.distantPast, Date.now)) ?? []
            let days = StreakProtectionService.computeProtectedStreak(
                history: allStats,
                isPro: isPro
            ).days
            let allTimeSessions = allStats.reduce(0) { $0 + $1.sessionsCompleted }
            let startOfDay = Calendar.current.startOfDay(for: .now)
            let todaySessions = (try? await persistence.fetchSessions(startOfDay, Date.now)) ?? []
            let longestTodayMinutes = todaySessions.map { Int($0.actualDuration) / 60 }.max() ?? 0
            await Self.processSessionCompletionStreak(
                days: days,
                history: allStats,
                allTimeSessions: allTimeSessions,
                longestTodayMinutes: longestTodayMinutes,
                persistence: persistence,
                send: send
            )
        }
    }

    /// Shared authorization gate for notification-backed features. Requests
    /// permission on `.notDetermined`; returns false when the app may not post.
    private static func ensureNotificationAuthorized(
        notificationClient: NotificationClient
    ) async -> Bool {
        let status = await notificationClient.authorizationStatus()
        switch status {
        case .notDetermined:
            _ = await notificationClient.requestAuthorization()
            UserDefaults.standard.set(true, forKey: "pepinillo.hasRequestedNotificationPermission")
            let updated = await notificationClient.authorizationStatus()
            #if os(iOS)
            return updated == .authorized || updated == .provisional || updated == .ephemeral
            #else
            return updated == .authorized || updated == .provisional
            #endif
        case .authorized, .provisional, .ephemeral:
            return true
        default:
            return false
        }
    }

    /// Computes the week (last 7 rolling days, same aggregate the Dashboard uses)
    /// and schedules the next Sunday's recap with fresh content. No-op when the
    /// toggle is off.
    private static func rescheduleWeeklyRecapIfEnabled(
        enabled: Bool,
        persistence: PersistenceClient,
        notificationClient: NotificationClient
    ) -> Effect<Action> {
        .run { _ in
            guard enabled else { return }
            await Self.scheduleWeeklyRecapNow(persistence: persistence, notificationClient: notificationClient)
        }
    }

    private static func scheduleWeeklyRecapNow(
        persistence: PersistenceClient,
        notificationClient: NotificationClient
    ) async {
        let weekAgo = Calendar.current.date(byAdding: .day, value: -7, to: .now) ?? .distantPast
        let week = (try? await persistence.fetchDailyStatsRange(weekAgo, .now)) ?? []
        let minutes = week.reduce(0) { $0 + $1.totalFocusMinutes }
        let sessions = week.reduce(0) { $0 + $1.sessionsCompleted }
        await notificationClient.scheduleWeeklyRecap(minutes: minutes, sessionCount: sessions)
    }

    // MARK: - Subscription helpers

    /// Shared handler for `subscriptionStateLoaded` and `subscriptionUpdated`
    /// (issue #78). Both actions previously carried the same propagate+sync
    /// logic copy-pasted; when they arrived in quick succession (the common
    /// case at launch), the full reconcile/sync pipeline ran twice on the
    /// foreground critical path.
    ///
    /// Propagation of Pro flags always runs. The soft sync only runs when the
    /// capabilities actually changed since the last sync (`lastSyncedCapabilities`).
    /// Shared refresh effects for session/task mutation events (tasks list,
    /// analytics dashboard, Watch stats push).
    private func sessionEventRefreshEffects(_ state: inout State) -> Effect<Action> {
        .merge(
            .run { [persistence] send in
                let items = try await persistence.fetchTasks()
                await send(.tasks(.tasksLoaded(items.map { TaskListFeature.TaskItemState.from($0) })))
            }
            .cancellable(id: CancelID.sessionTaskRefresh, cancelInFlight: true),
            .send(.analytics(.refresh)),
            syncWatchStats(isPro: state.subscriptionState.isPro)
        )
    }

    /// Milestone review prompt (#979, parity with Android #716): after 3
    /// completed sessions, once per device. Only natural completions count
    /// (wasCompleted in the store); >= threshold also catches existing users
    /// after update. The flag lives in defaults — no SwiftData schema change.
    /// The journal opens as the session is saved, so with it on the prompt waits
    /// until it closes instead of covering what the user is writing.
    private func sessionReviewGate(journalClosed: Bool) -> Effect<Action> {
        .run { [persistence, reviewClient] _ in
            guard !AppGroupDefaults.reviewRequestedMilestone else { return }
            if !journalClosed {
                guard try await !persistence.fetchPreferences().showJournalAfterSession else { return }
            }
            let sessions = try await persistence.fetchSessions(.distantPast, Date.now)
            guard sessions.filter(\.wasCompleted).count >= ReviewPrompt.completedSessionsThreshold else { return }
            AppGroupDefaults.reviewRequestedMilestone = true
            await reviewClient.requestReview()
        }
    }

    private func applySubscriptionUpdate(_ sub: SubscriptionState, state: inout State) -> Effect<Action> {
        #if DEBUG
        let effectiveSub = DemoDataSeeder.shouldSimulatePro ? .pepinilloPlus : sub
        #else
        let effectiveSub = sub
        #endif
        let wasPro = state.subscriptionState.isPro
        state.subscriptionState = effectiveSub
        let isPro = effectiveSub.isPro
        let canSync = effectiveSub.isEverywhere
        state.focus.isProUser = isPro
        state.settings.isProUser = isPro
        state.analytics.isProUser = isPro
        state.tasks.isProUser = isPro
        AppGroupDefaults.userCapabilities = effectiveSub.capabilities
        AppGroupDefaults.subscriptionTierIdentifier = effectiveSub.canonicalTierIdentifier
        if let expirationDate = effectiveSub.expirationDate { AppGroupDefaults.subscriptionExpirationDate = expirationDate }
        else if !effectiveSub.capabilities.backendSync { AppGroupDefaults.subscriptionExpirationDate = nil }
        AppGroupDefaults.isProUser = isPro
        AppGroupDefaults.canBackendSync = canSync
        AppGroupDefaults.canAppleCloudSync = effectiveSub.capabilities.appleCloudSync && !effectiveSub.capabilities.backendSync
        if isPro { state.focus.showPaywall = false }

        if wasPro && !isPro && !state.focus.selectedMode.isFreeTier {
            state.focus.selectedMode = .pomodoro
            state.focus.modeIcon = FocusMode.pomodoro.systemImage
            AppGroupDefaults.widgetSelectedMode = FocusMode.pomodoro.rawValue
        }

        let persistProFlag = Effect<Action>.run { [persistence] _ in
            var prefs = try await persistence.fetchPreferences()
            prefs.isProUser = isPro
            try await persistence.savePreferences(prefs)
        }

        // #976: push the Pepinillo+ flag to the watch — the App Group mirror
        // (above) only shares within the phone itself, so the watch needs the
        // flag over WatchConnectivity. Idempotent: sent on every subscription
        // update and on the dedupe path too (capabilities unchanged ≠ premium
        // unchanged).
        let pushPremiumToWatch = Effect<Action>.run { [watchClient] _ in
            guard watchClient.isSupported() else { return }
            await watchClient.sendPremiumState(isPro)
        }

        // Dedupe: skip the expensive soft sync when capabilities are unchanged
        // since the last run. Both subscription actions commonly arrive together
        // at launch with the same capabilities.
        let capabilities = effectiveSub.capabilities
        guard state.lastSyncedCapabilities != capabilities else {
            appLaunchLogger.info("Soft sync skipped — capabilities unchanged (issue #78 dedupe)")
            return .merge(persistProFlag, pushPremiumToWatch)
        }
        state.lastSyncedCapabilities = capabilities

        return .merge(
            persistProFlag,
            pushPremiumToWatch,
            .run { send in
                try? await Task.sleep(for: .seconds(3))
                let start = Date.now
                await syncModeClient.reconcile(capabilities)
                if capabilities.backendSync, await keychain.hasTokens() {
                    try? await syncClient.syncAll()
                    await webSocketClient.connect()
                } else {
                    webSocketClient.disconnect()
                }
                WidgetCenter.shared.reloadTimelines(ofKind: "FocusHomeScreenWidget")
                WidgetCenter.shared.reloadTimelines(ofKind: "FocusLockScreenWidget")
                WidgetCenter.shared.reloadTimelines(ofKind: "TasksHomeScreenWidget")
                appLaunchLogger.info("Soft sync finished in \(Date.now.timeIntervalSince(start), privacy: .public)s")
                // Reconcile may swap the active store (local → CloudKit); refresh the task
                // list so in-memory state reflects the now-active container.
                await send(.tasks(.refresh))
            }
            .cancellable(id: CancelID.softSync, cancelInFlight: true)
        )
    }

    // MARK: - RevenueCat identity (#197, #217)

    /// Links RevenueCat to the backend user id after any successful auth path.
    ///
    /// Returns the post-login `SubscriptionState` into the reducer via
    /// `subscriptionStateLoaded` so soft-sync / WebSocket connect run only after
    /// identity linkage completes (avoids racing purchase identity with sync).
    private func linkSubscriptionIdentity(_ userID: String) -> Effect<Action> {
        .run { [subscriptionClient] send in
            do {
                let sub = try await subscriptionClient.logIn(userID)
                await send(.subscriptionStateLoaded(sub))
            } catch {
                // Do not demote on identity-link failure — keep cached entitlement.
                appLaunchLogger.error("RevenueCat logIn failed for identity link")
            }
        }
    }

    // MARK: - Session cleanup (shared sign-out path)

    /// Single source of truth for tearing down a signed-in session.
    ///
    /// Previously this cleanup logic was copy-pasted across five entry points
    /// (`signOutTapped`, `deleteAccountTapped`, `tokenRefreshFailed`,
    /// `appleCredentialStateChecked` unauthorized, and `profile(.signedOut)`)
    /// with materially different behavior — several paths leaked tokens, cached
    /// user, RevenueCat identity, or AI report cache, and `tokenRefreshFailed`
    /// was dead code that was never even dispatched (#194, #195).
    ///
    /// - Parameters:
    ///   - wipeLocalUserData: When `true` (account deletion), also deletes all
    ///     local tasks/sessions/stats so the next user starts clean (#193).
    ///   - notifyBackendLogout: When `true` (explicit sign-out), revokes the
    ///     refresh token on the backend. Skipped for expiry/revoke paths where
    ///     the backend session is already invalid.
    ///   - dismissProfile: When `true`, dismisses the profile sheet if present.
    private func performSignOutCleanup(
        _ state: inout State,
        wipeLocalUserData: Bool = false,
        notifyBackendLogout: Bool = false,
        dismissProfile: Bool = false
    ) -> Effect<Action> {
        // Clear in-memory auth state synchronously so the UI flips immediately.
        state.cachedUser = nil
        state.appleUserID = nil
        state.displayName = nil
        state.userEmail = nil
        state.settings.hasBackendAccount = false
        state.settings.metricsOptIn = false
        state.settings.isUpdatingMetricsOptIn = false
        state.settings.metricsOptInError = nil
        if dismissProfile { state.profile = nil }
        webSocketClient.disconnect()
        return .run { [keychain, apiClient, persistence, subscriptionClient, spotlightClient, watchClient] _ in
            if watchClient.isSupported() {
                await watchClient.sendMetricsOptInState(false, false, nil)
            }
            if notifyBackendLogout, let refreshToken = await keychain.loadRefreshToken() {
                try? await apiClient.logout(LogoutRequest(refreshToken: refreshToken))
            }
            try? await keychain.deleteTokens()
            try? await persistence.deleteCachedUser()
            var prefs = try await persistence.fetchPreferences()
            prefs.appleUserID = nil
            prefs.displayName = nil
            prefs.userEmail = nil
            prefs.appleAuthorizationCode = nil
            try await persistence.savePreferences(prefs)
            if wipeLocalUserData {
                // Full PII wipe for account deletion — orphaned local data must not
                // survive the user who created it (App Store 5.1.1(v)).
                try? await persistence.deleteAllTasks()
                try? await persistence.deleteAllSessions()
                try? await persistence.deleteAllStats()
                // S1: deindex Spotlight too — deleted tasks stayed searchable
                // system-wide with visible titles. Plain sign-out keeps local
                // data (and its valid index); only the wipe path deindexes.
                try? await spotlightClient.deleteAll()
            }
            AIReportFeature.clearAllCachedReports()
            await subscriptionClient.logOut()
        }
    }
}

// MARK: - WatchSessionState factory from FocusFeature.State

extension WatchSessionState {
    init(from focusState: FocusFeature.State, isPhaseTransition: Bool = false) {
        let activeMode = focusState.activeMode ?? focusState.selectedMode

        // During a waiting hold, derive the break/long-break flags from the PENDING
        // next phase so the watch CTA label ("Start break" / "Start long break" /
        // "Start focus") reflects what's about to start, not the phase just completed.
        let phaseForFlags: FocusPhase = focusState.isWaitingForNextPhase
            ? (focusState.pendingNextPhase ?? focusState.phase)
            : focusState.phase
        // The engine preserves the timed phase across pauses (isPaused is the
        // only pause signal), so `.paused` never reaches here — a paused break
        // correctly maps to break flags. Written exhaustively: leaving `.paused`
        // in a "false" arm would silently re-break this if it ever recurred.
        let isBreak: Bool
        let isLongBreak: Bool
        switch phaseForFlags {
        case .shortBreak, .flowBreak:            isBreak = true;  isLongBreak = false
        case .longBreak:                         isBreak = true;  isLongBreak = true
        case .work, .flow, .block, .freeform,
             .idle:                              isBreak = false; isLongBreak = false
        case .paused:
            assertionFailure("Engine emitted .paused as a timed phase — it must preserve the timed phase across pauses")
            isBreak = false; isLongBreak = false
        }
        self.init(
            isActive:         focusState.isRunning,
            isPaused:         focusState.isPaused,
            modeID:           activeMode.rawValue,
            displayTime:      focusState.displayTime,
            phaseLabel:       focusState.phaseLabel,
            progress:         focusState.progress,
            pomodoroNumber:   focusState.pomodoroNumber,
            linkedTaskTitle:  focusState.linkedTaskTitle,
            linkedTaskID:     focusState.linkedTaskID?.uuidString,
            isPhaseTransition: isPhaseTransition,
            isBreakPhase:     isBreak,
            isLongBreakPhase: isLongBreak,
            isWaiting:        focusState.isWaitingForNextPhase,
            phaseStartDate:   AppGroupDefaults.activeSessionTimerStart,
            phaseEndDate:     AppGroupDefaults.activeSessionTimerEnd,
            countsDown:       activeMode.direction == .countDown
        )
    }
}

// MARK: - Deep links

extension AppFeature {
    fileprivate static func taskID(from url: URL) -> UUID? {
        let candidate = url.lastPathComponent
        guard !candidate.isEmpty, candidate != "/" else { return nil }
        return UUID(uuidString: candidate)
    }
}

// MARK: - Watch session snapshot push

extension AppFeature {
    /// Push the current focus snapshot to the watch. Use `publishContext: true` on
    /// transitions, launch, and connect so cold-start hydration stays accurate (#239).
    fileprivate func pushWatchSessionSnapshot(
        from state: State,
        publishContext: Bool
    ) -> Effect<Action> {
        .run { [
            watchClient,
            themeName = state.settings.themeName,
            hasAccount = state.settings.hasBackendAccount || state.cachedUser != nil,
            metricsOptIn = state.settings.hasBackendAccount ? state.settings.metricsOptIn : (state.cachedUser?.metricsOptIn ?? false),
            metricsOptInError = state.settings.metricsOptInError
        ] _ in
            guard watchClient.isSupported() else { return }
            let watchState = WatchSessionState(from: state.focus)
            await watchClient.sendSessionState(watchState, publishContext)
            // Cold-start theme hydration (#533): when publishing context (connect /
            // launch / phase transitions), also push the current theme name so the
            // watch resolves accents without waiting for a separate theme change.
            if publishContext {
                await watchClient.sendTheme(themeName)
                await watchClient.sendMetricsOptInState(hasAccount, metricsOptIn, metricsOptInError)
            }
        }
    }
}

// MARK: - Milestone Detection

extension CelebrationMilestone {
    static func checkStreak(_ streak: Int) -> CelebrationMilestone? {
        guard [3, 7, 14, 30, 60, 100].contains(streak) else { return nil }
        return .streakDay(streak)
    }

    static let sessionThresholds = [10, 50, 100]

    /// Full milestone detection for a just-completed session. One
    /// celebration at a time, priority: first session > streak day >
    /// total sessions > personal best. Pure — latches are read and
    /// written by the caller so this stays unit-testable.
    ///
    /// - firstSession fires only when the completed session is literally
    ///   the account's first (== 1), so existing users never see it.
    /// - sessionCount fires when the all-time total crosses a threshold
    ///   that has not been celebrated yet.
    /// - personalBest requires ≥ 30 focused minutes AND beating the
    ///   latched best, so a 2-minute first session never wears the crown.
    static func detect(
        allTimeSessions: Int,
        streakDays: Int,
        longestTodayMinutes: Int,
        bestMinutesLatch: Int,
        sessionCountLatch: Int,
        firstSessionLatch: Bool
    ) -> CelebrationMilestone? {
        if !firstSessionLatch, allTimeSessions == 1 {
            return .firstSession
        }
        if checkStreak(streakDays) != nil {
            return .streakDay(streakDays)
        }
        if sessionThresholds.contains(where: { allTimeSessions >= $0 && sessionCountLatch < $0 }) {
            return .sessionCount(allTimeSessions)
        }
        if longestTodayMinutes >= 30, longestTodayMinutes > bestMinutesLatch {
            return .personalBest(longestTodayMinutes)
        }
        return nil
    }
}


/// Unified «Hoy» rule for the watch payload (issue #991 S7): the watch list,
/// complications and stats read the same buckets as the app. Tasks completed
/// today travel too, so the list and the Tasks complication count «done /
/// total» like the dashboard (#1028).
fileprivate extension AppFeature {
    static func isWatchTodayTask(_ task: TaskListFeature.TaskItemState) -> Bool {
        TaskPlanning.isTodaysWork(
            plannedDate: task.plannedDate,
            dueDate: task.dueDate,
            scheduledForToday: task.scheduledForToday,
            isCompleted: task.isCompleted,
            completedAt: task.completedAt
        )
    }

}
