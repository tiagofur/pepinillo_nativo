// MacAppView.swift
// Pepinillo — native macOS root view

import SwiftUI
import ComposableArchitecture

struct MacAppView: View {
    @Bindable var store: StoreOf<AppFeature>

    @Environment(\.appTheme) private var theme
    @Environment(\.openSettings) private var openSettings
    @Environment(\.controlActiveState) private var controlActiveState

    /// A Plan task is being dragged over the sidebar's Focus row (issue #799).
    @State private var isFocusDropTargeted = false

    private var activeTheme: AppTheme {
        AppTheme.named(store.settings.themeName)
    }

    private var preferredColorScheme: ColorScheme? {
        switch store.settings.appearanceMode {
        case "light": return .light
        case "dark": return .dark
        default: return nil
        }
    }

    /// Sidebar selection model (Reminders-style): the Plan filters live as
    /// section rows in the sidebar instead of a toolbar menu. The shared
    /// `selectedPlanFilter` reducer state stays the single source of truth.
    private enum SidebarSelection: Hashable {
        case focus
        case plan(MacPlanFilter)
        case dashboard
    }

    private var sidebarSelection: Binding<SidebarSelection?> {
        Binding(
            get: {
                switch store.selectedTab {
                case .focus: return .focus
                case .plan: return .plan(MacPlanFilter(shared: store.tasks.selectedPlanFilter))
                case .dashboard: return .dashboard
                case .account: return nil
                }
            },
            set: { selection in
                guard let selection else { return }
                switch selection {
                case .focus:
                    store.send(.tabSelected(.focus))
                case .plan(let filter):
                    store.send(.tabSelected(.plan))
                    store.send(.tasks(.planFilterSelected(filter.sharedFilter)))
                case .dashboard:
                    store.send(.tabSelected(.dashboard))
                }
            }
        )
    }

    var body: some View {
        rootContent
            .environment(\.appTheme, activeTheme)
            .preferredColorScheme(preferredColorScheme)
            .onOpenURL { url in
                store.send(.appURLReceived(url))
            }
            .focusedValue(\.appStore, store)
            .sheet(isPresented: paywallPresentation) {
                paywallSheet
            }
            .sheet(item: $store.scope(state: \.calendar, action: \.calendar)) { calendarStore in
                NavigationStack {
                    CalendarView(store: calendarStore)
                        .toolbar {
                            ToolbarItem(placement: .confirmationAction) {
                                Button(String(localized: "Done")) {
                                    store.send(.calendarSheetDismissed)
                                }
                            }
                        }
                }
                .frame(width: 560, height: 640)
            }
            .sheet(
                item: $store.scope(state: \.analytics.weeklyReview, action: \.analytics.weeklyReview)
            ) { reviewStore in
                WeeklyReviewView(
                    store: reviewStore,
                    isProUser: store.subscriptionState.isPro,
                    analyticsStore: store.scope(state: \.analytics, action: \.analytics)
                )
                .frame(width: 560, height: 640)
            }
            .sheet(
                item: $store.scope(state: \.analytics.monthlyReview, action: \.analytics.monthlyReview)
            ) { reviewStore in
                MonthlyReviewView(
                    store: reviewStore,
                    isProUser: store.subscriptionState.isPro,
                    analyticsStore: store.scope(state: \.analytics, action: \.analytics)
                )
                .frame(width: 560, height: 640)
            }
            .resumeSessionSheet(store: store)
            // #1049 S1: single celebration overlay — the duplicate over the
            // NavigationSplitView stacked two CelebrationViews (double confetti,
            // double button) on every milestone.
            .overlay {
                celebrationOverlay
            }
            .conditionalAnimation(MotionTokens.smooth, value: store.pendingCelebration)
            .onChange(of: store.selectedTab) { _, tab in
                persistSelection(tab)
            }
    }

    @ViewBuilder
    private var rootContent: some View {
        Group {
            if !store.hasCompletedOnboarding {
                OnboardingView(
                    onFinish: { store.send(.onboardingFinished($0, enableReminder: false)) },
                    onDailyReminderAccepted: { store.send(.onboardingDailyReminderAccepted($0)) }
                )
            } else {
                mainAppContent
            }
        }
    }

