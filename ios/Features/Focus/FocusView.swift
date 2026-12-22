// FocusView.swift
// Pepinillo — Deep Work Companion for Apple
//
// The main focus screen. Shows the timer circle, mode selector,
// session controls, soundscape picker, and linked task.

import SwiftUI
import ComposableArchitecture
#if os(iOS)
import UIKit
#endif

struct FocusView: View {
    @Bindable var store: StoreOf<FocusFeature>
    let streakDays: Int
    let sessionsToday: Int
    let totalFocusMinutesToday: Int

    @Environment(\.appTheme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.horizontalSizeClass) private var sizeClass
    @State private var showStopConfirmation = false
    @Namespace private var glassNS

    init(
        store: StoreOf<FocusFeature>,
        streakDays: Int = 0,
        sessionsToday: Int = 0,
        totalFocusMinutesToday: Int = 0
    ) {
        self.store = store
        self.streakDays = streakDays
        self.sessionsToday = sessionsToday
        self.totalFocusMinutesToday = totalFocusMinutesToday
    }

    var body: some View {
        ZStack {
            if sizeClass == .regular {
                // MARK: - iPad: adaptive layout (landscape ↔ portrait)
                GeometryReader { geo in
                    let isWide = geo.size.width > geo.size.height

                    if isWide {
                        ipadLandscapeLayout(in: geo.size)
                    } else {
                        ipadPortraitLayout(in: geo.size)
                    }
                }
            } else {
                // MARK: - iPhone: single-column layout (existing behavior)
                focusCoreContainer
            }
        }
        .background(Color.clear)
        .scrollContentBackground(.hidden)
        .conditionalAnimation(MotionTokens.smooth, value: store.isRunning)
        .conditionalAnimation(MotionTokens.smooth, value: store.selectedMode)
        .conditionalAnimation(MotionTokens.snappy, value: store.selectedSoundscape)
        // #1038: every state change the user feels now carries its transaction.
        // Without these the declared transitions below never run (the reducer
        // sends unanimated).
        .conditionalAnimation(MotionTokens.snappy, value: store.isPaused)
        .conditionalAnimation(MotionTokens.smooth, value: store.isWaitingForNextPhase)
        .conditionalAnimation(MotionTokens.snappy, value: store.phaseLabel)
        .conditionalAnimation(MotionTokens.snappy, value: store.modeSuggestion)
        .conditionalAnimation(MotionTokens.snappy, value: store.streakRecordBanner)
        .conditionalAnimation(MotionTokens.snappy, value: store.taskPrompt)
        #if os(iOS)
        .onChange(of: store.config.keepScreenOn) { _, _ in
            updateIdleTimerDisabled()
        }
        .onChange(of: store.isRunning) { _, _ in
            updateIdleTimerDisabled()
        }
        .onChange(of: store.isPaused) { _, _ in
            updateIdleTimerDisabled()
        }
        .onAppear {
            updateIdleTimerDisabled()
        }
        .onDisappear {
            UIApplication.shared.isIdleTimerDisabled = false
        }
        #endif
        // Hidden buttons carry keyboard shortcuts for external keyboards / Mac
        .background {
            Group {
                Button("") {
                    if !store.isRunning { store.send(.startTapped()) }
                    else if store.isWaitingForNextPhase { store.send(.startNextPhaseTapped) }
                    else if store.isPaused { store.send(.resumeTapped) }
                    else { store.send(.pauseTapped) }
                }
                .keyboardShortcut(.space, modifiers: [])

                Button("") { store.send(.stopTapped) }
                    .keyboardShortcut(".", modifiers: .command)
            }
            .hidden()
        }
        // Soundscape Picker sheet
        .sheet(
            isPresented: Binding(
                get: { store.showSoundscapePicker },
                set: { if !$0 { store.send(.soundscapePickerDismissed) } }
            )
        ) {
            SoundscapePickerView(
                currentSoundscape: store.selectedSoundscape,
                isProUser: store.isProUser,
                onSelect: { store.send(.soundscapeSelected($0)) },
                onNeedsPro: { store.send(.paywallTapped) },
                onPreviewEnded: { store.send(.soundscapePreviewEnded) }
            )
            .presentationDetents([.medium])
            .focusMacSheetFrame(width: 440, height: 560)
            .pepinilloSheetStyle()
        }
        // Task Picker sheet
        .sheet(
            isPresented: Binding(
                get: { store.isTaskPickerPresented },
                set: { if !$0 { store.send(.taskPickerDismissed) } }
            )
        ) {
            TaskPickerView(
                linkedTaskID: store.linkedTaskID,
                tasks: store.availableTasks,
                onSelectTask: { id, title, icon in
                    store.send(.linkTask(id, title, icon))
                },
                onUnlink: {
                    store.send(.unlinkTaskTapped)
                }
            )
            .presentationDetents([.medium])
            .focusMacSheetFrame(width: 460, height: 560)
            .pepinilloSheetStyle()
        }
        .confirmationDialog(String(localized: "focus.endsession.title", defaultValue: "End Session?"), isPresented: $showStopConfirmation, titleVisibility: .visible) {
            Button(String(localized: "focus.endsession.button", defaultValue: "End Session"), role: .destructive) {
                store.send(.stopTapped)
                HapticManager.notification(.warning)
            }
        }
        .sheet(item: $store.scope(state: \.journal, action: \.journal)) { journalStore in
            SessionJournalView(store: journalStore)
                .pepinilloSheetStyle()
        }
        .alert(
            String(localized: "focus.sessionSaveError.title", defaultValue: "Couldn't Save Session"),
            isPresented: Binding(
                get: { store.sessionSaveError != nil },
                set: { if !$0 { store.send(.sessionSaveErrorDismissed) } }
            )
        ) {
            // Real retry: the failed payload is retained in state, so this
            // re-attempts persistence instead of just acknowledging the loss.
            Button(String(localized: "Try Again")) {
                store.send(.sessionSaveRetryTapped)
                HapticManager.impact(.light)
            }
            Button("OK", role: .cancel) { store.send(.sessionSaveErrorDismissed) }
        } message: {
            if let sessionSaveError = store.sessionSaveError {
                Text(String(localized: "focus.sessionSaveError.message", defaultValue: "Your focus time was completed but couldn't be saved. \(sessionSaveError)"))
            }
        }
    }

