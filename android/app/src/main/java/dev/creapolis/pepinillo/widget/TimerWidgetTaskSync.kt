package dev.creapolis.pepinillo.widget

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.state.PreferencesGlanceStateDefinition
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.domain.timer.FocusEngine

/**
 * Keeps the task named on the timer widget equal to the one the engine will focus on.
 * The timer service only does this while it runs, so an idle widget said «No task»
 * and then started a session on a task the user could not see.
 */
object TimerWidgetTaskSync {

    suspend fun sync(context: Context, engine: FocusEngine, tasks: TaskRepository) {
        val taskId = engine.state.value.linkedTaskId
        val title = linkedTitle(taskId, tasks)
        var changed = false
        GlanceAppWidgetManager(context).getGlanceIds(FocusTimerWidget::class.java).forEach { glanceId ->
            updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
                changed = changed || prefs[FocusTimerWidgetKeys.LINKED_TASK_TITLE] != title
                withTask(prefs, taskId, title)
            }
        }
        if (changed) FocusTimerWidget().updateAll(context)
    }

    suspend fun linkedTitle(taskId: String?, tasks: TaskRepository): String? =
        taskId?.let { tasks.getTaskById(it)?.title }

    fun withTask(prefs: Preferences, taskId: String?, title: String?): Preferences =
        prefs.toMutablePreferences().apply {
            if (taskId != null && title != null) {
                this[FocusTimerWidgetKeys.LINKED_TASK] = taskId
                this[FocusTimerWidgetKeys.LINKED_TASK_TITLE] = title
            } else {
                remove(FocusTimerWidgetKeys.LINKED_TASK)
                remove(FocusTimerWidgetKeys.LINKED_TASK_TITLE)
            }
        }
}
