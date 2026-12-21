package dev.creapolis.pepinillo.feature.onboarding

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Rocket
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.ui.components.pepinilloContentWidth
import dev.creapolis.pepinillo.ui.theme.MotionScheme
import dev.creapolis.pepinillo.ui.theme.PepinilloShapeTokens
import dev.creapolis.pepinillo.ui.theme.isReduceMotionEnabled
import kotlinx.coroutines.launch
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay

private data class OnboardingPage(
    val icon: ImageVector,
    val titleRes: Int,
    val descRes: Int,
)

@Composable
private fun onboardingPages() = listOf(
    OnboardingPage(
        icon = Icons.Rounded.Rocket,
        titleRes = R.string.onboarding_welcome_title,
        descRes = R.string.onboarding_welcome_desc,
    ),
    OnboardingPage(
        icon = Icons.Rounded.Timer,
        titleRes = R.string.onboarding_modes_title,
        descRes = R.string.onboarding_modes_desc,
    ),
    OnboardingPage(
        icon = Icons.Rounded.Analytics,
        titleRes = R.string.onboarding_ready_title,
        descRes = R.string.onboarding_ready_desc,
    ),
    // Last page: daily reminder offer (#1119) — the only thing that brings a
    // new user back tomorrow. Its CTA asks; «Ahora no» finishes without it.
    OnboardingPage(
        icon = Icons.Rounded.NotificationsActive,
        titleRes = R.string.onboarding_reminder_title,
        descRes = R.string.onboarding_reminder_desc,
    ),
)

/**
 * Returns the full-bleed background color for each onboarding page index.
 * Colors are drawn from Material 3 container tokens so they adapt to the
 * active color scheme (Dynamic Color on Android 12+, static otherwise).
 */
@Composable
private fun pageBackground(index: Int): Color = when (index) {
    0 -> MaterialTheme.colorScheme.primaryContainer
    1 -> MaterialTheme.colorScheme.tertiaryContainer
    3 -> MaterialTheme.colorScheme.primaryContainer
    else -> MaterialTheme.colorScheme.secondaryContainer
}

/**
 * Returns the content color (text / icon tint) that has sufficient contrast
 * on the [pageBackground] for the given page index.
 */
