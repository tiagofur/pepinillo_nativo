package dev.creapolis.pepinillo.platform

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dagger.hilt.android.AndroidEntryPoint
import dev.creapolis.pepinillo.MainActivity
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.appfunctions.CreateTaskFunction
import dev.creapolis.pepinillo.ui.localization.localizedDateFormat
import dev.creapolis.pepinillo.ui.theme.PepinilloTheme
import kotlinx.coroutines.launch
import java.util.Date
import javax.inject.Inject

/**
 * Share-sheet quick capture (#1072 S4): `ACTION_SEND` text/plain lands here
 * as a translucent dialog over the sharing app — the Android counterpart of
 * macOS/iOS Quick Capture. The text pre-fills the title; a trailing date
 * recognized by [dev.creapolis.pepinillo.domain.tasks.NaturalDateParser]
 * becomes a toggleable suggested planned-day chip. Saving routes through
 * [CreateTaskFunction] so the free-tier gate, length caps and sort order are
 * the app's own rules — never duplicated.
 */
@AndroidEntryPoint
class QuickCaptureActivity : ComponentActivity() {

    @Inject lateinit var createTaskFunction: CreateTaskFunction

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
        )

        val isNewTask = intent?.action == ACTION_NEW_TASK
        val draft = resolveDraft()
        if (draft == null) {
            finish()
            return
        }

        setContent {
            PepinilloTheme {
                QuickCaptureDialog(
                    heading = stringResource(if (isNewTask) R.string.btn_new_task else R.string.quick_capture_title),
                    initialTitle = draft.title,
                    suggestedDate = draft.plannedDate,
                    onSave = { title, includeSuggested ->
                        // Save-time precedence (round-1 dual review): a date the
                        // user typed into the title always wins — QuickCapture-
                        // Resolver never drops it silently; the chip governs only
                        // the date suggested from the ORIGINAL shared text.
                        val saveTitle = QuickCaptureResolver.resolveSaveTitle(title, System.currentTimeMillis())
                        val savePlanned = QuickCaptureResolver.resolveSavePlannedDate(
                            editedTitle = title,
                            suggestedDate = draft.plannedDate,
                            includeSuggested = includeSuggested,
                            nowMillis = System.currentTimeMillis(),
                        )
                        createTaskFunction.invoke(
                            title = saveTitle,
                            notes = null,
                            plannedDate = savePlanned,
                        ).also { result ->
                            // The dialog closes on save; without this nothing says it worked.
                            if (result is CreateTaskFunction.Result.Created) {
                                Toast.makeText(
                                    this,
                                    if (savePlanned == null) R.string.msg_task_added_to_inbox else R.string.msg_task_added,
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    },
                    onDismiss = { finish() },
                    onOpenApp = {
                        startActivity(
                            Intent(this, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                        finish()
                    },
                    onSaved = { finish() },
                )
            }
        }
    }

    private fun resolveDraft(): QuickCaptureResolver.Draft? = when (intent?.action) {
        ACTION_NEW_TASK -> QuickCaptureResolver.newTaskDraft(System.currentTimeMillis())
        Intent.ACTION_SEND -> QuickCaptureResolver.resolve(
            sharedText = intent.getStringExtra(Intent.EXTRA_TEXT),
            sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
            nowMillis = System.currentTimeMillis(),
        )
        else -> null
    }

    companion object {
        /** Same value as the static shortcut in res/xml/shortcuts.xml. */
        const val ACTION_NEW_TASK = "dev.creapolis.pepinillo.action.NEW_TASK"

        fun newTaskIntent(context: Context): Intent =
            Intent(context, QuickCaptureActivity::class.java)
                .setAction(ACTION_NEW_TASK)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

@Composable
private fun QuickCaptureDialog(
    heading: String,
    initialTitle: String,
    suggestedDate: Long?,
    onSave: suspend (String, Boolean) -> dev.creapolis.pepinillo.appfunctions.CreateTaskFunction.Result,
    onDismiss: () -> Unit,
    onOpenApp: () -> Unit,
    onSaved: () -> Unit,
) {
    // Saveable: the activity has no configChanges, so rotation recreates it —
    // the user's edited title and chip decision must survive (app convention).
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var includeDate by rememberSaveable { mutableStateOf(suggestedDate != null) }
    var saving by remember { mutableStateOf(false) }
    var errorMessageRes by remember { mutableStateOf<Int?>(null) }
    // Only the free-tier cap routes to the upgrade path; storage failures keep
    // the dialog open with the text intact and no paid-upgrade call to action.
    var showUpgradePath by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val titleFocus = remember { FocusRequester() }

    val dateText = remember(suggestedDate) {
        suggestedDate?.let {
            localizedDateFormat("EEEdMMM").format(Date(it))
        }
    }
    // The chip label shows the ORIGINAL suggestion; if the user types a
    // different date into the title, that typed date wins on save — the
    // resolver's precedence is the authoritative contract (round-1 review).
    val chipDescription = if (includeDate && dateText != null) {
        stringResource(R.string.quick_capture_cd_date_on, dateText)
    } else if (dateText != null) {
        stringResource(R.string.quick_capture_cd_date_off, dateText)
    } else null

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = heading,
                    style = MaterialTheme.typography.titleMedium,
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        errorMessageRes = null
                        showUpgradePath = false
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(titleFocus),
                    singleLine = true,
                    label = { Text(stringResource(R.string.quick_capture_task_label)) },
                )

                // A blank task needs typing first; shared text is usually fine as it is.
                // The keyboard only answers once the dialog window has focus.
                val windowFocused = LocalWindowInfo.current.isWindowFocused
                val keyboard = LocalSoftwareKeyboardController.current
                LaunchedEffect(windowFocused) {
                    if (windowFocused && initialTitle.isBlank()) {
                        titleFocus.requestFocus()
                        keyboard?.show()
                    }
                }

                if (suggestedDate != null && dateText != null) {
                    InputChip(
                        selected = includeDate,
                        onClick = { includeDate = !includeDate },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Event,
                                contentDescription = null,
                                modifier = Modifier.height(18.dp).width(18.dp),
                            )
                        },
                        label = {
                            Text(
                                text = if (includeDate) {
                                    stringResource(R.string.quick_capture_date_on, dateText)
                                } else {
                                    stringResource(R.string.quick_capture_date_off, dateText)
                                },
                            )
                        },
                        trailingIcon = if (includeDate) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    modifier = Modifier.height(18.dp).width(18.dp),
                                )
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.semantics {
                            chipDescription?.let { contentDescription = it }
                        },
                    )
                }

                errorMessageRes?.let { message ->
                    Text(
                        text = stringResource(message),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (showUpgradePath) {
                        OutlinedButton(onClick = onOpenApp, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.quick_capture_open_app))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                ) {
                    OutlinedButton(onClick = onDismiss) {
                        Text(stringResource(R.string.quick_capture_cancel))
                    }
                    Button(
                        enabled = !saving && title.isNotBlank(),
                        onClick = {
                            saving = true
                            scope.launch {
                                when (val result = onSave(title, includeDate)) {
                                    is dev.creapolis.pepinillo.appfunctions.CreateTaskFunction.Result.Created -> {
                                        onSaved()
                                    }
                                    is dev.creapolis.pepinillo.appfunctions.CreateTaskFunction.Result.Rejected ->
                                        when (result.reason) {
                                            dev.creapolis.pepinillo.appfunctions.CreateTaskFunction.RejectionReason.FREE_TIER_LIMIT -> {
                                                errorMessageRes = R.string.quick_capture_limit_reached
                                                showUpgradePath = true
                                            }
                                            else -> {
                                                // BLANK_TITLE is unreachable (Save disabled on
                                                // blank); STORAGE_ERROR is a local write failure —
                                                // no paid-upgrade call to action for it.
                                                errorMessageRes = R.string.quick_capture_save_failed
                                                showUpgradePath = false
                                            }
                                        }
                                }
                                saving = false
                            }
                        },
                    ) {
                        Text(stringResource(R.string.quick_capture_save))
                    }
                }
            }
        }
    }
}
