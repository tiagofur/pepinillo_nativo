// HapticManager.swift
// Pepinillo — Deep Work Companion for Apple

#if os(iOS)
import UIKit
import AudioToolbox
#endif

@MainActor
enum HapticManager {
    #if os(iOS)
    private static let lightGenerator = UIImpactFeedbackGenerator(style: .light)
    private static let mediumGenerator = UIImpactFeedbackGenerator(style: .medium)
    private static let heavyGenerator = UIImpactFeedbackGenerator(style: .heavy)
    private static let notificationGenerator = UINotificationFeedbackGenerator()
    private static let selectionGenerator = UISelectionFeedbackGenerator()

    /// Global gate (#1037): the Settings toggle silences every haptic, not
    /// just phase completion. Read per call — tap-frequency lookups are cheap,
    /// and a stale cached flag would vibrate after the user opted out.
    private static var isEnabled: Bool { AppGroupDefaults.hapticFeedbackEnabled }
    #endif

    static func impact(_ style: HapticStyle = .medium) {
        #if os(iOS)
        guard isEnabled else { return }
        switch style {
        case .light:
            lightGenerator.impactOccurred()
        case .medium:
            mediumGenerator.impactOccurred()
        case .heavy:
            heavyGenerator.impactOccurred()
        }
        #endif
    }

    static func notification(_ type: NotificationType) {
        #if os(iOS)
        guard isEnabled else { return }
        switch type {
        case .success:
            notificationGenerator.notificationOccurred(.success)
        case .warning:
            notificationGenerator.notificationOccurred(.warning)
        case .error:
            notificationGenerator.notificationOccurred(.error)
        }
        #endif
    }

    static func selection() {
        #if os(iOS)
        guard isEnabled else { return }
        selectionGenerator.selectionChanged()
        #endif
    }

    /// Phase-complete feedback: optional notification sound and haptic (respects user prefs).
    /// The cue sound plays on both platforms; haptics are iOS-only.
    static func phaseComplete(soundEnabled: Bool, hapticEnabled: Bool) {
        #if !os(watchOS)
        if soundEnabled {
            CompletionSound.current.play()
        }
        #endif
        #if os(iOS)
        if hapticEnabled, isEnabled {
            notificationGenerator.notificationOccurred(.success)
        }
        #endif
    }

    /// Lightweight pulse for midpoint / break-suggestion cues.
    static func feedbackPulse(soundEnabled: Bool, hapticEnabled: Bool) {
        #if !os(watchOS)
        if soundEnabled {
            CompletionSound.current.play()
        }
        #endif
        #if os(iOS)
        if hapticEnabled, isEnabled {
            mediumGenerator.impactOccurred()
        }
        #endif
    }

    enum HapticStyle {
        case light, medium, heavy
    }

    enum NotificationType {
        case success, warning, error
    }
}
