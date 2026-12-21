// WatchTimerView.swift
// Pepinillo — Deep Work Companion for Apple
//
// Apple Watch timer screen. Large, glanceable timer display with progress ring,
// mode picker, controls, and linked task indicator.

import SwiftUI
import ComposableArchitecture

// MARK: - WatchTimerView

struct WatchTimerView: View {
    @Bindable var store: StoreOf<WatchTimerFeature>
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Phone-synced theme (resolved by WatchRootView via `.environment(\.appTheme, …)`).
    /// Per-mode accents come from the theme instead of the hardcoded ModeColors palette
    /// so Forest/Ocean/Sunset on the phone propagate to the watch (#533).
    @Environment(\.appTheme) private var appTheme
    /// Always-on (#766): with the wrist down the UI reduces to what earns
    /// pixels — the countdown and a monochrome progress trace. Colors,
    /// chips, task rows and controls return on wrist raise with a short
    /// crossfade (no flicker).
    @Environment(\.isLuminanceReduced) private var isLuminanceReduced

    var body: some View {
        Group {
            if isLuminanceReduced {
                reducedView
                    .transition(.opacity)
            } else if store.isSessionActive {
                if store.isWaiting {
                    waitingView
                } else {
                    activeSessionView
                }
            } else if let pending = store.pendingStart {
                pendingStartView(pending)
                    .transition(.opacity)
            } else {
                idleView
            }
        }
        .animation(.easeInOut(duration: 0.18), value: isLuminanceReduced)
    }

    /// Optimistic start: the command may ride the phone's lazy delivery
    /// queue for up to the TTL — the timer runs locally from the tap and
    /// reconciles when the authoritative state lands.
    private func pendingStartView(_ pending: WatchPendingStart) -> some View {
        VStack(spacing: 6) {
            Spacer(minLength: 0)

            // Full ring + count-up: reads as an intentional connect state,
            // never as a broken timer. The ring is the real one about to
            // drain; no fake target duration (the watch cannot know the
            // user's configured length before the phone confirms).
            ZStack {
                Circle()
                    .stroke(modeColor.opacity(0.2), lineWidth: 8)

                TimelineView(.periodic(from: pending.startedAt, by: 1)) { context in
                    let elapsed = max(0, context.date.timeIntervalSince(pending.startedAt))
                    Text(Self.pendingElapsedFormat(elapsed))
                        .font(.system(.title2, design: .rounded, weight: .semibold))
                        .monospacedDigit()
                        .minimumScaleFactor(0.7)
                }
            }

            Image(systemName: pending.mode.systemImage)
                .font(.system(size: 17, weight: .medium))
                .symbolRenderingMode(.hierarchical)
                .foregroundStyle(modeColor)

            Text(String(localized: "Starting…"))
                .font(.system(size: 10, weight: .medium))
                .foregroundStyle(.secondary)
                .lineLimit(1)

            Spacer(minLength: 0)
        }
    }

    /// m:ss for the optimistic window (counts up; hours are not a case —
    /// the TTL gives up long before).
    private static func pendingElapsedFormat(_ interval: TimeInterval) -> String {
        let total = Int(interval)
        let minutes = total / 60
        let seconds = total % 60
        return "\(minutes):\(String(format: "%02d", seconds))"
    }

