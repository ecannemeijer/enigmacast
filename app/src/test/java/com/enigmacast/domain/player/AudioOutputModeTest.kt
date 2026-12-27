package com.enigmacast.domain.player

import com.enigmacast.domain.model.PlaybackSettings
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOutputModeTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = false }

    @Test fun neverChosenBecomesAutomatic() {
        assertEquals(AudioOutputMode.AUTO, json.decodeFromString(PlaybackSettings.serializer(), "{}").audioOutput)
        assertEquals(AudioOutputMode.AUTO, json.decodeFromString(PlaybackSettings.serializer(), """{"hdmiPassthrough":false}""").audioOutput)
    }

    @Test fun oldHdmiChoiceStaysOn() {
        val s = json.decodeFromString(PlaybackSettings.serializer(), """{"hdmiPassthrough":true}""")
        assertEquals(AudioOutputMode.ON, s.audioOutput)
        assertTrue(s.hdmiPassthrough)
    }

    @Test fun explicitChoicesWin() {
        for (m in AudioOutputMode.entries) {
            val text = json.encodeToString(PlaybackSettings.serializer(), PlaybackSettings(audioOutputChoice = m, hdmiPassthroughLegacy = true))
            assertEquals(m, json.decodeFromString(PlaybackSettings.serializer(), text).audioOutput)
        }
        assertFalse(PlaybackSettings(audioOutputChoice = AudioOutputMode.OFF, hdmiPassthroughLegacy = true).hdmiPassthrough)
        assertTrue(PlaybackSettings().hdmiPassthrough)
    }

    @Test fun tunnelingOffByDefault() {
        assertFalse(PlaybackSettings().tunneledPlayback)
    }
}