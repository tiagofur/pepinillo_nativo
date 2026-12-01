package dev.creapolis.pepinillo.service

import dev.creapolis.pepinillo.platform.SystemCalendarReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression contract for the CalendarContract.Instances URI (issue #1031,
 * round-1 review P1): the AOSP provider registers only
 * `instances/when/{begin}/{end}` — `queryInternal` reads the begin/end range
 * as path segments 2 and 3 unconditionally, so a bare CONTENT_URI throws
 * `IllegalArgumentException` on device and a catch-all would mask it as
 * "no events" forever. The reader must ALWAYS build the 4-segment URI.
 *
 * Package note: the unit under test is `platform.SystemCalendarReader`; this
 * lives under `service/` because the issue's test surfaces constrain test
 * dirs (same rationale as DeepLinkRouter/QuickCapture tests) — relocate with
 * the surfaces amendment.
 */
class SystemCalendarReaderUriTest {

    @Test
    fun `instances URI carries the begin and end range as path segments`() {
        val uri = SystemCalendarReader.dayInstancesUriString(1000L, 2000L)

        assertEquals(
            "content://com.android.calendar/instances/when/1000/2000",
            uri,
        )
    }

    @Test
    fun `instances URI keeps the when prefix the provider matcher expects`() {
        val segments = SystemCalendarReader
            .dayInstancesUriString(1_796_364_000_000L, 1_796_372_400_000L)
            .removePrefix("content://com.android.calendar/")
            .split('/')

        assertEquals("instances", segments[0])
        assertEquals("when", segments[1])
        assertEquals("1796364000000", segments[2])
        assertEquals("1796372400000", segments[3])
        assertTrue("the range must be 2 path segments after when", segments.size == 4)
    }
}