    /// Wrist-down variant shared by every state: time digits (or pending
    /// phase when waiting), a monochrome ring trace, nothing else.
    @ViewBuilder
    private var reducedView: some View {
        if let pending = store.pendingStart {
            // Optimistic start, dimmed: mode symbol + local count-up.
            VStack(spacing: 6) {
                Spacer(minLength: 0)
                Image(systemName: pending.mode.systemImage)
                    .font(.system(size: 20, weight: .medium))
                    .foregroundStyle(.white.opacity(0.7))
                TimelineView(.periodic(from: pending.startedAt, by: 1)) { context in
                    let elapsed = max(0, context.date.timeIntervalSince(pending.startedAt))
                    Text(Self.pendingElapsedFormat(elapsed))
                        .font(.system(.title2, design: .rounded, weight: .semibold))
                        .monospacedDigit()
                        .foregroundStyle(.white)
                        .minimumScaleFactor(0.7)
                }
                Spacer(minLength: 0)
            }
        } else if store.isSessionActive, !store.isWaiting {
            VStack(spacing: 4) {
                Spacer(minLength: 0)

                ZStack {
                    Circle()
                        .stroke(Color.white.opacity(0.15), lineWidth: 8)

                    if store.progress != nil {
                        Circle()
                            .trim(from: 0, to: CGFloat(
                                WatchSessionState.ringFraction(progress: store.progress, countsDown: store.countsDown)
                            ))
                            .stroke(
                                Color.white.opacity(0.75),
                                style: StrokeStyle(lineWidth: 8, lineCap: .round)
                            )
                            .rotationEffect(.degrees(-90))
                    }

                    Text(store.displayTime)
                        .font(.system(.title2, design: .rounded, weight: .semibold))
                        .monospacedDigit()
                        .foregroundStyle(.white)
                        .minimumScaleFactor(0.7)
                }

                Text(store.phaseLabel)
                    .font(.system(size: 10))
                    .foregroundStyle(.white.opacity(0.55))
                    .lineLimit(1)

                Spacer(minLength: 0)
            }
        } else {
            // Waiting or idle: the pending phase / mode symbol with the
            // essential caption only.
            VStack(spacing: 6) {
                Spacer(minLength: 0)

                Image(systemName: store.selectedMode.systemImage)
                    .font(.system(size: 22, weight: .medium))
                    .foregroundStyle(.white.opacity(0.7))

                Text(store.isWaiting ? store.phaseLabel : String(localized: "Ready"))
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(.white.opacity(0.55))
                    .lineLimit(1)

                Spacer(minLength: 0)
            }
        }
    }

    // MARK: - Waiting for Next Phase

    private var waitingView: some View {
        VStack(spacing: 8) {
            Spacer(minLength: 0)

            // Indicate the pending phase with the mode symbol — SF Symbol,
            // same vocabulary as iPhone/Mac, and it follows the synced
            // theme accent (emoji could not be tinted).
            Image(systemName: store.selectedMode.systemImage)
                .font(.system(size: 24, weight: .medium))
                .symbolRenderingMode(.hierarchical)
                .foregroundStyle(modeColor)

            // phaseLabel here is the pending next phase name (set on .waitingForNextPhase) — tells the user what's next
            Text(store.phaseLabel)
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(.secondary)
                .lineLimit(1)

            Spacer(minLength: 0)

            // The phone asks "did you finish it?"; the watch offers the one
            // answer that changes something (#1137).
            if store.canCompleteLinkedTask, let title = store.linkedTaskTitle {
                Button {
                    store.send(.completeLinkedTaskTapped)
                } label: {
                    VStack(spacing: 0) {
                        Label(String(localized: "Complete"), systemImage: "checkmark")
                            .font(.system(size: 13, weight: .semibold))
                        Text(title)
                            .font(.system(size: 11))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity)
                    .frame(height: 40)
                    .background(modeColor.opacity(0.2), in: Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(String(format: String(localized: "Complete %@"), title))
            }

            // Phase-aware CTA — uses the isBreakPhase/isLongBreakPhase flags which
            // are now derived from the PENDING next phase in WatchSessionState.init(from:).
            let ctaLabel: String = {
                if store.isLongBreakPhase {
                    return String(localized: "Start long break",
                                  defaultValue: "Start long break")
                } else if store.isBreakPhase {
                    return String(localized: "Start break",
                                  defaultValue: "Start break")
                } else {
                    return String(localized: "Start focus",
                                  defaultValue: "Start focus")
                }
            }()

            Button {
                store.send(.startNextPhaseTapped)
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "play.fill")
                        .font(.system(size: 13, weight: .semibold))
                    Text(ctaLabel)
                        .font(.system(size: 15, weight: .semibold))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                }
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity)
                .frame(height: 40)
                .background(modeColor, in: Capsule())
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 4)
        .padding(.bottom, 4)
    }

    // MARK: - Active Session

