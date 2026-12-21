// OnboardingView.swift
// Pepinillo — Deep Work Companion for Apple
//
// First-launch onboarding: explains the 4 focus modes, lets the user pick
// their default, and offers the daily reminder (#1119).
// 3 intro pages + mode picker + daily-reminder offer.

import SwiftUI
import ComposableArchitecture

// MARK: - Onboarding View

struct OnboardingView: View {
    let onComplete: (FocusMode) -> Void
    /// Called right before `onComplete` when the user accepts the daily
    /// reminder on the last page (#1119). The host enables it through the
    /// same path as Settings (permission request + scheduling).
    var onDailyReminderAccepted: () -> Void = {}

    @AppStorage("onboarding_current_page") private var currentPage: Int = 0
    @State private var selectedDefaultMode: FocusMode = .pomodoro

    private let pages: [OnboardingPage] = OnboardingPage.all

    /// Mode picker sits right after the intro pages; the reminder offer is last.
    private var modePickerIndex: Int { pages.count }
    private var reminderPageIndex: Int { pages.count + 1 }
    private var isReminderPage: Bool { currentPage >= reminderPageIndex }

    var body: some View {
        ZStack {
            // Full-bleed background that cross-fades between page accent colors
            pageBackground
                .ignoresSafeArea()

            // Page content
            TabView(selection: $currentPage) {
                ForEach(Array(pages.enumerated()), id: \.offset) { index, page in
                    OnboardingPageView(page: page)
                        .tag(index)
                }

                // Mode picker
                getStartedPage
                    .tag(modePickerIndex)

                // Final page: daily reminder offer (#1119)
                reminderPage
                    .tag(reminderPageIndex)
            }
            #if os(macOS)
            .tabViewStyle(.automatic)
            #else
            .tabViewStyle(.page(indexDisplayMode: .always))
            .indexViewStyle(.page(backgroundDisplayMode: .always))
            #endif

            // Skip button (top-right) — skips to final page
            VStack {
                HStack {
                    Spacer()
                    if currentPage < pages.count {
                        Button(String(localized: "Skip")) {
                            HapticManager.selection()
                            currentPage = pages.count
                        }
                        .font(.subheadline.bold())
                        .foregroundStyle(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 7)
                        .background(.black.opacity(0.22), in: Capsule())
                        .contentShape(Capsule())
                        .padding(.horizontal, 16)
                        .padding(.top, 56)
                        .accessibilityLabel(String(localized: "Skip onboarding"))
                        .accessibilityHint(String(localized: "Jump to mode selection"))
                    }
                }
                Spacer()
            }

            // Continue button (bottom)
            VStack(spacing: 8) {
                Spacer()
                continueButton
                    .frame(maxWidth: 480)
                    .frame(maxWidth: .infinity)
                    .padding(.horizontal, 32)
                if isReminderPage {
                    Button(String(localized: "Not now")) {
                        HapticManager.selection()
                        onComplete(selectedDefaultMode)
                    }
                    .font(.headline)
                    .foregroundStyle(.primary)
                    .frame(minHeight: 44)
                    .accessibilityHint(String(localized: "Finish without a daily reminder"))
                }
                Color.clear
                    .frame(height: 0)
                    .padding(.bottom, 52) // Extra padding for the page index indicators
            }
        }
        // #1041 S3: ONE curve for the whole page swap (TabView slide, background
        // tint and skip/continue moves) — RM degrades to instant swap.
        .conditionalAnimation(MotionTokens.snappy, value: currentPage)
        // #1041 S1: rewind the pager when the view leaves. The reset runs in a
        // transaction with animations disabled so the retained-and-fading
        // OnboardingView never slides back to page 0 during the crossfade
        // (round-1 review: the rewind was visible inside the fade).
        .onDisappear {
            var suppressed = Transaction()
            suppressed.disablesAnimations = true
            withTransaction(suppressed) { currentPage = 0 }
        }
    }

    // MARK: - Background Scene

