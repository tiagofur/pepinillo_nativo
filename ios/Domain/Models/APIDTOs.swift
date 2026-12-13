// APIDTOs.swift
// Pepinillo — Deep Work Companion for Apple
//
// Data Transfer Objects for backend API communication.
// All types are value types conforming to Codable, Sendable, Equatable.

import Foundation

// MARK: - Server timestamps

/// Parses RFC 3339 timestamps coming from the backend.
///
/// `ISO8601DateFormatter()` with default options rejects fractional seconds,
/// but the backend echoes whatever the writing client sent (Android and web
/// send milliseconds, e.g. `2026-07-22T08:33:32.123Z`) and stamps server-side
/// times with Go's nanosecond precision. Without the fallback, edits made on
/// another device were silently skipped by the pull merge and sessions landed
/// on "now" instead of their real start time.
public enum ServerDate {
    public static func parse(_ string: String?) -> Date? {
        guard let raw = string?.trimmingCharacters(in: .whitespacesAndNewlines),
              !raw.isEmpty else { return nil }
        let plain = ISO8601DateFormatter()
        if let date = plain.date(from: raw) { return date }
        let fractional = ISO8601DateFormatter()
        fractional.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return fractional.date(from: raw)
    }
}

// MARK: - Request DTOs

public struct LoginRequest: Codable, Sendable, Equatable {
    public let email: String
    public let password: String
}

public struct RegisterRequest: Codable, Sendable, Equatable {
    public let email: String
    public let name: String
    public let password: String
}

public struct RefreshRequest: Codable, Sendable, Equatable {
    public let refreshToken: String
}

public struct LogoutRequest: Codable, Sendable, Equatable {
    public let refreshToken: String
}

/// Request body for `DELETE /auth/account` (#193, #196).
/// `refreshToken` lets the backend revoke the app's own session even though the
/// access token is carried via the Authorization header; `appleAuthorizationCode`
/// lets the backend revoke Sign in with Apple user tokens (Apple requirement).
public struct DeleteAccountRequest: Codable, Sendable, Equatable {
    public let refreshToken: String?
    public let appleAuthorizationCode: String?

    public init(refreshToken: String?, appleAuthorizationCode: String?) {
        self.refreshToken = refreshToken
        self.appleAuthorizationCode = appleAuthorizationCode
    }
}

public struct AppleLoginRequest: Codable, Sendable, Equatable {
    public let idToken: String
    public let nonce: String
    /// User's full name as provided by Apple on first authorization.
    /// Only non-nil the very first time the user grants permission; nil on all
    /// subsequent sign-ins. The backend uses this to persist the real name since
    /// Apple never includes it inside the JWT identity token.
    public let name: String?
    /// User's email as provided by Apple on first authorization.
    /// Like `name`, this is only populated the first time Apple authorizes the app.
    public let email: String?

    public init(idToken: String, nonce: String, name: String? = nil, email: String? = nil) {
        self.idToken = idToken
        self.nonce = nonce
        self.name = name
        self.email = email
    }
}

public struct ForgotPasswordRequest: Codable, Sendable, Equatable {
    public let email: String
}

public struct VerifyEmailRequest: Codable, Sendable, Equatable {
    public let email: String
    public let code: String
}

public struct ResendVerificationRequest: Codable, Sendable, Equatable {
    public let email: String
}

public struct VerifyEmailResponse: Codable, Sendable, Equatable {
    public let message: String
    public let user: APIUser
    public let tokens: APITokens
}

// MARK: - RC License Bridge (#953)

/// Claim the single-use code shown on the web account page, binding this
/// device's RevenueCat purchase to the web account that generated it.
public struct RcLinkRequest: Codable, Sendable, Equatable {
    public let code: String
    public let appUserId: String
    public let platform: String

    public init(code: String, appUserId: String, platform: String = "ios") {
        self.code = code
        self.appUserId = appUserId
        self.platform = platform
    }
}

public struct RcLinkResponse: Codable, Sendable, Equatable {
    public let userId: String
    public let tier: String
    public let email: String
    public let expiresAt: String?
}