    @State private var showStopConfirmation = false

    private var activeSessionView: some View {
        VStack(spacing: 4) {
            // Progress ring + time (main focus area)
            ZStack {
                // Background ring track
                Circle()
                    .stroke(modeColor.opacity(0.2), lineWidth: 8)

                if store.progress != nil {
                    let fraction = WatchSessionState.ringFraction(progress: store.progress, countsDown: store.countsDown)
                    Circle()
                        .trim(from: 0, to: CGFloat(fraction))
                        .stroke(modeColor, style: StrokeStyle(lineWidth: 8, lineCap: .round))
                        .rotationEffect(.degrees(-90))
                        .animation(reduceMotion ? nil : .linear(duration: 0.1), value: fraction)
                }

                VStack(spacing: 2) {
                    // Mode symbol (SF — themeable, matches iPhone/Mac)
                    Image(systemName: store.selectedMode.systemImage)
                        .font(.system(size: 14, weight: .medium))
                        .symbolRenderingMode(.hierarchical)
                        .foregroundStyle(modeColor)

                    // Wall-clock countdown whenever the phone provides an end
                    // anchor (#245, now also while connected): the system timer
                    // ticks itself, so the watch can never drift behind the
                    // pushed displayTime strings (#790-latency report).
                    if store.countsDown,
                       let end = store.phaseEndDate,
                       !store.isPaused {
                        // #880 RC1: `Text(date, style: .timer)` counts UP once
                        // the anchor passes — re-evaluate at the boundary and
                        // clamp at zero while the authoritative next-phase
                        // state (or the resync heartbeat) lands.
                        TimelineView(.periodic(from: end, by: 1)) { _ in
                            if end.timeIntervalSinceNow > 0 {
                                Text(end, style: .timer)
                                    .font(.system(.title, design: .rounded, weight: .semibold))
                                    .monospacedDigit()
                                    .minimumScaleFactor(0.7)
                            } else {
                                Text(verbatim: "0:00")
                                    .font(.system(.title, design: .rounded, weight: .semibold))
                                    .monospacedDigit()
                                    .minimumScaleFactor(0.7)
                            }
                        }
                    } else {
                        Text(store.displayTime)
                            .font(.system(.title, design: .rounded, weight: .semibold))
                            .monospacedDigit()
                            .contentTransition(.numericText())
                            .minimumScaleFactor(0.7)
                    }

                    // Offline marker in-session: the countdown keeps running
                    // locally (#245); this tells the user why controls may
                    // not reach the phone.
                    if !store.isConnected {
                        Image(systemName: "iphone.slash")
                            .font(.system(size: 8))
                            .foregroundStyle(.tertiary)
                            .accessibilityLabel(String(localized: "iPhone disconnected"))
                    }
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 120)
            .padding(.top, -4)
            // VoiceOver: combine the ring into one element with a descriptive
            // label + value (phase, time, percentage). Ported from the iOS
            // FocusView timer a11y pattern (issue #91).
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(timerAccessibilityLabel)
            .accessibilityValue(store.displayTime)

            // Phase label
            Text(store.phaseLabel)
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(.secondary)
                .lineLimit(1)

            // Linked task
            if let task = store.linkedTaskTitle {
                HStack(spacing: 3) {
                    Image(systemName: "checkmark.circle.fill")
                        .font(.system(size: 9))
                        .foregroundStyle(modeColor)
                    Text(task)
                        .font(.system(size: 10))
                        .foregroundStyle(.secondary)
                }
                .lineLimit(1)
            }

            Spacer(minLength: 0)

            // Controls
            HStack(spacing: 12) {
                // Stop (with confirmation) — 44pt per watchOS HIG, matching
                // pause; the destructive button must not be the smallest.
                Button {
                    showStopConfirmation = true
                } label: {
                    Image(systemName: "stop.fill")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(.red)
                        .frame(width: 44, height: 44)
                        .background(.red.opacity(0.15), in: Circle())
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(String(localized: "Stop session"))

                // Pause / Resume
                Button {
                    store.send(.pauseResumeTapped)
                } label: {
                    Image(systemName: store.isPaused ? "play.fill" : "pause.fill")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(width: 44, height: 44)
                        .background(modeColor, in: Circle())
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(store.isPaused ? String(localized: "Resume session") : String(localized: "Pause session"))

                // Skip phase (only during break phases)
                if store.isBreakPhase {
                    Button {
                        store.send(.skipTapped)
                    } label: {
                        Image(systemName: "forward.fill")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(.white.opacity(0.8))
                            .frame(width: 44, height: 44)
                            .background(.ultraThinMaterial, in: Circle())
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(String(localized: "Skip to next phase"))
                }
            }
            .padding(.bottom, 2)
        }
        .confirmationDialog(
            String(localized: "End Session?"),
            isPresented: $showStopConfirmation,
            titleVisibility: .visible
        ) {
            Button(String(localized: "End Session"), role: .destructive) {
                store.send(.stopTapped)
            }
        }
    }

    // MARK: - Idle View

    @State private var crownModeIndex: Double = 0

    private var idleView: some View {
        VStack(spacing: 8) {
            // Mode selector (horizontal scroll)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(FocusMode.allCases) { mode in
                        WatchModeChip(
                            mode: mode,
                            isSelected: store.selectedMode == mode,
                            isLocked: !mode.isFreeTier && !store.isProUser,
                            modeColor: colorFor(mode)
                        ) {
                            store.send(.modeSelected(mode))
                        }
                    }
                }
                .padding(.horizontal, 4)
            }

            // Linked task indicator
            if let task = store.linkedTaskTitle {
                HStack(spacing: 4) {
                    Image(systemName: "link")
                        .font(.system(size: 9))
                        .foregroundStyle(modeColor)
                    Text(task)
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(.secondary)
                }
                .lineLimit(1)
                .padding(.horizontal, 8)
            }

            // Stats row
            HStack(spacing: 10) {
                WatchStatPill(
                    icon: "timer",
                    value: formatMinutes(store.todayFocusMinutes),
                    accessibilityText: String(
                        localized: "\(formatMinutes(store.todayFocusMinutes)) focused")
                )
                if store.todaySessionsCompleted > 0 {
                    WatchStatPill(
                        icon: "checkmark.circle",
                        value: "\(store.todaySessionsCompleted)",
                        color: .green,
                        accessibilityText: String(
                            localized: "\(store.todaySessionsCompleted) sessions")
                    )
                }
                if store.currentStreakDays > 0 {
                    WatchStatPill(
                        icon: "flame.fill",
                        value: "\(store.currentStreakDays)d",
                        color: .orange,
                        accessibilityText: String(
                            localized: "\(store.currentStreakDays) day streak")
                    )
                }
            }

            // Start button
            Button {
                store.send(.startTapped)
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "play.fill")
                        .font(.system(size: 13, weight: .semibold))
                    Text(String(localized: "Start"))
                        .font(.system(size: 15, weight: .semibold))
                }
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity)
                .frame(height: 40)
                .background(modeColor, in: Capsule())
            }
            .buttonStyle(.plain)

