package dev.creapolis.pepinillo.platform

import dev.creapolis.pepinillo.domain.tasks.NaturalDateParser

/**
 * Share-sheet capture resolver (#1072 S4): turns `ACTION_SEND` text into the
 * quick-capture draft — a clean title plus, when the cross-platform
 * [NaturalDateParser] grammar recognizes a trailing date, a suggested planned
 * day (local-midnight epoch millis, the #991 plannedDate encoding).
 *
 * `EXTRA_TEXT` is the canonical payload; `EXTRA_SUBJECT` is the fallback some
 * share sources still send. Blank shares resolve to null (nothing to capture).
 */
object QuickCaptureResolver {

    data class Draft(val title: String, val plannedDate: Long?)

    fun resolve(sharedText: String?, sharedSubject: String?, nowMillis: Long): Draft? {
        val raw = sharedText?.trim()?.takeIf { it.isNotEmpty() }
            ?: sharedSubject?.trim()?.takeIf { it.isNotEmpty() }
            ?: return null
        val parsed = NaturalDateParser.parse(raw, nowMillis)
        return Draft(parsed.title, parsed.plannedDate)
    }
}
