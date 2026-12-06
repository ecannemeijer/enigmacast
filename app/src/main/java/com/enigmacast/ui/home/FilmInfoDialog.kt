@file:OptIn(ExperimentalLayoutApi::class)

package com.enigmacast.ui.home

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow

import com.enigmacast.ui.theme.skinCanvas
import com.enigmacast.ui.theme.skinPane
import com.enigmacast.ui.theme.EnigmaType
import com.enigmacast.ui.theme.skinShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.enigmacast.R
import com.enigmacast.data.tmdb.TmdbJson
import com.enigmacast.domain.films.EveningFit
import com.enigmacast.domain.films.HomeFilm
import com.enigmacast.domain.films.TmdbCastMember
import com.enigmacast.domain.model.BouquetEntry
import com.enigmacast.ui.components.EnigmaGlassButton
import com.enigmacast.ui.components.EnigmaGlassIconButton
import com.enigmacast.ui.components.EnigmaIconAction
import com.enigmacast.ui.components.EnigmaProgramProgress
import com.enigmacast.ui.remote.Picon
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.NavigationSoundsForWindow
import com.enigmacast.ui.theme.requestWhenReady

/**
 * Netflix/Disney+-style info page over the whole screen. Focus starts on Watch; Back closes.
 * Down from the buttons reaches the cast row, which scrolls sideways.
 */
