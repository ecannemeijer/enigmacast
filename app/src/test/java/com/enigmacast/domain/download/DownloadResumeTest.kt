package com.enigmacast.domain.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadResumeTest {
    private fun item(state: VodDownloadState) = VodDownload(id = state.name, profileId = "p", source = "s", kind = "movie", streamId = "1", title = "t", url = "u", extension = "mp4", userAgent = "", httpHeaders = "", volumeIndex = 0, fileName = "f", state = state, addedMs = 0, updatedMs = 0)

    @Test fun noServiceFromBootOnAndroid15() {
        assertFalse(DownloadResume.startOnBoot(35, pending = true))
        assertFalse(DownloadResume.startOnBoot(36, pending = true))
    }

    @Test fun olderAndroidResumesOnBootOnlyWhenPending() {
        assertTrue(DownloadResume.startOnBoot(34, pending = true))
        assertFalse(DownloadResume.startOnBoot(34, pending = false))
    }

    @Test fun pendingMeansQueuedOrRunning() {
        assertTrue(DownloadResume.pending(listOf(item(VodDownloadState.DONE), item(VodDownloadState.QUEUED))))
        assertTrue(DownloadResume.pending(listOf(item(VodDownloadState.RUNNING))))
        assertFalse(DownloadResume.pending(listOf(item(VodDownloadState.PAUSED), item(VodDownloadState.DONE), item(VodDownloadState.FAILED))))
        assertFalse(DownloadResume.pending(emptyList()))
        assertTrue(DownloadResume.startOnAppOpen(true))
    }
}