    private var pageBackground: some View {
        let accentColor: Color
        if currentPage < pages.count {
            accentColor = pages[currentPage].accentColor
        } else {
            // Mode picker page — use stopwatch emerald token
            accentColor = ModeColors.stopwatch
        }

        return GeometryReader { geo in
            ZStack(alignment: .top) {
                // Base color fill
                accentColor
                    .opacity(0.08)

                // Top gradient hero area (~58% height)
                LinearGradient(
                    stops: [
                        .init(color: accentColor.opacity(0.72), location: 0),
                        .init(color: accentColor.opacity(0.30), location: 0.55),
                        .init(color: accentColor.opacity(0.0),  location: 0.75)
                    ],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: geo.size.height)

                // Soft radial glow behind the centerpiece
                RadialGradient(
                    colors: [accentColor.opacity(0.35), .clear],
                    center: .init(x: 0.5, y: 0.22),
                    startRadius: 0,
                    endRadius: geo.size.width * 0.65
                )
            }
        }
        // #1041 S3: same single curve as the page swap — tint follows the slide.
        .conditionalAnimation(MotionTokens.snappy, value: currentPage)
    }

    // MARK: - Continue Button

    private var continueButton: some View {
        Button {
            if !isReminderPage {
                HapticManager.selection()
                currentPage += 1
            } else {
                HapticManager.impact(.light)
                onDailyReminderAccepted()
                onComplete(selectedDefaultMode)
            }
        } label: {
            Text(isReminderPage
                 ? String(localized: "Remind me daily at \(Self.defaultReminderTimeText)")
                 : String(localized: "Continue"))
                .font(.headline)
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity)
                .frame(minHeight: 56)
                .background(
                    Capsule()
                        .fill(
                            (currentPage < pages.count
                             ? (currentPage < pages.count ? pages[currentPage].accentColor : Color.accentColor)
                             : ModeColors.stopwatch).gradient
                        )
                )
                .shadow(
                    color: (currentPage < pages.count ? pages[currentPage].accentColor : Color.accentColor).opacity(0.35),
                    radius: 12, y: 6
                )
        }
        .accessibilityLabel(isReminderPage
            ? String(localized: "Remind me daily at \(Self.defaultReminderTimeText)")
            : String(localized: "Continue to next page"))
    }

    // MARK: - Daily Reminder Page (#1119)

    /// Matches the persisted default (`UserPreferences.dailyReminderHour/Minute`).
    static let defaultReminderHour = 9
    static let defaultReminderMinute = 0

    static var defaultReminderTimeText: String {
        let components = DateComponents(hour: defaultReminderHour, minute: defaultReminderMinute)
        let date = Calendar.current.date(from: components) ?? .now
        return date.formatted(date: .omitted, time: .shortened)
    }

    private var reminderPage: some View {
        VStack(spacing: 24) {
            Spacer(minLength: 80)
            Text("🔔")
                .font(.system(size: 88))
                .accessibilityHidden(true)
            VStack(spacing: 12) {
                Text(String(localized: "Make it a daily habit"))
                    .font(.largeTitle.bold())
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityAddTraits(.isHeader)
                Text(String(localized: "Get a gentle reminder each day to plan your tasks and start a focus session. You can change the time or turn it off in Settings."))
                    .font(.body)
                    .multilineTextAlignment(.center)
                    .foregroundStyle(.primary.opacity(0.8))
                    .lineSpacing(4)
            }
            .padding(32)
            .pepinilloGlass(cornerRadius: GlassCornerRadius.hero)
            .readableContent(maxWidth: 672)
            .padding(.horizontal, 24)
            Spacer(minLength: 180)
        }
    }

    // MARK: - Get Started Page

    private var getStartedPage: some View {
        ScrollView {
            VStack(spacing: 24) {
                // Header: cucumber badge inline with title
                VStack(spacing: 8) {
                    HStack(spacing: 10) {
                        Text("🥒")
                            .font(.system(size: 36))
                            .accessibilityHidden(true)
                        Text(String(localized: "Ready to focus?"))
                            .font(.largeTitle.bold())
                    }

                    Text(String(localized: "Choose your default focus style. You can change this later in settings."))
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 32)
                }
                .padding(.top, 24)
                .readableContent(maxWidth: 672)

                // Mode selector cards — adaptive grid: 1 col iPhone, 2+ cols iPad
                LazyVGrid(columns: adaptiveCardColumns, spacing: 16) {
                    ForEach(FocusMode.allCases) { mode in
                        DefaultModeCard(
                            mode: mode,
                            isSelected: selectedDefaultMode == mode,
                            // #1128: a new user is never Pro yet — Pro-only modes
                            // are shown but can't become the default.
                            isLocked: !mode.isFreeTier
                        ) {
                            withAnimation(MotionTokens.bouncy) {
                                selectedDefaultMode = mode
                            }
                        }
                    }
                }
                .contentMaxWidth(900)
                .padding(.horizontal, 24)

                Text(String(localized: "Flowtime and Time Block come with Pepinillo+. You can unlock them later."))
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 32)
                    .readableContent(maxWidth: 672)

                Spacer(minLength: 120)
            }
        }
        .scrollIndicators(.hidden)
        .scrollContentBackground(.hidden)
    }
}

