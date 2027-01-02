package com.enigmacast.domain.gdrive

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SyncedProfile(
    val uuid: String,
    val name: String,
    val avatar: Int = 0,
    val language: String? = null,
    val updatedMs: Long = 0L,
    val deleted: Boolean = false,
)

@Serializable
data class SyncedDocument(
    val payload: String,
    val updatedMs: Long = 0L,
    val changeId: String = "",
)

@Serializable
data class SyncedFavorite(
    val profileId: String,
    val source: String,
    val kind: String,
    val id: String,
    val title: String,
    val poster: String? = null,
    val backdrop: String? = null,
    val year: Int? = null,
    val categoryId: String = "",
    val extension: String = "",
    val url: String = "",
    val addedMs: Long = 0L,
) {
    fun compositeKey(): String = "$profileId|$source|$kind|$id"
    fun recordKey(): String = "$source:$kind:$id"
}

@Serializable
data class SyncedResume(
    val profileId: String,
    val source: String,
    val kind: String,
    val id: String,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val updatedMs: Long = 0L,
    val title: String = "",
    val poster: String? = null,
    val extension: String = "",
    val url: String = "",
    val categoryId: String = "",
    val seriesId: String? = null,
    val seriesTitle: String? = null,
    val season: Int = 0,
    val episode: Int = 0,
) {
    fun compositeKey(): String = "$profileId|$source|$kind|$id"
    fun recordKey(): String = "$source:$kind:$id"
}

@Serializable
data class SyncedTombstone(
    val profileId: String,
    val recordKey: String,
    val deletedMs: Long,
) {
    fun compositeKey(): String = "$profileId|$recordKey"
}

@Serializable
data class SyncedHistory(
    val profileId: String,
    val source: String,
    val kind: String,
    val id: String,
    val seriesId: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val watched: Boolean = false,
    val updatedMs: Long = 0L,
) {
    fun compositeKey(): String = "$profileId|$source|$kind|$id"
}

@Serializable
data class SyncedAudioBoost(
    val profileId: String,
    val channelKey: String,
    val level: Int,
    val updatedMs: Long = 0L,
    val changeId: String = "",
) {
    fun compositeKey(): String = "$profileId|$channelKey"
}

@Serializable
data class SyncedPlaylist(
    val kind: String,
    val m3uUrl: String = "",
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val updatedMs: Long = 0L,
    val changeId: String = "",
)

@Serializable
data class SyncedProvider(
    val id: String,
    val name: String = "",
    val kind: String = "M3U",
    val m3uUrl: String = "",
    val server: String = "",
    val username: String = "",
    val password: String = "",
    val enabled: Boolean = true,
    val sortOrder: Int = 0,
    val userAgent: String = "",
    val httpHeaders: String = "",
)

@Serializable
data class SyncedProviders(
    val providers: List<SyncedProvider> = emptyList(),
    val updatedMs: Long = 0L,
    val changeId: String = "",
)

/**
 * Complete user state mirrored to Google Drive appDataFolder (GZIP + AES-256-GCM encrypted).
 * Covers the exact same entities as the Enigma2 receiver sync server.
 */
@Serializable
data class GoogleDriveSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA,
    val updatedMs: Long = 0L,
    val profiles: List<SyncedProfile> = emptyList(),
    val settings: Map<String, SyncedDocument> = emptyMap(),
    val favorites: List<SyncedFavorite> = emptyList(),
    val favoriteTombstones: List<SyncedTombstone> = emptyList(),
    val resumes: List<SyncedResume> = emptyList(),
    val resumeTombstones: List<SyncedTombstone> = emptyList(),
    val histories: List<SyncedHistory> = emptyList(),
    val audioBoosts: List<SyncedAudioBoost> = emptyList(),
    val playlist: SyncedPlaylist? = null,
    val providers: SyncedProviders? = null,
    val torrent: SyncedDocument? = null,
) {
    /** Total countable user items in this snapshot (for migration/sync summaries). */
    fun itemCount(): Int =
        profiles.count { !it.deleted } +
            settings.size +
            favorites.size +
            resumes.size +
            histories.size +
            audioBoosts.size +
            (if (playlist != null) 1 else 0) +
            (providers?.providers?.size ?: 0) +
            (if (torrent != null) 1 else 0)

    /** Canonical copy with deterministic ordering and zeroed envelope timestamp for equality checks. */
    fun normalized(): GoogleDriveSnapshot = copy(
        updatedMs = 0L,
        profiles = profiles.sortedBy { it.uuid },
        settings = settings.toSortedMap(),
        favorites = favorites.sortedBy { it.compositeKey() },
        favoriteTombstones = favoriteTombstones.sortedBy { it.compositeKey() },
        resumes = resumes.sortedBy { it.compositeKey() },
        resumeTombstones = resumeTombstones.sortedBy { it.compositeKey() },
        histories = histories.sortedBy { it.compositeKey() },
        audioBoosts = audioBoosts.sortedBy { it.compositeKey() },
        providers = providers?.copy(providers = providers.providers.sortedWith(compareBy({ it.sortOrder }, { it.id }))),
    )

    companion object {
        const val CURRENT_SCHEMA = 1

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

        fun encode(snapshot: GoogleDriveSnapshot): String = json.encodeToString(snapshot)

        fun decode(raw: String): GoogleDriveSnapshot = json.decodeFromString(raw)
    }
}
