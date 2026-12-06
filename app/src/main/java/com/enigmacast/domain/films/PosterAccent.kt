package com.enigmacast.domain.films

import kotlin.math.roundToInt

/** Soft hero edge colour from poster pixels (local, no network). */
object PosterAccent {
    fun averageRgb(pixels: IntArray, sampleStep: Int = 8): Int {
        if (pixels.isEmpty()) return 0xFF_1A2A3A.toInt()
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0
        var i = 0
        while (i < pixels.size) {
            val px = pixels[i]
            val a = px ushr 24 and 0xFF
            if (a > 32) {
                r += px shr 16 and 0xFF
                g += px shr 8 and 0xFF
                b += px and 0xFF
                n++
            }
            i += sampleStep
        }
        if (n == 0) return 0xFF_1A2A3A.toInt()
        return androidColor(
            (r.toDouble() / n).roundToInt().coerceIn(0, 255),
            (g.toDouble() / n).roundToInt().coerceIn(0, 255),
            (b.toDouble() / n).roundToInt().coerceIn(0, 255),
        )
    }

    fun softened(rgb: Int, edgeAlpha: Float = 0.38f): Int {
        val a = (edgeAlpha.coerceIn(0f, 1f) * 255).roundToInt()
        val r = rgb shr 16 and 0xFF
        val g = rgb shr 8 and 0xFF
        val b = rgb and 0xFF
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun androidColor(red: Int, green: Int, blue: Int, alpha: Int = 255): Int =
        (alpha shl 24) or (red shl 16) or (green shl 8) or blue
}