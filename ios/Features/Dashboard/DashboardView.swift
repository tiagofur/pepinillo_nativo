// DashboardView.swift
// Pepinillo — Deep Work Companion for Apple
//
// Dashboard tab — the reflection engine.
// Layout (top to bottom):
//   1. Streak hero card   — flame + streak number + protection badge (emotional anchor)
//   2. 7-day focus chart  — bar chart for the last 7 days (today rightmost)
//   3. Compact stats row  — total time + sessions count (once, no duplication)
//   4. Review cards       — weekly / monthly with live data preview line
//   5. Full analytics section (period picker + DashboardChartsContent)
//
// The duplicated stats grid that previously appeared alongside DashboardHeroSection
// has been removed; numbers are now shown exactly once.

import SwiftUI
import Charts
import ComposableArchitecture

struct DashboardView: View {
    @Bindable var store: StoreOf<AnalyticsFeature>
    @Environment(\.appTheme) private var theme
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {

                // 1. Streak — emotional hero
                StreakHeroCard(
                    streakDays: store.currentStreakDays,
                    streakProtectionApplied: store.streakProtectionApplied,
                    focusedToday: store.todaySessions > 0,
                    theme: theme
                )

                // #1040 S1: the skeleton is a first-load state only — period
                // changes and session-event refreshes keep the old data on
                // screen and the new numbers transition in with smooth.
                Group {
                    if store.isLoading && !store.hasLoadedData {
                        AnalyticsPlaceholder()
                            .redacted(reason: .placeholder)
                    } else if let loadError = store.loadError {
                        VStack(spacing: 16) {
                            PepinilloEmptyState(
                                title: String(localized: "Couldn't Load Data"),
                                description: loadError,
                                systemImage: "exclamationmark.triangle",
                                tint: .orange
                            )
                            Button(String(localized: "Retry")) { store.send(.retryTapped) }
                                .buttonStyle(.borderedProminent)
                        }
                        .frame(maxWidth: .infinity)
                    } else if store.chartData.isEmpty && store.sessionsCompleted == 0 {
                        PepinilloEmptyState(
                                title: String(localized: "dashboard.empty.title", defaultValue: "Nothing Harvested Yet"),
                                description: String(localized: "dashboard.empty.description",
                                                     defaultValue: "Complete your first focus session and your garden's story begins here."),
                            systemImage: "chart.bar",
                            tint: .accentColor
                        )
                        .frame(maxWidth: .infinity)
                    } else {
                        // 2. 7-day focus chart as the hero visual
                        FocusSparkChart(
                            chartData: weekChartData,
                            dominantColor: dominantColor,
                            theme: theme
                        )

                        // 3. Compact stats row — always 7-day totals to match the chart above.
                        DashboardCompactStats(
                            formattedTotalTime: weekFormattedTotalTime,
                            sessionsCompleted: weekSessionsCompleted,
                            theme: theme
                        )

                        // 4. Review entry points with live preview lines
                        DashboardReflectionActions(
                            onWeeklyReview:  { store.send(.weeklyReviewTapped) },
                            onMonthlyReview: { store.send(.monthlyReviewTapped) },
                            weeklyPreview: weeklyPreviewLine,
                            monthlyPreview: monthlyPreviewLine
                        )

                        // 5. Full analytics section (period picker + charts)
                        analyticsSectionHeader

                        DashboardChartsContent(store: store)
                    }
                }
                .conditionalAnimation(MotionTokens.smooth, value: store.chartData)
                .conditionalAnimation(MotionTokens.snappy, value: store.currentStreakDays)
            }
            .padding(.horizontal, 20)
            .padding(.top, 18)
            .padding(.bottom, 32)
            .contentMaxWidth()
        }
        .primaryScrollEdgeEffect()
        .background(Color.pepinilloSystemGroupedBackground)
        .scrollContentBackground(.hidden)
        .refreshable { store.send(.refresh) }
        .navigationTitle(String(localized: "Dashboard"))
        .toolbar {
            ToolbarItemGroup(placement: .topBarTrailing) {
                Button {
                    store.send(.calendarTapped)
                } label: {
                    Label(String(localized: "Calendar"), systemImage: "calendar")
                }

                // Reviews menu — Weekly + Monthly in one icon, with optional AI submenu.
                Menu {
                    Button {
                        store.send(.weeklyReviewTapped)
                    } label: {
                        Label(String(localized: "Weekly Review"), systemImage: "calendar.badge.clock")
                    }
                    Button {
                        store.send(.monthlyReviewTapped)
                    } label: {
                        Label(String(localized: "Monthly Review"), systemImage: "calendar.badge.checkmark")
                    }
                    if AppConfig.aiInsightsEnabled {
                        Divider()
                        Button {
                            store.send(.aiReportTapped(.week))
                        } label: {
                            Label(String(localized: "Weekly AI Report"), systemImage: "sparkles")
                        }
                        Button {
                            store.send(.aiReportTapped(.month))
                        } label: {
                            Label(String(localized: "Monthly AI Report"), systemImage: "sparkles")
                        }
                    }
                } label: {
                    Label(String(localized: "Reviews"), systemImage: "calendar.badge.clock")
                        .accessibilityLabel(String(localized: "dashboard.toolbar.reviews.label",
                                                   defaultValue: "Open weekly or monthly review"))
                }
            }
        }
        .onAppear { store.send(.onAppear) }
    }

    // MARK: - Analytics Section Header

    private var analyticsSectionHeader: some View {
        let isLargeText = dynamicTypeSize.isAccessibilitySize
        let layout = isLargeText
            ? AnyLayout(VStackLayout(alignment: .leading))
            : AnyLayout(HStackLayout())
        return layout {
            Text(String(localized: "Analytics"))
                .font(.title3.weight(.semibold))
            if !isLargeText { Spacer() }
            periodPicker
        }
    }

    private var periodPicker: some View {
        Picker(String(localized: "Period"), selection: Binding(
            get: { store.period },
            set: { store.send(.periodChanged($0)) }
        )) {
            ForEach(AnalyticsFeature.State.Period.allCases, id: \.self) { period in
                Text(period.displayName).tag(period)
            }
        }
        .pickerStyle(.segmented)
        .frame(width: sizeClass == .regular ? 220 : 180)
    }

    // MARK: - Helpers

    /// Always the last 7 days of data, regardless of which period the picker shows.
    private var weekChartData: [AnalyticsFeature.State.DayPoint] {
        if store.period == .week {
            return store.chartData
        }
        // When a different period is selected, slice the last 7 points.
        let all = store.chartData
        guard all.count >= 7 else { return all }
        return Array(all.suffix(7))
    }

    private var dominantColor: Color {
        theme.color(for: store.dominantMode ?? .pomodoro)
    }

    private var formattedTotalTime: String {
        let hours = store.totalFocusMinutes / 60
        let minutes = store.totalFocusMinutes % 60
        if hours > 0 {
            return String(localized: "\(hours)h \(minutes)m")
        }
        return String(localized: "\(minutes)m")
    }

    /// Total focus minutes for the last 7 days (matches the 7-day spark chart, always).
    private var weekTotalMinutes: Int {
        weekChartData.reduce(0) { $0 + $1.totalMinutes }
    }

    /// Formatted focus time for the last 7 days — used by the compact stats row.
    private var weekFormattedTotalTime: String {
        formatMinutes(weekTotalMinutes)
    }

    /// Session count for the last 7 days — used by the compact stats row.
    private var weekSessionsCompleted: Int {
        weekChartData.reduce(0) { $0 + $1.sessionsCompleted }
    }

    /// Live preview line for the Weekly Review row.
    private var weeklyPreviewLine: String? {
        guard store.hasLoadedData else { return nil }
        let points = weekChartData
        let totalMinutes = points.reduce(0) { $0 + $1.totalMinutes }
        let totalSessions = points.reduce(0) { $0 + $1.sessionsCompleted }
        guard totalMinutes > 0 || totalSessions > 0 else { return nil }
        let timeStr = formatMinutes(totalMinutes)
        return String(
            localized: "dashboard.reflection.weekly.preview",
            defaultValue: "\(timeStr) focused in \(totalSessions) sessions this week"
        )
    }

    /// Live preview line for the Monthly Review row.
    /// Only shown when the period picker is on 30D so the totals are month-scale.
    private var monthlyPreviewLine: String? {
        guard store.hasLoadedData, store.period == .month else { return nil }
        guard store.totalFocusMinutes > 0 || store.sessionsCompleted > 0 else { return nil }
        let timeStr = formatMinutes(store.totalFocusMinutes)
        return String(
            localized: "dashboard.reflection.monthly.preview",
            defaultValue: "\(timeStr) focused in \(store.sessionsCompleted) sessions this month"
        )
    }

    private func formatMinutes(_ minutes: Int) -> String {
        let h = minutes / 60
        let m = minutes % 60
        if h > 0 { return m > 0 ? "\(h)h \(m)m" : "\(h)h" }
        return "\(m)m"
    }
}