public struct ResetPasswordRequest: Codable, Sendable, Equatable {
    public let email: String
    public let code: String
    public let newPassword: String
}

public struct UpdateProfileRequest: Codable, Sendable, Equatable {
    public let name: String?
    public let email: String?
    public let imageUrl: String?
    public let metricsOptIn: Bool?

    public init(name: String? = nil, email: String? = nil, imageUrl: String? = nil, metricsOptIn: Bool? = nil) {
        self.name = name
        self.email = email
        self.imageUrl = imageUrl
        self.metricsOptIn = metricsOptIn
    }
}

// MARK: - Response DTOs

public struct APIUser: Codable, Sendable, Equatable {
    public let id: String
    public let email: String
    public let name: String
    public let imageUrl: String?
    public let subscriptionTier: String
    public let subscriptionExpiresAt: String?
    public let emailVerified: Bool
    public let createdAt: String
    public let updatedAt: String
    public let appleId: String?
    public let appleEmail: String?
    public let appleName: String?
    public let metricsOptIn: Bool

    public init(
        id: String,
        email: String,
        name: String,
        imageUrl: String?,
        subscriptionTier: String,
        subscriptionExpiresAt: String?,
        emailVerified: Bool,
        createdAt: String,
        updatedAt: String,
        appleId: String?,
        appleEmail: String?,
        appleName: String?,
        metricsOptIn: Bool = false
    ) {
        self.id = id
        self.email = email
        self.name = name
        self.imageUrl = imageUrl
        self.subscriptionTier = subscriptionTier
        self.subscriptionExpiresAt = subscriptionExpiresAt
        self.emailVerified = emailVerified
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.appleId = appleId
        self.appleEmail = appleEmail
        self.appleName = appleName
        self.metricsOptIn = metricsOptIn
    }

    private enum CodingKeys: String, CodingKey {
        case id, email, name, imageUrl, subscriptionTier, subscriptionExpiresAt
        case emailVerified, createdAt, updatedAt, appleId, appleEmail, appleName, metricsOptIn
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        id = try container.decode(String.self, forKey: .id)
        email = try container.decode(String.self, forKey: .email)
        name = try container.decode(String.self, forKey: .name)
        imageUrl = try container.decodeIfPresent(String.self, forKey: .imageUrl)
        subscriptionTier = try container.decode(String.self, forKey: .subscriptionTier)
        subscriptionExpiresAt = try container.decodeIfPresent(String.self, forKey: .subscriptionExpiresAt)
        emailVerified = try container.decode(Bool.self, forKey: .emailVerified)
        createdAt = try container.decode(String.self, forKey: .createdAt)
        updatedAt = try container.decode(String.self, forKey: .updatedAt)
        appleId = try container.decodeIfPresent(String.self, forKey: .appleId)
        appleEmail = try container.decodeIfPresent(String.self, forKey: .appleEmail)
        appleName = try container.decodeIfPresent(String.self, forKey: .appleName)
        metricsOptIn = try container.decodeIfPresent(Bool.self, forKey: .metricsOptIn) ?? false
    }
}

public struct APITokens: Codable, Sendable, Equatable {
    public let accessToken: String
    public let refreshToken: String
    public let expiresIn: Int
}

public struct AuthResponse: Codable, Sendable, Equatable {
    public let user: APIUser
    public let tokens: APITokens
}

public struct RefreshResponse: Codable, Sendable, Equatable {
    public let tokens: APITokens
}

public struct ImageUploadResponse: Codable, Sendable, Equatable {
    public let imageUrl: String
}

// MARK: - Task Sync DTOs

