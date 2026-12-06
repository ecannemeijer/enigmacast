package com.enigmacast.data.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ScraperSourceTest {
    @Test
    fun torrentIsOnExactlyWhenAUrlIsSaved() {
        assertEquals(ScraperSource.CUSTOM, ScraperSource.of(hasUrl = true))
        assertEquals(ScraperSource.NONE, ScraperSource.of(hasUrl = false))
        // On or off is still "is there a URL". Torrentio is one of those URLs, not a separate mode.
        assertEquals(listOf("NONE", "CUSTOM"), ScraperSource.entries.map { it.name })
    }

    @Test
    fun settingsNameTheTorrentioChoices() {
        val files = listOf(File("src/main/res/values/strings.xml"), File("src/main/res/values-nl/strings.xml"))
        files.forEach { text ->
            val body = text.readText()
            assertTrue(text.path, body.contains("scraper_torrentio"))
            assertTrue(text.path, body.contains("scraper_lite"))
            assertTrue(text.path, body.contains("scraper_custom"))
        }
    }
}
