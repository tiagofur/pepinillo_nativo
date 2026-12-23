// WeeklyReviewView.swift
// Pepinillo — Deep Work Companion for Apple
//
// Weekly Review sheet with 2 tabs:
// - Data: charts, comparisons, mode breakdown (always visible)
// - AI Insights: productivity score, patterns, recommendations (Pepinillo+ only)
// Presented from Dashboard reflection cards.

import SwiftUI
import Charts
import ComposableArchitecture

struct WeeklyReviewView: View {
    @Bindable var store: StoreOf<WeeklyReviewFeature>
    let isProUser: Bool
    let analyticsStore: StoreOf<AnalyticsFeature>

    @Environment(\.appTheme) private var theme
    @Environment(\.dismiss) private var dismiss
    @State private var selectedTab: ReviewTab = .data

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                // Tab picker
                reviewTabPicker
                    .padding(.horizontal, 16)
                    .padding(.top, 8)

                // Tab content
                ScrollView {
                    switch selectedTab {
                    case .data:
                        dataTab
                    case .aiInsights:
                        aiInsightsTab
                    }
                }
            }
            .navigationTitle(String(localized: "Weekly Review"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .sheetDone) {
                    Button(String(localized: "Done")) { dismiss() }
                }
            }
            .onAppear { store.send(.onAppear) }
        }
    }

    // MARK: - Tab Picker

    private var reviewTabPicker: some View {
        Picker(String(localized: "Review Section"), selection: $selectedTab) {
            ForEach(ReviewTab.allCases, id: \.self) { tab in
                Label(tab.label, systemImage: tab.icon)
                    .tag(tab)
            }
        }
        .pickerStyle(.segmented)
        .labelsHidden()
        .padding(.bottom, 8)
    }

    // MARK: - Data Tab

    private var dataTab: some View {
        VStack(spacing: 20) {
            Group {
                if store.isLoading {
                    ProgressView()
                        .padding(.top, 60)
                        .conditionalTransition(.opacity)
                } else if store.loadFailed {
                    ReviewLoadFailedView { store.send(.onAppear) }
                } else {
                    comparisonCards
                    weekChart
                    dominantModeCard
                    bestDayCard
                    modeBreakdown
                    streakCard
                }
            }
            // #1040 S2: load → content crossfades instead of swapping.
            .conditionalAnimation(MotionTokens.smooth, value: store.isLoading)
        }
        .padding(16)
        .padding(.bottom, 32)
    }

    // MARK: - AI Insights Tab

    private var aiInsightsTab: some View {
        Group {
            if isProUser {
                AIInsightsContent(
                    period: .week,
                    analyticsStore: analyticsStore
                )
            } else {
                proRequiredOverlay
            }
        }
    }

    private var proRequiredOverlay: some View {
        VStack(spacing: 20) {
            Spacer()
                .frame(height: 40)

            Image(systemName: "sparkles")
                .font(.system(size: 48))
                .foregroundStyle(.teal)
                .accessibilityHidden(true)

            Text(String(localized: "AI Insights requires Pepinillo+"))
                .font(.title3.bold())

            Text(String(localized: "Get AI-powered analysis of your productivity patterns, a productivity score, and personalized recommendations."))
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 32)

            Spacer()
        }
    }

    // MARK: - Comparison Cards

    private var comparisonCards: some View {
        HStack(spacing: 12) {
            TrendCard(
                title: String(localized: "Focus Time"),
                value: formatMinutes(store.currentWeekMinutes),
                delta: store.minutesDelta,
                deltaLabel: formatMinutes(abs(store.minutesDelta)),
                trend: store.minutesTrend,
                color: theme.pomodoroColor
            )
            TrendCard(
                title: String(localized: "Sessions"),
                value: "\(store.currentWeekSessions)",
                delta: store.sessionsDelta,
                deltaLabel: "\(abs(store.sessionsDelta))",
                trend: store.sessionsTrend,
                color: theme.flowtimeColor
            )
        }
    }

    // MARK: - Week Bar Chart

    private var weekChart: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(String(localized: "This Week"))
                .font(.headline)

            Chart {
                ForEach(store.dailyBreakdown) { day in
                    BarMark(
                        x: .value("Day", day.dayName),
                        y: .value("Minutes", day.minutes)
                    )
                    .foregroundStyle(theme.pomodoroColor.gradient)
                    .cornerRadius(4)
                }
            }
            .chartXAxis {
                AxisMarks { value in
                    AxisValueLabel {
                        // Whole weekday names do not fit under seven bars.
                        if let name = value.as(String.self),
                           let day = store.dailyBreakdown.first(where: { $0.dayName == name }) {
                            Text(day.id.formatted(.dateTime.weekday(.abbreviated)))
                        }
                    }
                }
            }
            .chartYAxis {
                AxisMarks { _ in
                    AxisValueLabel()
                    AxisGridLine()
                }
            }
            .frame(height: 160)
        }
        .padding(16)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
    }

    // MARK: - Dominant Mode

    private var dominantModeCard: some View {
        Group {
            if let mode = store.currentWeekDominantMode {
                HStack(spacing: 12) {
                    Text(mode.icon)
                        .font(.largeTitle)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(String(localized: "Dominant Mode"))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        Text(mode.displayName)
                            .font(.title3)
                            .fontWeight(.bold)
                    }
                    Spacer()
                }
                .padding(16)
                .frame(maxWidth: .infinity)
                .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
            }
        }
    }

    // MARK: - Best Day

    private var bestDayCard: some View {
        Group {
            if let dayName = store.bestDayName, store.bestDayMinutes > 0 {
                HStack(spacing: 12) {
                    Image(systemName: "star.fill")
                        .font(.largeTitle)
                        .foregroundStyle(.yellow)
                        .accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(String(localized: "Best Day"))
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        // Weekdays are lowercase in Spanish and Portuguese; here it starts the line.
                        Text("\(dayName.prefix(1).uppercased() + dayName.dropFirst()) — \(formatMinutes(store.bestDayMinutes))")
                            .font(.title3)
                            .fontWeight(.bold)
                    }
                    Spacer()
                }
                .padding(16)
                .frame(maxWidth: .infinity)
                .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
            }
        }
    }

    // MARK: - Mode Breakdown

    private var modeBreakdown: some View {
        Group {
            if store.modeDistribution.contains(where: { $0.minutes > 0 }) {
                VStack(alignment: .leading, spacing: 12) {
                    Text(String(localized: "Mode Distribution"))
                        .font(.headline)

                    ForEach(store.modeDistribution.filter { $0.minutes > 0 }) { item in
                        HStack {
                            Text(item.mode.icon)
                            Text(item.mode.displayName)
                                .font(.subheadline)
                            Spacer()
                            Text(formatMinutes(item.minutes))
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                    }
                }
                .padding(16)
                .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
            }
        }
    }

    // MARK: - Streak

    private var streakCard: some View {
        HStack(spacing: 12) {
            Image(systemName: "flame.fill")
                .font(.largeTitle)
                .foregroundStyle(theme.streakColor)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(String(localized: "Current Streak"))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Text(String(localized: "\(store.currentStreakDays) days"))
                    .font(.title3)
                    .fontWeight(.bold)
            }
            Spacer()
        }
        .padding(16)
        .frame(maxWidth: .infinity)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
    }

    // MARK: - Helpers

    private func formatMinutes(_ minutes: Int) -> String {
        let h = minutes / 60
        let m = minutes % 60
        if h > 0 { return m > 0 ? "\(h)h \(m)m" : "\(h)h" }
        return "\(m)m"
    }
}

