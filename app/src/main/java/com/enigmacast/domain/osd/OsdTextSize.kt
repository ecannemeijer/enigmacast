package com.enigmacast.domain.osd

/**
 * Size of the text the app draws on the channel banner.
 * A separate step from the smaller type used in Settings.
 */
object OsdTextSize {
    const val NORMAL = 0
    const val LARGE = 1

    /** How much larger the large step is. 1 keeps the banner as it is today. */
    const val LARGE_FACTOR = 1.4f

    fun sanitize(step: Int): Int = if (step == LARGE) LARGE else NORMAL

    fun factor(step: Int): Float = if (sanitize(step) == LARGE) LARGE_FACTOR else 1f
}
