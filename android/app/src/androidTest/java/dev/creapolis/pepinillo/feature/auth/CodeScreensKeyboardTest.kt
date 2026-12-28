package dev.creapolis.pepinillo.feature.auth

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.creapolis.pepinillo.R
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Rule
import org.junit.Test

/** With the keyboard open these screens squeezed the button until it disappeared. */
class CodeScreensKeyboardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun resetPasswordButtonKeepsItsHeight() {
        val viewModel = mockk<ForgotPasswordViewModel>(relaxed = true)
        every { viewModel.uiState } returns MutableStateFlow(ForgotPasswordUiState(step = ForgotPasswordStep.EnterCode))
        every { viewModel.events } returns emptyFlow()
        assertButtonFits(R.string.reset_password_btn_reset) {
            ForgotPasswordScreen(onNavigateBack = {}, onResetSuccess = {}, viewModel = viewModel)
        }
    }

    @Test
    fun verifyEmailButtonKeepsItsHeight() {
        val viewModel = mockk<AuthViewModel>(relaxed = true)
        every { viewModel.uiState } returns MutableStateFlow(AuthUiState())
        assertButtonFits(R.string.email_verify_btn_verify) {
            EmailVerificationScreen(
                email = "ana@example.com",
                onNavigateBack = {},
                onVerificationSuccess = {},
                viewModel = viewModel,
            )
        }
    }

    @Test
    fun linkPurchaseButtonKeepsItsHeight() {
        val viewModel = mockk<RcLinkViewModel>(relaxed = true)
        every { viewModel.uiState } returns MutableStateFlow(RcLinkUiState())
        every { viewModel.events } returns emptyFlow()
        assertButtonFits(R.string.rc_link_btn_claim) {
            RcLinkScreen(onNavigateBack = {}, viewModel = viewModel)
        }
    }

    private fun assertButtonFits(label: Int, screen: @Composable () -> Unit) {
        composeRule.setContent {
            // What a small phone leaves above the keyboard.
            Box(Modifier.size(width = 360.dp, height = 300.dp)) { screen() }
        }
        val text = InstrumentationRegistry.getInstrumentation().targetContext.getString(label)
        composeRule.onNode(hasText(text) and hasClickAction())
            .performScrollTo()
            .assertIsDisplayed()
            .assertHeightIsAtLeast(52.dp)
    }
}
