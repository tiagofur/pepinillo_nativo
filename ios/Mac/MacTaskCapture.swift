// MacTaskCapture.swift
// Pepinillo — adds a task captured outside the main window

import ComposableArchitecture

/// Shared by Quick Capture and the Services menu, which can both run while the
/// main window is hidden or closed.
@MainActor
enum MacTaskCapture {
    static func add(title: String, to store: StoreOf<AppFeature>) {
        // At the free limit the paywall and the blocked title appear in the
        // main window, so bring it forward before they are presented (#1159).
        if store.tasks.freeTasksLeftHint == 0 {
            MacStatusBarController.shared?.openMainWindow(selecting: .plan)
        }
        store.send(.tabSelected(.plan))
        store.send(.tasks(.newTaskTitleChanged(String(title.prefix(200)))))
        store.send(.tasks(.addTaskTapped))
    }
}
