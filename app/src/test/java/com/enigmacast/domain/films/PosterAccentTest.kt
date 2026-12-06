package com.enigmacast.domain.films

import org.junit.Assert.assertEquals
import org.junit.Test

class PosterAccentTest {
    @Test
    fun averagesSolidColor() {
        val red = PosterAccent.androidColor(200, 40, 40)
        val pixels = IntArray(16) { red }
        assertEquals(red and 0x00FFFFFF, PosterAccent.averageRgb(pixels) and 0x00FFFFFF)
    }

    @Test
    fun softensAlpha() {
        val soft = PosterAccent.softened(PosterAccent.androidColor(100, 120, 140), 0.5f)
        assertEquals(128, soft ushr 24 and 0xFF)
    }
}