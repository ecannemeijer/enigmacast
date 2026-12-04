package com.enigmacast.data.enigmasync

import com.enigmacast.data.db.SyncOutboxDao
import com.enigmacast.data.db.SyncOutboxRow
import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.data.torrent.ScraperRepository
import com.enigmacast.domain.sync.SyncApply
import com.enigmacast.domain.sync.TorrentSync
import com.enigmacast.domain.sync.TorrentSyncDocument
import com.enigmacast.util.EnigmaLog
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Device-wide torrent manifest URL and Settings > Torrent choices.
 * The URL stays in the encrypted secret store; this class only moves it through the
 * generic sync record (entity "torrent", profile "*").
 */
@Singleton
class TorrentSyncStore @Inject constructor(
    private val scraper: ScraperRepository,
    private val settings: SettingsRepository,
    private val outbox: SyncOutboxDao,
    private val meta: TorrentSyncMeta,
    private val trigger: SyncTrigger,
) {
    suspend fun currentDocument(): TorrentSyncDocument = TorrentSyncDocument(
        manifest = scraper.savedManifest().orEmpty(),
        selection = settings.current().torrentSelection.sanitized(),
    )

    /** A local edit of the URL or the torrent selection. */
    suspend fun onLocalChange() {
        if (meta.applying) return
        val encoded = TorrentSync.encode(currentDocument())
        if (encoded == meta.quietFingerprint) return
        meta.quietFingerprint = null
        meta.markDirty()
        trigger.nudge()
    }

    /**
     * First sync of a TV that already has torrent settings, when the server had no torrent
     * document. Untouched defaults are not uploaded.
     */
    suspend fun backfillIfNeeded(sawRemote: Boolean) {
        if (meta.revision() != null || sawRemote) return
        val local = currentDocument()
        if (TorrentSync.untouched(local)) return
        meta.markDirty()
        enqueue()
    }

    /** Queue the dirty document. Called before the outbox push. */
    suspend fun enqueue() {
        val rev = meta.revision() ?: return
        if (!rev.dirty) return
        val payload = TorrentSync.encode(currentDocument())
        outbox.put(
            SyncOutboxRow(
                changeId = rev.changeId,
                profileId = TorrentSync.SHARED_PROFILE,
                entity = TorrentSync.ENTITY,
                op = "upsert",
                payload = payload,
                updatedMs = rev.updatedMs,
                deviceId = "",
            ),
        )
        EnigmaLog.service(TorrentSync.trace(currentDocument().manifest))
    }

    /** Clear dirty only when the server accepted this exact change. */
    fun onPushResult(changeId: String, result: String) {
        if ((result == "accept" || result == "replay") && meta.revision()?.changeId == changeId) {
            meta.clearDirty()
        }
    }

    suspend fun applyRemote(payload: String?, updatedMs: Long, changeId: String) {
        val parsed = TorrentSync.decode(payload) ?: return
        val rev = meta.revision()
        if (TorrentSync.decide(rev?.updatedMs, rev?.changeId, updatedMs, changeId) != SyncApply.ACCEPT) return
        meta.applying = true
        try {
            if (parsed.hasManifest) {
                scraper.replaceManifestFromSync(parsed.document.manifest)
            }
            if (parsed.hasSelection) {
                val next = parsed.document.selection.sanitized()
                settings.update { current ->
                    if (current.torrentSelection == next) current else current.copy(torrentSelection = next)
                }
            }
            meta.accept(updatedMs, changeId)
            meta.quietFingerprint = TorrentSync.encode(currentDocument())
            EnigmaLog.service(TorrentSync.trace(parsed.document.manifest) + " applied")
        } finally {
            meta.applying = false
        }
    }
}
