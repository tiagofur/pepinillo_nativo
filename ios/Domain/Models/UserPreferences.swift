// UserPreferences.swift
// Pepinillo — Deep Work Companion for Apple
//
// User preferences stored in SwiftData, synced via CloudKit.
// Includes focus config, theme, notification settings, and subscription state.

import Foundation
import SwiftData

@Model
public final class UserPreferences {
    public var id: UUID = UUID()

    // Focus Configuration (serialized)
    public var pomodoroDuration: TimeInterval = 25 * 60
    public var shortBreakDuration: TimeInterval = 5 * 60
    public var longBreakDuration: TimeInterval = 15 * 60
    public var pomodorosPerCycle: Int = 4
    public var autoStartBreaks: Bool = true
    public var autoStartWork: Bool = false
    public var defaultBlockDuration: TimeInterval = 60 * 60
    public var blockMidpointCheckIn: Bool = false
    public var flowtimeMinSessionMinutes: Int = 5
    public var flowtimeShowBreakSuggestion: Bool = true

    // General
    public var soundEnabled: Bool = true
    public var hapticEnabled: Bool = true
    public var keepScreenOn: Bool = false

    // Default focus mode
    public var defaultMode: String = "pomodoro" // FocusMode.rawValue

    // Theme
    public var themeName: String = "default" // "default", "forest", "ocean", "sunset"
    public var followSystemAppearance: Bool = true
    public var appearanceMode: String = "system" // "system", "light", "dark"

    // Notifications
    public var dailyReminderEnabled: Bool = false
    public var dailyReminderHour: Int = 9 // 0-23
    public var dailyReminderMinute: Int = 0 // 0-59

    // Onboarding
    public var hasCompletedOnboarding: Bool = false

    // Streak
    // Never written: read the streak from `StreakSummary` (#1191).
    public var currentStreakDays: Int = 0
    public var longestStreakDays: Int = 0
    public var lastFocusDate: Date?

    // Sessions
    public var showJournalAfterSession: Bool = true

    // Apple Health
    public var healthLoggingEnabled: Bool = false

    // Subscription (local cache — source of truth is StoreKit)
    public var isProUser: Bool = false
    public var subscriptionExpiresAt: Date?

    // ADHD-Friendly Mode (C7)
    public var adhdFriendlyEnabled: Bool = false

    // Calendar Integration (C3)
    public var calendarIntegrationEnabled: Bool = false

    // Sign In with Apple (synced via CloudKit)
    public var appleUserID: String? = nil
    public var displayName: String? = nil
    public var userEmail: String? = nil
    /// Apple authorization code for backend-side token revocation on account
    /// deletion (#196). Not synced via CloudKit (device-local only).
    public var appleAuthorizationCode: String? = nil

    public init() {
        self.id = UUID()
        // Focus defaults
        self.pomodoroDuration = 25 * 60
        self.shortBreakDuration = 5 * 60
        self.longBreakDuration = 15 * 60
        self.pomodorosPerCycle = 4
        self.autoStartBreaks = true
        self.autoStartWork = false
        self.defaultBlockDuration = 60 * 60
        self.blockMidpointCheckIn = false
        self.flowtimeMinSessionMinutes = 5
        self.flowtimeShowBreakSuggestion = true
        // General
        self.soundEnabled = true
        self.hapticEnabled = true
        self.keepScreenOn = false
        // Defaults
        self.defaultMode = FocusMode.pomodoro.rawValue
        self.themeName = "default"
        self.followSystemAppearance = true
        self.appearanceMode = "system"
        // Notifications
        self.dailyReminderEnabled = false
        self.dailyReminderHour = 9
        self.dailyReminderMinute = 0
        // Onboarding
        self.hasCompletedOnboarding = false
        // Streak
        self.currentStreakDays = 0
        self.longestStreakDays = 0
        // Apple Health
        self.healthLoggingEnabled = false
        // Subscription
        self.isProUser = false
    }

    /// Convert stored preferences to a FocusConfig value type.
    public var focusConfig: FocusConfig {
        FocusConfig(
            pomodoroDuration: pomodoroDuration,
            shortBreakDuration: shortBreakDuration,
            longBreakDuration: longBreakDuration,
            pomodorosPerCycle: pomodorosPerCycle,
            autoStartBreaks: autoStartBreaks,
            autoStartWork: autoStartWork,
            defaultBlockDuration: defaultBlockDuration,
            blockMidpointCheckIn: blockMidpointCheckIn,
            flowtimeMinSessionMinutes: flowtimeMinSessionMinutes,
            flowtimeShowBreakSuggestion: flowtimeShowBreakSuggestion,
            soundEnabled: soundEnabled,
            hapticEnabled: hapticEnabled,
            keepScreenOn: keepScreenOn
        )
    }
}

// MARK: - One settings row across devices (#1055)

extension UserPreferences {
    /// The settings row every reader and writer uses.
    ///
    /// Each device creates its own row on first launch, so once Apple Cloud
    /// sync mirrors them a store holds several. `.first` picked an arbitrary
    /// one, which could flip between launches and processes (app vs widget).
    /// The choice is deterministic instead, so every device and extension
    /// settles on the same row: a row from a device that finished onboarding
    /// wins over a fresh install's defaults, then the lowest id breaks ties.
    public static func canonical(_ rows: [UserPreferences]) -> UserPreferences? {
        rows.min { lhs, rhs in
            if lhs.hasCompletedOnboarding != rhs.hasCompletedOnboarding {
                return lhs.hasCompletedOnboarding
            }
            return lhs.id.uuidString < rhs.id.uuidString
        }
    }
}
