// AppView.swift
// Pepinillo — Deep Work Companion for Apple
//
// Root view routing:
// - Not onboarded → OnboardingView
// - iOS 18+ (iPad & iPhone) → TabView(.sidebarAdaptable)
//   iPad: floating top pill + on-demand sidebar (Apple-native iPadOS 18+ pattern)
//   iPhone: bottom tabs (unchanged)
// - iOS 17 fallback → iPhoneLayout (TabView with bottom tabs, all devices)
//
// Hosts the celebration overlay, paywall sheet, auth sheet, and profile sheet at root level.

import SwiftUI
import ComposableArchitecture

struct AppView: View {
    @Bindable var store: StoreOf<AppFeature>

    @Environment(\.horizontalSizeClass) private var sizeClass

    private var activeTheme: AppTheme {
        AppTheme.named(store.settings.themeName)
    }

    private var preferredColorScheme: ColorScheme? {
        switch store.settings.appearanceMode {
        case "light": return .light
        case "dark": return .dark
        default: return nil  // follows system
        }
    }

    /// Cold-start quick actions land in the delegate's pending slot before the
    /// store exists; warm ones arrive via `.pepinilloQuickAction`. Either way,
    /// exactly-once consumption routes the tab switch into the store (#733).
    #if canImport(UIKit)
    private func consumePendingQuickAction() {
        guard let tab = QuickActionAppDelegate.pendingQuickAction else { return }
        QuickActionAppDelegate.pendingQuickAction = nil
        store.send(.quickActionSelected(tab))
    }
    #else
    private func consumePendingQuickAction() {}
    #endif

