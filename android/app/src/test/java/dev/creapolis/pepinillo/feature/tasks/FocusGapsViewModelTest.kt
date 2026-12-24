package dev.creapolis.pepinillo.feature.tasks

import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.core.billing.SubscriptionManager
import dev.creapolis.pepinillo.core.billing.SubscriptionState
import dev.creapolis.pepinillo.core.billing.SubscriptionTier
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.domain.tasks.DayEvent
import dev.creapolis.pepinillo.domain.tasks.FocusGaps
import dev.creapolis.pepinillo.platform.SystemCalendarReader
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Calendar

/**
 * Issue #1031 (S2/S3 + UX Brief states): the «Dónde cabe foco hoy» card's
 * view-model state machine — Pro-only (S3, no permission request for free),
 * permission-aware (S2: needs-permission state, refresh on grant), fixture-
 * backed gap computation on granted reads, error state on provider failure,
 * and Hidden (no card, no pixels) everywhere else.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FocusGapsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private lateinit var featureGate: FeatureGate
    private lateinit var subscriptionManager: SubscriptionManager
    private lateinit var calendarReader: SystemCalendarReader
    private lateinit var viewModel: FocusGapsViewModel

    private fun buildGate(tier: SubscriptionTier) {
        subscriptionManager = mockk(relaxed = true)
        every { subscriptionManager.subscriptionState } returns kotlinx.coroutines.flow.MutableStateFlow(
            SubscriptionState(tier = tier),
        )
        featureGate = FeatureGate(subscriptionManager)
    }

    private fun givenPro(pro: Boolean) {
        buildGate(if (pro) SubscriptionTier.PEPINILLO_PLUS else SubscriptionTier.FREE)
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        calendarReader = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun buildViewModel(): FocusGapsViewModel {
        val prefsRepo = mockk<UserPreferencesRepository>(relaxed = true)
        every { prefsRepo.preferences } returns kotlinx.coroutines.flow.MutableStateFlow(
            dev.creapolis.pepinillo.data.local.preferences.UserPreferences(),
        )
        return FocusGapsViewModel(featureGate, calendarReader, prefsRepo, dispatcher)
    }

    private fun twoMeetingsDay(): List<DayEvent> {
        // Relative to NOW: the engine's decision window truncates past gaps, so
        // fixed wall-clock hours would vanish at night (round-1 self-catch).
        val now = System.currentTimeMillis()
        return listOf(
            DayEvent(start = now + 1_000L, end = now + 30 * 60_000L),
            DayEvent(start = now + 90 * 60_000L, end = now + 120 * 60_000L),
        )
    }

    @Test
    fun `free users never see the card and never touch the calendar`() = runTest {
        givenPro(pro = false)
        viewModel = buildViewModel()

        assertEquals(FocusGapsViewModel.State.Hidden, viewModel.state.value)
        verify(exactly = 0) { calendarReader.hasReadPermission() }
        verify(exactly = 0) { calendarReader.readDayEvents(any()) }
    }

    @Test
    fun `pro without permission asks for the calendar`() = runTest {
        givenPro(pro = true)
        every { calendarReader.hasReadPermission() } returns false
        viewModel = buildViewModel()

        assertEquals(FocusGapsViewModel.State.NeedsPermission, viewModel.state.value)
        verify(exactly = 0) { calendarReader.readDayEvents(any()) }
    }

    @Test
    fun `pro with permission and gaps shows them ready`() = runTest {
        givenPro(pro = true)
        every { calendarReader.hasReadPermission() } returns true
        every { calendarReader.readDayEvents(any()) } returns twoMeetingsDay()
        viewModel = buildViewModel()

        val state = viewModel.state.value
        assertTrue(state is FocusGapsViewModel.State.Ready)
        assertEquals(1, (state as FocusGapsViewModel.State.Ready).gaps.size)
        assertTrue(state.gaps[0].durationMinutes >= FocusGaps.MINIMUM_GAP_MINUTES)
    }

    @Test
    fun `pro with permission but a full day hides the card`() = runTest {
        givenPro(pro = true)
        every { calendarReader.hasReadPermission() } returns true
        every { calendarReader.readDayEvents(any()) } returns emptyList()
        viewModel = buildViewModel()

        assertEquals(FocusGapsViewModel.State.Hidden, viewModel.state.value)
    }

    @Test
    fun `provider failure surfaces the error state instead of a lie`() = runTest {
        givenPro(pro = true)
        every { calendarReader.hasReadPermission() } returns true
        // The real reader signals failures with null (never throws) — the mock
        // must mirror that contract, not invent a throw the production code
        // cannot produce (card dual review: the old throw-based test was a
        // mock tautology hiding an unreachable Error state).
        every { calendarReader.readDayEvents(any()) } returns null
        viewModel = buildViewModel()

        assertEquals(FocusGapsViewModel.State.Error, viewModel.state.value)
    }

    @Test
    fun `permission grant refreshes into a read`() = runTest {
        givenPro(pro = true)
        every { calendarReader.hasReadPermission() } returns false andThen true
        every { calendarReader.readDayEvents(any()) } returns twoMeetingsDay()
        viewModel = buildViewModel()
        assertEquals(FocusGapsViewModel.State.NeedsPermission, viewModel.state.value)

        viewModel.onPermissionResult(granted = true)

        assertTrue(viewModel.state.value is FocusGapsViewModel.State.Ready)
    }

    @Test
    fun `granting access on a day without gaps says it is connected`() = runTest {
        givenPro(pro = true)
        every { calendarReader.hasReadPermission() } returns false andThen true
        every { calendarReader.readDayEvents(any()) } returns emptyList()
        viewModel = buildViewModel()

        viewModel.onPermissionResult(granted = true)
        assertEquals(FocusGapsViewModel.State.ConnectedNoGaps, viewModel.state.value)

        viewModel.refresh()
        assertEquals(FocusGapsViewModel.State.Hidden, viewModel.state.value)
    }

    @Test
    fun `permission denial keeps asking next time without reading`() = runTest {
        givenPro(pro = true)
        every { calendarReader.hasReadPermission() } returns false
        viewModel = buildViewModel()
        viewModel.onPermissionResult(granted = false)

        assertEquals(FocusGapsViewModel.State.NeedsPermission, viewModel.state.value)
        verify(exactly = 0) { calendarReader.readDayEvents(any()) }
    }

    @Test
    fun `the card appears when the subscription is known after opening`() = runTest {
        givenPro(pro = false)
        every { calendarReader.hasReadPermission() } returns true
        every { calendarReader.readDayEvents(any()) } returns twoMeetingsDay()
        viewModel = buildViewModel()
        assertEquals(FocusGapsViewModel.State.Hidden, viewModel.state.value)

        (subscriptionManager.subscriptionState as kotlinx.coroutines.flow.MutableStateFlow).value =
            SubscriptionState(tier = SubscriptionTier.PEPINILLO_PLUS)

        assertTrue(viewModel.state.value is FocusGapsViewModel.State.Ready)
    }

    @Test
    fun `closing the permission dialog keeps the connected message`() = runTest {
        givenPro(pro = true)
        every { calendarReader.hasReadPermission() } returns false andThen true
        every { calendarReader.readDayEvents(any()) } returns emptyList()
        viewModel = buildViewModel()
        viewModel.onPermissionResult(granted = true)

        viewModel.refreshOnReturn()

        assertEquals(FocusGapsViewModel.State.ConnectedNoGaps, viewModel.state.value)
    }
}
