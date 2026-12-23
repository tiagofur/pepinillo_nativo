// EditProfileFeatureTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// Reducer tests for EditProfileFeature local-first behavior.

import Testing
import Foundation
import ComposableArchitecture
@testable import Pepinillo

@Suite("EditProfileFeature")
@MainActor
struct EditProfileFeatureTests {

    @Test("Local save persists manual Apple profile fields without backend tokens")
    func localSavePersistsManualFields() async throws {
        let savedUser = LockIsolated<CachedUserDTO?>(nil)

        var state = EditProfileFeature.State()
        state.name = "Tiago"
        state.email = "tiago@example.com"
        state.originalUser = CachedUserDTO(
            id: "apple-user-123",
            email: "",
            name: "Apple User",
            subscriptionTier: "free",
            emailVerified: false,
            appleId: "apple-user-123",
            createdAt: "2026-04-21T00:00:00Z",
            updatedAt: "2026-04-21T00:00:00Z"
        )

        let store = TestStore(initialState: state) {
            EditProfileFeature()
        } withDependencies: {
            $0.keychainClient.hasTokens = { false }
            $0.persistenceClient.saveCachedUser = { savedUser.setValue($0) }
        }

        store.exhaustivity = .off

        await store.send(.saveTapped) {
            $0.isLoading = true
        }

        let localUser = try #require(savedUser.value)
        #expect(localUser.id == "apple-user-123")
        #expect(localUser.name == "Tiago")
        #expect(localUser.email == "tiago@example.com")
        #expect(localUser.appleId == "apple-user-123")

        await store.receive(.delegate(.profileUpdated(localUser)))
    }

    @Test("Saving keeps an existing photo, and removing it clears it", arguments: [false, true])
    func existingPhotoIsKeptUnlessRemoved(removes: Bool) async throws {
        let savedUser = LockIsolated<CachedUserDTO?>(nil)
        var state = EditProfileFeature.State()
        state.name = "Tiago"
        state.imageUrl = "https://example.com/me.jpg"
        let store = TestStore(initialState: state) {
            EditProfileFeature()
        } withDependencies: {
            $0.keychainClient.hasTokens = { false }
            $0.persistenceClient.saveCachedUser = { savedUser.setValue($0) }
        }
        store.exhaustivity = .off

        if removes { await store.send(.removePhoto) }
        await store.send(.saveTapped)
        await store.finish()

        let user = try #require(savedUser.value)
        #expect(user.imageUrl == (removes ? nil : "https://example.com/me.jpg"))
    }

    private func signedInState(imageUrl: String? = nil) -> EditProfileFeature.State {
        var state = EditProfileFeature.State()
        state.originalUser = CachedUserDTO(
            id: "user-123", email: "ana@example.com", name: "Old Name", imageUrl: imageUrl,
            subscriptionTier: "free", emailVerified: true,
            createdAt: "2026-04-21T00:00:00Z", updatedAt: "2026-04-21T00:00:00Z"
        )
        state.name = "Ana"
        state.email = "ana@example.com"
        state.imageUrl = imageUrl
        return state
    }

    private func apiUser(imageUrl: String?) -> APIUser {
        APIUser(
            id: "user-123", email: "ana@example.com", name: "Ana", imageUrl: imageUrl,
            subscriptionTier: "free", subscriptionExpiresAt: nil, emailVerified: true,
            createdAt: "2026-04-21T00:00:00Z", updatedAt: "2026-04-21T00:00:00Z",
            appleId: nil, appleEmail: nil, appleName: nil, metricsOptIn: false
        )
    }

    /// The server rejects any request that carries an email (#618).
    @Test("Signed-in save never sends the email and clears the photo only when removed", arguments: [false, true])
    func signedInSaveRequest(removes: Bool) async throws {
        let request = LockIsolated<UpdateProfileRequest?>(nil)
        let savedUser = LockIsolated<CachedUserDTO?>(nil)
        let photo = "https://example.com/me.jpg"
        let answer = apiUser(imageUrl: removes ? nil : photo)
        let store = TestStore(initialState: signedInState(imageUrl: photo)) {
            EditProfileFeature()
        } withDependencies: {
            $0.keychainClient.hasTokens = { true }
            $0.persistenceClient.saveCachedUser = { savedUser.setValue($0) }
            $0.apiClient.updateMe = { request.setValue($0); return answer }
        }
        store.exhaustivity = .off

        if removes { await store.send(.removePhoto) }
        await store.send(.saveTapped)
        await store.receive(\.saveResponse.success)
        await store.finish()

        #expect(request.value == UpdateProfileRequest(name: "Ana", imageUrl: removes ? "" : nil))
        #expect(savedUser.value?.name == "Ana")
        #expect(savedUser.value?.imageUrl == (removes ? nil : photo))
    }