@Composable
fun FilmInfoDialog(
    film: HomeFilm,
    nowSec: Long,
    autoSwitchSet: Boolean,
    recordingSet: Boolean,
    onWatch: () -> Unit,
    onSchedule: () -> Unit,
    onRecord: () -> Unit,
    onClose: () -> Unit,
    picon: suspend (BouquetEntry) -> ImageBitmap?,
    cachedPicon: (BouquetEntry) -> ImageBitmap?,
    channel: BouquetEntry,
    /** IPTV film or series: Play / Resume instead of channel, schedule and record; [VodDetail.below] (seasons and episodes) instead of the cast. */
    vod: VodDetail? = null,
    /** This page as a place "where to watch" on its actor pages can come back to (null: no way back). */
    trail: com.enigmacast.domain.person.TrailOrigin? = null,
    /**
     * OK on a similar title. Null opens it on the Torrent page.
     * The Torrent page itself replaces this info page, so Back returns to the title it came from.
     */
    onOpenSimilar: ((com.enigmacast.domain.torrent.TmdbTitle) -> Unit)? = null,
    /** Home wind-down clock, or 0 when that row is off. VOD pages leave this at 0. */
    windDownDeadlineSec: Long = 0L,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
      androidx.compose.runtime.CompositionLocalProvider(com.enigmacast.ui.person.LocalTrailOrigin provides trail) {
        NavigationSoundsForWindow()
        val watchFocus = remember { FocusRequester() }
        LaunchedEffect(film.key) { watchFocus.requestWhenReady() }
        val movie = film.movie
        val airing = film.event.isAiring(nowSec)
        val ended = film.event.endEpochSec <= nowSec
        val focusedEpisode = vod?.focusedEpisode
        // A series: the focused episode's plot first, else this episode's guide text, else the show overview.
        val seriesPlot = filmInfoPlot(movie.isSeries, movie.overview, film.event.description)
        val plot = focusedEpisode?.plot?.takeIf { it.isNotBlank() } ?: seriesPlot
        val runtimeMin = focusedEpisode?.runtimeMin ?: movie.runtimeMin?.takeIf { it > 0 }
        // Seasons + episodes stay on screen with the header (no vertical scroll of the top).
        val pinBelow = vod?.below != null
        var showPlot by remember(film.key) { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().skinCanvas()) {
            if (movie.backdropPath != null) {
                AsyncImage(
                    model = TmdbJson.image(movie.backdropPath, "w1280"),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(0f to EnigmaColors.Canvas, 0.55f to EnigmaColors.Canvas.copy(alpha = 0.82f), 1f to EnigmaColors.Canvas.copy(alpha = 0.2f)),
                ),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to EnigmaColors.Canvas)))
            // The page scrolls: the plot stays readable, then similar titles, then the cast.
            val scroll = androidx.compose.foundation.rememberScrollState()
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(horizontal = EnigmaColors.SafeHorizontal, vertical = EnigmaColors.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(if (pinBelow) 8.dp else 10.dp),
            ) {
                val posterW = if (pinBelow) 104.dp else 150.dp
                val posterH = if (pinBelow) 156.dp else 225.dp
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier
                            .width(posterW)
                            .height(posterH)
                            .clip(skinShape(12.dp))
                            .background(EnigmaColors.Card)
                            .border(1.dp, EnigmaColors.GlassEdge, skinShape(12.dp)),
                    ) {
                        if (movie.posterPath != null) {
                            AsyncImage(
                                model = TmdbJson.image(movie.posterPath, "w342"),
                                contentDescription = film.displayTitle,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Column(
                        // width(0.dp) + weight: the action row's min width must not be used
                        // as this column's width, or a wide Download button row measures the
                        // flexible plot text at 0 height and it disappears.
                        Modifier.weight(1f).width(0.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        TitleOrLogo(film, height = if (pinBelow) 40.dp else 56.dp, fontSize = if (pinBelow) 22.sp else 28.sp)
                        if (focusedEpisode != null) {
                            val code = stringResource(R.string.osd_episode_code, focusedEpisode.season, focusedEpisode.episode)
                            val name = focusedEpisode.title
                            Text(
                                if (name.isBlank()) code else "$code  $name",
                                color = EnigmaColors.Cyan,
                                fontSize = 15.sp,
                                fontWeight = EnigmaType.Strong,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RatingStars(movie.voteAverage, size = 13.sp)
                            movie.year?.let { Text(it.toString(), color = EnigmaColors.Muted, fontSize = 13.sp) }
                            runtimeMin?.let { Text(stringResource(R.string.home_runtime, it), color = EnigmaColors.Muted, fontSize = 13.sp) }
                            focusedEpisode?.airDate?.let { Text(it, color = EnigmaColors.Muted, fontSize = 13.sp) }
                            if (movie.isSeries && focusedEpisode == null) {
                                movie.seasons?.let { Text(androidx.compose.ui.res.pluralStringResource(R.plurals.series_seasons, it, it), color = EnigmaColors.Muted, fontSize = 13.sp) }
                                com.enigmacast.domain.series.EpisodeLabel.parse(film.event)?.text()?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, color = EnigmaColors.Cyan, fontSize = 13.sp, fontWeight = EnigmaType.Strong)
                                }
                            }
                            if (movie.certification.isNotBlank()) {
                                Text(
                                    movie.certification,
                                    color = EnigmaColors.Text,
                                    fontSize = 11.sp,
                                    modifier = Modifier.border(1.dp, EnigmaColors.Muted, skinShape(4.dp)).padding(horizontal = 5.dp),
                                )
                            }
                            if (airing) Badge(stringResource(R.string.home_live), LiveRed)
                        }
                        if (!pinBelow) {
                            val genres = movie.genres.joinToString(" · ")
                            val line = listOf(genres, movie.tagline).filter { it.isNotBlank() }.joinToString("  —  ")
                            if (line.isNotBlank()) {
                                Text(line, color = EnigmaColors.Cyan, fontSize = 13.sp)
                            }
                        }
                        if (plot.isNotBlank()) {
                            Text(
                                plot,
                                color = EnigmaColors.Muted,
                                fontSize = 14.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (movie.directors.isNotEmpty() && !pinBelow) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.home_director), color = EnigmaColors.Subtle, fontSize = 13.sp)
                                Text(movie.directors.joinToString(", "), color = EnigmaColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (vod == null && EveningFit.endsAfter(film.event.endEpochSec, windDownDeadlineSec.takeIf { it > 0L })) {
                            Text(
                                stringResource(R.string.home_ends_after, FilmFormat.time(windDownDeadlineSec)),
                                color = EnigmaColors.Accent,
                                fontSize = 14.sp,
                            )
                        }
                        if (vod == null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Picon(channel, picon, cachedPicon, Modifier.size(width = 44.dp, height = 26.dp), fallbackSize = 9.sp)
                            Text(film.candidate.channelName, color = EnigmaColors.Text, fontSize = 14.sp, fontWeight = EnigmaType.Strong, maxLines = 1)
                            Text(FilmFormat.slot(film), color = EnigmaColors.Accent, fontSize = 14.sp)
                            if (autoSwitchSet) Badge(stringResource(R.string.home_scheduled), EnigmaColors.Accent)
                            if (recordingSet) Badge(stringResource(R.string.home_recording_set), LiveRed)
                        }
                        if (airing && vod == null) EnigmaProgramProgress(film.event.progress(nowSec), Modifier.width(320.dp))
                        if (vod?.watch != null) com.enigmacast.ui.components.VodWatchLine(vod.watch)
                        if (vod != null) VodActions(vod, plot, movie.isSeries, movie.id, watchFocus, onPlot = { showPlot = true }, onFocused = { scope.launch { scroll.animateScrollTo(0) } })
                        if (vod == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp).onFocusChanged { if (it.hasFocus) scope.launch { scroll.animateScrollTo(0) } }) {
                            EnigmaGlassButton(
                                stringResource(if (airing || ended) R.string.home_watch else R.string.home_watch_channel),
                                onWatch,
                                Modifier.focusRequester(watchFocus),
                            )
                            if (!airing && !ended) {
                                EnigmaGlassButton(
                                    stringResource(if (autoSwitchSet) R.string.autoswitch_cancel_action else R.string.home_schedule),
                                    onSchedule,
                                )
                            }
                            if (!ended) {
                                EnigmaGlassButton(stringResource(if (recordingSet) R.string.home_recording_set else R.string.home_record), onRecord)
                            }
                            if (plot.length > PLOT_MORE_CHARS) {
                                EnigmaGlassButton(stringResource(R.string.home_more), { showPlot = true })
                            }
                            EnigmaGlassButton(stringResource(R.string.home_close), onClose)
                        }
                    }
                }
                if (pinBelow) {
                    Box(Modifier.fillMaxWidth()) {
                        vod?.below?.let { it() }
                    }
                }
                FilmBrowseExtras(film, onOpenSimilar)
            }
            if (showPlot) {
                PlotDialog(film.displayTitle, plot, onClose = { showPlot = false })
            }
        }
      }
    }
}

