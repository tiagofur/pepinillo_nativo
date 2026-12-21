// IntentDonationClient.swift
// Pepinillo — Deep Work Companion for Apple
//
// TCA dependency seam for Siri Suggestions donations (#1122).
//
// `AppIntent.donate()` talks to the system intents service over XPC. Called
// raw from a reducer effect, tests cannot override it: on a cold GHA
// simulator the first donation blocked for >120 s and hung the PR gate
// (FocusFeatureReducerTests). Reducers donate through this client instead,
// and its testValue is a no-op so no test reaches the real service.

import AppIntents
import ComposableArchitecture
import Foundation

struct IntentDonationClient: Sendable {
    /// Donate a StartFocusIntent for the given focus mode raw value.
    var donateStartFocus: @Sendable (_ modeName: String) async -> Void = { _ in }

    /// Donate a CheckStatsIntent after the user opens their stats.
    var donateCheckStats: @Sendable () async -> Void = {}
}

extension IntentDonationClient: DependencyKey {
    static let liveValue = IntentDonationClient(
        donateStartFocus: { modeName in
            let intent = StartFocusIntent()
            if let mode = FocusModeEntity.allModes.first(where: { $0.id == modeName }) {
                intent.mode = mode
            }
            _ = try? await intent.donate()
        },
        donateCheckStats: {
            _ = try? await CheckStatsIntent().donate()
        }
    )

    static let testValue = IntentDonationClient()
    static let previewValue = IntentDonationClient()
}

extension DependencyValues {
    var intentDonationClient: IntentDonationClient {
        get { self[IntentDonationClient.self] }
        set { self[IntentDonationClient.self] = newValue }
    }
}
