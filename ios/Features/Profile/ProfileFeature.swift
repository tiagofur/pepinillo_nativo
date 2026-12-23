// ProfileFeature.swift
// Pepinillo — Deep Work Companion for Apple
//
// TCA Reducer for the user profile screen.
// Loads cached user, local stats, refreshes from network, and handles sign-out.

import Foundation
import ComposableArchitecture

// MARK: - ProfileFeature

@Reducer
struct ProfileFeature {

    // MARK: - State

    @ObservableState
    struct State: Equatable {
        var user: CachedUserDTO? = nil
        var isLoading = false
        var errorMessage: String? = nil
        @Presents var editProfile: EditProfileFeature.State?

        // Local stats
        var totalFocusMinutes: Int = 0
        var totalSessions: Int = 0
        var bestStreak: Int = 0

        init(user: CachedUserDTO? = nil) {
            self.user = user
        }
    }

    // MARK: - Action

    enum Action: Equatable {
        case onAppear
        case cachedUserLoaded(CachedUserDTO?)
        case statsLoaded(totalMinutes: Int, totalSessions: Int, bestStreak: Int)
        case profileRefreshed(Result<APIUser, APIClientError>)
        case editProfileTapped
        case editProfile(PresentationAction<EditProfileFeature.Action>)
        case signOutTapped

        case delegate(Delegate)
        enum Delegate: Equatable {
            case signedOut
            case profileUpdated(CachedUserDTO)
        }
    }

    // MARK: - Dependencies

    @Dependency(\.apiClient) var apiClient
    @Dependency(\.keychainClient) var keychain
    @Dependency(\.persistenceClient) var persistence

    // MARK: - Reducer

    var body: some ReducerOf<Self> {
        Reduce { state, action in
            switch action {

            case .onAppear:
                return .merge(
                    // Load cached user (instant)
                    .run { send in
                        let user = try? await persistence.fetchCachedUser()
                        await send(.cachedUserLoaded(user))
                    },
                    // Load local stats from daily stats (streak, focus, sessions)
                    .run { send in
                        let streak = try? await persistence.streakSummary(isPro: AppGroupDefaults.isProUser)
                        let bestStreak = streak?.best ?? 0

                        // Aggregate daily stats for the last 365 days
                        let calendar = Calendar.current
                        let today = calendar.startOfDay(for: .now)
                        var totalMinutes = 0
                        var totalSessions = 0

                        for dayOffset in 0..<365 {
                            guard let date = calendar.date(byAdding: .day, value: -dayOffset, to: today) else { continue }
                            if let stats = try? await persistence.fetchDailyStats(date) {
                                totalMinutes += stats.totalFocusMinutes
                                totalSessions += stats.sessionsCompleted
                            }
                        }

                        await send(.statsLoaded(
                            totalMinutes: totalMinutes,
                            totalSessions: totalSessions,
                            bestStreak: bestStreak
                        ))
                    },
                    // Best-effort refresh from network
                    .run { send in
                        do {
                            let user = try await apiClient.getMe()
                            await send(.profileRefreshed(.success(user)))
                        } catch let error as APIClientError {
                            await send(.profileRefreshed(.failure(error)))
                        } catch {
                            // Network error — silently use cached data
                        }
                    }
                )

            case .cachedUserLoaded(let user):
                if let user {
                    state.user = user
                }
                return .none

            case .statsLoaded(let totalMinutes, let totalSessions, let bestStreak):
                state.totalFocusMinutes = totalMinutes
                state.totalSessions = totalSessions
                state.bestStreak = bestStreak
                return .none

            case .profileRefreshed(.success(let apiUser)):
                // Merge with local cache so empty / "Apple User" server fields do not
                // clobber a better local name/email (SIWA + partial backend profiles).
                // Mirrors AppFeature getMe resolution.
                let localUser = state.user
                let localName = localUser?.name.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let serverName = apiUser.name.trimmingCharacters(in: .whitespacesAndNewlines)

                let resolvedName: String
                if !serverName.isEmpty && serverName != "Apple User" {
                    resolvedName = serverName
                } else if !localName.isEmpty && localName != "Apple User" {
                    resolvedName = localName
                } else if let prefix = apiUser.email.components(separatedBy: "@").first, !prefix.isEmpty {
                    resolvedName = String(prefix)
                } else if let localEmail = localUser?.email,
                          let prefix = localEmail.components(separatedBy: "@").first,
                          !prefix.isEmpty {
                    resolvedName = String(prefix)
                } else {
                    resolvedName = "Apple User"
                }

                let serverEmail = apiUser.email.trimmingCharacters(in: .whitespacesAndNewlines)
                let localEmail = localUser?.email.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                let resolvedEmail = !serverEmail.isEmpty ? serverEmail : localEmail

                let dto = CachedUserDTO(
                    id: apiUser.id,
                    email: resolvedEmail,
                    name: resolvedName,
                    imageUrl: apiUser.imageUrl,
                    subscriptionTier: apiUser.subscriptionTier,
                    subscriptionExpiresAt: apiUser.subscriptionExpiresAt,
                    emailVerified: apiUser.emailVerified,
                    appleId: apiUser.appleId,
                    createdAt: apiUser.createdAt,
                    updatedAt: apiUser.updatedAt,
                    metricsOptIn: apiUser.metricsOptIn
                )
                state.user = dto
                return .run { _ in
                    try? await persistence.saveCachedUser(dto)
                }

            case .profileRefreshed(.failure):
                // Network errors and expired sessions: silently use cached data.
                // Global token expiry is handled by AppFeature via tokenRefreshFailed.
                return .none

            case .editProfileTapped:
                let user = state.user
                var editState = EditProfileFeature.State()
                editState.originalUser = user
                editState.name = user?.name ?? ""
                editState.email = user?.email ?? ""
                editState.imageUrl = user?.imageUrl
                state.editProfile = editState
                return .none

            case .editProfile(.presented(.delegate(.profileUpdated(let user)))):
                state.user = user
                // Do NOT set editProfile = nil here — the ifLet child reducer must run
                // first. Dismissal is handled by the child via @Dependency(\.dismiss).
                return .send(.delegate(.profileUpdated(user)))

            case .editProfile(.presented(.delegate(.dismissed))):
                // Do NOT set editProfile = nil here — same reason as above.
                return .none

            case .editProfile:
                return .none

            case .signOutTapped:
                // Defer all token/keychain/RevenueCat cleanup to AppFeature via the
                // `.signedOut` delegate. This reducer previously duplicated the keychain
                // and cachedUser deletion, which drifted out of sync with the other
                // sign-out paths — now there is a single shared cleanup path.
                state.isLoading = false
                state.user = nil
                return .send(.delegate(.signedOut))

            case .delegate:
                return .none
            }
        }
        .ifLet(\.$editProfile, action: \.editProfile) {
            EditProfileFeature()
        }
    }
}
