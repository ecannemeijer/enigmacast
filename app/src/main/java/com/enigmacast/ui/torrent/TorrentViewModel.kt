package com.enigmacast.ui.torrent

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.data.tmdb.TmdbHttp
import com.enigmacast.data.torrent.ScraperRepository
import com.enigmacast.data.torrent.ScraperStatus
import com.enigmacast.domain.model.PlayerState
import com.enigmacast.domain.player.PictureMode
import com.enigmacast.domain.resume.ResumePolicy
import com.enigmacast.domain.torrent.LastStream
import com.enigmacast.domain.torrent.TmdbEpisode
import com.enigmacast.domain.torrent.TmdbGenre
import com.enigmacast.domain.torrent.TorrentSort
import com.enigmacast.domain.torrent.TmdbSeason
import com.enigmacast.domain.torrent.TmdbTitle
import com.enigmacast.domain.torrent.TorrentKind
import com.enigmacast.domain.torrent.TorrentStream
import com.enigmacast.domain.torrent.TorrentTmdb
import com.enigmacast.playback.PlaybackOwner
import com.enigmacast.playback.TrackMenu
import com.enigmacast.playback.TrackMenus
import com.enigmacast.torrent.TorrentEngine
import com.enigmacast.torrent.TorrentStreamingService
import com.enigmacast.util.EnigmaLog
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import com.enigmacast.data.tmdb.TmdbJson
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The info page of one TMDB title; [film] grows from the card data to the full TMDB details. */
data class TorrentInfo(
    val title: TmdbTitle,
    val film: com.enigmacast.domain.films.HomeFilm,
    val loading: Boolean = false,
    val seasons: List<TmdbSeason> = emptyList(),
    val season: Int? = null,
    val episodes: List<TmdbEpisode> = emptyList(),
    val episodesLoading: Boolean = false,
    /** Continue watching: the episode Play starts at (season, episode). */
    val resumeEpisode: Pair<Int, Int>? = null,
    /** TMDB original_language (ISO 639-1), for "Original language" in automatic stream selection. */
    val originalLanguage: String? = null,
)

/** What SubSource is asked for the stream being played. */
data class TorrentSubtitleTarget(
    val title: String,
    val originalTitle: String,
    val year: Int?,
    val season: Int?,
    val episode: Int?,
    /** behaviorHints.filename (or the release line of the stream title), for release matching. */
    val fileName: String?,
) {
    /** The TMDB title, then the original title when it differs. */
    fun titles(): List<String> = listOf(title, originalTitle).map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
}

/** Automatic stream selection on the loading page / player: the step, the attempt and the stream tried. */
data class AutoProgress(
    val status: com.enigmacast.domain.torrent.smart.AutoStatus,
    val attempt: Int = 0,
    val maxAttempts: Int = 0,
    val resolution: Int? = null,
    /** "1080p · HEVC · 2.1 GB · 👤 120" of the candidate, when one is being prepared. */
    val summary: String? = null,
)

/** What the Torrent page shows on top of the grid. */
sealed interface TorrentOverlay {
    data object None : TorrentOverlay
    /** [selection]: the automatic ranking (Settings › Torrent › automatic selection on): recommended first, with details. */
    data class Streams(
        val title: TmdbTitle,
        val subtitle: String,
        val streams: List<TorrentStream>?,
        val error: Boolean,
        val resumeKey: String,
        val selection: com.enigmacast.domain.torrent.smart.SelectionResult? = null,
    ) : TorrentOverlay
    /** [logo]: the TMDB title logo (PNG), shown instead of the title text when there is one. [auto]: automatic selection status. */
    data class Loading(val title: TmdbTitle, val subtitle: String, val logo: String? = null, val auto: AutoProgress? = null) : TorrentOverlay
    /** Automatic selection found nothing that plays: Retry, Select manually or Cancel. */
    data class AutoFailed(val title: TmdbTitle, val subtitle: String, val reason: com.enigmacast.domain.torrent.smart.FailureReason?, val noStreams: Boolean) : TorrentOverlay
    /** Play on a title with a saved place and a remembered stream: resume it, start over, or pick another source. */
    data class ResumeSource(val title: TmdbTitle, val subtitle: String, val atMs: Long, val stream: TorrentStream) : TorrentOverlay
    /**
     * No playable stream is in the preferred audio language. Ask before playing another language.
     * [choices] is the button order shown (original / secondary / manual / cancel).
     */
    data class LanguageMissing(
        val title: TmdbTitle,
        val subtitle: String,
        val key: String,
        val streams: List<TorrentStream>,
        val ranking: com.enigmacast.domain.torrent.smart.SelectionResult,
        val preferred: com.enigmacast.domain.torrent.smart.StreamLanguage,
        val secondary: com.enigmacast.domain.torrent.smart.StreamLanguage,
        val choices: List<com.enigmacast.domain.torrent.smart.LanguageFallbackChoice>,
    ) : TorrentOverlay
}

