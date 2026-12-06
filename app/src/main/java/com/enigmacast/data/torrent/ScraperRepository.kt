package com.enigmacast.data.torrent

import com.enigmacast.data.security.SecretStore
import com.enigmacast.domain.torrent.ManifestError
import com.enigmacast.domain.torrent.ManifestException
import com.enigmacast.domain.torrent.ScraperManifest
import com.enigmacast.domain.torrent.ScraperUrl
import com.enigmacast.domain.torrent.StremioManifest
import com.enigmacast.domain.torrent.StremioStreams
import com.enigmacast.domain.torrent.TorrentAddon
import com.enigmacast.domain.torrent.TorrentStream
import com.enigmacast.util.EnigmaLog
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Torrent is on exactly when a manifest URL is saved, whether that is a Torrentio choice or the user's own. */
enum class ScraperSource {
    NONE, CUSTOM;

    companion object {
        fun of(hasUrl: Boolean) = if (hasUrl) CUSTOM else NONE
    }
}

sealed interface ScraperStatus {
    data object None : ScraperStatus
    data object Checking : ScraperStatus
    data class Valid(val manifest: ScraperManifest) : ScraperStatus
    data class Invalid(val error: ManifestError, val code: Int = 0) : ScraperStatus
}

/**
 * The user's own Stremio addon used to find streams. Its manifest URL can carry a debrid
 * key, so it lives in the encrypted [SecretStore] and only the masked form is ever logged or shown.
 * The manifest is checked when the app starts and when a new URL is saved.
 */
