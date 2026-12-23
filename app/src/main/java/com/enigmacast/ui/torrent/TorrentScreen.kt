package com.enigmacast.ui.torrent

import com.enigmacast.domain.model.BrowseLayout
import com.enigmacast.ui.components.EpisodeProgressOverlay
import com.enigmacast.ui.home.CarouselHeadline
import com.enigmacast.ui.home.FilmBrowseExtras
import com.enigmacast.ui.home.PlotDialog
import com.enigmacast.ui.home.PosterCard
import com.enigmacast.ui.home.TitleCarousel
import com.enigmacast.ui.home.VodActions
import com.enigmacast.ui.home.VodDetail
import com.enigmacast.ui.home.filmInfoPlot
import com.enigmacast.ui.player.phoneVolumeSwipe
import com.enigmacast.ui.theme.skinCanvas
import com.enigmacast.ui.theme.skinPane
import com.enigmacast.ui.theme.focusRequesterIf
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import com.enigmacast.domain.torrent.TmdbEpisode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.enigmacast.R
import com.enigmacast.domain.torrent.StremioStreams
import com.enigmacast.domain.torrent.TorrentStreamFilter
import com.enigmacast.domain.torrent.TmdbTitle
import com.enigmacast.domain.torrent.TorrentKind
import com.enigmacast.domain.torrent.TorrentStream
import com.enigmacast.domain.xtream.XtreamItem
import com.enigmacast.domain.xtream.XtreamSection
import com.enigmacast.ui.theme.ChoiceChip
import com.enigmacast.ui.theme.CompactButton
import com.enigmacast.ui.theme.CompactListRow
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.animation.PosterFocus
import com.enigmacast.ui.animation.posterFocus
import com.enigmacast.ui.animation.posterFocusGlow
import com.enigmacast.ui.components.EnigmaFocusCard
import com.enigmacast.ui.components.EnigmaLoadingIndicator
import com.enigmacast.ui.theme.EnigmaType
import com.enigmacast.ui.theme.NavigationSoundsForWindow
import com.enigmacast.ui.theme.TvChoiceDialog
import com.enigmacast.ui.theme.TvTextField
import com.enigmacast.ui.theme.requestWhenReady
import com.enigmacast.ui.theme.skinShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Torrent: TMDB popular / search as a poster grid (Movies / Series tabs), streams from the
 * configured Stremio addon, a full-screen loading page while the torrent buffers, then the
 * VOD player with the recordings' seek bar and options row.
 */
