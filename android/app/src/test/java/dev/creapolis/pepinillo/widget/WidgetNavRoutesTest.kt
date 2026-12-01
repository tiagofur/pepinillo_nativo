package dev.creapolis.pepinillo.widget

import dev.creapolis.pepinillo.navigation.TopLevelDestination
import dev.creapolis.pepinillo.platform.DeepLinkRouter
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetNavRoutesTest {

    @Test
    fun `each widget targets its canonical top-level route and deep-link URI`() {
        assertEquals(TopLevelDestination.Focus.route, WidgetNavIntents.ROUTE_FOCUS)
        assertEquals(TopLevelDestination.Plan.route, WidgetNavIntents.ROUTE_PLAN)
        assertEquals(TopLevelDestination.Dashboard.route, WidgetNavIntents.ROUTE_DASHBOARD)

        assertEquals(
            TopLevelDestination.Focus.route,
            DeepLinkRouter.resolveUriString(DeepLinkRouter.canonicalUriForRoute(WidgetNavIntents.ROUTE_FOCUS)),
        )
        assertEquals(
            TopLevelDestination.Plan.route,
            DeepLinkRouter.resolveUriString(DeepLinkRouter.canonicalUriForRoute(WidgetNavIntents.ROUTE_PLAN)),
        )
        assertEquals(
            TopLevelDestination.Dashboard.route,
            DeepLinkRouter.resolveUriString(DeepLinkRouter.canonicalUriForRoute(WidgetNavIntents.ROUTE_DASHBOARD)),
        )
    }
}
