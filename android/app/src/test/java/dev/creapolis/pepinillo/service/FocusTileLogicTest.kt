package dev.creapolis.pepinillo.service

import android.service.quicksettings.Tile
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.FocusTimerState
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.feature.focus.FocusMode
import org.junit.Assert.assertEquals
import org.junit.Test

class FocusTileLogicTest {

    private fun engineState(status: TimerStatus, phase: FocusPhase = FocusPhase.Work) =
        FocusTimerState(
            mode = FocusMode.Pomodoro,
            phase = phase,
            status = status,
            elapsedMillis = 0L,
            totalMillis = 25 * 60 * 1000L,
        )

    private fun recovery(status: TimerStatus, phase: FocusPhase = FocusPhase.Work) =
        FocusTimerService.RecoveryState(
            mode = FocusMode.Pomodoro,
            phase = phase,
            status = status,
            sessionStartTime = 1_000L,
            totalMillis = 25 * 60 * 1000L,
            completedSessions = 0,
        )

    @Test
    fun `idle tile is inactive and starts focus`() {
        val ui = FocusTileLogic.resolve(TimerStatus.Idle, FocusPhase.Work)

        assertEquals(Tile.STATE_INACTIVE, ui.state)
        assertEquals(R.string.btn_start_focus, ui.labelRes)
        assertEquals(R.drawable.ic_play, ui.iconRes)
        assertEquals(FocusTimerService.ACTION_START_MODE, ui.serviceAction)
    }

    @Test
    fun `running tile is active and pauses`() {
        val ui = FocusTileLogic.resolve(TimerStatus.Running, FocusPhase.Work)

        assertEquals(Tile.STATE_ACTIVE, ui.state)
        assertEquals(R.string.btn_pause, ui.labelRes)
        assertEquals(R.drawable.ic_pause, ui.iconRes)
        assertEquals(FocusTimerService.ACTION_PAUSE, ui.serviceAction)
    }

    @Test
    fun `paused tile resumes`() {
        val ui = FocusTileLogic.resolve(TimerStatus.Paused, FocusPhase.Work)

        assertEquals(Tile.STATE_INACTIVE, ui.state)
        assertEquals(R.string.btn_resume, ui.labelRes)
        assertEquals(R.drawable.ic_play, ui.iconRes)
        assertEquals(FocusTimerService.ACTION_RESUME, ui.serviceAction)
    }

    @Test
    fun `waiting tile starts the next phase without a mode extra`() {
        val shortBreak = FocusTileLogic.resolve(TimerStatus.WaitingForNext, FocusPhase.ShortBreak)
        val longBreak = FocusTileLogic.resolve(TimerStatus.WaitingForNext, FocusPhase.LongBreak)
        val work = FocusTileLogic.resolve(TimerStatus.WaitingForNext, FocusPhase.Work)

        assertEquals(R.string.btn_start_break, shortBreak.labelRes)
        assertEquals(R.string.btn_start_long_break, longBreak.labelRes)
        assertEquals(R.string.btn_start_focus, work.labelRes)
        assertEquals(FocusTimerService.ACTION_RESUME, shortBreak.serviceAction)
        assertEquals(FocusTimerService.ACTION_RESUME, longBreak.serviceAction)
        assertEquals(FocusTimerService.ACTION_RESUME, work.serviceAction)
    }

    @Test
    fun `only the start action needs the mode extra`() {
        val modes = mapOf(
            FocusTileLogic.resolve(TimerStatus.Idle, FocusPhase.Work).serviceAction to true,
            FocusTileLogic.resolve(TimerStatus.Running, FocusPhase.Work).serviceAction to false,
            FocusTileLogic.resolve(TimerStatus.Paused, FocusPhase.Work).serviceAction to false,
            FocusTileLogic.resolve(TimerStatus.WaitingForNext, FocusPhase.Work).serviceAction to false,
        )
        assertEquals(
            listOf(FocusTimerService.ACTION_START_MODE),
            modes.filterValues { it }.keys.toList(),
        )
    }

    @Test
    fun `engine truth wins over recovery while the process is alive`() {
        assertEquals(
            TimerStatus.Paused,
            FocusTileLogic.displayStatus(TimerStatus.Paused, TimerStatus.Running),
        )
        assertEquals(
            TimerStatus.Running,
            FocusTileLogic.displayStatus(TimerStatus.Running, null),
        )
    }

    @Test
    fun `fresh process falls back to the recovery snapshot so the tile shows the live session`() {
        assertEquals(
            TimerStatus.Running,
            FocusTileLogic.displayStatus(TimerStatus.Idle, TimerStatus.Running),
        )
        assertEquals(
            TimerStatus.Paused,
            FocusTileLogic.displayStatus(TimerStatus.Idle, TimerStatus.Paused),
        )
        assertEquals(
            TimerStatus.WaitingForNext,
            FocusTileLogic.displayStatus(TimerStatus.Idle, TimerStatus.WaitingForNext),
        )
        assertEquals(
            TimerStatus.Idle,
            FocusTileLogic.displayStatus(TimerStatus.Idle, null),
        )
    }

    @Test
    fun `resolveSource keeps phase aligned with the status source`() {
        // Engine alive: engine phase
        val fromEngine = FocusTileLogic.resolveSource(
            engineState = engineState(TimerStatus.Running, FocusPhase.ShortBreak),
            recovery = recovery(TimerStatus.Running, FocusPhase.LongBreak),
        )
        assertEquals(TimerStatus.Running, fromEngine.status)
        assertEquals(FocusPhase.ShortBreak, fromEngine.phase)

        // Fresh process: recovery phase so the waiting tile labels the right break
        val fromRecovery = FocusTileLogic.resolveSource(
            engineState = engineState(TimerStatus.Idle, FocusPhase.Work),
            recovery = recovery(TimerStatus.WaitingForNext, FocusPhase.LongBreak),
        )
        assertEquals(TimerStatus.WaitingForNext, fromRecovery.status)
        assertEquals(FocusPhase.LongBreak, fromRecovery.phase)

        // Nothing running: idle with engine phase
        val idle = FocusTileLogic.resolveSource(
            engineState = engineState(TimerStatus.Idle, FocusPhase.Work),
            recovery = null,
        )
        assertEquals(TimerStatus.Idle, idle.status)
        assertEquals(FocusPhase.Work, idle.phase)
    }
}
