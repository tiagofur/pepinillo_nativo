package dev.creapolis.pepinillo.feature.tasks.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged

/**
 * Local editing buffer for a text field whose persisted value round-trips
 * through Room (write → Flow re-emission).
 *
 * Binding `OutlinedTextField.value` straight to the persisted value makes the
 * field lag one or more keystrokes behind: every keystroke is written
 * asynchronously and the Flow later re-emits an older string, which resets the
 * text and pushes the cursor before the character just typed (scrambled
 * letters while typing). The field must own its text while the user edits;
 * the persisted value only refreshes it while the field is not focused (e.g.
 * a sync from another device).
 */
internal class PersistedTextDraft(
    private val text: MutableState<String>,
    private val focused: MutableState<Boolean>,
    private val maxLength: Int,
) {
    val value: String get() = text.value

    val modifier: Modifier = Modifier.onFocusChanged { focused.value = it.isFocused }

    fun onValueChange(newValue: String, persist: (String) -> Unit) {
        val capped = newValue.take(maxLength)
        text.value = capped
        persist(capped)
    }
}

@Composable
internal fun rememberPersistedTextDraft(
    key: String,
    persisted: String,
    maxLength: Int,
): PersistedTextDraft {
    val text = rememberSaveable(key) { mutableStateOf(persisted) }
    val focused = remember(key) { mutableStateOf(false) }
    // Keyed on `persisted` only: re-running on blur would briefly restore a
    // stale value while the last keystroke's write is still in flight.
    LaunchedEffect(persisted) {
        if (!focused.value && text.value != persisted) text.value = persisted
    }
    return remember(key, maxLength) { PersistedTextDraft(text, focused, maxLength) }
}
