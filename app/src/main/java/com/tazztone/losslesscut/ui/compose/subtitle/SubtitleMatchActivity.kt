package com.tazztone.losslesscut.ui.compose.subtitle

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.domain.model.SubtitleNumberMatch
import com.tazztone.losslesscut.domain.model.SubtitlePair
import com.tazztone.losslesscut.ui.compose.theme.LosslessCutTheme
import com.tazztone.losslesscut.viewmodel.SubtitleMatchUiState
import com.tazztone.losslesscut.viewmodel.SubtitleMatchViewModel
import dagger.hilt.android.AndroidEntryPoint

/**
 * Full-screen confirmation screen for batch subtitle matching.
 *
 * The activity is locked to landscape in the manifest because the two file names plus the arrow
 * are too wide for a portrait phone. The matched number is highlighted in both names.
 */
@AndroidEntryPoint
class SubtitleMatchActivity : ComponentActivity() {

    private val viewModel: SubtitleMatchViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by viewModel.state.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { viewModel.startScanIfNeeded() }
            LaunchedEffect(state.writtenCount) {
                val count = state.writtenCount ?: return@LaunchedEffect
                val message = when {
                    state.failed -> getString(R.string.subtitle_match_failed)
                    state.moveFailedCount > 0 -> getString(R.string.subtitle_match_done, count) +
                        "\n" + getString(R.string.subtitle_match_move_failed, state.moveFailedCount)
                    else -> getString(R.string.subtitle_match_done, count)
                }
                Toast.makeText(this@SubtitleMatchActivity, message, Toast.LENGTH_SHORT).show()
                finish()
            }
            BackHandler(enabled = state.writing) {}
            LosslessCutTheme {
                SubtitleMatchContent(
                    state = state,
                    onTogglePair = viewModel::togglePair,
                    onToggleAll = viewModel::toggleAll,
                    onConfirm = viewModel::confirm,
                    onClose = { if (!state.writing) finish() }
                )
            }
        }
    }
}

@Composable
private fun SubtitleMatchContent(
    state: SubtitleMatchUiState,
    onTogglePair: (Int) -> Unit,
    onToggleAll: () -> Unit,
    onConfirm: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.subtitle_match_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onClose, enabled = !state.writing) {
                    Text(stringResource(R.string.subtitle_match_close))
                }
            }

            when {
                state.scanning -> Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.subtitle_match_scanning),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                state.pairs.isEmpty() -> Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.subtitle_match_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                else -> {
                    val allSelected = state.selected.size == state.pairs.size
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onToggleAll, enabled = !state.writing) {
                            Text(
                                stringResource(
                                    if (allSelected) R.string.subtitle_match_clear_all
                                    else R.string.subtitle_match_select_all
                                )
                            )
                        }
                    }

                    LazyColumn(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        itemsIndexed(state.pairs) { index, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !state.writing) { onTogglePair(index) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = index in state.selected,
                                    onCheckedChange = { onTogglePair(index) },
                                    enabled = !state.writing
                                )
                                Text(
                                    text = pairText(pair),
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider(color = Color(0xFF1E2536))
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.writing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = stringResource(R.string.subtitle_match_running),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        Button(
                            onClick = onConfirm,
                            enabled = state.selected.isNotEmpty() && !state.writing
                        ) {
                            Text(stringResource(R.string.subtitle_match_confirm))
                        }
                    }
                }
            }
        }
    }
}

private fun pairText(pair: SubtitlePair): AnnotatedString = buildAnnotatedString {
    appendHighlighted(pair.clip.displayName, pair.clip.numberMatch)
    append("  ←  ")
    appendHighlighted(pair.subtitle.displayName, pair.subtitle.numberMatch)
}

private fun AnnotatedString.Builder.appendHighlighted(
    name: String,
    match: SubtitleNumberMatch
) {
    val start = match.startIndex.coerceIn(0, name.length)
    val end = match.endIndexExclusive.coerceIn(start, name.length)
    append(name.substring(0, start))
    withStyle(SpanStyle(color = Color(0xFFFF5252), fontWeight = FontWeight.Bold)) {
        append(name.substring(start, end))
    }
    append(name.substring(end))
}
