package dev.creapolis.pepinillo.service

import dev.creapolis.pepinillo.MainActivity
import dev.creapolis.pepinillo.navigation.TopLevelDestination
import dev.creapolis.pepinillo.platform.DeepLinkRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLinkRouterTest {

    @Test
    fun `focus deep link resolves to focus route`() {
        assertEquals(
            TopLevelDestination.Focus.route,
            DeepLinkRouter.resolveUriString("pepinillo://focus"),
        )
        assertEquals(
            TopLevelDestination.Focus.route,
            DeepLinkRouter.resolveUriString("pepinillo://focus/"),
        )
        assertEquals(
            TopLevelDestination.Focus.route,
            DeepLinkRouter.resolveUriString("PEPINILLO://FOCUS?source=widget"),
        )
    }

    @Test
    fun `plan deep link resolves to plan route`() {
        assertEquals(
            TopLevelDestination.Plan.route,
            DeepLinkRouter.resolveUriString("pepinillo://plan"),
        )
        assertEquals(
            TopLevelDestination.Plan.route,
            DeepLinkRouter.resolveUriString("pepinillo://plan/"),
        )
    }

    @Test
    fun `dashboard deep link resolves to dashboard route`() {
        assertEquals(
            TopLevelDestination.Dashboard.route,
            DeepLinkRouter.resolveUriString("pepinillo://dashboard"),
        )
    }

    @Test
    fun `task deep link resolves to task detail route with id`() {
        assertEquals(
            "task-detail/abc-123",
            DeepLinkRouter.resolveUriString("pepinillo://task/abc-123"),
        )
        assertEquals(
            "task-detail/550e8400-e29b-41d4-a716-446655440000",
            DeepLinkRouter.resolveUriString("pepinillo://task/550e8400-e29b-41d4-a716-446655440000"),
        )
    }

    @Test
    fun `task deep link percent-encodes special characters in task id`() {
        assertEquals(
            "task-detail/task%201%2B2",
            DeepLinkRouter.resolve(
                scheme = "pepinillo",
                host = "task",
                pathSegments = listOf("task 1+2"),
            ),
        )
    }

    @Test
    fun `missing or malformed task id returns null`() {
        assertNull(DeepLinkRouter.resolveUriString("pepinillo://task"))
        assertNull(DeepLinkRouter.resolveUriString("pepinillo://task/"))
        assertNull(DeepLinkRouter.resolveUriString("pepinillo://task/%20"))
        assertNull(DeepLinkRouter.resolveUriString("pepinillo://task/a/b"))
    }

    @Test
    fun `unknown host, wrong scheme, or extra path segments return null`() {
        assertNull(DeepLinkRouter.resolveUriString(null))
        assertNull(DeepLinkRouter.resolveUriString(""))
        assertNull(DeepLinkRouter.resolveUriString("https://focus"))
        assertNull(DeepLinkRouter.resolveUriString("http://pepinillo.app/plan"))
        assertNull(DeepLinkRouter.resolveUriString("pepinillo://unknown"))
        assertNull(DeepLinkRouter.resolveUriString("pepinillo://settings"))
        assertNull(DeepLinkRouter.resolveUriString("pepinillo://focus/extra"))
        assertNull(DeepLinkRouter.resolveUriString("pepinillo://plan/extra"))
        assertNull(DeepLinkRouter.resolveUriString("pepinillo://dashboard/extra"))
    }

    @Test
    fun `isTopLevelRoute distinguishes tabs from detail overlays`() {
        assertTrue(DeepLinkRouter.isTopLevelRoute(TopLevelDestination.Focus.route))
        assertTrue(DeepLinkRouter.isTopLevelRoute(TopLevelDestination.Plan.route))
        assertTrue(DeepLinkRouter.isTopLevelRoute(TopLevelDestination.Dashboard.route))
        assertTrue(DeepLinkRouter.isTopLevelRoute(TopLevelDestination.More.route))

        assertFalse(DeepLinkRouter.isTopLevelRoute("task-detail/abc-123"))
        assertFalse(DeepLinkRouter.isTopLevelRoute(MainActivity.ROUTE_PAYWALL))
    }

    @Test
    fun `isAllowedPendingRoute allow-lists valid destinations and rejects arbitrary routes`() {
        assertTrue(DeepLinkRouter.isAllowedPendingRoute(TopLevelDestination.Focus.route))
        assertTrue(DeepLinkRouter.isAllowedPendingRoute(TopLevelDestination.Plan.route))
        assertTrue(DeepLinkRouter.isAllowedPendingRoute(TopLevelDestination.Dashboard.route))
        assertTrue(DeepLinkRouter.isAllowedPendingRoute(TopLevelDestination.More.route))
        assertTrue(DeepLinkRouter.isAllowedPendingRoute(MainActivity.ROUTE_PAYWALL))
        assertTrue(DeepLinkRouter.isAllowedPendingRoute("task-detail/abc-123"))

        assertFalse(DeepLinkRouter.isAllowedPendingRoute(null))
        assertFalse(DeepLinkRouter.isAllowedPendingRoute(""))
        assertFalse(DeepLinkRouter.isAllowedPendingRoute("login"))
        assertFalse(DeepLinkRouter.isAllowedPendingRoute("onboarding"))
        assertFalse(DeepLinkRouter.isAllowedPendingRoute("task-detail/"))
        assertFalse(DeepLinkRouter.isAllowedPendingRoute("task-detail/a/b"))
        assertFalse(DeepLinkRouter.isAllowedPendingRoute("nonexistent"))
    }

    @Test
    fun `resolvePendingRoute gives URI precedence over extras and falls back cleanly`() {
        // Explicit URI resolves directly and ignores mismatched extra
        assertEquals(
            TopLevelDestination.Plan.route,
            DeepLinkRouter.resolvePendingRoute(
                dataUriString = "pepinillo://plan",
                extraRoute = TopLevelDestination.Dashboard.route,
                shortcutAction = MainActivity.ACTION_SHORTCUT_START_FOCUS,
            ),
        )
        // Invalid URI does not fall back to an untrusted extra
        assertNull(
            DeepLinkRouter.resolvePendingRoute(
                dataUriString = "pepinillo://bogus",
                extraRoute = TopLevelDestination.Dashboard.route,
                shortcutAction = null,
            ),
        )
        // Extra route resolves when no URI is present (e.g. paywall widget action)
        assertEquals(
            MainActivity.ROUTE_PAYWALL,
            DeepLinkRouter.resolvePendingRoute(
                dataUriString = null,
                extraRoute = MainActivity.ROUTE_PAYWALL,
                shortcutAction = null,
            ),
        )
        // Untrusted extra route is rejected
        assertNull(
            DeepLinkRouter.resolvePendingRoute(
                dataUriString = null,
                extraRoute = "does_not_exist",
                shortcutAction = null,
            ),
        )
        // Launcher shortcut action resolves when neither URI nor extra is present
        assertEquals(
            TopLevelDestination.Plan.route,
            DeepLinkRouter.resolvePendingRoute(
                dataUriString = null,
                extraRoute = null,
                shortcutAction = MainActivity.ACTION_SHORTCUT_OPEN_TASKS,
            ),
        )
    }

    @Test
    fun `canonical URIs for top-level routes are distinct so PendingIntents never collide`() {
        val focusUri = DeepLinkRouter.canonicalUriForRoute(TopLevelDestination.Focus.route)
        val planUri = DeepLinkRouter.canonicalUriForRoute(TopLevelDestination.Plan.route)
        val dashboardUri = DeepLinkRouter.canonicalUriForRoute(TopLevelDestination.Dashboard.route)

        assertEquals("pepinillo://focus", focusUri)
        assertEquals("pepinillo://plan", planUri)
        assertEquals("pepinillo://dashboard", dashboardUri)
        assertNotEquals(focusUri, planUri)
        assertNotEquals(planUri, dashboardUri)
        assertNotEquals(focusUri, dashboardUri)
    }
}
