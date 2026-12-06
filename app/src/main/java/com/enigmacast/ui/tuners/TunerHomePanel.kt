package com.enigmacast.ui.tuners

import com.enigmacast.ui.animation.PosterFocus
import com.enigmacast.ui.theme.skinSurface
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.enigmacast.ui.theme.CompactButton
import com.enigmacast.ui.theme.EnigmaType
import com.enigmacast.ui.theme.skinShape
import com.enigmacast.ui.theme.focusRequesterIf
import com.enigmacast.ui.theme.requestWhenReady
import com.enigmacast.ui.theme.holdPageFocus
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import com.enigmacast.ui.soccer.trapFocus
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.Text
import com.enigmacast.R
import com.enigmacast.domain.model.BouquetEntry
import com.enigmacast.domain.tuner.ScheduleItem
import com.enigmacast.domain.tuner.ScheduleKind
import com.enigmacast.domain.tuner.StopOption
import com.enigmacast.domain.tuner.TunerCard
import com.enigmacast.domain.tuner.TunerUse
import com.enigmacast.domain.tuner.TunerUseKind
import com.enigmacast.domain.tuner.stopOption
import com.enigmacast.ui.home.PivotColumn
import com.enigmacast.ui.home.PivotState
import com.enigmacast.ui.soccer.PageSection
import com.enigmacast.ui.soccer.focusLook
import com.enigmacast.ui.soccer.rememberFocusChain
import com.enigmacast.ui.soccer.rememberTvFocus
import com.enigmacast.ui.soccer.tvClick
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.LocalEdgeLeft
import com.enigmacast.ui.theme.TvChoiceDialog
import com.enigmacast.ui.theme.requestWhenAttached
import com.enigmacast.ui.theme.trackedFocusRequester
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CardShape get() = skinShape(12.dp)

/** One tuner card. Tall enough for the channel, programme and "This TV" line. Two rows set the player height. */
private val TunerCardHeight = 96.dp
private val TunerGap = 8.dp

/**
 * Home: one card per tuner (who uses it, which channel, programme) and what is scheduled
 * today. OK on a tuner opens Watch along / Stop stream.
 */
