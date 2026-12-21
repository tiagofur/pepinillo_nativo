package dev.creapolis.pepinillo.feature.onboarding

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.data.repository.TaskRepository
import dev.creapolis.pepinillo.domain.tasks.TaskPlanning
import dev.creapolis.pepinillo.domain.timer.FocusEngine
import dev.creapolis.pepinillo.feature.focus.FocusMode
import dev.creapolis.pepinillo.feature.tasks.quickAddTask
import dev.creapolis.pepinillo.service.DailyReminderScheduler
import dev.creapolis.pepinillo.widget.WidgetTaskStateManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Onboarding steps, same script as iOS (`OnboardingStep` in OnboardingFlow.swift). */
enum class OnboardingStep { Welcome, FirstTask, Mode, Reminder }

/** What the user chose before entering the app. */
data class OnboardingResult(
    val mode: FocusMode = FocusMode.Pomodoro,
    val firstTaskTitle: String = "",
    val enableReminder: Boolean = false,
)

@HiltViewModel
class OnboardingViewModel @Inject constructor(
    private val taskRepository: TaskRepository,
    private val featureGate: FeatureGate,
    private val focusEngine: FocusEngine,
    private val prefsRepo: UserPreferencesRepository,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private var isFinishing = false

    fun saveStep(page: Int) {
        viewModelScope.launch { prefsRepo.updateOnboardingPage(page) }
    }

    /** Kept across launches so closing the app mid-onboarding doesn't lose the task. */
    fun saveTaskTitle(title: String) {
        viewModelScope.launch { prefsRepo.updateOnboardingTaskTitle(title) }
    }

    /**
     * Applies the choices, then calls [onFinished]. Everything is written before
     * leaving: Focus reads the default mode and the linked task as it opens.
     */
    fun finish(result: OnboardingResult, onFinished: () -> Unit) {
        if (isFinishing) return
        isFinishing = true
        viewModelScope.launch {
            // Pomodoro is already the default; writing it would mark the setting
            // as changed and override the synced one on sign-in.
            if (result.mode != FocusMode.Pomodoro && featureGate.canUseMode(result.mode)) {
                prefsRepo.updateDefaultMode(result.mode.name)
            }
            createFirstTask(result.firstTaskTitle)
            if (result.enableReminder) {
                prefsRepo.updateDailyReminderEnabled(true)
                val prefs = prefsRepo.preferences.first()
                DailyReminderScheduler.schedule(context, prefs.dailyReminderHour, prefs.dailyReminderMinute)
            }
            prefsRepo.completeOnboarding()
            onFinished()
        }
    }

    /** Regular quick add for «Hoy», linked so Focus opens ready to start it. */
    private suspend fun createFirstTask(title: String) {
        if (title.isBlank()) return
        if (!featureGate.canAddTask(taskRepository.getActiveCount().first())) return
        val sortOrder = (taskRepository.getAllTasks().first().maxOfOrNull { it.sortOrder } ?: -1) + 1
        val task = quickAddTask(title, TaskPlanning.plannedDay(), sortOrder).task
        taskRepository.addTask(task).onSuccess {
            focusEngine.linkTask(task.id)
            WidgetTaskStateManager.updateLinkedTaskId(context, task.id)
        }
    }
}
