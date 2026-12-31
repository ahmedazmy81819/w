package com.codewidget.studio.engine

import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Picks the captured bitmap size so the PNG/bitmap stays well below the
 * RemoteViews memory limit. Size comes from the widget options (dp) and the
 * screen density. The result is never upscaled.
 */
object BitmapSizing {

    const val MAX_DIMENSION_PX = 1024
    const val MAX_BYTES = 4 * 1024 * 1024
    const val BYTES_PER_PIXEL = 4

    data class Size(val widthPx: Int, val heightPx: Int, val scale: Float) {
        val bytes: Long get() = widthPx.toLong() * heightPx.toLong() * BYTES_PER_PIXEL
    }

    fun compute(
        widthDp: Int,
        heightDp: Int,
        density: Float,
        maxDimensionPx: Int = MAX_DIMENSION_PX,
        maxBytes: Int = MAX_BYTES,
    ): Size {
        val safeW = widthDp.coerceAtLeast(1)
        val safeH = heightDp.coerceAtLeast(1)
        val safeDensity = density.takeIf { it > 0f } ?: 1f
        val rawW = safeW * safeDensity
        val rawH = safeH * safeDensity
        var scale = 1f

        val maxSide = maxOf(rawW, rawH)
        if (maxSide > maxDimensionPx) {
            scale = minOf(scale, maxDimensionPx / maxSide)
        }

        val scaledBytes = rawW * scale * rawH * scale * BYTES_PER_PIXEL
        if (scaledBytes > maxBytes) {
            val byteScale = sqrt(maxBytes / (rawW * rawH * BYTES_PER_PIXEL))
            scale = minOf(scale, byteScale.toFloat())
        }

        val widthPx = (rawW * scale).roundToInt().coerceAtLeast(1)
        val heightPx = (rawH * scale).roundToInt().coerceAtLeast(1)
        return Size(widthPx, heightPx, scale)
    }
}
