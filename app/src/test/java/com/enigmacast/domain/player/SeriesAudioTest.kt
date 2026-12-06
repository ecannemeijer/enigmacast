package com.enigmacast.domain.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesAudioTest {
    private val tracks = listOf(
        SeriesAudio.Track("0:0", "en", "English"),
        SeriesAudio.Track("0:1", "", "Nederlands"),
        SeriesAudio.Track("0:2", "it"),
    )

    @Test fun nothingSavedDoesNotPickATrack() {
        assertNull(SeriesAudio.pick(null, tracks))
        assertNull(SeriesAudio.pick("", tracks))
        assertNull(SeriesAudio.pick("nl", emptyList()))
        assertEquals(emptyMap<String, String>(), SeriesAudio.remember(emptyMap(), "iptv:a:1", ""))
        assertEquals(emptyMap<String, String>(), SeriesAudio.remember(emptyMap(), "", "nl"))
    }

    @Test fun aSavedLanguagePicksThatTrackOnly() {
        assertEquals("0:1", SeriesAudio.pick("nl", tracks)?.id)
        assertEquals("0:2", SeriesAudio.pick("it", tracks)?.id)
        assertNull(SeriesAudio.pick("de", tracks))
        val saved = SeriesAudio.remember(emptyMap(), "torrent:tv:9", "NL")
        assertEquals("nl", saved["torrent:tv:9"])
        assertEquals("0:1", SeriesAudio.pick(saved["torrent:tv:9"], tracks)?.id)
    }

    @Test fun theNewestChoiceStaysAndTheOldestDrops() {
        var map = emptyMap<String, String>()
        repeat(SeriesAudio.MAX_SERIES + 2) { map = SeriesAudio.remember(map, "s$it", "en") }
        assertEquals(SeriesAudio.MAX_SERIES, map.size)
        assertTrue("s0" !in map)
        assertTrue("s1" !in map)
        assertEquals("en", map["s${SeriesAudio.MAX_SERIES + 1}"])
        map = SeriesAudio.remember(map, "s3", "de")
        assertEquals("de", map["s3"])
        assertEquals("s3", map.keys.last())
    }
}
