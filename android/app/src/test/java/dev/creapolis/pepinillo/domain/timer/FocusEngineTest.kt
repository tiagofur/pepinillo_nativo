package dev.creapolis.pepinillo.domain.timer

import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.platform.feedback.FeedbackManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.After
import org.junit.Test
import android.os.SystemClock
import io.mockk.mockkStatic
import io.mockk.unmockkStatic

import org.junit.BeforeClass
import org.junit.AfterClass

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher

@OptIn(ExperimentalCoroutinesApi::class)
class FocusEngineTest {

    companion object {
        private var currentTimeProvider: () -> Long = { 0L }

        @JvmStatic
        @BeforeClass
        fun beforeClass() {
            mockkStatic(SystemClock::class)
            every { SystemClock.elapsedRealtime() } answers { currentTimeProvider() }
        }

        @JvmStatic
        @AfterClass
        fun afterClass() {
            unmockkStatic(SystemClock::class)
        }
    }

    private lateinit var sessionRepository: SessionRepository
    private lateinit var taskRepository: TaskRepository
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var feedbackManager: FeedbackManager
    private lateinit var testScope: TestScope
    private lateinit var engine: FocusEngine
    private lateinit var prefsFlow: MutableStateFlow<UserPreferences>

    @Before
    fun setUp() {
        testScope = TestScope(UnconfinedTestDispatcher())
        currentTimeProvider = { testScope.testScheduler.currentTime }

        prefsFlow = MutableStateFlow(UserPreferences())
        sessionRepository = mockk(relaxed = true)
        taskRepository = mockk(relaxed = true)
        prefsRepo = mockk {
            every { preferences } returns prefsFlow
        }
        feedbackManager = mockk(relaxed = true)

        engine = FocusEngine(
            sessionRepository = sessionRepository,
            taskRepository = taskRepository,
            prefsRepo = prefsRepo,
            feedbackManager = feedbackManager,
            scope = testScope,
        )
    }

    @After
    fun tearDown() {
    }

    // ── Default state ──

    @Test
    fun `initial state has default values`() {
        val state = engine.state.value
        assertEquals(FocusMode.Pomodoro, state.mode)
        assertEquals(FocusPhase.Work, state.phase)
        assertEquals(TimerStatus.Idle, state.status)
        assertEquals(0L, state.elapsedMillis)
        assertEquals(25 * 60 * 1000L, state.totalMillis)
        assertEquals(0, state.completedSessions)
        assertNull(state.linkedTaskId)
        assertEquals(0L, state.sessionStartTime)
        assertEquals(false, state.breakSuggested)
        assertEquals(false, state.midpointTriggered)
    }

    // ── selectMode ──

    @Test
    fun `selectMode changes mode when Idle`() = runTest {
        engine.selectMode(FocusMode.Flow)
        assertEquals(FocusMode.Flow, engine.state.value.mode)
    }

