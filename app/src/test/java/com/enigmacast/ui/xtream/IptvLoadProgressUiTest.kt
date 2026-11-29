package com.enigmacast.ui.xtream

import com.enigmacast.data.xtream.IptvLoadProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class IptvLoadProgressUiTest {
    @Test
    fun hidesCountUntilItemsAreKnown() {
        assertFalse(IptvLoadProgressUi.showsCount(IptvLoadProgress.Step.CONNECT, 12))
        assertFalse(IptvLoadProgressUi.showsCount(IptvLoadProgress.Step.ACCOUNT, 12))
        assertFalse(IptvLoadProgressUi.showsCount(IptvLoadProgress.Step.LIVE, 0))
        assertTrue(IptvLoadProgressUi.showsCount(IptvLoadProgress.Step.LIVE, 1234))
        assertTrue(IptvLoadProgressUi.showsCount(IptvLoadProgress.Step.MOVIES, 10))
        assertTrue(IptvLoadProgressUi.showsCount(IptvLoadProgress.Step.SERIES, 3))
        assertTrue(IptvLoadProgressUi.showsCount(IptvLoadProgress.Step.M3U, 50))
        assertTrue(IptvLoadProgressUi.showsCount(IptvLoadProgress.Step.SAVE, 1234))
    }

    @Test
    fun formatsCountsWithTheLocaleGrouping() {
        assertEquals("1.234", IptvLoadProgressUi.formatCount(1234, Locale("nl", "NL")))
        assertEquals("1,234", IptvLoadProgressUi.formatCount(1234, Locale.US))
    }
}
