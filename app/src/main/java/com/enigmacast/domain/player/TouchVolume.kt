package com.enigmacast.domain.player

/** What a finished phone swipe should do to the media volume. */
enum class VolumeNudge { NONE, UP, DOWN }

/**
 * Volume from a touch swipe on a phone. A television never takes this path,
 * so the remote's volume keys stay as they are.
 */
object TouchVolume {
    /** Swipes that start to the right of this share of the picture can change volume. */
    const val EDGE_START = 0.72f

    const val SLOP_PX = 48f

    fun decide(
        television: Boolean,
        enabled: Boolean,
        startXFraction: Float,
        deltaXPx: Float,
        deltaYPx: Float,
        slopPx: Float = SLOP_PX,
    ): VolumeNudge {
        if (television || !enabled) return VolumeNudge.NONE
        if (startXFraction < EDGE_START) return VolumeNudge.NONE
        if (kotlin.math.abs(deltaXPx) >= kotlin.math.abs(deltaYPx)) return VolumeNudge.NONE
        if (kotlin.math.abs(deltaYPx) < slopPx) return VolumeNudge.NONE
        return if (deltaYPx < 0f) VolumeNudge.UP else VolumeNudge.DOWN
    }
}