    // MARK: - iPad Portrait Layout (timer top, metrics bottom)

    @ViewBuilder
    private func ipadPortraitLayout(in size: CGSize) -> some View {
        VStack(spacing: 0) {
            // Top: Timer + controls — 55% of usable height, snug to the tab bar above
            focusCoreContainer
                .frame(maxWidth: 600)
                .frame(height: size.height * 0.55)
                .padding(.top, 4)

            // Separator
            Rectangle()
                .fill(.quaternary)
                .frame(height: 1)
                .padding(.horizontal, 32)
                .padding(.vertical, 12)

            // Bottom: Metrics cards in a 2-col adaptive grid — 40% remaining
            ScrollView {
                FocusCompanionView(
                    store: store,
                    streakDays: streakDays,
                    sessionsToday: sessionsToday,
                    totalFocusMinutesToday: totalFocusMinutesToday,
                    layout: .grid
                )
                .frame(maxWidth: 600)
            }
            .scrollBounceBehavior(.basedOnSize)
            .frame(maxHeight: .infinity)
        }
        .padding(.horizontal, 24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    // MARK: - iPad Landscape Layout (mode chips header on top, two columns below)

    @ViewBuilder
    private func ipadLandscapeLayout(in size: CGSize) -> some View {
        VStack(spacing: 12) {
            modePickerHeader
                .frame(maxWidth: 720)
                .frame(maxWidth: .infinity)

            HStack(alignment: .top, spacing: 32) {
                landscapeFocusColumn
                    .frame(maxWidth: 540)
                    .frame(maxWidth: .infinity)

                FocusCompanionView(
                    store: store,
                    streakDays: streakDays,
                    sessionsToday: sessionsToday,
                    totalFocusMinutesToday: totalFocusMinutesToday
                )
                .frame(maxWidth: 380)
            }
            .frame(maxWidth: .infinity)
        }
        .padding(.horizontal, 24)
        .padding(.top, 8)
        .contentMaxWidth()
    }

    @ViewBuilder
    private var landscapeFocusColumn: some View {
        if #available(iOS 26.0, macOS 26.0, *) {
            GlassEffectContainer(spacing: 12) {
                focusCoreBody(timerMaxSize: 460)
            }
        } else {
            focusCoreBody(timerMaxSize: 460)
        }
    }

    // MARK: - Focus Core Container (wraps core column in GlassEffectContainer on iOS 26+)

    @ViewBuilder
    private var focusCoreContainer: some View {
        if #available(iOS 26.0, macOS 26.0, *) {
            GlassEffectContainer(spacing: 12) {
                focusCoreColumn
            }
        } else {
            focusCoreColumn
        }
    }

    // MARK: - Focus Core Column (composed of mode picker header + body)

    @ViewBuilder
    private var focusCoreColumn: some View {
        VStack(spacing: 0) {
            modePickerHeader
            // 300pt: a touch larger on iPhone — parity with the Android ring's visual
            // weight (Tiago's side-by-side, #776 Batch B feedback).
            focusCoreBody(timerMaxSize: sizeClass == .regular ? 400 : 300)
        }
    }

    // MARK: - Mode Picker Header
    // Extracted so iPad landscape can render it as a top-of-screen header,
    // outside the timer column.

    @ViewBuilder
    private var modePickerHeader: some View {
        VStack(spacing: 0) {
            if !store.isRunning {
                ModePickerView(
                    selectedMode: store.selectedMode,
                    isProUser: store.isProUser,
                    onSelect: { store.send(.modeSelected($0)) },
                    glassNamespace: glassNS
                )
                .padding(.top, 4)
                .padding(.bottom, 32)
                .conditionalTransition(.move(edge: .top).combined(with: .opacity))
            }

            if let suggestion = store.modeSuggestion {
                ModeIntelligenceBanner(
                    suggestion: suggestion,
                    onAccept: { store.send(.modeSuggestionAccepted) },
                    onDismiss: { store.send(.modeSuggestionDismissed) }
                )
                .padding(.horizontal, 16)
                .padding(.top, 12)
            }

            if let prompt = store.taskPrompt {
                LinkedTaskPromptCard(prompt: prompt) { store.send(.taskPrompt($0)) }
                    .padding(.horizontal, 16)
                    .padding(.top, 12)
            }

            // Journal-disabled path for a new streak record (#734): quiet banner
            // in the same slot, auto-dismissed by the reducer after 8 s.
            if let recordDays = store.streakRecordBanner {
                StreakRecordBanner(days: recordDays) {
                    store.send(.streakRecordBannerDismiss)
                }
                .padding(.horizontal, 16)
                .padding(.top, 12)
            }
        }
    }

