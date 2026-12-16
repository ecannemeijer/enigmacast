package com.enigmacast.data.cache

import java.io.File

/**
 * Keeps the app's caches from growing without end.
 *
 * - cache/tmdb: one file per TMDB answer. An answer older than a day is not used any more
 *   (TmdbDiskCache), but the file stayed. Old files go, and the rest is capped (oldest first).
 * - cache/subsource: downloaded subtitle files, trimmed by age.
 * - cache/updates: the downloaded update APK, removed once that version (or a newer one) runs.
 */
object StorageCleanup {
    const val TMDB_MAX_AGE_MS = 24L * 60 * 60 * 1000
    const val TMDB_MAX_BYTES = 50L * 1024 * 1024
    const val SUBSOURCE_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

    /** Deletes files older than [maxAgeMs], then the oldest files until at most [maxBytes] remain. Returns bytes freed. */
    fun trim(dir: File, maxAgeMs: Long?, maxBytes: Long?, nowMs: Long = System.currentTimeMillis()): Long {
        val files = dir.listFiles()?.filter { it.isFile } ?: return 0
        var freed = 0L
        val kept = ArrayList<File>()
        for (f in files) {
            if (maxAgeMs != null && nowMs - f.lastModified() > maxAgeMs) {
                val size = f.length()
                if (f.delete()) freed += size else kept += f
            } else {
                kept += f
            }
        }
        if (maxBytes != null) {
            var total = kept.sumOf { it.length() }
            for (f in kept.sortedBy { it.lastModified() }) {
                if (total <= maxBytes) break
                val size = f.length()
                if (f.delete()) {
                    total -= size
                    freed += size
                }
            }
        }
        return freed
    }

    /**
     * Deletes a downloaded update APK whose version is already installed ([apkVersionCode] <=
     * [installedVersionCode]), and unfinished downloads older than a day. A newer APK that was
     * downloaded but not installed yet stays. Returns true when something was deleted.
     */
    fun deleteInstalledUpdate(dir: File, installedVersionCode: Long, apkVersionCode: (File) -> Long?, nowMs: Long = System.currentTimeMillis()): Boolean {
        val files = dir.listFiles() ?: return false
        var deleted = false
        for (f in files) {
            if (!f.isFile) continue
            val remove = if (f.name.endsWith(".part")) {
                nowMs - f.lastModified() > TMDB_MAX_AGE_MS
            } else {
                val code = apkVersionCode(f)
                code != null && code <= installedVersionCode
            }
            if (remove && f.delete()) deleted = true
        }
        return deleted
    }
}
