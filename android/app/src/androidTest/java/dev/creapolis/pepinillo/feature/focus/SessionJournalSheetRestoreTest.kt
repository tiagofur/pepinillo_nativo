package dev.creapolis.pepinillo.feature.focus

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performTextInput
import dev.creapolis.pepinillo.feature.focus.components.SessionJournalSheet
import org.junit.Rule
import org.junit.Test

/** The reflection typed after a session survives activity recreation (font scale, locale, process death). */
class SessionJournalSheetRestoreTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun typedReflectionSurvivesRecreation() {
        val restorer = StateRestorationTester(composeRule)
        restorer.setContent { SessionJournalSheet(onSave = { _, _ -> }, onSkip = {}, onDismiss = {}) }

        composeRule.onNode(hasSetTextAction()).performTextInput("Deep work on the report")
        restorer.emulateSavedInstanceStateRestore()

        composeRule.onNode(hasSetTextAction() and hasText("Deep work on the report")).assertExists()
    }
}
