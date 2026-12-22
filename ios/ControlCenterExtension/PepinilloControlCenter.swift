// PepinilloControlCenter.swift
// Pepinillo — Deep Work Companion for Apple
//
// Control Center widget (iOS 18+).
// A single toggle button that starts/stops the active focus session.
// Shows the current mode icon and remaining time when active.
//
// REQUIREMENTS (Xcode setup):
//   1. Create a new target: Control Center Extension
//   2. Add to the app's App Group: "group.com.pepinillo.app"
//   3. iOS 18.0+ deployment target

import WidgetKit
import SwiftUI
import AppIntents

// MARK: - Control Center Toggle

@available(iOS 18.0, *)
struct PepinilloFocusToggle: ControlWidget {
    static let kind = ToggleFocusIntent.controlKind

    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: Self.kind) {
            ControlWidgetToggle(
                "Focus",
                isOn: FocusToggleValueProvider.shared.isActive,
                action: ToggleFocusIntent()
            ) { isOn in
                Label {
                    Text(isOn
                        ? String(localized: "controlcenter.focusing.label", defaultValue: "Focusing")
                        : String(localized: "controlcenter.startfocus.label", defaultValue: "Start Focus"))
                } icon: {
                    Image(systemName: isOn ? "brain.head.profile.fill" : "brain.head.profile")
                }
            }
            .tint(.purple)
        }
        // Keep brand name "Pepinillo Focus" as-is; localize only the description
        .displayName("Pepinillo Focus")
        .description(LocalizedStringResource("controlcenter.description", defaultValue: "Start or stop a focus session."))
    }
}

// MARK: - Toggle Value Provider

@available(iOS 18.0, *)
struct FocusToggleValueProvider {
    static let shared = FocusToggleValueProvider()

    /// Reads whether a session is currently active from the App Group.
    var isActive: Bool {
        AppGroupDefaults.isSessionActive
    }
}

// MARK: - Control Center Bundle

@available(iOS 18.0, *)
@main
struct PepinilloControlCenterBundle: WidgetBundle {
    var body: some Widget {
        PepinilloFocusToggle()
    }
}
