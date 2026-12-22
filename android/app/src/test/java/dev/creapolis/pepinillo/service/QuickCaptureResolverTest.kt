package dev.creapolis.pepinillo.service

import dev.creapolis.pepinillo.platform.QuickCaptureResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * RED→GREEN tests for the share-sheet capture resolver (issue #1072 S4):
 * `ACTION_SEND` text lands in the quick-capture sheet with a clean title and,
 * when [dev.creapolis.pepinillo.domain.tasks.NaturalDateParser] recognizes a
 * trailing date, a suggested planned day. Same cross-platform grammar as the
 * web/iOS resolvers (contracts/fixtures/natural-date-cases-994.json).
 *
 * Package note: this class lives under `service/` because the issue's allowed
 * test surfaces list only `appfunctions/`, `service/` and `widget/` — the unit
 * under test is `platform.QuickCaptureResolver`; relocate together with
 * [dev.creapolis.pepinillo.platform.DeepLinkRouter]'s test when the surfaces
 * next expand (documented follow-up from PRs #1090/#1092).
 */
class QuickCaptureResolverTest {

    private fun nowMillis(): Long = System.currentTimeMillis()

    private fun isoDay(millis: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return "%04d-%02d-%02d".format(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
    }

    @Test
    fun `the issue's example strips the date and suggests friday`() {
        val draft = QuickCaptureResolver.resolve(
            sharedText = "Enviar informe el viernes",
            sharedSubject = null,
            nowMillis = nowMillis(),
        )

        assertNotNull(draft)
        assertEquals("Enviar informe", draft!!.title)
        assertNotNull(draft.plannedDate)
        val cal = Calendar.getInstance().apply { timeInMillis = draft.plannedDate!! }
        assertTrue(cal.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY)
    }

    @Test
    fun `text without a date keeps the full text with no suggestion`() {
        val draft = QuickCaptureResolver.resolve(
            sharedText = "Comprar avena",
            sharedSubject = null,
            nowMillis = nowMillis(),
        )

        assertEquals("Comprar avena", draft!!.title)
        assertNull(draft.plannedDate)
    }

    @Test
    fun `date-only text falls back to the whole text as title`() {
        // NaturalDateParser refuses matches that would empty the title.
        val draft = QuickCaptureResolver.resolve(
            sharedText = "viernes",
            sharedSubject = null,
            nowMillis = nowMillis(),
        )

        assertEquals("viernes", draft!!.title)
        assertNull(draft.plannedDate)
    }

    @Test
    fun `morning-of-day phrase is not a date`() {
        val draft = QuickCaptureResolver.resolve(
            sharedText = "Café de la mañana",
            sharedSubject = null,
            nowMillis = nowMillis(),
        )

        assertEquals("Café de la mañana", draft!!.title)
        assertNull(draft.plannedDate)
    }

    @Test
    fun `tomorrow phrase resolves to tomorrow`() {
        val tomorrow = Calendar.getInstance().apply {
            timeInMillis = nowMillis()
            add(Calendar.DAY_OF_YEAR, 1)
        }
        val draft = QuickCaptureResolver.resolve(
            sharedText = "Llamar al dentista mañana",
            sharedSubject = null,
            nowMillis = nowMillis(),
        )

        assertEquals("Llamar al dentista", draft!!.title)
        assertEquals(isoDay(tomorrow.timeInMillis), isoDay(draft.plannedDate!!))
    }

    @Test
    fun `iso date is unambiguous`() {
        val draft = QuickCaptureResolver.resolve(
            sharedText = "Entregar impuestos 2026-03-15",
            sharedSubject = null,
            nowMillis = nowMillis(),
        )

        assertEquals("Entregar impuestos", draft!!.title)
        assertEquals("2026-03-15", isoDay(draft.plannedDate!!))
    }

    @Test
    fun `blank or whitespace-only shares resolve to null`() {
        assertNull(QuickCaptureResolver.resolve(null, null, nowMillis()))
        assertNull(QuickCaptureResolver.resolve("", null, nowMillis()))
        assertNull(QuickCaptureResolver.resolve("   ", null, nowMillis()))
    }

    @Test
    fun `subject is the fallback when EXTRA_TEXT is missing`() {
        val draft = QuickCaptureResolver.resolve(
            sharedText = null,
            sharedSubject = "Revisar contrato",
            nowMillis = nowMillis(),
        )

        assertEquals("Revisar contrato", draft!!.title)
        assertNull(draft.plannedDate)
    }

    @Test
    fun `EXTRA_TEXT wins over subject`() {
        val draft = QuickCaptureResolver.resolve(
            sharedText = "Texto principal",
            sharedSubject = "Asunto",
            nowMillis = nowMillis(),
        )

        assertEquals("Texto principal", draft!!.title)
    }

    @Test
    fun `trailing punctuation does not leak into the title`() {
        val draft = QuickCaptureResolver.resolve(
            sharedText = "Enviar informe el viernes.",
            sharedSubject = null,
            nowMillis = nowMillis(),
        )

        assertEquals("Enviar informe", draft!!.title)
        assertNotNull(draft.plannedDate)
    }

    // ── save-time precedence (round-1 dual review: typed dates never lost) ──

    @Test
    fun `a typed date wins over the chip suggestion`() {
        val suggested = 1_700_000_000_000L
        val planned = QuickCaptureResolver.resolveSavePlannedDate(
            editedTitle = "Enviar informe el viernes",
            suggestedDate = suggested,
            includeSuggested = true,
            nowMillis = nowMillis(),
        )

        assertNotNull(planned)
        val cal = Calendar.getInstance().apply { timeInMillis = planned!! }
        assertEquals(Calendar.FRIDAY, cal.get(Calendar.DAY_OF_WEEK))
    }

    @Test
    fun `a typed date applies even when the chip was turned off`() {
        val planned = QuickCaptureResolver.resolveSavePlannedDate(
            editedTitle = "Comprar avena el viernes",
            suggestedDate = null,
            includeSuggested = false,
            nowMillis = nowMillis(),
        )

        assertNotNull(planned)
        val cal = Calendar.getInstance().apply { timeInMillis = planned!! }
        assertEquals(Calendar.FRIDAY, cal.get(Calendar.DAY_OF_WEEK))
    }

    @Test
    fun `chip on with no typed date applies the suggestion`() {
        val suggested = 1_700_000_000_000L
        val planned = QuickCaptureResolver.resolveSavePlannedDate(
            editedTitle = "Enviar informe",
            suggestedDate = suggested,
            includeSuggested = true,
            nowMillis = nowMillis(),
        )

        assertEquals(suggested, planned)
    }

    @Test
    fun `chip off with no typed date yields no planned day`() {
        val planned = QuickCaptureResolver.resolveSavePlannedDate(
            editedTitle = "Comprar avena",
            suggestedDate = 1_700_000_000_000L,
            includeSuggested = false,
            nowMillis = nowMillis(),
        )

        assertNull(planned)
    }

    @Test
    fun `saved title strips a newly typed date phrase`() {
        assertEquals(
            "Comprar avena",
            QuickCaptureResolver.resolveSaveTitle("Comprar avena el viernes", nowMillis()),
        )
        assertEquals(
            "Comprar avena",
            QuickCaptureResolver.resolveSaveTitle("Comprar avena", nowMillis()),
        )
    }

    @Test
    fun `a new task starts blank and planned for today`() {
        val now = nowMillis()
        val draft = QuickCaptureResolver.newTaskDraft(now)
        assertEquals("", draft.title)
        assertEquals(dev.creapolis.pepinillo.domain.tasks.TaskPlanning.plannedDay(now), draft.plannedDate)
    }
}
