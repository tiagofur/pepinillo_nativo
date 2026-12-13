package dev.creapolis.pepinillo.feature.paywall

import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.creapolis.pepinillo.R
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The legal links must react across their whole 48dp target, not only on the glyphs. */
class PaywallLegalLinksTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun tappingTheTopEdgeOfTheTermsTargetOpensTheTerms() {
        val opened = mutableListOf<String>()
        composeRule.setContent { PaywallLegalLinks(onOpenUrl = { opened += it }) }
        val terms = InstrumentationRegistry.getInstrumentation().targetContext
            .getString(R.string.support_btn_terms)

        val node = composeRule.onNode(hasText(terms) and hasClickAction())
        node.assertHeightIsAtLeast(48.dp)
        // 2px below the top edge: outside the label glyphs, inside the 48dp target.
        node.performTouchInput { click(androidx.compose.ui.geometry.Offset(centerX, 2f)) }

        composeRule.runOnIdle { assertEquals(listOf(PAYWALL_TERMS_URL), opened) }
    }
}