    // MARK: - Focus Core Body (timer + phase + controls + sounds, no header)

    @ViewBuilder
    private func focusCoreBody(timerMaxSize: CGFloat) -> some View {
        VStack(spacing: 0) {
            Spacer()

            // P2 item 2: Ambient radial glow behind the timer ring in light mode.
            // Matches the warmth dark mode already has from PepinilloLiquidBackground.
            // Uses ZStack overlay so the glow sits directly behind the ring.
            ZStack {
                FocusAmbientGlow(color: modeColor)

                TimerCircleView(store: store)
                    .padding(.horizontal, 24)
            }
            .frame(maxWidth: timerMaxSize, maxHeight: timerMaxSize)
            .conditionalAnimation(.smooth(duration: 0.5), value: effectivePhase)

            Text(store.phaseLabel)
                .font(.system(.subheadline, design: .rounded))
                .fontWeight(.bold)
                .tracking(2)
                .foregroundStyle(.secondary)
                .padding(.top, 16)
                .id(store.phaseLabel)
                .transition(reduceMotion ? .opacity : .opacity.combined(with: .move(edge: .bottom)))

            // Linked task (only in single-column / iPhone layout — companion pane handles it on iPad)
            if sizeClass != .regular {
                if let taskTitle = store.linkedTaskTitle {
                    HStack(spacing: 4) {
                        Button {
                            store.send(.taskPickerTapped)
                        } label: {
                            HStack(spacing: 8) {
                                if let icon = store.linkedTaskIcon {
                                    Image(systemName: icon)
                                        .font(.subheadline)
                                        .symbolRenderingMode(.hierarchical)
                                        .foregroundStyle(.tint)
                                } else {
                                    Image(systemName: "checkmark.circle.fill")
                                        .font(.subheadline)
                                }

                                Text(taskTitle)
                                    .font(.callout.weight(.semibold))
                                    .lineLimit(1)

                                Image(systemName: "chevron.down")
                                    .font(.caption)
                            }
                            .foregroundStyle(.secondary)
                            .padding(.horizontal, 16)
                            .padding(.vertical, 8)
                            .adaptiveGlassCapsule(id: "linked-task-button", namespace: glassNS)
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(String(localized: "Linked task: \(taskTitle). Tap to change or unlink."))
                        if store.isRunning {
                            CompleteLinkedTaskButton(title: taskTitle) { store.send(.completeLinkedTaskTapped) }
                        }
                    }
                    .padding(.top, 8)
                } else {
                    Button {
                        store.send(.taskPickerTapped)
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "plus.circle.fill")
                                .font(.subheadline)
                            Text(String(localized: "Link Task"))
                                .font(.callout.weight(.medium))
                        }
                        .foregroundStyle(.secondary)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(String(localized: "Link a task to this session"))
                    .padding(.top, 8)
                }
            }

            Spacer()

            // Controls (bottom) — start/pause/stop (with ± duration flanking start in TimeBlock idle)
            controlButtons
                .padding(.horizontal, 16)
                .padding(.bottom, 24)

            // Soundscape shortcut stays compact-only; regular layouts use the companion card.
            if sizeClass != .regular {
                HStack(spacing: 24) {
                    Button {
                        store.send(.soundscapePickerTapped)
                    } label: {
                        HStack(spacing: 8) {
                            Image(systemName: store.selectedSoundscape.systemImage)
                                .font(.title3)
                                .symbolRenderingMode(.hierarchical)
                                .foregroundStyle(.tint)
                            if store.selectedSoundscape != .none && store.isRunning {
                                AudioBarsView()
                                    .frame(width: 16, height: 12)
                            }
                            Text(store.selectedSoundscape == .none
                                 ? String(localized: "Sounds")
                                 : store.selectedSoundscape.displayName)
                                .font(.subheadline.weight(.medium))
                        }
                        .foregroundStyle(.secondary)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 8)
                        .adaptiveGlassCapsule(id: "soundscape-button", namespace: glassNS)
                    }
                    .buttonStyle(.plain)
                }
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 40)
                .padding(.bottom, 16)
            }
        }
    }



    // MARK: - Control Buttons

    @ViewBuilder
    private var controlButtons: some View {
        HStack(spacing: 12) {
            if store.isRunning && store.isWaitingForNextPhase {
                Group {
                // Waiting-for-next-phase state: auto-start is OFF.
                // Show a stop button and a prominent CTA to start the next phase.
                Button {
                    showStopConfirmation = true
                } label: {
                    Image(systemName: "stop.fill")
                        .font(.title2)
                        .foregroundStyle(.white)
                        .frame(width: 56, height: 56)
                        .adaptiveGlassCircle(
                            id: "stop-button",
                            namespace: glassNS,
                            tint: .red,
                            tintOpacity: 0.50
                        )
                }
                .buttonStyle(.plain)
                .buttonBorderShape(.circle)
                .accessibilityLabel(String(localized: "Stop session"))

                Button {
                    store.send(.startNextPhaseTapped)
                    HapticManager.impact(.medium)
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "play.fill")
                        Text(nextPhaseButtonLabel)
                            .fontWeight(.semibold)
                            .multilineTextAlignment(.center)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .font(.title3)
                    .frame(maxWidth: 360)
                    .frame(minHeight: 64)
                    .primaryFocusActionGlass(tint: modeColor, namespace: glassNS)
                }
                .buttonStyle(.pressable)
                .accessibilityLabel(nextPhaseButtonLabel)
                .accessibilityHint(String(localized: "focus.waiting.cta.hint", defaultValue: "Double tap to start the next phase"))
                }
                .conditionalTransition(.opacity)
            } else if store.isRunning {
                Group {
                // Stop button — destructive action; red tint reads clearly in both
                // appearances and is consistent with the confirmation dialog that follows.
                Button {
                    showStopConfirmation = true
                } label: {
                    Image(systemName: "stop.fill")
                        .font(.title2)
                        .foregroundStyle(.white)
                        .frame(width: 56, height: 56)
                        .adaptiveGlassCircle(
                            id: "stop-button",
                            namespace: glassNS,
                            tint: .red,
                            tintOpacity: 0.50
                        )
                }
                .buttonStyle(.plain)
                .buttonBorderShape(.circle)
                .accessibilityLabel(String(localized: "Stop session"))

                // Pause / Resume
                Button {
                    if store.isPaused {
                        store.send(.resumeTapped)
                        HapticManager.selection()
                    } else {
                        store.send(.pauseTapped)
                        HapticManager.selection()
                    }
                } label: {
                    Image(systemName: store.isPaused ? "play.fill" : "pause.fill")
                        .contentTransition(.symbolEffect(.replace.byLayer))
                        .font(.title)
                        .frame(width: 72, height: 72)
                        .adaptiveGlassCircle(
                            id: "pause-resume-button",
                            namespace: glassNS,
                            tint: modeColor,
                            tintOpacity: 0.60,
                            foreground: .white
                        )
                }
                .buttonStyle(.plain)
                .buttonBorderShape(.circle)
                .accessibilityLabel(store.isPaused ? String(localized: "Resume session") : String(localized: "Pause session"))

                // Flowtime: take break during flow, or skip an active break
                if store.activeMode == .flowtime && store.phase == .flow {
                    Button {
                        store.send(.skipPhaseTapped)
                        HapticManager.selection()
                    } label: {
                        Image(systemName: "cup.and.saucer.fill")
                            .font(.title2)
                            .foregroundStyle(.primary)
                            .frame(width: 56, height: 56)
                            .adaptiveGlassCircle(id: "take-break-button", namespace: glassNS)
                    }
                    .buttonStyle(.plain)
                    .buttonBorderShape(.circle)
                    .accessibilityLabel(String(localized: "Take break"))
                } else if store.activeMode == .flowtime && store.phase.isBreak {
                    Button {
                        store.send(.skipPhaseTapped)
                    } label: {
                        Image(systemName: "forward.fill")
                            .font(.title2)
                            .foregroundStyle(.primary)
                            .frame(width: 56, height: 56)
                            .adaptiveGlassCircle(id: "skip-button", namespace: glassNS)
                    }
                    .buttonStyle(.plain)
                    .buttonBorderShape(.circle)
                    .accessibilityLabel(String(localized: "Skip to next phase"))
                } else if store.activeMode == .pomodoro && store.phase.isBreak {
                    // Pomodoro: skip break
                    Button {
                        store.send(.skipPhaseTapped)
                    } label: {
                        Image(systemName: "forward.fill")
                            .font(.title2)
                            .foregroundStyle(.primary)
                            .frame(width: 56, height: 56)
                            .adaptiveGlassCircle(id: "skip-button", namespace: glassNS)
                    }
                    .buttonStyle(.plain)
                    .buttonBorderShape(.circle)
                    .accessibilityLabel(String(localized: "Skip to next phase"))
                }
                }
                .conditionalTransition(.opacity)
            } else {
                Group {
                // − duration (configurable modes: TimeBlock, Pomodoro #848)
                if durationStep != nil {
                    durationStepButton(systemName: "minus", delta: -5)
                        .transition(reduceMotion ? .opacity : .scale.combined(with: .opacity))
                }

                // Start button — capped at 280pt so it stays modest on iPad
                Button {
                    store.send(.startTapped())
                    HapticManager.impact(.medium)
                } label: {
                    HStack(spacing: 8) {
                        Image(systemName: "play.fill")
                        Text(String(localized: "Start"))
                            .fontWeight(.semibold)
                            .multilineTextAlignment(.center)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .font(.title3)
                    .frame(maxWidth: 360)
                    .frame(minHeight: 64)
                    .primaryFocusActionGlass(tint: modeColor, namespace: glassNS)
                }
                .buttonStyle(.pressable)
                .accessibilityLabel(String(localized: "Start \(store.selectedMode.displayName)"))
                .accessibilityHint(String(localized: "Double tap to start a focus session"))

                // + duration (configurable modes: TimeBlock, Pomodoro #848)
                if durationStep != nil {
                    durationStepButton(systemName: "plus", delta: 5)
                        .transition(reduceMotion ? .opacity : .scale.combined(with: .opacity))
                }
                }
                .conditionalTransition(.opacity)
            }
        }
    }

    // MARK: - Duration Step Button (configurable-mode idle, flanks Start)

    /// Duration step bounds and action per mode (issue #848): Time Block
    /// overrides `customDurationMinutes` (5…480); Pomodoro overrides
    /// `config.pomodoroDuration` (5…120). Both are in-memory next-session
    /// overrides — the next Settings hydration overwrites them.
    private var durationStep: (range: ClosedRange<Int>, current: Int, change: (Int) -> FocusFeature.Action)? {
        switch store.selectedMode {
        case .timeBlock:
            return (5...480, store.customDurationMinutes, FocusFeature.Action.customDurationChanged)
        case .pomodoro:
            return (5...120, Int((store.config.pomodoroDuration / 60).rounded()), FocusFeature.Action.pomodoroDurationChanged)
        default:
            return nil
        }
    }

    /// Same per-mode bounds, same reducer action and same a11y labels as
    /// `MacFocusView.durationStepButton` on macOS.
    @ViewBuilder
    private func durationStepButton(systemName: String, delta: Int) -> some View {
        if let step = durationStep {
            let projected = step.current + delta
            let isAtBoundary = projected < step.range.lowerBound || projected > step.range.upperBound
            Button {
                // Read the value at the tap: a second quick tap can arrive before
                // the view is drawn again.
                guard let step = durationStep else { return }
                let target = step.current + delta
                guard step.range.contains(target) else { return }
                store.send(step.change(target))
                HapticManager.selection()
            } label: {
                Image(systemName: systemName)
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(.primary)
                    .frame(width: 56, height: 56)
                    .adaptiveGlassCircle(id: "duration-\(systemName)-button", namespace: glassNS)
            }
            .buttonStyle(.plain)
            .buttonBorderShape(.circle)
            .opacity(isAtBoundary ? 0.4 : 1)
            .disabled(isAtBoundary)
            .accessibilityLabel(delta < 0
                ? String(localized: "Decrease duration by 5 minutes")
                : String(localized: "Increase duration by 5 minutes"))
        }
    }

    // MARK: - Waiting-for-next-phase CTA label

    /// The button label shown when the engine is holding between phases.
    /// Mirrors the phrasing already used in the idle start button and phase labels.
    private var nextPhaseButtonLabel: String {
        switch store.pendingNextPhase {
        case .shortBreak:
            return String(localized: "focus.waiting.start.shortbreak", defaultValue: "Start break")
        case .longBreak:
            return String(localized: "focus.waiting.start.longbreak", defaultValue: "Start long break")
        case .work, .flow, .block, .freeform:
            return String(localized: "focus.waiting.start.work", defaultValue: "Start focus")
        default:
            return String(localized: "focus.waiting.start.work", defaultValue: "Start focus")
        }
    }

    // MARK: - Mode Theming

    private var currentMode: FocusMode {
        store.activeMode ?? store.selectedMode
    }

    private var effectivePhase: FocusPhase {
        store.isWaitingForNextPhase ? (store.pendingNextPhase ?? store.phase) : store.phase
    }

    private var modeColor: Color {
        theme.color(for: currentMode, phase: effectivePhase)
    }

    private var modeGradient: AngularGradient {
        theme.ringGradient(for: currentMode, phase: effectivePhase)
    }

    #if os(iOS)
    private func updateIdleTimerDisabled() {
        let keepScreenActive = store.config.keepScreenOn && (store.isRunning || store.isPaused)
        UIApplication.shared.isIdleTimerDisabled = keepScreenActive
    }
    #endif
}

