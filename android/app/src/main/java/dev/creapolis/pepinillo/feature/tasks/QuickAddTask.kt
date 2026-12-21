package dev.creapolis.pepinillo.feature.tasks

import dev.creapolis.pepinillo.domain.tasks.DueDateEncoding
import dev.creapolis.pepinillo.domain.tasks.NaturalDateParser
import dev.creapolis.pepinillo.feature.tasks.model.MAX_TASK_TITLE_LENGTH
import dev.creapolis.pepinillo.feature.tasks.model.Task
import java.util.UUID

/** A task built from typed text, plus the date recognized in it (if any). */
internal data class QuickAddTask(val task: Task, val parsedDate: Long?)

/**
 * The one quick-add rule, shared by Plan and the onboarding first task (#1138).
 *
 * #994: a natural-language date typed at the END of the text replaces
 * [defaultPlannedDate], and the recognized span leaves the title. The legacy
 * `scheduledForToday` flag follows the EFFECTIVE date (iOS/web parity): a
 * future date never lands in «Hoy».
 */
internal fun quickAddTask(
    title: String,
    defaultPlannedDate: Long?,
    sortOrder: Int,
    now: Long = System.currentTimeMillis(),
): QuickAddTask {
    val trimmedTitle = title.trim()
    val parsed = NaturalDateParser.parse(trimmedTitle, now)
    val plannedDate = parsed.plannedDate ?: defaultPlannedDate
    val task = Task(
        id = UUID.randomUUID().toString(),
        title = parsed.title.ifBlank { trimmedTitle }.take(MAX_TASK_TITLE_LENGTH),
        scheduledForToday = plannedDate != null &&
            !DueDateEncoding.normalizedLocalDate(plannedDate)
                .after(DueDateEncoding.normalizedLocalDate(now)),
        plannedDate = plannedDate,
        dueDate = null,
        sortOrder = sortOrder,
    )
    return QuickAddTask(task, parsed.plannedDate)
}
