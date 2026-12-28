package dev.creapolis.pepinillo.feature.settings

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** The last pill was squeezed until its label broke mid-word: «Os/cu/ro». */
class ThemeModeSelectorTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun everyLabelStaysOnOneLineInANarrowCardWithLargeText() {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.5f)) {
                ThemeModeSelector(
                    selected = ThemeMode.System,
                    onSelect = {},
                    modifier = Modifier.width(240.dp),
                )
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (res in listOf(R.string.theme_mode_system, R.string.theme_mode_light, R.string.theme_mode_dark)) {
            val label = context.getString(res)
            val layouts = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(label, useUnmergedTree = true)
                .fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            assertEquals("«$label» breaks into several lines", 1, layouts.single().lineCount)
        }
    }
}
