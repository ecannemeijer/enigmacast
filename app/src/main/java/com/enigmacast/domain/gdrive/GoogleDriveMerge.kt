package com.enigmacast.domain.gdrive

import com.enigmacast.domain.sync.SyncApply
import com.enigmacast.domain.sync.SyncConflict

data class GoogleDriveMergeResult(
    val merged: GoogleDriveSnapshot,
    val localNeedsApply: Boolean,
    val remoteNeedsUpload: Boolean,
    val remoteAppliedCount: Int,
)

/**
 * Pure conflict-resolution engine for Google Drive sync, matching Enigma2 receiver sync rules:
 * - Last-writer-wins per item by timestamp (tie-broken by changeId via [SyncConflict.decide])
 * - Tombstones beat older upserts for favorites and watch progress; newer upserts clear tombstones
 * - Episode watch history never loses watched status or regresses progress
 * - Migration merge ([mergeForMigration]) is strictly union-only (no deletions/loss)
 */
object GoogleDriveMerge {

    fun merge(
        local: GoogleDriveSnapshot,
        remote: GoogleDriveSnapshot?,
        nowMs: Long = System.currentTimeMillis(),
    ): GoogleDriveMergeResult {
        if (remote == null) {
            val out = local.copy(updatedMs = nowMs).normalized().copy(updatedMs = nowMs)
            return GoogleDriveMergeResult(
                merged = out,
                localNeedsApply = false,
                remoteNeedsUpload = true,
                remoteAppliedCount = 0,
            )
        }

        var remoteWins = 0

        // 1. Profiles (LWW by updatedMs)
        val mergedProfiles = mergeProfiles(local.profiles, remote.profiles, allowDeletions = true) { remoteWins++ }

        // 2. Per-profile settings (LWW via SyncConflict)
        val mergedSettings = mergeDocuments(local.settings, remote.settings) { remoteWins++ }

        // 3. Favorites + tombstones
        val (mergedFavs, mergedFavTombs, favWins) = mergeFavorites(
            local.favorites, local.favoriteTombstones,
            remote.favorites, remote.favoriteTombstones,
            allowDeletions = true,
        )
        remoteWins += favWins

        // 4. Watch progress / resumes + tombstones
        val (mergedResumes, mergedResTombs, resWins) = mergeResumes(
            local.resumes, local.resumeTombstones,
            remote.resumes, remote.resumeTombstones,
            allowDeletions = true,
        )
        remoteWins += resWins

        // 5. Episode watch history (monotonic merge: watched stays watched)
        val (mergedHistories, histWins) = mergeHistories(local.histories, remote.histories)
        remoteWins += histWins

        // 6. Audio boosts (LWW via SyncConflict)
        val (mergedBoosts, boostWins) = mergeAudioBoosts(local.audioBoosts, remote.audioBoosts)
        remoteWins += boostWins

        // 7. Playlist (LWW via SyncConflict)
        val mergedPlaylist = pickDocument(local.playlist, remote.playlist, { it.updatedMs }, { it.changeId }) { remoteWins++ }

        // 8. Providers (LWW via SyncConflict)
        val mergedProviders = pickDocument(local.providers, remote.providers, { it.updatedMs }, { it.changeId }) { remoteWins++ }

        // 9. Torrent document (LWW via SyncConflict)
        val mergedTorrent = pickDocument(local.torrent, remote.torrent, { it.updatedMs }, { it.changeId }) { remoteWins++ }

        val mergedNormalized = GoogleDriveSnapshot(
            schemaVersion = GoogleDriveSnapshot.CURRENT_SCHEMA,
            updatedMs = 0L,
            profiles = mergedProfiles,
            settings = mergedSettings,
            favorites = mergedFavs,
            favoriteTombstones = mergedFavTombs,
            resumes = mergedResumes,
            resumeTombstones = mergedResTombs,
            histories = mergedHistories,
            audioBoosts = mergedBoosts,
            playlist = mergedPlaylist,
            providers = mergedProviders,
            torrent = mergedTorrent,
        ).normalized()

        val localNorm = local.normalized()
        val remoteNorm = remote.normalized()

        return GoogleDriveMergeResult(
            merged = mergedNormalized.copy(updatedMs = nowMs),
            localNeedsApply = mergedNormalized != localNorm,
            remoteNeedsUpload = mergedNormalized != remoteNorm,
            remoteAppliedCount = remoteWins,
        )
    }

