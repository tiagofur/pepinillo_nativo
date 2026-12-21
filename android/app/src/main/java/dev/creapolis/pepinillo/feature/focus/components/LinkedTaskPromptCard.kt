package dev.creapolis.pepinillo.feature.focus.components

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.feature.focus.LinkedTaskPrompt
import dev.creapolis.pepinillo.ui.theme.PepinilloShapeTokens

/**
 * "Did you finish the task?" (#1137): at the top of the journal sheet, or on
 * the Focus screen when no journal opens. Completed, it turns into a
 * confirmation with Undo.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LinkedTaskPromptCard(
    prompt: LinkedTaskPrompt,
    onComplete: () -> Unit,
    onKeepGoing: () -> Unit,
    onUndo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val questionFocus = remember { FocusRequester() }
    LaunchedEffect(prompt.taskId) { runCatching { questionFocus.requestFocus() } }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(PepinilloShapeTokens.card)
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val textColor = MaterialTheme.colorScheme.onSecondaryContainer
        if (prompt.isCompleted) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.task_prompt_completed, prompt.title),
                    style = MaterialTheme.typography.titleSmall,
                    color = textColor,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (prompt.canUndo) {
                    TextButton(onClick = onUndo) { Text(stringResource(R.string.btn_undo)) }
                }
            }
        } else {
            Text(
                text = stringResource(R.string.task_prompt_question, prompt.title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = textColor,
                modifier = Modifier
                    .focusRequester(questionFocus)
                    .focusable()
                    .semantics {
                        heading()
                        liveRegion = LiveRegionMode.Polite
                    },
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val completeLabel = stringResource(R.string.cd_complete_named_task, prompt.title)
                Button(
                    onClick = onComplete,
                    modifier = Modifier.semantics { contentDescription = completeLabel },
                ) { Text(stringResource(R.string.task_prompt_complete)) }
                OutlinedButton(onClick = onKeepGoing) { Text(stringResource(R.string.task_prompt_keep_going)) }
            }
        }
    }
}
