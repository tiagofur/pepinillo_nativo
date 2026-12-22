// WidgetCommandDelivery.swift
// Pepinillo — Deep Work Companion for Apple
//
// iOS side of ExternalCommandDelivery: applies the command of a widget or
// Control Center button while the system keeps the app awake to run its intent.

import ComposableArchitecture
import Foundation

@MainActor
enum WidgetCommandDelivery {
    /// The process was launched only to run the intent: there is no session engine
    /// to stop, but the previous process may have left its Live Activity counting.
    static func installForLaunch() {
        guard !isRunningTests else { return }
        ExternalCommandDelivery.handler = {
            guard AppGroupDefaults.externalStopRequested else { return }
            if #available(iOS 16.2, *) {
                await LiveActivityManager.shared.endActivity(wasCompleted: false)
            }
        }
    }

    static func install(store: StoreOf<AppFeature>) {
        guard !isRunningTests else { return }
        ExternalCommandDelivery.handler = {
            await deliver(to: store)
        }
    }

    /// iOS may suspend the app as soon as the intent returns, so wait for the
    /// command's effects (Live Activity, notification, saved session). The limit is
    /// for a start: its timer keeps running for the whole session.
    static func deliver(
        to store: StoreOf<AppFeature>,
        limit: Duration = .seconds(1)
    ) async {
        let command = store.send(.consumeExternalCommands)
        let (settled, continuation) = AsyncStream.makeStream(of: Void.self)
        // Unstructured on purpose: cancelling the wait would cancel the effects.
        Task {
            await command.finish()
            continuation.finish()
        }
        Task {
            try? await Task.sleep(for: limit)
            continuation.finish()
        }
        for await _ in settled {}
    }

    /// Tests check the flags the intents write, so nothing may consume them.
    private static var isRunningTests: Bool {
        NSClassFromString("XCTestCase") != nil
    }
}