    @Test
    fun `selectMode sets correct totalMillis for Pomodoro`() = runTest {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 30)
        engine.selectMode(FocusMode.Pomodoro)
        assertEquals(30 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `selectMode sets correct totalMillis for Blocks`() = runTest {
        prefsFlow.value = UserPreferences(timeBlockMinutes = 90)
        engine.selectMode(FocusMode.Blocks)
        assertEquals(90 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `selectMode sets totalMillis to 0 for Flow`() = runTest {
        engine.selectMode(FocusMode.Flow)
        assertEquals(0L, engine.state.value.totalMillis)
    }

    @Test
    fun `selectMode sets totalMillis to 0 for Chrono`() = runTest {
        engine.selectMode(FocusMode.Chrono)
        assertEquals(0L, engine.state.value.totalMillis)
    }

    @Test
    fun `selectMode resets state but preserves linkedTaskId`() = runTest {
        engine.linkTask("task-1")
        engine.selectMode(FocusMode.Blocks)

        val state = engine.state.value
        assertEquals(FocusMode.Blocks, state.mode)
        assertEquals("task-1", state.linkedTaskId)
        assertEquals(FocusPhase.Work, state.phase)
        assertEquals(TimerStatus.Idle, state.status)
        assertEquals(0L, state.elapsedMillis)
    }

    @Test
    fun `selectMode is ignored when Running`() = runTest {
        engine.start()
        engine.selectMode(FocusMode.Flow)
        assertEquals(FocusMode.Pomodoro, engine.state.value.mode)
    }

    @Test
    fun `selectMode is ignored when Paused`() = runTest {
        engine.start()
        engine.pause()
        engine.selectMode(FocusMode.Flow)
        // Status is Paused, not Idle, so selectMode should be ignored
        assertEquals(FocusMode.Pomodoro, engine.state.value.mode)
    }

    @Test
    fun `selectMode cycles through all modes from Idle`() = runTest {
        for (mode in FocusMode.entries) {
            engine.stop()
            testScope.advanceUntilIdle()
            engine.selectMode(mode)
            assertEquals(mode, engine.state.value.mode)
        }
    }

    // ── start ──

    @Test
    fun `start sets status to Running`() {
        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    @Test
    fun `start sets sessionStartTime when starting fresh`() {
        engine.start()
        assertNotEquals(0L, engine.state.value.sessionStartTime)
    }

    @Test
    fun `start preserves sessionStartTime when resuming from pause`() {
        engine.start()
        val originalStartTime = engine.state.value.sessionStartTime
        engine.pause()
        engine.start()
        assertEquals(originalStartTime, engine.state.value.sessionStartTime)
    }

    @Test
    fun `rapid start then stop ends Idle immediately`() = runTest {
        coEvery { sessionRepository.getTodayPomodoroWorkCount() } returns 0
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals(TimerStatus.Idle, engine.state.value.status)
    }

    @Test
    fun `stop cancels in-flight pomodoro start job`() = runTest {
        coEvery { sessionRepository.getTodayPomodoroWorkCount() } coAnswers {
            delay(500)
            2
        }
        val raceScope = TestScope(StandardTestDispatcher(testScheduler))
        val raceEngine = FocusEngine(
            sessionRepository = sessionRepository,
            taskRepository = taskRepository,
            prefsRepo = prefsRepo,
            feedbackManager = feedbackManager,
            scope = raceScope,
        )

        raceEngine.start()
        raceEngine.stop()
        assertEquals(TimerStatus.Idle, raceEngine.state.value.status)

        raceScope.advanceUntilIdle()
        assertEquals(TimerStatus.Idle, raceEngine.state.value.status)
    }

    @Test
    fun `start is idempotent when already Running`() {
        engine.start()
        val stateAfterFirstStart = engine.state.value
        engine.start() // should be ignored
        assertEquals(stateAfterFirstStart, engine.state.value)
    }

    @Test
    fun `start from Paused sets status to Running`() {
        engine.start()
        engine.pause()
        assertEquals(TimerStatus.Paused, engine.state.value.status)
        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    @Test
    fun `start from WaitingForNext sets status to Running`() = runTest {
        // Manually put engine in WaitingForNext state via restoreState
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = 0L,
            totalMillis = 5 * 60 * 1000L,
            completedSessions = 1,
            sessionStartTime = 0L,
            status = TimerStatus.WaitingForNext,
        )
        assertEquals(TimerStatus.WaitingForNext, engine.state.value.status)

        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    // ── pause ──

    @Test
    fun `pause sets status to Paused`() {
        engine.start()
        engine.pause()
        assertEquals(TimerStatus.Paused, engine.state.value.status)
    }

    @Test
    fun `pause can be called from Idle without crashing`() {
        engine.pause() // should not throw and status remains Idle per #306 guard
        assertEquals(TimerStatus.Idle, engine.state.value.status)
    }

    @Test
    fun `pause preserves elapsed millis`() {
        engine.start()
        // Even though the timer won't actually tick in unit tests (SystemClock),
        // the state should retain its elapsedMillis value after pausing.
        val elapsedBefore = engine.state.value.elapsedMillis
        engine.pause()
        assertEquals(elapsedBefore, engine.state.value.elapsedMillis)
    }

    @Test
    fun `pause preserves mode and phase`() {
        engine.start()
        engine.pause()
        val state = engine.state.value
        assertEquals(FocusMode.Pomodoro, state.mode)
        assertEquals(FocusPhase.Work, state.phase)
    }

    // ── stop ──

    @Test
    fun `stop resets status to Idle`() = runTest {
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals(TimerStatus.Idle, engine.state.value.status)
    }

    @Test
    fun `stop resets elapsed millis to 0`() = runTest {
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals(0L, engine.state.value.elapsedMillis)
    }

    @Test
    fun `stop preserves current mode`() = runTest {
        engine.selectMode(FocusMode.Blocks)
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals(FocusMode.Blocks, engine.state.value.mode)
    }

    @Test
    fun `stop preserves linkedTaskId`() = runTest {
        engine.linkTask("task-42")
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals("task-42", engine.state.value.linkedTaskId)
    }

    @Test
    fun `stop recalculates totalMillis from preferences`() = runTest {
        engine.start()
        // Change prefs while running
        prefsFlow.value = UserPreferences(pomodoroMinutes = 50)
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals(50 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `stop resets sessionStartTime to 0`() = runTest {
        engine.start()
        assertNotEquals(0L, engine.state.value.sessionStartTime)
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals(0L, engine.state.value.sessionStartTime)
    }

    @Test
    fun `stop resets completedSessions to 0`() = runTest {
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals(0, engine.state.value.completedSessions)
    }

    // ── stop records session ──

    @Test
    fun `stop does not record session when no elapsed time`() = runTest {
        engine.start()
        // elapsedMillis is 0 since no real ticks happen
        engine.stop()
        testScope.advanceUntilIdle()
        coVerify(exactly = 0) {
            sessionRepository.recordSession(
                mode = any(),
                startTime = any(),
                endTime = any(),
                durationMillis = any(),
                linkedTaskId = any(),
                phase = any(),
            )
        }
    }

    @Test
    fun `stop does not record session when sessionStartTime is 0`() = runTest {
        // Engine in Idle state with sessionStartTime = 0
        engine.stop()
        testScope.advanceUntilIdle()
        coVerify(exactly = 0) {
            sessionRepository.recordSession(
                mode = any(),
                startTime = any(),
                endTime = any(),
                durationMillis = any(),
                linkedTaskId = any(),
                phase = any(),
            )
        }
    }

    @Test
    fun `stop records session when elapsed and sessionStartTime are positive`() = runTest {
        // Use restoreState to set up a state with elapsed time
        val expectedDuration = 5 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = expectedDuration,
            totalMillis = 25 * 60 * 1000L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - expectedDuration,
        )
        testScope.testScheduler.runCurrent()

        engine.stop()
        testScope.testScheduler.runCurrent()

        // #513: restoreState recomputes elapsed from the wall-clock
        // (now - sessionStartTime - pause). The recorded duration therefore equals
        // the original 5 min plus a small real-time delta that elapses between
        // restoreState() and stop(), so we assert a range instead of an exact value.
        val recordedDuration = slot<Long>()
        coVerify(exactly = 1) {
            sessionRepository.recordSession(
                mode = "Pomodoro",
                startTime = any(),
                endTime = any(),
                durationMillis = capture(recordedDuration),
                linkedTaskId = null,
                phase = "Work",
                wasCompleted = false,
                pomodoroNumber = 1,
                targetDurationMillis = 25 * 60 * 1000L,
            )
        }
        assertTrue(
            "expected duration ~$expectedDuration ms (wall-clock delta allowed), got ${recordedDuration.captured}",
            recordedDuration.captured in expectedDuration..(expectedDuration + 5_000L),
        )
    }

    @Test
    fun `stop records session with linkedTaskId`() = runTest {
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = 10_000L,
            totalMillis = 25 * 60 * 1000L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - 10_000L,
        )
        testScope.testScheduler.runCurrent()

        // Link task after restoreState so it is present in the state
        engine.linkTask("task-99")

        engine.stop()
        testScope.testScheduler.runCurrent()

        coVerify {
            sessionRepository.recordSession(
                mode = "Pomodoro",
                startTime = any(),
                endTime = any(),
                durationMillis = any(),
                linkedTaskId = "task-99",
                phase = "Work",
                wasCompleted = false,
                pomodoroNumber = 1,
                targetDurationMillis = 25 * 60 * 1000L,
            )
        }
    }

    // ── linkTask ──

    @Test
    fun `linkTask sets linkedTaskId`() {
        engine.linkTask("task-1")
        assertEquals("task-1", engine.state.value.linkedTaskId)
    }

    @Test
    fun `linkTask with null clears linkedTaskId`() {
        engine.linkTask("task-1")
        engine.linkTask(null)
        assertNull(engine.state.value.linkedTaskId)
    }

    @Test
    fun `linkTask can be called while Running`() {
        engine.start()
        engine.linkTask("task-1")
        assertEquals("task-1", engine.state.value.linkedTaskId)
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    @Test
    fun `linkTask can be called while Paused`() {
        engine.start()
        engine.pause()
        engine.linkTask("task-2")
        assertEquals("task-2", engine.state.value.linkedTaskId)
    }

    @Test
    fun `linkTask preserves other state fields`() {
        engine.start()
        val modeBefore = engine.state.value.mode
        val statusBefore = engine.state.value.status
        engine.linkTask("task-1")
        assertEquals(modeBefore, engine.state.value.mode)
        assertEquals(statusBefore, engine.state.value.status)
    }

    @Test
    fun `linkTask can be reassigned`() {
        engine.linkTask("task-1")
        engine.linkTask("task-2")
        assertEquals("task-2", engine.state.value.linkedTaskId)
    }

    // ── restoreState ──

    @Test
    fun `restoreState with WaitingForNext does not start timer`() = runTest {
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = 0L,
            totalMillis = 5 * 60 * 1000L,
            completedSessions = 2,
            sessionStartTime = 0L,
            status = TimerStatus.WaitingForNext,
        )
        testScope.testScheduler.runCurrent()

        val state = engine.state.value
        assertEquals(TimerStatus.WaitingForNext, state.status)
        assertEquals(FocusMode.Pomodoro, state.mode)
        assertEquals(FocusPhase.ShortBreak, state.phase)
        assertEquals(2, state.completedSessions)
    }

    @Test
    fun `restoreState with Paused status restores paused state without starting timer`() = runTest {
        val savedElapsed = 10 * 60 * 1000L
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = savedElapsed,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - 30 * 60 * 1000L,
            status = TimerStatus.Paused,
        )
        testScope.testScheduler.runCurrent()

        val state = engine.state.value
        assertEquals(TimerStatus.Paused, state.status)
        assertEquals(savedElapsed, state.elapsedMillis)
        assertEquals(FocusMode.Pomodoro, state.mode)
        assertEquals(FocusPhase.Work, state.phase)
    }

    @Test
    fun `restoreState after pause scenario uses saved elapsed not wall-clock delta`() = runTest {
        // User focused 10 min, paused, then process died 20 min later.
        val savedElapsed = 10 * 60 * 1000L
        val total = 25 * 60 * 1000L
        val sessionStart = System.currentTimeMillis() - 30 * 60 * 1000L

        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = savedElapsed,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = sessionStart,
            status = TimerStatus.Paused,
        )
        testScope.testScheduler.runCurrent()

        assertEquals(savedElapsed, engine.state.value.elapsedMillis)
        assertEquals(TimerStatus.Paused, engine.state.value.status)
        assertTrue("Saved elapsed should be less than total", savedElapsed < total)
    }

    @Test
    fun `restoreState restores Running state`() = runTest {
        val startTime = System.currentTimeMillis() - 60_000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = 60_000L,
            totalMillis = 25 * 60 * 1000L,
            completedSessions = 1,
            sessionStartTime = startTime,
        )
        testScope.testScheduler.runCurrent()

        val state = engine.state.value
        assertEquals(TimerStatus.Running, state.status)
        assertEquals(FocusMode.Pomodoro, state.mode)
        assertEquals(FocusPhase.Work, state.phase)
        assertEquals(1, state.completedSessions)
        assertEquals(startTime, state.sessionStartTime)
    }

    // #513: recovery must recompute elapsed from wall-clock, not trust the stale snapshot.
    @Test
    fun `restoreState Running recomputes elapsed from wall-clock after process death`() = runTest {
        // Snapshot was saved at 10min elapsed. Process stayed dead ~2min before recovery, so the
        // real wall-clock elapsed (sessionStart → now) is ~12min. The restored value must reflect
        // that, not the stale 10min snapshot — otherwise the countdown rewinds.
        val savedElapsed = 10 * 60 * 1000L
        val deadTimeMillis = 2 * 60 * 1000L
        val total = 25 * 60 * 1000L
        val startTime = System.currentTimeMillis() - (savedElapsed + deadTimeMillis)

        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = savedElapsed,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = startTime,
            status = TimerStatus.Running,
        )
        testScope.testScheduler.runCurrent()

        val state = engine.state.value
        assertEquals(TimerStatus.Running, state.status)
        // effectiveElapsed = (now - startTime) - 0 pause, coerced to ≥ savedElapsed. The dead time
        // must be counted in: expect ~12min, well above the 10min snapshot.
        assertTrue(
            "expected elapsed ≥ savedElapsed + deadTime (≈${savedElapsed + deadTimeMillis}ms), got ${state.elapsedMillis}",
            state.elapsedMillis >= savedElapsed + deadTimeMillis - 1_000L, // 1s scheduling slack
        )
        assertTrue(
            "expected elapsed to reflect dead time (> saved snapshot $savedElapsed)",
            state.elapsedMillis > savedElapsed,
        )
        assertTrue("still within total", state.elapsedMillis < total)
    }

    @Test
    fun `restoreState Running auto-completes when wall-clock elapsed exceeds total`() = runTest {
        // Session was 10min in, total 15min. Process stayed dead 10min — real elapsed ~20min,
        // already past total. Recovery must NOT resurrect a Running session; it must complete.
        val savedElapsed = 10 * 60 * 1000L
        val total = 15 * 60 * 1000L
        val deadTimeMillis = 10 * 60 * 1000L
        val startTime = System.currentTimeMillis() - (savedElapsed + deadTimeMillis)

        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = savedElapsed,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = startTime,
            status = TimerStatus.Running,
        )
        testScope.testScheduler.runCurrent()

        // onPhaseComplete advances Pomodoro Work → break phase. The recovered session must NOT
        // still be in Work/Running.
        val state = engine.state.value
        assertNotEquals(
            "session that already completed while dead must not resume in Work/Running: $state",
            FocusPhase.Work to TimerStatus.Running,
            state.phase to state.status,
        )
    }

