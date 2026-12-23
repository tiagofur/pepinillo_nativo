// MacStatisticsView.swift
// Pepinillo — native macOS statistics window
//
// The F4 window from the design contract: period-switchable focus chart
// (7D/30D/Year) over the shared AnalyticsFeature state. The Year period is
// aggregated into weekly buckets client-side; month and week render daily bars.

import AppKit
import Charts
import ComposableArchitecture
import SwiftUI

struct MacStatisticsView: View {
    @Bindable var store: StoreOf<AnalyticsFeature>

    @Environment(\.appTheme) private var theme

    /// Local-only foreground rollup written by `MacActivitySampler`; created
    /// lazily so the JSON file is not read on every render.
    @State private var activityStore: AppActivityUsageStore?
    @State private var topActivity: [AppActivitySummary] = []

    /// Date under the finger or pointer on the chart (issue #800). Charts
    /// clears it when the touch lifts or the pointer leaves.
    @State private var selectedDate: Date?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                summaryHeader
                topActivityCard
                chartCard
            }
            .frame(maxWidth: 880, alignment: .leading)
            .frame(maxWidth: .infinity, alignment: .center)
            .padding(24)
        }
        .navigationTitle(String(localized: "Statistics"))
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Picker("Period", selection: periodBinding) {
                    ForEach(AnalyticsFeature.State.Period.allCases, id: \.self) { period in
                        Text(period.displayName).tag(period)
                    }
                }
                .pickerStyle(.segmented)
                .help("Statistics period")
            }

            if AppConfig.aiInsightsEnabled {
                ToolbarItem(placement: .primaryAction) {
                    Menu {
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
                    } label: {
                        Label("Reports", systemImage: "sparkles")
                    }
                    .help("Generate AI reports")
                }
            }
        }
        // Same presentation as the iOS Dashboard sheet; the Pro gate lives in
        // the shared reducer (free users surface the paywall on the main
        // window via focus.showPaywall).
        .sheet(item: $store.scope(state: \.aiReport, action: \.aiReport)) { aiStore in
            AIReportView(store: aiStore)
                .frame(minWidth: 520, minHeight: 600)
        }
        .onAppear {
            store.send(.onAppear)
            refreshTopActivity()
        }
        .onChange(of: store.period) {
            refreshTopActivity()
        }
    }

    private var periodBinding: Binding<AnalyticsFeature.State.Period> {
        Binding(
            get: { store.period },
            set: { store.send(.periodChanged($0)) }
        )
    }

    // MARK: - Derived data

    /// One bar in the chart: a day for 7D/30D, a week for Year.
    private struct Bucket: Identifiable {
        let date: Date
        let minutes: Int
        let sessions: Int
        let label: String
        var id: Date { date }
    }

    private var buckets: [Bucket] {
        if store.period != .year {
            return store.chartData.map { point in
                Bucket(
                    date: point.date,
                    minutes: point.totalMinutes,
                    sessions: point.sessionsCompleted,
                    // A weekday alone names four different days in a month.
                    label: store.period == .week
                        ? point.date.formatted(.dateTime.weekday(.wide))
                        : point.date.formatted(.dateTime.month(.abbreviated).day())
                )
            }
        }
        let calendar = Calendar.current
        let grouped = Dictionary(grouping: store.chartData) { point in
            calendar.dateInterval(of: .weekOfYear, for: point.date)?.start ?? point.date
        }
        return grouped
            .map { date, points in
                Bucket(
                    date: date,
                    minutes: points.reduce(0) { $0 + $1.totalMinutes },
                    sessions: points.reduce(0) { $0 + $1.sessionsCompleted },
                    label: date.formatted(.dateTime.month(.abbreviated).day())
                )
            }
            .sorted { $0.date < $1.date }
    }

    private var totalMinutes: Int {
        buckets.reduce(0) { $0 + $1.minutes }
    }

    private var totalSessions: Int {
        buckets.reduce(0) { $0 + $1.sessions }
    }

    private var bestBucket: Bucket? {
        buckets.filter { $0.minutes > 0 }.max { $0.minutes < $1.minutes }
    }

    // MARK: - Header

    private var summaryHeader: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline, spacing: 14) {
                Text(macDurationText(TimeInterval(totalMinutes) * 60))
                    .font(.system(.largeTitle, design: .rounded).weight(.semibold))
                    .monospacedDigit()
                    .contentTransition(.numericText())
                Text(store.period.displayName)
                    .font(.callout)
                    .foregroundStyle(.secondary)
            }
            // #1051 S7: the shared transaction — the big figure's
            // numericText rides it on period change.
            .conditionalAnimation(MotionTokens.smooth, value: store.period)

            HStack(spacing: 16) {
                Label {
                    Text("\(totalSessions) sessions")
                } icon: {
                    Image(systemName: "checkmark.circle")
                        .foregroundStyle(theme.color(for: .flowtime))
                }
                if let bestBucket {
                    Label {
                        if store.period == .year {
                            Text("Best week: \(weekRange(bestBucket.date))")
                        } else {
                            Text("Best day: \(bestBucket.label)")
                        }
                    } icon: {
                        Image(systemName: "star")
                            .foregroundStyle(theme.streakColor)
                    }
                }
                Label {
                    Text(store.currentStreakText)
                } icon: {
                    Image(systemName: "flame.fill")
                        .foregroundStyle(theme.streakColor)
                }
            }
            .font(.callout)
            .foregroundStyle(.secondary)
        }
    }

    // MARK: - Top activity

    private func refreshTopActivity() {
        if activityStore == nil {
            activityStore = AppActivityUsageStore()
        }
        topActivity = activityStore?.topApps(
            limit: 4,
            daysBack: store.period.days,
            reference: .now
        ) ?? []
    }

    /// Foreground apps captured during focus sessions (opt-in sampler). The
    /// card stays hidden until the sampler has written at least one rollup.
    private var topActivityCard: some View {
        // #1051 S7: gates OUTSIDE the conditional — a modifier that enters
        // with the branch cannot animate its own insertion.
        Group {
            if !topActivity.isEmpty {
                VStack(alignment: .leading, spacing: 12) {
                    Text("Top activity")
                        .font(.headline)
                    HStack(spacing: 16) {
                        ForEach(topActivity, id: \.bundleID) { app in
                            topActivityIcon(app)
                        }
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(16)
                .pepinilloMatteCard()
                .conditionalTransition(.opacity)
            }
        }
        .conditionalAnimation(MotionTokens.smooth, value: topActivity.isEmpty)
    }

    private func topActivityIcon(_ app: AppActivitySummary) -> some View {
        VStack(spacing: 4) {
            Group {
                if let appURL = NSWorkspace.shared.urlForApplication(withBundleIdentifier: app.bundleID) {
                    Image(nsImage: NSWorkspace.shared.icon(forFile: appURL.path))
                        .resizable()
                } else {
                    Image(systemName: "app.dashed")
                        .font(.system(size: 26))
                        .foregroundStyle(.secondary)
                }
            }
            .frame(width: 32, height: 32)

            // Touch path (guide R1): a finger never reveals the tooltip, so
            // the essential data (name + time) sits beside the glyph instead
            // of living only behind .help().
            Text(app.name)
                .font(.caption)
                .lineLimit(1)
                .truncationMode(.tail)
            Text(macDurationText(app.seconds))
                .font(.caption2)
                .foregroundStyle(.secondary)
                .monospacedDigit()
        }
        .frame(width: 76)
        .help("\(app.name) · \(macDurationText(app.seconds))")
        .accessibilityLabel(Text("\(app.name), \(macDurationText(app.seconds))"))
    }

    // MARK: - Chart

    private var chartCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            if totalMinutes <= 0 {
                Text("No sessions in this period")
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .padding(.vertical, 24)
            } else {
                chart
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .pepinilloMatteCard()
    }

    private var chart: some View {
        Chart {
            ForEach(buckets) { bucket in
                BarMark(
                    x: .value("Day", bucket.date, unit: bucketUnit),
                    y: .value("Minutes", bucket.minutes)
                )
                .foregroundStyle(theme.color(for: .pomodoro).opacity(0.85))
                .cornerRadius(3)
            }

            // Scrubbing callout: exact day (or week, on Year), focus time
            // and sessions for the bar under the finger or pointer.
            if let selected = selectedBucket {
                RuleMark(x: .value("Day", selected.date, unit: bucketUnit))
                    .foregroundStyle(.secondary.opacity(0.35))
                    .annotation(
                        position: .top,
                        overflowResolution: .init(x: .fit(to: .chart), y: .disabled)
                    ) {
                        chartCallout(for: selected)
                    }
            }
        }
        .chartXSelection(value: $selectedDate)
        .chartXAxis {
            if store.period == .year {
                AxisMarks(values: .stride(by: .month)) { _ in
                    AxisGridLine()
                        .foregroundStyle(.quaternary)
                    AxisValueLabel(format: .dateTime.month(.abbreviated))
                        .font(.caption)
                }
            } else {
                AxisMarks(values: labelledDays) { _ in
                    AxisValueLabel(
                        format: store.period == .week
                            ? .dateTime.weekday(.narrow)
                            : .dateTime.day().month(.abbreviated),
                        anchor: .top
                    )
                    .font(.caption)
                }
            }
        }
        .chartYAxis {
            AxisMarks(position: .trailing) { value in
                AxisGridLine()
                    .foregroundStyle(.quaternary)
                AxisValueLabel {
                    if let minutes = value.as(Int.self) {
                        Text("\(minutes) min")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
        .frame(minHeight: 220)
        .accessibilityLabel(Text("Focus minutes for the selected period"))
        .accessibilityValue(Text("\(totalMinutes) minutes"))
    }

    /// Noon of each labelled day, the middle of its bar. A month shows one day in
    /// five, counted back from today: thirty letters say nothing.
    private var labelledDays: [Date] {
        let step = store.period == .week ? 1 : 5
        return buckets.reversed().enumerated()
            .filter { $0.offset % step == (step == 1 ? 0 : 1) }
            .map { $0.element.date.addingTimeInterval(12 * 3600) }
    }

    private var bucketUnit: Calendar.Component {
        store.period == .year ? .weekOfYear : .day
    }

    private var selectedBucket: Bucket? {
        guard let selectedDate else { return nil }
        let calendar = Calendar.current
        return buckets.first { bucket in
            calendar.isDate(bucket.date, equalTo: selectedDate, toGranularity: bucketUnit)
        }
    }

    /// The exact day, or the week's date range on the Year period.
    private func calloutTitle(for bucket: Bucket) -> String {
        guard store.period == .year else {
            return bucket.date.formatted(.dateTime.weekday(.wide).day().month(.abbreviated))
        }
        return weekRange(bucket.date)
    }

    private func weekRange(_ date: Date) -> String {
        guard let week = Calendar.current.dateInterval(of: .weekOfYear, for: date),
              let lastDay = Calendar.current.date(byAdding: .day, value: -1, to: week.end)
        else { return date.formatted(.dateTime.day().month(.abbreviated)) }
        return (week.start..<lastDay).formatted(.interval.day().month(.abbreviated))
    }

    private func chartCallout(for bucket: Bucket) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(calloutTitle(for: bucket))
                .font(.caption)
                .foregroundStyle(.secondary)
            HStack(spacing: 6) {
                Text(macDurationText(TimeInterval(bucket.minutes) * 60))
                    .font(.callout.weight(.semibold))
                    .monospacedDigit()
                Text("\(bucket.sessions) sessions")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 8))
        .accessibilityElement(children: .combine)
    }
}