            // Connectivity indicator
            if !store.isConnected {
                HStack(spacing: 4) {
                    Image(systemName: "iphone.slash")
                        .font(.system(size: 9))
                    Text(String(localized: "iPhone disconnected"))
                        .font(.system(size: 9))
                }
                .foregroundStyle(.secondary)
            }
        }
        // Digital Crown to cycle through modes
        .focusable()
        .digitalCrownRotation(
            $crownModeIndex,
            from: 0,
            through: Double(FocusMode.allCases.count - 1),
            by: 1,
            sensitivity: .low
        )
        .onChange(of: crownModeIndex) { _, newValue in
            let index = Int(newValue.rounded()) % FocusMode.allCases.count
            let mode = FocusMode.allCases[index]
            let isLocked = !mode.isFreeTier && !store.isProUser
            if mode != store.selectedMode, !isLocked {
                store.send(.modeSelected(mode))
            }
        }
        .onAppear {
            if let index = FocusMode.allCases.firstIndex(of: store.selectedMode) {
                crownModeIndex = Double(index)
            }
        }
    }

    // MARK: - Helpers

    private var timerAccessibilityLabel: String {
        let mode = store.selectedMode.displayName
        if store.isSessionActive {
            return store.isPaused
                ? String(localized: "\(mode) session paused")
                : String(localized: "\(mode) session in progress")
        }
        return String(localized: "\(mode) timer")
    }

    private var modeColor: Color {
        let base = colorFor(store.selectedMode)
        if store.isLongBreakPhase {
            return base.longBreakVariant()
        } else if store.isBreakPhase {
            return base.shortBreakVariant()
        }
        return base
    }

    private func colorFor(_ mode: FocusMode) -> Color {
        // Resolve accent from the phone-synced theme (#533). Unknown / missing
        // themes fall back to .classic via AppTheme.named(_:), so a watch that
        // never received a theme update still renders the Classic palette.
        appTheme.color(for: mode)
    }

    private func formatMinutes(_ minutes: Int) -> String {
        FocusTimeFormatting.compact(minutes)
    }
}