internal const val PLOT_MORE_CHARS = 260

/** Plot on the film / series info page. IPTV items carry it on the movie overview. */
internal fun filmInfoPlot(isSeries: Boolean, overview: String, eventDescription: String): String =
    if (isSeries) eventDescription.ifBlank { overview } else overview.ifBlank { eventDescription }


/** Focused episode shown in the series header (title, number, plot, length, air date). */
data class VodFocusedEpisode(
    val title: String,
    val season: Int,
    val episode: Int,
    val plot: String,
    val runtimeMin: Int? = null,
    val airDate: String? = null,
)

/** The IPTV part of [FilmInfoDialog]. */
data class VodDetail(
    val onPlay: (() -> Unit)?,
    val resumeLabel: String? = null,
    val onResume: (() -> Unit)? = null,
    val below: (@Composable () -> Unit)? = null,
    /** When an episode card is focused, the header shows this instead of the series plot alone. */
    val focusedEpisode: VodFocusedEpisode? = null,
    /** Library › IPTV favorites: Add / Remove toggle (null hides the button). */
    val favorite: Boolean = false,
    val onFavorite: (() -> Unit)? = null,
    /** A film's progress / watched mark (IPTV and Torrent); series show theirs on the episodes. */
    val watch: com.enigmacast.data.db.EpisodeHistoryRow? = null,
    val onDownload: (() -> Unit)? = null,
    val downloadLabel: String? = null,
    val onDownloadSeason: (() -> Unit)? = null,
    /** Torrent with automatic stream selection on: open the stream list instead of playing the recommended one. */
    val onChooseStream: (() -> Unit)? = null,
    val chooseStreamLabel: String? = null,
)

/**
 * Play and Trailer on one row. Library, download, season, stream and the full plot sit
 * under them as icons, so a long title never wraps the row. Back still closes the page.
 */
