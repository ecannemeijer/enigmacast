package com.enigmacast.data.enigmasync

import android.content.Context
import com.enigmacast.data.db.IptvLibraryDao
import com.enigmacast.data.db.SyncCursorRow
import com.enigmacast.data.db.SyncOutboxDao
import com.enigmacast.data.profile.ProfileStore
import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.data.tmdb.HomeBouquetStore
import com.enigmacast.data.xtream.IptvHiddenCategories
import com.enigmacast.data.xtream.IptvPlaylistLogin
import com.enigmacast.data.xtream.IptvPlaylistStore
import com.enigmacast.data.xtream.IptvPlaylistSync
import com.enigmacast.data.xtream.IptvProvider
import com.enigmacast.domain.model.IptvPlaylistKind
import com.enigmacast.domain.model.IptvSourceMode
import com.enigmacast.domain.model.StartupLive
import com.enigmacast.domain.profile.HomeBouquetCloud
import com.enigmacast.domain.profile.ProfileCloud
import com.enigmacast.domain.sync.SyncApply
import com.enigmacast.domain.sync.SyncConflict
import com.enigmacast.domain.sync.LibrarySync
import com.enigmacast.domain.sync.SyncHealth
import com.enigmacast.domain.sync.SyncPullPolicy
import com.enigmacast.domain.xtream.IptvProviderSelection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import com.enigmacast.sync.SyncScheduler
import com.enigmacast.util.EnigmaLog
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.room.withTransaction
import org.json.JSONObject

/** An M3U or Xtream login stored on the sync server, offered once in the wizard. */
data class RemoteIptvOffer(
    val kind: IptvPlaylistKind,
    val login: IptvPlaylistLogin,
    val updatedMs: Long,
    val changeId: String,
)

data class RemoteProvidersOffer(val providers: List<IptvProvider>, val updatedMs: Long, val changeId: String)