    var body: some View {
        ZStack {
            Group {
                if !store.hasCompletedOnboarding {
                    OnboardingView(
                        onComplete: { selectedMode in
                            store.send(.onboardingCompletedWithMode(selectedMode))
                        },
                        onDailyReminderAccepted: {
                            store.send(.onboardingDailyReminderAccepted)
                        },
                        isProUser: store.subscriptionState.isPro
                    )
                } else if #available(iOS 18.0, *) {
                    adaptableTabView
                } else {
                    iPhoneLayout
                }
            }
            // #1041 S1: entering the app crossfades out of onboarding instead
            // of a hard swap at the exact moment of the first impression.
            .conditionalTransition(.opacity)
            .conditionalAnimation(MotionTokens.smooth, value: store.hasCompletedOnboarding)
        }
        .overlay(alignment: .top) {
            if store.isOffline {
                OfflineBanner()
                    .padding(.top, 4)
                    .conditionalTransition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .animation(MotionTokens.snappy, value: store.isOffline)
        .environment(\.appTheme, activeTheme)
        .preferredColorScheme(preferredColorScheme)
        // #1040 S5: theme/accent and light/dark swaps crossfade app-wide
        // instead of snapping every surface at once.
        .conditionalAnimation(MotionTokens.smooth, value: store.settings.themeName)
        .conditionalAnimation(MotionTokens.smooth, value: store.settings.appearanceMode)
        .onAppear {
            // Never boot the live launch cascade (network/profile effects)
            // inside a unit-test host: the app process runs with test
            // dependencies and live launch effects trap on unimplemented
            // test clients, producing unattributed suite failures. Tests
            // drive `.appLaunched` explicitly via TestStore, so they are
            // unaffected. (Also true in SwiftUI Previews, where a live
            // launch is equally unwanted.)
            if !isRunningUnitTests {
                store.send(.appLaunched)
            }
            consumePendingQuickAction()
        }
        // Warm-start quick action: delivered while any scene exists (#733).
        .onReceive(NotificationCenter.default.publisher(for: .pepinilloQuickAction)) { _ in
            consumePendingQuickAction()
        }
        .onOpenURL { url in
            store.send(.appURLReceived(url))
        }
        // Paywall sheet
        .sheet(
            isPresented: Binding(
                get: { store.focus.showPaywall },
                set: { if !$0 { store.send(.focus(.paywallDismissed)) } }
            )
        ) {
            PaywallView(
                store: store.scope(state: \.paywall, action: \.paywall)
            )
            .pepinilloSheetStyle()
        }
        // Ghost resume offer sheet (Sprint-5 T3)
        .sheet(
            isPresented: Binding(
                get: { store.pendingGhostOffer != nil },
                set: { if !$0 { store.send(.ghostDiscardTapped) } }
            )
        ) {
            if let offer = store.pendingGhostOffer {
                VStack(spacing: 20) {
                    Image(systemName: "timer")
                        .font(.system(size: 44))
                        .foregroundStyle(Color.accentColor)
                    Text(String(localized: "Resume Focus Session?"))
                        .font(.title2.bold())
                    if let remaining = offer.spec.remaining {
                        let minutes = Int(remaining) / 60
                        let seconds = Int(remaining) % 60
                        Text(String(localized: "\(offer.spec.mode.displayName) · \(minutes):\(String(format: "%02d", seconds)) left"))
                            .font(.headline)
                    } else {
                        Text(String(localized: "\(offer.spec.mode.displayName) · open session"))
                            .font(.headline)
                    }
                    Text(String(localized: "Your last session ended unexpectedly."))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                    Button(String(localized: "Resume")) { store.send(.ghostResumeTapped) }
                        .buttonStyle(.borderedProminent)
                        .frame(maxWidth: .infinity)
                        .frame(minHeight: 52)
                    Button(String(localized: "Discard")) { store.send(.ghostDiscardTapped) }
                        .buttonStyle(.bordered)
                        .frame(maxWidth: .infinity)
                        .frame(minHeight: 52)
                }
                .padding(24)
                .pepinilloSheetStyle()
            }
        }
        // Calendar sheet
        .sheet(item: $store.scope(state: \.calendar, action: \.calendar)) { calendarStore in
            NavigationStack {
                CalendarView(store: calendarStore)
                    .toolbar {
                        ToolbarItem(placement: .topBarTrailing) {
                            Button(String(localized: "Done")) {
                                store.send(.calendarSheetDismissed)
                            }
                        }
                    }
            }
            .pepinilloSheetStyle()
        }
        // Weekly Review sheet
        .sheet(
            item: $store.scope(state: \.analytics.weeklyReview, action: \.analytics.weeklyReview)
        ) { weeklyStore in
            WeeklyReviewView(store: weeklyStore, isProUser: store.subscriptionState.isPro, analyticsStore: store.scope(state: \.analytics, action: \.analytics))
                .iPadSheetSizing()
                .pepinilloSheetStyle()
        }
        // Monthly Review sheet
        .sheet(
            item: $store.scope(state: \.analytics.monthlyReview, action: \.analytics.monthlyReview)
        ) { monthlyStore in
            MonthlyReviewView(store: monthlyStore, isProUser: store.subscriptionState.isPro, analyticsStore: store.scope(state: \.analytics, action: \.analytics))
                .iPadSheetSizing()
                .pepinilloSheetStyle()
        }
        // AI Report sheet
        .sheet(
            item: $store.scope(state: \.analytics.aiReport, action: \.analytics.aiReport)
        ) { aiStore in
            AIReportView(store: aiStore)
                .iPadSheetSizing()
                .pepinilloSheetStyle()
        }
        // Auth sheet
        .sheet(item: $store.scope(state: \.auth, action: \.auth)) { authStore in
            NavigationStack {
                AuthView(
                    store: authStore,
                    onAppleSignIn: { info in
                        store.send(.signInWithAppleSucceeded(info))
                    },
                    onAppleSignInFailed: { cancelled in
                        store.send(.signInWithAppleFailed(wasUserCancelled: cancelled))
                    }
                )
            }
            .presentationDetents([.large])
            .interactiveDismissDisabled(
                authStore.isLoading || authStore.isSyncing || authStore.showMergeDialog
            )
            .pepinilloSheetStyle()
        }
        // Profile sheet
        .sheet(item: $store.scope(state: \.profile, action: \.profile)) { profileStore in
            NavigationStack {
                ProfileView(store: profileStore)
            }
            .presentationDetents([.large])
            .pepinilloSheetStyle()
        }
        // Email verification sheet (shown after email/password login when not yet verified)
        .sheet(item: $store.scope(state: \.emailVerification, action: \.emailVerification)) { verificationStore in
            NavigationStack {
                EmailVerificationView(store: verificationStore)
                    .navigationTitle(String(localized: "Verify Email"))
                    .navigationBarTitleDisplayMode(.inline)
            }
            .presentationDetents([.large])
            .interactiveDismissDisabled()
            .pepinilloSheetStyle()
        }
        // RC license bridge sheet (#953): claim code → web account
        .sheet(item: $store.scope(state: \.rcLink, action: \.rcLink)) { rcLinkStore in
            NavigationStack {
                RcLinkView(store: rcLinkStore)
                    .navigationTitle(String(localized: "account.rclink.row.title", defaultValue: "Use my purchase on the Web"))
                    .navigationBarTitleDisplayMode(.inline)
            }
            .presentationDetents([.large])
            .pepinilloSheetStyle()
        }
        // Celebration overlay
        .overlay {
            if let milestone = store.pendingCelebration {
                CelebrationView(milestone: milestone) {
                    store.send(.celebrationDismissed)
                }
                .transition(.opacity)
                .zIndex(100)
            }
        }
        .conditionalAnimation(.easeInOut(duration: 0.3), value: store.pendingCelebration)
        // Tapping the weekly recap notification lands on the Dashboard (#735).
        .onReceive(NotificationCenter.default.publisher(for: NotificationDelegate.openDashboardFromRecap)) { _ in
            store.send(.tabSelected(.dashboard))
        }
        // MARK: - Handoff: Donate current activity
        .userActivity(HandoffActivity.focusSession) { activity in
            let modeID = (store.focus.activeMode ?? store.focus.selectedMode).rawValue
            activity.title = store.focus.isRunning
                ? "Focus Session — \(modeID)"
                : "Ready to Focus"
            activity.isEligibleForHandoff = true
            activity.userInfo = [
                HandoffActivity.Key.modeID: modeID,
                HandoffActivity.Key.isRunning: store.focus.isRunning,
            ]
        }
        // MARK: - Handoff: Receive from another device
        .onContinueUserActivity(HandoffActivity.focusSession) { activity in
            guard let info = activity.userInfo,
                  let modeID = info[HandoffActivity.Key.modeID] as? String else { return }
            let isRunning = info[HandoffActivity.Key.isRunning] as? Bool ?? false
            let taskTitle = info[HandoffActivity.Key.taskTitle] as? String
            store.send(.handoffFocusReceived(modeID: modeID, isRunning: isRunning, taskTitle: taskTitle))
        }
        .onContinueUserActivity(HandoffActivity.viewAnalytics) { _ in
            store.send(.handoffAnalyticsReceived)
        }
        .onContinueUserActivity(HandoffActivity.viewTask) { activity in
            guard let info = activity.userInfo,
                  let idString = info[HandoffActivity.Key.taskID] as? String,
                  let url = URL(string: "pepinillo://task/\(idString)") else { return }
            store.send(.appURLReceived(url))
        }
    }

    // MARK: - iOS 18+ Adaptable TabView
    // On iPad: floating top pill + on-demand sidebar (sidebarAdaptable).
    // On iPhone: bottom tabs — same as before.

    @available(iOS 18.0, *)
    private var adaptableTabView: some View {
        GeometryReader { geo in
            let isNarrowOrPortrait = geo.size.width < 768 || geo.size.width <= geo.size.height
            if isNarrowOrPortrait && sizeClass == .regular {
                VStack(spacing: 0) {
                    CompactTopTabBar(
                        selectedTab: store.selectedTab,
                        onSelectTab: { tab in store.send(.tabSelected(tab)) }
                    )
                    tabContent(for: store.selectedTab)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                .background(Color.pepinilloSystemBackground)
            } else {
                standardTabView
            }
        }
    }

    @available(iOS 18.0, *)
    private var standardTabView: some View {
        TabView(selection: Binding(
            get: { store.selectedTab },
            set: { store.send(.tabSelected($0)) }
        )) {
            Tab(
                String(localized: "Focus"),
                systemImage: AppFeature.Tab.focus.systemImage,
                value: AppFeature.Tab.focus
            ) {
                tabContent(for: .focus)
            }

            Tab(
                String(localized: "Plan"),
                systemImage: AppFeature.Tab.plan.systemImage,
                value: AppFeature.Tab.plan
            ) {
                tabContent(for: .plan)
            }

            Tab(
                String(localized: "Dashboard"),
                systemImage: AppFeature.Tab.dashboard.systemImage,
                value: AppFeature.Tab.dashboard
            ) {
                tabContent(for: .dashboard)
            }

            Tab(
                String(localized: "More"),
                systemImage: AppFeature.Tab.account.systemImage,
                value: AppFeature.Tab.account
            ) {
                tabContent(for: .account)
            }
        }
        .tabViewStyle(.sidebarAdaptable)
        .conditionalTabBarMinimize()
        // Unified brand accent on the selected tab across iPhone and iPad
        // (critique #761: monochrome-on-iPhone read as an oversight, and the
        // green is the brand's home in the navigation).
        .tint(Color.accentColor)
        .animation(MotionTokens.snappy, value: store.selectedTab)
        .focusedValue(\.appStore, store)
    }

    // MARK: - iOS 17 Fallback Layout

    private var iPhoneLayout: some View {
        TabView(selection: Binding(
            get: { store.selectedTab },
            set: { store.send(.tabSelected($0)) }
        )) {
            ForEach(AppFeature.Tab.allCases, id: \.self) { tab in
                tabContent(for: tab)
                    .tabItem {
                        Label(tab.title, systemImage: tab.systemImage)
                    }
                    .tag(tab)
            }
        }
        // Monochromatic tab bar (matches iOS 18+ adaptableTabView).
        .tint(.primary)
        .animation(MotionTokens.snappy, value: store.selectedTab)
        .focusedValue(\.appStore, store)
    }

    // MARK: - Tab Content Router (iOS 17 fallback)

    @ViewBuilder
    private func tabContent(for tab: AppFeature.Tab) -> some View {
        switch tab {
        case .focus:
            NavigationStack {
                FocusView(
                    store: store.scope(state: \.focus, action: \.focus),
                    streakDays: store.analytics.currentStreakDays,
                    sessionsToday: store.analytics.sessionsCompleted,
                    totalFocusMinutesToday: store.analytics.totalFocusMinutes
                )
                .withAmbientBackground()
            }
            .tabContentAccent()

        case .plan:
            PlanSplitView(store: store.scope(state: \.tasks, action: \.tasks))
                .systemContentBackground(grouped: true)
                .tabContentAccent()

        case .dashboard:
            NavigationStack {
                DashboardView(store: store.scope(state: \.analytics, action: \.analytics))
            }
            .systemContentBackground(grouped: true)
            .tabContentAccent()

        case .account:
            AccountView(store: store)
                .systemContentBackground(grouped: true)
                .tabContentAccent()
        }
    }
}

// MARK: - Tab content tint restoration

private extension View {
    /// Restores the AccentColor tint inside tab content.
    ///
    /// `AppView` applies `.tint(.primary)` on the TabView to give the tab bar a
    /// monochromatic look (color lives in content + CTAs, per HIG). Because
    /// `.tint` propagates via the environment, that neutral tint would also
    /// reach buttons/CTAs inside each tab. This modifier re-scopes the
    /// AccentColor (now Apple blue) so primary actions keep their color while
    /// the tab bar stays neutral.
    func tabContentAccent() -> some View {
        self.tint(Color.accentColor)
    }
}

// MARK: - Offline Banner (issue #89)

private struct OfflineBanner: View {
    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "wifi.slash")
                .font(.subheadline.weight(.semibold))
            Text(String(localized: "You're offline. Changes will sync when you reconnect."))
                .font(.caption.weight(.medium))
                .lineLimit(2)
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(
            Capsule(style: .continuous)
                .fill(Color.orange.opacity(0.9))
        )
        .accessibilityElement(children: .combine)
        .accessibilityLabel(String(localized: "Offline. Changes will sync when you reconnect."))
    }
}

