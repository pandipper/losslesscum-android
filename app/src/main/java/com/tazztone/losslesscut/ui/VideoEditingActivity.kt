package com.tazztone.losslesscut.ui

import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.navigation.fragment.NavHostFragment
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.data.AppPreferences
import com.tazztone.losslesscut.databinding.ActivityVideoEditingBinding
import com.tazztone.losslesscut.domain.model.HashUtils
import com.tazztone.losslesscut.viewmodel.VideoEditingUiState
import com.tazztone.losslesscut.viewmodel.VideoEditingViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
@AndroidEntryPoint
class VideoEditingActivity : BaseActivity() {

    companion object {
        const val EXTRA_VIDEO_URIS = "com.tazztone.losslesscut.EXTRA_VIDEO_URIS"
        const val EXTRA_RESUME_SESSION = "com.tazztone.losslesscut.EXTRA_RESUME_SESSION"
        const val EXTRA_SESSION_ID = "com.tazztone.losslesscut.EXTRA_SESSION_ID"

        /**
         * Playhead position carried across the orientation change triggered by the rotate button.
         *
         * Switching orientation recreates the Activity, which releases the ExoPlayer; without this
         * the user would land back at 00:00 every time they flipped the layout.
         */
        const val EXTRA_RESUME_POSITION_MS = "com.tazztone.losslesscut.EXTRA_RESUME_POSITION_MS"
    }

    private val viewModel: VideoEditingViewModel by viewModels()
    private lateinit var binding: ActivityVideoEditingBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityVideoEditingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val videoUris = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(EXTRA_VIDEO_URIS, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(EXTRA_VIDEO_URIS)
        }

        if (videoUris.isNullOrEmpty()) {
            Toast.makeText(this, getString(R.string.invalid_video_uri), Toast.LENGTH_LONG).show()
            finish()
            return
        }

        hideSystemUI()
        observeOrientationPreference()

        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID)
            ?: HashUtils.sha256(videoUris.first().toString())

        if (savedInstanceState == null || viewModel.uiState.value is VideoEditingUiState.Initial) {
            if (intent.getBooleanExtra(EXTRA_RESUME_SESSION, false)) {
                viewModel.restoreSession(sessionId)
            } else {
                viewModel.initialize(videoUris, sessionId)
            }
        }

        if (savedInstanceState == null) setupNavigation()
    }

    /**
     * Mirrors the single orientation preference into this window.
     *
     * The editor's rotate button and the Settings orientation row write the same preference, so
     * neither is more authoritative. Collecting while the activity is started applies both the
     * current value on every resume and any change made from the Settings sheet while the editor
     * stays on screen.
     */
    private var appliedOrientation: String? = null

    private fun observeOrientationPreference() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                preferences.defaultOrientationFlow.collect { saved ->
                    applyOrientationPreference(saved)
                }
            }
        }
    }

    private fun applyOrientationPreference(saved: String) {
        if (saved == appliedOrientation) return
        appliedOrientation = saved
        val wantLandscape = saved == AppPreferences.ORIENTATION_LANDSCAPE
        requestedOrientation = if (wantLandscape) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    /**
     * Forces the layout into the other orientation, honoring the user's choice even when the
     * system auto-rotate lock is on. The playhead is handed to the recreated Activity so the
     * preview does not snap back to the start.
     *
     * The new orientation is also persisted as the default, so the rotate button and the settings
     * row stay in agreement instead of the button only affecting the current session.
     */
    fun toggleOrientation(playheadMs: Long) {
        val config = resources.configuration
        val currentlyLandscape = config.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val goingLandscape = !currentlyLandscape
        val target = if (currentlyLandscape) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        intent.putExtra(EXTRA_RESUME_POSITION_MS, playheadMs)

        lifecycleScope.launch {
            preferences.setDefaultOrientation(
                if (goingLandscape) AppPreferences.ORIENTATION_LANDSCAPE
                else AppPreferences.ORIENTATION_PORTRAIT
            )
            requestedOrientation = target
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        viewModel.onUserInteraction()
    }

    override fun onStop() {
        viewModel.saveSessionIfDirty()
        super.onStop()
    }

    private fun setupNavigation() {
        val navHostFragment = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        val navController = navHostFragment.navController
        val navGraph = navController.navInflater.inflate(R.navigation.nav_graph)
        navGraph.setStartDestination(R.id.editorFragment)
        navController.graph = navGraph
    }

    private fun hideSystemUI() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }
}
