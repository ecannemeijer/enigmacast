package com.enigmacast.domain.sync

import java.util.Locale

/**
 * Free and total memory of the receiver the sync server runs on, from `memory` in
 * GET /api/v1/health (sync server 0.3.4 and newer). Older servers do not send it: null.
 */
data class SyncServerMemory(val availableBytes: Long, val totalBytes: Long) {
    companion object {
        /** Both values present and sensible, else null (the settings row then stays hidden). */
        fun of(availableBytes: Long?, totalBytes: Long?): SyncServerMemory? {
            if (availableBytes == null || totalBytes == null || totalBytes <= 0 || availableBytes < 0) return null
            return SyncServerMemory(minOf(availableBytes, totalBytes), totalBytes)
        }

        /** "187 MB", "1.5 GB" (binary units, as the receiver reports them). */
        fun format(bytes: Long, locale: Locale = Locale.getDefault()): String {
            val mb = bytes / (1024.0 * 1024.0)
            return if (mb >= 1024) String.format(locale, "%.1f GB", mb / 1024) else String.format(locale, "%d MB", Math.round(mb))
        }
    }

    val percentFree: Int get() = ((availableBytes * 100.0) / totalBytes).let { Math.round(it).toInt() }
}
