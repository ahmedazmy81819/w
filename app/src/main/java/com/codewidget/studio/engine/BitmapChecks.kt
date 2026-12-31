package com.codewidget.studio.engine

import android.graphics.Bitmap

/**
 * Blank definition from spec section 3: every pixel of the captured bitmap
 * (no sampling) is fully transparent, or every pixel has the same ARGB value.
 */
object BitmapChecks {

    const val TRANSPARENT = 0x00000000

    fun isBlankPixels(pixels: IntArray): Boolean {
        if (pixels.isEmpty()) return true
        val first = pixels[0]
        var allTransparent = (first ushr 24) == 0
        var allSame = true
        for (i in pixels.indices) {
            val p = pixels[i]
            if (p != first) allSame = false
            if ((p ushr 24) != 0) allTransparent = false
            if (!allTransparent && !allSame) return false
        }
        return allTransparent || allSame
    }

    fun isBlank(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return true
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        return isBlankPixels(pixels)
    }
}
