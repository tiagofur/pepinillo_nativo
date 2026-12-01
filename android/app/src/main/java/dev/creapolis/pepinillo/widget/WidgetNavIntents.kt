package dev.creapolis.pepinillo.widget

import android.content.Context
import android.content.Intent
import dev.creapolis.pepinillo.navigation.TopLevelDestination
import dev.creapolis.pepinillo.platform.DeepLinkRouter

/**
 * Shared intent factory for Glance widgets so each widget opens [MainActivity]
 * directly on its matching destination with a distinct deep-link URI (#1072 S1).
 */
object WidgetNavIntents {
    val ROUTE_FOCUS: String = TopLevelDestination.Focus.route
    val ROUTE_PLAN: String = TopLevelDestination.Plan.route
    val ROUTE_DASHBOARD: String = TopLevelDestination.Dashboard.route

    fun openRoute(context: Context, route: String): Intent =
        DeepLinkRouter.buildAppRouteIntent(
            context = context,
            route = route,
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP,
        )
}
