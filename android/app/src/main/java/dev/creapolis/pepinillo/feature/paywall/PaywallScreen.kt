package dev.creapolis.pepinillo.feature.paywall

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.core.billing.PepinilloProducts
import dev.creapolis.pepinillo.ui.components.pepinilloContentWidth
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.PepinilloShapeTokens
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material.icons.rounded.AccountCircle
import dev.creapolis.pepinillo.ui.haptics.PepinilloHaptics
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

@Composable
fun PaywallScreen(
    onDismiss: () -> Unit,
    onNavigateToAuth: () -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: PaywallViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val activity = context as? Activity

    val haptic = LocalHapticFeedback.current
    val vibrationEnabled by viewModel.vibrationEnabled.collectAsState()
    val isRestoring by viewModel.isRestoring.collectAsState()

    // S3 (#1070): a FAILED purchase or restore pulses — the text alone gave no
    // signal. Guarded so Pending never vibrates, config changes don't re-fire,
    // and a repeated identical error still does (judges A/B round 1).
    var hapticFiredForRes by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(uiState.errorRes) {
        val error = uiState.errorRes
        if (error == null) {
            // Error cleared (next attempt started): re-arm the haptic.
            hapticFiredForRes = null
        } else if (error != dev.creapolis.pepinillo.R.string.paywall_purchase_pending &&
            error != dev.creapolis.pepinillo.R.string.paywall_products_unavailable &&
            hapticFiredForRes != error
        ) {
            hapticFiredForRes = error
            PepinilloHaptics.onTaskComplete(haptic, vibrationEnabled)
        }
    }

    LaunchedEffect(uiState.shouldAutoDismiss, uiState.showCreateAccountNudge) {
        // The guest nudge takes over the screen: don't auto-dismiss under it.
        if (uiState.shouldAutoDismiss && !uiState.showCreateAccountNudge) {
            onDismiss()
        }
    }

    if (uiState.showCreateAccountNudge) {
        CreateAccountNudgeDialog(
            onCreateAccount = {
                viewModel.dismissCreateAccountNudge()
                onNavigateToAuth()
            },
            onDismiss = { viewModel.dismissCreateAccountNudge() },
        )
    }

    Column(
        modifier = modifier
            .pepinilloContentWidth()
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(modifier = Modifier.height(16.dp))

        // ── CLOSE BUTTON ──
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            IconButton(onClick = onDismiss) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.cd_close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // ── HEADER ──
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Star,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.paywall_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.paywall_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        // ── TIER CARDS ──
        TierCard(
            tierName = stringResource(R.string.tier_name_pepinillo_plus),
            badge = stringResource(R.string.paywall_one_time),
            badgeGreen = true,
            features = listOf(
                Triple(Icons.Rounded.Star, stringResource(R.string.feature_local_premium), stringResource(R.string.feature_local_premium_desc)),
                Triple(Icons.Rounded.AccessTime, stringResource(R.string.feature_adv_timer), stringResource(R.string.feature_adv_timer_desc)),
                Triple(Icons.Rounded.TaskAlt, stringResource(R.string.feature_unlimited_tasks), stringResource(R.string.feature_unlimited_tasks_desc)),
                Triple(Icons.Rounded.Watch, stringResource(R.string.feature_wearos), stringResource(R.string.feature_wearos_desc)),
                Triple(Icons.Rounded.Analytics, stringResource(R.string.feature_adv_stats), stringResource(R.string.feature_adv_stats_desc)),
            ),
        )

        Spacer(modifier = Modifier.height(12.dp))

        TierCard(
            tierName = stringResource(R.string.settings_tier_everywhere),
            badge = stringResource(R.string.paywall_subscription),
            badgeGreen = false,
            features = listOf(
                Triple(Icons.Rounded.CloudSync, stringResource(R.string.feature_cloud_sync), stringResource(R.string.feature_cloud_sync_desc)),
                Triple(Icons.Rounded.AutoAwesome, stringResource(R.string.feature_ai_reports), stringResource(R.string.feature_ai_reports_desc)),
                Triple(Icons.Rounded.AccountCircle, stringResource(R.string.feature_account_recovery), stringResource(R.string.feature_account_recovery_desc)),
                Triple(Icons.Rounded.Star, stringResource(R.string.feature_pro_included), stringResource(R.string.feature_pro_included_desc)),
            ),
        )

        Spacer(modifier = Modifier.height(28.dp))

        // ── PRODUCT CARDS ──
        if (uiState.products.isNotEmpty()) {
            uiState.products.forEach { product ->
                val isSelected = product.productId == uiState.selectedProductId
                val isAnnual = product.productId == PepinilloProducts.EVERYWHERE_ANNUAL
                ProductCard(
                    name = when {
                        product.productId == PepinilloProducts.EVERYWHERE_MONTHLY -> stringResource(R.string.paywall_monthly)
                        product.productId == PepinilloProducts.EVERYWHERE_ANNUAL -> stringResource(R.string.paywall_annual)
                        product.productId == PepinilloProducts.PEPINILLO_PLUS -> stringResource(R.string.tier_name_pepinillo_plus)
                        else -> product.title
                    },
                    price = product.formattedPrice,
                    period = when (product.billingPeriod) {
                        "P1M" -> stringResource(R.string.paywall_unit_month)
                        "P1Y" -> stringResource(R.string.paywall_unit_year)
                        null -> stringResource(R.string.paywall_unit_once)
                        else -> ""
                    },
                    isSelected = isSelected,
                    isFeatured = isAnnual,
                    onClick = { viewModel.selectProduct(product.productId) },
                    // Safe locale-aware per-month equivalent for annual (#360)
                    subtitle = if (isAnnual && product.priceMicros > 0) {
                        val monthlyMicros = product.priceMicros / 12
                        val monthlyAmount = monthlyMicros / 1_000_000.0
                        val currencyCode = product.`package`.product.price.currencyCode
                        val monthlyStr = if (!currencyCode.isNullOrBlank()) {
                            runCatching {
                                val format = java.text.NumberFormat.getCurrencyInstance()
                                format.currency = java.util.Currency.getInstance(currencyCode)
                                format.format(monthlyAmount)
                            }.getOrElse {
                                product.formattedPrice.replace(Regex("[0-9]+([.,][0-9]+)?")) { "%.2f".format(monthlyAmount) }
                            }
                        } else {
                            product.formattedPrice.replace(Regex("[0-9]+([.,][0-9]+)?")) { "%.2f".format(monthlyAmount) }
                        }
                        stringResource(R.string.paywall_per_month, monthlyStr)
                    } else null,
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        } else {
            // Loading products or error state with retry button (#358)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 120.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                if (uiState.errorRes != null) {
                    Text(
                        text = stringResource(uiState.errorRes!!),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    TextButton(onClick = { viewModel.retryProducts() }) {
                        Text(stringResource(R.string.paywall_btn_retry))
                    }
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    // Retry only once the in-flight load has settled.
                    if (!uiState.isLoadingProducts) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = { viewModel.retryProducts() }) {
                            Text(stringResource(R.string.paywall_btn_retry))
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Risk-reversal line — matches selected SKU type (#364)
        val riskReversalText = if (uiState.selectedProductId == PepinilloProducts.PEPINILLO_PLUS) {
            stringResource(R.string.paywall_risk_reversal_one_time)
        } else {
            stringResource(R.string.paywall_risk_reversal)
        }
        Text(
            text = riskReversalText,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(16.dp))

        // ── PURCHASE BUTTON ──
        // heightIn instead of fixed height so the label can wrap at large font scales
        Button(
            onClick = { activity?.let { viewModel.purchase(it) } },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            shape = PepinilloShapeTokens.button,
            enabled = uiState.selectedProductId != null && !uiState.isPurchasing && !isRestoring,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
            ),
        ) {
            if (uiState.isPurchasing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                val buttonLabel = when (uiState.selectedProductId) {
                    PepinilloProducts.PEPINILLO_PLUS -> stringResource(R.string.paywall_btn_get_plus)
                    PepinilloProducts.EVERYWHERE_MONTHLY, PepinilloProducts.EVERYWHERE_ANNUAL -> stringResource(R.string.paywall_btn_start_sub)
                    else -> stringResource(R.string.paywall_btn_continue)
                }
                Text(
                    text = buttonLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // ── ERROR ──
        uiState.purchaseErrorRes?.let { errorRes ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(errorRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        // ── RESTORE ──
        TextButton(
            onClick = { viewModel.restorePurchases() },
            enabled = !uiState.isPurchasing && !isRestoring,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            // S3 (#1070): the restore button spins with its own flag (judges
            // A/B round 1 — a shared flag spun both buttons at once).
            if (isRestoring) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    text = stringResource(R.string.paywall_btn_restore),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // ── LEGAL ──
        Text(
            text = stringResource(R.string.paywall_legal),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(modifier = Modifier.height(12.dp))

        // ── LEGAL & SUBSCRIPTION LINKS (#361) ──
        // Each link gets a 48dp minimum touch target (super-review P2c) via
        // minimumInteractiveComponentSize + centered content.
        fun openUrl(url: String) {
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: Exception) {}
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.support_btn_terms),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .wrapContentSize(Alignment.Center)
                    .clickable { openUrl("https://creapolis.dev/terms-of-use/") },
            )
            Text(
                text = "  •  ",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
            Text(
                text = stringResource(R.string.support_btn_privacy),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .wrapContentSize(Alignment.Center)
                    .clickable { openUrl("https://creapolis.dev/privacy-policy/") },
            )
            Text(
                text = "  •  ",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
            Text(
                text = stringResource(R.string.paywall_manage_subscription),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .wrapContentSize(Alignment.Center)
                    .clickable { openUrl("https://play.google.com/store/account/subscriptions") },
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun TierCard(
    tierName: String,
    badge: String,
    badgeGreen: Boolean,
    features: List<Triple<ImageVector, String, String>>,
) {
    val accentColor = if (badgeGreen) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    val badgeBg = if (badgeGreen) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer
    val badgeFg = if (badgeGreen) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PepinilloShapeTokens.card)
            .border(1.dp, accentColor.copy(alpha = 0.3f), PepinilloShapeTokens.card)
            .background(accentColor.copy(alpha = 0.04f))
            .padding(16.dp),
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Star,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = accentColor,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = tierName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = badgeFg,
                    modifier = Modifier
                        .clip(PepinilloShapeTokens.badge)
                        .background(badgeBg)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            HorizontalDivider(color = accentColor.copy(alpha = 0.15f))
            Spacer(modifier = Modifier.height(12.dp))
            features.forEachIndexed { index, (icon, title, subtitle) ->
                TierFeatureRow(
                    icon = icon,
                    title = title,
                    subtitle = subtitle,
                    accentColor = accentColor,
                )
                if (index < features.lastIndex) Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun TierFeatureRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: androidx.compose.ui.graphics.Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(PepinilloShapeTokens.badge)
                .background(accentColor.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = accentColor,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                // Allow multi-line at XXXL font scale instead of silent clipping
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ProductCard(
    name: String,
    price: String,
    period: String,
    isSelected: Boolean,
    isFeatured: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null,
) {
    val borderColor by animateColorAsState(
        targetValue = if (isSelected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outlineVariant,
        animationSpec = MotionScheme.standardSpring(),
        label = "productBorder",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(PepinilloShapeTokens.button)
            .border(
                width = if (isSelected) 2.dp else 1.dp,
                color = borderColor,
                shape = PepinilloShapeTokens.button,
            )
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onClick,
                colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary,
                ),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (isFeatured) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.paywall_best_value),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .clip(PepinilloShapeTokens.badge)
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                if (subtitle != null) {
                    // Under the name row (super-review P2b): the per-month equivalent used to
                    // render inline in the same Row and collide with the price column.
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Text(
                text = "$price$period",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/**
 * Post-purchase nudge for guest buyers (guest-rescue): without an account the
 * entitlement lives only in the anonymous RevenueCat ID. Creating one now —
 * at peak intent — transfers it via the RC alias on sign-in, and the
 * post-login reconcile syncs the server. Dismissing keeps everything working;
 * restore remains available in the paywall.
 */
@Composable
private fun CreateAccountNudgeDialog(
    onCreateAccount: () -> Unit,
    onDismiss: () -> Unit,
) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.CloudSync,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(stringResource(R.string.paywall_guest_nudge_title)) },
        text = { Text(stringResource(R.string.paywall_guest_nudge_desc)) },
        confirmButton = {
            Button(onClick = onCreateAccount) {
                Text(stringResource(R.string.paywall_guest_nudge_cta))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.paywall_guest_nudge_later))
            }
        },
    )
}
