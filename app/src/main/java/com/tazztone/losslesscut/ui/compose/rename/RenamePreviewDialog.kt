package com.tazztone.losslesscut.ui.compose.rename

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.domain.model.VideoRenameCandidate
import com.tazztone.losslesscut.viewmodel.RenameUiState

/**
 * Preview and confirmation dialog for the home screen's "organize names" action.
 *
 * The list is selected by default, except for rows whose target name is already taken. Those rows
 * stay visible, grayed out, with a "name already exists" label so the user can see why they were
 * skipped.
 */
@Composable
fun RenamePreviewDialog(
    state: RenameUiState,
    onToggle: (String) -> Unit,
    onToggleAll: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = { if (!state.scanning && !state.running) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .heightIn(max = 640.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.organize_names_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onDismiss,
                        enabled = !state.scanning && !state.running
                    ) {
                        Text(stringResource(R.string.close))
                    }
                }

                when {
                    state.scanning -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text(stringResource(R.string.organize_names_scanning))
                        }
                    }

                    state.items.isEmpty() -> {
                        Text(
                            text = stringResource(R.string.organize_names_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    }

                    else -> {
                        val selectable = state.items.filterNot { it.blocked }.map { it.uri }
                        val allSelected = selectable.isNotEmpty() &&
                            state.selected.containsAll(selectable)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                onClick = onToggleAll,
                                enabled = !state.running && selectable.isNotEmpty()
                            ) {
                                Text(
                                    text = if (allSelected) {
                                        stringResource(R.string.organize_names_clear_all)
                                    } else {
                                        stringResource(R.string.organize_names_select_all)
                                    }
                                )
                            }
                        }
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                        ) {
                            items(state.items, key = { it.uri }) { item ->
                                RenameRow(
                                    item = item,
                                    selected = item.uri in state.selected,
                                    enabled = !state.running,
                                    onToggle = { onToggle(item.uri) }
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (state.running) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Button(
                                onClick = onConfirm,
                                enabled = !state.running && state.selected.isNotEmpty()
                            ) {
                                Text(stringResource(R.string.organize_names_confirm))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameRow(
    item: VideoRenameCandidate,
    selected: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    val textColor = if (item.blocked) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled && !item.blocked, onClick = onToggle)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = selected && !item.blocked,
            onCheckedChange = { onToggle() },
            enabled = enabled && !item.blocked
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.sourceName,
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = " → ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = item.targetName,
                    style = MaterialTheme.typography.bodySmall,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            if (item.blocked) {
                Text(
                    text = stringResource(R.string.organize_names_blocked),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
