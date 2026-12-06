package com.enigmacast.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.enigmacast.R
import com.enigmacast.data.tmdb.TmdbJson
import com.enigmacast.domain.films.HomeFilm
import com.enigmacast.ui.components.EnigmaGlassIconButton
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.EnigmaType
import com.enigmacast.ui.theme.MinimalScrolling
import kotlinx.coroutines.launch

/** Poster width on the carousel row. Narrower than the grid so the hero (title, plot, buttons) fits above it. */
internal const val CarouselPosterWidthDp = 80f

/**
 * Browse page for one row of titles. The focused title's backdrop, plot and actions fill the
 * page; the posters sit along the bottom. Colours come from the active skin.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun TitleCarousel(
    film: HomeFilm?,
    rowTitle: String,
    listState: LazyListState,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
    playFocus: FocusRequester,
    posterFocus: FocusRequester,
    /** Where Up from the row arrows goes. Default when the hero has no action buttons. */
    arrowUp: FocusRequester = playFocus,
    modifier: Modifier = Modifier,
    onRowFocused: () -> Unit = {},
    /** Title, plot and, for a series, the episodes. Scrolls when it is taller than the room above the buttons. */
    hero: @Composable () -> Unit,
    /** Play and the icon row. Kept on screen even when the plot is long. */
    actions: @Composable () -> Unit = {},
    extras: @Composable () -> Unit = {},
    posters: LazyListScope.() -> Unit,
) {
    val heroScroll = rememberScrollState()
    val pageScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(film?.movie?.id) {
        heroScroll.scrollTo(0)
        pageScroll.scrollTo(0)
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewport = maxHeight
        Box(Modifier.fillMaxSize()) {
            CarouselBackdrop(film)
            // The first screen is exactly one viewport: hero on top, posters along the bottom.
            // Similar titles and cast sit under that screen and scroll in when focused. Poster
            // focus brings the whole first screen back, so the title does not stay scrolled off.
            MinimalScrolling {
                Column(Modifier.fillMaxSize().verticalScroll(pageScroll)) {
                    Column(Modifier.fillMaxWidth().height(viewport).padding(start = 8.dp, end = 8.dp, top = 4.dp)) {
                        Column(Modifier.weight(1f)) {
                            MinimalScrolling {
                                Column(Modifier.weight(1f).verticalScroll(heroScroll)) {
                                    hero()
                                }
                            }
                            actions()
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                rowTitle,
                                color = EnigmaColors.Text,
                                fontSize = 16.sp,
                                fontWeight = EnigmaType.Strong,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (onPrevious != null || onNext != null) {
                                EnigmaGlassIconButton(
                                    icon = Icons.Filled.KeyboardArrowLeft,
                                    contentDescription = stringResource(R.string.browse_previous),
                                    onClick = { onPrevious?.invoke() },
                                    modifier = Modifier.focusProperties {
                                        up = arrowUp
                                        down = posterFocus
                                        left = FocusRequester.Cancel
                                    },
                                )
                                Spacer(Modifier.padding(4.dp))
                                EnigmaGlassIconButton(
                                    icon = Icons.Filled.KeyboardArrowRight,
                                    contentDescription = stringResource(R.string.browse_next),
                                    onClick = { onNext?.invoke() },
                                    modifier = Modifier.focusProperties {
                                        up = arrowUp
                                        down = posterFocus
                                        right = FocusRequester.Cancel
                                    },
                                )
                            }
                        }
                        LazyRow(
                            state = listState,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            modifier = Modifier.fillMaxWidth().height(170.dp).onFocusChanged {
                                if (it.hasFocus) {
                                    onRowFocused()
                                    scope.launch {
                                        heroScroll.scrollTo(0)
                                        pageScroll.scrollTo(0)
                                    }
                                }
                            }.focusGroup(),
                            content = posters,
                        )
                    }
                    extras()
                }
            }
        }
    }
}

/** Title, kind and plot of the focused card. Actions and episodes are the caller's. */
@Composable
internal fun CarouselHeadline(
    film: HomeFilm,
    kindLabel: String,
    plot: String,
    episodeLine: String? = null,
) {
    val movie = film.movie
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 72.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Badge(kindLabel, EnigmaColors.Accent)
        TitleOrLogo(film, height = 32.dp, fontSize = 22.sp)
        if (!episodeLine.isNullOrBlank()) {
            Text(episodeLine, color = EnigmaColors.Cyan, fontSize = 15.sp, fontWeight = EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RatingStars(movie.voteAverage, size = 13.sp)
            movie.year?.let { Text(it.toString(), color = EnigmaColors.Muted, fontSize = 13.sp) }
            movie.runtimeMin?.takeIf { it > 0 }?.let { Text(stringResource(R.string.home_runtime, it), color = EnigmaColors.Muted, fontSize = 13.sp) }
            if (movie.certification.isNotBlank()) {
                Text(movie.certification, color = EnigmaColors.Text, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 2.dp))
            }
        }
        val genres = movie.genres.joinToString(" · ")
        if (genres.isNotBlank()) Text(genres, color = EnigmaColors.Cyan, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (plot.isNotBlank()) {
            Text(plot, color = EnigmaColors.Muted, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CarouselBackdrop(film: HomeFilm?) {
    val path = film?.movie?.backdropPath
    Box(Modifier.fillMaxSize()) {
        if (path != null) {
            AsyncImage(
                model = TmdbJson.image(path, "w1280"),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to EnigmaColors.Canvas,
                    0.55f to EnigmaColors.Canvas.copy(alpha = 0.82f),
                    1f to EnigmaColors.Canvas.copy(alpha = 0.25f),
                ),
            ),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to EnigmaColors.Canvas)))
    }
}
