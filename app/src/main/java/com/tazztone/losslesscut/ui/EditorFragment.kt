package com.tazztone.losslesscut.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.TooltipCompat
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.Player
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.data.AppPreferences
import com.tazztone.losslesscut.domain.model.*
import com.tazztone.losslesscut.domain.model.SrtCodec
import com.tazztone.losslesscut.util.asString
import com.tazztone.losslesscut.util.setupAutoRepeat
import com.tazztone.losslesscut.utils.MediaDeletionResult
import com.tazztone.losslesscut.utils.StorageUtils
import com.tazztone.losslesscut.databinding.FragmentEditorBinding
import com.tazztone.losslesscut.viewmodel.VideoEditingEvent
import com.tazztone.losslesscut.viewmodel.VideoEditingUiState
import com.tazztone.losslesscut.viewmodel.VideoEditingViewModel
import com.tazztone.losslesscut.viewmodel.ExportSettings
import com.tazztone.losslesscut.ui.editor.SegmentActionPopup
import com.tazztone.losslesscut.ui.compose.settings.SettingsBottomSheetDialogFragment
import com.tazztone.losslesscut.ui.compose.loading.LoadingOverlay
import androidx.compose.ui.platform.ViewCompositionStrategy
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class EditorFragment : BaseEditingFragment(R.layout.fragment_editor) {

    private var _binding: FragmentEditorBinding? = null
    private val binding get() = _binding!!

    private lateinit var rotationManager: RotationManager
    private lateinit var shortcutHandler: ShortcutHandler
    private lateinit var playlistDelegate: com.tazztone.losslesscut.ui.editor.PlaylistDelegate
    
    private lateinit var progressTicker: com.tazztone.losslesscut.ui.editor.PlaybackProgressTicker
    private lateinit var seekerDelegate: com.tazztone.losslesscut.ui.editor.TimelineSeekerDelegate
    private lateinit var smartCutController: com.tazztone.losslesscut.ui.editor.SmartCutOverlayController
    private lateinit var exportOptionsController: com.tazztone.losslesscut.ui.editor.ExportOptionsDialogPresenter
    private lateinit var backPressDelegate: com.tazztone.losslesscut.ui.editor.BackPressDelegate
    private lateinit var segmentActionPopup: SegmentActionPopup
    private lateinit var topMessagePresenter: com.tazztone.losslesscut.ui.editor.TopMessagePresenter
    
    private var isDraggingTimeline = false
    private var lastLoadedClipId: UUID? = null

    /** Playhead to restore once the player reaches STATE_READY after an orientation change. */
    private var pendingResumePositionMs = -1L

    @Inject
    lateinit var storageUtils: StorageUtils

    @Inject
    lateinit var workingDirectoryStore: com.tazztone.losslesscut.data.WorkingDirectoryStore

    @Inject
    lateinit var editStatsStore: com.tazztone.losslesscut.data.EditStatsStore

    @Inject
    lateinit var exportDiagnostics: com.tazztone.losslesscut.data.ExportDiagnostics

    @Inject
    lateinit var preferences: AppPreferences

    private var subtitleCues: List<SrtCue> = emptyList()
    private var subtitleVisible = true
    private var subtitleFontSize = AppPreferences.DEFAULT_SUBTITLE_FONT_SIZE
    private var subtitleBold = false
    private var subtitleShadowPercent = AppPreferences.DEFAULT_SUBTITLE_SHADOW_PERCENT
    private var renderedSubtitleText: String? = null

    private val subtitleTypeface: Typeface by lazy {
        ResourcesCompat.getFont(requireContext(), R.font.app_typeface) ?: Typeface.DEFAULT
    }

    private var pendingDeleteMediaStoreUris: List<Uri> = emptyList()
    private var pendingDeleteDeferredUris: List<Uri> = emptyList()
    private var pendingDeletePermissionApproved: Boolean? = null

    private val deletePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        pendingDeletePermissionApproved = result.resultCode == Activity.RESULT_OK
        if (view != null) {
            handlePendingDeletePermission()
        }
    }


    private fun persistReadPermission(uri: Uri) {
        try {
            requireContext().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // Some providers grant only a temporary read permission.
        }
    }

    override fun getPlayerView() = binding.playerSection.playerView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        _binding = FragmentEditorBinding.bind(view)
        handlePendingDeletePermission()
        segmentActionPopup = SegmentActionPopup(requireContext())
        topMessagePresenter = com.tazztone.losslesscut.ui.editor.TopMessagePresenter(binding.topMessage)
        
        playerManager = PlayerManager(
            context = requireContext(),
            playerView = binding.playerSection.playerView,
            viewModel = viewModel,
            onStateChanged = { state ->
                if (state == Player.STATE_READY) {
                    // Apply a pending orientation-change seek once the new player can accept it.
                    val resumeMs = pendingResumePositionMs
                    if (resumeMs >= 0L) {
                        pendingResumePositionMs = -1L
                        playerManager.seekTo(resumeMs)
                    }
                    seekerDelegate.setVideoDuration(playerManager.duration)
                    updateDurationDisplay(playerManager.currentPosition, playerManager.duration)
                    binding.seekerContainer.customVideoSeeker.setSeekPosition(playerManager.currentPosition)
                    renderSubtitleAt(playerManager.currentPosition)
                }
                updatePlaybackIcons()
            },
            onMediaTransition = { index ->
                if (::playlistDelegate.isInitialized) {
                    playlistDelegate.updateSelection(index)
                }
                renderSubtitleAt(playerManager.currentPosition)
            },
            onIsPlayingChanged = { isPlaying ->
                updatePlaybackIcons()
                if (isPlaying) progressTicker.start() else progressTicker.stop()
            },
            onPlaybackParametersChanged = { speed, pitch ->
                updatePlaybackSpeedUI(speed)
                viewModel.setPlaybackParameters(speed, pitch)
            }
        )
        playerManager.setOnFrameStepRequested { position ->
            binding.seekerContainer.customVideoSeeker.setSeekPosition(position)
            updateDurationDisplay(position, playerManager.duration)
            renderSubtitleAt(position)
        }
        playerManager.initialize()
        binding.playerSection.playerView.videoSurfaceView?.let { surface ->
            val content = surface.parent as? View ?: surface
            content.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                updateSubtitlePosition()
            }
        }
        binding.playerSection.playerView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateSubtitlePosition()
        }
        binding.playerSection.root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateSubtitlePosition()
        }

        // The rotate button recreates the Activity, so the freshly built player must seek back to
        // wherever the user was instead of showing 00:00.
        resumePlayheadAfterOrientation()

        progressTicker = com.tazztone.losslesscut.ui.editor.PlaybackProgressTicker(
            scope = viewLifecycleOwner.lifecycleScope,
            seeker = binding.seekerContainer.customVideoSeeker,
            playerManager = playerManager,
            onUpdate = { current, total ->
                updateDurationDisplay(current, total)
                renderSubtitleAt(current)
            }
        )

        seekerDelegate = com.tazztone.losslesscut.ui.editor.TimelineSeekerDelegate(
            seeker = binding.seekerContainer.customVideoSeeker,
            viewModel = viewModel,
            playerManager = playerManager,
            onSeek = { pos ->
                updateDurationDisplay(pos, playerManager.duration)
                renderSubtitleAt(pos)
            },
            onDraggingChanged = { dragging -> 
                isDraggingTimeline = dragging
                progressTicker.isDraggingTimeline = dragging
            }
        )

        smartCutController = com.tazztone.losslesscut.ui.editor.SmartCutOverlayController(
            requireContext(), viewLifecycleOwner.lifecycleScope, binding, viewModel
        ).apply {
            viewLifecycleOwner.lifecycle.addObserver(this)
        }

        exportOptionsController = com.tazztone.losslesscut.ui.editor.ExportOptionsDialogPresenter(
            context = requireContext(),
            layoutInflater = layoutInflater,
            lastChoices = {
                com.tazztone.losslesscut.ui.editor.ExportOptionsDialogPresenter.ExportChoices(
                    mergeSegments = viewModel.mergeSegmentsDefault(),
                    deleteOriginal = viewModel.deleteOriginalDefault(),
                    archive = viewModel.archiveAfterExportDefault()
                )
            },
            onChoicesChanged = { choices ->
                viewModel.rememberExportChoices(
                    merge = choices.mergeSegments,
                    deleteOriginal = choices.deleteOriginal
                )
                viewModel.rememberArchiveChoice(choices.archive)
            },
            onExport = viewModel::exportSegments
        )

        backPressDelegate = com.tazztone.losslesscut.ui.editor.BackPressDelegate(
            context = requireContext(),
            isDirty = viewModel.isDirty,
            onConfirmExit = {
                viewModel.discardSession {
                    activity?.onBackPressedDispatcher?.onBackPressed()
                }
            }
        )

        rotationManager = RotationManager(
            badgeRotate = binding.editingControls.badgeRotate,
            btnRotate = binding.editingControls.btnRotate,
            tvRotateEmoji = binding.editingControls.tvRotateEmoji,
            playerView = binding.playerSection.playerView
        )
        shortcutHandler = ShortcutHandler(
            viewModel = viewModel,
            playerManager = playerManager,
            onSplit = { splitCurrentSegment() },
            onSetIn = { setInPoint() },
            onSetOut = { setOutPoint() },
            onRestore = { 
                val uris = activity?.intent?.let { intent ->
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableArrayListExtra(VideoEditingActivity.EXTRA_VIDEO_URIS, Uri::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableArrayListExtra(VideoEditingActivity.EXTRA_VIDEO_URIS)
                    }
                }
                if (uris != null && uris.isNotEmpty()) {
                    val sessionId = activity?.intent?.getStringExtra(VideoEditingActivity.EXTRA_SESSION_ID)
                        ?: HashUtils.sha256(uris[0].toString())
                    viewModel.restoreSession(sessionId)
                }
            }
        )

        initializeViews()
        setupCustomSeeker()
        observeViewModel()
        setupBackPressed()

        subtitleCues = viewModel.currentSubtitleCues()
        observeSubtitleSettings()
        binding.playerSection.root.post { updateSubtitlePosition() }
        binding.seekerContainer.customVideoSeeker.isLosslessMode = true
    }

    private fun initializeViews() {
        binding.loadingScreen.composeLoadingView.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )

        playlistDelegate = com.tazztone.losslesscut.ui.editor.PlaylistDelegate(
            container = binding.playlistArea.root,
            recyclerView = binding.playlistArea.rvClips,
            viewModel = viewModel,
            playerManager = playerManager,
            rotationManager = rotationManager
        ).also { it.setup() }

        binding.playerSection.btnPlayPauseControls.setOnClickListener { playerManager.togglePlayback() }
        // No click listener on playerView: the hold/double-tap layer above it consumes the touch
        // stream in every playback state, so a listener here would never fire. Playback toggling
        // from the picture goes through holdStepLayer.onDoubleTap (single tap is silent by design).

        // Subtitle sidecar export needs the SAF-aware storage helper, which the ViewModel does not
        // construct itself.
        viewModel.exportSidecarWriter = storageUtils
        viewModel.editStatsStore = editStatsStore
        viewModel.exportDiagnostics = exportDiagnostics

        setupHoldStep()

        binding.navBar.btnHome.setOnClickListener { activity?.onBackPressedDispatcher?.onBackPressed() }
        binding.navBar.btnExport.setOnClickListener { 
            val state = viewModel.uiState.value as? VideoEditingUiState.Success
            if (state != null) {
                playerManager.pause()
                exportOptionsController.show(state, rotationManager.currentRotation)
            }
        }
        binding.navBar.btnSettings.setOnClickListener {
            playerManager.pause()
            val bottomSheet = SettingsBottomSheetDialogFragment()
            bottomSheet.show(childFragmentManager, "SettingsBottomSheet")
        }

        binding.playerSection.btnSetInTimeline.setOnClickListener { setInPoint() }
        binding.playerSection.btnSetOutTimeline.setOnClickListener { setOutPoint() }
        binding.playerSection.btnUndo.setOnClickListener { viewModel.undo() }
        binding.playerSection.btnRedo.setOnClickListener { viewModel.redo() }

        binding.editingControls.btnSplit.setOnClickListener { splitCurrentSegment() }

        // Both listeners sit on the ImageButton, not on the wrapping FrameLayout: the button owns
        // the ripple, so a tap has visible feedback and cannot be swallowed by an intermediate
        // container.
        binding.editingControls.btnRotate.setOnClickListener { toggleOrientation() }

        binding.editingControls.btnWaveform.setOnClickListener { toggleWaveform() }

        // Cycles the same 1s/5s/10s tiers the hold gesture uses, so the two stay in lockstep.
        binding.playerSection.btnHoldStepSize.setOnClickListener {
            val next = playerManager.cycleHoldStepSize()
            updateHoldStepSizeUI(next)
        }
        updateHoldStepSizeUI(playerManager.currentHoldStepSeconds)

        binding.playerSection.btnPlaybackSpeed.setOnClickListener { playerManager.cyclePlaybackSpeed() }
        binding.playerSection.btnPlaybackSpeed.setOnLongClickListener {
            val isEnabled = playerManager.togglePitchCorrection()
            val msgRes = if (isEnabled) R.string.pitch_correction_on else R.string.pitch_correction_off
            showTopMessage(msgRes)
            true
        }
        binding.navBar.btnLockSegment.setOnClickListener {
            val state = viewModel.uiState.value as? VideoEditingUiState.Success ?: return@setOnClickListener
            state.selectedSegmentId?.let { viewModel.toggleSegmentLock(it) }
        }

        // Merge is a property applied to segments, not an action: the first tap enters collection
        // mode, timeline taps then add or remove segments from the group, and the second tap closes
        // the mode. Nothing is exported here — the grouping only takes effect when the user picks
        // export, where each group becomes one file.
        binding.navBar.btnMerge.setOnClickListener { toggleMergeMode() }
        // Long press drops the collected group without leaving the mode, which is the only way to
        // take back a selection that was built up over several taps.
        binding.navBar.btnMerge.setOnLongClickListener {
            viewModel.clearMergeGroups()
            showTopMessage(R.string.merge_clear)
            true
        }

        binding.navBar.btnSubtitle.setOnClickListener { showSubtitlePicker() }
        binding.editingControls.btnDelete.setOnClickListener {
            val state = viewModel.uiState.value
            if (state is VideoEditingUiState.Success) {
                state.selectedSegmentId?.let { viewModel.markSegmentDiscarded(it) }
            }
        }

        binding.editingControls.btnSmartCut.setOnClickListener {
            playerManager.pause()
            smartCutController.show()
        }

        val handleResetAction = {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.reset_segments_confirm_title)
                .setMessage(R.string.reset_segments_confirm_message)
                .setPositiveButton(R.string.reset_segments) { _, _ ->
                    viewModel.resetClipSegments()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        binding.editingControls.btnReset.setOnClickListener { handleResetAction() }

        binding.playerSection.btnPrevCut.setOnClickListener { playerManager.seekToCutPoint(-1) }
        binding.playerSection.btnNextCut.setOnClickListener { playerManager.seekToCutPoint(1) }
    }

    /**
     * Consumes the playhead saved by [VideoEditingActivity.toggleOrientation] and seeks the new
     * player to it. The flag is cleared so a later unrelated recreation does not rewind the user.
     */
    private fun resumePlayheadAfterOrientation() {
        val activity = activity as? VideoEditingActivity ?: return
        val position = activity.intent.getLongExtra(VideoEditingActivity.EXTRA_RESUME_POSITION_MS, -1L)
        if (position < 0L) return
        activity.intent.removeExtra(VideoEditingActivity.EXTRA_RESUME_POSITION_MS)
        pendingResumePositionMs = position
    }

    /**
     * Switches the layout between portrait and landscape regardless of the system auto-rotate
     * setting. The old rotate button only spun its own icon and never changed the picture; this
     * replaces it with an actual layout flip.
     */
    private fun toggleOrientation() {
        val host = activity as? VideoEditingActivity ?: return
        playerManager.pause()
        host.toggleOrientation(playerManager.currentPosition)
    }

    /**
     * Shows a short reminder above the player instead of a system Toast.
     *
     * System toasts draw at the bottom of the screen, over the timeline and editing buttons that the
     * user works on while editing, so every hint covered the controls it was about.
     */
    private fun showTopMessage(@androidx.annotation.StringRes messageRes: Int) {
        showTopMessage(getString(messageRes))
    }

    private fun showTopMessage(message: CharSequence, long: Boolean = false) {
        if (!::topMessagePresenter.isInitialized) return
        topMessagePresenter.show(
            message,
            if (long) {
                com.tazztone.losslesscut.ui.editor.TopMessagePresenter.LONG_DURATION_MS
            } else {
                com.tazztone.losslesscut.ui.editor.TopMessagePresenter.SHORT_DURATION_MS
            }
        )
    }

    /**
     * Subtitle picker: a plain list from the working directory, with "None" first. The dialog also
     * carries the monitor's display controls, and stays open so their effect is visible on the
     * picture behind it.
     */
    private fun showSubtitlePicker() {
        val store = workingDirectoryStore ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            val entries = store.listEntries()
            val subtitles = entries.filter {
                it.kind == com.tazztone.losslesscut.domain.model.WorkingDirectoryEntry.Kind.SUBTITLE
            }
            val state = viewModel.uiState.value as? VideoEditingUiState.Success
            val currentName = state?.subtitleName

            val labels = mutableListOf(getString(R.string.subtitle_none))
            labels += subtitles.map { it.displayName }
            val checked = subtitles.indexOfFirst { it.displayName == currentName } + 1

            val context = requireContext()
            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(4), dp(12), dp(4))
            }

            fun stylePill(view: TextView, active: Boolean) {
                view.setTextColor(if (active) Color.WHITE else Color.parseColor("#E0E0E0"))
                view.background = GradientDrawable().apply {
                    cornerRadius = dp(6).toFloat()
                    setColor(if (active) Color.parseColor("#2F80ED") else Color.parseColor("#33FFFFFF"))
                    setStroke(dp(1), Color.parseColor("#44FFFFFF"))
                }
            }

            fun makeCompactPill(text: String, active: Boolean = false): TextView {
                return TextView(context).apply {
                    this.text = text
                    textSize = 12f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setPadding(dp(6), dp(5), dp(6), dp(5))
                    minHeight = dp(32)
                    isClickable = true
                    isFocusable = true
                    stylePill(this, active)
                }
            }

            val controls = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL or Gravity.CENTER_HORIZONTAL
            }
            fun addControl(view: View) {
                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                params.marginStart = dp(2)
                params.marginEnd = dp(2)
                controls.addView(view, params)
            }

            val sizeText = TextView(context).apply {
                text = subtitleFontSize.toString()
                textSize = 12f
                gravity = Gravity.CENTER
                includeFontPadding = false
                minWidth = dp(24)
                setTextColor(Color.WHITE)
            }
            val decrease = makeCompactPill("−").apply {
                contentDescription = getString(R.string.subtitle_font_decrease)
            }
            val increase = makeCompactPill("+").apply {
                contentDescription = getString(R.string.subtitle_font_increase)
            }
            fun updateFontControls() {
                sizeText.text = subtitleFontSize.toString()
                decrease.isEnabled = subtitleFontSize > AppPreferences.MIN_SUBTITLE_FONT_SIZE
                increase.isEnabled = subtitleFontSize < AppPreferences.MAX_SUBTITLE_FONT_SIZE
                decrease.alpha = if (decrease.isEnabled) 1f else 0.4f
                increase.alpha = if (increase.isEnabled) 1f else 0.4f
            }
            decrease.setOnClickListener {
                subtitleFontSize = (subtitleFontSize - SUBTITLE_FONT_STEP)
                    .coerceIn(AppPreferences.MIN_SUBTITLE_FONT_SIZE, AppPreferences.MAX_SUBTITLE_FONT_SIZE)
                updateFontControls()
                applySubtitleSettings()
                val size = subtitleFontSize
                viewLifecycleOwner.lifecycleScope.launch {
                    preferences.setSubtitleFontSize(size)
                }
            }
            increase.setOnClickListener {
                subtitleFontSize = (subtitleFontSize + SUBTITLE_FONT_STEP)
                    .coerceIn(AppPreferences.MIN_SUBTITLE_FONT_SIZE, AppPreferences.MAX_SUBTITLE_FONT_SIZE)
                updateFontControls()
                applySubtitleSettings()
                val size = subtitleFontSize
                viewLifecycleOwner.lifecycleScope.launch {
                    preferences.setSubtitleFontSize(size)
                }
            }
            val boldPill = makeCompactPill(getString(R.string.subtitle_bold), subtitleBold).apply {
                setOnClickListener {
                    subtitleBold = !subtitleBold
                    stylePill(this, subtitleBold)
                    applySubtitleSettings()
                    val bold = subtitleBold
                    viewLifecycleOwner.lifecycleScope.launch {
                        preferences.setSubtitleBold(bold)
                    }
                }
            }
            val showPill = makeCompactPill(getString(R.string.subtitle_show), subtitleVisible).apply {
                setOnClickListener {
                    subtitleVisible = !subtitleVisible
                    stylePill(this, subtitleVisible)
                    applySubtitleSettings()
                    val visible = subtitleVisible
                    viewLifecycleOwner.lifecycleScope.launch {
                        preferences.setSubtitleVisible(visible)
                    }
                }
            }
            val shadowLabel = TextView(context).apply {
                text = getString(R.string.subtitle_shadow)
                textSize = 12f
                includeFontPadding = false
                setTextColor(Color.parseColor("#E0E0E0"))
            }
            val shadowValue = TextView(context).apply {
                text = "${subtitleShadowPercent}%"
                textSize = 12f
                gravity = Gravity.CENTER
                includeFontPadding = false
                minWidth = dp(30)
                setTextColor(Color.WHITE)
            }
            val shadowDecrease = makeCompactPill("−").apply {
                contentDescription = getString(R.string.subtitle_shadow_decrease)
            }
            val shadowIncrease = makeCompactPill("+").apply {
                contentDescription = getString(R.string.subtitle_shadow_increase)
            }
            fun updateShadowControls() {
                shadowValue.text = "${subtitleShadowPercent}%"
                shadowDecrease.isEnabled =
                    subtitleShadowPercent > AppPreferences.MIN_SUBTITLE_SHADOW_PERCENT
                shadowIncrease.isEnabled =
                    subtitleShadowPercent < AppPreferences.MAX_SUBTITLE_SHADOW_PERCENT
                shadowDecrease.alpha = if (shadowDecrease.isEnabled) 1f else 0.4f
                shadowIncrease.alpha = if (shadowIncrease.isEnabled) 1f else 0.4f
            }
            shadowDecrease.setOnClickListener {
                subtitleShadowPercent = (subtitleShadowPercent - SUBTITLE_SHADOW_STEP)
                    .coerceIn(
                        AppPreferences.MIN_SUBTITLE_SHADOW_PERCENT,
                        AppPreferences.MAX_SUBTITLE_SHADOW_PERCENT
                    )
                updateShadowControls()
                applySubtitleSettings()
                val percent = subtitleShadowPercent
                viewLifecycleOwner.lifecycleScope.launch {
                    preferences.setSubtitleShadowPercent(percent)
                }
            }
            shadowIncrease.setOnClickListener {
                subtitleShadowPercent = (subtitleShadowPercent + SUBTITLE_SHADOW_STEP)
                    .coerceIn(
                        AppPreferences.MIN_SUBTITLE_SHADOW_PERCENT,
                        AppPreferences.MAX_SUBTITLE_SHADOW_PERCENT
                    )
                updateShadowControls()
                applySubtitleSettings()
                val percent = subtitleShadowPercent
                viewLifecycleOwner.lifecycleScope.launch {
                    preferences.setSubtitleShadowPercent(percent)
                }
            }
            addControl(decrease)
            addControl(sizeText)
            addControl(increase)
            addControl(boldPill)
            addControl(showPill)
            addControl(shadowLabel)
            addControl(shadowDecrease)
            addControl(shadowValue)
            addControl(shadowIncrease)
            root.addView(
                controls,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            updateFontControls()
            updateShadowControls()

            val screenHeight = resources.displayMetrics.heightPixels
            val maxListHeight = minOf(dp(320), (screenHeight * 0.58f).toInt())
                .coerceAtLeast(dp(48))
            val minListHeight = minOf(dp(200), maxListHeight)
            val listView = ListView(context).apply {
                adapter = ArrayAdapter(
                    context,
                    android.R.layout.simple_list_item_single_choice,
                    labels
                )
                choiceMode = ListView.CHOICE_MODE_SINGLE
                if (checked in labels.indices) setItemChecked(checked, true)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (labels.size * dp(48)).coerceIn(minListHeight, maxListHeight)
                )
            }
            listView.setOnItemClickListener { _, _, position, _ ->
                if (position == 0) {
                    viewModel.setActiveSubtitle(null, emptyList())
                    subtitleCues = emptyList()
                    renderSubtitleAt(playerManager.currentPosition)
                } else {
                    val entry = subtitles[position - 1]
                    viewLifecycleOwner.lifecycleScope.launch {
                        val content = store.readTextFile(Uri.parse(entry.uri)).orEmpty()
                        val cues = SrtCodec.parse(content)
                        viewModel.setActiveSubtitle(entry, cues)
                        subtitleCues = cues
                        renderSubtitleAt(playerManager.currentPosition)
                    }
                }
            }
            root.addView(listView)

            val titleRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(8), dp(12), dp(8))
            }
            val titleText = TextView(context).apply {
                text = getString(R.string.subtitle_pick)
                textSize = 20f
                setTextColor(Color.WHITE)
                paint.isFakeBoldText = true
            }
            titleRow.addView(
                titleText,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            val donePill = makeCompactPill(getString(R.string.done), active = true)
            titleRow.addView(donePill)

            val dialog = MaterialAlertDialogBuilder(context)
                .setCustomTitle(titleRow)
                .setView(root)
                .show()
            donePill.setOnClickListener { dialog.dismiss() }
            dialog.window?.let { window ->
                window.setDimAmount(0f)
                window.setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
                WindowCompat.setDecorFitsSystemWindows(window, false)
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
    }

    private fun setupHoldStep() {
        binding.playerSection.holdStepLayer.apply {
            isSteppingEnabled = {
                val state = viewModel.uiState.value
                // Only when there is something to look at: a loaded video, paused, not audio-only.
                state is VideoEditingUiState.Success &&
                    !state.isAudioOnly &&
                    !playerManager.isPlaying
            }
            onDoubleTap = { playerManager.togglePlayback() }
            onStep = { deltaMs ->
                if (playerManager.stepBy(deltaMs)) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            // The button's selected tier is the hold's starting point. The gesture may slide to
            // another signed level, but releasing it must leave the button's selection untouched.
            initialStepSeconds = { playerManager.currentHoldStepSeconds }
            onStepSizeChanged = { seconds ->
                updateHoldStepSizeUI(seconds)
            }
            onHoldEnded = {
                updateHoldStepSizeUI(playerManager.currentHoldStepSeconds)
            }
        }
        playerManager.setOnHoldStepSizeChanged { seconds ->
            if (_binding != null) updateHoldStepSizeUI(seconds)
        }
    }

    private fun observeSubtitleSettings() {
        viewLifecycleOwner.lifecycleScope.launch {
            combine(
                preferences.subtitleVisibleFlow,
                preferences.subtitleFontSizeFlow,
                preferences.subtitleBoldFlow
            ) { visible, size, bold -> Triple(visible, size, bold) }
                .collect { (visible, size, bold) ->
                    subtitleVisible = visible
                    subtitleFontSize = size
                    subtitleBold = bold
                    applySubtitleSettings()
                }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            preferences.subtitleShadowPercentFlow.collect { percent ->
                subtitleShadowPercent = percent
                applySubtitleSettings()
            }
        }
    }

    private fun applySubtitleSettings() {
        if (_binding == null) return
        val view = binding.playerSection.tvSubtitlePreview
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, subtitleFontSize.toFloat())
        view.setTypeface(subtitleTypeface, Typeface.NORMAL)
        view.paint.isFakeBoldText = subtitleBold
        val shadowPercent = subtitleShadowPercent.coerceIn(0, 100)
        view.shadowOpacity = shadowPercent / 100f
        view.invalidate()
        updateSubtitlePosition()
        renderSubtitleAt(playerManager.currentPosition)
    }

    private fun renderSubtitleAt(positionMs: Long) {
        if (_binding == null) return
        val view = binding.playerSection.tvSubtitlePreview
        val state = viewModel.uiState.value as? VideoEditingUiState.Success
        if (!subtitleVisible || subtitleCues.isEmpty() || state?.isAudioOnly == true) {
            if (view.visibility != View.GONE) view.visibility = View.GONE
            renderedSubtitleText = null
            return
        }
        val cue = SrtCodec.cueAt(subtitleCues, positionMs)
        if (cue == null || cue.text.isBlank()) {
            if (view.visibility != View.GONE) view.visibility = View.GONE
            renderedSubtitleText = null
            return
        }
        if (view.visibility == View.VISIBLE && renderedSubtitleText == cue.text) return
        view.text = cue.text
        renderedSubtitleText = cue.text
        view.visibility = View.VISIBLE
    }

    private fun updateSubtitlePosition() {
        if (_binding == null) return
        val surface = binding.playerSection.playerView.videoSurfaceView ?: return
        val content = surface.parent as? View ?: surface
        if (content.width <= 0 || content.height <= 0) return
        val overlay = binding.playerSection.tvSubtitlePreview
        val contentLocation = IntArray(2)
        val parentLocation = IntArray(2)
        content.getLocationInWindow(contentLocation)
        binding.playerSection.root.getLocationInWindow(parentLocation)
        val margin = dp(16)
        val left = contentLocation[0] - parentLocation[0] + margin - overlay.paddingLeft
        val top = contentLocation[1] - parentLocation[1] +
            (content.height * 0.05f).toInt() - overlay.paddingTop
        val width = (content.width - margin * 2 +
            overlay.paddingLeft + overlay.paddingRight).coerceAtLeast(0)
        val params = overlay.layoutParams as FrameLayout.LayoutParams
        params.width = width
        params.height = FrameLayout.LayoutParams.WRAP_CONTENT
        params.gravity = Gravity.TOP or Gravity.START
        params.leftMargin = left
        params.topMargin = top
        overlay.layoutParams = params
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun setupCustomSeeker() {
        seekerDelegate.setup()
        binding.seekerContainer.customVideoSeeker.onSegmentLongPress = { event ->
            segmentActionPopup.show(
                anchorView = binding.seekerContainer.customVideoSeeker,
                event = event,
                onDelete = { viewModel.markSegmentDiscarded(event.segment.id) },
                onSplit = { viewModel.splitSegmentAt(event.timeMs) },
                onDismiss = { binding.seekerContainer.customVideoSeeker.splitPreviewTimeMs = null }
            )
        }
        // A tap in merge mode adds or removes the segment from the group being collected; the
        // ViewModel ignores it when the mode is off, so no state is duplicated here.
        binding.seekerContainer.customVideoSeeker.onMergeSegmentTapped = { id ->
            viewModel.toggleSegmentMergeGroup(id)
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                when (state) {
                    is VideoEditingUiState.Loading -> {
                        binding.loadingScreen.root.visibility = View.VISIBLE
                        binding.loadingScreen.composeLoadingView.setContent {
                            LoadingOverlay(
                                progress = state.progress,
                                message = state.message?.asString(requireContext()),
                                isVisible = true
                            )
                        }
                    }
                    is VideoEditingUiState.Success -> {
                        binding.loadingScreen.root.visibility = View.GONE
                        binding.loadingScreen.composeLoadingView.setContent {}
                        handleSuccessState(state)
                    }
                    is VideoEditingUiState.Error -> {
                        binding.loadingScreen.root.visibility = View.GONE
                        binding.loadingScreen.composeLoadingView.setContent {}
                        showErrorDialog(state.error.asString(requireContext()))
                    }
                    else -> {}
                }
            }
        }
        
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.uiEvents.collect { event ->
                when (event) {
                    is VideoEditingEvent.ShowToast -> {
                        val msg = event.message.asString(requireContext())
                        showTopMessage(msg, long = true)
                    }
                    is VideoEditingEvent.ExportComplete -> {
                        if (event.success) {
                            // Archive and delete must not run concurrently: both touch the same
                            // source files, and racing them meant the delete could finish first,
                            // leaving the archiver to create an empty target it could no longer
                            // fill — the 0-byte leftovers. Run them in one coroutine, archive first.
                            handlePostExportFileActions(event)
                        }
                        if (event.success) {
                            // The success panel used to open here and offer share/open/continue.
                            // It is gone: the source has just been archived or deleted, so staying
                            // in the editor has nothing left to act on. A single toast reports the
                            // result and the home screen is where the next job starts.
                            leaveEditorAfterExport()
                        }
                    }

                    is VideoEditingEvent.DismissHints -> binding.seekerContainer.customVideoSeeker.dismissHints()
                    is VideoEditingEvent.SeekToPosition -> {
                        playerManager.seekTo(event.positionMs)
                        renderSubtitleAt(event.positionMs)
                    }
                    else -> {}
                }
            }
        }
        
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.waveformData.collect { waveform -> binding.seekerContainer.customVideoSeeker.setWaveformData(waveform) }
        }
    }

    /**
     * Closes the editor once the export is done.
     *
     * The export is the last thing the editor is for: the originals have been kept, archived or
     * deleted by this point, and the finished files are not editable here anyway. Returning to the
     * home screen puts the user where the next job starts instead of leaving them on a timeline
     * whose work is already written out.
     *
     * Posted rather than called inline so the toast above it is not cancelled by the finish, and
     * guarded so a fragment that is already leaving does not try to finish twice.
     */
    private fun leaveEditorAfterExport() {
        val host = activity ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            delay(EXPORT_EXIT_DELAY_MS)
            if (!isAdded) return@launch
            host.finish()
        }
    }

    /**
     * Runs the post-export file work in a fixed order: archive first, then delete.
     *
     * These used to be two independent coroutines, so the delete could win the race and the
     * archiver would then create a target it could no longer fill, leaving a 0-byte file behind.
     * Doing them sequentially also means a failed archive blocks the delete, which is the safe
     * direction: the user keeps the original when the copy did not happen.
     */
    private fun handlePostExportFileActions(event: VideoEditingEvent.ExportComplete) {
        if (event.sourceUris.isEmpty()) return
        viewLifecycleOwner.lifecycleScope.launch {
            val sources = event.sourceUris.map { Uri.parse(it) }

            val archiveConfigured = workingDirectoryStore.getArchiveTreeUri() != null &&
                viewModel.archiveAfterExportDefault()
            if (archiveConfigured) {
                var archived = 0
                for (uri in sources) {
                    val fileName = storageUtils.getFileName(uri)
                    if (workingDirectoryStore.archiveFile(uri, fileName)) archived++
                }
                if (archived > 0) {
                    showTopMessage(getString(R.string.archive_done, archived))
                }
                if (archived < sources.size) {
                    // Do not delete what was not safely copied.
                    showTopMessage(getString(R.string.archive_incomplete_skipping_delete), long = true)
                    return@launch
                }
            }

            if (!event.deleteOriginalAfterExport) return@launch
            when (val result = storageUtils.deleteOriginalMedia(sources)) {
                is MediaDeletionResult.Success -> {
                    showTopMessage(R.string.original_clip_deleted)
                    viewModel.onOriginalClipsDeleted(result.removedUris)
                }
                is MediaDeletionResult.RequiresPermissionPrompt -> {
                    pendingDeleteMediaStoreUris = result.mediaStoreUris
                    pendingDeleteDeferredUris = result.deferredDocumentUris
                    deletePermissionLauncher.launch(
                        IntentSenderRequest.Builder(result.intentSender).build()
                    )
                }
                is MediaDeletionResult.Failed -> {
                    if (result.removedUris.isNotEmpty()) {
                        viewModel.onOriginalClipsDeleted(result.removedUris)
                    }
                    val msg = getString(R.string.failed_to_delete_original, result.exception.message ?: "")
                    showTopMessage(msg)
                }
            }
        }
    }

    private fun handlePendingDeletePermission() {
        val approved = pendingDeletePermissionApproved ?: return
        pendingDeletePermissionApproved = null

        val confirmedByPrompt = if (approved) pendingDeleteMediaStoreUris else emptyList()
        val deferredUris = pendingDeleteDeferredUris
        pendingDeleteMediaStoreUris = emptyList()
        pendingDeleteDeferredUris = emptyList()

        if (!approved) {
            showTopMessage(R.string.original_clip_retained)
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            when (val deferredResult = storageUtils.deleteOriginalMedia(deferredUris)) {
                is MediaDeletionResult.Success -> {
                    val confirmedUris = confirmedByPrompt + deferredResult.removedUris
                    if (confirmedUris.isNotEmpty()) {
                        viewModel.onOriginalClipsDeleted(confirmedUris)
                    }
                    showTopMessage(R.string.original_clip_deleted)
                }
                is MediaDeletionResult.RequiresPermissionPrompt -> {
                    pendingDeleteMediaStoreUris = confirmedByPrompt + deferredResult.mediaStoreUris
                    pendingDeleteDeferredUris = deferredResult.deferredDocumentUris
                    pendingDeletePermissionApproved = null
                    deletePermissionLauncher.launch(
                        IntentSenderRequest.Builder(deferredResult.intentSender).build()
                    )
                }
                is MediaDeletionResult.Failed -> {
                    val confirmedUris = confirmedByPrompt + deferredResult.removedUris
                    if (confirmedUris.isNotEmpty()) {
                        viewModel.onOriginalClipsDeleted(confirmedUris)
                    }
                    val msg = getString(
                        R.string.failed_to_delete_original,
                        deferredResult.exception.message ?: ""
                    )
                    showTopMessage(msg, long = true)
                }
            }
        }
    }


    private fun handleSuccessState(state: VideoEditingUiState.Success) {
        binding.loadingScreen.root.visibility = View.GONE
        binding.loadingScreen.composeLoadingView.setContent {}
        val selectedClip = state.clips.getOrNull(state.selectedClipIndex) ?: return

        syncPlayerAndSeeker(state, selectedClip)
        updateControlsAndBadgesUI(state)
    }

    private fun syncPlayerAndSeeker(state: VideoEditingUiState.Success, selectedClip: MediaClip) {
        val newStateUris = state.clips.map { Uri.parse(it.uri) }
        val currentUris = playerManager.player?.mediaItemCount?.let { count ->
            (0 until count).map { i -> playerManager.player?.getMediaItemAt(i)?.localConfiguration?.uri }
        } ?: emptyList<Uri?>()

        if (currentUris != newStateUris) {
            playerManager.setMediaItems(newStateUris.filterNotNull(), state.selectedClipIndex)
        } else if (playerManager.currentMediaItemIndex != state.selectedClipIndex) {
            playerManager.seekTo(state.selectedClipIndex, 0L)
        }

        if (lastLoadedClipId != selectedClip.id) {
            binding.seekerContainer.customVideoSeeker.resetView()
            lastLoadedClipId = selectedClip.id
        }
        binding.seekerContainer.customVideoSeeker.setVideoDuration(selectedClip.durationMs)
        binding.seekerContainer.customVideoSeeker.setKeyframes(state.keyframes)
        binding.seekerContainer.customVideoSeeker.setSegments(state.segments, state.selectedSegmentId)
        binding.seekerContainer.customVideoSeeker.detectionPreviewRanges = state.detectionPreviewRanges
        binding.seekerContainer.customVideoSeeker.mergeSelectionMode = state.mergeMode
        playlistDelegate.submitList(state)

        if (state.isAudioOnly) {
            binding.playerSection.playerView.visibility = View.GONE
            binding.playerSection.audioPlaceholder.visibility = View.VISIBLE
            binding.playerSection.tvAudioFileName.text = selectedClip.fileName
        } else {
            binding.playerSection.playerView.visibility = View.VISIBLE
            binding.playerSection.audioPlaceholder.visibility = View.GONE
        }

        if (playerManager.currentPlaybackSpeed != state.playbackSpeed ||
            playerManager.isPitchCorrectionEnabled != state.isPitchCorrectionEnabled) {
            playerManager.updatePlaybackSpeed(state.playbackSpeed, state.isPitchCorrectionEnabled)
        }
        updatePlaybackSpeedUI(state.playbackSpeed)
        renderSubtitleAt(playerManager.currentPosition)
    }

    private fun updateControlsAndBadgesUI(state: VideoEditingUiState.Success) {
        binding.playerSection.btnUndo.isEnabled = state.canUndo
        binding.playerSection.btnUndo.alpha = if (state.canUndo) 1.0f else 0.5f
        binding.playerSection.btnRedo.isEnabled = state.canRedo
        binding.playerSection.btnRedo.alpha = if (state.canRedo) 1.0f else 0.5f

        binding.editingControls.btnReset.isEnabled = state.canResetSegments
        binding.editingControls.btnReset.alpha = if (state.canResetSegments) 1.0f else 0.5f

        updateMergeButtonUI(state)

        val selectedSeg = state.segments.find { it.id == state.selectedSegmentId }
        val deleteIcon = if (selectedSeg?.action == SegmentAction.DISCARD) {
            R.drawable.ic_restore_24
        } else {
            R.drawable.ic_delete_24
        }
        binding.editingControls.btnDelete.setImageResource(deleteIcon)

        // The lock toggle reflects the selected segment: enabled only when one is selected, and
        // tooltip flips between lock/unlock so the button's effect is unambiguous.
        binding.navBar.btnLockSegment.isEnabled = selectedSeg != null
        binding.navBar.btnLockSegment.alpha = if (selectedSeg != null) 1.0f else 0.5f
        val lockLabel = if (selectedSeg?.isLocked == true) R.string.unlock_segment else R.string.lock_segment
        binding.navBar.btnLockSegment.contentDescription = getString(lockLabel)
        TooltipCompat.setTooltipText(binding.navBar.btnLockSegment, getString(lockLabel))
        binding.navBar.btnLockSegment.setColorFilter(
            if (selectedSeg?.isLocked == true) {
                ContextCompat.getColor(requireContext(), R.color.colorAccent)
            } else {
                ContextCompat.getColor(requireContext(), android.R.color.white)
            }
        )

        // Waveform toggle: a plain on/off switch, not an audio-track picker. There is only ever one
        // audio track here and playback is muted, so "which track" is a question nobody asks; what
        // the user wants to control is whether the waveform is read and drawn at all. The tint and
        // the ON badge carry the state, and it is the same persisted preference the settings row
        // writes, so the two can never disagree. Nothing here may disable it: starting the read is
        // exactly what the control exists for.
        val waveformOn = viewModel.waveformEnabled.value
        binding.editingControls.btnWaveform.setColorFilter(
            ContextCompat.getColor(
                requireContext(),
                if (waveformOn) R.color.colorAccent else R.color.colorOnSurfaceMuted
            )
        )
        val waveformLabel = if (waveformOn) R.string.waveform_hide else R.string.waveform_show
        binding.editingControls.btnWaveform.contentDescription = getString(waveformLabel)
        TooltipCompat.setTooltipText(binding.editingControls.btnWaveform, getString(waveformLabel))
        binding.editingControls.badgeWaveform.visibility =
            if (waveformOn) View.VISIBLE else View.GONE

        updateHoldStepSizeUI(playerManager.currentHoldStepSeconds)
    }

    /**
     * Flips the persisted waveform preference and, when turning it on, starts the extraction.
     *
     * Extraction is a one-shot full-file decode, so it is never re-run on every toggle: turning the
     * switch back on reuses whatever AnalysisCache already holds.
     */
    private fun toggleWaveform() {
        val enabled = viewModel.toggleWaveformEnabled()
        val message = if (enabled) R.string.waveform_on else R.string.waveform_off
        showTopMessage(message)
        val state = viewModel.uiState.value as? VideoEditingUiState.Success ?: return
        updateControlsAndBadgesUI(state)
    }

    /**
     * Reflects merge-collection mode on the toolbar button.
     *
     * Tint and tooltip carry the state, the same way the waveform toggle does: an active mode has
     * to be visible from the timeline, because while it is on a tap means "select", not "seek".
     */
    private fun updateMergeButtonUI(state: VideoEditingUiState.Success) {
        val active = state.mergeMode
        binding.navBar.btnMerge.setColorFilter(
            ContextCompat.getColor(
                requireContext(),
                if (active) R.color.colorAccent else android.R.color.white
            )
        )
        val label = if (active && state.mergeGroupSegmentCount > 0) {
            getString(R.string.merge_group_count, state.mergeGroupSegmentCount)
        } else if (active) {
            getString(R.string.merge_mode_hint)
        } else {
            getString(R.string.merge_mode)
        }
        binding.navBar.btnMerge.contentDescription = label
        TooltipCompat.setTooltipText(binding.navBar.btnMerge, label)
    }

    /**
     * Enters or leaves merge-collection mode.
     *
     * Pauses playback on entry: the mode turns timeline taps into selection taps, and a running
     * playhead moving under the finger would make the target segment ambiguous.
     */
    private fun toggleMergeMode() {
        playerManager.pause()
        val active = viewModel.toggleMergeMode()
        val message = if (active) R.string.merge_mode_hint else R.string.merge_mode
        showTopMessage(message)
        (viewModel.uiState.value as? VideoEditingUiState.Success)?.let { updateMergeButtonUI(it) }
    }

    private fun updateHoldStepSizeUI(seconds: Int) {
        binding.playerSection.btnHoldStepSize.text = getString(R.string.hold_step_seconds, seconds)
    }

    private fun showAudioTrackPicker(
        state: VideoEditingUiState.Success,
        audioTracks: List<com.tazztone.losslesscut.domain.model.MediaTrack>
    ) {
        val items = audioTracks.mapIndexed { index, track ->
            val codec = track.mimeType.substringAfter('/').uppercase()
            val channels = when (track.channelCount) {
                1 -> "Mono"
                2 -> "Stereo"
                6 -> "5.1"
                else -> if (track.channelCount > 0) "${track.channelCount}ch" else ""
            }
            val sampleRateKhz = if (track.sampleRate > 0) "${track.sampleRate / 1000} kHz" else ""
            val details = listOf(codec, channels, sampleRateKhz, track.title, track.language)
                .filter { !it.isNullOrBlank() }
                .joinToString(" • ")
            "Track ${index + 1}: $details"
        }

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.select_audio_track)
            .setSingleChoiceItems(items.toTypedArray(), state.selectedAudioTrackIndex) { dialog, which ->
                viewModel.setSelectedAudioTrack(which)
                playerManager.selectAudioTrack(which)
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun setupBackPressed() {
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (smartCutController.isVisible()) {
                    smartCutController.hide()
                    return
                }
                if (!backPressDelegate.handleBackPress()) {
                    isEnabled = false
                    activity?.onBackPressedDispatcher?.onBackPressed()
                }
            }
        })
    }

    private fun updateDurationDisplay(current: Long, total: Long) {
        if (total <= 0) return
        val currentStr = TimeUtils.formatDuration(current)
        val totalStr = TimeUtils.formatDuration(total)
        binding.playerSection.tvDuration.text = getString(R.string.duration_format, currentStr, totalStr)
    }

    private fun updatePlaybackIcons() {
        val isPlaying = playerManager.isPlaying
        val iconRes = if (isPlaying) R.drawable.ic_pause_24 else R.drawable.ic_play_24
        binding.playerSection.btnPlayPauseControls.setImageResource(iconRes)
    }

    private fun updatePlaybackSpeedUI(speed: Float) {
        val formatted = if (speed % 1f == 0f) "${speed.toInt()}x" else String.format(Locale.ROOT, "%.2gx", speed)
        binding.playerSection.btnPlaybackSpeed.text = formatted
    }

    private fun splitCurrentSegment() {
        val currentPos = playerManager.currentPosition
        viewModel.splitSegmentAt(currentPos)
    }

    private fun setInPoint() {
        val currentPos = playerManager.currentPosition
        viewModel.setInPoint(currentPos)
    }

    private fun setOutPoint() {
        val currentPos = playerManager.currentPosition
        viewModel.setOutPoint(currentPos)
    }

    override fun onDestroyView() {
        if (::segmentActionPopup.isInitialized) {
            segmentActionPopup.dismiss()
        }
        if (::topMessagePresenter.isInitialized) {
            topMessagePresenter.hideNow()
        }
        super.onDestroyView()
        _binding = null
    }

    private companion object {
        /**
         * How long the "Export complete" toast stays before the editor closes.
         *
         * Long enough to read three words, short enough that the transition does not feel like a
         * separate step the user has to wait through.
         */
        const val EXPORT_EXIT_DELAY_MS = 1200L
        const val SUBTITLE_FONT_STEP = 2
        const val SUBTITLE_SHADOW_STEP = 5
    }
}