/** Pushes the local outbox and pulls newer rows. A missing server leaves Room as it is. */
@Singleton
class EnigmaSyncEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: EnigmaSyncClient,
    private val outbox: SyncOutboxDao,
    private val library: IptvLibraryDao,
    private val profiles: ProfileStore,
    private val settings: SettingsRepository,
    private val snapshots: ProfileSnapshotBuilder,
    private val meta: ProfileSyncMeta,
    private val bouquets: HomeBouquetStore,
    private val hidden: IptvHiddenCategories,
    private val playlist: IptvPlaylistStore,
    private val iptv: IptvPlaylistSync,
    private val activity: com.enigmacast.activity.BackgroundActivityTracker,
    private val tombstones: com.enigmacast.data.xtream.LibraryTombstones,
    private val watchNext: com.enigmacast.data.xtream.WatchNextPublisher,
    private val boost: com.enigmacast.data.player.AudioBoostStore,
    private val database: com.enigmacast.data.db.UserDatabase,
    private val torrentSync: TorrentSyncStore,
    private val driveAuth: com.enigmacast.data.gdrive.GoogleDriveAuthStore,
    private val syncTrigger: SyncTrigger,
) {
    private fun receiverActive(): Boolean =
        driveAuth.syncSource() == com.enigmacast.domain.gdrive.SyncSource.RECEIVER

    private suspend fun <T> receiverOperation(skipped: () -> T, block: suspend () -> T): T = withContext(Dispatchers.IO) {
        val outer = ReceiverSyncContext.current()
        if (outer != null) {
            outer.check()
            return@withContext block()
        }
        val lease = driveAuth.beginReceiverSync() ?: return@withContext skipped()
        try {
            withContext(ReceiverSyncContext(driveAuth, lease)) { block() }
        } catch (e: java.io.IOException) {
            if (driveAuth.receiverLeaseValid(lease)) throw e
            EnigmaLog.gdrive("receiver synchronization stopped because the sync source changed")
            skipped()
        } finally {
            driveAuth.endReceiverSync(lease)
        }
    }


    /**
     * Copies server profiles onto this device so the picker can show them.
     * @param strict throw when the server cannot be read (pairing shows the error); otherwise quiet.
     * @return the number of server profiles, or -1 when nothing could be read.
     */
    suspend fun importProfiles(strict: Boolean = false): Int =
        receiverOperation({ if (strict) throw IllegalStateException("Receiver synchronization is not active") else -1 }) { importProfilesActive(strict) }

    private suspend fun importProfilesActive(strict: Boolean = false): Int = withContext(Dispatchers.IO) {
        val config = client.config() ?: if (strict) error("not paired") else return@withContext -1
        val text = runCatching { client.request(config, "GET", "/api/v1/profiles") }
            .onFailure { if (strict) throw it }
            .getOrNull() ?: return@withContext -1
        val profilesJson = JSONObject(text).optJSONArray("profiles") ?: return@withContext 0
        var count = 0
        for (index in 0 until profilesJson.length()) {
            ReceiverSyncContext.current()?.check()
            val profile = profilesJson.getJSONObject(index)
            val uuid = profile.optString("uuid")
            if (uuid.isBlank()) continue
            profiles.importRemote(uuid, profile.optString("name"), profile.optInt("avatar"))
            count++
        }
        count
    }

    /** Runs that outlive the screen that asked for them (pairing, Sync now). */
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

    /** What the run in progress has done so far, for the spinner on the Sync server card; null when idle. */
    data class Progress(val profile: Int, val profiles: Int, val items: Int)

    private val _progress = kotlinx.coroutines.flow.MutableStateFlow<Progress?>(null)
    val progress: kotlinx.coroutines.flow.StateFlow<Progress?> = _progress

    /**
     * Starts a foreground sync without waiting for it (the pairing finishes right away; the card
     * shows [progress]). Joins a run that just started instead of queueing a second full one.
     */
    fun syncInBackground(reason: String, importFirst: Boolean = false) {
        scope.launch {
            if (importFirst) runCatching { importProfiles() }
            runCatching { sync(foreground = true, reason = reason, join = true) }
        }
    }

    /**
     * The receiver's sync server was updated or reinstalled: forget the cached TLS client, the
     * paging answer and the pause after failed runs, so the next run talks to the new server fresh.
     */
    fun serverChanged(host: String) {
        client.forget(host)
        failedRuns = 0
        lastIncompleteMs = 0L
        fastPages.remove(host)
        marks.edit().remove(pagesKey(host)).remove(fastKey(host)).apply()
        EnigmaLog.service("sync: serverstatus vergeten na update host=$host")
    }

    /** One sync at a time: saves nudge it every few seconds during playback, and cursors must not race. */
    private val running = kotlinx.coroutines.sync.Mutex()
    private val marks by lazy { context.getSharedPreferences("enigma_sync_library", Context.MODE_PRIVATE) }

    /** Calls to [sync] so far, and the last call number a finished run covered. */
    private val requested = java.util.concurrent.atomic.AtomicLong()
    @Volatile
    private var covered = 0L
    @Volatile
    private var shownOnce = false

    /** Incomplete runs in a row and when the last one ended; background pulls pause in between ([SyncRunPolicy]). */
    @Volatile
    private var failedRuns = 0
    @Volatile
    private var lastIncompleteMs = 0L

    /** Start of the run in progress (null when idle), whether it pulls, and the last call number it covers. */
    @Volatile
    private var runStartedMs: Long? = null
    @Volatile
    private var runPulls = false
    @Volatile
    private var runUpTo = 0L

    /** Profile list (uuid, name, avatar, language) at the end of the last run; a nudge with the same list is skipped. */
    @Volatile
    private var lastRunProfiles: List<List<Any?>>? = null

    /** Hosts whose pull answered with a `more` flag (0.3.1+): large pages from then on. */
    private val fastPages = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun profileSignature(state: com.enigmacast.domain.profile.ProfileState = profiles.state.value): List<List<Any?>> =
        state.profiles.map { listOf(it.uuid, it.name, it.avatar, it.language) }

    /**
     * Runs one sync, or joins the next one. Every nudge that arrives while a run is busy is
     * merged into a single rerun afterwards (instead of one full run each), and a caller only
     * returns once a run that started after its call has finished.
     * @param foreground the user asked for it (Sync server card): shows in the status window and
     *   ignores the pause after incomplete runs.
     */
    suspend fun sync(
        foreground: Boolean = false,
        reason: String = "achtergrond",
        join: Boolean = false,
        onlyIfProfilesChanged: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        receiverOperation({ Unit }) { syncActive(foreground, reason, join, onlyIfProfilesChanged) }
    }

    private suspend fun syncActive(
        foreground: Boolean = false,
        reason: String = "achtergrond",
        join: Boolean = false,
        onlyIfProfilesChanged: Boolean = false,
    ) = withContext(Dispatchers.IO) {
        // A request right after a run started (pairing: the profile import already woke one) waits
        // for that run instead of starting a second full one afterwards.
        val joinable = join && com.enigmacast.domain.sync.SyncRunRules.canJoin(runStartedMs, runPulls, System.currentTimeMillis())
        val ticket = if (joinable) runUpTo else requested.incrementAndGet()
        if (joinable) EnigmaLog.service("sync: $reason wacht op de lopende run")
        running.withLock {
            if (covered >= ticket) return@withLock
            // The profile list changed because the last run itself imported or applied it: nothing new.
            if (onlyIfProfilesChanged && !foreground && lastRunProfiles == profileSignature()) return@withLock
            val upTo = requested.get()
            // Unpaired devices have nothing to do.
            if (client.config() == null) {
                covered = upTo
                return@withLock
            }
            val pull = com.enigmacast.domain.sync.SyncRunPolicy.pullAllowed(
                System.currentTimeMillis(), lastIncompleteMs, failedRuns, foreground,
            )
            runUpTo = upTo
            runPulls = pull
            runStartedMs = System.currentTimeMillis()
            try {
                // Only the first run of this process and user-started runs report to the status window;
                // background reruns stay quiet, and a failing server shows as "last sync incomplete" in Settings.
                if (foreground || !shownOnce) {
                    shownOnce = true
                    activity.track(com.enigmacast.activity.ActivityKind.SYNC_SERVER) { syncOnce(pull, reason) }
                } else {
                    syncOnce(pull, reason)
                }
            } finally {
                runStartedMs = null
                _progress.value = null
                covered = upTo
            }
        }
    }

    private suspend fun syncOnce(pullAllowed: Boolean, reason: String) {
        ReceiverSyncContext.current()?.check()
        val config = client.config() ?: return
        if (!pullAllowed) {
            // After incomplete runs only this TV's own changes go up until the pause is over.
            runCatching { torrentSync.enqueue() }
            runCatching { push(config) }
                .onFailure { EnigmaLog.service("sync: push (pauze) mislukt: ${SyncPullPolicy.compactError(it)}") }
            runCatching { pushSettings(config) }
                .onFailure { EnigmaLog.service("sync: instellingen push (pauze) mislukt: ${SyncPullPolicy.compactError(it)}") }
            return
        }
        val started = System.currentTimeMillis()
        EnigmaLog.service("sync: start host=${config.host} reden=$reason")
        pullFailures = 0
        appliedThisRun = 0
        var otherFailed = false
        // Local favorites and positions from before this pairing go up first, before the pull fills
        // the library with the server's history (afterwards all of it would be pushed back again).
        runCatching { backfill(config) }
            .onFailure { otherFailed = true; EnigmaLog.service("sync: backfill mislukt: ${SyncPullPolicy.compactError(it)}") }
        // Progress has priority: send the outbox before the slower profile/settings pass so
        // stopping a film or episode reaches the receiver's API immediately.
        runCatching { push(config) }
            .onFailure { otherFailed = true; EnigmaLog.service("sync: push vooraf mislukt: ${SyncPullPolicy.compactError(it)}") }
        runCatching { publishProfiles(config) }
            .onFailure { otherFailed = true; EnigmaLog.service("sync: profielen publiceren mislukt: ${SyncPullPolicy.compactError(it)}") }
        val current = settings.current()
        val state = profiles.state.value
        val uuids = state.profiles.map { it.uuid }.filter { it.isNotBlank() }
        var failedProfiles = 0
        // Each profile on its own: one that cannot be pulled does not stop the others.
        uuids.forEachIndexed { index, uuid ->
            _progress.value = Progress(index + 1, uuids.size, appliedThisRun)
            runCatching { pull(config, uuid, index + 1, uuids.size) }
                .onSuccess { sawSettings ->
                    val snapshot = snapshots.forUuid(uuid, current, state)
                    if (meta.revision(uuid) == null && !sawSettings && snapshot != null && !ProfileCloud.untouched(snapshot)) {
                        meta.markDirty(uuid)
                    }
                }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    failedProfiles++
                    EnigmaLog.service("sync: pull profiel ${uuid.take(8)} mislukt: ${SyncPullPolicy.compactError(it)}")
                }
        }
        // Device-wide torrent document lives under profile "*", which the per-profile pulls skip.
        var sawTorrent = false
        var torrentPullOk = false
        runCatching { pull(config, com.enigmacast.domain.sync.TorrentSync.SHARED_PROFILE, uuids.size, uuids.size) }
            .onSuccess { saw ->
                sawTorrent = saw
                torrentPullOk = true
            }
            .onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                otherFailed = true
                EnigmaLog.service("sync: pull torrent mislukt: " + SyncPullPolicy.compactError(it))
            }
        if (torrentPullOk) runCatching { torrentSync.backfillIfNeeded(sawTorrent) }
            .onFailure { otherFailed = true; EnigmaLog.service("sync: torrent backfill mislukt: " + SyncPullPolicy.compactError(it)) }
        runCatching { torrentSync.enqueue() }
            .onFailure { otherFailed = true; EnigmaLog.service("sync: torrent enqueue mislukt: " + SyncPullPolicy.compactError(it)) }

        // Settings go up even when a pull failed: they are this TV's own changes.
        runCatching { pushSettings(config) }
            .onFailure { otherFailed = true; EnigmaLog.service("sync: instellingen push mislukt: ${SyncPullPolicy.compactError(it)}") }
        runCatching { syncPlaylist(config) }
            .onFailure { otherFailed = true; EnigmaLog.service("sync: playlist mislukt: ${SyncPullPolicy.compactError(it)}") }
        runCatching { push(config) }
            .onFailure { otherFailed = true; EnigmaLog.service("sync: push mislukt: ${SyncPullPolicy.compactError(it)}") }
        ReceiverSyncContext.current()?.let {
            if (!it.store.receiverLeaseValid(it.lease)) return
        }
        val health = SyncHealth(failedProfiles, uuids.size, otherFailed, System.currentTimeMillis())
        saveHealth(health)
        if (health.incomplete) {
            failedRuns++
            lastIncompleteMs = System.currentTimeMillis()
        } else {
            failedRuns = 0
        }
        lastRunProfiles = profileSignature()
        val took = "${(System.currentTimeMillis() - started) / 1000}s, $appliedThisRun wijzigingen"
        EnigmaLog.service(
            if (health.incomplete) {
                "sync: onvolledig profielen=$failedProfiles/${uuids.size} overig=${if (otherFailed) "fout" else "ok"}, " +
                    "volgende pull over ${com.enigmacast.domain.sync.SyncRunPolicy.pauseMs(failedRuns) / 1000}s ($took)"
            } else {
                "sync: klaar ($took)"
            },
        )
    }

    /** Failed pull requests in this run; each one makes the pages smaller ([SyncPullPolicy.pageSize]). */
    @Volatile
    private var pullFailures = 0

    /** Changes applied by pulls in this run, for the progress line and the log. */
    @Volatile
    private var appliedThisRun = 0

    private val _health = kotlinx.coroutines.flow.MutableStateFlow(SyncHealth())

    /** The last run's outcome, for the Sync server card ("last sync incomplete"). */
    val health: kotlinx.coroutines.flow.StateFlow<SyncHealth> = _health

    /** Reads the stored outcome of the last run (preferences: off Main). */
    suspend fun loadHealth() = withContext(Dispatchers.IO) {
        if (_health.value.atMs != 0L) return@withContext
        _health.value = SyncHealth(
            failedProfiles = marks.getInt(HEALTH_FAILED, 0),
            totalProfiles = marks.getInt(HEALTH_TOTAL, 0),
            otherFailed = marks.getBoolean(HEALTH_OTHER, false),
            atMs = marks.getLong(HEALTH_AT, 0L),
        )
    }

    private fun saveHealth(health: SyncHealth) {
        _health.value = health
        marks.edit()
            .putInt(HEALTH_FAILED, health.failedProfiles)
            .putInt(HEALTH_TOTAL, health.totalProfiles)
            .putBoolean(HEALTH_OTHER, health.otherFailed)
            .putLong(HEALTH_AT, health.atMs)
            .apply()
    }

    /**
     * Favorites and positions saved before this device synced them (older versions, or before
     * pairing) go to the server once per profile and server. Their own times are kept, so a
     * newer change on the server is not overwritten.
     */
    private suspend fun backfill(config: SyncServerConfig) {
        val uuids = profiles.state.value.profiles.map { it.uuid }.filter { it.isNotBlank() }
        val todo = uuids.filter { !marks.getBoolean(backfillMark(config, it), false) }
        if (todo.isEmpty()) return
        val favorites = library.favorites().first()
        val resumes = library.resumes().first()
        var queued = 0
        todo.forEach { uuid ->
            val rows = LibrarySync.backfill(uuid, favorites, resumes) { "backfill:${java.util.UUID.randomUUID()}" }
            // One transaction per profile instead of one per row.
            database.withTransaction { rows.forEach { outbox.put(it) } }
            queued += rows.size
            marks.edit().putBoolean(backfillMark(config, uuid), true).apply()
        }
        if (queued > 0) EnigmaLog.service("sync: backfill ${todo.size} profielen, $queued items in de wachtrij")
    }

    private fun backfillMark(config: SyncServerConfig, uuid: String) = "library-v1:${config.deviceId}:$uuid"

    /**
     * Sends local profile names to the receiver.
     * A profile is removed on the server only after the user deleted it on this TV.
     * One that this TV has never stored is left alone, so another viewer's profile is not wiped.
     */
    private fun publishProfiles(config: SyncServerConfig) {
        val local = profiles.state.value.profiles.filter { it.uuid.isNotBlank() }
        val now = System.currentTimeMillis()
        var published = 0
        local.forEach { profile ->
            val signature = "${profile.name}|${profile.avatar}|${profile.language.orEmpty()}"
            val key = "profile-published:${config.deviceId}:${profile.uuid}"
            if (marks.getString(key, null) == signature) return@forEach
            runCatching { postProfile(config, profile.uuid, profile.name, profile.avatar, profile.language, false, now) }
                .onSuccess { marks.edit().putString(key, signature).apply(); published++ }
        }
        if (published > 0) EnigmaLog.service("sync: profielen gepubliceerd $published")
        val removed = profiles.deletedUuids()
        if (removed.isEmpty()) return
        val text = runCatching { client.request(config, "GET", "/api/v1/profiles") }.getOrNull() ?: return
        val remote = JSONObject(text).optJSONArray("profiles") ?: return
        for (index in 0 until remote.length()) {
            val row = remote.getJSONObject(index)
            val uuid = row.optString("uuid")
            if (uuid.isBlank() || uuid !in removed) continue
            runCatching { postProfile(config, uuid, row.optString("name"), 0, null, true, now) }
        }
    }

    private fun postProfile(
        config: SyncServerConfig,
        uuid: String,
        name: String,
        avatar: Int,
        language: String?,
        deleted: Boolean,
        updatedMs: Long,
    ) {
        val body = JSONObject()
            .put("uuid", uuid)
            .put("name", name)
            .put("avatar", avatar)
            .put("updatedMs", updatedMs)
            .put("changeId", "$uuid:$updatedMs:$deleted")
            .put("deleted", deleted)
        if (!language.isNullOrBlank()) body.put("language", language)
        client.request(config, "POST", "/api/v1/profiles", body.toString().toByteArray())
    }

    /** The newest change per record, in chunks; the outbox is cleared only after the server took them. */
    private suspend fun push(config: SyncServerConfig) {
        val pending = outbox.pending()
        if (pending.isEmpty()) return
        val batch = LibrarySync.batch(pending)
        batch.send.chunked(LibrarySync.PUSH_CHUNK).forEach { chunk ->
            val text = client.request(config, "POST", "/api/v1/sync/push", LibrarySync.pushBody(chunk).toByteArray())
            val results = runCatching { JSONObject(text).optJSONArray("results") }.getOrNull()
            chunk.forEachIndexed { index, row ->
                if (row.entity == com.enigmacast.domain.sync.TorrentSync.ENTITY) {
                    val result = results?.optString(index).orEmpty()
                    torrentSync.onPushResult(row.changeId, result)
                }
            }
        }
        database.withTransaction { batch.settled.forEach { outbox.delete(it) } }
        EnigmaLog.service("sync: push klaar ${batch.send.size} items")
    }

    /**
     * Whether the paired receiver answers pulls in pages: true/false after a complete page, null before.
     * Servers before 0.2.6 do not (no `limit` in the response); [SyncServerUpdater] then offers the update.
     */
    fun serverPages(host: String): Boolean? =
        if (marks.contains(pagesKey(host))) marks.getBoolean(pagesKey(host), true) else null

    private fun pagesKey(host: String) = "server-pages:$host"

    /**
     * Pulls every page after the saved cursor. Changes are applied while the page streams in, so
     * a connection that breaks halfway keeps what arrived and the next try resumes after the last
     * complete change. A failure without progress shrinks the page (50 → 20 → 10) and backs off.
     * @return true when this pull carried a settings document for the profile.
     */
    private suspend fun pull(config: SyncServerConfig, profileId: String, index: Int, total: Int): Boolean {
        val encoded = java.net.URLEncoder.encode(profileId, "UTF-8")
        val startCursor = outbox.cursor(profileId)?.cursor?.toIntOrNull() ?: 0
        var cursor = startCursor
        var sawSettings = false
        var sawTorrentPage = false
        var attempt = 0
        var pages = 0
        var applied = 0
        val started = System.currentTimeMillis()
        while (true) {
            val limit = SyncPullPolicy.pageSize(pullFailures, fast = config.host in fastPages || serverPagesFast(config.host))
            val buffered = ArrayList<JSONObject>()
            val page = try {
                try {
                    // The page is read first and then applied in a few transactions (one per row was the
                    // slow part of a first sync). callTimeout on the client bounds a stalled stream.
                    client.openStream(config, "/api/v1/sync/pull?profileId=$encoded&cursor=$cursor&limit=$limit").use { reader ->
                        com.enigmacast.domain.sync.SyncPullStream.read(reader) { raw -> buffered += JSONObject(raw) }
                    }
                } finally {
                    // Also after a broken stream: what arrived is applied, and TruncatedPull.lastRev is its end.
                    if (buffered.isNotEmpty()) {
                        if (buffered.any { it.optString("entity") == "settings" }) sawSettings = true
                        if (buffered.any { it.optString("entity") == com.enigmacast.domain.sync.TorrentSync.ENTITY }) sawTorrentPage = true
                        applyPage(profileId, buffered)
                        applied += buffered.size
                        appliedThisRun += buffered.size
                        _progress.value = Progress(index, total, appliedThisRun)
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ReceiverSyncContext.current()?.check()
                pullFailures++
                val reached = (error as? com.enigmacast.domain.sync.SyncPullStream.TruncatedPull)?.lastRev
                if (reached != null && reached > cursor) {
                    // Part of the page arrived and is applied: resume after it.
                    outbox.putCursor(SyncCursorRow(profileId, reached.toString()))
                    cursor = reached
                    attempt = 0
                } else {
                    attempt++
                }
                EnigmaLog.service(
                    "sync: pull pagina mislukt (poging $attempt/${SyncPullPolicy.MAX_ATTEMPTS}, limit=$limit, " +
                        "volgende=${SyncPullPolicy.pageSize(pullFailures, config.host in fastPages)}, cursor=$cursor): ${SyncPullPolicy.compactError(error)}",
                )
                if (attempt >= SyncPullPolicy.MAX_ATTEMPTS) throw error
                kotlinx.coroutines.delay(SyncPullPolicy.backoffMs((attempt - 1).coerceAtLeast(0)))
                continue
            }
            marks.edit().putBoolean(pagesKey(config.host), page.serverPages).apply()
            // Only 0.3.1+ sends `more`; it also has the TLS fixes, so it gets the large pages.
            if (page.more != null && fastPages.add(config.host)) marks.edit().putBoolean(fastKey(config.host), true).apply()
            pages++
            val next = page.cursor ?: page.lastRev ?: cursor
            outbox.putCursor(SyncCursorRow(profileId, next.toString()))
            val last = page.more?.not() ?: SyncPullPolicy.lastPage(cursor, next, page.received, limit)
            if (pages == 1 || pages % 10 == 0) {
                EnigmaLog.service("sync: pull ${profileId.take(8)} pagina $pages rev $cursor→$next +${page.received} (limit=$limit)")
            }
            if (last || next <= cursor) {
                cursor = next
                break
            }
            cursor = next
            attempt = 0
        }
        EnigmaLog.service(
            "sync: pull klaar profiel $index/$total ${profileId.take(8)} rev $startCursor→$cursor, $applied wijzigingen, " +
                "$pages pagina's, ${(System.currentTimeMillis() - started) / 1000}s",
        )
        return if (profileId == com.enigmacast.domain.sync.TorrentSync.SHARED_PROFILE) sawTorrentPage else sawSettings
    }

    private fun fastKey(host: String) = "server-fast-pages:$host"

    private fun serverPagesFast(host: String): Boolean =
        marks.getBoolean(fastKey(host), false).also { if (it) fastPages.add(host) }

    /**
     * Applies one page in order. Favorites, positions, history and audio boost rows (Room) go in
     * one transaction per group; settings and playlist documents touch DataStore and other stores
     * and stay outside a transaction.
     */
    private suspend fun applyPage(profileId: String, changes: List<JSONObject>) {
        ReceiverSyncContext.current()?.check()
        com.enigmacast.domain.sync.SyncRunRules.groups(changes) { it.optString("entity") != "settings" }.forEach { (rows, group) ->
            if (rows) {
                database.withTransaction { group.forEach { apply(profileId, it) } }
            } else {
                group.forEach { apply(profileId, it) }
            }
        }
    }

    private suspend fun pushSettings(config: SyncServerConfig) {
        val current = settings.current()
        val state = profiles.state.value
        val bodies = ArrayList<String>()
        val pushed = ArrayList<Pair<String, String>>()
        state.profiles.forEach { profile ->
            val uuid = profile.uuid.ifBlank { return@forEach }
            val rev = meta.revision(uuid) ?: return@forEach
            if (!rev.dirty) return@forEach
            val snapshot = snapshots.forUuid(uuid, current, state) ?: return@forEach
            bodies += """{"profileId":${json(uuid)},"entity":"settings","key":"scope","op":"upsert","payload":${ProfileCloud.encode(snapshot)},"updatedMs":${rev.updatedMs},"changeId":${json(rev.changeId)}}"""
            pushed += uuid to rev.changeId
        }
        if (bodies.isEmpty()) return
        val text = client.request(config, "POST", "/api/v1/sync/push", """{"changes":[${bodies.joinToString(",")}]}""".toByteArray())
        val results = JSONObject(text).optJSONArray("results") ?: return
        pushed.forEachIndexed { index, (uuid, changeId) ->
            val result = results.optString(index)
            if ((result == "accept" || result == "replay") && meta.revision(uuid)?.changeId == changeId) meta.clearDirty(uuid)
        }
    }

    /**
     * The server login, without saving it. Null when there is nothing to offer, or the wizard
     * already declined this revision.
     */
    suspend fun peekPlaylist(): RemoteIptvOffer? = receiverOperation({ null }) { peekPlaylistActive() }

    private suspend fun peekPlaylistActive(): RemoteIptvOffer? = withContext(Dispatchers.IO) {
        val config = client.config() ?: return@withContext null
        val text = runCatching { client.request(config, "GET", "/api/v1/playlists") }.getOrNull() ?: return@withContext null
        val remote = JSONObject(text).optJSONObject("playlist") ?: return@withContext null
        offerOf(remote)?.takeUnless { playlist.isDeclined(it.changeId) }
    }

    /** Wizard said yes: store the login and fetch the channel list only after bouquets. */
    suspend fun takePlaylist(offer: RemoteIptvOffer) { receiverOperation({ Unit }) { takePlaylistActive(offer) } }

    private suspend fun takePlaylistActive(offer: RemoteIptvOffer) = withContext(Dispatchers.IO) {
        playlist.clearDecline()
        applyPlaylist(
            JSONObject()
                .put("m3uUrl", offer.login.m3uUrl)
                .put("server", offer.login.server)
                .put("username", offer.login.username)
                .put("password", offer.login.password)
                .put("kind", offer.kind.name)
                .put("updatedMs", offer.updatedMs)
                .put("changeId", offer.changeId),
        )
    }

    fun declinePlaylist(changeId: String) {
        playlist.decline(changeId)
    }

    /** The next pass after bouquets should download this device's IPTV channels. */
    fun armIptvLoad() {
        iptv.arm()
    }

    /**
     * Settings just saved an M3U or Xtream login. Write that row to the server now.
     * A missing sync server leaves the login on this TV.
     */
    suspend fun publishPlaylist(login: IptvPlaylistLogin, kind: IptvPlaylistKind) = withContext(Dispatchers.IO) {
        if (!receiverActive()) {
            if (login.configured(kind)) {
                playlist.clearDecline()
                playlist.markDirty()
                syncTrigger.nudge()
            }
            return@withContext
        }
        receiverOperation({ Unit }) {
            val config = client.config() ?: return@receiverOperation
            if (!login.configured(kind)) return@receiverOperation
            playlist.clearDecline()
            val rev = playlist.markDirty()
            runCatching { postPlaylist(config, login, kind, rev) }
        }
    }

    /**
     * Writes configured providers to the server. Credentials stay sealed on the box.
     * Providers already on the server stay there unless [deletedIds] names them -- a local
     * deselect is not a delete.
     */
    suspend fun publishProviders(deletedIds: Set<String> = emptySet()) = withContext(Dispatchers.IO) {
        if (!receiverActive()) {
            playlist.clearDecline()
            playlist.markDirty()
            syncTrigger.nudge()
            return@withContext
        }
        receiverOperation({ Unit }) {
            val config = client.config() ?: return@receiverOperation
            val remote = runCatching { peekProviders() }.getOrDefault(emptyList())
            val providers = mergeProvidersForPublish(playlist.providers.value, remote, deletedIds)
            playlist.clearDecline()
            val rev = playlist.markDirty()
            runCatching { postProviders(config, providers, rev) }
        }
    }

    internal fun mergeProvidersForPublish(
        local: List<IptvProvider>,
        remote: List<IptvProvider>,
        deletedIds: Set<String>,
    ): List<IptvProvider> {
        val ids = IptvProviderSelection.idsToPublish(local.map { it.id }, remote.map { it.id }, deletedIds)
        val byId = LinkedHashMap<String, IptvProvider>()
        remote.forEach { byId[it.id] = it }
        local.forEach { byId[it.id] = it }
        return ids.mapNotNull { byId[it] }
    }

    /** One IPTV login for this device. A profile switch does not call this again. */
    private suspend fun syncPlaylist(config: SyncServerConfig) {
        if (playlist.providers.value.isNotEmpty()) {
            syncProviders(config)
            return
        }
        val text = runCatching { client.request(config, "GET", "/api/v1/playlists") }.getOrNull()
        val remote = text?.let { JSONObject(it).optJSONObject("playlist") }
        val local = playlist.revision()
        if (remote != null) {
            val decision = SyncConflict.decide(local?.updatedMs, local?.changeId, remote.optLong("updatedMs"), remote.optString("changeId"))
            val changeId = remote.optString("changeId")
            if (decision == SyncApply.ACCEPT) {
                // The wizard asks first. After setup, a declined revision stays declined until a newer one arrives.
                if (!settings.current().setupCompleted || playlist.isDeclined(changeId)) return
                applyPlaylist(remote)
                return
            }
        }
        val now = settings.current()
        val login = playlist.login.value
        if (remote == null && playlist.revision() == null && now.iptvSource == IptvSourceMode.PLAYLIST && login.configured(now.iptvPlaylistKind)) {
            playlist.markDirty()
        }
        val rev = playlist.revision() ?: return
        if (!rev.dirty) return
        if (now.iptvSource != IptvSourceMode.PLAYLIST || !login.configured(now.iptvPlaylistKind)) return
        runCatching { postPlaylist(config, login, now.iptvPlaylistKind, rev) }
    }

    private fun postPlaylist(config: SyncServerConfig, login: IptvPlaylistLogin, kind: IptvPlaylistKind, rev: com.enigmacast.data.xtream.PlaylistRevision) {
        val body = JSONObject()
            .put("m3uUrl", login.m3uUrl)
            .put("server", login.server)
            .put("username", login.username)
            .put("password", login.password)
            .put("kind", kind.name)
            .put("updatedMs", rev.updatedMs)
            .put("changeId", rev.changeId)
        val posted = client.request(config, "POST", "/api/v1/playlists", body.toString().toByteArray())
        val result = JSONObject(posted).optString("result")
        if ((result == "accept" || result == "replay") && playlist.revision()?.changeId == rev.changeId) playlist.clearDirty()
    }

    private suspend fun syncProviders(config: SyncServerConfig) {
        val text = runCatching { client.request(config, "GET", "/api/v1/iptv/providers") }.getOrNull()
        val remote = text?.let { JSONObject(it) }
        val remoteProviders = remote?.optJSONArray("providers")
        val local = playlist.revision()
        if (remoteProviders != null && remoteProviders.length() > 0) {
            val updated = remote.optLong("updatedMs")
            val change = remote.optString("changeId")
            val decision = SyncConflict.decide(local?.updatedMs, local?.changeId, updated, change)
            if (decision == SyncApply.ACCEPT) {
                if (!settings.current().setupCompleted || playlist.isDeclined(change)) return
                applyProviders(remoteProviders)
                playlist.acceptRevision(updated, change)
                iptv.arm()
                if (settings.current().setupCompleted) SyncScheduler.runIptvTail(context)
                return
            }
        }
        val now = settings.current()
        if (now.iptvSource != IptvSourceMode.PLAYLIST) return
        val rev = playlist.revision() ?: return
        if (!rev.dirty) return
        val remoteList = remoteProviders?.let { providersOf(it) }.orEmpty()
        val providers = mergeProvidersForPublish(playlist.providers.value, remoteList, deletedIds = emptySet())
        runCatching { postProviders(config, providers, rev) }
    }

    private fun postProviders(config: SyncServerConfig, providers: List<IptvProvider>, rev: com.enigmacast.data.xtream.PlaylistRevision) {
        val array = org.json.JSONArray()
        providers.forEach { provider ->
            array.put(
                JSONObject()
                    .put("id", provider.id)
                    .put("name", provider.name)
                    .put("kind", provider.kind.name)
                    .put("m3uUrl", provider.m3uUrl)
                    .put("server", provider.server)
                    .put("username", provider.username)
                    .put("password", provider.password)
                    // Active/inactive stays on this TV (see IptvPlaylistStore.setProviderEnabled).
                    .put("sortOrder", provider.sortOrder),
            )
        }
        val body = JSONObject()
            .put("providers", array)
            .put("updatedMs", rev.updatedMs)
            .put("changeId", rev.changeId)
        val posted = client.request(config, "POST", "/api/v1/iptv/providers", body.toString().toByteArray())
        val result = JSONObject(posted).optString("result")
        if ((result == "accept" || result == "replay") && playlist.revision()?.changeId == rev.changeId) playlist.clearDirty()
    }

    /** Providers waiting on the sync server, without applying them yet. */
    suspend fun peekProviders(): List<IptvProvider> = receiverOperation({ emptyList() }) { peekProvidersActive() }

    private suspend fun peekProvidersActive(): List<IptvProvider> = withContext(Dispatchers.IO) {
        val config = client.config() ?: return@withContext emptyList()
        val text = runCatching { client.request(config, "GET", "/api/v1/iptv/providers") }.getOrNull() ?: return@withContext emptyList()
        providersOf(JSONObject(text).optJSONArray("providers") ?: return@withContext emptyList())
    }

    private fun providersOf(array: org.json.JSONArray): List<IptvProvider> = buildList {
        for (index in 0 until array.length()) {
            val row = array.optJSONObject(index) ?: continue
            val id = row.optString("id")
            if (id.isBlank()) continue
            add(
                IptvProvider(
                    id = id,
                    name = row.optString("name"),
                    kind = runCatching { IptvPlaylistKind.valueOf(row.optString("kind")) }.getOrDefault(IptvPlaylistKind.M3U),
                    m3uUrl = row.optString("m3uUrl"),
                    server = row.optString("server"),
                    username = row.optString("username"),
                    password = row.optString("password"),
                    enabled = row.optBoolean("enabled", true),
                    sortOrder = row.optInt("sortOrder", index),
                ),
            )
        }
    }

    private suspend fun applyProviders(array: org.json.JSONArray) {
        ReceiverSyncContext.current()?.check()
        val providers = providersOf(array)
        if (providers.isEmpty()) return
        playlist.applyingRemote = true
        try {
            playlist.replaceProviders(providers)
            settings.update { it.copy(iptvSource = IptvSourceMode.PLAYLIST) }
        } finally {
            playlist.applyingRemote = false
        }
    }

    private fun offerOf(remote: JSONObject): RemoteIptvOffer? {
        val kind = runCatching { IptvPlaylistKind.valueOf(remote.optString("kind")) }.getOrDefault(IptvPlaylistKind.M3U)
        val login = IptvPlaylistLogin(
            remote.optString("m3uUrl"), remote.optString("server"), remote.optString("username"), remote.optString("password"),
        )
        if (!login.configured(kind)) return null
        return RemoteIptvOffer(kind, login, remote.optLong("updatedMs"), remote.optString("changeId"))
    }

    private suspend fun applyPlaylist(remote: JSONObject) {
        ReceiverSyncContext.current()?.check()
        val kind = runCatching { IptvPlaylistKind.valueOf(remote.optString("kind")) }.getOrDefault(IptvPlaylistKind.M3U)
        val incoming = IptvPlaylistLogin(
            remote.optString("m3uUrl"), remote.optString("server"), remote.optString("username"), remote.optString("password"),
        )
        if (!incoming.configured(kind)) return
        val beforeLogin = playlist.login.value
        val before = settings.current()
        val changed = beforeLogin != incoming || before.iptvPlaylistKind != kind || before.iptvSource != IptvSourceMode.PLAYLIST
        playlist.applyingRemote = true
        try {
            playlist.save(incoming)
            settings.update { it.copy(iptvSource = IptvSourceMode.PLAYLIST, iptvPlaylistKind = kind) }
            playlist.acceptRevision(remote.optLong("updatedMs"), remote.optString("changeId"))
        } finally {
            playlist.applyingRemote = false
        }
        if (!changed) return
        iptv.arm()
        if (settings.current().setupCompleted) SyncScheduler.runIptvTail(context)
    }

    private suspend fun applySettings(profileUuid: String, change: JSONObject) {
        ReceiverSyncContext.current()?.check()
        val updated = change.optLong("updated_ms")
        val changeId = change.optString("change_id")
        val rev = meta.revision(profileUuid)
        if (SyncConflict.decide(rev?.updatedMs, rev?.changeId, updated, changeId) != SyncApply.ACCEPT) return
        val raw = change.optString("payload")
        val decoded = runCatching { ProfileCloud.decode(raw) }.getOrNull() ?: return
        val profile = profiles.state.value.profiles.firstOrNull { it.uuid == profileUuid } ?: return
        val keepStartup = if (profile.id == profiles.state.value.activeId) settings.current().startupLive
        else profiles.state.value.scopes[profile.id]?.startupLive ?: StartupLive.OFF
        val keepSubtitles = if (profile.id == profiles.state.value.activeId) settings.current().liveSubtitles
        else profiles.state.value.scopes[profile.id]?.liveSubtitles ?: com.enigmacast.domain.player.LiveSubtitles()
        val withStartup = ProfileCloud.keepStartupWhenMissing(decoded, raw, keepStartup)
        val keepSeries = if (profile.id == profiles.state.value.activeId) settings.current().seriesSubtitles
        else profiles.state.value.scopes[profile.id]?.seriesSubtitles ?: emptyMap()
        val snapshot = ProfileCloud.keepSeriesSubtitlesWhenMissing(
            ProfileCloud.keepLiveSubtitlesWhenMissing(withStartup, raw, keepSubtitles), raw, keepSeries,
        )
        // A document from an older version lacks these fields: the local value stays and is sent back up.
        val startupWasMissing = (!ProfileCloud.includesStartupLive(raw) && snapshot.scope.startupLive != decoded.scope.startupLive) ||
            (!ProfileCloud.includesLiveSubtitles(raw) && snapshot.scope.liveSubtitles != decoded.scope.liveSubtitles) ||
            (!ProfileCloud.includesSeriesSubtitles(raw) && snapshot.scope.seriesSubtitles != decoded.scope.seriesSubtitles)
        meta.applying = true
        meta.quietFingerprint = ProfileCloud.encode(snapshot)
        try {
            if (profile.id == profiles.state.value.activeId) settings.update { snapshot.scope.applyTo(it) }
            profiles.rememberScope(profile.id, snapshot.scope, snapshot.language)
            bouquets.import(profile.id, HomeBouquetCloud(snapshot.homeBouquets, snapshot.homeAll))
            hidden.import(profile.id, snapshot.hiddenCategories)
            meta.accept(profileUuid, updated, changeId)
            if (startupWasMissing) meta.markDirty(profileUuid)
        } finally {
            meta.applying = false
        }
    }


    /** Pull payloads may be a JSON string or an object; both become JSON text. */
    private fun payloadText(change: JSONObject): String {
        val value = change.opt("payload") ?: return ""
        return if (value is String) value else value.toString()
    }

    private suspend fun apply(profileId: String, change: JSONObject) {
        ReceiverSyncContext.current()?.check()
        val entity = change.optString("entity")
        if (entity == "settings") {
            applySettings(profileId, change)
            return
        }
        if (entity == LibrarySync.HISTORY) {
            applyHistory(profileId, change)
            return
        }
        if (entity == com.enigmacast.domain.sync.TorrentSync.ENTITY) {
            torrentSync.applyRemote(
                payloadText(change),
                change.optLong("updated_ms"),
                change.optString("change_id"),
            )
            return
        }
        if (entity == com.enigmacast.domain.sync.AudioBoostSync.ENTITY) {
            boost.applyRemote(
                profileId, change.optString("record_key"), change.optString("payload"),
                change.optLong("updated_ms"), change.optString("change_id"),
            )
            return
        }
        if (entity != LibrarySync.FAVORITE && entity != LibrarySync.PROGRESS) return
        val op = change.optString("op")
        val updated = change.optLong("updated_ms")
        val changeId = change.optString("change_id")
        val payload = change.optString("payload")
        // Deletes are stored with an empty payload: the record key names what to remove.
        val key = LibrarySync.keyOfChange(change.optString("record_key"), payload) ?: return
        val (source, kind, id) = key
        val recordKey = LibrarySync.recordKey(source, kind, id)
        val tombstone = tombstones.get(profileId, entity, recordKey)
        if (entity == LibrarySync.FAVORITE) {
            val current = library.favorite(profileId, source, kind, id)
            when (com.enigmacast.domain.sync.LibraryMerge.decide(current?.addedMs, tombstone, updated, changeId, op)) {
                com.enigmacast.domain.sync.LibraryMergeResult.IGNORE -> return
                com.enigmacast.domain.sync.LibraryMergeResult.DELETE -> {
                    library.deleteFavorite(profileId, source, kind, id)
                    tombstones.put(profileId, entity, recordKey, com.enigmacast.domain.sync.LibraryMerge.tombstoneAfterDelete(tombstone, updated))
                }
                com.enigmacast.domain.sync.LibraryMergeResult.UPSERT -> {
                    library.putFavorite(LibrarySync.favoriteFrom(profileId, key, payload, updated, current))
                    tombstones.clear(profileId, entity, recordKey)
                }
            }
        } else {
            val current = library.resume(profileId, source, kind, id)
            when (com.enigmacast.domain.sync.LibraryMerge.decide(current?.updatedMs, tombstone, updated, changeId, op)) {
                com.enigmacast.domain.sync.LibraryMergeResult.IGNORE -> return
                com.enigmacast.domain.sync.LibraryMergeResult.DELETE -> {
                    library.deleteResume(profileId, source, kind, id)
                    tombstones.put(profileId, entity, recordKey, com.enigmacast.domain.sync.LibraryMerge.tombstoneAfterDelete(tombstone, updated))
                    // The Android TV home row kept removed items too.
                    watchNext.remove(source, kind, id)
                }
                com.enigmacast.domain.sync.LibraryMergeResult.UPSERT -> {
                    library.putResume(LibrarySync.progressFrom(profileId, key, payload, updated, current))
                    tombstones.clear(profileId, entity, recordKey)
                }
            }
        }
    }

    /** Watch history merges (watched stays watched) and is never deleted from another device. */
    private suspend fun applyHistory(profileId: String, change: JSONObject) {
        if (change.optString("op") != "upsert") return
        val payload = change.optString("payload")
        val key = LibrarySync.keyOfChange(change.optString("record_key"), payload) ?: return
        val incoming = LibrarySync.historyFrom(profileId, key, payload, change.optLong("updated_ms")) ?: return
        val current = library.history(profileId, key.first, key.second, key.third)
        val merged = com.enigmacast.domain.resume.EpisodeHistory.merge(current, incoming)
        if (merged != current) library.putHistory(merged)
    }

    private fun json(value: String) = buildString {
        append('"')
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                else -> append(ch)
            }
        }
        append('"')
    }

    private companion object {
        const val HEALTH_FAILED = "health-failed-profiles"
        const val HEALTH_TOTAL = "health-total-profiles"
        const val HEALTH_OTHER = "health-other-failed"
        const val HEALTH_AT = "health-at-ms"
    }
}
