package dev.creapolis.pepinillo.service

import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Phone Quick Settings tile for the focus timer (#1072 S2): reflects the
 * stopped / running / paused state and offers start, pause and stop controls
 * (resume-on-waiting included), using the same FeatureGate mode gating as the
 * app — every action is an intent to [FocusTimerService], never a direct
 * engine call.
 */
@AndroidEntryPoint
class FocusTileService : TileService() {

    @Inject lateinit var focusEngine: FocusEngine

    // The system reuses this instance across listen windows, so the collector is
    // a replaceable job; only onDestroy tears the scope down for good.
    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var tileJob: Job? = null

    // Once this process's engine has emitted a non-idle status, recovery must
    // never override engine truth — otherwise a tile-initiated stop would repaint
    // the tile as paused from the not-yet-cleared recovery snapshot (#1072 S2).
    private var engineSeenActive = false

    override fun onStartListening() {
        super.onStartListening()
        pushTileState()
        tileJob?.cancel()
        tileJob = tileScope.launch {
            focusEngine.state.collect { state ->
                engineSeenActive = engineSeenActive || state.status != TimerStatus.Idle
                pushTileState()
            }
        }
    }

    override fun onStopListening() {
        tileJob?.cancel()
        tileJob = null
        super.onStopListening()
    }

    override fun onTileAdded() {
        super.onTileAdded()
        pushTileState()
    }

    override fun onClick() {
        super.onClick()
        val engineState = focusEngine.state.value
        val source = FocusTileLogic.resolveSource(
            engineState = engineState,
            recovery = FocusTimerService.readRecoveryState(applicationContext),
            engineSeenActive = engineSeenActive,
        )
        val ui = FocusTileLogic.resolve(source.status, source.phase, engineState.mode.name)
        val intent = Intent(applicationContext, FocusTimerService::class.java).apply {
            action = ui.serviceAction
            ui.modeName?.let { putExtra(FocusTimerService.EXTRA_MODE, it) }
        }
        // Tile clicks grant a temporary foreground allowlist, and every other
        // external control starts the FGS this way (widget P2c pattern).
        ContextCompat.startForegroundService(applicationContext, intent)
    }

    private fun pushTileState() {
        val currentTile = qsTile ?: return
        val engineState = focusEngine.state.value
        val source = FocusTileLogic.resolveSource(
            engineState = engineState,
            recovery = FocusTimerService.readRecoveryState(applicationContext),
            engineSeenActive = engineSeenActive,
        )
        val ui = FocusTileLogic.resolve(source.status, source.phase, engineState.mode.name)
        currentTile.state = ui.state
        currentTile.label = getString(ui.labelRes)
        currentTile.icon = Icon.createWithResource(applicationContext, ui.iconRes)
        currentTile.updateTile()
    }

    override fun onDestroy() {
        tileJob?.cancel()
        tileScope.cancel()
        super.onDestroy()
    }
}