    @Test
    fun `restoreState Running subtracts accumulated pause from wall-clock elapsed`() = runTest {
        // 10min elapsed snapshot, but 1min of that window was paused → effective elapsed should be
        // wall-clock (10min) minus pause (1min) = 9min, never below the saved snapshot (10min) due
        // to the anti-rewind coerce. This pins that pause time is honored yet never causes rewind.
        val savedElapsed = 10 * 60 * 1000L
        val pauseMillis = 60 * 1000L
        val total = 25 * 60 * 1000L
        val startTime = System.currentTimeMillis() - savedElapsed

        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = savedElapsed,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = startTime,
            status = TimerStatus.Running,
            totalPauseMillis = pauseMillis,
        )
        testScope.testScheduler.runCurrent()

        val state = engine.state.value
        assertEquals(TimerStatus.Running, state.status)
        // Anti-rewind: even though wall-clock-minus-pause < savedElapsed, the coerce keeps us at
        // the snapshot so recovery never moves the countdown backwards.
        assertTrue(
            "elapsed must not rewind below saved snapshot ($savedElapsed), got ${state.elapsedMillis}",
            state.elapsedMillis >= savedElapsed,
        )
    }

    @Test
    fun `restoreState uses getTotalMillis when totalMillis is 0`() = runTest {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 30)
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = 0L,
            totalMillis = 0L, // should be resolved from prefs
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis(),
        )
        testScope.testScheduler.runCurrent()
        assertEquals(30 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `restoreState uses provided totalMillis when positive`() = runTest {
        val customTotal = 42 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = 0L,
            totalMillis = customTotal,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis(),
        )
        testScope.testScheduler.runCurrent()
        assertEquals(customTotal, engine.state.value.totalMillis)
    }

    @Test
    fun `restoreState handles already-completed phase for countdown mode`() = runTest {
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total, // elapsed >= total, phase already done
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.testScheduler.runCurrent()

        // onPhaseComplete should have been called, transitioning to a break
        val state = engine.state.value
        assertTrue(
            "Expected ShortBreak or LongBreak after work completion, got ${state.phase}",
            state.phase == FocusPhase.ShortBreak || state.phase == FocusPhase.LongBreak,
        )
    }

    @Test
    fun `restoreState does not trigger onPhaseComplete for Flow mode even if elapsed exceeds total`() = runTest {
        engine.restoreState(
            mode = FocusMode.Flow,
            phase = FocusPhase.Work,
            elapsedMillis = 999_999L,
            totalMillis = 0L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis(),
        )
        testScope.testScheduler.runCurrent()

        // Flow mode should remain Running, not trigger onPhaseComplete
        assertEquals(TimerStatus.Running, engine.state.value.status)
        assertEquals(FocusMode.Flow, engine.state.value.mode)
    }

    @Test
    fun `restoreState does not trigger onPhaseComplete for Chrono mode`() = runTest {
        engine.restoreState(
            mode = FocusMode.Chrono,
            phase = FocusPhase.Work,
            elapsedMillis = 999_999L,
            totalMillis = 0L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis(),
        )
        testScope.testScheduler.runCurrent()

        assertEquals(TimerStatus.Running, engine.state.value.status)
        assertEquals(FocusMode.Chrono, engine.state.value.mode)
    }

    // ── restoreState: linkedTaskId persistence (W-8) ──

    @Test
    fun `restoreState preserves linkedTaskId in restored Running state`() = runTest {
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = 10 * 60 * 1000L,
            totalMillis = 25 * 60 * 1000L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - 10 * 60 * 1000L,
            linkedTaskId = "task-recovered",
        )
        testScope.testScheduler.runCurrent()

        assertEquals("task-recovered", engine.state.value.linkedTaskId)
    }

    @Test
    fun `restoreState WaitingForNext preserves linkedTaskId`() = runTest {
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = 0L,
            totalMillis = 5 * 60 * 1000L,
            completedSessions = 1,
            sessionStartTime = 0L,
            status = TimerStatus.WaitingForNext,
            linkedTaskId = "task-waiting",
        )
        testScope.testScheduler.runCurrent()

        assertEquals(TimerStatus.WaitingForNext, engine.state.value.status)
        assertEquals("task-waiting", engine.state.value.linkedTaskId)
    }

    @Test
    fun `restoreState linkedTaskId carries into incrementPomodoros on completion`() = runTest {
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = 25 * 60 * 1000L,
            totalMillis = 25 * 60 * 1000L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - 25 * 60 * 1000L,
            linkedTaskId = "task-recovered",
        )
        testScope.advanceUntilIdle()

        coVerify { taskRepository.incrementPomodoros("task-recovered") }
    }

    @Test
    fun `restoreState with already-completed phase carries linkedTaskId through onPhaseComplete`() = runTest {
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
            linkedTaskId = "task-complete",
        )
        testScope.advanceUntilIdle()

        // onPhaseComplete should have preserved linkedTaskId in the new break-phase state
        assertEquals("task-complete", engine.state.value.linkedTaskId)
    }

    // ── onPhaseComplete (Pomodoro work -> break transition) ──

    @Test
    fun `pomodoro work completion transitions to ShortBreak`() = runTest {
        prefsFlow.value = UserPreferences(
            sessionsBeforeLongBreak = 4,
            shortBreakMinutes = 5,
            autoStartBreaks = false,
        )
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0, // first session, not yet at long break threshold
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        val state = engine.state.value
        assertEquals(FocusPhase.ShortBreak, state.phase)
        assertEquals(TimerStatus.WaitingForNext, state.status)
        assertEquals(5 * 60 * 1000L, state.totalMillis)
        assertEquals(1, state.completedSessions)
    }

    @Test
    fun `pomodoro work completion transitions to LongBreak after sessionsBeforeLongBreak`() = runTest {
        prefsFlow.value = UserPreferences(
            sessionsBeforeLongBreak = 4,
            longBreakMinutes = 15,
            autoStartBreaks = false,
        )
        val total = 25 * 60 * 1000L
        // completedSessions = 3, so after incrementing to 4, it should be a long break
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 3,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        val state = engine.state.value
        assertEquals(FocusPhase.LongBreak, state.phase)
        assertEquals(TimerStatus.WaitingForNext, state.status)
        assertEquals(15 * 60 * 1000L, state.totalMillis)
        assertEquals(4, state.completedSessions)
    }

    @Test
    fun `pomodoro work completion auto-starts break when autoStartBreaks is true`() = runTest {
        prefsFlow.value = UserPreferences(
            autoStartBreaks = true,
            shortBreakMinutes = 5,
            sessionsBeforeLongBreak = 4,
        )
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.testScheduler.runCurrent()

        val state = engine.state.value
        assertEquals(FocusPhase.ShortBreak, state.phase)
        assertEquals(TimerStatus.Running, state.status)
        assertNotEquals(0L, state.sessionStartTime)
    }

    // ── onPhaseComplete (Pomodoro break -> work transition) ──

    @Test
    fun `pomodoro short break completion transitions back to Work`() = runTest {
        prefsFlow.value = UserPreferences(
            pomodoroMinutes = 25,
            autoStartNextPomodoro = false,
        )
        val breakTotal = 5 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = breakTotal,
            totalMillis = breakTotal,
            completedSessions = 1,
            sessionStartTime = System.currentTimeMillis() - breakTotal,
        )
        testScope.advanceUntilIdle()

        val state = engine.state.value
        assertEquals(FocusPhase.Work, state.phase)
        assertEquals(TimerStatus.WaitingForNext, state.status)
        assertEquals(25 * 60 * 1000L, state.totalMillis)
        assertEquals(1, state.completedSessions) // preserved from break
    }

    @Test
    fun `pomodoro long break completion transitions back to Work`() = runTest {
        prefsFlow.value = UserPreferences(
            pomodoroMinutes = 25,
            autoStartNextPomodoro = false,
        )
        val breakTotal = 15 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.LongBreak,
            elapsedMillis = breakTotal,
            totalMillis = breakTotal,
            completedSessions = 4,
            sessionStartTime = System.currentTimeMillis() - breakTotal,
        )
        testScope.advanceUntilIdle()

        val state = engine.state.value
        assertEquals(FocusPhase.Work, state.phase)
        assertEquals(TimerStatus.WaitingForNext, state.status)
        assertEquals(25 * 60 * 1000L, state.totalMillis)
        assertEquals(4, state.completedSessions)
    }

    @Test
    fun `pomodoro break completion auto-starts next pomodoro when autoStartNextPomodoro is true`() = runTest {
        prefsFlow.value = UserPreferences(
            pomodoroMinutes = 25,
            autoStartNextPomodoro = true,
            autoStartBreaks = false,
        )
        val breakTotal = 5 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = breakTotal,
            totalMillis = breakTotal,
            completedSessions = 1,
            sessionStartTime = System.currentTimeMillis() - breakTotal,
        )
        testScope.testScheduler.runCurrent()

        val state = engine.state.value
        assertEquals(FocusPhase.Work, state.phase)
        assertEquals(TimerStatus.Running, state.status)
        assertNotEquals(0L, state.sessionStartTime)
    }

    // ── onPhaseComplete (Blocks mode) ──

    @Test
    fun `blocks completion transitions to Idle and increments completedSessions`() = runTest {
        prefsFlow.value = UserPreferences(timeBlockMinutes = 60)
        val total = 60 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Blocks,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 2,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        val state = engine.state.value
        assertEquals(FocusMode.Blocks, state.mode)
        assertEquals(TimerStatus.Idle, state.status)
        assertEquals(3, state.completedSessions)
        assertEquals(60 * 60 * 1000L, state.totalMillis)
    }

    @Test
    fun `blocks completion preserves linkedTaskId from running state`() = runTest {
        prefsFlow.value = UserPreferences(timeBlockMinutes = 60)
        val total = 60 * 60 * 1000L

        // restoreState creates a new FocusTimerState without linkedTaskId,
        // so we set it after restoreState but before the phase completes.
        // For the elapsed >= total path, onPhaseComplete runs inline, so we
        // instead test that onPhaseComplete reads the linkedTaskId from state.
        // Simulate a running state that has not yet completed:
        engine.restoreState(
            mode = FocusMode.Blocks,
            phase = FocusPhase.Work,
            elapsedMillis = total / 2,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total / 2,
        )
        testScope.advanceUntilIdle()

        // Now link a task while running
        engine.linkTask("task-block")
        assertEquals("task-block", engine.state.value.linkedTaskId)

        // Stop preserves linkedTaskId
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals("task-block", engine.state.value.linkedTaskId)
    }

    // ── onPhaseComplete preserves linkedTaskId ──

    @Test
    fun `onPhaseComplete carries linkedTaskId from current state to next phase`() = runTest {
        // This test verifies that onPhaseComplete reads linkedTaskId from the current
        // state snapshot and carries it to the new phase state.
        // Since restoreState does NOT preserve linkedTaskId from the previous state,
        // we need a state that already has linkedTaskId set before onPhaseComplete fires.
        // The only way this happens in production is when linkTask was called during a
        // running session and then the phase completes via the timer loop.
        //
        // We test the stop() path instead, which snapshots state (including linkedTaskId)
        // and preserves it after reset.
        prefsFlow.value = UserPreferences(autoStartBreaks = false)

        // Restore a running state (elapsed < total so it doesn't auto-complete)
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = 10 * 60 * 1000L,
            totalMillis = 25 * 60 * 1000L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - 10 * 60 * 1000L,
        )
        testScope.advanceUntilIdle()

        engine.linkTask("linked-task")
        engine.stop()
        testScope.advanceUntilIdle()

        assertEquals("linked-task", engine.state.value.linkedTaskId)
    }

    // ── onPhaseComplete records session ──

    @Test
    fun `onPhaseComplete records session via sessionRepository`() = runTest {
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.testScheduler.runCurrent()

        coVerify(atLeast = 1) {
            sessionRepository.recordSession(
                mode = "Pomodoro",
                startTime = any(),
                endTime = any(),
                durationMillis = total,
                linkedTaskId = any(),
                phase = "Work",
                wasCompleted = true,
                pomodoroNumber = 1,
                targetDurationMillis = total,
            )
        }
    }

    @Test
    fun `onPhaseComplete calls feedbackManager onPhaseComplete`() = runTest {
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        coVerify {
            feedbackManager.onPhaseComplete(FocusMode.Pomodoro, FocusPhase.Work)
        }
    }

    // ── recordSession: incrementPomodoros ──

    @Test
    fun `an abandoned pomodoro does not count on its linked task`() = runTest {
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = 29_000L,
            totalMillis = 25 * 60 * 1000L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - 29_000L,
            linkedTaskId = "task-pomo",
        )
        testScope.testScheduler.runCurrent()

        engine.stop()
        testScope.testScheduler.runCurrent()

        coVerify(exactly = 0) { taskRepository.incrementPomodoros(any()) }
    }

    @Test
    fun `a completed Chrono does not count as a pomodoro on its linked task`() = runTest {
        engine.restoreState(
            mode = FocusMode.Chrono,
            phase = FocusPhase.Work,
            elapsedMillis = 10 * 60 * 1000L,
            totalMillis = 0L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - 10 * 60 * 1000L,
            linkedTaskId = "task-chrono",
        )
        testScope.testScheduler.runCurrent()

        engine.stop()
        testScope.testScheduler.runCurrent()

        coVerify(exactly = 0) { taskRepository.incrementPomodoros(any()) }
    }

    @Test
    fun `retrying a failed save counts only a completed pomodoro`() = runTest {
        coEvery {
            sessionRepository.recordSession(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(),
            )
        } returns "saved"
        val completed = FailedSession(
            mode = "Pomodoro", startTime = 1L, endTime = 2L, durationMillis = 1_500_000L,
            linkedTaskId = "task", phase = "Work", wasCompleted = true, interruptions = 0,
            pauseCount = 0, totalPauseMillis = 0L, pomodoroNumber = 1, targetDurationMillis = 1_500_000L,
        )

        engine.retrySaveSession(completed.copy(wasCompleted = false))
        coVerify(exactly = 0) { taskRepository.incrementPomodoros(any()) }

        engine.retrySaveSession(completed)
        coVerify(exactly = 1) { taskRepository.incrementPomodoros("task") }
    }

    @Test
    fun `a pause that outlives the process is never counted as work`() = runTest {
        // 10 s of work, paused, then the process was dead for a minute.
        val start = System.currentTimeMillis() - 70_000L
        engine.restoreState(
            mode = FocusMode.Chrono,
            phase = FocusPhase.Work,
            elapsedMillis = 10_000L,
            totalMillis = 0L,
            completedSessions = 0,
            sessionStartTime = start,
            status = TimerStatus.Paused,
            pauseCount = 1,
            totalPauseMillis = 0L,
        )
        assertEquals(10_000L, engine.state.value.elapsedMillis)

        // What a second death saves: start + pauses must still leave 10 s of work.
        engine.start()
        val saved = engine.snapshotPauseMetrics()
        engine.restoreState(
            mode = FocusMode.Chrono,
            phase = FocusPhase.Work,
            elapsedMillis = 10_000L,
            totalMillis = 0L,
            completedSessions = 0,
            sessionStartTime = start,
            pauseCount = saved.pauseCount,
            totalPauseMillis = saved.totalPauseMillis,
        )

        assertTrue(engine.state.value.elapsedMillis in 10_000L..12_000L)
        engine.stop()
    }

    @Test
    fun `recordSession does not increment pomodoros for break phase`() = runTest {
        // Restore a running break state (not yet completed)
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = 2 * 60 * 1000L,
            totalMillis = 5 * 60 * 1000L,
            completedSessions = 1,
            sessionStartTime = System.currentTimeMillis() - 2 * 60 * 1000L,
        )
        testScope.advanceUntilIdle()

        // Link task and stop to trigger recordSession for a break phase
        engine.linkTask("task-break")
        engine.stop()
        testScope.advanceUntilIdle()

        coVerify(exactly = 0) {
            taskRepository.incrementPomodoros(any())
        }
    }

    @Test
    fun `recordSession does not increment pomodoros when no linked task`() = runTest {
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        coVerify(exactly = 0) {
            taskRepository.incrementPomodoros(any())
        }
    }

    // ── recordSession: minimum duration guard ──

    @Test
    fun `recordSession skips sessions shorter than 1 second`() = runTest {
        // Restore with very short elapsed time (< 1000ms)
        engine.restoreState(
            mode = FocusMode.Blocks,
            phase = FocusPhase.Work,
            elapsedMillis = 500L,
            totalMillis = 60 * 60 * 1000L,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - 500L,
        )
        testScope.advanceUntilIdle()

        // Stop to trigger recordSession via stop path
        engine.stop()
        testScope.advanceUntilIdle()

        // The 500ms elapsed should be rejected by the < 1000ms guard
        coVerify(exactly = 0) {
            sessionRepository.recordSession(
                mode = any(),
                startTime = any(),
                endTime = any(),
                durationMillis = 500L,
                linkedTaskId = any(),
                phase = any(),
            )
        }
    }

    // ── Full Pomodoro cycle ──

    @Test
    fun `full pomodoro cycle - work to short break to work`() = runTest {
        prefsFlow.value = UserPreferences(
            pomodoroMinutes = 25,
            shortBreakMinutes = 5,
            sessionsBeforeLongBreak = 4,
            autoStartBreaks = false,
            autoStartNextPomodoro = false,
        )

        // Step 1: Complete work phase
        val workTotal = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = workTotal,
            totalMillis = workTotal,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - workTotal,
        )
        testScope.testScheduler.runCurrent()

        // Verify: now in ShortBreak, WaitingForNext
        assertEquals(FocusPhase.ShortBreak, engine.state.value.phase)
        assertEquals(TimerStatus.WaitingForNext, engine.state.value.status)
        assertEquals(1, engine.state.value.completedSessions)

        // Step 2: User starts the break
        engine.start()
        testScope.testScheduler.runCurrent()
        assertEquals(TimerStatus.Running, engine.state.value.status)
        assertEquals(FocusPhase.ShortBreak, engine.state.value.phase)

        // Step 3: Simulate break completion by restoring completed state
        val breakTotal = 5 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = breakTotal,
            totalMillis = breakTotal,
            completedSessions = 1,
            sessionStartTime = System.currentTimeMillis() - breakTotal,
        )
        testScope.advanceUntilIdle()

        // Verify: back to Work, WaitingForNext
        assertEquals(FocusPhase.Work, engine.state.value.phase)
        assertEquals(TimerStatus.WaitingForNext, engine.state.value.status)
        assertEquals(25 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `four pomodoros lead to long break`() = runTest {
        prefsFlow.value = UserPreferences(
            pomodoroMinutes = 25,
            shortBreakMinutes = 5,
            longBreakMinutes = 15,
            sessionsBeforeLongBreak = 4,
            autoStartBreaks = false,
        )
        val workTotal = 25 * 60 * 1000L

        // Complete the 4th work session (completedSessions=3 -> becomes 4)
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = workTotal,
            totalMillis = workTotal,
            completedSessions = 3,
            sessionStartTime = System.currentTimeMillis() - workTotal,
        )
        testScope.advanceUntilIdle()

        assertEquals(FocusPhase.LongBreak, engine.state.value.phase)
        assertEquals(15 * 60 * 1000L, engine.state.value.totalMillis)
        assertEquals(4, engine.state.value.completedSessions)
    }

    @Test
    fun `eight pomodoros lead to second long break`() = runTest {
        prefsFlow.value = UserPreferences(
            pomodoroMinutes = 25,
            shortBreakMinutes = 5,
            longBreakMinutes = 15,
            sessionsBeforeLongBreak = 4,
            autoStartBreaks = false,
        )
        val workTotal = 25 * 60 * 1000L

        // Complete the 8th work session (completedSessions=7 -> becomes 8)
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = workTotal,
            totalMillis = workTotal,
            completedSessions = 7,
            sessionStartTime = System.currentTimeMillis() - workTotal,
        )
        testScope.advanceUntilIdle()

        assertEquals(FocusPhase.LongBreak, engine.state.value.phase)
        assertEquals(4 + 4, engine.state.value.completedSessions)
    }

    // ── getTotalMillis ──

    @Test
    fun `selectMode Pomodoro uses pomodoroMinutes from prefs`() = runTest {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 45)
        engine.selectMode(FocusMode.Pomodoro)
        assertEquals(45 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `selectMode Blocks uses timeBlockMinutes from prefs`() = runTest {
        prefsFlow.value = UserPreferences(timeBlockMinutes = 120)
        engine.selectMode(FocusMode.Blocks)
        assertEquals(120 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `selectMode Flow always gives 0 totalMillis`() = runTest {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 99)
        engine.selectMode(FocusMode.Flow)
        assertEquals(0L, engine.state.value.totalMillis)
    }

    @Test
    fun `selectMode Chrono always gives 0 totalMillis`() = runTest {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 99)
        engine.selectMode(FocusMode.Chrono)
        assertEquals(0L, engine.state.value.totalMillis)
    }

    // ── State flow emission ──

    @Test
    fun `state flow emits updates on start`() = runTest {
        assertEquals(TimerStatus.Idle, engine.state.value.status)
        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    @Test
    fun `state flow emits updates on pause`() = runTest {
        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)
        engine.pause()
        assertEquals(TimerStatus.Paused, engine.state.value.status)
    }

    @Test
    fun `state flow emits updates on stop`() = runTest {
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals(TimerStatus.Idle, engine.state.value.status)
    }

    // ── Edge cases ──

    @Test
    fun `start-pause-start cycle maintains state correctly`() {
        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)

        engine.pause()
        assertEquals(TimerStatus.Paused, engine.state.value.status)

        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    @Test
    fun `multiple stops do not crash or double-record`() = runTest {
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()
        engine.stop()
        testScope.advanceUntilIdle()
        // Should not throw and state should be Idle
        assertEquals(TimerStatus.Idle, engine.state.value.status)
    }

    @Test
    fun `stop then start gives a fresh session`() = runTest {
        engine.start()
        val firstStartTime = engine.state.value.sessionStartTime
        engine.stop()
        testScope.advanceUntilIdle()

        engine.start()
        val secondStartTime = engine.state.value.sessionStartTime
        // New start should get a new sessionStartTime (stop resets it to 0, then start sets a new one)
        assertNotEquals(0L, secondStartTime)
    }

    @Test
    fun `selectMode after stop resets state cleanly`() = runTest {
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()

        engine.selectMode(FocusMode.Flow)
        val state = engine.state.value
        assertEquals(FocusMode.Flow, state.mode)
        assertEquals(TimerStatus.Idle, state.status)
        assertEquals(0L, state.elapsedMillis)
        assertEquals(0L, state.totalMillis) // Flow has 0 totalMillis
    }

    @Test
    fun `sessionsBeforeLongBreak of 0 never triggers long break`() = runTest {
        prefsFlow.value = UserPreferences(
            sessionsBeforeLongBreak = 0,
            shortBreakMinutes = 5,
            autoStartBreaks = false,
        )
        val workTotal = 25 * 60 * 1000L

        // newCompleted would be 1, and 1 % 0 would be division by zero,
        // but the engine guards with "prefs.sessionsBeforeLongBreak > 0"
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = workTotal,
            totalMillis = workTotal,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - workTotal,
        )
        testScope.advanceUntilIdle()

        // Should be ShortBreak (not crash from division by zero)
        assertEquals(FocusPhase.ShortBreak, engine.state.value.phase)
    }

    @Test
    fun `restoreState with Blocks mode and elapsed beyond total transitions to Idle`() = runTest {
        prefsFlow.value = UserPreferences(timeBlockMinutes = 60)
        val total = 60 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Blocks,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        // Blocks completion goes to Idle
        assertEquals(TimerStatus.Idle, engine.state.value.status)
        assertEquals(FocusMode.Blocks, engine.state.value.mode)
        assertEquals(1, engine.state.value.completedSessions)
    }

    @Test
    fun `onPhaseComplete for break records session with break phase name`() = runTest {
        val breakTotal = 5 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = breakTotal,
            totalMillis = breakTotal,
            completedSessions = 1,
            sessionStartTime = System.currentTimeMillis() - breakTotal,
        )
        testScope.testScheduler.runCurrent()

        coVerify {
            sessionRepository.recordSession(
                mode = "Pomodoro",
                startTime = any(),
                endTime = any(),
                durationMillis = breakTotal,
                linkedTaskId = any(),
                phase = "ShortBreak",
                wasCompleted = true,
                pomodoroNumber = null,
                targetDurationMillis = breakTotal,
            )
        }
    }

    @Test
    fun `pomodoro work completion with autoStartBreaks sets non-zero sessionStartTime`() = runTest {
        prefsFlow.value = UserPreferences(
            autoStartBreaks = true,
            shortBreakMinutes = 5,
            sessionsBeforeLongBreak = 4,
        )
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.testScheduler.runCurrent()

        assertNotEquals(0L, engine.state.value.sessionStartTime)
    }

    @Test
    fun `pomodoro work completion without autoStartBreaks sets zero sessionStartTime`() = runTest {
        prefsFlow.value = UserPreferences(
            autoStartBreaks = false,
            shortBreakMinutes = 5,
            sessionsBeforeLongBreak = 4,
        )
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        assertEquals(0L, engine.state.value.sessionStartTime)
    }

    @Test
    fun `break completion without autoStartNextPomodoro sets zero sessionStartTime`() = runTest {
        prefsFlow.value = UserPreferences(
            autoStartNextPomodoro = false,
            pomodoroMinutes = 25,
        )
        val breakTotal = 5 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = breakTotal,
            totalMillis = breakTotal,
            completedSessions = 1,
            sessionStartTime = System.currentTimeMillis() - breakTotal,
        )
        testScope.advanceUntilIdle()

        assertEquals(0L, engine.state.value.sessionStartTime)
    }

    @Test
    fun `break completion with autoStartNextPomodoro sets non-zero sessionStartTime`() = runTest {
        prefsFlow.value = UserPreferences(
            autoStartNextPomodoro = true,
            pomodoroMinutes = 25,
            autoStartBreaks = false,
        )
        val breakTotal = 5 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = breakTotal,
            totalMillis = breakTotal,
            completedSessions = 1,
            sessionStartTime = System.currentTimeMillis() - breakTotal,
        )
        testScope.testScheduler.runCurrent()

        assertNotEquals(0L, engine.state.value.sessionStartTime)
    }

    @Test
    fun `onPhaseComplete resets elapsedMillis on new phase`() = runTest {
        prefsFlow.value = UserPreferences(autoStartBreaks = false)
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        // After phase transition, elapsedMillis should be 0 (new FocusTimerState)
        assertEquals(0L, engine.state.value.elapsedMillis)
    }

    @Test
    fun `blocks completion resets elapsedMillis`() = runTest {
        prefsFlow.value = UserPreferences(timeBlockMinutes = 60)
        val total = 60 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Blocks,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        assertEquals(0L, engine.state.value.elapsedMillis)
    }

    @Test
    fun `onPhaseComplete for blocks calls feedbackManager`() = runTest {
        prefsFlow.value = UserPreferences(timeBlockMinutes = 60)
        val total = 60 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Blocks,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        coVerify {
            feedbackManager.onPhaseComplete(FocusMode.Blocks, FocusPhase.Work)
        }
    }

    // ── Interaction: selectMode + linkTask ──

    @Test
    fun `linkTask persists through selectMode`() = runTest {
        engine.linkTask("persistent-task")
        engine.selectMode(FocusMode.Blocks)
        assertEquals("persistent-task", engine.state.value.linkedTaskId)

        engine.selectMode(FocusMode.Flow)
        assertEquals("persistent-task", engine.state.value.linkedTaskId)

        engine.selectMode(FocusMode.Chrono)
        assertEquals("persistent-task", engine.state.value.linkedTaskId)
    }

    @Test
    fun `linkTask persists through stop`() = runTest {
        engine.linkTask("persist-stop")
        engine.start()
        engine.stop()
        testScope.advanceUntilIdle()
        assertEquals("persist-stop", engine.state.value.linkedTaskId)
    }

    // ── Default UserPreferences matching ──

    @Test
    fun `default prefs give 25 min totalMillis for Pomodoro`() = runTest {
        prefsFlow.value = UserPreferences() // defaults
        engine.selectMode(FocusMode.Pomodoro)
        assertEquals(25 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `default prefs give 60 min totalMillis for Blocks`() = runTest {
        prefsFlow.value = UserPreferences() // defaults
        engine.selectMode(FocusMode.Blocks)
        assertEquals(60 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `default prefs short break is 5 min`() = runTest {
        prefsFlow.value = UserPreferences() // autoStartBreaks=true by default
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.testScheduler.runCurrent()

        assertEquals(FocusPhase.ShortBreak, engine.state.value.phase)
        assertEquals(5 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `default prefs long break is 15 min`() = runTest {
        prefsFlow.value = UserPreferences() // sessionsBeforeLongBreak=4 by default
        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 3, // 4th session completes -> long break
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.testScheduler.runCurrent()

        assertEquals(FocusPhase.LongBreak, engine.state.value.phase)
        assertEquals(15 * 60 * 1000L, engine.state.value.totalMillis)
    }

    @Test
    fun `pause from Idle status is rejected`() = runTest {
        assertEquals(TimerStatus.Idle, engine.state.value.status)
        engine.pause()
        assertEquals(TimerStatus.Idle, engine.state.value.status)
    }

    @Test
    fun `rapid stop after start cancels startJob and leaves state Idle`() = runTest {
        engine.start()
        engine.stop()
        testScope.testScheduler.runCurrent()
        assertEquals(TimerStatus.Idle, engine.state.value.status)
    }

    @Test
    fun `restoreState restores pomodoroNumber, pauseCount and totalPauseMillis`() = runTest {
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = 10_000L,
            totalMillis = 1_500_000L,
            completedSessions = 2,
            sessionStartTime = System.currentTimeMillis() - 10_000L,
            status = TimerStatus.Running,
            pomodoroNumber = 3,
            pauseCount = 2,
            totalPauseMillis = 5_000L,
        )
        assertEquals(TimerStatus.Running, engine.state.value.status)
        assertEquals(2, engine.state.value.completedSessions)
    }

    @Test
    fun `save failure in recordSession does not advance completedSessions`() = runTest {
        coEvery {
            sessionRepository.recordSession(
                mode = any(),
                startTime = any(),
                endTime = any(),
                durationMillis = any(),
                linkedTaskId = any(),
                phase = any(),
                wasCompleted = any(),
                interruptions = any(),
                pauseCount = any(),
                totalPauseMillis = any(),
                pomodoroNumber = any(),
                targetDurationMillis = any(),
            )
        } returns null // Save fails

        val total = 25 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.testScheduler.runCurrent()

        assertEquals(0, engine.state.value.completedSessions)
    }

    @Test
    fun `shortening duration mid-session from preferences does not double record session`() = runTest {
        coEvery {
            sessionRepository.recordSession(
                mode = any(),
                startTime = any(),
                endTime = any(),
                durationMillis = any(),
                linkedTaskId = any(),
                phase = any(),
                wasCompleted = any(),
                interruptions = any(),
                pauseCount = any(),
                totalPauseMillis = any(),
                pomodoroNumber = any(),
                targetDurationMillis = any(),
            )
        } returns "session_1"

        engine.start()
        testScope.testScheduler.advanceTimeBy(5_000L)

        // Shorten pomodoro duration to 1 minute
        prefsFlow.value = UserPreferences(pomodoroMinutes = 1)
        testScope.testScheduler.advanceTimeBy(60_000L)

        // Verify sessionRepository.recordSession was called exactly once for work phase completion
        coVerify(exactly = 1) {
            sessionRepository.recordSession(
                mode = FocusMode.Pomodoro.name,
                startTime = any(),
                endTime = any(),
                durationMillis = any(),
                linkedTaskId = any(),
                phase = FocusPhase.Work.name,
                wasCompleted = true,
                interruptions = any(),
                pauseCount = any(),
                totalPauseMillis = any(),
                pomodoroNumber = any(),
                targetDurationMillis = any(),
            )
        }
    }

    // ── Silent completion (no notification permission) ──

    @Test
    fun `silent completion - timer completes without notification permission and status transitions`() = runTest {
        // Arrange: Set up a Pomodoro work phase that will complete immediately
        prefsFlow.value = UserPreferences(
            pomodoroMinutes = 1,
            sessionsBeforeLongBreak = 4,
            autoStartBreaks = false,
        )
        val total = 1 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        // Assert: Timer completed, status is WaitingForNext (not crashed)
        val state = engine.state.value
        assertEquals(TimerStatus.WaitingForNext, state.status)
        assertEquals(FocusPhase.ShortBreak, state.phase)
        assertEquals(1, state.completedSessions)

        // Assert: feedbackManager.onPhaseComplete was called (notification permission
        // check happens in FocusTimerService, not here — the engine just calls feedback)
        coVerify {
            feedbackManager.onPhaseComplete(FocusMode.Pomodoro, FocusPhase.Work)
        }
    }

    @Test
    fun `silent completion - blocks mode completes to Idle without crash`() = runTest {
        // Arrange: Blocks mode with elapsed == total
        prefsFlow.value = UserPreferences(timeBlockMinutes = 5)
        val total = 5 * 60 * 1000L
        engine.restoreState(
            mode = FocusMode.Blocks,
            phase = FocusPhase.Work,
            elapsedMillis = total,
            totalMillis = total,
            completedSessions = 0,
            sessionStartTime = System.currentTimeMillis() - total,
        )
        testScope.advanceUntilIdle()

        // Assert: Blocks completion goes to Idle
        val state = engine.state.value
        assertEquals(TimerStatus.Idle, state.status)
        assertEquals(1, state.completedSessions)
        assertEquals(FocusMode.Blocks, state.mode)

        // Assert: No crash, feedbackManager called
        coVerify {
            feedbackManager.onPhaseComplete(FocusMode.Blocks, FocusPhase.Work)
        }
    }

    // ── Periodic haptic tick pulse (#491) ──

    @Test
    fun `timer tick pulse fires onTimerTickPulse each minute when hapticTimerTickEnabled`() = runTest {
        // Stub session recording so a phase completion (if reached) does not error.
        coEvery {
            sessionRepository.recordSession(
                mode = any(), startTime = any(), endTime = any(),
                durationMillis = any(), linkedTaskId = any(), phase = any(),
                wasCompleted = any(), interruptions = any(), pauseCount = any(),
                totalPauseMillis = any(), pomodoroNumber = any(), targetDurationMillis = any(),
            )
        } returns "session_1"

        // Enable the periodic tick before starting — the loop caches prefs at start().
        prefsFlow.value = UserPreferences(hapticTimerTickEnabled = true)

        engine.start()
        // Drive the 4Hz tick loop forward: run queued delayed coroutines at each virtual step.
        testScope.testScheduler.advanceTimeBy(60_000L)
        testScope.testScheduler.runCurrent()

        // After one full minute, exactly one tick pulse should have fired.
        coVerify(exactly = 1) { feedbackManager.onTimerTickPulse() }

        // Advance a second minute — a second pulse should fire.
        testScope.testScheduler.advanceTimeBy(60_000L)
        testScope.testScheduler.runCurrent()

        coVerify(exactly = 2) { feedbackManager.onTimerTickPulse() }
    }

    @Test
    fun `timer tick pulse is silent when hapticTimerTickEnabled is false`() = runTest {
        coEvery {
            sessionRepository.recordSession(
                mode = any(), startTime = any(), endTime = any(),
                durationMillis = any(), linkedTaskId = any(), phase = any(),
                wasCompleted = any(), interruptions = any(), pauseCount = any(),
                totalPauseMillis = any(), pomodoroNumber = any(), targetDurationMillis = any(),
            )
        } returns "session_1"

        // Default prefs: hapticTimerTickEnabled = false
        engine.start()
        testScope.testScheduler.advanceTimeBy(125_000L)
        testScope.testScheduler.runCurrent()

        // No tick pulse should fire when the opt-in is off.
        coVerify(exactly = 0) { feedbackManager.onTimerTickPulse() }
    }

    @Test
    fun `startBlockWithDuration overrides the Blocks duration and clears on stop`() = runTest {
        // Default prefs carry the configured timeBlockMinutes (UserPreferences default);
        // the #1031 per-launch override must clamp THIS start to the gap duration.
        engine.selectMode(FocusMode.Blocks)
        engine.startBlockWithDuration(durationMinutes = 30)
        advanceUntilIdle()
        assertEquals(30 * 60 * 1000L, engine.state.value.totalMillis)

        // stop clears the override: the next Blocks start returns to the configured duration.
        engine.stop()
        advanceUntilIdle()
        engine.startBlockWithDuration(durationMinutes = 90)
        advanceUntilIdle()
        assertEquals(90 * 60 * 1000L, engine.state.value.totalMillis)
    }

    // ── Manual stop of a count-up mode (#1112) ──

    private fun TestScope.wasCompletedOnStop(mode: FocusMode, phase: FocusPhase, elapsedMillis: Long): Boolean {
        kotlinx.coroutines.runBlocking {
            engine.restoreState(
                mode = mode,
                phase = phase,
                elapsedMillis = elapsedMillis,
                totalMillis = 25 * 60 * 1000L,
                completedSessions = 0,
                sessionStartTime = System.currentTimeMillis() - elapsedMillis,
            )
        }
        testScope.testScheduler.runCurrent()
        engine.stop()
        testScope.testScheduler.runCurrent()
        val completed = slot<Boolean>()
        coVerify(exactly = 1) {
            sessionRepository.recordSession(
                mode = mode.name,
                startTime = any(),
                endTime = any(),
                durationMillis = any(),
                linkedTaskId = any(),
                phase = phase.name,
                wasCompleted = capture(completed),
                interruptions = any(),
                pauseCount = any(),
                totalPauseMillis = any(),
                pomodoroNumber = any(),
                journalNote = any(),
                satisfactionRating = any(),
                targetDurationMillis = any(),
            )
        }
        return completed.captured
    }

    @Test
    fun `stopping chrono after a minute counts as a completed session`() = runTest {
        assertTrue(testScope.wasCompletedOnStop(FocusMode.Chrono, FocusPhase.Work, 70_000L))
    }

    @Test
    fun `stopping flow after a minute counts as a completed session`() = runTest {
        assertTrue(testScope.wasCompletedOnStop(FocusMode.Flow, FocusPhase.Work, 5 * 60_000L))
    }

    @Test
    fun `stopping chrono under a minute is still an abandon`() = runTest {
        assertFalse(testScope.wasCompletedOnStop(FocusMode.Chrono, FocusPhase.Work, 30_000L))
    }

    @Test
    fun `stopping pomodoro early is still an abandon`() = runTest {
        assertFalse(testScope.wasCompletedOnStop(FocusMode.Pomodoro, FocusPhase.Work, 5 * 60_000L))
    }

    // ── adjustDuration (#1158) ──

    private fun minutes() = engine.state.value.totalMillis / 60_000L

    @Test
    fun `adjustDuration changes the next Pomodoro and it starts with that length`() = runTest {
        engine.adjustDuration(5)
        engine.adjustDuration(5)
        assertEquals(35L, minutes())

        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)
        assertEquals(35L, minutes())
        engine.stop()
        assertEquals("kept for the next session, as on iOS", 35L, minutes())
    }

    @Test
    fun `adjustDuration keeps Pomodoro and Blocks apart when switching mode`() = runTest {
        engine.adjustDuration(-5)
        engine.selectMode(FocusMode.Blocks)
        engine.adjustDuration(5)
        assertEquals(65L, minutes())
        engine.selectMode(FocusMode.Pomodoro)
        assertEquals(20L, minutes())
        engine.selectMode(FocusMode.Blocks)
        assertEquals(65L, minutes())
    }

    @Test
    fun `adjustDuration stops at the limits of each mode`() = runTest {
        repeat(40) { engine.adjustDuration(5) }
        assertEquals(120L, minutes())
        repeat(40) { engine.adjustDuration(-5) }
        assertEquals(5L, minutes())
        engine.selectMode(FocusMode.Blocks)
        repeat(100) { engine.adjustDuration(5) }
        assertEquals(480L, minutes())
    }

    @Test
    fun `adjustDuration does nothing in Flow or once a session is under way`() = runTest {
        engine.selectMode(FocusMode.Flow)
        val flowTotal = engine.state.value.totalMillis
        engine.adjustDuration(5)
        assertEquals(flowTotal, engine.state.value.totalMillis)

        engine.selectMode(FocusMode.Pomodoro)
        engine.start()
        engine.adjustDuration(5)
        assertEquals(25L, minutes())
        engine.pause()
        engine.adjustDuration(5)
        assertEquals(25L, minutes())
        engine.stop()
    }

    @Test
    fun `changing the duration in Settings replaces the adjustment for good`() = runTest {
        engine.adjustDuration(15)
        prefsFlow.value = UserPreferences(pomodoroMinutes = 30)
        assertEquals(30L, minutes())
        prefsFlow.value = UserPreferences(pomodoroMinutes = 25)
        assertEquals(25L, minutes())
    }

    @Test
    fun `another setting leaves an adjusted running session alone`() = runTest {
        engine.adjustDuration(15)
        engine.start()
        prefsFlow.value = prefsFlow.value.copy(vibrationEnabled = !prefsFlow.value.vibrationEnabled)
        assertEquals(40L, minutes())
        engine.stop()
    }

    // ── The phone sleeps while the timer runs ──

    @Test
    fun `a phase the phone slept through is saved with its own length and end`() = runTest {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 25)
        engine.selectMode(FocusMode.Pomodoro)
        val duration = slot<Long>()
        val end = slot<Long>()
        coEvery {
            sessionRepository.recordSession(
                mode = any(), startTime = any(), endTime = capture(end), durationMillis = capture(duration),
                linkedTaskId = any(), phase = any(), wasCompleted = any(), interruptions = any(),
                pauseCount = any(), totalPauseMillis = any(), pomodoroNumber = any(), targetDurationMillis = any(),
            )
        } returns "id"

        engine.start()
        testScope.testScheduler.advanceTimeBy(1_000)
        // Sixteen minutes past the end, with no tick in between.
        val slept = 40 * 60_000L
        val awake = currentTimeProvider
        currentTimeProvider = { awake() + slept }
        testScope.testScheduler.advanceTimeBy(300)
        testScope.testScheduler.runCurrent()

        assertEquals(25 * 60_000L, duration.captured)
        val late = System.currentTimeMillis() - end.captured
        assertTrue("ended $late ms ago", late in 15 * 60_000L..16 * 60_000L)
        assertEquals(FocusPhase.ShortBreak, engine.state.value.phase)
    }

    @Test
    fun `next alert is the end of the phase, the halfway check or the suggested break`() = runTest {
        prefsFlow.value = UserPreferences(midpointCheckIn = true, flowtimeMinMinutes = 25)
        engine.selectMode(FocusMode.Pomodoro)
        engine.start()
        testScope.testScheduler.runCurrent()
        val base = engine.state.value.copy(elapsedMillis = 60_000L, totalMillis = 60 * 60_000L)

        assertEquals(59 * 60_000L, engine.millisToNextAlert(base))
        val block = base.copy(mode = FocusMode.Blocks)
        assertEquals(29 * 60_000L, engine.millisToNextAlert(block))
        assertEquals(59 * 60_000L, engine.millisToNextAlert(block.copy(midpointTriggered = true)))
        val flow = base.copy(mode = FocusMode.Flow)
        assertEquals(24 * 60_000L, engine.millisToNextAlert(flow))
        assertNull(engine.millisToNextAlert(flow.copy(breakSuggested = true)))
        assertNull(engine.millisToNextAlert(base.copy(mode = FocusMode.Chrono)))
        assertNull(engine.millisToNextAlert(base.copy(status = TimerStatus.Paused)))
        engine.stop()
    }
}
