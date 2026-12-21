// FreeTaskLimitHint.swift
// Pepinillo — Deep Work Companion for Apple

import SwiftUI

/// Announces the free cap before it's hit, next to where the user types
/// (#1130). Shared by the iPhone and Mac composers; the caller supplies
/// `TaskListFeature.State.freeTasksLeftHint`.
struct FreeTaskLimitHint: View {
    let left: Int

    var body: some View {
        Text(message)
            .font(.footnote)
            .foregroundStyle(left == 0 ? Color.red : Color.secondary)
    }

    private var message: String {
        switch left {
        case 0:
            String(localized: "You've reached the free plan's \(TaskListFeature.freeActiveTaskLimit) active tasks")
        case 1:
            String(localized: "1 task left on the free plan")
        default:
            String(localized: "\(left) tasks left on the free plan")
        }
    }
}