public struct TaskSyncDTO: Codable, Sendable, Equatable {
    public let id: Int?
    public let syncId: String
    public let userId: String?
    public let title: String?
    public let description: String?
    public let energyLevel: String?
    public let recurrenceRule: String?
    public let recurringTemplateId: String?
    public let createdDate: String?
    public let finishDate: String?
    // Canonical task-model fields (issue #989 PR-B). finishDate is the
    // deprecated legacy carrier; new code sends/reads these four.
    public let dueDate: String?
    public let completedAt: String?
    public let scheduledForToday: Bool?
    public let plannedDate: String?
    public let sortOrder: Int?
    public let isFinished: Bool
    public let priority: Int
    public let category: String?
    public let trackingMode: String?
    public let estimatedPomodoros: Int
    public let completedPomodoros: Int
    public let focusedSeconds: Int
    public let focusedSecondsPomodoro: Int
    public let focusedSecondsFlowtime: Int
    public let focusedSecondsTimeblock: Int
    public let focusedSecondsStopwatch: Int
    public let activeSessionId: String?
    public let isDeleted: Bool
    public let subTasks: [SubTaskSyncDTO]?
    public let updatedAt: String?

    public init(
        id: Int? = nil, syncId: String, userId: String? = nil,
        title: String? = nil, description: String? = nil, energyLevel: String? = nil,
        recurrenceRule: String? = nil, recurringTemplateId: String? = nil,
        createdDate: String? = nil, finishDate: String? = nil,
        dueDate: String? = nil, completedAt: String? = nil,
        scheduledForToday: Bool? = nil, plannedDate: String? = nil, sortOrder: Int? = nil,
        isFinished: Bool = false, priority: Int = 0, category: String? = nil,
        trackingMode: String? = nil, estimatedPomodoros: Int = 0, completedPomodoros: Int = 0,
        focusedSeconds: Int = 0,
        focusedSecondsPomodoro: Int = 0, focusedSecondsFlowtime: Int = 0,
        focusedSecondsTimeblock: Int = 0, focusedSecondsStopwatch: Int = 0,
        activeSessionId: String? = nil, isDeleted: Bool = false,
        subTasks: [SubTaskSyncDTO]? = nil, updatedAt: String? = nil
    ) {
        self.id = id
        self.syncId = syncId
        self.userId = userId
        self.title = title
        self.description = description
        self.energyLevel = energyLevel
        self.recurrenceRule = recurrenceRule
        self.recurringTemplateId = recurringTemplateId
        self.createdDate = createdDate
        self.finishDate = finishDate
        self.dueDate = dueDate
        self.completedAt = completedAt
        self.scheduledForToday = scheduledForToday
        self.plannedDate = plannedDate
        self.sortOrder = sortOrder
        self.isFinished = isFinished
        self.priority = priority
        self.category = category
        self.trackingMode = trackingMode
        self.estimatedPomodoros = estimatedPomodoros
        self.completedPomodoros = completedPomodoros
        self.focusedSeconds = focusedSeconds
        self.focusedSecondsPomodoro = focusedSecondsPomodoro
        self.focusedSecondsFlowtime = focusedSecondsFlowtime
        self.focusedSecondsTimeblock = focusedSecondsTimeblock
        self.focusedSecondsStopwatch = focusedSecondsStopwatch
        self.activeSessionId = activeSessionId
        self.isDeleted = isDeleted
        self.subTasks = subTasks
        self.updatedAt = updatedAt
    }

    private enum CodingKeys: String, CodingKey {
        case id, syncId, userId, title, description, energyLevel, recurrenceRule, recurringTemplateId
        case createdDate, finishDate, dueDate, completedAt, scheduledForToday, plannedDate, sortOrder
        case isFinished, priority, category, trackingMode, estimatedPomodoros, completedPomodoros
        case focusedSeconds, focusedSecondsPomodoro, focusedSecondsFlowtime, focusedSecondsTimeblock
        case focusedSecondsStopwatch, activeSessionId, isDeleted, subTasks, updatedAt
    }

