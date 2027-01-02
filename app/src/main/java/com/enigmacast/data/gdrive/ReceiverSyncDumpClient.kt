package com.enigmacast.data.gdrive

import com.enigmacast.data.enigmasync.EnigmaSyncClient
import com.enigmacast.data.enigmasync.SyncServerConfig
import com.enigmacast.domain.gdrive.GoogleDriveSnapshot
import com.enigmacast.domain.gdrive.ReceiverReturnSource
import com.enigmacast.domain.gdrive.ReceiverReturnWriter
import com.enigmacast.domain.gdrive.SyncedTombstone
import com.enigmacast.domain.gdrive.SyncedAudioBoost
import com.enigmacast.domain.gdrive.SyncedDocument
import com.enigmacast.domain.gdrive.SyncedFavorite
import com.enigmacast.domain.gdrive.SyncedHistory
import com.enigmacast.domain.gdrive.SyncedPlaylist
import com.enigmacast.domain.gdrive.SyncedProfile
import com.enigmacast.domain.gdrive.SyncedProvider
import com.enigmacast.domain.gdrive.SyncedProviders
import com.enigmacast.domain.gdrive.SyncedResume
import com.enigmacast.domain.sync.AudioBoostSync
import com.enigmacast.domain.sync.LibrarySync
import com.enigmacast.domain.sync.SyncPullStream
import com.enigmacast.domain.sync.TorrentSync
import java.io.IOException
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Abstraction for reading the full state from the Enigma2 receiver sync server (testable). */
interface ReceiverSyncDumpSource {
    fun isConfigured(): Boolean

    @Throws(IOException::class)
    suspend fun pullFullSnapshot(): GoogleDriveSnapshot
}

/**
 * Pulls the FULL current state from the Enigma2 receiver sync server (starting from cursor 0 for
 * every profile plus the shared torrent stream, plus playlists and providers) without modifying
 * the receiver's database or the local receiver-sync cursors.
 */