@Composable
fun TunerHomePanel(
    contentFocus: FocusRequester,
    menuFocus: FocusRequester,
    onRetreatTo: (FocusRequester) -> Unit,
    onWatch: (BouquetEntry) -> Unit,
    model: TunerHomeViewModel = hiltViewModel(),
    onXtream: () -> Unit = {},
    library: com.enigmacast.ui.dashboard.MyItemsViewModel = hiltViewModel(),
    showStream: Boolean = false,
    /** False when setup was finished without an Enigma2 box (IPTV-only). */
    hasReceiver: Boolean = true,
    /** Opens Settings → Receivers so the viewer can add a box later. */
    onAddReceiver: () -> Unit = {},
    /** A Torrent card in Continue watching: the dashboard opens the Torrent page on its info page. */
    onTorrent: () -> Unit = {},
    /**
     * Something plays in the mini player (IPTV live, Enigma2 live/timeshift/recording): it takes
     * focus, OK opens it full screen.
     */
    miniFocusable: Boolean = false,
    onMiniFullscreen: () -> Unit = {},
) {
    val streamFocus = remember { FocusRequester() }
    val iptvContinue by library.iptvContinue.collectAsStateWithLifecycle()
    // Back from an IPTV film started on Home: focus that card again.
    val iptvReturnFocus = remember { FocusRequester() }
    val iptvReturn = remember { library.returnKey?.takeIf { it.startsWith("home/") } }
    val iptvRowState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(iptvReturn, iptvContinue.isNotEmpty()) {
        if (iptvReturn == null) return@LaunchedEffect
        val index = iptvContinue.indexOfFirst { "home/${it.key}" == iptvReturn }
        if (index < 0) {
            // Still loading, or the card is gone (watched to the end): give up after a moment.
            kotlinx.coroutines.delay(1_500)
            library.consumeReturn()
            // The dashboard left the entry to this return: the page's own entry instead.
            contentFocus.requestWhenReady()
            return@LaunchedEffect
        }
        // The card on screen first, so its requester is attached; then the focus.
        iptvRowState.scrollToItem(index)
        if (!iptvReturnFocus.requestWhenAttached(maxFrames = 90)) contentFocus.requestWhenReady()
        library.consumeReturn()
    }
    LaunchedEffect(Unit) { model.whileVisible() }
    val left = Modifier.focusProperties { left = menuFocus }
    var chosen by remember { mutableStateOf<TunerCard?>(null) }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }
    var confirmStandby by remember { mutableStateOf(false) }
    var openSeries by remember { mutableStateOf<com.enigmacast.domain.series.SeriesGroup?>(null) }
    var openItem by remember { mutableStateOf<ScheduleItem?>(null) }
    var confirmCancel by remember { mutableStateOf<ScheduleItem?>(null) }

    // Removing a Continue watching card: the focus goes to its neighbour, or the next row when it was the only one.
    val cardFocus = remember { mutableMapOf<String, FocusRequester>() }
    fun cardRequester(key: String) = cardFocus.getOrPut(key) { FocusRequester() }
    var removedCard by remember { mutableStateOf<Pair<String, String?>?>(null) }
    val afterRow = remember { arrayOfNulls<FocusRequester>(1) }
    val currentContinue by androidx.compose.runtime.rememberUpdatedState(iptvContinue.map { "home/${it.key}" })
    LaunchedEffect(removedCard) {
        val (removed, target) = removedCard ?: return@LaunchedEffect
        kotlinx.coroutines.withTimeoutOrNull(3_000) {
            androidx.compose.runtime.snapshotFlow { removed !in currentContinue }.first { it: Boolean -> it }
        }
        val goal = target?.takeIf { it in currentContinue }
        val ok = if (goal != null) {
            val i = currentContinue.indexOf(goal)
            if (iptvRowState.layoutInfo.visibleItemsInfo.none { it.index == i }) iptvRowState.scrollToItem(i)
            cardRequester(goal).requestWhenAttached(maxFrames = 60)
        } else afterRow[0]?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
        if (!ok) contentFocus.requestWhenAttached()
        removedCard = null
    }
    CompositionLocalProvider(LocalEdgeLeft provides menuFocus) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(skinShape(16.dp))
                .background(Brush.verticalGradient(0f to Color(0xFF0E1C2E), 0.6f to EnigmaColors.Canvas))
                .onFocusChanged { if (it.hasFocus) onRetreatTo(menuFocus) }
                // A Continue watching card removed (long press › Remove) also keeps the focus on the page.
                .holdPageFocus(contentFocus, Triple(model.cards.map { it.index }, iptvContinue.map { it.key }, miniFocusable && showStream)),
        ) {
            val sections = remember { PivotState() }
            val chain = rememberFocusChain()
            // Explicit Up/Down to the neighbouring row on every card: the column is clipped and moved
            // by an offset, so a plain focus search may find nothing below and focus would stay put.
            fun rowNav(key: String) = Modifier.focusProperties {
                down = chain.neighbourKey(key, 1)?.let(chain::requester) ?: FocusRequester.Cancel
                up = chain.neighbourKey(key, -1)?.let(chain::requester) ?: FocusRequester.Cancel
            }
            val often = library.oftenNow
            val list = buildList {
                if (often.isNotEmpty()) add(PageSection("often") {
                    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).then(left)) {
                        Text(stringResource(R.string.often_now_title), color = EnigmaColors.Cyan, fontSize = 14.sp, fontWeight = EnigmaType.Strong)
                        Text(
                            often.joinToString("  ·  ") { it.name },
                            color = EnigmaColors.Text,
                            fontSize = 15.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                })
                if (!hasReceiver) {
                    add(PageSection("add_receiver") {
                        AddReceiverHintCard(
                            focus = contentFocus,
                            onAdd = onAddReceiver,
                            modifier = Modifier.fillMaxWidth().then(left),
                        )
                    })
                }
                if (hasReceiver) add(PageSection("tuners") {
                    val nextDown = chain.neighbourKey("tuners", 1)?.let(chain::requester) ?: FocusRequester.Cancel
                    val dot = when {
                        model.failed && !model.loading -> EnigmaColors.Danger
                        model.inStandby -> EnigmaColors.Accent
                        model.cards.isEmpty() -> EnigmaColors.Subtle
                        else -> EnigmaColors.Success
                    }
                    TunersRow(model, left, menuFocus, nextDown, showStream, dot, streamFocus.takeIf { miniFocusable && showStream }, onMiniFullscreen) { chosen = it }
                })
                // IPTV/Torrent Continue watching (Home has no recordings resume row): OK opens the info page, long press the options.
                if (iptvContinue.isNotEmpty() && library.iptvAllowed()) add(PageSection("iptv") {
                    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.library_continue), color = EnigmaColors.Text, fontSize = 16.sp, fontWeight = EnigmaType.Strong)
                        androidx.compose.foundation.lazy.LazyRow(state = iptvRowState, horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PosterFocus.ContentPadding) {
                            items(iptvContinue.size, key = { iptvContinue[it].key }) { i ->
                                val card = iptvContinue[i]
                                com.enigmacast.ui.dashboard.IptvCard(
                                    card = card,
                                    modifier = (if (i == 0) left else Modifier).then(rowNav("iptv"))
                                        .then(if (iptvReturn == "home/${card.key}") Modifier.trackedFocusRequester(iptvReturnFocus) else Modifier)
                                        .focusRequester(cardRequester("home/${card.key}"))
                                        .focusProperties { if (i == iptvContinue.lastIndex) right = FocusRequester.Cancel },
                                    // As in My Items: OK the info page (Back returns to this card), long press the options.
                                    onClick = { library.okIptv(card, "home/${card.key}", onXtream, onTorrent) },
                                    onOptions = { library.optionsIptv(card, "home/${card.key}") },
                                )
                            }
                        }
                    }
                })
                if (hasReceiver && model.series.isNotEmpty()) add(PageSection("series") { SeriesRow(model, left, rowNav("series")) { openSeries = it } })
                if (hasReceiver) add(PageSection("today") {
                    ScheduleRow(stringResource(R.string.home_schedule_title), model.schedule, model, left, rowNav("today"), emptyText = stringResource(R.string.home_schedule_empty)) { openItem = it }
                })
                if (hasReceiver && model.upcoming.isNotEmpty()) add(PageSection("upcoming") {
                    ScheduleRow(stringResource(R.string.home_upcoming_title), model.upcoming, model, left, rowNav("upcoming"), withDay = true) { openItem = it }
                })
            }
            chain.keys = list.map { it.key }
            // Row below the Continue watching row, else the one above: where the focus goes once it is empty.
            if ("iptv" in chain.keys) afterRow[0] = (chain.neighbourKey("iptv", 1) ?: chain.neighbourKey("iptv", -1))?.let(chain::requester)
            PivotColumn(sections, Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp)) {
                list.forEachIndexed { i, section ->
                    key(section.key) {
                        val entry = Modifier.focusRequesterIf(i == 0, contentFocus)
                        Box(sections.section(i).then(entry).then(chain.section(section.key))) { section.content() }
                    }
                }
            }
        }
    }

    com.enigmacast.ui.dashboard.IptvCardDialogs(library, onXtream, onTorrent, onRemove = { origin ->
        if (origin != null && origin.startsWith("home/")) {
            removedCard = origin to com.enigmacast.domain.ui.FocusAfterRemove.next(listOf(currentContinue), origin)
        }
    })
    chosen?.let { card ->
        val use = card.primary
        val canWatch = card.uses.any { it.reference.isNotBlank() }
        val choices = buildList {
            if (canWatch) add(stringResource(R.string.home_watch_along))
            if (!card.idle) add(stringResource(R.string.home_stop_stream))
            add(stringResource(R.string.cancel))
        }
        val watch = stringResource(R.string.home_watch_along)
        val stop = stringResource(R.string.home_stop_stream)
        val otherTitle = stringResource(R.string.home_stop_other_title)
        val other = card.uses.firstOrNull { it.kind == TunerUseKind.OTHER_STREAM }
        val otherMsg = stringResource(R.string.home_stop_other_message, other?.address?.ifBlank { null } ?: stringResource(R.string.home_unknown_client))
        val recMsg = stringResource(R.string.home_stop_rec_message)
        val stopped = stringResource(R.string.home_stopped_own)
        val lines = card.uses.map { useLine(it) }
        TvChoiceDialog(
            title = stringResource(R.string.home_tuner_name, card.letter) + (use?.let { " · " + it.channelName } ?: ""),
            message = lines.joinToString("\n").ifBlank { stringResource(R.string.home_tuner_idle) },
            choices = choices,
            onChoose = { i ->
                chosen = null
                when (choices[i]) {
                    watch -> card.uses.firstOrNull { it.reference.isNotBlank() }?.let { onWatch(BouquetEntry(it.channelName, it.reference)) }
                    stop -> when (card.stopOption()) {
                        StopOption.STOP_OWN -> { model.stopOwnStream(); info = stop to stopped }
                        StopOption.STANDBY_RECEIVER -> confirmStandby = true
                        StopOption.NOT_POSSIBLE_OTHER -> info = otherTitle to otherMsg
                        StopOption.NOT_POSSIBLE_RECORDING -> info = otherTitle to recMsg
                        StopOption.NOTHING -> Unit
                    }
                }
            },
            onDismiss = { chosen = null },
        )
    }
    if (confirmStandby) {
        TvChoiceDialog(
            title = stringResource(R.string.home_standby_title),
            message = stringResource(R.string.home_standby_message),
            choices = listOf(stringResource(R.string.home_standby_confirm), stringResource(R.string.cancel)),
            onChoose = { i -> confirmStandby = false; if (i == 0) model.standby() },
            onDismiss = { confirmStandby = false },
        )
    }
    openItem?.let { item ->
        val cancelRec = stringResource(R.string.home_cancel_recording)
        val cancelAuto = stringResource(R.string.home_cancel_autoswitch)
        val choices = buildList {
            if (item.recordingId != null || item.boxTimer != null) add(cancelRec)
            if (item.reminderKey != null) add(cancelAuto)
            add(stringResource(R.string.close))
        }
        TvChoiceDialog(
            title = item.title,
            message = scheduleLine(item, withDay = true),
            choices = choices,
            onChoose = { i -> openItem = null; if (choices[i] == cancelRec || choices[i] == cancelAuto) confirmCancel = item },
            onDismiss = { openItem = null },
        )
    }
    confirmCancel?.let { item ->
        val auto = item.kind == ScheduleKind.AUTOSWITCH
        TvChoiceDialog(
            title = stringResource(if (auto) R.string.home_cancel_autoswitch_title else R.string.home_cancel_recording_title, item.title),
            message = scheduleLine(item, withDay = true),
            choices = listOf(stringResource(if (auto) R.string.home_cancel_autoswitch else R.string.home_cancel_recording), stringResource(R.string.cancel)),
            onChoose = { i -> confirmCancel = null; if (i == 0) model.cancel(item) },
            onDismiss = { confirmCancel = null },
        )
    }
    openSeries?.let { group ->
        // Keep the dialog in step with refreshes (episodes cancelled meanwhile).
        val live = model.series.firstOrNull { it.key == group.key } ?: group
        SeriesEpisodesDialog(
            group = live,
            onCancelEpisode = { model.cancelEpisode(it) },
            onCancelAll = { model.cancelSeries(live); openSeries = null },
            onClose = { openSeries = null },
        )
    }
    info?.let { (title, message) ->
        TvChoiceDialog(title, message, listOf(stringResource(R.string.home_ok)), onChoose = { info = null }, onDismiss = { info = null })
    }
}

