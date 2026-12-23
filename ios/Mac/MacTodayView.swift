// MacTodayView.swift
// Pepinillo — native macOS Today dashboard

import Charts
import ComposableArchitecture
import SwiftUI

struct MacTodayView: View {
    // Stores, not states: a copied state never shows later changes (#1198).
    let analytics: StoreOf<AnalyticsFeature>
    let tasks: StoreOf<TaskListFeature>
    let onStartFocus: (TaskListFeature.TaskItemState?) -> Void
    let onOpenPlan: () -> Void
    let onRefresh: () -> Void

    @Environment(\.appTheme) private var theme
    @Environment(\.openWindow) private var openWindow

    /// Day under the finger or pointer on the weekly chart (issue #800).
    /// Charts clears it when the touch lifts or the pointer leaves.
    @State private var selectedDay: Date?

    private var tasksCompletedToday: Int {
        tasks.tasks.filter { task in
            guard task.isCompleted else { return false }
            if let completedAt = task.completedAt {
                return Calendar.current.isDateInToday(completedAt)
            }
            // Legacy flag fallback: plan assigned to today or earlier (#991 S6).
            if let planned = task.plannedDate {
                return planned <= Calendar.current.startOfDay(for: .now)
            }
            return task.scheduledForToday
        }.count
    }

    private var isTaskInToday: (TaskListFeature.TaskItemState) -> Bool {
        { task in
            if case .today = TaskPlanning.bucket(
                plannedDate: task.plannedDate,
                dueDate: task.dueDate,
                scheduledForToday: task.scheduledForToday,
                isCompleted: task.isCompleted
            ) {
                return true
            }
            return false
        }
    }

    private var nextTask: TaskListFeature.TaskItemState? {
        tasks.tasks
            .filter { isTaskInToday($0) && !$0.isCompleted }
            .sorted {
                if $0.priority != $1.priority {
                    return $0.priority > $1.priority
                }
                return $0.sortOrder < $1.sortOrder
            }
            .first
    }

