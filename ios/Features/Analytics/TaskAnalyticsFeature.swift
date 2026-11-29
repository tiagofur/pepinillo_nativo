// TaskAnalyticsFeature.swift
// Pepinillo — Deep Work Companion for Apple
//
// TCA Reducer for per-task productivity analytics.
// Fetches and displays focus session data for a specific task.

import Foundation
import ComposableArchitecture

@Reducer
struct TaskAnalyticsFeature {

    @ObservableState
    struct State: Equatable {
        let taskID: UUID
        let taskTitle: String
        var analytics: TaskAnalyticsDTO?
        // #1040 S2: start loading — the view shows progress on the first frame
        // instead of flashing zeroed content before the fetch resolves.
        var isLoading: Bool = true
    }

    enum Action: Equatable {
        case onAppear
        case analyticsLoaded(TaskAnalyticsDTO)
        case analyticsFailed
        case dismiss
    }

    @Dependency(\.persistenceClient) var persistenceClient
    @Dependency(\.dismiss) var dismiss

    var body: some ReducerOf<Self> {
        Reduce { state, action in
            switch action {

            case .onAppear:
                // No guard: the state now STARTS loading (#1040 S2), so an
                // isLoading guard would silence the very first fetch. Every
                // appearance refreshes.
                let taskID = state.taskID
                return .run { send in
                    do {
                        let analytics = try await persistenceClient.fetchTaskAnalytics(taskID)
                        await send(.analyticsLoaded(analytics))
                    } catch {
                        await send(.analyticsFailed)
                    }
                }

            case .analyticsFailed:
                // The sheet already renders an empty state when analytics is
                // nil — just release the spinner (S1).
                state.isLoading = false
                return .none

            case .analyticsLoaded(let analytics):
                state.analytics = analytics
                state.isLoading = false
                return .none

            case .dismiss:
                return .run { _ in await dismiss() }
            }
        }
    }
}
