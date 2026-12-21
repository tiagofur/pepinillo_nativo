// LinkedTaskPrompt.swift
// Pepinillo — Deep Work Companion for Apple
//
// "Did you finish the task?" (#1137): the question asked when a work interval
// with a linked task ends, and what each answer does. The views live in
// LinkedTaskPromptCard.swift.

import ComposableArchitecture
import Foundation

struct LinkedTaskPrompt: Equatable {
    let taskID: UUID
    let title: String
    let icon: String?
    /// The user said yes: the row turns into a confirmation with Undo.
    var isCompleted = false
    /// The task was still linked when completed, so Undo links it again.
    var wasLinked = false

    @CasePathable
    enum Action: Equatable {
        case completeTapped
        case keepGoingTapped
        case undoTapped
        case confirmationExpired
    }
}

extension FocusFeature.State {
    /// The question for the task linked right now, or nil when there is
    /// nothing to ask (no task, or it was already completed elsewhere).
    var currentTaskPrompt: LinkedTaskPrompt? {
        guard let id = linkedTaskID else { return nil }
        let task = availableTasks[id: id]
        // A resumed session keeps the task id but not its title.
        guard task?.isCompleted != true, let title = task?.title ?? linkedTaskTitle else { return nil }
        return LinkedTaskPrompt(taskID: id, title: title, icon: linkedTaskIcon)
    }

    /// Withdraws a question already answered elsewhere: the task was
    /// completed on the Watch, a widget or Plan while it was on screen.
    mutating func dropAnsweredTaskPrompts() {
        func isStale(_ prompt: LinkedTaskPrompt?) -> Bool {
            guard let prompt, !prompt.isCompleted else { return false }
            return availableTasks[id: prompt.taskID]?.isCompleted == true
        }
        if isStale(taskPrompt) { taskPrompt = nil }
        if isStale(pendingTaskPrompt) { pendingTaskPrompt = nil }
        if isStale(journal?.taskPrompt) { journal?.taskPrompt = nil }
    }
}

extension FocusFeature {
    /// Applies an answer to a prompt, wherever it is shown. The task itself is
    /// completed by the parent, through the same path as Plan.
    func answer(
        _ action: LinkedTaskPrompt.Action,
        prompt: inout LinkedTaskPrompt?,
        linkedTaskID: UUID?
    ) -> Effect<Action> {
        guard var current = prompt else { return .none }
        switch action {
        case .completeTapped:
            guard !current.isCompleted else { return .none }
            current.isCompleted = true
            current.wasLinked = linkedTaskID == current.taskID
            prompt = current
            return .merge(
                .send(.delegate(.taskCompletionChanged(current.taskID, true))),
                current.wasLinked ? .send(.linkTask(nil, nil, nil)) : .none
            )

        case .keepGoingTapped:
            prompt = nil
            return .none

        case .undoTapped:
            guard current.isCompleted else { return .none }
            prompt = nil
            return .merge(
                .send(.delegate(.taskCompletionChanged(current.taskID, false))),
                current.wasLinked && linkedTaskID == nil
                    ? .send(.linkTask(current.taskID, current.title, current.icon))
                    : .none
            )

        case .confirmationExpired:
            if current.isCompleted { prompt = nil }
            return .none
        }
    }
}
