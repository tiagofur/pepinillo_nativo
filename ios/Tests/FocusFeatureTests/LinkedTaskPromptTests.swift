// LinkedTaskPromptTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// "Did you finish the task?" (#1137): when it is asked, where it is shown and
// what each answer does.

import ComposableArchitecture
import Foundation
@testable import Pepinillo
import Testing

@Suite("LinkedTaskPrompt", .serialized, .appGroupDefaultsSerialized)
@MainActor
struct LinkedTaskPromptTests {
    private let taskID = UUID()

    private func runningState(_ mode: FocusMode, phase: FocusPhase) -> FocusFeature.State {
        var state = FocusFeature.State()
        state.isRunning = true
        state.activeMode = mode
        state.selectedMode = mode
        state.phase = phase
        state.elapsedSeconds = 25 * 60
        state.linkedTaskID = taskID
        state.linkedTaskTitle = "Call the bank"
        return state
    }

    private func makeStore(_ state: FocusFeature.State, journal: Bool = true) -> TestStoreOf<FocusFeature> {
        let store = TestStore(initialState: state) {
            FocusFeature()
        } withDependencies: {
            $0.continuousClock = TestClock()
            $0.notificationClient.schedulePhaseEnd = { _, _ in }
            $0.notificationClient.scheduleSessionComplete = { _, _ in }
            $0.notificationClient.clearActiveSession = {}
            $0.notificationClient.cancelPhaseEnd = {}
            $0.liveActivityClient.end = { _ in }
            $0.soundscapeClient.fadeOut = {}
            $0.healthClient.isAuthorized = { false }
            $0.intentDonationClient.donateStartFocus = { _ in }
            $0.focusClient.skipPhase = {}
            $0.persistenceClient.saveSession = { _ in }
            $0.persistenceClient.fetchPreferences = {
                var prefs = UserPreferencesDTO()
                prefs.showJournalAfterSession = journal
                return prefs
            }
        }
        store.exhaustivity = .off
        return store
    }

    private func result(_ mode: FocusMode, phase: FocusPhase, completed: Bool) -> FocusSessionResult {
        FocusSessionResult(
            id: UUID(), mode: mode, phase: phase, startedAt: .now, endedAt: .now,
            targetDuration: nil, actualDuration: 1500, wasCompleted: completed,
            interruptions: 0, pomodoroNumber: nil, linkedTaskID: taskID
        )
    }

    // MARK: - When and where

    @Test func pomodoroIntervalAsksInTheJournal() async {
        let store = makeStore(runningState(.pomodoro, phase: .work(number: 1, total: 4)))
        await store.send(.phaseCompleted(.work(number: 1, total: 4)))
        await store.receive(\.showJournalSheet)
        #expect(store.state.journal?.taskPrompt?.title == "Call the bank")
        #expect(store.state.taskPrompt == nil)
    }

    @Test func journalOffAsksInACard() async {
        let store = makeStore(runningState(.pomodoro, phase: .work(number: 1, total: 4)), journal: false)
        await store.send(.phaseCompleted(.work(number: 1, total: 4)))
        await store.receive(\.presentTaskPrompt)
        #expect(store.state.taskPrompt?.taskID == taskID)
        #expect(store.state.journal == nil)
    }

    @Test func breaksNeverAsk() async {
        let store = makeStore(runningState(.pomodoro, phase: .shortBreak), journal: false)
        await store.send(.phaseCompleted(.shortBreak))
        await store.finish()
        #expect(store.state.taskPrompt == nil)
        #expect(store.state.pendingTaskPrompt == nil)
    }

    @Test func noLinkedTaskMeansNoQuestion() async {
        var state = runningState(.pomodoro, phase: .work(number: 1, total: 4))
        state.linkedTaskID = nil
        state.linkedTaskTitle = nil
        let store = makeStore(state)
        await store.send(.phaseCompleted(.work(number: 1, total: 4)))
        await store.receive(\.showJournalSheet)
        #expect(store.state.journal != nil)
        #expect(store.state.journal?.taskPrompt == nil)
    }

    @Test func timeBlockEndAsksEvenThoughTheTaskIsUnlinked() async {
        let store = makeStore(runningState(.timeBlock, phase: .block))
        await store.send(.sessionCompleted(result(.timeBlock, phase: .block, completed: true)))
        await store.receive(\.showJournalSheet)
        #expect(store.state.linkedTaskID == nil)
        #expect(store.state.journal?.taskPrompt?.taskID == taskID)
    }

