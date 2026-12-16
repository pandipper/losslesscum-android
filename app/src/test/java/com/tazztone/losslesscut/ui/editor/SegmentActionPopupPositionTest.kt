package com.tazztone.losslesscut.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Test

class SegmentActionPopupPositionTest {

    private val visibleFrame = SegmentActionPopupPosition.Bounds(0, 0, 1000, 600)

    @Test
    fun `places popup above the long press`() {
        val position = SegmentActionPopupPosition.calculate(
            anchorX = 500,
            anchorY = 300,
            popupWidth = 48,
            popupHeight = 96,
            visibleFrame = visibleFrame
        )

        assertEquals(476, position.left)
        // Entirely above the finger, with the 8px gap: 300 - 96 - 8.
        assertEquals(196, position.top)
    }

    @Test
    fun `clamps popup to visible frame edges`() {
        val leftTop = SegmentActionPopupPosition.calculate(
            anchorX = 4,
            anchorY = 8,
            popupWidth = 48,
            popupHeight = 96,
            visibleFrame = visibleFrame
        )
        val rightBottom = SegmentActionPopupPosition.calculate(
            anchorX = 998,
            anchorY = 598,
            popupWidth = 48,
            popupHeight = 96,
            visibleFrame = visibleFrame
        )

        assertEquals(0, leftTop.left)
        assertEquals(0, leftTop.top)
        assertEquals(952, rightBottom.left)
        assertEquals(494, rightBottom.top)
    }
}
