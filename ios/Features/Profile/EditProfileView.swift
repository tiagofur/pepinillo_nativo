// EditProfileView.swift
// Pepinillo — Deep Work Companion for Apple
//
// SwiftUI view for editing user profile.
// Supports name, email and removing the profile photo.

import SwiftUI
import ComposableArchitecture

// MARK: - EditProfileView

struct EditProfileView: View {
    @Bindable var store: StoreOf<EditProfileFeature>

    var body: some View {
        ScrollView {
            VStack(spacing: 24) {
                // Avatar
                avatarSection

                if store.isSignedIn == false {
                    Text(String(localized: "editprofile.applesignin.explanation", defaultValue: "Apple decides whether to share your name and email during Sign in with Apple. You can keep using a private relay email or replace it locally here."))
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityAddTraits(.isStaticText)
                }

                // Name field
                VStack(alignment: .leading, spacing: 8) {
                    Text(String(localized: "editprofile.name.label", defaultValue: "Name"))
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.secondary)
                        .accessibilityHidden(true)
                    TextField(String(localized: "editprofile.name.placeholder", defaultValue: "Your name"), text: $store.name)
                    .textFieldStyle(.roundedBorder)
                    .textContentType(.name)
                    .accessibilityLabel(String(localized: "editprofile.name.label", defaultValue: "Name"))
                }

                // Email field
                if store.isSignedIn == false || !store.email.isEmpty {
                    VStack(alignment: .leading, spacing: 8) {
                        Text(String(localized: "editprofile.email.label", defaultValue: "Email"))
                            .font(.subheadline.weight(.medium))
                            .foregroundStyle(.secondary)
                            .accessibilityHidden(true)
                        if store.isSignedIn == false {
                            TextField(String(localized: "auth.field.email", defaultValue: "Email"), text: $store.email)
                            .textFieldStyle(.roundedBorder)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled(true)
                            .keyboardType(.emailAddress)
                            .textContentType(.emailAddress)
                            .accessibilityLabel(String(localized: "a11y.auth.field.email.label", defaultValue: "Email address"))
                        } else {
                            Text(store.email)
                                .textSelection(.enabled)
                                .accessibilityLabel(String(localized: "a11y.auth.field.email.label", defaultValue: "Email address"))
                                .accessibilityValue(store.email)
                            Text(String(localized: "editprofile.email.readonly", defaultValue: "This is your account email. It can't be changed here."))
                                .font(.footnote)
                                .foregroundStyle(.secondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                }

                // Error
                if let error = store.errorMessage {
                    Text(error)
                        .font(.caption)
                        .foregroundStyle(.red)
                }

                // Save button
                Button {
                    store.send(.saveTapped)
                } label: {
                    Group {
                        if store.isLoading {
                            ProgressView().tint(.white)
                        } else {
                            Text(String(localized: "editprofile.save.button", defaultValue: "Save Changes"))
                        }
                    }
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                    .frame(minHeight: 52)
                }
                .buttonStyle(.borderedProminent)
                .disabled(store.isLoading || store.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            .padding(24)
        }
        .task { await store.send(.task).finish() }
        .navigationTitle(String(localized: "editprofile.title", defaultValue: "Edit Profile"))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button(String(localized: "editprofile.cancel.button", defaultValue: "Cancel")) { store.send(.cancelTapped) }
            }
        }
    }

    // MARK: - Avatar Section

    @ViewBuilder
    private var avatarSection: some View {
        VStack(spacing: 12) {
            // Avatar circle
            ZStack {
                Circle()
                    .fill(.secondary.opacity(0.2))
                    .frame(width: 96, height: 96)

                if let imageReference = store.imageUrl, !imageReference.isEmpty {
                    ProfileAvatarImageView(imageReference: imageReference) {
                        ProgressView()
                    }
                    .frame(width: 96, height: 96)
                    .clipShape(Circle())
                } else {
                    Image(systemName: "person.fill")
                        .font(.largeTitle)
                        .foregroundStyle(.secondary)
                }
            }
            .accessibilityLabel(String(localized: "a11y.editprofile.avatar.label", defaultValue: "Profile photo"))

            if store.imageUrl?.isEmpty == false {
                Button(String(localized: "editprofile.removephoto.button", defaultValue: "Remove Photo")) {
                    store.send(.removePhoto)
                }
                .font(.footnote)
                .foregroundStyle(.red)
                .accessibilityLabel(String(localized: "editprofile.removephoto.button", defaultValue: "Remove Photo"))
            }
        }
    }
}
