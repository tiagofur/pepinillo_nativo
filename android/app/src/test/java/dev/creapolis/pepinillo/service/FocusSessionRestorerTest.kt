package dev.creapolis.pepinillo.service

import android.content.Context
import dev.creapolis.pepinillo.platform.feedback.FeedbackManager
import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.feature.focus.FocusMode
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FocusSessionRestorerTest {

    private val context: Context = mockk(relaxed = true)
    private val sessionRepository: SessionRepository = mockk(relaxed = true)
    private lateinit var appScope: TestScope
    private lateinit var engine: FocusEngine
    private lateinit var restorer: FocusSessionRestorer

    @Before
    fun setUp() {
        appScope = TestScope(UnconfinedTestDispatcher())
        val prefsRepo = mockk<UserPreferencesRepository> {
            every { preferences } returns flowOf(UserPreferences(autoStartBreaks = false))
        }
        engine = FocusEngine(
            sessionRepository = sessionRepository,
            taskRepository = mockk<TaskRepository>(relaxed = true),
            prefsRepo = prefsRepo,
            feedbackManager = mockk<FeedbackManager>(relaxed = true),
            scope = appScope,
        )
        restorer = FocusSessionRestorer(engine, appScope)
        mockkObject(FocusTimerService)
    }

    @After
    fun tearDown() = unmockkAll()

    /** A 25-minute Pomodoro whose end passed one minute ago, while the app was dead. */
    private fun seedFinishedPomodoro() {
        val total = 25 * 60_000L
        every { FocusTimerService.readRecoveryState(any()) } returns FocusTimerService.RecoveryState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            status = TimerStatus.Running,
            sessionStartTime = System.currentTimeMillis() - total - 60_000L,
            elapsedMillis = 10_000L,
            totalMillis = total,
            completedSessions = 0,
        )
    }

    private fun verifySessionsRecorded(count: Int) = coVerify(exactly = count) {
        sessionRepository.recordSession(
            mode = any(), startTime = any(), endTime = any(), durationMillis = 25 * 60_000L,
            linkedTaskId = any(), phase = "Work", wasCompleted = true, interruptions = any(),
            pauseCount = any(), totalPauseMillis = any(), pomodoroNumber = any(), targetDurationMillis = any(),
        )
    }

    // #1176: the service that asked for the restore was destroyed while the finished
    // Pomodoro was being saved, which cancelled the save and left the timer at 00:00.
    @Test
    fun `finished pomodoro is saved even if the caller dies during the save`() {
        seedFinishedPomodoro()
        val saveGate = CompletableDeferred<Unit>()
        coEvery {
            sessionRepository.recordSession(
                any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(),
            )
        } coAnswers { saveGate.await(); "session-1" }

        val caller = TestScope(UnconfinedTestDispatcher())
        val job = caller.launch { restorer.restoreOnce(context) }
        job.cancel()
        saveGate.complete(Unit)

        verifySessionsRecorded(1)
        assertEquals(TimerStatus.WaitingForNext, engine.state.value.status)
        assertEquals(FocusPhase.ShortBreak, engine.state.value.phase)
        assertEquals(1, engine.state.value.completedSessions)
    }

    @Test
    fun `asking twice restores and saves only once`() {
        seedFinishedPomodoro()
        coEvery {
            sessionRepository.recordSession(
                any(), any(), any(), any(), any(), any(), any(),
                any(), any(), any(), any(), any(), any(), any(),
            )
        } returns "session-1"

        val caller = TestScope(UnconfinedTestDispatcher())
        val results = mutableListOf<Boolean>()
        caller.launch { results += restorer.restoreOnce(context) }
        caller.launch { results += restorer.restoreOnce(context) }

        assertEquals(listOf(true, true), results)
        verifySessionsRecorded(1)
    }

    @Test
    fun `a session already started by the user is not replaced by the snapshot`() {
        seedFinishedPomodoro()
        engine.start()

        val results = mutableListOf<Boolean>()
        TestScope(UnconfinedTestDispatcher()).launch { results += restorer.restoreOnce(context) }

        assertFalse(results.single())
        verifySessionsRecorded(0)
        assertEquals(TimerStatus.Running, engine.state.value.status)
        engine.stop()
    }

    @Test
    fun `without a snapshot nothing is restored`() {
        every { FocusTimerService.readRecoveryState(any()) } returns null

        val results = mutableListOf<Boolean>()
        TestScope(UnconfinedTestDispatcher()).launch { results += restorer.restoreOnce(context) }

        assertFalse(results.single())
        assertTrue(engine.state.value.status == TimerStatus.Idle)
    }
}
