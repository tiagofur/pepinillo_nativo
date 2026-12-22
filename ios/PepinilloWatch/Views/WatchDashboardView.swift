// WatchDashboardView.swift
// Pepinillo — Deep Work Companion for Apple
//
// Apple Watch dashboard screen. Shows today's focus summary:
// total time, sessions, tasks, streak, and per-mode breakdown.

import SwiftUI
import ComposableArchitecture

// MARK: - WatchDashboardView

struct WatchDashboardView: View {
    @Bindable var store: StoreOf<WatchDashboardFeature>
    var hasBackendAccount: Bool = false
    var metricsOptIn: Bool = false
    var metricsOptInError: String? = nil
    var onSetMetricsOptIn: ((Bool) -> Void)? = nil
    /// Phone-synced theme (#533). Per-mode accents resolve from the theme so
    /// Forest/Ocean/Sunset on the phone propagate to the watch dashboard.
    @Environment(\.appTheme) private var appTheme
    /// Always-on (#766): wrist-down reduces the page to the date and the
    /// two numbers that matter; cards and decorative content return on
    /// wrist raise.
    @Environment(\.isLuminanceReduced) private var isLuminanceReduced

    private var pomodoroAccent: Color { appTheme.color(for: .pomodoro) }
    private var flowtimeAccent: Color { appTheme.color(for: .flowtime) }
    private var timeBlockAccent: Color { appTheme.color(for: .timeBlock) }
    private var stopwatchAccent: Color { appTheme.color(for: .stopwatch) }
    private var streakAccent: Color { appTheme.streakColor }

