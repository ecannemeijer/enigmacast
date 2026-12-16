package com.enigmacast.data.cache

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StorageCleanupTest {
    @get:Rule val tmp = TemporaryFolder()

    private val now = 1_800_000_000_000L
    private val hour = 60L * 60 * 1000

    private fun file(dir: File, name: String, size: Int, ageMs: Long): File =
        File(dir, name).apply {
            writeBytes(ByteArray(size))
            setLastModified(now - ageMs)
        }

    @Test fun oldFilesGoAndTheRestIsCappedOldestFirst() {
        val dir = tmp.newFolder("tmdb")
        val old = file(dir, "old", 1000, 25 * hour)
        val a = file(dir, "a", 1000, 5 * hour)
        val b = file(dir, "b", 1000, 3 * hour)
        val c = file(dir, "c", 1000, 1 * hour)
        val freed = StorageCleanup.trim(dir, 24 * hour, 2000, now)
        assertEquals(2000L, freed)
        assertFalse(old.exists())
        assertFalse(a.exists())
        assertTrue(b.exists())
        assertTrue(c.exists())
    }

    @Test fun ageOnlyTrimKeepsRecentFiles() {
        val dir = tmp.newFolder("subsource")
        val old = file(dir, "1.srt", 10, 8 * 24 * hour)
        val recent = file(dir, "2.srt", 10, 2 * 24 * hour)
        StorageCleanup.trim(dir, 7 * 24 * hour, null, now)
        assertFalse(old.exists())
        assertTrue(recent.exists())
    }

    @Test fun missingFolderIsFine() {
        assertEquals(0L, StorageCleanup.trim(File(tmp.root, "none"), 1, 1, now))
    }

    @Test fun installedUpdateApkGoesNewerOneStays() {
        val dir = tmp.newFolder("updates")
        val apk = file(dir, "enigmacast-update.apk", 10, hour)
        assertFalse(StorageCleanup.deleteInstalledUpdate(dir, 157, { 158 }, now))
        assertTrue(apk.exists())
        assertFalse(StorageCleanup.deleteInstalledUpdate(dir, 157, { null }, now))
        assertTrue(apk.exists())
        assertTrue(StorageCleanup.deleteInstalledUpdate(dir, 157, { 157 }, now))
        assertFalse(apk.exists())
    }
}
