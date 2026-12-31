package dev.creapolis.pepinillo.feature.focus

import android.content.Context
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.core.billing.SubscriptionManager
import dev.creapolis.pepinillo.core.billing.SubscriptionState
import dev.creapolis.pepinillo.core.billing.SubscriptionTier
import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.data.repository.SessionRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.util.InAppReviewManager
import dev.creapolis.pepinillo.domain.soundscape.Soundscape
import dev.creapolis.pepinillo.domain.soundscape.SoundscapeManager
import dev.creapolis.pepinillo.domain.soundscape.SoundscapeSelection
import dev.creapolis.pepinillo.platform.feedback.FeedbackManager
import dev.creapolis.pepinillo.wear.WearDataLayerHelper
import dev.creapolis.pepinillo.widget.TimerWidgetTaskSync
import dev.creapolis.pepinillo.widget.WidgetTaskStateManager
import dev.creapolis.pepinillo.service.DailyReminderScheduler
import dev.creapolis.pepinillo.service.FocusTimerService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.just
import io.mockk.runs
import io.mockk.clearMocks
import io.mockk.verify
import org.junit.After
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

import androidx.lifecycle.viewModelScope

import android.os.SystemClock
import android.os.PowerManager
import io.mockk.mockkStatic
import io.mockk.unmockkStatic

import org.junit.BeforeClass
import org.junit.AfterClass

