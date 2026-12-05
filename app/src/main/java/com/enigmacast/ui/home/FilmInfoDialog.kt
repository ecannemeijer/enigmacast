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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.enigmacast.domain.films.HomeFilm
import com.enigmacast.domain.films.TmdbCastMember
import com.enigmacast.domain.model.BouquetEntry
import com.enigmacast.ui.components.EnigmaGlassButton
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
            // A series page pins the header. A film page still scrolls: header, then the rest, then cast.
            val scroll = androidx.compose.foundation.rememberScrollState()
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            val pageModifier = if (pinBelow) {
                Modifier.fillMaxSize().padding(horizontal = EnigmaColors.SafeHorizontal, vertical = EnigmaColors.SafeVertical)
            } else {
                Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = EnigmaColors.SafeHorizontal, vertical = EnigmaColors.SafeVertical)
            }
            Column(
                pageModifier,
                verticalArrangement = Arrangement.spacedBy(if (pinBelow) 8.dp else 10.dp),
            ) {
                val posterW = if (pinBelow) 104.dp else 150.dp
                val posterH = if (pinBelow) 156.dp else 225.dp
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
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
                                maxLines = if (pinBelow) 3 else Int.MAX_VALUE,
                                overflow = if (pinBelow) TextOverflow.Ellipsis else TextOverflow.Clip,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (movie.directors.isNotEmpty() && !pinBelow) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(stringResource(R.string.home_director), color = EnigmaColors.Subtle, fontSize = 13.sp)
                                Text(movie.directors.joinToString(", "), color = EnigmaColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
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
                        if (vod != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp).onFocusChanged { if (it.hasFocus) scope.launch { scroll.animateScrollTo(0) } }) {
                            if (vod.resumeLabel != null && vod.onResume != null) {
                                EnigmaGlassButton(vod.resumeLabel, vod.onResume, Modifier.focusRequester(watchFocus))
                                vod.onPlay?.let { EnigmaGlassButton(stringResource(R.string.iptv_play_start), it) }
                            } else if (vod.onPlay != null) {
                                EnigmaGlassButton(stringResource(R.string.iptv_play), vod.onPlay, Modifier.focusRequester(watchFocus))
                            }
                            TrailerActions(movie.isSeries, movie.id)
                            if (plot.length > PLOT_MORE_CHARS) {
                                EnigmaGlassButton(stringResource(R.string.home_more), { showPlot = true })
                            }
                            vod.onFavorite?.let { toggle ->
                                EnigmaGlassButton(stringResource(if (vod.favorite) R.string.iptv_library_remove else R.string.iptv_library_add), toggle)
                            }
                            vod.onDownload?.let { EnigmaGlassButton(vod.downloadLabel ?: stringResource(R.string.iptv_download), it) }
                            vod.onDownloadSeason?.let { EnigmaGlassButton(stringResource(R.string.iptv_download_season), it) }
                            vod.onChooseStream?.let { EnigmaGlassButton(vod.chooseStreamLabel.orEmpty(), it) }
                            EnigmaGlassButton(
                                stringResource(R.string.home_close),
                                onClose,
                                if (vod.onPlay == null && vod.onResume == null) Modifier.focusRequester(watchFocus) else Modifier,
                            )
                        }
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
                val belowContent = vod?.below
                if (pinBelow) {
                    Box(Modifier.weight(1f).fillMaxWidth().fillMaxHeight()) {
                        belowContent?.let { it() }
                    }
                } else {
                    // A series page shows its episodes first, then the cast under them.
                    belowContent?.let { it() }
                    if (movie.cast.isNotEmpty() || movie.directors.isNotEmpty()) {
                        CastRow(movie.cast, movie.directors)
                    }
                }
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
 * Trailer for an IPTV or torrent film or series. Hidden until a YouTube trailer is known,
 * and hidden on the live-TV info page (that page has no [vod] block).
 */
@Composable
private fun TrailerActions(isSeries: Boolean, rawId: Int) {
    val model = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel<com.enigmacast.ui.trailer.TrailerViewModel>()
    val trailerFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var restore by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(isSeries, rawId) { model.prepare(isSeries, rawId) }
    androidx.compose.runtime.LaunchedEffect(restore) {
        if (restore > 0) trailerFocus.requestWhenReady()
    }
    if (model.clips.isNotEmpty()) {
        EnigmaGlassButton(
            stringResource(R.string.trailer_watch),
            model::playBest,
            Modifier.focusRequester(trailerFocus),
        )
        if (model.clips.size > 1) {
            EnigmaGlassButton(stringResource(R.string.trailer_select), model::showChoices)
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
 * The cast of a film or series. OK on an actor opens their page (bio and filmography); Back
 * there returns to the same actor card.
 */
@Composable
private fun CastRow(actors: List<TmdbCastMember>, directors: List<String> = emptyList()) {
    // The directors lead the row as cards of their own: OK opens their page (what they directed).
    val directorLabel = stringResource(R.string.home_director)
    val cast = remember(actors, directors, directorLabel) {
        directors.map { TmdbCastMember(it, directorLabel, null, director = true) } + actors
    }
    var actorIndex by remember { mutableStateOf<Int?>(null) }
    var returnTo by remember { mutableStateOf<Int?>(null) }
    val focus = remember(cast) { List(cast.size) { FocusRequester() } }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.home_cast), color = EnigmaColors.Text, fontSize = 15.sp, fontWeight = EnigmaType.Strong)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 2.dp, horizontal = 2.dp)) {
            itemsIndexed(cast, key = { _, it -> it.name + it.character }) { index, member ->
                CastCard(
                    member,
                    Modifier.focusRequester(focus[index]).focusProperties {
                        // The last row of the page: no way out sideways or down.
                        if (index == 0) left = FocusRequester.Cancel
                        if (index == cast.lastIndex) right = FocusRequester.Cancel
                        down = FocusRequester.Cancel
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
