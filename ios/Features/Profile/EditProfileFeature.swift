// EditProfileFeature.swift
// Pepinillo — Deep Work Companion for Apple
//
// TCA Reducer for editing user profile.
// Handles name, email and removing the profile photo.

import Foundation
import ComposableArchitecture

// MARK: - EditProfileFeature

@Reducer
struct EditProfileFeature {

    // MARK: - State

    @ObservableState
    struct State: Equatable {
        var name: String = ""
        var email: String = ""
        var imageUrl: String? = nil
        var isLoading = false
        /// Nil until checked. A signed-in email only changes through the
        /// server's verification flow, so it is read-only here (#618).
        var isSignedIn: Bool? = nil
        var errorMessage: String? = nil
        var originalUser: CachedUserDTO? = nil
    }

    // MARK: - Action

    enum Action: BindableAction, Equatable {
        case binding(BindingAction<State>)
        case task
        case signedInChecked(Bool)
        case removePhoto
        case saveTapped
        case cancelTapped

        case saveResponse(Result<APIUser, APIClientError>)

        case delegate(Delegate)
        enum Delegate: Equatable {
            case profileUpdated(CachedUserDTO)
            case dismissed
        }
    }

    // MARK: - Dependencies

    @Dependency(\.apiClient) var apiClient
    @Dependency(\.keychainClient) var keychain
    @Dependency(\.persistenceClient) var persistence
    @Dependency(\.dismiss) var dismiss

    // MARK: - Reducer

    var body: some ReducerOf<Self> {
        BindingReducer()
        Reduce { state, action in
            switch action {
            case .binding(\.name):
                state.errorMessage = nil
                return .none

            case .binding(\.email):
                state.errorMessage = nil
                return .none

            case .binding:
                return .none

            case .task:
                return .run { [keychain] send in
                    await send(.signedInChecked(await keychain.hasTokens()))
                }

            case .signedInChecked(let isSignedIn):
                state.isSignedIn = isSignedIn
                return .none

            case .removePhoto:
                state.imageUrl = nil
                state.errorMessage = nil
                return .none

            case .saveTapped:
                let trimmedName = state.name.trimmingCharacters(in: .whitespacesAndNewlines)
                let trimmedEmail = state.email.trimmingCharacters(in: .whitespacesAndNewlines)

                guard !trimmedName.isEmpty else {
                    state.errorMessage = String(localized: "Name cannot be empty")
                    return .none
                }
                // The server's limit, in bytes.
                guard trimmedName.utf8.count <= 100 else {
                    state.errorMessage = String(localized: "editprofile.name.toolong", defaultValue: "That name is too long.")
                    return .none
                }
                state.isLoading = true
                state.errorMessage = nil
                let originalUser = state.originalUser
                let imageReference = Self.nonBlank(state.imageUrl)
                let removedPhoto = imageReference == nil && Self.nonBlank(originalUser?.imageUrl) != nil
                return .run { [apiClient, keychain, persistence, dismiss] send in
                    guard await keychain.hasTokens() else {
                        let localDTO = Self.makeLocalUser(
                            originalUser: originalUser,
                            name: trimmedName,
                            email: trimmedEmail,
                            imageReference: imageReference
                        )
                        try? await persistence.saveCachedUser(localDTO)
                        await send(.delegate(.profileUpdated(localDTO)))
                        await dismiss()
                        return
                    }

                    // Signed in, the server owns the profile: nothing is kept on
                    // the device unless it accepted the change, because the next
                    // refresh would silently undo it. An empty imageUrl clears
                    // the photo; nil leaves it alone.
                    do {
                        let user = try await apiClient.updateMe(UpdateProfileRequest(
                            name: trimmedName,
                            imageUrl: removedPhoto ? "" : nil
                        ))
                        await send(.saveResponse(.success(user)))
                    } catch let error as APIClientError {
                        await send(.saveResponse(.failure(error)))
                    } catch {
                        await send(.saveResponse(.failure(.serverError(0))))
                    }
                }

            case .saveResponse(.success(let apiUser)):
                state.isLoading = false
                let dto = CachedUserDTO(
                    id: apiUser.id,
                    email: apiUser.email,
                    name: apiUser.name,
                    imageUrl: Self.nonBlank(apiUser.imageUrl),
                    subscriptionTier: apiUser.subscriptionTier,
                    subscriptionExpiresAt: apiUser.subscriptionExpiresAt,
                    emailVerified: apiUser.emailVerified,
                    appleId: apiUser.appleId,
                    createdAt: apiUser.createdAt, updatedAt: apiUser.updatedAt,
                    metricsOptIn: apiUser.metricsOptIn
                )
                return .run { [dismiss] send in
                    try? await persistence.saveCachedUser(dto)
                    await send(.delegate(.profileUpdated(dto)))
                    await dismiss()
                }

            case .saveResponse(.failure(let error)):
                state.isLoading = false
                state.errorMessage = String(
                    localized: "editprofile.save.failed",
                    defaultValue: "Your changes were not saved. \(error.userMessage)"
                )
                return .none

            case .cancelTapped:
                return .run { send in
                    await send(.delegate(.dismissed))
                    await dismiss()
                }

            case .delegate:
                return .none
            }
        }
    }

    private static func nonBlank(_ imageUrl: String?) -> String? {
        guard let imageUrl, !imageUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
        return imageUrl
    }

    private static func makeLocalUser(
        originalUser: CachedUserDTO?,
        name: String,
        email: String,
        imageReference: String?
    ) -> CachedUserDTO {
        let now = ISO8601DateFormatter().string(from: .now)
        let preservedUser = originalUser ?? CachedUserDTO(
            id: UUID().uuidString,
            email: "",
            name: "",
            subscriptionTier: "free",
            emailVerified: false,
            createdAt: now,
            updatedAt: now
        )
        let originalEmail = preservedUser.email.trimmingCharacters(in: .whitespacesAndNewlines)

        return CachedUserDTO(
            id: preservedUser.id,
            email: email,
            name: name,
            imageUrl: imageReference,
            subscriptionTier: preservedUser.subscriptionTier,
            subscriptionExpiresAt: preservedUser.subscriptionExpiresAt,
            emailVerified: !originalEmail.isEmpty && email == originalEmail && preservedUser.emailVerified,
            appleId: preservedUser.appleId,
            createdAt: preservedUser.createdAt.isEmpty ? now : preservedUser.createdAt,
            updatedAt: now,
            metricsOptIn: preservedUser.metricsOptIn
        )
    }
}
