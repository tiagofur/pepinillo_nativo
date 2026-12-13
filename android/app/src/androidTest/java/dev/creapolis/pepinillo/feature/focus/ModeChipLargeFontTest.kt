package dev.creapolis.pepinillo.feature.focus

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
import dev.creapolis.pepinillo.feature.focus.components.ModeChip
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/** At 200% font size the mode chip labels were clipped mid-word («Pom», «Bloq»). */
class ModeChipLargeFontTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun everyLabelFitsAQuarterOfAPhoneWidthAtDoubleFontScale() {
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                androidx.compose.foundation.layout.Column {
                    // Four chips share a ~360dp row: about 82dp each.
                    FocusMode.entries.forEach { mode ->
                        ModeChip(mode = mode, isSelected = false, onClick = {}, modifier = Modifier.width(82.dp))
                    }
                }
            }
        }
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (mode in FocusMode.entries) {
            val label = context.getString(mode.labelRes)
            val layouts = mutableListOf<TextLayoutResult>()
            composeRule.onNodeWithText(label, useUnmergedTree = true)
                .fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            assertFalse("«$label» overflows its chip", layouts.single().hasVisualOverflow)
        }
    }
}
