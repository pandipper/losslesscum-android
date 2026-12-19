package com.tazztone.losslesscut.ui

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.data.SubtitleDownloadManager
import com.tazztone.losslesscut.domain.model.HashUtils
import com.tazztone.losslesscut.domain.model.SessionSummary
import com.tazztone.losslesscut.domain.usecase.SessionUseCase
import com.tazztone.losslesscut.ui.compose.dashboard.MainDashboardScreen
import com.tazztone.losslesscut.ui.compose.rename.RenamePreviewDialog
import com.tazztone.losslesscut.ui.compose.settings.SettingsBottomSheetDialogFragment
import com.tazztone.losslesscut.ui.compose.theme.LosslessCutTheme
import com.tazztone.losslesscut.viewmodel.RenameViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class MainActivity : BaseActivity() {

    @Inject
    lateinit var sessionUseCase: SessionUseCase

    @Inject
    lateinit var workingDirectoryStore: com.tazztone.losslesscut.data.WorkingDirectoryStore

    @Inject
    lateinit var editStatsStore: com.tazztone.losslesscut.data.EditStatsStore

    @Inject
    lateinit var subtitleDownloadManager: SubtitleDownloadManager

    private val renameViewModel: RenameViewModel by viewModels()

    private var recentSessions by mutableStateOf<List<SessionSummary>>(emptyList())

    /** Files under the chosen working directory; empty until the user grants one. */
    private var workingEntries by mutableStateOf<List<com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry>>(emptyList())
    private var workingDirectoryName by mutableStateOf<String?>(null)
    private var showMediaPicker by mutableStateOf(false)
    private var editStats by mutableStateOf(com.tazztone.losslesscut.domain.model.EditStats())

    private val snackbarHostState = SnackbarHostState()
    private var pendingDeleteJob: Job? = null

    /**
     * Grants the working directory once. The grant is persisted, so subsequent imports read the
     * folder directly instead of reopening the system picker.
     *
     * The grant also creates and adopts the two managed sub-folders. A SAF tree grant is recursive,
     * so `output/` and `archive/` created inside the granted folder need no further permission —
     * which removes the two extra folder pickers the user previously had to go through before the
     * first export.
     */
    private val selectFolderLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri == null) return@registerForActivityResult
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                contentResolver.takePersistableUriPermission(uri, takeFlags)
            }
            workingDirectoryStore.setTreeUri(uri)
            workingDirectoryStore.setDisplayName(
                androidx.documentfile.provider.DocumentFile.fromTreeUri(this, uri)?.name
            )
            lifecycleScope.launch {
                provisionManagedFolders(uri)
                refreshWorkingDirectory()
            }
        }

    /**
     * Creates `output/` and `archive/` inside the granted folder and adopts them, so the export
     * and archive targets are valid without a second picker.
     *
     * `announce = false` is the silent repair path taken at startup: the user did not just do
     * anything, so a toast would be noise. Failures there are logged, and Settings still shows the
     * folder as unset so the manual picker stays reachable.
     */
    private suspend fun provisionManagedFolders(treeUri: Uri, announce: Boolean = true) {
        val result = workingDirectoryStore.provisionManagedFolders(treeUri)
        result.outputUri?.let { workingDirectoryStore.adoptOutputFolder(it) }
        result.archiveUri?.let { workingDirectoryStore.adoptArchiveFolder(it, result.archiveName) }

        if (!announce) {
            Log.i(
                "MainActivity",
                "Managed folders: output=${result.outputUri != null}, archive=${result.archiveUri != null}"
            )
            return
        }

        when {
            result.isComplete -> Toast.makeText(
                this,
                getString(
                    R.string.managed_folders_ready,
                    result.outputName ?: com.tazztone.losslesscut.data.WorkingDirectoryStore.OUTPUT_DIR_NAME,
                    result.archiveName ?: com.tazztone.losslesscut.data.WorkingDirectoryStore.ARCHIVE_DIR_NAME
                ),
                Toast.LENGTH_SHORT
            ).show()

            result.outputUri != null || result.archiveUri != null -> Toast.makeText(
                this,
                R.string.managed_folders_partial,
                Toast.LENGTH_LONG
            ).show()

            else -> Toast.makeText(
                this,
                R.string.managed_folders_failed,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private val singleMediaLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null && isValidUri(uri)) {
                navigateToEditingScreen(listOf(uri))
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        applyHomeOrientation()

        setContent {
            val accentColorName by preferences.accentColorFlow.collectAsStateWithLifecycle(
                initialValue = preferences.getAccentColorSync()
            )
            val downloadState by subtitleDownloadManager.state.collectAsStateWithLifecycle()
            val renameState by renameViewModel.state.collectAsStateWithLifecycle()

            LosslessCutTheme(accentColorName = accentColorName) {
                MainDashboardScreen(
                    recentSessions = recentSessions,
                    snackbarHostState = snackbarHostState,
                    onLoadMedia = ::onLoadMediaClicked,
                    onPickFolder = { selectFolderLauncher.launch(null) },
                    workingDirectoryName = workingDirectoryName,
                    workingEntries = workingEntries,
                    showMediaPicker = showMediaPicker,
                    onDismissMediaPicker = { showMediaPicker = false },
                    onEntrySelected = { entry -> openEntry(entry) },
                    onBrowseFiles = { singleMediaLauncher.launch(arrayOf("video/*", "audio/*")) },
                    onMatchSubtitles = ::showSubtitleMatch,
                    onOrganizeNames = ::showOrganizeNames,
                    onDownloadSubtitles = ::startSubtitleDownload,
                    downloadState = downloadState,
                    editStats = editStats,
                    onClearStats = ::confirmClearStats,
                    onOpenSettings = ::showSettingsDialog,
                    onOpenAbout = ::showAboutDialog,
                    onResumeSession = ::resumeSession,
                    onRemoveSession = ::removeSession
                )
                if (renameState.visible) {
                    RenamePreviewDialog(
                        state = renameState,
                        onToggle = renameViewModel::toggle,
                        onToggleAll = renameViewModel::toggleAll,
                        onConfirm = renameViewModel::confirm,
                        onDismiss = { renameViewModel.close() }
                    )
                }
                LaunchedEffect(renameState.visible) {
                    if (!renameState.visible && renameState.items.isNotEmpty()) {
                        refreshWorkingDirectory()
                    }
                }
            }
        }

        lifecycleScope.launch {
            subtitleDownloadManager.state
                .map { it.finished to it.added }
                .distinctUntilChanged()
                .collect { (finished, added) ->
                    if (finished) {
                        Toast.makeText(
                            this@MainActivity,
                            getString(R.string.download_subtitles_done, added),
                            Toast.LENGTH_SHORT
                        ).show()
                        subtitleDownloadManager.acknowledgeCompletion()
                    }
                }
        }

        workingDirectoryName = workingDirectoryStore.getDisplayName()
        refreshWorkingDirectory()
        refreshEditStats()

        repairManagedFoldersIfNeeded()

        loadRecentSessions()
        handleIncomingIntent(intent)
    }

    /**
     * Re-creates and re-adopts the managed sub-folders when the export target has gone missing.
     *
     * This has to run on every start, not only inside the folder-grant callback. The grant callback
     * fires once, when the user picks the folder; anyone who had already granted a working
     * directory before this feature existed never went through it again, so `output/` was never
     * created and `customOutputUri` stayed null — which silently kept the export on the old
     * MediaStore default (`Movies/LosslessCut`) and made the whole working-folder feature look
     * broken. Running it here repairs that on the first launch after an upgrade.
     *
     * Skipped when no working directory is granted (there is nothing to put the folders in), and
     * skipped when the user deliberately chose a custom output folder by hand — that choice must
     * not be overwritten on every launch.
     */
    private fun repairManagedFoldersIfNeeded() {
        val treeUri = workingDirectoryStore.getTreeUri() ?: return
        lifecycleScope.launch {
            val outputUri = preferences.customOutputUriFlow.first()
            if (outputUri == null) {
                provisionManagedFolders(treeUri, announce = false)
            }
            refreshWorkingDirectory()
        }
    }

    /**
     * Keeps the dashboard portrait while system auto-rotate is off.
     *
     * The editor forces its own orientation, and on some devices that leaves the system's user
     * rotation in landscape after the editor closes. With auto-rotate on the dashboard follows the
     * system; with it off the dashboard returns to portrait.
     */
    private fun applyHomeOrientation() {
        val autoRotate = Settings.System.getInt(
            contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            0
        ) == 1
        val target = if (autoRotate) {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        if (requestedOrientation != target) {
            requestedOrientation = target
        }
    }

    override fun onResume() {
        super.onResume()
        applyHomeOrientation()
        loadRecentSessions()
        refreshEditStats()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent) {
        val action = intent.action

        if (Intent.ACTION_SEND_MULTIPLE == action) {
            val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
            }
            val validUris = uris?.filter { isValidUri(it) }
            if (!validUris.isNullOrEmpty()) {
                Log.d("IncomingIntent", "Received ${validUris.size} valid media item(s)")
                navigateToEditingScreen(validUris)
            }
        } else if (Intent.ACTION_SEND == action || Intent.ACTION_VIEW == action) {
            val uri = if (Intent.ACTION_SEND == action) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            } else {
                intent.data
            }

            if (isValidUri(uri)) {
                Log.d("IncomingIntent", "Received media URI from ${uri?.authority}")
                navigateToEditingScreen(listOf(uri!!))
            }
        }
    }

    private fun isValidUri(uri: Uri?): Boolean {
        if (uri == null) return false

        return when (uri.scheme) {
            "content" -> isValidContentUri(uri)
            else -> {
                Log.w("Security", "Blocked non-SAF URI with scheme: ${uri.scheme}")
                false
            }
        }
    }

    private fun isValidContentUri(uri: Uri): Boolean {
        val authority = uri.authority
        if (authority == packageName) {
            Log.w("Security", "Blocked URI with internal authority: $authority")
            return false
        }
        return try {
            val type = contentResolver.getType(uri)
            if (type != null && !type.startsWith("video/") && !type.startsWith("audio/")) {
                Log.w("Security", "Blocked non-media content URI from authority: $authority")
                return false
            }
            contentResolver.openFileDescriptor(uri, "r")?.use { true } == true
        } catch (e: java.io.FileNotFoundException) {
            Log.w("Security", "Content URI is not readable from authority: $authority", e)
            false
        } catch (e: SecurityException) {
            Log.w("Security", "No read permission for content URI from authority: $authority", e)
            false
        }
    }

    private fun showAboutDialog() {
        val message = getString(R.string.about_message, com.tazztone.losslesscut.BuildConfig.VERSION_NAME)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.about_title)
            .setMessage(android.text.Html.fromHtml(message, android.text.Html.FROM_HTML_MODE_COMPACT))
            .setPositiveButton(R.string.ok, null)
            .show()
    }

    private fun showSettingsDialog() {
        SettingsBottomSheetDialogFragment().show(supportFragmentManager, "settings_bottom_sheet")
    }

    private fun showSubtitleMatch() {
        if (workingDirectoryStore.getTreeUri() == null) {
            selectFolderLauncher.launch(null)
            return
        }
        startActivity(Intent(this, com.tazztone.losslesscut.ui.compose.subtitle.SubtitleMatchActivity::class.java))
    }

    private fun showOrganizeNames() {
        if (workingDirectoryStore.getTreeUri() == null) {
            selectFolderLauncher.launch(null)
            return
        }
        renameViewModel.open()
    }

    private fun startSubtitleDownload() {
        if (workingDirectoryStore.getTreeUri() == null) {
            selectFolderLauncher.launch(null)
            return
        }
        subtitleDownloadManager.start()
    }

    private fun refreshEditStats() {
        lifecycleScope.launch {
            editStats = editStatsStore.loadStats()
        }
    }

    /**
     * Asks before wiping the statistics.
     *
     * The long press already made the intent deliberate, but the action is irreversible and there
     * is no backup of the log, so one confirmation is the difference between "I meant this" and a
     * thumb resting on the corner of the card.
     */
    private fun confirmClearStats() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.stats_clear_confirm_title)
            .setMessage(R.string.stats_clear_confirm_message)
            .setPositiveButton(R.string.stats_clear_data) { _, _ -> clearEditStats() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun clearEditStats() {
        lifecycleScope.launch {
            editStatsStore.clear()
            refreshEditStats()
            Toast.makeText(this@MainActivity, R.string.stats_cleared, Toast.LENGTH_SHORT).show()
        }
    }

    private fun refreshWorkingDirectory() {
        lifecycleScope.launch {
            workingEntries = workingDirectoryStore.listEntries()
            workingDirectoryName = workingDirectoryStore.getDisplayName()
        }
    }

    /**
     * The hero button opens the in-app list when a working directory is set, and falls back to the
     * folder grant when there is none — so a first-time user is never stuck on an empty list.
     */
    private fun onLoadMediaClicked() {
        if (workingDirectoryStore.getTreeUri() == null) {
            selectFolderLauncher.launch(null)
        } else {
            refreshWorkingDirectory()
            showMediaPicker = true
        }
    }

    private fun openEntry(entry: com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry) {
        if (entry.kind == com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry.Kind.SUBTITLE) {
            Toast.makeText(this, R.string.error_open_file, Toast.LENGTH_SHORT).show()
            return
        }
        showMediaPicker = false
        val uri = Uri.parse(entry.uri)
        persistReadPermission(uri)
        navigateToEditingScreen(listOf(uri))
    }

    private fun selectMedia() {
        Log.d("MediaSelection", "Launching working-directory picker")
        onLoadMediaClicked()
    }

    private fun navigateToEditingScreen(
        mediaUris: List<Uri>,
        resumeSession: Boolean = false,
        sessionId: String = java.util.UUID.randomUUID().toString()
    ) {
        mediaUris.forEach(::persistReadPermission)
        Log.d("Navigation", "Navigating ${mediaUris.size} media item(s) to unified editor")
        val intent = Intent(this, VideoEditingActivity::class.java).apply {
            setPackage(packageName)
            putParcelableArrayListExtra(VideoEditingActivity.EXTRA_VIDEO_URIS, ArrayList(mediaUris))
            putExtra(VideoEditingActivity.EXTRA_RESUME_SESSION, resumeSession)
            putExtra(VideoEditingActivity.EXTRA_SESSION_ID, sessionId)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

            if (mediaUris.isNotEmpty()) {
                clipData = android.content.ClipData.newRawUri("Media", mediaUris[0])
                for (i in 1 until mediaUris.size) {
                    clipData?.addItem(android.content.ClipData.Item(mediaUris[i]))
                }
            }
        }
        startActivity(intent)
    }

    private fun persistReadPermission(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Some providers grant only a temporary read permission; resume will validate it later.
        }
    }

    private fun loadRecentSessions() {
        lifecycleScope.launch {
            recentSessions = sessionUseCase.listSavedSessions()
        }
    }

    private fun resumeSession(session: SessionSummary) {
        val uri = Uri.parse(session.uri)
        val sessionId = session.sessionId.ifEmpty { HashUtils.sha256(session.uri) }
        if (isValidUri(uri)) {
            persistReadPermission(uri)
        }
        navigateToEditingScreen(listOf(uri), resumeSession = true, sessionId = sessionId)
    }

    private fun removeSession(session: SessionSummary) {
        // Optimistically remove from state and offer undo via Snackbar
        val previousList = recentSessions
        recentSessions = recentSessions.filterNot { it.uri == session.uri }

        pendingDeleteJob?.cancel()
        pendingDeleteJob = lifecycleScope.launch {
            val result = snackbarHostState.showSnackbar(
                message = getString(R.string.session_removed),
                actionLabel = getString(R.string.undo),
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                // User pressed Undo
                recentSessions = previousList
            } else {
                // Actually delete from persistence
                sessionUseCase.deleteSession(session.sessionId.ifEmpty { HashUtils.sha256(session.uri) })
                loadRecentSessions()
            }
        }
    }
}
