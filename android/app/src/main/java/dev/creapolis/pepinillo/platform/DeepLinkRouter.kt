package dev.creapolis.pepinillo.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.creapolis.pepinillo.MainActivity
import dev.creapolis.pepinillo.navigation.TopLevelDestination
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Pure deep-link and pending-route resolver for Pepinillo Android (#1072 S1).
 *
 * Supported URIs:
 * - `pepinillo://focus` -> [TopLevelDestination.Focus.route]
 * - `pepinillo://plan` -> [TopLevelDestination.Plan.route]
 * - `pepinillo://dashboard` -> [TopLevelDestination.Dashboard.route]
 * - `pepinillo://task/{id}` -> `task-detail/{encodedId}`
 */
object DeepLinkRouter {

    const val SCHEME = "pepinillo"
    const val HOST_FOCUS = "focus"
    const val HOST_PLAN = "plan"
    const val HOST_DASHBOARD = "dashboard"
    const val HOST_TASK = "task"

    const val ROUTE_TASK_DETAIL_PATTERN = "task-detail/{taskId}"
    const val TASK_DETAIL_PREFIX = "task-detail/"

    const val URI_FOCUS = "$SCHEME://$HOST_FOCUS"
    const val URI_PLAN = "$SCHEME://$HOST_PLAN"
    const val URI_DASHBOARD = "$SCHEME://$HOST_DASHBOARD"

    private val topLevelRoutes: Set<String> =
        TopLevelDestination.entries.mapTo(mutableSetOf()) { it.route }

    private val allowedStaticRoutes: Set<String> =
        topLevelRoutes + MainActivity.ROUTE_PAYWALL

    fun taskDetailRoute(taskId: String): String? {
        val trimmed = taskId.trim()
        if (trimmed.isEmpty()) return null
        return "$TASK_DETAIL_PREFIX${encodePathSegment(trimmed)}"
    }

    fun resolve(scheme: String?, host: String?, pathSegments: List<String>): String? {
        if (!SCHEME.equals(scheme, ignoreCase = true)) return null
        val normalizedHost = host?.lowercase() ?: return null
        val nonEmptySegments = pathSegments.filter { it.isNotEmpty() }
        return when (normalizedHost) {
            HOST_FOCUS -> if (nonEmptySegments.isEmpty()) TopLevelDestination.Focus.route else null
            HOST_PLAN -> if (nonEmptySegments.isEmpty()) TopLevelDestination.Plan.route else null
            HOST_DASHBOARD -> if (nonEmptySegments.isEmpty()) TopLevelDestination.Dashboard.route else null
            HOST_TASK -> if (nonEmptySegments.size == 1) taskDetailRoute(nonEmptySegments[0]) else null
            else -> null
        }
    }

    fun resolve(uri: Uri?): String? {
        if (uri == null) return null
        return resolve(uri.scheme, uri.host, uri.pathSegments ?: emptyList())
    }

    /** JVM-safe URI string parser so unit tests do not depend on android.net.Uri stubs. */
    fun resolveUriString(rawUri: String?): String? {
        if (rawUri.isNullOrBlank()) return null
        val parsed = runCatching { URI(rawUri) }.getOrNull() ?: return null
        val segments = parsed.rawPath
            .orEmpty()
            .split('/')
            .filter { it.isNotEmpty() }
            .map { decodePathSegment(it) }
        return resolve(parsed.scheme, parsed.host, segments)
    }

    fun isTopLevelRoute(route: String): Boolean = route in topLevelRoutes

    fun isAllowedPendingRoute(route: String?): Boolean {
        if (route.isNullOrBlank()) return false
        if (route in allowedStaticRoutes) return true
        if (route.startsWith(TASK_DETAIL_PREFIX)) {
            val encodedId = route.removePrefix(TASK_DETAIL_PREFIX)
            if (encodedId.isBlank()) return false
            if (encodedId.contains('/') || encodedId.contains('?') || encodedId.contains('#')) {
                return false
            }
            return decodePathSegment(encodedId).isNotBlank()
        }
        return false
    }

    /**
     * Single precedence policy for incoming intents: canonical deep-link URI first,
     * then the validated [MainActivity.EXTRA_NAV_ROUTE] extra, then launcher-shortcut
     * actions. [resolveIntent] is the production entry point; the explicit-argument
     * form stays public so tests can pin the precedence rules.
     */
    fun resolvePendingRoute(
        dataUriString: String?,
        extraRoute: String?,
        shortcutAction: String?,
    ): String? {
        if (dataUriString != null) {
            return resolveUriString(dataUriString)
        }
        if (extraRoute != null) {
            return extraRoute.takeIf(::isAllowedPendingRoute)
        }
        return MainActivity.routeForShortcutAction(shortcutAction)
    }

    fun resolveIntent(intent: Intent?): String? {
        if (intent == null) return null
        return resolvePendingRoute(
            dataUriString = intent.data?.toString(),
            extraRoute = intent.getStringExtra(MainActivity.EXTRA_NAV_ROUTE),
            shortcutAction = intent.action,
        )
    }

    fun canonicalUriForRoute(route: String): String? = when {
        route == TopLevelDestination.Focus.route -> URI_FOCUS
        route == TopLevelDestination.Plan.route -> URI_PLAN
        route == TopLevelDestination.Dashboard.route -> URI_DASHBOARD
        route.startsWith(TASK_DETAIL_PREFIX) && isAllowedPendingRoute(route) ->
            "$SCHEME://$HOST_TASK/${route.removePrefix(TASK_DETAIL_PREFIX)}"
        else -> null
    }

    /**
     * Builds an explicit [MainActivity] intent carrying both the canonical deep-link URI
     * (giving each route a distinct `Intent.filterEquals` identity so PendingIntents never
     * collide across notifications or widgets) and [MainActivity.EXTRA_NAV_ROUTE].
     */
    fun buildAppRouteIntent(
        context: Context,
        route: String,
        flags: Int = Intent.FLAG_ACTIVITY_SINGLE_TOP,
    ): Intent {
        val canonicalUri = canonicalUriForRoute(route)
        return Intent(context, MainActivity::class.java).apply {
            if (canonicalUri != null) {
                action = Intent.ACTION_VIEW
                data = Uri.parse(canonicalUri)
            }
            putExtra(MainActivity.EXTRA_NAV_ROUTE, route)
            this.flags = flags
        }
    }

    private fun encodePathSegment(segment: String): String =
        URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun decodePathSegment(segment: String): String =
        URLDecoder.decode(segment.replace("+", "%2B"), StandardCharsets.UTF_8.name())
}