@Composable
internal fun VodActions(
    vod: VodDetail,
    plot: String,
    isSeries: Boolean,
    rawId: Int,
    watchFocus: FocusRequester,
    onPlot: () -> Unit,
    onFocused: () -> Unit,
    /** Where Down leaves the icon row (or Play, when that row is absent). */
    belowFocus: FocusRequester? = null,
) {
    val below = remember { FocusRequester() }
    val playShown = (vod.resumeLabel != null && vod.onResume != null) || vod.onPlay != null
    val lead = when {
        vod.onFavorite != null -> "library"
        vod.onDownload != null -> "download"
        vod.onDownloadSeason != null -> "season"
        vod.onChooseStream != null -> "stream"
        plot.length > PLOT_MORE_CHARS -> "more"
        else -> null
    }
    val tail = when {
        plot.length > PLOT_MORE_CHARS -> "more"
        vod.onChooseStream != null -> "stream"
        vod.onDownloadSeason != null -> "season"
        vod.onDownload != null -> "download"
        vod.onFavorite != null -> "library"
        else -> null
    }
    val down = if (lead != null) below else belowFocus
    fun slot(id: String): Modifier = Modifier
        .then(if (id == lead) Modifier.focusRequester(below) else Modifier)
        .then(if (!playShown && id == lead) Modifier.focusRequester(watchFocus) else Modifier)
        .focusProperties {
            if (id == lead) left = FocusRequester.Cancel
            if (id == tail) right = FocusRequester.Cancel
            if (belowFocus != null) this.down = belowFocus
        }
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).onFocusChanged { if (it.hasFocus) onFocused() }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (vod.resumeLabel != null && vod.onResume != null) {
                EnigmaGlassButton(
                    vod.resumeLabel,
                    vod.onResume,
                    Modifier.focusRequester(watchFocus).downTo(down),
                    icon = Icons.Filled.PlayArrow,
                    compact = true,
                )
                vod.onPlay?.let {
                    EnigmaGlassButton(
                        stringResource(R.string.iptv_play_start),
                        it,
                        Modifier.downTo(down),
                        icon = Icons.Filled.Refresh,
                        compact = true,
                    )
                }
            } else if (vod.onPlay != null) {
                EnigmaGlassButton(
                    stringResource(R.string.iptv_play),
                    vod.onPlay,
                    Modifier.focusRequester(watchFocus).downTo(down),
                    icon = Icons.Filled.PlayArrow,
                    compact = true,
                )
            }
            TrailerActions(isSeries, rawId, down, initialFocus = if (playShown || lead != null) null else watchFocus)
        }
        if (lead != null) {
            val genericDownload = stringResource(R.string.iptv_download)
            val downloadLabel = vod.downloadLabel?.takeIf { it.isNotBlank() && it != genericDownload }
                ?: stringResource(R.string.info_download)
            Row(
                Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                vod.onFavorite?.let { toggle ->
                    EnigmaIconAction(
                        icon = if (vod.favorite) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        label = stringResource(if (vod.favorite) R.string.info_library_in else R.string.info_library),
                        onClick = toggle,
                        modifier = slot("library"),
                    )
                }
                vod.onDownload?.let { action ->
                    EnigmaIconAction(
                        icon = Icons.Filled.Download,
                        label = downloadLabel,
                        onClick = action,
                        modifier = slot("download"),
                    )
                }
                vod.onDownloadSeason?.let { action ->
                    EnigmaIconAction(
                        icon = Icons.Filled.VideoLibrary,
                        label = stringResource(R.string.info_season),
                        onClick = action,
                        modifier = slot("season"),
                    )
                }
                vod.onChooseStream?.let { action ->
                    EnigmaIconAction(
                        icon = Icons.AutoMirrored.Filled.List,
                        label = stringResource(R.string.info_stream),
                        onClick = action,
                        modifier = slot("stream"),
                    )
                }
                if (plot.length > PLOT_MORE_CHARS) {
                    EnigmaIconAction(
                        icon = Icons.Filled.Info,
                        label = stringResource(R.string.home_more),
                        onClick = onPlot,
                        modifier = slot("more"),
                    )
                }
            }
        }
    }
}

private fun Modifier.downTo(target: FocusRequester?): Modifier =
    if (target == null) this else focusProperties { down = target }

/**
 * Trailer for an IPTV or torrent film or series. Hidden until a YouTube trailer is known.
 * Extra clips open from the chevron beside the button, not from a second full-width pill.
 */
