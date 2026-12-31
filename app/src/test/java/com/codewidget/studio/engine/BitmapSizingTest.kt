package com.codewidget.studio.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BitmapSizingTest {

    @Test
    fun normalWidgetKeepsDensitySize() {
        val size = BitmapSizing.compute(250, 180, 3f)
        assertEquals(750, size.widthPx)
        assertEquals(540, size.heightPx)
        assertEquals(1f, size.scale, 0.0001f)
    }

    @Test
    fun largeWidgetIsCappedToMaxDimension() {
        val size = BitmapSizing.compute(400, 400, 4f)
        assertEquals(1024, size.widthPx)
        assertEquals(1024, size.heightPx)
        assertTrue(size.widthPx <= BitmapSizing.MAX_DIMENSION_PX)
        assertTrue(size.heightPx <= BitmapSizing.MAX_DIMENSION_PX)
    }

    @Test
    fun aspectRatioIsPreservedWhenDownscaled() {
        val size = BitmapSizing.compute(400, 200, 4f)
        assertEquals(1024, size.widthPx)
        assertEquals(512, size.heightPx)
    }

    @Test
    fun byteBudgetIsRespected() {
        val maxBytes = 1_048_576
        val size = BitmapSizing.compute(250, 180, 3f, maxBytes = maxBytes)
        assertTrue(size.bytes <= maxBytes)
        assertTrue("bitmap should stay close to budget", size.bytes > maxBytes * 0.9)
    }

    @Test
    fun tinyWidgetIsNeverUpscaled() {
        val size = BitmapSizing.compute(1, 1, 1f)
        assertEquals(1, size.widthPx)
        assertEquals(1, size.heightPx)
        assertEquals(1f, size.scale, 0.0001f)
    }

    @Test
    fun invalidInputsAreClamped() {
        val size = BitmapSizing.compute(0, -5, 0f)
        assertTrue(size.widthPx >= 1)
        assertTrue(size.heightPx >= 1)
    }

    @Test
    fun byteBudgetNeverExceededForExtremeInput() {
        val maxBytes = 256 * 1024
        val size = BitmapSizing.compute(2000, 2000, 4f, maxBytes = maxBytes)
        assertTrue(size.bytes <= maxBytes)
    }
}
