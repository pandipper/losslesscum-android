package com.tazztone.losslesscut.ui

import android.view.View
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.databinding.FragmentEditorBinding
import com.tazztone.losslesscut.launchFragmentInHiltContainer
import com.tazztone.losslesscut.viewmodel.VideoEditingViewModel
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The rotate and waveform entries are the only two sidebar buttons whose click target is a
 * container rather than a bare ImageButton. Both shipped broken: tapping them produced no ripple
 * and no action, which means the touch never reached a clickable view.
 *
 * These tests pin the structural invariants that make the tap land, so a future layout edit cannot
 * silently reintroduce the dead zone.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = HiltTestApplication::class)
class EditorSidebarTapTargetTest {

    @get:Rule
    var hiltRule = HiltAndroidRule(this)

    @BindValue
    @JvmField
    val viewModel: VideoEditingViewModel = mockk(relaxed = true)

    @BindValue
    @JvmField
    val playerManager: com.tazztone.losslesscut.ui.PlayerManager = mockk(relaxed = true)

    @Before
    fun init() {
        hiltRule.inject()
        io.mockk.every { viewModel.uiState } returns MutableStateFlow(
            com.tazztone.losslesscut.viewmodel.VideoEditingUiState.Initial
        )
        io.mockk.every { viewModel.uiEvents } returns emptyFlow()
        io.mockk.every { viewModel.waveformData } returns MutableStateFlow<FloatArray?>(null)
    }

    private fun getBinding(fragment: EditorFragment): FragmentEditorBinding {
        val field = EditorFragment::class.java.getDeclaredField("_binding")
        field.isAccessible = true
        return field.get(fragment) as FragmentEditorBinding
    }

    @Test
    fun `rotate button owns the click`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val binding = getBinding(this as EditorFragment)
            val button = binding.editingControls.btnRotate

            assertTrue("btnRotate must accept touches", button.isClickable)
            assertTrue("btnRotate must have a click listener", button.hasOnClickListeners())
            assertTrue("btnRotate must stay enabled", button.isEnabled)
        }
    }

    @Test
    fun `waveform button owns the click`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val binding = getBinding(this as EditorFragment)
            val button = binding.editingControls.btnWaveform

            assertTrue("btnWaveform must accept touches", button.isClickable)
            assertTrue("btnWaveform must have a click listener", button.hasOnClickListeners())
            // The old control was disabled whenever the clip reported no audio track, which made it
            // dead for every silent source — exactly the case where the user wants to check.
            assertTrue("btnWaveform must never be disabled", button.isEnabled)
        }
    }

    @Test
    fun `waveform button reports on-off state`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val binding = getBinding(this as EditorFragment)
            // Starts off: waveforms no longer read themselves on load.
            assertEquals(View.GONE, binding.editingControls.badgeWaveform.visibility)
        }
    }
}