// ---------------------------------------------------------------------------
// MainDispatcherRule -- swaps Dispatchers.Main with a test dispatcher
// ---------------------------------------------------------------------------

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    private val testDispatcher: kotlinx.coroutines.test.TestDispatcher = UnconfinedTestDispatcher(),
) : TestWatcher() {
    override fun starting(description: Description) {
        Dispatchers.setMain(testDispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}

// ===========================================================================
//  Tests
// ===========================================================================

@OptIn(ExperimentalCoroutinesApi::class)
class FocusViewModelTest {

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

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var testScope: TestScope
    private lateinit var engine: FocusEngine
    private lateinit var subscriptionStateFlow: MutableStateFlow<SubscriptionState>
    private lateinit var viewModel: FocusViewModel

    // MockK mocks
    private lateinit var context: Context
    private lateinit var sessionRepository: SessionRepository
    private lateinit var taskRepository: TaskRepository
    private lateinit var prefsRepo: UserPreferencesRepository
    private lateinit var feedbackManager: FeedbackManager
    private lateinit var subscriptionManager: SubscriptionManager
    private lateinit var featureGate: FeatureGate
    private lateinit var soundscapeManager: SoundscapeManager
    private lateinit var inAppReviewManager: InAppReviewManager
    private lateinit var soundscapeSelection: SoundscapeSelection

    private val prefsFlow = MutableStateFlow(UserPreferences())

    @Before
    fun setUp() {
        testScope = TestScope(UnconfinedTestDispatcher())
        currentTimeProvider = { testScope.testScheduler.currentTime }

        mockkObject(WearDataLayerHelper)
        every { WearDataLayerHelper.pushTimer(any(), any(), any()) } just runs

        mockkObject(WidgetTaskStateManager, TimerWidgetTaskSync)
        coEvery { TimerWidgetTaskSync.sync(any(), any(), any()) } just runs
        coEvery { WidgetTaskStateManager.updateLinkedTaskId(any(), any()) } just runs

        mockkObject(FocusTimerService)
        every { FocusTimerService.start(any()) } just runs
        every { FocusTimerService.stop(any()) } just runs

        val powerManager = mockk<PowerManager>(relaxed = true) {
            every { isIgnoringBatteryOptimizations(any()) } returns true
        }

        // Context stub -- service calls are no-ops
        context = mockk(relaxed = true) {
            every { getSystemService(Context.POWER_SERVICE) } returns powerManager
            every { packageName } returns "dev.creapolis.pepinillo"
        }

        // Preferences — relaxed so preference-update calls (soundscape selection/volume)
        // answer without per-test stubbing; the preferences flow itself is explicit.
        prefsRepo = mockk(relaxed = true) {
            every { preferences } returns prefsFlow
        }

        // Session repository: flows for combine in uiState
        sessionRepository = mockk(relaxed = true) {
            every { getTodaySessionCount() } returns flowOf(0)
            every { getAllDaysWithSessions() } returns flowOf(emptyList())
            every { calculateCurrentStreak(any()) } returns 0
        }

        // Task repository
        taskRepository = mockk(relaxed = true) {
            every { getActiveTasks() } returns flowOf(emptyList())
            coEvery { getTaskById(any()) } answers {
                val id = firstArg<String>()
                dev.creapolis.pepinillo.feature.tasks.model.Task(
                    id = id,
                    title = "Mock Task $id",
                    createdAt = 0L,
                    completedAt = null,
                    energyLevel = dev.creapolis.pepinillo.feature.tasks.model.EnergyLevel.Regular,
                    estimatedPomodoros = 0,
                    completedPomodoros = 0,
                    priority = dev.creapolis.pepinillo.feature.tasks.model.TaskPriority.None,
                )
            }
        }

        // Feedback manager
        feedbackManager = mockk(relaxed = true)

        // Soundscape manager
        soundscapeManager = mockk(relaxed = true)
        soundscapeSelection = SoundscapeSelection()

        // Subscription / FeatureGate -- default: FREE
        subscriptionStateFlow = MutableStateFlow(SubscriptionState(tier = SubscriptionTier.FREE))
        subscriptionManager = mockk {
            every { subscriptionState } returns subscriptionStateFlow
        }
        featureGate = FeatureGate(subscriptionManager)
        inAppReviewManager = mockk(relaxed = true)

        // Real FocusEngine backed by mocks
        engine = FocusEngine(
            sessionRepository = sessionRepository,
            taskRepository = taskRepository,
            prefsRepo = prefsRepo,
            feedbackManager = feedbackManager,
            scope = testScope,
        )

        // ViewModel under test
        viewModel = FocusViewModel(
            context = context,
            focusEngine = engine,
            sessionRepository = sessionRepository,
            taskRepository = taskRepository,
            prefsRepo = prefsRepo,
            featureGate = featureGate,
            soundscapeManager = soundscapeManager,
            feedbackManager = feedbackManager,
            inAppReviewManager = inAppReviewManager,
            soundscapeSelection = soundscapeSelection,
        )

    }

    private fun TestScope.collectUiState() {
        backgroundScope.launch { viewModel.uiState.collect {} }
    }

    /**
     * Advances virtual time past the 1s uiState sample window and drains pending tasks.
     *
     * advanceUntilIdle() can never be used with this ViewModel: the sampled combine keeps an
     * endless timer chain scheduled on the virtual scheduler, so "idle" is never reached and
     * the test hangs (reproduced on the base commit before the super-review changes). Bounded
     * advance + runCurrent delivers the same "process everything scheduled now" semantics
     * these tests rely on, without looping forever.
     */
    private fun TestScope.runAfterSampleWindow() {
        advanceTimeBy(1_100)
        runCurrent()
    }

    @After
    fun tearDown() {
        viewModel.viewModelScope.cancel()
        unmockkObject(WearDataLayerHelper)
        unmockkObject(WidgetTaskStateManager, TimerWidgetTaskSync)
        unmockkObject(FocusTimerService)
    }

    // -----------------------------------------------------------------------
    // selectMode -- free tier modes
    // -----------------------------------------------------------------------

    @Test
    fun `selectMode with free mode Pomodoro works`() = runTest {
        viewModel.selectMode(FocusMode.Pomodoro)
        assertEquals(FocusMode.Pomodoro, engine.state.value.mode)
    }

    @Test
    fun `selectMode with free mode Chrono works`() = runTest {
        viewModel.selectMode(FocusMode.Chrono)
        assertEquals(FocusMode.Chrono, engine.state.value.mode)
    }

    // -----------------------------------------------------------------------
    // selectMode -- pro modes without subscription -> paywall
    // -----------------------------------------------------------------------

    @Test
    fun `selectMode with pro mode Flow without subscription shows paywall`() = runTest {
        collectUiState()
        subscriptionStateFlow.value = SubscriptionState(tier = SubscriptionTier.FREE)
        viewModel.selectMode(FocusMode.Flow)
        runAfterSampleWindow()
        // Engine should NOT have changed mode (still the default Pomodoro)
        assertEquals(FocusMode.Pomodoro, engine.state.value.mode)
        assertTrue(viewModel.uiState.value.showPaywall)
    }

    @Test
    fun `selectMode with pro mode Blocks without subscription shows paywall`() = runTest {
        collectUiState()
        subscriptionStateFlow.value = SubscriptionState(tier = SubscriptionTier.FREE)
        viewModel.selectMode(FocusMode.Blocks)
        runAfterSampleWindow()
        assertEquals(FocusMode.Pomodoro, engine.state.value.mode)
        assertTrue(viewModel.uiState.value.showPaywall)
    }

    @Test
    fun `selectMode with pro mode Flow with subscription works`() = runTest {
        collectUiState()
        subscriptionStateFlow.value = SubscriptionState(tier = SubscriptionTier.EVERYWHERE_MONTHLY)
        viewModel.selectMode(FocusMode.Flow)
        runAfterSampleWindow()
        assertEquals(FocusMode.Flow, engine.state.value.mode)
        assertFalse(viewModel.uiState.value.showPaywall)
    }

    @Test
    fun `selectMode with pro mode Blocks with subscription works`() = runTest {
        collectUiState()
        subscriptionStateFlow.value = SubscriptionState(tier = SubscriptionTier.EVERYWHERE_ANNUAL)
        viewModel.selectMode(FocusMode.Blocks)
        runAfterSampleWindow()
        assertEquals(FocusMode.Blocks, engine.state.value.mode)
        assertFalse(viewModel.uiState.value.showPaywall)
    }

    @Test
    fun `selectMode with monthly subscription allows all modes`() = runTest {
        collectUiState()
        subscriptionStateFlow.value = SubscriptionState(tier = SubscriptionTier.EVERYWHERE_MONTHLY)
        viewModel.selectMode(FocusMode.Flow)
        runAfterSampleWindow()
        assertEquals(FocusMode.Flow, engine.state.value.mode)
        viewModel.selectMode(FocusMode.Blocks)
        runAfterSampleWindow()
        assertEquals(FocusMode.Blocks, engine.state.value.mode)
        assertFalse(viewModel.uiState.value.showPaywall)
    }

    // -----------------------------------------------------------------------
    // onStartStopClick
    // -----------------------------------------------------------------------

    @Test
    fun `onStartStopClick when Idle starts engine`() = runTest {
        assertEquals(TimerStatus.Idle, engine.state.value.status)
        viewModel.onStartStopClick()
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    @Test
    fun `onStartStopClick when Idle starts even with battery optimization active`() = runTest {
        every {
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(any())
        } returns false

        viewModel.onStartStopClick()

        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    @Test
    fun `onStartStopClick when Running pauses engine`() = runTest {
        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)
        viewModel.onStartStopClick()
        assertEquals(TimerStatus.Paused, engine.state.value.status)
    }

    @Test
    fun `onStartStopClick when Paused resumes engine`() = runTest {
        engine.start()
        engine.pause()
        assertEquals(TimerStatus.Paused, engine.state.value.status)
        viewModel.onStartStopClick()
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    @Test
    fun `onStartStopClick when WaitingForNext starts engine`() = runTest {
        engine.restoreState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.ShortBreak,
            elapsedMillis = 0L,
            totalMillis = 5 * 60 * 1000L,
            completedSessions = 1,
            sessionStartTime = 0L,
            status = TimerStatus.WaitingForNext,
        )
        testScope.runAfterSampleWindow()
        assertEquals(TimerStatus.WaitingForNext, engine.state.value.status)
        viewModel.onStartStopClick()
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    // -----------------------------------------------------------------------
    // onStopClick / confirmStop / dismissStopConfirmation
    // -----------------------------------------------------------------------

    @Test
    fun `onStopClick shows confirmation`() = runTest {
        collectUiState()
        viewModel.onStopClick()
        runAfterSampleWindow()
        assertTrue(viewModel.uiState.value.showStopConfirmation)
    }

    @Test
    fun `onStopClick between phases stops without asking`() = runTest {
        stubTask("t1")
        collectUiState()
        finishWorkInterval(journal = false)
        assertEquals(TimerStatus.WaitingForNext, engine.state.value.status)

        viewModel.onStopClick()
        runAfterSampleWindow()

        assertEquals(TimerStatus.Idle, engine.state.value.status)
        assertFalse(viewModel.uiState.value.showStopConfirmation)
    }

    /** Runs a 25-minute Pomodoro for [millis], stops it by hand and lets the UI catch up. */
    private fun abandonAfter(millis: Long) {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 25, showJournalAfterSession = true)
        engine.start()
        testScope.runCurrent()
        testScope.advanceTimeBy(millis)
        engine.stop()
        testScope.runAfterSampleWindow()
    }

    @Test
    fun `stopping within the first minute opens no journal`() = runTest {
        stubTask("t1")
        collectUiState()
        abandonAfter(20_000)
        assertFalse(viewModel.uiState.value.showJournalSheet)
    }

    @Test
    fun `the journal of a session stopped early does not call it completed`() = runTest {
        stubTask("t1")
        collectUiState()
        abandonAfter(120_000)
        assertTrue(viewModel.uiState.value.showJournalSheet)
        assertFalse(viewModel.journalSessionCompleted.value)
        viewModel.skipJournal()

        finishWorkInterval(journal = true)
        assertTrue(viewModel.journalSessionCompleted.value)
    }

    @Test
    fun `confirmStop calls engine stop and hides confirmation`() = runTest {
        collectUiState()
        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)
        viewModel.confirmStop()
        runAfterSampleWindow()
        // After stop the engine resets to Idle
        assertEquals(TimerStatus.Idle, engine.state.value.status)
        assertFalse(viewModel.uiState.value.showStopConfirmation)
    }

    @Test
    fun `dismissStopConfirmation hides dialog without stopping`() = runTest {
        collectUiState()
        engine.start()
        viewModel.onStopClick()
        // The uiState combine samples the engine at 1Hz, so the flag needs one sample window
        // to reach uiState.value (advanceUntilIdle can never be used here — see helper).
        runAfterSampleWindow()
        assertTrue(viewModel.uiState.value.showStopConfirmation)
        viewModel.dismissStopConfirmation()
        runCurrent()
        assertFalse(viewModel.uiState.value.showStopConfirmation)
        // Engine is still running
        assertEquals(TimerStatus.Running, engine.state.value.status)
    }

    // -----------------------------------------------------------------------
    // linkTask
    // -----------------------------------------------------------------------

    @Test
    fun `linkTask updates engine linked task id`() = runTest {
        viewModel.linkTask("task-123")
        assertEquals("task-123", engine.state.value.linkedTaskId)
    }

    @Test
    fun `linkTask with null clears linked task`() = runTest {
        viewModel.linkTask("task-123")
        viewModel.linkTask(null)
        assertNull(engine.state.value.linkedTaskId)
    }

    @Test
    fun `linkTask names the task on the timer widget`() = runTest {
        viewModel.linkTask("task-42")
        testScheduler.advanceUntilIdle()
        coVerify { TimerWidgetTaskSync.sync(any(), any(), any()) }
    }

    @Test
    fun `linkTask hides task picker`() = runTest {
        viewModel.onTaskLinkClick()
        assertTrue(viewModel.showTaskPicker.value)
        viewModel.linkTask("task-abc")
        assertFalse(viewModel.showTaskPicker.value)
    }

    // -----------------------------------------------------------------------
    // dismissPaywall
    // -----------------------------------------------------------------------

    @Test
    fun `dismissPaywall hides paywall`() = runTest {
        collectUiState()
        subscriptionStateFlow.value = SubscriptionState(tier = SubscriptionTier.FREE)
        viewModel.selectMode(FocusMode.Flow) // triggers paywall
        runAfterSampleWindow()
        assertTrue(viewModel.uiState.value.showPaywall)
        viewModel.dismissPaywall()
        runAfterSampleWindow()
        assertFalse(viewModel.uiState.value.showPaywall)
    }

    @Test
    fun `dismissPaywall is safe to call when paywall not showing`() = runTest {
        collectUiState()
        assertFalse(viewModel.uiState.value.showPaywall)
        viewModel.dismissPaywall() // should not throw
        runAfterSampleWindow()
        assertFalse(viewModel.uiState.value.showPaywall)
    }

    // #503: FocusScreen keys a LaunchedEffect on `showPaywall`, so the flag must be a
    // single rising edge that dismissPaywall clears. This pins the contract: a blocked
    // selectMode flips it true exactly once, dismiss flips it false, and re-selecting a
    // blocked mode re-arms it (so the effect re-fires).
    @Test
    fun `showPaywall is edge-triggered across blocked selections and dismiss`() = runTest {
        collectUiState()
        subscriptionStateFlow.value = SubscriptionState(tier = SubscriptionTier.FREE)

        assertFalse(viewModel.uiState.value.showPaywall)
        viewModel.selectMode(FocusMode.Flow)
        runAfterSampleWindow()
        assertTrue(viewModel.uiState.value.showPaywall)

        viewModel.dismissPaywall()
        runAfterSampleWindow()
        assertFalse(viewModel.uiState.value.showPaywall)

        // Re-arming must work — the LaunchedEffect in FocusScreen re-fires on the next rising edge.
        viewModel.selectMode(FocusMode.Blocks)
        runAfterSampleWindow()
        assertTrue(viewModel.uiState.value.showPaywall)
        viewModel.dismissPaywall()
        runAfterSampleWindow()
        assertFalse(viewModel.uiState.value.showPaywall)
    }

    // -----------------------------------------------------------------------
    // Task picker
    // -----------------------------------------------------------------------

    @Test
    fun `onTaskLinkClick shows task picker`() = runTest {
        viewModel.onTaskLinkClick()
        assertTrue(viewModel.showTaskPicker.value)
    }

    @Test
    fun `dismissTaskPicker hides task picker`() = runTest {
        viewModel.onTaskLinkClick()
        viewModel.dismissTaskPicker()
        assertFalse(viewModel.showTaskPicker.value)
    }

    // -----------------------------------------------------------------------
    // uiState defaults
    // -----------------------------------------------------------------------

    @Test
    fun `initial uiState has sensible defaults`() = runTest {
        collectUiState()
        runAfterSampleWindow()
        val state = viewModel.uiState.value
        assertEquals(FocusMode.Pomodoro, state.selectedMode)
        assertFalse(state.isRunning)
        assertFalse(state.isPaused)
        assertFalse(state.showStopConfirmation)
        assertFalse(state.showPaywall)
        assertFalse(state.showTaskPicker)
        assertEquals(0, state.sessionsToday)
        assertEquals(0, state.currentStreak)
        assertFalse(state.keepScreenOn)
        assertFalse(state.breakSuggested)
        assertFalse(state.isWaitingForNext)
    }

    // -----------------------------------------------------------------------
    // A-C5: FGS lifecycle collector must dedupe on status transitions
    // -----------------------------------------------------------------------

    @Test
    fun `FGS start is called only on status transition not on every tick emission`() = runTest {
        // The init collector has already processed the initial Idle emission.
        // Clear the baseline so verifies below count from this point onward.
        runCurrent()
        clearMocks(FocusTimerService)
        every { FocusTimerService.start(any()) } just runs
        every { FocusTimerService.stop(any()) } just runs

        // Idle -> Running: start exactly once
        engine.start()
        runCurrent()
        verify(exactly = 1) { FocusTimerService.start(context) }

        // Same-status re-emissions (linkedTaskId changes while Running) must NOT call start
        engine.linkTask("task-a")
        runCurrent()
        engine.linkTask("task-b")
        runCurrent()
        verify(exactly = 1) { FocusTimerService.start(context) }

        // Running -> Paused: no start/stop (Paused branch is a no-op)
        engine.pause()
        runCurrent()
        verify(exactly = 1) { FocusTimerService.start(context) }
        verify(exactly = 0) { FocusTimerService.stop(context) }

        // Paused -> Running: status transition -> start called again (total 2)
        engine.start()
        runCurrent()
        verify(exactly = 2) { FocusTimerService.start(context) }
    }

    // #1176: the first Idle only means nothing has been restored yet. Stopping the
    // service there killed the recovery of a Pomodoro that ended with the app closed.
    @Test
    fun `opening the screen while idle does not stop the service`() = runTest {
        runCurrent()
        verify(exactly = 0) { FocusTimerService.stop(any()) }
    }

    @Test
    fun `stopping a session stops the service`() = runTest {
        runCurrent()
        engine.start()
        runCurrent()
        engine.stop()
        runCurrent()
        verify(exactly = 1) { FocusTimerService.stop(context) }
    }

    // ───────────── Soundscape lifecycle: fade policy on WaitingForNext (#525) ─────────────
    //
    // The lifecycle collector calls soundscapeManager.fadeOut() on WaitingForNext when the timer
    // was previously Running/Paused (wasRunningOrPaused guard). fadeOut() is a safe no-op when
    // nothing is playing (SoundscapeManager checks mediaPlayer ?: return), so these tests verify
    // the branch logic without needing a real soundscape to be playing.
    //
    // We use setStatusForTesting(Running) instead of engine.start() to avoid launching the real
    // timer loop (which spins on the UnconfinedTestDispatcher and never completes).

    @Test
    fun `soundscape fades out when timer reaches WaitingForNext after running`() = runTest {
        // Running → sets wasRunningOrPaused = true on the collector's next emission.
        engine.setStatusForTesting(TimerStatus.Running)
        runCurrent()

        // Transition to WaitingForNext (phase complete, auto-start off) → must fade out (#525).
        engine.setStatusForTesting(TimerStatus.WaitingForNext)
        runCurrent()

        verify(exactly = 1) { soundscapeManager.fadeOut() }
    }

    @Test
    fun `soundscape continues playing during pause`() = runTest {
        engine.setStatusForTesting(TimerStatus.Running)
        runCurrent()

        // Paused → soundscape must keep playing (no fadeOut, no stop).
        engine.setStatusForTesting(TimerStatus.Paused)
        runCurrent()

        verify(exactly = 0) { soundscapeManager.fadeOut() }
        verify(exactly = 0) { soundscapeManager.stop() }
    }

    @Test
    fun `soundscape fades out when timer transitions to Idle`() = runTest {
        engine.setStatusForTesting(TimerStatus.Running)
        runCurrent()

        engine.setStatusForTesting(TimerStatus.Idle)
        runCurrent()

        verify(exactly = 1) { soundscapeManager.fadeOut() }
    }

    @Test
    fun `soundscape does not fade when transitioning to WaitingForNext without prior activity`() = runTest {
        // Cold start directly into WaitingForNext (e.g. restored state) with no Running history
        // → wasRunningOrPaused is false, so no fadeOut should fire.
        engine.setStatusForTesting(TimerStatus.WaitingForNext)
        runCurrent()

        verify(exactly = 0) { soundscapeManager.fadeOut() }
    }

    // ───────────── Super-review micro-fixes: immediate status + pending soundscape ─────────────

    /**
     * The uiState combine samples the engine at 1Hz, but play/pause buttons read
     * isRunning/isPaused from uiState. Status flips must therefore bypass the sample window —
     * otherwise taps feel laggy by up to ~1s. The engine state flow is updated synchronously,
     * so after engine.start() the uiState must already report Running without any virtual time
     * passing (the old code needed the 1s sample tick to fire first).
     */
    @Test
    fun `uiState reflects Running and Paused immediately without waiting for the 1s sample window`() = runTest {
        collectUiState()
        advanceTimeBy(1_500) // let the initial sampled combine emit its Idle value
        assertFalse(viewModel.uiState.value.isRunning)

        engine.start()
        runCurrent()
        assertTrue(viewModel.uiState.value.isRunning)
        assertFalse(viewModel.uiState.value.isPaused)

        engine.pause()
        runCurrent()
        assertTrue(viewModel.uiState.value.isPaused)
        assertFalse(viewModel.uiState.value.isRunning)
    }

    /**
     * Switching soundscape while WaitingForNext must apply when the next phase starts, even if
     * the previous soundscape is still loaded in the manager (fade-out in flight). The lifecycle
     * collector must compare against the *selected* soundscape, not just check for null.
     */
    @Test
    fun `soundscape picked while WaitingForNext starts on the next phase even if an old one is still loaded`() = runTest {
        // Old soundscape still registered in the manager (fade-out was still running when the
        // user opened the picker during WaitingForNext).
        every { soundscapeManager.currentSoundscape } returns Soundscape.RAIN

        engine.setStatusForTesting(TimerStatus.WaitingForNext)
        runCurrent()

        viewModel.selectSoundscape(Soundscape.OCEAN)
        // WaitingForNext defers playback — nothing may start yet.
        verify(exactly = 0) { soundscapeManager.play(any(), any()) }

        engine.setStatusForTesting(TimerStatus.Running)
        runCurrent()

        verify(exactly = 1) { soundscapeManager.play(Soundscape.OCEAN, any()) }
    }

    /**
     * Two FocusViewModels can be alive at once (nav destination + the activity-scoped one behind
     * PiP). Both run the "play the selected soundscape while Running" collector, so the selection
     * must be shared: a stale copy re-started the first soundscape on every tick, and switching to
     * another sound or "None" seemed to do nothing.
     */
    @Test
    fun `every FocusViewModel instance plays the latest soundscape choice`() = runTest {
        val otherViewModel = FocusViewModel(
            context = context,
            focusEngine = engine,
            sessionRepository = sessionRepository,
            taskRepository = taskRepository,
            prefsRepo = prefsRepo,
            featureGate = featureGate,
            soundscapeManager = soundscapeManager,
            feedbackManager = feedbackManager,
            inAppReviewManager = inAppReviewManager,
            soundscapeSelection = soundscapeSelection,
        )
        every { soundscapeManager.currentSoundscape } returns null

        otherViewModel.selectSoundscape(Soundscape.LOFI)
        viewModel.selectSoundscape(Soundscape.RAIN)

        engine.setStatusForTesting(TimerStatus.Running)
        runCurrent()

        verify(exactly = 0) { soundscapeManager.play(Soundscape.LOFI, any()) }
        verify(atLeast = 1) { soundscapeManager.play(Soundscape.RAIN, any()) }
        otherViewModel.viewModelScope.cancel()
    }

    // ───────────── Super-review F1: a11y timer minute granularity ─────────────

    @Test
    fun `a11yMinutes rounds countdown modes up so the value ticks once per minute`() {
        val total = 25 * 60_000L
        // 25:00 remaining → "25 min"
        assertEquals(25, a11yMinutes(FocusMode.Pomodoro, elapsedMillis = 0L, totalMillis = total))
        // 24:59 remaining → still "25 min" (no churn at second granularity)
        assertEquals(25, a11yMinutes(FocusMode.Pomodoro, elapsedMillis = 1_000L, totalMillis = total))
        // 24:00 remaining → "24 min" (changes exactly when the visible minute ticks over)
        assertEquals(24, a11yMinutes(FocusMode.Pomodoro, elapsedMillis = 60_000L, totalMillis = total))
        // 23:59 remaining → "24 min"
        assertEquals(24, a11yMinutes(FocusMode.Pomodoro, elapsedMillis = 61_000L, totalMillis = total))
        // Blocks is also a countdown mode
        assertEquals(59, a11yMinutes(FocusMode.Blocks, elapsedMillis = 60_000L, totalMillis = 60 * 60_000L))
    }

    @Test
    fun `a11yMinutes floors count-up modes`() {
        assertEquals(0, a11yMinutes(FocusMode.Chrono, elapsedMillis = 59_000L, totalMillis = 0L))
        assertEquals(1, a11yMinutes(FocusMode.Chrono, elapsedMillis = 60_000L, totalMillis = 0L))
        assertEquals(1, a11yMinutes(FocusMode.Flow, elapsedMillis = 90_000L, totalMillis = 0L))
    }

    @Test
    fun `a11yMinutes never goes negative for over-elapsed countdowns`() {
        assertEquals(0, a11yMinutes(FocusMode.Pomodoro, elapsedMillis = 26 * 60_000L, totalMillis = 25 * 60_000L))
    }

    // -----------------------------------------------------------------------
    // Tab return: a recreated ViewModel must render the running session
    // immediately instead of replaying the start animation (iOS parity).
    // -----------------------------------------------------------------------

    @Test
    fun `recreated ViewModel seeds Running UI when engine is already Running`() = runTest {
        engine.start()
        assertEquals(TimerStatus.Running, engine.state.value.status)

        // Simulate a tab return: the destination (and its ViewModel) was
        // destroyed; a fresh ViewModel is created mid-session.
        viewModel.viewModelScope.cancel()
        viewModel = FocusViewModel(
            context = context,
            focusEngine = engine,
            sessionRepository = sessionRepository,
            taskRepository = taskRepository,
            prefsRepo = prefsRepo,
            featureGate = featureGate,
            soundscapeManager = soundscapeManager,
            feedbackManager = feedbackManager,
            inAppReviewManager = inAppReviewManager,
            soundscapeSelection = soundscapeSelection,
        )

        // No collection yet: the very first values must already reflect the
        // running session, otherwise the screen morphs Idle->Running and
        // replays the start animation.
        assertTrue(viewModel.uiState.value.isRunning)
        assertTrue(viewModel.ringState.value.isRunning)
        assertEquals(engine.state.value.mode, viewModel.uiState.value.selectedMode)
    }
    // ── Issue #1066 S3: "Halfway there" — show on midpoint crossing, self-retract ≥3s ──

    @Test
    fun `midpoint message shows on crossing and self retracts`() = runTest {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 1, autoStartBreaks = false)
        engine.start()
        testScope.runCurrent()
        assertFalse(viewModel.showMidpointMessage.value)

        // 1-minute pomodoro: the midpoint (progress 0.5 remaining) crosses at 30s.
        testScope.advanceTimeBy(31_000)
        testScope.runCurrent()
        assertTrue(viewModel.showMidpointMessage.value)

        // Visible ≥3s: the retraction fires after the 4s window.
        testScope.advanceTimeBy(4_500)
        testScope.runCurrent()
        assertFalse(viewModel.showMidpointMessage.value)
    }

    // ── Issue #1066 S4: bloom fires on EVERY phase completion, never on stop ──

    @Test
    fun `bloom fires on every phase completion and stays silent on stop`() = runTest {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 1, shortBreakMinutes = 1, autoStartBreaks = true)
        assertEquals(0, viewModel.bloomTick.value)
        // uiState is WhileSubscribed — without an active collector it never leaves
        // its initial default and the phase assertion below would read stale.
        collectUiState()
        engine.start()
        testScope.runCurrent()

        // Work completes (1 min) and auto-start moves into the break. 62s (not
        // 61s): advanceTimeBy does not run tasks scheduled exactly at the mark,
        // so the 1Hz uiState sample at 61.0s would be skipped and read stale.
        testScope.advanceTimeBy(62_000)
        testScope.runCurrent()
        assertEquals("work completion blooms exactly once", 1, viewModel.bloomTick.value)
        assertEquals(FocusPhase.ShortBreak, viewModel.uiState.value.currentPhase)

        // Break completes and auto-start returns to work.
        testScope.advanceTimeBy(62_000)
        testScope.runCurrent()
        assertEquals("break completion blooms exactly once more", 2, viewModel.bloomTick.value)

        // Stopping is not a completion: no bloom.
        val before = viewModel.bloomTick.value
        viewModel.onStopClick()
        testScope.runCurrent()
        assertEquals(before, viewModel.bloomTick.value)
    }

    // ── Issue #1066 S4 (review r1): the WaitingForNext completion path blooms too ──

    @Test
    fun `bloom fires on the waiting-for-next completion path`() = runTest {
        prefsFlow.value = UserPreferences(pomodoroMinutes = 1, autoStartBreaks = false)
        collectUiState()
        engine.start()
        testScope.runCurrent()
        testScope.advanceTimeBy(62_000)
        testScope.runCurrent()
        assertEquals(1, viewModel.bloomTick.value)
        assertEquals(TimerStatus.WaitingForNext, engine.state.value.status)
    }

    // ── Issue #1137: "Did you finish the task?" when a work interval ends ──

    private fun stubTask(id: String): () -> Boolean {
        var completed = false
        val base = dev.creapolis.pepinillo.feature.tasks.model.Task(
            id = id,
            title = "Call the bank",
            createdAt = 0L,
            completedAt = null,
            energyLevel = dev.creapolis.pepinillo.feature.tasks.model.EnergyLevel.Regular,
            estimatedPomodoros = 0,
            completedPomodoros = 0,
            priority = dev.creapolis.pepinillo.feature.tasks.model.TaskPriority.None,
        )
        coEvery { taskRepository.getTaskById(id) } answers { base.copy(isCompleted = completed) }
        coEvery { taskRepository.completeTaskFromWear(id) } answers { completed = true; Result.success(Unit) }
        coEvery { taskRepository.toggleCompletion(id) } answers { completed = !completed; Result.success(Unit) }
        coEvery { sessionRepository.recordSession(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any()) } returns "session-1"
        return { completed }
    }

    private fun finishWorkInterval(journal: Boolean) {
        prefsFlow.value = UserPreferences(
            pomodoroMinutes = 1, autoStartBreaks = false, showJournalAfterSession = journal,
        )
        engine.start()
        testScope.runCurrent()
        testScope.advanceTimeBy(62_000)
        testScope.runCurrent()
    }

    @Test
    fun `a finished interval asks about its linked task with the journal on or off`() = runTest {
        stubTask("t1")
        for (journal in listOf(true, false)) {
            engine.linkTask("t1")
            finishWorkInterval(journal)
            assertEquals("Call the bank", viewModel.taskPrompt.value?.title)
            assertFalse(viewModel.taskPrompt.value!!.isCompleted)
            viewModel.dismissTaskPrompt()
            assertEquals("keep going leaves the link", "t1", engine.state.value.linkedTaskId)
            engine.stop()
            testScope.runCurrent()
        }
    }

    @Test
    fun `an interval without a linked task asks nothing`() = runTest {
        stubTask("t1")
        finishWorkInterval(journal = true)
        assertNull(viewModel.taskPrompt.value)
    }

    @Test
    fun `an abandoned interval asks nothing`() = runTest {
        stubTask("t1")
        engine.linkTask("t1")
        engine.start()
        testScope.runCurrent()
        testScope.advanceTimeBy(20_000)
        engine.stop()
        testScope.runCurrent()
        assertNull(viewModel.taskPrompt.value)
    }

    @Test
    fun `completing from the question completes and unlinks and undo restores both`() = runTest {
        val isCompleted = stubTask("t1")
        engine.linkTask("t1")
        finishWorkInterval(journal = true)

        viewModel.completePromptedTask()
        testScope.runCurrent()
        assertTrue(isCompleted())
        assertNull(engine.state.value.linkedTaskId)
        assertTrue(viewModel.taskPrompt.value!!.canUndo)

        viewModel.undoTaskCompletion()
        testScope.runCurrent()
        assertFalse(isCompleted())
        assertEquals("t1", engine.state.value.linkedTaskId)
        assertNull(viewModel.taskPrompt.value)
    }

    @Test
    fun `completing mid interval keeps the timer running unlinked`() = runTest {
        val isCompleted = stubTask("t1")
        engine.linkTask("t1")
        engine.start()
        testScope.runCurrent()

        viewModel.completeLinkedTask()
        testScope.runCurrent()
        assertTrue(isCompleted())
        assertEquals(TimerStatus.Running, engine.state.value.status)
        assertNull(engine.state.value.linkedTaskId)
        assertTrue(viewModel.taskPrompt.value!!.isCompleted)
    }

    @Test
    fun `accepting the reminder offer turns it on and schedules it`() = runTest {
        mockkObject(DailyReminderScheduler)
        try {
            every { DailyReminderScheduler.schedule(any(), any(), any()) } just runs
            prefsFlow.value = UserPreferences(dailyReminderHour = 8, dailyReminderMinute = 30)

            viewModel.enableDailyReminder()
            testScope.runCurrent()

            coVerify { prefsRepo.updateDailyReminderEnabled(true) }
            verify { DailyReminderScheduler.schedule(any(), 8, 30) }
        } finally {
            unmockkObject(DailyReminderScheduler)
        }
    }

    @Test
    fun `a failed completion keeps the question and the link`() = runTest {
        stubTask("t1")
        coEvery { taskRepository.completeTaskFromWear("t1") } returns Result.failure(IllegalStateException())
        engine.linkTask("t1")
        finishWorkInterval(journal = false)

        viewModel.completePromptedTask()
        testScope.runCurrent()
        assertFalse(viewModel.taskPrompt.value!!.isCompleted)
        assertEquals("t1", engine.state.value.linkedTaskId)
    }
}
