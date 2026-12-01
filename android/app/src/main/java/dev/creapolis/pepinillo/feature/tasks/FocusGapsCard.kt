package dev.creapolis.pepinillo.feature.tasks

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.creapolis.pepinillo.R
import dev.creapolis.pepinillo.domain.tasks.FocusGap
import dev.creapolis.pepinillo.feature.tasks.model.Task
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * «Dónde cabe foco hoy» (issue #1031, UX Brief): renders NOTHING unless the
 * user is Pepinillo+ with granted calendar access and at least one usable gap
 * — an honest inventory of the day, never a teaser (Apple parity #992).
 * Permission-denied renders the compact connect-calendar line; provider
 * failures render a retry line. A chip opens the task picker sheet; choosing
 * a task launches a Time Block with it linked (gap-clamping is a documented
 * follow-up — the sheet shows the duration that will actually start).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FocusGapsCard(
    tasks: List<Task>,
    onLaunchTimeBlock: (String) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: FocusGapsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Local copy: delegated properties cannot smart-cast in `when` branches.
    val current = state
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.onPermissionResult(granted)
    }

    when (current) {
        FocusGapsViewModel.State.Hidden -> Unit

        FocusGapsViewModel.State.NeedsPermission -> Card(
            modifier = modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
            ),
            shape = MaterialTheme.shapes.medium,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Event,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.focus_gaps_header),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    permissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                }) {
                    Text(
                        text = stringResource(R.string.focus_gaps_connect),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        FocusGapsViewModel.State.Error -> Card(
            modifier = modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
            ),
            shape = MaterialTheme.shapes.medium,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.focus_gaps_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = viewModel::refresh) {
                    Text(
                        text = stringResource(R.string.focus_gaps_retry),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }

        is FocusGapsViewModel.State.Ready -> {
            val gaps = current.gaps
            var sheetGap by remember { mutableStateOf<FocusGap?>(null) }

            Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.focus_gaps_header),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(gaps, key = { it.start }) { gap ->
                        GapChip(gap = gap, onClick = { sheetGap = gap })
                    }
                }
            }

            sheetGap?.let { gap ->
                ModalBottomSheet(onDismissRequest = { sheetGap = null }) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(
                            text = stringResource(
                                R.string.focus_gaps_sheet_title,
                                formatGapRange(gap),
                                formatGapDuration(gap),
                            ),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        tasks.take(8).forEach { task ->
                            TextButton(onClick = {
                                sheetGap = null
                                onLaunchTimeBlock(task.id)
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    text = task.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GapChip(gap: FocusGap, onClick: () -> Unit) {
    val range = formatGapRange(gap)
    val duration = formatGapDuration(gap)
    val description = stringResource(R.string.focus_gaps_chip_cd, range, duration)
    AssistChip(
        onClick = onClick,
        leadingIcon = {
            Icon(
                imageVector = Icons.Rounded.Event,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        },
        label = { Text(stringResource(R.string.focus_gaps_chip_label, range, duration)) },
        modifier = Modifier.semantics { contentDescription = description },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    )
}

private fun formatGapRange(gap: FocusGap): String {
    val format = SimpleDateFormat("HH:mm", Locale.getDefault())
    return "${format.format(Date(gap.start))}–${format.format(Date(gap.end))}"
}

private fun formatGapDuration(gap: FocusGap): String = "${gap.durationMinutes} min"