    var body: some View {
        Group {
            if isLuminanceReduced {
                VStack(spacing: 10) {
                    headerView
                    Text("\(FocusTimeFormatting.compact(store.todayFocusMinutes)) · \(store.streakDays)d")
                        .font(.system(.title3, design: .rounded, weight: .semibold))
                        .monospacedDigit()
                        .foregroundStyle(.white.opacity(0.75))
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .transition(.opacity)
            } else {
                fullDashboard
                    .transition(.opacity)
            }
        }
        .animation(.easeInOut(duration: 0.18), value: isLuminanceReduced)
        .onAppear { store.send(.onAppear) }
    }

    private var fullDashboard: some View {
        ScrollView {
            VStack(spacing: 8) {
                // Header with date
                headerView

                // Main stats cards
                mainStatsView

                // Task progress
                taskProgressView

                // Mode distribution
                if totalModeMinutes > 0 {
                    modeDistributionView
                }

                // Best session
                if store.longestSessionMinutes > 0 {
                    bestSessionView
                }

                // Privacy / Aggregate Metrics Opt-in (#725)
                privacySection
            }
            .padding(.horizontal, 4)
            .padding(.top, 4)
        }
    }

    // MARK: - Privacy Section

    private var effectiveMetricsOptIn: Bool {
        guard hasBackendAccount else { return false }
        return metricsOptIn
    }

    private var privacySection: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Privacy")
                .font(.system(size: 10, weight: .semibold))
                .foregroundStyle(.secondary)
                .padding(.leading, 4)

            Toggle(
                "Share anonymous metrics",
                isOn: Binding(
                    get: { effectiveMetricsOptIn },
                    set: { newValue in
                        onSetMetricsOptIn?(newValue)
                    }
                )
            )
            .font(.system(size: 11))
            .disabled(!hasBackendAccount)

            if !hasBackendAccount {
                Text("Sync account required")
                    .font(.system(size: 9))
                    .foregroundStyle(.secondary)
            }

            if let error = metricsOptInError {
                Text(error)
                    .font(.system(size: 9))
                    .foregroundStyle(.red)
            }

            Text("Share anonymous, aggregated usage metrics to improve Pepinillo: how many focus sessions are completed and in which modes, total focus and break minutes, and tasks created and completed. Your task content, individual schedules, and anything personally identifiable are never shared. You can change this anytime.")
                .font(.system(size: 9))
                .foregroundStyle(.secondary)
        }
        .padding(.vertical, 6)
        .padding(.horizontal, 6)
        .pepinilloGlass(cornerRadius: 10)
    }

    // MARK: - Header

    private var headerView: some View {
        HStack {
            Image(systemName: "chart.bar.fill")
                .font(.system(size: 11))
                .foregroundStyle(.secondary)
            Text(String(localized: "Today"))
                .font(.system(size: 13, weight: .semibold))
            Spacer()
            Text(dateString)
                .font(.system(size: 10))
                .foregroundStyle(.tertiary)
        }
        .padding(.horizontal, 4)
    }

    private static let dateFormatter: DateFormatter = {
        let formatter = DateFormatter()
        formatter.setLocalizedDateFormatFromTemplate("MMMd")
        return formatter
    }()

    private var dateString: String {
        Self.dateFormatter.string(from: Date())
    }

    // MARK: - Main Stats

    private var mainStatsView: some View {
        HStack(spacing: 6) {
            // Focus time
            DashboardStatCard(
                icon: "timer",
                value: formatMinutes(store.todayFocusMinutes),
                label: String(localized: "Focus"),
                color: .blue
            )

            // Sessions
            DashboardStatCard(
                icon: "flame.fill",
                value: "\(store.sessionsCompleted)",
                label: String(localized: "Sessions"),
                color: .orange
            )
        }
    }

    // MARK: - Task Progress

    private var taskProgressView: some View {
        HStack(spacing: 8) {
            // Tasks completion
            DashboardStatCard(
                icon: "checkmark.circle",
                value: "\(store.tasksCompleted)/\(store.tasksTotal)",
                label: String(localized: "Tasks"),
                color: .green
            )

            // Streak
            DashboardStatCard(
                icon: "bolt.fill",
                value: store.streakDays > 0 ? "\(store.streakDays)d" : "—",
                label: String(localized: "Streak"),
                color: streakAccent
            )
        }
    }

    // MARK: - Mode Distribution

    private var totalModeMinutes: Int {
        store.pomodoroMinutes + store.flowtimeMinutes + store.timeBlockMinutes + store.stopwatchMinutes
    }

    private var modeDistributionView: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(String(localized: "Modes"))
                .font(.system(size: 10, weight: .semibold))
                .foregroundStyle(.secondary)
                .padding(.leading, 4)

            // Stacked bar
            GeometryReader { geo in
                let total = max(CGFloat(totalModeMinutes), 1)
                HStack(spacing: 1) {
                    let modes: [(Int, Color)] = [
                        (store.pomodoroMinutes, pomodoroAccent),
                        (store.flowtimeMinutes, flowtimeAccent),
                        (store.timeBlockMinutes, timeBlockAccent),
                        (store.stopwatchMinutes, stopwatchAccent),
                    ]
                    ForEach(Array(modes.enumerated()), id: \.offset) { _, item in
                        if item.0 > 0 {
                            RoundedRectangle(cornerRadius: 2)
                                .fill(item.1)
                                .frame(width: max(geo.size.width * CGFloat(item.0) / total, 4))
                        }
                    }
                }
            }
            .frame(height: 8)
            .clipShape(Capsule())
            .padding(.horizontal, 4)

            // Legend
            HStack(spacing: 6) {
                if store.pomodoroMinutes > 0 {
                    ModeLegendItem(emoji: "🍅", minutes: store.pomodoroMinutes, color: pomodoroAccent)
                }
                if store.flowtimeMinutes > 0 {
                    ModeLegendItem(emoji: "🌊", minutes: store.flowtimeMinutes, color: flowtimeAccent)
                }
                if store.timeBlockMinutes > 0 {
                    ModeLegendItem(emoji: "📦", minutes: store.timeBlockMinutes, color: timeBlockAccent)
                }
                if store.stopwatchMinutes > 0 {
                    ModeLegendItem(emoji: "⏱️", minutes: store.stopwatchMinutes, color: stopwatchAccent)
                }
            }
            .padding(.horizontal, 4)
        }
        .padding(.vertical, 6)
        .padding(.horizontal, 4)
        .pepinilloGlass(cornerRadius: 10)
    }

    // MARK: - Best Session

    private var bestSessionView: some View {
        HStack(spacing: 6) {
            Image(systemName: "trophy.fill")
                .font(.system(size: 11))
                .foregroundStyle(.yellow)
            Text(String(localized: "Best session"))
                .font(.system(size: 11))
                .foregroundStyle(.secondary)
            Spacer()
            Text(formatMinutes(store.longestSessionMinutes))
                .font(.system(size: 12, weight: .semibold, design: .rounded))
                .monospacedDigit()
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 8)
        .pepinilloGlass(cornerRadius: 10)
    }

    // MARK: - Helpers

    private func formatMinutes(_ minutes: Int) -> String {
        if minutes >= 60 {
            let h = minutes / 60
            let m = minutes % 60
            return m > 0 ? "\(h)h\(m)m" : "\(h)h"
        }
        return "\(minutes)m"
    }
}

// MARK: - Supporting Views

private struct DashboardStatCard: View {
    let icon: String
    let value: String
    let label: String
    let color: Color

    var body: some View {
        VStack(spacing: 3) {
            Image(systemName: icon)
                .font(.system(size: 12))
                .foregroundStyle(color)
            Text(value)
                .font(.system(size: 16, weight: .bold, design: .rounded))
                .monospacedDigit()
            Text(label)
                .font(.system(size: 9))
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 8)
        .pepinilloGlass(cornerRadius: 10)
    }
}

private struct ModeLegendItem: View {
    let emoji: String
    let minutes: Int
    let color: Color

    var body: some View {
        HStack(spacing: 2) {
            Text(emoji)
                .font(.system(size: 8))
            Text("\(minutes)m")
                .font(.system(size: 9, weight: .medium))
                .foregroundStyle(.secondary)
        }
    }
}
