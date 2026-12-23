// AIInsightsContent.swift
// Pepinillo — Deep Work Companion for Apple
//
// Shared AI Insights content used inside Weekly and Monthly Review tabs.
// Generates a productivity report with score, highlights, patterns,
// and actionable recommendations.
// Uses Apple Foundation Models (iOS 26+) with template fallback.

import SwiftData
import SwiftUI
import ComposableArchitecture

struct AIInsightsContent: View {
    let period: ReportPeriod
    let analyticsStore: StoreOf<AnalyticsFeature>

    @Environment(\.appTheme) private var theme
    @Environment(\.modelContext) private var modelContext
    @State private var reportStore: StoreOf<AIReportFeature>?

    var body: some View {
        VStack(spacing: 16) {
            if let reportStore {
                AIReportContentView(
                    store: reportStore,
                    period: period,
                    theme: theme
                )
            } else {
                loadingState
            }
        }
        .onAppear {
            if reportStore == nil {
                reportStore = Store(initialState: AIReportFeature.State(period: period)) {
                    AIReportFeature()
                } withDependencies: {
                    // A store of its own does not inherit the app's client: with
                    // the empty default every report was written from no sessions.
                    $0.persistenceClient = PersistenceClient.live(container: modelContext.container)
                }
            }
        }
    }

    private var loadingState: some View {
        VStack(spacing: 16) {
            Spacer()
                .frame(height: 80)
            ProgressView()
                .scaleEffect(1.5)
            Text(String(localized: "Preparing AI Insights..."))
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Spacer()
        }
    }
}

// MARK: - Report Content (richer version with Productivity Score)

struct AIReportContentView: View {
    @Bindable var store: StoreOf<AIReportFeature>
    let period: ReportPeriod
    /// #1040 S3: the score ring draws itself in on mount and on regenerate.
    @State private var scoreAppeared = false
    let theme: AppTheme

    var body: some View {
        ZStack {
            // #1040 S3: mirror the sheet's renderer — regeneration keeps the
            // previous report on screen under a scrim instead of blanking it.
            if let report = store.report {
                reportContent(report)
            } else if store.error == nil {
                loadingBeforeGenerate
            }

            if let error = store.error, store.report == nil {
                errorView(error)
            }

            if store.isGenerating, store.report != nil {
                ProgressView()
                    .scaleEffect(1.5)
                    .frame(maxWidth: .infinity, minHeight: 220)
                    .background(.ultraThinMaterial)
                    .accessibilityLabel(String(localized: "Regenerating report"))
            }

            if let error = store.error, store.report != nil {
                // Regeneration failed with a previous report present: surface
                // the error without discarding the report (sheet parity).
                Label(error, systemImage: "exclamationmark.triangle.fill")
                    .font(.footnote)
                    .foregroundStyle(.red)
                    .padding(.horizontal, 16)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                    .accessibilityLabel(error)
            }
        }
        .conditionalTransition(.opacity)
        .conditionalAnimation(MotionTokens.smooth, value: store.isGenerating)
        // A cached report arrives without generating.
        .conditionalAnimation(MotionTokens.smooth, value: store.report == nil)
        // Auto-load ONCE per appearance, at container level — mirroring the
        // sheet. Firing it from `loadingBeforeGenerate` re-triggered
        // generation on every retry-from-error (reviewer round 2).
        .onAppear { store.send(.onAppear) }
    }

    private var loadingBeforeGenerate: some View {
        VStack(spacing: 16) {
            Spacer()
                .frame(height: 80)
            ProgressView()
                .scaleEffect(1.5)
            Text(String(localized: "Analyzing your patterns..."))
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Spacer()
        }
    }

    // MARK: - Error