// MARK: - Onboarding Page Model

struct OnboardingPage {
    let emoji: String
    let title: String
    let subtitle: String
    let description: String
    let accentColor: Color

    static let all: [OnboardingPage] = [
        OnboardingPage(
            emoji: "🎯",
            title: String(localized: "Choose Your Focus"),
            subtitle: String(localized: "4 modes, 1 goal"),
            description: String(localized: "Whether it's Pomodoro, Flowtime, or Time Blocks, we have the perfect scientific method to keep you in the zone."),
            accentColor: ModeColors.flowtime
        ),
        OnboardingPage(
            emoji: "✅",
            title: String(localized: "Organize Your Day"),
            subtitle: String(localized: "Integrated Task Manager"),
            description: String(localized: "Don't just track time; track progress. Plan your deep work sessions directly from your task list."),
            accentColor: ModeColors.streak
        ),
        OnboardingPage(
            emoji: "📈",
            title: String(localized: "Analyze Your Growth"),
            subtitle: String(localized: "Dashboard & Insights"),
            description: String(localized: "Visualize your productivity streaks and deep work trends. Knowledge is power to improve your focus."),
            accentColor: ModeColors.stopwatch
        )
    ]
}

// MARK: - Onboarding Page View

struct OnboardingPageView: View {
    let page: OnboardingPage
    /// #1041 S2: ONE entrance for the whole page (emoji+title+subtitle+desc)
    /// with the shared hero token — no stagger, no floating loop. Reduce
    /// Motion shows the page directly.
    @State private var appeared = false
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(spacing: 0) {
            // Hero area (~top 55%): large emoji with depth layering
            GeometryReader { geo in
                ZStack {
                    // Soft outer glow ring
                    Circle()
                        .fill(page.accentColor.opacity(0.18))
                        .frame(width: 220, height: 220)
                        .blur(radius: 30)

                    // Mid glow ring
                    Circle()
                        .fill(page.accentColor.opacity(0.22))
                        .frame(width: 160, height: 160)
                        .blur(radius: 12)

                    // Inner crisp circle
                    Circle()
                        .fill(page.accentColor.opacity(0.15))
                        .frame(width: 130, height: 130)

                    // Emoji — large, expressive
                    Text(page.emoji)
                        .font(.system(size: 88))
                        .shadow(color: page.accentColor.opacity(0.4), radius: 16, y: 8)
                        .shadow(color: .black.opacity(0.12), radius: 4, y: 2)
                }
                .frame(maxWidth: .infinity)
                .frame(height: geo.size.height)
            }
            .frame(height: 240)
            .scaleEffect(appeared ? 1 : 0.6)
            .opacity(appeared ? 1 : 0)
            .accessibilityHidden(true)
            .padding(.top, 80)
            .padding(.bottom, 32)

            // Content card — glass bottom card
            VStack(spacing: 24) {
                VStack(spacing: 8) {
                    Text(page.title)
                        .font(.largeTitle.bold())
                        .foregroundStyle(.primary)
                        .multilineTextAlignment(.center)
                        .lineLimit(2)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityAddTraits(.isHeader)

                    Text(page.subtitle)
                        .font(.title3.weight(.medium))
                        .foregroundStyle(page.accentColor)
                        .multilineTextAlignment(.center)
                }

                Text(page.description)
                    .font(.body)
                    .multilineTextAlignment(.center)
                    .foregroundStyle(.primary.opacity(0.8))
                    .lineSpacing(4)
                    .opacity(appeared ? 1 : 0)
            }
            .padding(32)
            .pepinilloGlass(cornerRadius: GlassCornerRadius.hero)
            .readableContent(maxWidth: 672)
            .padding(.horizontal, 24)
            .offset(y: appeared ? 0 : 24)

            Spacer()
        }
        .onAppear {
            guard !reduceMotion else {
                appeared = true
                return
            }
            withAnimation(MotionTokens.heroEntrance) {
                appeared = true
            }
        }
    }
}

