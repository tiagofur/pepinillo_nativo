package dev.creapolis.pepinillo.feature.paywall

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.creapolis.pepinillo.R

internal const val PAYWALL_TERMS_URL = "https://creapolis.dev/terms-of-use/"
internal const val PAYWALL_PRIVACY_URL = "https://creapolis.dev/privacy-policy/"
internal const val PAYWALL_MANAGE_SUBSCRIPTION_URL = "https://play.google.com/store/account/subscriptions"

/**
 * Terms · Privacy · Manage subscription under the paywall (#361).
 *
 * A FlowRow, because the three labels overflowed one line in es/pt and at large
 * font scales.
 */
@Composable
internal fun PaywallLegalLinks(onOpenUrl: (String) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        PaywallLegalLink(stringResource(R.string.support_btn_terms)) { onOpenUrl(PAYWALL_TERMS_URL) }
        LinkSeparator()
        PaywallLegalLink(stringResource(R.string.support_btn_privacy)) { onOpenUrl(PAYWALL_PRIVACY_URL) }
        LinkSeparator()
        PaywallLegalLink(stringResource(R.string.paywall_manage_subscription)) {
            onOpenUrl(PAYWALL_MANAGE_SUBSCRIPTION_URL)
        }
    }
}

/**
 * `clickable` wraps a box of at least 48dp, so the accessibility node and the touch
 * target are 48dp. `minimumInteractiveComponentSize` only padded the layout around
 * a 16dp clickable node, which TalkBack outlined and the Play pre-launch
 * accessibility scan reports as a small touch target.
 */
@Composable
private fun PaywallLegalLink(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clickable(role = Role.Button, onClick = onClick)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .wrapContentSize(Alignment.Center),
    )
}

@Composable
private fun LinkSeparator() {
    Text(
        text = "  •  ",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