    private func errorView(_ error: String) -> some View {
        VStack(spacing: 16) {
            Spacer()
                .frame(height: 60)

            Image(systemName: "exclamationmark.triangle")
                .font(.system(size: 40))
                .foregroundStyle(.orange)
                .accessibilityHidden(true)

            Text(String(localized: "Could not generate report"))
                .font(.headline)

            Text(error)
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 32)

            Button {
                store.send(.generateTapped)
            } label: {
                Label(String(localized: "Try Again"), systemImage: "arrow.clockwise")
            }
            .buttonStyle(.borderedProminent)

            Spacer()
        }
    }

    // MARK: - Report Content

    private func reportContent(_ report: ProductivityReportDTO) -> some View {
        VStack(spacing: 20) {
            // Headline
            headlineSection(report)

            // Productivity Score
            productivityScoreCard(report)

            // Highlights
            if !report.highlights.isEmpty {
                highlightsSection(report.highlights)
            }

            // Insights grouped by category
            let grouped = groupedInsights(report.insights)

            if let achievements = grouped["achievement"], !achievements.isEmpty {
                insightsSection(
                    title: String(localized: "Achievements"),
                    icon: "trophy.fill",
                    color: .yellow,
                    insights: achievements
                )
            }

            if let patterns = grouped["pattern"], !patterns.isEmpty {
                insightsSection(
                    title: String(localized: "Patterns Detected"),
                    icon: "chart.line.uptrend.xyaxis",
                    color: .blue,
                    insights: patterns
                )
            }

            if let improvements = grouped["improvement"], !improvements.isEmpty {
                insightsSection(
                    title: String(localized: "Areas to Improve"),
                    icon: "arrow.up.circle.fill",
                    color: .green,
                    insights: improvements
                )
            }

            // Recommendations
            if !report.recommendations.isEmpty {
                recommendationsSection(report.recommendations)
            }

            // Regenerate
            Button {
                store.send(.generateTapped)
            } label: {
                Label(String(localized: "Regenerate Insights"), systemImage: "arrow.clockwise")
                    .font(.subheadline)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
            }
            .buttonStyle(.bordered)
            .padding(.horizontal, 16)

            Text(String(localized: "Generated \(report.generatedAt, format: .dateTime.month().day().hour().minute())"))
                .font(.caption2)
                .foregroundStyle(.tertiary)
        }
        .padding(.vertical, 8)
        .padding(.bottom, 32)
    }

    // MARK: - Headline

    private func headlineSection(_ report: ProductivityReportDTO) -> some View {
        VStack(spacing: 8) {
            Image(systemName: "sparkles")
                .font(.title2)
                .foregroundStyle(.teal)
                .accessibilityHidden(true)

            Text(report.title)
                .font(.title3.bold())
                .multilineTextAlignment(.center)
                .padding(.horizontal, 24)
        }
        .padding(.top, 8)
    }

    // MARK: - Productivity Score

    @ViewBuilder
    private func productivityScoreCard(_ report: ProductivityReportDTO) -> some View {
        if let score = score(of: report) {
            scoreCard(score)
        }
    }

    private func scoreCard(_ score: Int) -> some View {
        let color = scoreColor(score)
        let label = scoreLabel(score)

        return VStack(spacing: 12) {
            Text(String(localized: "Focus Score"))
                .font(.subheadline.weight(.medium))
                .foregroundStyle(.secondary)

            ZStack {
                Circle()
                    .stroke(Color(.tertiarySystemFill), lineWidth: 8)
                    .frame(width: 100, height: 100)

                Circle()
                    .trim(from: 0, to: scoreAppeared ? CGFloat(score) / 100 : 0)
                    .stroke(color.gradient, style: StrokeStyle(lineWidth: 8, lineCap: .round))
                    .frame(width: 100, height: 100)
                    .rotationEffect(.degrees(-90))

                Text("\(score)")
                    .font(.system(size: 32, weight: .bold, design: .rounded))
                    .foregroundStyle(color)
                    .contentTransition(.numericText())
            }
            .onAppear { scoreAppeared = true }
            // #1040 S3: the ring draws in on mount and animates on regenerate.
            .conditionalAnimation(MotionTokens.smooth, value: scoreAppeared)
            .conditionalAnimation(MotionTokens.smooth, value: score)

            Text(label)
                .font(.caption.weight(.medium))
                .foregroundStyle(color)
        }
        .padding(20)
        .frame(maxWidth: .infinity)
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16))
        .padding(.horizontal, 16)
    }

    // MARK: - Highlights

    private func highlightsSection(_ highlights: [String]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Label(String(localized: "Highlights"), systemImage: "sparkles")
                .font(.subheadline.weight(.semibold))

            ForEach(Array(highlights.enumerated()), id: \.offset) { _, highlight in
                HStack(alignment: .top, spacing: 10) {
                    Image(systemName: "star.fill")
                        .font(.caption)
                        .foregroundStyle(theme.pomodoroColor)
                        .padding(.top, 3)
                        .accessibilityHidden(true)
                    Text(highlight)
                        .font(.subheadline)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
        .padding(.horizontal, 16)
    }

    // MARK: - Insights Section

    private func insightsSection(title: String, icon: String, color: Color, insights: [ReportInsight]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Label(title, systemImage: icon)
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(color)

            ForEach(insights) { insight in
                HStack(alignment: .top, spacing: 10) {
                    Image(systemName: iconForCategory(insight.category))
                        .font(.caption)
                        .foregroundStyle(color)
                        .padding(.top, 3)
                        .accessibilityHidden(true)
                    Text(insight.text)
                        .font(.subheadline)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(color.opacity(0.06))
                .clipShape(RoundedRectangle(cornerRadius: 10))
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
        .padding(.horizontal, 16)
    }

    // MARK: - Recommendations

    private func recommendationsSection(_ recommendations: [String]) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Label(String(localized: "Recommendations"), systemImage: "lightbulb.fill")
                .font(.subheadline.weight(.semibold))
                .foregroundStyle(.orange)

            ForEach(Array(recommendations.enumerated()), id: \.offset) { index, recommendation in
                HStack(alignment: .top, spacing: 10) {
                    Text("\(index + 1).")
                        .font(.subheadline.weight(.bold))
                        .foregroundStyle(.orange)
                        .frame(width: 20, alignment: .leading)
                    Text(recommendation)
                        .font(.subheadline)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.card)
        .padding(.horizontal, 16)
    }

    // MARK: - Score Helpers

    /// The focus score of the period, from the data the report was written from.
    private func score(of report: ProductivityReportDTO) -> Int? {
        guard let data = report.rawPayload.data(using: .utf8),
              let payload = try? JSONDecoder().decode(ReportPayload.self, from: data),
              payload.summary.sessions > 0 else { return nil }
        return payload.summary.focusQualityScore
    }

    private func scoreColor(_ score: Int) -> Color {
        switch score {
        case 80...100: return .green
        case 60..<80:  return .teal
        case 40..<60:  return .orange
        default:       return .red
        }
    }

    private func scoreLabel(_ score: Int) -> String {
        switch score {
        case 90...100: return String(localized: "Outstanding")
        case 80..<90:  return String(localized: "Excellent")
        case 70..<80:  return String(localized: "Great")
        case 60..<70:  return String(localized: "Good")
        case 50..<60:  return String(localized: "Building")
        case 40..<50:  return String(localized: "Room to Grow")
        default:       return String(localized: "Getting Started")
        }
    }

    private func iconForCategory(_ category: String) -> String {
        switch category {
        case "achievement":  return "trophy.fill"
        case "pattern":      return "magnifyingglass"
        case "improvement":  return "arrow.up.circle.fill"
        default:             return "circle.fill"
        }
    }

    private func groupedInsights(_ insights: [ReportInsight]) -> [String: [ReportInsight]] {
        Dictionary(grouping: insights, by: \.category)
    }
}
