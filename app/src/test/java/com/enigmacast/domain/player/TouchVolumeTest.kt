package com.enigmacast.domain.player

import org.junit.Assert.assertEquals
import org.junit.Test

class TouchVolumeTest {
    @Test
    fun televisionNeverChangesVolume() {
        assertEquals(
            VolumeNudge.NONE,
            TouchVolume.decide(television = true, enabled = true, startXFraction = 0.9f, deltaXPx = 0f, deltaYPx = -80f),
        )
    }

    @Test
    fun offLeavesThePictureAlone() {
        assertEquals(
            VolumeNudge.NONE,
            TouchVolume.decide(television = false, enabled = false, startXFraction = 0.9f, deltaXPx = 0f, deltaYPx = -80f),
        )
    }

    @Test
    fun swipeUpOnTheRightRaisesVolume() {
        assertEquals(
            VolumeNudge.UP,
            TouchVolume.decide(television = false, enabled = true, startXFraction = 0.9f, deltaXPx = 4f, deltaYPx = -80f),
        )
    }

    @Test
    fun swipeDownOnTheRightLowersVolume() {
        assertEquals(
            VolumeNudge.DOWN,
            TouchVolume.decide(television = false, enabled = true, startXFraction = 0.85f, deltaXPx = -6f, deltaYPx = 90f),
        )
    }

    @Test
    fun centreOfThePictureAndAShortDragDoNothing() {
        assertEquals(
            VolumeNudge.NONE,
            TouchVolume.decide(television = false, enabled = true, startXFraction = 0.4f, deltaXPx = 0f, deltaYPx = -80f),
        )
        assertEquals(
            VolumeNudge.NONE,
            TouchVolume.decide(television = false, enabled = true, startXFraction = 0.9f, deltaXPx = 0f, deltaYPx = -10f),
        )
        assertEquals(
            VolumeNudge.NONE,
            TouchVolume.decide(television = false, enabled = true, startXFraction = 0.9f, deltaXPx = 100f, deltaYPx = -40f),
        )
    }
}
