// DefaultModeCard.swift
// Pepinillo — Deep Work Companion for Apple
//
// Selectable focus-mode card used by the onboarding mode step.

import SwiftUI

// MARK: - Default Mode Card

struct DefaultModeCard: View {
    let mode: FocusMode
    let isSelected: Bool
    /// Pro-only for this user: visible, but not selectable (#1128).
    var isLocked: Bool = false
    let onTap: () -> Void
    @Environment(\.appTheme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 16) {
                ZStack {
                    Circle()
                        .fill(isSelected ? modeColor : modeColor.opacity(0.15))
                        .frame(width: 48, height: 48)
                    Text(mode.icon)
                        .font(.title)
                }

                VStack(alignment: .leading, spacing: 4) {
                    Text(mode.displayName)
                        .font(.subheadline.bold())
                        .foregroundStyle(.primary)
                    HStack(spacing: 6) {
                        Text(modeTagline)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        if modeIsProOnly {
                            ProPillBadge(color: modeColor)
                        }
                    }
                }

                Spacer()

                // Selection indicator: filled accent circle with checkmark when selected;
                // accent-tinted border when unselected (satisfies WCAG 1.4.11 non-text contrast).
                // Locked (Pro-only) modes show a lock instead (#1128).
                if isLocked {
                    Image(systemName: "lock.fill")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .frame(width: 28, height: 28)
                        .accessibilityHidden(true)
                } else {
                    ZStack {
                        Circle()
                            .strokeBorder(modeColor.opacity(isSelected ? 0 : 0.7), lineWidth: isSelected ? 0 : 2)
                            .background(Circle().fill(isSelected ? modeColor : Color.clear))
                            .frame(width: 28, height: 28)
                        if isSelected {
                            Image(systemName: "checkmark")
                                .font(.caption.bold())
                                .foregroundStyle(.white)
                        }
                    }
                }
            }
            .opacity(isLocked ? 0.6 : 1)
            .padding(.horizontal, 16)
            .padding(.vertical, 16)
            .pepinilloGlass()
            .overlay(
                RoundedRectangle(cornerRadius: 20)
                    .stroke(isSelected ? modeColor : Color.clear, lineWidth: 2)
            )
            .clipShape(RoundedRectangle(cornerRadius: 20))
            .accessibilityAddTraits(.isButton)
            .accessibilityAddTraits(isSelected ? [.isSelected] : [])
            .accessibilityLabel(
                isLocked
                    ? "\(mode.displayName), \(modeTagline)" + String(localized: ", requires Pepinillo+")
                    : "\(mode.displayName), \(modeTagline)"
            )
        }
        .buttonStyle(.plain)
        .disabled(isLocked)
        .animation(reduceMotion ? nil : MotionTokens.bouncy, value: isSelected)
    }

    private var modeColor: Color {
        theme.color(for: mode)
    }

    private var modeIsProOnly: Bool {
        !mode.isFreeTier
    }

    private var modeTagline: String {
        switch mode {
        case .pomodoro:  return String(localized: "Classic 25/5 cycles")
        case .flowtime:  return String(localized: "Follow your natural flow")
        case .timeBlock: return String(localized: "Commit to a fixed block")
        case .stopwatch: return String(localized: "Zero pressure tracking")
        }
    }
}

// MARK: - PRO Pill Badge

struct ProPillBadge: View {
    var color: Color = .accentColor

    var body: some View {
        Text("PRO")
            .font(.caption2.weight(.bold))
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(color.opacity(0.15), in: Capsule())
            .foregroundStyle(color)
    }
}
