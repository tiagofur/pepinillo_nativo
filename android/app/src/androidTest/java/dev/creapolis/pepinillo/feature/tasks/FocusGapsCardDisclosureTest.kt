package dev.creapolis.pepinillo.feature.tasks

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.core.auth.AuthStore
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.core.billing.SubscriptionManager
import dev.creapolis.pepinillo.core.billing.SubscriptionState
import dev.creapolis.pepinillo.core.billing.SubscriptionTier
import dev.creapolis.pepinillo.data.local.preferences.UserPreferences
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.platform.SystemCalendarReader
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Regression for the round-1 review P1: the prominent calendar disclosure
 * (#1031 follow-up, Play data policy) must compose and display from the
 * NeedsPermission card's CTA — it was originally nested inside the Ready
 * `AnimatedVisibility`, which never composes in that state, making the whole
 * connect flow dead. The permission-launcher fire itself is system UI and is
 * covered by the on-device QA recipe pinned in #1074.
 */
class FocusGapsCardDisclosureTest {

    /** Resolved from resources so the test passes on a device in any language. */
    private fun str(id: Int): String =
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var featureGate: FeatureGate
    private lateinit var calendarReader: SystemCalendarReader

    @Before
    fun setUp() {
        val subscriptionManager = mockk<SubscriptionManager>(relaxed = true)
        every { subscriptionManager.subscriptionState } returns MutableStateFlow(
            SubscriptionState(tier = SubscriptionTier.PEPINILLO_PLUS),
        )
        featureGate = FeatureGate(subscriptionManager)
        calendarReader = mockk(relaxed = true)
        every { calendarReader.hasReadPermission() } returns false
    }

    private fun buildViewModel(): FocusGapsViewModel {
        val prefsRepo = mockk<UserPreferencesRepository>(relaxed = true)
        every { prefsRepo.preferences } returns MutableStateFlow(UserPreferences())
        return FocusGapsViewModel(
            featureGate = featureGate,
            calendarReader = calendarReader,
            prefsRepo = prefsRepo,
            ioDispatcher = UnconfinedTestDispatcher(),
        )
    }

    @Test
    fun connectCtaInNeedsPermissionStateShowsTheProminentDisclosure() {
        composeRule.setContent {
            FocusGapsCard(
                tasks = emptyList(),
                onLaunchTimeBlock = { _, _ -> },
                viewModel = buildViewModel(),
            )
        }

        composeRule.onNodeWithText(str(R.string.focus_gaps_connect)).performClick()
        composeRule.onNodeWithText(str(R.string.focus_gaps_disclosure_title)).assertIsDisplayed()
        composeRule.onNodeWithText(str(R.string.focus_gaps_disclosure_body)).assertIsDisplayed()
    }

    @Test
    fun continueDismissesDisclosureAndFiresThePermissionRequestPath() {
        composeRule.setContent {
            FocusGapsCard(
                tasks = emptyList(),
                onLaunchTimeBlock = { _, _ -> },
                viewModel = buildViewModel(),
            )
        }

        composeRule.onNodeWithText(str(R.string.focus_gaps_connect)).performClick()
        composeRule.onNodeWithText(str(R.string.focus_gaps_disclosure_continue)).performClick()

        // The system permission dialog is platform UI; here we assert the
        // disclosure itself is gone (its Continue is the only path to launch).
        composeRule.onNodeWithText(str(R.string.focus_gaps_disclosure_title)).assertDoesNotExist()
    }

    @Test
    fun notNowKeepsTheCardAndDismissesTheDisclosure() {
        composeRule.setContent {
            FocusGapsCard(
                tasks = emptyList(),
                onLaunchTimeBlock = { _, _ -> },
                viewModel = buildViewModel(),
            )
        }

        composeRule.onNodeWithText(str(R.string.focus_gaps_connect)).performClick()
        composeRule.onNodeWithText(str(R.string.focus_gaps_disclosure_decline)).performClick()
        composeRule.onNodeWithText(str(R.string.focus_gaps_disclosure_title)).assertDoesNotExist()
        composeRule.onNodeWithText(str(R.string.focus_gaps_connect)).assertIsDisplayed()
    }
}