// MARK: - Default Mode Card

struct DefaultModeCard: View {
    let mode: FocusMode
    let isSelected: Bool
    /// Pro-only for this user: visible, but not selectable (#1128).
    var isLocked: Bool = false
    let onTap: () -> Void
    @Environment(\.appTheme) private var theme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 16) {
                ZStack {
                    Circle()
                        .fill(isSelected ? modeColor : modeColor.opacity(0.15))
                        .frame(width: 48, height: 48)
                    Text(mode.icon)
                        .font(.title)
                }

                VStack(alignment: .leading, spacing: 4) {
                    Text(mode.displayName)
                        .font(.subheadline.bold())
                        .foregroundStyle(.primary)
                    HStack(spacing: 6) {
                        Text(modeTagline)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                        if modeIsProOnly {
                            ProPillBadge(color: modeColor)
                        }
                    }
                }

                Spacer()

                // Selection indicator: filled accent circle with checkmark when selected;
                // accent-tinted border when unselected (satisfies WCAG 1.4.11 non-text contrast).
                // Locked (Pro-only) modes show a lock instead (#1128).
                if isLocked {
                    Image(systemName: "lock.fill")
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .frame(width: 28, height: 28)
                        .accessibilityHidden(true)
                } else {
                ZStack {
                    Circle()
                        .strokeBorder(modeColor.opacity(isSelected ? 0 : 0.7), lineWidth: isSelected ? 0 : 2)
                        .background(Circle().fill(isSelected ? modeColor : Color.clear))
                        .frame(width: 28, height: 28)
                    if isSelected {
                        Image(systemName: "checkmark")
                            .font(.caption.bold())
                            .foregroundStyle(.white)
                    }
                }
                }
            }
            .opacity(isLocked ? 0.6 : 1)
            .padding(.horizontal, 16)
            .padding(.vertical, 16)
            .pepinilloGlass()
            .overlay(
                RoundedRectangle(cornerRadius: 20)
                    .stroke(isSelected ? modeColor : Color.clear, lineWidth: 2)
            )
            .clipShape(RoundedRectangle(cornerRadius: 20))
            .accessibilityAddTraits(.isButton)
            .accessibilityAddTraits(isSelected ? [.isSelected] : [])
            .accessibilityLabel(
                isLocked
                    ? "\(mode.displayName), \(modeTagline)" + String(localized: ", requires Pro")
                    : "\(mode.displayName), \(modeTagline)"
            )
        }
        .buttonStyle(.plain)
        .disabled(isLocked)
        .animation(reduceMotion ? nil : MotionTokens.bouncy, value: isSelected)
    }

    private var modeColor: Color {
        theme.color(for: mode)
    }

    private var modeIsProOnly: Bool {
        !mode.isFreeTier
    }

    private var modeTagline: String {
        switch mode {
        case .pomodoro:  return String(localized: "Classic 25/5 cycles")
        case .flowtime:  return String(localized: "Follow your natural flow")
        case .timeBlock: return String(localized: "Commit to a fixed block")
        case .stopwatch: return String(localized: "Zero pressure tracking")
        }
    }
}

// MARK: - PRO Pill Badge

struct ProPillBadge: View {
    var color: Color = .accentColor

    var body: some View {
        Text("PRO")
            .font(.caption2.weight(.bold))
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(color.opacity(0.15), in: Capsule())
            .foregroundStyle(color)
    }
}
