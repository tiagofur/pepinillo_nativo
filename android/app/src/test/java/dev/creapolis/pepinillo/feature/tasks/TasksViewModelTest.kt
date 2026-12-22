package dev.creapolis.pepinillo.feature.tasks

import android.content.Context
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.core.billing.SubscriptionState
import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.domain.tasks.TaskPlanning
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.feature.tasks.model.Task
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private val taskRepository: TaskRepository = mockk(relaxed = true)
    private val featureGate: FeatureGate = mockk(relaxed = true)
    private val focusEngine: FocusEngine = mockk(relaxed = true)
    private val userPreferencesRepository: UserPreferencesRepository = mockk(relaxed = true)
    private val context: Context = mockk(relaxed = true)

    private val tasksFlow = MutableStateFlow(emptyList<Task>())

    private lateinit var viewModel: TasksViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        every { featureGate.subscriptionState } returns MutableStateFlow(SubscriptionState())
        every { userPreferencesRepository.preferences } returns flowOf(UserPreferences())
        coEvery { taskRepository.getAllTasks() } returns tasksFlow
        // The VM captures repository flows at construction — stub BEFORE it is
        // built or the relaxed mock suspends the uiState combine forever
        // (the #1065 vibration test hit this first).
        every { taskRepository.getSubtaskProgressMap() } returns flowOf(emptyMap())

        viewModel = TasksViewModel(
            taskRepository = taskRepository,
            featureGate = featureGate,
            focusEngine = focusEngine,
            userPreferencesRepository = userPreferencesRepository,
            context = context,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // Issue #1065 S5 (review r1 P2): the master vibration preference must reach
    // TasksUiState so the screen can gate its completion haptics.
    @Test
    fun `vibration preference propagates to the ui state`() = runTest {
        every { userPreferencesRepository.preferences } returns flowOf(UserPreferences(vibrationEnabled = false))
        every { taskRepository.getSubtaskProgressMap() } returns flowOf(emptyMap())
        viewModel = TasksViewModel(
            taskRepository = taskRepository,
            featureGate = featureGate,
            focusEngine = focusEngine,
            userPreferencesRepository = userPreferencesRepository,
            context = context,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect { }
        }
        // runCurrent, NOT advanceUntilIdle: collecting the ui state activates the
        // per-minute ticker, and advancing virtual time would reschedule it forever.
        runCurrent()
        assertTrue("vibrationEnabled=false must reach the ui state", viewModel.uiState.value.vibrationEnabled == false)
    }

    @Test
    fun `saved sort applies on open and a new pick is saved`() = runTest {
        every { userPreferencesRepository.preferences } returns
            flowOf(UserPreferences(taskSort = TaskSortOption.Custom.name))
        viewModel = TasksViewModel(
            taskRepository = taskRepository,
            featureGate = featureGate,
            focusEngine = focusEngine,
            userPreferencesRepository = userPreferencesRepository,
            context = context,
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect { }
        }
        runCurrent()
        assertEquals(TaskSortOption.Custom, viewModel.uiState.value.selectedSort)

        viewModel.selectSort(TaskSortOption.Priority)
        testDispatcher.scheduler.runCurrent()
        runCurrent()

        assertEquals(TaskSortOption.Priority, viewModel.uiState.value.selectedSort)
        coVerify { userPreferencesRepository.updateTaskSort("Priority") }
    }

    // ── Undo window timing ──

    @Test
    fun `undo event expires after 10 seconds`() = runTest {
        // Arrange: Create a task
        val task = Task(id = "task-1", title = "Test Task", isCompleted = false)
        tasksFlow.value = listOf(task)
        coEvery { taskRepository.deleteTaskWithUndo("task-1") } returns Result.success(task)

        // Act: Delete the task
        viewModel.deleteTask("task-1")
        // Run only the delete coroutine: advanceUntilIdle would also fast-forward the
        // 10s undo-expiry delay and clear the event before the first assertion.
        testDispatcher.scheduler.runCurrent()

        // Assert: Undo event is present
        assertNotNull("Undo event should be present after delete", viewModel.undoEvent.value)

        // Act: Wait 9 seconds (within undo window)
        testDispatcher.scheduler.advanceTimeBy(9000)
        testDispatcher.scheduler.runCurrent()
        assertNotNull("Undo event should still be present at 9s", viewModel.undoEvent.value)

        // Act: Wait 1 more second (total 10s, undo window expires)
        testDispatcher.scheduler.advanceTimeBy(1000)
        testDispatcher.scheduler.runCurrent()

        // Assert: Undo event expires
        assertNull("Undo event should be null after 10s", viewModel.undoEvent.value)
    }

    @Test
    fun `undo restores deleted task within window`() = runTest {
        // Arrange: Create a task
        val task = Task(id = "task-1", title = "Test Task", isCompleted = false)
        tasksFlow.value = listOf(task)
        coEvery { taskRepository.deleteTaskWithUndo("task-1") } returns Result.success(task)
        coEvery { taskRepository.restoreTask(any()) } returns Result.success(Unit)

        // Act: Delete the task
        viewModel.deleteTask("task-1")
        // Run only the delete coroutine (see expiry test note on advanceUntilIdle).
        testDispatcher.scheduler.runCurrent()

        // Assert: Task is deleted (removed from list)
        val deletedTask = viewModel.undoEvent.value?.task
        assertNotNull("Deleted task should be in undo state", deletedTask)
        assertEquals("task-1", deletedTask?.id)

        // Act: Undo the delete
        viewModel.undoDelete()
        testDispatcher.scheduler.runCurrent()

        // Assert: Restore was called
        coVerify(exactly = 1) { taskRepository.restoreTask(any()) }

        // Assert: Undo event is cleared
        assertNull("Undo event should be cleared after undo", viewModel.undoEvent.value)
    }

    // ── Completion celebration + undo (#1067 S1–S3) ──

    /** The uiState is WhileSubscribed — behavior assertions need a live collector. */
    private fun TestScope.startUiCollector() {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect { }
        }
    }

    /** Completes [task] through the VM and lets the repository reflect it
     *  (preserving any other seeded rows). The single-row read flips to the
     *  committed completed state the moment the toggle succeeds, mirroring the
     *  real repository's post-write visibility. */
    private fun TestScope.completeThroughViewModel(task: Task) {
        var completedCommitted = false
        coEvery { taskRepository.toggleCompletion(task.id) } answers {
            completedCommitted = true
            Result.success(Unit)
        }
        coEvery { taskRepository.getTaskById(task.id) } answers {
            if (completedCommitted) task.copy(isCompleted = true) else task
        }
        startUiCollector()
        runCurrent()
        viewModel.toggleTaskCompletion(task.id)
        runCurrent()
        tasksFlow.value = tasksFlow.value.map {
            if (it.id == task.id) it.copy(isCompleted = true) else it
        }
        runCurrent()
    }

    // S1: completing holds the row ~0.55 s so the check pop + strikethrough are
    // visible; only after the window does the list drop it.
    @Test
    fun `completing holds the row for the celebration window then drops it`() = runTest {
        val task = Task(id = "t1", title = "Buy milk", scheduledForToday = true)
        tasksFlow.value = listOf(task)
        completeThroughViewModel(task)

        assertEquals(
            "the celebrated row must stay mounted mid-window",
            listOf("t1"),
            viewModel.uiState.value.filteredTasks.map { it.id },
        )

        // 1 ms past the mark: advanceTimeBy doesn't run tasks scheduled exactly AT it.
        advanceTimeBy(dev.creapolis.pepinillo.domain.tasks.CompletionCelebration.WINDOW_MS + 1)
        runCurrent()
        assertTrue(
            "the celebrated row must leave the list after the window",
            viewModel.uiState.value.filteredTasks.isEmpty(),
        )
    }

    // S1: iOS parity — the celebrating row never jumps to the bottom; it
    // celebrates in place, then exits.
    @Test
    fun `celebrating row keeps its position instead of jumping to the bottom`() = runTest {
        // createdAt pinned equal: the default Newest sort tie-breaks on it, and
        // per-construction wall-clock values straddling a millisecond would
        // legitimately flip the order (judge B round 1).
        val first = Task(id = "a", title = "First", scheduledForToday = true, sortOrder = 0, createdAt = 0L)
        val second = Task(id = "b", title = "Second", scheduledForToday = true, sortOrder = 1, createdAt = 0L)
        tasksFlow.value = listOf(first, second)
        completeThroughViewModel(first)

        assertEquals(
            "the celebrated row must celebrate in place",
            listOf("a", "b"),
            viewModel.uiState.value.filteredTasks.map { it.id },
        )
    }

    // Judges A/B CRITICAL (round 1): completing a RECURRING task (Pro) advances
    // the plan instead of completing the row — advanceRecurringTask leaves
    // isCompleted=false. The VM must not celebrate or arm a dead undo for it.
    @Test
    fun `recurring task that advances instead of completing never celebrates or arms undo`() = runTest {
        val task = Task(id = "rec", title = "Recurring", scheduledForToday = true, recurrenceRule = "FREQ=DAILY")
        var advanced = false
        coEvery { taskRepository.toggleCompletion("rec") } answers {
            advanced = true
            Result.success(Unit)
        }
        coEvery { taskRepository.getTaskById("rec") } answers {
            // advanceRecurringTask reschedules and leaves the row un-completed.
            if (advanced) task.copy(isCompleted = false, completedAt = null) else task
        }
        startUiCollector()
        runCurrent()

        viewModel.toggleTaskCompletion("rec")
        runCurrent()

        assertNull(
            "an advanced recurring row must not arm a completion undo",
            viewModel.completionUndoEvent.value,
        )
        tasksFlow.value = listOf(task.copy(isCompleted = false, completedAt = null))
        runCurrent()
        assertEquals(
            "the advanced row stays visible as an active task",
            listOf("rec"),
            viewModel.uiState.value.filteredTasks.map { it.id },
        )
    }

    // S2: the snackbar's «Deshacer» reverts the completion through the same
    // toggle path (mergeInto preserves isCompleted — updateTask cannot).
    @Test
    fun `undo restores the completed task into its bucket`() = runTest {
        val task = Task(id = "t1", title = "Buy milk", scheduledForToday = true)
        tasksFlow.value = listOf(task)
        completeThroughViewModel(task)
        assertNotNull("completion must expose the undo event", viewModel.completionUndoEvent.value)
        assertEquals("t1", viewModel.completionUndoEvent.value?.taskId)

        viewModel.undoComplete()
        runCurrent()

        // The revert flips the row back through toggleCompletion (2nd call).
        coVerify(exactly = 2) { taskRepository.toggleCompletion("t1") }
        assertNull("the undo window closes", viewModel.completionUndoEvent.value)

        tasksFlow.value = listOf(task)
        runCurrent()
        val restored = viewModel.uiState.value.filteredTasks.singleOrNull()
        assertEquals("the un-completed row returns to its bucket", "t1", restored?.id)
        assertEquals(false, restored?.isCompleted)
    }

    // S1 edge (iOS parity): reverting inside the window keeps the row mounted
    // for good — the pending celebration timer must not drop it later.
    @Test
    fun `un-completing during the celebration keeps the row without dropping it later`() = runTest {
        val task = Task(id = "t1", title = "Buy milk", scheduledForToday = true)
        tasksFlow.value = listOf(task)
        completeThroughViewModel(task)

        // The user reverts within the window.
        viewModel.toggleTaskCompletion("t1")
        runCurrent()
        tasksFlow.value = listOf(task)
        runCurrent()

        advanceTimeBy(dev.creapolis.pepinillo.domain.tasks.CompletionCelebration.WINDOW_MS + 1)
        runCurrent()
        assertEquals(
            "the reverted row must survive the would-be window",
            listOf("t1"),
            viewModel.uiState.value.filteredTasks.map { it.id },
        )
    }

    // S2: the undo window matches the snackbar duration contract (10 s).
    @Test
    fun `completion undo event expires after 10 seconds`() = runTest {
        val task = Task(id = "t1", title = "Buy milk", scheduledForToday = true)
        tasksFlow.value = listOf(task)
        completeThroughViewModel(task)
        assertNotNull(viewModel.completionUndoEvent.value)

        advanceTimeBy(9000)
        runCurrent()
        assertNotNull("the undo event must survive 9 s", viewModel.completionUndoEvent.value)

        advanceTimeBy(1001)
        runCurrent()
        assertNull("the undo event expires at 10 s", viewModel.completionUndoEvent.value)
    }

    // S2 edge: un-completing manually cancels the pending undo — the stale
    // snackbar action must not re-complete the row.
    @Test
    fun `manual un-complete cancels the pending completion undo`() = runTest {
        val task = Task(id = "t1", title = "Buy milk", scheduledForToday = true)
        tasksFlow.value = listOf(task)
        completeThroughViewModel(task)
        assertNotNull(viewModel.completionUndoEvent.value)

        viewModel.toggleTaskCompletion("t1")
        runCurrent()

        assertNull(
            "manual revert must cancel the pending completion undo",
            viewModel.completionUndoEvent.value,
        )
    }

    // ── Quick add: authoritative limit, sort order, title cap ──

    @Test
    fun `addQuickTask checks the free-task limit against the repository count not stale uiState`() = runTest {
        // uiState still shows zero tasks (no collector attached), but the repository
        // reports 5 active tasks — the authoritative count must win the limit check.
        every { taskRepository.getActiveCount() } returns flowOf(5)
        every { featureGate.canAddTask(5) } returns false
        every { featureGate.canAddTask(0) } returns true

        viewModel.addQuickTask("racy task")
        testDispatcher.scheduler.advanceUntilIdle()

        assertTrue("Paywall must show when the repository count is over the limit", viewModel.showPaywall.value)
        coVerify(exactly = 0) { taskRepository.addTask(any()) }
    }

    @Test
    fun `addQuickTask blocked by the free limit hands the typed title back (#1130)`() = runTest {
        every { taskRepository.getActiveCount() } returns flowOf(10)
        every { featureGate.canAddTask(10) } returns false

        viewModel.addQuickTask("Planificar viaje")
        testDispatcher.scheduler.advanceUntilIdle()

        assertEquals("Planificar viaje", viewModel.blockedQuickAddTitle.value)
        viewModel.consumeBlockedQuickAddTitle()
        assertNull(viewModel.blockedQuickAddTitle.value)
    }

    @Test
    fun `addQuickTask derives sort order from max plus one`() = runTest {
        tasksFlow.value = listOf(
            Task(id = "a", title = "A", sortOrder = 3),
            Task(id = "b", title = "B", sortOrder = 7),
        )
        every { taskRepository.getActiveCount() } returns flowOf(2)
        every { featureGate.canAddTask(2) } returns true
        coEvery { taskRepository.addTask(any()) } returns Result.success(Unit)

        viewModel.addQuickTask("C")
        testDispatcher.scheduler.advanceUntilIdle()

        // list.size (2) would collide with an existing sort order; max+1 (8) does not.
        coVerify { taskRepository.addTask(match { it.sortOrder == 8 }) }
    }

    @Test
    fun `addQuickTask caps title at 200 characters`() = runTest {
        every { taskRepository.getActiveCount() } returns flowOf(0)
        every { featureGate.canAddTask(0) } returns true
        coEvery { taskRepository.addTask(any()) } returns Result.success(Unit)

        viewModel.addQuickTask("x".repeat(500))
        testDispatcher.scheduler.advanceUntilIdle()

        coVerify { taskRepository.addTask(match { it.title.length == 200 }) }
    }

    // ── Quick add in Upcoming: local-midnight encoding survives zone extremes (C1) ──

    @Test
    fun `quick add in upcoming stores local midnight tomorrow and lists in upcoming in UTC-4`() {
        withDefaultZone("GMT-04:00") {
            runTest {
                assertQuickAddUpcomingStoresLocalMidnight()
            }
        }
    }

    @Test
    fun `quick add in upcoming stores local midnight tomorrow and lists in upcoming in UTC+5-30`() {
        withDefaultZone("GMT+05:30") {
            runTest {
                assertQuickAddUpcomingStoresLocalMidnight()
            }
        }
    }

    private suspend fun assertQuickAddUpcomingStoresLocalMidnight() {
        val captured = slot<Task>()
        every { taskRepository.getActiveCount() } returns flowOf(0)
        every { featureGate.canAddTask(0) } returns true
        coEvery { taskRepository.addTask(capture(captured)) } returns Result.success(Unit)

        viewModel.selectFilter(TaskFilter.Upcoming)
        viewModel.addQuickTask("Tomorrow task")
        testDispatcher.scheduler.advanceUntilIdle()

        // S5 (#991): Upcoming quick-add plans tomorrow — no deadline is invented.
        assertEquals("planned tomorrow must be stored as local midnight", localMidnightOfTomorrow(), captured.captured.plannedDate)
        assertEquals("no deadline may be invented for a plan", null, captured.captured.dueDate)

        val upcoming = TasksUiState(
            tasks = listOf(captured.captured),
            selectedFilter = TaskFilter.Upcoming,
        ).computeFilteredTasks()
        assertEquals("stored value must appear in Upcoming", listOf(captured.captured.id), upcoming.map { it.id })

        val today = TasksUiState(
            tasks = listOf(captured.captured),
            selectedFilter = TaskFilter.Today,
        ).computeFilteredTasks()
        assertTrue("stored value must not appear in Today", today.isEmpty())
    }

    /** Runs [block] with the JVM default timezone swapped to [zoneId], restoring after. */
    private fun withDefaultZone(zoneId: String, block: () -> Unit) {
        val original = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone(zoneId))
        try {
            block()
        } finally {
            TimeZone.setDefault(original)
        }
    }

    /** Local-midnight millis of tomorrow's local calendar date — the canonical storage encoding. */
    private fun localMidnightOfTomorrow(): Long {
        val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        return Calendar.getInstance().apply {
            clear()
            set(
                tomorrow.get(Calendar.YEAR),
                tomorrow.get(Calendar.MONTH),
                tomorrow.get(Calendar.DAY_OF_MONTH),
                0,
                0,
                0,
            )
        }.timeInMillis
    }

    // ── Natural-language quick add wiring (#994 S3-S5) ──

    private fun stubQuickAddPath() {
        // A relaxed Flow mock would suspend .first() forever on an empty flow.
        coEvery { taskRepository.getActiveCount() } returns flowOf(0)
    }

    @Test
    fun `addQuickTask parses the trailing date and exposes the undo event`() = runTest {
        stubQuickAddPath()
        every { featureGate.canAddTask(any()) } returns true
        coEvery { taskRepository.addTask(any()) } returns Result.success(Unit)
        val captured = slot<Task>()
        coEvery { taskRepository.addTask(capture(captured)) } returns Result.success(Unit)

        viewModel.addQuickTask("Comprar mañana")
        testDispatcher.scheduler.runCurrent()

        // The recognized span leaves the title; the pill default is replaced.
        assertEquals("Comprar", captured.captured.title)
        val expectedTomorrow = TaskPlanning.plannedDay(
            Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
        )
        assertEquals(expectedTomorrow, captured.captured.plannedDate)
        // The legacy flag follows the EFFECTIVE date: tomorrow is future → false.
        assertEquals(false, captured.captured.scheduledForToday)

        val undo = viewModel.parsedDateUndoEvent.value
        assertNotNull("the parsed add must expose the undo event", undo)
        assertEquals("Comprar mañana", undo?.title)
    }

    @Test
    fun `addQuickTask without a trailing date stays byte-identical`() = runTest {
        stubQuickAddPath()
        every { featureGate.canAddTask(any()) } returns true
        val captured = slot<Task>()
        coEvery { taskRepository.addTask(capture(captured)) } returns Result.success(Unit)

        viewModel.addQuickTask("Viernes de rollout")
        testDispatcher.scheduler.runCurrent()

        assertEquals("Viernes de rollout", captured.captured.title)
        // «Hoy» pill default: today's planned day + the legacy flag.
        assertEquals(TaskPlanning.plannedDay(), captured.captured.plannedDate)
        assertEquals(true, captured.captured.scheduledForToday)
        assertNull("no undo event for a no-match add", viewModel.parsedDateUndoEvent.value)
    }

    @Test
    fun `undoParsedDate restores the original title and clears the plan`() = runTest {
        stubQuickAddPath()
        every { featureGate.canAddTask(any()) } returns true
        coEvery { taskRepository.addTask(any()) } returns Result.success(Unit)
        val created = slot<Task>()
        coEvery { taskRepository.addTask(capture(created)) } returns Result.success(Unit)

        viewModel.addQuickTask("Comprar mañana")
        testDispatcher.scheduler.runCurrent()
        val undo = viewModel.parsedDateUndoEvent.value
        assertNotNull(undo)
        // The row as persisted after the add (id assigned by the caller).
        val stored = created.captured.copy(id = undo!!.taskId)
        tasksFlow.value = listOf(stored)

        val updated = slot<Task>()
        coEvery { taskRepository.updateTask(capture(updated)) } returns Result.success(Unit)

        viewModel.undoParsedDate()
        testDispatcher.scheduler.runCurrent()

        assertEquals("the recognized text returns to the title", "Comprar mañana", updated.captured.title)
        assertNull("the parsed plan is cleared", updated.captured.plannedDate)
        assertEquals(false, updated.captured.scheduledForToday)
        assertNull("the undo window closes", viewModel.parsedDateUndoEvent.value)
    }

    @Test
    fun `a quick add announces the new task so the list can show it`() = runTest {
        stubQuickAddPath()
        every { featureGate.canAddTask(any()) } returns true
        val created = slot<Task>()
        coEvery { taskRepository.addTask(capture(created)) } returns Result.success(Unit)
        val added = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testDispatcher.scheduler)) {
            viewModel.addedTaskId.collect { added.add(it) }
        }

        viewModel.addQuickTask("Buy bread")
        testDispatcher.scheduler.runCurrent()

        assertEquals(listOf(created.captured.id), added)
    }

    // ── Drag-to-reorder (#1071 S1/S2/S4) ──

    @Test
    fun `reorderTasks persists new ID order in Custom sort and updates list order`() = runTest {
        val a = Task(id = "a", title = "A", scheduledForToday = true, sortOrder = 0, createdAt = 1L)
        val b = Task(id = "b", title = "B", scheduledForToday = true, sortOrder = 1, createdAt = 2L)
        val c = Task(id = "c", title = "C", scheduledForToday = true, sortOrder = 2, createdAt = 3L)
        tasksFlow.value = listOf(a, b, c)
        coEvery { taskRepository.reorderTasks(any()) } returns Result.success(Unit)
        startUiCollector()
        viewModel.selectSort(TaskSortOption.Custom)
        runCurrent()

        viewModel.reorderTasks(listOf("c", "a", "b"))
        runCurrent()

        coVerify(exactly = 1) { taskRepository.reorderTasks(listOf("c" to 0, "a" to 1, "b" to 2)) }
        tasksFlow.value = listOf(a.copy(sortOrder = 1), b.copy(sortOrder = 2), c.copy(sortOrder = 0))
        runCurrent()
        assertEquals(listOf("c", "a", "b"), viewModel.uiState.value.filteredTasks.map { it.id })
    }

    @Test
    fun `reorderTasks works when Custom sort comes from the saved preference`() = runTest {
        every { userPreferencesRepository.preferences } returns
            flowOf(UserPreferences(taskSort = TaskSortOption.Custom.name))
        tasksFlow.value = listOf(
            Task(id = "a", title = "A", scheduledForToday = true, sortOrder = 0),
            Task(id = "b", title = "B", scheduledForToday = true, sortOrder = 1),
        )
        coEvery { taskRepository.reorderTasks(any()) } returns Result.success(Unit)
        viewModel = TasksViewModel(
            taskRepository = taskRepository,
            featureGate = featureGate,
            focusEngine = focusEngine,
            userPreferencesRepository = userPreferencesRepository,
            context = context,
        )

        viewModel.reorderTasks(listOf("b", "a"))
        testDispatcher.scheduler.runCurrent()

        coVerify(exactly = 1) { taskRepository.reorderTasks(listOf("b" to 0, "a" to 1)) }
    }

    @Test
    fun `reorderTasks is ignored outside Custom sort or on Completed filter`() = runTest {
        val a = Task(id = "a", title = "A", scheduledForToday = true, sortOrder = 0)
        val b = Task(id = "b", title = "B", scheduledForToday = true, sortOrder = 1)
        tasksFlow.value = listOf(a, b)

        // Default sort is Newest — must ignore.
        viewModel.reorderTasks(listOf("b", "a"))
        runCurrent()

        // Custom sort on Completed tab — must ignore.
        viewModel.selectSort(TaskSortOption.Custom)
        viewModel.selectFilter(TaskFilter.Completed)
        viewModel.reorderTasks(listOf("b", "a"))
        runCurrent()

        coVerify(exactly = 0) { taskRepository.reorderTasks(any()) }
    }

    @Test
    fun `reorderTasks filters stale or completed IDs and normalizes duplicate sort orders`() = runTest {
        val a = Task(id = "a", title = "A", scheduledForToday = true, sortOrder = 0)
        val b = Task(id = "b", title = "B", scheduledForToday = true, sortOrder = 0)
        val done = Task(id = "done", title = "Done", scheduledForToday = true, isCompleted = true, sortOrder = 0)
        tasksFlow.value = listOf(a, b, done)
        coEvery { taskRepository.reorderTasks(any()) } returns Result.success(Unit)
        viewModel.selectSort(TaskSortOption.Custom)

        viewModel.reorderTasks(listOf("b", "deleted-by-sync", "done", "a", "b"))
        runCurrent()

        coVerify(exactly = 1) { taskRepository.reorderTasks(listOf("b" to 0, "a" to 1)) }
    }

    @Test
    fun `reorderTasks emits error event when repository fails`() = runTest {
        val a = Task(id = "a", title = "A", scheduledForToday = true, sortOrder = 0)
        val b = Task(id = "b", title = "B", scheduledForToday = true, sortOrder = 1)
        tasksFlow.value = listOf(a, b)
        coEvery { taskRepository.reorderTasks(any()) } returns Result.failure(RuntimeException("db"))
        viewModel.selectSort(TaskSortOption.Custom)

        val received = mutableListOf<Int>()
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testDispatcher.scheduler)) {
            viewModel.errorEvent.collect { received.add(it) }
        }
        viewModel.reorderTasks(listOf("b", "a"))
        testDispatcher.scheduler.runCurrent()
        collectJob.cancel()
        assertEquals(listOf(dev.creapolis.pepinillo.R.string.msg_task_reorder_failed), received)
    }

    @Test
    fun `reorderTasks reuses distinct non-contiguous sort order slots to preserve filtered neighbors`() = runTest {
        val a = Task(id = "a", title = "A", scheduledForToday = true, sortOrder = 10)
        val hidden = Task(id = "hidden", title = "Hidden", scheduledForToday = true, sortOrder = 15)
        val b = Task(id = "b", title = "B", scheduledForToday = true, sortOrder = 20)
        val c = Task(id = "c", title = "C", scheduledForToday = true, sortOrder = 30)
        tasksFlow.value = listOf(a, hidden, b, c)
        coEvery { taskRepository.reorderTasks(any()) } returns Result.success(Unit)
        viewModel.selectSort(TaskSortOption.Custom)

        viewModel.reorderTasks(listOf("c", "a", "b"))
        testDispatcher.scheduler.runCurrent()

        coVerify(exactly = 1) { taskRepository.reorderTasks(listOf("c" to 10, "a" to 20, "b" to 30)) }
    }
}
