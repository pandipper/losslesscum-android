package com.tazztone.losslesscut.ui.compose.dashboard

import android.os.Build
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tazztone.losslesscut.BuildConfig
import com.tazztone.losslesscut.data.SubtitleDownloadState
import com.tazztone.losslesscut.domain.model.EditStats
import com.tazztone.losslesscut.domain.model.SessionSummary
import com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry
import com.tazztone.losslesscut.R
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext





@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainDashboardScreen(
    recentSessions: List<SessionSummary>,
    snackbarHostState: SnackbarHostState,
    onLoadMedia: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onResumeSession: (SessionSummary) -> Unit,
    onRemoveSession: (SessionSummary) -> Unit,
    onPickFolder: () -> Unit = {},
    workingDirectoryName: String? = null,
    workingEntries: List<WorkingDirectoryEntry> = emptyList(),
    showMediaPicker: Boolean = false,
    onDismissMediaPicker: () -> Unit = {},
    onEntrySelected: (WorkingDirectoryEntry) -> Unit = {},
    onBrowseFiles: () -> Unit = {},
    onMatchSubtitles: () -> Unit = {},
    onOrganizeNames: () -> Unit = {},
    onDownloadSubtitles: () -> Unit = {},
    downloadState: SubtitleDownloadState = SubtitleDownloadState(),
    editStats: com.tazztone.losslesscut.domain.model.EditStats =
        com.tazztone.losslesscut.domain.model.EditStats(),
    onClearStats: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val backgroundBrush = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF10141E),
            Color(0xFF090B10),
            Color(0xFF050608)
        )
    )

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .background(backgroundBrush),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color(0xFF181E2C),
                            border = BorderStroke(1.dp, Color(0xFF263045))
                        ) {
                            Text(
                                text = BuildConfig.VERSION_NAME,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Medium
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = onOpenAbout,
                        modifier = Modifier.semantics {
                            contentDescription = "About LosslessCut"
                        }
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_info_24),
                            contentDescription = stringResource(R.string.about_title),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.semantics {
                            contentDescription = "Settings"
                        }
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_settings_24),
                            contentDescription = stringResource(R.string.settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(16.dp)
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isWideScreen = maxWidth >= 600.dp

            if (isWideScreen) {
                // Dual-pane layout for landscape/tablets
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        HeroActionCard(
                            onLoadMedia = onLoadMedia,
                            workingDirectoryName = workingDirectoryName,
                            onPickFolder = onPickFolder,
                            onMatchSubtitles = onMatchSubtitles,
                            onOrganizeNames = onOrganizeNames,
                            onDownloadSubtitles = onDownloadSubtitles,
                            downloadState = downloadState
                        )
                        EditStatsCard(stats = editStats, onClearStats = onClearStats)
                        SupportedFormatsFooter()
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                    ) {
                        if (recentSessions.isNotEmpty()) {
                            RecentSessionsHeader(count = recentSessions.size)
                            Spacer(modifier = Modifier.height(12.dp))
                            RecentSessionsList(
                                recentSessions = recentSessions,
                                onResumeSession = onResumeSession,
                                onRemoveSession = onRemoveSession,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            } else {
                // Single-pane scrollable column for phones
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    item(key = "hero_card") {
                        HeroActionCard(
                            onLoadMedia = onLoadMedia,
                            workingDirectoryName = workingDirectoryName,
                            onPickFolder = onPickFolder,
                            onMatchSubtitles = onMatchSubtitles,
                            onOrganizeNames = onOrganizeNames,
                            onDownloadSubtitles = onDownloadSubtitles,
                            downloadState = downloadState
                        )
                    }

                    item(key = "stats_card") {
                        EditStatsCard(stats = editStats, onClearStats = onClearStats)
                    }

                    item(key = "formats_explanation") {
                        SupportedFormatsFooter()
                    }

                    // Only show recent sessions if there is at least one session
                    if (recentSessions.isNotEmpty()) {
                        item(key = "recent_sessions_header") {
                            RecentSessionsHeader(count = recentSessions.size)
                        }

                        items(
                            items = recentSessions,
                            key = { it.uri }
                        ) { session ->
                            RecentSessionItem(
                                session = session,
                                onResume = { onResumeSession(session) },
                                onRemove = { onRemoveSession(session) }
                            )
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    if (showMediaPicker) {
        WorkingDirectorySheet(
            entries = workingEntries,
            directoryName = workingDirectoryName,
            onSelect = onEntrySelected,
            onBrowse = onBrowseFiles,
            onDismiss = onDismissMediaPicker
        )
    }
}

/**
 * Loads a small preview frame for one entry.
 *
 * Uses `ContentResolver.loadThumbnail`, which asks the provider for a cached frame instead of
 * decoding the whole file, and it is capped at the display size so a 4K source does not allocate a
 * full-resolution bitmap for a 56dp cell. Decoding happens off the main thread; a failure falls
 * back to a neutral placeholder rather than an empty hole.
 */
@Composable
private fun EntryThumbnail(uri: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val targetPx = with(LocalDensity.current) { 112.dp.roundToPx() }
    val imageState = produceState<ImageBitmap?>(initialValue = null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                // loadThumbnail is the only API that asks the provider for an already-downscaled
                // frame; it needs a target Size. Older platforms lack it, so they simply show the
                // placeholder instead of decoding a full-resolution bitmap for a 56dp cell.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@runCatching null
                val parsed = android.net.Uri.parse(uri)
                val bitmap = context.contentResolver.loadThumbnail(
                    parsed,
                    android.util.Size(targetPx, targetPx),
                    null
                )
                bitmap.asImageBitmap()
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier.background(Color(0xFF1E2536)),
        contentAlignment = Alignment.Center
    ) {
        val preview = imageState.value
        if (preview != null) {
            Image(
                bitmap = preview,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_video_placeholder_24),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/**
 * Plain text list of the working directory's contents.
 *
 * Deliberately not the system picker: that one costs a folder navigation per import.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkingDirectorySheet(
    entries: List<WorkingDirectoryEntry>,
    directoryName: String?,
    onSelect: (WorkingDirectoryEntry) -> Unit,
    onBrowse: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF131722)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = directoryName?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.working_dir_choose),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(12.dp))

            val media = entries.filter { it.kind != WorkingDirectoryEntry.Kind.SUBTITLE }
            if (media.isEmpty()) {
                Text(
                    text = stringResource(R.string.working_dir_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(modifier = Modifier.weight(1f, fill = false)) {
                    items(items = media, key = { it.uri }) { entry ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(entry) },
                            color = Color.Transparent
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // A name alone is not enough to tell two takes apart; a frame from
                                // the clip is. Weighted so the text keeps the remaining width.
                                EntryThumbnail(
                                    uri = entry.uri,
                                    modifier = Modifier
                                        .size(56.dp, 40.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.displayName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = formatEntryMeta(entry),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = Color(0xFF1E2536))
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onBrowse) {
                Text(stringResource(R.string.working_dir_browse))
            }
        }
    }
}

private fun formatEntryMeta(entry: WorkingDirectoryEntry): String {
    val sizeMb = entry.sizeBytes / (1024.0 * 1024.0)
    val size = if (entry.sizeBytes > 0) String.format(Locale.ROOT, "%.1f MB", sizeMb) else ""
    val kind = when (entry.kind) {
        WorkingDirectoryEntry.Kind.VIDEO -> "video"
        WorkingDirectoryEntry.Kind.AUDIO -> "audio"
        WorkingDirectoryEntry.Kind.SUBTITLE -> "srt"
    }
    return listOf(kind, size).filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
private fun HeroActionCard(
    onLoadMedia: () -> Unit,
    workingDirectoryName: String? = null,
    onPickFolder: () -> Unit = {},
    onMatchSubtitles: () -> Unit = {},
    onOrganizeNames: () -> Unit = {},
    onDownloadSubtitles: () -> Unit = {},
    downloadState: SubtitleDownloadState = SubtitleDownloadState(),
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val cardBackground = Color(0xFF131722).copy(alpha = 0.9f)
    val borderBrush = Brush.linearGradient(
        colors = listOf(
            primaryColor.copy(alpha = 0.4f),
            primaryColor.copy(alpha = 0.08f),
            Color(0xFF222838)
        )
    )

    Card(
        modifier = modifier
            .fillMaxWidth()
            .shadow(12.dp, RoundedCornerShape(22.dp), spotColor = primaryColor.copy(alpha = 0.15f)),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = cardBackground),
        border = BorderStroke(1.dp, borderBrush)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.load_media_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 21.sp,
                    letterSpacing = 0.3.sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.load_media_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = onLoadMedia,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = primaryColor,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                elevation = ButtonDefaults.buttonElevation(
                    defaultElevation = 4.dp,
                    pressedElevation = 1.dp
                )
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_add_24),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.load_media),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold
                    )
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Working directory: granted once, then every import reads it directly instead of
            // reopening the system picker.
            TextButton(onClick = onPickFolder) {
                Text(
                    text = if (workingDirectoryName.isNullOrBlank()) {
                        stringResource(R.string.working_dir_choose)
                    } else {
                        stringResource(R.string.working_dir_current, workingDirectoryName)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onOrganizeNames,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(R.string.organize_names_entry),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onDownloadSubtitles,
                    enabled = !downloadState.running,
                    modifier = Modifier.weight(1.2f)
                ) {
                    Text(
                        text = if (downloadState.running) {
                            stringResource(
                                R.string.download_subtitles_running,
                                downloadState.completed,
                                downloadState.total
                            )
                        } else {
                            stringResource(R.string.download_subtitles_entry)
                        },
                        style = if (downloadState.running) {
                            MaterialTheme.typography.labelSmall
                        } else {
                            MaterialTheme.typography.bodySmall
                        },
                        color = if (downloadState.running) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(
                    onClick = onMatchSubtitles,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(R.string.subtitle_match_entry),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Dashboard statistics: three per-session averages and three lifetime totals.
 *
 * There are no charts here any more. The kept-ratio histogram, the recent-segments trend, the
 * source-length ranking and the hourly strip all described distributions of past sessions rather
 * than the work itself, and the card is read for a quick answer to "how much have I cut". The
 * lifetime numbers answer that directly: time kept out of the output, storage not written, and the
 * number of editing steps that went into it.
 *
 * The reset control is the circular-arrow icon in the header. It is long-press only, deliberately:
 * clearing the history is destructive and unrecoverable, and a single tap in the corner of a stats
 * card is exactly the kind of target a thumb hits by accident.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EditStatsCard(
    stats: com.tazztone.losslesscut.domain.model.EditStats,
    onClearStats: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF111520).copy(alpha = 0.85f),
        border = BorderStroke(1.dp, Color(0xFF1E2536))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.stats_session_count, stats.sessionCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // Always present, even with no data: the icon is the only place the reset lives,
                // and having it appear and disappear would be worse than having it do nothing.
                Icon(
                    painter = painterResource(id = R.drawable.ic_remux_24),
                    contentDescription = stringResource(R.string.stats_clear_data),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onClearStats()
                            }
                        )
                        .padding(4.dp)
                )
            }

            if (stats.sessionCount == 0) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.stats_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Per-session averages. All three are visible at once; the old version hid two of them
            // behind filter chips, which meant the dashboard usually showed nothing useful until
            // the user started tapping.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatFigure(
                    value = String.format(Locale.ROOT, "%.1f", stats.averageSegments),
                    caption = stringResource(R.string.stats_segments_caption),
                    modifier = Modifier.weight(1f)
                )
                StatFigure(
                    value = "${(stats.averageKeptRatio * 100).toInt()}%",
                    caption = stringResource(R.string.stats_kept_caption),
                    modifier = Modifier.weight(1f)
                )
                StatFigure(
                    value = formatEditDuration(stats.averageEditingMs),
                    caption = stringResource(R.string.stats_duration_caption),
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = Color(0xFF1E2536))
            Spacer(modifier = Modifier.height(14.dp))

            // Lifetime totals. Summed over every recorded session, not averaged: "you have cut
            // 3 hours out of your footage" only means something as a running total.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatFigure(
                    value = formatSavedDuration(stats.totalTrimmedMs),
                    caption = stringResource(R.string.stats_time_saved_caption),
                    modifier = Modifier.weight(1f)
                )
                StatFigure(
                    value = formatSavedBytes(stats.totalBytesSaved),
                    caption = stringResource(R.string.stats_storage_saved_caption),
                    modifier = Modifier.weight(1f)
                )
                StatFigure(
                    value = stringResource(R.string.stats_operations_value, stats.totalOperations),
                    caption = stringResource(R.string.stats_operations_caption),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * Formats a cumulative trimmed duration as minutes, or hours and minutes past an hour.
 *
 * Minutes are the unit because that is the scale the number lives at: single seconds of removed
 * footage are noise next to the seconds of source, and a value under a minute would read as "0".
 */
@Composable
private fun formatSavedDuration(ms: Long): String {
    val totalMinutes = ms / 60_000L
    return if (totalMinutes < 60L) {
        stringResource(R.string.stats_time_saved_value, totalMinutes.toInt())
    } else {
        stringResource(
            R.string.stats_time_saved_value_hours,
            (totalMinutes / 60).toInt(),
            (totalMinutes % 60).toInt()
        )
    }
}

/**
 * Formats a cumulative byte saving as GB past a gigabyte and MB below it.
 *
 * A single decimal place: at tens of gigabytes the second decimal is noise, and at a few hundred
 * megabytes one decimal is what distinguishes 0.3 GB from 0.4 GB.
 */
@Composable
private fun formatSavedBytes(bytes: Long): String {
    val gb = bytes / 1024.0 / 1024.0 / 1024.0
    return if (gb >= 1.0) {
        stringResource(R.string.stats_storage_saved_value, String.format(Locale.ROOT, "%.1f", gb))
    } else {
        val mb = bytes / 1024.0 / 1024.0
        stringResource(
            R.string.stats_storage_saved_value_mb,
            String.format(Locale.ROOT, "%.0f", mb)
        )
    }
}

@Composable
private fun StatFigure(value: String, caption: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1
        )
        Text(
            text = caption,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2
        )
    }
}

private fun formatEditDuration(ms: Long): String {
    val totalMinutes = ms / 60_000L
    return when {
        totalMinutes < 1L -> "<1 mins"
        totalMinutes < 60L -> "$totalMinutes mins"
        else -> "${totalMinutes / 60} h ${totalMinutes % 60} mins"
    }
}

@Composable
private fun SupportedFormatsFooter(
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF111520).copy(alpha = 0.8f),
        border = BorderStroke(1.dp, Color(0xFF1E2536))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_info_24),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Text(
                text = stringResource(R.string.supported_formats_explanation),
                style = MaterialTheme.typography.bodySmall.copy(
                    lineHeight = 18.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RecentSessionsHeader(
    count: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.recent_sessions),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )

            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
            ) {
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun RecentSessionsList(
    recentSessions: List<SessionSummary>,
    onResumeSession: (SessionSummary) -> Unit,
    onRemoveSession: (SessionSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(
            items = recentSessions,
            key = { it.uri }
        ) { session ->
            RecentSessionItem(
                session = session,
                onResume = { onResumeSession(session) },
                onRemove = { onRemoveSession(session) }
            )
        }
    }
}

@Composable
private fun RecentSessionItem(
    session: SessionSummary,
    onResume: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val relativeTime = remember(session.updatedAtEpochMs) {
        DateUtils.getRelativeTimeSpanString(
            session.updatedAtEpochMs,
            System.currentTimeMillis(),
            DateUtils.MINUTE_IN_MILLIS
        ).toString()
    }
    val sessionContentDescription = stringResource(
        R.string.resume_session_description,
        session.fileName
    )

    Card(
        onClick = onResume,
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = sessionContentDescription
            },
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = Color(0xFF131722)
        ),
        border = BorderStroke(1.dp, Color(0xFF222838))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Play Icon Badge
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(primaryColor.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_play_24),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = primaryColor
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = session.fileName,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = pluralStringResource(
                        R.plurals.recent_session_meta,
                        session.clipCount,
                        session.clipCount,
                        relativeTime
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            IconButton(
                onClick = onRemove,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_delete_24),
                    contentDescription = stringResource(R.string.remove_session),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}