@Composable
fun TorrentScreen(
    onBack: () -> Unit,
    model: TorrentViewModel = hiltViewModel(),
    /** Inside the dashboard: the left menu stays; the loading page and player open full screen on top. */
    dash: TorrentDash? = null,
) {
    DisposableEffect(Unit) {
        model.setForeground(true)
        onDispose { model.setForeground(false) }
    }
    LaunchedEffect(model.leaveTo) {
        val origin = model.leaveTo ?: return@LaunchedEffect
        model.consumeLeave()
        dash?.onLeave?.invoke(origin)
    }
    Box(Modifier.fillMaxSize().then(if (dash == null) Modifier.skinCanvas() else Modifier)) {
        when {
            dash != null -> {
                TorrentBrowser(model, onBack, dash)
                if (model.playing != null) FullScreenLayer(onBack = model::stopPlayback) { TorrentPlayer(model) }
            }
            model.playing != null -> TorrentPlayer(model)
            else -> TorrentBrowser(model, onBack, null)
        }
        // The info page stays under the streams dialog; it closes when playback starts.
        model.info?.let { i -> if (model.infoPresented && model.playing == null && model.overlay !is TorrentOverlay.Loading) TorrentInfoPage(i, model) }
        when (val o = model.overlay) {
            is TorrentOverlay.Streams -> StreamsDialog(o, model)
            is TorrentOverlay.ResumeSource -> TvChoiceDialog(
                title = stringResource(R.string.resume_title),
                message = listOf(o.title.title, o.subtitle, StremioStreams.release(o.stream)).filter { it.isNotBlank() }.joinToString("\n"),
                choices = listOf(
                    stringResource(R.string.resume_from, com.enigmacast.domain.resume.ResumePolicy.clock(o.atMs)),
                    stringResource(R.string.resume_start_over),
                    stringResource(R.string.torrent_resume_other_source),
                ),
                onChoose = model::answerResumeSource,
                onDismiss = model::dismissOverlay,
                stacked = true,
            )
            is TorrentOverlay.Loading -> if (model.cinema != null) Unit else if (dash != null) FullScreenLayer(onBack = model::cancelLoading) { LoadingPage(o, model) } else LoadingPage(o, model)
            is TorrentOverlay.LanguageMissing -> {
                val preferred = languageName(o.preferred)
                val secondary = languageName(o.secondary)
                TvChoiceDialog(
                    title = stringResource(R.string.smart_no_language_title, preferred),
                    message = listOf(o.title.title, o.subtitle).filter { it.isNotBlank() }.joinToString("\n"),
                    choices = o.choices.map { c ->
                        when (c) {
                            com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.ORIGINAL -> stringResource(R.string.smart_play_original)
                            com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.SECONDARY -> stringResource(R.string.smart_play_secondary, secondary)
                            com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.MANUAL -> stringResource(R.string.smart_choose_myself)
                            com.enigmacast.domain.torrent.smart.LanguageFallbackChoice.CANCEL -> stringResource(R.string.cancel)
                        }
                    },
                    onChoose = model::answerLanguageMissing,
                    onDismiss = { model.answerLanguageMissing(o.choices.lastIndex) },
                    stacked = true,
                )
            }
            is TorrentOverlay.AutoFailed -> TvChoiceDialog(
                title = stringResource(R.string.smart_failed_title),
                message = listOf(o.title.title, o.subtitle, failureText(o.reason, o.noStreams)).filter { it.isNotBlank() }.joinToString("\n"),
                choices = listOf(stringResource(R.string.smart_retry), stringResource(R.string.smart_select_manually), stringResource(R.string.cancel)),
                onChoose = model::answerAutoFailed,
                onDismiss = { model.answerAutoFailed(2) },
                stacked = true,
            )
            TorrentOverlay.None -> Unit
        }
        model.cinema?.let { face ->
            FullScreenLayer(onBack = model::cancelCinema) {
                com.enigmacast.ui.cinema.CinemaStage(
                    title = face.title,
                    year = face.year,
                    theme = face.theme,
                    showTitle = face.showTitle,
                    showStatus = face.showStatus,
                    status = stringResource(if (face.playIntro) R.string.cinema_status_intro else R.string.cinema_status_preparing),
                    allowSkip = face.allowSkip,
                    sound = face.sound,
                    volumePercent = face.volume,
                    curtains = face.curtains,
                    fade = face.fade,
                    playIntro = face.playIntro,
                    owner = model.cinemaOwner,
                    onFinished = model::finishCinemaIntro,
                    onCancel = model::cancelCinema,
                )
            }
        }
        if (model.cinemaIntermission && model.playing != null && !model.playerState.playing && model.playerState.playbackState == "READY") {
            com.enigmacast.ui.cinema.CinemaIntermission(model.cinemaTheme, model.playing)
        }
        model.message?.let { m ->
            TvChoiceDialog(
                title = stringResource(R.string.nav_torrent),
                message = when {
                    m.startsWith("engine:") -> stringResource(R.string.torrent_error_engine, m.removePrefix("engine:"))
                    m == "imdb" -> stringResource(R.string.torrent_error_imdb)
                    m == "torrent" -> stringResource(R.string.torrent_error_torrent)
                    m == "wifi" -> stringResource(R.string.smart_wifi_message)
                    else -> stringResource(R.string.torrent_error_tmdb)
                },
                choices = listOf(stringResource(R.string.ok)),
                onChoose = { model.dismissMessage() },
                onDismiss = model::dismissMessage,
                compact = true,
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun TorrentBrowser(model: TorrentViewModel, onBack: () -> Unit, dash: TorrentDash?) {
    val moviesFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    val firstCard = remember { FocusRequester() }
    val genreFocus = remember { FocusRequester() }
    val sortFocus = remember { FocusRequester() }
    var picker by remember { mutableStateOf<FilterPicker?>(null) }
    val grid = rememberLazyGridState()
    val history by model.history.collectAsStateWithLifecycle()
    // Closing a filter list: focus back on its chip.
    var refocus by remember { mutableStateOf<FilterPicker?>(null) }
    LaunchedEffect(refocus) {
        val which = refocus ?: return@LaunchedEffect
        (if (which == FilterPicker.GENRE) genreFocus else sortFocus).requestWhenReady()
        refocus = null
    }
    val closePicker = { which: FilterPicker -> picker = null; refocus = which }
    // In the dashboard only an open search takes Back; the dashboard sends the rest to the menu.
    BackHandler(enabled = dash == null || model.searchOpen) {
        when {
            model.searchOpen -> { model.closeSearch(); runCatching { searchFocus.requestFocus() } }
            else -> onBack()
        }
    }
    val leftOut = dash?.menuFocus ?: FocusRequester.Cancel
    val restoreFocus = remember { FocusRequester() }
    // Back from the info page or the player: focus on the card that was opened, else the tabs.
    LaunchedEffect(Unit) {
        if (model.browseLayout == com.enigmacast.domain.model.BrowseLayout.CAROUSEL) return@LaunchedEffect
        val index = model.focusKey?.let { k -> model.items.indexOfFirst { it.key == k } } ?: -1
        when {
            index >= 0 && (dash == null || dash.enter == 0) -> { grid.scrollToItem(index); restoreFocus.requestWhenReady() }
            dash == null -> moviesFocus.requestWhenReady()
        }
    }
    // OK on the menu item: into the page (the opened card when there is one, else the tabs).
    if (dash != null) LaunchedEffect(dash.enter) {
        if (dash.enter == 0 || model.browseLayout == com.enigmacast.domain.model.BrowseLayout.CAROUSEL) return@LaunchedEffect
        val index = model.focusKey?.let { k -> model.items.indexOfFirst { it.key == k } } ?: -1
        if (index >= 0) { grid.scrollToItem(index); restoreFocus.requestWhenReady() } else moviesFocus.requestWhenReady()
    }
    LaunchedEffect(model.restoreToken) {
        if (model.restoreToken == 0 || model.browseLayout == com.enigmacast.domain.model.BrowseLayout.CAROUSEL) return@LaunchedEffect
        val index = model.focusKey?.let { k -> model.items.indexOfFirst { it.key == k } } ?: -1
        if (index >= 0) { grid.scrollToItem(index); restoreFocus.requestWhenReady() }
        // Opened from Library or Home (not a card of this list): the tabs.
        else if (dash != null) moviesFocus.requestWhenReady()
    }
    LaunchedEffect(model.listToken) {
        if (model.listToken == 0) return@LaunchedEffect
        grid.scrollToItem(0)
    }
    Column(
        Modifier
            .fillMaxSize()
            .then(
                if (dash == null) Modifier.padding(horizontal = EnigmaColors.SafeHorizontal, vertical = EnigmaColors.SafeVertical)
                else Modifier
                    // Right from the menu comes back to the last focused tab, field or card.
                    .focusRequester(dash.contentFocus)
                    .onFocusChanged { if (it.hasFocus) dash.onRetreatTo(dash.menuFocus) }
                    .focusRestorer(moviesFocus)
                    .focusGroup(),
            ),
    ) {
        // Header: Movies · Series tabs, search on the right.
        Row(
            Modifier.fillMaxWidth().padding(bottom = 12.dp).focusGroup(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.nav_torrent), color = EnigmaColors.Text, fontSize = 20.sp, fontWeight = EnigmaType.Strong, modifier = Modifier.padding(end = 12.dp))
            ChoiceChip(
                label = stringResource(R.string.torrent_movies),
                selected = model.kind == TorrentKind.MOVIE,
                onClick = { model.selectKind(TorrentKind.MOVIE) },
                modifier = Modifier.focusRequester(moviesFocus).focusProperties { left = leftOut; up = FocusRequester.Cancel },
            )
            ChoiceChip(
                label = stringResource(R.string.torrent_series),
                selected = model.kind == TorrentKind.TV,
                onClick = { model.selectKind(TorrentKind.TV) },
                modifier = Modifier.focusProperties { up = FocusRequester.Cancel },
            )
            // Filters of the grid (a search ignores them): OK opens a list on the right.
            // Each list opens as a dropdown under its own chip (the Box is the popup's anchor).
            Box(Modifier.padding(start = 12.dp)) {
                ChoiceChip(
                    label = stringResource(R.string.torrent_filter_genre, model.genre?.name ?: stringResource(R.string.torrent_genre_all)),
                    selected = model.genre != null,
                    onClick = { picker = FilterPicker.GENRE },
                    modifier = Modifier.focusRequester(genreFocus).focusProperties { up = FocusRequester.Cancel },
                )
                if (picker == FilterPicker.GENRE) FilterPopup(
                    title = stringResource(R.string.torrent_genre),
                    options = listOf(stringResource(R.string.torrent_genre_all)) + model.genres.map { it.name },
                    selected = model.genre?.let { g -> model.genres.indexOfFirst { it.id == g.id } + 1 } ?: 0,
                    onChoose = { i -> model.selectGenre(model.genres.getOrNull(i - 1)); closePicker(FilterPicker.GENRE) },
                    onDismiss = { closePicker(FilterPicker.GENRE) },
                )
            }
            if (model.kind == TorrentKind.MOVIE) {
                ChoiceChip(
                    label = stringResource(R.string.torrent_now_cinema),
                    selected = model.nowInCinema,
                    onClick = { model.toggleNowInCinema() },
                    modifier = Modifier.focusProperties { up = FocusRequester.Cancel },
                )
            }
            Box {
                ChoiceChip(
                    label = stringResource(R.string.torrent_filter_sort, stringResource(sortLabel(model.sort))),
                    selected = model.sort != com.enigmacast.domain.torrent.TorrentSort.POPULAR,
                    onClick = { picker = FilterPicker.SORT },
                    modifier = Modifier.focusRequester(sortFocus).focusProperties { up = FocusRequester.Cancel },
                )
                if (picker == FilterPicker.SORT) {
                    val sorts = com.enigmacast.domain.torrent.TorrentSort.entries
                    FilterPopup(
                        title = stringResource(R.string.torrent_sort),
                        options = sorts.map { stringResource(sortLabel(it)) },
                        selected = sorts.indexOf(model.sort),
                        onChoose = { i -> model.selectSort(sorts[i]); closePicker(FilterPicker.SORT) },
                        onDismiss = { closePicker(FilterPicker.SORT) },
                    )
                }
            }
            if (model.loading) EnigmaLoadingIndicator(Modifier.padding(start = 6.dp))
            Spacer(Modifier.weight(1f))
            CompactButton(
                label = stringResource(R.string.torrent_search),
                icon = Icons.Filled.Search,
                selected = model.searchOpen,
                onClick = { model.openSearch() },
                modifier = Modifier.focusRequester(searchFocus).focusProperties { right = FocusRequester.Cancel; up = FocusRequester.Cancel },
            )
        }
        if (model.searchOpen) androidx.compose.runtime.key(model.searchToken) {
            TvTextField(
                label = stringResource(if (model.kind == TorrentKind.MOVIE) R.string.torrent_search_movies else R.string.torrent_search_series),
                value = model.query,
                onValueChange = model::onQuery,
                fieldFocus = fieldFocus,
                // The search icon opens the field already typing, with the keyboard up.
                startEditing = true,
                leftFocus = leftOut,
                rightFocus = FocusRequester.Cancel,
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            )
        }
        if (model.items.isEmpty() && !model.loading) {
            Text(stringResource(R.string.torrent_empty), color = EnigmaColors.Muted, fontSize = 14.sp, modifier = Modifier.padding(8.dp))
        }
        // Same as the IPTV films grid (8b9db68): fixed columns, stable keys, one content type,
        // cards of one height (PosterCard's fixed line slots), and a bring-into-view that only scrolls when a poster is
        // off screen. TV's default pulls the focused poster to the middle, so every move
        // shifted the grid and then settled back (the bounce).
        if (model.browseLayout == com.enigmacast.domain.model.BrowseLayout.CAROUSEL) {
            TorrentCarousel(model, leftOut, dash?.enter ?: 0, Modifier.weight(1f).fillMaxWidth())
        } else androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val columns = com.enigmacast.ui.xtream.VodPanelNav.columns(maxWidth.value, TorrentCards.CARD_WIDTH_DP, GRID_GAP_DP)
            val items = model.items
            val lastRowStart = (items.size - 1).coerceAtLeast(0) / columns * columns
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides com.enigmacast.ui.theme.CardBringIntoView,
            ) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = grid,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(GRID_GAP_DP.dp),
                    horizontalArrangement = Arrangement.spacedBy(GRID_GAP_DP.dp),
                    modifier = Modifier.fillMaxSize().focusGroup(),
                ) {
                    itemsIndexed(items, key = { _, t -> t.key }, contentType = { _, _ -> "poster" }) { index, title ->
                        com.enigmacast.ui.home.PosterCard(
                            film = remember(title) { TorrentCards.film(title) },
                            modifier = Modifier
                                .then(if (index == 0) Modifier.focusRequester(firstCard) else Modifier)
                                .then(if (title.key == model.focusKey) Modifier.focusRequester(restoreFocus) else Modifier)
                                .focusProperties {
                                    // Left from the first column: the menu (dashboard) or nowhere.
                                    if (index % columns == 0) left = leftOut
                                    if (index % columns == columns - 1 || index == items.lastIndex) right = FocusRequester.Cancel
                                    if (index >= lastRowStart) down = FocusRequester.Cancel
                                },
                            onFocus = { model.onFocusedIndex(index) },
                            onClick = { model.openTitle(title) },
                            // Films: progress bar and check mark once watched (series on their episodes).
                            overlay = {
                                val watch = remember(title, history) { model.filmWatch(title, history) }
                                EpisodeProgressOverlay(watch)
                            },
                            lines = {
                                // Always one line, so every card has the same height.
                                Text(title.year?.toString() ?: " ", color = EnigmaColors.Muted, fontSize = 12.sp, maxLines = 1)
                            },
                        )
                    }
                }
            }
        }
    }
}

