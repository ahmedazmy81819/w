package com.codewidget.studio.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BitmapChecksTest {

    @Test
    fun allTransparentIsBlank() {
        assertTrue(BitmapChecks.isBlankPixels(IntArray(16) { 0x00000000 }))
    }

    @Test
    fun allSameOpaqueIsBlank() {
        assertTrue(BitmapChecks.isBlankPixels(IntArray(16) { 0xFF0D1117.toInt() }))
    }

    @Test
    fun allSameSemiTransparentIsBlank() {
        assertTrue(BitmapChecks.isBlankPixels(IntArray(16) { 0x80FF0000.toInt() }))
    }

    @Test
    fun singlePixelIsBlank() {
        assertTrue(BitmapChecks.isBlankPixels(intArrayOf(0xFF3FB950.toInt())))
    }

    @Test
    fun emptyIsBlank() {
        assertTrue(BitmapChecks.isBlankPixels(IntArray(0)))
    }

    @Test
    fun twoDifferentPixelsIsNotBlank() {
        assertFalse(BitmapChecks.isBlankPixels(intArrayOf(0xFF0D1117.toInt(), 0xFF0D1118.toInt())))
    }

    @Test
    fun alphaOnlyDifferenceIsNotBlank() {
        assertFalse(BitmapChecks.isBlankPixels(intArrayOf(0x00000000, 0x01000000)))
    }

    @Test
    fun transparentMixedWithOpaqueIsNotBlank() {
        assertFalse(BitmapChecks.isBlankPixels(intArrayOf(0x00000000, 0x00000000, 0xFF58A6FF.toInt())))
    }

    @Test
    fun singleDifferentPixelInLargeArrayIsDetected() {
        val pixels = IntArray(10_000) { 0xFF161B22.toInt() }
        assertTrue(BitmapChecks.isBlankPixels(pixels))
        pixels[9_999] = 0xFF161B23.toInt()
        assertFalse(BitmapChecks.isBlankPixels(pixels))
    }
}
