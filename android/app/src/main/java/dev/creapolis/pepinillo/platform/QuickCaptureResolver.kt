package dev.creapolis.pepinillo.platform

import dev.creapolis.pepinillo.domain.tasks.NaturalDateParser
import dev.creapolis.pepinillo.domain.tasks.TaskPlanning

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

    /** A blank task started from the widget or the launcher shortcut: planned for today. */
    fun newTaskDraft(nowMillis: Long): Draft = Draft(title = "", plannedDate = TaskPlanning.plannedDay(nowMillis))

    /**
     * Save-time precedence for the planned date (#1072 S4, round-1 dual review):
     * a date the user typed into the title ALWAYS wins — it must never be
     * silently stripped from the saved text without applying its day. The chip
     * governs only the date suggested from the ORIGINAL shared text: chip on +
     * nothing typed → suggestion applies; chip off + nothing typed → no date.
     */
    fun resolveSavePlannedDate(
        editedTitle: String,
        suggestedDate: Long?,
        includeSuggested: Boolean,
        nowMillis: Long,
    ): Long? {
        val parsed = resolve(editedTitle, null, nowMillis)
        return parsed?.plannedDate ?: suggestedDate?.takeIf { includeSuggested }
    }

    /** The cleaned title persisted on save (date phrases stripped, mirrors in-app quick add). */
    fun resolveSaveTitle(editedTitle: String, nowMillis: Long): String =
        resolve(editedTitle, null, nowMillis)?.title ?: editedTitle
}