@Singleton
class ScraperRepository @Inject constructor(private val secrets: SecretStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val client = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    private val _status = MutableStateFlow<ScraperStatus>(ScraperStatus.None)
    val status: StateFlow<ScraperStatus> = _status.asStateFlow()
    init {
        scope.launch {
            migrateToggle()
            rememberExistingCustom()
            check()
        }
    }

    /**
     * Older versions had an on/off switch next to the URL. A saved URL always won over it, so a
     * URL that was saved with the switch off was in use anyway: it stays and Torrent stays on.
     * Only the switch itself (and the preset it stood for) goes.
     */
    private fun migrateToggle() {
        val old = secrets.read(LEGACY_TOGGLE) ?: return
        secrets.write(LEGACY_TOGGLE, null)
        EnigmaLog.network("scraper: removed the old on/off switch (${if (old == "1") "on" else "off"}), url ${if (custom() != null) "kept" else "none"}")
    }

    private fun custom(): ScraperUrl? = secrets.read(KEY)?.let(StremioManifest::normalize)

    /** Which choice the saved URL is. A URL that is not Torrentio or Torrentio Lite is [TorrentAddon.CUSTOM]. */
    fun addon(): TorrentAddon = TorrentAddon.of(savedManifest())

    /** True when the user has saved an own address, even while a Torrentio choice is in use. */
    fun hasRememberedCustom(): Boolean = secrets.read(CUSTOM_KEY)?.let(StremioManifest::normalize) != null

    /**
     * A URL saved before these choices existed is the user's own address, so choosing
     * "own address" later can put it back without asking them to paste it again.
     */
    private fun rememberExistingCustom() {
        if (secrets.read(CUSTOM_KEY) != null) return
        val current = custom()?.manifest ?: return
        if (TorrentAddon.of(current) == TorrentAddon.CUSTOM) secrets.write(CUSTOM_KEY, current)
    }

    fun source(): ScraperSource = ScraperSource.of(custom() != null)

    /** The scraper in use (a custom one is secret: never log it; show [masked]). */
    fun url(): ScraperUrl? = custom()
    /** The custom URL, masked; null when none is saved. */
    fun masked(): String? = custom()?.let { StremioManifest.mask(it.manifest) }

    /** The saved manifest URL, for sync. Never log this; use [masked]. */
    fun savedManifest(): String? = custom()?.manifest

    private val _manifestRevision = MutableStateFlow(0)
    /** Bumped when the user saves or removes the manifest URL. Not bumped when sync writes it. */
    val manifestRevision: StateFlow<Int> = _manifestRevision.asStateFlow()

    /** Loads a Torrentio choice. The user's own address, if they saved one, is kept. */
    suspend fun usePreset(addon: TorrentAddon): ScraperStatus {
        val url = TorrentAddon.manifest(addon) ?: return status.value
        return writeActive(url, rememberAsCustom = false)
    }

    /** Makes the saved own address the one in use. No change when none was saved. */
    suspend fun activateCustom(): ScraperStatus {
        val url = secrets.read(CUSTOM_KEY)?.let(StremioManifest::normalize)?.manifest ?: return status.value
        return writeActive(url, rememberAsCustom = true)
    }

    /** Saves and checks [input] as the user's own address; an empty value removes the scraper. */
    suspend fun save(input: String): ScraperStatus = writeActive(input, rememberAsCustom = input.isNotBlank())

    private suspend fun writeActive(input: String, rememberAsCustom: Boolean): ScraperStatus {
        val before = savedManifest().orEmpty()
        if (input.isBlank()) {
            // No URL: Torrent is off. Removing the own address forgets it; removing a Torrentio choice keeps it.
            val dropCustom = TorrentAddon.of(savedManifest()) == TorrentAddon.CUSTOM
            withContext(Dispatchers.IO) {
                secrets.write(KEY, null)
                if (dropCustom) secrets.write(CUSTOM_KEY, null)
            }
            if (before.isNotEmpty()) _manifestRevision.value = _manifestRevision.value + 1
            return check()
        }
        val url = StremioManifest.normalize(input) ?: return ScraperStatus.Invalid(ManifestError.URL).also { _status.value = it }
        withContext(Dispatchers.IO) {
            secrets.write(KEY, url.manifest)
            if (rememberAsCustom) secrets.write(CUSTOM_KEY, url.manifest)
        }
        if (before != url.manifest) _manifestRevision.value = _manifestRevision.value + 1
        return check()
    }

    /**
     * Sync applied a manifest from another TV. Empty removes it (Torrent off).
     * Does not bump [manifestRevision], so this write is not uploaded again.
     */
    suspend fun replaceManifestFromSync(manifest: String) {
        val normalized = manifest.trim().takeIf { it.isNotEmpty() }?.let(StremioManifest::normalize)?.manifest
        withContext(Dispatchers.IO) {
            secrets.write(KEY, normalized)
            if (normalized != null && TorrentAddon.of(normalized) == TorrentAddon.CUSTOM) secrets.write(CUSTOM_KEY, normalized)
        }
        check()
    }

    suspend fun check(): ScraperStatus = withContext(Dispatchers.IO) {
        val url = url() ?: return@withContext ScraperStatus.None.also { _status.value = it }
        _status.value = ScraperStatus.Checking
        val result = runCatching {
            client.newCall(Request.Builder().url(StremioManifest.httpUrl(url.manifest)).header("Accept", "application/json").build()).execute().use { r ->
                if (!r.isSuccessful) return@runCatching ScraperStatus.Invalid(ManifestError.HTTP, r.code)
                StremioManifest.parse(r.body.string()).fold(
                    { ScraperStatus.Valid(it) },
                    { ScraperStatus.Invalid((it as? ManifestException)?.error ?: ManifestError.JSON) },
                )
            }
        }.getOrElse { ScraperStatus.Invalid(ManifestError.HTTP) }
        EnigmaLog.network("scraper ${StremioManifest.mask(url.manifest)}: ${result.javaClass.simpleName}")
        _status.value = result
        result
    }

    /** Streams for a movie or an episode, best first. Empty on any error. */
    suspend fun streams(imdb: String, season: Int? = null, episode: Int? = null): Result<List<TorrentStream>> = withContext(Dispatchers.IO) {
        val base = url()?.base ?: return@withContext Result.failure(IllegalStateException("no scraper"))
        val address = StremioStreams.url(base, imdb, season, episode) ?: return@withContext Result.failure(IllegalArgumentException("imdb"))
        runCatching {
            client.newCall(Request.Builder().url(StremioManifest.httpUrl(address)).header("Accept", "application/json").build()).execute().use { r ->
                if (!r.isSuccessful) error("HTTP ${r.code}")
                StremioStreams.sorted(StremioStreams.parse(r.body.string()))
            }
        }.onFailure { EnigmaLog.network("scraper streams failed: ${it.javaClass.simpleName}") }
    }

    companion object {
        private const val KEY = "torrent_scraper_manifest"
        /** The user's own address, kept while a Torrentio choice is the one in use. */
        private const val CUSTOM_KEY = "torrent_scraper_custom"
        /** The removed on/off switch (secret key name kept so it can be cleared). */
        private const val LEGACY_TOGGLE = "torrent_scraper_torrentio"
    }
}
