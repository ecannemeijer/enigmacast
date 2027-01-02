package com.enigmacast.data.gdrive

import kotlinx.coroutines.flow.update

import android.content.Context
import androidx.room.withTransaction
import com.enigmacast.data.db.AudioBoostDao
import com.enigmacast.data.db.AudioBoostRow
import com.enigmacast.data.db.EpisodeHistoryRow
import com.enigmacast.data.db.IptvLibraryDao
import com.enigmacast.data.db.IptvLibraryRow
import com.enigmacast.data.db.IptvResumeRow
import com.enigmacast.data.db.UserDatabase
import com.enigmacast.data.enigmasync.ProfileSnapshotBuilder
import com.enigmacast.data.enigmasync.ProfileSyncMeta
import com.enigmacast.data.enigmasync.TorrentSyncMeta
import com.enigmacast.data.enigmasync.TorrentSyncStore
import com.enigmacast.data.profile.ProfileStore
import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.data.tmdb.HomeBouquetStore
import com.enigmacast.data.xtream.IptvHiddenCategories
import com.enigmacast.data.xtream.IptvPlaylistLogin
import com.enigmacast.data.xtream.IptvPlaylistStore
import com.enigmacast.data.xtream.IptvPlaylistSync
import com.enigmacast.data.xtream.IptvProvider
import com.enigmacast.data.xtream.LibraryTombstones
import com.enigmacast.data.xtream.WatchNextPublisher
import com.enigmacast.domain.gdrive.DriveBlobTransport
import com.enigmacast.domain.gdrive.DriveDisconnectOutcome
import com.enigmacast.domain.gdrive.DriveLibraryKeys
import com.enigmacast.domain.gdrive.GoogleDriveMerge
import com.enigmacast.domain.gdrive.GoogleDriveReturnSync
import com.enigmacast.domain.gdrive.ReceiverReturnSource
import com.enigmacast.domain.gdrive.DriveSyncOutcome
import com.enigmacast.domain.gdrive.GoogleDriveCrypto
import com.enigmacast.domain.gdrive.GoogleDriveSnapshot
import com.enigmacast.domain.gdrive.GoogleDriveSyncCoordinator
import com.enigmacast.domain.gdrive.MigrationBackupSink
import com.enigmacast.domain.gdrive.MigrationStateStore
import com.enigmacast.domain.gdrive.ReceiverDumpProvider
import com.enigmacast.domain.gdrive.SyncedAudioBoost
import com.enigmacast.domain.gdrive.SyncedDocument
import com.enigmacast.domain.gdrive.SyncedFavorite
import com.enigmacast.domain.gdrive.SyncedHistory
import com.enigmacast.domain.gdrive.SyncedPlaylist
import com.enigmacast.domain.gdrive.SyncedProfile
import com.enigmacast.domain.gdrive.SyncedProvider
import com.enigmacast.domain.gdrive.SyncedProviders
import com.enigmacast.domain.gdrive.SyncedResume
import com.enigmacast.domain.gdrive.SyncedTombstone
import com.enigmacast.domain.model.IptvPlaylistKind
import com.enigmacast.domain.model.IptvSourceMode
import com.enigmacast.domain.model.StartupLive
import com.enigmacast.domain.profile.HomeBouquetCloud
import com.enigmacast.domain.profile.ProfileCloud
import com.enigmacast.domain.sync.LibrarySync
import com.enigmacast.domain.sync.SyncApply
import com.enigmacast.domain.sync.SyncConflict
import com.enigmacast.domain.sync.TorrentSync
import com.enigmacast.sync.SyncScheduler
import com.enigmacast.util.EnigmaLog
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class GoogleDriveUiState(
    val configured: Boolean = false,
    val connected: Boolean = false,
    val syncing: Boolean = false,
    val lastSyncMs: Long = 0L,
    val lastError: String? = null,
    val wrongKey: Boolean = false,
    val migrationDone: Boolean = false,
    val migrationItemCount: Int = 0,
    val migrationPendingOffline: Boolean = false,
    val hasSyncKey: Boolean = false,
    val needsRelink: Boolean = false,
    val receiverConfigured: Boolean = false,
    val returnResult: String? = null,
    val returnedItems: Int = 0,
    val phase: String? = null,
    val source: com.enigmacast.domain.gdrive.SyncSource = com.enigmacast.domain.gdrive.SyncSource.RECEIVER,
    val switching: Boolean = false,
)

