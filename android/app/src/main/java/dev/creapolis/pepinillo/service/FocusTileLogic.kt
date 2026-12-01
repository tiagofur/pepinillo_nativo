package dev.creapolis.pepinillo.service

import android.service.quicksettings.Tile
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.FocusTimerState
import dev.creapolis.pepinillo.domain.timer.TimerStatus

/**
 * Pure state → QS-tile mapping for the phone Quick Settings tile (#1072 S2).
 *
 * Actions are routed exclusively through [FocusTimerService] intents — the same
 * path every other external control (widget, PiP, notification) uses — so the
 * tile inherits the app's FeatureGate mode gating and the #808 recovery rule
 * (restore the engine before applying pause/resume/stop on a resurrected
 * process). The tile never touches [dev.creapolis.pepinillo.domain.timer.FocusEngine]
 * mutating APIs directly.
 *
 * The tap action follows S2's states↔actions parallel: parado→iniciar,
 * en marcha→pausar, pausado→parar. Resuming a paused session stays one swipe
 * away in the persistent FGS notification's Resume action.
 */
object FocusTileLogic {

    /** Everything the tile renderer needs to draw and dispatch one click. */
    data class TileUi(
        val state: Int,
        val labelRes: Int,
        val iconRes: Int,
        val serviceAction: String,
        /** Non-null only when [serviceAction] is [FocusTimerService.ACTION_START_MODE]. */
        val modeName: String?,
    )

    /** Status/phase pair resolved from the freshest available source. */
    data class TileSource(val status: TimerStatus, val phase: FocusPhase)

    /**
     * The engine singleton resets to Idle on process death while the FGS recovery
     * snapshot still describes the live session — the same source of truth the
     * service's [FocusTimerService.ensureEngineRestored] uses. While the process is
     * alive, engine truth wins; on a resurrected process the recovery status/phase
     * drive both the tile look and its click.
     *
     * [engineSeenActive] marks that this process's engine has emitted a non-idle
     * status at least once. Once true, recovery must never override the engine:
     * right after a tile-initiated stop, the engine emits Idle while the stop path
     * has not cleared the recovery snapshot yet — trusting recovery there would
     * repaint the stopped tile as paused with no further emissions to correct it.
     */
    fun resolveSource(
        engineState: FocusTimerState,
        recovery: FocusTimerService.RecoveryState?,
        engineSeenActive: Boolean = false,
    ): TileSource =
        if (engineSeenActive || engineState.status != TimerStatus.Idle) {
            TileSource(engineState.status, engineState.phase)
        } else {
            recovery?.let { TileSource(it.status, it.phase) }
                ?: TileSource(TimerStatus.Idle, engineState.phase)
        }

    fun resolve(status: TimerStatus, phase: FocusPhase, modeName: String? = null): TileUi = when (status) {
        TimerStatus.Running -> TileUi(
            state = Tile.STATE_ACTIVE,
            labelRes = R.string.btn_pause,
            iconRes = R.drawable.ic_pause,
            serviceAction = FocusTimerService.ACTION_PAUSE,
            modeName = null,
        )
        TimerStatus.Paused -> TileUi(
            state = Tile.STATE_INACTIVE,
            labelRes = R.string.btn_stop,
            iconRes = R.drawable.ic_stop,
            serviceAction = FocusTimerService.ACTION_STOP,
            modeName = null,
        )
        TimerStatus.WaitingForNext -> TileUi(
            // Same control surface as the notification/PiP waiting state: RESUME
            // starts the next phase; the label names the phase being started.
            state = Tile.STATE_INACTIVE,
            labelRes = when (phase) {
                FocusPhase.ShortBreak -> R.string.btn_start_break
                FocusPhase.LongBreak -> R.string.btn_start_long_break
                else -> R.string.btn_start_focus
            },
            iconRes = R.drawable.ic_play,
            serviceAction = FocusTimerService.ACTION_RESUME,
            modeName = null,
        )
        TimerStatus.Idle -> TileUi(
            state = Tile.STATE_INACTIVE,
            labelRes = R.string.btn_start_focus,
            iconRes = R.drawable.ic_play,
            serviceAction = FocusTimerService.ACTION_START_MODE,
            modeName = modeName,
        )
    }
}