    /// Issue #1023: a client that knows the plan sends the key on every write.
    /// The synthesized encoder drops nil optionals, and an absent key tells the
    /// server to keep the stored plan instead of recording that the user
    /// removed it. Every other key keeps the synthesized behavior.
    public func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encodeIfPresent(id, forKey: .id)
        try container.encode(syncId, forKey: .syncId)
        try container.encodeIfPresent(userId, forKey: .userId)
        try container.encodeIfPresent(title, forKey: .title)
        try container.encodeIfPresent(description, forKey: .description)
        try container.encodeIfPresent(energyLevel, forKey: .energyLevel)
        try container.encodeIfPresent(recurrenceRule, forKey: .recurrenceRule)
        try container.encodeIfPresent(recurringTemplateId, forKey: .recurringTemplateId)
        try container.encodeIfPresent(createdDate, forKey: .createdDate)
        try container.encodeIfPresent(finishDate, forKey: .finishDate)
        try container.encodeIfPresent(dueDate, forKey: .dueDate)
        try container.encodeIfPresent(completedAt, forKey: .completedAt)
        try container.encodeIfPresent(scheduledForToday, forKey: .scheduledForToday)
        if let plannedDate {
            try container.encode(plannedDate, forKey: .plannedDate)
        } else {
            try container.encodeNil(forKey: .plannedDate)
        }
        try container.encodeIfPresent(sortOrder, forKey: .sortOrder)
        try container.encode(isFinished, forKey: .isFinished)
        try container.encode(priority, forKey: .priority)
        try container.encodeIfPresent(category, forKey: .category)
        try container.encodeIfPresent(trackingMode, forKey: .trackingMode)
        try container.encode(estimatedPomodoros, forKey: .estimatedPomodoros)
        try container.encode(completedPomodoros, forKey: .completedPomodoros)
        try container.encode(focusedSeconds, forKey: .focusedSeconds)
        try container.encode(focusedSecondsPomodoro, forKey: .focusedSecondsPomodoro)
        try container.encode(focusedSecondsFlowtime, forKey: .focusedSecondsFlowtime)
        try container.encode(focusedSecondsTimeblock, forKey: .focusedSecondsTimeblock)
        try container.encode(focusedSecondsStopwatch, forKey: .focusedSecondsStopwatch)
        try container.encodeIfPresent(activeSessionId, forKey: .activeSessionId)
        try container.encode(isDeleted, forKey: .isDeleted)
        try container.encodeIfPresent(subTasks, forKey: .subTasks)
        try container.encodeIfPresent(updatedAt, forKey: .updatedAt)
    }
}

public struct SubTaskSyncDTO: Codable, Sendable, Equatable {
    public let id: Int?
    public let taskId: Int?
    public let title: String?
    public let isFinished: Bool

    public init(id: Int? = nil, taskId: Int? = nil, title: String? = nil, isFinished: Bool = false) {
        self.id = id
        self.taskId = taskId
        self.title = title
        self.isFinished = isFinished
    }
}

public struct TaskSyncRequest: Codable, Sendable, Equatable {
    public let tasks: [TaskSyncDTO]
    public let deletedSyncIds: [String]
    public let lastSyncAt: String?

    public init(tasks: [TaskSyncDTO], deletedSyncIds: [String], lastSyncAt: String? = nil) {
        self.tasks = tasks
        self.deletedSyncIds = deletedSyncIds
        self.lastSyncAt = lastSyncAt
    }
}

public struct TaskSyncResponse: Codable, Sendable, Equatable {
    public let tasks: [TaskSyncDTO]
    public let deletedSyncIds: [String]
    public let syncTimestamp: String

    public init(tasks: [TaskSyncDTO], deletedSyncIds: [String], syncTimestamp: String) {
        self.tasks = tasks
        self.deletedSyncIds = deletedSyncIds
        self.syncTimestamp = syncTimestamp
    }
}

// MARK: - Focus Session Sync DTO

public struct FocusSessionSyncDTO: Codable, Sendable, Equatable {
    public let id: String
    public let userId: String?
    public let taskId: Int?
    public let taskSyncId: String?
    public let startedAt: String
    public let endedAt: String?
    public let mode: String
    public let phase: String
    public let durationSeconds: Int
    public let elapsedSeconds: Int
    public let pauseCount: Int
    public let totalPauseSeconds: Int
    public let wasCompleted: Bool
    /// Post-session reflection (S5). Nil when the user wrote none; the backend
    /// upserts these alongside the session. Defaulted so payloads without the
    /// keys (both directions, old clients/servers) keep decoding.
    public let journalNote: String?
    public let satisfactionRating: Int?
    public let sharedWithTaskIds: String?
    public let createdAt: String
    public let updatedAt: String

