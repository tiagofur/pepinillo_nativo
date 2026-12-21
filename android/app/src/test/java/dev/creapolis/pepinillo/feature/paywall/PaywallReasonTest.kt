package dev.creapolis.pepinillo.feature.paywall

import org.junit.Assert.assertEquals
import org.junit.Test

class PaywallReasonTest {

    @Test
    fun `every reason survives the navigation route round trip (#1133)`() {
        PaywallReason.entries.forEach { reason ->
            val value = reason.route.substringAfter("${PaywallReason.ARG}=")
            assertEquals(reason, PaywallReason.fromRouteValue(value))
        }
    }

    @Test
    fun `a missing or unknown reason falls back to the general paywall`() {
        assertEquals(PaywallReason.General, PaywallReason.fromRouteValue(null))
        assertEquals(PaywallReason.General, PaywallReason.fromRouteValue("nope"))
    }
}
