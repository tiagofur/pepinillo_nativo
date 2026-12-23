// AccountView.swift
// Pepinillo — Deep Work Companion for Apple
//
// Fourth tab ("...") — Account & Admin Hub.
// Centralized access to Profile, Settings, Subscription,
// Export, Help, and About. All options push as full-screen
// destinations in the NavigationStack.

import SwiftUI
import AuthenticationServices
import ComposableArchitecture

struct AccountView: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Bindable var store: StoreOf<AppFeature>
    @Environment(\.appTheme) private var theme
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.colorScheme) private var currentColorScheme
    @Namespace private var buttonNamespace
    @State private var currentAppleNonce = ""
    @State private var showDeleteConfirmation = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 20) {
                    userSection
                    subscriptionSection
                    configurationSection
                    supportSection
                    accountSection
                }
                .contentMaxWidth(900)
                .padding(.vertical, 20)
            }
            .navigationTitle(String(localized: "More"))
            .scrollContentBackground(.hidden)
            .background(Color.pepinilloSystemGroupedBackground)
            .confirmationDialog(
                String(localized: "Delete Account?"),
                isPresented: $showDeleteConfirmation,
                titleVisibility: .visible
            ) {
                Button(String(localized: "Delete Forever"), role: .destructive) {
                    store.send(.deleteAccountTapped)
                }
                Button(String(localized: "Cancel"), role: .cancel) {}
            } message: {
                Text(String(localized: "This action is permanent and will delete all your tasks, sessions, and settings from our servers. This cannot be undone."))
            }
            .alert(
                String(localized: "Could Not Delete Account"),
                isPresented: Binding(
                    get: { store.deleteAccountError != nil },
                    set: { if !$0 { store.send(.dismissDeleteAccountError) } }
                )
            ) {
                Button(String(localized: "OK")) { store.send(.dismissDeleteAccountError) }
            } message: {
                Text(store.deleteAccountError ?? "")
            }
            .alert(
                String(localized: "Sign In Failed"),
                isPresented: Binding(
                    get: { store.signInWithAppleError != nil },
                    set: { if !$0 { store.send(.dismissSignInWithAppleError) } }
                )
            ) {
                Button(String(localized: "OK")) { store.send(.dismissSignInWithAppleError) }
            } message: {
                Text(store.signInWithAppleError ?? "")
            }
        }
    }

    // MARK: - User Section

    @ViewBuilder
    private var userSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            // #1040 S6: login ⇄ guest header crossfades instead of popping.
            Group {
                if store.isSignedIn {
                    Button {
                        store.send(.showProfile)
                    } label: {
                        signedInLabel
                            .padding(18)
                    }
                    .buttonStyle(.plain)
                } else {
                    guestHeader
                }
            }
            .conditionalTransition(.opacity)
            .conditionalAnimation(MotionTokens.snappy, value: store.isSignedIn)
            // #1040 S6: plan/badge flips animate too (reviewer P2).
            .conditionalAnimation(MotionTokens.snappy, value: store.subscriptionState.isPro)
        }
        .pepinilloGlass()
        .padding(.horizontal, 20)
    }

    private var signedInLabel: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 14) {
                avatarView
                    .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: 4) {
                    HStack(spacing: 8) {
                        Text(signedInDisplayName)
                            .font(.headline)
                            .foregroundStyle(.primary)
                            .lineLimit(1)

                        if store.subscriptionState.isPro {
                            proBadge
                        }
                    }

                    if let email = signedInEmail {
                        Text(email)
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }

                    Text(String(localized: "Profile, subscription, and sync settings"))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }

                Spacer()

                Image(systemName: "chevron.right.circle.fill")
                    .font(.title3)
                    .foregroundStyle(.tertiary)
                    .accessibilityHidden(true)
            }

            HStack(spacing: 8) {
                statusChip(
                    systemImage: store.subscriptionState.isPro ? "crown.fill" : "person.crop.circle.badge.checkmark",
                    title: subscriptionLabel,
                    tint: store.subscriptionState.isPro ? .yellow : theme.pomodoroColor
                )
                .accessibilityLabel("\(subscriptionLabel) subscription")

                if store.analytics.currentStreakDays > 0 {
                    statusChip(
                        systemImage: "flame.fill",
                        title: String(localized: "\(store.analytics.currentStreakDays) day streak"),
                        tint: theme.streakColor
                    )
                    .accessibilityLabel("\(store.analytics.currentStreakDays) day streak")
                }
            }
            .accessibilityHidden(true)
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(signedInAccessibilityLabel)
        .accessibilityHint(String(localized: "a11y.account.profilecard.hint", defaultValue: "Opens your profile"))
        .accessibilityAddTraits(.isButton)
    }

    private var signedInAccessibilityLabel: String {
        var parts: [String] = [signedInDisplayName]
        if let email = signedInEmail { parts.append(email) }
        parts.append(subscriptionLabel)
        if store.analytics.currentStreakDays > 0 {
            parts.append(String(localized: "\(store.analytics.currentStreakDays) day streak"))
        }
        return parts.joined(separator: ", ")
    }

    private var guestHeader: some View {
        VStack(alignment: .leading, spacing: 20) {
            HStack(spacing: 14) {
                Circle()
                    .fill(theme.pomodoroColor.opacity(0.14))
                    .frame(width: 56, height: 56)
                    .overlay {
                        Image(systemName: "person.crop.circle.badge.plus")
                            .font(.title3)
                            .foregroundStyle(theme.pomodoroColor)
                    }
                    .accessibilityHidden(true)

                VStack(alignment: .leading, spacing: 4) {
                    Text(greeting)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)

                    Text(String(localized: "Set up your profile"))
                        .font(.headline)
                        .foregroundStyle(.primary)

                    Text(String(localized: "Sign in to back up your data and see it on all your devices."))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(String(localized: "a11y.account.guest.label", defaultValue: "Not signed in. Set up your profile to save data across devices."))

            AdaptiveLayout(isHStack: horizontalSizeClass == UserInterfaceSizeClass.regular, spacing: 12) {
                appleSignInButton
                emailSignInButton
            }

            // RC license bridge (#953): native buyers inherit their purchase
            // on the web via the claim code — visible for guests because the
            // buyer operates offline-first without an account.
            Button {
                store.send(.showRcLinkTapped)
            } label: {
                HStack(spacing: 8) {
                    Image(systemName: "link.icloud")
                    Text(String(localized: "account.rclink.row.title", defaultValue: "Use my purchase on the Web"))
                }
                .font(.subheadline)
                .foregroundStyle(.secondary)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
        }
        .padding([.top, .horizontal], 18)
        .padding(.bottom, 8)
    }

    private var appleSignInButton: some View {
        ZStack {
            // Liquid Glass Background & Label (Visual Only)
            HStack(spacing: 8) {
                Image(systemName: "apple.logo")
                    .font(.subheadline.weight(.semibold))
                Text(String(localized: "Continue with Apple"))
                    .font(.subheadline.weight(.semibold))
            }
            .foregroundStyle(.primary)
            .frame(maxWidth: .infinity)
            .frame(minHeight: 50)
            .adaptiveGlassCapsule(id: "apple-auth-account", namespace: buttonNamespace)
            .overlay {
                Capsule()
                    .stroke(.secondary.opacity(currentColorScheme == .dark ? 0.25 : 0.15), lineWidth: 1)
            }
            .allowsHitTesting(false)

            // Invisible System Button (Interaction Layer)
            SignInWithAppleButton(.continue) { request in
                let nonce = AppleAuthHelper.generateNonce()
                currentAppleNonce = nonce
                request.nonce = AppleAuthHelper.sha256Hex(nonce)
                request.requestedScopes = [.fullName, .email]
            } onCompletion: { result in
                switch result {
                case .success(let auth):
                    guard let credential = auth.credential as? ASAuthorizationAppleIDCredential else {
                        store.send(.signInWithAppleFailed(wasUserCancelled: false))
                        return
                    }
                    guard !currentAppleNonce.isEmpty else {
                        store.send(.signInWithAppleFailed(wasUserCancelled: false))
                        return
                    }

                    let identityToken = credential.identityToken
                        .flatMap { String(data: $0, encoding: .utf8) }
                    let authorizationCode = credential.authorizationCode
                        .flatMap { String(data: $0, encoding: .utf8) }

                    store.send(.signInWithAppleSucceeded(
                        AppleUserInfo(
                            userID: credential.user,
                            displayName: credential.fullName?.formatted(),
                            email: credential.email,
                            identityToken: identityToken,
                            nonce: currentAppleNonce,
                            authorizationCode: authorizationCode
                        )
                    ))
                    currentAppleNonce = ""

                case .failure(let error):
                    currentAppleNonce = ""
                    let cancelled = (error as? ASAuthorizationError)?.code == .canceled
                    store.send(.signInWithAppleFailed(wasUserCancelled: cancelled))
                }
            }
            .signInWithAppleButtonStyle(currentColorScheme == .dark ? .black : .white)
            // Its own label showed faintly behind ours.
            .blur(radius: 16)
            .clipShape(Capsule())
            .opacity(0.015)
            .frame(maxWidth: .infinity)
            .frame(minHeight: 50)
        }
        .contentShape(Capsule())
    }

    private var emailSignInButton: some View {
        Button {
            store.send(.showAuth)
        } label: {
            HStack(spacing: 8) {
                Image(systemName: "envelope.fill")
                Text(String(localized: "Use Email or Create Account"))
            }
            .font(.subheadline.weight(.bold))
            .foregroundStyle(.primary)
            .frame(maxWidth: .infinity)
            .frame(minHeight: 50)
            .adaptiveGlassCapsule(id: "email-login", namespace: buttonNamespace)
            .overlay {
                Capsule()
                    .stroke(.secondary.opacity(currentColorScheme == .dark ? 0.25 : 0.15), lineWidth: 1)
            }
        }
        .buttonStyle(.pressable)
        .contentShape(Capsule())
    }

    private struct AdaptiveLayout<Content: View>: View {
        let isHStack: Bool
        let spacing: CGFloat
        let content: () -> Content

        init(isHStack: Bool, spacing: CGFloat, @ViewBuilder content: @escaping () -> Content) {
            self.isHStack = isHStack
            self.spacing = spacing
            self.content = content
        }

        var body: some View {
            if isHStack {
                HStack(spacing: spacing) {
                    content()
                }
            } else {
                VStack(spacing: spacing) {
                    content()
                }
            }
        }
    }

    // MARK: - Subscription

    @ViewBuilder
    private var subscriptionSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            NavigationLink {
                PaywallContent(
                    store: store.scope(state: \.paywall, action: \.paywall)
                )
            } label: {
                HStack {
                    Label {
                        // Large text: the plan goes under the title, not beside it.
                        let layout = dynamicTypeSize.isAccessibilitySize
                            ? AnyLayout(VStackLayout(alignment: .leading))
                            : AnyLayout(HStackLayout())
                        layout {
                            Text(String(localized: "Subscription"))
                            if !dynamicTypeSize.isAccessibilitySize { Spacer() }
                            Text(subscriptionLabel)
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                    } icon: {
                        Image(systemName: store.subscriptionState.isPro ? "crown.fill" : "crown")
                            .foregroundStyle(store.subscriptionState.isPro ? .yellow : .secondary)
                    }

                    if dynamicTypeSize.isAccessibilitySize { Spacer() }

                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                .accountRowPadding()
            }
            .buttonStyle(.plain)
            .accessibilityHint(String(localized: "a11y.account.nav.subscription.hint", defaultValue: "Opens subscription plan options"))
        }
        .pepinilloGlass()
        .padding(.horizontal, 20)
    }

    // MARK: - Configuration

    @ViewBuilder
    private var configurationSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            NavigationLink {
                SettingsView(store: store.scope(state: \.settings, action: \.settings))
            } label: {
                HStack {
                    Label(String(localized: "Settings"), systemImage: "gearshape")
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                .accountRowPadding()
            }
            .buttonStyle(.plain)
            .accessibilityHint(String(localized: "a11y.account.nav.settings.hint", defaultValue: "Opens app settings"))

            #if os(iOS)
            Divider()
                .padding(.leading, 52)

            NavigationLink {
                ExportView(isPro: store.subscriptionState.isPro)
            } label: {
                HStack {
                    Label(String(localized: "Export Data"), systemImage: "square.and.arrow.up")
                    Spacer()
                    if !store.subscriptionState.isPro {
                        proBadge
                    }
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                .accountRowPadding()
            }
            .buttonStyle(.plain)
            .accessibilityHint(String(localized: "a11y.account.nav.export.hint", defaultValue: "Opens data export options"))
            #endif
        }
        .pepinilloGlass()
        .padding(.horizontal, 20)
    }

    // MARK: - Support

    @ViewBuilder
    private var supportSection: some View {
        VStack(alignment: .leading, spacing: 0) {
            NavigationLink {
                HelpSupportView()
            } label: {
                HStack {
                    Label(String(localized: "Help & Support"), systemImage: "questionmark.circle")
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                .accountRowPadding()
            }
            .buttonStyle(.plain)
            .accessibilityHint(String(localized: "a11y.account.nav.help.hint", defaultValue: "Opens help and support resources"))

            Divider()
                .padding(.leading, 52)

            NavigationLink {
                AboutView(store: Store(
                    initialState: AboutFeature.State(
                        isProUser: store.subscriptionState.isPro,
                        planName: store.subscriptionState.tierName
                    )
                ) { AboutFeature() })
            } label: {
                HStack {
                    Label(String(localized: "About Pepinillo"), systemImage: "info.circle")
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                .accountRowPadding()
            }
            .buttonStyle(.plain)
            .accessibilityHint(String(localized: "a11y.account.nav.about.hint", defaultValue: "Opens information about this app"))
        }
        .pepinilloGlass()
        .padding(.horizontal, 20)
    }

    // MARK: - Account

    @ViewBuilder
    private var accountSection: some View {
        if store.isSignedIn {
            VStack(alignment: .leading, spacing: 0) {
                Button(role: .destructive) {
                    store.send(.signOutTapped)
                } label: {
                    Label(String(localized: "Sign Out"), systemImage: "rectangle.portrait.and.arrow.right")
                        .foregroundStyle(.red)
                        .padding(.vertical, 14)
                        .padding(.horizontal, 16)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(String(localized: "a11y.account.signout.label", defaultValue: "Sign out"))
                .accessibilityHint(String(localized: "a11y.account.signout.hint", defaultValue: "Ends your session on this device"))

                Divider()
                    .padding(.leading, 52)

                Button(role: .destructive) {
                    showDeleteConfirmation = true
                } label: {
                    Label(String(localized: "Delete Account"), systemImage: "person.badge.minus")
                        .foregroundStyle(.red)
                        .padding(.vertical, 14)
                        .padding(.horizontal, 16)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .buttonStyle(.plain)
            }
            .pepinilloGlass()
            .padding(.horizontal, 20)
        } else {
            EmptyView()
        }
    }

    // MARK: - Helpers

    @ViewBuilder
    private var avatarView: some View {
        if let imageReference = store.profileSummaryUser?.imageUrl, !imageReference.isEmpty {
            ProfileAvatarImageView(imageReference: imageReference) {
                Circle()
                    .fill(Color.accentColor.opacity(0.15))
                    .overlay {
                        ProgressView()
                            .controlSize(.small)
                    }
            }
            .frame(width: 56, height: 56)
            .clipShape(Circle())
        } else {
            let initials = initialsFrom(store.profileSummaryUser?.name ?? store.profileSummaryUser?.email)
            Circle()
                .fill(Color.accentColor.opacity(0.15))
                .frame(width: 56, height: 56)
                .overlay {
                    Text(initials)
                        .font(.system(size: 18, weight: .semibold, design: .rounded))
                        .foregroundStyle(Color.accentColor)
                }
        }
    }

    private var proBadge: some View {
        Text("PRO")
            .font(.caption2.weight(.bold))
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(Color.accentColor.opacity(0.15), in: Capsule())
            .foregroundStyle(Color.accentColor)
    }

    private func initialsFrom(_ name: String?) -> String {
        guard let name, !name.isEmpty else { return "?" }
        let parts = name.split(separator: " ").prefix(2)
        return parts.compactMap { $0.first.map(String.init) }.joined().uppercased()
    }

    private var signedInDisplayName: String {
        let resolvedName = store.profileSummaryUser?.name.trimmingCharacters(in: .whitespacesAndNewlines)
        if let resolvedName, !resolvedName.isEmpty {
            return resolvedName
        }
        return store.profileSummaryUser?.email.components(separatedBy: "@").first
            ?? String(localized: "User")
    }

    private var signedInEmail: String? {
        guard let email = store.profileSummaryUser?.email.trimmingCharacters(in: .whitespacesAndNewlines), !email.isEmpty else {
            return nil
        }
        return email
    }

    private func statusChip(systemImage: String, title: String, tint: Color) -> some View {
        HStack(spacing: 6) {
            Image(systemName: systemImage)
                .font(.caption.weight(.semibold))
            Text(title)
                .font(.caption.weight(.semibold))
                .lineLimit(1)
        }
        .foregroundStyle(tint)
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(tint.opacity(0.12), in: Capsule())
    }

    private var greeting: String {
        let hour = Calendar.current.component(.hour, from: .now)
        switch hour {
        case 5..<12: return String(localized: "Good morning,")
        case 12..<18: return String(localized: "Good afternoon,")
        default: return String(localized: "Good evening,")
        }
    }

    private var subscriptionLabel: String {
        return store.subscriptionState.tierName
    }
}

/// Icons differ in width, so a fixed slot keeps every row's title on one line.
private struct AccountRowLabelStyle: LabelStyle {
    @ScaledMetric(relativeTo: .body) private var iconWidth: CGFloat = 26

    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 10) {
            configuration.icon.frame(width: iconWidth)
            configuration.title
        }
    }
}

private extension View {
    func accountRowPadding() -> some View {
        self
            .labelStyle(AccountRowLabelStyle())
            .padding(.vertical, 14)
            .padding(.horizontal, 16)
            .contentShape(Rectangle())
    }
}

// MARK: - PaywallContent
// PaywallView inner content WITHOUT its own NavigationStack.
// Used when pushing from AccountView's existing NavigationStack.

private struct PaywallContent: View {
    @Bindable var store: StoreOf<PaywallFeature>
    @Namespace private var glassNS

    var body: some View {
        PaywallContentBody(store: store, glassNamespace: glassNS)
        .scrollContentBackground(.hidden)
        .withAmbientBackground()
        .navigationTitle(String(localized: "Choose Your Plan"))
        .navigationBarTitleDisplayMode(.inline)
        .overlay {
            if store.isLoading {
                ProgressView()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .background(.ultraThinMaterial)
                    .accessibilityLabel(String(localized: "Loading purchase options"))
            }
        }
        .alert(
            store.subscriptionState.isPro
                ? String(localized: "Welcome to Pepinillo+!")
                : String(localized: "Purchase Status"),
            isPresented: Binding(
                get: { store.purchaseResult != nil },
                set: { if !$0 { store.send(.alertDismissed) } }
            )
        ) {
            Button(String(localized: "OK")) { store.send(.alertDismissed) }
            if store.purchaseResult?.isSuccess == true {
                Button(String(localized: "Start Focusing")) { store.send(.closeTapped) }
                    .keyboardShortcut(.defaultAction)
            }
        } message: {
            Text(store.purchaseResult?.message ?? "")
        }
        .task { store.send(.appeared) }
    }
}
