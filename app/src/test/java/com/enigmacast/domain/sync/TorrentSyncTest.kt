package com.enigmacast.domain.sync

import com.enigmacast.domain.torrent.smart.StreamLanguage
import com.enigmacast.domain.torrent.smart.TorrentSelectionSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentSyncTest {
    private val secretUrl = "https://example.test/config-SECRETTOKEN/manifest.json"

    @Test
    fun encodesAndDecodesManifestAndSelection() {
        val selection = TorrentSelectionSettings(
            autoSelect = true,
            audioPrimary = StreamLanguage.ITALIAN,
            audioSecondary = StreamLanguage.ENGLISH,
        )
        val doc = TorrentSyncDocument(manifest = secretUrl, selection = selection)
        val parsed = TorrentSync.decode(TorrentSync.encode(doc))
        assertNotNull(parsed)
        assertTrue(parsed!!.hasManifest)
        assertTrue(parsed.hasSelection)
        assertEquals(secretUrl, parsed.document.manifest)
        assertEquals(true, parsed.document.selection.autoSelect)
        assertEquals(StreamLanguage.ITALIAN, parsed.document.selection.audioPrimary)
        assertEquals("torrent/settings/device", LibrarySync.keyOf(TorrentSync.encode(doc)))
    }

    @Test
    fun emptyManifestMeansRemoved() {
        val encoded = TorrentSync.encode(TorrentSyncDocument(manifest = ""))
        val parsed = TorrentSync.decode(encoded)!!
        assertTrue(parsed.hasManifest)
        assertEquals("", parsed.document.manifest)
    }

    @Test
    fun missingManifestFieldDoesNotClaimRemoval() {
        val parsed = TorrentSync.decode("""{"source":"torrent","kind":"settings","id":"device"}""")!!
        assertFalse(parsed.hasManifest)
        assertFalse(parsed.hasSelection)
    }

    @Test
    fun untouchedDefaultsAreNotUploaded() {
        assertTrue(TorrentSync.untouched(TorrentSyncDocument()))
        assertFalse(TorrentSync.untouched(TorrentSyncDocument(manifest = secretUrl)))
        assertFalse(
            TorrentSync.untouched(
                TorrentSyncDocument(selection = TorrentSelectionSettings(autoSelect = true)),
            ),
        )
    }

    @Test
    fun newerRemoteWinsAndSameChangeIsReplay() {
        assertEquals(SyncApply.ACCEPT, TorrentSync.decide(100, "a", 200, "b"))
        assertEquals(SyncApply.REJECT, TorrentSync.decide(200, "b", 100, "a"))
        assertEquals(SyncApply.REPLAY, TorrentSync.decide(200, "same", 200, "same"))
        assertEquals(SyncApply.ACCEPT, TorrentSync.decide(null, null, 1, "x"))
    }

    @Test
    fun traceNeverContainsTheUrlOrHost() {
        val trace = TorrentSync.trace(secretUrl)
        assertFalse(trace.contains("SECRETTOKEN"))
        assertFalse(trace.contains("example.test"))
        assertFalse(trace.contains("https://"))
        assertEquals("torrent sync: manifest present", trace)
        assertEquals("torrent sync: manifest none", TorrentSync.trace(""))
    }
}