    private var mainAppContent: some View {
        NavigationSplitView {
            sidebar
        } detail: {
            selectedContent
                .frame(minWidth: 760, minHeight: 640)
                .navigationTitle(store.selectedTab.macTitle)
        }
        .frame(minWidth: 960, minHeight: 640)
        .tint(Color.accentColor)
        // #1049 S4: theme/accent swaps crossfade app-wide (parity with the
        // iOS shell, #1040 S5).
        .conditionalAnimation(MotionTokens.smooth, value: store.settings.themeName)
        .conditionalAnimation(MotionTokens.smooth, value: store.settings.appearanceMode)
    }

    private var sidebar: some View {
        List(selection: sidebarSelection) {
            // Explicit sections: a bare row following the Plan section renders
            // visually attached to it — Dashboard is a sibling of Plan, never
            // a member of it.
            Section {
                sidebarRow(
                    String(localized: "Focus"),
                    systemImage: AppFeature.Tab.focus.macSystemImage,
                    tag: .focus,
                    isSelected: store.selectedTab == .focus,
                    isDropTargeted: isFocusDropTargeted
                )
                // Drag a task from Plan onto Focus: link it and start in one
                // move (touch-hold-and-drag on macOS 27, plain drag before).
                .dropDestination(for: String.self) { items, _ in
                    startFocus(fromDropped: items)
                } isTargeted: { isFocusDropTargeted = $0 }
            }

            Section(String(localized: "Plan")) {
                ForEach(MacPlanFilter.allCases) { filter in
                    sidebarRow(
                        filter.title,
                        systemImage: filter.systemImage,
                        tag: .plan(filter),
                        isSelected: store.selectedTab == .plan
                            && store.tasks.selectedPlanFilter == filter.sharedFilter
                    )
                }
            }

            Section {
                sidebarRow(
                    String(localized: "Dashboard"),
                    systemImage: AppFeature.Tab.dashboard.macSystemImage,
                    tag: .dashboard,
                    isSelected: store.selectedTab == .dashboard
                )
            }
        }
        .listStyle(.sidebar)
        // The sidebar is core navigation, not a collapsible pane: drop the
        // system toggle (a prominent glass circle on macOS 26+) from the
        // column's top area. Applied inside the split view — the system only
        // honors it on the sidebar content, not on the container.
        .modifier(SidebarToggleRemoval())
        .navigationSplitViewColumnWidth(min: 200, ideal: 220, max: 280)
        .navigationTitle("Pepinillo")
        .safeAreaInset(edge: .bottom) {
            sidebarFooter
        }
    }

    /// Podcasts/Music sidebar treatment: selected row = filled accent capsule
    /// filling the row height (content vertically centered) with white
    /// icon+label; unselected rows carry the accent on their icons with
    /// primary text. Fixed row height so the capsule aligns edge-to-edge
    /// vertically with neighboring rows.
    /// Music/Podcasts sidebar selection, adapted to the brand green: the
    /// capsule is inset from the column edges (their ~8pt menu-to-button
    /// padding), fills the row height with ~10pt radius, and follows the
    /// system's active state — the brand green only while the window is
    /// focused; unfocused it settles into the system's unemphasized
    /// selection gray with primary text, exactly like Apple's apps.
    private func sidebarRow(
        _ title: String,
        systemImage: String,
        tag: SidebarSelection,
        isSelected: Bool,
        isDropTargeted: Bool = false
    ) -> some View {
        HStack(spacing: 6) {
            Image(systemName: systemImage)
                .font(.system(size: 13, weight: .medium))
                .foregroundStyle(rowIconColor(isSelected: isSelected))
                .frame(width: 22)
                .accessibilityHidden(true)

            Text(title)
                .font(.system(size: 13, weight: isSelected ? .semibold : .regular))
                .foregroundStyle(rowTextColor(isSelected: isSelected))
                .lineLimit(1)
        }
        .padding(.horizontal, 18)
        .frame(minHeight: 30, alignment: .leading)
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
        .tag(tag)
        // The capsule lives in the row-background layer — the same layer the
        // system paints its selection glass in — so it replaces that layer
        // outright instead of peeking out from behind a smaller in-content
        // fill. The horizontal padding is the menu-to-button inset.
        .listRowBackground(SidebarRowBackground(isSelected: isSelected, isDropTargeted: isDropTargeted))
        .listRowInsets(EdgeInsets(top: 0, leading: 0, bottom: 0, trailing: 0))
    }

