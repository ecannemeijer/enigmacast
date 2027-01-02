package com.enigmacast.domain.gdrive

import com.enigmacast.domain.sync.LibrarySync
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

sealed interface DriveDisconnectReason {
    data object ReceiverUnavailable : DriveDisconnectReason
    data object DriveSyncFailed : DriveDisconnectReason
}

sealed interface DriveDisconnectOutcome {
    data class Disconnected(val returnedItems: Int? = null, val forced: Boolean = false) : DriveDisconnectOutcome
    data class NeedsConfirmation(val reason: DriveDisconnectReason, val detail: String = "") : DriveDisconnectOutcome
    data class Failed(val message: String) : DriveDisconnectOutcome
}

/** Key used by the receiver and local library. Older Drive test builds wrote colon-separated keys. */
object DriveLibraryKeys {
    fun parts(key: String): Triple<String, String, String>? {
        val slash = key.indexOf('/')
        val colon = key.indexOf(':')
        val separator = when {
            slash < 0 -> if (colon < 0) return null else ':'
            colon < 0 -> '/'
            slash < colon -> '/'
            else -> ':'
        }
        val p = key.split(separator, limit = 3)
        if (p.size != 3 || p.any { it.isBlank() }) return null
        return Triple(p[0], p[1], p[2])
    }

    fun canonical(key: String): String {
        val p = parts(key) ?: return key
        return LibrarySync.recordKey(p.first, p.second, p.third)
    }

    fun normalize(t: SyncedTombstone): SyncedTombstone {
        val c = canonical(t.recordKey)
        return if (c == t.recordKey) t else t.copy(recordKey = c)
    }
}

interface ReceiverReturnSource {
    fun isConfigured(): Boolean
    suspend fun pullFullSnapshot(): GoogleDriveSnapshot
    suspend fun pushMergedSnapshot(merged: GoogleDriveSnapshot, receiver: GoogleDriveSnapshot)
}

