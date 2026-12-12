package com.tazztone.losslesscut.customviews

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.tazztone.losslesscut.R
import com.tazztone.losslesscut.domain.model.SegmentAction
import com.tazztone.losslesscut.domain.usecase.SilenceDetectionUseCase

/**
 * Extracted rendering logic for CustomVideoSeeker to reduce class size.
 */
internal class SeekerRenderer(private val seeker: CustomVideoSeeker) {

    companion object {
        private const val WAVEFORM_STROKE_WIDTH = 2f
        private const val SILENCE_PREVIEW_COLOR = 0xBB000000.toInt()
        private const val THRESHOLD_MASK_COLOR = 0x6600FFFF.toInt()
        private const val DROPPED_SILENCE_COLOR = 0x88FF0000.toInt()
        private const val BRIDGED_NOISE_COLOR = 0x88FFFF00.toInt()
        private const val VISUAL_SCENE_CHANGE_COLOR = Color.WHITE
        private const val VISUAL_BLACK_FRAMES_COLOR = 0xCC000000.toInt()
        private const val VISUAL_FREEZE_FRAME_COLOR = 0xBB3F51B5.toInt() // Indigo
        private const val VISUAL_BLUR_QUALITY_COLOR = 0xBB9C27B0.toInt() // Purple
        private const val VISUAL_KEEP_PREVIEW_COLOR = 0x884CAF50.toInt() // Soft green for Keep mode
        /** Cyan, matching the accent the merge button takes while it is active. */
        private const val MERGE_BAND_COLOR = 0xE600C8FF.toInt()
        private const val PLAYHEAD_STROKE_WIDTH = 5f
        private const val KEYFRAME_STROKE_WIDTH = 2f
        private const val SELECTED_BORDER_WIDTH = 12f
        private const val HIGHLIGHTED_HANDLE_STROKE_WIDTH = 14f
        private const val HANDLE_STROKE_WIDTH = 10f
        private const val ZOOM_HINT_TEXT_SIZE = 64f
        private const val ZOOM_HINT_SHADOW_RADIUS = 4f
        private const val ZOOM_HINT_SHADOW_OFFSET_X = 2f
        private const val ZOOM_HINT_SHADOW_OFFSET_Y = 2f
        private const val ZOOM_HINT_BG_COLOR = "#99000000"
        private const val TIME_LABEL_TEXT_SIZE = 30f
        private const val FINGER_STROKE_WIDTH = 4f
        private const val HANDLE_CIRCLE_RADIUS = 25f
        private const val HANDLE_CIRCLE_OFFSET_Y = 25f
        private const val TIME_TICK_HEIGHT = 30f
        private const val TIME_TEXT_OFFSET_Y = 40f
        private const val PLAYHEAD_ARROW_SIDE = 10f
        private const val PLAYHEAD_ARROW_TIP_Y = 25f
        private const val PLAYHEAD_ROUND_RECT_RADIUS = 10f
        private const val ARROW_SIZE = 30f
        private const val ARROW_OFFSET_BASE = 60f
        private const val ARROW_OFFSET_ANIM = 30f
        private const val ALPHA_MAX = 255
        private const val WAVEFORM_HEIGHT_SCALE = 0.95f
        private const val WAVEFORM_MIN_AMP_THRESHOLD = 0.02f
        private const val WAVEFORM_MIN_AMP_VALUE = 0.01f
        private const val WAVEFORM_BAR_MIN_HALF = 2f
        private const val PLAYHEAD_HANDLE_WIDTH = 40f
        private const val PLAYHEAD_HANDLE_HEIGHT = 50f
        private const val ZOOM_HINT_PADDING = 40f
        private const val ZOOM_HINT_BG_RADIUS = 20f
        private const val ZOOM_HINT_FINGER_RADIUS = 15f
        private const val ZOOM_HINT_FINGER_SPACING_BASE = 60f
        private const val ZOOM_HINT_FINGER_SPACING_ANIM = 100f
        private const val ZOOM_HINT_FINGER_RADIUS_SHRINK = 0.5f
        private const val ZOOM_HINT_Y_OFFSET_SCALE = 1.5f
        private const val CACHE_TILE_SIZE = 2048
        /** Smallest gap allowed between two gradient stops; keeps LinearGradient from throwing. */
        private const val MIN_GRADIENT_STOP = 0.001f
        private const val DURATION_3S = 3000L
        private const val DURATION_10S = 10000L
        private const val DURATION_60S = 60000L
        private const val DURATION_180S = 180000L
        private const val DURATION_10MIN = 600000L
        private const val DURATION_30MIN = 1800000L
        private const val DURATION_1H = 3600000L
        private const val STEP_500MS = 500L
        private const val STEP_1S = 1000L
        private const val STEP_5S = 5000L
        private const val STEP_15S = 15000L
        private const val STEP_30S = 30000L
        private const val STEP_60S = 60000L
        private const val STEP_5MIN = 300000L
        private const val STEP_10MIN = 600000L
        private const val STEP_30MIN = 1800000L

        /**
         * Label intervals from finest to coarsest. The renderer walks forward from the tier that
         * matches the visible span until labels are at least [MIN_LABEL_SPACING_PX] apart.
         */
        private val LABEL_STEPS_MS = longArrayOf(
            STEP_500MS, STEP_1S, STEP_5S, STEP_15S,
            STEP_60S, STEP_5MIN, STEP_10MIN, STEP_30MIN
        )

        /** Minimum horizontal gap between two time labels before the tier escalates. */
        private const val MIN_LABEL_SPACING_PX = 110f

        private const val LOCK_BODY_HALF = 13f
        private const val LOCK_CORNER_RADIUS = 4f
        private const val LOCK_ICON_Y_RATIO = 0.62f

        /** Below this on-screen width the padlock would overlap the edge handles. */
        private const val LOCK_ICON_MIN_SEGMENT_WIDTH = 60f

        /** Merge badge geometry, in pixels along the top edge of a grouped segment. */
        private const val MERGE_BAND_TOP = 4f
        private const val MERGE_BAND_HEIGHT = 26f
        private const val MERGE_BAND_MIN_WIDTH = 24f
        private const val MERGE_LABEL_MIN_WIDTH = 46f
        private const val MERGE_LABEL_TEXT_SIZE = 20f
        private const val MERGE_LABEL_BASELINE_INSET = 7f
    }

