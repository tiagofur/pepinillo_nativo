// AuthField.swift
// Pepinillo — Deep Work Companion for Apple

import SwiftUI

struct AuthField: View {
    let icon: String
    let placeholder: String
    @Binding var text: String
    var isSecure: Bool = false
    var trailingIcon: String? = nil
    var onTrailingIconTap: (() -> Void)? = nil

    @FocusState private var isFocused: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: icon)
                .font(.system(size: 18, weight: .medium))
                .foregroundStyle(isFocused ? .primary : .secondary)
                .frame(width: 24)

            Group {
                if isSecure {
                    SecureField(placeholder, text: $text)
                } else {
                    TextField(placeholder, text: $text)
                }
            }
            .font(.body)
            .autocorrectionDisabled(true)
            #if os(iOS)
            .textInputAutocapitalization(.never)
            #endif
            .focused($isFocused)

            if let trailingIcon {
                Button {
                    onTrailingIconTap?()
                } label: {
                    // #1041 S4: the eye/slash swap morphs instead of popping —
                    // keyed on trailingIcon (the value that actually changes);
                    // the isFocused-keyed animation below does NOT cover it.
                    Image(systemName: trailingIcon)
                        .foregroundStyle(.secondary)
                        .font(.system(size: 16))
                        .contentTransition(.symbolEffect(.replace))
                        .animation(reduceMotion ? nil : MotionTokens.snappy, value: trailingIcon)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 56)
        .background(
            ZStack {
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(.ultraThinMaterial)

                if isFocused {
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(.primary.opacity(0.12), lineWidth: 1)
                } else {
                    RoundedRectangle(cornerRadius: 16, style: .continuous)
                        .stroke(.secondary.opacity(0.1), lineWidth: 1)
                }
            }
        )
        // #1041 S4: focus border animates (nil animation under Reduce Motion —
        // Shared/Design compiles without Shared/Extensions on the watch target).
        .animation(reduceMotion ? nil : MotionTokens.snappy, value: isFocused)
    }
}
