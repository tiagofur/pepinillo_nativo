package dev.creapolis.pepinillo.feature.tasks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.creapolis.pepinillo.core.billing.FeatureGate
import dev.creapolis.pepinillo.di.IoDispatcher
import dev.creapolis.pepinillo.domain.tasks.FocusGap
import dev.creapolis.pepinillo.domain.tasks.FocusGaps
import dev.creapolis.pepinillo.data.local.preferences.UserPreferencesRepository
import dev.creapolis.pepinillo.platform.SystemCalendarReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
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
    private val prefsRepo: UserPreferencesRepository,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ViewModel() {

    /**
     * The user's configured Time Block minutes — the card clamps each gap's
     * advertised duration to this (min(configured, gap, 480)) so the sheet
     * always names the duration that will actually start (UX Brief A3).
     */
    val timeBlockMinutes = prefsRepo.preferences
        .map { it.timeBlockMinutes }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 30)


    sealed interface State {
        /** No card: not Pro, no usable gaps, or read came back empty. */
        data object Hidden : State

        /** Pro + no READ_CALENDAR (or denied): the compact connect-calendar card. */
        data object NeedsPermission : State

        /** Access was just granted but today has no gap: say so once instead of vanishing. */
        data object ConnectedNoGaps : State

        /** At least one usable gap today. */
        data class Ready(val gaps: List<FocusGap>) : State

        /** The system calendar provider failed — compact card with a retry. */
        data object Error : State
    }

    private val _state = MutableStateFlow<State>(State.Hidden)
    val state: StateFlow<State> = _state.asStateFlow()

    // Round-1 dual review: an unserialized slow read could overwrite a fresh
    // Ready with a stale Error (and vice versa) — cancel-then-guard each read.
    private var refreshJob: Job? = null

    private var lastReadAt = 0L

    init {
        // Also when the subscription becomes known after the card, or changes.
        viewModelScope.launch {
            featureGate.subscriptionState
                .map { it.hasLocalPremium }
                .distinctUntilChanged()
                .collect { refresh() }
        }
    }

    /** Back on screen: gaps from hours ago are wrong, or the calendar was allowed in Settings. */
    fun refreshOnReturn() {
        // The permission dialog also pauses the screen; its result has just read the calendar.
        if (System.currentTimeMillis() - lastReadAt < RETURN_REFRESH_MILLIS) return
        refresh()
    }

    /** Re-evaluates gating → permission → gaps. Cheap enough to call freely. */
    fun refresh() = refresh(justConnected = false)

    private fun refresh(justConnected: Boolean) {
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
        lastReadAt = System.currentTimeMillis()
        refreshJob?.cancel()
        var job: Job? = null
        // Started only once refreshJob points at it: a read that ran first saw the
        // previous job there and dropped its own fresh result.
        job = viewModelScope.launch(ioDispatcher, CoroutineStart.LAZY) {
            _state.value = try {
                val now = System.currentTimeMillis()
                val events = calendarReader.readDayEvents(now)
                if (refreshJob !== job) return@launch // superseded by a newer read
                // null = provider failure (distinct from an honest empty day —
                // this is what makes the brief's error row reachable).
                val gaps = if (events == null) emptyList() else FocusGaps.computeGaps(events, now)
                if (events == null) State.Error
                else if (gaps.isNotEmpty()) State.Ready(gaps)
                else if (justConnected) State.ConnectedNoGaps else State.Hidden
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                State.Error
            }
        }
        refreshJob = job
        job.start()
    }

    /** Called from the permission launcher's result callback. */
    fun onPermissionResult(granted: Boolean) {
        refresh(justConnected = granted)
    }

    private companion object {
        const val RETURN_REFRESH_MILLIS = 5_000L
    }
}