private extension View {
    @ViewBuilder
    func focusMacSheetFrame(width: CGFloat, height: CGFloat) -> some View {
        #if os(macOS)
        self.frame(minWidth: width, minHeight: height)
        #else
        self
        #endif
    }
}

// MARK: - Focus Ambient Glow (P2 item 2)
// Subtle radial gradient that bleeds the active mode color behind the timer ring
// in light mode. In dark mode the PepinilloLiquidBackground already provides warmth,
// so we keep opacity very low there to avoid fighting it.

private struct FocusAmbientGlow: View {
    let color: Color
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    var body: some View {
        GeometryReader { geo in
            let size = min(geo.size.width, geo.size.height)
            // Light mode: 7% center opacity; dark mode: 4% (existing mesh handles the rest)
            let opacity = colorScheme == .dark ? 0.04 : 0.07
            if !reduceTransparency {
                RadialGradient(
                    gradient: Gradient(colors: [
                        color.opacity(opacity),
                        color.opacity(0)
                    ]),
                    center: .center,
                    startRadius: 0,
                    endRadius: min(size * 0.5, 280)
                )
                .frame(width: size, height: size)
                .position(x: geo.size.width / 2, y: geo.size.height / 2)
                .allowsHitTesting(false)
            }
        }
    }
}