    @Test("A rejected save tells the user and keeps nothing on the device")
    func rejectedSaveShowsError() async {
        let didSave = LockIsolated(false)
        let store = TestStore(initialState: signedInState()) {
            EditProfileFeature()
        } withDependencies: {
            $0.keychainClient.hasTokens = { true }
            $0.persistenceClient.saveCachedUser = { _ in didSave.setValue(true) }
            $0.apiClient.updateMe = { _ in throw APIClientError.networkError }
        }
        store.exhaustivity = .off

        await store.send(.saveTapped)
        await store.receive(\.saveResponse.failure) { $0.isLoading = false }
        await store.finish()

        #expect(store.state.errorMessage?.contains(APIClientError.networkError.userMessage) == true)
        #expect(!didSave.value)
    }

    @Test("A name over the server's limit is stopped before sending")
    func longNameIsRejected() async {
        var state = signedInState()
        state.name = String(repeating: "ñ", count: 51)
        let store = TestStore(initialState: state) { EditProfileFeature() }
        store.exhaustivity = .off

        await store.send(.saveTapped)

        #expect(store.state.errorMessage != nil)
        #expect(!store.state.isLoading)
    }

    @Test("The email is editable only when signed out", arguments: [false, true])
    func signedInCheck(hasTokens: Bool) async {
        let store = TestStore(initialState: EditProfileFeature.State()) {
            EditProfileFeature()
        } withDependencies: {
            $0.keychainClient.hasTokens = { hasTokens }
        }
        await store.send(.task)
        await store.receive(.signedInChecked(hasTokens)) { $0.isSignedIn = hasTokens }
    }

    @Test("Routine profile save sends UpdateProfileRequest with metricsOptIn == nil and omits key from JSON (S4)")
    func routineProfileSaveDoesNotSendMetricsOptIn() async throws {
        let capturedRequest = LockIsolated<UpdateProfileRequest?>(nil)

        var state = EditProfileFeature.State()
        state.name = "Tiago"
        state.email = "tiago@example.com"
        state.originalUser = CachedUserDTO(
            id: "user-123",
            email: "tiago@example.com",
            name: "Old Name",
            subscriptionTier: "pro",
            emailVerified: true,
            createdAt: "2026-04-21T00:00:00Z",
            updatedAt: "2026-04-21T00:00:00Z",
            metricsOptIn: true
        )

        let apiUser = APIUser(
            id: "user-123",
            email: "tiago@example.com",
            name: "Tiago",
            imageUrl: nil,
            subscriptionTier: "pro",
            subscriptionExpiresAt: nil,
            emailVerified: true,
            createdAt: "2026-04-21T00:00:00Z",
            updatedAt: "2026-04-21T00:00:00Z",
            appleId: nil,
            appleEmail: nil,
            appleName: nil,
            metricsOptIn: true
        )

        let store = TestStore(initialState: state) {
            EditProfileFeature()
        } withDependencies: {
            $0.keychainClient.hasTokens = { true }
            $0.persistenceClient.saveCachedUser = { _ in }
            $0.apiClient.updateMe = { req in
                capturedRequest.setValue(req)
                return apiUser
            }
        }
        store.exhaustivity = .off

        await store.send(.saveTapped) {
            $0.isLoading = true
        }

        await store.receive(\.saveResponse.success)

        let req = try #require(capturedRequest.value)
        #expect(req.metricsOptIn == nil)

        let encoded = try JSONEncoder().encode(UpdateProfileRequest(name: "Test", email: nil, imageUrl: nil))
        let jsonString = try #require(String(data: encoded, encoding: .utf8))
        #expect(!jsonString.contains("metricsOptIn"))
    }
}