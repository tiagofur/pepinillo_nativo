package dev.creapolis.pepinillo.appfunctions

import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionDeclaration
import dev.creapolis.pepinillo.core.billing.FeatureGate
import androidx.appfunctions.AppFunctionInvalidArgumentException
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.AppFunctionSerializable
import androidx.appfunctions.AppFunctionServiceEntryPoint
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Gemini-facing AppFunctions for Pepinillo (issue #912).
 *
 * AppFunctions are the Android 16+ equivalent of App Intents: the platform
 * indexes the generated schema and authorized agents (Gemini, assistants)
 * invoke these functions with natural-language-derived parameters.
 * Requires [Connected Apps Platform](https://connected.google.com) enrollment
 * for agent invocation; local verification works via
 * `adb shell cmd app_function`.
 */
@RequiresApi(36)
@AndroidEntryPoint
@AppFunctionServiceEntryPoint(
    serviceName = "TaskAppFunctionService",
    appFunctionXmlFileName = "task_app_function_service",
)
abstract class BaseTaskAppFunctionService : AppFunctionService() {

    @Inject
    internal lateinit var createTaskFunction: CreateTaskFunction

    @Inject
    internal lateinit var focusControlFunction: FocusControlFunction

    /**
     * Creates a new task in the user's Pepinillo deep-work plan.
     *
     * Use when the user wants to capture a to-do, e.g. "create a task in
     * Pepinillo to buy oat milk" or "add to Pepinillo that I have to call the
     * dentist". The task is appended to the end of the plan; no due date or
     * scheduling is set.
     *
     * @param title The task title derived from the user's request, e.g.
     *   "Buy oat milk". Required and non-blank; longer than 200 characters is
     *   truncated to match the in-app limit.
     * @param notes Optional extra details, e.g. "the barista oat one". Blank
     *   input collapses to no notes.
     * @return The created task with its id (for later updates) and stored
     *   title.
     * @throws AppFunctionInvalidArgumentException when the title is blank, or
     *   when the free plan is already at [FeatureGate.FREE_TASK_LIMIT] active tasks and the user is not a
     *   Pepinillo+ subscriber — the message tells the agent to suggest
     *   upgrading in the app.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun createTask(title: String, notes: String?): CreatedTask =
        withContext(Dispatchers.IO) {
            when (val result = createTaskFunction.invoke(title, notes)) {
                is CreateTaskFunction.Result.Created ->
                    CreatedTask(result.taskId, result.title, result.notes)
                is CreateTaskFunction.Result.Rejected -> when (result.reason) {
                    CreateTaskFunction.RejectionReason.BLANK_TITLE ->
                        throw AppFunctionInvalidArgumentException("A task needs a non-blank title.")
                    CreateTaskFunction.RejectionReason.FREE_TIER_LIMIT ->
                        throw AppFunctionInvalidArgumentException(
                            "The free plan allows up to ${FeatureGate.FREE_TASK_LIMIT} active tasks. " +
                                "Suggest upgrading to Pepinillo+ in the app for unlimited tasks."
                        )
                    CreateTaskFunction.RejectionReason.STORAGE_ERROR ->
                        // Uncaught exceptions surface as AppFunctionAppUnknownException.
                        throw IllegalStateException("Pepinillo could not save the task locally.")
                }
            }
        }

    /**
     * Starts (or resumes) the user's focus session in Pepinillo.
     *
     * Use when the user asks to start focus, begin a pomodoro, or resume a
     * paused timer — e.g. "start a focus session in Pepinillo". Starting while
     * already running is a harmless no-op; starting while paused or between
     * phases resumes where the user left off. The session runs in the mode the
     * user last selected — Pomodoro, Flow, Blocks or Chrono (the Stopwatch
     * mode). The free plan runs Pomodoro and Chrono; if the selected mode
     * needs Pepinillo+ (Flow or Blocks), the session starts as Pomodoro
     * instead.
     *
     * @return The resulting control state, with [FocusSessionState.action]
     *   telling the agent what happened ("started" or "already_running").
     *   Mode and phase are the snapshot observed when the request landed —
     *   the timer transitions asynchronously, and the effective mode may have
     *   fallen back to Pomodoro on the free plan.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun startFocus(): FocusSessionState = withContext(Dispatchers.IO) {
        when (val result = focusControlFunction.start()) {
            is FocusControlFunction.Result.Applied -> result.toSessionState()
            is FocusControlFunction.Result.Rejected ->
                throw AppFunctionInvalidArgumentException(rejectionMessage(result.reason))
        }
    }

    /**
     * Pauses the user's running focus session in Pepinillo.
     *
     * Use when the user asks to pause the timer or take a break early — e.g.
     * "pause my pomodoro". Pausing an already-paused timer is a harmless
     * no-op. There is nothing to pause between phases (the timer is waiting
     * for the user to start the next one); in that case use startFocus.
     *
     * @return The resulting control state, with [FocusSessionState.action]
     *   telling the agent what happened ("paused" or "already_paused").
     * @throws AppFunctionInvalidArgumentException when no session is running
     *   (Idle) or the timer is between phases.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun pauseFocus(): FocusSessionState = withContext(Dispatchers.IO) {
        when (val result = focusControlFunction.pause()) {
            is FocusControlFunction.Result.Applied -> result.toSessionState()
            is FocusControlFunction.Result.Rejected ->
                throw AppFunctionInvalidArgumentException(rejectionMessage(result.reason))
        }
    }

    /**
     * Skips the user's current break in Pepinillo and starts the next work
     * phase.
     *
     * Use when the user says a break is long enough — e.g. "skip my break".
     * Pepinillo only skips breaks (short or long), matching the in-app
     * behavior; work phases cannot be skipped.
     *
     * @return The resulting control state, with [FocusSessionState.action]
     *   "skipped".
     * @throws AppFunctionInvalidArgumentException when no session is active,
     *   the timer is paused (resume first), or the current phase is a work
     *   phase that cannot be skipped.
     */
    @AppFunctionDeclaration(isDescribedByKDoc = true)
    suspend fun skipPhase(): FocusSessionState = withContext(Dispatchers.IO) {
        when (val result = focusControlFunction.skip()) {
            is FocusControlFunction.Result.Applied -> result.toSessionState()
            is FocusControlFunction.Result.Rejected ->
                throw AppFunctionInvalidArgumentException(rejectionMessage(result.reason))
        }
    }

    private fun FocusControlFunction.Result.Applied.toSessionState() = FocusSessionState(
        mode = state.mode.name,
        action = action,
        phase = state.phase.name,
        completedSessions = state.completedSessions,
    )

    private fun rejectionMessage(reason: FocusControlFunction.RejectionReason): String =
        when (reason) {
            FocusControlFunction.RejectionReason.NO_ACTIVE_SESSION ->
                "No focus session is running. Use startFocus to begin one."
            FocusControlFunction.RejectionReason.NOTHING_TO_PAUSE ->
                "The timer is between phases and not ticking. Use startFocus to begin the next phase."
            FocusControlFunction.RejectionReason.ONLY_BREAKS_SKIPPABLE ->
                "Only breaks can be skipped. To leave the work phase early, pauseFocus or stop in the app."
            FocusControlFunction.RejectionReason.RESUME_BEFORE_SKIP ->
                "The session is paused. Use startFocus to resume before skipping the break."
            FocusControlFunction.RejectionReason.FGS_START_UNAVAILABLE ->
                "Pepinillo could not start its background timer right now. " +
                    "Ask the user to open Pepinillo and start the session there."
        }
}

/** The task created on the user's behalf, exposed to the calling agent. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class CreatedTask(
    /** The id of the created task; use it for later updates or completion. */
    val taskId: String,
    /** The stored title of the task (trimmed, possibly truncated). */
    val title: String,
    /** The stored notes, or null when the user gave no details. */
    val notes: String?,
)

/** The focus timer's control state, exposed to the calling agent. */
@AppFunctionSerializable(isDescribedByKDoc = true)
data class FocusSessionState(
    /**
     * Timer mode observed at request time: Pomodoro, Flow, Blocks or Chrono
     * (Chrono is the Stopwatch mode). On the free plan the effective session
     * may fall back to Pomodoro when the selected mode requires Pepinillo+.
     */
    val mode: String,
    /**
     * Outcome of the request: started, paused, skipped, already_running or
     * already_paused. Authoritative; the mode and phase fields are the
     * snapshot observed when the request landed (the timer transitions
     * asynchronously).
     */
    val action: String,
    /** Current phase at request time: Work, ShortBreak or LongBreak. */
    val phase: String,
    /** Completed pomodoro sessions in the current cycle. */
    val completedSessions: Int,
)