    public init(
        id: String, userId: String? = nil, taskId: Int? = nil,
        taskSyncId: String? = nil,
        startedAt: String, endedAt: String? = nil,
        mode: String, phase: String,
        durationSeconds: Int, elapsedSeconds: Int,
        pauseCount: Int = 0, totalPauseSeconds: Int = 0,
        wasCompleted: Bool = false, journalNote: String? = nil, satisfactionRating: Int? = nil, sharedWithTaskIds: String? = nil,
        createdAt: String, updatedAt: String
    ) {
        self.id = id
        self.userId = userId
        self.taskId = taskId
        self.taskSyncId = taskSyncId
        self.startedAt = startedAt
        self.endedAt = endedAt
        self.mode = mode
        self.phase = phase
        self.durationSeconds = durationSeconds
        self.elapsedSeconds = elapsedSeconds
        self.pauseCount = pauseCount
        self.totalPauseSeconds = totalPauseSeconds
        self.wasCompleted = wasCompleted
        self.journalNote = journalNote
        self.satisfactionRating = satisfactionRating
        self.sharedWithTaskIds = sharedWithTaskIds
        self.createdAt = createdAt
        self.updatedAt = updatedAt
    }
}

// MARK: - Preference Sync

public struct PreferenceSyncItem: Codable, Sendable, Equatable {
    public let key: String
    public let value: String
    public let updatedAt: String  // RFC3339

    public init(key: String, value: String, updatedAt: String) {
        self.key = key
        self.value = value
        self.updatedAt = updatedAt
    }
}

public struct PreferenceSyncRequest: Codable, Sendable, Equatable {
    public let preferences: [PreferenceSyncItem]

    public init(preferences: [PreferenceSyncItem]) {
        self.preferences = preferences
    }
}

public struct PreferenceSyncResponse: Codable, Sendable, Equatable {
    public let preferences: [PreferenceSyncItem]
    public let serverTimestamp: String

    public init(preferences: [PreferenceSyncItem], serverTimestamp: String) {
        self.preferences = preferences
        self.serverTimestamp = serverTimestamp
    }
}

// MARK: - Session Batch Sync

public struct SessionSyncRequest: Codable, Sendable, Equatable {
    public let sessions: [FocusSessionSyncDTO]
    public let lastSyncAt: String?

    public init(sessions: [FocusSessionSyncDTO], lastSyncAt: String? = nil) {
        self.sessions = sessions
        self.lastSyncAt = lastSyncAt
    }
}

public struct SessionSyncResponse: Codable, Sendable, Equatable {
    public let sessions: [FocusSessionSyncDTO]
    public let serverTimestamp: String

    public init(sessions: [FocusSessionSyncDTO], serverTimestamp: String) {
        self.sessions = sessions
        self.serverTimestamp = serverTimestamp
    }
}

// MARK: - Initial Upload

public struct InitialUploadRequest: Codable, Sendable, Equatable {
    public let deviceId: String
    public let tasks: [TaskSyncDTO]
    public let sessions: [FocusSessionSyncDTO]
    public let settings: [PreferenceSyncItem]

    public init(deviceId: String, tasks: [TaskSyncDTO], sessions: [FocusSessionSyncDTO], settings: [PreferenceSyncItem]) {
        self.deviceId = deviceId
        self.tasks = tasks
        self.sessions = sessions
        self.settings = settings
    }
}

public struct InitialUploadResponse: Codable, Sendable, Equatable {
    public let tasks: [TaskSyncDTO]
    public let sessions: [FocusSessionSyncDTO]
    public let settings: [PreferenceSyncItem]
    public let serverTimestamp: String
    public let hasExistingData: Bool

    public init(tasks: [TaskSyncDTO], sessions: [FocusSessionSyncDTO], settings: [PreferenceSyncItem], serverTimestamp: String, hasExistingData: Bool) {
        self.tasks = tasks
        self.sessions = sessions
        self.settings = settings
        self.serverTimestamp = serverTimestamp
        self.hasExistingData = hasExistingData
    }
}

// MARK: - Full Sync (Paginated)

public struct PaginatedTaskPage: Codable, Sendable, Equatable {
    public let items: [TaskSyncDTO]
    public let nextCursor: String?
    public let hasMore: Bool