// MARK: - Audio Bars (animated playing indicator)

struct AudioBarsView: View {
    @State private var phase: CGFloat = 0
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        HStack(spacing: 2) {
            ForEach(0..<3, id: \.self) { i in
                Capsule()
                    .fill(Color.secondary)
                    .frame(width: 3, height: reduceMotion ? barHeight(for: i) : barHeight(for: i))
                    .animation(
                        reduceMotion ? nil : .easeInOut(duration: 0.4)
                        .repeatForever()
                        .delay(Double(i) * 0.13),
                        value: phase
                    )
            }
        }
        .onAppear {
            if !reduceMotion {
                phase = 1
            }
        }
    }

    private func barHeight(for index: Int) -> CGFloat {
        if reduceMotion { return 6 }
        let heights: [CGFloat] = [6, 10, 4]
        return phase == 0 ? 3 : heights[index]
    }
}

// MARK: - Mode Picker (P2 item 3)
// Compact glass pills sitting directly on the background — no outer card container.
// Selected pill gets the mode accent tint; unselected pills are plain glass.
// Icons: SF Symbols (hierarchical) for a crisp, accessible focus chrome.

struct ModePickerView: View {
    let selectedMode: FocusMode
    let isProUser: Bool
    let onSelect: (FocusMode) -> Void
    var glassNamespace: Namespace.ID? = nil
    @Environment(\.appTheme) private var theme
    @Namespace private var namespace
    @ScaledMetric(relativeTo: .body) private var iconSize: CGFloat = 18
    @ScaledMetric(relativeTo: .caption2) private var labelSize: CGFloat = 10

