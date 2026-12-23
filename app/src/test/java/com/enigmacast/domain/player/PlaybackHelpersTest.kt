package com.enigmacast.domain.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackHelpersTest {
    @Test fun hintOnlyForSurroundWithExternalDeviceOnce() {
        assertTrue(PassthroughHint.shouldShow(false, "audio/vnd.dts", externalAudio = true, shownBefore = false))
        assertTrue(PassthroughHint.shouldShow(false, "audio/true-hd", true, false))
        assertFalse(PassthroughHint.shouldShow(true, "audio/vnd.dts", true, false))
        assertFalse(PassthroughHint.shouldShow(false, "audio/mp4a-latm", true, false))
        assertFalse(PassthroughHint.shouldShow(false, "audio/eac3", false, false))
        assertFalse(PassthroughHint.shouldShow(false, "audio/eac3", true, true))
        assertEquals("DTS", PassthroughHint.codecName("audio/vnd.dts"))
    }

    @Test fun diagnosticsFormatting() {
        val d = PlaybackDiagnostics(videoMime = "video/hevc", width = 3840, height = 2160, fps = 23.976f, audioMime = "audio/eac3", channels = 6)
        assertEquals("HEVC 3840×2160 @ 23.976", PlaybackDiagnostics.video(d))
        assertEquals("E-AC3 6 ch", PlaybackDiagnostics.audio(d))
        assertEquals("1.5 MB/s", PlaybackDiagnostics.speed(3 shl 19))
        assertEquals("512 KB/s", PlaybackDiagnostics.speed(512 * 1024))
        assertEquals("12.5 s", PlaybackDiagnostics.seconds(12_500))
        assertEquals("50.00 Hz", PlaybackDiagnostics.hz(50f))
    }
}