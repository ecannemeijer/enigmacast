package com.enigmacast.gdrive

import com.enigmacast.domain.gdrive.GoogleDriveMerge
import com.enigmacast.domain.gdrive.GoogleDriveSnapshot
import com.enigmacast.domain.gdrive.SyncedAudioBoost
import com.enigmacast.domain.gdrive.SyncedDocument
import com.enigmacast.domain.gdrive.SyncedFavorite
import com.enigmacast.domain.gdrive.SyncedHistory
import com.enigmacast.domain.gdrive.SyncedPlaylist
import com.enigmacast.domain.gdrive.SyncedProfile
import com.enigmacast.domain.gdrive.SyncedResume
import com.enigmacast.domain.gdrive.SyncedTombstone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleDriveMergeTest {

    @Test
    fun mergesLastWriterWinsAndTombstonesAndMonotonicHistory() {
        val local = GoogleDriveSnapshot(
            profiles = listOf(SyncedProfile("p1", "Enrico", avatar = 1, updatedMs = 100L)),
            settings = mapOf("p1" to SyncedDocument("""{"lang":"nl"}""", updatedMs = 200L, changeId = "c2")),
            favorites = listOf(
                SyncedFavorite("p1", "vod", "m", "1", "Old Title", addedMs = 100L),
                SyncedFavorite("p1", "vod", "m", "2", "Deleted Remotely", addedMs = 150L),
                SyncedFavorite("p1", "vod", "m", "3", "Local Only", addedMs = 300L),
            ),
            resumes = listOf(
                SyncedResume("p1", "vod", "m", "10", positionMs = 5_000L, durationMs = 100_000L, updatedMs = 100L, title = "Film"),
            ),
            histories = listOf(
                SyncedHistory("p1", "vod", "e", "e1", positionMs = 40_000L, durationMs = 60_000L, watched = false, updatedMs = 100L),
            ),
            audioBoosts = listOf(
                SyncedAudioBoost("p1", "ch1", level = 2, updatedMs = 100L, changeId = "b1"),
            ),
            playlist = SyncedPlaylist("M3U", m3uUrl = "http://old", updatedMs = 100L, changeId = "pl1"),
        )

        val remote = GoogleDriveSnapshot(
            profiles = listOf(
                SyncedProfile("p1", "Enrico TV", avatar = 2, updatedMs = 250L),
                SyncedProfile("p2", "Gast", avatar = 3, updatedMs = 120L),
            ),
            settings = mapOf("p1" to SyncedDocument("""{"lang":"en"}""", updatedMs = 150L, changeId = "c1")),
            favorites = listOf(
                SyncedFavorite("p1", "vod", "m", "1", "New Title", addedMs = 200L),
            ),
            favoriteTombstones = listOf(
                SyncedTombstone("p1", "vod:m:2", deletedMs = 250L),
            ),
            resumes = listOf(
                SyncedResume("p1", "vod", "m", "10", positionMs = 55_000L, durationMs = 100_000L, updatedMs = 300L, title = "Film"),
            ),
            histories = listOf(
                SyncedHistory("p1", "vod", "e", "e1", positionMs = 20_000L, durationMs = 60_000L, watched = true, updatedMs = 90L),
            ),
            audioBoosts = listOf(
                SyncedAudioBoost("p1", "ch1", level = 4, updatedMs = 200L, changeId = "b2"),
            ),
            playlist = SyncedPlaylist("M3U", m3uUrl = "http://new", updatedMs = 300L, changeId = "pl2"),
        )

        val result = GoogleDriveMerge.merge(local, remote, nowMs = 500L)
        assertTrue(result.localNeedsApply)
        assertTrue(result.remoteNeedsUpload)

        // Profiles: p1 updated from remote, p2 added
        assertEquals(2, result.merged.profiles.size)
        assertEquals("Enrico TV", result.merged.profiles.first { it.uuid == "p1" }.name)

        // Settings: local newer (200 > 150) wins
        assertEquals("""{"lang":"nl"}""", result.merged.settings["p1"]?.payload)

        // Favorites: m:1 updated, m:2 deleted by newer tombstone, m:3 kept
        val favIds = result.merged.favorites.map { it.id }
        assertEquals(listOf("1", "3"), favIds)
        assertEquals("New Title", result.merged.favorites.first { it.id == "1" }.title)
        assertEquals(1, result.merged.favoriteTombstones.size)

        // Resume: remote newer (300 > 100) wins
        assertEquals(55_000L, result.merged.resumes.single().positionMs)

        // History: watched=true preserved AND max positionMs (40_000) preserved
        val h = result.merged.histories.single()
        assertTrue(h.watched)
        assertEquals(40_000L, h.positionMs)

        // Audio boost & playlist: remote newer wins
        assertEquals(4, result.merged.audioBoosts.single().level)
        assertEquals("http://new", result.merged.playlist?.m3uUrl)
    }

    @Test
    fun identicalSnapshotsRequireNoUploadOrApply() {
        val snap = GoogleDriveSnapshot(
            profiles = listOf(SyncedProfile("p1", "Enrico", updatedMs = 100L)),
            favorites = listOf(SyncedFavorite("p1", "vod", "m", "1", "Film", addedMs = 100L)),
        )
        val result = GoogleDriveMerge.merge(snap, snap.copy(updatedMs = 999L), nowMs = 1000L)
        assertFalse(result.localNeedsApply)
        assertFalse(result.remoteNeedsUpload)
    }
}
