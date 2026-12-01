package dev.creapolis.pepinillo.appfunctions

import android.content.Context
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.FocusTimerState
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.service.FocusTimerService
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RED→GREEN tests for the Gemini-facing focus control AppFunction (issue #1072 S3).
 *
 * Mirrors the house rule proven by the Quick Settings tile: every control is an
 * intent to [FocusTimerService] — never a direct engine mutation — so the
 * foreground service keeps the timer alive, applies the app's own mode gating,
 * and restores the engine before acting (#808). `skipPhase` engine semantics are
 * iOS-parity: only break phases can be skipped. The dispatch seam captures
 * (serviceAction, modeExtra) pairs so tests stay JVM-pure — android.content.Intent
 * is never constructed here (the production bridge that builds it is covered by
 * the live service-intent run recorded in the slice's verification evidence).
 */
class FocusControlFunctionTest {

    private val stateFlow = MutableStateFlow(FocusTimerState())
    private val engine: FocusEngine = mockk(relaxed = true)
    private val dispatched = mutableListOf<Pair<String, String?>>()

    private fun buildFunction(): FocusControlFunction {
        val context = mockk<Context>(relaxed = true)
        return FocusControlFunction(context, engine) { action, mode ->
            dispatched.add(action to mode)
        }
    }

    private fun givenEngine(
        status: TimerStatus,
        phase: FocusPhase = FocusPhase.Work,
        mode: FocusMode = FocusMode.Pomodoro,
    ) {
        every { engine.state } returns stateFlow
        stateFlow.value = FocusTimerState(mode = mode, phase = phase, status = status)
    }

    private fun singleDispatch(): Pair<String, String?> {
        assertEquals("one control = exactly one service dispatch", 1, dispatched.size)
        return dispatched[0]
    }

    // ── startFocus ────────────────────────────────────────────────────────

    @Test
    fun `start from idle starts the selected mode through the foreground service`() {
        givenEngine(TimerStatus.Idle, mode = FocusMode.Flow)

        val result = buildFunction().start()

        assertEquals(FocusTimerService.ACTION_START_MODE to FocusMode.Flow.name, singleDispatch())
        assertTrue(result is FocusControlFunction.Result.Applied)
        assertEquals("started", (result as FocusControlFunction.Result.Applied).action)
    }

    @Test
    fun `start from paused resumes through the service`() {
        givenEngine(TimerStatus.Paused)

        val result = buildFunction().start()

        assertEquals(FocusTimerService.ACTION_RESUME to null, singleDispatch())
        assertEquals("started", (result as FocusControlFunction.Result.Applied).action)
    }

    @Test
    fun `start while waiting for next begins the next phase`() {
        givenEngine(TimerStatus.WaitingForNext, phase = FocusPhase.ShortBreak)

        val result = buildFunction().start()

        assertEquals(FocusTimerService.ACTION_RESUME to null, singleDispatch())
        assertEquals("started", (result as FocusControlFunction.Result.Applied).action)
    }

    @Test
    fun `start while running is an idempotent no-op`() {
        givenEngine(TimerStatus.Running)

        val result = buildFunction().start()

        assertTrue(dispatched.isEmpty())
        assertEquals("already_running", (result as FocusControlFunction.Result.Applied).action)
    }

    // ── pauseFocus ────────────────────────────────────────────────────────

    @Test
    fun `pause while running pauses through the service`() {
        givenEngine(TimerStatus.Running)

        val result = buildFunction().pause()

        assertEquals(FocusTimerService.ACTION_PAUSE to null, singleDispatch())
        assertEquals("paused", (result as FocusControlFunction.Result.Applied).action)
    }

    @Test
    fun `pause while paused is an idempotent no-op`() {
        givenEngine(TimerStatus.Paused)

        val result = buildFunction().pause()

        assertTrue(dispatched.isEmpty())
        assertEquals("already_paused", (result as FocusControlFunction.Result.Applied).action)
    }

    @Test
    fun `pause from idle is rejected without dispatching`() {
        givenEngine(TimerStatus.Idle)

        val result = buildFunction().pause()

        assertTrue(dispatched.isEmpty())
        assertTrue(result is FocusControlFunction.Result.Rejected)
        assertEquals(
            FocusControlFunction.RejectionReason.NO_ACTIVE_SESSION,
            (result as FocusControlFunction.Result.Rejected).reason,
        )
    }

    @Test
    fun `pause between phases is rejected - there is nothing ticking`() {
        givenEngine(TimerStatus.WaitingForNext)

        val result = buildFunction().pause()

        assertTrue(dispatched.isEmpty())
        assertEquals(
            FocusControlFunction.RejectionReason.NOTHING_TO_PAUSE,
            (result as FocusControlFunction.Result.Rejected).reason,
        )
    }

    // ── skipPhase ─────────────────────────────────────────────────────────

    @Test
    fun `skip during a running short break advances through the service`() {
        givenEngine(TimerStatus.Running, phase = FocusPhase.ShortBreak)

        val result = buildFunction().skip()

        assertEquals(FocusTimerService.ACTION_SKIP to null, singleDispatch())
        assertEquals("skipped", (result as FocusControlFunction.Result.Applied).action)
    }

    @Test
    fun `skip while waiting after a long break advances`() {
        givenEngine(TimerStatus.WaitingForNext, phase = FocusPhase.LongBreak)

        val result = buildFunction().skip()

        assertEquals(FocusTimerService.ACTION_SKIP to null, singleDispatch())
        assertEquals("skipped", (result as FocusControlFunction.Result.Applied).action)
    }

    @Test
    fun `skip during work is rejected - iOS parity only skips breaks`() {
        givenEngine(TimerStatus.Running, phase = FocusPhase.Work)

        val result = buildFunction().skip()

        assertTrue(dispatched.isEmpty())
        assertEquals(
            FocusControlFunction.RejectionReason.ONLY_BREAKS_SKIPPABLE,
            (result as FocusControlFunction.Result.Rejected).reason,
        )
    }

    @Test
    fun `skip from idle is rejected without dispatching`() {
        givenEngine(TimerStatus.Idle)

        val result = buildFunction().skip()

        assertTrue(dispatched.isEmpty())
        assertEquals(
            FocusControlFunction.RejectionReason.NO_ACTIVE_SESSION,
            (result as FocusControlFunction.Result.Rejected).reason,
        )
    }

    @Test
    fun `skip while paused during a break asks the agent to resume first`() {
        givenEngine(TimerStatus.Paused, phase = FocusPhase.ShortBreak)

        val result = buildFunction().skip()

        assertTrue(dispatched.isEmpty())
        assertEquals(
            FocusControlFunction.RejectionReason.RESUME_BEFORE_SKIP,
            (result as FocusControlFunction.Result.Rejected).reason,
        )
    }

    @Test
    fun `skip while paused during work rejects once - work can never be skipped`() {
        givenEngine(TimerStatus.Paused, phase = FocusPhase.Work)

        val result = buildFunction().skip()

        assertTrue(dispatched.isEmpty())
        assertEquals(
            FocusControlFunction.RejectionReason.ONLY_BREAKS_SKIPPABLE,
            (result as FocusControlFunction.Result.Rejected).reason,
        )
    }

    @Test
    fun `denied foreground-service start surfaces as an agent-actionable rejection`() {
        givenEngine(TimerStatus.Idle, mode = FocusMode.Pomodoro)
        val context = mockk<Context>(relaxed = true)
        val function = FocusControlFunction(context, engine) { _, _ ->
            throw IllegalStateException("ForegroundServiceStartNotAllowedException")
        }

        val result = function.start()

        assertTrue(result is FocusControlFunction.Result.Rejected)
        assertEquals(
            FocusControlFunction.RejectionReason.FGS_START_UNAVAILABLE,
            (result as FocusControlFunction.Result.Rejected).reason,
        )
    }

    // ── response model ────────────────────────────────────────────────────

    @Test
    fun `applied result carries the engine snapshot observed at request time`() {
        givenEngine(TimerStatus.Running, phase = FocusPhase.ShortBreak, mode = FocusMode.Blocks)
        stateFlow.value = FocusTimerState(
            mode = FocusMode.Blocks,
            phase = FocusPhase.ShortBreak,
            status = TimerStatus.Running,
            completedSessions = 2,
        )

        val result = buildFunction().pause()

        val applied = result as FocusControlFunction.Result.Applied
        assertEquals(FocusMode.Blocks.name, applied.state.mode.name)
        assertEquals(2, applied.state.completedSessions)
        assertNull(applied.state.linkedTaskId)
    }
}