    public init(items: [TaskSyncDTO], nextCursor: String? = nil, hasMore: Bool = false) {
        self.items = items
        self.nextCursor = nextCursor
        self.hasMore = hasMore
    }
}

public struct PaginatedSessionPage: Codable, Sendable, Equatable {
    public let items: [FocusSessionSyncDTO]
    public let nextCursor: String?
    public let hasMore: Bool

    public init(items: [FocusSessionSyncDTO], nextCursor: String? = nil, hasMore: Bool = false) {
        self.items = items
        self.nextCursor = nextCursor
        self.hasMore = hasMore
    }
}

public struct FullSyncResponse: Codable, Sendable, Equatable {
    public let tasks: PaginatedTaskPage
    public let sessions: PaginatedSessionPage
    public let settings: [PreferenceSyncItem]
    public let serverTimestamp: String

    public init(tasks: PaginatedTaskPage, sessions: PaginatedSessionPage, settings: [PreferenceSyncItem], serverTimestamp: String) {
        self.tasks = tasks
        self.sessions = sessions
        self.settings = settings
        self.serverTimestamp = serverTimestamp
    }
}

// MARK: - Error

struct APIErrorBody: Codable, Sendable {
    let error: String
}

public enum APIClientError: Error, Equatable, Sendable {
    case invalidCredentials
    case emailAlreadyExists
    case weakPassword
    case invalidEmail
    case missingRequiredFields
    case invalidRefreshToken
    case sessionExpired
    case networkError
    case invalidURL
    case serverError(Int)
    case unknown(String)
    case invalidResetCode
    case resetCodeExpired
    case rcLinkNotClaimable
    case rcLinkAlreadyBound
    /// Client-side only: RevenueCat unconfigured/unavailable — the claim can
    /// never succeed without an app_user_id, so the feature fails up front.
    case rcLinkUnavailable

    public var userMessage: String {
        switch self {
        case .invalidCredentials:
            return String(localized: "Invalid email or password")
        case .emailAlreadyExists:
            return String(localized: "An account with this email already exists")
        case .weakPassword:
            return String(localized: "Password needs 8+ chars with uppercase, lowercase, and a number")
        case .invalidEmail:
            return String(localized: "Please enter a valid email address")
        case .missingRequiredFields:
            return String(localized: "Please fill in all fields")
        case .invalidRefreshToken, .sessionExpired:
            return String(localized: "Session expired. Please sign in again.")
        case .networkError:
            return String(localized: "No internet connection. You can still use the app offline.")
        case .invalidURL:
            return String(localized: "Unable to connect to the server. Please try again later.")
        case .serverError:
            return String(localized: "Server error. Please try again later.")
        case .unknown(let msg):
            return msg
        case .invalidResetCode:
            return String(localized: "Invalid reset code. Please check and try again.")
        case .resetCodeExpired:
            return String(localized: "Reset code has expired. Please request a new one.")
        case .rcLinkNotClaimable:
            return String(localized: "account.rclink.invalid", defaultValue: "That code is invalid or expired. Generate a new one on the web.")
        case .rcLinkAlreadyBound:
            return String(localized: "account.rclink.bound", defaultValue: "This purchase is already linked to another account.")
        case .rcLinkUnavailable:
            return String(localized: "account.rclink.genericError", defaultValue: "Could not link the purchase right now. Please try again shortly.")
        }
    }

    static func from(errorCode: String) -> APIClientError {
        switch errorCode {
        case "invalid_credentials": return .invalidCredentials
        case "email_already_exists": return .emailAlreadyExists
        case "weak_password": return .weakPassword
        case "invalid_email": return .invalidEmail
        case "missing_required_fields": return .missingRequiredFields
        case "invalid_refresh_token": return .invalidRefreshToken
        case "invalid_reset_code": return .invalidResetCode
        case "reset_code_expired": return .resetCodeExpired
        case "rc_link_not_claimable": return .rcLinkNotClaimable
        case "rc_link_already_bound": return .rcLinkAlreadyBound
        default: return .unknown(errorCode)
        }
    }
}
