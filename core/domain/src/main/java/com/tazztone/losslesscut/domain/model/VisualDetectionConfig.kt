package com.tazztone.losslesscut.domain.model

/**
 * How frames are picked for visual analysis.
 *
 * [FRAME_STEP] decodes every frame and only analyses one in N. It is accurate but its cost grows
 * with the clip length, because decoding itself cannot be skipped — a two-hour file takes minutes
 * no matter how large N is.
 *
 * [SEEK_SAMPLE] jumps the extractor forward by a wall-clock interval and decodes only the frame it
 * lands on. Cost is proportional to the number of samples rather than the number of frames, so a
 * coarse scan over a long clip finishes in seconds. The tradeoff is that samples land on the
 * preceding sync frame, so positions are approximate — acceptable for rough cutting.
 */
public enum class VisualSampleMode {
    FRAME_STEP,
    SEEK_SAMPLE
}

public data class VisualDetectionConfig(
    val strategy: VisualStrategy,
    val sensitivityThreshold: Float,
    val minSegmentDurationMs: Long,
    val sampleIntervalFrames: Int = VisualDetectionConfigDefaults.DEFAULT_SAMPLE_INTERVAL_FRAMES,
    val sampleMode: VisualSampleMode = VisualSampleMode.FRAME_STEP,
    /**
     * Sampling period for [VisualSampleMode.SEEK_SAMPLE], in milliseconds. Only meaningful in that
     * mode; the frame-based interval is used otherwise.
     */
    val sampleIntervalMs: Long = VisualDetectionConfigDefaults.DEFAULT_SAMPLE_INTERVAL_MS
) {
    public companion object {
        private const val DURATION_1_MIN_MS = 60_000L
        private const val DURATION_5_MIN_MS = 300_000L
        private const val DURATION_20_MIN_MS = 1_200_000L
        public const val SMART_INTERVAL_1_FRAME: Int = 1
        public const val SMART_INTERVAL_2_FRAMES: Int = 2
        public const val SMART_INTERVAL_5_FRAMES: Int = 5
        public const val SMART_INTERVAL_10_FRAMES: Int = 10

        public fun calculateSmartInterval(durationMs: Long): Int = when {
            durationMs <= 0L -> SMART_INTERVAL_1_FRAME
            durationMs < DURATION_1_MIN_MS -> SMART_INTERVAL_1_FRAME
            durationMs < DURATION_5_MIN_MS -> SMART_INTERVAL_2_FRAMES
            durationMs < DURATION_20_MIN_MS -> SMART_INTERVAL_5_FRAMES
            else -> SMART_INTERVAL_10_FRAMES
        }
    }
}

public object VisualDetectionConfigDefaults {
    public const val DEFAULT_SAMPLE_INTERVAL_FRAMES: Int = 5

    /**
     * Default seek-sampling period: one frame every five minutes.
     *
     * This is a deliberately coarse "where are the big sections" scan, not an edit-quality pass.
     * A 150-minute clip yields about 30 samples and finishes in seconds.
     */
    public const val DEFAULT_SAMPLE_INTERVAL_MS: Long = 300_000L

    /** Selectable seek-sampling periods, coarsest last. */
    public val SAMPLE_INTERVAL_PRESETS_MS: List<Long> = listOf(
        5_000L, 15_000L, 60_000L, 300_000L
    )
}

public enum class VisualStrategy {
    SCENE_CHANGE,     // pHash inter-frame Hamming distance
    BLUR_QUALITY,     // Tenengrad / Laplacian variance
    FREEZE_FRAME,     // Pixel diff / histogram delta near-zero
    BLACK_FRAMES      // Mean luma < threshold
}