@Composable
private fun TrailerActions(isSeries: Boolean, rawId: Int, down: FocusRequester?, initialFocus: FocusRequester?) {
    val model = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel<com.enigmacast.ui.trailer.TrailerViewModel>()
    val trailerFocus = remember { FocusRequester() }
    var restore by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(isSeries, rawId) { model.prepare(isSeries, rawId) }
    androidx.compose.runtime.LaunchedEffect(restore) {
        if (restore > 0) trailerFocus.requestWhenReady()
    }
    if (model.clips.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            EnigmaGlassButton(
                stringResource(R.string.trailer_watch),
                model::playBest,
                Modifier
                    .focusRequester(trailerFocus)
                    .then(if (initialFocus != null) Modifier.focusRequester(initialFocus) else Modifier)
                    .downTo(down)
                    .then(if (model.clips.size > 1) Modifier else Modifier.focusProperties { right = FocusRequester.Cancel }),
                icon = Icons.Filled.Movie,
                compact = true,
            )
            if (model.clips.size > 1) {
                EnigmaGlassIconButton(
                    icon = Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.trailer_select),
                    onClick = model::showChoices,
                    modifier = Modifier.downTo(down).focusProperties { right = FocusRequester.Cancel },
                )
            }
        }
    }
    if (model.choosing) {
        com.enigmacast.ui.theme.TvChoiceDialog(
            title = stringResource(R.string.trailer_select),
            message = stringResource(R.string.trailer_official),
            choices = model.clips.map { clip ->
                clip.name.ifBlank { stringResource(R.string.trailer_official) }
            },
            onChoose = model::play,
            onDismiss = model::dismissChoices,
            stacked = true,
        )
    }
    if (model.open) {
        com.enigmacast.ui.trailer.TrailerPlayerScreen(
            clips = model.clips,
            startIndex = model.startIndex,
            autoPlay = model.autoPlay,
            fullscreen = model.fullscreen,
            owner = model.owner,
            onClose = {
                model.close()
                restore += 1
            },
        )
    }
}

/** "More": the whole plot (and tagline) in a small window; Back or OK closes it. */
@Composable
internal fun PlotDialog(title: String, plot: String, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        NavigationSoundsForWindow()
        val close = remember { FocusRequester() }
        LaunchedEffect(Unit) { close.requestWhenReady() }
        Column(
            Modifier
                .width(620.dp)
                .background(EnigmaColors.Selected, skinShape(14.dp))
                .border(1.dp, EnigmaColors.CardBorder, skinShape(14.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = EnigmaColors.Text, fontSize = 20.sp, fontWeight = EnigmaType.Strong)
            Text(plot, color = EnigmaColors.Muted, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 14, overflow = TextOverflow.Ellipsis)
            EnigmaGlassButton(stringResource(R.string.home_close), onClose, Modifier.focusRequester(close))
        }
    }
}

/**
 * Similar titles, then the cast. [firstFocus] lands on whichever row is actually there.
 * [up] is where Up from that first card goes (the poster row on the carousel).
 */
@Composable
internal fun FilmBrowseExtras(
    film: HomeFilm,
    onOpenSimilar: ((com.enigmacast.domain.torrent.TmdbTitle) -> Unit)? = null,
    firstFocus: FocusRequester? = null,
    up: FocusRequester? = null,
    onReady: (Boolean) -> Unit = {},
) {
    val movie = film.movie
    val similarModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel<SimilarViewModel>()
    LaunchedEffect(movie.id, movie.isSeries) { similarModel.prepare(movie.isSeries, movie.id) }
    val similarTitles = similarModel.titles
    val hasCast = movie.cast.isNotEmpty() || movie.directors.isNotEmpty()
    val ready = similarTitles.isNotEmpty() || hasCast
    LaunchedEffect(ready) { onReady(ready) }
    if (!ready) return
    val lead = firstFocus ?: remember { FocusRequester() }
    val castFocus = remember { FocusRequester() }
    if (similarTitles.isNotEmpty()) {
        val nav = com.enigmacast.ui.person.LocalTitleNavigation.current
        SimilarRow(
            similarTitles,
            lead,
            down = if (hasCast) castFocus else FocusRequester.Cancel,
            up = up,
        ) { title ->
            if (onOpenSimilar != null) onOpenSimilar(title) else {
                similarModel.openOnTorrent(title)
                nav?.onTorrent?.invoke()
            }
        }
    }
    if (hasCast) {
        CastRow(
            movie.cast,
            movie.directors,
            firstFocus = if (similarTitles.isEmpty()) lead else castFocus,
            up = if (similarTitles.isEmpty()) up else null,
        )
    }
}

