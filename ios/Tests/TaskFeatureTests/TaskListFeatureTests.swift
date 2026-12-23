// TaskListFeatureTests.swift
// Pepinillo — Deep Work Companion for Apple
//
// TCA reducer tests for TaskListFeature: CRUD operations, filtering.

import Testing
import Foundation
import ComposableArchitecture
@testable import Pepinillo

private func recurringTaskDTO(
    id: UUID,
    rule: String = RecurrencePreset.weekly.rawValue
) -> TaskItemDTO {
    TaskItemDTO(
        id: id,
        title: "Recurring Task",
        isCompleted: false,
        energyLevel: .deep,
        recurrenceRule: rule,
        isRecurringTemplate: true
    )
}

private func basicTaskDTO(
    id: UUID,
    title: String = "Task",
    isCompleted: Bool = false,
    energyLevel: EnergyLevel = .deep
) -> TaskItemDTO {
    TaskItemDTO(
        id: id,
        title: title,
        isCompleted: isCompleted,
        energyLevel: energyLevel
    )
}

private func recurringTaskState(id: UUID) -> TaskListFeature.TaskItemState {
    TaskListFeature.TaskItemState(
        id: id,
        title: "Recurring Task",
        isCompleted: false,
        priority: .none,
        energyLevel: .deep,
        estimatedPomodoros: 1,
        completedPomodoros: 0,
        subtaskProgress: .init(completed: 0, total: 0),
        recurrenceRule: RecurrencePreset.weekly.rawValue,
        isRecurringTemplate: true,
        scheduledForToday: false,
        sortOrder: 0,
        createdAt: Date()
    )
}

@MainActor
struct TaskListFeatureTests {