// MARK: - Streak Hero Card

/// Large streak card — the emotional anchor at the top of the dashboard.
private struct StreakHeroCard: View {
    let streakDays: Int
    let streakProtectionApplied: Bool
    let focusedToday: Bool
    let theme: AppTheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    private var caption: String {
        if focusedToday { return String(localized: "Today counts. Nice work!") }
        return streakDays > 0
            ? String(localized: "Keep the chain alive today.")
            : String(localized: "Start one focused session today.")
    }

    var body: some View {
        HStack(spacing: 20) {
            // Flame icon + optional shield badge
            ZStack(alignment: .bottomTrailing) {
                Image(systemName: "flame.fill")
                    .font(.system(size: 42, weight: .semibold))
                    .foregroundStyle(theme.streakColor)
                    .frame(width: 64, height: 64)
                    .background(theme.streakColor.opacity(0.12), in: Circle())
                    .accessibilityHidden(true)

                if streakProtectionApplied {
                    Image(systemName: "shield.fill")
                        .font(.system(size: 14, weight: .bold))
                        .foregroundStyle(.white)
                        .frame(width: 24, height: 24)
                        .background(theme.streakColor, in: Circle())
                        .offset(x: 3, y: 3)
                        .accessibilityHidden(true)
                }
            }

            VStack(alignment: .leading, spacing: 4) {
                let countLayout = dynamicTypeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: 0))
                    : AnyLayout(HStackLayout(alignment: .firstTextBaseline, spacing: 8))
                countLayout {
                    Text("\(streakDays)")
                        .font(NumericFont.heroStat())
                        .foregroundStyle(.primary)
                        .contentTransition(.numericText())
                        .conditionalAnimation(MotionTokens.snappy, value: streakDays)
                        .minimumScaleFactor(0.6)
                        .lineLimit(1)
                    // #1131: "0 día de racha" read wrong — singular only for 1.
                    Text(streakDays == 1
                         ? String(localized: "day streak")
                         : String(localized: "days streak"))
                        .font(.title3.weight(.semibold))
                        .foregroundStyle(.primary)
                }

                if streakProtectionApplied {
                    Text(String(localized: "streak.protection.caption",
                                defaultValue: "Streak protected · Pepinillo+ skip used"))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .accessibilityLabel(String(localized: "streak.protection.accessibility",
                                                   defaultValue: "Streak protected by Pepinillo+ skip"))
                } else {
                    Text(caption)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                }
            }