@Composable
private fun useLine(use: TunerUse): String = when (use.kind) {
    TunerUseKind.LIVE -> stringResource(R.string.home_use_live)
    TunerUseKind.RECORDING -> stringResource(R.string.home_use_recording)
    TunerUseKind.OWN_STREAM -> stringResource(R.string.home_use_own)
    TunerUseKind.OTHER_STREAM -> stringResource(R.string.home_use_other, use.address.ifBlank { "?" })
} + " · " + use.channelName

@Composable
private fun TunersRow(
    model: TunerHomeViewModel,
    left: Modifier,
    menuFocus: FocusRequester,
    nextDown: FocusRequester,
    showStream: Boolean,
    status: Color,
    /** Set when the mini player can take focus (something plays): Left from the first tuners reaches it. */
    streamFocus: FocusRequester?,
    onStreamOk: () -> Unit,
    onOpen: (TunerCard) -> Unit,
) {
    val foci = remember { List(4) { FocusRequester() } }
    val byIndex = model.cards.associateBy { it.index }
    val stackHeight = TunerCardHeight * 2 + TunerGap
    fun present(index: Int) = byIndex[index] != null
    // A and B side by side, C and D under them. The two rows are as tall as the player.
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).height(stackHeight),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        if (showStream) {
            val streamTv = rememberTvFocus()
            val focusable = streamFocus != null
            // TV guide frame (square, black, 16:9), but exactly as tall as the 2x2 tuner block so
            // top and bottom line up; the tuner cards keep their size, so no line drops out.
            Box(
                Modifier
                    .fillMaxHeight()
                    .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
                    .then(
                        if (streamFocus == null) Modifier else Modifier
                            .focusRequester(streamFocus)
                            .focusProperties {
                                // Top-left like the TV guide: Left to the menu, Right to the first tuner.
                                this.left = menuFocus
                                right = foci[(0..3).firstOrNull { present(it) } ?: 0]
                                up = FocusRequester.Cancel
                                down = nextDown
                            }
                            .then(left)
                            .tvClick(streamTv, onStreamOk),
                    )
                    .background(Color.Black)
                    .border(if (focusable && streamTv.focused) 3.dp else 0.dp, if (focusable && streamTv.focused) EnigmaColors.Cyan else Color.Transparent),
            ) {
                com.enigmacast.ui.dashboard.MiniStreamPlayer(Modifier.fillMaxSize())
                if (focusable && streamTv.focused) {
                    Text(
                        stringResource(R.string.mini_player_fullscreen),
                        color = Color.White,
                        fontSize = 10.sp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .background(Color.Black.copy(alpha = 0.6f), skinShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(10.dp)
                        .background(status, CircleShape),
                )
            }
        } else {
            Box(Modifier.padding(top = 4.dp).size(10.dp).background(status, CircleShape))
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(TunerGap)) {
            if (model.cards.isEmpty()) {
                val focus = rememberTvFocus()
                Box(
                    Modifier.focusProperties {
                        down = nextDown
                        up = FocusRequester.Cancel
                        this.left = streamFocus ?: menuFocus
                    }
                        .then(left)
                        .fillMaxSize()
                        .focusRequester(foci[0])
                        .then(tunerCardLook(focus.focused, CardShape))
                        .tvClick(focus) { model.message = null },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (model.loading) "…" else stringResource(R.string.home_unreachable),
                        color = EnigmaColors.Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                for (row in 0..1) {
                    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TunerGap)) {
                        for (col in 0..1) {
                            val index = row * 2 + col
                            val card = byIndex[index]
                            if (card == null) {
                                AbsentTuner(('A' + index).toString(), Modifier.weight(1f).fillMaxHeight())
                            } else {
                                // The mini player sits left of the tuners (as in the TV guide).
                                val leftTarget = if (col == 0 || !present(index - 1)) streamFocus ?: menuFocus else foci[index - 1]
                                val rightTarget = if (col == 1 || !present(index + 1)) FocusRequester.Cancel else foci[index + 1]
                                val downTarget = if (index + 2 < 4 && present(index + 2)) foci[index + 2] else nextDown
                                val upTarget = if (index >= 2 && present(index - 2)) foci[index - 2] else FocusRequester.Cancel
                                TunerCardView(
                                    card,
                                    model,
                                    Modifier.focusProperties {
                                        this.left = leftTarget
                                        right = rightTarget
                                        down = downTarget
                                        up = upTarget
                                    }
                                        .then(if (leftTarget == menuFocus) left else Modifier)
                                        .weight(1f)
                                        .focusRequester(foci[index]),
                                    stretch = true,
                                ) { onOpen(card) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The surface of a tuner card: a step lighter than the page (raised tone, soft top-to-bottom
 * gradient), a hairline edge and a soft shadow, all derived from the active skin. Focus keeps the
 * app's card focus (selected tone, 2 dp highlight border) and adds a faint glow in that colour.
 * [dim] is for a tuner slot the receiver does not have.
 */
@Composable
private fun tunerCardLook(focused: Boolean, shape: androidx.compose.ui.graphics.Shape, dim: Boolean = false): Modifier {
    val elevation by androidx.compose.animation.core.animateDpAsState(
        when {
            dim -> 0.dp
            focused -> 10.dp
            else -> 4.dp
        },
        label = "tunerElevation",
    )
    val c = EnigmaColors
    val top: Color
    val bottom: Color
    if (focused) {
        top = androidx.compose.ui.graphics.lerp(c.Selected, c.Text, 0.07f)
        bottom = c.Selected
    } else {
        top = androidx.compose.ui.graphics.lerp(c.Raised, c.Text, 0.07f)
        bottom = androidx.compose.ui.graphics.lerp(c.Card, c.Raised, 0.5f)
    }
    val glow = if (focused) c.Cyan.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.55f)
    if (com.enigmacast.ui.theme.ActiveSkin.current.glass != null) {
        return Modifier
            .then(if (dim) Modifier.alpha(0.6f) else Modifier)
            .skinSurface(if (focused) c.Selected else c.Card, shape, focused = focused && !dim)
            .clip(shape)
    }
    return Modifier
        .then(if (dim) Modifier.alpha(0.6f) else Modifier)
        .then(if (com.enigmacast.ui.animation.LocalMotionSpec.current.shadows) Modifier.shadow(elevation, shape, clip = false, ambientColor = glow, spotColor = glow) else Modifier)
        .background(Brush.verticalGradient(listOf(top, bottom)), shape)
        .border(
            if (focused) 2.dp else 1.dp,
            if (focused) c.Cyan else c.Text.copy(alpha = 0.10f),
            shape,
        )
        .clip(shape)
}

/** A tuner this receiver does not have. Shown, but not focusable, until a box with that slot connects. */
@Composable
private fun AbsentTuner(letter: String, modifier: Modifier) {
    Column(
        modifier.then(tunerCardLook(false, CardShape, dim = true)).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(22.dp).clip(skinShape(8.dp)).background(EnigmaColors.CardBorder),
                contentAlignment = Alignment.Center,
            ) { Text(letter, color = EnigmaColors.Muted, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
            Text(
                stringResource(R.string.home_tuner_name, letter),
                color = EnigmaColors.Muted, fontSize = 12.sp, fontWeight = EnigmaType.Strong,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(stringResource(R.string.home_tuner_absent), color = EnigmaColors.Subtle, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun TunerCardView(
    card: TunerCard,
    model: TunerHomeViewModel,
    modifier: Modifier,
    stretch: Boolean = false,
    onClick: () -> Unit,
) {
    val focus = rememberTvFocus()
    val use = card.primary
    val channel = use?.reference?.let { model.channelInfo[it] }
    Column(
        modifier
            .then(if (stretch) Modifier.fillMaxWidth().fillMaxHeight() else Modifier.width(232.dp).heightIn(min = 96.dp))
            .then(tunerCardLook(focus.focused, CardShape))
            .tvClick(focus, onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(22.dp).clip(skinShape(8.dp))
                    .background(if (card.idle) EnigmaColors.CardBorder else EnigmaColors.Cyan),
                contentAlignment = Alignment.Center,
            ) { Text(card.letter, color = if (card.idle) EnigmaColors.Text else Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp) }
            Column(Modifier.padding(start = 8.dp).weight(1f)) {
                Text(card.name.ifBlank { stringResource(R.string.home_tuner_name, card.letter) }, color = EnigmaColors.Text, fontSize = 12.sp, fontWeight = EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(card.type, color = EnigmaColors.Subtle, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (use != null && use.reference.isNotBlank()) Picon(model, use)
        }
        if (use == null) {
            Text(stringResource(R.string.home_tuner_idle), color = EnigmaColors.Muted, fontSize = 12.sp)
        } else {
            Text(use.channelName, color = EnigmaColors.Text, fontSize = 13.sp, fontWeight = EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Bouquet and programme share a line to keep the card short.
            val sub = listOfNotNull(channel?.bouquet?.takeIf { it.isNotBlank() }, channel?.now?.title).joinToString(" · ")
            if (sub.isNotBlank()) Text(sub, color = EnigmaColors.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            card.uses.forEach { u ->
                Text(useLine(u).substringBefore(" · "), color = if (u.kind == TunerUseKind.OWN_STREAM) EnigmaColors.Cyan else EnigmaColors.Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Picon(model: TunerHomeViewModel, use: TunerUse, small: Boolean = false) {
    val bitmap by produceState<ImageBitmap?>(model.cachedPicon(use.reference, use.channelName), use.reference) {
        if (value == null) value = model.picon(use.reference, use.channelName)
    }
    bitmap?.let { Image(it, contentDescription = null, modifier = if (small) Modifier.width(26.dp).height(16.dp) else Modifier.width(44.dp).height(27.dp)) }
}

@Composable
private fun scheduleLine(item: ScheduleItem, withDay: Boolean): String {
    val fmt = remember(withDay) { SimpleDateFormat(if (withDay) "EEE d MMM  HH:mm" else "HH:mm", Locale.getDefault()) }
    val clock = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val span = fmt.format(Date(item.beginEpochSec * 1000)) +
        if (item.endEpochSec > item.beginEpochSec) "–" + clock.format(Date(item.endEpochSec * 1000)) else ""
    val margins = if (item.marginBeforeMin > 0 || item.marginAfterMin > 0) "  " + stringResource(R.string.home_margins, item.marginBeforeMin, item.marginAfterMin) else ""
    return listOf(item.channelName, span + margins).filter { it.isNotBlank() }.joinToString(" · ")
}

/** A row of scheduled cards (recordings and AutoSwitches); OK opens Cancel / Close. */
@Composable
private fun ScheduleRow(
    title: String,
    items: List<ScheduleItem>,
    model: TunerHomeViewModel,
    left: Modifier,
    nav: Modifier,
    withDay: Boolean = false,
    emptyText: String = "",
    onOpen: (ScheduleItem) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, color = EnigmaColors.Text, fontSize = 16.sp, fontWeight = EnigmaType.Strong)
        if (items.isEmpty()) {
            val focus = rememberTvFocus()
            Box(left.then(nav).width(320.dp).then(focusLook(focus.focused, CardShape)).tvClick(focus) {}.padding(12.dp)) {
                Text(emptyText, color = EnigmaColors.Muted, fontSize = 13.sp)
            }
            return@Column
        }
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PosterFocus.ContentPadding) {
            items(items.size, key = { items[it].id }) { i ->
                val item = items[i]
                ScheduleCard(item, model, withDay, (if (i == 0) left else Modifier).then(nav)) { onOpen(item) }
            }
        }
    }
}

@Composable
private fun ScheduleCard(item: ScheduleItem, model: TunerHomeViewModel, withDay: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val focus = rememberTvFocus()
    val fmt = remember(withDay) { SimpleDateFormat(if (withDay) "EEE HH:mm" else "HH:mm", Locale.getDefault()) }
    val clock = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val poster = model.titlePosters[item.title]
    Row(
        modifier.width(256.dp).height(88.dp).then(focusLook(focus.focused, CardShape)).tvClick(focus, onClick).padding(7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.width(49.dp).height(74.dp).clip(skinShape(8.dp)).background(EnigmaColors.CardBorder), contentAlignment = Alignment.Center) {
            if (poster != null) {
                coil3.compose.AsyncImage(
                    model = com.enigmacast.data.tmdb.TmdbJson.image(poster, "w185"),
                    contentDescription = item.title,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                com.enigmacast.ui.components.DefaultArtwork(item.title, Modifier.fillMaxSize())
            }
            if (item.running) {
                Text(
                    stringResource(R.string.home_now_running), color = Color.White, fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.TopStart).padding(3.dp).background(Color(0xFFE53935), skinShape(4.dp)).padding(horizontal = 4.dp),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(item.title, color = EnigmaColors.Text, fontSize = 13.sp, fontWeight = EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.reference.isNotBlank()) Picon(model, TunerUse(TunerUseKind.LIVE, item.channelName, item.reference), small = true)
                Text(item.channelName, color = EnigmaColors.Subtle, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            val span = fmt.format(Date(item.beginEpochSec * 1000)) +
                if (item.endEpochSec > item.beginEpochSec) "–" + clock.format(Date(item.endEpochSec * 1000)) else ""
            Text(span, color = EnigmaColors.Cyan, fontSize = 11.sp)
            Text(
                stringResource(
                    when (item.kind) {
                        ScheduleKind.BOX_TIMER, ScheduleKind.BOX_RECORDING -> R.string.home_kind_box_rec
                        ScheduleKind.TV_RECORDING -> R.string.home_kind_tv_rec
                        ScheduleKind.AUTOSWITCH -> R.string.home_kind_autoswitch
                    },
                ),
                color = if (item.kind == ScheduleKind.AUTOSWITCH) EnigmaColors.Accent else Color(0xFFFF7A7A),
                fontSize = 11.sp,
                modifier = Modifier.border(1.dp, EnigmaColors.CardBorder, skinShape(4.dp)).padding(horizontal = 5.dp),
            )
        }
    }
}

@Composable
private fun SeriesRow(model: TunerHomeViewModel, left: Modifier, nav: Modifier, onOpen: (com.enigmacast.domain.series.SeriesGroup) -> Unit) {
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.home_series_title), color = EnigmaColors.Text, fontSize = 16.sp, fontWeight = EnigmaType.Strong)
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PosterFocus.ContentPadding) {
            items(model.series.size, key = { model.series[it].key }) { i ->
                val group = model.series[i]
                SeriesCard(group, model.posters[group.key], (if (i == 0) left else Modifier).then(nav)) { onOpen(group) }
            }
        }
    }
}

@Composable
private fun SeriesCard(group: com.enigmacast.domain.series.SeriesGroup, poster: String?, modifier: Modifier, onClick: () -> Unit) {
    val focus = rememberTvFocus()
    val time = remember { SimpleDateFormat("EEE HH:mm", Locale.getDefault()) }
    Row(
        modifier.width(256.dp).height(88.dp).then(focusLook(focus.focused, CardShape)).tvClick(focus, onClick).padding(7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.width(49.dp).height(74.dp).clip(skinShape(8.dp)).background(EnigmaColors.CardBorder), contentAlignment = Alignment.Center) {
            if (poster != null) {
                coil3.compose.AsyncImage(
                    model = com.enigmacast.data.tmdb.TmdbJson.image(poster, "w185"),
                    contentDescription = group.title,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                com.enigmacast.ui.components.DefaultArtwork(group.title, Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(group.title, color = EnigmaColors.Text, fontSize = 13.sp, fontWeight = EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(group.channelName, color = EnigmaColors.Subtle, fontSize = 11.sp, maxLines = 1)
            if (group.episodes.isEmpty()) {
                Text(stringResource(R.string.series_rule_only), color = EnigmaColors.Muted, fontSize = 11.sp, maxLines = 2)
            } else {
                Text(androidx.compose.ui.res.pluralStringResource(R.plurals.home_series_count, group.episodes.size, group.episodes.size), color = EnigmaColors.Cyan, fontSize = 11.sp)
                group.next?.let { Text(stringResource(R.string.home_series_next, time.format(Date(it.beginEpochSec * 1000))), color = EnigmaColors.Muted, fontSize = 11.sp) }
            }
        }
    }
}

/** Episodes of a series card: OK on an episode cancels it (asks first); Cancel all asks, then removes everything. */
@Composable
private fun SeriesEpisodesDialog(
    group: com.enigmacast.domain.series.SeriesGroup,
    onCancelEpisode: (com.enigmacast.domain.recording.Recording) -> Unit,
    onCancelAll: () -> Unit,
    onClose: () -> Unit,
) {
    var askEpisode by remember { mutableStateOf<com.enigmacast.domain.recording.Recording?>(null) }
    var askAll by remember { mutableStateOf(false) }
    val time = remember { SimpleDateFormat("EEE d MMM  HH:mm", Locale.getDefault()) }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        com.enigmacast.ui.theme.NavigationSoundsForWindow()
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        Column(
            Modifier.width(560.dp).background(EnigmaColors.Selected, skinShape(14.dp))
                .border(1.dp, EnigmaColors.CardBorder, skinShape(14.dp)).padding(16.dp)
                .trapFocus(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.home_series_dialog, group.title, group.channelName), color = EnigmaColors.Text, fontSize = 18.sp, fontWeight = EnigmaType.Strong, maxLines = 2)
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (group.episodes.isEmpty()) Text(stringResource(R.string.series_rule_only), color = EnigmaColors.Muted, fontSize = 13.sp)
                group.episodes.forEachIndexed { i, ep ->
                    val focus = rememberTvFocus()
                    Row(
                        Modifier.fillMaxWidth().focusRequesterIf(i == 0, first)
                            .then(focusLook(focus.focused, CardShape)).tvClick(focus) { askEpisode = ep }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(time.format(Date(ep.beginEpochSec * 1000)), color = EnigmaColors.Cyan, fontSize = 13.sp, modifier = Modifier.width(150.dp))
                        Text(ep.title, color = EnigmaColors.Text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Text(
                            stringResource(if (ep.place == com.enigmacast.domain.recording.RecordingPlace.TV) R.string.myitems_on_tv else R.string.myitems_on_box),
                            color = EnigmaColors.Subtle, fontSize = 11.sp,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.enigmacast.ui.components.EnigmaGlassButton(
                    stringResource(R.string.series_cancel_all), { askAll = true },
                    if (group.episodes.isEmpty()) Modifier.focusRequester(first) else Modifier,
                )
                com.enigmacast.ui.components.EnigmaGlassButton(stringResource(R.string.close), onClose)
            }
        }
    }
    askEpisode?.let { ep ->
        TvChoiceDialog(
            title = stringResource(R.string.series_cancel_episode),
            message = ep.title + " · " + time.format(Date(ep.beginEpochSec * 1000)),
            choices = listOf(stringResource(R.string.series_cancel_episode), stringResource(R.string.cancel)),
            onChoose = { i -> askEpisode = null; if (i == 0) onCancelEpisode(ep) },
            onDismiss = { askEpisode = null },
        )
    }
    if (askAll) {
        TvChoiceDialog(
            title = stringResource(R.string.series_cancel_all_title, group.title),
            message = stringResource(R.string.series_cancel_all_message),
            choices = listOf(stringResource(R.string.series_cancel_all), stringResource(R.string.cancel)),
            onChoose = { i -> askAll = false; if (i == 0) onCancelAll() },
            onDismiss = { askAll = false },
        )
    }
}

@Composable
private fun AddReceiverHintCard(
    focus: FocusRequester,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .then(tunerCardLook(false, CardShape))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            stringResource(R.string.home_add_receiver_title),
            color = EnigmaColors.Text,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            stringResource(R.string.home_add_receiver_body),
            color = EnigmaColors.Muted,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        )
        CompactButton(
            label = stringResource(R.string.home_add_receiver_action),
            onClick = onAdd,
            modifier = Modifier.focusRequester(focus),
        )
    }
}