private const val GRID_GAP_DP = 16f

private enum class FilterPicker { GENRE, SORT }

private fun sortLabel(s: com.enigmacast.domain.torrent.TorrentSort) = when (s) {
    com.enigmacast.domain.torrent.TorrentSort.POPULAR -> R.string.torrent_sort_popular
    com.enigmacast.domain.torrent.TorrentSort.TRENDING -> R.string.torrent_sort_trending
    com.enigmacast.domain.torrent.TorrentSort.YEAR -> R.string.torrent_sort_year
    com.enigmacast.domain.torrent.TorrentSort.SCORE -> R.string.torrent_sort_score
}

/** A filter's options in the side panel; focus starts on the current one, Back closes. */
/**
 * A filter list as a dropdown under its chip: as tall as its options (Sort: three rows),
 * at most [FilterMenu.MAX_HEIGHT_DP] and scrolling beyond that (Genre). Its own window, so
 * the D-pad stays inside; Back closes it and the caller puts focus back on the chip.
 */
@Composable
private fun FilterPopup(title: String, options: List<String>, selected: Int, onChoose: (Int) -> Unit, onDismiss: () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val anchor = remember(density) { with(density) { BelowAnchor(gapPx = 6.dp.roundToPx(), marginPx = 16.dp.roundToPx()) } }
    val current = selected.coerceIn(0, (options.size - 1).coerceAtLeast(0))
    val start = remember { FocusRequester() }
    val list = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = FilterMenu.firstVisible(current))
    LaunchedEffect(Unit) { start.requestWhenReady() }
    androidx.compose.ui.window.Popup(
        popupPositionProvider = anchor,
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        NavigationSoundsForWindow()
        Column(
            Modifier
                .width(FilterMenu.MAX_WIDTH_DP.dp)
                .background(EnigmaColors.Canvas, skinShape(12.dp))
                .border(1.dp, EnigmaColors.Subtle.copy(alpha = 0.4f), skinShape(12.dp))
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, color = EnigmaColors.Subtle, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp, top = 2.dp))
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(max = FilterMenu.MAX_HEIGHT_DP.dp),
                state = list,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(options) { i, label ->
                    CompactListRow(
                        onClick = { onChoose(i) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 7.dp),
                        modifier = Modifier
                            .focusRequesterIf(i == current, start)
                            .focusProperties {
                                left = FocusRequester.Cancel; right = FocusRequester.Cancel
                                if (i == 0) up = FocusRequester.Cancel
                                if (i == options.lastIndex) down = FocusRequester.Cancel
                            },
                    ) {
                        Text(
                            (if (i == selected) "✓  " else "    ") + label,
                            color = if (i == selected) EnigmaColors.Accent else EnigmaColors.Text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Under the anchor, left-aligned with it; moved left when it would leave the screen. */
private class BelowAnchor(private val gapPx: Int, private val marginPx: Int) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: androidx.compose.ui.unit.IntRect,
        windowSize: androidx.compose.ui.unit.IntSize,
        layoutDirection: androidx.compose.ui.unit.LayoutDirection,
        popupContentSize: androidx.compose.ui.unit.IntSize,
    ): androidx.compose.ui.unit.IntOffset {
        val (x, y) = FilterMenu.position(
            anchorLeft = anchorBounds.left, anchorBottom = anchorBounds.bottom,
            windowWidth = windowSize.width, windowHeight = windowSize.height,
            popupWidth = popupContentSize.width, popupHeight = popupContentSize.height,
            gapPx = gapPx, marginPx = marginPx,
        )
        return androidx.compose.ui.unit.IntOffset(x, y)
    }
}

/** Where the Torrent page sits in the dashboard: its menu item, its focus entry and the enter count. */
class TorrentDash(
    val menuFocus: FocusRequester,
    val contentFocus: FocusRequester,
    val enter: Int,
    val onRetreatTo: (FocusRequester) -> Unit,
    /** Back from an info page opened from Library or Home: return to that card ("home/…" or "<row>/…"). */
    val onLeave: (String) -> Unit = {},
)

/** The loading page and the player over the whole screen while the page is in the dashboard. */
@Composable
private fun FullScreenLayer(onBack: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onBack, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        NavigationSoundsForWindow()
        Box(Modifier.fillMaxSize().background(Color.Black)) { content() }
    }
}

