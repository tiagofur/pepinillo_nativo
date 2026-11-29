// MacQuickCaptureController.swift
// Pepinillo — global quick capture panel
//
// A Spotlight-style floating field on `⌃⌥T`: type a task from any app and
// press Return. The panel is a non-activating `NSPanel`, so capturing a
// thought never steals focus from the app the user was working in.

import AppKit
import ComposableArchitecture
import SwiftUI

extension Notification.Name {
    /// Posted when the capture panel becomes key; the field takes focus then,
    /// because SwiftUI focus requests made before the panel is key are lost.
    static let macQuickCaptureFocusField = Notification.Name("pepinillo.mac.quickCapture.focusField")
    /// Posted when the capture panel hides (#1050 S5): the hosting view resets
    /// its entrance state so the next open replays the scale.
    static let macQuickCaptureResetAppearance = Notification.Name("pepinillo.mac.quickCapture.resetAppearance")
}

@MainActor
final class MacQuickCaptureController: NSObject, NSWindowDelegate {
    static private(set) var shared: MacQuickCaptureController?

    private var panel: QuickCapturePanel?
    private weak var store: StoreOf<AppFeature>?

    override init() {
        super.init()
        Self.shared = self
        NotificationCenter.default.addObserver(
            forName: .macQuickCaptureToggleRequested,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.togglePanel()
            }
        }
    }

    // MARK: - Lifecycle

    /// Installs the panel content once the shared store exists. The panel
    /// itself is created lazily on first toggle so screen geometry is current.
    func install(store: StoreOf<AppFeature>) {
        self.store = store
    }

    /// #1050 S5: target state — the hide completion handler reconciles
    /// against it, so a ⌃⌥T arriving mid-fade reopens instead of closing.
    private var panelTargetVisible = false

    func togglePanel() {
        setVisible(!panelTargetVisible)
    }

    // MARK: - Panel

    private func showPanel() {
        setVisible(true)
    }

    private func setVisible(_ visible: Bool) {
        guard visible != panelTargetVisible else { return }
        panelTargetVisible = visible
        let panel = self.panel ?? makePanel()
        self.panel = panel

        if visible {
            // #1050 S5: zero alpha BEFORE fronting so every open fades in
            // (round-2 review P1: NSWindow defaults to alpha 1, so a reopen
            // would otherwise pop).
            panel.alphaValue = 0
            position(panel)
            panel.makeKeyAndOrderFront(nil)
            NSApp.activate(ignoringOtherApps: false)
            NSAnimationContext.runAnimationGroup({ context in
                context.duration = 0.18
                context.timingFunction = CAMediaTimingFunction(name: .easeOut)
                panel.animator().alphaValue = 1
            })
        } else {
            NSAnimationContext.runAnimationGroup({ context in
                context.duration = 0.15
                context.timingFunction = CAMediaTimingFunction(name: .easeIn)
                panel.animator().alphaValue = 0
            }, completionHandler: {
                // A show may have arrived mid-fade — reconcile to the target.
                guard !self.panelTargetVisible else { return }
                panel.orderOut(nil)
                panel.alphaValue = 1
            })
        }
    }

    private func makePanel() -> QuickCapturePanel {
        let panel = QuickCapturePanel(
            contentRect: NSRect(x: 0, y: 0, width: 520, height: 64),
            styleMask: [.borderless, .nonactivatingPanel],
            backing: .buffered,
            defer: false
        )
        panel.isOpaque = false
        panel.backgroundColor = .clear
        panel.hasShadow = true
        panel.isMovable = false
        panel.level = .floating
        panel.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
        panel.delegate = self
        panel.hidesOnDeactivate = false

        panel.contentViewController = NSHostingController(
            rootView: MacQuickCaptureView(
                onSubmit: { [weak self] title in
                    self?.submit(title: title)
                },
                onCancel: { [weak self] in
                    guard let panel = self?.panel else { return }
                    self?.hide(panel)
                }
            )
        )
        return panel
    }

    private func position(_ panel: NSPanel) {
        guard let screen = NSScreen.main else { return }
        let screenFrame = screen.visibleFrame
        let panelFrame = panel.frame
        let x = screenFrame.midX - panelFrame.width / 2
        let y = screenFrame.maxY - screenFrame.height * 0.22
        panel.setFrameOrigin(NSPoint(x: x, y: y))
    }

    private func hide(_ panel: NSPanel) {
        // #1050 S5: fade out, then order out (symmetric with show). The
        // target flag flips first so a mid-fade toggle reconciles correctly.
        panelTargetVisible = false
        // Reset the content's entrance state so the next open replays the
        // scale (round-2 review P1: the hosting view stays mounted across
        // orderOut, so without this the scale would play only once).
        NotificationCenter.default.post(name: .macQuickCaptureResetAppearance, object: nil)
        NSAnimationContext.runAnimationGroup({ context in
            context.duration = 0.15
            context.timingFunction = CAMediaTimingFunction(name: .easeIn)
            panel.animator().alphaValue = 0
        }, completionHandler: {
            // A show may have arrived mid-fade — reconcile to the target.
            guard !self.panelTargetVisible else { return }
            panel.orderOut(nil)
            panel.alphaValue = 1
        })
    }

    private func submit(title raw: String) {
        let title = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !title.isEmpty, let store else { return }
        store.send(.tabSelected(.plan))
        store.send(.tasks(.newTaskTitleChanged(String(title.prefix(200)))))
        store.send(.tasks(.addTaskTapped))
        if let panel {
            hide(panel)
        }
    }

    // MARK: - NSWindowDelegate

    /// Clicking anywhere outside the panel dismisses it, like Spotlight.
    func windowDidResignKey(_ notification: Notification) {
        guard let panel = notification.object as? NSPanel, panel == self.panel else { return }
        hide(panel)
    }

    func windowDidBecomeKey(_ notification: Notification) {
        guard let panel = notification.object as? NSPanel, panel == self.panel else { return }
        NotificationCenter.default.post(name: .macQuickCaptureFocusField, object: nil)
        // The SwiftUI content mounts shortly after the panel becomes key; the
        // first focus request can land before the field exists in the window.
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 150_000_000)
            NotificationCenter.default.post(name: .macQuickCaptureFocusField, object: nil)
        }
    }
}