    @Test(arguments: [true, false])
    func stoppingAStopwatchAsksOnlyWhenItCounted(completed: Bool) async {
        let stopped = result(.stopwatch, phase: .freeform, completed: completed)
        let store = makeStore(runningState(.stopwatch, phase: .freeform))
        store.dependencies.focusClient.abandonSession = { stopped }
        await store.send(.stopTapped)
        await store.receive(\.stopAbandoned)
        if completed { await store.receive(\.showJournalSheet) }
        await store.finish()
        #expect((store.state.journal?.taskPrompt?.taskID == taskID) == completed)
        #expect(store.state.pendingTaskPrompt == nil)
    }

    @Test func flowtimeBreakAsksInACard() async {
        let store = makeStore(runningState(.flowtime, phase: .flow))
        await store.send(.skipPhaseTapped)
        #expect(store.state.taskPrompt?.taskID == taskID)
    }

    // MARK: - Answers

    @Test func completingFromTheJournalCompletesAndUnlinks() async {
        let store = makeStore(runningState(.pomodoro, phase: .work(number: 1, total: 4)))
        await store.send(.phaseCompleted(.work(number: 1, total: 4)))
        await store.receive(\.showJournalSheet)
        await store.send(.journal(.presented(.taskPrompt(.completeTapped))))
        await store.receive(.delegate(.taskCompletionChanged(taskID, true)))
        await store.receive(.linkTask(nil, nil, nil))
        #expect(store.state.linkedTaskID == nil)
        #expect(store.state.isRunning)
        #expect(store.state.journal?.taskPrompt?.isCompleted == true)
    }

    @Test func keepingGoingChangesNothing() async {
        var state = runningState(.pomodoro, phase: .shortBreak)
        state.taskPrompt = state.currentTaskPrompt
        let store = makeStore(state)
        await store.send(.taskPrompt(.keepGoingTapped))
        await store.finish()
        #expect(store.state.taskPrompt == nil)
        #expect(store.state.linkedTaskID == taskID)
    }

    @Test func completingMidIntervalKeepsTheTimerAndCanBeUndone() async {
        let store = makeStore(runningState(.pomodoro, phase: .work(number: 1, total: 4)))
        await store.send(.completeLinkedTaskTapped)
        await store.receive(.delegate(.taskCompletionChanged(taskID, true)))
        await store.receive(.linkTask(nil, nil, nil))
        #expect(store.state.isRunning)
        #expect(store.state.linkedTaskID == nil)

        await store.send(.taskPrompt(.undoTapped))
        await store.receive(.delegate(.taskCompletionChanged(taskID, false)))
        await store.receive(\.linkTask)
        #expect(store.state.linkedTaskID == taskID)
        #expect(store.state.taskPrompt == nil)
        await store.skipInFlightEffects()
    }

    @Test func confirmationLeavesOnItsOwn() async {
        let clock = TestClock()
        let store = makeStore(runningState(.pomodoro, phase: .work(number: 1, total: 4)))
        store.dependencies.continuousClock = clock
        await store.send(.completeLinkedTaskTapped)
        await store.receive(\.taskPrompt)
        await clock.advance(by: .seconds(8))
        await store.receive(.taskPrompt(.confirmationExpired))
        #expect(store.state.taskPrompt == nil)
    }

    @Test func focusRequestReachesTheTasksCompletionPath() async {
        let store = TestStore(initialState: AppFeature.State()) {
            AppFeature()
        } withDependencies: {
            $0.date = .constant(Date(timeIntervalSince1970: 1_000))
            $0.persistenceClient.fetchTask = { _ in nil }
        }
        store.exhaustivity = .off
        await store.send(.focus(.delegate(.taskCompletionChanged(taskID, true))))
        await store.receive(.tasks(.setTaskCompleted(taskID, true)))
        await store.skipInFlightEffects(strict: false)
    }

    @Test func completingElsewhereWithdrawsTheQuestion() {
        var state = runningState(.pomodoro, phase: .shortBreak)
        state.taskPrompt = state.currentTaskPrompt
        state.availableTasks = [task(isCompleted: false)]
        state.dropAnsweredTaskPrompts()
        #expect(state.taskPrompt != nil)

        state.availableTasks = [task(isCompleted: true)]
        state.dropAnsweredTaskPrompts()
        #expect(state.taskPrompt == nil)
        #expect(state.currentTaskPrompt == nil)
    }

    private func task(isCompleted: Bool) -> TaskListFeature.TaskItemState {
        TaskListFeature.TaskItemState(
            id: taskID, title: "Call the bank", isCompleted: isCompleted, priority: .none,
            energyLevel: .deep, estimatedPomodoros: 1, completedPomodoros: 0,
            subtaskProgress: .init(completed: 0, total: 0), isRecurringTemplate: false,
            scheduledForToday: true, sortOrder: 0, createdAt: .now
        )
    }
}