@Composable
private fun DialogFrame(onDismiss: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        NavigationSoundsForWindow()
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.CenterEnd) {
            Column(
                Modifier.width(560.dp).fillMaxSize().background(EnigmaColors.Canvas, skinShape(0.dp)).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) { content() }
        }
    }
}

/**
 * Carousel browse for Torrents. A film keeps its actions here and OK moves to Play.
 * A series shows the plot only: OK opens [TorrentInfoPage]. Library, Home and similar titles do too.
 */
@Composable
private fun TorrentCarousel(
    model: TorrentViewModel,
    leftOut: FocusRequester,
    enter: Int,
    modifier: Modifier = Modifier,
) {
    val history by model.history.collectAsStateWithLifecycle()
    val items = model.items
    val scope = rememberCoroutineScope()
    val row = rememberLazyListState()
    val playFocus = remember { FocusRequester() }
    val extrasFocus = remember { FocusRequester() }
    val posterFocus = remember(model.kind, model.genre, model.sort, model.query) { HashMap<String, FocusRequester>() }
    fun posterReq(key: String) = posterFocus.getOrPut(key) { FocusRequester() }
    var index by remember(model.kind, model.listToken) { mutableIntStateOf(0) }
    var extrasReady by remember { mutableStateOf(false) }
    var showPlot by remember { mutableStateOf(false) }
    val shownIndex = if (items.isEmpty()) -1 else index.coerceIn(0, items.lastIndex)
    val selected = items.getOrNull(shownIndex)
    DisposableEffect(Unit) { onDispose { model.dismissPreview() } }
    LaunchedEffect(enter, model.listToken, items.isNotEmpty()) {
        if (items.isEmpty()) return@LaunchedEffect
        val saved = model.focusKey?.let { key -> items.indexOfFirst { it.key == key } } ?: -1
        val target = if (saved >= 0 && model.listToken == 0) saved else shownIndex.coerceAtLeast(0)
        val at = target.coerceIn(0, items.lastIndex)
        index = at
        row.scrollToItem(at)
        posterReq(items[at].key).requestWhenReady(24)
    }
    LaunchedEffect(model.restoreToken, items.size) {
        if (model.restoreToken == 0 || items.isEmpty()) return@LaunchedEffect
        val saved = model.focusKey?.let { key -> items.indexOfFirst { it.key == key } } ?: -1
        if (saved < 0) return@LaunchedEffect
        index = saved
        row.scrollToItem(saved)
        posterReq(items[saved].key).requestWhenReady(24)
    }
    LaunchedEffect(selected?.key, model.infoPresented) {
        if (model.infoPresented) return@LaunchedEffect
        val title = selected ?: return@LaunchedEffect
        delay(280)
        if (model.infoPresented) return@LaunchedEffect
        model.openTitle(title, present = false)
    }
    if (selected == null) {
        if (model.loading) EnigmaLoadingIndicator(Modifier.padding(8.dp))
    } else {
    val preview = model.info?.takeIf { it.title.key == selected.key }
    val cardFilm = remember(selected) { TorrentCards.film(selected) }
    val film = preview?.film ?: cardFilm
    val isSeries = selected.kind == TorrentKind.TV
    val currentPoster = posterReq(selected.key)
    val plot = filmInfoPlot(isSeries, film.movie.overview, film.event.description)
    val kind = stringResource(if (isSeries) R.string.torrent_series else R.string.torrent_movies)
    val watch = remember(selected, history) { model.filmWatch(selected, history) }
    val rowTitle = when {
        model.query.isNotBlank() -> model.query.trim()
        model.nowInCinema && model.kind == TorrentKind.MOVIE -> stringResource(R.string.torrent_now_cinema)
        model.genre != null -> model.genre?.name.orEmpty()
        else -> stringResource(sortLabel(model.sort))
    }
    fun step(delta: Int) {
        val next = (index + delta).coerceIn(0, items.lastIndex)
        if (next == index) return
        index = next
        model.onFocusedIndex(next)
        scope.launch {
            row.scrollToItem(next)
            posterReq(items[next].key).requestWhenReady()
        }
    }
    TitleCarousel(
        film = film,
        rowTitle = rowTitle,
        listState = row,
        onPrevious = if (shownIndex > 0) ({ step(-1) }) else null,
        onNext = if (shownIndex < items.lastIndex) ({ step(1) }) else null,
        playFocus = playFocus,
        posterFocus = currentPoster,
        arrowUp = if (isSeries) FocusRequester.Default else playFocus,
        modifier = modifier,
        hero = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CarouselHeadline(film, kind, plot)
                if (preview?.loading == true) EnigmaLoadingIndicator()
                if (watch != null && !isSeries) com.enigmacast.ui.components.VodWatchLine(watch)
            }
        },
        actions = {
            if (!isSeries) VodActions(
                    vod = VodDetail(
                        onPlay = {
                            if (model.info?.title?.key != selected.key) model.openTitle(selected, present = false)
                            model.playInfo()
                        },
                        favorite = remember(selected.key, model.favoriteVersion) { model.isFavorite(selected) },
                        onFavorite = { model.toggleFavorite(selected) },
                        watch = watch,
                        onChooseStream = if (model.autoSelectEnabled && !isSeries) model::chooseStreamManually else null,
                        chooseStreamLabel = stringResource(R.string.smart_choose_stream),
                    ),
                    plot = plot,
                    isSeries = isSeries,
                    rawId = selected.id,
                    watchFocus = playFocus,
                    onPlot = { showPlot = true },
                    onFocused = {},
                    belowFocus = currentPoster,
                )
        },
        extras = {
            FilmBrowseExtras(
                film = film,
                onOpenSimilar = model::openSimilar,
                firstFocus = extrasFocus,
                up = currentPoster,
                onReady = { extrasReady = it },
            )
        },
    ) {
        itemsIndexed(items, key = { _, title -> title.key }) { i, title ->
            PosterCard(
                film = remember(title) { TorrentCards.film(title) },
                modifier = Modifier
                    .focusRequester(posterReq(title.key))
                    .focusProperties {
                        if (i == 0) left = leftOut
                        if (i == items.lastIndex) right = FocusRequester.Cancel
                        if (title.kind != TorrentKind.TV) up = playFocus
                        down = if (extrasReady) extrasFocus else FocusRequester.Cancel
                    },
                onFocus = {
                    index = i
                    model.onFocusedIndex(i)
                },
                onClick = {
                    if (title.kind == TorrentKind.TV) model.openTitle(title)
                    else scope.launch { playFocus.requestWhenReady() }
                },
                focusBorder = EnigmaColors.Accent,
                cardWidthDp = com.enigmacast.ui.home.CarouselPosterWidthDp,
                showRating = false,
                overlay = {
                    val seen = remember(title, history) { model.filmWatch(title, history) }
                    EpisodeProgressOverlay(seen)
                },
            )
        }
    }
    if (showPlot) PlotDialog(film.displayTitle, plot, onClose = { showPlot = false })
    }
}