/** Similar titles above the cast. Down from the last poster continues to the cast. */
@Composable
private fun SimilarRow(
    titles: List<com.enigmacast.domain.torrent.TmdbTitle>,
    firstFocus: FocusRequester,
    down: FocusRequester,
    up: FocusRequester? = null,
    onOpen: (com.enigmacast.domain.torrent.TmdbTitle) -> Unit,
) {
    val focus = remember(titles) { List(titles.size) { FocusRequester() } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.home_similar), color = EnigmaColors.Text, fontSize = 15.sp, fontWeight = EnigmaType.Strong)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 2.dp, horizontal = 2.dp)) {
            itemsIndexed(titles, key = { _, it -> it.key }) { index, title ->
                SimilarCard(
                    title,
                    Modifier.focusRequester(if (index == 0) firstFocus else focus[index]).focusProperties {
                        if (index == 0) left = FocusRequester.Cancel
                        if (index == titles.lastIndex) right = FocusRequester.Cancel
                        if (index == 0 && up != null) this.up = up
                        this.down = down
                    },
                ) { onOpen(title) }
            }
        }
    }
}

@Composable
private fun SimilarCard(
    title: com.enigmacast.domain.torrent.TmdbTitle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier.width(112.dp).clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(168.dp)
                .clip(skinShape(8.dp))
                .background(EnigmaColors.Card)
                .border(if (focused) 2.dp else 1.dp, if (focused) EnigmaColors.Cyan else EnigmaColors.CardBorder, skinShape(8.dp)),
        ) {
            val poster = title.poster
            if (!poster.isNullOrBlank()) {
                AsyncImage(
                    model = poster,
                    contentDescription = title.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            title.title,
            color = if (focused) EnigmaColors.Text else EnigmaColors.Muted,
            fontSize = 12.sp,
            fontWeight = EnigmaType.Strong,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The cast of a film or series. OK on an actor opens their page (bio and filmography); Back
 * there returns to the same actor card.
 */
@Composable
private fun CastRow(
    actors: List<TmdbCastMember>,
    directors: List<String> = emptyList(),
    firstFocus: FocusRequester? = null,
    down: FocusRequester = FocusRequester.Cancel,
    up: FocusRequester? = null,
) {
    // The directors lead the row as cards of their own: OK opens their page (what they directed).
    val directorLabel = stringResource(R.string.home_director)
    val cast = remember(actors, directors, directorLabel) {
        directors.map { TmdbCastMember(it, directorLabel, null, director = true) } + actors
    }
    var actorIndex by remember { mutableStateOf<Int?>(null) }
    var returnTo by remember { mutableStateOf<Int?>(null) }
    val ownFocus = remember(cast) { List(cast.size) { FocusRequester() } }
    val focus = if (firstFocus != null && ownFocus.isNotEmpty()) listOf(firstFocus) + ownFocus.drop(1) else ownFocus
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.home_cast), color = EnigmaColors.Text, fontSize = 15.sp, fontWeight = EnigmaType.Strong)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 2.dp, horizontal = 2.dp)) {
            itemsIndexed(cast, key = { _, it -> it.name + it.character }) { index, member ->
                CastCard(
                    member,
                    Modifier.focusRequester(focus[index]).focusProperties {
                        if (index == 0) left = FocusRequester.Cancel
                        if (index == cast.lastIndex) right = FocusRequester.Cancel
                        if (index == 0 && up != null) this.up = up
                        this.down = down
                    },
                ) { actorIndex = index }
            }
        }
    }
    actorIndex?.let { index ->
        cast.getOrNull(index)?.let { member ->
            com.enigmacast.ui.person.ActorInfoDialog(member, onClose = {
                actorIndex = null
                returnTo = index
            })
        }
    }
    // Back from a title chosen on "where to watch": this page reopened, so its actor page opens again.
    val trail = com.enigmacast.ui.person.LocalTrailOrigin.current
    LaunchedEffect(cast, trail) {
        val origin = trail ?: return@LaunchedEffect
        val step = com.enigmacast.ui.person.TitleTrails.shared.takeRestore(origin) ?: return@LaunchedEffect
        val index = cast.indexOfFirst { com.enigmacast.domain.person.TitleTrail.actorKey(it.name, it.character) == step.actorKey }
        if (index >= 0) {
            com.enigmacast.ui.person.TitleTrails.shared.markCredit(step)
            actorIndex = index
        }
    }
    LaunchedEffect(returnTo) {
        val index = returnTo ?: return@LaunchedEffect
        returnTo = null
        kotlinx.coroutines.delay(60)
        runCatching { focus[index].requestFocus() }
    }
}

