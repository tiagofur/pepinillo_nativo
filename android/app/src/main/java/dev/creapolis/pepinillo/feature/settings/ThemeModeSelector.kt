package dev.creapolis.pepinillo.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.ui.theme.ThemeMode

/** System / Light / Dark. Wraps: on a narrow phone or with large text the three pills
 *  do not fit one line, and a plain Row broke the last label into «Os/cu/ro». */
@Composable
internal fun ThemeModeSelector(
    selected: ThemeMode,
    onSelect: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ThemeMode.entries.forEach { mode ->
            OptionPill(
                label = when (mode) {
                    ThemeMode.System -> stringResource(R.string.theme_mode_system)
                    ThemeMode.Light -> stringResource(R.string.theme_mode_light)
                    ThemeMode.Dark -> stringResource(R.string.theme_mode_dark)
                },
                isSelected = selected == mode,
                onClick = { onSelect(mode) },
            )
        }
    }
}