/**
 * The info page of a card: the app's film/series page (backdrop, poster, rating, runtime,
 * genres, overview, cast). Focus starts on Play; only Play (or an episode) asks the scraper
 * for streams. Series show their seasons and episodes below, as on the IPTV series page.
 */
@Composable
private fun TorrentInfoPage(i: TorrentInfo, model: TorrentViewModel) {
    val isSeries = i.title.kind == TorrentKind.TV
    val history by model.history.collectAsStateWithLifecycle()
    val watch = remember(i.title, history) { model.filmWatch(i.title, history) }
    val trailNav = com.enigmacast.ui.person.LocalTitleNavigation.current
    com.enigmacast.ui.home.FilmInfoDialog(
        film = i.film,
        nowSec = System.currentTimeMillis() / 1000,
        autoSwitchSet = false,
        recordingSet = false,
        onWatch = {},
        onSchedule = {},
        onRecord = {},
        onClose = { if (!model.trailBack { trailNav?.onXtream?.invoke() }) model.closeInfo() },
        picon = { null },
        cachedPicon = { null },
        channel = com.enigmacast.domain.model.BouquetEntry(i.title.title, "tmdb:${i.title.key}"),
        trail = model.trailOrigin(),
        vod = com.enigmacast.ui.home.VodDetail(
            onPlay = model::playInfo,
            below = if (isSeries) ({ TorrentEpisodes(i, model) }) else null,
            // Library › favorites, as on the IPTV film and series pages.
            favorite = androidx.compose.runtime.remember(i.title.key, model.favoriteVersion) { model.isFavorite(i.title) },
            onFavorite = { model.toggleFavorite(i.title) },
            watch = watch,
            // Automatic selection on: films can still open the stream list (episodes: Other source in the player).
            onChooseStream = if (model.autoSelectEnabled && !isSeries) model::chooseStreamManually else null,
            chooseStreamLabel = stringResource(R.string.smart_choose_stream),
        ),
        onOpenSimilar = model::openSimilar,
    )
}

/** Seasons as chips, then the season's episodes as a row; OK on an episode searches its streams. */
@Composable
private fun TorrentEpisodes(
    i: TorrentInfo,
    model: TorrentViewModel,
    seasonFocus: FocusRequester? = null,
    episodeFocus: FocusRequester? = null,
    upFocus: FocusRequester? = null,
    downFocus: FocusRequester? = null,
) {
    if (i.seasons.isEmpty()) {
        if (i.loading) EnigmaLoadingIndicator() else Text(stringResource(R.string.iptv_no_episodes), color = EnigmaColors.Muted, fontSize = 13.sp)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PosterFocus.ContentPadding) {
            itemsIndexed(i.seasons, key = { _, s -> s.number }) { index, s ->
                CompactListRow(
                    onClick = { model.chooseSeason(s.number) },
                    selected = s.number == i.season,
                    modifier = Modifier
                        .then(if (index == 0 && seasonFocus != null) Modifier.focusRequester(seasonFocus) else Modifier)
                        .focusProperties {
                            if (index == 0) left = FocusRequester.Cancel
                            if (index == i.seasons.lastIndex) right = FocusRequester.Cancel
                            if (index == 0 && upFocus != null) up = upFocus
                            if (index == 0 && episodeFocus != null) down = episodeFocus
                        },
                ) { Text(stringResource(R.string.iptv_season, s.number), fontSize = 13.sp) }
            }
        }
        val history by model.history.collectAsStateWithLifecycle()
        when {
            i.episodes.isEmpty() && i.episodesLoading -> EnigmaLoadingIndicator()
            i.episodes.isEmpty() -> Text(stringResource(R.string.iptv_no_episodes), color = EnigmaColors.Muted, fontSize = 13.sp)
            else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PosterFocus.ContentPadding) {
                itemsIndexed(i.episodes, key = { _, e -> "${i.season}:${e.number}" }) { index, e ->
                    TorrentEpisodeCard(
                        e,
                        model.historyOf(i.title.id, i.season, e.number, history),
                        Modifier
                            .then(if (index == 0 && episodeFocus != null) Modifier.focusRequester(episodeFocus) else Modifier)
                            .focusProperties {
                                if (index == 0) left = FocusRequester.Cancel
                                if (index == i.episodes.lastIndex) right = FocusRequester.Cancel
                                if (index == 0 && seasonFocus != null) up = seasonFocus
                                if (downFocus != null) down = downFocus
                            },
                    ) { model.chooseEpisode(e) }
                }
            }
        }
    }
}

