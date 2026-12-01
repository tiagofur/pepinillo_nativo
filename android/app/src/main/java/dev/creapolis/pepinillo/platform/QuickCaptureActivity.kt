package dev.creapolis.pepinillo.platform

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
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
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dagger.hilt.android.AndroidEntryPoint
import dev.creapolis.pepinillo.MainActivity
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.appfunctions.CreateTaskFunction
import dev.creapolis.pepinillo.ui.theme.PepinilloTheme
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

        if (intent?.action != Intent.ACTION_SEND) {
            finish()
            return
        }

        val draft = QuickCaptureResolver.resolve(
            sharedText = intent.getStringExtra(Intent.EXTRA_TEXT),
            sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
            nowMillis = System.currentTimeMillis(),
        )
        if (draft == null) {
            finish()
            return
        }

        setContent {
            PepinilloTheme {
                QuickCaptureDialog(
                    initialTitle = draft.title,
                    suggestedDate = draft.plannedDate,
                    onSave = { title, includeDate ->
                        // Re-parse the (possibly edited) title so a date typed
                        // by the user still resolves, mirroring in-app quick add.
                        val parsed = QuickCaptureResolver.resolve(title, null, System.currentTimeMillis())
                        createTaskFunction.invoke(
                            title = parsed?.title ?: title,
                            notes = null,
                            plannedDate = if (includeDate) {
                                parsed?.plannedDate ?: suggestedDate()
                            } else {
                                null
                            },
                        )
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

    private fun suggestedDate(): Long? {
        val draft = QuickCaptureResolver.resolve(
            sharedText = intent.getStringExtra(Intent.EXTRA_TEXT),
            sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT),
            nowMillis = System.currentTimeMillis(),
        ) ?: return null
        return draft.plannedDate
    }
}

@Composable
private fun QuickCaptureDialog(
    initialTitle: String,
    suggestedDate: Long?,
    onSave: suspend (String, Boolean) -> dev.creapolis.pepinillo.appfunctions.CreateTaskFunction.Result,
    onDismiss: () -> Unit,
    onOpenApp: () -> Unit,
    onSaved: () -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var includeDate by remember { mutableStateOf(suggestedDate != null) }
    var saving by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()

    val dateText = remember(suggestedDate) {
        suggestedDate?.let {
            SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(it))
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.quick_capture_title),
                    style = MaterialTheme.typography.titleMedium,
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        errorMessage = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.quick_capture_task_label)) },
                )

                if (suggestedDate != null && dateText != null) {
                    AssistChip(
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
                        modifier = Modifier.semantics {
                            contentDescription = if (includeDate) {
                                "Date suggested: $dateText, tap to remove"
                            } else {
                                "Date suggestion removed, tap to add $dateText"
                            }
                        },
                    )
                }

                errorMessage?.let { message ->
                    Text(
                        text = stringResource(message),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedButton(onClick = onOpenApp, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.quick_capture_open_app))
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
                                when (onSave(title, includeDate)) {
                                    is dev.creapolis.pepinillo.appfunctions.CreateTaskFunction.Result.Created -> {
                                        onSaved()
                                    }
                                    is dev.creapolis.pepinillo.appfunctions.CreateTaskFunction.Result.Rejected ->
                                        errorMessage = R.string.quick_capture_limit_reached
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
