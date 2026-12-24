package dev.creapolis.pepinillo.service

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import dev.creapolis.pepinillo.domain.timer.FocusPhase
import dev.creapolis.pepinillo.domain.timer.FocusTimerState
import dev.creapolis.pepinillo.domain.timer.PauseMetrics
import dev.creapolis.pepinillo.domain.timer.TimerStatus
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.widget.FocusTimerRecovery
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class FocusTimerServiceRecoveryTest {

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var context: Context

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        context = mockk(relaxed = true)
        every { context.getSharedPreferences(any(), any()) } returns fakePrefs
        every { context.applicationContext } returns context
        every { context.getSystemService(AlarmManager::class.java) } returns null
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `saveRecoveryState persists elapsedMillis`() {
        val state = FocusTimerState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            status = TimerStatus.Paused,
            elapsedMillis = 10 * 60 * 1000L,
            totalMillis = 25 * 60 * 1000L,
            sessionStartTime = 1_700_000_000_000L,
            completedSessions = 2,
            linkedTaskId = "task-1",
        )

        FocusTimerService.saveRecoveryState(context, state)

        val recovery = FocusTimerService.readRecoveryState(context)
        assertNotNull(recovery)
        assertEquals(10 * 60 * 1000L, recovery!!.elapsedMillis)
        assertEquals(TimerStatus.Paused, recovery.status)
        assertEquals("task-1", recovery.linkedTaskId)
    }

    @Test
    fun `readRecoveryState defaults elapsedMillis to 0 when missing`() {
        fakePrefs.edit()
            .putBoolean("r_active", true)
            .putString("r_mode", FocusMode.Pomodoro.name)
            .putString("r_phase", FocusPhase.Work.name)
            .putString("r_status", TimerStatus.Running.name)
            .putLong("r_start", 1_700_000_000_000L)
            .putLong("r_total", 25 * 60 * 1000L)
            .putInt("r_completed", 0)
            .apply()

        val recovery = FocusTimerService.readRecoveryState(context)

        assertNotNull(recovery)
        assertEquals(0L, recovery!!.elapsedMillis)
    }

    @Test
    fun `pause-death restore - session with 5-32 remaining survives process death`() {
        // Arrange: Simulate a Paused session with 5:32 remaining (332000ms)
        val remainingMillis = 5 * 60 * 1000L + 32 * 1000L // 5:32
        val totalMillis = 25 * 60 * 1000L
        val state = FocusTimerState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            status = TimerStatus.Paused,
            elapsedMillis = totalMillis - remainingMillis,
            totalMillis = totalMillis,
            sessionStartTime = 1_700_000_000_000L,
            completedSessions = 0,
            linkedTaskId = "task-paused",
        )

        // Act: Save state (simulates process death persistence)
        FocusTimerService.saveRecoveryState(context, state)

        // Assert: Recovery state persists Paused status and correct elapsed
        val recovery = FocusTimerService.readRecoveryState(context)
        assertNotNull(recovery)
        assertEquals(TimerStatus.Paused, recovery!!.status)
        assertEquals(totalMillis - remainingMillis, recovery.elapsedMillis)
        assertEquals(totalMillis, recovery.totalMillis)
        assertEquals(FocusMode.Pomodoro, recovery.mode)
        assertEquals(FocusPhase.Work, recovery.phase)
        assertEquals("task-paused", recovery.linkedTaskId)
    }

    @Test
    fun `start-stop race - stop signal during start leaves no orphaned timer`() {
        // Arrange: Save a recovery state that indicates a Running session
        val state = FocusTimerState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            status = TimerStatus.Running,
            elapsedMillis = 0L,
            totalMillis = 25 * 60 * 1000L,
            sessionStartTime = 1_700_000_000_000L,
            completedSessions = 0,
            linkedTaskId = "task-race",
        )
        FocusTimerService.saveRecoveryState(context, state)

        // Act: Read recovery state — if stop races with start, the state should be
        // either null (cleared) or have a terminal status
        val recovery = FocusTimerService.readRecoveryState(context)

        // Assert: Recovery state exists with Running status (before stop clears it)
        assertNotNull(recovery)
        assertEquals(TimerStatus.Running, recovery!!.status)

        // Act: Simulate stop by clearing recovery state
        FocusTimerService.clearRecoveryState(context)

        // Assert: After stop, recovery is cleared — no orphaned timer
        val afterStop = FocusTimerService.readRecoveryState(context)
        assertNull("Recovery state should be null after stop clears it", afterStop)
    }

    @Test
    fun `readRecoveryState returns null when not active`() {
        assertNull(FocusTimerService.readRecoveryState(context))
    }

    // #1175: stopping the service cancels the collector that used to clear the snapshot,
    // so the stopped session came back Running on the next launch.
    @Test
    fun `stop clears the snapshot before stopping the service`() {
        seedActiveRecoveryState()
        every { context.stopService(any()) } answers {
            assertNull(FocusTimerService.readRecoveryState(context))
            true
        }

        FocusTimerService.stop(context)

        verify(exactly = 1) { context.stopService(any()) }
        assertNull(FocusTimerService.readRecoveryState(context))
    }

    @Test
    fun `a late tick of a stopped session does not bring the snapshot back`() {
        val staleTick = FocusTimerState(
            mode = FocusMode.Chrono,
            status = TimerStatus.Running,
            elapsedMillis = 4_000L,
            sessionStartTime = 1_700_000_000_000L,
        )

        FocusTimerService.saveRecoveryStateIfLive(
            context, staleTick, liveStatus = TimerStatus.Idle, pauseMetrics = PauseMetrics(),
        )
        assertNull(FocusTimerService.readRecoveryState(context))

        FocusTimerService.saveRecoveryStateIfLive(
            context, staleTick, liveStatus = TimerStatus.Running, pauseMetrics = PauseMetrics(),
        )
        assertNotNull(FocusTimerService.readRecoveryState(context))
    }

    // ── D2: restoreOnLaunch must not crash when the FGS start is not allowed ──
    // restoreOnLaunch runs from Application.onCreate / BOOT_COMPLETED, which Android
    // can respawn in the background (e.g. via WorkManager). There, starting a
    // foreground service throws ForegroundServiceStartNotAllowedException (API 31+);
    // unguarded, that crash-loops the respawned process.

    @Test
    fun `restoreOnLaunch clears stale widget state instead of crashing when service start is denied`() = runTest {
        seedActiveRecoveryState()
        every { context.startForegroundService(any<Intent>()) } throws
            IllegalStateException("Not allowed to start foreground service")

        mockkObject(FocusTimerRecovery)
        coEvery { FocusTimerRecovery.restoreOnLaunch(any()) } answers { callOriginal() }
        coEvery { FocusTimerRecovery.clearStaleWidgetState(any()) } returns Unit

        FocusTimerRecovery.restoreOnLaunch(context) // must not throw

        coVerify(exactly = 1) { FocusTimerRecovery.clearStaleWidgetState(context) }
    }

    @Test
    fun `restoreOnLaunch starts the recovery service when recovery state exists`() = runTest {
        seedActiveRecoveryState()

        mockkObject(FocusTimerRecovery)
        coEvery { FocusTimerRecovery.restoreOnLaunch(any()) } answers { callOriginal() }
        coEvery { FocusTimerRecovery.clearStaleWidgetState(any()) } returns Unit

        FocusTimerRecovery.restoreOnLaunch(context)

        verify(exactly = 1) { context.startForegroundService(any<Intent>()) }
        coVerify(exactly = 0) { FocusTimerRecovery.clearStaleWidgetState(any()) }
    }

    @Test
    fun `restoreOnLaunch clears stale widget state when no recovery state exists`() = runTest {
        mockkObject(FocusTimerRecovery)
        coEvery { FocusTimerRecovery.restoreOnLaunch(any()) } answers { callOriginal() }
        coEvery { FocusTimerRecovery.clearStaleWidgetState(any()) } returns Unit

        FocusTimerRecovery.restoreOnLaunch(context)

        verify(exactly = 0) { context.startForegroundService(any<Intent>()) }
        coVerify(exactly = 1) { FocusTimerRecovery.clearStaleWidgetState(context) }
    }

    private fun seedActiveRecoveryState() {
        FocusTimerService.saveRecoveryState(
            context,
            FocusTimerState(
                mode = FocusMode.Pomodoro,
                phase = FocusPhase.Work,
                status = TimerStatus.Running,
                elapsedMillis = 0L,
                totalMillis = 25 * 60 * 1000L,
                sessionStartTime = 1_700_000_000_000L,
                completedSessions = 0,
            ),
        )
    }

    // #504: pauseCount/totalPauseMillis were read on restore but never written, so every recovered
    // session lost its pause analytics. These pin the round-trip.
    @Test
    fun `saveRecoveryState persists pauseCount and totalPauseMillis when provided`() {
        val state = FocusTimerState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            status = TimerStatus.Running,
            elapsedMillis = 5 * 60 * 1000L,
            totalMillis = 25 * 60 * 1000L,
            sessionStartTime = 1_700_000_000_000L,
            completedSessions = 0,
        )
        val metrics = PauseMetrics(pauseCount = 2, totalPauseMillis = 45_000L)

        FocusTimerService.saveRecoveryState(context, state, metrics)

        val recovery = FocusTimerService.readRecoveryState(context)
        assertNotNull(recovery)
        assertEquals(2, recovery!!.pauseCount)
        assertEquals(45_000L, recovery.totalPauseMillis)
    }

    @Test
    fun `saveRecoveryState defaults pause metrics to zero when not supplied`() {
        // Backwards-compat: pre-#504 callers (and any code path that still omits the parameter)
        // must keep compiling and produce a valid, zeroed recovery state.
        val state = FocusTimerState(
            mode = FocusMode.Pomodoro,
            phase = FocusPhase.Work,
            status = TimerStatus.Running,
            elapsedMillis = 5 * 60 * 1000L,
            totalMillis = 25 * 60 * 1000L,
            sessionStartTime = 1_700_000_000_000L,
            completedSessions = 0,
        )

        FocusTimerService.saveRecoveryState(context, state) // no metrics arg

        val recovery = FocusTimerService.readRecoveryState(context)
        assertNotNull(recovery)
        assertEquals(0, recovery!!.pauseCount)
        assertEquals(0L, recovery.totalPauseMillis)
    }

    private class FakeSharedPreferences : SharedPreferences {
        private val data = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = data.toMutableMap()
        override fun getString(key: String, defValue: String?): String? =
            data[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int =
            data[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long =
            data[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            data[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = Editor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit

        private inner class Editor : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, Any?>()
            private var clear = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putStringSet(key: String, value: Set<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String, value: Int): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putLong(key: String, value: Long): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = this
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor {
                pending[key] = value
                return this
            }

            override fun remove(key: String): SharedPreferences.Editor {
                pending[key] = null
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clear = true
                return this
            }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clear) data.clear()
                pending.forEach { (k, v) ->
                    if (v == null) data.remove(k) else data[k] = v
                }
                pending.clear()
                clear = false
            }
        }
    }
}