private val EPISODE_WIDTH = 150.dp

@Composable
private fun TorrentEpisodeCard(e: TmdbEpisode, seen: com.enigmacast.data.db.EpisodeHistoryRow?, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp)
    Column(
        modifier
            .width(EPISODE_WIDTH)
            .posterFocus(focused)
            .onKeyEvent { event ->
                val confirm = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (confirm && event.type == KeyEventType.KeyUp) onClick()
                confirm
            }
            .focusable(interactionSource = interaction),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(EPISODE_WIDTH * 9 / 16)
                .posterFocusGlow(focused, shape)
                .clip(shape)
                .background(EnigmaColors.Card)
                .border(if (focused) 2.dp else 1.dp, if (focused) EnigmaColors.Accent else EnigmaColors.CardBorder, shape),
        ) {
            if (e.still != null) {
                coil3.compose.AsyncImage(model = e.still, contentDescription = e.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            EpisodeProgressOverlay(seen)
        }
        Text("E${e.number}", fontSize = 11.sp, color = EnigmaColors.Accent, maxLines = 1)
        Text(e.name, fontSize = 12.sp, color = if (focused) EnigmaColors.Text else EnigmaColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun StreamsDialog(o: TorrentOverlay.Streams, model: TorrentViewModel) {
    val first = remember { FocusRequester() }
    val holder = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    var query by remember(o.resumeKey) { mutableStateOf("") }
    val sel = o.selection
    // Automatic selection on: recommended first, then the rest of the ranking, then what does not fit (with why).
    val ordered = remember(o.streams, sel) {
        if (sel == null) o.streams
        else sel.ranked.map { it.stream } + sel.rejected.filter { it.reason != com.enigmacast.domain.torrent.smart.RejectReason.DUPLICATE }.map { it.stream }
    }
    val streams = ordered
    val detailOf = remember(sel) {
        sel?.let { r -> (r.ranked.map { it.stream to (it.meta to null) } + r.rejected.map { it.stream to (it.meta to it.reason) }).toMap() }
    }
    val recommended = sel?.best?.stream
    val visible = remember(streams, query) { streams?.let { TorrentStreamFilter.filter(it, query) } }
    val showSearch = streams != null && streams.isNotEmpty()
    LaunchedEffect(streams, showSearch) {
        when {
            showSearch -> searchFocus.requestWhenReady()
            else -> holder.requestWhenReady()
        }
    }
    DialogFrame(model::dismissOverlay) {
        Text(o.title.title, color = EnigmaColors.Text, fontSize = 20.sp, fontWeight = EnigmaType.Strong, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (o.subtitle.isNotBlank()) Text(o.subtitle, color = EnigmaColors.Muted, fontSize = 13.sp)
        Text(stringResource(R.string.torrent_streams_title), color = EnigmaColors.Cyan, fontSize = 13.sp)
        if (showSearch) {
            TvTextField(
                label = stringResource(R.string.torrent_streams_search),
                value = query,
                onValueChange = { query = it },
                fieldFocus = searchFocus,
                leftFocus = FocusRequester.Cancel,
                rightFocus = FocusRequester.Cancel,
                onDone = { if (!visible.isNullOrEmpty()) runCatching { first.requestFocus() } },
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 4.dp),
            )
        }
        when {
            streams == null && !o.error -> EnigmaLoadingIndicator(Modifier.padding(8.dp).focusRequester(holder).focusable())
            streams.isNullOrEmpty() -> Text(
                stringResource(if (o.error) R.string.torrent_streams_error else R.string.torrent_no_streams),
                color = EnigmaColors.Muted, fontSize = 14.sp,
                modifier = Modifier.focusRequester(holder).focusable().padding(8.dp),
            )
            visible.isNullOrEmpty() -> Text(
                stringResource(R.string.torrent_streams_no_match),
                color = EnigmaColors.Muted, fontSize = 14.sp,
                modifier = Modifier.padding(8.dp),
            )
            else -> LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PosterFocus.ContentPadding,
            ) {
                itemsIndexed(visible, key = { i, s -> "${s.infoHash ?: s.url}#$i" }) { i, s ->
                    EnigmaFocusCard(
                        onClick = { model.chooseStream(s) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .focusProperties {
                                left = FocusRequester.Cancel; right = FocusRequester.Cancel
                                if (i == 0) up = searchFocus
                                if (i == visible.lastIndex) down = FocusRequester.Cancel
                            },
                    ) { focused ->
                        Column {
                            val detail = detailOf?.get(s)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (s === recommended) com.enigmacast.ui.theme.StatusPill(stringResource(R.string.smart_recommended), EnigmaColors.Cyan)
                                Text(StremioStreams.release(s), color = EnigmaColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (detail == null) {
                                Text(streamLine(s), color = if (focused) EnigmaColors.Text else EnigmaColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            } else {
                                val (meta, reason) = detail
                                val why = reason?.let { rejectText(it) }
                                val line = listOfNotNull(streamDetails(meta).ifBlank { null }, if (s.url != null) stringResource(R.string.torrent_direct) else null).joinToString("  ·  ")
                                Text(line.ifBlank { streamLine(s) }, color = if (focused) EnigmaColors.Text else EnigmaColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (why != null) Text(why, color = EnigmaColors.Danger, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}
/** Stream info in the player: what is known about the active torrent stream and how it was chosen. */
@Composable
private fun torrentInfoLines(model: TorrentViewModel): List<String> {
    val progress by model.sessionProgress().collectAsStateWithLifecycle()
    val meta = model.activeMeta ?: return emptyList()
    return buildList {
        val stream = buildList {
            meta.resolution?.let { add(SmartStreamLabels.resolution(it)) }
            meta.videoCodec?.let { add(SmartStreamLabels.codec(it)) }
            (model.activeHdr ?: meta.hdr.takeIf { it.isNotEmpty() }?.joinToString("/") { SmartStreamLabels.hdr(it) })?.let(::add)
            meta.sizeBytes?.let { add(TorrentFormat.size(it)) }
            meta.seeders?.let { add("👤 $it") }
        }.joinToString(" · ")
        if (stream.isNotBlank()) add(stringResource(R.string.smart_info_stream, stream))
        model.activeAudioLanguage?.let { add(stringResource(R.string.smart_info_audio_language, SmartStreamLabels.languageName(it))) }
        model.activeSubtitleLanguage?.let { add(stringResource(R.string.smart_info_subtitles, SmartStreamLabels.languageName(it))) }
        if (model.autoSelectEnabled) {
            add(if (model.activeAuto) stringResource(R.string.smart_info_auto, model.activeAttempt, model.activeMaxAttempts) else stringResource(R.string.smart_info_manual))
        }
        if (!meta.direct && progress.downloadBps > 0) add(stringResource(R.string.smart_info_download, TorrentFormat.speed(progress.downloadBps), progress.peers))
        val ahead = ((model.playerState.bufferedPositionMs - model.playerState.positionMs) / 1000).toInt()
        if (ahead > 0) add(stringResource(R.string.smart_info_buffer, ahead))
    }
}

@Composable
private fun streamLine(s: TorrentStream): String = buildList {
    if (s.resolution > 0) add(if (s.resolution >= 2160) "4K" else "${s.resolution}p")
    s.seeders?.let { add("👤 $it") }
    s.sizeBytes?.let { add("💾 ${TorrentFormat.size(it)}") }
    if (s.url != null) add(stringResource(R.string.torrent_direct))
    s.name.lineSequence().firstOrNull()?.takeIf { it.isNotBlank() }?.let { add(it.trim()) }
}.joinToString("  ·  ")

/** Stremio-like loading page: faded backdrop, the title pulsing, buffer / speed / peers. Back cancels. */
@Composable
private fun LoadingPage(o: TorrentOverlay.Loading, model: TorrentViewModel) {
    val progress by model.engine.progress.collectAsStateWithLifecycle()
    val holder = remember { FocusRequester() }
    val cancelFocus = remember { FocusRequester() }
    val auto = o.auto
    LaunchedEffect(auto != null) { if (auto != null) cancelFocus.requestWhenReady() else holder.requestWhenReady() }
    BackHandler { model.cancelLoading() }
    Box(Modifier.fillMaxSize().background(Color.Black).focusRequester(holder).focusable(), contentAlignment = Alignment.Center) {
        o.title.backdrop?.let {
            // Static and dim, so the logo and the buffer line stay readable.
            AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = 0.3f })
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            var logoFailed by remember(o.logo) { mutableStateOf(false) }
            if (o.logo != null && !logoFailed) {
                AsyncImage(
                    model = o.logo,
                    contentDescription = o.title.title,
                    contentScale = ContentScale.Fit,
                    onError = { logoFailed = true },
                    modifier = Modifier.fillMaxWidth(0.45f).height(170.dp),
                )
            } else {
                Text(
                    o.title.title,
                    color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 48.dp),
                )
            }
            if (o.subtitle.isNotBlank()) Text(o.subtitle, color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp)
            if (auto != null) {
                // Automatic selection: the step, the attempt and the stream being tried; Cancel or pick one yourself.
                Text(autoStatusText(auto), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 18.dp))
                if (auto.maxAttempts > 1 && auto.attempt > 0) Text(stringResource(R.string.smart_attempt, auto.attempt, auto.maxAttempts), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
                auto.summary?.let { Text(it, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 14.dp)) {
                    com.enigmacast.ui.theme.CompactButton(
                        stringResource(R.string.cancel), onClick = model::cancelLoading,
                        modifier = Modifier.focusRequester(cancelFocus).focusProperties { left = FocusRequester.Cancel; up = FocusRequester.Cancel; down = FocusRequester.Cancel },
                    )
                    com.enigmacast.ui.theme.CompactButton(
                        stringResource(R.string.smart_select_manually), onClick = model::autoToManual,
                        modifier = Modifier.focusProperties { right = FocusRequester.Cancel; up = FocusRequester.Cancel; down = FocusRequester.Cancel },
                    )
                }
            }
        }
        Text(
            TorrentFormat.status(progress, stringResource(R.string.torrent_status_metadata), stringResource(R.string.torrent_status_buffer)),
            color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 36.dp),
        )
    }
}

@Composable
private fun TorrentPlayer(model: TorrentViewModel) {
    val osd = remember { com.enigmacast.ui.player.VodOsdController() }
    val root = remember { FocusRequester() }
    // "Next episode" card: Play has the focus while the card is up.
    val nextFocus = remember { FocusRequester() }
    var nextCardFocused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { root.requestWhenReady() }
    // Hidden again (Back or 5 s without a key): the keys come back to the player (or the Next card).
    LaunchedEffect(osd.visible) {
        if (osd.visible) return@LaunchedEffect
        if (model.nextOffer() != null && nextFocus.requestWhenReady(4)) return@LaunchedEffect
        runCatching { root.requestFocus() }
    }
    // The end with a next episode starts it (TorrentViewModel.advanceAtEnd); otherwise back to the grid.
    LaunchedEffect(model.playerState.playbackState) { if (model.playerState.playbackState == "ENDED") model.stopPlayback() }
    BackHandler {
        when {
            osd.visible -> osd.hide()
            model.nextOffer() != null -> { model.dismissUpcoming(); runCatching { root.requestFocus() } }
            else -> model.stopPlayback()
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).phoneVolumeSwipe().focusRequester(root)
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || model.resumeAsk != null) return@onPreviewKeyEvent false
                val code = e.nativeKeyEvent.keyCode
                if (!osd.visible && model.nextOffer() != null) {
                    // Play now / Cancel have the focus: the keys are theirs (OK confirms on release).
                    if (nextCardFocused) return@onPreviewKeyEvent false
                    // The card lost the focus: OK plays the next episode, the arrows go to the card.
                    if (e.nativeKeyEvent.repeatCount == 0) when (code) {
                        android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            model.playNext(); return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                        android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (runCatching { nextFocus.requestFocus() }.isSuccess) return@onPreviewKeyEvent true
                        }
                    }
                }
                osd.onKeyDown(code, e.nativeKeyEvent.repeatCount, model::togglePause)
            }
            .focusable(),
    ) {
        val ps = model.playerState
        com.enigmacast.ui.remote.EnigmaVideoPlayer(
            player = model.player(),
            frame = null,
            debugBorders = false,
            cues = model.cues,
            picture = com.enigmacast.ui.remote.VideoShape(model.pictureMode, ps.videoWidth, ps.videoHeight, ps.pixelRatio),
            modifier = Modifier.fillMaxSize(),
        )
        if (ps.playbackState == "BUFFERING") EnigmaLoadingIndicator(Modifier.align(Alignment.Center))
        com.enigmacast.ui.player.VodTitleOverlay(osd, model.osdInfo, startKey = model.osdTitle.ifBlank { null }, modifier = Modifier.align(Alignment.TopStart))
        com.enigmacast.ui.player.VodPlayerOsd(
            controller = osd,
            model = com.enigmacast.ui.player.VodOsdModel(
                title = model.osdTitle.ifBlank { model.playing.orEmpty() },
                titleOnTop = model.osdInfo != null,
                player = ps,
                tracks = model.tracks,
                pictureMode = model.pictureMode,
                audioDelayMs = model.audioDelayMs,
                subtitleDelayMs = model.subtitleDelayMs,
                speed = model.playbackSpeed,
                extraInfo = torrentInfoLines(model),
                sessionBytes = model.sessionBytes,
            ),
            actions = com.enigmacast.ui.player.VodOsdActions(
                onTogglePause = model::togglePause,
                onSeek = model::seekTo,
                onSubtitles = model::chooseSubtitles,
                onAudio = model::chooseAudio,
                onPictureMode = model::choosePictureMode,
                onAudioDelay = model::setAudioDelay,
                onSubtitleDelay = model::setSubtitleDelay,
                onRestart = model::restart,
                onSpeed = model::choosePlaybackSpeed,
                onSources = { osd.hide(); model.chooseOtherSource() },
                onNext = model.nextEpisode()?.let { { osd.hide(); model.playNext() } },
            ),
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        // Next episode: in the last minute, counting down with the playback itself.
        model.nextOffer()?.let { (season, episode) ->
            com.enigmacast.ui.player.NextUpCard(
                title = model.playingSeriesTitle(),
                subtitle = "S${season}E$episode",
                image = null,
                seconds = model.nextSeconds() ?: 0,
                onPlay = { model.playNext() },
                onCancel = { model.dismissUpcoming(); runCatching { root.requestFocus() } },
                playFocus = nextFocus,
                takeFocus = !osd.visible,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .onFocusChanged { nextCardFocused = it.hasFocus }
                    .padding(end = 32.dp, bottom = if (osd.visible) 230.dp else 40.dp),
            )
        }
        com.enigmacast.ui.profile.AgePinDialog(model.agePin)
        model.resumeAsk?.let { at ->
            TvChoiceDialog(
                title = stringResource(R.string.resume_title),
                message = model.playing.orEmpty(),
                choices = listOf(stringResource(R.string.resume_from, com.enigmacast.domain.resume.ResumePolicy.clock(at)), stringResource(R.string.resume_start_over)),
                onChoose = { model.answerResume(it == 0) },
                onDismiss = { model.answerResume(false) },
            )
        }
        model.subsNotice?.let { res ->
            LaunchedEffect(res) { kotlinx.coroutines.delay(4_000); model.subsNotice = null }
            Text(stringResource(res), color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 72.dp).background(Color.Black.copy(alpha = 0.6f)).padding(8.dp))
        }
        if (model.showDiagnostics) model.diagnostics?.let { d ->
            PlaybackInfoPanel(d, Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 24.dp))
        }
        model.passthroughHint?.let { codec ->
            Text(
                stringResource(R.string.passthrough_hint, codec, stringResource(R.string.settings), stringResource(R.string.settings_playback), stringResource(R.string.audio_output)),
                color = Color.White,
                fontSize = 14.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp, start = 48.dp, end = 48.dp)
                    .background(Color.Black.copy(alpha = 0.75f)).padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
        model.autoBanner?.let { b ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 40.dp).background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(autoStatusText(b), color = Color.White, fontSize = 16.sp)
                if (b.maxAttempts > 1 && b.attempt > 0) Text(stringResource(R.string.smart_attempt, b.attempt, b.maxAttempts), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            }
        }
        model.playError?.let {
            Text(stringResource(R.string.torrent_error_play, it), color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(24.dp).background(Color.Black.copy(alpha = 0.6f)).padding(8.dp))
        }
    }
}

object TorrentFormat {
    fun size(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.1f GB".format(java.util.Locale.ROOT, bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%.0f MB".format(java.util.Locale.ROOT, bytes / (1L shl 20).toDouble())
        else -> "${bytes / 1024} KB"
    }

    fun speed(bps: Int): String = size(bps.toLong()) + "/s"

    fun time(ms: Long): String {
        val s = ms / 1000
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    /** "Buffering 42% · 3.1 MB/s · 37 peers" (labels localized by the caller). */
    fun status(p: com.enigmacast.torrent.TorrentProgress, metadata: String, buffering: String): String = when (p.stage) {
        com.enigmacast.torrent.TorrentStage.METADATA, com.enigmacast.torrent.TorrentStage.IDLE -> metadata
        else -> "$buffering ${(p.buffer * 100).toInt()}%  ·  ${speed(p.downloadBps)}  ·  👤 ${p.peers}"
    }
}

@Composable
private fun languageName(language: com.enigmacast.domain.torrent.smart.StreamLanguage): String = stringResource(
    when (language) {
        com.enigmacast.domain.torrent.smart.StreamLanguage.ORIGINAL -> R.string.smart_lang_original
        com.enigmacast.domain.torrent.smart.StreamLanguage.ENGLISH -> R.string.smart_lang_en
        com.enigmacast.domain.torrent.smart.StreamLanguage.DUTCH -> R.string.smart_lang_nl
        com.enigmacast.domain.torrent.smart.StreamLanguage.ITALIAN -> R.string.smart_lang_it
        com.enigmacast.domain.torrent.smart.StreamLanguage.GERMAN -> R.string.smart_lang_de
        com.enigmacast.domain.torrent.smart.StreamLanguage.FRENCH -> R.string.smart_lang_fr
        com.enigmacast.domain.torrent.smart.StreamLanguage.SPANISH -> R.string.smart_lang_es
        com.enigmacast.domain.torrent.smart.StreamLanguage.PORTUGUESE -> R.string.smart_lang_pt
        com.enigmacast.domain.torrent.smart.StreamLanguage.POLISH -> R.string.smart_lang_pl
        com.enigmacast.domain.torrent.smart.StreamLanguage.TURKISH -> R.string.smart_lang_tr
        com.enigmacast.domain.torrent.smart.StreamLanguage.ANY -> R.string.smart_lang_any
    },
)