    @Test func addTaskAppendsToList() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_000_000)

        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        await store.send(.newTaskTitleChanged("Buy groceries")) {
            $0.newTaskTitle = "Buy groceries"
        }

        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(TaskListFeature.TaskItemState(
                id: testID,
                title: "Buy groceries",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false,
                scheduledForToday: true,
                plannedDate: TaskPlanning.plannedDay(testDate),
                sortOrder: 0,
                createdAt: testDate
            ))
        }
    }

    @Test func addTaskWithEmptyTitleDoesNothing() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.newTaskTitleChanged("   ")) {
            $0.newTaskTitle = "   "
        }

        // Whitespace-only title should be ignored
        await store.send(.addTaskTapped)
        // No state change expected
    }

    @Test func addTaskParsesNaturalDateAtEnd() async {
        let testID = UUID(0)
        // 2026-11-27 is a Friday — «el viernes» falls to next week (S1).
        let gregorian = Calendar(identifier: .gregorian)
        let friday = gregorian.date(from: DateComponents(
            timeZone: .current, year: 2026, month: 11, day: 27, hour: 12
        ))!
        let nextFriday = gregorian.date(byAdding: .day, value: 7, to: friday)!

        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(friday)
        }

        await store.send(.newTaskTitleChanged("Enviar informe el viernes")) {
            $0.newTaskTitle = "Enviar informe el viernes"
        }

        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks[id: testID]?.title = "Enviar informe"
            $0.tasks[id: testID]?.plannedDate = TaskPlanning.plannedDay(nextFriday)
            $0.tasks[id: testID]?.scheduledForToday = false
            $0.parsedDateUndo = TaskListFeature.ParsedDateUndo(
                taskID: testID,
                originalTitle: "Enviar informe el viernes"
            )
        }
    }

    @Test func addTaskWithoutNaturalDateKeepsPillDefaults() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_000_000)

        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        await store.send(.newTaskTitleChanged("Buy groceries")) {
            $0.newTaskTitle = "Buy groceries"
        }

        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks[id: testID]?.title = "Buy groceries"
            $0.tasks[id: testID]?.plannedDate = TaskPlanning.plannedDay(testDate)
            $0.parsedDateUndo = nil
        }
    }

    @Test func undoParsedDateRestoresTitleAndClearsPlan() async {
        let taskID = UUID(0)
        let gregorian = Calendar(identifier: .gregorian)
        let friday = gregorian.date(from: DateComponents(
            timeZone: .current, year: 2026, month: 11, day: 27, hour: 12
        ))!

        var initialState = TaskListFeature.State()
        var task = makeTask(
            id: taskID, title: "Enviar informe",
            scheduledForToday: false, isCompleted: false, sortOrder: 0
        )
        task.plannedDate = TaskPlanning.plannedDay(friday)
        initialState.tasks = [task]
        initialState.parsedDateUndo = TaskListFeature.ParsedDateUndo(
            taskID: taskID, originalTitle: "Enviar informe el viernes"
        )

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { _ in
                TaskItemDTO(
                    id: taskID,
                    title: "Enviar informe",
                    scheduledForToday: true,
                    plannedDate: TaskPlanning.plannedDay(friday)
                )
            }
            $0.persistenceClient.saveTask = { _ in }
            $0.date = .constant(friday)
        }

        store.exhaustivity = .off

        await store.send(.undoParsedDateTask) {
            $0.tasks[id: taskID]?.title = "Enviar informe el viernes"
            $0.tasks[id: taskID]?.plannedDate = nil
            $0.tasks[id: taskID]?.scheduledForToday = false
            $0.parsedDateUndo = nil
        }
    }

    @Test func completeTaskTogglesCompletion() async {
        let testDate = Date(timeIntervalSince1970: 1_700_000_000)
        var initialState = TaskListFeature.State()
        let taskID = UUID()
        initialState.tasks = [
            TaskListFeature.TaskItemState(
                id: taskID,
                title: "Write tests",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 2,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false, scheduledForToday: false, sortOrder: 0, createdAt: Date()
            )
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.date = .constant(testDate)
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.fetchTask = { _ in basicTaskDTO(id: taskID, title: "Write tests") }
            $0.persistenceClient.saveTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.taskCompleted(taskID))

        await store.receive(\.setTaskCompleted) {
            $0.tasks[id: taskID]?.isCompleted = true
            $0.tasks[id: taskID]?.completedAt = testDate
            $0.recentlyCompletedTask = $0.tasks[id: taskID]
        }
    }

    // MARK: - Completion celebration (S1, #1039)

    @Test("completion holds the row in a celebration window then drops it (S1 #1039)")
    func completionCelebrationWindowHoldsRowThenDrops() async {
        var initialState = TaskListFeature.State()
        let taskID = UUID(30)
        initialState.tasks = [
            makeTask(id: taskID, title: "Today", scheduledForToday: true, isCompleted: false, sortOrder: 0)
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.date = .constant(Date(timeIntervalSince1970: 1_700_000_000))
            $0.persistenceClient.fetchTask = { _ in basicTaskDTO(id: taskID, title: "Today") }
            $0.persistenceClient.saveTask = { _ in }
        }
        store.exhaustivity = .off

        await store.send(.taskCompleted(taskID))

        await store.receive(\.setTaskCompleted) {
            $0.tasks[id: taskID]?.isCompleted = true
            $0.tasks[id: taskID]?.completedAt = Date(timeIntervalSince1970: 1_700_000_000)
            $0.recentlyCompletedTask = $0.tasks[id: taskID]
            $0.completedCelebrationIDs = [taskID]
        }

        // While celebrating, the completed task is still in «Hoy» (the exit
        // animation has not played yet).
        #expect(
            TaskListFeature.planFilteredTasks(
                store.state.tasks,
                filter: .today,
                celebrating: store.state.completedCelebrationIDs
            ).ids == [taskID]
        )

        await store.receive(.completionCelebrationElapsed(taskID)) {
            $0.completedCelebrationIDs = []
        }
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .today).ids == [])
    }

    @Test("completing from the detail celebrates and offers undo like the list (#1043)")
    func completingFromDetailSharesTheListFeedback() async {
        let taskID = UUID(60)
        let task = makeTask(id: taskID, title: "Today", scheduledForToday: true, isCompleted: false, sortOrder: 0)
        var initialState = TaskListFeature.State()
        initialState.tasks = [task]
        initialState.detail = TaskDetailFeature.State(from: task)

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.date = .constant(Date(timeIntervalSince1970: 1_700_000_000))
            $0.persistenceClient.fetchTask = { _ in basicTaskDTO(id: taskID, title: "Today") }
            $0.persistenceClient.saveTask = { _ in }
        }
        store.exhaustivity = .off

        await store.send(.detail(.presented(.completionToggled)))
        await store.receive(.detail(.presented(.delegate(.taskCompletionChanged(taskID, true)))))
        #expect(store.state.completedCelebrationIDs == [taskID])
        #expect(store.state.recentlyCompletedTask?.id == taskID)

        await store.send(.detail(.presented(.completionToggled)))
        await store.receive(.detail(.presented(.delegate(.taskCompletionChanged(taskID, false)))))
        #expect(store.state.completedCelebrationIDs.isEmpty)
        #expect(store.state.recentlyCompletedTask == nil)
        #expect(store.state.tasks[id: taskID]?.isCompleted == false)
    }

    @Test("celebrating tasks stay in their plan list until the window elapses (S1 #1039)")
    func planFilteredTasksRetainsCelebratingTasks() {
        let todayID = UUID(40)
        let tasks: IdentifiedArrayOf<TaskListFeature.TaskItemState> = [
            makeTask(id: todayID, title: "Today", scheduledForToday: true, isCompleted: true, sortOrder: 0)
        ]

        // Completed + still celebrating: the row survives «Hoy» for the exit animation.
        #expect(
            TaskListFeature.planFilteredTasks(tasks, filter: .today, celebrating: [todayID]).ids == [todayID]
        )
        // Window elapsed: the bucket drops it again.
        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .today, celebrating: []).ids == [])
        // «Completed» shows it regardless of the celebration.
        #expect(
            TaskListFeature.planFilteredTasks(tasks, filter: .completed, celebrating: [todayID]).ids == [todayID]
        )
    }

    @Test("undoing completion during the window keeps the row immediately (S1 #1039)")
    func undoCompletionDuringCelebrationKeepsRow() async {
        var initialState = TaskListFeature.State()
        let taskID = UUID(50)
        initialState.tasks = [
            makeTask(id: taskID, title: "Today", scheduledForToday: true, isCompleted: false, sortOrder: 0)
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.date = .constant(Date(timeIntervalSince1970: 1_700_000_000))
            $0.persistenceClient.fetchTask = { _ in basicTaskDTO(id: taskID, title: "Today") }
            $0.persistenceClient.saveTask = { _ in }
        }
        store.exhaustivity = .off

        await store.send(.taskCompleted(taskID))
        await store.receive(\.setTaskCompleted) {
            $0.tasks[id: taskID]?.isCompleted = true
            $0.tasks[id: taskID]?.completedAt = Date(timeIntervalSince1970: 1_700_000_000)
            $0.recentlyCompletedTask = $0.tasks[id: taskID]
            $0.completedCelebrationIDs = [taskID]
        }

        await store.send(.undoCompleteTask) {
            $0.recentlyCompletedTask = nil
            $0.completedCelebrationIDs = []
            $0.tasks[id: taskID]?.isCompleted = false
            $0.tasks[id: taskID]?.completedAt = nil
        }
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .today).ids == [taskID])
    }

    @Test func deleteTaskRemovesFromList() async {
        var initialState = TaskListFeature.State()
        let taskID = UUID()
        initialState.tasks = [
            TaskListFeature.TaskItemState(
                id: taskID,
                title: "Task to delete",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false, scheduledForToday: false, sortOrder: 0, createdAt: Date()
            )
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.deleteTask = { _ in }
            $0.spotlightClient.deindexTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.taskDeleted(taskID)) {
            $0.tasks = []
        }
    }

    @Test func detailDeleteRoutesThroughSharedDeletePipeline() async {
        let taskID = UUID(0)
        var initialState = TaskListFeature.State()
        let task = makeTask(id: taskID, title: "Detail task", scheduledForToday: false, isCompleted: false, sortOrder: 0)
        initialState.tasks = [task]
        initialState.detail = TaskDetailFeature.State(from: task)
        initialState.selectedTaskID = taskID

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.deleteTask = { _ in }
            $0.spotlightClient.deindexTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.detail(.presented(.delegate(.taskDeleted(taskID)))))
        await store.receive(.taskDeleted(taskID)) {
            $0.recentlyDeletedTask = task
            $0.tasks = []
            $0.detail = nil
            $0.selectedTaskID = nil
        }
    }

    @Test func importedReminderUsesStableSyncID() {
        let reminder = ImportedReminder(
            externalID: "abc-123",
            title: "Buy milk",
            notes: nil,
            priority: .medium,
            calendarName: "Personal",
            dueDate: Date(timeIntervalSince1970: 1_700_000_000)
        )
        #expect(reminder.reminderSyncID == "reminder:abc-123")
        let dto = reminder.toTaskItemDTO(sortOrder: 5, syncId: reminder.reminderSyncID)
        #expect(dto.syncId == "reminder:abc-123")
        #expect(dto.sortOrder == 5)
        #expect(dto.dueDate != nil)
    }

    @Test func rapidMultiDeleteSoftDeletesAllTasksImmediately() async {
        let taskA = UUID(0)
        let taskB = UUID(1)
        var initialState = TaskListFeature.State()
        initialState.tasks = [
            makeTask(id: taskA, title: "Task A", scheduledForToday: false, isCompleted: false, sortOrder: 0),
            makeTask(id: taskB, title: "Task B", scheduledForToday: false, isCompleted: false, sortOrder: 1),
        ]

        let deletedIDs = LockIsolated<[UUID]>([])
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.deleteTask = { id in
                deletedIDs.withValue { $0.append(id) }
            }
            $0.spotlightClient.deindexTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.taskDeleted(taskA)) {
            $0.tasks = [initialState.tasks[id: taskB]!]
            $0.recentlyDeletedTask = initialState.tasks[id: taskA]
        }
        await store.send(.taskDeleted(taskB)) {
            $0.tasks = []
            $0.recentlyDeletedTask = initialState.tasks[id: taskB]
        }

        #expect(deletedIDs.value == [taskA, taskB])
    }

    @Test func undoRestoresOnlyMostRecentlyDeletedTask() async {
        let taskA = UUID(0)
        let taskB = UUID(1)
        var initialState = TaskListFeature.State()
        let itemA = makeTask(id: taskA, title: "Task A", scheduledForToday: false, isCompleted: false, sortOrder: 0)
        let itemB = makeTask(id: taskB, title: "Task B", scheduledForToday: false, isCompleted: false, sortOrder: 1)
        initialState.tasks = [itemA, itemB]

        let restoredDTO = LockIsolated<TaskItemDTO?>(nil)
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.deleteTask = { _ in }
            $0.persistenceClient.restoreTask = { dto in restoredDTO.setValue(dto) }
            $0.spotlightClient.deindexTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.taskDeleted(taskA))
        await store.send(.taskDeleted(taskB))
        await store.send(.undoDeleteTask) {
            $0.tasks = [itemB]
            $0.recentlyDeletedTask = nil
        }

        #expect(restoredDTO.value?.id == taskB)
        #expect(restoredDTO.value?.title == "Task B")
    }

    @Test func undoTimerExpiredDismissesOnlyMatchingBanner() async {
        let taskA = UUID(0)
        let taskB = UUID(1)
        var initialState = TaskListFeature.State()
        let itemA = makeTask(id: taskA, title: "Task A", scheduledForToday: false, isCompleted: false, sortOrder: 0)
        let itemB = makeTask(id: taskB, title: "Task B", scheduledForToday: false, isCompleted: false, sortOrder: 1)
        initialState.tasks = [itemA, itemB]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.deleteTask = { _ in }
            $0.spotlightClient.deindexTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.taskDeleted(taskA))
        await store.send(.taskDeleted(taskB))

        await store.send(.undoTimerExpired(taskA))

        #expect(store.state.recentlyDeletedTask?.id == taskB)

        await store.send(.undoTimerExpired(taskB)) {
            $0.recentlyDeletedTask = nil
        }
    }

    @Test func filterChangeUpdatesState() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.filterChanged(.completed)) {
            $0.filter = .completed
        }
    }

    // MARK: - Energy Levels

    @Test func newTaskDefaultsToDeepEnergyLevel() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_000_000)

        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        await store.send(.newTaskTitleChanged("Deep Work Task")) {
            $0.newTaskTitle = "Deep Work Task"
        }

        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(TaskListFeature.TaskItemState(
                id: testID,
                title: "Deep Work Task",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false,
                scheduledForToday: true,
                plannedDate: TaskPlanning.plannedDay(testDate),
                sortOrder: 0,
                createdAt: testDate
            ))
        }
    }

    @Test func energyLevelChangedUpdatesTask() async {
        var initialState = TaskListFeature.State()
        let taskID = UUID()
        initialState.tasks = [
            TaskListFeature.TaskItemState(
                id: taskID,
                title: "Flexible Task",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false, scheduledForToday: false, sortOrder: 0, createdAt: Date()
            )
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.fetchTask = { _ in basicTaskDTO(id: taskID, title: "Flexible Task") }
            $0.persistenceClient.saveTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.energyLevelChanged(taskID, .shallow)) {
            $0.tasks[id: taskID]?.energyLevel = .shallow
        }
    }

    @Test func energyFilterChangedUpdatesState() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.energyFilterChanged(.deep)) {
            $0.energyFilter = .deep
        }

        await store.send(.energyFilterChanged(.shallow)) {
            $0.energyFilter = .shallow
        }

        await store.send(.energyFilterChanged(.all)) {
            $0.energyFilter = .all
        }
    }

    @Test func defaultEnergyFilterIsAll() {
        let state = TaskListFeature.State()
        #expect(state.energyFilter == .all)
    }

    @Test func energyFilterCanBeChangedToAdmin() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.energyFilterChanged(.admin)) {
            $0.energyFilter = .admin
        }
    }

    // MARK: - Energy Grouping

    @Test func defaultGroupingIsFalse() {
        let state = TaskListFeature.State()
        #expect(state.isGroupedByEnergy == false)
    }

    @Test func defaultSuggestionDismissedIsFalse() {
        let state = TaskListFeature.State()
        #expect(state.energySuggestionDismissed == false)
    }

    @Test func groupByEnergyToggledEnablesGrouping() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.groupByEnergyToggled) {
            $0.isGroupedByEnergy = true
        }
    }

    @Test func groupByEnergyToggledTogglesBack() async {
        var initial = TaskListFeature.State()
        initial.isGroupedByEnergy = true

        let store = TestStore(initialState: initial) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.groupByEnergyToggled) {
            $0.isGroupedByEnergy = false
        }
    }

    @Test func energySuggestionDismissedSetsFlag() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.energySuggestionDismissed) {
            $0.energySuggestionDismissed = true
        }
    }

    @Test func energyLevelChangedThenChangedAgain() async {
        var initialState = TaskListFeature.State()
        let taskID = UUID()
        initialState.tasks = [
            TaskListFeature.TaskItemState(
                id: taskID,
                title: "Multi-Level Task",
                isCompleted: false,
                priority: .medium,
                energyLevel: .deep,
                estimatedPomodoros: 2,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false, scheduledForToday: false, sortOrder: 0, createdAt: Date()
            )
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.fetchTask = { _ in basicTaskDTO(id: taskID, title: "Multi-Level Task") }
            $0.persistenceClient.saveTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.energyLevelChanged(taskID, .admin)) {
            $0.tasks[id: taskID]?.energyLevel = .admin
        }

        await store.send(.energyLevelChanged(taskID, .deep)) {
            $0.tasks[id: taskID]?.energyLevel = .deep
        }
    }

    // MARK: - Recurrence Preservation (issue #178)

    @Test func completeTaskPreservesRecurrenceOnSave() async throws {
        let testDate = Date(timeIntervalSince1970: 1_700_000_000)
        let taskID = UUID()
        let fetchedTask = recurringTaskDTO(id: taskID)
        let savedTask = LockIsolated<TaskItemDTO?>(nil)

        var initialState = TaskListFeature.State()
        initialState.tasks = [recurringTaskState(id: taskID)]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.date = .constant(testDate)
            $0.persistenceClient.fetchTask = { _ in fetchedTask }
            $0.persistenceClient.saveTask = { savedTask.setValue($0) }
        }

        store.exhaustivity = .off

        await store.send(.taskCompleted(taskID))
        await store.receive(\.setTaskCompleted) {
            $0.tasks[id: taskID]?.isCompleted = true
            $0.tasks[id: taskID]?.completedAt = testDate
        }

        let saved = try #require(savedTask.value)
        #expect(saved.isCompleted == true)
        #expect(saved.recurrenceRule == RecurrencePreset.weekly.rawValue)
        #expect(saved.isRecurringTemplate == true)
    }

    @Test func completeTaskPreservesRecurrenceAfterReload() async {
        let testDate = Date(timeIntervalSince1970: 1_700_000_000)
        let taskID = UUID()
        let persistedTask = LockIsolated(recurringTaskDTO(id: taskID))

        var initialState = TaskListFeature.State()
        initialState.tasks = [recurringTaskState(id: taskID)]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.date = .constant(testDate)
            $0.persistenceClient.fetchTask = { _ in persistedTask.value }
            $0.persistenceClient.saveTask = { persistedTask.setValue($0) }
            $0.persistenceClient.fetchTasks = { [persistedTask] in [persistedTask.value] }
            $0.persistenceClient.generateRecurringTasks = { }
        }

        store.exhaustivity = .off

        await store.send(.taskCompleted(taskID))
        await store.receive(\.setTaskCompleted) {
            $0.tasks[id: taskID]?.isCompleted = true
            $0.tasks[id: taskID]?.completedAt = testDate
        }

        await store.send(.refresh) {
            $0.isLoading = true
        }

        let reloadedState = TaskListFeature.TaskItemState.from(persistedTask.value)
        await store.receive(.tasksLoaded([reloadedState])) {
            $0.tasks = IdentifiedArrayOf(uniqueElements: [reloadedState])
            $0.isLoading = false
            $0.hasLoadedData = true
        }

        #expect(persistedTask.value.recurrenceRule == RecurrencePreset.weekly.rawValue)
        #expect(persistedTask.value.isRecurringTemplate == true)
        #expect(store.state.tasks[id: taskID]?.recurrenceRule == RecurrencePreset.weekly.rawValue)
        #expect(store.state.tasks[id: taskID]?.isRecurringTemplate == true)
    }

    @Test func energyLevelChangedPreservesRecurrenceOnSave() async throws {
        let taskID = UUID()
        let fetchedTask = recurringTaskDTO(id: taskID)
        let savedTask = LockIsolated<TaskItemDTO?>(nil)

        var initialState = TaskListFeature.State()
        initialState.tasks = [recurringTaskState(id: taskID)]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { _ in fetchedTask }
            $0.persistenceClient.saveTask = { savedTask.setValue($0) }
        }

        store.exhaustivity = .off

        await store.send(.energyLevelChanged(taskID, .shallow)) {
            $0.tasks[id: taskID]?.energyLevel = .shallow
        }

        let saved = try #require(savedTask.value)
        #expect(saved.energyLevel == .shallow)
        #expect(saved.recurrenceRule == RecurrencePreset.weekly.rawValue)
        #expect(saved.isRecurringTemplate == true)
    }

    @Test func energyLevelChangedPreservesRecurrenceAfterReload() async {
        let taskID = UUID()
        let persistedTask = LockIsolated(recurringTaskDTO(id: taskID))

        var initialState = TaskListFeature.State()
        initialState.tasks = [recurringTaskState(id: taskID)]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { _ in persistedTask.value }
            $0.persistenceClient.saveTask = { persistedTask.setValue($0) }
            $0.persistenceClient.fetchTasks = { [persistedTask] in [persistedTask.value] }
            $0.persistenceClient.generateRecurringTasks = { }
        }

        store.exhaustivity = .off

        await store.send(.energyLevelChanged(taskID, .admin)) {
            $0.tasks[id: taskID]?.energyLevel = .admin
        }

        await store.send(.refresh) {
            $0.isLoading = true
        }

        let reloadedState = TaskListFeature.TaskItemState.from(persistedTask.value)
        await store.receive(.tasksLoaded([reloadedState])) {
            $0.tasks = IdentifiedArrayOf(uniqueElements: [reloadedState])
            $0.isLoading = false
            $0.hasLoadedData = true
        }

        #expect(persistedTask.value.recurrenceRule == RecurrencePreset.weekly.rawValue)
        #expect(persistedTask.value.isRecurringTemplate == true)
        #expect(store.state.tasks[id: taskID]?.recurrenceRule == RecurrencePreset.weekly.rawValue)
        #expect(store.state.tasks[id: taskID]?.isRecurringTemplate == true)
    }

    // MARK: - Issue #180: Plan-aware quick-add

    @Test func planQuickAddDefaultsTodayPlansToday() {
        let now = Date(timeIntervalSince1970: 1_700_000_000)
        let defaults = TaskListFeature.planQuickAddDefaults(for: .today, now: now)
        #expect(defaults.plannedDate == TaskPlanning.plannedDay(now))
        #expect(defaults.dueDate == nil)
    }

    @Test func planQuickAddDefaultsInboxLeavesTaskUnplanned() {
        let defaults = TaskListFeature.planQuickAddDefaults(for: .inbox)
        #expect(defaults.plannedDate == nil)
        #expect(defaults.dueDate == nil)
    }

    @Test func planQuickAddDefaultsUpcomingPlansTomorrowWithoutDeadline() {
        // S5 (#991): quick add from Upcoming inherits a planned date, no due date.
        let now = Date(timeIntervalSince1970: 1_700_000_000)
        let defaults = TaskListFeature.planQuickAddDefaults(for: .upcoming, now: now)
        #expect(defaults.plannedDate == TaskPlanning.tomorrow(from: now))
        #expect(defaults.dueDate == nil)
    }

    // MARK: - Issue #991 S2: unified «Hoy» rule in the Plan filters

    private func plannedTaskState(id: UUID, plannedDate: Date?) -> TaskListFeature.TaskItemState {
        var task = TaskListFeature.TaskItemState(
            id: id,
            title: "Planned Task",
            isCompleted: false,
            priority: .none,
            energyLevel: .deep,
            estimatedPomodoros: 1,
            completedPomodoros: 0,
            subtaskProgress: .init(completed: 0, total: 0),
            recurrenceRule: nil,
            isRecurringTemplate: false,
            scheduledForToday: false,
            sortOrder: 0,
            createdAt: Date(timeIntervalSince1970: 1_690_000_000)
        )
        task.plannedDate = plannedDate
        return task
    }

    @Test func planFilteredTasksPostponedPlanStaysInToday() {
        let cal = Calendar.current
        let today = cal.startOfDay(for: Date(timeIntervalSince1970: 1_700_000_000))
        let yesterday = cal.date(byAdding: .day, value: -1, to: today)!
        var task = plannedTaskState(id: UUID(1), plannedDate: nil)
        task.plannedDate = yesterday
        task.scheduledForToday = true
        let tasks = IdentifiedArrayOf(uniqueElements: [task])

        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .today, now: today).count == 1)
        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .inbox, now: today).isEmpty)
        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .upcoming, now: today).isEmpty)
    }

    @Test func planFilteredTasksFuturePlanLandsInUpcoming() {
        let cal = Calendar.current
        let today = cal.startOfDay(for: Date(timeIntervalSince1970: 1_700_000_000))
        let later = cal.date(byAdding: .day, value: 3, to: today)!
        var task = plannedTaskState(id: UUID(1), plannedDate: nil)
        task.plannedDate = later
        let tasks = IdentifiedArrayOf(uniqueElements: [task])

        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .upcoming, now: today).count == 1)
        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .today, now: today).isEmpty)
        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .inbox, now: today).isEmpty)
    }

    @Test func planFilteredTasksNoDatesLandsInInbox() {
        let today = Date(timeIntervalSince1970: 1_700_000_000)
        let task = plannedTaskState(id: UUID(1), plannedDate: nil)
        let tasks = IdentifiedArrayOf(uniqueElements: [task])

        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .inbox, now: today).count == 1)
        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .today, now: today).isEmpty)
    }

    @Test func addTaskInInboxFilterStaysInInbox() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_700_000_000)
        var initialState = TaskListFeature.State()
        initialState.selectedPlanFilter = .inbox

        let savedTask = LockIsolated<TaskItemDTO?>(nil)
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.saveTask = { savedTask.setValue($0) }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        await store.send(.newTaskTitleChanged("Inbox task")) {
            $0.newTaskTitle = "Inbox task"
        }

        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(makeTask(
                id: testID,
                title: "Inbox task",
                scheduledForToday: false,
                isCompleted: false,
                sortOrder: 0
            ))
        }

        let saved = savedTask.value
        #expect(saved?.scheduledForToday == false)
        #expect(saved?.dueDate == nil)
        #expect(saved?.plannedDate == nil, "inbox quick-add stays unplanned (S5)")
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .inbox, now: testDate).ids == [testID])
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .today, now: testDate).isEmpty)
    }

    @Test func addTaskInUpcomingFilterPlansTomorrowAndAppearsInUpcoming() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_700_000_000)
        let tomorrow = Calendar.current.date(byAdding: .day, value: 1, to: Calendar.current.startOfDay(for: testDate))!
        var initialState = TaskListFeature.State()
        initialState.selectedPlanFilter = .upcoming

        let savedTask = LockIsolated<TaskItemDTO?>(nil)
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.saveTask = { savedTask.setValue($0) }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        await store.send(.newTaskTitleChanged("Upcoming task")) {
            $0.newTaskTitle = "Upcoming task"
        }

        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(makeTask(
                id: testID,
                title: "Upcoming task",
                scheduledForToday: false,
                isCompleted: false,
                sortOrder: 0,
                plannedDate: tomorrow
            ))
        }

        let saved = savedTask.value
        #expect(saved?.scheduledForToday == false, "a future plan derives flag = false")
        #expect(saved?.plannedDate == tomorrow, "S5: Upcoming quick-add plans tomorrow")
        #expect(saved?.dueDate == nil, "S5: no deadline is invented anymore")
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .upcoming, now: testDate).ids == [testID])
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .inbox, now: testDate).isEmpty)
    }

    // MARK: - Issue #991: planned-date persistence keeps every field (issue #178 class)

    @Test func taskPlannedDateChangedPersistsFullFidelity() async {
        let testID = UUID(3)
        let testDate = Date(timeIntervalSince1970: 1_700_000_000)
        let friday = Calendar.current.date(byAdding: .day, value: 3, to: Calendar.current.startOfDay(for: testDate))!
        var initial = TaskListFeature.State()
        initial.tasks = IdentifiedArrayOf(uniqueElements: [plannedTaskState(id: testID, plannedDate: nil)])

        // A row that already carries completion + recurrence + sync metadata —
        // a partial DTO rebuild would wipe them (issue #178 class).
        let complete = TaskItemDTO(
            id: testID,
            title: "Planned Task",
            isCompleted: false,
            energyLevel: .deep,
            recurrenceRule: RecurrencePreset.weekly.rawValue,
            completedAt: testDate,
            createdAt: testDate,
            syncId: "sync-123",
            serverId: 42,
            syncedAt: testDate
        )
        let savedDTO = LockIsolated<TaskItemDTO?>(nil)
        let store = TestStore(initialState: initial) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { _ in complete }
            $0.persistenceClient.saveTask = { savedDTO.setValue($0) }
            $0.date = .constant(testDate)
        }

        store.exhaustivity = .off
        await store.send(.taskPlannedDateChanged(testID, friday))

        let saved = try! #require(savedDTO.value, "saveTask must be called with the full DTO")
        #expect(saved.plannedDate == TaskPlanning.plannedDay(friday))
        #expect(saved.scheduledForToday == false, "a future plan derives flag = false")
        // Full fidelity: nothing else is touched by the planning write.
        #expect(saved.recurrenceRule == RecurrencePreset.weekly.rawValue)
        #expect(saved.completedAt == testDate)
        #expect(saved.syncId == "sync-123")
        #expect(saved.serverId == 42)
        #expect(saved.isDirty == true, "the row re-marks dirty for sync")
    }

    @Test func todayToggleWritesPlannedDayAndDerivedFlag() async {
        let testID = UUID(4)
        let testDate = Date(timeIntervalSince1970: 1_700_000_000)
        var initial = TaskListFeature.State()
        initial.tasks = IdentifiedArrayOf(uniqueElements: [plannedTaskState(id: testID, plannedDate: nil)])

        let complete = basicTaskDTO(id: testID)
        let savedDTO = LockIsolated<TaskItemDTO?>(nil)
        let store = TestStore(initialState: initial) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { _ in complete }
            $0.persistenceClient.saveTask = { savedDTO.setValue($0) }
            $0.date = .constant(testDate)
        }

        store.exhaustivity = .off
        await store.send(.taskScheduledForToday(testID, true))

        let saved = try! #require(savedDTO.value, "saveTask must be called")
        #expect(saved.plannedDate == TaskPlanning.plannedDay(testDate))
        #expect(saved.scheduledForToday == true, "today's plan derives flag = true")
    }

    @Test func addTaskInCompletedFilterDoesNotAutoComplete() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_700_000_000)
        var initialState = TaskListFeature.State()
        initialState.selectedPlanFilter = .completed

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        await store.send(.newTaskTitleChanged("New active task")) {
            $0.newTaskTitle = "New active task"
        }

        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(makeTask(
                id: testID,
                title: "New active task",
                scheduledForToday: false,
                isCompleted: false,
                sortOrder: 0
            ))
        }

        #expect(store.state.tasks[id: testID]?.isCompleted == false)
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .completed, now: testDate).isEmpty)
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .inbox, now: testDate).ids == [testID])
    }

    // MARK: - Issue #181: PRO recurrence gate from list

    @Test func recurrenceChangedByFreeUserShowsPaywall() async {
        let taskID = UUID()
        var initialState = TaskListFeature.State()
        initialState.isProUser = false
        initialState.tasks = [
            makeTask(id: taskID, title: "Task", scheduledForToday: true, isCompleted: false, sortOrder: 0)
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { _ in basicTaskDTO(id: taskID) }
            $0.persistenceClient.saveTask = { _ in }
        }

        await store.send(.recurrenceChanged(taskID, RecurrencePreset.weekly.rawValue))
        await store.receive(.delegate(.showPaywall))
        #expect(store.state.tasks[id: taskID]?.recurrenceRule == nil)
    }

    @Test func recurrenceChangedByProUserPersists() async {
        let taskID = UUID()
        let savedTask = LockIsolated<TaskItemDTO?>(nil)
        var initialState = TaskListFeature.State()
        initialState.isProUser = true
        initialState.tasks = [
            makeTask(id: taskID, title: "Task", scheduledForToday: true, isCompleted: false, sortOrder: 0)
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { _ in basicTaskDTO(id: taskID) }
            $0.persistenceClient.saveTask = { savedTask.setValue($0) }
        }

        store.exhaustivity = .off

        await store.send(.recurrenceChanged(taskID, RecurrencePreset.weekly.rawValue)) {
            $0.tasks[id: taskID]?.recurrenceRule = RecurrencePreset.weekly.rawValue
            $0.tasks[id: taskID]?.isRecurringTemplate = true
        }

        let saved = savedTask.value
        #expect(saved?.recurrenceRule == RecurrencePreset.weekly.rawValue)
        #expect(saved?.isRecurringTemplate == true)
    }

    @Test func freeUserCanRemoveRecurrenceFromList() async {
        let taskID = UUID()
        let savedTask = LockIsolated<TaskItemDTO?>(nil)
        var initialState = TaskListFeature.State()
        initialState.isProUser = false
        initialState.tasks = [
            makeTask(
                id: taskID,
                title: "Recurring",
                scheduledForToday: true,
                isCompleted: false,
                sortOrder: 0
            )
        ]
        initialState.tasks[id: taskID]?.recurrenceRule = RecurrencePreset.weekly.rawValue
        initialState.tasks[id: taskID]?.isRecurringTemplate = true

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { _ in
                recurringTaskDTO(id: taskID)
            }
            $0.persistenceClient.saveTask = { savedTask.setValue($0) }
        }

        store.exhaustivity = .off

        await store.send(.recurrenceChanged(taskID, nil)) {
            $0.tasks[id: taskID]?.recurrenceRule = nil
            $0.tasks[id: taskID]?.isRecurringTemplate = false
        }

        #expect(savedTask.value?.recurrenceRule == nil)
        #expect(savedTask.value?.isRecurringTemplate == false)
    }

    @Test func paywallRequestedForwardsToDelegate() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        }

        await store.send(.paywallRequested)
        await store.receive(.delegate(.showPaywall))
    }

    // MARK: - Issue #216 / #218: Free-tier active task limit

    @Test("Free user at the active limit is redirected to paywall on the next add")
    func freeUserFourthActiveTaskShowsPaywall() async {
        let limit = TaskListFeature.freeActiveTaskLimit
        var initialState = TaskListFeature.State()
        initialState.isProUser = false
        initialState.tasks = IdentifiedArrayOf(uniqueElements: (0..<limit).map { index in
            makeTask(id: UUID(index), title: "Task \(index)", scheduledForToday: true, isCompleted: false, sortOrder: index)
        })
        initialState.newTaskTitle = "Fourth task"

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in
                Issue.record("Free user at limit must not persist a 4th active task")
            }
        }

        // Captures from outside the composer arrive with it closed: the blocked
        // title must still end up on screen (#1159).
        await store.send(.addTaskTapped) {
            $0.isNewTaskComposerPresented = true
        }
        await store.receive(.delegate(.showTaskLimitPaywall))
        #expect(store.state.tasks.count == limit)
        #expect(store.state.newTaskTitle == "Fourth task")
    }

    @Test("Adding a task leaves the composer as it was (#1159)", arguments: [true, false])
    func addingTaskKeepsComposerPresentation(isPresented: Bool) async {
        var initialState = TaskListFeature.State()
        initialState.isNewTaskComposerPresented = isPresented
        initialState.newTaskTitle = "Buy bread"

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(UUID(0))
            $0.date = .constant(Date(timeIntervalSince1970: 1_000_000))
        }
        store.exhaustivity = .off

        await store.send(.addTaskTapped)
        #expect(store.state.tasks.count == 1)
        #expect(store.state.newTaskTitle.isEmpty)
        #expect(store.state.isNewTaskComposerPresented == isPresented)
    }

    @Test("The free-limit hint appears only within two tasks of the cap (#1130)")
    func freeTasksLeftHintOnlyNearTheCap() {
        let limit = TaskListFeature.freeActiveTaskLimit
        func state(active: Int, pro: Bool = false) -> TaskListFeature.State {
            var state = TaskListFeature.State()
            state.isProUser = pro
            state.tasks = IdentifiedArrayOf(uniqueElements: (0..<active).map { index in
                makeTask(id: UUID(index), title: "Task \(index)", scheduledForToday: true, isCompleted: false, sortOrder: index)
            })
            return state
        }

        #expect(state(active: 0).freeTasksLeftHint == nil)
        #expect(state(active: limit - 3).freeTasksLeftHint == nil)
        #expect(state(active: limit - 2).freeTasksLeftHint == 2)
        #expect(state(active: limit - 1).freeTasksLeftHint == 1)
        #expect(state(active: limit).freeTasksLeftHint == 0)
        #expect(state(active: limit, pro: true).freeTasksLeftHint == nil)
    }

    @Test("Free user under the active limit can still add a task")
    func freeUserUnderLimitCanAddTask() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_000_000)
        var initialState = TaskListFeature.State()
        initialState.isProUser = false
        initialState.tasks = [
            makeTask(id: UUID(1), title: "A", scheduledForToday: true, isCompleted: false, sortOrder: 0),
            makeTask(id: UUID(2), title: "B", scheduledForToday: true, isCompleted: false, sortOrder: 1),
        ]
        initialState.newTaskTitle = "Third task"

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }
        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(TaskListFeature.TaskItemState(
                id: testID,
                title: "Third task",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false,
                scheduledForToday: true,
                sortOrder: 2,
                createdAt: testDate
            ))
        }
        #expect(store.state.tasks.count == 3)
    }

    @Test("Completed tasks do not count toward free active limit")
    func freeUserCompletedTasksDoNotCountTowardLimit() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_000_000)
        var initialState = TaskListFeature.State()
        initialState.isProUser = false
        initialState.tasks = [
            makeTask(id: UUID(1), title: "Done 1", scheduledForToday: true, isCompleted: true, sortOrder: 0),
            makeTask(id: UUID(2), title: "Done 2", scheduledForToday: true, isCompleted: true, sortOrder: 1),
            makeTask(id: UUID(3), title: "Done 3", scheduledForToday: true, isCompleted: true, sortOrder: 2),
            makeTask(id: UUID(4), title: "Active", scheduledForToday: true, isCompleted: false, sortOrder: 3),
        ]
        initialState.newTaskTitle = "Still allowed"

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }
        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(TaskListFeature.TaskItemState(
                id: testID,
                title: "Still allowed",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false,
                scheduledForToday: true,
                sortOrder: 4,
                createdAt: testDate
            ))
        }
        #expect(store.state.tasks.filter { !$0.isCompleted && !$0.isRecurringTemplate }.count == 2)
    }

    @Test("Pro user can create more than 3 active tasks")
    func proUserExceedsFreeActiveLimit() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_000_000)
        var initialState = TaskListFeature.State()
        initialState.isProUser = true
        initialState.tasks = [
            makeTask(id: UUID(1), title: "A", scheduledForToday: true, isCompleted: false, sortOrder: 0),
            makeTask(id: UUID(2), title: "B", scheduledForToday: true, isCompleted: false, sortOrder: 1),
            makeTask(id: UUID(3), title: "C", scheduledForToday: true, isCompleted: false, sortOrder: 2),
        ]
        initialState.newTaskTitle = "Fourth pro task"

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }
        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(TaskListFeature.TaskItemState(
                id: testID,
                title: "Fourth pro task",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false,
                scheduledForToday: true,
                sortOrder: 3,
                createdAt: testDate
            ))
        }
        #expect(store.state.tasks.count == 4)
    }

    @Test("Recurring templates do not count toward free active limit")
    func freeUserRecurringTemplatesDoNotCountTowardLimit() async {
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_000_000)
        var initialState = TaskListFeature.State()
        initialState.isProUser = false
        var template = makeTask(id: UUID(1), title: "Template", scheduledForToday: false, isCompleted: false, sortOrder: 0)
        template = TaskListFeature.TaskItemState(
            id: template.id,
            title: template.title,
            isCompleted: false,
            priority: .none,
            energyLevel: .deep,
            estimatedPomodoros: 1,
            completedPomodoros: 0,
            subtaskProgress: .init(completed: 0, total: 0),
            recurrenceRule: RecurrencePreset.weekly.rawValue,
            isRecurringTemplate: true,
            scheduledForToday: false,
            sortOrder: 0,
            createdAt: Date(timeIntervalSince1970: 1_000_000)
        )
        initialState.tasks = [
            template,
            makeTask(id: UUID(2), title: "A", scheduledForToday: true, isCompleted: false, sortOrder: 1),
            makeTask(id: UUID(3), title: "B", scheduledForToday: true, isCompleted: false, sortOrder: 2),
        ]
        initialState.newTaskTitle = "Third real task"

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }
        store.exhaustivity = .off

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(TaskListFeature.TaskItemState(
                id: testID,
                title: "Third real task",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false,
                scheduledForToday: true,
                sortOrder: 3,
                createdAt: testDate
            ))
        }
        #expect(store.state.tasks.filter { !$0.isCompleted && !$0.isRecurringTemplate }.count == 3)
    }

    // MARK: - Issue #179: Filtered plan reorder

    // MARK: - Issue #182: Upcoming includes all future dues

    @Test func planFilteredTasksUpcomingIncludesDueBeyondSevenDays() {
        let now = Date(timeIntervalSince1970: 1_700_000_000)
        let cal = Calendar.current
        let dueInTenDays = cal.date(byAdding: .day, value: 10, to: cal.startOfDay(for: now))!
        let taskID = UUID(0)

        let tasks: IdentifiedArrayOf<TaskListFeature.TaskItemState> = [
            makeTask(
                id: taskID,
                title: "Far future",
                scheduledForToday: false,
                isCompleted: false,
                sortOrder: 0,
                dueDate: dueInTenDays
            ),
        ]

        let upcoming = TaskListFeature.planFilteredTasks(tasks, filter: .upcoming, now: now)
        #expect(upcoming.ids == [taskID])
        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .today, now: now).isEmpty)
        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .inbox, now: now).isEmpty)
    }

    @Test func planFilteredTasksUpcomingStillIncludesDueWithinSevenDays() {
        let now = Date(timeIntervalSince1970: 1_700_000_000)
        let cal = Calendar.current
        let dueInThreeDays = cal.date(byAdding: .day, value: 3, to: cal.startOfDay(for: now))!
        let taskID = UUID(0)

        let tasks: IdentifiedArrayOf<TaskListFeature.TaskItemState> = [
            makeTask(
                id: taskID,
                title: "Soon",
                scheduledForToday: false,
                isCompleted: false,
                sortOrder: 0,
                dueDate: dueInThreeDays
            ),
        ]

        #expect(TaskListFeature.planFilteredTasks(tasks, filter: .upcoming, now: now).ids == [taskID])
    }

    @Test func everyIncompleteTaskAppearsInExactlyOneActivePlanList() {
        let now = Date(timeIntervalSince1970: 1_700_000_000)
        let cal = Calendar.current
        let startOfToday = cal.startOfDay(for: now)
        let tomorrow = cal.date(byAdding: .day, value: 1, to: startOfToday)!
        let dueInTenDays = cal.date(byAdding: .day, value: 10, to: startOfToday)!
        let yesterday = cal.date(byAdding: .day, value: -1, to: startOfToday)!

        let scenarios: [TaskListFeature.TaskItemState] = [
            makeTask(id: UUID(0), title: "Inbox", scheduledForToday: false, isCompleted: false, sortOrder: 0),
            makeTask(id: UUID(1), title: "Scheduled today", scheduledForToday: true, isCompleted: false, sortOrder: 1),
            makeTask(id: UUID(2), title: "Due today", scheduledForToday: false, isCompleted: false, sortOrder: 2, dueDate: startOfToday),
            makeTask(id: UUID(3), title: "Overdue", scheduledForToday: false, isCompleted: false, sortOrder: 3, dueDate: yesterday),
            makeTask(id: UUID(4), title: "Due tomorrow", scheduledForToday: false, isCompleted: false, sortOrder: 4, dueDate: tomorrow),
            makeTask(id: UUID(5), title: "Due in 10 days", scheduledForToday: false, isCompleted: false, sortOrder: 5, dueDate: dueInTenDays),
            makeTask(
                id: UUID(6),
                title: "Scheduled today with far due",
                scheduledForToday: true,
                isCompleted: false,
                sortOrder: 6,
                dueDate: dueInTenDays
            ),
        ]

        for task in scenarios {
            let tasks = IdentifiedArrayOf<TaskListFeature.TaskItemState>(uniqueElements: [task])
            let activeFilters = PlanFilter.allCases.filter { filter in
                filter != .completed && !TaskListFeature.planFilteredTasks(tasks, filter: filter, now: now).isEmpty
            }
            #expect(activeFilters.count == 1, "Task '\(task.title)' should appear in exactly one active list, got \(activeFilters)")
        }
    }

    @Test func planFilteredTasksExcludesRecurringTemplates() {
        let templateID = UUID(0)
        let instanceID = UUID(1)
        let now = Date(timeIntervalSince1970: 1_700_000_000)

        var template = makeTask(id: templateID, title: "Template", scheduledForToday: true, isCompleted: false, sortOrder: 0)
        template.isRecurringTemplate = true
        template.recurrenceRule = RecurrencePreset.weekly.rawValue
        let instance = makeTask(id: instanceID, title: "Instance", scheduledForToday: true, isCompleted: false, sortOrder: 1)

        let tasks = IdentifiedArrayOf(uniqueElements: [template, instance])
        let today = TaskListFeature.planFilteredTasks(tasks, filter: .today, now: now)
        #expect(today.ids == [instanceID])
        #expect(!today.ids.contains(templateID))
    }

    @Test func planFilteredTasksInboxExcludesTodayAndCompleted() {
        let inboxID = UUID(0)
        let todayID = UUID(1)
        let completedID = UUID(2)

        let tasks: IdentifiedArrayOf<TaskListFeature.TaskItemState> = [
            makeTask(id: inboxID, title: "Inbox", scheduledForToday: false, isCompleted: false, sortOrder: 0),
            makeTask(id: todayID, title: "Today", scheduledForToday: true, isCompleted: false, sortOrder: 1),
            makeTask(id: completedID, title: "Done", scheduledForToday: false, isCompleted: true, sortOrder: 2),
        ]

        let filtered = TaskListFeature.planFilteredTasks(tasks, filter: .inbox)

        #expect(filtered.ids == [inboxID])
    }

    @Test func reorderInInboxMovesOnlyVisibleTasks() async {
        let inboxA = UUID(0)
        let todayB = UUID(1)
        let inboxC = UUID(2)
        let inboxD = UUID(3)

        var initialState = TaskListFeature.State()
        initialState.selectedPlanFilter = .inbox
        initialState.tasks = [
            makeTask(id: inboxA, title: "Inbox A", scheduledForToday: false, isCompleted: false, sortOrder: 0),
            makeTask(id: todayB, title: "Today B", scheduledForToday: true, isCompleted: false, sortOrder: 1),
            makeTask(id: inboxC, title: "Inbox C", scheduledForToday: false, isCompleted: false, sortOrder: 2),
            makeTask(id: inboxD, title: "Inbox D", scheduledForToday: false, isCompleted: false, sortOrder: 3),
        ]

        let savedOrder = LockIsolated<[(id: UUID, sortOrder: Int)]>([])
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTaskOrder = { order in savedOrder.setValue(order) }
            $0.date = .constant(Date(timeIntervalSince1970: 1_700_000_000))
        }

        store.exhaustivity = .off

        // Inbox shows [A, C, D]; A goes after C.
        await store.send(.planTasksReordered([inboxC, inboxA, inboxD])) {
            $0.tasks[id: inboxC]?.sortOrder = 0
            $0.tasks[id: inboxA]?.sortOrder = 2
            $0.tasks[id: inboxD]?.sortOrder = 3
            $0.tasks[id: todayB]?.sortOrder = 1
            $0.tasks.sort { $0.sortOrder < $1.sortOrder }
        }

        let expectedOrder: [(UUID, Int)] = [
            (inboxC, 0),
            (todayB, 1),
            (inboxA, 2),
            (inboxD, 3),
        ]
        #expect(savedOrder.value.map { ($0.id, $0.sortOrder) }.elementsEqual(expectedOrder) { $0.0 == $1.0 && $0.1 == $1.1 })
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .inbox).ids == [inboxC, inboxA, inboxD])
    }

    @Test func reorderInTodayPreservesOtherTasks() async {
        let todayA = UUID(0)
        let inboxB = UUID(1)
        let todayC = UUID(2)

        var initialState = TaskListFeature.State()
        initialState.selectedPlanFilter = .today
        initialState.tasks = [
            makeTask(id: todayA, title: "Today A", scheduledForToday: true, isCompleted: false, sortOrder: 0),
            makeTask(id: inboxB, title: "Inbox B", scheduledForToday: false, isCompleted: false, sortOrder: 1),
            makeTask(id: todayC, title: "Today C", scheduledForToday: true, isCompleted: false, sortOrder: 2),
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTaskOrder = { _ in }
            $0.date = .constant(Date(timeIntervalSince1970: 1_700_000_000))
        }

        store.exhaustivity = .off

        // Today shows [A, C]; A goes last.
        await store.send(.planTasksReordered([todayC, todayA])) {
            $0.tasks[id: todayC]?.sortOrder = 0
            $0.tasks[id: todayA]?.sortOrder = 2
            $0.tasks[id: inboxB]?.sortOrder = 1
            $0.tasks.sort { $0.sortOrder < $1.sortOrder }
        }

        #expect(store.state.tasks[id: inboxB]?.sortOrder == 1)
        #expect(TaskListFeature.planFilteredTasks(store.state.tasks, filter: .today).ids == [todayC, todayA])
    }

    @Test("sortedPlanTasks orders by priority high to none (#185)")
    func sortedPlanTasksByPriority() {
        let tasks = IdentifiedArrayOf(uniqueElements: [
            makeTask(id: UUID(0), title: "Low", scheduledForToday: false, isCompleted: false, sortOrder: 0, priority: .low),
            makeTask(id: UUID(1), title: "High", scheduledForToday: false, isCompleted: false, sortOrder: 1, priority: .high),
            makeTask(id: UUID(2), title: "None", scheduledForToday: false, isCompleted: false, sortOrder: 2, priority: .none),
        ])
        let sorted = TaskListFeature.sortedPlanTasks(tasks, filter: .inbox, sortOrder: .priority)
        #expect(sorted.map(\.title) == ["High", "Low", "None"])
    }

    @Test("sortedPlanTasks keeps custom sortOrder (#185)")
    func sortedPlanTasksCustomOrder() {
        let tasks = IdentifiedArrayOf(uniqueElements: [
            makeTask(id: UUID(0), title: "B", scheduledForToday: false, isCompleted: false, sortOrder: 1),
            makeTask(id: UUID(1), title: "A", scheduledForToday: false, isCompleted: false, sortOrder: 0),
        ])
        let sorted = TaskListFeature.sortedPlanTasks(tasks, filter: .inbox, sortOrder: .custom)
        #expect(sorted.map(\.title) == ["A", "B"])
    }

    @Test("sortedPlanTasks puts nil due dates last (#185)")
    func sortedPlanTasksByDueDate() {
        let early = Date(timeIntervalSince1970: 1_000)
        let late = Date(timeIntervalSince1970: 2_000)
        let tasks = IdentifiedArrayOf(uniqueElements: [
            makeTask(id: UUID(0), title: "No due", scheduledForToday: false, isCompleted: false, sortOrder: 0),
            makeTask(id: UUID(1), title: "Late", scheduledForToday: false, isCompleted: false, sortOrder: 1, dueDate: late),
            makeTask(id: UUID(2), title: "Early", scheduledForToday: false, isCompleted: false, sortOrder: 2, dueDate: early),
        ])
        let sorted = TaskListFeature.sortedPlanTasks(tasks, filter: .inbox, sortOrder: .dueDate)
        #expect(sorted.map(\.title) == ["Early", "Late", "No due"])
    }

    private struct UpcomingOrderFixture: Decodable {
        struct Order: Decodable {
            struct Item: Decodable {
                let name: String
                let planned: Int?
                let due: Int?
                let sortOrder: Int
            }

            let tasks: [Item]
            let expected: [String]
        }

        let upcomingOrder: Order
    }

    /// The table Android and web assert too, resolved from this file's location.
    private static func upcomingOrderFixture() throws -> UpcomingOrderFixture.Order {
        let url = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // Tests/TaskFeatureTests
            .deletingLastPathComponent() // Tests
            .deletingLastPathComponent() // ios
            .deletingLastPathComponent() // repo root
            .appendingPathComponent("contracts/fixtures/task-planning-cases-991.json")
        return try JSONDecoder().decode(UpcomingOrderFixture.self, from: Data(contentsOf: url)).upcomingOrder
    }

    @Test("Upcoming goes by date whatever the chosen sort (#1024)", arguments: TaskListFeature.SortOrder.allCases)
    func upcomingGoesByDate(sortOrder: TaskListFeature.SortOrder) throws {
        let fixture = try Self.upcomingOrderFixture()
        let now = Date()
        func day(_ offset: Int?) -> Date? {
            offset.flatMap { Calendar.current.date(byAdding: .day, value: $0, to: now) }
                .map { TaskPlanning.plannedDay($0) }
        }
        let tasks = IdentifiedArrayOf(uniqueElements: fixture.tasks.enumerated().map { index, item in
            makeTask(
                id: UUID(index), title: item.name, scheduledForToday: false, isCompleted: false,
                sortOrder: item.sortOrder, dueDate: day(item.due), plannedDate: day(item.planned)
            )
        })

        let upcoming = TaskListFeature.planFilteredTasks(tasks, filter: .upcoming, now: now)
        let sorted = TaskListFeature.sortedPlanTasks(upcoming, filter: .upcoming, sortOrder: sortOrder)
        #expect(sorted.map(\.title) == fixture.expected)
    }

    @Test("A row shows a future deadline, as on Mac and Android (#1024)")
    @MainActor
    func rowShowsFutureDeadline() {
        func day(_ offset: Int) -> Date {
            TaskPlanning.plannedDay(Calendar.current.date(byAdding: .day, value: offset, to: Date())!)
        }
        func chip(planned: Date? = nil, due: Date? = nil, today: Bool = false, completed: Bool = false) -> String? {
            let task = makeTask(
                id: UUID(0), title: "Report", scheduledForToday: today, isCompleted: completed,
                sortOrder: 0, dueDate: due, plannedDate: planned
            )
            return TaskRow(task: task, onTap: {}, onComplete: {}, onStartFocus: {}).chipData?.0
        }
        let deadline = taskDueValueText(day(5))

        #expect(chip(due: day(5)) == deadline)
        #expect(chip(planned: day(5), due: day(5)) == deadline, "same day: one date, the deadline")
        #expect(chip(planned: day(0), due: day(5), today: true) == deadline, "in Today")
        #expect(chip(planned: day(2), due: day(5))?.hasSuffix("· \(deadline)") == true, "plan first")
        #expect(chip(planned: day(5))?.contains(deadline) == false)
        #expect(chip(due: day(0)) == String(localized: "Due today"))
        #expect(chip(due: day(-1)) == String(localized: "Overdue"))
        #expect(chip(due: day(5), completed: true) == EnergyLevel.deep.displayName)
    }

    @Test("addTask save failure rolls back optimistic row (#189)")
    func addTaskSaveFailureRollsBack() async {
        struct TestError: Error {}
        let testID = UUID(0)
        let testDate = Date(timeIntervalSince1970: 1_000_000)

        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in throw TestError() }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        await store.send(.newTaskTitleChanged("Buy groceries")) {
            $0.newTaskTitle = "Buy groceries"
        }

        await store.send(.addTaskTapped) {
            $0.newTaskTitle = ""
            $0.tasks.append(TaskListFeature.TaskItemState(
                id: testID,
                title: "Buy groceries",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false,
                scheduledForToday: true,
                plannedDate: TaskPlanning.plannedDay(testDate),
                sortOrder: 0,
                createdAt: testDate
            ))
        }

        await store.receive(\.mutationFailed) {
            $0.tasks = []
            $0.newTaskTitle = "Buy groceries"
            $0.isNewTaskComposerPresented = true
            $0.mutationError = TestError().localizedDescription
        }
    }

    @Test("completeTask save failure restores completion state (#189)")
    func completeTaskSaveFailureRollsBack() async {
        struct TestError: Error {}
        let testDate = Date(timeIntervalSince1970: 1_700_000_000)
        let taskID = UUID(1)
        var initialState = TaskListFeature.State()
        initialState.tasks = [
            TaskListFeature.TaskItemState(
                id: taskID,
                title: "Task",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false,
                scheduledForToday: true,
                sortOrder: 0,
                createdAt: Date()
            )
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.date = .constant(testDate)
            $0.persistenceClient.fetchTask = { _ in basicTaskDTO(id: taskID) }
            $0.persistenceClient.saveTask = { _ in throw TestError() }
        }

        store.exhaustivity = .off

        await store.send(.taskCompleted(taskID))

        await store.receive(\.setTaskCompleted) {
            $0.tasks[id: taskID]?.isCompleted = true
            $0.tasks[id: taskID]?.completedAt = testDate
            $0.recentlyCompletedTask = $0.tasks[id: taskID]
        }

        await store.receive(\.mutationFailed) {
            $0.tasks[id: taskID]?.isCompleted = false
            $0.tasks[id: taskID]?.completedAt = nil
            $0.recentlyCompletedTask = nil
            $0.mutationError = TestError().localizedDescription
        }
    }

    @Test("deleteTask save failure restores task and undo banner (#189)")
    func deleteTaskSaveFailureRollsBack() async {
        struct TestError: Error {}
        let taskID = UUID(2)
        let task = TaskListFeature.TaskItemState(
            id: taskID,
            title: "Gone?",
            isCompleted: false,
            priority: .none,
            energyLevel: .deep,
            estimatedPomodoros: 1,
            completedPomodoros: 0,
            subtaskProgress: .init(completed: 0, total: 0),
            recurrenceRule: nil,
            isRecurringTemplate: false,
            scheduledForToday: true,
            sortOrder: 0,
            createdAt: Date()
        )
        var initialState = TaskListFeature.State()
        initialState.tasks = [task]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.deleteTask = { _ in throw TestError() }
            $0.spotlightClient.deindexTask = { _ in }
        }

        store.exhaustivity = .off
        await store.send(.taskDeleted(taskID)) {
            $0.recentlyDeletedTask = task
            $0.tasks = []
        }

        await store.receive(\.mutationFailed) {
            $0.tasks = [task]
            $0.recentlyDeletedTask = task
            $0.mutationError = TestError().localizedDescription
        }
    }

    @Test("new task request opens the inline composer without presenting a sheet")
    func newTaskRequestOpensComposer() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        }

        await store.send(.newTaskRequested) {
            $0.isNewTaskComposerPresented = true
        }

        await store.send(.newTaskTitleChanged("Native task")) {
            $0.newTaskTitle = "Native task"
        }

        await store.send(.newTaskComposerDismissed) {
            $0.isNewTaskComposerPresented = false
            $0.newTaskTitle = ""
        }
    }

    @Test("priority changed persists the new priority")
    func priorityChangedPersistsPriority() async {
        let taskID = UUID(0)
        var initialState = TaskListFeature.State()
        initialState.tasks = [
            makeTask(
                id: taskID,
                title: "Plan task",
                scheduledForToday: false,
                isCompleted: false,
                sortOrder: 0
            ),
        ]

        let savedPriority = LockIsolated<TaskPriority?>(nil)
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { id in
                TaskItemDTO(id: id, title: "Plan task", priority: .none)
            }
            $0.persistenceClient.saveTask = { dto in
                savedPriority.setValue(dto.priority)
            }
        }
        store.exhaustivity = .off

        await store.send(.priorityChanged(taskID, .high)) {
            $0.tasks[id: taskID]?.priority = .high
        }

        #expect(savedPriority.value == .high)
    }

    @Test("inline rename persists the new title")
    func taskRenamedPersistsTitle() async {
        let taskID = UUID(0)
        var initialState = TaskListFeature.State()
        initialState.tasks = [
            makeTask(
                id: taskID,
                title: "Plan task",
                scheduledForToday: false,
                isCompleted: false,
                sortOrder: 0
            ),
        ]

        let savedTitle = LockIsolated<String?>(nil)
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { id in
                TaskItemDTO(id: id, title: "Plan task")
            }
            $0.persistenceClient.saveTask = { dto in
                savedTitle.setValue(dto.title)
            }
        }
        store.exhaustivity = .off

        await store.send(.taskRenamed(taskID, "Renamed task")) {
            $0.tasks[id: taskID]?.title = "Renamed task"
        }

        #expect(savedTitle.value == "Renamed task")
    }

    @Test("inline rename failure restores the previous title")
    func taskRenamedFailureRollsBack() async {
        struct TestError: Error {}
        let taskID = UUID(0)
        var initialState = TaskListFeature.State()
        initialState.tasks = [
            makeTask(
                id: taskID,
                title: "Plan task",
                scheduledForToday: false,
                isCompleted: false,
                sortOrder: 0
            ),
        ]

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTask = { id in
                TaskItemDTO(id: id, title: "Plan task")
            }
            $0.persistenceClient.saveTask = { _ in throw TestError() }
        }
        store.exhaustivity = .off

        await store.send(.taskRenamed(taskID, "Renamed task")) {
            $0.tasks[id: taskID]?.title = "Renamed task"
        }

        await store.receive(\.mutationFailed) {
            $0.tasks[id: taskID]?.title = "Plan task"
            $0.mutationError = TestError().localizedDescription
        }
    }

    @Test("completing a task exposes undo and restores it")
    func completionUndoRestoresTask() async {
        let taskID = UUID(0)
        let now = Date(timeIntervalSince1970: 1_000_000)
        var initialState = TaskListFeature.State()
        initialState.tasks = [
            makeTask(
                id: taskID,
                title: "Plan task",
                scheduledForToday: false,
                isCompleted: false,
                sortOrder: 0
            ),
        ]

        let savedCompletion = LockIsolated<Bool?>(nil)
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.date = .constant(now)
            $0.persistenceClient.fetchTask = { id in
                TaskItemDTO(id: id, title: "Plan task", isCompleted: false)
            }
            $0.persistenceClient.saveTask = { dto in
                savedCompletion.setValue(dto.isCompleted)
            }
        }
        store.exhaustivity = .off

        await store.send(.setTaskCompleted(taskID, true)) {
            $0.tasks[id: taskID]?.isCompleted = true
            $0.tasks[id: taskID]?.completedAt = now
            $0.recentlyCompletedTask = $0.tasks[id: taskID]
        }

        #expect(store.state.recentlyCompletedTask?.id == taskID)

        await store.send(.undoCompleteTask)

        #expect(store.state.recentlyCompletedTask == nil)
        #expect(store.state.tasks[id: taskID]?.isCompleted == false)
        #expect(savedCompletion.value == false)
    }

    @Test("plan table reorder rewrites only the visible task sort orders")
    func planTableReorderRewritesVisibleSortOrders() async {
        let first = UUID(0)
        let second = UUID(1)
        let third = UUID(2)
        let untouched = UUID(3)

        var initialState = TaskListFeature.State()
        initialState.tasks = [
            makeTask(id: first, title: "First", scheduledForToday: false, isCompleted: false, sortOrder: 0),
            makeTask(id: second, title: "Second", scheduledForToday: false, isCompleted: false, sortOrder: 1),
            makeTask(id: third, title: "Third", scheduledForToday: false, isCompleted: false, sortOrder: 2),
            makeTask(id: untouched, title: "Untouched", scheduledForToday: false, isCompleted: false, sortOrder: 3),
        ]

        let savedOrder = LockIsolated<[(id: UUID, sortOrder: Int)]>([])
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTaskOrder = { order in
                savedOrder.setValue(order)
            }
        }
        store.exhaustivity = .off

        await store.send(.planTasksReordered([third, first, second])) {
            $0.tasks[id: third]?.sortOrder = 0
            $0.tasks[id: first]?.sortOrder = 1
            $0.tasks[id: second]?.sortOrder = 2
            $0.tasks.sort { $0.sortOrder < $1.sortOrder }
        }

        #expect(store.state.tasks[id: untouched]?.sortOrder == 3)
        #expect(savedOrder.value.map(\.id) == [third, first, second, untouched])
    }

    @Test("Another sort never rewrites the manual order (#1227)", arguments: TaskListFeature.SortOrder.allCases)
    func reorderNeedsCustomSort(sortOrder: TaskListFeature.SortOrder) async {
        let ids = (0..<3).map { UUID($0) }
        var initialState = TaskListFeature.State()
        initialState.sortOrder = sortOrder
        initialState.tasks = IdentifiedArrayOf(uniqueElements: ids.enumerated().map { index, id in
            makeTask(id: id, title: "\(index)", scheduledForToday: false, isCompleted: false, sortOrder: index)
        })
        let saves = LockIsolated(0)
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTaskOrder = { _ in saves.withValue { $0 += 1 } }
        }
        store.exhaustivity = .off

        await store.send(.planTasksReordered([ids[1], ids[0], ids[2]]))
        await store.finish()

        let isCustom = sortOrder == .custom
        #expect(saves.value == (isCustom ? 1 : 0))
        #expect(store.state.tasks.map(\.id) == (isCustom ? [ids[1], ids[0], ids[2]] : ids))
    }

    @Test("Tasks tied on the manual order keep the new order (#1227)")
    func reorderSeparatesTiedTasks() async {
        let ids = (0..<3).map { UUID($0) }
        var initialState = TaskListFeature.State()
        initialState.tasks = IdentifiedArrayOf(uniqueElements: ids.map {
            makeTask(id: $0, title: "Tied", scheduledForToday: false, isCompleted: false, sortOrder: 0)
        })
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTaskOrder = { _ in }
        }
        store.exhaustivity = .off

        await store.send(.planTasksReordered([ids[2], ids[0], ids[1]]))

        let shown = TaskListFeature.sortedPlanTasks(store.state.tasks, filter: .inbox, sortOrder: .custom)
        #expect(shown.map(\.id) == [ids[2], ids[0], ids[1]])
        #expect(shown.map(\.sortOrder) == [0, 1, 2])
    }

    @Test("A Mac row ends where it is dropped, the last place included (#1227)")
    func reorderedIDsLandOnTheTarget() {
        let id = (0..<4).map { UUID($0) }
        func drop(_ moving: [Int], onto target: Int) -> [Int] {
            TaskListFeature.reorderedIDs(id, moving: Set(moving.map { id[$0] }), onto: id[target])
                .map { id.firstIndex(of: $0)! }
        }
        #expect(drop([0], onto: 1) == [1, 0, 2, 3], "one place down")
        #expect(drop([0], onto: 3) == [1, 2, 3, 0], "to the end")
        #expect(drop([3], onto: 0) == [3, 0, 1, 2], "to the top")
        #expect(drop([2], onto: 1) == [0, 2, 1, 3], "one place up")
        #expect(drop([0, 1], onto: 3) == [2, 3, 0, 1], "several at once")
        #expect(drop([1], onto: 1) == [0, 1, 2, 3], "on itself")
        #expect(TaskListFeature.reorderedIDs(id, moving: [UUID(9)], onto: id[0]) == id, "not in the list")
    }

    // MARK: «Huecos de hoy» (#992 S1/S5)

    @Test func freeUserNeverFetchesGaps() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.calendarClient.isAuthorized = { true }
            $0.calendarClient.fetchDayEvents = { _, _ in [] }
        }

        store.exhaustivity = .off
        await store.send(.focusGapsAppeared)
        // No state change expected: free users stay idle (S5).
    }

    @Test func proWithoutAccessSeesConnectCard() async {
        var state = TaskListFeature.State()
        state.isProUser = true
        let store = TestStore(initialState: state) {
            TaskListFeature()
        } withDependencies: {
            $0.calendarClient.isAuthorized = { false }
        }

        await store.send(.focusGapsAppeared) {
            $0.focusGapsState = .needsAccess
        }
    }

    @Test func proWithAccessComputesGaps() async {
        var state = TaskListFeature.State()
        state.isProUser = true
        let gregorian = Calendar(identifier: .gregorian)
        let noon = gregorian.date(from: DateComponents(
            timeZone: .current, year: 2026, month: 11, day: 27, hour: 12
        ))!
        // The first block ended an hour ago, so the usable gap runs from
        // noon (= now) to 14:00 — two full hours.
        let expected = FocusGap(
            start: noon,
            end: noon.addingTimeInterval(2 * 60 * 60)
        )
        let store = TestStore(initialState: state) {
            TaskListFeature()
        } withDependencies: {
            $0.calendarClient.isAuthorized = { true }
            $0.calendarClient.fetchDayEvents = { start, _ in
                // A meeting that already ended still opens the current gap, so
                // the window must cover the whole day, not start at now.
                #expect(start == Calendar.current.startOfDay(for: noon))
                return [
                    DayEvent(start: noon.addingTimeInterval(-7_200), end: noon.addingTimeInterval(-3_600)),
                    DayEvent(start: noon.addingTimeInterval(2 * 3_600), end: noon.addingTimeInterval(3 * 3_600))
                ]
            }
            $0.date = .constant(noon)
        }

        await store.send(.focusGapsAppeared)
        await store.receive(.focusGapsComputed([expected])) {
            $0.focusGapsState = .ready([expected])
        }
    }

    @Test func authorizedWithoutGapsStaysEmpty() async {
        var state = TaskListFeature.State()
        state.isProUser = true
        let gregorian = Calendar(identifier: .gregorian)
        let noon = gregorian.date(from: DateComponents(
            timeZone: .current, year: 2026, month: 11, day: 27, hour: 12
        ))!
        let store = TestStore(initialState: state) {
            TaskListFeature()
        } withDependencies: {
            $0.calendarClient.isAuthorized = { true }
            // An all-day event occupies the whole day → no gaps (S1).
            $0.calendarClient.fetchDayEvents = { _, _ in
                [DayEvent(start: noon, end: noon.addingTimeInterval(86_400), isAllDay: true)]
            }
            $0.date = .constant(noon)
        }

        await store.send(.focusGapsAppeared)
        await store.receive(.focusGapsComputed([])) {
            $0.focusGapsState = .empty
        }
    }

    @Test func connectCalendarGrantsThenComputes() async {
        var state = TaskListFeature.State()
        state.isProUser = true
        let noon = Date(timeIntervalSince1970: 1_000_000)
        // The card is showing its «Conectar calendario» CTA when tapped.
        state.focusGapsState = .needsAccess
        let store = TestStore(initialState: state) {
            TaskListFeature()
        } withDependencies: {
            $0.calendarClient.isAuthorized = { true }
            $0.calendarClient.requestAccess = { true }
            $0.calendarClient.fetchDayEvents = { _, _ in [] }
            $0.date = .constant(noon)
        }

        await store.send(.connectCalendarTapped) {
            $0.focusGapsState = .idle
        }
        await store.receive(.connectCalendarResult(true))
        await store.receive(.focusGapsAppeared)
        await store.receive(.focusGapsComputed([])) {
            $0.focusGapsState = .empty
        }
    }

    @Test func deniedAccessHidesTheCard() async {
        var state = TaskListFeature.State()
        state.isProUser = true
        // The card is showing its CTA; the system prompt comes back denied.
        state.focusGapsState = .needsAccess
        let store = TestStore(initialState: state) {
            TaskListFeature()
        } withDependencies: {
            $0.calendarClient.isAuthorized = { false }
            $0.calendarClient.requestAccess = { false }
        }

        await store.send(.connectCalendarTapped) {
            $0.focusGapsState = .idle
        }
        // Denied: the card goes away and nothing re-triggers (S1) — the
        // state was already reset to .idle by the tap.
        await store.receive(.connectCalendarResult(false))
    }

    private func makeTask(
        id: UUID,
        title: String,
        scheduledForToday: Bool,
        isCompleted: Bool,
        sortOrder: Int,
        dueDate: Date? = nil,
        plannedDate: Date? = nil,
        priority: TaskPriority = .none
    ) -> TaskListFeature.TaskItemState {
        TaskListFeature.TaskItemState(
            id: id,
            title: title,
            isCompleted: isCompleted,
            priority: priority,
            energyLevel: .deep,
            estimatedPomodoros: 1,
            completedPomodoros: 0,
            subtaskProgress: .init(completed: 0, total: 0),
            recurrenceRule: nil,
            isRecurringTemplate: false,
            dueDate: dueDate,
            scheduledForToday: scheduledForToday,
            plannedDate: plannedDate,
            sortOrder: sortOrder,
            createdAt: Date(timeIntervalSince1970: 1_000_000)
        )
    }

    @Test("detail dismiss reload failure surfaces load error instead of dying silently")
    func detailDismissReloadFailureSurfacesError() async {
        struct ReloadError: Error {}
        var initialState = TaskListFeature.State()
        initialState.detail = TaskDetailFeature.State(from: TaskListFeature.TaskItemState.from(TaskItemDTO(id: UUID(), title: "T")))

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { throw ReloadError() }
        }
        store.exhaustivity = .off

        await store.send(.detail(.dismiss)) {
            $0.detail = nil
        }
        // S1 RED pre-fix: the effect dies unhandled, nothing is ever received.
        await store.receive(\.tasksLoadFailed) {
            $0.isLoading = false
            #expect($0.loadError != nil)
        }
    }

    @Test("reminders import at free limit shows paywall without fetching")
    func remindersImportAtLimitShowsPaywall() async {
        var initialState = TaskListFeature.State()
        initialState.isProUser = false
        initialState.tasks = IdentifiedArrayOf(uniqueElements: (0..<TaskListFeature.freeActiveTaskLimit).map { i in
            TaskListFeature.TaskItemState.from(TaskItemDTO(title: "T\(i)"))
        })

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        }
        store.exhaustivity = .off

        await store.send(.importFromRemindersTapped)
        // S7 RED pre-fix: proceeds to fetch (real EventKit) instead of paywall.
        await store.receive(.delegate(.showTaskLimitPaywall))
    }

    @Test("reminders import stops at free limit mid-run")
    func remindersImportStopsAtFreeLimit() async {
        @Sendable func reminder(_ i: Int) -> ImportedReminder {
            ImportedReminder(externalID: "r\(i)", title: "R\(i)", notes: nil, priority: .none, calendarName: nil, dueDate: nil)
        }

        var initialState = TaskListFeature.State()
        initialState.isProUser = false
        initialState.tasks = IdentifiedArrayOf(uniqueElements: (0..<(TaskListFeature.freeActiveTaskLimit - 1)).map { i in
            TaskListFeature.TaskItemState.from(TaskItemDTO(title: "T\(i)"))
        })

        let savedCount = LockIsolated(0)
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.remindersClient.requestAccess = { true }
            $0.remindersClient.fetchIncompleteReminders = { (0..<5).map(reminder) }
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.fetchTaskBySyncId = { _ in nil }
            $0.persistenceClient.saveTask = { _ in
                savedCount.withValue { $0 += 1 }
            }
            $0.spotlightClient.indexTasks = { _ in }
        }
        store.exhaustivity = .off

        await store.send(.importFromRemindersTapped)
        await store.receive(\.remindersImported)
        await store.receive(.delegate(.showTaskLimitPaywall))

        // S7 RED pre-fix: all 5 import with no cap and no paywall.
        #expect(savedCount.value == 1)
        #expect(store.state.tasks.count == TaskListFeature.freeActiveTaskLimit)
    }

    @Test("reminders import surfaces partial progress on mid-run failure")
    func remindersImportSurfacesPartialProgress() async {
        struct SaveError: Error {}
        @Sendable func reminder(_ i: Int) -> ImportedReminder {
            ImportedReminder(externalID: "r\(i)", title: "R\(i)", notes: nil, priority: .none, calendarName: nil, dueDate: nil)
        }

        var initialState = TaskListFeature.State()
        initialState.isProUser = true

        let saveCalls = LockIsolated(0)
        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.remindersClient.requestAccess = { true }
            $0.remindersClient.fetchIncompleteReminders = { (0..<3).map(reminder) }
            $0.persistenceClient.fetchTasks = { [] }
            $0.persistenceClient.fetchTaskBySyncId = { _ in nil }
            $0.persistenceClient.saveTask = { _ in
                saveCalls.withValue { $0 += 1 }
                if saveCalls.value > 1 { throw SaveError() }
            }
            $0.spotlightClient.indexTasks = { _ in }
        }
        store.exhaustivity = .off

        await store.send(.importFromRemindersTapped)
        await store.receive(\.remindersImported)
        await store.receive(\.remindersImportFailed)

        // S7 RED pre-fix: the partial import never reaches state.
        #expect(store.state.tasks.count == 1)
        #expect(store.state.importError != nil)
    }

    @Test("updatingCompletion keeps completedAt consistent")
    func updatingCompletionKeepsTimestampConsistent() {
        let now = Date(timeIntervalSince1970: 1_000)
        let completed = basicTaskDTO(id: UUID()).updatingCompletion(true, at: now)
        #expect(completed.isCompleted)
        #expect(completed.completedAt == now)

        let reopened = completed.updatingCompletion(false, at: nil)
        #expect(!reopened.isCompleted)
        #expect(reopened.completedAt == nil)
    }

    // MARK: - Share-extension captured task (#669)

    @Test("capturedTaskReady creates the task immediately when data is loaded")
    func capturedTaskReadyCreatesWhenLoaded() async {
        let testID = UUID(9)
        let testDate = Date(timeIntervalSince1970: 1_000_000)
        var initialState = TaskListFeature.State()
        initialState.hasLoadedData = true
        initialState.pendingCapturedTaskTitle = "Read the share extension spec"

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        store.exhaustivity = .off

        await store.send(.capturedTaskReady)
        await store.receive(.addTaskTapped)

        #expect(store.state.pendingCapturedTaskTitle == nil)
        #expect(store.state.isNewTaskComposerPresented == false)
        #expect(store.state.tasks.map(\.title) == ["Read the share extension spec"])
    }

    @Test("capturedTaskReady truncates a multi-KB share to the Mac quick-capture cap")
    func capturedTaskReadyTruncatesLongTitle() async {
        let testID = UUID(11)
        let testDate = Date(timeIntervalSince1970: 1_000_000)
        var initialState = TaskListFeature.State()
        initialState.hasLoadedData = true
        initialState.pendingCapturedTaskTitle = String(repeating: "x", count: 500)

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        store.exhaustivity = .off

        await store.send(.capturedTaskReady)
        await store.receive(.addTaskTapped)

        #expect(store.state.tasks.map(\.title) == [String(repeating: "x", count: 200)])
    }

    @Test("capturedTaskReady at the free cap routes to the paywall keeping the title")
    func capturedTaskReadyHitsPaywallKeepsTitle() async {
        var initialState = TaskListFeature.State()
        initialState.hasLoadedData = true
        initialState.isProUser = false
        initialState.pendingCapturedTaskTitle = "One more capture"
        initialState.tasks = IdentifiedArrayOf(uniqueElements: (0..<TaskListFeature.freeActiveTaskLimit).map { i in
            TaskListFeature.TaskItemState(
                id: UUID(i),
                title: "Task \(i)",
                isCompleted: false,
                priority: .none,
                energyLevel: .deep,
                estimatedPomodoros: 1,
                completedPomodoros: 0,
                subtaskProgress: .init(completed: 0, total: 0),
                recurrenceRule: nil,
                isRecurringTemplate: false,
                scheduledForToday: false,
                sortOrder: i,
                createdAt: Date(timeIntervalSince1970: 1_000)
            )
        })

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.capturedTaskReady)
        await store.receive(.addTaskTapped)
        await store.receive(.delegate(.showTaskLimitPaywall))

        // The capture must survive for the retry after the paywall.
        #expect(store.state.newTaskTitle == "One more capture")
        #expect(store.state.tasks.count == TaskListFeature.freeActiveTaskLimit)
    }

    @Test("capturedTaskReady keeps the title parked until tasks load (cold start)")
    func capturedTaskReadyParksUntilLoaded() async {
        let testID = UUID(10)
        let testDate = Date(timeIntervalSince1970: 1_000_000)
        var initialState = TaskListFeature.State()
        initialState.pendingCapturedTaskTitle = "Cold-start capture"

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
            $0.spotlightClient.indexTasks = { _ in }
            $0.uuid = .constant(testID)
            $0.date = .constant(testDate)
        }

        store.exhaustivity = .off

        // Not loaded yet: the capture must survive, not be dropped or created
        // into a list that the imminent load would overwrite.
        await store.send(.capturedTaskReady)
        #expect(store.state.pendingCapturedTaskTitle == "Cold-start capture")
        #expect(store.state.tasks.isEmpty)

        // The load lands, then the parked capture is created on top of it.
        await store.send(.tasksLoaded([]))
        await store.receive(.addTaskTapped)
        #expect(store.state.pendingCapturedTaskTitle == nil)
        #expect(store.state.tasks.map(\.title) == ["Cold-start capture"])
    }

    @Test("capturedTaskReady with a blank parked title is a safe no-op")
    func capturedTaskReadyBlankTitleNoop() async {
        var initialState = TaskListFeature.State()
        initialState.hasLoadedData = true
        initialState.pendingCapturedTaskTitle = "   "

        let store = TestStore(initialState: initialState) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.saveTask = { _ in }
        }

        store.exhaustivity = .off

        await store.send(.capturedTaskReady)
        #expect(store.state.pendingCapturedTaskTitle == nil)
        #expect(store.state.tasks.isEmpty)
    }

    // MARK: - Issue #990 (S4): suggestion-driven filtering + Today scoping

    @Test func suggestedEnergyTappedFiltersToTheLevel() async {
        let store = TestStore(initialState: TaskListFeature.State()) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.suggestedEnergyTapped(.deep)) {
            $0.energyFilter = .deep
        }
        await store.send(.suggestedEnergyTapped(.admin)) {
            $0.energyFilter = .admin
        }
    }

    @Test func energyFilterClearedReturnsToAll() async {
        var state = TaskListFeature.State()
        state.energyFilter = .shallow
        let store = TestStore(initialState: state) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.energyFilterCleared) {
            $0.energyFilter = .all
        }
    }

    @Test func planFilterSelectedResetsTheEnergyFilter() async {
        var state = TaskListFeature.State()
        state.selectedPlanFilter = .today
        state.energyFilter = .deep
        let store = TestStore(initialState: state) {
            TaskListFeature()
        } withDependencies: {
            $0.persistenceClient.fetchTasks = { [] }
        }

        await store.send(.planFilterSelected(.inbox)) {
            $0.selectedPlanFilter = .inbox
            $0.energyFilter = .all
        }
    }

}
