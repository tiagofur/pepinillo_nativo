package dev.creapolis.pepinillo.feature.onboarding

import android.content.Context
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.domain.tasks.TaskPlanning
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.feature.tasks.model.Task
import dev.creapolis.pepinillo.service.DailyReminderScheduler
import dev.creapolis.pepinillo.widget.WidgetTaskStateManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.runs
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** #1138: what leaving onboarding writes before Focus opens. */
@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    private val taskRepository: TaskRepository = mockk(relaxed = true)
    private val featureGate: FeatureGate = mockk()
    private val focusEngine: FocusEngine = mockk(relaxed = true)
    private val prefsRepo: UserPreferencesRepository = mockk(relaxed = true)
    private val context: Context = mockk(relaxed = true)
    private var finished = 0

    private lateinit var viewModel: OnboardingViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        mockkObject(DailyReminderScheduler, WidgetTaskStateManager)
        every { DailyReminderScheduler.schedule(any(), any(), any()) } just runs
        coEvery { WidgetTaskStateManager.updateLinkedTaskId(any(), any()) } just runs
        every { prefsRepo.preferences } returns flowOf(UserPreferences())
        every { taskRepository.getActiveCount() } returns flowOf(0)
        every { taskRepository.getAllTasks() } returns flowOf(emptyList())
        coEvery { taskRepository.addTask(any()) } returns Result.success(Unit)
        every { featureGate.canAddTask(any()) } returns true
        every { featureGate.canUseMode(any()) } answers { firstArg<FocusMode>().isFreeTier }
        viewModel = OnboardingViewModel(taskRepository, featureGate, focusEngine, prefsRepo, context)
    }

    @After
    fun tearDown() {
        unmockkAll()
        Dispatchers.resetMain()
    }

    private fun finish(result: OnboardingResult) = viewModel.finish(result) { finished++ }

    @Test
    fun `the first task lands in today and is linked before onboarding completes`() {
        val added = slot<Task>()
        coEvery { taskRepository.addTask(capture(added)) } returns Result.success(Unit)

        finish(OnboardingResult(firstTaskTitle = " Llamar al banco "))

        assertEquals("Llamar al banco", added.captured.title)
        assertEquals(TaskPlanning.plannedDay(), added.captured.plannedDate)
        assertTrue(added.captured.scheduledForToday)
        coVerifyOrder {
            taskRepository.addTask(any())
            focusEngine.linkTask(added.captured.id)
            prefsRepo.completeOnboarding()
        }
        assertEquals(1, finished)
    }

    @Test
    fun `skipping the task creates and links nothing`() {
        finish(OnboardingResult(firstTaskTitle = "   "))

        coVerify(exactly = 0) { taskRepository.addTask(any()) }
        verify(exactly = 0) { focusEngine.linkTask(any()) }
        coVerify(exactly = 1) { prefsRepo.completeOnboarding() }
    }

    @Test
    fun `a task that fails to save is not linked and does not trap the user`() {
        coEvery { taskRepository.addTask(any()) } returns Result.failure(IllegalStateException())

        finish(OnboardingResult(firstTaskTitle = "Llamar al banco"))

        verify(exactly = 0) { focusEngine.linkTask(any()) }
        assertEquals(1, finished)
    }

    @Test
    fun `a free mode is saved, and a pro mode or the default is not`() {
        finish(OnboardingResult(mode = FocusMode.Chrono))
        coVerify(exactly = 1) { prefsRepo.updateDefaultMode("Chrono") }

        listOf(FocusMode.Flow, FocusMode.Pomodoro).forEach { mode ->
            viewModel = OnboardingViewModel(taskRepository, featureGate, focusEngine, prefsRepo, context)
            finish(OnboardingResult(mode = mode))
        }
        coVerify(exactly = 1) { prefsRepo.updateDefaultMode(any()) }
    }

    @Test
    fun `the reminder is enabled only when accepted`() {
        finish(OnboardingResult())
        coVerify(exactly = 0) { prefsRepo.updateDailyReminderEnabled(any()) }

        viewModel = OnboardingViewModel(taskRepository, featureGate, focusEngine, prefsRepo, context)
        finish(OnboardingResult(enableReminder = true))
        coVerify(exactly = 1) { prefsRepo.updateDailyReminderEnabled(true) }
        verify(exactly = 1) { DailyReminderScheduler.schedule(context, 9, 0) }
    }

    @Test
    fun `finishing twice applies the choices once`() {
        repeat(2) { finish(OnboardingResult(firstTaskTitle = "Llamar al banco")) }

        coVerify(exactly = 1) { taskRepository.addTask(any()) }
        assertEquals(1, finished)
    }
}
