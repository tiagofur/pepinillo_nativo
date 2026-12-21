// OnboardingView.swift
// Pepinillo — Deep Work Companion for Apple
//
// First-launch onboarding (#1138): welcome, first task, default mode and
// daily reminder. Same four steps and copy as Android.

import SwiftUI

struct OnboardingView: View {
    /// Leaves onboarding with the user's choices and no reminder.
    let onFinish: (OnboardingResult) -> Void
    /// The user wants the daily reminder: the host asks for permission while
    /// this step stays on screen, then finishes onboarding (#1138).
    let onDailyReminderAccepted: (OnboardingResult) -> Void

    /// Persisted so a relaunch resumes where the user left off.
    @AppStorage("onboarding_current_page") private var storedStep: Int = 0
    @AppStorage("onboarding_first_task_title") private var firstTaskTitle: String = ""
    @State private var draftTitle = ""
    @State private var selectedMode: FocusMode = .pomodoro
    /// Waiting for the system permission alert.
    @State private var isRequestingReminder = false
    @FocusState private var isTaskFieldFocused: Bool
    @AccessibilityFocusState private var isHeadingFocused: Bool

    private var step: OnboardingStep { OnboardingStep(rawValue: storedStep) ?? .welcome }
    private var trimmedDraft: String { draftTitle.trimmingCharacters(in: .whitespacesAndNewlines) }

    var body: some View {
        VStack(spacing: 0) {
            topBar
            ScrollView {
                stepContent
                    .frame(maxWidth: .infinity)
                    .padding(.horizontal, 24)
                    .padding(.vertical, 24)
            }
            .scrollIndicators(.hidden)
            .scrollBounceBehavior(.basedOnSize)
            .scrollDismissesKeyboard(.interactively)
            .id(step)
            .conditionalTransition(.opacity)
            footer
        }
        .background { background.ignoresSafeArea() }
        .conditionalAnimation(MotionTokens.snappy, value: step)
        .onAppear { draftTitle = firstTaskTitle }
        .onChange(of: step) { _, newStep in
            // The text field takes the keyboard when it appears; other steps
            // start VoiceOver at their heading.
            isHeadingFocused = newStep != .firstTask
        }
        .onDisappear {
            storedStep = 0
            firstTaskTitle = ""
        }
    }

    // MARK: - Navigation

    private func advance() {
        HapticManager.selection()
        if let next = step.next { storedStep = next.rawValue }
    }

    private func createTask() {
        guard !trimmedDraft.isEmpty else { return }
        firstTaskTitle = trimmedDraft
        advance()
    }

    private func skipTask() {
        firstTaskTitle = ""
        draftTitle = ""
        advance()
    }

    /// «Skip» keeps a task that was already created, with the default mode.
    private func skipAll() {
        HapticManager.selection()
        onFinish(OnboardingResult(firstTaskTitle: firstTaskTitle))
    }

    private var result: OnboardingResult {
        OnboardingResult(mode: selectedMode, firstTaskTitle: firstTaskTitle)
    }

    // MARK: - Chrome

