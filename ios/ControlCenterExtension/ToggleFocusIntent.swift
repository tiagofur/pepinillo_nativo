// ToggleFocusIntent.swift
// Pepinillo — Deep Work Companion for Apple
//
// Action of the Control Center toggle. Also compiled into the app: as a
// LiveActivityIntent it runs in the app's process, so the session and its Live
// Activity follow the toggle at once (see ExternalCommandDelivery).

import AppIntents
import WidgetKit

// MARK: - Toggle Intent

@available(iOS 18.0, *)
struct ToggleFocusIntent: SetValueIntent, LiveActivityIntent {
    static let controlKind = "com.pepinillo.control-center.focus-toggle"
    static let title: LocalizedStringResource = "Toggle Focus Session"

    @Parameter(title: "Is On")
    var value: Bool

    @MainActor
    func perform() async throws -> some IntentResult {
        if value {
            // Start session optimistically.
            // Use the last selected mode or default to pomodoro.
            // Pro modes (flowtime, timeBlock) fall back to pomodoro for free users.
            let requested = AppGroupDefaults.widgetSelectedMode ?? "pomodoro"
            let mode = widgetResolvedMode(requested: requested, isPro: AppGroupDefaults.isProUser)
            if mode == requested {
                // No downgrade: proceed (Pro user, or free user with a free mode).
                AppGroupDefaults.startWidgetSession(modeID: mode)
            } else {
                // Downgrade: a free user picked a Pro mode. Do NOT overwrite their
                // selection with pomodoro — route through the app paywall instead,
                // mirroring StartFocusFromWidgetIntent so CC and the widget grid stay
                // consistent. This preserves `widgetSelectedMode` for when they upgrade.
                AppGroupDefaults.externalCommandID = UUID().uuidString
                AppGroupDefaults.externalCommandIssuedAt = .now
                AppGroupDefaults.requestedMode = requested
                AppGroupDefaults.requestedTaskID = nil
                AppGroupDefaults.externalStartRequested = true
            }
        } else {
            // Stop current session — mirror StopFocusFromWidgetIntent exactly.
            AppGroupDefaults.externalCommandID = UUID().uuidString
            AppGroupDefaults.externalCommandIssuedAt = .now
            AppGroupDefaults.externalStopRequested = true
            AppGroupDefaults.clearActiveSession()
        }

        await ExternalCommandDelivery.deliver()

        // Reload the Control Center widget and Home Screen widgets to reflect the state
        ControlCenter.shared.reloadControls(ofKind: Self.controlKind)
        WidgetCenter.shared.reloadAllTimelines()

        return .result()
    }
}