@HiltViewModel
class TorrentViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val tmdb: TmdbHttp,
    private val scraper: ScraperRepository,
    val engine: TorrentEngine,
    private val owner: PlaybackOwner,
    private val settingsRepository: SettingsRepository,
    private val subtitles: com.enigmacast.data.subsource.SubSourceClient,
    private val library: com.enigmacast.data.torrent.TorrentLibrary,
    private val titleSource: com.enigmacast.data.tmdb.VodTitleSource,
    private val vodSignal: com.enigmacast.playback.VodPlaybackSignal,
    private val codecProbe: com.enigmacast.data.torrent.DeviceCodecProbe,
    private val streamHistory: com.enigmacast.data.torrent.StreamHistoryStore,
    agePins: com.enigmacast.data.profile.ProfileAgePin,
) : ViewModel() {
    val agePin = com.enigmacast.ui.profile.AgePinSession(agePins)
    private val language = Locale.getDefault().toLanguageTag()

    var kind by mutableStateOf(TorrentKind.MOVIE)
        private set
    var items by mutableStateOf<List<TmdbTitle>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
        private set
    var searchOpen by mutableStateOf(false)
        private set
    /** Grid filters (not applied to a search): genre id or null for all, and the order. */
    var genre by mutableStateOf<TmdbGenre?>(null)
        private set
    var sort by mutableStateOf(TorrentSort.POPULAR)
        private set
    /** Movies only: TMDB's now-playing list (in cinemas in this country) instead of popular/genre. */
    var nowInCinema by mutableStateOf(false)
        private set
    private val country = Locale.getDefault().country.ifBlank { "US" }
    /** The current kind's genres, or empty while loading / without TMDB. */
    var genres by mutableStateOf<List<TmdbGenre>>(emptyList())
        private set
    private val genreCache = HashMap<TorrentKind, List<TmdbGenre>>()
    private var genreJob: Job? = null
    /** Bumped when a new list replaces the grid (focus goes to its first card). */
    var listToken by mutableIntStateOf(0)
        private set
    var overlay by mutableStateOf<TorrentOverlay>(TorrentOverlay.None)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    private var page = 0
    private var totalPages = 1
    private var listJob: Job? = null
    private var searchJob: Job? = null
    private var stepJob: Job? = null
    private var loadJob: Job? = null

    val scraperReady get() = scraper.status.value is ScraperStatus.Valid

    /** HDMI passthrough setting for the torrent player (off: audio decoded to PCM). */
    @Volatile private var hdmiPassthrough = false
    @Volatile private var audioOutput = com.enigmacast.domain.player.AudioOutputMode.AUTO
    private val tunnel = com.enigmacast.playback.TunnelFallback("torrent")

    /** Playback info panel over the torrent player (setting, off by default). */
    var showDiagnostics by mutableStateOf(false)
        private set
    var diagnostics by mutableStateOf<com.enigmacast.domain.player.PlaybackDiagnostics?>(null)
        private set

    /** Codec name ("DTS", "TrueHD", …) for the one-time HDMI passthrough suggestion, null when hidden. */
    var passthroughHint by mutableStateOf<String?>(null)
        private set
    fun dismissPassthroughHint() { passthroughHint = null }
    private val hintPrefs by lazy { context.getSharedPreferences("torrent_player", Context.MODE_PRIVATE) }

    /** A surround track the TV/box decodes itself while a soundbar or receiver could: suggest passthrough once. */
    private fun onAudioFormat(mime: String?) {
        val shown = hintPrefs.getBoolean(HINT_KEY, false)
        val external = com.enigmacast.playback.ExternalAudio.connected(context, com.enigmacast.domain.player.FrameRateDefaults.television)
        // Only when the user chose "decode here": Automatic already passes through what the sink supports.
        if (audioOutput != com.enigmacast.domain.player.AudioOutputMode.OFF) return
        if (!com.enigmacast.domain.player.PassthroughHint.shouldShow(false, mime, external, shown)) return
        val codec = com.enigmacast.domain.player.PassthroughHint.codecName(mime) ?: return
        hintPrefs.edit().putBoolean(HINT_KEY, true).apply()
        EnigmaLog.player("passthrough hint shown for $codec (external audio device)")
        viewModelScope.launch {
            passthroughHint = codec
            delay(12_000)
            if (passthroughHint == codec) passthroughHint = null
        }
    }

    private val diagListener = com.enigmacast.playback.PlaybackDiagnosticsListener { mime ->
        viewModelScope.launch { onAudioFormat(mime) }
    }

    private fun updateDiagnostics(p: ExoPlayer) {
        val stats = engine.progress.value
        val v = p.videoFormat
        val a = p.audioFormat
        diagnostics = com.enigmacast.domain.player.PlaybackDiagnostics(
            downloadBps = stats.downloadBps,
            peers = stats.peers,
            seeds = stats.seeds,
            playerBufferMs = p.totalBufferedDuration,
            droppedFrames = diagListener.droppedFrames,
            videoDecoder = diagListener.videoDecoder,
            videoMime = v?.sampleMimeType,
            width = v?.width ?: 0,
            height = v?.height ?: 0,
            fps = v?.frameRate?.takeIf { it > 0f } ?: 0f,
            audioDecoder = diagListener.audioDecoder ?: if (a != null && diagListener.passthrough) "passthrough" else null,
            audioUnderruns = diagListener.audioUnderruns,
            audioOutput = diagListener.outputLabel(),
            passthrough = diagListener.passthrough,
            tunneled = diagListener.tunneled,
            audioMime = a?.sampleMimeType,
            channels = a?.channelCount?.takeIf { it > 0 } ?: 0,
            engine = engine.profile.name,
        )
    }
    /** Settings › Torrent: automatic stream selection and its preferences. */
    @Volatile private var selection = com.enigmacast.domain.torrent.smart.TorrentSelectionSettings()
    @Volatile private var cinemaSettings = com.enigmacast.domain.cinema.CinemaSettings()
    /** Settings › Appearance. The browse page reads this so a change repaints at once. */
    var browseLayout by mutableStateOf(com.enigmacast.domain.model.BrowseLayout.GRID)
        private set
    /** Intro already used in this viewing. Cleared when playback is left, not on the next episode or a retry. */
    private var cinemaIntroDone = false
    private var cinemaRun: com.enigmacast.domain.cinema.CinemaRun? = null
    private var cinemaReady: (() -> Unit)? = null
    private var cinemaFrameOverride = false
    var cinema by mutableStateOf<CinemaFace?>(null)
        private set
    var cinemaIntermission by mutableStateOf(false)
        private set
    var cinemaTheme by mutableStateOf(com.enigmacast.domain.cinema.CinemaTheme.GOLD)
        private set

    /** What the intro screen shows. The film player starts only after this goes away. */
    data class CinemaFace(
        val title: String,
        val year: String?,
        val playIntro: Boolean,
        val theme: com.enigmacast.domain.cinema.CinemaTheme,
        val showTitle: Boolean,
        val showStatus: Boolean,
        val allowSkip: Boolean,
        val sound: Boolean,
        val volume: Int,
        val curtains: Boolean,
        val fade: Boolean,
    )

    internal val cinemaOwner: PlaybackOwner get() = owner

    /** The app left the screen: a torrent still loading or being prepared is stopped like Back does. */
    private val backgroundListener: () -> Unit = { stopForBackground() }

    init {
        owner.addBackgroundListener(backgroundListener)
        reload(); loadGenres()
        viewModelScope.launch {
            settingsRepository.settings.collect {
                hdmiPassthrough = it.playback.hdmiPassthrough
                audioOutput = it.playback.audioOutput
                tunnel.wanted = it.playback.tunneledPlayback
                player?.let { p -> tunnel.apply(p) }
                showDiagnostics = it.playback.torrentDiagnostics
                if (!showDiagnostics) diagnostics = null
                selection = it.torrentSelection.sanitized()
                cinemaSettings = it.cinema.sanitized()
                browseLayout = it.browseLayout
            }
        }
    }

    fun selectKind(k: TorrentKind) {
        if (k == kind) return
        kind = k
        // Movie and series genres are different lists (ids too). Series have no cinema list.
        genre = null
        nowInCinema = false
        loadGenres()
        reload()
    }

    fun selectGenre(g: TmdbGenre?) {
        if (g == genre && !nowInCinema && sort != TorrentSort.TRENDING) return
        genre = g
        nowInCinema = false
        // Trending is TMDB's own list and has no genre filter.
        if (g != null && sort == TorrentSort.TRENDING) sort = TorrentSort.POPULAR
        reload()
    }

    fun selectSort(s: TorrentSort) {
        if (s == sort && !nowInCinema && (s != TorrentSort.TRENDING || genre == null)) return
        sort = s
        nowInCinema = false
        if (s == TorrentSort.TRENDING) genre = null
        reload()
    }

    /** Films currently in cinemas. A second press returns to the popular or genre list. */
    fun toggleNowInCinema() {
        if (kind != TorrentKind.MOVIE) return
        nowInCinema = !nowInCinema
        if (nowInCinema) genre = null
        reload()
    }

    private fun loadGenres() {
        val k = kind
        genreCache[k]?.let { genres = it; return }
        genres = emptyList()
        genreJob?.cancel()
        genreJob = viewModelScope.launch {
            val list = TorrentTmdb.parseGenres(tmdb.genres(k == TorrentKind.TV, language))
            if (list.isNotEmpty()) genreCache[k] = list
            if (kind == k) genres = list
        }
    }

    /** Bumped on every press of the search icon: the field (re)starts typing with the keyboard up. */
    var searchToken by mutableIntStateOf(0)
        private set

    fun openSearch() { searchOpen = true; searchToken++ }
    fun closeSearch() {
        searchOpen = false
        if (query.isNotEmpty()) { query = ""; reload() }
    }

    /** Typing in the search field: TMDB search after a short pause (debounce). */
    fun onQuery(value: String) {
        query = value
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(SEARCH_DEBOUNCE_MS)
            reload()
        }
    }

    private fun reload() {
        listJob?.cancel()
        page = 0; totalPages = 1
        items = emptyList()
        loadMore(reset = true)
    }

    /** The focused card is near the end: the next TMDB page. */
    fun onFocusedIndex(index: Int) {
        TorrentTmdb.nextPage(page, totalPages, index, items.size, loading) ?: return
        loadMore(reset = false)
    }

    private fun loadMore(reset: Boolean) {
        val next = page + 1
        val k = kind
        val q = query.trim()
        loading = true
        listJob = viewModelScope.launch {
            val g = genre?.id
            val s = sort
            val cinema = nowInCinema
            val body = when {
                q.length >= 2 -> tmdb.searchPage(k == TorrentKind.TV, q, next, language)
                TorrentTmdb.usesNowPlaying(k, cinema, q) -> tmdb.nowPlaying(next, language, country)
                TorrentTmdb.usesTrending(s, g, q) -> tmdb.trending(k == TorrentKind.TV, next, language)
                TorrentTmdb.needsDiscover(g, s) -> tmdb.discover(k == TorrentKind.TV, TorrentTmdb.discoverParams(k, g, s, next, language))
                else -> tmdb.popular(k == TorrentKind.TV, next, language)
            }
            val result = TorrentTmdb.parsePage(body, k)
            page = next
            totalPages = result.totalPages
            val seen = items.mapTo(HashSet()) { it.key }
            items = items + result.items.filter { seen.add(it.key) }
            loading = false
            if (reset) listToken++
            if (body == null && items.isEmpty()) message = "tmdb"
        }
    }

    /** The TMDB info page of a card (film or series); streams are only fetched from its Play. */
    var info by mutableStateOf<TorrentInfo?>(null)
        private set
    /**
     * True when [info] should cover the grid (OK, Library, Home, a similar title).
     * A carousel preview fills [info] without opening that window.
     */
    var infoPresented by mutableStateOf(false)
        private set
    /** Key of the card whose info page was opened last: focus goes back to it on the grid. */
    var focusKey by mutableStateOf<String?>(null)
        private set
    /** Bumped when the info page closes, so the grid puts focus back on [focusKey]. */
    var restoreToken by mutableIntStateOf(0)
        private set
    private var infoJob: Job? = null
    /** Info pages opened from the similar row. Back walks back to the title they were opened from. */
    private val similarBack = ArrayDeque<TmdbTitle>()

    /** OK on a card: the info page, filled in with TMDB details (runtime, genres, cast, seasons). */
    fun openTitle(title: TmdbTitle, resumeAt: Pair<Int, Int>? = null, keepReturn: Boolean = false, present: Boolean = true) {
        if (!present && infoPresented) return
        // A carousel preview of this title is already loading: OK only opens the window.
        if (info?.title?.key == title.key) {
            infoPresented = present
            if (!keepReturn) focusKey = title.key
            return
        }
        infoPresented = present
        if (!keepReturn) {
            returnOrigin = null
            similarBack.clear()
            focusKey = title.key
        }
        stepJob?.cancel()
        infoJob?.cancel()
        // A series continues at its latest saved episode (Continue watching or an earlier visit).
        val resume = resumeAt ?: if (title.kind == TorrentKind.TV) library.latestEpisode(title.id)?.let { it.season to it.episode }?.takeIf { it.first > 0 } else null
        info = TorrentInfo(title, TorrentCards.film(title), loading = true, resumeEpisode = resume)
        infoJob = viewModelScope.launch {
            val tv = title.kind == TorrentKind.TV
            val body = runCatching { if (tv) tmdb.tv(title.id, language) else tmdb.movie(title.id, language) }.getOrNull()
            val parsed = body?.let { if (tv) TmdbJson.parseTv(it, country, language) else TmdbJson.parseMovie(it, country, language) }
            val seasons = if (tv) TorrentTmdb.parseSeasons(body) else emptyList()
            val current = info?.takeIf { it.title.key == title.key } ?: return@launch
            // Opened from Library: the row has no year; TMDB fills it in (SubSource and favorites use it).
            val known = current.title.copy(year = current.title.year ?: parsed?.year)
            info = current.copy(title = known, film = TorrentCards.film(known, parsed), seasons = seasons, loading = false, originalLanguage = originalLanguageOf(body))
            val start = current.resumeEpisode?.first?.takeIf { n -> seasons.any { it.number == n } } ?: seasons.firstOrNull()?.number
            start?.let { chooseSeason(it) }
        }
    }

    /** OK on a similar title: that title's info page. Back returns to this one. */
    fun openSimilar(title: TmdbTitle) {
        val current = info?.title ?: return
        if (current.key == title.key) return
        similarBack.addLast(current)
        while (similarBack.size > 8) similarBack.removeFirst()
        openTitle(title, keepReturn = true)
    }

    /** The open info page, for "where to watch" on its actor pages to come back to. */
    fun trailOrigin(): com.enigmacast.domain.person.TrailOrigin? =
        info?.let { com.enigmacast.domain.person.TrailOrigin.Torrent(it.title, returnOrigin) }

    /**
     * Back on an info page that "where to watch" opened: the info page it was chosen from opens
     * again (here, or on the IPTV page via [onXtream]), with its actor page on top.
     * False when this page was opened any other way.
     */
    fun trailBack(onXtream: () -> Unit): Boolean {
        val current = info ?: return false
        val step = com.enigmacast.ui.person.TitleTrails.shared.back(com.enigmacast.domain.person.TitleTrail.tmdbKey(current.title)) ?: return false
        infoJob?.cancel()
        stepJob?.cancel()
        infoPresented = false
        info = null
        if (overlay is TorrentOverlay.Streams) overlay = TorrentOverlay.None
        returnOrigin = null
        when (val origin = step.origin) {
            is com.enigmacast.domain.person.TrailOrigin.Torrent -> {
                openTitle(origin.title)
                returnOrigin = origin.origin
            }
            is com.enigmacast.domain.person.TrailOrigin.Iptv -> {
                library.requestIptv(com.enigmacast.data.xtream.IptvOpenRequest(origin.source, origin.item, origin = origin.launchOrigin, detail = true))
                onXtream()
            }
        }
        return true
    }

    /** Carousel moved back to the grid: drop a preview that was never shown as a window. */
    fun dismissPreview() {
        if (infoPresented) return
        infoJob?.cancel()
        stepJob?.cancel()
        info = null
    }

    /** Back on the info page: to the title it was opened from, else the grid, on the same card. */
    fun closeInfo() {
        similarBack.removeLastOrNull()?.let { parent ->
            openTitle(parent, keepReturn = true)
            return
        }
        infoJob?.cancel()
        stepJob?.cancel()
        infoPresented = false
        info = null
        if (overlay is TorrentOverlay.Streams) overlay = TorrentOverlay.None
        // Opened from Library or Home: back there, on the same card.
        val origin = returnOrigin
        returnOrigin = null
        if (origin != null) leaveTo = origin else restoreToken++
    }

    /** Library/Home card that opened the info page; Back (from the page or its player) goes there. */
    private var returnOrigin: String? = null
    /** Set when the page should hand back to Library or Home ([TorrentDash.onLeave]). */
    var leaveTo by mutableStateOf<String?>(null)
        private set
    fun consumeLeave() { leaveTo = null }

    fun chooseSeason(number: Int) {
        val i = info ?: return
        if (i.season == number && i.episodes.isNotEmpty()) return
        info = i.copy(season = number, episodes = emptyList(), episodesLoading = true)
        infoJob = viewModelScope.launch {
            val episodes = TorrentTmdb.parseEpisodes(tmdb.season(i.title.id, number, language))
            info?.takeIf { it.title.key == i.title.key && it.season == number }?.let { info = it.copy(episodes = episodes, episodesLoading = false) }
        }
    }

    /** Play on the info page: a film's streams, or a series' chosen season from its first episode. */
    fun playInfo() {
        val i = info ?: return
        val body = body@{
            if (i.title.kind == TorrentKind.TV) {
                if (i.loading) return@body // seasons not known yet
                val resume = i.resumeEpisode?.takeIf { it.first == i.season }
                val target = resume ?: TorrentTmdb.playTarget(i.seasons, i.season, i.episodes)
                if (target == null) { message = "imdb"; return@body }
                val (s, e) = target
                searchStreams(i.title, s, e, i.episodes.firstOrNull { it.number == e }?.name)
            } else {
                searchStreams(i.title, null, null, null)
            }
        }
        if (agePin.hold(i.film.movie.certification, i.title.title, body)) return
        body()
    }

    fun chooseEpisode(episode: TmdbEpisode) {
        val i = info ?: return
        val season = i.season ?: return
        val body = { searchStreams(i.title, season, episode.number, episode.name) }
        if (agePin.hold(i.film.movie.certification, episode.name.ifBlank { i.title.title }, body)) return
        body()
    }

    private fun subtitleFor(season: Int?, episode: Int?, episodeName: String?) =
        if (season != null) "S$season E$episode" + (episodeName?.let { " · $it" } ?: "") else ""

    private fun prepareSearch(title: TmdbTitle, season: Int?, episode: Int?, episodeName: String?) {
        stepJob?.cancel()
        cancelAuto()
        streamSeason = season
        streamEpisode = episode
        streamEpisodeName = episodeName
        streamOriginalTitle = info?.takeIf { it.title.key == title.key }?.film?.movie?.originalTitle.orEmpty()
        streamLogo = info?.takeIf { it.title.key == title.key }?.film?.movie?.logoPath?.let { TmdbJson.image(it, "w500") }
        streamOriginalLanguage = info?.takeIf { it.title.key == title.key }?.originalLanguage
        streamRuntimeMs = info?.takeIf { it.title.key == title.key && season == null }?.film?.movie?.runtimeMin?.takeIf { it > 0 }?.let { it * 60_000L }
        seekOnStart = null
    }

    private fun searchStreams(title: TmdbTitle, season: Int?, episode: Int?, episodeName: String?) {
        stepJob?.cancel()
        cancelAuto()
        languageFallbackAccepted = false
        streamSeason = season
        streamEpisode = episode
        streamEpisodeName = episodeName
        streamOriginalTitle = info?.takeIf { it.title.key == title.key }?.film?.movie?.originalTitle.orEmpty()
        streamLogo = info?.takeIf { it.title.key == title.key }?.film?.movie?.logoPath?.let { TmdbJson.image(it, "w500") }
        streamOriginalLanguage = info?.takeIf { it.title.key == title.key }?.originalLanguage
        streamRuntimeMs = info?.takeIf { it.title.key == title.key && season == null }?.film?.movie?.runtimeMin?.takeIf { it > 0 }?.let { it * 60_000L }
        val subtitle = if (season != null) "S$season E$episode" + (episodeName?.let { " · $it" } ?: "") else ""
        seekOnStart = null
        // A saved place and the stream it was played with: offer that stream first.
        val row = com.enigmacast.domain.torrent.TorrentLibraryRows.resumeRow(title, season, episode, episodeName, 0, 0, 0)
        val saved = library.resume(row.kind, row.id)?.positionMs ?: 0L
        val remembered = lastStreams.getString(LastStream.key(row.kind, row.id), null)?.let(LastStream::decode)
        if (remembered != null && saved >= ResumePolicy.MIN_RESUME_MS) {
            // Continue-watching replays the stream saved last time. When that stream is not in
            // the preferred audio language, do not offer it: select again, still at the saved place.
            if (com.enigmacast.domain.torrent.smart.LanguageFallback.rememberedConflicts(remembered, selection, streamOriginalLanguage)) {
                seekOnStart = saved
                EnigmaLog.smart("smart: remembered stream is not in the preferred language, selecting again")
            } else {
                overlay = TorrentOverlay.ResumeSource(title, subtitle, saved, remembered)
                return
            }
        }
        openStreams(title, season, episode, subtitle)
    }

    /** Automatic selection on: the best stream starts by itself; off: the streams list, as before. */
    private fun openStreams(title: TmdbTitle, season: Int?, episode: Int?, subtitle: String) {
        if (selection.autoSelect) openAuto(title, season, episode, subtitle) else openStreamList(title, season, episode, subtitle)
    }

    /** Info page "Choose stream": the streams list even with automatic selection on. */
    fun chooseStreamManually() {
        val i = info ?: return
        if (i.title.kind == TorrentKind.TV) {
            if (i.loading) return
            val resume = i.resumeEpisode?.takeIf { it.first == i.season }
            val (s, e) = resume ?: TorrentTmdb.playTarget(i.seasons, i.season, i.episodes) ?: run { message = "imdb"; return }
            prepareSearch(i.title, s, e, i.episodes.firstOrNull { it.number == e }?.name)
            openStreamList(i.title, s, e, subtitleFor(s, e, i.episodes.firstOrNull { it.number == e }?.name))
        } else {
            prepareSearch(i.title, null, null, null)
            openStreamList(i.title, null, null, "")
        }
    }

    val autoSelectEnabled: Boolean get() = selection.autoSelect

    /** The answer on the resume-source dialog: 0 resume, 1 start over, 2 another source. */
    fun answerResumeSource(choice: Int) {
        val o = overlay as? TorrentOverlay.ResumeSource ?: return
        when (choice) {
            0 -> { seekOnStart = o.atMs; startStream(o.title, o.subtitle, o.stream, null, "") }
            1 -> {
                resumeRowFor(o.title)?.let { library.clearResume(it.kind, it.id) }
                seekOnStart = null
                startStream(o.title, o.subtitle, o.stream, null, "")
            }
            else -> { seekOnStart = o.atMs; openStreamList(o.title, streamSeason, streamEpisode, o.subtitle) }
        }
    }

    private fun resumeRowFor(title: TmdbTitle) =
        com.enigmacast.domain.torrent.TorrentLibraryRows.resumeRow(title, streamSeason, streamEpisode, streamEpisodeName, 0, 0, 0)

    /** The streams of a title (the dialog opens at once, loading, while the IMDb id is looked up). */
    private fun openStreamList(title: TmdbTitle, season: Int?, episode: Int?, subtitle: String) {
        stepJob?.cancel()
        overlay = TorrentOverlay.Streams(title, subtitle, null, false, "")
        stepJob = viewModelScope.launch {
            val imdb = TorrentTmdb.parseImdb(tmdb.externalIds(title.kind == TorrentKind.TV, title.id))
            if (imdb == null) { overlay = TorrentOverlay.None; message = "imdb"; return@launch }
            loadStreams(title, imdb, season, episode, subtitle)
        }
    }

    private suspend fun loadStreams(title: TmdbTitle, imdb: String, season: Int?, episode: Int?, subtitle: String) {
        val key = if (season != null) "$imdb:$season:$episode" else imdb
        overlay = TorrentOverlay.Streams(title, subtitle, null, false, key)
        val result = scraper.streams(imdb, season, episode)
        val streams = result.getOrNull()
        // Automatic selection on: the list shows the recommended stream first, with its details.
        val ranking = if (selection.autoSelect && streams != null) rank(title, streams) else null
        overlay = TorrentOverlay.Streams(title, subtitle, streams, result.isFailure, key, ranking)
    }

    fun dismissOverlay() {
        stepJob?.cancel()
        cancelAuto()
        // Back from the streams returns to the info page (still open underneath).
        overlay = TorrentOverlay.None
    }

    fun dismissMessage() { message = null }

    // ---- Playback ----

    var playing by mutableStateOf<String?>(null)
        private set
    var playerState by mutableStateOf(PlayerState(filePlayback = true))
        private set
    var tracks by mutableStateOf(TrackMenu())
        private set
    var pictureMode by mutableStateOf(PictureMode.AUTO)
        private set
    var audioDelayMs by mutableIntStateOf(0)
        private set
    var subtitleDelayMs by mutableIntStateOf(0)
        private set
    var resumeAsk by mutableStateOf<Long?>(null)
        private set
    var playError by mutableStateOf<String?>(null)
        private set
    var sessionBytes by mutableLongStateOf(0L)
        private set
    private val sessionCounter = com.enigmacast.playback.SessionBytesCounter { bytes ->
        viewModelScope.launch { sessionBytes = bytes }
    }
    private var player: ExoPlayer? = null
    private var resumeKey: String? = null
    private var tickJob: Job? = null
    private val audioSync = com.enigmacast.playback.AudioSyncOffsets()
    private val subtitleSync = com.enigmacast.playback.SubtitleSyncOffset()
    private val resumes = context.getSharedPreferences("torrent_resume", Context.MODE_PRIVATE)
    /** Last stream per title/episode (info hash, file index, trackers; no links, no keys). Private to the app. */
    private val lastStreams = context.getSharedPreferences("torrent_last_stream", Context.MODE_PRIVATE)
    /** Set by Resume / another source: the player seeks here when ready instead of asking. */
    private var seekOnStart: Long? = null
    private var playingTitle: TmdbTitle? = null
    private var playingSubtitle = ""
    /** The OSD title: "Title (year)" or "Title · S1E2 · Episode". */
    var osdTitle by mutableStateOf("")
        private set
    /** The OSD title block (TMDB logo, episode code and name, plot). */
    var osdInfo by mutableStateOf<com.enigmacast.domain.player.VodTitleInfo?>(null)
        private set
    private var osdInfoJob: Job? = null

    // ---- Subtitles: the IPTV player's SubSource flow (XtreamViewModel) ----
    var cues by mutableStateOf<List<androidx.media3.common.text.Cue>>(emptyList())
        private set
    private var streamSeason: Int? = null
    private var streamEpisode: Int? = null
    private var streamOriginalTitle = ""
    private var streamOriginalLanguage: String? = null
    private var streamRuntimeMs: Long? = null
    private var streamEpisodeName: String? = null
    private var streamLogo: String? = null
    /** What is playing, for Continue watching: the title and its episode. */
    private var resumeTarget: com.enigmacast.data.db.IptvResumeRow? = null
    private var subtitleTarget: TorrentSubtitleTarget? = null
    @Volatile private var mediaUrl = ""
    /** Playback setting at start: unknown-language text tracks are selected when this is on. */
    private var playbackSubtitles = true
    private var externalHits = emptyList<com.enigmacast.domain.subsource.SubSourceHit>()
    private var selectedExternalId: Long? = null
    private var pendingEmbeddedId: String? = null
    private var holdAutoText = false
    private var subtitleJob: Job? = null
    private var downloadJob: Job? = null

    /** OK on a stream: direct (debrid/http) links play at once, torrents go through the loading page. */
    fun chooseStream(stream: TorrentStream) {
        val o = overlay as? TorrentOverlay.Streams ?: return
        cancelAuto()
        startStream(o.title, o.subtitle, stream, o.streams, o.resumeKey)
    }

    /** The title block: what the info page already knows at once, TMDB's episode plot/logo when it answers. */
    private fun loadOsdInfo(title: TmdbTitle) {
        osdInfoJob?.cancel()
        val page = info?.takeIf { it.title.key == title.key }
        val tv = title.kind == TorrentKind.TV
        val known = page?.takeIf { tv && it.season == streamSeason }?.episodes?.firstOrNull { it.number == streamEpisode }
        val base = com.enigmacast.domain.player.VodTitleInfo(
            title = title.title,
            logoUrl = streamLogo,
            season = streamSeason,
            episode = streamEpisode,
            episodeName = com.enigmacast.domain.player.VodTitleCard.preferEpisodeName(known?.name, streamEpisodeName.orEmpty(), streamEpisode),
            overview = com.enigmacast.domain.player.VodTitleCard.overview(if (tv) known?.overview else page?.film?.movie?.overview),
        )
        osdInfo = base
        if (base.logoUrl != null && base.overview.isNotBlank()) return
        osdInfoJob = viewModelScope.launch {
            val full = titleSource.tmdb(tv, title.id, base, logoUrl = base.logoUrl)
            if (playingTitle?.key == title.key && streamEpisode == base.episode) osdInfo = full
        }
    }

    /**
     * Plays [stream]. [streams] is the list it was picked from (null for the remembered stream:
     * when that fails, the scraper's list opens instead).
     */
    private fun startStream(title: TmdbTitle, subtitle: String, stream: TorrentStream, streams: List<TorrentStream>?, legacyKey: String) {
        val o = TorrentOverlay.Streams(title, subtitle, streams, false, legacyKey, (overlay as? TorrentOverlay.Streams)?.selection)
        // Settings › Torrent › Wi-Fi only: no torrent on mobile data (direct links still play).
        if (selection.wifiOnly && stream.url == null && !codecProbe.unmeteredNetwork()) {
            overlay = o
            message = "wifi"
            return
        }
        activeMeta = com.enigmacast.domain.torrent.smart.StreamMetadataParser.parse(stream, streamRuntimeMs)
        activeAuto = false
        activeAttempt = 0
        val rememberKey = setPlaying(title, subtitle, stream, o.resumeKey)
        startPrepared(o, stream, rememberKey)
    }

    /** What plays now: title, OSD texts, resume and SubSource targets. Returns the key the stream is remembered under. */
    private fun setPlaying(title: TmdbTitle, subtitle: String, stream: TorrentStream, legacyKey: String): String? {
        val o = TorrentOverlay.Streams(title, subtitle, null, false, legacyKey)
        playingTitle = title
        playingStream = stream
        playingSubtitle = subtitle
        osdTitle = com.enigmacast.domain.player.VodOsdKeys.title(title.title, title.year, streamSeason, streamEpisode, streamEpisodeName)
        loadOsdInfo(title)
        resumeKey = o.resumeKey
        resumeTarget = com.enigmacast.domain.torrent.TorrentLibraryRows.resumeRow(o.title, streamSeason, streamEpisode, streamEpisodeName, 0, 0, 0)
        // Weekly viewing page: remember which film or series episode is open.
        run {
            val target = resumeTarget
            val origin = if (stream.isTorrent) com.enigmacast.domain.diary.VodOrigin.TORRENT else com.enigmacast.domain.diary.VodOrigin.ADDON
            if (target != null) {
                vodSignal.setItem(
                    if (target.kind == "e") {
                        val sid = target.seriesId ?: o.title.id.toString()
                        com.enigmacast.domain.diary.VodNow(
                            key = com.enigmacast.domain.diary.VodDiary.seriesKey(target.source, sid),
                            title = target.seriesTitle ?: o.title.title,
                            kind = com.enigmacast.domain.diary.VodKind.SERIES,
                            origin = origin,
                            episodeId = target.id,
                            poster = target.poster,
                        )
                    } else {
                        com.enigmacast.domain.diary.VodNow(
                            key = com.enigmacast.domain.diary.VodDiary.filmKey(target.source, target.id),
                            title = o.title.title,
                            kind = com.enigmacast.domain.diary.VodKind.FILM,
                            origin = origin,
                            poster = target.poster,
                        )
                    },
                )
            }
        }
        val rememberKey = resumeTarget?.let { LastStream.key(it.kind, it.id) }
        // SubSource: TMDB title and year, season/episode, and the file name for the release.
        seriesKey = streamSeason?.let { com.enigmacast.domain.player.SeriesSubtitles.torrentKey("tv", o.title.id.toString()) }
        subtitleTarget = TorrentSubtitleTarget(
            title = o.title.title,
            originalTitle = streamOriginalTitle,
            year = o.title.year,
            season = streamSeason,
            episode = streamEpisode,
            fileName = stream.filename ?: stream.title.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() },
        )
        return rememberKey
    }

    private fun startPrepared(o: TorrentOverlay.Streams, stream: TorrentStream, rememberKey: String?) {
        if (holdForCinema(o.title)) startPreparedNow(o, stream, rememberKey, holdPlay = true)
        else startPreparedNow(o, stream, rememberKey, holdPlay = false)
    }

    private fun holdForCinema(title: TmdbTitle): Boolean {
        if (cinemaRun != null) return false
        val content = if (title.kind == TorrentKind.TV) com.enigmacast.domain.cinema.CinemaContent.TORRENT_SERIES else com.enigmacast.domain.cinema.CinemaContent.TORRENT_MOVIE
        val resuming = (seekOnStart ?: 0L) >= ResumePolicy.MIN_RESUME_MS
        val settings = cinemaSettings
        val show = com.enigmacast.domain.cinema.CinemaPolicy.wantsIntro(settings, content, resuming, cinemaIntroDone)
        val series = content == com.enigmacast.domain.cinema.CinemaContent.TORRENT_SERIES
        if (!show) {
            if (series && com.enigmacast.domain.cinema.CinemaPolicy.applies(settings, content) && settings.introOncePerSeriesSession && resuming && settings.skipIntroWhenResuming) {
                cinemaIntroDone = true
            }
            return false
        }
        cinemaIntroDone = true
        cinemaRun = com.enigmacast.domain.cinema.CinemaRun.reduce(com.enigmacast.domain.cinema.CinemaRun(), com.enigmacast.domain.cinema.CinemaEvent.Start)
        cinemaTheme = settings.theme
        cinema = CinemaFace(
            title.title, title.year?.takeIf { it > 0 }?.toString(), true, settings.theme,
            settings.showTitle, settings.showStatus, settings.allowSkip, settings.introSound, settings.introVolume,
            settings.animatedCurtains, settings.fadeTransition,
        )
        return true
    }

    private fun cinemaReadyToPlay(play: () -> Unit) {
        cinemaReady = play
        val current = cinemaRun ?: return
        val next = com.enigmacast.domain.cinema.CinemaRun.reduce(current, com.enigmacast.domain.cinema.CinemaEvent.ContentReady)
        cinemaRun = next
        if (next.step == com.enigmacast.domain.cinema.CinemaStep.HandedOff) handoffCinema()
    }

    fun finishCinemaIntro() {
        val current = cinemaRun ?: return
        val next = com.enigmacast.domain.cinema.CinemaRun.reduce(current, com.enigmacast.domain.cinema.CinemaEvent.IntroEnded)
        cinemaRun = next
        cinema = cinema?.copy(playIntro = false)
        if (next.step == com.enigmacast.domain.cinema.CinemaStep.HandedOff) handoffCinema()
    }

    fun cancelCinema() {
        cinemaIntroDone = false
        cinema = null
        cinemaRun = null
        cinemaReady = null
        com.enigmacast.ui.cinema.CinemaIntroBridge.requestStop()
        cancelLoading()
    }

    private fun handoffCinema() {
        val play = cinemaReady
        cinema = null
        cinemaRun = null
        cinemaReady = null
        com.enigmacast.ui.cinema.CinemaIntroBridge.requestStop()
        if (cinemaSettings.matchFrameRate && com.enigmacast.playback.AutoFrameRate.mode == com.enigmacast.domain.model.AutoFrameRateMode.OFF) {
            com.enigmacast.playback.AutoFrameRate.mode = com.enigmacast.domain.model.AutoFrameRateMode.START
            cinemaFrameOverride = true
        }
        cinemaIntermission = cinemaSettings.intermissionOnPause
        play?.invoke()
    }

    private fun dismissCinema() {
        cinema = null
        cinemaRun = null
        cinemaReady = null
        com.enigmacast.ui.cinema.CinemaIntroBridge.requestStop()
    }

    private fun startPreparedNow(o: TorrentOverlay.Streams, stream: TorrentStream, rememberKey: String?, holdPlay: Boolean) {
        val url = stream.url
        if (url != null) {
            overlay = TorrentOverlay.None
            if (holdPlay) cinemaReadyToPlay { play(url, o.title.title) } else play(url, o.title.title)
            return
        }
        overlay = TorrentOverlay.Loading(o.title, o.subtitle, streamLogo)
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            TorrentStreamingService.start(context)
            // A resume buffers from the saved place (its share of the file), not from the start.
            val resumeAt = seekOnStart?.takeIf { it >= ResumePolicy.MIN_RESUME_MS } ?: 0L
            val savedDuration = resumeTarget?.let { t -> library.resume(t.kind, t.id)?.durationMs } ?: 0L
            val local = runCatching { engine.open(stream, resumeAt, savedDuration) }
            if (overlay !is TorrentOverlay.Loading) return@launch
            local.onSuccess {
                // Remembered for the next resume of this title/episode (torrents only, never a link).
                rememberKey?.let { k -> LastStream.encode(stream)?.let { v -> lastStreams.edit().putString(k, v).apply() } }
                overlay = TorrentOverlay.None
                if (holdPlay) cinemaReadyToPlay { play(it, o.title.title) } else play(it, o.title.title)
            }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) return@onFailure
                    if (holdPlay) dismissCinema()
                    TorrentStreamingService.stop(context)
                    if (it is com.enigmacast.torrent.TorrentUnavailableException) {
                        overlay = TorrentOverlay.Streams(o.title, o.subtitle, o.streams, false, o.resumeKey)
                        message = "engine:${it.abi}"
                    } else if (o.streams == null) {
                        // The remembered stream is gone: the scraper's list (or the automatic choice), still resuming at the saved place.
                        rememberKey?.let { k -> lastStreams.edit().remove(k).apply() }
                        openStreams(o.title, streamSeason, streamEpisode, o.subtitle)
                    } else {
                        overlay = o
                        message = "torrent"
                    }
                }
        }
        viewModelScope.launch {
            while (overlay is TorrentOverlay.Loading) { delay(1000) }
        }
    }

    /** Back on the loading page: cancels and removes the torrent. */
    fun cancelLoading() {
        cancelAuto()
        loadJob?.cancel()
        // The next episode's streams may still be looked up.
        stepJob?.cancel()
        overlay = TorrentOverlay.None
        engine.stop()
        TorrentStreamingService.stop(context)
    }

    @OptIn(UnstableApi::class)
    fun player(): ExoPlayer = player ?: run {
        // Long read timeout: the local server waits for pieces that are still downloading.
        val http = DefaultHttpDataSource.Factory().setReadTimeoutMs(70_000).setConnectTimeoutMs(10_000).setAllowCrossProtocolRedirects(true)
        val selector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context)
        // Text stays selected with subtitles off (only hidden): see SubtitleSafety.
        selector.parameters = selector.buildUponParameters()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setSelectUndeterminedTextLanguage(true)
            .build()
        EnigmaLog.subs("torrent player created")
        val softwareAudio = com.enigmacast.playback.SoftwareAudio("torrent")
        ExoPlayer.Builder(context)
            // Read-ahead capped to the heap: Media3's default (~144 MB) does not fit many TV boxes.
            .setLoadControl(com.enigmacast.playback.PlayerBuffers.torrent(context) { durationMs ->
                // Direct links in the torrent screen have no torrent file size.
                if (mediaUrl.startsWith("http://127.0.0.1:") ) engine.estimatedBitrateBps(durationMs) else 0L
            })
            .setRenderersFactory(com.enigmacast.ui.xtream.IptvRenderersFactory(context, audioSync, subtitleSync, audio = softwareAudio, audioOutput = { audioOutput }) { hdmiPassthrough })
            .setTrackSelector(selector)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http)))
            .build().also { p ->
                p.addAnalyticsListener(sessionCounter)
                diagListener.reset()
                p.addAnalyticsListener(diagListener)
                tunnel.apply(p)
                p.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_BUFFERING && playerState.playbackState == "READY") {
                            // A stall while playing: what the player had and the last read that had to wait.
                            EnigmaLog.player(
                                "torrent player BUFFERING at ${p.currentPosition / 1000}s, buffered ${p.totalBufferedDuration} ms " +
                                    "(to ${p.bufferedPosition / 1000}s), loading ${p.isLoading}, last wait ${engine.lastWait ?: "none"}",
                            )
                        }
                        // The end of an episode starts the next one; the screen never sees "ENDED"
                        // then (which closes the player).
                        val advancing = state == Player.STATE_ENDED && advanceAtEnd()
                        playerState = playerState.copy(playbackState = when (state) {
                            Player.STATE_BUFFERING -> "BUFFERING"; Player.STATE_READY -> "READY"
                            Player.STATE_ENDED -> if (advancing) "BUFFERING" else "ENDED"; else -> "IDLE"
                        })
                        if (state == Player.STATE_READY) {
                            offerResume()
                            // The file can become seekable only once it is ready: apply the
                            // series' subtitle then, if the first track list came too early.
                            if (selectedExternalId == null && !holdAutoText) applyRememberedSubtitles(p)
                        }
                        if (state == Player.STATE_BUFFERING && playerState.playbackState == "BUFFERING" && autoRun != null) {
                            EnigmaLog.smart("smart buffering at ${p.currentPosition / 1000}s")
                        }
                    }
                    override fun onIsPlayingChanged(isPlaying: Boolean) { playerState = playerState.copy(playing = isPlaying); vodSignal.setPlaying(isPlaying) }
                    override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                        playerState = playerState.copy(videoWidth = size.width, videoHeight = size.height, pixelRatio = size.pixelWidthHeightRatio)
                    }
                    override fun onTracksChanged(t: androidx.media3.common.Tracks) {
                        val pending = pendingEmbeddedId
                        pendingEmbeddedId = null
                        if (pending != null) {
                            holdAutoText = true
                            applyEmbeddedSubtitles(p, pending)
                            holdAutoText = false
                        } else if (selectedExternalId == null && !holdAutoText && t.groups.isNotEmpty()) {
                            applyRememberedSubtitles(p)
                        }
                        publishTracks(p)
                    }
                    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                        if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                            EnigmaLog.subs("torrent position ${old.positionMs}ms -> ${new.positionMs}ms (reason $reason)")
                        }
                    }
                    override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                        EnigmaLog.subs("torrent timeline: dur=${p.duration}ms seekable=${p.isCurrentMediaItemSeekable} (reason $reason)")
                        if (p.isCurrentMediaItemSeekable && selectedExternalId == null && !holdAutoText) applyRememberedSubtitles(p)
                    }
                    override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                        val textOn = !p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
                        if (externalCues == null && selectedExternalId == null) cues = if (textOn && !subtitlesHidden) cueGroup.cues else emptyList()
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        // The device cannot play this audio: FFmpeg, same position.
                        // Tunneling failed: retry without it first (not a software-audio problem).
                        if (tunnel.recover(error, p)) return
                        if (softwareAudio.recover(error, p)) return
                        EnigmaLog.networkError("torrent playback: ${error.errorCodeName}")
                        // Broken off in the last seconds: the episode ended.
                        if (com.enigmacast.domain.player.UpNext.errorIsEnd(playerState.durationMs, playerState.positionMs) && advanceAtEnd()) {
                            playerState = playerState.copy(playbackState = "BUFFERING")
                            return
                        }
                        // Automatic selection: another stream instead of an error on a black screen.
                        if (autoRun != null) {
                            autoFail(playerFailure(error))
                            return
                        }
                        playError = error.errorCodeName
                    }
                })
                player = p
            }
    }

    private var resumeOffered = false
    /** The first embedded subtitle was picked for this file (or there was none to pick). */
    private var autoTextDone = false
    /** The playing episode's series and its remembered subtitle choice (see SeriesSubtitles). */
    private var seriesKey: String? = null
    private var seriesPref: com.enigmacast.domain.player.LiveSubtitles? = null
    /** The series [seriesPref] belongs to, so the next episode keeps it before settings are written. */
    private var seriesPrefKey: String? = null
    private var seriesPrefApplied = false
    /** Audio language for this series on this device. Null until the viewer picks a track. */
    private var seriesAudioLanguage: String? = null
    private var seriesAudioKey: String? = null
    private var seriesAudioApplied = false

    private fun play(url: String, title: String) {
        // The info page closes once playback starts; Back from the player lands on the grid card.
        infoJob?.cancel()
        info?.let { playSeasons = it.seasons }
        infoPresented = false
        info = null
        // One player at a time: Enigma2 and IPTV stop (and free the decoder) first.
        owner.register(PlaybackOwner.Owner.TORRENT) { stopPlayback() }
        owner.claim(PlaybackOwner.Owner.TORRENT)
        playError = null
        manualAudioDone = false
        resumeOffered = false
        autoTextDone = false
        nextDismissed = false
        playing = title
        if (mediaUrl != url) sessionCounter.reset()
        playerState = PlayerState(filePlayback = true)
        clearExternalSubtitles()
        cues = emptyList()
        mediaUrl = url
        val target = subtitleTarget
        viewModelScope.launch {
            val pb = settingsRepository.current().playback
            audioSync.set(pb.audioDelayPcmMs, pb.audioDelayPassthroughMs)
            audioDelayMs = pb.audioDelayPcmMs
            subtitleSync.set(pb.subtitleDelayMs); subtitleDelayMs = pb.subtitleDelayMs
            // Subtitles on/off from Settings › Playback, as in the IPTV player.
            playbackSubtitles = pb.subtitlesEnabled
            if (playing != title || mediaUrl != url) return@launch
            player().apply {
                // The screen may have created the player before the setting was read.
                val sel = selection
                // Settings › Torrent › automatic subtitles: its two languages first.
                val preferred = (if (sel.autoSelect && sel.autoSubtitles) listOfNotNull(sel.subtitlePrimary.code, sel.subtitleSecondary.code) else emptyList()) +
                    com.enigmacast.ui.xtream.preferredTextLanguages(settingsRepository.current().iptvSubtitleLanguages)
                val audioTags = com.enigmacast.domain.torrent.smart.LanguageCodes.playerTags(
                    sel.audioPrimary.resolve(streamOriginalLanguage),
                    sel.audioSecondary.resolve(streamOriginalLanguage),
                )
                val key = seriesKey
                val audioRemembered = key?.let { settingsRepository.current().seriesAudio[it] }?.takeIf { it.isNotBlank() }
                seriesAudioLanguage = when {
                    key == null -> null
                    seriesAudioKey == key && !seriesAudioLanguage.isNullOrBlank() -> seriesAudioLanguage
                    else -> audioRemembered
                }
                seriesAudioKey = key
                seriesAudioApplied = false
                val audioOrder = listOfNotNull(seriesAudioLanguage).plus(audioTags).distinct()
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setPreferredTextLanguages(*preferred.toTypedArray())
                    .setSelectUndeterminedTextLanguage(true)
                    .apply { if (audioOrder.isNotEmpty()) setPreferredAudioLanguages(*audioOrder.toTypedArray()) }
                    .build()
                val remember = key != null && (!sel.autoSelect || sel.rememberSubtitles)
                val stored = key?.takeIf { remember }?.let { settingsRepository.current().seriesSubtitles[it] }
                // The choice made on the previous episode is kept when the settings write is still on its way.
                seriesPref = when {
                    !remember -> null
                    // The choice just made on this series beats a settings write that has not landed yet.
                    seriesPrefKey == key && seriesPref != null -> seriesPref
                    else -> stored
                }
                seriesPrefKey = key
                seriesPrefApplied = false
                val onByDefault = if (sel.autoSelect && sel.autoSubtitles) sel.subtitlesOnByDefault else playbackSubtitles
                subtitlesHidden = seriesPref?.let { it.mode == com.enigmacast.domain.player.LiveSubtitles.Mode.OFF } ?: !onByDefault
                seriesPref?.takeIf { it.mode == com.enigmacast.domain.player.LiveSubtitles.Mode.ON && it.language.isNotBlank() }?.let { pref ->
                    trackSelectionParameters = trackSelectionParameters.buildUpon()
                        .setPreferredTextLanguages(*(listOf(pref.language) + preferred).distinct().toTypedArray()).build()
                }
                lastDurationMs = 0L
                guardJob?.cancel()
                EnigmaLog.subs("torrent setMediaItem+prepare (new item) at ${seekOnStart ?: 0}ms, preferred ${preferred.ifEmpty { listOf("-") }.joinToString()}")
                // Resume / another source: straight to the saved place, no question.
                val start = seekOnStart?.takeIf { it >= ResumePolicy.MIN_RESUME_MS }
                if (start != null) setMediaItem(mediaItem(url, null), start) else setMediaItem(mediaItem(url, null))
                prepare()
                playWhenReady = true
            }
            if (target != null) loadExternalSubtitles(target, url)
        }
        tickJob?.cancel()
        tickJob = viewModelScope.launch {
            var n = 0
            while (true) {
                delay(500)
                val p = player ?: break
                val position = p.currentPosition
                if (p.duration != C.TIME_UNSET && p.duration > 0) lastDurationMs = p.duration
                val duration = com.enigmacast.playback.SubtitleSafety.durationFor(p.duration, lastDurationMs)
                val buffered = bufferedMs(position, duration, p.bufferedPosition)
                if (player !== p) break
                playerState = playerState.copy(positionMs = position, durationMs = duration, bufferedPositionMs = buffered)
                autoTick(p)
                // Stuck with nothing playable and not loading (the read-ahead full of one track):
                // reload at the position, which empties the buffer. A read waiting for pieces is
                // still loading and is left alone.
                val buffering = p.playbackState == Player.STATE_BUFFERING && p.playWhenReady
                if (starved.update(buffering, p.isLoading, p.totalBufferedDuration, android.os.SystemClock.elapsedRealtime())) {
                    EnigmaLog.player("torrent player starved at ${position / 1000}s (${p.totalBufferedDuration} ms buffered, not loading): reload")
                    // Only a seekable file: on one without an index this seek would restart it at 0.
                    if (p.isCurrentMediaItemSeekable) p.seekTo(position)
                    else EnigmaLog.subs("torrent starved at ${position}ms but not seekable: no reload seek")
                }
                if (showDiagnostics && n % 2 == 1) {
                    // Panel on: fresh peer/speed numbers every second (otherwise every 5 s).
                    if (n % 10 != 9) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { engine.refreshStats() }
                    if (player === p) updateDiagnostics(p)
                }
                if (++n % 10 == 0) {
                    saveResume()
                    engine.setDuration(p.duration)
                    // A synchronous call into libtorrent: never on the main thread.
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { engine.refreshStats() }
                }
            }
        }
    }

    /**
     * How far playback can go without waiting: the verified torrent data contiguous from the
     * playing byte (position share of the file), as time; ExoPlayer's own buffer when more or
     * when the engine has no file (a debrid link).
     */
    private suspend fun bufferedMs(position: Long, duration: Long, exoBuffered: Long): Long = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        bufferedMsBlocking(position, duration, exoBuffered)
    }

    private fun bufferedMsBlocking(position: Long, duration: Long, exoBuffered: Long): Long {
        val size = engine.fileSize()
        if (size <= 0 || duration <= 0) return exoBuffered
        val pos = (size.toDouble() * position.coerceIn(0, duration) / duration).toLong()
        val end = engine.contiguousEnd(pos) ?: return exoBuffered
        return maxOf(exoBuffered, com.enigmacast.domain.torrent.StreamWindow.bytesToMs(end, size, duration)).coerceAtMost(duration)
    }

    private fun offerResume() {
        if (resumeOffered) return
        resumeOffered = true
        // Already started at the saved place (Resume / another source).
        if (seekOnStart != null) { seekOnStart = null; return }
        val target = resumeTarget
        // The user database first; positions saved before Continue watching existed are keyed by IMDb id.
        val saved = target?.let { library.resume(it.kind, it.id)?.positionMs }
            ?: resumeKey?.let { resumes.getLong(it, 0L) } ?: return
        if (saved >= ResumePolicy.MIN_RESUME_MS) { player?.playWhenReady = false; resumeAsk = saved }
    }

    fun answerResume(resume: Boolean) {
        val at = resumeAsk ?: return
        resumeAsk = null
        // From the beginning: the old place is forgotten (as for recordings).
        if (!resume) resumeTarget?.let { t -> library.clearResume(t.kind, t.id); resumeKey?.let { k -> resumes.edit().remove(k).apply() } }
        player?.let { if (resume) it.seekTo(at); it.playWhenReady = true }
    }

    private fun saveResume() {
        val p = player ?: return
        val pos = p.currentPosition
        val dur = p.duration.coerceAtLeast(0)
        val action = com.enigmacast.domain.torrent.TorrentLibraryRows.saveAction(resumeOffered, resumeAsk != null, pos, dur)
        if (action == com.enigmacast.domain.torrent.ResumeSave.NONE) return
        // A position from before Continue watching (preferences, by IMDb id) moves into the user database.
        resumeKey?.takeIf { it.isNotBlank() && resumes.contains(it) }?.let { legacy -> resumes.edit().remove(legacy).apply() }
        // The key is the title (TMDB id, season/episode), so any stream of it resumes here.
        val target = resumeTarget ?: return
        // The film's or episode's own history (bars and check marks on cards and the info page),
        // kept apart from Continue watching (which a watched film leaves).
        library.recordHistory(target.kind, target.id, target.seriesId, pos, dur)
        if (action == com.enigmacast.domain.torrent.ResumeSave.KEEP) {
            library.saveResume(target.copy(positionMs = pos, durationMs = dur, updatedMs = System.currentTimeMillis()))
        } else if (target.kind == "e") {
            finishEpisode(target, pos, dur)
        } else if (library.resume(target.kind, target.id) != null) {
            library.clearResume(target.kind, target.id)
        }
    }

    /** Watch history per episode (key: source/kind/id), for the bars on the episode cards. */
    val history: kotlinx.coroutines.flow.StateFlow<Map<String, com.enigmacast.data.db.EpisodeHistoryRow>> get() = library.history

    fun historyOf(tvId: Int, season: Int?, episode: Int, map: Map<String, com.enigmacast.data.db.EpisodeHistoryRow>): com.enigmacast.data.db.EpisodeHistoryRow? =
        map[com.enigmacast.data.xtream.IptvLibrary.key(com.enigmacast.domain.torrent.TorrentLibraryRows.SOURCE, "e", com.enigmacast.domain.torrent.TorrentLibraryRows.resumeId(tvId, season ?: 0, episode))]

    /** A film's bar and check mark (grid card, info page): its history, else its saved place. */
    fun filmWatch(title: TmdbTitle, map: Map<String, com.enigmacast.data.db.EpisodeHistoryRow>): com.enigmacast.data.db.EpisodeHistoryRow? {
        if (title.kind != TorrentKind.MOVIE) return null
        val id = com.enigmacast.domain.torrent.TorrentLibraryRows.resumeId(title.id, null, null)
        return com.enigmacast.domain.resume.FilmWatch.row(
            map[com.enigmacast.data.xtream.IptvLibrary.key(com.enigmacast.domain.torrent.TorrentLibraryRows.SOURCE, "m", id)],
            library.resume("m", id),
        )
    }

    /** Seasons of the playing series (from its info page), for the next episode after a watched one. */
    private var playSeasons: List<TmdbSeason> = emptyList()

    /** A watched episode: the series card moves to the next episode, or goes after the very last. */
    private fun finishEpisode(target: com.enigmacast.data.db.IptvResumeRow, pos: Long, dur: Long) {
        val tv = target.seriesId?.toIntOrNull() ?: return
        when (val done = com.enigmacast.domain.resume.SeriesContinue.afterTorrent(playSeasons, target.season, target.episode)) {
            com.enigmacast.domain.resume.EpisodeDone.Unknown ->
                library.saveResume(target.copy(positionMs = pos, durationMs = dur, updatedMs = System.currentTimeMillis()))
            com.enigmacast.domain.resume.EpisodeDone.SeriesDone ->
                if (library.resumes.value.any { it.source == com.enigmacast.domain.torrent.TorrentLibraryRows.SOURCE && it.kind == "e" && it.seriesId == target.seriesId }) {
                    library.removeSeries(target.kind, target.id)
                }
            is com.enigmacast.domain.resume.EpisodeDone.Next -> {
                val nextId = com.enigmacast.domain.torrent.TorrentLibraryRows.resumeId(tv, done.season, done.episode)
                if (!com.enigmacast.domain.resume.SeriesContinue.keepNext(library.resume("e", nextId))) {
                    library.saveResume(
                        target.copy(
                            id = nextId, title = "S${done.season}E${done.episode}", season = done.season, episode = done.episode,
                            positionMs = 0L, durationMs = 0L, updatedMs = System.currentTimeMillis(),
                        ),
                    )
                }
                if (library.resume(target.kind, target.id) != null) library.clearResume(target.kind, target.id)
            }
        }
    }

    // ---- Favorites (info page) ----

    fun isFavorite(title: TmdbTitle): Boolean = library.isFavorite(title)

    fun toggleFavorite(title: TmdbTitle) {
        library.setFavorite(title, !library.isFavorite(title))
        favoriteVersion++
    }

    var favoriteVersion by mutableIntStateOf(0)
        private set

    /** Library or Home opened a title: its info page (series at the remembered episode). */
    private fun handleOpenRequest() {
        val request = library.openRequest.value ?: return
        library.openRequest.value = null
        returnOrigin = null
        if (playing != null) stopPlayback()
        overlay = TorrentOverlay.None
        val resume = request.season?.let { s -> s to (request.episode ?: 1) }
        openTitle(request.title, resume)
        returnOrigin = request.origin
    }

    fun seekTo(ms: Long) {
        val p = player ?: return
        // Media3 sends a seek on an unseekable file to 0 (a torrent before its index is read).
        if (!com.enigmacast.playback.SubtitleSafety.canSeek(p.isCurrentMediaItemSeekable, false)) {
            EnigmaLog.subs("torrent seek to ${ms}ms refused: ${com.enigmacast.playback.SubtitleSafety.describe(snapshot(p))}")
            subsNotice = com.enigmacast.R.string.seek_unseekable
            return
        }
        p.seekTo(ms.coerceAtLeast(0))
    }
    fun togglePause() { player?.let { it.playWhenReady = !it.playWhenReady } }
    fun restart() { player?.seekTo(0) }
    fun choosePictureMode(mode: PictureMode) { pictureMode = mode }
    fun chooseAudio(id: String) {
        val p = player ?: return
        val (group, track) = TrackMenus.find(p.currentTracks, id, C.TRACK_TYPE_AUDIO) ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, track)).build()
        rememberSeriesAudio(p, id)
    }

    /** An episode: the language just picked, for later episodes of this series on this device. */
    private fun rememberSeriesAudio(p: ExoPlayer, id: String) {
        val key = seriesKey ?: return
        val described = TrackMenus.audioTracks(p.currentTracks).firstOrNull { it.id == id } ?: return
        val language = com.enigmacast.domain.player.SeriesAudio.languageOf(described)
        if (language.isBlank()) return
        seriesAudioLanguage = language
        seriesAudioKey = key
        seriesAudioApplied = true
        viewModelScope.launch {
            settingsRepository.update { it.copy(seriesAudio = com.enigmacast.domain.player.SeriesAudio.remember(it.seriesAudio, key, language)) }
        }
    }

    /** The series' audio track when one was saved. False leaves the usual automatic pick. */
    private fun applySeriesAudio(p: ExoPlayer): Boolean {
        val language = seriesAudioLanguage ?: return false
        if (seriesAudioApplied) return false
        val tracks = TrackMenus.audioTracks(p.currentTracks)
        if (tracks.isEmpty()) return false
        val pick = com.enigmacast.domain.player.SeriesAudio.pick(language, tracks) ?: run {
            seriesAudioApplied = true
            return false
        }
        seriesAudioApplied = true
        val found = TrackMenus.find(p.currentTracks, pick.id, C.TRACK_TYPE_AUDIO) ?: return false
        if (found.first.isTrackSelected(found.second)) return true
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(language)
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(found.first.mediaTrackGroup, found.second))
            .build()
        return true
    }
    /** Off, an embedded track, or a SubSource file (downloaded, then shown beside the video). */
    fun chooseSubtitles(id: String?) = chooseSubtitles(id, remember = true)

    private fun chooseSubtitles(id: String?, remember: Boolean) {
        val p = player ?: return
        val before = snapshot(p)
        EnigmaLog.subs("torrent choose ${id ?: "off"} at ${com.enigmacast.playback.SubtitleSafety.describe(before)}")
        if (remember) rememberSeriesSubtitles(p, id)
        if (id == null) {
            // Off only hides the lines: no track change, so switching on again never re-reads the file.
            selectedExternalId = null
            pendingEmbeddedId = null
            subtitlesHidden = true
            dropExternalCues()
            cues = emptyList()
            publishTracks(p)
            return
        }
        if (id.startsWith(EXTERNAL_PREFIX)) {
            val hitId = id.removePrefix(EXTERNAL_PREFIX).toLongOrNull() ?: return
            if (externalHits.none { it.id == hitId }) return
            selectedExternalId = hitId
            pendingEmbeddedId = null
            subtitlesHidden = false
            dropExternalCues()
            cues = emptyList()
            publishTracks(p)
            downloadJob?.cancel()
            downloadJob = viewModelScope.launch {
                val file = subtitles.file(hitId)
                if (file == null) { EnigmaLog.subs("torrent external $hitId: download failed"); return@launch }
                if (selectedExternalId != hitId) return@launch
                val timeline = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    com.enigmacast.playback.ExternalSubtitles.parse(file, subtitleMime(file.extension))
                }
                if (timeline == null) { EnigmaLog.subs("torrent external $hitId: unreadable ${file.extension}"); return@launch }
                if (selectedExternalId != hitId) return@launch
                EnigmaLog.subs("torrent external $hitId: ${timeline.size} cues, player untouched")
                showExternalCues(timeline)
            }
            return
        }
        selectedExternalId = null
        dropExternalCues()
        subtitlesHidden = false
        if (embeddedSelected(p, id)) {
            EnigmaLog.subs("torrent embedded $id already read: shown, no track change")
            publishTracks(p)
            return
        }
        if (!com.enigmacast.playback.SubtitleSafety.canSwitchEmbedded(before.seekable, before.positionMs)) {
            EnigmaLog.subs("torrent embedded $id refused: not seekable yet, a switch would restart it")
            subsNotice = com.enigmacast.R.string.subs_switch_unseekable
            publishTracks(p)
            return
        }
        applyEmbeddedSubtitles(p, id)
        guardPosition(p, before, "embedded $id")
        publishTracks(p)
    }

    private var subtitlesHidden = false

    /** An episode: off, or the language/kind chosen, for every later episode of the series (and a resume). */
    private fun rememberSeriesSubtitles(p: ExoPlayer, id: String?) {
        val key = seriesKey ?: return
        if (selection.autoSelect && !selection.rememberSubtitles) return
        val choice = when {
            id == null -> com.enigmacast.domain.player.LiveSubtitles.OFF
            id.startsWith(EXTERNAL_PREFIX) -> {
                val hit = externalHits.firstOrNull { it.id == id.removePrefix(EXTERNAL_PREFIX).toLongOrNull() } ?: return
                com.enigmacast.domain.player.SeriesSubtitles.ofExternal(hit)
            }
            else -> com.enigmacast.domain.player.LiveSubtitles.of(TrackMenus.textTrack(p.currentTracks, id) ?: return)
        }
        seriesPref = choice
        seriesPrefKey = key
        seriesPrefApplied = true
        viewModelScope.launch { settingsRepository.update { it.copy(seriesSubtitles = com.enigmacast.domain.player.SeriesSubtitles.remember(it.seriesSubtitles, key, choice)) } }
    }

    /**
     * The series' subtitle on this episode. While that choice is still waiting for its track
     * (or for the file to become seekable) nothing else picks a track, so the next callback can.
     */
    private fun applyRememberedSubtitles(p: ExoPlayer) {
        if (applySeriesSubtitles(p)) {
            autoTextDone = true
            return
        }
        val waiting = seriesPref?.mode == com.enigmacast.domain.player.LiveSubtitles.Mode.ON && !seriesPrefApplied
        if (waiting) {
            val tracks = TrackMenus.textTracks(p.currentTracks) { it.id?.startsWith(EXTERNAL_PREFIX) == true }
            val ready = tracks.isNotEmpty() && com.enigmacast.playback.SubtitleSafety.canSwitchEmbedded(p.isCurrentMediaItemSeekable, p.currentPosition)
            if (!ready || com.enigmacast.domain.player.SeriesSubtitles.keepEmbedded(seriesPref, tracks)) return
            applySeriesExternal()
            if (!seriesPrefApplied && !externalSubsReady) return
            if (!seriesPrefApplied) seriesPrefApplied = true
            autoTextDone = true
            return
        }
        if (autoTextDone) return
        // Once per file: a new override while playing makes progressive media re-read from here.
        autoTextDone = true
        if (!selectAutoTextTrack(p)) selectFirstTextTrack(p)
    }

    private fun applySeriesSubtitles(p: ExoPlayer): Boolean {
        val pref = seriesPref ?: return false
        if (seriesPrefApplied || pref.mode != com.enigmacast.domain.player.LiveSubtitles.Mode.ON) return false
        if (p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) return false
        val tracks = TrackMenus.textTracks(p.currentTracks) { it.id?.startsWith(EXTERNAL_PREFIX) == true }
        if (tracks.isEmpty()) return false
        val track = com.enigmacast.domain.player.SeriesSubtitles.pickEmbedded(pref, tracks) ?: return false
        if (TrackMenus.textSelected(p.currentTracks, track.id)) {
            seriesPrefApplied = true
            return true
        }
        if (!com.enigmacast.playback.SubtitleSafety.canSwitchEmbedded(p.isCurrentMediaItemSeekable, p.currentPosition)) return false
        seriesPrefApplied = true
        EnigmaLog.subs("torrent series subtitles: remembered track ${track.id}")
        holdAutoText = true
        applyEmbeddedSubtitles(p, track.id)
        holdAutoText = false
        return true
    }

    private fun applySeriesExternal() {
        val p = player ?: return
        val pref = seriesPref ?: return
        if (seriesPrefApplied || selectedExternalId != null || pref.mode != com.enigmacast.domain.player.LiveSubtitles.Mode.ON) return
        val tracks = TrackMenus.textTracks(p.currentTracks) { it.id?.startsWith(EXTERNAL_PREFIX) == true }
        // A Dutch track inside the file stays selected. A download is only for a file that has none.
        if (com.enigmacast.domain.player.SeriesSubtitles.keepEmbedded(pref, tracks)) return
        if (!externalSubsReady && externalHits.isEmpty()) return
        val hit = com.enigmacast.domain.player.SeriesSubtitles.pickExternal(pref, externalHits)
        if (hit == null) {
            if (externalSubsReady) seriesPrefApplied = true
            return
        }
        seriesPrefApplied = true
        EnigmaLog.subs("torrent series subtitles: remembered SubSource ${hit.id}")
        val wasEmbedded = pref.mime != com.enigmacast.domain.player.SeriesSubtitles.SUBSOURCE
        chooseSubtitles("$EXTERNAL_PREFIX${hit.id}", remember = !wasEmbedded)
    }
    private var lastDurationMs = 0L
    private var guardJob: Job? = null
    /** A short notice over the player (string resource), cleared after a few seconds. */
    var subsNotice by mutableStateOf<Int?>(null)

    private fun snapshot(p: ExoPlayer) = com.enigmacast.playback.PlayheadSnapshot(
        p.currentPosition.coerceAtLeast(0), p.duration, p.isCurrentMediaItemSeekable,
    )

    private fun embeddedSelected(p: ExoPlayer, id: String): Boolean {
        val (group, track) = TrackMenus.find(p.currentTracks, id, C.TRACK_TYPE_TEXT) ?: return false
        return group.isTrackSelected(track) && !p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
    }

    private fun guardPosition(p: ExoPlayer, before: com.enigmacast.playback.PlayheadSnapshot, why: String) {
        guardJob?.cancel()
        guardJob = viewModelScope.launch {
            val until = android.os.SystemClock.elapsedRealtime() + com.enigmacast.playback.SubtitleSafety.GUARD_MS
            while (android.os.SystemClock.elapsedRealtime() < until && player === p) {
                delay(250)
                val target = com.enigmacast.playback.SubtitleSafety.restoreTo(before, p.currentPosition, p.isCurrentMediaItemSeekable)
                if (target != null) {
                    EnigmaLog.subs("torrent $why jumped to ${p.currentPosition}ms: back to ${target}ms")
                    p.seekTo(target)
                    break
                }
            }
            EnigmaLog.subs("torrent $why settled at ${com.enigmacast.playback.SubtitleSafety.describe(snapshot(p))}")
        }
    }

    /** The SubSource file being shown, and the job that follows the player position with it. */
    private var externalCues: com.enigmacast.playback.CueTimeline<androidx.media3.common.text.Cue>? = null
    private var externalCueJob: Job? = null

    private fun showExternalCues(timeline: com.enigmacast.playback.CueTimeline<androidx.media3.common.text.Cue>) {
        externalCues = timeline
        externalCueJob?.cancel()
        externalCueJob = viewModelScope.launch {
            var last: List<androidx.media3.common.text.Cue> = emptyList()
            while (true) {
                // Always the current player: a lookup per frame-ish tick is a binary search.
                val p = player
                val now = if (p == null) emptyList()
                else com.enigmacast.playback.ExternalSubtitles.cuesAt(timeline, p.currentPosition, subtitleDelayMs)
                if (now != last) { last = now; cues = now }
                delay(100)
            }
        }
    }

    private fun dropExternalCues() {
        externalCueJob?.cancel()
        externalCueJob = null
        if (externalCues != null) cues = emptyList()
        externalCues = null
    }

    private fun mediaItem(url: String, subtitle: MediaItem.SubtitleConfiguration?): MediaItem {
        val builder = MediaItem.Builder().setUri(url)
        if (subtitle != null) builder.setSubtitleConfigurations(listOf(subtitle))
        return builder.build()
    }

    /** Bumped when a lookup is dropped, so a finished search cannot mark a newer playback ready. */
    private var subtitleSearch = 0
    /** The SubSource lookup for this playback has finished (with or without files). */
    private var externalSubsReady = false

    private fun clearExternalSubtitles() {
        subtitleSearch++
        subtitleJob?.cancel()
        downloadJob?.cancel()
        externalHits = emptyList()
        externalSubsReady = false
        selectedExternalId = null
        pendingEmbeddedId = null
        dropExternalCues()
    }

    /**
     * SubSource files for the film or episode, in the languages turned on in Settings › IPTV ›
     * Subtitles (else the app language). The TMDB title is tried first, then the original
     * title; files whose release matches the torrent's file name come first.
     */
    private fun loadExternalSubtitles(target: TorrentSubtitleTarget, url: String) {
        val search = ++subtitleSearch
        externalSubsReady = false
        subtitleJob?.cancel()
        subtitleJob = viewModelScope.launch {
            val still = { search == subtitleSearch && mediaUrl == url && playing != null }
            try {
                val saved = settingsRepository.current().iptvSubtitleLanguages
                val languages = saved ?: listOfNotNull(
                    com.enigmacast.domain.subsource.SubSourceLanguages.forAppTag(
                        com.enigmacast.locale.AppLanguageStore.current(context).tag,
                    ),
                )
                if (languages.isEmpty() || !still()) return@launch
                var hits = emptyList<com.enigmacast.domain.subsource.SubSourceHit>()
                for (title in target.titles()) {
                    hits = runCatching {
                        subtitles.find(
                            com.enigmacast.domain.subsource.SubSourceQuery(
                                title = title,
                                year = target.year,
                                season = target.season?.takeIf { it > 0 },
                                episode = target.episode?.takeIf { it > 0 },
                                languages = languages,
                            ),
                        )
                    }.getOrDefault(emptyList())
                    if (hits.isNotEmpty()) break
                }
                if (!still()) return@launch
                externalHits = com.enigmacast.domain.subsource.SubSourceMatch.byRelease(hits, target.fileName)
                player?.let(::publishTracks)
            } finally {
                if (still()) {
                    externalSubsReady = true
                    applySeriesExternal()
                }
            }
        }
    }

    private fun publishTracks(p: ExoPlayer) {
        val textOn = !p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT) && !subtitlesHidden
        val menu = TrackMenus.build(p.currentTracks, textOn && selectedExternalId == null)
        val embedded = menu.subtitles.filter { choice ->
            val found = TrackMenus.find(p.currentTracks, choice.id, C.TRACK_TYPE_TEXT)
            found?.first?.getTrackFormat(found.second)?.id?.startsWith(EXTERNAL_PREFIX) != true
        }
        val extra = externalHits.map { hit ->
            com.enigmacast.playback.TrackChoice(
                "$EXTERNAL_PREFIX${hit.id}",
                com.enigmacast.util.UiText.Raw(com.enigmacast.domain.subsource.SubSourceMatch.label(hit)),
                selectedExternalId == hit.id,
            )
        }
        val merged = menu.copy(subtitles = embedded + extra, subtitlesOn = embedded.any { it.selected } || extra.any { it.selected })
        tracks = merged
        activeAudioLanguage = p.audioFormat?.language
        activeSubtitleLanguage = p.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } }
            ?.takeIf { !subtitlesHidden }
        activeHdr = p.videoFormat?.let { f ->
            when {
                f.sampleMimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION -> "Dolby Vision"
                f.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
                f.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
                else -> null
            }
        }
        playerState = playerState.copy(
            videoCodec = p.videoFormat?.sampleMimeType.orEmpty(),
            audioCodec = p.audioFormat?.sampleMimeType.orEmpty(),
            audioLabel = com.enigmacast.playback.TrackLabels.audio(p.audioFormat),
            audioTrackCount = menu.audio.size,
            subtitleLabel = merged.subtitles.firstOrNull { it.selected }?.label ?: com.enigmacast.util.UiText.Empty,
            subtitleTrackCount = merged.subtitles.size,
        )
    }

    /** Same as the IPTV player: the first supported text track, when none is selected yet. */
    private fun selectFirstTextTrack(p: ExoPlayer) {
        if (holdAutoText || p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) return
        val groups = p.currentTracks.groups
        if (groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected }) return
        if (!com.enigmacast.playback.SubtitleSafety.canSwitchEmbedded(p.isCurrentMediaItemSeekable, p.currentPosition)) {
            EnigmaLog.subs("torrent auto pick skipped at ${p.currentPosition}ms: not seekable yet")
            return
        }
        EnigmaLog.subs("torrent auto pick first text track at ${p.currentPosition}ms")
        val group = groups.firstOrNull { candidate ->
            candidate.type == C.TRACK_TYPE_TEXT &&
                candidate.isTrackSupported(0) &&
                candidate.getTrackFormat(0).id?.startsWith(EXTERNAL_PREFIX) != true
        } ?: return
        holdAutoText = true
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
        holdAutoText = false
    }

    private fun applyEmbeddedSubtitles(p: ExoPlayer, id: String) {
        val (group, track) = TrackMenus.find(p.currentTracks, id, C.TRACK_TYPE_TEXT) ?: return
        if (group.getTrackFormat(track).id?.startsWith(EXTERNAL_PREFIX) == true) return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, track))
            .build()
    }

    private fun subtitleMime(extension: String): String = when (extension.lowercase()) {
        "vtt" -> androidx.media3.common.MimeTypes.TEXT_VTT
        "ass", "ssa" -> androidx.media3.common.MimeTypes.TEXT_SSA
        else -> androidx.media3.common.MimeTypes.APPLICATION_SUBRIP
    }
    fun setAudioDelay(ms: Int) {
        val v = com.enigmacast.playback.AudioSync.clamp(ms)
        audioDelayMs = v
        audioSync.set(v, audioSync.passthroughMs)
    }
    fun setSubtitleDelay(ms: Int) {
        val v = com.enigmacast.playback.SubtitleSync.clamp(ms)
        subtitleDelayMs = v
        subtitleSync.set(v)
    }

    /** Back/stop/end: the position is kept, the player released and the torrent removed with its files. */
    fun stopPlayback() {
        if (cinema != null) {
            // The intro took the audio. Keep the torrent preparation that is already running.
            player?.release()
            player = null
            playing = null
            vodSignal.clear()
            owner.release(PlaybackOwner.Owner.TORRENT)
            return
        }
        cinemaIntroDone = false
        dismissCinema()
        if (cinemaFrameOverride) {
            com.enigmacast.playback.AutoFrameRate.mode = com.enigmacast.domain.model.AutoFrameRateMode.OFF
            cinemaFrameOverride = false
        }
        cinemaIntermission = false
        // Leaving playback stops any automatic retry at once.
        cancelAuto()
        // Back on the grid, focus on the card that was played (or Library/Home, where it was started).
        if (playing != null) {
            val origin = returnOrigin
            returnOrigin = null
            if (origin != null) leaveTo = origin else restoreToken++
        }
        releasePlayback()
    }

    // ---- Next episode (card in the last minute, autoplay at the end) ----

    private var playingStream: TorrentStream? = null
    private var nextDismissed by mutableStateOf(false)

    /** The episode after the playing one (season, episode), when the series' seasons are known. */
    fun nextEpisode(): Pair<Int, Int>? {
        if (playingTitle?.kind != TorrentKind.TV || playing == null) return null
        val s = streamSeason ?: return null
        val e = streamEpisode ?: return null
        val done = com.enigmacast.domain.resume.SeriesContinue.afterTorrent(playSeasons, s, e) as? com.enigmacast.domain.resume.EpisodeDone.Next ?: return null
        return done.season to done.episode
    }

    /** The card: the next episode in the last minute (and at the end), unless cancelled. */
    fun nextOffer(): Pair<Int, Int>? {
        if (nextDismissed || resumeAsk != null) return null
        nextSeconds() ?: return null
        return nextEpisode()
    }

    fun nextSeconds(): Int? = com.enigmacast.domain.player.UpNext.seconds(playerState.durationMs, playerState.positionMs, playerState.playbackState == "ENDED")

    fun dismissUpcoming() { nextDismissed = true }

    /** The title shown on the card. */
    fun playingSeriesTitle(): String = playingTitle?.title.orEmpty()

    private fun advanceAtEnd(): Boolean {
        if (!com.enigmacast.domain.player.UpNext.advanceOnEnd(nextEpisode() != null, nextDismissed)) return false
        EnigmaLog.player("torrent episode ended: next episode")
        val at = streamSeason to streamEpisode
        // After the listener call (the player is still dispatching this state change).
        viewModelScope.launch { kotlinx.coroutines.yield(); if (playing != null && (streamSeason to streamEpisode) == at) playNext() }
        return true
    }

    /**
     * Next (card, OSD or the end of the episode): this one is saved (watched at the end), then the
     * next episode's streams are looked up and the same torrent (season pack) or the closest
     * match plays. Without a match the streams list opens.
     */
    fun playNext() {
        val (season, episode) = nextEpisode() ?: return
        val title = playingTitle ?: return
        val previous = playingStream
        val seasons = playSeasons
        releasePlayback()
        playSeasons = seasons
        streamSeason = season
        streamEpisode = episode
        streamEpisodeName = null
        seekOnStart = null
        val subtitle = "S$season E$episode"
        overlay = TorrentOverlay.Loading(title, subtitle, streamLogo)
        stepJob?.cancel()
        stepJob = viewModelScope.launch {
            val name = runCatching { TorrentTmdb.parseEpisodes(tmdb.season(title.id, season, language)) }.getOrNull()
                ?.firstOrNull { it.number == episode }?.name?.takeIf { it.isNotBlank() }
            streamEpisodeName = name
            val fullSubtitle = subtitle + (name?.let { " · $it" } ?: "")
            val imdb = runCatching { TorrentTmdb.parseImdb(tmdb.externalIds(true, title.id)) }.getOrNull()
            if (imdb == null) { overlay = TorrentOverlay.None; message = "imdb"; restoreToken++; return@launch }
            val key = "$imdb:$season:$episode"
            val result = scraper.streams(imdb, season, episode)
            if (overlay !is TorrentOverlay.Loading) return@launch
            val streams = result.getOrNull()
            val pick = streams?.let { com.enigmacast.domain.torrent.NextStream.pick(previous, it) }
            if (pick == null) {
                if (selection.autoSelect && selection.autoPlay && streams != null) { runAuto(title, fullSubtitle, key, streams); return@launch }
                overlay = TorrentOverlay.Streams(title, fullSubtitle, streams, result.isFailure, key)
                return@launch
            }
            EnigmaLog.player("torrent next episode S${season}E$episode: ${if (pick.infoHash != null && pick.infoHash == previous?.infoHash) "same torrent" else "closest stream"}")
            startStream(title, fullSubtitle, pick, streams, key)
        }
    }

    /** OSD globe: the streams of what plays; the one picked continues at the current place. */
    fun chooseOtherSource() {
        val title = playingTitle ?: return
        cancelAuto()
        val at = player?.currentPosition ?: 0L
        releasePlayback()
        seekOnStart = at.takeIf { it >= ResumePolicy.MIN_RESUME_MS }
        openStreamList(title, streamSeason, streamEpisode, playingSubtitle)
    }

    var playbackSpeed by mutableStateOf(1f)
        private set

    fun choosePlaybackSpeed(value: Float) {
        playbackSpeed = value
        player?.setPlaybackSpeed(value)
    }

    private val starved = com.enigmacast.playback.StarvedBuffer(8_000)

    private fun releasePlayback() {
        starved.reset()
        playbackSpeed = 1f
        tickJob?.cancel()
        saveResume()
        resumeAsk = null
        EnigmaLog.subs("torrent player released")
        player?.release()
        player = null
        playing = null
        clearExternalSubtitles()
        cues = emptyList()
        mediaUrl = ""
        vodSignal.clear()
        owner.release(PlaybackOwner.Owner.TORRENT)
        engine.stop()
        TorrentStreamingService.stop(context)
    }

    fun setForeground(front: Boolean) {
        val o = PlaybackOwner.Owner.TORRENT
        if (front) owner.foreground = o else if (owner.foreground == o) owner.foreground = null
    }

    /**
     * The app went to the background. A playing torrent is stopped by [stopPlayback] (its position
     * saved for the next resume). One that is still loading, looked up or prepared (also under the
     * Cinema intro) owned no playback yet, so it kept downloading: it is cancelled like Back on the
     * loading page. Afterwards leftovers in cache/torrents are deleted once the stop is done.
     */
    private fun stopForBackground() {
        if (cinema != null) {
            EnigmaLog.player("app in background: cinema intro cancelled")
            cancelCinema()
        } else if (playing == null &&
            (overlay is TorrentOverlay.Loading || loadJob?.isActive == true || stepJob?.isActive == true || autoRun != null)
        ) {
            EnigmaLog.player("app in background: torrent loading cancelled")
            cancelLoading()
        }
        engine.sweepLeftovers("background")
    }

    override fun onCleared() {
        owner.removeBackgroundListener(backgroundListener)
        cinema = null
        cinemaRun = null
        cancelAuto()
        loadJob?.cancel()
        if (playing != null || overlay is TorrentOverlay.Loading) stopPlayback()
        owner.unregister(PlaybackOwner.Owner.TORRENT)
    }

    // ---- Automatic stream selection (Settings › Torrent) ----

    /** One automatic run for a title/episode: its streams, the ranking and the failover plan. */
    private class AutoRun(
        val title: TmdbTitle,
        val subtitle: String,
        val key: String,
        val streams: List<TorrentStream>,
        val selection: com.enigmacast.domain.torrent.smart.SelectionResult,
        val plan: com.enigmacast.domain.torrent.smart.FailoverPlan,
        val settings: com.enigmacast.domain.torrent.smart.TorrentSelectionSettings,
    ) {
        var current: com.enigmacast.domain.torrent.smart.RankedStream? = null
        var chosenAt = 0L
        var deadline: com.enigmacast.domain.torrent.smart.StartupDeadline? = null
        var ready = false
        var audioChecked = false
        val buffering = com.enigmacast.domain.torrent.smart.BufferingMonitor(settings.bufferingTimeoutSec * 1000L)
    }

    private var autoRun: AutoRun? = null
    private var manualAudioDone = false
    /** The user accepted another language on the language dialog for this playback. */
    private var languageFallbackAccepted = false
    private var autoJob: Job? = null
    /** The last automatic run's input, for Retry / Select manually on the failure dialog. */
    private var lastAuto: Triple<TmdbTitle, String, List<TorrentStream>?>? = null
    private var lastAutoKey = ""

    /** Status over the player while automatic selection starts or switches a stream; null when quiet. */
    var autoBanner by mutableStateOf<AutoProgress?>(null)
        private set

    // What the player info shows about the active stream (only what is known).
    var activeMeta by mutableStateOf<com.enigmacast.domain.torrent.smart.StreamMetadata?>(null)
        private set
    var activeAuto by mutableStateOf(false)
        private set
    var activeAttempt by mutableIntStateOf(0)
        private set
    var activeMaxAttempts by mutableIntStateOf(0)
        private set
    var activeAudioLanguage by mutableStateOf<String?>(null)
        private set
    var activeSubtitleLanguage by mutableStateOf<String?>(null)
        private set
    var activeHdr by mutableStateOf<String?>(null)
        private set

    private fun originalLanguageOf(body: String?): String? =
        body?.let { Regex("\"original_language\"\\s*:\\s*\"([a-zA-Z-]{2,8})\"").find(it)?.groupValues?.get(1) }
            ?.let(com.enigmacast.domain.torrent.smart.LanguageCodes::normalize)

    /** Device, history and exclusions for the ranking (MediaCodecList and preferences: off the main thread). */
    private suspend fun selectionContext(title: TmdbTitle): com.enigmacast.domain.torrent.smart.SelectionContext = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val history = streamHistory.current()
        val now = System.currentTimeMillis()
        val remembered = resumeRowFor(title)
            .let { row -> lastStreams.getString(LastStream.key(row.kind, row.id), null)?.let(LastStream::decode) }
            ?.let(com.enigmacast.domain.torrent.smart.SmartStreamSelector::keyOf)
        com.enigmacast.domain.torrent.smart.SelectionContext(
            device = codecProbe.capabilities(),
            season = streamSeason,
            episode = streamEpisode,
            runtimeMs = streamRuntimeMs,
            originalLanguage = streamOriginalLanguage,
            history = com.enigmacast.domain.torrent.smart.StreamHistory.records(history),
            excluded = if (selection.excludeFailed) com.enigmacast.domain.torrent.smart.StreamHistory.excluded(history, now) else emptySet(),
            remembered = remembered.takeIf { selection.rememberSuccessful },
            torrentsAllowed = !selection.wifiOnly || codecProbe.unmeteredNetwork(),
        )
    }

    /** The ranking of [streams] for [title] (logged: counts, decisions, rejections). */
    private suspend fun rank(title: TmdbTitle, streams: List<TorrentStream>): com.enigmacast.domain.torrent.smart.SelectionResult {
        val ctx = selectionContext(title)
        val s = selection
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.enigmacast.domain.torrent.smart.SmartStreamSelector.select(streams, s, ctx)
        }
        EnigmaLog.smart(com.enigmacast.domain.torrent.smart.SmartStreamLog.summary(result) + ", mode ${s.priority}, original ${ctx.originalLanguage ?: "?"}")
        result.ranked.take(5).forEachIndexed { i, c -> EnigmaLog.smart(com.enigmacast.domain.torrent.smart.SmartStreamLog.candidate(i + 1, c)) }
        result.rejected.filter { it.reason != com.enigmacast.domain.torrent.smart.RejectReason.DUPLICATE }.take(20)
            .forEach { EnigmaLog.smart(com.enigmacast.domain.torrent.smart.SmartStreamLog.rejected(it)) }
        return result
    }

    private fun codecLabel(c: com.enigmacast.domain.torrent.smart.VideoCodec) = SmartStreamLabels.codec(c)
    private fun hdrLabel(h: com.enigmacast.domain.torrent.smart.HdrFormat) = SmartStreamLabels.hdr(h)

    private fun summaryOf(c: com.enigmacast.domain.torrent.smart.RankedStream?): String? = c?.let { r ->
        val m = r.meta
        buildList {
            m.resolution?.let { add(if (it >= 2160) "4K" else "${it}p") }
            m.videoCodec?.let { add(codecLabel(it)) }
            if (m.hdr.isNotEmpty()) add(m.hdr.joinToString("/") { hdrLabel(it) })
            m.sizeBytes?.let { add(TorrentFormat.size(it)) }
            m.seeders?.let { add("👤 $it") }
        }.joinToString("  ·  ").ifBlank { null }
    }

    /** Automatic selection: fetch the streams, rank them, start the best (the loading page shows each step). */
    private fun openAuto(title: TmdbTitle, season: Int?, episode: Int?, subtitle: String) {
        stepJob?.cancel()
        cancelAuto()
        overlay = TorrentOverlay.Loading(title, subtitle, streamLogo, AutoProgress(com.enigmacast.domain.torrent.smart.AutoStatus.SEARCHING))
        stepJob = viewModelScope.launch {
            val imdb = TorrentTmdb.parseImdb(tmdb.externalIds(title.kind == TorrentKind.TV, title.id))
            if (overlay !is TorrentOverlay.Loading) return@launch
            if (imdb == null) { overlay = TorrentOverlay.None; message = "imdb"; return@launch }
            val key = if (season != null) "$imdb:$season:$episode" else imdb
            val t0 = android.os.SystemClock.elapsedRealtime()
            val result = scraper.streams(imdb, season, episode)
            if (overlay !is TorrentOverlay.Loading) return@launch
            val streams = result.getOrNull()
            EnigmaLog.smart("smart: retrieved ${streams?.size ?: 0} streams in ${android.os.SystemClock.elapsedRealtime() - t0} ms${if (result.isFailure) " (request failed)" else ""}")
            lastAuto = Triple(title, subtitle, streams)
            lastAutoKey = key
            if (streams == null) { overlay = TorrentOverlay.AutoFailed(title, subtitle, null, noStreams = true); return@launch }
            runAuto(title, subtitle, key, streams)
        }
    }


    private fun languagePrompt(
        title: TmdbTitle,
        subtitle: String,
        key: String,
        streams: List<TorrentStream>,
        ranking: com.enigmacast.domain.torrent.smart.SelectionResult,
    ): TorrentOverlay.LanguageMissing {
        val s = selection
        val choices = buildList {
            add(com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.ORIGINAL)
            if (com.enigmacast.domain.torrent.smart.LanguageFallback.secondaryOffered(s, ranking, streamOriginalLanguage)) {
                add(com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.SECONDARY)
            }
            add(com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.MANUAL)
            add(com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.CANCEL)
        }
        return TorrentOverlay.LanguageMissing(title, subtitle, key, streams, ranking, s.audioPrimary, s.audioSecondary, choices)
    }

    /** Dialog answer: play the original language, the fallback language, choose yourself, or cancel. */
    fun answerLanguageMissing(choice: Int) {
        val o = overlay as? TorrentOverlay.LanguageMissing ?: return
        val picked = o.choices.getOrNull(choice) ?: com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.CANCEL
        when (picked) {
            com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.CANCEL -> overlay = TorrentOverlay.None
            com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.MANUAL -> {
                overlay = TorrentOverlay.Streams(o.title, o.subtitle, o.streams, false, o.key, o.ranking)
            }
            com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.ORIGINAL,
            com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.SECONDARY,
            -> {
                languageFallbackAccepted = true
                val want = if (picked == com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.ORIGINAL) {
                    com.enigmacast.domain.torrent.smart.StreamLanguage.ORIGINAL
                } else {
                    selection.audioSecondary
                }
                viewModelScope.launch {
                    val relaxed = selection.copy(strictLanguage = false, allowOtherLanguages = true, audioPrimary = want, languageBeforeResolution = true)
                    val ranking = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                        com.enigmacast.domain.torrent.smart.SmartStreamSelector.select(o.streams, relaxed, selectionContext(o.title))
                    }
                    if (ranking.ranked.isEmpty()) {
                        overlay = TorrentOverlay.Streams(o.title, o.subtitle, o.streams, false, o.key, o.ranking)
                        return@launch
                    }
                    val run = AutoRun(
                        o.title, o.subtitle, o.key, o.streams, ranking,
                        com.enigmacast.domain.torrent.smart.FailoverPlan(ranking.ranked, relaxed.maxAttempts),
                        relaxed,
                    )
                    autoRun = run
                    overlay = TorrentOverlay.Loading(o.title, o.subtitle, streamLogo, AutoProgress(com.enigmacast.domain.torrent.smart.AutoStatus.PREPARING))
                    prepareAndPlay(run, retrying = false)
                }
            }
        }
    }

    private suspend fun runAuto(title: TmdbTitle, subtitle: String, key: String, streams: List<TorrentStream>) {
        lastAuto = Triple(title, subtitle, streams)
        lastAutoKey = key
        val s = selection
        overlay = TorrentOverlay.Loading(title, subtitle, streamLogo, AutoProgress(com.enigmacast.domain.torrent.smart.AutoStatus.ANALYZING))
        val ranking = rank(title, streams)
        if (overlay !is TorrentOverlay.Loading) return
        overlay = TorrentOverlay.Loading(title, subtitle, streamLogo, AutoProgress(com.enigmacast.domain.torrent.smart.AutoStatus.SELECTING))
        if (ranking.ranked.isEmpty()) {
            EnigmaLog.smart("smart: no suitable stream")
            if (com.enigmacast.domain.torrent.smart.LanguageFallback.shouldAsk(s, ranking) && s.autoSelect) {
                overlay = languagePrompt(title, subtitle, key, streams, ranking)
            } else {
                overlay = TorrentOverlay.AutoFailed(title, subtitle, null, noStreams = true)
            }
            return
        }
        if (s.autoPlay && com.enigmacast.domain.torrent.smart.LanguageFallback.shouldAsk(s, ranking)) {
            EnigmaLog.smart("smart: no stream in the preferred language, asking")
            overlay = languagePrompt(title, subtitle, key, streams, ranking)
            return
        }
        if (!s.autoPlay) {
            // Automatic playback off: the list opens with the recommended stream on top.
            overlay = TorrentOverlay.Streams(title, subtitle, streams, false, key, ranking)
            return
        }
        val run = AutoRun(title, subtitle, key, streams, ranking, com.enigmacast.domain.torrent.smart.FailoverPlan(ranking.ranked, s.maxAttempts), s)
        autoRun = run
        prepareAndPlay(run, retrying = false)
    }

    private inner class EngineStarter(private val resumeAt: Long, private val savedDuration: Long) : com.enigmacast.domain.torrent.smart.CandidateStarter {
        override suspend fun prepare(candidate: com.enigmacast.domain.torrent.smart.RankedStream): String {
            candidate.stream.url?.let { return it }
            TorrentStreamingService.start(context)
            return engine.open(candidate.stream, resumeAt, savedDuration)
        }

        override fun release(candidate: com.enigmacast.domain.torrent.smart.RankedStream) {
            if (candidate.stream.url == null) {
                engine.stop()
                EnigmaLog.smart("smart: torrent session ${candidate.key.take(12)} stopped and removed")
            }
        }

        override fun classify(error: Throwable): com.enigmacast.domain.torrent.smart.FailureReason = when {
            error is com.enigmacast.torrent.TorrentUnavailableException -> com.enigmacast.domain.torrent.smart.FailureReason.ENGINE_MISSING
            error.message?.contains("buffer timeout") == true -> com.enigmacast.domain.torrent.smart.FailureReason.STARTUP_TIMEOUT
            listOf("no metadata", "no info hash", "torrent not added").any { error.message?.contains(it) == true } ->
                com.enigmacast.domain.torrent.smart.FailureReason.FILE_UNAVAILABLE
            else -> com.enigmacast.domain.torrent.smart.FailureReason.ENGINE_ERROR
        }
    }

    /** Prepares the next candidate of [run] and plays it; out of candidates: the failure dialog. */
    private suspend fun prepareAndPlay(run: AutoRun, retrying: Boolean) {
        // The automatic stream search is the usual play path. The intro overlaps engine.open,
        // and a retry of the same play does not start it again.
        if (!retrying) holdForCinema(run.title)
        val resumeAt = seekOnStart?.takeIf { it >= ResumePolicy.MIN_RESUME_MS } ?: 0L
        val row = resumeRowFor(run.title)
        val savedDuration = library.resume(row.kind, row.id)?.durationMs ?: 0L
        val preparer = com.enigmacast.domain.torrent.smart.AutoPreparer(
            scope = viewModelScope,
            starter = EngineStarter(resumeAt, savedDuration),
            timeoutMs = run.settings.startupTimeoutSec * 1000L,
            clock = { android.os.SystemClock.elapsedRealtime() },
            onStatus = { status, c, attempt ->
                if (autoRun === run) {
                    overlay = TorrentOverlay.Loading(run.title, run.subtitle, streamLogo, AutoProgress(status, attempt, run.plan.maxAttempts, c?.meta?.resolution, summaryOf(c)))
                    if (c != null && (status == com.enigmacast.domain.torrent.smart.AutoStatus.PREPARING || status == com.enigmacast.domain.torrent.smart.AutoStatus.TRYING_ALTERNATIVE)) {
                        EnigmaLog.smart("smart: attempt $attempt/${run.plan.maxAttempts} ${c.key.take(12)} ${c.meta.resolution ?: "?"}p (${c.reasons.joinToString(",") { it.name.lowercase() }})")
                    }
                }
            },
            onLog = { EnigmaLog.smart("smart: $it") },
        )
        when (val outcome = preparer.prepareNext(run.plan, retrying)) {
            is com.enigmacast.domain.torrent.smart.PrepareOutcome.Ready -> {
                if (autoRun !== run) { preparerRelease(outcome.candidate); return }
                val c = outcome.candidate
                EnigmaLog.smart("smart: ${c.key.take(12)} ready for the player after ${outcome.startupMs} ms")
                run.current = c
                run.chosenAt = android.os.SystemClock.elapsedRealtime() - outcome.startupMs
                run.ready = false
                run.audioChecked = false
                run.buffering.reset()
                run.deadline = com.enigmacast.domain.torrent.smart.StartupDeadline(run.settings.startupTimeoutSec * 1000L, android.os.SystemClock.elapsedRealtime())
                activeMeta = c.meta
                activeAuto = true
                activeAttempt = run.plan.attempts
                activeMaxAttempts = run.plan.maxAttempts
                val rememberKey = setPlaying(run.title, run.subtitle, c.stream, run.key)
                if (run.settings.rememberSuccessful && c.stream.url == null) {
                    rememberKey?.let { k -> LastStream.encode(c.stream)?.let { v -> lastStreams.edit().putString(k, v).apply() } }
                }
                autoBanner = AutoProgress(com.enigmacast.domain.torrent.smart.AutoStatus.PREPARING, run.plan.attempts, run.plan.maxAttempts, c.meta.resolution, summaryOf(c))
                overlay = TorrentOverlay.None
                if (cinemaRun != null) cinemaReadyToPlay { play(outcome.address, run.title.title) }
                else play(outcome.address, run.title.title)
            }
            is com.enigmacast.domain.torrent.smart.PrepareOutcome.Exhausted -> {
                if (autoRun !== run) return
                dismissCinema()
                EnigmaLog.smart("smart: gave up after ${run.plan.attempts} attempts (${outcome.reason ?: "no candidate"})")
                autoRun = null
                TorrentStreamingService.stop(context)
                if (outcome.reason == com.enigmacast.domain.torrent.smart.FailureReason.ENGINE_MISSING) {
                    overlay = TorrentOverlay.Streams(run.title, run.subtitle, run.streams, false, run.key, run.selection)
                    message = "engine:${com.enigmacast.torrent.TorrentNative.processAbi(context)}"
                } else {
                    overlay = TorrentOverlay.AutoFailed(run.title, run.subtitle, outcome.reason, noStreams = false)
                }
            }
        }
    }

    private fun preparerRelease(c: com.enigmacast.domain.torrent.smart.RankedStream) {
        if (c.stream.url == null) engine.stop()
    }

    /** Every half second while an automatic run plays: startup timeout, the track checks, persistent buffering. */
    private fun autoTick(p: ExoPlayer) {
        val run = autoRun ?: run {
            // A stream picked by hand with automatic selection on: still the preferred audio track.
            if (!manualAudioDone && selection.autoSelect && p.playbackState == Player.STATE_READY) {
                manualAudioDone = true
                applyPreferredAudio(p, selection, enforce = false)
            }
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        if (!run.ready) {
            if (p.playbackState == Player.STATE_READY) {
                run.ready = true
                onAutoReady(run, p, now)
            } else if (run.deadline?.expired(now) == true && resumeAsk == null) {
                autoFail(com.enigmacast.domain.torrent.smart.FailureReason.STARTUP_TIMEOUT)
            }
            return
        }
        if (!run.audioChecked) { checkAutoTracks(run, p); return }
        if (!run.settings.switchOnBuffering) return
        val buffering = p.playbackState == Player.STATE_BUFFERING && p.playWhenReady && resumeAsk == null
        if (run.buffering.update(buffering, now)) {
            autoFail(com.enigmacast.domain.torrent.smart.FailureReason.PERSISTENT_BUFFERING)
            return
        }
        val banner = autoBanner
        if (buffering && banner == null) autoBanner = AutoProgress(com.enigmacast.domain.torrent.smart.AutoStatus.BUFFERING, run.plan.attempts, run.plan.maxAttempts)
        else if (!buffering && banner?.status == com.enigmacast.domain.torrent.smart.AutoStatus.BUFFERING) autoBanner = null
    }

    private fun onAutoReady(run: AutoRun, p: ExoPlayer, now: Long) {
        val c = run.current ?: return
        val startup = now - run.chosenAt
        EnigmaLog.smart("smart: playback started after $startup ms (${p.videoSize.width}x${p.videoSize.height}, video ${p.videoFormat?.sampleMimeType ?: "?"}, audio ${p.audioFormat?.sampleMimeType ?: "?"})")
        val bps = engine.progress.value.downloadBps.toLong().takeIf { it > 0 }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            streamHistory.update { com.enigmacast.domain.torrent.smart.StreamHistory.success(it, c.key, startup, bps, System.currentTimeMillis()) }
        }
        autoBanner = AutoProgress(com.enigmacast.domain.torrent.smart.AutoStatus.CHECKING_AUDIO, run.plan.attempts, run.plan.maxAttempts)
    }

    /** After prepare: is the video/audio decodable, and is the audio in a wanted language? Then the preferred track. */
    private fun checkAutoTracks(run: AutoRun, p: ExoPlayer) {
        run.audioChecked = true
        val groups = p.currentTracks.groups
        val video = groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        if (video.isNotEmpty() && video.none { it.isSupported }) {
            EnigmaLog.smart("smart: no decodable video track")
            autoFail(com.enigmacast.domain.torrent.smart.FailureReason.CODEC_UNSUPPORTED); return
        }
        val audio = groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audio.isNotEmpty() && audio.none { it.isSupported }) {
            EnigmaLog.smart("smart: no decodable audio track")
            autoFail(com.enigmacast.domain.torrent.smart.FailureReason.CODEC_UNSUPPORTED); return
        }
        val fail = applyPreferredAudio(p, run.settings, enforce = true, claimed = run.current?.language)
        val remainingPreferred = run.plan.remainingCandidates().any {
            com.enigmacast.domain.torrent.smart.LanguageFallback.isPreferred(it.language)
        }
        val wants = com.enigmacast.domain.torrent.smart.LanguageFallback.wantsSpecificLanguage(run.settings)
        val played = audioVerdictOf(p, run.settings)
        val playedPreferred = played == null || com.enigmacast.domain.torrent.smart.LanguageFallback.isPreferred(played) || played == com.enigmacast.domain.torrent.smart.LanguageMatch.UNKNOWN
        if (wants && !playedPreferred && remainingPreferred) {
            autoFail(com.enigmacast.domain.torrent.smart.FailureReason.LANGUAGE_UNAVAILABLE); return
        }
        if (wants && !playedPreferred && !remainingPreferred && !languageFallbackAccepted) {
            askLanguageAfterPrepare(run)
            return
        }
        if (fail != null) { autoFail(fail); return }
        autoBanner = null
    }


    private fun audioVerdictOf(p: ExoPlayer, s: com.enigmacast.domain.torrent.smart.TorrentSelectionSettings): com.enigmacast.domain.torrent.smart.LanguageMatch? {
        val languages = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
            .flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { g.getTrackFormat(it).language } }
        if (languages.isEmpty()) return null
        return com.enigmacast.domain.torrent.smart.AudioLanguageCheck.verify(languages, s, streamOriginalLanguage).match
    }

    /** The prepared file is not in the preferred language and no other preferred-language stream is left. */
    private fun askLanguageAfterPrepare(run: AutoRun) {
        viewModelScope.launch {
            kotlinx.coroutines.yield()
            if (autoRun !== run) return@launch
            val at = player?.currentPosition ?: 0L
            seekOnStart = at.takeIf { it >= ResumePolicy.MIN_RESUME_MS } ?: seekOnStart
            releasePlayback()
            autoBanner = null
            autoRun = null
            overlay = languagePrompt(run.title, run.subtitle, run.key, run.streams, run.selection)
        }
    }

    /**
     * The audio tracks the file really has (not the release name): selects the preferred one.
     * Returns LANGUAGE_UNAVAILABLE when strict matching rules them all out and [enforce] is set.
     */
    private fun applyPreferredAudio(p: ExoPlayer, s: com.enigmacast.domain.torrent.smart.TorrentSelectionSettings, enforce: Boolean, claimed: com.enigmacast.domain.torrent.smart.LanguageMatch? = null): com.enigmacast.domain.torrent.smart.FailureReason? {
        val entries = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }
            .flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) }.map { g to it } }
        if (entries.isEmpty()) return null
        if (applySeriesAudio(p)) return null
        val languages = entries.map { (g, i) -> g.getTrackFormat(i).language }
        val verdict = com.enigmacast.domain.torrent.smart.AudioLanguageCheck.verify(languages, s, streamOriginalLanguage)
        EnigmaLog.smart("smart: audio tracks ${languages.joinToString { it ?: "und" }} -> ${verdict.match}${if (verdict.match.fallback) " (language fallback)" else ""}")
        if (com.enigmacast.domain.torrent.smart.AudioLanguageCheck.shouldFailOver(verdict, enforce, claimed)) return com.enigmacast.domain.torrent.smart.FailureReason.LANGUAGE_UNAVAILABLE
        val audioTags = com.enigmacast.domain.torrent.smart.LanguageCodes.playerTags(
            s.audioPrimary.resolve(streamOriginalLanguage),
            s.audioSecondary.resolve(streamOriginalLanguage),
        )
        if (!s.autoAudioTrack) return null
        val pick = verdict.pick
        val builder = p.trackSelectionParameters.buildUpon()
            .apply { if (audioTags.isNotEmpty()) setPreferredAudioLanguages(*audioTags) }
        if (pick != null) {
            val (group, index) = entries[pick]
            if (!group.isTrackSelected(index)) {
                builder.setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, index))
            }
        }
        p.trackSelectionParameters = builder.build()
        return null
    }

    /** Settings › Torrent › automatic subtitles: the preferred embedded track (or none with "forced only" and no forced track). */
    private fun selectAutoTextTrack(p: ExoPlayer): Boolean {
        val s = selection
        if (!s.autoSelect || !s.autoSubtitles) return false
        if (!com.enigmacast.playback.SubtitleSafety.canSwitchEmbedded(p.isCurrentMediaItemSeekable, p.currentPosition)) return true
        val entries = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
            .flatMap { g -> (0 until g.length).filter { g.isTrackSupported(it) && g.getTrackFormat(it).id?.startsWith(EXTERNAL_PREFIX) != true }.map { g to it } }
        val infos = entries.map { (g, i) -> g.getTrackFormat(i).let { f -> com.enigmacast.domain.torrent.smart.TextTrackInfo(f.language, f.selectionFlags and C.SELECTION_FLAG_FORCED != 0) } }
        val pick = com.enigmacast.domain.torrent.smart.SubtitlePicker.choose(infos, s)
        EnigmaLog.smart("smart: subtitles ${infos.joinToString { (it.language ?: "und") + if (it.forced) "(forced)" else "" }} -> ${pick?.let { infos[it].language } ?: "none"}")
        if (pick == null) return s.forcedSubtitlesOnly
        val (group, index) = entries[pick]
        holdAutoText = true
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, index)).build()
        holdAutoText = false
        return true
    }

    private fun playerFailure(error: PlaybackException): com.enigmacast.domain.torrent.smart.FailureReason = when (error.errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED, PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FAILED, PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED, PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        -> com.enigmacast.domain.torrent.smart.FailureReason.CODEC_UNSUPPORTED
        PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        -> com.enigmacast.domain.torrent.smart.FailureReason.FILE_UNAVAILABLE
        else -> if (error.errorCode in 2000..2999) com.enigmacast.domain.torrent.smart.FailureReason.ENGINE_ERROR
        else com.enigmacast.domain.torrent.smart.FailureReason.PLAYER_ERROR
    }

    /** The playing candidate failed: stop it (session and player), remember it, and try the next one at the same place. */
    private fun autoFail(reason: com.enigmacast.domain.torrent.smart.FailureReason) {
        val run = autoRun ?: return
        // Out of the player callback first (releasing the player inside its own listener is unsafe).
        viewModelScope.launch {
            kotlinx.coroutines.yield()
            if (autoRun !== run) return@launch
            val c = run.current
            val at = player?.currentPosition ?: 0L
            EnigmaLog.smart("smart: failover $reason on ${c?.key?.take(12) ?: "?"} at ${at / 1000}s, attempt ${run.plan.attempts}/${run.plan.maxAttempts}")
            val exclude = run.settings.excludeFailed
            c?.let { failed ->
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    streamHistory.update { com.enigmacast.domain.torrent.smart.StreamHistory.failure(it, failed.key, System.currentTimeMillis(), exclude) }
                }
            }
            if (autoRun !== run) return@launch
            val more = run.plan.fail(reason)
            val keepAt = if (run.ready) at.takeIf { it >= ResumePolicy.MIN_RESUME_MS } else seekOnStart
            // The failed session goes completely: player, torrent and its files.
            releasePlayback()
            autoBanner = null
            if (!more) {
                autoRun = null
                EnigmaLog.smart("smart: no more candidates after $reason")
                overlay = TorrentOverlay.AutoFailed(run.title, run.subtitle, reason, noStreams = false)
                return@launch
            }
            seekOnStart = keepAt
            overlay = TorrentOverlay.Loading(run.title, run.subtitle, streamLogo, AutoProgress(com.enigmacast.domain.torrent.smart.AutoStatus.TRYING_ALTERNATIVE, run.plan.attempts, run.plan.maxAttempts))
            autoJob?.cancel()
            autoJob = viewModelScope.launch { prepareAndPlay(run, retrying = true) }
        }
    }

    /** Stops any automatic run: no retry after a cancel or leaving playback. */
    private fun cancelAuto() {
        val run = autoRun
        autoRun = null
        run?.plan?.cancel()
        autoJob?.cancel()
        autoJob = null
        autoBanner = null
        if (run != null) EnigmaLog.smart("smart: run cancelled after ${run.plan.attempts} attempt(s)")
    }

    /** The failure dialog: 0 Retry, 1 Select stream manually, 2 Cancel. */
    fun answerAutoFailed(choice: Int) {
        val o = overlay as? TorrentOverlay.AutoFailed ?: return
        val last = lastAuto?.takeIf { it.first.key == o.title.key }
        when (choice) {
            0 -> {
                val streams = last?.third
                if (streams == null) { openAuto(o.title, streamSeason, streamEpisode, o.subtitle); return }
                // A fresh chance for the streams that failed in this title's last run.
                viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    val keys = streams.map(com.enigmacast.domain.torrent.smart.SmartStreamSelector::keyOf)
                    streamHistory.update { com.enigmacast.domain.torrent.smart.StreamHistory.clearExclusions(it, keys) }
                }.invokeOnCompletion {
                    viewModelScope.launch {
                        if (overlay !is TorrentOverlay.AutoFailed) return@launch
                        overlay = TorrentOverlay.Loading(o.title, o.subtitle, streamLogo, AutoProgress(com.enigmacast.domain.torrent.smart.AutoStatus.ANALYZING))
                        stepJob?.cancel()
                        stepJob = viewModelScope.launch { runAuto(o.title, o.subtitle, lastAutoKey, streams) }
                    }
                }
            }
            1 -> {
                val streams = last?.third
                if (streams == null) { openStreamList(o.title, streamSeason, streamEpisode, o.subtitle); return }
                overlay = TorrentOverlay.Streams(o.title, o.subtitle, streams, false, lastAutoKey, null)
                stepJob?.cancel()
                stepJob = viewModelScope.launch {
                    val ranking = rank(o.title, streams)
                    (overlay as? TorrentOverlay.Streams)?.takeIf { it.title.key == o.title.key }?.let { overlay = it.copy(selection = ranking) }
                }
            }
            else -> overlay = TorrentOverlay.None
        }
    }

    /** Loading page "Select manually" during automatic selection: stop it and open the list. */
    fun autoToManual() {
        val o = overlay as? TorrentOverlay.Loading ?: return
        val streams = lastAuto?.takeIf { it.first.key == o.title.key }?.third
        cancelAuto()
        stepJob?.cancel()
        loadJob?.cancel()
        engine.stop()
        TorrentStreamingService.stop(context)
        if (streams == null) { openStreamList(o.title, streamSeason, streamEpisode, o.subtitle); return }
        overlay = TorrentOverlay.Streams(o.title, o.subtitle, streams, false, lastAutoKey, null)
        stepJob = viewModelScope.launch {
            val ranking = rank(o.title, streams)
            (overlay as? TorrentOverlay.Streams)?.takeIf { it.title.key == o.title.key }?.let { overlay = it.copy(selection = ranking) }
        }
    }

    /** Download speed, peers and buffer of the torrent session (null for a direct link). */
    fun sessionProgress(): kotlinx.coroutines.flow.StateFlow<com.enigmacast.torrent.TorrentProgress> = engine.progress

    // Last in the class: these collectors run at once and use the state declared above.
    init {
        viewModelScope.launch { library.openRequest.collect { if (it != null) handleOpenRequest() } }
        viewModelScope.launch { library.favorites.collect { favoriteVersion++ } }
    }

    companion object {
        private const val HINT_KEY = "passthrough_hint_shown"
        const val SEARCH_DEBOUNCE_MS = 450L
        private const val EXTERNAL_PREFIX = "ext:"
    }
}
