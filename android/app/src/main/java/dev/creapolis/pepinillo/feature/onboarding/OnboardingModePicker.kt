package dev.creapolis.pepinillo.feature.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.ui.theme.PepinilloShapeTokens

private val FocusMode.taglineRes: Int
    get() = when (this) {
        FocusMode.Pomodoro -> R.string.onboarding_mode_pomodoro
        FocusMode.Flow -> R.string.onboarding_mode_flow
        FocusMode.Blocks -> R.string.onboarding_mode_blocks
        FocusMode.Chrono -> R.string.onboarding_mode_chrono
    }

/**
 * Default-mode cards. A new user is never Pro yet, so Pro modes are shown but
 * can't become the default: the first «Iniciar» always starts a session (#1128).
 */
@Composable
internal fun OnboardingModePicker(
    selectedMode: FocusMode,
    onModeSelected: (FocusMode) -> Unit,
) {
    Column(
        modifier = Modifier.selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FocusMode.entries.forEach { mode ->
            ModeCard(
                mode = mode,
                isSelected = mode == selectedMode,
                isLocked = !mode.isFreeTier,
                onClick = { onModeSelected(mode) },
            )
        }
    }
}

@Composable
private fun ModeCard(mode: FocusMode, isSelected: Boolean, isLocked: Boolean, onClick: () -> Unit) {
    val name = stringResource(mode.labelRes)
    val tagline = stringResource(mode.taglineRes)
    val lockedLabel = stringResource(R.string.cd_feature_requires_pro, "$name, $tagline")
    Surface(
        shape = PepinilloShapeTokens.card,
        color = MaterialTheme.colorScheme.surface,
        border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(PepinilloShapeTokens.card)
            .selectable(
                selected = isSelected,
                enabled = !isLocked,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics { if (isLocked) contentDescription = lockedLabel },
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 64.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .alpha(if (isLocked) 0.6f else 1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                imageVector = mode.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = tagline,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isLocked) {
                Text(
                    text = stringResource(R.string.profile_tier_pro),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                )
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
            } else {
                RadioButton(selected = isSelected, onClick = null)
            }
        }
    }
}