    var body: some View {
        // Four modes share one row: past this size their names no longer fit.
        let iconSize = min(iconSize, 28)
        let labelSize = min(labelSize, 15)
        HStack(spacing: 6) {
            ForEach(FocusMode.allCases) { mode in
                let isSelected = selectedMode == mode
                let modeAccent = theme.color(for: mode)
                let isLocked = !mode.isFreeTier && !isProUser

                Button {
                    onSelect(mode)
                    HapticManager.selection()
                } label: {
                    VStack(spacing: 3) {
                        Image(systemName: mode.systemImage)
                            .font(.system(size: iconSize))
                            .symbolRenderingMode(.hierarchical)
                        Text(mode.displayName)
                            .font(.system(size: labelSize, weight: isSelected ? .semibold : .regular))
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 8)
                    .padding(.horizontal, 4)
                    .foregroundStyle(isSelected ? modeAccent : .secondary)
                    .modePillBackground(
                        mode: mode,
                        isSelected: isSelected,
                        accent: modeAccent,
                        glassNamespace: glassNamespace,
                        matchNamespace: namespace
                    )
                    .overlay(alignment: .topTrailing) {
                        if isLocked {
                            Image(systemName: "lock.fill")
                                .font(.system(size: 8, weight: .bold))
                                .foregroundStyle(.secondary)
                                .offset(x: 2, y: -2)
                                .accessibilityHidden(true)
                        }
                    }
                }
                .buttonStyle(.pressable)
                .accessibilityLabel(modePickerLabel(for: mode, isLocked: isLocked))
                .accessibilityHint(modePickerHint(for: mode, isLocked: isLocked))
                .accessibilityAddTraits(isSelected ? .isSelected : [])
            }
        }
        .padding(.horizontal, 16)
    }

    private func modePickerLabel(for mode: FocusMode, isLocked: Bool) -> String {
        var parts = [mode.displayName]
        if isLocked { parts.append(String(localized: "requires Pepinillo+")) }
        return parts.joined(separator: ", ")
    }

    private func modePickerHint(for mode: FocusMode, isLocked: Bool) -> String {
        if isLocked {
            return String(localized: "Requires Pepinillo+. Double tap to view upgrade options.")
        }
        return String(
            format: String(localized: "Double tap to select %@ focus mode"),
            mode.displayName
        )
    }
}

// MARK: - Mode pill glass helper (P2 item 3)

private extension View {
    // P2 item 3: pill background for the mode selector.
    // Selected: accent-tinted glass / material. Unselected: plain glass / ultraThin.
    @ViewBuilder
    func modePillBackground(
        mode: FocusMode,
        isSelected: Bool,
        accent: Color,
        glassNamespace: Namespace.ID?,
        matchNamespace: Namespace.ID
    ) -> some View {
        let cornerRadius = GlassCornerRadius.card
        if #available(iOS 26.0, macOS 26.0, *), let ns = glassNamespace {
            self
                .glassEffect(
                    .regular
                        .interactive(true)
                        .tint(isSelected ? accent.opacity(0.35) : .clear),
                    in: .rect(cornerRadius: cornerRadius)
                )
                .glassEffectID("mode-pill-\(mode.id)", in: ns)
        } else {
            // iOS 17-25: tinted material for selected, plain rounded rect for unselected
            if isSelected {
                self
                    .background(
                        ZStack {
                            RoundedRectangle(cornerRadius: cornerRadius)
                                .fill(accent.opacity(0.15))
                                .matchedGeometryEffect(id: "mode_pill_bg", in: matchNamespace)
                            RoundedRectangle(cornerRadius: cornerRadius)
                                .fill(.ultraThinMaterial)
                        }
                    )
                    .overlay {
                        RoundedRectangle(cornerRadius: cornerRadius)
                            .stroke(accent.opacity(0.35), lineWidth: 1)
                    }
            } else {
                self.background(
                    .ultraThinMaterial,
                    in: RoundedRectangle(cornerRadius: cornerRadius)
                )
            }
        }
    }
}

// MARK: - Timer Circle View

struct TimerCircleView: View {
    let store: StoreOf<FocusFeature>
    var timerFontSize: CGFloat? = nil