            Spacer(minLength: 0)
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.hero)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(
            streakProtectionApplied
                ? String(localized: "\(streakDays) day streak, protected by Pepinillo+")
                : String(localized: "\(streakDays) day streak")
        )
    }
}

// MARK: - Compact Stats Row

/// Single row showing focus time + sessions — appears once below the chart.
private struct DashboardCompactStats: View {
    let formattedTotalTime: String
    let sessionsCompleted: Int
    let theme: AppTheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    var body: some View {
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8))
            : AnyLayout(HStackLayout(spacing: 12))
        layout {
            compactStat(
                icon: "clock.fill",
                value: formattedTotalTime,
                label: String(localized: "focused"),
                color: .teal
            )

            if !dynamicTypeSize.isAccessibilitySize {
                Divider()
                    .frame(height: 32)
            }

            compactStat(
                icon: "checkmark.circle.fill",
                value: "\(sessionsCompleted)",
                label: sessionsCompleted == 1 ? String(localized: "session") : String(localized: "sessions"),
                color: theme.flowtimeColor
            )

            if !dynamicTypeSize.isAccessibilitySize { Spacer(minLength: 0) }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(Text(verbatim: "\(formattedTotalTime) \(String(localized: "focused")), \(sessionsCompleted) \(sessionsCompleted == 1 ? String(localized: "session") : String(localized: "sessions"))"))
    }

    private func compactStat(icon: String, value: String, label: String, color: Color) -> some View {
        HStack(spacing: 8) {
            Image(systemName: icon)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(color)
                .accessibilityHidden(true)
            Text(value)
                .font(NumericFont.kpi())
                .foregroundStyle(.primary)
            Text(label)
                .font(.caption)
                .foregroundStyle(.secondary)
        }
    }
}

// MARK: - 7-Day Focus Spark Chart

/// Hero bar chart for the last 7 days. Bars grow in on appear (Reduce Motion aware).
struct FocusSparkChart: View {
    let chartData: [AnalyticsFeature.State.DayPoint]
    let dominantColor: Color
    let theme: AppTheme

    @State private var appeared = false
    @State private var selectedDate: Date?

