package com.enigmacast.domain.picture

/** One solid block of the in-app picture pattern. Channels are 0–255. */
data class PatternSwatch(val name: String, val red: Int, val green: Int, val blue: Int) {
    fun inRange(): Boolean = red in 0..255 && green in 0..255 && blue in 0..255

    fun isGrey(): Boolean = red == green && green == blue
}

/**
 * Colour bars and a grey ramp the app draws itself, for setting up a screen.
 * No image file and no extra library: the UI paints these values.
 */
object TestPattern {
    val colorBars: List<PatternSwatch> = listOf(
        PatternSwatch("white", 255, 255, 255),
        PatternSwatch("yellow", 255, 255, 0),
        PatternSwatch("cyan", 0, 255, 255),
        PatternSwatch("green", 0, 255, 0),
        PatternSwatch("magenta", 255, 0, 255),
        PatternSwatch("red", 255, 0, 0),
        PatternSwatch("blue", 0, 0, 255),
        PatternSwatch("black", 0, 0, 0),
    )

    const val GREY_STEPS = 11

    /** Share of the screen used by the colour bars; the rest is the grey ramp. */
    const val COLOR_FRACTION = 0.72f

    fun greyRamp(steps: Int = GREY_STEPS): List<PatternSwatch> {
        val n = steps.coerceIn(2, 32)
        return List(n) { i ->
            val level = (i * 255) / (n - 1)
            PatternSwatch("grey", level, level, level)
        }
    }
}
