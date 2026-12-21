// LinkedTaskPromptCard.swift
// Pepinillo — Deep Work Companion for Apple
//
// Views for "Did you finish the task?" (#1137): the question card, at the top
// of the journal sheet or on the Focus stage when no journal opens, and the ✓
// beside the linked-task chip. Shared by iOS and macOS.

import SwiftUI

struct LinkedTaskPromptCard: View {
    let prompt: LinkedTaskPrompt
    let onAction: (LinkedTaskPrompt.Action) -> Void

    @AccessibilityFocusState private var questionFocused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if prompt.isCompleted {
                HStack(spacing: 12) {
                    Label(confirmation, systemImage: "checkmark.circle.fill")
                        .font(.subheadline.weight(.semibold))
                        .accessibilityFocused($questionFocused)
                    Spacer(minLength: 0)
                    Button(String(localized: "Undo")) { onAction(.undoTapped) }
                        .buttonStyle(.bordered)
                }
            } else {
                Text(question)
                    .font(.headline)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityFocused($questionFocused)
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 12) { answers }
                    VStack(alignment: .leading, spacing: 8) { answers }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .pepinilloGlass(cornerRadius: GlassCornerRadius.tile)
        .accessibilityElement(children: .contain)
        .task(id: prompt.isCompleted) { questionFocused = true }
        .conditionalTransition(.move(edge: .top).combined(with: .opacity))
    }

    @ViewBuilder
    private var answers: some View {
        Button(String(localized: "Complete")) { onAction(.completeTapped) }
            .buttonStyle(.borderedProminent)
            .accessibilityLabel(String(format: String(localized: "Complete %@"), prompt.title))
        Button(String(localized: "Keep going")) { onAction(.keepGoingTapped) }
            .buttonStyle(.bordered)
    }

    private var question: String {
        String(format: String(localized: "Did you finish “%@”?"), prompt.title)
    }

    private var confirmation: String {
        String(format: String(localized: "\"%@\" completed"), prompt.title)
    }
}

/// Trailing ✓ beside the linked-task chip: finish the task without leaving
/// Focus or stopping the timer.
struct CompleteLinkedTaskButton: View {
    let title: String
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: "checkmark")
                .font(.subheadline.weight(.semibold))
                #if os(macOS)
                .frame(width: TouchTargets.macMinimum, height: TouchTargets.macMinimum)
                #else
                .frame(width: 44, height: 44)
                #endif
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .foregroundStyle(.tint)
        .help(String(localized: "Complete Task"))
        .accessibilityLabel(String(format: String(localized: "Complete %@"), title))
        // The checkmark symbol makes VoiceOver announce the button as selected.
        .accessibilityRemoveTraits(.isSelected)
    }
}