    private var focusTimeText: String {
        macDurationText(TimeInterval(analytics.todayFocusMinutes) * 60)
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                header
                kpiGrid
                weeklyChartCard
                if !analytics.recentSessions.isEmpty {
                    DashboardReflectionActions(
                        onWeeklyReview: { analytics.send(.weeklyReviewTapped) },
                        onMonthlyReview: { analytics.send(.monthlyReviewTapped) },
                        weeklyPreview: weeklyPreviewLine
                    )
                }
                LazyVGrid(
                    columns: [GridItem(.adaptive(minimum: 320), spacing: 24, alignment: .top)],
                    alignment: .leading,
                    spacing: 24
                ) {
                    recentSessionsCard
                    nextFocusCard
                }
            }
            .frame(maxWidth: 980, alignment: .leading)
            .frame(maxWidth: .infinity, alignment: .center)
            .padding(24)
        }
        // Pull-to-refresh for touch (macOS 27 backs it with the system
        // refresh control; earlier releases ignore it). Same action as the
        // toolbar Refresh button, which stays as the pointer/keyboard path.
        .refreshable { onRefresh() }
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button(action: onRefresh) {
                    Label("Refresh", systemImage: "arrow.clockwise")
                }
                .help("Refresh Today")
            }
            ToolbarItem(placement: .primaryAction) {
                Button {
                    analytics.send(.calendarTapped)
                } label: {
                    Label(String(localized: "Calendar"), systemImage: "calendar")
                }
                .help(String(localized: "Calendar"))
            }
            // The Statistics window has no other visible entry (⌘4 / View
            // menu only) — surface it where the analytics live.
            ToolbarItem(placement: .primaryAction) {
                Button {
                    openWindow(id: "statistics")
                } label: {
                    // "chart.bar" (not "chart.bar.square" — that name doesn't
                    // exist in SF Symbols and renders an empty glyph).
                    Label(String(localized: "Statistics"), systemImage: "chart.bar")
                        .labelStyle(.iconOnly)
                }
                .help(String(localized: "Open Statistics (⌘4)"))
                .accessibilityLabel(String(localized: "Statistics"))
            }
        }
    }

    // MARK: - Header

    private var header: some View {
        HStack(alignment: .firstTextBaseline, spacing: 16) {
            VStack(alignment: .leading, spacing: 4) {
                Text(Date.now, format: .dateTime.weekday(.wide).month(.wide).day().year())
                    .font(.title2.weight(.semibold))
                Text("Your focus summary for today")
                    .font(.callout)
                    .foregroundStyle(.secondary)
            }

            Spacer(minLength: 16)

            HStack(spacing: 14) {
                Label {
                    Text(analytics.currentStreakText)
                } icon: {
                    Image(systemName: "flame.fill")
                        .foregroundStyle(theme.streakColor)
                }

                Divider()
                    .frame(height: 18)

                Text("\(focusTimeText) focused")
                    .monospacedDigit()
            }
            .font(.callout.weight(.medium))
            .foregroundStyle(.secondary)
        }
    }

    // MARK: - KPI Grid

    private var kpiGrid: some View {
        LazyVGrid(
            // Four figures, four columns: adaptive ones left an empty fifth.
            columns: Array(repeating: GridItem(.flexible(), spacing: 16), count: 4),
            alignment: .leading,
            spacing: 16
        ) {
            TodayKPI(
                title: "Focus Time",
                value: focusTimeText,
                systemImage: "clock",
                tint: theme.color(for: .pomodoro)
            )
            TodayKPI(
                title: "Sessions",
                value: analytics.todaySessions.formatted(),
                systemImage: "checkmark.circle",
                tint: theme.color(for: .flowtime)
            )
            TodayKPI(
                title: "Streak",
                value: analytics.currentStreakDays.formatted(),
                systemImage: "flame.fill",
                tint: theme.streakColor
            )
            TodayKPI(
                title: "Tasks Completed",
                value: tasksCompletedToday.formatted(),
                systemImage: "checklist",
                tint: theme.color(for: .timeBlock)
            )
        }
    }

    // MARK: - Weekly Chart

    /// The analytics period is shared with the Statistics window, which can
    /// switch to 30D/Year; the weekly card always renders the trailing 7 days.
    private var weeklyPoints: [AnalyticsFeature.State.DayPoint] {
        let calendar = Calendar.current
        let cutoff = calendar.date(byAdding: .day, value: -6, to: calendar.startOfDay(for: .now)) ?? .now
        return analytics.chartData.filter { $0.date >= cutoff }
    }

    private var weekMinutes: Int {
        weeklyPoints.reduce(0) { $0 + $1.totalMinutes }
    }

    /// Same preview line as the iPhone card.
    private var weeklyPreviewLine: String? {
        guard weekMinutes > 0 || weekSessions > 0 else { return nil }
        let timeStr = macDurationText(TimeInterval(weekMinutes) * 60)
        let totalSessions = weekSessions
        return String(
            localized: "dashboard.reflection.weekly.preview",
            defaultValue: "\(timeStr) focused in \(totalSessions) sessions this week"
        )
    }

    private var weekSessions: Int {
        weeklyPoints.reduce(0) { $0 + $1.sessionsCompleted }
    }

    private var bestDay: AnalyticsFeature.State.DayPoint? {
        weeklyPoints
            .filter { $0.totalMinutes > 0 }
            .max { $0.totalMinutes < $1.totalMinutes }
    }

    private var weeklyChartCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                Label("Last 7 days", systemImage: "chart.bar")
                    .font(.headline)
                Spacer()
                if weekMinutes > 0 {
                    Text("\(weekSessions) sessions")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            // #1051 S6: empty ⇄ data crossfades instead of popping — the gate
            // on the always-mounted Group supplies the transaction for the
            // branches' default opacity transition.
            Group {
                // Loaded data has a zero point per day, so test the minutes:
                // an unused week is not a blank chart (#1131, #1159).
                if weekMinutes == 0 {
                    Text("No sessions this week")
                        .font(.callout)
                        .foregroundStyle(.secondary)
                        // "None" is only known once the data has loaded.
                        .opacity(analytics.hasLoadedData ? 1 : 0)
                        .padding(.vertical, 8)
                } else {
                    weeklyChart
                    weeklySummary
                }
            }
            .conditionalAnimation(MotionTokens.snappy, value: weekMinutes == 0)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .pepinilloMatteCard()
    }

    /// Focus minutes per day. Today's bar is highlighted; past days render at
    /// reduced emphasis so the current day reads as "where you are".
    private var weeklyChart: some View {
        Chart {
            ForEach(weeklyPoints) { point in
                BarMark(
                    x: .value("Day", point.date, unit: .day),
                    y: .value("Minutes", point.totalMinutes)
                )
                .foregroundStyle(
                    Calendar.current.isDateInToday(point.date)
                        ? theme.color(for: .pomodoro)
                        : theme.color(for: .pomodoro).opacity(0.35)
                )
                .cornerRadius(4)
            }

            // Scrubbing callout: exact day, focus time and sessions for the
            // bar under the finger or pointer (touch-on-mac guide R1 — the
            // numbers no longer live only in the axis).
            if let selected = selectedWeeklyPoint {
                RuleMark(x: .value("Day", selected.date, unit: .day))
                    .foregroundStyle(.secondary.opacity(0.35))
                    .annotation(
                        position: .top,
                        overflowResolution: .init(x: .fit(to: .chart), y: .disabled)
                    ) {
                        chartCallout(
                            title: selected.date.formatted(.dateTime.weekday(.wide).day().month(.abbreviated)),
                            minutes: selected.totalMinutes,
                            sessions: selected.sessionsCompleted
                        )
                    }
            }
        }
        .conditionalAnimation(MotionTokens.snappy, value: selectedWeeklyPoint)
        .chartXSelection(value: $selectedDay)
        .chartXAxis {
            // Noon, the middle of the bar: at the day's start the letter sits
            // under the bar's left edge.
            AxisMarks(values: weeklyPoints.map { $0.date.addingTimeInterval(12 * 3600) }) { _ in
                AxisValueLabel(format: .dateTime.weekday(.narrow), anchor: .top)
                    .font(.caption)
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
        .frame(height: 148)
        .accessibilityLabel(Text("Focus minutes over the last 7 days"))
        .accessibilityValue(Text("\(weekMinutes) minutes"))
    }

    private var selectedWeeklyPoint: AnalyticsFeature.State.DayPoint? {
        guard let selectedDay else { return nil }
        return weeklyPoints.first { Calendar.current.isDate($0.date, inSameDayAs: selectedDay) }
    }

    private func chartCallout(title: String, minutes: Int, sessions: Int) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(.caption)
                .foregroundStyle(.secondary)
            HStack(spacing: 6) {
                Text(macDurationText(TimeInterval(minutes) * 60))
                    .font(.callout.weight(.semibold))
                    .monospacedDigit()
                Text("\(sessions) sessions")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 8))
        .accessibilityElement(children: .combine)
    }

    private var weeklySummary: some View {
        HStack(spacing: 6) {
            Text(macDurationText(TimeInterval(weekMinutes) * 60))
                .font(.callout.weight(.semibold))
                .monospacedDigit()
            Text("this week")
                .font(.callout)
                .foregroundStyle(.secondary)

            if let bestDay {
                Spacer(minLength: 16)
                Text("Best day: \(bestDay.date.formatted(.dateTime.weekday(.wide)))")
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .monospacedDigit()
            }
        }
    }

    // MARK: - Recent Sessions

    private var recentSessionsCard: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("Recent Sessions", systemImage: "clock.arrow.circlepath")
                    .font(.headline)
                Spacer()
                if !analytics.recentSessions.isEmpty {
                    Text("Last 5")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }

            Group {
                if analytics.recentSessions.isEmpty {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(String(localized: "dashboard.empty.title", defaultValue: "Nothing Harvested Yet"))
                            .font(.callout.weight(.medium))
                        Text(String(localized: "dashboard.empty.description",
                                    defaultValue: "Complete your first focus session and your garden's story begins here."))
                            .font(.callout)
                            .foregroundStyle(.secondary)
                    }
                    .padding(.vertical, 8)
                    .opacity(analytics.hasLoadedData ? 1 : 0)
                } else {
                    let sessions = Array(analytics.recentSessions.prefix(5))
                    VStack(spacing: 0) {
                        ForEach(Array(sessions.enumerated()), id: \.element.id) { index, session in
                            recentSessionRow(session)
                            if index < sessions.count - 1 {
                                Divider()
                            }
                        }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .pepinilloMatteCard()
        // #1051 S6: empty ⇄ data crossfades instead of popping.
        .conditionalAnimation(MotionTokens.snappy, value: analytics.recentSessions.isEmpty)
    }

    private func recentSessionRow(_ session: SessionRecordDTO) -> some View {
        let mode = FocusMode(rawValue: session.mode)
        let color = mode.map { theme.color(for: $0) } ?? Color.accentColor
        let taskTitle = linkedTaskTitle(for: session)

        return HStack(spacing: 12) {
            Image(systemName: mode?.systemImage ?? "timer")
                .font(.title3)
                .symbolRenderingMode(.hierarchical)
                .foregroundStyle(color)
                .frame(width: 24)
                .accessibilityHidden(true)

            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 6) {
                    Text(mode?.displayName ?? session.mode)
                        .font(.body.weight(.medium))
                    Text("·")
                        .foregroundStyle(.tertiary)
                        .accessibilityHidden(true)
                    Text(macDurationText(session.actualDuration))
                        .font(.callout)
                        .foregroundStyle(.secondary)
                        .monospacedDigit()
                }

                HStack(spacing: 6) {
                    Text(session.startedAt, format: .dateTime.hour().minute())
                    if let taskTitle {
                        Text("·")
                            .accessibilityHidden(true)
                        Text(taskTitle)
                            .lineLimit(1)
                    }
                }
                .font(.caption)
                .foregroundStyle(.secondary)
            }

            Spacer(minLength: 8)

            if !session.wasCompleted {
                Text("Stopped")
                    .font(.caption2)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.vertical, 8)
        .accessibilityElement(children: .combine)
    }

    private func linkedTaskTitle(for session: SessionRecordDTO) -> String? {
        guard let taskID = session.taskID else { return nil }
        return tasks.tasks[id: taskID]?.title
    }

    // MARK: - Next Focus

    private var nextFocusCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            Label("Next Focus", systemImage: "play.circle")
                .font(.headline)

            if let nextTask {
                HStack(spacing: 10) {
                    Image(systemName: nextTask.energyLevel.icon)
                        .symbolRenderingMode(.hierarchical)
                        .foregroundStyle(nextTask.energyLevel.color)
                        .font(.title3)
                        .frame(width: 24)

                    VStack(alignment: .leading, spacing: 3) {
                        Text(nextTask.title)
                            .font(.body.weight(.medium))
                            .lineLimit(2)
                        Text("Pomodoros: \(nextTask.estimatedPomodoros)")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
            } else {
                VStack(alignment: .leading, spacing: 6) {
                    Text("No task scheduled for today")
                        .font(.body.weight(.medium))
                    Text("Start a free session or choose a task in Plan.")
                        .font(.callout)
                        .foregroundStyle(.secondary)
                }
            }

            Button {
                onStartFocus(nextTask)
            } label: {
                Label("Start Next Focus", systemImage: "play.fill")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .controlSize(.large)

            if nextTask == nil {
                Button("Open Plan", action: onOpenPlan)
                    .buttonStyle(.link)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .pepinilloMatteCard()
        .conditionalAnimation(MotionTokens.snappy, value: nextTask != nil)
        .conditionalTransition(.opacity)
    }
}

private struct TodayKPI: View {
    let title: LocalizedStringKey
    let value: String
    let systemImage: String
    let tint: Color

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            // Color lives in the icon; the caption label stays secondary for
            // AA contrast (the Plan energy/priority cell convention).
            HStack(spacing: 4) {
                Image(systemName: systemImage)
                    .font(.caption2)
                    .foregroundStyle(tint)
                    .accessibilityHidden(true)

                Text(title)
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.secondary)
            }

            Text(value)
                .font(.system(.title2, design: .rounded).weight(.semibold))
                .monospacedDigit()
                // #1051 S6: KPI figures roll when the period changes instead
                // of snapping (parity with DashboardView.swift iOS).
                .contentTransition(.numericText())
                .conditionalAnimation(MotionTokens.smooth, value: value)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .pepinilloMatteCard()
        .accessibilityElement(children: .combine)
    }
}