@Composable
internal fun CastCard(member: TmdbCastMember, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier.width(84.dp).clickable(interactionSource = interaction, indication = null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(EnigmaColors.Raised)
                .border(if (focused) 2.dp else 1.dp, if (focused) EnigmaColors.Cyan else EnigmaColors.CardBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (member.profilePath != null) {
                AsyncImage(
                    model = TmdbJson.image(member.profilePath, "w185"),
                    contentDescription = member.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text(member.name.split(' ').mapNotNull { it.firstOrNull() }.take(2).joinToString(""), color = EnigmaColors.Muted, fontSize = 16.sp)
            }
        }
        Text(member.name, color = if (focused) EnigmaColors.Text else EnigmaColors.Muted, fontSize = 11.sp, fontWeight = EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val role = member.character.ifBlank { if (member.director) stringResource(R.string.home_director) else "" }
        if (role.isNotBlank()) {
            Text(role, color = EnigmaColors.Subtle, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The same full-screen info page for a recording in My items: only Watch and Delete (Delete
 * asks first, in the caller). [detail] is channel · date · place; [progress] the watched part.
 */
@Composable
fun RecordingInfoDialog(
    film: HomeFilm,
    detail: String,
    progress: Float,
    watchLabel: String,
    onWatch: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        NavigationSoundsForWindow()
        val watchFocus = remember { FocusRequester() }
        LaunchedEffect(film.key) { watchFocus.requestWhenReady() }
        val movie = film.movie
        val plot = movie.overview.ifBlank { film.event.description }
        var showPlot by remember(film.key) { mutableStateOf(false) }
        Box(Modifier.fillMaxSize().skinCanvas()) {
            if (movie.backdropPath != null) {
                AsyncImage(
                    model = TmdbJson.image(movie.backdropPath, "w1280"),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(0f to EnigmaColors.Canvas, 0.55f to EnigmaColors.Canvas.copy(alpha = 0.82f), 1f to EnigmaColors.Canvas.copy(alpha = 0.2f)),
                ),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to EnigmaColors.Canvas)))
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = EnigmaColors.SafeHorizontal, vertical = EnigmaColors.SafeVertical),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    PosterBox(film, Modifier.width(150.dp).height(225.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        TitleOrLogo(film, height = 56.dp, fontSize = 28.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (movie.voteCount > 0) RatingStars(movie.voteAverage, size = 13.sp)
                            movie.year?.let { Text(it.toString(), color = EnigmaColors.Muted, fontSize = 13.sp) }
                            movie.runtimeMin?.let { Text(stringResource(R.string.home_runtime, it), color = EnigmaColors.Muted, fontSize = 13.sp) }
                        }
                        val genres = movie.genres.joinToString(" · ")
                        if (genres.isNotBlank()) Text(genres, color = EnigmaColors.Cyan, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (plot.isNotBlank()) {
                            Text(plot, color = EnigmaColors.Muted, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                        }
                        if (movie.directors.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.home_director), color = EnigmaColors.Subtle, fontSize = 13.sp)
                                Text(movie.directors.joinToString(", "), color = EnigmaColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Text(detail, color = EnigmaColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (progress > 0f) EnigmaProgramProgress(progress, Modifier.width(320.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                            EnigmaGlassButton(watchLabel, onWatch, Modifier.focusRequester(watchFocus))
                            EnigmaGlassButton(stringResource(R.string.myitems_delete), onDelete)
                            if (plot.length > PLOT_MORE_CHARS) EnigmaGlassButton(stringResource(R.string.home_more), { showPlot = true })
                        }
                    }
                }
                if (movie.cast.isNotEmpty() || movie.directors.isNotEmpty()) {
                    CastRow(movie.cast, movie.directors)
                }
            }
            if (showPlot) PlotDialog(film.displayTitle, plot, onClose = { showPlot = false })
        }
    }
}

/** TMDB poster, or a placeholder with the title when there is no match. */
@Composable
fun PosterBox(film: HomeFilm, modifier: Modifier) {
    Box(
        modifier
            .clip(skinShape(12.dp))
            .background(Brush.verticalGradient(listOf(EnigmaColors.Raised, EnigmaColors.Card)))
            .border(1.dp, EnigmaColors.GlassEdge, skinShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val poster = film.movie.posterPath
        if (poster != null) {
            AsyncImage(
                model = TmdbJson.image(poster, "w342"),
                contentDescription = film.displayTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            com.enigmacast.ui.components.DefaultArtwork(film.displayTitle, Modifier.fillMaxSize())
        }
    }
}