    private var averageMinutes: Double {
        guard !chartData.isEmpty else { return 0 }
        let total = chartData.reduce(0) { $0 + $1.totalMinutes }
        return Double(total) / Double(chartData.count)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(String(localized: "Focus this week"))
                    .font(.headline)
                    .accessibilityAddTraits(.isHeader)
                Spacer()
                if let avg = averageAnnotation {
                    Text(avg)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            let chartYMax = DashboardChartScale.yMax(minutes: chartData.map(\.totalMinutes))
            Chart {
                // Average rule mark
                if averageMinutes > 0 {
                    RuleMark(y: .value(String(localized: "Average"), averageMinutes))
                        .foregroundStyle(dominantColor.opacity(0.35))
                        .lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4]))
                        .annotation(position: .trailing, spacing: 4) {
                            Text(String(localized: "avg"))
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        .accessibilityHidden(true)
                }

                ForEach(chartData) { point in
                    let isToday = Calendar.current.isDateInToday(point.date)
                    let isSelected = selectedDate.map {
                        Calendar.current.isDate($0, inSameDayAs: point.date)
                    } == true

                    BarMark(
                        x: .value(
                            String(localized: "Day"),
                            point.date,
                            unit: .day
                        ),
                        y: .value(
                            String(localized: "Minutes"),
                            appeared
                                ? DashboardChartScale.barValue(minutes: point.totalMinutes, yMax: chartYMax)
                                : 0
                        )
                    )
                    .foregroundStyle(
                        isToday
                            ? dominantColor
                            : isSelected
                                ? dominantColor.opacity(0.85)
                                : selectedDate != nil
                                    ? dominantColor.opacity(0.25)
                                    : dominantColor.opacity(0.6)
                    )
                    .cornerRadius(5)
                    // The weekday is the label; minutes (or "No data") ride in
                    // the value below, so VoiceOver reads them once and localized.
                    .accessibilityLabel(point.date.formatted(.dateTime.weekday(.wide)))
                    .accessibilityValue(
                        point.totalMinutes > 0
                        ? String(localized: "\(point.totalMinutes) minutes")
                        : String(localized: "No data")
                    )
                }

                // Selected annotation
                if let selected = selectedDate,
                   let point = chartData.first(where: { Calendar.current.isDate($0.date, inSameDayAs: selected) }) {
                    RuleMark(x: .value(String(localized: "Selected"), point.date, unit: .day))
                        .foregroundStyle(dominantColor.opacity(0.25))
                        .lineStyle(StrokeStyle(lineWidth: 1, dash: [4]))
                        .annotation(position: .top, spacing: 4) {
                            VStack(spacing: 2) {
                                Text(point.date.formatted(.dateTime.weekday(.abbreviated)))
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                                Text(point.totalMinutes > 0
                                     ? String(localized: "\(point.totalMinutes) min")
                                     : String(localized: "No focus"))
                                    .font(.caption.weight(.semibold))
                            }
                            .padding(.horizontal, 8)
                            .padding(.vertical, 4)
                            .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 7))
                        }
                }
            }
            .chartXSelection(value: $selectedDate)
            .chartXAxis {
                AxisMarks(values: .stride(by: .day)) { value in
                    AxisValueLabel(centered: true) {
                        if let date = value.as(Date.self) {
                            let isToday = Calendar.current.isDateInToday(date)
                            Text(date.formatted(.dateTime.weekday(.narrow)))
                                .font(.caption2)
                                .fontWeight(isToday ? .bold : .regular)
                                .foregroundStyle(isToday ? dominantColor : .secondary)
                        }
                    }
                }
            }
            .chartYAxis(.hidden)
            // #1131: a fixed floor keeps an empty week flat instead of
            // stretching the 1-minute stubs to full height.
            .chartYScale(domain: 0...chartYMax)
            .frame(height: 140)
            .conditionalAnimation(MotionTokens.snappy, value: selectedDate)
            .accessibilityLabel(String(localized: "dashboard.chart.weeklyBars.label",
                                       defaultValue: "Bar chart showing focus minutes for each day of the last 7 days"))
        }
        .padding(16)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
        .onAppear {
            appeared = true
        }
        // #1040 S4: one entrance vocabulary — the shared hero token, not a
        // bespoke spring per chart.
        .conditionalAnimation(MotionTokens.heroEntrance, value: appeared)
    }

    private var averageAnnotation: String? {
        guard averageMinutes >= 1 else { return nil }
        let mins = Int(averageMinutes.rounded())
        return String(localized: "~\(FocusTimeFormatting.compact(mins)) avg")
    }
}

// MARK: - Weekly chart scale (#1131)

/// Y scale for the weekly bars: never shorter than `minimumDomain` minutes,
/// so a week without sessions shows flat stubs instead of full-height bars.
enum DashboardChartScale {
    static let minimumDomain = 30
    /// Fraction of the domain drawn for a day with no focus, so it stays visible.
    static let emptyStubFraction = 0.03

    static func yMax(minutes: [Int]) -> Int {
        max(minutes.max() ?? 0, minimumDomain)
    }

    static func barValue(minutes: Int, yMax: Int) -> Double {
        minutes > 0 ? Double(minutes) : Double(yMax) * emptyStubFraction
    }
}