    /**
     * One-time (idempotent) migration merge from Enigma2 receiver sync server -> Google Drive.
     * Unions all items across [local], [receiver], and optional existing [remoteDrive] with
     * NO deletions/loss; when the same item exists in multiple sources, the newest timestamp wins.
     */
    fun mergeForMigration(
        local: GoogleDriveSnapshot,
        receiver: GoogleDriveSnapshot,
        remoteDrive: GoogleDriveSnapshot?,
        nowMs: Long = System.currentTimeMillis(),
    ): GoogleDriveMergeResult {
        val localPlusReceiver = unionTwo(local, receiver, nowMs)
        val finalSnapshot = if (remoteDrive != null) {
            unionTwo(localPlusReceiver, remoteDrive, nowMs)
        } else {
            localPlusReceiver
        }
        val finalNorm = finalSnapshot.normalized()
        val localNorm = local.normalized()
        val remoteNorm = remoteDrive?.normalized()
        return GoogleDriveMergeResult(
            merged = finalNorm.copy(updatedMs = nowMs),
            localNeedsApply = finalNorm != localNorm,
            remoteNeedsUpload = remoteNorm == null || finalNorm != remoteNorm,
            remoteAppliedCount = receiver.itemCount(),
        )
    }

    private fun unionTwo(
        a: GoogleDriveSnapshot,
        b: GoogleDriveSnapshot,
        nowMs: Long,
    ): GoogleDriveSnapshot {
        val profiles = mergeProfiles(a.profiles, b.profiles, allowDeletions = false) {}
        val settings = mergeDocuments(a.settings, b.settings) {}
        val (favs, favTombs, _) = mergeFavorites(a.favorites, a.favoriteTombstones, b.favorites, b.favoriteTombstones, allowDeletions = false)
        val (resumes, resTombs, _) = mergeResumes(a.resumes, a.resumeTombstones, b.resumes, b.resumeTombstones, allowDeletions = false)
        val (histories, _) = mergeHistories(a.histories, b.histories)
        val (boosts, _) = mergeAudioBoosts(a.audioBoosts, b.audioBoosts)
        val playlist = pickDocument(a.playlist, b.playlist, { it.updatedMs }, { it.changeId }) {}
        val providers = pickDocument(a.providers, b.providers, { it.updatedMs }, { it.changeId }) {}
        val torrent = pickDocument(a.torrent, b.torrent, { it.updatedMs }, { it.changeId }) {}
        return GoogleDriveSnapshot(
            schemaVersion = GoogleDriveSnapshot.CURRENT_SCHEMA,
            updatedMs = nowMs,
            profiles = profiles,
            settings = settings,
            favorites = favs,
            favoriteTombstones = favTombs,
            resumes = resumes,
            resumeTombstones = resTombs,
            histories = histories,
            audioBoosts = boosts,
            playlist = playlist,
            providers = providers,
            torrent = torrent,
        ).normalized().copy(updatedMs = nowMs)
    }

