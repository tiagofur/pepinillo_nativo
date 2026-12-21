package dev.creapolis.pepinillo.feature.paywall

import androidx.annotation.StringRes
import dev.creapolis.pepinillo.R

/**
 * Why the paywall opened (#1133). The header names the cause instead of a
 * generic pitch, so a new user understands what they hit and what stays free.
 */
enum class PaywallReason(
    val routeValue: String,
    @StringRes val titleRes: Int,
    @StringRes val subtitleRes: Int,
) {
    General("general", R.string.paywall_title, R.string.paywall_subtitle),
    FocusMode("focus_mode", R.string.paywall_reason_mode_title, R.string.paywall_reason_mode_subtitle),
    TaskLimit("task_limit", R.string.paywall_reason_tasks_title, R.string.paywall_reason_tasks_subtitle),
    Reviews("reviews", R.string.paywall_reason_reviews_title, R.string.paywall_reason_reviews_subtitle),
    AiReport("ai_report", R.string.paywall_reason_ai_title, R.string.paywall_reason_ai_subtitle),
    ;

    /** Navigation route that opens the paywall for this reason. */
    val route: String get() = "$ROUTE_BASE?$ARG=$routeValue"

    companion object {
        const val ROUTE_BASE = "paywall"
        const val ARG = "reason"
        const val ROUTE_PATTERN = "$ROUTE_BASE?$ARG={$ARG}"

        fun fromRouteValue(value: String?): PaywallReason =
            entries.firstOrNull { it.routeValue == value } ?: General
    }
}
