package dev.creapolis.pepinillo.platform

import androidx.navigation.NavHostController
import dev.creapolis.pepinillo.navigation.TopLevelDestination

/**
 * Navigates to a pending deep-link route (#1072 S1). Top-level tabs reuse the
 * bottom-bar pattern — pop everything above Focus with saved state, single-top,
 * restore — so Back never reveals a duplicated tab underneath. Detail overlays
 * (task-detail, paywall) stack on the current tab so Back returns to it.
 */
fun NavHostController.navigateToPendingRoute(route: String) {
    if (DeepLinkRouter.isTopLevelRoute(route)) {
        navigate(route) {
            popUpTo(TopLevelDestination.Focus.route) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    } else {
        navigate(route) {
            launchSingleTop = true
        }
    }
}