    private fun mergeProfiles(
        local: List<SyncedProfile>,
        remote: List<SyncedProfile>,
        allowDeletions: Boolean,
        onRemoteWin: () -> Unit,
    ): List<SyncedProfile> {
        val localMap = local.associateBy { it.uuid }
        val remoteMap = remote.associateBy { it.uuid }
        val keys = (localMap.keys + remoteMap.keys).sorted()
        return keys.mapNotNull { uuid ->
            val l = localMap[uuid]
            val r = remoteMap[uuid]
            when {
                l == null -> r?.let {
                    if (!allowDeletions && it.deleted) null else { onRemoteWin(); it }
                }
                r == null -> l
                !allowDeletions && l.deleted && !r.deleted -> { onRemoteWin(); r }
                !allowDeletions && r.deleted && !l.deleted -> l
                r.updatedMs > l.updatedMs -> { onRemoteWin(); r }
                r.updatedMs == l.updatedMs && r != l && r.name > l.name -> { onRemoteWin(); r }
                else -> l
            }
        }
    }

    private fun mergeDocuments(
        local: Map<String, SyncedDocument>,
        remote: Map<String, SyncedDocument>,
        onRemoteWin: () -> Unit,
    ): Map<String, SyncedDocument> {
        val keys = (local.keys + remote.keys).sorted()
        val out = LinkedHashMap<String, SyncedDocument>(keys.size)
        for (k in keys) {
            val l = local[k]
            val r = remote[k]
            val winner = pickDocument(l, r, { it.updatedMs }, { it.changeId }, onRemoteWin)
            if (winner != null) out[k] = winner
        }
        return out
    }

    private fun <T> pickDocument(
        local: T?,
        remote: T?,
        updatedMs: (T) -> Long,
        changeId: (T) -> String,
        onRemoteWin: () -> Unit,
    ): T? = when {
        local == null && remote == null -> null
        local == null -> { onRemoteWin(); remote }
        remote == null -> local
        local == remote -> local
        SyncConflict.decide(updatedMs(local), changeId(local), updatedMs(remote), changeId(remote)) == SyncApply.ACCEPT -> {
            onRemoteWin()
            remote
        }
        else -> local
    }

    private fun mergeFavorites(
        localItems: List<SyncedFavorite>,
        localTombs: List<SyncedTombstone>,
        remoteItems: List<SyncedFavorite>,
        remoteTombs: List<SyncedTombstone>,
        allowDeletions: Boolean,
    ): Triple<List<SyncedFavorite>, List<SyncedTombstone>, Int> {
        val localMap = localItems.associateBy { "${it.profileId}|${DriveLibraryKeys.canonical(it.recordKey())}" }
        val remoteMap = remoteItems.associateBy { "${it.profileId}|${DriveLibraryKeys.canonical(it.recordKey())}" }
        val localT = localTombs.map { DriveLibraryKeys.normalize(it) }.associateBy { it.compositeKey() }
        val remoteT = remoteTombs.map { DriveLibraryKeys.normalize(it) }.associateBy { it.compositeKey() }
        val allKeys = (localMap.keys + remoteMap.keys + localT.keys + remoteT.keys).sorted()

        val outItems = ArrayList<SyncedFavorite>()
        val outTombs = ArrayList<SyncedTombstone>()
        var remoteWins = 0

        for (k in allKeys) {
            val l = localMap[k]
            val r = remoteMap[k]
            val lt = localT[k]
            val rt = remoteT[k]

            val bestItem = when {
                l == null -> r
                r == null -> l
                r.addedMs > l.addedMs -> r
                else -> l
            }
            val bestTomb = if (!allowDeletions) null else when {
                lt == null -> rt
                rt == null -> lt
                rt.deletedMs >= lt.deletedMs -> rt
                else -> lt
            }

            if (bestTomb != null && (bestItem == null || bestTomb.deletedMs >= bestItem.addedMs)) {
                outTombs += bestTomb
                if (l != null && rt != null && rt.deletedMs >= l.addedMs) remoteWins++
            } else if (bestItem != null) {
                outItems += bestItem
                if (bestItem === r && r != l) remoteWins++
            }
        }
        return Triple(outItems, outTombs, remoteWins)
    }