@Singleton
class EnigmaReceiverSyncDumpSource @Inject constructor(
    private val client: EnigmaSyncClient,
) : ReceiverSyncDumpSource, ReceiverReturnSource {

    private inline fun <T> receiverCall(block: () -> T): T = try {
        block()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: IOException) {
        throw e
    } catch (e: Exception) {
        throw IOException(e.message ?: "Receiver sync server is unreachable", e)
    }

    override suspend fun pushMergedSnapshot(merged: GoogleDriveSnapshot, receiver: GoogleDriveSnapshot) =
        withContext(Dispatchers.IO) {
            receiverCall {
                val config = client.config() ?: throw IOException("Receiver sync server is not configured")
                ReceiverReturnWriter(post = { path, body ->
                    client.request(config, "POST", path, body.toByteArray(Charsets.UTF_8))
                }).write(merged, receiver)
            }
        }

    override fun isConfigured(): Boolean = client.config() != null

    override suspend fun pullFullSnapshot(): GoogleDriveSnapshot = withContext(Dispatchers.IO) {
        receiverCall { pullFullSnapshotInternal() }
    }

    private suspend fun pullFullSnapshotInternal(): GoogleDriveSnapshot {
        val config = client.config() ?: throw IOException("Receiver sync server is not configured")
        val now = System.currentTimeMillis()

        // 1. Profiles
        val profilesText = client.request(config, "GET", "/api/v1/profiles")
        val profilesArray = JSONObject(profilesText).optJSONArray("profiles") ?: JSONArray()
        val profiles = ArrayList<SyncedProfile>()
        val uuids = ArrayList<String>()
        for (i in 0 until profilesArray.length()) {
            val row = profilesArray.optJSONObject(i) ?: continue
            val uuid = row.optString("uuid")
            if (uuid.isBlank()) continue
            val deleted = row.optBoolean("deleted", false)
            profiles += SyncedProfile(
                uuid = uuid,
                name = row.optString("name"),
                avatar = row.optInt("avatar", 0),
                language = row.optString("language").takeIf { it.isNotBlank() },
                updatedMs = row.optLong("updated_ms", row.optLong("updatedMs", now)),
                deleted = deleted,
            )
            if (!deleted) uuids += uuid
        }

        // 2. Pull full change log from cursor=0 for every profile + shared torrent profile
        val settingsMap = LinkedHashMap<String, SyncedDocument>()
        val favoritesMap = LinkedHashMap<String, SyncedFavorite>()
        val resumesMap = LinkedHashMap<String, SyncedResume>()
        val historiesMap = LinkedHashMap<String, SyncedHistory>()
        val boostsMap = LinkedHashMap<String, SyncedAudioBoost>()
        var torrentDoc: SyncedDocument? = null
        val favoriteTombs = LinkedHashMap<String, SyncedTombstone>()
        val resumeTombs = LinkedHashMap<String, SyncedTombstone>()
        val profileTimes = LinkedHashMap<String, Long>()

        val streamsToPull = uuids + TorrentSync.SHARED_PROFILE
        for (profileId in streamsToPull) {
            val changes = pullAllPages(config, profileId)
            for (change in changes) {
                val entity = change.optString("entity")
                val op = change.optString("op")
                val updatedMs = change.optLong("updated_ms", 0L)
                val changeId = change.optString("change_id")
                val recordKey = change.optString("record_key")
                val payload = payloadText(change)

                when (entity) {
                    "profile" -> profileTimes[profileId] = maxOf(profileTimes[profileId] ?: 0L, updatedMs)
                    "settings" -> {
                        if (op == "upsert" && payload.isNotBlank()) {
                            val prev = settingsMap[profileId]
                            if (prev == null || updatedMs >= prev.updatedMs) {
                                settingsMap[profileId] = SyncedDocument(payload, updatedMs, changeId)
                            }
                        }
                    }
                    TorrentSync.ENTITY -> {
                        if (op == "upsert" && payload.isNotBlank()) {
                            if (torrentDoc == null || updatedMs >= torrentDoc!!.updatedMs) {
                                torrentDoc = SyncedDocument(payload, updatedMs, changeId)
                            }
                        }
                    }
                    AudioBoostSync.ENTITY -> {
                        if (op == "upsert" && recordKey.isNotBlank()) {
                            val parsedBoost = AudioBoostSync.parse(recordKey, payload) ?: continue
                            val key = "$profileId|${parsedBoost.channelKey}"
                            val prev = boostsMap[key]
                            if (prev == null || updatedMs >= prev.updatedMs) {
                                boostsMap[key] = SyncedAudioBoost(profileId, parsedBoost.channelKey, parsedBoost.level, updatedMs, changeId)
                            }
                        }
                    }
                    LibrarySync.FAVORITE -> {
                        val key = LibrarySync.keyOfChange(recordKey, payload) ?: continue
                        val mapKey = "$profileId|${key.first}|${key.second}|${key.third}"
                        if (op == "delete") {
                            favoritesMap.remove(mapKey)
                            favoriteTombs[mapKey] = SyncedTombstone(profileId, LibrarySync.recordKey(key.first, key.second, key.third), updatedMs)
                        } else if (op == "upsert") {
                            favoriteTombs.remove(mapKey)
                            val row = LibrarySync.favoriteFrom(profileId, key, payload, updatedMs, null)
                            favoritesMap[mapKey] = SyncedFavorite(
                                profileId = row.profileId,
                                source = row.source,
                                kind = row.kind,
                                id = row.id,
                                title = row.title,
                                poster = row.poster,
                                backdrop = row.backdrop,
                                year = row.year,
                                categoryId = row.categoryId,
                                extension = row.extension,
                                url = row.url,
                                addedMs = row.addedMs,
                            )
                        }
                    }
                    LibrarySync.PROGRESS -> {
                        val key = LibrarySync.keyOfChange(recordKey, payload) ?: continue
                        val mapKey = "$profileId|${key.first}|${key.second}|${key.third}"
                        if (op == "delete") {
                            resumesMap.remove(mapKey)
                            resumeTombs[mapKey] = SyncedTombstone(profileId, LibrarySync.recordKey(key.first, key.second, key.third), updatedMs)
                        } else if (op == "upsert") {
                            resumeTombs.remove(mapKey)
                            val row = LibrarySync.progressFrom(profileId, key, payload, updatedMs, null)
                            resumesMap[mapKey] = SyncedResume(
                                profileId = row.profileId,
                                source = row.source,
                                kind = row.kind,
                                id = row.id,
                                positionMs = row.positionMs,
                                durationMs = row.durationMs,
                                updatedMs = row.updatedMs,
                                title = row.title,
                                poster = row.poster,
                                extension = row.extension,
                                url = row.url,
                                categoryId = row.categoryId,
                                seriesId = row.seriesId,
                                seriesTitle = row.seriesTitle,
                                season = row.season,
                                episode = row.episode,
                            )
                        }
                    }
                    LibrarySync.HISTORY -> {
                        if (op == "upsert") {
                            val key = LibrarySync.keyOfChange(recordKey, payload) ?: continue
                            val row = LibrarySync.historyFrom(profileId, key, payload, updatedMs) ?: continue
                            val mapKey = "$profileId|${row.source}|${row.kind}|${row.id}"
                            val prev = historiesMap[mapKey]
                            historiesMap[mapKey] = if (prev == null) {
                                SyncedHistory(
                                    profileId = row.profileId,
                                    source = row.source,
                                    kind = row.kind,
                                    id = row.id,
                                    seriesId = row.seriesId,
                                    positionMs = row.positionMs,
                                    durationMs = row.durationMs,
                                    watched = row.watched,
                                    updatedMs = row.updatedMs,
                                )
                            } else {
                                prev.copy(
                                    seriesId = row.seriesId ?: prev.seriesId,
                                    positionMs = maxOf(prev.positionMs, row.positionMs),
                                    durationMs = maxOf(prev.durationMs, row.durationMs),
                                    watched = prev.watched || row.watched,
                                    updatedMs = maxOf(prev.updatedMs, row.updatedMs),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Playlist (optional endpoint; ignore 404/empty)
        val playlist = runCatching {
            val text = client.request(config, "GET", "/api/v1/playlists")
            val obj = JSONObject(text).optJSONObject("playlist") ?: return@runCatching null
            SyncedPlaylist(
                kind = obj.optString("kind", "M3U"),
                m3uUrl = obj.optString("m3uUrl"),
                server = obj.optString("server"),
                username = obj.optString("username"),
                password = obj.optString("password"),
                updatedMs = obj.optLong("updatedMs", 0L),
                changeId = obj.optString("changeId"),
            )
        }.getOrNull()

        // 4. Multi-providers (optional endpoint)
        val providers = runCatching {
            val text = client.request(config, "GET", "/api/v1/iptv/providers")
            val root = JSONObject(text)
            val arr = root.optJSONArray("providers") ?: return@runCatching null
            if (arr.length() == 0) return@runCatching null
            val list = ArrayList<SyncedProvider>(arr.length())
            for (i in 0 until arr.length()) {
                val row = arr.optJSONObject(i) ?: continue
                val id = row.optString("id")
                if (id.isBlank()) continue
                list += SyncedProvider(
                    id = id,
                    name = row.optString("name"),
                    kind = row.optString("kind", "M3U"),
                    m3uUrl = row.optString("m3uUrl"),
                    server = row.optString("server"),
                    username = row.optString("username"),
                    password = row.optString("password"),
                    enabled = row.optBoolean("enabled", true),
                    sortOrder = row.optInt("sortOrder", i),
                    userAgent = row.optString("userAgent"),
                    httpHeaders = row.optString("httpHeaders"),
                )
            }
            SyncedProviders(
                providers = list,
                updatedMs = root.optLong("updatedMs", 0L),
                changeId = root.optString("changeId"),
            )
        }.getOrNull()

        return GoogleDriveSnapshot(
            schemaVersion = GoogleDriveSnapshot.CURRENT_SCHEMA,
            updatedMs = now,
            profiles = profiles.map { p -> profileTimes[p.uuid]?.let { p.copy(updatedMs = it) } ?: p },
            settings = settingsMap,
            favorites = favoritesMap.values.toList(),
            favoriteTombstones = favoriteTombs.values.toList(),
            resumes = resumesMap.values.toList(),
            resumeTombstones = resumeTombs.values.toList(),
            histories = historiesMap.values.toList(),
            audioBoosts = boostsMap.values.toList(),
            playlist = playlist,
            providers = providers,
            torrent = torrentDoc,
        ).normalized().copy(updatedMs = now)
    }

    private suspend fun pullAllPages(config: SyncServerConfig, profileId: String): List<JSONObject> {
        val encoded = URLEncoder.encode(profileId, "UTF-8")
        val all = ArrayList<JSONObject>()
        var cursor = 0
        val limit = 200
        while (true) {
            val pageChanges = ArrayList<JSONObject>()
            val page = client.openStream(config, "/api/v1/sync/pull?profileId=$encoded&cursor=$cursor&limit=$limit").use { reader ->
                SyncPullStream.read(reader) { raw -> pageChanges += JSONObject(raw) }
            }
            all += pageChanges
            val next = page.cursor ?: page.lastRev ?: cursor
            val done = when (page.more) {
                false -> true
                true -> next <= cursor
                null -> pageChanges.size < limit || next <= cursor
            }
            cursor = next
            if (done) break
        }
        return all
    }

    private fun payloadText(change: JSONObject): String {
        val value = change.opt("payload") ?: return ""
        return if (value is String) value else value.toString()
    }
}
