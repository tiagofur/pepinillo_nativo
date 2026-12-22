// SessionJournalView.swift
// Pepinillo — Deep Work Companion for Apple
//
// Post-session journal sheet. Shows satisfaction emoji picker and
// a text field for a brief reflection note.

import SwiftUI
import ComposableArchitecture

struct SessionJournalView: View {
    @Bindable var store: StoreOf<SessionJournalFeature>
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 24) {
                    headerSection
                    if let prompt = store.taskPrompt {
                        LinkedTaskPromptCard(prompt: prompt) { store.send(.taskPrompt($0)) }
                    }
                    ratingSection
                    noteSection
                    actionSection
                }
                .padding(.horizontal, 24)
                .padding(.top, 20)
                .padding(.bottom, 32)
            }
            .scrollDismissesKeyboard(.interactively)
            .conditionalAnimation(MotionTokens.snappy, value: store.taskPrompt)
        }
        // The question adds height: let the sheet grow so Save stays reachable.
        .presentationDetents([.height(510), .large])
        .presentationDragIndicator(.visible)
    }

    // MARK: - Subviews

    @ViewBuilder
    private var headerSection: some View {
        if let record = store.streakRecord {
            // New streak record (#734): the quiet hero replaces the plain header —
            // one bloom, one pop, Save stays the only CTA (Android #731 parity).
            StreakRecordHeroBlock(record: record, hapticEnabled: store.hapticEnabled)
                .padding(.top, 8)
        } else {
            VStack(spacing: 8) {
                Text(String(localized: "sessionjournal.title", defaultValue: "Session Complete"))
                    .font(.title2.bold())
                Text(verbatim: "\(store.modeDisplayName) · \(store.durationFormatted)")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            .padding(.top, 8)
        }
    }

    @ViewBuilder
    private var ratingSection: some View {
        VStack(spacing: 12) {
            Text(String(localized: "sessionjournal.rating.heading", defaultValue: "How was your focus?"))
                .font(.headline)

            HStack(spacing: 16) {
                ratingButton(id: 1, emoji: "😞", label: String(localized: "Rough"))
                ratingButton(id: 2, emoji: "😐", label: String(localized: "Meh"))
                ratingButton(id: 3, emoji: "🙂", label: String(localized: "Okay"))
                ratingButton(id: 4, emoji: "😊", label: String(localized: "sessionjournal.rating.good", defaultValue: "Good"))
                ratingButton(id: 5, emoji: "🔥", label: String(localized: "sessionjournal.rating.great", defaultValue: "Great"))
            }
        }
    }

    @ViewBuilder
    private func ratingButton(id: Int, emoji: String, label: String) -> some View {
        let isSelected = store.satisfactionRating == id
        Button {
            store.send(.ratingSelected(id))
        } label: {
            VStack(spacing: 4) {
                Text(emoji).font(.system(size: 32))
                Text(label)
                    .font(.caption2)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.7)
            }
            .padding(8)
            .background(
                RoundedRectangle(cornerRadius: 12)
                    .fill(isSelected ? Color.accentColor.opacity(0.2) : Color.clear)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 12)
                    .strokeBorder(isSelected ? Color.accentColor : Color.clear, lineWidth: 2)
            )
        }
        .buttonStyle(.plain)
        .accessibilityLabel("\(label), \(id) out of 5")
    }

    @ViewBuilder
    private var noteSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(String(localized: "sessionjournal.note.heading", defaultValue: "Quick reflection"))
                .font(.headline)

            TextField(
                "What went well? What was challenging?",
                text: Binding(
                    get: { store.journalNote },
                    set: { store.send(.noteChanged($0)) }
                ),
                axis: .vertical
            )
            .lineLimit(3...6)
            .textFieldStyle(.roundedBorder)
            .modifier(WritingToolsModifier())

            Text("\(store.journalNote.count)/500")
                .font(.caption2)
                .foregroundStyle(.tertiary)
                .frame(maxWidth: .infinity, alignment: .trailing)
        }
    }

    @ViewBuilder
    private var actionSection: some View {
        VStack(spacing: 12) {
            Button {
                store.send(.saveTapped)
            } label: {
                Text(String(localized: "sessionjournal.save.button", defaultValue: "Save"))
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
            }
            .buttonStyle(.borderedProminent)
            .tint(Color.accentColor)

            Button {
                store.send(.skipTapped)
            } label: {
                Text(String(localized: "sessionjournal.skip.button", defaultValue: "Skip"))
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            .buttonStyle(.plain)
        }
    }
}

// MARK: - Streak Record Hero (#734)

/// In-sheet record celebration. Visual vocabulary of the Dashboard streak hero
/// (`theme.streakColor` tint + flame) scaled to a moment: color lives only in
/// the flame and its halo — all text stays `.primary`/`.secondary` for WCAG
/// contrast. One bloom + one pop, then silence; collapses to instant appearance
/// under Reduce Motion; the award haptic fires once as the block settles.
struct StreakRecordHeroBlock: View {
    let record: StreakRecord
    let hapticEnabled: Bool

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.appTheme) private var theme
    @State private var bloomed = false

    var body: some View {
        VStack(spacing: 10) {
            haloAndFlame
            Text("\(record.newBest)")
                .font(NumericFont.timer().weight(.semibold))
                .foregroundStyle(.primary)
            Text(StreakRecordCelebration.streakUnit(days: record.newBest))
                .font(.title3.weight(.semibold))
                .foregroundStyle(.primary)
            Text(String(localized: "\(record.newBest) days of focus in a row — your longest streak yet. Keep it up."))
                .font(.subheadline)
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity)
        .padding(16)
        .background(
            RoundedRectangle(cornerRadius: GlassCornerRadius.card)
                .fill(theme.streakColor.opacity(0.12))
        )
        .opacity(bloomed ? 1 : 0)
        .task {
            // Award haptic as the block settles (~600 ms, the spring queue); with
            // Reduce Motion everything lands instantly and the haptic fires now.
            if !reduceMotion {
                try? await Task.sleep(nanoseconds: 600_000_000)
            }
            if hapticEnabled {
                HapticManager.notification(.success)
            }
            bloomed = true
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel(String(localized: "New record: \(record.newBest) day streak. Your longest streak yet."))
    }

    /// Halo (single bloom, ⌀88) behind the flame's single scale pop.
    @ViewBuilder
    private var haloAndFlame: some View {
        ZStack {
            Circle()
                .fill(
                    RadialGradient(
                        colors: [theme.streakColor.opacity(0.30), .clear],
                        center: .center,
                        startRadius: 0,
                        endRadius: 44
                    )
                )
                .frame(width: 88, height: 88)
                .scaleEffect(bloomed || reduceMotion ? 1.0 : 0.6)
                .opacity(bloomed || reduceMotion ? 1 : 0)
            Image(systemName: "flame.fill")
                .font(.system(size: 36, weight: .semibold))
                .foregroundStyle(theme.streakColor)
                .scaleEffect(bloomed || reduceMotion ? 1.0 : 0.4)
        }
        .animation(reduceMotion ? nil : MotionTokens.heroEntrance, value: bloomed)
        .accessibilityHidden(true)
    }
}

// MARK: - Writing Tools (iOS 18.1+)

private struct WritingToolsModifier: ViewModifier {
    func body(content: Content) -> some View {
        if #available(iOS 18.1, macOS 15.0, *) {
            content.writingToolsBehavior(.complete)
        } else {
            content
        }
    }
}
