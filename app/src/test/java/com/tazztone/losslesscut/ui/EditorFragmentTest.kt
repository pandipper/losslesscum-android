package com.tazztone.losslesscut.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.databinding.FragmentEditorBinding
import com.tazztone.losslesscut.viewmodel.VideoEditingViewModel
import com.tazztone.losslesscut.launchFragmentInHiltContainer
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = HiltTestApplication::class)
class EditorFragmentTest {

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
        io.mockk.every { viewModel.uiState } returns MutableStateFlow(com.tazztone.losslesscut.viewmodel.VideoEditingUiState.Initial)
        io.mockk.every { viewModel.uiEvents } returns emptyFlow()
        io.mockk.every { viewModel.waveformData } returns MutableStateFlow<FloatArray?>(null)
    }

    private fun getBinding(fragment: EditorFragment): FragmentEditorBinding {
        val field = EditorFragment::class.java.getDeclaredField("_binding")
        field.isAccessible = true
        return field.get(fragment) as FragmentEditorBinding
    }

    @Test
    fun `fragment should initialize without crash`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val fragment = this as EditorFragment
            val binding = getBinding(fragment)
            // Verify critical components exist
            assert(binding.navBar.root != null)
            assert(binding.editingControls.root != null)
            assert(binding.playerSection.root != null)
            assert(binding.seekerContainer.root != null)
        }
    }

    @Test
    fun `duration badge is top aligned and does not fill player width`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val binding = getBinding(this as EditorFragment)
            val params = binding.playerSection.tvDuration.layoutParams as FrameLayout.LayoutParams

            assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, params.width)
            assertEquals(0, binding.playerSection.tvDuration.background?.alpha ?: 0)
            assertTrue(params.gravity and Gravity.TOP == Gravity.TOP)
            assertTrue(params.gravity and Gravity.START == Gravity.START)
        }
    }

    @Test
    @Config(qualifiers = "land")
    fun `fragment should initialize without crash in landscape`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val fragment = this as EditorFragment
            val binding = getBinding(fragment)
            // Verify sidebars exist in landscape
            assert(view?.findViewById<View>(R.id.navSidebar) != null)
            assert(view?.findViewById<View>(R.id.editingControlsSidebar) != null)
            
            // Verify critical views resolve
            assert(binding.navBar.btnExport != null)
            assert(binding.editingControls.btnRotate != null)
        }
    }

    @Test
    fun `clicking split button should call viewModel splitSegmentAt`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val binding = getBinding(this as EditorFragment)
            binding.editingControls.btnSplit.performClick()
            io.mockk.verify { viewModel.splitSegmentAt(any()) }
        }
    }

    @Test
    fun `timeline row exposes the nine controls in order`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val binding = getBinding(this as EditorFragment)
            val row = binding.playerSection.nudgeControlsContainer

            assertEquals(9, row.childCount)
            assertEquals(R.id.btnSetInTimeline, row.getChildAt(0).id)
            assertEquals(R.id.btnPrevCut, row.getChildAt(1).id)
            assertEquals(R.id.btnUndo, row.getChildAt(2).id)
            assertEquals(R.id.btnHoldStepSize, row.getChildAt(3).id)
            assertEquals(R.id.btnPlayPauseControls, row.getChildAt(4).id)
            assertEquals(R.id.btnPlaybackSpeed, row.getChildAt(5).id)
            assertEquals(R.id.btnRedo, row.getChildAt(6).id)
            assertEquals(R.id.btnNextCut, row.getChildAt(7).id)
            assertEquals(R.id.btnSetOutTimeline, row.getChildAt(8).id)

            // Every cell shares the width evenly instead of the old centred cluster.
            for (i in 0 until row.childCount) {
                val params = row.getChildAt(i).layoutParams as android.widget.LinearLayout.LayoutParams
                assertEquals(0, params.width)
                assertEquals(1f, params.weight)
            }
        }
    }

    @Test
    fun `sidebars expose six entries each`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val binding = getBinding(this as EditorFragment)
            assertEquals(6, binding.navBar.root.childCount)
            assertEquals(6, binding.editingControls.root.childCount)
        }
    }

    @Test
    fun `clicking delete button should call viewModel markSegmentDiscarded`() {
        val segmentId = java.util.UUID.randomUUID()
        val segments = listOf(com.tazztone.losslesscut.domain.model.TrimSegment(id = segmentId, startMs = 0, endMs = 1000))
        val state = com.tazztone.losslesscut.viewmodel.VideoEditingUiState.Success(
            clips = emptyList(),
            keyframes = emptyList(),
            segments = segments,
            selectedSegmentId = segmentId
        )
        io.mockk.every { viewModel.uiState } returns kotlinx.coroutines.flow.MutableStateFlow(state)

        launchFragmentInHiltContainer<EditorFragment> {
            val binding = getBinding(this as EditorFragment)
            binding.editingControls.btnDelete.performClick()
            io.mockk.verify { viewModel.markSegmentDiscarded(segmentId) }
        }
    }

    @Test
    fun `selecting segment in seeker should call viewModel selectSegment`() {
        launchFragmentInHiltContainer<EditorFragment> {
            val binding = getBinding(this as EditorFragment)
            val id = java.util.UUID.randomUUID()
            binding.seekerContainer.customVideoSeeker.onSegmentSelected?.invoke(id)
            io.mockk.verify { viewModel.selectSegment(id) }
        }
    }
}
