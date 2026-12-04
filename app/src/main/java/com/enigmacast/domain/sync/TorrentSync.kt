package com.enigmacast.domain.sync

import com.enigmacast.domain.torrent.smart.TorrentSelectionSettings
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Device-wide torrent settings on the sync server: the addon manifest URL and every
 * Settings > Torrent choice ([TorrentSelectionSettings]).
 *
 * Stored as its own entity ([ENTITY]) under the shared profile [SHARED_PROFILE], not inside
 * the per-profile settings document, so an older app that rewrites settings/scope cannot
 * drop it, and an older app that pulls it ignores the unknown entity.
 *
 * [source]/[kind]/[id] make the outbox record key stable ("torrent/settings/device").
 * An empty [manifest] means the URL was removed (Torrent off) and must reach other TVs.
 */
@Serializable
data class TorrentSyncDocument(
    val source: String = TorrentSync.SOURCE,
    val kind: String = TorrentSync.KIND,
    val id: String = TorrentSync.ID,
    /** Empty = no manifest saved. Always written so a removal is explicit. */
    val manifest: String = "",
    val selection: TorrentSelectionSettings = TorrentSelectionSettings(),
)

data class TorrentSyncParsed(
    val document: TorrentSyncDocument,
    val hasManifest: Boolean,
    val hasSelection: Boolean,
)

object TorrentSync {
    const val ENTITY = "torrent"
    /** Device-wide record, not tied to one viewer profile. */
    const val SHARED_PROFILE = "*"
    const val SOURCE = "torrent"
    const val KIND = "settings"
    const val ID = "device"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    fun encode(document: TorrentSyncDocument): String = json.encodeToString(document.normalized())

    fun decode(raw: String?): TorrentSyncParsed? {
        if (raw.isNullOrBlank()) return null
        val element = runCatching { json.parseToJsonElement(raw) }.getOrNull() as? JsonObject ?: return null
        val document = runCatching {
            json.decodeFromJsonElement(TorrentSyncDocument.serializer(), element)
        }.getOrNull() ?: return null
        return TorrentSyncParsed(
            document = document.normalized(),
            hasManifest = "manifest" in element,
            hasSelection = "selection" in element,
        )
    }

    /** Nothing the user configured: no URL and the recommended selection. Do not upload this over a filled server copy. */
    fun untouched(document: TorrentSyncDocument): Boolean {
        val n = document.normalized()
        return n.manifest.isEmpty() && n.selection == TorrentSelectionSettings()
    }

    fun decide(storedMs: Long?, storedChange: String?, incomingMs: Long, incomingChange: String): SyncApply =
        SyncConflict.decide(storedMs, storedChange, incomingMs, incomingChange)

    /** Safe for logs: says whether a manifest is stored, never the URL or its host. */
    fun trace(manifest: String?): String =
        if (manifest.isNullOrBlank()) "torrent sync: manifest none" else "torrent sync: manifest present"
}

private fun TorrentSyncDocument.normalized(): TorrentSyncDocument = copy(
    source = TorrentSync.SOURCE,
    kind = TorrentSync.KIND,
    id = TorrentSync.ID,
    manifest = manifest.trim(),
    selection = selection.sanitized(),
)
