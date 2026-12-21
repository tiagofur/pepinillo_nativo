// TaskSaveQueue.swift
// Pepinillo — Deep Work Companion for Apple
//
// Keeps the task detail's saves in edit order (#1120). Every edit in the
// detail saves the whole task from its own effect; unstructured effects reach
// persistence in no particular order, so a slow early save could land last and
// persist a stale title or notes. Each save takes a ticket synchronously in the
// reducer (which runs in action order), and the queue writes each task's saves
// one after another, dropping any that arrive behind a newer one.

import Foundation
import os

actor TaskSaveQueue {
    static let shared = TaskSaveQueue()

    private static let counter = OSAllocatedUnfairLock(initialState: 0)

    /// A strictly increasing ticket. Call it in the reducer, not in the
    /// effect, so tickets follow the order of the edits.
    nonisolated static func nextTicket() -> Int {
        counter.withLock { value in
            value += 1
            return value
        }
    }

    private var lastTicket: [UUID: Int] = [:]
    private var tail: [UUID: Task<Void, Never>] = [:]

    /// Runs `save` after every earlier save of the same task. Returns `nil`
    /// without saving when a newer edit was already queued (its save carries
    /// the newer state); otherwise the error `save` threw, if any.
    func enqueue(
        taskID: UUID,
        ticket: Int,
        save: @escaping @Sendable () async throws -> Void
    ) async -> SaveOutcome {
        guard ticket > lastTicket[taskID, default: 0] else { return .superseded }
        lastTicket[taskID] = ticket

        let previous = tail[taskID]
        let run = Task<Result<Void, Error>, Never> {
            await previous?.value
            do {
                try await save()
                return .success(())
            } catch {
                return .failure(error)
            }
        }
        tail[taskID] = Task { _ = await run.value }

        switch await run.value {
        case .success:
            return .saved
        case .failure(let error):
            return .failed(error)
        }
    }

    enum SaveOutcome {
        case saved
        case superseded
        case failed(Error)
    }
}
