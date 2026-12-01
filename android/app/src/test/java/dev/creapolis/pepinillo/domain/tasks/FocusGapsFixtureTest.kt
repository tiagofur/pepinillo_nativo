package dev.creapolis.pepinillo.domain.tasks

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * Issue #1031 (S1): the «Huecos de hoy» engine asserted against the shared
 * case table versioned in the repo (contracts/fixtures/focus-gaps-cases-992.json)
 * — the same file the iOS suite decodes (and the web suite will, sister issue),
 * closing the #992 Apple-round parity in Android. fixedNow is built in the
 * LOCAL timezone of the test runner from the fixture components (2026-11-27 is
 * a Friday); events and expected gaps are minute offsets from the start of
 * that fixed day.
 */
class FocusGapsFixtureTest {

    @Serializable
    private data class FixedNow(
        val year: Int,
        val month: Int,
        val day: Int,
        val hour: Int,
        val minute: Int,
    )

    private val repoRoot: File by lazy {
        generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
            .firstOrNull { it.resolve("contracts/fixtures/focus-gaps-cases-992.json").exists() }
            ?: error("Could not locate focus-gaps fixture from ${System.getProperty("user.dir")}")
    }

    private val fixture = Json.parseToJsonElement(
        repoRoot.resolve("contracts/fixtures/focus-gaps-cases-992.json").readText(),
    ).jsonObject

    private fun fixedNowMillis(): Long {
        val now = Json.decodeFromJsonElement(FixedNow.serializer(), fixture["fixedNow"]!!.jsonObject)
        return GregorianCalendar().apply {
            clear()
            set(now.year, now.month - 1, now.day, now.hour, now.minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun startOfFixedDay(): Long = GregorianCalendar().apply {
        timeInMillis = fixedNowMillis()
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    @Test
    fun `every shared case matches the android engine`() {
        val cases = fixture["cases"]!!.jsonArray
        val now = fixedNowMillis()
        val dayStart = startOfFixedDay()
        // The shared table owns the knobs too (round-1 review P2): the iOS
        // harness passes minimumGapMinutes/maxShown from the fixture — Android
        // must honor them the same way or a future fixture edit diverges.
        val minimumGapMinutes = fixture["minimumGapMinutes"]!!.jsonPrimitive.int
        val maxShown = fixture["maxShown"]!!.jsonPrimitive.int
        var ran = 0

        for (case in cases) {
            val obj = case.jsonObject
            val name = obj["name"]!!.jsonPrimitive.content
            val events = obj["events"]!!.jsonArray.map { e ->
                val eo = e.jsonObject
                DayEvent(
                    start = dayStart + eo["startMin"]!!.jsonPrimitive.int * 60_000L,
                    end = dayStart + eo["endMin"]!!.jsonPrimitive.int * 60_000L,
                    isAllDay = eo["isAllDay"]?.jsonPrimitive?.booleanOrNull ?: false,
                )
            }
            val expected = obj["expectedGaps"]!!.jsonArray.map { g ->
                val go = g.jsonObject
                (go["startMin"]!!.jsonPrimitive.int * 60_000L) to (go["endMin"]!!.jsonPrimitive.int * 60_000L)
            }

            val gaps = FocusGaps.computeGaps(
                events = events,
                now = now,
                minimumGapMinutes = minimumGapMinutes,
                maxShown = maxShown,
            )
            // The engine returns absolute epochs; the fixture speaks in minute
            // offsets from the start of the fixed day — convert for comparison.
            assertEquals(
                "case '$name' gap starts",
                expected.map { it.first },
                gaps.map { it.start - dayStart },
            )
            assertEquals(
                "case '$name' gap ends",
                expected.map { it.second },
                gaps.map { it.end - dayStart },
            )
            ran++
        }
        assertEquals(16, ran)
    }

    @Test
    fun `duration minutes floor below a full minute`() {
        val now = fixedNowMillis()
        // A 25:59.999 gap between two busy blocks floors to 25 usable minutes
        // and survives; a card would display the floored duration.
        val gaps = FocusGaps.computeGaps(
            events = listOf(
                DayEvent(start = now, end = now + 30 * 60_000L),
                DayEvent(start = now + 55 * 60_000L + 59_999L, end = now + 60 * 60_000L),
            ),
            now = now,
        )
        assertEquals(1, gaps.size)
        assertEquals(25, gaps[0].durationMinutes)
    }
}