// MARK: - Supporting Watch Views

private struct WatchModeChip: View {
    let mode: FocusMode
    let isSelected: Bool
    var isLocked: Bool = false
    let modeColor: Color
    let onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            VStack(spacing: 2) {
                ZStack(alignment: .topTrailing) {
                    Image(systemName: mode.systemImage)
                        .font(.system(size: 15, weight: .medium))
                        .symbolRenderingMode(.hierarchical)
                        // Emoji could not tint; the symbol now carries the
                        // mode accent on the selected chip.
                        .foregroundStyle(isSelected ? modeColor : Color.secondary)
                        .opacity(isLocked ? 0.45 : 1)
                    if isLocked {
                        Image(systemName: "lock.fill")
                            .font(.system(size: 7))
                            .foregroundStyle(.secondary)
                            .offset(x: 4, y: -2)
                    }
                }
                Text(mode.shortName)
                    .font(.system(size: 9))
                    .fontWeight(isSelected ? .semibold : .regular)
                    .opacity(isLocked ? 0.45 : 1)
            }
            .padding(.horizontal, 10)
            // Vertical padding sizes the chip to the 44pt watchOS HIG
            // minimum (emoji + label + spacing ≈ 26pt of content).
            .padding(.vertical, 9)
            .background(
                isSelected
                    ? AnyShapeStyle(modeColor.opacity(isLocked ? 0.12 : 0.25))
                    : AnyShapeStyle(.ultraThinMaterial)
            )
            .clipShape(RoundedRectangle(cornerRadius: 8))
            .overlay(
                isSelected
                    ? RoundedRectangle(cornerRadius: 8)
                        .stroke(modeColor.opacity(isLocked ? 0.2 : 0.5), lineWidth: 1)
                    : nil
            )
            .contentShape(RoundedRectangle(cornerRadius: 8))
        }
        .buttonStyle(.plain)
        .disabled(isLocked)
        .accessibilityLabel(isLocked
            ? String(localized: "\(mode.displayName) (Pepinillo+)")
            : String(localized: "\(mode.displayName) mode"))
        .accessibilityAddTraits(isSelected ? .isSelected : [])
    }
}

struct WatchStatPill: View {
    let icon: String
    let value: String
    var color: Color = .accentColor
    /// Optional VoiceOver description; falls back to the raw value.
    var accessibilityText: String?

    var body: some View {
        HStack(spacing: 3) {
            Image(systemName: icon)
                .font(.system(size: 9))
                .foregroundStyle(color)
            Text(value)
                .font(.system(size: 11, weight: .medium))
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(.ultraThinMaterial, in: Capsule())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(accessibilityText ?? value)
    }
}

// MARK: - FocusMode.shortName (Watch-only display helper)

extension FocusMode {
    var shortName: String {
        switch self {
        case .pomodoro:  return String(localized: "Pomo")
        case .flowtime:  return String(localized: "Flow")
        case .timeBlock: return String(localized: "Block")
        case .stopwatch: return String(localized: "Chrono")
        }
    }
}