// MARK: - Trend Card

struct TrendCard: View {
    let title: String
    let value: String
    let delta: Int
    let deltaLabel: String
    let trend: WeeklyReviewFeature.State.Trend
    let color: Color

    var body: some View {
        VStack(spacing: 8) {
            Text(value)
                .font(.title2)
                .fontWeight(.bold)
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)

            HStack(spacing: 4) {
                Image(systemName: trendIcon)
                    .accessibilityHidden(true)
                    .font(.caption2)
                Text(delta == 0 ? "—" : (delta > 0 ? "+\(deltaLabel)" : "-\(deltaLabel)"))
                    .font(.caption2)
            }
            .foregroundStyle(trendColor)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 16)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
    }

    private var trendIcon: String {
        switch trend {
        case .up:      return "arrow.up.right"
        case .down:    return "arrow.down.right"
        case .neutral: return "minus"
        }
    }

    private var trendColor: Color {
        switch trend {
        case .up:      return .green
        case .down:    return .red
        case .neutral: return .secondary
        }
    }
}

// MARK: - Review Tab Enum

enum ReviewTab: String, CaseIterable {
    case data
    case aiInsights

    var label: String {
        switch self {
        case .data: return String(localized: "Data")
        case .aiInsights: return String(localized: "AI Insights")
        }
    }

    var icon: String {
        switch self {
        case .data: return "chart.bar"
        case .aiInsights: return "sparkles"
        }
    }
}