    /// Drop on Focus: only an open, non-template task counts (the same UUID
    /// payload `MacPlanView` rows drag; plain text from other apps is
    /// rejected here and keeps creating tasks when dropped on Plan). A
    /// session already in flight keeps its timer — the drop only re-links.
    private func startFocus(fromDropped items: [String]) -> Bool {
        let task = items.lazy
            .compactMap { UUID(uuidString: $0) }
            .compactMap { store.tasks.tasks[id: $0] }
            .first { !$0.isCompleted && !$0.isRecurringTemplate }
        guard let task else { return false }

        store.send(.tabSelected(.focus))
        store.send(.focus(.linkTask(task.id, task.title, task.energyLevel.icon)))
        if !store.focus.isRunning && !store.focus.isWaitingForNextPhase {
            store.send(.focus(.startTapped()))
        }
        return true
    }

    private func rowIconColor(isSelected: Bool) -> Color {
        guard isSelected else { return Color.accentColor }
        return isActiveWindow ? Color.white : Color.primary
    }

    private func rowTextColor(isSelected: Bool) -> Color {
        guard isSelected else { return Color.primary }
        return isActiveWindow ? Color.white : Color.primary
    }

    private var isActiveWindow: Bool {
        controlActiveState != .inactive
    }

    /// Bottom-of-sidebar account row + settings gear, the common modern Mac
    /// pattern for secondary surfaces. The gear opens the standard Settings
    /// scene (Cmd+,); the row selects the Account section.
    private var sidebarFooter: some View {
        HStack(spacing: 8) {
            Button {
                store.send(.tabSelected(.account))
            } label: {
                HStack(spacing: 8) {
                    accountAvatar
                    VStack(alignment: .leading, spacing: 1) {
                        Text(footerTitle)
                            .font(.callout.weight(.medium))
                            .lineLimit(1)
                        if isSignedIn, let email = store.userEmail {
                            Text(email)
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                                .lineLimit(1)
                        }
                    }
                    Spacer(minLength: 0)
                }
                .frame(minHeight: TouchTargets.macMinimum)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .background {
                if store.selectedTab == .account {
                    RoundedRectangle(cornerRadius: 7, style: .continuous)
                        .fill(.quaternary)
                }
            }

            Button {
                openSettings()
            } label: {
                Image(systemName: "gearshape")
                    .font(.body)
                    .macTouchTarget()
            }
            .buttonStyle(.plain)
            .foregroundStyle(.secondary)
            .help(String(localized: "Settings"))
            .accessibilityLabel(String(localized: "Settings"))
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
        .frame(maxWidth: .infinity)
        .background(.bar)
    }

    private var isSignedIn: Bool {
        store.cachedUser != nil || store.userEmail != nil
    }

    private var footerTitle: String {
        if isSignedIn, let name = store.displayName, !name.isEmpty {
            return name
        }
        if let email = store.userEmail {
            return email
        }
        return String(localized: "Account")
    }

    @ViewBuilder
    private var accountAvatar: some View {
        if isSignedIn {
            let initial = String((store.displayName ?? store.userEmail ?? "P").prefix(1)).uppercased()
            Text(initial)
                .font(.caption.weight(.semibold))
                .foregroundStyle(.white)
                .frame(width: 26, height: 26)
                .background(Circle().fill(Color.accentColor))
        } else {
            Image(systemName: "person.crop.circle")
                .font(.title3)
                .foregroundStyle(.secondary)
                .frame(width: 26, height: 26)
        }
    }

    @ViewBuilder
    private var selectedContent: some View {
        // No crossfade between sections: with both alive at once the toolbar kept
        // half of each, and Plan lost its New Task button and its search field.
        Group {
            switch store.selectedTab {
            case .focus:
                focusContent
            case .plan:
                planContent
            case .dashboard:
                todayContent
            case .account:
                MacAccountView(store: store)
                    .systemContentBackground(grouped: true)
            }
        }
    }

    private var focusContent: some View {
        MacFocusView(
            store: store.scope(state: \.focus, action: \.focus),
            streakDays: store.analytics.currentStreakDays,
            sessionsToday: store.analytics.todaySessions,
            totalFocusMinutesToday: store.analytics.todayFocusMinutes
        )
        .withAmbientBackground()
        .onAppear {
            // Today and the streak are shown here too: without this they read
            // zero until the Dashboard was opened.
            if !store.analytics.hasLoadedData { store.send(.analytics(.refresh)) }
        }
    }

    private var planContent: some View {
        MacPlanView(store: store.scope(state: \.tasks, action: \.tasks))
            .systemContentBackground(grouped: false)
    }

    private var todayContent: some View {
        MacTodayView(
            analytics: store.scope(state: \.analytics, action: \.analytics),
            tasks: store.scope(state: \.tasks, action: \.tasks),
            onStartFocus: { task in
                store.send(.tabSelected(.focus))
                guard !store.focus.isRunning else { return }
                if let task {
                    store.send(.focus(.linkTask(task.id, task.title, task.energyLevel.icon)))
                }
                store.send(.focus(.startTapped()))
            },
            onOpenPlan: {
                store.send(.tabSelected(.plan))
            },
            onRefresh: {
                store.send(.analytics(.refresh))
            }
        )
        .onAppear {
            store.send(.analytics(.onAppear))
        }
    }

    private func persistSelection(_ tab: AppFeature.Tab) {
        guard tab != .account else { return }
        UserDefaults.standard.set(tab.rawValue, forKey: MacAppStorageKeys.selectedSection)
    }

    @ViewBuilder
    private var celebrationOverlay: some View {
        if let milestone = store.pendingCelebration {
            CelebrationView(
                milestone: milestone,
                playSound: store.settings.soundEnabled,
                reminderTimeText: store.celebrationOffersReminder ? store.settings.dailyReminderTimeText : nil,
                onRemindMe: { store.send(.celebrationReminderAccepted) },
                onDismiss: { store.send(.celebrationDismissed) }
            )
                .transition(.opacity)
                .zIndex(100)
        }
    }

    private var paywallPresentation: Binding<Bool> {
        Binding(
            get: { store.focus.showPaywall },
            set: { isPresented in
                if !isPresented {
                    store.send(.focus(.paywallDismissed))
                }
            }
        )
    }

    private var paywallSheet: some View {
        PaywallView(
            store: store.scope(state: \.paywall, action: \.paywall)
        )
        .frame(minWidth: 520, minHeight: 640)
    }
}

extension AppFeature.Tab {
    static let macSidebarSections: [AppFeature.Tab] = [.focus, .plan, .dashboard]

    var macTitle: String {
        switch self {
        case .focus: return String(localized: "Focus")
        case .plan: return String(localized: "Plan")
        // Matches the iOS tab name; frees "Today" for the sidebar task list.
        case .dashboard: return String(localized: "Dashboard")
        case .account: return String(localized: "Account")
        }
    }

    var macSystemImage: String {
        switch self {
        case .focus: return "timer"
        case .plan: return "checklist"
        case .dashboard: return "chart.bar"
        case .account: return "person.crop.circle"
        }
    }
}

/// Hides the automatic NavigationSplitView sidebar toggle on macOS 26+, where
/// it renders as a prominent Liquid Glass circle over the sidebar. The sidebar
/// here is core navigation (Reminders model), not a collapsible pane. On
/// macOS 15 there is no removal API and the default item stays.
private struct SidebarToggleRemoval: ViewModifier {
    func body(content: Content) -> some View {
        if #available(macOS 26.0, *) {
            content.toolbar(removing: .sidebarToggle)
        } else {
            content
        }
    }
}

/// The sidebar selection capsule, drawn in the row-background layer so it
/// replaces the system's selection glass outright. Brand green while the
/// window is focused; the system's unemphasized selection gray once it is
/// not — the Music/Podcasts behavior. The horizontal padding is the
/// menu-to-button inset their sidebars carry.
private struct SidebarRowBackground: View {
    let isSelected: Bool
    var isDropTargeted: Bool = false
    @Environment(\.controlActiveState) private var controlActiveState

    var body: some View {
        Group {
            if isSelected {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(fillColor)
                    .padding(.horizontal, 8)
            } else {
                Color.clear
            }
        }
        // Drop-target ring: same capsule geometry, outlined in the accent so
        // it reads on both the selected (filled) and unselected row.
        .overlay {
            if isDropTargeted {
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .strokeBorder(isSelected ? Color.white : Color.accentColor, lineWidth: 2)
                    .padding(.horizontal, 8)
            }
        }
        // Reminders-style capsule settle: a snappy crossfade when the
        // selection moves between rows (Reduce Motion aware) — and the
        // drop-target ring fades with the same transaction (#1049 S6).
        .conditionalAnimation(MotionTokens.snappy, value: isSelected)
        .conditionalAnimation(MotionTokens.snappy, value: isDropTargeted)
    }

    private var fillColor: Color {
        controlActiveState == .inactive
            ? Color(nsColor: .unemphasizedSelectedContentBackgroundColor)
            : Color.accentColor
    }
}