/// Borderless panels are not key by default; the capture field needs key
/// focus to receive typing without activating the whole app.
private final class QuickCapturePanel: NSPanel {
    override var canBecomeKey: Bool { true }
}

// MARK: - View

private struct MacQuickCaptureView: View {
    let onSubmit: (String) -> Void
    let onCancel: () -> Void

    @State private var text = ""
    @FocusState private var isFieldFocused: Bool
    // #1041/#1050 S5: fade (panel alpha) + scale (this state) on appear.
    @State private var appeared = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Group {
            HStack(spacing: 12) {
            Image(systemName: "plus.circle.fill")
                .font(.title2)
                .foregroundStyle(.tint)
                .accessibilityHidden(true)

            TextField(
                String(localized: "New task"),
                text: $text,
                prompt: Text(String(localized: "Add a task and press Return"))
            )
            .textFieldStyle(.plain)
            .font(.title3)
            .focused($isFieldFocused)
            .onSubmit { onSubmit(text) }
            .onExitCommand { onCancel() }

            // #1050 S5: the send button fades/scales in with the first
            // character — Group carries the animation that drives the
            // transition (keyed on emptiness, fires only at the flip).
            Group {
                if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    // Touch path (guide R4): the Return hint became a real button
                    // — dictation or the on-screen keyboard can capture with a
                    // tap, no physical keyboard needed.
                    Button {
                        onSubmit(text)
                    } label: {
                        Image(systemName: "arrow.up.circle.fill")
                            .font(.title3)
                            .foregroundStyle(.tint)
                            .macTouchTarget()
                    }
                    .buttonStyle(.plain)
                    .help(String(localized: "Add Task"))
                    .accessibilityLabel(String(localized: "Add Task"))
                    .transition(.scale(scale: 0.6).combined(with: .opacity))
                }
            }
            .conditionalAnimation(MotionTokens.snappy, value: text.isEmpty)

            Button {
                onCancel()
            } label: {
                Image(systemName: "xmark.circle.fill")
                    .font(.title3)
                    .foregroundStyle(.tertiary)
                    .macTouchTarget()
            }
            .buttonStyle(.plain)
            .help(String(localized: "Cancel"))
            .accessibilityLabel(String(localized: "Cancel"))
        }
        .padding(.horizontal, 18)
        .frame(height: 64)
        .frame(width: 520)
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(.quaternary)
        }
        // #1050 S5: the scale half of "fade+scale" — the panel alpha does the
        // fade, this SwiftUI state does the scale (Reduce Motion = direct).
        .scaleEffect(reduceMotion ? 1 : (appeared ? 1 : 0.94))
        .onAppear {
            guard !reduceMotion else { return }
            withAnimation(MotionTokens.smooth) { appeared = true }
        }
        .onAppear { isFieldFocused = true }
        .onReceive(NotificationCenter.default.publisher(for: .macQuickCaptureFocusField)) { _ in
            isFieldFocused = true
            // #1050 S5: replay the entrance scale on every open — the
            // notification fires from windowDidBecomeKey, and onAppear only
            // fires on first mount (the hosting view stays mounted across
            // orderOut).
            withAnimation(MotionTokens.smooth) { appeared = true }
        }
        .onReceive(NotificationCenter.default.publisher(for: .macQuickCaptureResetAppearance)) { _ in
            // Hide resets the entrance so the next open replays it (no
            // animation — the panel is fading out simultaneously).
            appeared = false
        }
    }
}
}
