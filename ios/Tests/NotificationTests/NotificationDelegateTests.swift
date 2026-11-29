// NotificationDelegateTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// Pins the notification-response bridging contract (#1054): session actions
// yield into the TCA stream, the weekly recap tap posts the dashboard ping,
// and — critically — the post happens on the main thread even when the system
// delivers the delegate callback on a background thread. The crash: posting
// off-main fed AppView.onReceive → store.send off-main →
// NSInternalInconsistencyException 'Call must be made on main thread' during
// lock-screen state restoration.

import Testing
import UserNotifications
@testable import Pepinillo

/// Sendable capture so observer blocks can record state without tripping
/// Swift 6 strict-concurrency capture rules.
private final class CaptureBox: @unchecked Sendable {
    var value = false
}

/// Serialized: the weekly-recap test posts on the *global* NotificationCenter;
/// parallel tests would leak that post into each other's observers.
@Suite("NotificationDelegate", .serialized)
struct NotificationDelegateTests {

    @Test("Session action buttons yield into the action stream in order")
    func sessionActionsYieldIntoStream() async {
        let delegate = NotificationDelegate()
        let collector = Task {
            var collected: [NotificationAction] = []
            for await action in delegate.actions {
                collected.append(action)
                if collected.count == 5 { break }
            }
            return collected
        }

        // Yields may precede the consumer's first suspension; AsyncStream
        // buffers unboundedly so ordering is preserved.
        await delegate.bridge(actionIdentifier: "START_BREAK", categoryIdentifier: "ACTIVE_SESSION")
        await delegate.bridge(actionIdentifier: "START_SESSION", categoryIdentifier: "ACTIVE_SESSION")
        await delegate.bridge(actionIdentifier: "PAUSE_SESSION", categoryIdentifier: "ACTIVE_SESSION")
        await delegate.bridge(actionIdentifier: "STOP_SESSION", categoryIdentifier: "ACTIVE_SESSION")
        await delegate.bridge(actionIdentifier: "EXTEND_SESSION", categoryIdentifier: "ACTIVE_SESSION")

        let collected = await collector.value
        #expect(collected == [.startBreak, .startSession, .pauseSession, .stopSession, .extendSession])
    }

    @Test("Dismiss action yields .dismissed")
    func dismissActionYieldsDismissed() async {
        let delegate = NotificationDelegate()
        let collector = Task {
            var collected: [NotificationAction] = []
            for await action in delegate.actions {
                collected.append(action)
                if collected.count == 1 { break }
            }
            return collected
        }

        await delegate.bridge(
            actionIdentifier: UNNotificationDismissActionIdentifier,
            categoryIdentifier: "ACTIVE_SESSION"
        )

        let collected = await collector.value
        #expect(collected == [.dismissed])
    }

    /// THE crash pin (#1054): `NotificationCenter.post` is synchronous — every
    /// observer runs on whatever thread calls `bridge`. Bridging from a
    /// detached task must still land the dashboard ping on the main thread,
    /// because AppView.onReceive mutates TCA/SwiftUI state from it.
    @Test("Weekly recap tap posts the dashboard ping on the main thread even when delivered off-main")
    func weeklyRecapTapPostsOnMainThreadEvenWhenDeliveredOffMain() async {
        let delegate = NotificationDelegate()
        let box = CaptureBox()

        let observer = NotificationCenter.default.addObserver(
            forName: NotificationDelegate.openDashboardFromRecap,
            object: nil,
            queue: nil
        ) { _ in
            box.value = Thread.isMainThread
        }
        defer { NotificationCenter.default.removeObserver(observer) }

        await Task.detached {
            await delegate.bridge(
                actionIdentifier: UNNotificationDefaultActionIdentifier,
                categoryIdentifier: NotificationDelegate.weeklyRecapCategoryID
            )
        }.value

        #expect(box.value, "openDashboardFromRecap must be posted on the main thread")
    }

    @Test("Unknown default tap has no side effects")
    func unknownTapHasNoSideEffects() async {
        let delegate = NotificationDelegate()
        let box = CaptureBox()

        let observer = NotificationCenter.default.addObserver(
            forName: NotificationDelegate.openDashboardFromRecap,
            object: nil,
            queue: nil
        ) { _ in
            box.value = true
        }
        defer { NotificationCenter.default.removeObserver(observer) }

        await delegate.bridge(
            actionIdentifier: UNNotificationDefaultActionIdentifier,
            categoryIdentifier: "ACTIVE_SESSION"
        )

        // The post path is synchronous: once bridge returns, any side effect
        // has already run. The short settle covers nonisolated off-main races.
        try? await Task.sleep(for: .milliseconds(150))
        #expect(!box.value, "non-recap plain taps must not post the dashboard ping")
    }
}
