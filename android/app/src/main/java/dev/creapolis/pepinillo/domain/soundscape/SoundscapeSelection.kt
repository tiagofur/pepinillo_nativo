package dev.creapolis.pepinillo.domain.soundscape

import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-wide soundscape choice shared by every [dev.creapolis.pepinillo.feature.focus.FocusViewModel].
 *
 * More than one FocusViewModel can be alive at once: the nav-graph Focus destination and the
 * activity-scoped one behind the PiP window (plus any saved back-stack entry). Each runs the
 * "play the selected soundscape while Running" collector on every engine tick. When each kept
 * its own copy of the selection, the instance that never saw the user's change re-started the
 * old soundscape within a tick, so switching sounds or picking "None" seemed to do nothing.
 * One shared selection keeps every instance in agreement.
 */
@Singleton
class SoundscapeSelection @Inject constructor() {
    /** Selected soundscape; null means "None". */
    val selected = MutableStateFlow<Soundscape?>(null)

    /** Session volume, 0.0–1.0. */
    val volume = MutableStateFlow(0.5f)

    /** True once the persisted choice was loaded, so a later ViewModel doesn't overwrite a newer pick. */
    @Volatile
    var restoredFromPreferences: Boolean = false
}
