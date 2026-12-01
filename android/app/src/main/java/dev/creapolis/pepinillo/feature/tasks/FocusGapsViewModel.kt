package dev.creapolis.pepinillo.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.di.IoDispatcher
import dev.creapolis.pepinillo.domain.tasks.FocusGap
import dev.creapolis.pepinillo.domain.tasks.FocusGaps
import dev.creapolis.pepinillo.platform.SystemCalendarReader
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * View-model for the «Dónde cabe foco hoy» card (issue #1031, UX Brief states):
 * Pro-only (S3 — free users never see the card and never touch the calendar),
 * permission-aware (S2 — a needs-permission state, refreshed on grant/deny),
 * fixture-backed gap computation on granted reads, and an honest error state
 * when the system provider fails. Hidden (no card, no pixels) everywhere else —
 * the card is an inventory of the day, never a teaser (Apple parity #992).
 */
@HiltViewModel
class FocusGapsViewModel @Inject constructor(
    private val featureGate: FeatureGate,
    private val calendarReader: SystemCalendarReader,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    sealed interface State {
        /** No card: not Pro, no usable gaps, or read came back empty. */
        data object Hidden : State

        /** Pro + no READ_CALENDAR (or denied): the compact connect-calendar card. */
        data object NeedsPermission : State

        /** At least one usable gap today. */
        data class Ready(val gaps: List<FocusGap>) : State

        /** The system calendar provider failed — compact card with a retry. */
        data object Error : State
    }

    private val _state = MutableStateFlow<State>(State.Hidden)
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        refresh()
    }

    /** Re-evaluates gating → permission → gaps. Cheap enough to call freely. */
    fun refresh() {
        // S3 + Brief A4: without Pepinillo+ we never request the permission and
        // never read the calendar — privacy before upsell.
        if (!featureGate.isPro) {
            _state.value = State.Hidden
            return
        }
        if (!calendarReader.hasReadPermission()) {
            _state.value = State.NeedsPermission
            return
        }
        viewModelScope.launch(ioDispatcher) {
            _state.value = try {
                val now = System.currentTimeMillis()
                val gaps = FocusGaps.computeGaps(
                    events = calendarReader.readDayEvents(now),
                    now = now,
                )
                if (gaps.isEmpty()) State.Hidden else State.Ready(gaps)
            } catch (e: Exception) {
                State.Error
            }
        }
    }

    /** Called from the permission launcher's result callback. */
    fun onPermissionResult(granted: Boolean) {
        refresh()
    }
}