// MARK: - Compact Top Floating Pill Tab Bar (iPad portrait / narrow macOS)

struct CompactTopTabBar: View {
    let selectedTab: AppFeature.Tab
    let onSelectTab: (AppFeature.Tab) -> Void
    @Environment(\.appTheme) private var theme
    @Namespace private var topTabNS

    var body: some View {
        HStack(spacing: 4) {
            ForEach(AppFeature.Tab.allCases, id: \.self) { tab in
                let isSelected = selectedTab == tab
                let accentColor = Color.accentColor

                Button {
                    onSelectTab(tab)
                    HapticManager.selection()
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: tab.systemImage)
                            .font(.system(size: 14, weight: .semibold))
                        Text(tab.title)
                            .font(.subheadline.weight(.medium))
                    }
                    .foregroundStyle(isSelected ? .white : .primary.opacity(0.72))
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background {
                        if isSelected {
                            Capsule()
                                .fill(accentColor)
                                .matchedGeometryEffect(id: "compactTabPill", in: topTabNS)
                        }
                    }
                }
                .buttonStyle(.plain)
            }
        }
        .padding(4)
        .pepinilloGlass(cornerRadius: 24)
        .padding(.top, 8)
        .padding(.bottom, 6)
        .frame(maxWidth: .infinity, alignment: .center)
    }
}

/// True when this process hosts unit tests (or SwiftUI Previews, which also
/// links XCTest). Used to keep live launch side effects out of test runs.
private var isRunningUnitTests: Bool {
    NSClassFromString("XCTestCase") != nil
}