    private fun mergeResumes(
        localItems: List<SyncedResume>,
        localTombs: List<SyncedTombstone>,
        remoteItems: List<SyncedResume>,
        remoteTombs: List<SyncedTombstone>,
        allowDeletions: Boolean,
    ): Triple<List<SyncedResume>, List<SyncedTombstone>, Int> {
        val localMap = localItems.associateBy { "${it.profileId}|${DriveLibraryKeys.canonical(it.recordKey())}" }
        val remoteMap = remoteItems.associateBy { "${it.profileId}|${DriveLibraryKeys.canonical(it.recordKey())}" }
        val localT = localTombs.map { DriveLibraryKeys.normalize(it) }.associateBy { it.compositeKey() }
        val remoteT = remoteTombs.map { DriveLibraryKeys.normalize(it) }.associateBy { it.compositeKey() }
        val allKeys = (localMap.keys + remoteMap.keys + localT.keys + remoteT.keys).sorted()

        val outItems = ArrayList<SyncedResume>()
        val outTombs = ArrayList<SyncedTombstone>()
        var remoteWins = 0

        for (k in allKeys) {
            val l = localMap[k]
            val r = remoteMap[k]
            val lt = localT[k]
            val rt = remoteT[k]

            val bestItem = when {
                l == null -> r
                r == null -> l
                r.updatedMs > l.updatedMs -> r
                else -> l
            }
            val bestTomb = if (!allowDeletions) null else when {
                lt == null -> rt
                rt == null -> lt
                rt.deletedMs >= lt.deletedMs -> rt
                else -> lt
            }

            if (bestTomb != null && (bestItem == null || bestTomb.deletedMs >= bestItem.updatedMs)) {
                outTombs += bestTomb
                if (l != null && rt != null && rt.deletedMs >= l.updatedMs) remoteWins++
            } else if (bestItem != null) {
                outItems += bestItem
                if (bestItem === r && r != l) remoteWins++
            }
        }
        return Triple(outItems, outTombs, remoteWins)
    }

    private fun mergeHistories(
        local: List<SyncedHistory>,
        remote: List<SyncedHistory>,
    ): Pair<List<SyncedHistory>, Int> {
        val localMap = local.associateBy { it.compositeKey() }
        val remoteMap = remote.associateBy { it.compositeKey() }
        val keys = (localMap.keys + remoteMap.keys).sorted()
        val out = ArrayList<SyncedHistory>(keys.size)
        var remoteWins = 0
        for (k in keys) {
            val l = localMap[k]
            val r = remoteMap[k]
            val merged = when {
                l == null -> { remoteWins++; r!! }
                r == null -> l
                else -> {
                    val newest = if (r.updatedMs > l.updatedMs) r else l
                    val m = SyncedHistory(
                        profileId = l.profileId,
                        source = l.source,
                        kind = l.kind,
                        id = l.id,
                        seriesId = newest.seriesId ?: l.seriesId ?: r.seriesId,
                        positionMs = maxOf(l.positionMs, r.positionMs),
                        durationMs = maxOf(l.durationMs, r.durationMs),
                        watched = l.watched || r.watched,
                        updatedMs = maxOf(l.updatedMs, r.updatedMs),
                    )
                    if (m != l) remoteWins++
                    m
                }
            }
            out += merged
        }
        return out to remoteWins
    }

    private fun mergeAudioBoosts(
        local: List<SyncedAudioBoost>,
        remote: List<SyncedAudioBoost>,
    ): Pair<List<SyncedAudioBoost>, Int> {
        val localMap = local.associateBy { it.compositeKey() }
        val remoteMap = remote.associateBy { it.compositeKey() }
        val keys = (localMap.keys + remoteMap.keys).sorted()
        val out = ArrayList<SyncedAudioBoost>(keys.size)
        var remoteWins = 0
        for (k in keys) {
            val winner = pickDocument(localMap[k], remoteMap[k], { it.updatedMs }, { it.changeId }) { remoteWins++ }
            if (winner != null) out += winner
        }
        return out to remoteWins
    }
}