    private val segmentRect = RectF()
    private val playheadPath = Path()
    private val arrowPath = Path()

    // Paints
    val waveformPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = WAVEFORM_STROKE_WIDTH
        style = Paint.Style.STROKE
    }

    val silencePreviewPaint = Paint().apply {
        color = SILENCE_PREVIEW_COLOR
        style = Paint.Style.FILL
    }

    val thresholdMaskPaint = Paint().apply {
        color = THRESHOLD_MASK_COLOR
        style = Paint.Style.FILL
    }

    val droppedSilencePaint = Paint().apply {
        color = DROPPED_SILENCE_COLOR
        style = Paint.Style.FILL
    }

    val bridgedNoisePaint = Paint().apply {
        color = BRIDGED_NOISE_COLOR
        style = Paint.Style.FILL
    }

    val playheadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { 
        color = Color.WHITE
        strokeWidth = PLAYHEAD_STROKE_WIDTH 
    }

    val playheadTrianglePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { 
        color = Color.RED 
        style = Paint.Style.FILL 
    }

    val keyframePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { 
        color = Color.YELLOW 
        strokeWidth = KEYFRAME_STROKE_WIDTH 
    }

    /**
     * Tick marks under the time labels. Deliberately separate from [keyframePaint]: keyframe
     * markers are no longer drawn on the timeline, and sharing the paint meant hiding them also
     * removed the ruler ticks.
     */
    val timeTickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#66FFFFFF")
        strokeWidth = KEYFRAME_STROKE_WIDTH
    }

    /** Padlock indicator for locked segments. */
    private val lockIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    val keepSegmentPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    val selectedBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.CYAN
        style = Paint.Style.STROKE
        strokeWidth = SELECTED_BORDER_WIDTH
    }

    val selectedOverlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(0x44, 0, 255, 255)
        style = Paint.Style.FILL
    }

    val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = HANDLE_STROKE_WIDTH
        strokeCap = Paint.Cap.ROUND
    }

    val highlightedHandlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.CYAN
        strokeWidth = HIGHLIGHTED_HANDLE_STROKE_WIDTH
        strokeCap = Paint.Cap.ROUND
    }

    val zoomHintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { 
        color = Color.WHITE
        textSize = ZOOM_HINT_TEXT_SIZE
        textAlign = Paint.Align.CENTER
        setShadowLayer(ZOOM_HINT_SHADOW_RADIUS, ZOOM_HINT_SHADOW_OFFSET_X, ZOOM_HINT_SHADOW_OFFSET_Y, Color.BLACK)
    }

    val zoomHintBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor(ZOOM_HINT_BG_COLOR)
        style = Paint.Style.FILL
    }

    val timeLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.LTGRAY
        textSize = TIME_LABEL_TEXT_SIZE
        textAlign = Paint.Align.CENTER
    }

    private val zoomHintBgRect = RectF()
    private val playheadHandleRect = RectF()
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val ghostRenderer = SeekerGhostRenderer(seeker, this)

    val fingerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = FINGER_STROKE_WIDTH
    }

    val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val splitMarkerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = VISUAL_SCENE_CHANGE_COLOR
        strokeWidth = 3f
    }

    val splitPreviewPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        strokeWidth = 4f
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(12f, 8f), 0f)
    }

    /** Solid band marking a segment that will be merged with its group. */
    private val mergeBandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = MERGE_BAND_COLOR
        style = Paint.Style.FILL
    }

    private val mergeLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.LEFT
        isFakeBoldText = true
    }

    /**
     * Twelve palettes for KEEP segments, cycled in order.
     *
     * Each palette is a bright saturated top band plus a light body, drawn as a **vertical**
     * gradient: the band sits at the top edge of the track and the colour fades downward. This is
     * what makes a segment read as a segment — the top edge is the boundary the user actually
     * aims at, so it carries the strongest colour, while the body stays pale enough that the
     * waveform and playhead remain legible on top of it.
     *
     * Twelve entries double the cycle length of the old six, which keeps a long timeline from
     * showing "segment 1 and segment 7 look the same".
     */
    private val keepPalettes = arrayOf(
        intArrayOf(0xFF83C5FF.toInt(), 0xFF5496D6.toInt(), 0xFF244B78.toInt()), // Blue
        intArrayOf(0xFFFF9992.toInt(), 0xFFD6605C.toInt(), 0xFF792F39.toInt()), // Red
        intArrayOf(0xFFA1E6A9.toInt(), 0xFF60B270.toInt(), 0xFF315F43.toInt()), // Green
        intArrayOf(0xFFFFC17D.toInt(), 0xFFDE9448.toInt(), 0xFF805020.toInt()), // Orange
        intArrayOf(0xFFC3A5FF.toInt(), 0xFF926ED4.toInt(), 0xFF50377D.toInt()), // Purple
        intArrayOf(0xFFF8DF82.toInt(), 0xFFD6BA48.toInt(), 0xFF786526.toInt()), // Gold
        intArrayOf(0xFF82DED5.toInt(), 0xFF40AAA4.toInt(), 0xFF225F63.toInt()), // Teal
        intArrayOf(0xFFFF9DD0.toInt(), 0xFFCC64AC.toInt(), 0xFF74365F.toInt()), // Pink
        intArrayOf(0xFFC9E98A.toInt(), 0xFF96BE52.toInt(), 0xFF536D2B.toInt()), // Lime
        intArrayOf(0xFFA1ADFF.toInt(), 0xFF6474D6.toInt(), 0xFF343E85.toInt()), // Indigo
        intArrayOf(0xFFFFA8B9.toInt(), 0xFFD6708C.toInt(), 0xFF793B51.toInt()), // Rose
        intArrayOf(0xFFD0BCA5.toInt(), 0xFF9E8A74.toInt(), 0xFF594A3C.toInt())  // Taupe
    )

    /**
     * Alpha applied to the palette for the segment body, and to the top band.
     *
     * The band is nearly opaque so the boundary pops. The body was originally 0x38..0x1E, which on
     * a black background read as no colour at all; tests on device showed the band alone carries
     * the whole visual cue and the segments still looked empty. 0x99 keeps the hue readable while
     * the waveform and playhead are drawn on top at higher contrast.
     */
    private val keepBodyAlpha = intArrayOf(0x99, 0x80, 0x66)
    private val keepBandAlpha = 0xFF

    /** Height of the saturated top band, as a fraction of the track height. */
    private val keepBandHeightRatio = 0.16f

    private var cachedShaderHeight = -1
    private var cachedShaders: Array<android.graphics.LinearGradient> = emptyArray()

    /**
     * Vertical shaders, one per palette, spanning y=0..height.
     *
     * Because the gradient runs top-to-bottom it is independent of the horizontal scroll and zoom,
     * so a pan or zoom never rebuilds them — only a height change does. That removes the per-segment
     * shader cache the horizontal version needed.
     */
    private fun verticalShaders(height: Int): Array<android.graphics.LinearGradient> {
        if (height == cachedShaderHeight && cachedShaders.isNotEmpty()) return cachedShaders
        val safeHeight = height.coerceAtLeast(1).toFloat()
        val bandPx = (safeHeight * keepBandHeightRatio).coerceAtLeast(1f)
        cachedShaders = Array(keepPalettes.size) { index ->
            val palette = keepPalettes[index]
            val colors = intArrayOf(
                withAlpha(palette[0], keepBandAlpha),
                withAlpha(palette[1], keepBodyAlpha[0]),
                withAlpha(palette[2], keepBodyAlpha[1]),
                withAlpha(palette[2], keepBodyAlpha[2])
            )
            // The band occupies the first stretch of the track; the rest fades through the palette.
            // Stops must increase strictly or LinearGradient throws, and on a freshly inflated view
            // the height can momentarily be a few pixels, collapsing three stops onto 1.0.
            val stops = floatArrayOf(0f, bandPx / safeHeight, (bandPx * 2f) / safeHeight, 1f)
            for (i in 1 until stops.size) {
                if (stops[i] <= stops[i - 1]) {
                    stops[i] = (stops[i - 1] + MIN_GRADIENT_STOP).coerceAtMost(1f)
                }
            }
            // If the clamp still could not open a gap, fall back to evenly spaced stops.
            val positions = if (stops[3] <= stops[2]) {
                floatArrayOf(0f, 0.34f, 0.67f, 1f)
            } else {
                stops
            }
            android.graphics.LinearGradient(
                0f, 0f, 0f, safeHeight,
                colors, positions,
                android.graphics.Shader.TileMode.CLAMP
            )
        }
        cachedShaderHeight = height
        return cachedShaders
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

    fun updateWaveformColor(color: Int) {
        // The waveform now sits on a coloured segment body instead of near-black, so it needs more
        // contrast than the old 0x55 to stay readable over the 0x99 fills.
        waveformPaint.color = Color.argb(0xAA, Color.red(color), Color.green(color), Color.blue(color))
    }

    fun updateAccentColor(color: Int) {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        thresholdMaskPaint.color = Color.argb(0x66, r, g, b)
        droppedSilencePaint.color = Color.argb(0x88, r, g, b)
        bridgedNoisePaint.color = Color.argb(0x88, r, g, b)
        selectedBorderPaint.color = color
        selectedOverlayPaint.color = Color.argb(0x44, r, g, b)
        highlightedHandlePaint.color = color
    }

    internal val waveformCache = WaveformCache()

    fun drawWaveform(canvas: Canvas) {
        seeker.waveformData?.let {
            val midY = seeker.height / 2f
            val maxAvailableHeight = midY * WAVEFORM_HEIGHT_SCALE

            seeker.noiseThresholdPreview?.let { threshold ->
                val thresholdH = (threshold * maxAvailableHeight).coerceIn(1f, maxAvailableHeight)
                canvas.drawRect(
                    seeker.scrollOffsetX, midY - thresholdH,
                    seeker.scrollOffsetX + seeker.width, midY + thresholdH,
                    thresholdMaskPaint
                )
            }

            waveformCache.draw(canvas)
        }
    }

    internal inner class WaveformCache {
        // Keep ~50MB of bitmaps (2048 * 200 * 4 ~= 1.6MB per tile -> 30 tiles)
        private val cache = android.util.LruCache<Int, android.graphics.Bitmap>(30)

        private var lastData: FloatArray? = null
        private var lastZoom: Float = -1f
        private var lastHeight: Int = -1
        private var lastWidth: Int = -1
        private var lastColor: Int = -1

        fun draw(canvas: Canvas) {
            val currentData = seeker.waveformData ?: return
            val currentZoom = seeker.zoomFactor
            val currentHeight = seeker.height
            val currentWidth = seeker.width
            val currentColor = waveformPaint.color

            if (shouldInvalidate(currentData, currentZoom, currentHeight, currentWidth, currentColor)) {
                cache.evictAll()
                lastData = currentData
                lastZoom = currentZoom
                lastHeight = currentHeight
                lastWidth = currentWidth
                lastColor = currentColor
            }

            val timelineStart = seeker.timeToX(0).toInt()
            val timelineEnd = seeker.timeToX(seeker.videoDurationMs).toInt()

            val visibleStart = seeker.scrollOffsetX.toInt()
            val visibleEnd = (seeker.scrollOffsetX + seeker.width).toInt()

            val drawStart = visibleStart.coerceAtLeast(timelineStart)
            val drawEnd = visibleEnd.coerceAtMost(timelineEnd)

            if (drawStart >= drawEnd) return

            val startTile = drawStart / CACHE_TILE_SIZE
            val endTile = drawEnd / CACHE_TILE_SIZE

            for (i in startTile..endTile) {
                var bitmap = cache.get(i)
                if (bitmap == null || bitmap.isRecycled) {
                    bitmap = generateTile(i, currentData, timelineStart, timelineEnd)
                    cache.put(i, bitmap)
                }
                canvas.drawBitmap(bitmap, (i * CACHE_TILE_SIZE).toFloat(), 0f, bitmapPaint)
            }
        }

        private fun shouldInvalidate(
            data: FloatArray,
            zoom: Float,
            h: Int,
            w: Int,
            color: Int
        ): Boolean {
            return lastData !== data ||
                lastZoom != zoom ||
                lastHeight != h ||
                lastWidth != w ||
                lastColor != color
        }

        private fun generateTile(index: Int, data: FloatArray, timelineStart: Int, timelineEnd: Int): android.graphics.Bitmap {
            val height = seeker.height.coerceAtLeast(1)
            val bitmap = android.graphics.Bitmap.createBitmap(CACHE_TILE_SIZE, height, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            val tileStartPx = index * CACHE_TILE_SIZE
            val tileEndPx = (index + 1) * CACHE_TILE_SIZE

            // Translate so we can draw using world coordinates relative to the tile start
            canvas.translate(-tileStartPx.toFloat(), 0f)

            // Optimized math logic
            val midY = height / 2f
            val maxAvailableHeight = midY * WAVEFORM_HEIGHT_SCALE

            // Calculate effective range for this tile
            val loopStart = tileStartPx.coerceAtLeast(timelineStart)
            val loopEnd = (tileEndPx - 1).coerceAtMost(timelineEnd)

            if (loopStart > loopEnd) return bitmap

            // Math optimization: map pixel to index directly
            // availableWidth = timelineEnd - timelineStart
            // bucketIdx = ((px - timelineStart) / availableWidth) * (data.size - 1)
            val availableWidth = (timelineEnd - timelineStart).toFloat()
            if (availableWidth <= 0) return bitmap

            val samplesPerPixel = (data.size - 1) / availableWidth

            for (px in loopStart..loopEnd) {
                val bucketIdx = ((px - timelineStart) * samplesPerPixel).toInt().coerceIn(0, data.size - 1)
                val amp = data[bucketIdx]
                val amplifiedAmp = if (amp < WAVEFORM_MIN_AMP_THRESHOLD) WAVEFORM_MIN_AMP_VALUE else amp
                val barHalf = (amplifiedAmp * maxAvailableHeight).coerceIn(WAVEFORM_BAR_MIN_HALF, maxAvailableHeight)

                canvas.drawLine(px.toFloat(), midY - barHalf, px.toFloat(), midY + barHalf, waveformPaint)
            }

            return bitmap
        }
    }

    fun drawSilencePreviews(canvas: Canvas) {
        val result = seeker.rawSilenceResult
        if (result == null) {
            drawSimpleSilencePreviews(canvas, seeker.detectionPreviewRanges)
            return
        }
        when (seeker.activeSilenceVisualMode) {
            CustomVideoSeeker.SilenceVisualMode.NONE -> drawSimpleSilencePreviews(canvas, result.finalRanges)
            else -> ghostRenderer.drawSpecialSilenceOverlay(canvas, result)
        }
    }

    internal fun drawSimpleSilencePreviews(canvas: Canvas, ranges: List<LongRange>) {
        val strategy = seeker.visualStrategy
        val useSplitMarkers = strategy == com.tazztone.losslesscut.domain.model.VisualStrategy.SCENE_CHANGE
        
        val paintColor = if (seeker.detectionMode == SilenceDetectionUseCase.DetectionMode.KEEP_RANGES) {
            VISUAL_KEEP_PREVIEW_COLOR
        } else {
            when (strategy) {
                com.tazztone.losslesscut.domain.model.VisualStrategy.BLACK_FRAMES -> VISUAL_BLACK_FRAMES_COLOR
                com.tazztone.losslesscut.domain.model.VisualStrategy.FREEZE_FRAME -> VISUAL_FREEZE_FRAME_COLOR
                com.tazztone.losslesscut.domain.model.VisualStrategy.BLUR_QUALITY -> VISUAL_BLUR_QUALITY_COLOR
                else -> SILENCE_PREVIEW_COLOR
            }
        }
        silencePreviewPaint.color = paintColor

        ranges.forEach { range ->
            val startX = seeker.timeToX(range.first)
            val endX = seeker.timeToX(range.last)
            if (useSplitMarkers) {
                // Draw vertical split line
                canvas.drawLine(startX, 0f, startX, seeker.height.toFloat(), splitMarkerPaint)
            } else {
                canvas.drawRect(startX, 0f, endX, seeker.height.toFloat(), silencePreviewPaint)
            }
        }
    }


    fun drawSegments(canvas: Canvas) {
        var keepSegmentIndex = 0
        val shaders = if (seeker.height > 0) verticalShaders(seeker.height) else emptyArray()
        for (segment in seeker.segments) {
            if (segment.action == SegmentAction.DISCARD) continue
            val startX = seeker.timeToX(segment.startMs)
            val endX = seeker.timeToX(segment.endMs)
            val isSelected = segment.id == seeker.selectedSegmentId
            segmentRect.set(startX, 0f, endX, seeker.height.toFloat())
            val paletteIndex = keepSegmentIndex % keepPalettes.size
            // Vertical gradients ignore x entirely, so one shader per palette covers every segment
            // regardless of scroll or zoom.
            keepSegmentPaint.shader = shaders.getOrNull(paletteIndex)
            if (keepSegmentPaint.shader == null) {
                keepSegmentPaint.color = withAlpha(keepPalettes[paletteIndex][1], keepBodyAlpha[0])
            }
            canvas.drawRect(segmentRect, keepSegmentPaint)
            keepSegmentPaint.shader = null
            if (isSelected) {
                canvas.drawRect(segmentRect, selectedOverlayPaint)
            }
            keepSegmentIndex++

            val activeHandlePaint = if (isSelected) highlightedHandlePaint else handlePaint

            // A locked segment is drawn with dashed edges so it reads as pinned even before the
            // padlock is noticed; the padlock itself sits mid-span where a stray tap cannot unlock.
            if (segment.isLocked) {
                drawLockedLockIcon(canvas, startX, endX)
            }

            canvas.drawLine(startX, 0f, startX, seeker.height.toFloat(), activeHandlePaint)
            val circleY = HANDLE_CIRCLE_OFFSET_Y
            canvas.drawCircle(startX, circleY, HANDLE_CIRCLE_RADIUS, activeHandlePaint)
            if (seeker.showHandleHint) drawHandleArrow(canvas, startX, circleY, true)
            
            canvas.drawLine(endX, 0f, endX, seeker.height.toFloat(), activeHandlePaint)
            canvas.drawCircle(endX, circleY, HANDLE_CIRCLE_RADIUS, activeHandlePaint)
            if (seeker.showHandleHint) drawHandleArrow(canvas, endX, circleY, false)
            
            if (isSelected) {
                canvas.drawRect(segmentRect, selectedBorderPaint)
            }

            // A merge group is drawn as a labelled band across the top of each member, so the
            // grouping is visible without opening a dialog. Members of the same group share the
            // label number; the band is what tells the user these cuts will leave as one file.
            segment.mergeGroupId?.let { groupId ->
                drawMergeGroupBand(canvas, startX, endX, groupId)
            }
        }
    }

    /**
     * Draws the merge badge for one segment: a filled strip along the top edge plus the group
     * number.
     *
     * Kept to the top edge because the handles own the middle and the bottom is the waveform. The
     * number is the group id, which is what the toolbar reports while collecting; a user who merges
     * two separate sets sees 1 and 2 rather than an undifferentiated colour.
     */
    private fun drawMergeGroupBand(canvas: Canvas, startX: Float, endX: Float, groupId: Int) {
        val width = endX - startX
        if (width < MERGE_BAND_MIN_WIDTH) return
        val top = MERGE_BAND_TOP
        val bottom = top + MERGE_BAND_HEIGHT
        canvas.drawRect(startX, top, endX, bottom, mergeBandPaint)

        if (width < MERGE_LABEL_MIN_WIDTH) return
        mergeLabelPaint.textSize = MERGE_LABEL_TEXT_SIZE
        val label = groupId.toString()
        val textWidth = mergeLabelPaint.measureText(label)
        val centerX = (startX + endX) / 2f
        canvas.drawText(label, centerX - textWidth / 2f, bottom - MERGE_LABEL_BASELINE_INSET, mergeLabelPaint)
    }

    /**
     * Draws a small padlock at the horizontal midpoint of a locked segment.
     *
     * Purely an indicator. Touching it does nothing on purpose: unlocking is only available from
     * the toolbar toggle, which is how the feature was specified.
     */
    private fun drawLockedLockIcon(canvas: Canvas, startX: Float, endX: Float) {
        val centerX = (startX + endX) / 2f
        if (centerX < seeker.scrollOffsetX || centerX > seeker.scrollOffsetX + seeker.width) return
        if (endX - startX < LOCK_ICON_MIN_SEGMENT_WIDTH) return

        val centerY = seeker.height * LOCK_ICON_Y_RATIO
        val bodyHalf = LOCK_BODY_HALF
        val bodyTop = centerY
        val bodyBottom = centerY + bodyHalf * 2

        canvas.drawRoundRect(
            centerX - bodyHalf, bodyTop, centerX + bodyHalf, bodyBottom,
            LOCK_CORNER_RADIUS, LOCK_CORNER_RADIUS, lockIconPaint
        )
        // Shackle: an arc sitting on top of the body.
        canvas.drawArc(
            centerX - bodyHalf * 0.62f, bodyTop - bodyHalf * 1.15f,
            centerX + bodyHalf * 0.62f, bodyTop + bodyHalf * 0.55f,
            180f, 180f, false, lockIconPaint
        )
    }

    fun drawSplitPreview(canvas: Canvas) {
        val splitTimeMs = seeker.splitPreviewTimeMs ?: return
        if (splitTimeMs < 0 || splitTimeMs > seeker.videoDurationMs) return
        val x = seeker.timeToX(splitTimeMs)
        canvas.drawLine(x, 0f, x, seeker.height.toFloat(), splitPreviewPaint)
    }

    fun drawTimeLabels(canvas: Canvas, startTime: Long, endTime: Long) {
        val visibleDuration = endTime - startTime
        val stepMs = getLabelStepMs(visibleDuration, avoidCrowding = true)
        var currentTime = (startTime / stepMs) * stepMs
        if (currentTime < startTime) currentTime += stepMs

        while (currentTime <= endTime) {
            val x = seeker.timeToX(currentTime)
            canvas.drawLine(x, seeker.height - TIME_TICK_HEIGHT, x, seeker.height.toFloat(), timeTickPaint)
            canvas.drawText(seeker.formatTimeShort(currentTime), x, seeker.height - TIME_TEXT_OFFSET_Y, timeLabelPaint)
            currentTime += stepMs
        }
    }

    /**
     * Chooses a label interval for the currently visible span.
     *
     * [avoidCrowding] applies a minimum on-screen spacing check and escalates the interval until
     * consecutive labels are far enough apart. Without it a long video at zoom 1x packed every
     * minute tick into a few pixels and the labels rendered as an unreadable smear.
     */
    private fun getLabelStepMs(visibleDuration: Long, avoidCrowding: Boolean): Long {
        var index = when {
            visibleDuration < DURATION_3S -> 0
            visibleDuration < DURATION_10S -> 1
            visibleDuration < DURATION_60S -> 2
            visibleDuration < DURATION_180S -> 3
            visibleDuration < DURATION_10MIN -> 4
            visibleDuration < DURATION_30MIN -> 5
            visibleDuration < DURATION_1H -> 6
            else -> 7
        }
        if (!avoidCrowding) return LABEL_STEPS_MS[index]

        while (index < LABEL_STEPS_MS.lastIndex) {
            val step = LABEL_STEPS_MS[index]
            val width = seeker.durationToWidth(step)
            if (width >= MIN_LABEL_SPACING_PX || width <= 0f) break
            index++
        }
        return LABEL_STEPS_MS[index]
    }

    fun drawPlayhead(canvas: Canvas) {
        val seekX = seeker.timeToX(seeker.seekPositionMs)
        canvas.drawLine(seekX, 0f, seekX, seeker.height.toFloat(), playheadPaint)

        playheadHandleRect.set(
            seekX - PLAYHEAD_HANDLE_WIDTH / 2, 0f,
            seekX + PLAYHEAD_HANDLE_WIDTH / 2, PLAYHEAD_HANDLE_HEIGHT
        )
        canvas.drawRoundRect(playheadHandleRect, PLAYHEAD_ROUND_RECT_RADIUS, PLAYHEAD_ROUND_RECT_RADIUS, playheadTrianglePaint)

        playheadPath.reset()
        playheadPath.moveTo(seekX - PLAYHEAD_ARROW_SIDE, PLAYHEAD_ARROW_SIDE)
        playheadPath.lineTo(seekX + PLAYHEAD_ARROW_SIDE, PLAYHEAD_ARROW_SIDE)
        playheadPath.lineTo(seekX, PLAYHEAD_ARROW_TIP_Y)
        playheadPath.close()
        playheadPaint.style = Paint.Style.FILL
        canvas.drawPath(playheadPath, playheadPaint)
        playheadPaint.style = Paint.Style.STROKE
    }

    fun drawZoomHint(canvas: Canvas) {
        val text = seeker.context.getString(R.string.hint_pinch_to_zoom)
        val textWidth = zoomHintPaint.measureText(text)
        val textHeight = zoomHintPaint.textSize
        val py = seeker.height / 2f
        val px = seeker.width / 2f
        
        // Draw a rounded rect background
        val padding = ZOOM_HINT_PADDING
        zoomHintBgRect.set(
            px - textWidth / 2 - padding, py - textHeight - padding / 2,
            px + textWidth / 2 + padding, py + padding / 2
        )
        canvas.drawRoundRect(zoomHintBgRect, ZOOM_HINT_BG_RADIUS, ZOOM_HINT_BG_RADIUS, zoomHintBgPaint)
        
        canvas.drawText(text, px, py, zoomHintPaint)

        // Draw animated "fingers"
        val fingerSpacing = ZOOM_HINT_FINGER_SPACING_BASE + (seeker.pinchAnimValue * ZOOM_HINT_FINGER_SPACING_ANIM)
        val fingerRadius = ZOOM_HINT_FINGER_RADIUS * (1f - seeker.pinchAnimValue * ZOOM_HINT_FINGER_RADIUS_SHRINK)
        fingerPaint.alpha = ((1f - seeker.pinchAnimValue) * ALPHA_MAX).toInt()
        
        val fingerY = py - textHeight * ZOOM_HINT_Y_OFFSET_SCALE
        // Left finger
        canvas.drawCircle(px - fingerSpacing, fingerY, fingerRadius, fingerPaint)
        // Right finger
        canvas.drawCircle(px + fingerSpacing, fingerY, fingerRadius, fingerPaint)
    }

    fun drawHandleArrow(canvas: Canvas, cx: Float, cy: Float, isLeft: Boolean) {
        val offset = ARROW_OFFSET_BASE + (seeker.pinchAnimValue * ARROW_OFFSET_ANIM)
        val alpha = ((1f - seeker.pinchAnimValue) * ALPHA_MAX).toInt()
        arrowPaint.alpha = alpha
        
        val direction = if (isLeft) 1 else -1
        val tipX = cx + offset * direction
        
        arrowPath.reset()
        arrowPath.moveTo(tipX, cy - ARROW_SIZE)
        arrowPath.lineTo(tipX + ARROW_SIZE * direction, cy)
        arrowPath.lineTo(tipX, cy + ARROW_SIZE)
        arrowPath.close()
        canvas.drawPath(arrowPath, arrowPaint)
    }
}
