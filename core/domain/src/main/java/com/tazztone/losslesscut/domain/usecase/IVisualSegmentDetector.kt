package com.tazztone.losslesscut.domain.usecase

import com.tazztone.losslesscut.domain.model.FrameAnalysis
import com.tazztone.losslesscut.domain.model.VisualSampleMode
import com.tazztone.losslesscut.domain.model.VisualStrategy

public interface IVisualSegmentDetector {
    /**
     * Analyses frames to locate visual boundaries.
     *
     * [sampleMode] selects between decoding every frame and analysing one in
     * [sampleIntervalFrames], versus jumping the extractor forward by [sampleIntervalMs] and
     * decoding only the landing frame. The latter is orders of magnitude cheaper on long clips and
     * is what makes a coarse scan over a two-hour file finish in seconds.
     */
    public suspend fun analyze(
        uri: String,
        sampleIntervalFrames: Int,
        strategy: VisualStrategy = VisualStrategy.FREEZE_FRAME,
        onProgress: (processed: Int, total: Int) -> Unit = { _, _ -> },
        sampleMode: VisualSampleMode = VisualSampleMode.FRAME_STEP,
        sampleIntervalMs: Long = 0L
    ): List<FrameAnalysis>
}
