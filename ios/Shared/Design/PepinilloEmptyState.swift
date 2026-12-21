// PepinilloEmptyState.swift
// Pepinillo — Deep Work Companion for Apple
//
// Reusable glass hero empty state for Plan, Dashboard, Achievements, and Export.

import SwiftUI

struct PepinilloEmptyState: View {
    let title: String
    let description: String
    let systemImage: String
    var tint: Color = .accentColor
    var cornerRadius: CGFloat = GlassCornerRadius.hero
    /// Optional primary action under the copy (#1140: an empty list needs a
    /// way forward, not only a description).
    var actionTitle: String? = nil
    var action: (() -> Void)? = nil

    @ScaledMetric(relativeTo: .largeTitle) private var iconSize: CGFloat = 44

    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: systemImage)
                .font(.system(size: iconSize))
                .symbolRenderingMode(.hierarchical)
                .foregroundStyle(tint)
                .accessibilityHidden(true)

            VStack(spacing: 8) {
                Text(title)
                    .font(.title3.weight(.semibold))
                    .multilineTextAlignment(.center)

                Text(description)
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
            }
            .accessibilityElement(children: .combine)
            .accessibilityLabel("\(title). \(description)")

            if let actionTitle, let action {
                Button(actionTitle, action: action)
                    .buttonStyle(.borderedProminent)
                    .tint(tint)
                    .padding(.top, 4)
            }
        }
        .padding(.horizontal, 24)
        .padding(.vertical, 48)
        .frame(maxWidth: .infinity)
        .pepinilloGlass(cornerRadius: cornerRadius, tint: tint, tintOpacity: 0.06)
        .accessibilityElement(children: .contain)
    }
}