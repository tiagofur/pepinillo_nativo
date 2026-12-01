package dev.creapolis.pepinillo.appfunctions

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.service.FocusTimerService
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Gemini-facing focus timer control (issue #1072 S3): start, pause and skip.
 *
 * Mirrors the house rule proven by the Quick Settings tile (rebaná b): every
 * control is an intent to [FocusTimerService] — never a direct engine mutation —
 * so the foreground service keeps the timer alive in background, applies the
 * app's own mode gating (free tier falls back to Pomodoro on start), and
 * restores the engine before acting on a resurrected process (#808).
 *
 * `skipPhase` follows the engine's iOS-parity semantics: only break phases can
 * be skipped; a running work phase must be paused or stopped instead.
 */
@Singleton
class FocusControlFunction @Inject constructor(
    @ApplicationContext private val context: Context,
    private val focusEngine: FocusEngine,
) {

    internal constructor(
        context: Context,
        focusEngine: FocusEngine,
        dispatchControl: (serviceAction: String, modeExtra: String?) -> Unit,
    ) : this(context, focusEngine) {
        this.dispatchControl = dispatchControl
    }

    // The decision logic stays JVM-pure: tests capture (serviceAction, mode)
    // pairs, and this production bridge turns them into the service intent.
    private var dispatchControl: (serviceAction: String, modeExtra: String?) -> Unit =
        { serviceAction, modeExtra ->
            ContextCompat.startForegroundService(
                context,
                Intent(context, FocusTimerService::class.java).apply {
                    this.action = serviceAction
                    modeExtra?.let { putExtra(FocusTimerService.EXTRA_MODE, it) }
                },
            )
        }

    sealed interface Result {
        /**
         * The control was accepted: [action] names the outcome (started, paused,
         * skipped, already_running, already_paused) and [state] is the engine
         * snapshot observed when the request landed — the service applies the
         * intent asynchronously, so agents should read [action] as authoritative.
         */
        data class Applied(
            val action: String,
            val state: dev.creapolis.pepinillo.domain.timer.FocusTimerState,
        ) : Result

        data class Rejected(val reason: RejectionReason) : Result
    }

    enum class RejectionReason {
        NO_ACTIVE_SESSION,
        NOTHING_TO_PAUSE,
        ONLY_BREAKS_SKIPPABLE,
        RESUME_BEFORE_SKIP,
        FGS_START_UNAVAILABLE,
    }

    fun start(): Result = applyDecision(decideStart(currentState()))
    fun pause(): Result = applyDecision(decidePause(currentState()))
    fun skip(): Result = applyDecision(decideSkip(currentState()))

    private fun currentState() = focusEngine.state.value

    private data class Decision(
        val serviceAction: String?,
        val modeExtra: String? = null,
        val action: String = "",
        val rejection: RejectionReason? = null,
    )

    private fun decideStart(state: dev.creapolis.pepinillo.domain.timer.FocusTimerState): Decision =
        when (state.status) {
            TimerStatus.Idle -> Decision(
                serviceAction = FocusTimerService.ACTION_START_MODE,
                modeExtra = state.mode.name,
                action = "started",
            )
            TimerStatus.Paused, TimerStatus.WaitingForNext ->
                Decision(FocusTimerService.ACTION_RESUME, action = "started")
            TimerStatus.Running -> Decision(serviceAction = null, action = "already_running")
        }

    private fun decidePause(state: dev.creapolis.pepinillo.domain.timer.FocusTimerState): Decision =
        when (state.status) {
            TimerStatus.Running -> Decision(FocusTimerService.ACTION_PAUSE, action = "paused")
            TimerStatus.Paused -> Decision(serviceAction = null, action = "already_paused")
            TimerStatus.WaitingForNext ->
                Decision(serviceAction = null, rejection = RejectionReason.NOTHING_TO_PAUSE)
            TimerStatus.Idle ->
                Decision(serviceAction = null, rejection = RejectionReason.NO_ACTIVE_SESSION)
        }

    private fun decideSkip(state: dev.creapolis.pepinillo.domain.timer.FocusTimerState): Decision =
        when {
            state.status == TimerStatus.Idle ->
                Decision(serviceAction = null, rejection = RejectionReason.NO_ACTIVE_SESSION)
            // Work phases can NEVER be skipped (engine no-op, iOS parity) — check
            // before Paused so a paused work phase rejects once and accurately
            // instead of sending the agent through a doomed resume-then-reject.
            state.phase == FocusPhase.Work ->
                Decision(serviceAction = null, rejection = RejectionReason.ONLY_BREAKS_SKIPPABLE)
            state.status == TimerStatus.Paused ->
                Decision(serviceAction = null, rejection = RejectionReason.RESUME_BEFORE_SKIP)
            else -> Decision(FocusTimerService.ACTION_SKIP, action = "skipped")
        }

    private fun applyDecision(decision: Decision): Result {
        decision.rejection?.let { return Result.Rejected(it) }
        return try {
            decision.serviceAction?.let { dispatchControl(it, decision.modeExtra) }
            Result.Applied(decision.action, currentState())
        } catch (e: Exception) {
            // A background FGS start can be denied (ForegroundServiceStartNotAllowedException)
            // when the platform has not allow-listed this invocation path — surface an
            // agent-actionable rejection instead of an AppFunctionAppUnknownException.
            Result.Rejected(RejectionReason.FGS_START_UNAVAILABLE)
        }
    }
}