/**
 * Coordinates Google Drive synchronization and one-time Enigma2 receiver migration.
 * Works completely independently of the Enigma2 receiver (including when the receiver is powered off).
 * Only the selected sync source (receiver or Google Drive) is active.
 */
@Singleton
class GoogleDriveSyncEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val config: GoogleDriveConfig,
    private val auth: GoogleDriveAuthStore,
    private val receiverDump: EnigmaReceiverSyncDumpSource,
    private val profiles: ProfileStore,
    private val settings: SettingsRepository,
    private val snapshots: ProfileSnapshotBuilder,
    private val profileMeta: ProfileSyncMeta,
    private val bouquets: HomeBouquetStore,
    private val hidden: IptvHiddenCategories,
    private val library: IptvLibraryDao,
    private val tombstones: LibraryTombstones,
    private val audioBoostDao: AudioBoostDao,
    private val playlist: IptvPlaylistStore,
    private val iptv: IptvPlaylistSync,
    private val watchNext: WatchNextPublisher,
    private val torrentSync: TorrentSyncStore,
    private val torrentMeta: TorrentSyncMeta,
    private val database: UserDatabase,
    private val syncTrigger: com.enigmacast.data.enigmasync.SyncTrigger,
) {
    private val oauth by lazy { GoogleOAuthDeviceClient(config.endpoints) }
    private val driveApi by lazy { GoogleDriveApiClient(config.endpoints) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    @Volatile private var currentPhase: String? = null

    private val _state = MutableStateFlow(readUiState(syncing = false))
    val state: StateFlow<GoogleDriveUiState> = _state.asStateFlow()

    val isConfigured: Boolean get() = config.isConfigured
    val isConnected: Boolean get() = auth.isConnected
    val needsRelink: Boolean get() = auth.needsRelink

    fun oauthClient(): GoogleOAuthDeviceClient = oauth

    fun currentSyncKey(): String = auth.ensureSyncKey()

    fun saveSyncKey(key: String) {
        auth.saveSyncKey(key)
        auth.saveSyncResult(auth.lastSyncMs(), error = null, wrongKey = false)
        publishState(syncing = false)
    }

    /** Called when OAuth device flow succeeds. Ensures a sync key exists and triggers first sync/migration. */
    fun onAuthorized(tokens: OAuthTokens) {
        auth.syncSource()
        auth.saveAuthorization(tokens)
        auth.saveReturnResult(null)
        auth.ensureSyncKey()
        if (auth.syncSource() != com.enigmacast.domain.gdrive.SyncSource.GOOGLE_DRIVE) {
            auth.transitionSource(com.enigmacast.domain.gdrive.SyncSourceEvent.DRIVE_ACTIVATED)
        }
        EnigmaLog.gdrive("sync source: Google Drive")
        publishState(syncing = mutex.isLocked)
        syncInBackground("koppeling")
    }

    /** Uses the saved Google account; switching accounts is only needed after fully signing out. */
    fun activateDrive(): Boolean {
        if (!config.isConfigured || !auth.isConnected) return false
        if (switching || signOutRunning) return false
        if (auth.syncSource() == com.enigmacast.domain.gdrive.SyncSource.GOOGLE_DRIVE) return true
        if (!mutex.tryLock()) return false
        try {
            auth.saveReturnResult(null)
            auth.saveSyncResult(auth.lastSyncMs(), error = null, wrongKey = auth.wrongKeyError())
            auth.transitionSource(com.enigmacast.domain.gdrive.SyncSourceEvent.DRIVE_ACTIVATED)
            EnigmaLog.gdrive("sync source: Google Drive")
        } finally {
            mutex.unlock()
        }
        publishStateSafely(syncing = false)
        syncInBackground("overschakelen")
        return true
    }

    @Volatile private var switching = false
    @Volatile private var signOutRunning = false

    /** Returns data to the receiver first. The Google account is kept unless [signOut] is requested. */
    suspend fun disconnect(force: Boolean = false, signOut: Boolean = false): DriveDisconnectOutcome = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (syncRunner.workerRunning()) {
                return@withLock DriveDisconnectOutcome.Failed(context.getString(com.enigmacast.R.string.gdrive_sync_previous_stopping))
            }
            if (signOut && auth.syncSource() == com.enigmacast.domain.gdrive.SyncSource.RECEIVER) {
                publishStateSafely(syncing = true)
                return@withLock try {
                    revokeAndClear()
                    DriveDisconnectOutcome.Disconnected()
                } catch (e: Exception) {
                    DriveDisconnectOutcome.Failed(e.message ?: "Disconnect failed")
                } finally {
                    publishStateSafely(syncing = false)
                }
            }
            if (!signOut && auth.syncSource() == com.enigmacast.domain.gdrive.SyncSource.RECEIVER) {
                return@withLock DriveDisconnectOutcome.Disconnected()
            }
            switching = true
            publishStateSafely(syncing = true)
            try {
              currentPhase = "switching back to receiver"
              _state.update { it.copy(phase = currentPhase) }
              EnigmaLog.gdrive("start switching back to receiver")
              val outcome = kotlinx.coroutines.withTimeout(5 * 60_000L) {
                if (receiverDump.isConfigured()) {
                    val target = receiverDump as ReceiverReturnSource
                    GoogleDriveReturnSync.run(
                        receiver = target,
                        finalDriveSync = {
                            if (config.isConfigured && auth.isConnected) {
                                syncLocked(reason = "ontkoppelen", returningToReceiver = true).also {
                                    currentPhase = "switching back to receiver"
                                    _state.update { state -> state.copy(phase = currentPhase) }
                                }
                            } else {
                                // Older permission: the user must confirm disconnecting without a final Drive sync.
                                DriveSyncOutcome.Failed("Google Drive must be connected again")
                            }
                        },
                        readLocal = { buildLocalSnapshot() },
                        saveBackup = { snapshot ->
                            val backup = android.util.AtomicFile(File(context.filesDir, PRE_RETURN_BACKUP_FILE))
                            val out = backup.startWrite()
                            try {
                                out.write(GoogleDriveSnapshot.encode(snapshot).toByteArray(Charsets.UTF_8))
                                backup.finishWrite(out)
                            } catch (e: Exception) {
                                backup.failWrite(out)
                                throw e
                            }
                        },
                        applyLocal = { applyMergedSnapshot(it) },
                        disconnect = { disconnectLocked(signOut) },
                        force = force,
                    )
                } else {
                    disconnectLocked(signOut)
                    DriveDisconnectOutcome.Disconnected()
                }
              }
                auth.saveReturnResult(outcome)
                if (outcome is DriveDisconnectOutcome.Disconnected && receiverDump.isConfigured()) {
                    syncTrigger.nudge()
                }
                outcome
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                val message = context.getString(com.enigmacast.R.string.gdrive_sync_timeout, "switching back to receiver")
                EnigmaLog.gdrive("timeout while switching back to receiver")
                auth.saveSyncResult(System.currentTimeMillis(), error = message, wrongKey = false)
                DriveDisconnectOutcome.Failed(message)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = e.message ?: "Disconnect failed"
                runCatching { auth.saveSyncResult(System.currentTimeMillis(), error = message, wrongKey = false) }
                DriveDisconnectOutcome.Failed(message)
            } finally {
                switching = false
                currentPhase = null
                publishStateSafely(syncing = false)
            }
        }
    }

    private fun disconnectLocked(signOut: Boolean) {
        auth.transitionSource(
            if (signOut) com.enigmacast.domain.gdrive.SyncSourceEvent.SIGNED_OUT
            else com.enigmacast.domain.gdrive.SyncSourceEvent.RETURNED_TO_RECEIVER,
        )
        EnigmaLog.gdrive("sync source: receiver")
        if (signOut) revokeAndClear()
    }

    private fun revokeAndClear() {
        auth.syncSource()
        val tokenToRevoke = auth.refreshToken() ?: auth.accessToken()
        if (!tokenToRevoke.isNullOrBlank()) {
            runCatching { oauth.revokeToken(tokenToRevoke) }
        }
        auth.clearConnection()
        EnigmaLog.service("gdrive: ontkoppeld")
    }

    private val backgroundLock = Any()
    private var backgroundQueued = false

    private fun driveActive(): Boolean =
        auth.syncSource() == com.enigmacast.domain.gdrive.SyncSource.GOOGLE_DRIVE

    fun syncInBackground(reason: String = "achtergrond") {
        if (!config.isConfigured || !auth.isConnected || !driveActive()) return
        synchronized(backgroundLock) {
            if (backgroundQueued) return
            backgroundQueued = true
        }
        scope.launch {
            var started = false
            try {
                mutex.withLock {
                    synchronized(backgroundLock) { backgroundQueued = false }
                    started = true
                    if (config.isConfigured && auth.isConnected && driveActive()) syncLocked(reason = reason)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                EnigmaLog.gdrive("background sync failed: " + e.javaClass.simpleName)
            } finally {
                if (!started) synchronized(backgroundLock) { backgroundQueued = false }
            }
        }
    }

    suspend fun sync(foreground: Boolean = false, reason: String = "achtergrond"): DriveSyncOutcome =
        withContext(Dispatchers.IO) {
            if (!config.isConfigured || !auth.isConnected) {
                return@withContext DriveSyncOutcome.Failed("Google Drive is not connected")
            }
            val owner = Any()
            try {
                val locked = kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                    mutex.lock(owner)
                    true
                } ?: false
                if (!locked) {
                    val message = context.getString(com.enigmacast.R.string.gdrive_sync_timeout, "waiting for another sync")
                    EnigmaLog.gdrive("timeout waiting for another sync")
                    return@withContext DriveSyncOutcome.Failed(message)
                }
                if (!driveActive()) {
                    DriveSyncOutcome.Failed(context.getString(com.enigmacast.R.string.sync_source_drive_inactive))
                } else {
                    syncLocked(reason = reason)
                }
            } finally {
                if (mutex.holdsLock(owner)) mutex.unlock(owner)
            }
        }

    private val syncRunner = DriveSyncRunner(
        log = { EnigmaLog.gdrive(it) },
        timeoutMessage = { phase -> context.getString(com.enigmacast.R.string.gdrive_sync_timeout, phase) },
        busyMessage = { context.getString(com.enigmacast.R.string.gdrive_sync_previous_stopping) },
        onPhase = { phase ->
            currentPhase = phase
            _state.update { if (it.syncing) it.copy(phase = phase) else it }
        },
    )

    private suspend fun syncLocked(reason: String, returningToReceiver: Boolean = false): DriveSyncOutcome {
        EnigmaLog.gdrive("start ($reason)")
        return syncRunner.run(
            setSyncing = { publishStateSafely(it) },
            record = { outcome -> recordOutcome(reason, outcome) },
            keepSyncing = returningToReceiver,
        ) {
                // Wait until the previous receiver synchronization has stopped before Drive touches data.
                if (auth.receiverSyncRunning()) {
                    val stopped = kotlinx.coroutines.withTimeoutOrNull(60_000L) {
                        while (auth.receiverSyncRunning()) kotlinx.coroutines.delay(100L)
                        true
                    } ?: false
                    if (!stopped) return@run DriveSyncOutcome.Failed(
                        context.getString(com.enigmacast.R.string.gdrive_sync_timeout, "receiver"),
                    )
                }
                DriveSyncControl.checkpoint()
                val syncKey = auth.ensureSyncKey()
                val transport = GoogleDriveFolderTransport(
                    driveApi,
                    DriveTokenRunner { block -> withValidToken { token -> block(token) } },
                )

                val receiver = object : ReceiverDumpProvider {
                    // When switching back, Drive is synchronized first even if the receiver is offline.
                    override fun isConfigured(): Boolean = !returningToReceiver && receiverDump.isConfigured()
                    override suspend fun pullFullSnapshot(): GoogleDriveSnapshot = receiverDump.pullFullSnapshot()
                }

                val migrationState = object : MigrationStateStore {
                    override fun isMigrationDone(): Boolean = auth.isMigrationDone()
                    override fun markMigrationDone(itemCount: Int, atMs: Long) {
                        DriveSyncControl.checkpoint()
                        auth.markMigrationDone(itemCount, atMs)
                    }
                    override fun markMigrationPendingOffline() = auth.markMigrationPendingOffline()
                }

                val backupSink = object : MigrationBackupSink {
                    override fun savePreMigrationBackup(snapshot: GoogleDriveSnapshot) {
                        val backupFile = File(context.filesDir, PRE_MIGRATION_BACKUP_FILE)
                        backupFile.writeText(GoogleDriveSnapshot.encode(snapshot), Charsets.UTF_8)
                        EnigmaLog.service("gdrive: pre-migratie back-up opgeslagen (${snapshot.itemCount()} items)")
                    }
                }

                GoogleDriveSyncCoordinator.runSync(
                        syncKey = syncKey,
                        transport = transport,
                        receiver = receiver,
                        migrationState = migrationState,
                        backupSink = backupSink,
                        readLocal = { buildLocalSnapshot() },
                        applyMergedToLocal = { applyMergedSnapshot(it) },
                        phase = { DriveSyncControl.phaseNow(it) },
                    )
        }
    }

    private fun recordOutcome(reason: String, outcome: DriveSyncOutcome) {
                val now = System.currentTimeMillis()
                when (outcome) {
                    is DriveSyncOutcome.Success -> {
                        auth.saveSyncResult(now, error = null, wrongKey = false)
                        val note = if (outcome.migratedFromReceiver) {
                            "gemigreerd=${outcome.migratedItemCount} items"
                        } else {
                            "toegepast=${outcome.appliedRemoteItems}, geupload=${outcome.uploaded}"
                        }
                        EnigmaLog.service("gdrive: sync klaar ($reason) $note")
                    }
                    DriveSyncOutcome.MigrationPendingReceiverOffline -> {
                        EnigmaLog.service("gdrive: ontvanger niet bereikbaar voor migratie ($reason); volgt later")
                    }
                    DriveSyncOutcome.WrongSyncKey -> {
                        auth.saveSyncResult(now, error = "wrong_key", wrongKey = true)
                        EnigmaLog.service("gdrive: onjuiste synchronisatiesleutel")
                    }
                    is DriveSyncOutcome.Failed -> {
                        auth.saveSyncResult(now, error = outcome.message, wrongKey = false)
                        EnigmaLog.service("gdrive: sync mislukt ($reason): ${outcome.message}")
                    }
                }
    }

    private fun publishStateSafely(syncing: Boolean) {
        try {
            publishState(syncing)
        } catch (e: Throwable) {
            EnigmaLog.gdrive("could not publish state: " + e.javaClass.simpleName)
            _state.value = _state.value.copy(
                syncing = syncing,
                lastError = "Could not read Google Drive sync status: " + e.javaClass.simpleName,
            )
        }
    }

    /** Ensures a valid access token (refreshing proactively if within 60 s of expiry or on 401). */
    private fun <T> withValidToken(block: (String) -> T): T {
        val token = ensureFreshAccessToken(forceRefresh = false)
        return try {
            block(token)
        } catch (_: DriveUnauthorizedException) {
            val refreshed = ensureFreshAccessToken(forceRefresh = true)
            block(refreshed)
        }
    }

    private fun ensureFreshAccessToken(forceRefresh: Boolean): String {
        if (!auth.isConnected) throw IOException("Google Drive must be connected again")
        val now = System.currentTimeMillis()
        val current = auth.accessToken()
        val expiresAt = auth.expiresAtMs()
        if (!forceRefresh && !current.isNullOrBlank() && expiresAt - now > TOKEN_REFRESH_MARGIN_MS) {
            return current
        }
        val refresh = auth.refreshToken()
            ?: current?.takeIf { !forceRefresh }
            ?: throw IOException("No Google Drive refresh token available")
        val tokens = oauth.refreshAccessToken(refresh)
        auth.saveTokens(tokens, now)
        if (!auth.isConnected) {
            publishState(syncing = false)
            throw IOException("Google Drive must be connected again")
        }
        return tokens.accessToken
    }

    private suspend fun buildLocalSnapshot(): GoogleDriveSnapshot {
        val now = System.currentTimeMillis()
        val profileState = profiles.state.value
        val currentSettings = settings.current()
        val deletedUuids = profiles.deletedUuids()

        val syncedProfiles = profileState.profiles
            .filter { it.uuid.isNotBlank() }
            .map { p ->
                val rev = profileMeta.revision(p.uuid)
                SyncedProfile(
                    uuid = p.uuid,
                    name = p.name,
                    avatar = p.avatar,
                    language = p.language,
                    updatedMs = rev?.updatedMs ?: now,
                    deleted = false,
                )
            } + deletedUuids.map { uuid ->
            SyncedProfile(uuid = uuid, name = "", updatedMs = now, deleted = true)
        }

        val settingsMap = LinkedHashMap<String, SyncedDocument>()
        profileState.profiles.forEach { p ->
            if (p.uuid.isBlank()) return@forEach
            val snap = snapshots.forUuid(p.uuid, currentSettings, profileState) ?: return@forEach
            val rev = profileMeta.revision(p.uuid)
            settingsMap[p.uuid] = SyncedDocument(
                payload = ProfileCloud.encode(snap),
                updatedMs = rev?.updatedMs ?: 0L,
                changeId = rev?.changeId.orEmpty(),
            )
        }

        val favorites = library.favorites().first().map { row ->
            SyncedFavorite(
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

        val resumes = library.resumes().first().map { row ->
            SyncedResume(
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

        val allTombs = tombstones.all()
        val favTombs = allTombs.filter { it.entity == LibrarySync.FAVORITE }
            .map { SyncedTombstone(it.profileId, it.recordKey, it.deletedMs) }
        val resTombs = allTombs.filter { it.entity == LibrarySync.PROGRESS }
            .map { SyncedTombstone(it.profileId, it.recordKey, it.deletedMs) }

        val histories = library.histories().first().map { row ->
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
        }

        val boosts = audioBoostDao.all().first().map { row ->
            SyncedAudioBoost(
                profileId = row.profileId,
                channelKey = row.channelKey,
                level = row.level,
                updatedMs = row.updatedMs,
                changeId = row.changeId,
            )
        }

        val login = playlist.login.value
        val plRev = playlist.revision()
        val syncedPlaylist = if (login.configured(currentSettings.iptvPlaylistKind)) {
            SyncedPlaylist(
                kind = currentSettings.iptvPlaylistKind.name,
                m3uUrl = login.m3uUrl,
                server = login.server,
                username = login.username,
                password = login.password,
                updatedMs = plRev?.updatedMs ?: 0L,
                changeId = plRev?.changeId.orEmpty(),
            )
        } else {
            null
        }

        val providerList = playlist.providers.value
        val syncedProviders = if (providerList.isNotEmpty()) {
            SyncedProviders(
                providers = providerList.map { p ->
                    SyncedProvider(
                        id = p.id,
                        name = p.name,
                        kind = p.kind.name,
                        m3uUrl = p.m3uUrl,
                        server = p.server,
                        username = p.username,
                        password = p.password,
                        enabled = p.enabled,
                        sortOrder = p.sortOrder,
                        userAgent = p.userAgent,
                        httpHeaders = p.httpHeaders,
                    )
                },
                updatedMs = plRev?.updatedMs ?: 0L,
                changeId = plRev?.changeId.orEmpty(),
            )
        } else {
            null
        }

        val torrentDoc = torrentSync.currentDocument()
        val tRev = torrentMeta.revision()
        val syncedTorrent = if (!TorrentSync.untouched(torrentDoc) || tRev != null) {
            SyncedDocument(
                payload = TorrentSync.encode(torrentDoc),
                updatedMs = tRev?.updatedMs ?: 0L,
                changeId = tRev?.changeId.orEmpty(),
            )
        } else {
            null
        }

        return GoogleDriveSnapshot(
            schemaVersion = GoogleDriveSnapshot.CURRENT_SCHEMA,
            updatedMs = now,
            profiles = syncedProfiles,
            settings = settingsMap,
            favorites = favorites,
            favoriteTombstones = favTombs,
            resumes = resumes,
            resumeTombstones = resTombs,
            histories = histories,
            audioBoosts = boosts,
            playlist = syncedPlaylist,
            providers = syncedProviders,
            torrent = syncedTorrent,
        ).normalized().copy(updatedMs = now)
    }

    private suspend fun applyMergedSnapshot(merged: GoogleDriveSnapshot) {
        DriveSyncControl.checkpointNow()
        // 1. Profiles
        merged.profiles.filter { !it.deleted && it.uuid.isNotBlank() }.forEach { p ->
            profiles.importRemote(p.uuid, p.name, p.avatar)
        }

        // 2. Room entities (favorites, resumes, histories, audio boosts) in one transaction
        database.withTransaction {
            val favByKey = merged.favorites.associateBy { "${it.profileId}|${DriveLibraryKeys.canonical(it.recordKey())}" }
            val existingFavs = library.favorites().first()
            for (row in existingFavs) {
                DriveSyncControl.checkpoint()
                val k = "${row.profileId}|${LibrarySync.recordKey(row.source, row.kind, row.id)}"
                if (k !in favByKey) {
                    library.deleteFavorite(row.profileId, row.source, row.kind, row.id)
                }
            }
            for (fav in merged.favorites) {
                DriveSyncControl.checkpoint()
                library.putFavorite(
                    IptvLibraryRow(
                        source = fav.source,
                        kind = fav.kind,
                        id = fav.id,
                        title = fav.title,
                        poster = fav.poster,
                        backdrop = fav.backdrop,
                        year = fav.year,
                        categoryId = fav.categoryId,
                        extension = fav.extension,
                        url = fav.url,
                        addedMs = fav.addedMs,
                        profileId = fav.profileId,
                    ),
                )
                tombstones.clear(fav.profileId, LibrarySync.FAVORITE, DriveLibraryKeys.canonical(fav.recordKey()))
            }
            for (t in merged.favoriteTombstones) {
                DriveSyncControl.checkpoint()
                tombstones.put(t.profileId, LibrarySync.FAVORITE, DriveLibraryKeys.canonical(t.recordKey), t.deletedMs)
            }

            val resByKey = merged.resumes.associateBy { "${it.profileId}|${DriveLibraryKeys.canonical(it.recordKey())}" }
            val existingRes = library.resumes().first()
            for (row in existingRes) {
                DriveSyncControl.checkpoint()
                val k = "${row.profileId}|${LibrarySync.recordKey(row.source, row.kind, row.id)}"
                if (k !in resByKey) {
                    library.deleteResume(row.profileId, row.source, row.kind, row.id)
                    watchNext.remove(row.source, row.kind, row.id)
                }
            }
            for (r in merged.resumes) {
                DriveSyncControl.checkpoint()
                library.putResume(
                    IptvResumeRow(
                        source = r.source,
                        kind = r.kind,
                        id = r.id,
                        positionMs = r.positionMs,
                        durationMs = r.durationMs,
                        updatedMs = r.updatedMs,
                        title = r.title,
                        poster = r.poster,
                        extension = r.extension,
                        url = r.url,
                        categoryId = r.categoryId,
                        seriesId = r.seriesId,
                        seriesTitle = r.seriesTitle,
                        season = r.season,
                        episode = r.episode,
                        profileId = r.profileId,
                    ),
                )
                tombstones.clear(r.profileId, LibrarySync.PROGRESS, DriveLibraryKeys.canonical(r.recordKey()))
            }
            for (t in merged.resumeTombstones) {
                DriveSyncControl.checkpoint()
                tombstones.put(t.profileId, LibrarySync.PROGRESS, DriveLibraryKeys.canonical(t.recordKey), t.deletedMs)
            }

            for (h in merged.histories) {
                DriveSyncControl.checkpoint()
                library.putHistory(
                    EpisodeHistoryRow(
                        source = h.source,
                        kind = h.kind,
                        id = h.id,
                        seriesId = h.seriesId,
                        positionMs = h.positionMs,
                        durationMs = h.durationMs,
                        watched = h.watched,
                        updatedMs = h.updatedMs,
                        profileId = h.profileId,
                    ),
                )
            }

            for (b in merged.audioBoosts) {
                DriveSyncControl.checkpoint()
                audioBoostDao.put(
                    AudioBoostRow(
                        profileId = b.profileId,
                        channelKey = b.channelKey,
                        level = b.level,
                        updatedMs = b.updatedMs,
                        changeId = b.changeId,
                    ),
                )
            }
        }

        // 3. Per-profile settings
        val state = profiles.state.value
        for ((uuid, doc) in merged.settings) {
            val rev = profileMeta.revision(uuid)
            if (SyncConflict.decide(rev?.updatedMs, rev?.changeId, doc.updatedMs, doc.changeId) != SyncApply.ACCEPT) continue
            val decoded = runCatching { ProfileCloud.decode(doc.payload) }.getOrNull() ?: continue
            val profile = state.profiles.firstOrNull { it.uuid == uuid } ?: continue
            val keepStartup = if (profile.id == state.activeId) settings.current().startupLive
            else state.scopes[profile.id]?.startupLive ?: StartupLive.OFF
            val keepSubtitles = if (profile.id == state.activeId) settings.current().liveSubtitles
            else state.scopes[profile.id]?.liveSubtitles ?: com.enigmacast.domain.player.LiveSubtitles()
            val keepSeries = if (profile.id == state.activeId) settings.current().seriesSubtitles
            else state.scopes[profile.id]?.seriesSubtitles ?: emptyMap()
            val snapshot = ProfileCloud.keepSeriesSubtitlesWhenMissing(
                ProfileCloud.keepLiveSubtitlesWhenMissing(
                    ProfileCloud.keepStartupWhenMissing(decoded, doc.payload, keepStartup),
                    doc.payload,
                    keepSubtitles,
                ),
                doc.payload,
                keepSeries,
            )
            profileMeta.applying = true
            profileMeta.quietFingerprint = ProfileCloud.encode(snapshot)
            try {
                if (profile.id == state.activeId) settings.update { snapshot.scope.applyTo(it) }
                profiles.rememberScope(profile.id, snapshot.scope, snapshot.language)
                bouquets.import(profile.id, HomeBouquetCloud(snapshot.homeBouquets, snapshot.homeAll))
                hidden.import(profile.id, snapshot.hiddenCategories)
                profileMeta.accept(uuid, doc.updatedMs, doc.changeId)
            } finally {
                profileMeta.applying = false
            }
        }

        // 4. Playlist & multi-providers
        val plRev = playlist.revision()
        merged.providers?.let { remoteProviders ->
            if (remoteProviders.providers.isNotEmpty() &&
                SyncConflict.decide(plRev?.updatedMs, plRev?.changeId, remoteProviders.updatedMs, remoteProviders.changeId) == SyncApply.ACCEPT
            ) {
                val mapped = remoteProviders.providers.map { p ->
                    IptvProvider(
                        id = p.id,
                        name = p.name,
                        kind = runCatching { IptvPlaylistKind.valueOf(p.kind) }.getOrDefault(IptvPlaylistKind.M3U),
                        m3uUrl = p.m3uUrl,
                        server = p.server,
                        username = p.username,
                        password = p.password,
                        enabled = p.enabled,
                        sortOrder = p.sortOrder,
                        userAgent = p.userAgent,
                        httpHeaders = p.httpHeaders,
                    )
                }
                playlist.applyingRemote = true
                try {
                    playlist.replaceProviders(mapped)
                    settings.update { it.copy(iptvSource = IptvSourceMode.PLAYLIST) }
                    playlist.acceptRevision(remoteProviders.updatedMs, remoteProviders.changeId)
                } finally {
                    playlist.applyingRemote = false
                }
                iptv.arm()
                if (settings.current().setupCompleted) SyncScheduler.runIptvTail(context)
            }
        } ?: merged.playlist?.let { remotePlaylist ->
            if (SyncConflict.decide(plRev?.updatedMs, plRev?.changeId, remotePlaylist.updatedMs, remotePlaylist.changeId) == SyncApply.ACCEPT) {
                val kind = runCatching { IptvPlaylistKind.valueOf(remotePlaylist.kind) }.getOrDefault(IptvPlaylistKind.M3U)
                val incoming = IptvPlaylistLogin(remotePlaylist.m3uUrl, remotePlaylist.server, remotePlaylist.username, remotePlaylist.password)
                if (incoming.configured(kind)) {
                    playlist.applyingRemote = true
                    try {
                        playlist.save(incoming)
                        settings.update { it.copy(iptvSource = IptvSourceMode.PLAYLIST, iptvPlaylistKind = kind) }
                        playlist.acceptRevision(remotePlaylist.updatedMs, remotePlaylist.changeId)
                    } finally {
                        playlist.applyingRemote = false
                    }
                    iptv.arm()
                    if (settings.current().setupCompleted) SyncScheduler.runIptvTail(context)
                }
            }
        }

        // 5. Torrent sync document
        merged.torrent?.let { doc ->
            torrentSync.applyRemote(doc.payload, doc.updatedMs, doc.changeId)
        }
    }

    private fun readUiState(syncing: Boolean): GoogleDriveUiState = GoogleDriveUiState(
        configured = config.isConfigured,
        connected = auth.isConnected,
        syncing = syncing,
        lastSyncMs = auth.lastSyncMs(),
        lastError = auth.lastSyncError(),
        wrongKey = auth.wrongKeyError(),
        migrationDone = auth.isMigrationDone(),
        migrationItemCount = auth.migrationItemCount(),
        migrationPendingOffline = auth.isMigrationPendingOffline(),
        hasSyncKey = !auth.syncKey().isNullOrBlank(),
        needsRelink = auth.needsRelink,
        receiverConfigured = receiverDump.isConfigured(),
        returnResult = auth.returnResult(),
        returnedItems = auth.returnedItems(),
        phase = if (syncing) currentPhase else null,
        source = auth.syncSource(),
        switching = switching,
    )

    private fun publishState(syncing: Boolean) {
        _state.value = readUiState(syncing)
    }

    private companion object {
        const val TOKEN_REFRESH_MARGIN_MS = 60_000L
        const val PRE_MIGRATION_BACKUP_FILE = "gdrive-pre-migration-backup.json"
        const val PRE_RETURN_BACKUP_FILE = "gdrive-pre-return-to-receiver.json"
    }
}