@Composable
private fun pageContentColor(index: Int): Color = when (index) {
    0 -> MaterialTheme.colorScheme.onPrimaryContainer
    1 -> MaterialTheme.colorScheme.onTertiaryContainer
    3 -> MaterialTheme.colorScheme.onPrimaryContainer
    else -> MaterialTheme.colorScheme.onSecondaryContainer
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    initialPage: Int = 0,
    onPageChanged: (Int) -> Unit = {},
    /** Formatted default reminder time shown on the last page's CTA (e.g. «9:00»). */
    reminderTimeText: String = "9:00",
    /**
     * The user accepted the daily reminder and notifications may be posted
     * (granted, or not needed below Android 13). The host persists + schedules it.
     */
    onEnableDailyReminder: () -> Unit = {},
) {
    val pages = onboardingPages()
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, pages.size - 1),
        pageCount = { pages.size },
    )
    val scope = rememberCoroutineScope()
    val isLastPage = pagerState.currentPage == pages.size - 1


    // Animate the full-bleed background across page transitions — gated behind Reduce motion
    // (super-review P2m): the colors snap instantly instead of tweening.
    val reduceMotion = isReduceMotionEnabled()
    val targetBg = pageBackground(pagerState.currentPage)
    val animatedBg by if (reduceMotion) {
        remember(targetBg) { mutableStateOf(targetBg) }
    } else {
        animateColorAsState(
            targetValue = targetBg,
            animationSpec = tween(MotionScheme.DURATION_ONBOARDING),
            label = "onboardingBg",
        )
    }
    val targetContent = pageContentColor(pagerState.currentPage)
    val animatedContent by if (reduceMotion) {
        remember(targetContent) { mutableStateOf(targetContent) }
    } else {
        animateColorAsState(
            targetValue = targetContent,
            animationSpec = tween(MotionScheme.DURATION_ONBOARDING),
            label = "onboardingContent",
        )
    }

    // S1 (#1070): a designed exit — the screen fades and its content scales
    // down slightly before the app takes over, instead of the NavHost's
    // default snap. Reduce Motion skips straight to navigation.
    var exiting by remember { mutableStateOf(false) }
    val exitDuration = if (reduceMotion) 0 else 220
    val exitAlpha by animateFloatAsState(
        targetValue = if (exiting) 0f else 1f,
        animationSpec = tween(exitDuration),
        label = "onboardingExitAlpha",
    )
    val exitScale by animateFloatAsState(
        targetValue = if (exiting) 0.96f else 1f,
        animationSpec = tween(exitDuration),
        label = "onboardingExitScale",
    )
    fun beginExit() {
        if (!exiting) exiting = true
    }
    LaunchedEffect(exiting) {
        if (exiting) {
            delay(exitDuration.toLong())
            onComplete()
        }
    }

    // #1119: the reminder is only enabled once notifications can actually be
    // posted; a denial finishes onboarding without it (no nagging).
    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) onEnableDailyReminder()
        beginExit()
    }
    fun acceptDailyReminder() {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onEnableDailyReminder()
            beginExit()
        }
    }

    // Persist page changes
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }.collect { page ->
            onPageChanged(page)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = exitAlpha }
            .background(animatedBg),
    ) {
        Column(
            modifier = Modifier
                .pepinilloContentWidth()
                .fillMaxSize()
                .padding(24.dp)
                .graphicsLayer {
                    scaleX = exitScale
                    scaleY = exitScale
                },
        ) {
            // Skip button — dark pill backing for WCAG contrast on any background color
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                if (!isLastPage) {
                    Box(
                        modifier = Modifier
                            .clip(PepinilloShapeTokens.card)
                            .background(Color.Black.copy(alpha = 0.18f))
                            .padding(horizontal = 4.dp),
                    ) {
                        // Skip jumps to the reminder offer instead of leaving (iOS
                        // parity: Skip lands on the last choice, #1119).
                        TextButton(onClick = {
                            scope.launch { pagerState.animateScrollToPage(pages.size - 1) }
                        }) {
                            Text(
                                text = stringResource(R.string.btn_skip),
                                color = animatedContent,
                            )
                        }
                    }
                }
            }

            // Pager
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                val item = pages[page]
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    // Icon circle — tinted to match each page's content color
                    Box(
                        modifier = Modifier
                            .size(120.dp)
                            .clip(CircleShape)
                            .background(animatedContent.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            modifier = Modifier.size(56.dp),
                            tint = animatedContent,
                        )
                    }
                    Spacer(modifier = Modifier.size(40.dp))
                    // Title — no maxLines so it wraps at XXXL Dynamic Font
                    Text(
                        text = stringResource(item.titleRes),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        color = animatedContent,
                    )
                    Spacer(modifier = Modifier.size(16.dp))
                    Text(
                        text = stringResource(item.descRes),
                        style = MaterialTheme.typography.bodyLarge,
                        color = animatedContent.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }

            // Page indicators
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                repeat(pages.size) { index ->
                    // S1 (#1070): dots animate color and size instead of snapping.
                    val isSelected = index == pagerState.currentPage
                    val dotColor by animateColorAsState(
                        targetValue = if (isSelected) animatedContent else animatedContent.copy(alpha = 0.35f),
                        animationSpec = tween(if (reduceMotion) 0 else MotionScheme.DURATION_FADE),
                        label = "onboardingDotColor$index",
                    )
                    val dotSize by animateDpAsState(
                        targetValue = if (isSelected) 10.dp else 8.dp,
                        animationSpec = tween(if (reduceMotion) 0 else MotionScheme.DURATION_FADE),
                        label = "onboardingDotSize$index",
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 4.dp)
                            .size(dotSize)
                            .clip(CircleShape)
                            .background(dotColor),
                    )
                }
            }

            Spacer(modifier = Modifier.size(32.dp))

            // CTA button — heightIn so label can grow at large font scale
            Button(
                onClick = {
                    if (isLastPage) {
                        acceptDailyReminder()
                    } else {
                        scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                shape = PepinilloShapeTokens.button,
                colors = ButtonDefaults.buttonColors(
                    containerColor = animatedContent,
                    contentColor = animatedBg,
                ),
            ) {
                Text(
                    text = if (isLastPage) {
                        stringResource(R.string.onboarding_reminder_enable, reminderTimeText)
                    } else {
                        stringResource(R.string.btn_next)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }

            if (isLastPage) {
                TextButton(
                    onClick = { beginExit() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) {
                    Text(
                        text = stringResource(R.string.onboarding_reminder_not_now),
                        style = MaterialTheme.typography.titleMedium,
                        color = animatedContent,
                    )
                }
            } else {
                // Same height as the «Ahora no» slot so the CTA doesn't jump.
                Spacer(modifier = Modifier.size(48.dp))
            }

            Spacer(modifier = Modifier.size(16.dp))
        }
    }
}