    private var topBar: some View {
        HStack {
            if let previous = step.previous {
                Button {
                    HapticManager.selection()
                    storedStep = previous.rawValue
                } label: {
                    Image(systemName: "chevron.backward")
                        .font(.headline)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel(String(localized: "Back"))
            }
            Spacer()
            if step != .reminder {
                Button(String(localized: "Skip"), action: skipAll)
                    .font(.subheadline.bold())
                    .frame(minWidth: 44, minHeight: 44)
                    .contentShape(Rectangle())
                    .accessibilityLabel(String(localized: "Skip onboarding"))
            }
        }
        .buttonStyle(.plain)
        .foregroundStyle(.primary)
        .disabled(isRequestingReminder)
        .frame(minHeight: 44)
        .padding(.horizontal, 16)
        .padding(.top, 8)
    }

    private var footer: some View {
        VStack(spacing: 8) {
            if step == .firstTask { taskField }
            primaryButton
            secondaryButton
            stepIndicator
        }
        .frame(maxWidth: 480)
        .frame(maxWidth: .infinity)
        .padding(.horizontal, 32)
        .padding(.top, 8)
        .padding(.bottom, 16)
    }

    private var primaryButton: some View {
        Button(action: primaryAction) {
            Text(primaryTitle)
                .font(.headline)
                .multilineTextAlignment(.center)
                .foregroundStyle(.white)
                .padding(.horizontal, 16)
                .frame(maxWidth: .infinity, minHeight: 56)
                .background(Capsule().fill(Self.actionColor))
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .disabled(isPrimaryDisabled)
        .opacity(isPrimaryDisabled ? 0.5 : 1)
    }

    private var isPrimaryDisabled: Bool {
        isRequestingReminder || (step == .firstTask && trimmedDraft.isEmpty)
    }

    private var primaryTitle: String {
        switch step {
        case .welcome, .mode: String(localized: "Continue")
        case .firstTask: String(localized: "Create task")
        case .reminder: String(localized: "Remind me daily at \(Self.defaultReminderTimeText)")
        }
    }

    private func primaryAction() {
        switch step {
        case .welcome, .mode:
            advance()
        case .firstTask:
            createTask()
        case .reminder:
            HapticManager.impact(.light)
            isRequestingReminder = true
            onDailyReminderAccepted(result)
        }
    }

    /// Always takes its space so the main button doesn't jump between steps.
    private var secondaryButton: some View {
        let isVisible = step == .firstTask || step == .reminder
        return Button {
            if step == .firstTask {
                skipTask()
            } else {
                HapticManager.selection()
                onFinish(result)
            }
        } label: {
            Text(String(localized: "Not now"))
                .font(.headline)
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .foregroundStyle(.primary)
        .accessibilityHint(step == .firstTask
            ? String(localized: "Continue without a first task")
            : String(localized: "Finish without a daily reminder"))
        .disabled(isRequestingReminder || !isVisible)
        .opacity(isVisible ? 1 : 0)
        .accessibilityHidden(!isVisible)
    }

    private var stepIndicator: some View {
        HStack(spacing: 8) {
            ForEach(OnboardingStep.allCases, id: \.self) { item in
                Circle()
                    .fill(Color.primary.opacity(item == step ? 0.8 : 0.25))
                    .frame(width: 8, height: 8)
            }
        }
        .frame(minHeight: 24)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(String(
            localized: "Step \(step.rawValue + 1) of \(OnboardingStep.allCases.count)"
        ))
    }

    /// Brand green, dark enough for white text (WCAG AA, 5:1).
    private static let actionColor = Color(red: 0.12, green: 0.49, blue: 0.27)

    private var background: some View {
        LinearGradient(
            colors: [ModeColors.stopwatch.opacity(0.35), ModeColors.stopwatch.opacity(0.06)],
            startPoint: .top,
            endPoint: .bottom
        )
    }

    // MARK: - Steps

    @ViewBuilder
    private var stepContent: some View {
        switch step {
        case .welcome: welcomeStep
        case .firstTask: firstTaskStep
        case .mode: modeStep
        case .reminder: reminderStep
        }
    }

    private func header(title: String, message: String) -> some View {
        VStack(spacing: 12) {
            Text(title)
                .font(.largeTitle.bold())
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityAddTraits(.isHeader)
                .accessibilityFocused($isHeadingFocused)
            Text(message)
                .font(.body)
                .foregroundStyle(.primary.opacity(0.8))
                .fixedSize(horizontal: false, vertical: true)
        }
        .multilineTextAlignment(.center)
        .readableContent(maxWidth: 672)
    }

    private var welcomeStep: some View {
        VStack(spacing: 40) {
            Image("LaunchLogo")
                .resizable()
                .scaledToFit()
                .frame(width: 160, height: 160)
                .accessibilityHidden(true)
            header(
                title: String(localized: "Plan it, focus, finish it"),
                message: String(localized: "Pepinillo is your focus garden: pick a task, give it some distraction-free time and watch your progress grow.")
            )
        }
        .padding(.top, 56)
    }

    private var firstTaskStep: some View {
        header(
            title: String(localized: "What do you want to finish today?"),
            message: String(localized: "Plant your first task. You'll find it in Plan, ready to start in Focus.")
        )
        .padding(.top, 24)
    }

    /// Lives next to the button, outside the scroll area, so the keyboard
    /// never hides it on small screens.
    private var taskField: some View {
        TextField(String(localized: "Call the bank"), text: $draftTitle)
            .textFieldStyle(.plain)
            .font(.title3)
            .focused($isTaskFieldFocused)
            .submitLabel(.done)
            .onSubmit(createTask)
            .padding(16)
            .pepinilloGlass()
            .padding(.bottom, 8)
            .accessibilityLabel(String(localized: "Your first task"))
            .onAppear { isTaskFieldFocused = true }
    }

    private var modeStep: some View {
        VStack(spacing: 24) {
            header(
                title: String(localized: "Your way to focus"),
                message: String(localized: "2 modes are free and 2 come with Pepinillo+. You can change this in Settings.")
            )
            LazyVGrid(columns: adaptiveCardColumns, spacing: 16) {
                ForEach(FocusMode.allCases) { mode in
                    DefaultModeCard(
                        mode: mode,
                        isSelected: selectedMode == mode,
                        // #1128: a new user is never Pro yet — Pro-only modes
                        // are shown but can't become the default.
                        isLocked: !mode.isFreeTier
                    ) {
                        withAnimation(MotionTokens.bouncy) { selectedMode = mode }
                    }
                }
            }
            .contentMaxWidth(900)
        }
    }

    private var reminderStep: some View {
        VStack(spacing: 40) {
            Image(systemName: "bell.badge.fill")
                .font(.system(size: 72))
                .foregroundStyle(Self.actionColor)
                .accessibilityHidden(true)
            header(
                title: String(localized: "Water your garden every day"),
                message: String(localized: "We'll remind you every day at \(Self.defaultReminderTimeText) to plan your day. You can change the time or turn it off in Settings.")
            )
        }
        .padding(.top, 80)
    }

    // MARK: - Reminder time

    /// Matches the persisted default (`UserPreferences.dailyReminderHour/Minute`).
    static let defaultReminderHour = 9
    static let defaultReminderMinute = 0

    static var defaultReminderTimeText: String {
        let components = DateComponents(hour: defaultReminderHour, minute: defaultReminderMinute)
        let date = Calendar.current.date(from: components) ?? .now
        return date.formatted(date: .omitted, time: .shortened)
    }
}
