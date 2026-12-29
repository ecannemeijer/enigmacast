package com.enigmacast.domain.player

import com.enigmacast.domain.model.AppSettings
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveBackMenuTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    @Test fun offByDefaultAndForExistingSettings() {
        assertFalse(AppSettings().backOpensMenu)
        assertFalse(json.decodeFromString(AppSettings.serializer(), "{}").backOpensMenu)
        assertFalse(LiveBack.opensMenu(enabled = false, hotel = false))
    }

    @Test fun enabledChoiceIsSavedAndOpensMenuOutsideHotelMode() {
        val text = json.encodeToString(AppSettings.serializer(), AppSettings(backOpensMenu = true))
        assertTrue(json.decodeFromString(AppSettings.serializer(), text).backOpensMenu)
        assertTrue(LiveBack.opensMenu(enabled = true, hotel = false))
        assertFalse(LiveBack.opensMenu(enabled = true, hotel = true))
    }
}
