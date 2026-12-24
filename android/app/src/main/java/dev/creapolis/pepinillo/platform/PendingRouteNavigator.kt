package dev.creapolis.pepinillo.platform

import androidx.navigation.NavHostController
import dev.creapolis.pepinillo.navigation.TopLevelDestination

/**
 * Opens a tab: Focus stays at the bottom and every other tab keeps its own state.
 *
 * It always pops to Focus, never to the graph's start destination. In the session that
 * follows an install the start is still the onboarding, which is no longer in the stack:
 * tabs piled up on each other, and once Android recreated the activity the pile was
 * restored whole, so Focus and Plan opened More instead.
 */
fun NavHostController.navigateToTab(route: String) {
    if (route == TopLevelDestination.Focus.route &&
        popBackStack(route, inclusive = false, saveState = true)
    ) {
        return
    }
    navigate(route) {
        popUpTo(TopLevelDestination.Focus.route) { saveState = true }
        launchSingleTop = true
        // Focus is the bottom of the stack: it has nothing of its own to restore.
        restoreState = route != TopLevelDestination.Focus.route
    }
}

/**
 * Navigates to a pending deep-link route (#1072 S1). Detail overlays (task-detail,
 * paywall) stack on the current tab so Back returns to it.
 */
fun NavHostController.navigateToPendingRoute(route: String) {
    if (DeepLinkRouter.isTopLevelRoute(route)) {
        navigateToTab(route)
    } else {
        navigate(route) {
            launchSingleTop = true
        }
    }
}