object GoogleDriveReturnSync {
    suspend fun run(
        receiver: ReceiverReturnSource,
        finalDriveSync: suspend () -> DriveSyncOutcome,
        readLocal: suspend () -> GoogleDriveSnapshot,
        saveBackup: (GoogleDriveSnapshot) -> Unit,
        applyLocal: suspend (GoogleDriveSnapshot) -> Unit,
        disconnect: suspend () -> Unit,
        force: Boolean = false,
        nowMs: () -> Long = { System.currentTimeMillis() },
    ): DriveDisconnectOutcome {
        if (force) {
            return try {
                saveBackup(readLocal())
                disconnect()
                DriveDisconnectOutcome.Disconnected(forced = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DriveDisconnectOutcome.Failed(e.message ?: "Disconnect failed")
            }
        }
        if (!receiver.isConfigured()) {
            return try {
                disconnect()
                DriveDisconnectOutcome.Disconnected()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                DriveDisconnectOutcome.Failed(e.message ?: "Disconnect failed")
            }
        }

        val finalSync = try {
            finalDriveSync()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DriveSyncOutcome.Failed(e.message ?: "Google Drive sync failed")
        }
        if (finalSync !is DriveSyncOutcome.Success) {
            return DriveDisconnectOutcome.NeedsConfirmation(
                DriveDisconnectReason.DriveSyncFailed,
                (finalSync as? DriveSyncOutcome.Failed)?.message.orEmpty(),
            )
        }

        val receiverState = try {
            receiver.pullFullSnapshot()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return DriveDisconnectOutcome.NeedsConfirmation(DriveDisconnectReason.ReceiverUnavailable, e.message.orEmpty())
        }

        val merged: GoogleDriveSnapshot
        try {
            val local = readLocal()
            val base = GoogleDriveMerge.merge(local, receiverState, nowMs()).merged
            merged = unionProviders(base, local.providers, receiverState.providers)
            saveBackup(merged)
            applyLocal(merged)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return DriveDisconnectOutcome.Failed(e.message ?: "Could not prepare data for the receiver")
        }

        try {
            receiver.pushMergedSnapshot(merged, receiverState)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return DriveDisconnectOutcome.NeedsConfirmation(DriveDisconnectReason.ReceiverUnavailable, e.message.orEmpty())
        }

        return try {
            disconnect()
            DriveDisconnectOutcome.Disconnected(returnedItems = merged.itemCount())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DriveDisconnectOutcome.Failed(e.message ?: "Disconnect failed")
        }
    }

    private fun unionProviders(
        merged: GoogleDriveSnapshot,
        local: SyncedProviders?,
        receiver: SyncedProviders?,
    ): GoogleDriveSnapshot {
        if (local == null || receiver == null) return merged
        val winner = merged.providers ?: local
        val other = if (winner == local) receiver else local
        val all = LinkedHashMap<String, SyncedProvider>()
        winner.providers.forEach { all[it.id] = it }
        other.providers.forEach { if (!all.containsKey(it.id)) all[it.id] = it }
        if (all.size == winner.providers.size) return merged
        return merged.copy(providers = winner.copy(providers = all.values.toList()))
    }
}

/** Sends the merged state using the receiver's existing sync API. Unchanged records are skipped. */
class ReceiverReturnWriter(
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val post: (path: String, body: String) -> String,
) {
    fun write(merged: GoogleDriveSnapshot, receiver: GoogleDriveSnapshot) {
        val remoteProfiles = receiver.profiles.associateBy { it.uuid }
        for (p in merged.profiles) {
            if (p.uuid.isBlank()) continue
            val old = remoteProfiles[p.uuid]
            if (old != null && old.name == p.name && old.avatar == p.avatar &&
                old.language.orEmpty() == p.language.orEmpty() && old.deleted == p.deleted
            ) continue
            if (p.deleted && (old == null || old.deleted)) continue
            val body = buildJsonObject {
                put("uuid", p.uuid)
                put("name", p.name)
                put("avatar", p.avatar)
                put("updatedMs", p.updatedMs)
                put("changeId", "${p.uuid}:${p.updatedMs}:${p.deleted}")
                put("deleted", p.deleted)
                if (!p.language.isNullOrBlank()) put("language", p.language)
            }
            val result = jsonObject(post("/api/v1/profiles", body.toString()))["result"]?.jsonPrimitive?.content
            if (result != "accept" && result != "replay") {
                throw IOException("Receiver did not accept profile change")
            }
        }

        val deletedProfiles = merged.profiles.filter { it.deleted }.map { it.uuid }.toSet()
        val changes = ArrayList<JsonObject>()

        fun add(profile: String, entity: String, key: String, op: String, payload: JsonElement, updated: Long, existingTime: Long?) {
            if (profile.isBlank() || profile in deletedProfiles) return
            var time = updated
            var id = "return-" + newId()
            if (existingTime != null && existingTime >= updated) {
                // The merged value differs from the receiver's copy. Win an equal-time conflict
                // (for example combined watch history), while a later concurrent change still wins.
                time = existingTime
                id = "\uFFFF-return-" + newId()
            }
            changes += buildJsonObject {
                put("profileId", profile)
                put("entity", entity)
                put("key", key)
                put("op", op)
                put("payload", payload)
                put("updatedMs", time)
                put("changeId", id)
            }
        }

        val deletedFavorites = merged.favoriteTombstones.associateBy { tombKey(it.profileId, it.recordKey) }
        val deletedResumes = merged.resumeTombstones.associateBy { tombKey(it.profileId, it.recordKey) }

        val remoteSettings = receiver.settings
        for ((profile, doc) in merged.settings) {
            val old = remoteSettings[profile]
            if (old?.payload == doc.payload) continue
            add(profile, "settings", "scope", "upsert", document(doc.payload), doc.updatedMs, old?.updatedMs)
        }

        val remoteFav = receiver.favorites.associateBy { it.compositeKey() }
        for (f in merged.favorites) {
            val old = remoteFav[f.compositeKey()]
            if (old == f) continue
            if (old != null && old.copy(poster = old.poster?.ifEmpty { null }, backdrop = old.backdrop?.ifEmpty { null }) ==
                f.copy(poster = f.poster?.ifEmpty { null }, backdrop = f.backdrop?.ifEmpty { null })
            ) continue
            add(f.profileId, LibrarySync.FAVORITE, LibrarySync.recordKey(f.source, f.kind, f.id), "upsert",
                buildJsonObject {
                    put("source", f.source); put("kind", f.kind); put("id", f.id)
                    put("title", f.title); put("addedMs", f.addedMs)
                    put("poster", f.poster.orEmpty()); put("backdrop", f.backdrop.orEmpty())
                    f.year?.let { put("year", it) }
                    put("categoryId", f.categoryId); put("extension", f.extension); put("url", f.url)
                },
                f.addedMs, old?.addedMs ?: receiver.favoriteTombstones.firstOrNull {
                    tombKey(it.profileId, it.recordKey) == tombKey(f.profileId, LibrarySync.recordKey(f.source, f.kind, f.id))
                }?.deletedMs)
        }

        val remoteRes = receiver.resumes.associateBy { it.compositeKey() }
        for (r in merged.resumes) {
            val old = remoteRes[r.compositeKey()]
            if (old != null && clean(old) == clean(r)) continue
            add(r.profileId, LibrarySync.PROGRESS, LibrarySync.recordKey(r.source, r.kind, r.id), "upsert",
                buildJsonObject {
                    put("source", r.source); put("kind", r.kind); put("id", r.id)
                    put("positionMs", r.positionMs); put("durationMs", r.durationMs); put("updatedMs", r.updatedMs)
                    put("title", r.title); put("poster", r.poster.orEmpty())
                    put("extension", r.extension); put("url", r.url); put("categoryId", r.categoryId)
                    put("seriesId", r.seriesId.orEmpty()); put("seriesTitle", r.seriesTitle.orEmpty())
                    put("season", r.season); put("episode", r.episode)
                },
                r.updatedMs, old?.updatedMs ?: receiver.resumeTombstones.firstOrNull {
                    tombKey(it.profileId, it.recordKey) == tombKey(r.profileId, LibrarySync.recordKey(r.source, r.kind, r.id))
                }?.deletedMs)
        }

        fun deletes(
            entity: String,
            tombs: Map<String, SyncedTombstone>,
            remoteItems: Map<String, Long>,
            remoteTombs: List<SyncedTombstone>,
        ) {
            val known = remoteTombs.associate { tombKey(it.profileId, it.recordKey) to it.deletedMs }
            for ((k, t) in tombs) {
                val p = DriveLibraryKeys.parts(t.recordKey) ?: continue
                if (k !in remoteItems && known.containsKey(k)) continue
                add(t.profileId, entity, LibrarySync.recordKey(p.first, p.second, p.third), "delete",
                    buildJsonObject { put("source", p.first); put("kind", p.second); put("id", p.third) },
                    t.deletedMs, remoteItems[k])
            }
        }
        deletes(
            LibrarySync.FAVORITE, deletedFavorites,
            receiver.favorites.associate { tombKey(it.profileId, LibrarySync.recordKey(it.source, it.kind, it.id)) to it.addedMs },
            receiver.favoriteTombstones,
        )
        deletes(
            LibrarySync.PROGRESS, deletedResumes,
            receiver.resumes.associate { tombKey(it.profileId, LibrarySync.recordKey(it.source, it.kind, it.id)) to it.updatedMs },
            receiver.resumeTombstones,
        )

        val remoteHistory = receiver.histories.associateBy { it.compositeKey() }
        for (h in merged.histories) {
            val old = remoteHistory[h.compositeKey()]
            if (old != null && old.copy(seriesId = old.seriesId?.ifEmpty { null }) == h.copy(seriesId = h.seriesId?.ifEmpty { null })) continue
            add(h.profileId, LibrarySync.HISTORY, LibrarySync.recordKey(h.source, h.kind, h.id), "upsert",
                buildJsonObject {
                    put("source", h.source); put("kind", h.kind); put("id", h.id)
                    put("seriesId", h.seriesId.orEmpty())
                    put("positionMs", h.positionMs); put("durationMs", h.durationMs)
                    put("watched", h.watched); put("updatedMs", h.updatedMs)
                },
                h.updatedMs, old?.updatedMs)
        }

        val remoteBoost = receiver.audioBoosts.associateBy { it.compositeKey() }
        for (b in merged.audioBoosts) {
            val old = remoteBoost[b.compositeKey()]
            if (old != null && old.level == b.level) continue
            add(b.profileId, "audio_boost", LibrarySync.recordKey("boost", "live", b.channelKey), "upsert",
                buildJsonObject {
                    put("source", "boost"); put("kind", "live"); put("id", b.channelKey)
                    put("level", b.level); put("updatedMs", b.updatedMs)
                },
                b.updatedMs, old?.updatedMs)
        }

        merged.torrent?.let { doc ->
            if (receiver.torrent?.payload != doc.payload) {
                add("*", "torrent", "torrent/settings/device", "upsert", document(doc.payload), doc.updatedMs, receiver.torrent?.updatedMs)
            }
        }

        for (chunk in changes.chunked(LibrarySync.PUSH_CHUNK)) {
            val body = buildJsonObject { put("changes", buildJsonArray { chunk.forEach { add(it) } }) }.toString()
            val results = jsonObject(post("/api/v1/sync/push", body))["results"]?.jsonArray
                ?: throw IOException("Receiver returned no sync result")
            if (results.size != chunk.size) throw IOException("Receiver returned an incomplete sync result")
            if (results.any { it.jsonPrimitive.content !in setOf("accept", "replay") }) {
                throw IOException("Receiver data changed during synchronization; try again")
            }
        }

        merged.playlist?.let { p ->
            val old = receiver.playlist
            if (old == null || old.copy(updatedMs = 0, changeId = "") != p.copy(updatedMs = 0, changeId = "")) {
                val time = maxOf(p.updatedMs, old?.updatedMs ?: 0L)
                val body = buildJsonObject {
                    put("m3uUrl", p.m3uUrl); put("server", p.server)
                    put("username", p.username); put("password", p.password); put("kind", p.kind)
                    put("updatedMs", time); put("changeId", revision(time, old?.updatedMs))
                }
                checkResult(post("/api/v1/playlists", body.toString()))
            }
        }

        merged.providers?.let { p ->
            val old = receiver.providers
            val comparable = p.providers.map { compareProvider(it) }
            if (old == null || old.providers.map { compareProvider(it) } != comparable) {
                val time = maxOf(p.updatedMs, old?.updatedMs ?: 0L)
                val body = buildJsonObject {
                    put("providers", buildJsonArray {
                        p.providers.forEach { provider ->
                            add(buildJsonObject {
                                put("id", provider.id); put("name", provider.name); put("kind", provider.kind)
                                put("m3uUrl", provider.m3uUrl); put("server", provider.server)
                                put("username", provider.username); put("password", provider.password)
                                put("sortOrder", provider.sortOrder)
                            })
                        }
                    })
                    put("updatedMs", time); put("changeId", revision(time, old?.updatedMs))
                }
                checkResult(post("/api/v1/iptv/providers", body.toString()))
            }
        }
    }

    private fun revision(time: Long, old: Long?): String =
        if (old != null && old >= time) "\uFFFF-return-" + newId() else "return-" + newId()

    private fun compareProvider(p: SyncedProvider) = p.copy(enabled = true, userAgent = "", httpHeaders = "")

    private fun clean(r: SyncedResume) = r.copy(
        poster = r.poster?.ifEmpty { null },
        seriesId = r.seriesId?.ifEmpty { null },
        seriesTitle = r.seriesTitle?.ifEmpty { null },
    )

    private fun tombKey(profile: String, key: String) = "$profile|${DriveLibraryKeys.canonical(key)}"

    private fun document(payload: String): JsonElement = try {
        Json.parseToJsonElement(payload)
    } catch (e: Exception) {
        throw IOException("Invalid synchronized document", e)
    }

    private fun jsonObject(text: String): JsonObject = try {
        Json.parseToJsonElement(text).jsonObject
    } catch (e: Exception) {
        throw IOException("Invalid response from receiver", e)
    }

    private fun checkResult(text: String) {
        val result = jsonObject(text)["result"]?.jsonPrimitive?.content
        if (result != "accept" && result != "replay") throw IOException("Receiver data changed during synchronization; try again")
    }
}