    @Environment(\.appTheme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency
    @Environment(\.horizontalSizeClass) private var sizeClass

    @State private var ringScale: CGFloat = 1.0
    /// Resolved ring diameter (measured, so Split View / Stage Manager scale
    /// the digits with the actual ring, not the layout's static cap).
    @State private var ringDiameter: CGFloat = 0

    private static let countUpRingDisplayFloor: Double = 0.04

    /// iPad (regular): digits keep Apple-Clock proportions against the ring
    /// ("legible from across the room", .impeccable.md #6) — a 540 pt ring
    /// with .largeTitle (~34 pt) numerals read as a huge ring with tiny
    /// numbers. iPhone keeps the Dynamic-Type-driven default.
    private var resolvedTimerFontSize: CGFloat? {
        if let timerFontSize { return timerFontSize }
        guard sizeClass == .regular, ringDiameter > 0 else { return nil }
        return min(max(ringDiameter * 0.22, 64), 128)
    }

    var body: some View {
        ZStack {
            // Background track ring + count-up idle treatment. Extracted into a
            // subview that only depends on mode/phase/running — NOT on the 4Hz
            // ticking properties (displayTime/progress/elapsed), so it does not
            // re-diff on every tick (issue #80).
            TimerRingStaticLayer(
                modeColor: modeColor,
                currentMode: currentMode,
                isRunning: store.isRunning
            )

            // Progress arc — the only ring part that must update per tick.
            TimerProgressArc(
                progress: timerRingProgress,
                gradient: modeGradient
            )

            // Center content — time text, icon, pomodoro counter. The hottest
            // re-render path (displayTime changes 4×/sec); isolated so the ring
            // geometry above is not recomputed when only digits change.
            TimerCenterContent(
                store: store,
                reduceMotion: reduceMotion,
                timerFontSize: resolvedTimerFontSize
            )
        }
        .aspectRatio(1, contentMode: .fit)
        .background(
            GeometryReader { geo in
                Color.clear
                    .onAppear {
                        ringDiameter = min(geo.size.width, geo.size.height)
                    }
                    .onChange(of: geo.size) { _, size in
                        ringDiameter = min(size.width, size.height)
                    }
            }
        )
        // Phase change (work → break) shifts the ring's hue; crossfade the
        // color journey instead of snapping. Scoped to modeColor so the 4Hz
        // ticks keep their own linear per-tick animation (issue #80 intact).
        .conditionalAnimation(.smooth(duration: 0.45), value: modeColor)
        // P2 item 5: spring scale on mode change
        .scaleEffect(ringScale)
        .onChange(of: store.selectedMode) { _, _ in
            guard !reduceMotion else { return }
            withAnimation(MotionTokens.bouncy.speed(1.4)) {
                ringScale = 0.92
            }
            // Spring back after a short delay
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) {
                withAnimation(MotionTokens.bouncy) {
                    ringScale = 1.0
                }
            }
        }
        // Completion bloom: when a phase lands (the engine holds for the
        // next one), the ring swells once — the visual half of the
        // completion chord; sound + success haptic already fire in the
        // reducer on .phaseCompleted. Outward (1.08), opposite direction
        // from the mode-change dip (0.92), so the two read differently.
        .onChange(of: store.isWaitingForNextPhase) { _, waiting in
            guard waiting, !reduceMotion else { return }
            withAnimation(MotionTokens.bouncy.speed(1.2)) {
                ringScale = 1.08
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.14) {
                withAnimation(MotionTokens.snappy) {
                    ringScale = 1.0
                }
            }
        }
        // Phase-flip bloom (#1038 S4): with auto-start on, the engine rolls into
        // the next phase with no hold, so the completion chord must also fire on
        // the phase flip (auto-advance, manual start-next, session start). The
        // waiting-entry bloom above already covered the hold path.
        .onChange(of: store.phase) { _, newPhase in
            guard newPhase != .idle, store.isRunning, !store.isWaitingForNextPhase, !reduceMotion else { return }
            withAnimation(MotionTokens.bouncy.speed(1.2)) {
                ringScale = 1.08
            }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.14) {
                withAnimation(MotionTokens.snappy) {
                    ringScale = 1.0
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(timerAccessibilityLabel)
        .accessibilityValue(timerAccessibilityValue)
    }

    private var currentMode: FocusMode {
        store.activeMode ?? store.selectedMode
    }

    private var effectivePhase: FocusPhase {
        store.isWaitingForNextPhase ? (store.pendingNextPhase ?? store.phase) : store.phase
    }

    private var modeColor: Color {
        theme.color(for: currentMode, phase: effectivePhase)
    }

    private var modeGradient: AngularGradient {
        theme.ringGradient(for: currentMode, phase: effectivePhase)
    }

    private var timerRingProgress: Double? {
        switch currentMode.direction {
        case .countDown:
            let completed = store.progress.map { min(max($0, 0), 1) } ?? 0
            return 1 - completed
        case .countUp:
            guard store.isRunning else { return nil }
            let elapsed = store.elapsedSeconds
            let cycle: Double = 60 * 60  // 1 hour
            let positionInCycle = elapsed.truncatingRemainder(dividingBy: cycle)
            let raw = min(positionInCycle / cycle, 1.0)
            return max(raw, Self.countUpRingDisplayFloor)
        }
    }

    private var timerAccessibilityLabel: String {
        let mode = currentMode.displayName
        if store.isRunning, store.isWaitingForNextPhase {
            return effectivePhase.displayName
        }
        if store.isRunning, effectivePhase.isBreak {
            return store.isPaused
                ? String(localized: "\(effectivePhase.displayName), paused")
                : String(localized: "\(effectivePhase.displayName) in progress")
        }
        if store.isRunning {
            return store.isPaused
                ? String(localized: "\(mode) session paused")
                : String(localized: "\(mode) session in progress")
        }
        return String(localized: "\(mode) timer")
    }

    private var timerAccessibilityValue: String {
        var parts: [String] = [store.displayTime]
        // A count-up mode has no end to be a percentage of.
        if currentMode.direction == .countDown, let ringProgress = timerRingProgress {
            let percentage = Int(ringProgress * 100)
            parts.append(String(localized: "\(percentage) percent remaining"))
        }
        if store.activeMode == .pomodoro, case .work(let num, _) = effectivePhase {
            parts.append(String(localized: "Pomodoro \(num) of \(store.config.pomodorosPerCycle)"))
        }
        return parts.joined(separator: ", ")
    }
}

// MARK: - Timer subviews (issue #80)
//
// Each subview observes a narrow slice of state so SwiftUI only re-diffs the
// part that actually changed on a given tick. The timer ticks at 4Hz; without
// this split the entire ZStack (geometry, gradients, transitions) recomputed
// 4×/sec even though only the digits and the progress arc need to move.

enum FocusRingSteps {
    static func visible(_ progress: Double) -> Double { (progress * 1_000).rounded() / 1_000 }
    static func jump(_ progress: Double) -> Int { Int((progress * 50).rounded()) }
}

/// Static ring layers (background track + count-up idle dashes). Depends only on
/// mode color, mode direction, and whether the session is running — none of
/// which change between ticks.
private struct TimerRingStaticLayer: View, Equatable {
    let modeColor: Color
    let currentMode: FocusMode
    let isRunning: Bool

    var body: some View {
        // Background track ring — always visible, mode-tinted
        Circle()
            .stroke(modeColor.opacity(0.18), lineWidth: 13)

        // Count-up idle treatment: dashed tick overlay to signal "will fill".
        if currentMode.direction == .countUp && !isRunning {
            Circle()
                .stroke(
                    modeColor.opacity(0.30),
                    style: StrokeStyle(lineWidth: 13, lineCap: .butt, dash: [4, 10])
                )
        }
    }
}

/// Progress arc. A tick moves it a fraction of a pixel, and each redraw repaints
/// the whole angular gradient, so it advances in steps of about one point and
/// animates only real jumps (phase change, ±5 min).
private struct TimerProgressArc: View {
    let ringProgress: Double?
    let gradient: AngularGradient

    init(progress: Double?, gradient: AngularGradient) {
        ringProgress = progress.map(FocusRingSteps.visible)
        self.gradient = gradient
    }

    var body: some View {
        if let ringProgress {
            // A closed stroke has no visible ends, so right before full
            // closure the round caps switch to butt: at 100% the two caps
            // otherwise land on the same point at the top and composite
            // into a darker seam dot (countdown rings begin full, so this
            // was the "sliver at session start"). The symmetric gradient
            // keeps the color continuous across the join.
            let isClosed = ringProgress >= 0.999
            Circle()
                .trim(from: 0, to: isClosed ? 1 : CGFloat(ringProgress))
                .stroke(
                    gradient,
                    style: StrokeStyle(
                        lineWidth: 13,
                        lineCap: isClosed ? .butt : .round
                    )
                )
                .rotationEffect(.degrees(-90))
                .conditionalAnimation(.linear(duration: 0.1), value: FocusRingSteps.jump(ringProgress))
        }
    }
}

/// Center content (icon, time digits, pomodoro counter) — the hottest
/// re-render path because displayTime changes every tick.
private struct TimerCenterContent: View {
    let store: StoreOf<FocusFeature>
    let reduceMotion: Bool
    let timerFontSize: CGFloat?

    /// The icon inherits the digit scale (Mac's proven 28/84 ≈ 0.33 ratio)
    /// so the composition stays proportional on every surface; the floor
    /// keeps iPhone (.largeTitle) and Mac's small-ring case unchanged. The
    /// cycle position is expressed ONCE — by the phase label under the ring
    /// ("Focus 2/4"); the numeric counter was visual duplication (#789).
    private var iconSize: CGFloat {
        max(28, (timerFontSize ?? 0) * 0.33)
    }

    var body: some View {
        VStack(spacing: 4) {
            // Mode icon — hierarchical SF Symbol above digits
            Image(systemName: store.modeIcon)
                .font(.system(size: iconSize))
                .symbolRenderingMode(.hierarchical)
                .foregroundStyle(.secondary)
                .id(store.isWaitingForNextPhase ? (store.pendingNextPhase ?? store.phase) : store.phase)
                .transition(reduceMotion ? .opacity : .asymmetric(
                    insertion: .scale(scale: 0.7).combined(with: .opacity),
                    removal: .scale(scale: 1.3).combined(with: .opacity)
                ))
                .accessibilityHidden(true)

            // Time display — dominant focal point. The numericText roll runs only
            // when the minute (or the whole string, on hold/±5/phase changes)
            // changes (#1038 S6); per-second swaps stay instant so the timer
            // never flickers.
            Text(store.displayTime)
                .font(NumericFont.timer(size: timerFontSize))
                .contentTransition(.numericText())
                .conditionalAnimation(MotionTokens.snappy, value: minuteKey)
                .minimumScaleFactor(0.5)
                .lineLimit(1)
        }
    }

    /// Everything but the seconds pair: "25:00" → "25", "1:05:00" → "1:05".
    /// Changing this value is what earns a numericText roll (#1038 S6).
    private var minuteKey: String {
        guard store.displayTime.count > 2 else { return store.displayTime }
        return String(store.displayTime.dropLast(3))
    }
}
