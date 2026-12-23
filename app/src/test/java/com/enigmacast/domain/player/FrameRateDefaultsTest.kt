package com.enigmacast.domain.player

import com.enigmacast.domain.model.AutoFrameRateMode
import com.enigmacast.domain.model.PlaybackSettings
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameRateDefaultsTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = false }

    @After fun reset() { FrameRateDefaults.television = false }

    @Test fun defaultIsStartOnTvOffElsewhere() {
        assertEquals(AutoFrameRateMode.START, FrameRateDefaults.effective(null, television = true))
        assertEquals(AutoFrameRateMode.OFF, FrameRateDefaults.effective(null, television = false))
    }

    @Test fun explicitChoiceWins() {
        assertEquals(AutoFrameRateMode.OFF, FrameRateDefaults.effective(AutoFrameRateMode.OFF, television = true))
        assertEquals(AutoFrameRateMode.ALWAYS, FrameRateDefaults.effective(AutoFrameRateMode.ALWAYS, television = false))
    }

    @Test fun oldSettingsWithoutKeyMigrateToTvDefault() {
        val old = json.decodeFromString(PlaybackSettings.serializer(), "{}")
        assertNull(old.autoFrameRateChoice)
        FrameRateDefaults.television = true
        assertEquals(AutoFrameRateMode.START, old.autoFrameRate)
    }

    @Test fun oldStoredChoiceIsKept() {
        FrameRateDefaults.television = true
        val old = json.decodeFromString(PlaybackSettings.serializer(), """{"autoFrameRate":"ALWAYS"}""")
        assertEquals(AutoFrameRateMode.ALWAYS, old.autoFrameRate)
    }

    @Test fun explicitOffIsStoredAndSurvives() {
        FrameRateDefaults.television = true
        val text = json.encodeToString(PlaybackSettings.serializer(), PlaybackSettings(autoFrameRateChoice = AutoFrameRateMode.OFF))
        assertTrue(text.contains("\"autoFrameRate\":\"OFF\""))
        assertEquals(AutoFrameRateMode.OFF, json.decodeFromString(PlaybackSettings.serializer(), text).autoFrameRate)
    }

    @Test fun diagnosticsOffByDefault() {
        assertFalse(PlaybackSettings().torrentDiagnostics)
    }
}