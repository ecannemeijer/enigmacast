package com.enigmacast.ui.xtream

import com.enigmacast.ui.theme.glassSheen
import com.enigmacast.ui.theme.skinCanvas
import com.enigmacast.ui.theme.skinPane
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.enigmacast.ui.theme.requestWhenAttached
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.tv.material3.Text
import com.enigmacast.R
import com.enigmacast.domain.xtream.IptvKeyAction
import com.enigmacast.domain.xtream.IptvPlayerKeys
import com.enigmacast.domain.xtream.XtreamEpg
import com.enigmacast.domain.xtream.XtreamItem
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import com.enigmacast.domain.xtream.XtreamSection
import com.enigmacast.ui.components.EnigmaLoadingIndicator
import com.enigmacast.ui.components.KeepAnchored
import com.enigmacast.ui.components.LivePanelWidths
import com.enigmacast.ui.components.TrackRows
import com.enigmacast.ui.components.ensureVisible
import com.enigmacast.ui.components.EnigmaProgramProgress
import com.enigmacast.ui.theme.CompactListRow
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.EnigmaType
import com.enigmacast.ui.theme.TvChoiceDialog
import com.enigmacast.ui.theme.focusListRow
import com.enigmacast.ui.theme.focusRequesterIf
import com.enigmacast.ui.theme.requestWhenReady
import com.enigmacast.ui.player.NextUpCard
import com.enigmacast.ui.player.phoneVolumeSwipe
import com.enigmacast.ui.theme.wrapListEnds
import com.enigmacast.ui.theme.skinShape
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val TimeFormat = DateTimeFormatter.ofPattern("HH:mm")
private const val LOGO_SETTLE_MS = 150L

private fun time(sec: Long) = TimeFormat.format(Instant.ofEpochSecond(sec).atZone(ZoneId.systemDefault()))

/** Clock, or day and clock when the programme is not today, so the past stays readable. */
private fun guideWhen(sec: Long, nowSec: Long): String {
    val zone = ZoneId.systemDefault()
    val start = Instant.ofEpochSecond(sec).atZone(zone)
    val today = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
    val clock = TimeFormat.format(start)
    return if (start.toLocalDate() == today) clock else "${start.dayOfMonth}/${start.monthValue} $clock"
}

/** Which columns the side panel shows, as in the Enigma2 channel list. */
private enum class PanelColumn { CATEGORIES, CHANNELS, GUIDE, VOD_CATEGORIES, VOD_GRID }

/** A provider header or one of its categories in the live categories column. */
private sealed interface CategoryEntry {
    val providerId: String
    val providerName: String
    data class Provider(override val providerId: String, override val providerName: String, val expanded: Boolean) : CategoryEntry
    data class Row(val category: com.enigmacast.domain.xtream.XtreamCategory) : CategoryEntry {
        override val providerId: String get() = category.providerId
        override val providerName: String get() = category.providerName
    }
}

/**
 * IPTV in full screen, laid out and driven like the Enigma2 channel player. The list opens on
 * the channels only; Right shows the focused channel's programmes, Left the categories.
 * While a live stream plays, one Back closes the channel list or the categories and stays full
 * screen; Back on the banner hides it, and Back on the bare picture leaves. Films keep their
 * own Back. With the list closed the keys follow [IptvPlayerKeys]: Up/Down zap (Up = next),
 * OK shows the banner, Down on that banner opens the options row.
 */
@Composable
fun XtreamScreen(
    onBack: () -> Unit,
    onSearch: () -> Unit = {},
    /** Back on the live picture: the IPTV TV guide (dashboard or hotel menu); false when not available. */
    onGuide: () -> Boolean = { false },
) {
    val model: XtreamViewModel = hiltViewModel()
    val detection by model.detection.collectAsStateWithLifecycle()
    val bindings by model.keyBindings.collectAsStateWithLifecycle()
    // Live TV from the menu starts on the last channel, so the list stays closed until playback fails.
    // A film or episode that is already playing (or about to, from the dashboard) keeps the list closed.
    val vodOnScreen = model.vodFromDashboard || model.playing?.item?.section.let { it != null && it != XtreamSection.LIVE } == true
    // OK on the dashboard's mini player: the channel that plays there, full screen, list closed.
    var panelOpen by remember { mutableStateOf(!model.openLiveFullscreen && !vodOnScreen && !model.liveResume) }
    var column by remember { mutableStateOf(PanelColumn.CATEGORIES) }
    val liveChannelList = com.enigmacast.ui.components.rememberPresetList()
    val liveCategoryList = com.enigmacast.ui.components.rememberPresetList()
    var bannerUntil by remember { mutableStateOf(0L) }
    var bannerFromZap by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val categoryFocus = remember { FocusRequester() }
    val itemFocus = remember { FocusRequester() }
    val guideFocus = remember { FocusRequester() }
    val gridFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    // "Next episode" card: Play has the focus while the card is up.
    val nextFocus = remember { FocusRequester() }
    var openRequest by remember { mutableIntStateOf(0) }
    // Live channel list: the row last focused (its lazy key) and the row that carries itemFocus.
    // Left from the programme panel, Back and Right from the categories return to that row.
    var channelKey by remember { mutableStateOf<String?>(null) }
    var channelTarget by remember { mutableStateOf<String?>(null) }
    val liveKeys = remember(model.items) { com.enigmacast.domain.xtream.LazyKeys.keyed(model.items, "live") { "${it.section.name}:${it.id}" } }
    var quickBar by remember { mutableStateOf(false) }
    var recentBar by remember { mutableStateOf(false) }
    /** OK on live IPTV: the mini OSD at the top with the recent channels (then the options) below. */
    var okOsd by remember { mutableStateOf(false) }
    LaunchedEffect(recentBar, quickBar) { if (!recentBar && !quickBar) okOsd = false }
    var plotExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(okOsd) { if (!okOsd) plotExpanded = false }
    var recentToken by remember { mutableIntStateOf(0) }
    androidx.activity.compose.BackHandler(enabled = recentBar || model.equivalentsState.open) {
        if (model.equivalentsState.open) model.closeEquivalent() else recentBar = false
    }
    androidx.compose.runtime.DisposableEffect(recentBar, model.equivalentsState.open) {
        if (recentBar || model.equivalentsState.open) {
            com.enigmacast.ui.remote.PanelBackGuard.register {
                if (model.equivalentsState.open) {
                    model.closeEquivalent()
                    true
                } else if (recentBar) {
                    recentBar = false
                    true
                } else {
                    false
                }
            }
        }
        onDispose { com.enigmacast.ui.remote.PanelBackGuard.unregister() }
    }
    // Films, episodes and catch-up: the Stremio-style VOD OSD (keys in VodOsdKeys).
    val vodOsd = remember { com.enigmacast.ui.player.VodOsdController() }
    fun playingVod() = model.playing?.let { it.episode != null || it.item?.section == XtreamSection.MOVIES } == true || model.catchup
    LaunchedEffect(model.catchup) { if (model.catchup) vodOsd.show() }
    // Hidden again: the keys come back to the player.
    LaunchedEffect(vodOsd.visible) { if (!vodOsd.visible && vodOsd.showToken > 0) openRequest++ }
    var quickToken by remember { mutableIntStateOf(0) }

    fun showBanner(fromZap: Boolean, withDetails: Boolean = false) {
        // A film or episode has no channel banner: its OSD comes up instead.
        if (playingVod()) { vodOsd.show(); return }
        bannerFromZap = fromZap
        details = withDetails
        // A zap (or Info) brings the normal banner: the mini OSD and its rows close.
        if (okOsd) { okOsd = false; recentBar = false; quickBar = false }
        bannerUntil = System.currentTimeMillis() + if (withDetails) 10_000 else 5_000
    }
    LaunchedEffect(Unit) {
        if (!model.liveResume) return@LaunchedEffect
        model.consumeLiveResume()
        panelOpen = false
        showBanner(fromZap = false)
    }
    // Closing the panel (Back, a timeout, the menu) after only browsing another live category:
    // the playing channel's category is shown again, so the next Left opens on that channel.
    LaunchedEffect(panelOpen) {
        if (!panelOpen) { channelKey = null; channelTarget = null }
        if (!panelOpen && model.playingLive) model.restorePlayingCategory()
    }
    /**
     * Focus into the live channel list: the remembered channel, else the playing one, else the
     * first row on screen ([com.enigmacast.domain.xtream.LiveListFocus]). The row is scrolled on
     * screen first: a row that is not composed cannot take the focus, and that used to drop
     * the focus into the categories (and keep it there on every Right).
     */
    suspend fun focusChannels(): Boolean {
        if (model.series != null) return itemFocus.requestWhenReady(4)
        val keys = liveKeys.map { it.key }
        if (keys.isEmpty()) return false
        val state = liveChannelList.state
        androidx.compose.runtime.withFrameNanos { }
        kotlinx.coroutines.withTimeoutOrNull(500) {
            snapshotFlow { state.layoutInfo.visibleItemsInfo.size }.first { it > 0 }
        }
        fun visibleRows(): List<Int> {
            val info = state.layoutInfo
            return info.visibleItemsInfo
                .filter { com.enigmacast.domain.remote.ListAnchor.fullyVisible(it.offset, it.offset + it.size, info.viewportStartOffset, info.viewportEndOffset) }
                .map { it.index }
        }
        val playingItem = model.playing?.item
        val playingIndex = if (playingItem == null) -1 else model.items.indexOfFirst { com.enigmacast.domain.xtream.IptvZapList.same(it, playingItem) }
        suspend fun tryRow(remembered: String?, playing: Int): Boolean {
            val visible = visibleRows()
            val target = com.enigmacast.domain.xtream.LiveListFocus.target(keys, remembered, playing, visible)
            if (target < 0) return false
            channelTarget = keys[target]
            if (com.enigmacast.domain.xtream.LiveListFocus.needsScroll(target, visible)) {
                state.scrollToItem(liveChannelList.firstVisibleFor(target, keys.size))
            }
            return itemFocus.requestWhenReady(6)
        }
        if (tryRow(channelKey, playingIndex)) return true
        // Last resort: any row on screen, never the categories while the list has rows.
        return tryRow(null, -1)
    }
    fun openPanel() {
        // Live on screen: Left always opens the channel list, never a film/series page browsed meanwhile.
        if (model.playing?.item?.section == XtreamSection.LIVE && model.returnToPlayingLive()) {
            column = PanelColumn.CATEGORIES
            model.closeGuide()
            panelOpen = true
            openRequest++
            return
        }
        val vod = model.section != XtreamSection.LIVE
        column = when {
            vod && model.items.isNotEmpty() -> PanelColumn.VOD_GRID
            vod -> PanelColumn.VOD_CATEGORIES
            model.items.isNotEmpty() || model.series != null -> PanelColumn.CHANNELS
            else -> PanelColumn.CATEGORIES
        }
        model.closeGuide()
        panelOpen = true
        openRequest++
    }
    val openPlayingGuide: () -> Unit = {
        val item = model.playing?.item?.takeIf { it.section == XtreamSection.LIVE }
        if (item != null) {
            model.openGuide(item)
            column = PanelColumn.GUIDE
            panelOpen = true
            quickBar = false
            openRequest++
        }
    }

    LaunchedEffect(detection) { model.open() }
    // Opened from Library: a film plays full screen, a series shows its info page over the grid.
    // The end of a film started from Home/Library also returns there.
    LaunchedEffect(model.playerState.playbackState) {
        if (model.playerState.playbackState == "ENDED" && model.launchOrigin != null && model.playing?.item?.section != XtreamSection.LIVE) {
            model.stop(); model.exitToOrigin(); onBack()
        }
    }
    LaunchedEffect(model.libraryPlayed) {
        if (model.libraryPlayed > 0 && model.playing != null) {
            panelOpen = false
            showBanner(fromZap = false)
        }
    }
    LaunchedEffect(model.liveListNeeded) {
        if (!model.liveListNeeded) return@LaunchedEffect
        panelOpen = true
        openRequest++
        model.consumeLiveListNeeded()
    }
    LaunchedEffect(model.libraryDetail) {
        // Search and Library info open the page itself; the grid must not take that focus.
        if (model.libraryDetail > 0 && model.detail == null) { panelOpen = true; column = PanelColumn.VOD_GRID; openRequest++ }
    }
    // A live channel left with Back plays on in the dashboard's mini player; anything else stops.
    DisposableEffect(Unit) { onDispose { if (!model.consumeContinueInMini()) model.stop(); model.pip.stop() } }
    // Focus follows OK only: into the categories when a section loaded, into the list when it loaded.
    LaunchedEffect(model.categoriesReady) {
        if (model.categoriesReady > 0 && panelOpen) {
            column = if (model.section != XtreamSection.LIVE) PanelColumn.VOD_CATEGORIES
            else if (column == PanelColumn.CHANNELS || column == PanelColumn.GUIDE) PanelColumn.CATEGORIES else column
            categoryFocus.requestWhenReady()
        }
    }
    LaunchedEffect(model.itemsReady) {
        if (model.itemsReady > 0 && panelOpen) {
            if (model.section != XtreamSection.LIVE) {
                column = PanelColumn.VOD_GRID
                openRequest++
            } else {
                column = PanelColumn.CHANNELS
                // A newly chosen category opens on its playing channel or its first row on screen.
                channelKey = null
                channelTarget = null
                focusChannels()
            }
        }
    }
    LaunchedEffect(panelOpen, openRequest, column) {
        if (model.detailPresented) return@LaunchedEffect
        if (!panelOpen) {
            // The OSD closing must not take the focus from the Next card (OK then paused instead).
            if (model.nextOffer() != null && !vodOsd.visible && nextFocus.requestWhenReady(4)) return@LaunchedEffect
            rootFocus.requestWhenReady()
            return@LaunchedEffect
        }
        when (column) {
            PanelColumn.GUIDE -> guideFocus.requestWhenReady()
            PanelColumn.CHANNELS -> if (!focusChannels() && (model.series != null || model.items.isEmpty())) { column = PanelColumn.CATEGORIES }
            PanelColumn.CATEGORIES -> categoryFocus.requestWhenReady()
            PanelColumn.VOD_CATEGORIES -> categoryFocus.requestWhenReady()
            PanelColumn.VOD_GRID -> if (!gridFocus.requestWhenReady(4)) { column = PanelColumn.VOD_CATEGORIES }
        }
    }
    // The IPTV page is in front: background Enigma2 starts may not take the decoder from it.
    DisposableEffect(Unit) {
        model.setForeground(true)
        onDispose { model.setForeground(false) }
    }
    fun leave() {
        if (model.launchOrigin == null) model.markReturnToMenu()
        model.stop()
        model.exitToOrigin()
        onBack()
    }
    /**
     * Back on the bare live picture when the TV guide is not available (Premium): the page
     * closes and the channel plays on in the mini player (Home, Live TV) until another stream
     * starts. Hotel mode has no mini player: the guest's menu opens, never the launcher.
     */
    fun leaveLive() {
        if (!model.playingLive || com.enigmacast.domain.hotel.HotelRuntime.active) { leave(); return }
        if (model.launchOrigin == null) model.markReturnToMenu()
        model.continueInMiniPlayer()
        model.exitToOrigin()
        onBack()
    }
    fun playingLive() = model.playing?.item?.section == XtreamSection.LIVE
    /**
     * Back on the bare live picture: the TV guide on this channel. The channel plays on in the
     * guide's mini player; hotel mode has no mini player, so it stops there (the guide still
     * opens on it: it is the remembered channel).
     */
    fun leaveToGuide(): Boolean {
        if (!model.playingLive) return false
        if (!onGuide()) return false
        if (com.enigmacast.domain.hotel.HotelRuntime.active) model.stop() else model.continueInMiniPlayer()
        return true
    }
    // Preview and BackHandler can both see one press; the second call in that window is ignored.
    val liveBackAt = remember { longArrayOf(0L) }
    fun liveBack() {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - liveBackAt[0] < 80L) return
        liveBackAt[0] = now
        val bannerShown = System.currentTimeMillis() < bannerUntil
        when {
            // Mini OSD: Back on the options goes back to the recent channels.
            quickBar && okOsd -> { quickBar = false; recentBar = true; recentToken++ }
            quickBar -> { quickBar = false; showBanner(fromZap = false); openRequest++ }
            panelOpen && column == PanelColumn.GUIDE -> { model.closeGuide(); column = PanelColumn.CHANNELS; openRequest++ }
            panelOpen && column == PanelColumn.CHANNELS && model.series != null -> { model.closeSeries(); openRequest++ }
            panelOpen && column == PanelColumn.VOD_GRID -> { column = PanelColumn.VOD_CATEGORIES; openRequest++ }
            // Back in the overlay (channel list or categories): it closes and the channel plays on
            // full screen; never to the categories or out of the player (that is Back on the picture:
            // the TV guide). A category only browsed is dropped, so Left opens on the playing one.
            panelOpen -> {
                panelOpen = false
                model.closeGuide()
                model.returnToPlayingLive()
                openRequest++
            }
            model.numberEntry.isNotEmpty() -> model.cancelNumberEntry()
            // The info bar (OSD) up: Back only closes it and the channel stays full screen. Back on
            // the bare picture opens the TV guide on this channel (the channel list stays on Left).
            // Without the guide (Premium) the page closes as before.
            else -> when (com.enigmacast.domain.player.LiveBack.onPicture(osdVisible = bannerShown, insetPlaying = model.pip.playing())) {
                com.enigmacast.domain.player.LiveBackStep.HIDE_OSD -> { bannerUntil = 0L; details = false; openRequest++ }
                com.enigmacast.domain.player.LiveBackStep.STOP_INSET -> model.pip.stop()
                com.enigmacast.domain.player.LiveBackStep.GUIDE -> {
                    val menu = model.playingLive && com.enigmacast.ui.dashboard.LiveMenuOverlay.open(
                        com.enigmacast.ui.dashboard.LiveMenuOverlay.Source.IPTV,
                        enabled = model.backOpensMenu,
                        restoreFocus = { openRequest++ },
                        leavePlayer = {
                            model.continueInMiniPlayer()
                        },
                    )
                    if (!menu && !leaveToGuide()) leaveLive()
                }
            }
        }
    }
    BackHandler {
        if (model.moving) { model.cancelMove(); return@BackHandler }
        if (playingLive()) {
            liveBack()
            return@BackHandler
        }
        when {
            !panelOpen && model.nextOffer() != null -> { model.dismissUpcoming(); openRequest++ }
            quickBar -> { quickBar = false; openRequest++ }
            vodOsd.visible -> vodOsd.hide()
            panelOpen && column == PanelColumn.GUIDE -> { model.closeGuide(); column = PanelColumn.CHANNELS; openRequest++ }
            panelOpen && column == PanelColumn.VOD_GRID -> { column = PanelColumn.VOD_CATEGORIES; openRequest++ }
            // Channel list or an open series: one step back to the categories.
            panelOpen && column == PanelColumn.CHANNELS -> {
                if (model.series != null) model.closeSeries()
                column = PanelColumn.CATEGORIES
                openRequest++
            }
            panelOpen && (column == PanelColumn.CATEGORIES || column == PanelColumn.VOD_CATEGORIES) -> leave()
            // A film or episode in full screen: Back stops it and shows the grid again.
            // Started from Home/Library: stopping goes back there (focus on that card).
            model.launchOrigin != null && !panelOpen && model.playing != null && model.playing?.item?.section != XtreamSection.LIVE -> leave()
            model.vodFromDashboard && !panelOpen && model.playing != null && model.playing?.item?.section != XtreamSection.LIVE -> {
                model.stop()
                onBack()
            }
            !panelOpen && model.playing != null && model.playing?.item?.section != XtreamSection.LIVE -> { model.stop(); openPanel() }
            else -> leave()
        }
    }

    var nextCardFocused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black)
            .phoneVolumeSwipe()
            .focusRequester(rootFocus)
            .onPreviewKeyEvent { e ->
                val code = e.nativeKeyEvent.keyCode
                // Consume Back before the focused row can drop focus, then act once on release.
                if (model.showPipPicker || model.pip.listOpen.value) return@onPreviewKeyEvent false
                // Volgende / Annuleren have focus: Left, Right and OK belong to those buttons.
                if (nextCardFocused && model.nextOffer() != null) {
                    val steer = code == android.view.KeyEvent.KEYCODE_DPAD_LEFT ||
                        code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ||
                        code == android.view.KeyEvent.KEYCODE_DPAD_UP ||
                        code == android.view.KeyEvent.KEYCODE_DPAD_DOWN ||
                        code == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
                        code == android.view.KeyEvent.KEYCODE_ENTER ||
                        code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
                    if (steer) return@onPreviewKeyEvent false
                }
                if (model.equivalentsState.open) {
                    if (code == android.view.KeyEvent.KEYCODE_BACK) {
                        if (e.type == KeyEventType.KeyUp) model.closeEquivalent()
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }
                if (recentBar) {
                    when {
                        code == android.view.KeyEvent.KEYCODE_BACK -> {
                            if (e.type == KeyEventType.KeyUp) recentBar = false
                            return@onPreviewKeyEvent true
                        }
                        // Mini OSD: the strip is the top row; Down to the options, Up stays.
                        okOsd && code == android.view.KeyEvent.KEYCODE_DPAD_UP -> return@onPreviewKeyEvent true
                        okOsd && code == android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                                recentBar = false
                                quickBar = true
                                quickToken++
                            }
                            return@onPreviewKeyEvent true
                        }
                        code == android.view.KeyEvent.KEYCODE_DPAD_UP && e.type == KeyEventType.KeyDown -> {
                            recentBar = false
                            quickBar = true
                            quickToken++
                            return@onPreviewKeyEvent true
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                }
                // Mini OSD: the options are the bottom row; Up goes back to the recent channels.
                if (okOsd && quickBar && (code == android.view.KeyEvent.KEYCODE_DPAD_UP || code == android.view.KeyEvent.KEYCODE_DPAD_DOWN)) {
                    if (code == android.view.KeyEvent.KEYCODE_DPAD_UP && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                        quickBar = false
                        recentBar = true
                        recentToken++
                    }
                    return@onPreviewKeyEvent true
                }
                // The options row may not own focus on every remote; handle the second Down here too.
                if (quickBar && e.type == KeyEventType.KeyDown && code == android.view.KeyEvent.KEYCODE_DPAD_DOWN) {
                    recentBar = true
                    recentToken++
                    quickBar = false
                    bannerUntil = 0L
                    return@onPreviewKeyEvent true
                }
                // The card is up but lost the focus (OSD closed, back from a menu): OK plays the
                // next episode, the arrows go to the card.
                if (!nextCardFocused && !panelOpen && !quickBar && !vodOsd.visible && e.type == KeyEventType.KeyDown &&
                    e.nativeKeyEvent.repeatCount == 0 && model.nextOffer() != null
                ) {
                    when (code) {
                        android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            model.playUpcoming(); openRequest++
                            return@onPreviewKeyEvent true
                        }
                        android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                        android.view.KeyEvent.KEYCODE_DPAD_UP, android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (runCatching { nextFocus.requestFocus() }.isSuccess) return@onPreviewKeyEvent true
                        }
                    }
                }
                // Moving a channel: Back undoes the move instead of leaving.
                if (model.moving && code == android.view.KeyEvent.KEYCODE_BACK) {
                    if (e.type == KeyEventType.KeyUp) model.cancelMove()
                    return@onPreviewKeyEvent true
                }
                if (playingLive() && code == android.view.KeyEvent.KEYCODE_BACK) {
                    if (e.type == KeyEventType.KeyUp && e.nativeKeyEvent.repeatCount == 0) liveBack()
                    return@onPreviewKeyEvent true
                }
                if (panelOpen || quickBar || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (code == android.view.KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                if (playingVod()) {
                    if (vodOsd.onKeyDown(code, e.nativeKeyEvent.repeatCount, model::togglePause)) return@onPreviewKeyEvent true
                    // Shown: the focused OSD control takes the key.
                    if (vodOsd.visible) return@onPreviewKeyEvent false
                }
                val bannerShown = model.playing != null && System.currentTimeMillis() < bannerUntil
                val playing = model.playing
                val vod = playing != null && (playing.episode != null || playing.item?.section == XtreamSection.MOVIES)
                val repeat = e.nativeKeyEvent.repeatCount
                // Every key while the banner shows keeps it up for its full time again (as on the own tuner).
                if (com.enigmacast.domain.tuner.BannerTimer.restartsOnKey(bannerShown, quickBar, keyDown = true)) {
                    bannerUntil = System.currentTimeMillis() + if (details) 10_000 else 5_000
                }
                val okKey = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER || code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
                val okAction = IptvPlayerKeys.action(code, bindings, bannerShown, bannerFromZap, vod)
                // OK on live IPTV (also on a zap banner): the mini OSD at the top with the recent channels.
                if (okKey && !vod && playing?.item?.section == XtreamSection.LIVE && !(model.pip.playing() && !panelOpen) &&
                    (okAction == IptvKeyAction.Banner || okAction == IptvKeyAction.OptionsBanner)
                ) {
                    if (repeat == 0) {
                        bannerUntil = 0L
                        details = false
                        quickBar = false
                        okOsd = true
                        recentBar = true
                        recentToken++
                    }
                    return@onPreviewKeyEvent true
                }
                when (val action = okAction) {
                    is IptvKeyAction.Zap -> if (repeat % 4 == 0) {
                        if (model.pip.playing() && model.pip.swapped.value) model.pip.zap(action.step)
                        else { model.zap(action.step); showBanner(fromZap = true) }
                    }
                    IptvKeyAction.Banner -> if (repeat == 0 && model.pip.playing() && !panelOpen) model.pip.swap()
                    else if (repeat == 0 && model.playing != null) showBanner(fromZap = false)
                    IptvKeyAction.OptionsBanner -> if (repeat == 0) showBanner(fromZap = false, withDetails = details)
                    // Right: the channel before this one (A → B → A …); with an inset it swaps, as before.
                    IptvKeyAction.PreviousChannel -> if (repeat == 0 && model.pip.playing() && !panelOpen) model.pip.swap()
                    else if (repeat == 0 && model.playing != null && model.zapPrevious()) showBanner(fromZap = true)
                    IptvKeyAction.Details -> if (repeat == 0 && model.playing != null) {
                        if (bannerShown && details) bannerUntil = 0L else showBanner(fromZap = false, withDetails = true)
                    }
                    IptvKeyAction.Options -> if (repeat == 0 && model.playing != null) {
                        if (playingVod()) vodOsd.show() else { recentBar = false; quickBar = true; quickToken++ }
                    }
                    IptvKeyAction.ChannelList -> if (repeat == 0) {
                        if (model.pip.playing() && model.pip.swapped.value) model.pip.openList() else openPanel()
                    }
                    IptvKeyAction.Pause -> if (repeat == 0 && com.enigmacast.domain.player.PauseKeys.toggles(code, model.playerState.playbackState == "READY" && !model.playerState.playing)) {
                        model.togglePause(); showBanner(fromZap = false)
                    }
                    is IptvKeyAction.Digit -> if (repeat == 0 && playingLive()) model.pushDigit(action.digit) else return@onPreviewKeyEvent false
                    IptvKeyAction.None -> return@onPreviewKeyEvent false
                }
                true
            }
            .focusable(),
    ) {
        if (model.playing != null) {
            val ps = model.playerState
            val pipOn by model.pip.active.collectAsStateWithLifecycle()
            val pipSwap by model.pip.swapped.collectAsStateWithLifecycle()
            @Suppress("UNUSED_EXPRESSION") model.playerVersion
            val main = model.player()
            com.enigmacast.ui.remote.PipAudio(main, model.pip)
            com.enigmacast.ui.remote.EnigmaVideoPlayer(
                player = if (pipOn && pipSwap) model.pip.player() else main,
                frame = null,
                debugBorders = false,
                cues = model.cues,
                picture = com.enigmacast.ui.remote.VideoShape(model.pictureMode, ps.videoWidth, ps.videoHeight, ps.pixelRatio),
                modifier = Modifier.fillMaxSize(),
            )
            if (pipOn) {
                com.enigmacast.ui.remote.PipInset(
                    player = if (pipSwap) main else model.pip.player(),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(28.dp).size(width = 320.dp, height = 180.dp),
                )
            }
        }
        val pipList by model.pip.listOpen.collectAsStateWithLifecycle()
        val pipNames by model.pip.names.collectAsStateWithLifecycle()
        if (pipList) {
            com.enigmacast.ui.remote.PipChannelList(pipNames, model.pip::choose, model.pip::closeList)
        }
        if (model.showPipPicker) {
            com.enigmacast.ui.remote.PipPicker(
                loadCategories = model.pip::categories,
                loadChannels = model.pip::channels,
                onStart = { list, index -> model.pip.startResolved(list, index) },
                onDismiss = { model.showPipPicker = false },
            )
        }
        val numberLook by model.osdLook.collectAsStateWithLifecycle()
        com.enigmacast.ui.remote.NumberEntryOsd(
            model.numberEntry,
            EnigmaColors.scrim(numberLook.second),
            modifier = Modifier.align(Alignment.TopEnd).padding(32.dp),
        )
        if (model.notice.isNotBlank()) {
            Text(
                model.notice,
                color = Color.White,
                fontSize = 20.sp,
                modifier = Modifier.align(Alignment.TopCenter).padding(32.dp).background(EnigmaColors.Card, skinShape(10.dp)).padding(horizontal = 20.dp, vertical = 10.dp),
            )
        }

        com.enigmacast.ui.profile.AgePinDialog(model.agePin)
        model.resumeAsk?.let { ask ->
            com.enigmacast.ui.theme.TvChoiceDialog(
                title = stringResource(R.string.resume_title),
                message = ask.title,
                choices = listOf(
                    stringResource(R.string.resume_from, com.enigmacast.domain.resume.ResumePolicy.clock(ask.positionMs)),
                    stringResource(R.string.resume_start_over),
                ),
                onChoose = { i -> model.answerResume(fromStart = i == 1) },
                onDismiss = model::dismissResume,
                compact = true,
            )
        }
        IptvRecordAskDialog(model)
        val accounts = detection?.accounts.orEmpty()
        // The live channel and category lists keep their place while hidden: on every zap they move
        // to the playing channel / its category silently, so the panel opens there without scrolling.
        val liveShown = panelOpen && model.account != null && model.series == null && model.section == XtreamSection.LIVE &&
            (column == PanelColumn.CATEGORIES || column == PanelColumn.CHANNELS || column == PanelColumn.GUIDE)
        val playingItem = model.playing?.item
        val playingRow = remember(model.items, playingItem) {
            model.items.indexOfFirst { playingItem != null && com.enigmacast.domain.xtream.IptvZapList.same(it, playingItem) }
        }
        val shownCategory = model.category
        val categoryRow = remember(model.categories, shownCategory) {
            model.categories.indexOfFirst { com.enigmacast.domain.xtream.IptvZapList.sameCategory(it, shownCategory) }
        }
        liveChannelList.KeepAnchored(playingRow, model.items.size, hidden = !liveShown)
        liveCategoryList.KeepAnchored(categoryRow, model.categories.size, hidden = !(liveShown && column == PanelColumn.CATEGORIES))
        val hotelGuest = com.enigmacast.domain.hotel.HotelRuntime.state.collectAsStateWithLifecycle().value.enabled
        when {
            detection == null -> Centered { EnigmaLoadingIndicator() }
            accounts.isEmpty() && hotelGuest -> Centered { HotelNoChannels() }
            accounts.isEmpty() -> Centered { Text(stringResource(R.string.xtream_none), color = EnigmaColors.Muted, fontSize = 16.sp) }
            model.account == null -> TvChoiceDialog(
                title = stringResource(R.string.xtream_choose_playlist),
                message = stringResource(R.string.xtream_choose_playlist_desc),
                choices = accounts.map { it.name },
                onChoose = { model.choose(accounts[it], startLive = model.choosingStartsLive()) },
                onDismiss = onBack,
                stacked = true,
            )
            // Hotel mode: a live section without any category is said, not a blank screen.
            hotelGuest && model.section == XtreamSection.LIVE && !model.loading && model.categories.isEmpty() && model.playing == null ->
                Centered { HotelNoChannels() }
            panelOpen && (column == PanelColumn.VOD_CATEGORIES || column == PanelColumn.VOD_GRID) -> XtreamVodPage(
                model = model,
                gridActive = column == PanelColumn.VOD_GRID,
                categoryFocus = categoryFocus,
                gridFocus = gridFocus,
                // openRequest re-runs the focus effect even when the column did not change.
                onGrid = { column = PanelColumn.VOD_GRID; openRequest++ },
                onCategories = { column = PanelColumn.VOD_CATEGORIES },
                onSections = { leave() },
                onGridFocused = { column = PanelColumn.VOD_GRID },
            ) { panelOpen = false; showBanner(fromZap = false) }
            panelOpen -> SidePanel(
                model = model,
                column = column,
                channelList = liveChannelList,
                categoryList = liveCategoryList,
                onColumn = { column = it },
                onLeave = { leave() },
                categoryFocus = categoryFocus,
                itemFocus = itemFocus,
                guideFocus = guideFocus,
                keyedItems = liveKeys,
                itemTargetKey = channelTarget,
                onChannelFocused = { channelKey = it },
            ) { panelOpen = false; model.closeGuide(); showBanner(fromZap = true) }
        }

        IptvInfoDialog(
            model,
            onClose = {
                model.closeDetail()
                // Opened from a My Items or Home card: Back goes there, onto that card (not to
                // the IPTV grid the page sits on). From Search or the grid it stays on the grid.
                if (com.enigmacast.domain.xtream.LibraryReturn.infoBackLeaves(model.launchOrigin) && model.playing == null) leave()
            },
        ) { panelOpen = false; showBanner(fromZap = false) }

        model.playing?.let { playing ->
            var now by remember { mutableStateOf(System.currentTimeMillis()) }
            // Wakes right at the end too, so the bar is gone exactly when Back stops treating it as shown.
            LaunchedEffect(model.numberZapTick) { if (model.numberZapTick > 0) showBanner(fromZap = true) }
                        LaunchedEffect(bannerUntil) { while (true) { now = System.currentTimeMillis(); if (now > bannerUntil) break; delay((bannerUntil - now + 1).coerceIn(1L, 500L)) } }
            if (!panelOpen && playingVod()) {
                val ep = playing.episode
                com.enigmacast.ui.player.VodTitleOverlay(vodOsd, model.titleInfo, startKey = playing, modifier = Modifier.align(Alignment.TopStart))
                com.enigmacast.ui.player.VodPlayerOsd(
                    controller = vodOsd,
                    model = com.enigmacast.ui.player.VodOsdModel(
                        title = if (ep != null) com.enigmacast.domain.player.VodOsdKeys.title(playing.item?.name ?: playing.title, null, ep.season, ep.episode, ep.title) else playing.title,
                        titleOnTop = model.titleInfo != null,
                        player = model.playerState,
                        tracks = model.tracks,
                        pictureMode = model.pictureMode,
                        audioDelayMs = model.audioDelayMs,
                        subtitleDelayMs = model.subtitleDelayMs,
                        speed = model.playbackSpeed,
                        sleepEndsAtMs = model.sleepEndsAtMs,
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
                        onNext = model.nextEpisode()?.let { { model.playUpcoming(); vodOsd.show() } },
                        onSleep = model::setSleepTimer,
                    ),
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            if (okOsd && !panelOpen && playing.item?.section == XtreamSection.LIVE && (recentBar || quickBar)) {
                IptvMiniOsd(model, playing, Modifier.align(Alignment.TopCenter), plotExpanded = plotExpanded)
            }
            if (!panelOpen && !playingVod() && (quickBar || now < bannerUntil)) {
                IptvOsd(
                    model, playing, quickBar, quickToken, details,
                    Modifier.align(Alignment.BottomCenter),
                    showChannelBanner = !quickBar,
                    showIcons = quickBar,
                    fromZap = bannerFromZap,
                    onGuide = openPlayingGuide,
                    onSearch = onSearch,
                    onEquivalent = { quickBar = false; bannerUntil = 0L; model.openEquivalent() },
                    onRecentBar = { model.closeEquivalent(); recentBar = true; recentToken++; quickBar = false; bannerUntil = 0L },
                )
            }
            // Next episode: the countdown is the episode's own time left (pausing pauses it);
            // the end of the episode starts the next one (XtreamViewModel.advanceAtEnd).
            val upcoming = model.nextOffer()
            if (upcoming != null && !panelOpen) {
                NextUpCard(
                    title = upcoming.title.ifBlank { stringResource(R.string.iptv_next) },
                    subtitle = listOfNotNull(
                        playing.item?.name,
                        if (upcoming.season > 0) "S${upcoming.season}E${upcoming.episode}" else "E${upcoming.episode}",
                    ).joinToString(" · "),
                    image = upcoming.cover.ifBlank { null },
                    seconds = model.nextSeconds() ?: 0,
                    onPlay = { model.playUpcoming(); openRequest++ },
                    onCancel = { model.dismissUpcoming(); openRequest++ },
                    playFocus = nextFocus,
                    takeFocus = !vodOsd.visible,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .onFocusChanged { nextCardFocused = it.hasFocus }
                        .padding(end = 32.dp, bottom = if (vodOsd.visible) 230.dp else 40.dp),
                )
            }
            if (model.buffering) EnigmaLoadingIndicator(Modifier.align(Alignment.Center))
            com.enigmacast.ui.remote.EquivalentChannelsPanel(
                state = model.equivalentsState,
                loadLogo = { channel ->
                    if (channel.source == com.enigmacast.domain.channel.ChannelSource.IPTV) {
                        channel.item?.icon?.takeIf { it.isNotBlank() }?.let { model.logo(it) }
                    } else {
                        null
                    }
                },
                onChoose = model::chooseEquivalent,
                onDismiss = model::closeEquivalent,
            )
            if (recentBar) {
                com.enigmacast.ui.remote.RecentChannelsBar(
                    channels = model.recentChannels,
                    currentReference = model.playing?.item?.id.orEmpty(),
                    focusToken = recentToken,
                    onChoose = { channel -> model.playRecent(channel); recentBar = false; okOsd = false },
                    onClear = model::clearRecent,
                    onBackToOptions = { recentBar = false; quickBar = true; quickToken++ },
                    onClose = { recentBar = false },
                    onInfo = { plotExpanded = !plotExpanded },
                    loadLogo = { channel -> channel.logo.takeIf { it.isNotBlank() }?.let { model.logo(it) } },
                )
            }
            model.playerError?.let {
                Text(
                    if (it == com.enigmacast.domain.xtream.ProviderLimit.ERROR) stringResource(R.string.iptv_provider_limit)
                    else stringResource(R.string.xtream_play_error, it),
                    color = EnigmaColors.Danger,
                    fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 32.dp).background(EnigmaColors.Card, skinShape(8.dp)).padding(12.dp),
                )
            }
        }
        model.cinema?.let { face ->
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
        if (model.cinemaIntermission && model.playing != null && !model.playerState.playing && model.playerState.playbackState == "READY" &&
            model.playing?.item?.section != com.enigmacast.domain.xtream.XtreamSection.LIVE
        ) {
            com.enigmacast.ui.cinema.CinemaIntermission(model.cinemaTheme, model.playing?.item?.name)
        }
    }
}

@Composable
private fun HotelNoChannels() {
    Column(
        modifier = Modifier.widthIn(max = 520.dp).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.hotel_no_channels), color = Color.White, fontSize = 20.sp)
        Text(
            stringResource(R.string.hotel_no_channels_hint),
            color = EnigmaColors.Muted,
            fontSize = 15.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().skinCanvas(), contentAlignment = Alignment.Center) { content() }
}

/** Left/Right of one column, handled before the focus search (like the Enigma2 list). */
private fun Modifier.columnKeys(onLeft: (() -> Unit)?, onRight: (() -> Unit)?): Modifier = onPreviewKeyEvent { e ->
    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent e.key == Key.DirectionLeft && onLeft != null || e.key == Key.DirectionRight && onRight != null
    when (e.key) {
        Key.DirectionLeft -> { onLeft?.invoke(); true }
        Key.DirectionRight -> { onRight?.invoke(); true }
        else -> false
    }
}

@Composable
private fun SidePanel(
    model: XtreamViewModel,
    column: PanelColumn,
    channelList: com.enigmacast.ui.components.PresetList,
    categoryList: com.enigmacast.ui.components.PresetList,
    onColumn: (PanelColumn) -> Unit,
    onLeave: () -> Unit,
    categoryFocus: FocusRequester,
    itemFocus: FocusRequester,
    guideFocus: FocusRequester,
    keyedItems: List<com.enigmacast.domain.xtream.Keyed<XtreamItem>>,
    itemTargetKey: String?,
    onChannelFocused: (String) -> Unit,
    onPlayed: () -> Unit,
) {
    val hasList = if (model.series != null) model.episodes.isNotEmpty() else model.items.isNotEmpty()
    Row(
        Modifier
            .fillMaxHeight()
            .background(EnigmaColors.Canvas.copy(alpha = 0.92f))
            .padding(horizontal = EnigmaColors.SafeHorizontal / 2, vertical = EnigmaColors.SafeVertical),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Categories stay beside the channel list, the same way Enigma2 keeps the channels next to the bouquets.
        val liveList = model.section == XtreamSection.LIVE &&
            (column == PanelColumn.CATEGORIES || column == PanelColumn.CHANNELS || column == PanelColumn.GUIDE)
        // Category under D-pad focus; Right opens its channels (OK already selects via onClick).
        var focusedCategory by remember(model.category) { mutableStateOf(model.category) }
        if (liveList && column == PanelColumn.CATEGORIES) Column(
            Modifier.width(com.enigmacast.ui.components.LivePanelWidths.IPTV_CATEGORIES).columnKeys(
                onLeft = if (model.playing?.item?.section == XtreamSection.LIVE) null else onLeave,
                // Right opens the focused category's channels (not the previously selected one).
                onRight = {
                    val next = focusedCategory
                    if (next != null) model.selectCategory(next)
                    else if (hasList) onColumn(PanelColumn.CHANNELS)
                },
            ),
        ) {
            Header(stringResource(R.string.xtream_categories), model.loading && model.categories.isEmpty())
            val state = categoryList.state
            categoryList.TrackRows()
            val scope = rememberCoroutineScope()
            val firstFocus = remember { FocusRequester() }
            val lastFocus = remember { FocusRequester() }
            val providers = remember(model.categories) {
                model.categories.groupBy { it.providerId }.map { (id, cats) -> id to (cats.firstOrNull()?.providerName.orEmpty()) }
            }
            val multipleProviders = providers.size > 1
            var collapsed by remember { mutableStateOf(emptySet<String>()) }
            val entries = remember(model.categories, multipleProviders, collapsed) {
                if (!multipleProviders) {
                    model.categories.map { CategoryEntry.Row(it) }
                } else {
                    providers.flatMap { (providerId, providerName) ->
                        val cats = model.categories.filter { it.providerId == providerId }
                        listOf(CategoryEntry.Provider(providerId, providerName, providerId !in collapsed)) +
                            if (providerId in collapsed) emptyList() else cats.map { CategoryEntry.Row(it) }
                    }
                }
            }
            val lastIndex = entries.lastIndex
            val selectedIndex = entries.indexOfFirst {
                it is CategoryEntry.Row && it.category.id == model.category?.id && it.category.providerId == model.category?.providerId
            }.coerceAtLeast(0)
            // Kept at the current category while hidden; only moves when it is off screen.
            LaunchedEffect(entries, selectedIndex) { categoryList.ensureVisible(selectedIndex, entries.size) }
            // Focusing a visible row must not scroll (the TV default pulls it to ~30 % from the top).
            com.enigmacast.ui.theme.MinimalScrolling {
            LazyColumn(state = state, modifier = Modifier.fillMaxHeight()) {
                itemsIndexed(
                    entries,
                    key = { _, entry ->
                        when (entry) {
                            is CategoryEntry.Provider -> "provider:${entry.providerId}"
                            is CategoryEntry.Row -> "cat:${entry.category.providerId}:${entry.category.id}"
                        }
                    },
                ) { index, entry ->
                    CompactListRow(
                        onClick = {
                            when (entry) {
                                is CategoryEntry.Provider -> collapsed = if (entry.providerId in collapsed) collapsed - entry.providerId else collapsed + entry.providerId
                                is CategoryEntry.Row -> model.selectCategory(entry.category)
                            }
                        },
                        selected = entry is CategoryEntry.Row && entry.category.id == model.category?.id && entry.category.providerId == model.category?.providerId,
                        modifier = Modifier
                            .focusRequesterIf(index == selectedIndex, categoryFocus)
                            .focusRequesterIf(index == 0, firstFocus)
                            .focusRequesterIf(index == lastIndex && lastIndex > 0, lastFocus)
                            .onFocusChanged {
                                if (it.isFocused && entry is CategoryEntry.Row) focusedCategory = entry.category
                            }
                            .wrapListEnds(
                                index = index,
                                lastIndex = lastIndex,
                                onWrapToFirst = { scope.launch { firstFocus.focusListRow(state, 0) } },
                                onWrapToLast = { scope.launch { lastFocus.focusListRow(state, lastIndex) } },
                            ),
                    ) {
                        if (entry is CategoryEntry.Provider) {
                            Text(
                                if (entry.expanded) "▾" else "▸",
                                color = EnigmaColors.Accent,
                                fontSize = 13.sp,
                                modifier = Modifier.width(18.dp),
                            )
                            Text(entry.providerName.ifBlank { entry.providerId }, fontSize = 14.sp, fontWeight = com.enigmacast.ui.theme.EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        } else {
                            val c = (entry as CategoryEntry.Row).category
                            Text(c.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = if (multipleProviders) 18.dp else 0.dp).weight(1f))
                            if (model.pendingCategory?.id == c.id && model.pendingCategory?.providerId == c.providerId) EnigmaLoadingIndicator(Modifier.padding(start = 6.dp))
                            else model.countOf(c).takeIf { it > 0 }?.let { Text(it.toString(), color = EnigmaColors.Subtle, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp)) }
                        }
                    }
                }
            }
            }
        }
        // Films / Series show only the sections here; their categories and grid are XtreamVodPage.
        if (liveList) {
        // Column 3: channels, films, series or the episodes of the opened series.
        var focused by remember { mutableStateOf<com.enigmacast.domain.xtream.Keyed<XtreamItem>?>(null) }
        val guideOpen = column == PanelColumn.GUIDE
        Column(
            Modifier
                .width(
                    if (model.series != null) 420.dp
                    else if (guideOpen) com.enigmacast.ui.components.LivePanelWidths.CHANNELS_WITH_GUIDE
                    else com.enigmacast.ui.components.LivePanelWidths.CHANNELS,
                )
                .then(if (model.series == null) Modifier.padding(horizontal = 12.dp, vertical = 20.dp) else Modifier)
                .columnKeys(
                onLeft = {
                    when {
                        model.series != null -> model.closeSeries()
                        column == PanelColumn.CHANNELS || column == PanelColumn.GUIDE -> {
                            model.closeGuide()
                            onColumn(PanelColumn.CATEGORIES)
                        }
                        else -> runCatching { categoryFocus.requestFocus() }
                    }
                },
                onRight = {
                    val row = focused
                    val item = row?.value
                    if (model.series == null && item != null && item.section == XtreamSection.LIVE) {
                        // Left from the programme panel comes back to this row (by key).
                        onChannelFocused(row.key)
                        model.openGuide(item)
                        onColumn(PanelColumn.GUIDE)
                    }
                },
            ),
        ) {
            val series = model.series
            if (series != null) Header(series.name, model.loading)
            else LiveListHeader(model.category?.name.orEmpty(), model.loading, guideOpen || column == PanelColumn.CATEGORIES)
            if (model.error) Text(stringResource(R.string.xtream_load_error), color = EnigmaColors.Danger, fontSize = 13.sp, modifier = Modifier.padding(8.dp))
            // Episodes: a list of their own; channels: the list kept at the playing channel while hidden.
            val episodesState = rememberLazyListState()
            val state = if (series != null) episodesState else channelList.state
            if (series != null) {
                val keyedEpisodes = remember(model.episodes) { com.enigmacast.domain.xtream.LazyKeys.keyed(model.episodes, "ep") { it.id } }
                LazyColumn(state = state, modifier = Modifier.fillMaxHeight()) {
                    itemsIndexed(keyedEpisodes, key = { _, k -> k.key }) { index, k ->
                        val e = k.value
                        CompactListRow(
                            onClick = { model.holdEpisodes(model.episodes); model.requestEpisode(e, onStarted = onPlayed) },
                            selected = model.playing?.episode?.id == e.id,
                            modifier = Modifier
                                .then(if (index == 0) Modifier.focusRequester(itemFocus) else Modifier)
                                .focusProperties {
                                    if (index == 0) up = FocusRequester.Cancel
                                    if (index == model.episodes.lastIndex) down = FocusRequester.Cancel
                                },
                        ) {
                            Text(if (e.season > 0) "S${e.season}E${e.episode}" else "${e.episode}", fontSize = 13.sp, color = EnigmaColors.Accent, modifier = Modifier.width(64.dp))
                            Text(e.title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else {
                val playingIndex = model.items.indexOfFirst { item ->
                    model.playing?.item?.let { com.enigmacast.domain.xtream.IptvZapList.same(item, it) } == true
                }.coerceAtLeast(0)
                channelList.TrackRows()
                LaunchedEffect(model.items) { channelList.ensureVisible(playingIndex, model.items.size) }
                // Now/next for the rows on screen only; a scroll cancels the batch that was waiting.
                LaunchedEffect(state, model.items) {
                    snapshotFlow { state.layoutInfo.visibleItemsInfo.map { it.index } }
                        .distinctUntilChanged()
                        .collect { rows -> model.requestEpg(rows.mapNotNull { model.items.getOrNull(it) }) }
                }
                var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
                LaunchedEffect(Unit) { while (true) { delay(30_000); nowSec = System.currentTimeMillis() / 1000 } }
                val scope = rememberCoroutineScope()
                val firstFocus = remember { FocusRequester() }
                val lastFocus = remember { FocusRequester() }
                val lastIndex = model.items.lastIndex
                var menuFor by remember { mutableStateOf<XtreamItem?>(null) }
                var qualityFor by remember { mutableStateOf<XtreamItem?>(null) }
                var held by remember { mutableStateOf(false) }
                // Verbergen: the focus moves to the next channel (the previous one at the end) once the list reloaded.
                val hideFocus = remember { FocusRequester() }
                var hidden by remember { mutableStateOf<Pair<String, String?>?>(null) }
                LaunchedEffect(hidden, keyedItems) {
                    val (gone, target) = hidden ?: return@LaunchedEffect
                    if (keyedItems.any { it.key == gone }) return@LaunchedEffect
                    val i = keyedItems.indexOfFirst { it.key == target }
                    if (i >= 0) {
                        if (state.layoutInfo.visibleItemsInfo.none { it.index == i }) state.scrollToItem(i)
                        hideFocus.requestWhenAttached()
                    } else if (keyedItems.isNotEmpty()) itemFocus.requestWhenAttached()
                    else categoryFocus.requestWhenAttached()
                    hidden = null
                }
                // itemFocus sits on the row the screen chose (remembered / playing / on screen),
                // the playing row until it chose one.
                val focusKey = remember(itemTargetKey, keyedItems, playingIndex) {
                    itemTargetKey?.takeIf { key -> keyedItems.any { it.key == key } }
                        ?: keyedItems.getOrNull(playingIndex)?.key
                }
                // Focusing a visible row must not scroll (the TV default pulls it to ~30 % from the top).
                com.enigmacast.ui.theme.MinimalScrolling {
                LazyColumn(state = state, modifier = Modifier.fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    itemsIndexed(keyedItems, key = { _, k -> k.key }) { index, k ->
                        val item = k.value
                        // Only this row observes its listings: an answer recomposes this row alone.
                        val now = model.epgOf(item.id)?.let { nowNext(it, nowSec) }?.first
                        val live = item.section == XtreamSection.LIVE
                        CompactListRow(
                            onClick = {
                                when {
                                    model.moving -> model.commitMove()
                                    else -> { model.play(item); if (item.section != XtreamSection.SERIES) onPlayed() }
                                }
                            },
                            selected = model.playing?.item?.id == item.id || model.guideItem?.id == item.id,
                            modifier = Modifier
                                .onPreviewKeyEvent { e ->
                                    if (!live) return@onPreviewKeyEvent false
                                    val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                                    when {
                                        // Move mode: Up/Down move this channel, OK keeps the place, Back undoes it.
                                        model.moving && (e.key == Key.DirectionUp || e.key == Key.DirectionDown) -> {
                                            if (e.type == KeyEventType.KeyDown) {
                                                model.moveChannel(item, if (e.key == Key.DirectionUp) -1 else 1)
                                                val at = model.items.indexOfFirst { com.enigmacast.domain.xtream.IptvZapList.same(it, item) }
                                                if (at >= 0) scope.launch { channelList.ensureVisible(at, model.items.size) }
                                            }
                                            true
                                        }
                                        model.moving && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight) -> true
                                        model.moving && e.key == Key.Back -> { if (e.type == KeyEventType.KeyUp) model.cancelMove(); true }
                                        model.moving -> false
                                        e.key == Key.Menu -> { if (e.type == KeyEventType.KeyUp) menuFor = item; true }
                                        ok && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> { held = false; false }
                                        // Held OK: the small channel menu as soon as the key repeats (still held);
                                        // the rest of the press is eaten, so it does not play.
                                        ok && e.type == KeyEventType.KeyDown -> { if (!held) { held = true; menuFor = item }; true }
                                        ok && e.type == KeyEventType.KeyUp && held -> { held = false; true }
                                        else -> false
                                    }
                                }
                                .focusRequesterIf(k.key == focusKey, itemFocus)
                                .focusRequesterIf(k.key == hidden?.second, hideFocus)
                                .focusRequesterIf(index == 0, firstFocus)
                                .focusRequesterIf(index == lastIndex && lastIndex > 0, lastFocus)
                                .onFocusChanged { if (it.isFocused) { focused = k; onChannelFocused(k.key) } }
                                .wrapListEnds(
                                    index = index,
                                    lastIndex = lastIndex,
                                    onWrapToFirst = { scope.launch { firstFocus.focusListRow(state, 0) } },
                                    onWrapToLast = { scope.launch { lastFocus.focusListRow(state, lastIndex) } },
                                ),
                        ) { rowFocused ->
                            if (model.moving && rowFocused) Text("⇅", color = EnigmaColors.OnFocus, fontSize = 14.sp, modifier = Modifier.padding(end = 6.dp))
                            IptvChannelRow(model, item, now, nowSec, rowFocused)
                        }
                    }
                }
                }
                menuFor?.let { item -> ChannelMenu(model, item, onQuality = { qualityFor = item }, onDismiss = { menuFor = null }, onHide = {
                    val keys = keyedItems.map { it.key }
                    val gone = keyedItems.firstOrNull { it.value === item }?.key
                    if (gone != null) hidden = gone to com.enigmacast.domain.ui.FocusAfterRemove.next(listOf(keys), gone)
                }) }
                qualityFor?.let { item -> QualityMenu(model, item, onPlayed = onPlayed, onDismiss = { qualityFor = null }) }
            }
        }
        }
        if (column == PanelColumn.GUIDE) {
            Box(Modifier.fillMaxHeight().width(1.dp).background(EnigmaColors.Raised))
            IptvEpgPanel(
                model,
                guideFocus,
                onLeft = { model.closeGuide(); onColumn(PanelColumn.CHANNELS) },
            ) { event ->
                val item = model.guideItem
                if (item != null && com.enigmacast.domain.xtream.Catchup.canPlay(item, event, System.currentTimeMillis() / 1000)) model.playCatchup(item, event)
                else item?.let { model.play(it) }
                onPlayed()
            }
        }
    }
}

@Composable
private fun Header(text: String, loading: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)) {
        Text(text, color = EnigmaColors.Text, fontSize = 15.sp, fontWeight = EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (loading) EnigmaLoadingIndicator(Modifier.padding(start = 8.dp))
    }
}

/** Same header as the Enigma2 channel list: title, category, and the Left/Right hint. */
@Composable
private fun LiveListHeader(category: String, loading: Boolean, guideOpen: Boolean) {
    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(bottom = 8.dp)) {
        Text(stringResource(R.string.osd_channels), color = Color.White, fontSize = 17.sp, fontWeight = EnigmaType.Strong)
        Text(
            category,
            color = EnigmaColors.Muted,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 10.dp, bottom = 2.dp),
        )
        if (loading) EnigmaLoadingIndicator(Modifier.padding(end = 8.dp, bottom = 2.dp))
        if (!guideOpen) {
            Text(stringResource(R.string.osd_bouquets_hint), color = EnigmaColors.Subtle, fontSize = 11.sp, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

/** One dense channel row: number, logo, name, start time, title and the progress bar. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.IptvChannelRow(
    model: XtreamViewModel,
    item: XtreamItem,
    now: XtreamEpg?,
    nowSec: Long,
    focused: Boolean,
) {
    val secondary = if (focused) EnigmaColors.OnFocus.copy(alpha = 0.8f) else EnigmaColors.Muted
    Text(
        model.numberOf(item).takeIf { it > 0 }?.toString().orEmpty(),
        fontSize = 12.sp,
        maxLines = 1,
        modifier = Modifier.width(34.dp),
    )
    ChannelLogo(model, item.icon, item.name)
    Spacer(Modifier.width(8.dp))
        Row(Modifier.weight(0.38f), verticalAlignment = Alignment.CenterVertically) {
            Text(
                item.name,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (item.hasArchive) {
                Text(
                    stringResource(R.string.catchup_badge),
                    color = EnigmaColors.OnAccent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .background(EnigmaColors.Accent, skinShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    Spacer(Modifier.width(8.dp))
    Column(modifier = Modifier.weight(0.62f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val start = now?.startSec
            Text(
                remember(start) { start?.let { time(it) }.orEmpty() },
                color = secondary,
                fontSize = 11.sp,
                maxLines = 1,
                modifier = Modifier.width(36.dp),
            )
            Text(
                now?.title.orEmpty(),
                color = if (focused) EnigmaColors.OnFocus else EnigmaColors.Muted,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (now != null) {
            val total = (now.endSec - now.startSec).coerceAtLeast(1)
            EnigmaProgramProgress(
                fraction = ((nowSec - now.startSec).toFloat() / total).coerceIn(0f, 1f),
                modifier = Modifier.padding(start = 36.dp, top = 2.dp),
                emphasized = !focused,
            )
        }
    }
}

@Composable
private fun ChannelLogo(model: XtreamViewModel, url: String, name: String) {
    // Rows that only pass by while Up/Down is held never start a download (leaving cancels the wait).
    val bitmap by produceState<ImageBitmap?>(model.cachedLogo(url), url) {
        if (value == null && url.isNotBlank()) {
            delay(LOGO_SETTLE_MS)
            value = model.logo(url)
        }
    }
    Box(Modifier.width(36.dp).height(22.dp), contentAlignment = Alignment.Center) {
        val image = bitmap
        if (image != null) {
            Image(image, contentDescription = name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        } else {
            Text(name.take(10), color = EnigmaColors.Muted, fontSize = 8.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The channel's programmes, laid out like the Enigma2 panel. Left closes it.
 * OK plays the channel; IPTV has no receiver recording from this list.
 */
@Composable
private fun IptvEpgPanel(
    model: XtreamViewModel,
    guideFocus: FocusRequester,
    onLeft: () -> Unit,
    onPlay: (XtreamEpg) -> Unit,
) {
    val events = model.guideEvents
    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            nowSec = System.currentTimeMillis() / 1000
        }
    }
    val nowIndex = events.indexOfFirst { it.startSec <= nowSec && nowSec < it.endSec }
        .let { if (it >= 0) it else events.indexOfFirst { event -> event.startSec >= nowSec }.coerceAtLeast(0) }
    var focusedIndex by remember(model.guideItem?.id) { mutableIntStateOf(nowIndex) }
    val listState = rememberLazyListState()
    LaunchedEffect(model.guideItem?.id, events.size) {
        if (events.isEmpty()) return@LaunchedEffect
        focusedIndex = nowIndex
        listState.scrollToItem(nowIndex)
        guideFocus.requestWhenReady()
    }
    Column(
        Modifier
            .fillMaxHeight()
            .width(480.dp)
            .padding(horizontal = 12.dp, vertical = 20.dp)
            .columnKeys(onLeft = onLeft, onRight = {}),
    ) {
        Text(
            model.guideItem?.name.orEmpty(),
            color = Color.White,
            fontSize = 17.sp,
            fontWeight = EnigmaType.Strong,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
            Text(stringResource(R.string.epg_panel_hint), color = EnigmaColors.Subtle, fontSize = 11.sp, modifier = Modifier.weight(1f))
            if (model.guideLoading) EnigmaLoadingIndicator(Modifier.padding(start = 8.dp))
        }
        if (events.isEmpty()) {
            CompactListRow(onClick = {}, modifier = Modifier.focusRequester(guideFocus)) {
                Text(
                    stringResource(if (model.guideLoading) R.string.epg_loading else R.string.osd_no_programme_data),
                    fontSize = 13.sp,
                )
            }
            return@Column
        }
        val yesterday = model.guideItem?.let { item ->
            val slot = com.enigmacast.domain.xtream.YesterdaySlot.programme(events, nowSec, java.time.ZoneId.systemDefault())
            slot?.takeIf { com.enigmacast.domain.xtream.Catchup.canPlay(item, it, nowSec) }
        }
        val yesterdayFocus = remember { FocusRequester() }
        if (yesterday != null) {
            CompactListRow(
                onClick = { onPlay(yesterday) },
                modifier = Modifier
                    .padding(bottom = 6.dp)
                    .focusRequester(yesterdayFocus)
                    .focusProperties { up = FocusRequester.Cancel },
            ) {
                Column {
                    Text(stringResource(R.string.catchup_yesterday), color = EnigmaColors.Accent, fontSize = 11.sp, maxLines = 1)
                    Text(yesterday.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            itemsIndexed(events, key = { i, e -> "${e.startSec}/$i" }) { index, event ->
                val airing = event.startSec <= nowSec && nowSec < event.endSec
                val catchup = model.guideItem?.let { com.enigmacast.domain.xtream.Catchup.canPlay(it, event, nowSec) } == true
                CompactListRow(
                    onClick = { onPlay(event) },
                    selected = airing,
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    modifier = Modifier
                        .then(if (index == nowIndex) Modifier.focusRequester(guideFocus) else Modifier)
                        .onFocusChanged { if (it.isFocused) focusedIndex = index }
                        .focusProperties {
                            if (index == 0) up = if (yesterday != null) yesterdayFocus else FocusRequester.Cancel
                            if (index == events.lastIndex) down = FocusRequester.Cancel
                        },
                ) { rowFocused ->
                    val secondary = if (rowFocused) EnigmaColors.OnFocus.copy(alpha = 0.8f) else EnigmaColors.Muted
                    Text(
                        guideWhen(event.startSec, nowSec),
                        color = if (catchup && !rowFocused) EnigmaColors.Accent else secondary,
                        fontSize = 12.sp,
                        modifier = Modifier.width(78.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                event.title,
                                fontSize = 13.sp,
                                fontWeight = if (airing) EnigmaType.Strong else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                stringResource(R.string.quick_minutes, ((event.endSec - event.startSec) / 60).toInt()),
                                color = secondary,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                        if (airing) {
                            val total = (event.endSec - event.startSec).coerceAtLeast(1)
                            GuideBar(((nowSec - event.startSec).toFloat() / total).coerceIn(0f, 1f), Modifier.fillMaxWidth().padding(top = 3.dp))
                        }
                    }
                }
            }
        }
        val selected = events.getOrNull(focusedIndex) ?: events.first()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .padding(top = 10.dp)
                .background(EnigmaColors.Card, skinShape(8.dp)).glassSheen(skinShape(8.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(selected.title, color = Color.White, fontSize = 15.sp, fontWeight = EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(programmeWhen(selected, nowSec), color = EnigmaColors.Accent, fontSize = 12.sp)
            Text(
                selected.description,
                color = EnigmaColors.Muted,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GuideBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(3.dp).background(EnigmaColors.Raised, skinShape(2.dp))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(3.dp).background(EnigmaColors.Accent, skinShape(2.dp)))
    }
}

@Composable
private fun programmeWhen(event: XtreamEpg, nowSec: Long): String {
    val range = stringResource(
        R.string.epg_time_range,
        time(event.startSec),
        time(event.endSec),
        ((event.endSec - event.startSec) / 60).toInt(),
    )
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochSecond(event.startSec).atZone(zone).toLocalDate()
    val today = Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()
    val label = when (day) {
        today -> stringResource(R.string.epg_today)
        today.plusDays(1) -> stringResource(R.string.epg_tomorrow)
        else -> day.format(DateTimeFormatter.ofPattern("EEE d MMM", LocalConfiguration.current.locales[0] ?: Locale.getDefault()))
    }
    return label + "  " + range
}

/** The programme on now and the next one. */
internal fun nowNext(list: List<XtreamEpg>, nowSec: Long = System.currentTimeMillis() / 1000): Pair<XtreamEpg?, XtreamEpg?> {
    val now = list.firstOrNull { it.startSec <= nowSec && nowSec < it.endSec }
    val next = list.firstOrNull { it.startSec >= (now?.endSec ?: nowSec) }
    return now to next
}

/**
 * The same OSD as for Enigma2 channels, in the selected GUI skin, with the options row under
 * it. Satellite slots (position, signal/SNR, tuner, CA/FTA, transponder) are switched off and the
 * options row only has the player's own options.
 */
/** The compact top OSD of live IPTV (see [com.enigmacast.ui.remote.MiniOsd]). */
@Composable
private fun IptvMiniOsd(model: XtreamViewModel, playing: XtreamPlaying, modifier: Modifier, plotExpanded: Boolean = false) {
    val look by model.osdLook.collectAsStateWithLifecycle()
    val item = playing.item
    val entry = com.enigmacast.domain.model.BouquetEntry(
        name = playing.title,
        reference = "iptv:${item?.id.orEmpty()}:${playing.episode?.id.orEmpty()}",
        number = item?.takeIf { it.section == XtreamSection.LIVE }?.let { model.numberOf(it) } ?: 0,
        picon = item?.icon.orEmpty(),
    )
    val guide = item?.takeIf { it.section == XtreamSection.LIVE }?.let { model.epgOf(it.id) }?.let { IptvOsdModel.guide(entry, it) }
    val recordingItems by model.recordingItems.collectAsStateWithLifecycle()
    val recording = item != null && recordingItems.any { it.isIptv() && it.status == com.enigmacast.domain.recording.RecordingStatus.RECORDING && it.iptvStreamId == item.id }
    com.enigmacast.ui.osd.OsdTextScale(com.enigmacast.ui.osd.rememberOsdTextStep()) {
    com.enigmacast.ui.remote.MiniOsd(
        channel = entry,
        number = entry.number,
        guide = guide,
        loading = model.buffering,
        recording = recording,
        picon = { e -> e.picon.takeIf { it.isNotBlank() }?.let { model.logo(it) } },
        cachedPicon = { null },
        scrim = EnigmaColors.scrim(look.second),
        modifier = modifier,
        plotExpanded = plotExpanded,
    )
    }
}

@Composable
private fun IptvOsd(
    model: XtreamViewModel,
    playing: XtreamPlaying,
    quickBar: Boolean,
    quickToken: Int,
    details: Boolean,
    modifier: Modifier,
    showChannelBanner: Boolean = true,
    showIcons: Boolean = true,
    /** The banner a zap brought up: the "OK: options" hint instead of the options hint. */
    fromZap: Boolean = false,
    onGuide: () -> Unit,
    onSearch: () -> Unit,
    onEquivalent: () -> Unit,
    onRecentBar: () -> Unit,
) {
    val look by model.osdLook.collectAsStateWithLifecycle()
    val scrim = EnigmaColors.scrim(look.second)
    val item = playing.item
    val logo = item?.icon.orEmpty()
    val entry = com.enigmacast.domain.model.BouquetEntry(
        name = playing.title,
        reference = "iptv:${item?.id.orEmpty()}:${playing.episode?.id.orEmpty()}",
        number = item?.takeIf { it.section == XtreamSection.LIVE }?.let { model.numberOf(it) } ?: 0,
        picon = logo,
    )
    val guide = item?.takeIf { it.section == XtreamSection.LIVE }?.let { model.epgOf(it.id) }?.let { IptvOsdModel.guide(entry, it) }
    val recordingItems by model.recordingItems.collectAsStateWithLifecycle()
    val recording = item != null && recordingItems.any { it.isIptv() && it.status == com.enigmacast.domain.recording.RecordingStatus.RECORDING && it.iptvStreamId == item.id }
    com.enigmacast.ui.osd.OsdTextScale(com.enigmacast.ui.osd.rememberOsdTextStep()) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (model.liveConnectionNearLimit() && item?.section == XtreamSection.LIVE) {
            androidx.tv.material3.Text(
                stringResource(R.string.iptv_connection_osd_warning),
                color = com.enigmacast.ui.theme.EnigmaColors.Accent,
                fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        if (showChannelBanner) {
            com.enigmacast.ui.remote.ChannelBanner(
                channel = entry,
                number = entry.number,
                guide = guide,
                player = model.playerState,
                tuner = com.enigmacast.live.TunerState(),
                details = details,
                optionsHint = !fromZap && !quickBar,
                zapHint = fromZap && !quickBar,
                recording = recording,
                osdInfo = IptvOsdModel.INFO,
                osdFields = IptvOsdModel.FIELDS,
                osdSkin = look.first,
                picon = { model.logo(it.picon) },
                cachedPicon = { model.cachedLogo(it.picon) },
                scrim = scrim,
                docked = showIcons,
            )
        }
        if (showIcons) {
            val ui = com.enigmacast.ui.remote.RemoteDisplayUiState(
                playerState = model.playerState,
                tracks = model.tracks,
                pictureMode = model.pictureMode,
                audioDelayMs = model.audioDelayMs,
                audioDelayPassthrough = model.audioDelayPassthrough,
                subtitleDelayMs = model.subtitleDelayMs,
                sleepEndsAtMs = model.sleepEndsAtMs,
                recent = model.recentChannels,
                quickBarToken = quickToken,
                boostLevel = model.boostLevel,
                stats = com.enigmacast.playback.StreamStats(sessionBytes = model.sessionBytes),
            )
            com.enigmacast.ui.remote.QuickOptionsBar(
                ui = ui,
                actions = com.enigmacast.ui.remote.QuickBarActions(
                    onSubtitles = model::chooseSubtitles,
                    onAudio = model::chooseAudio,
                    onPassthrough = {},
                    onPictureMode = model::choosePictureMode,
                    onAudioDelay = model::setAudioDelay,
                    onSubtitleDelay = model::setSubtitleDelay,
                    onGuide = onGuide,
                    onRecent = model::playRecent,
                    onSleep = model::setSleepTimer,
                    onRestart = model::restart,
                    onPause = { if (playing.item?.section == XtreamSection.LIVE) model.togglePause() },
                    onQuality = {},
                    onRecord = model::recordNow,
                    onSearch = {
                        model.stop()
                        onSearch()
                    },
                    onEquivalent = onEquivalent,
                    onRecentBar = onRecentBar,
                    onPip = model::openPipPicker,
                    onBoost = model::cycleBoost,
                ),
                iptv = true,
                interactive = quickBar,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
    }
    }
}


/** Long OK on a live channel: hide, move, and (merged channels) choose the quality. */
@Composable
private fun ChannelMenu(model: XtreamViewModel, item: XtreamItem, onQuality: () -> Unit, onDismiss: () -> Unit, onHide: () -> Unit = {}) {
    val variants = model.variantsOf(item)
    val actions = buildList {
        add(stringResource(R.string.iptv_channel_hide) to { onHide(); model.hideChannel(item) })
        add(stringResource(R.string.iptv_channel_move) to { model.moving = true })
        if (variants.size > 1) add(stringResource(R.string.iptv_channel_quality) to onQuality)
    }
    com.enigmacast.ui.theme.OptionListDialog(
        title = item.name,
        options = actions.map { it.first },
        selectedIndex = 0,
        onSelect = { index -> onDismiss(); actions.getOrNull(index)?.second?.invoke() },
        onDismiss = onDismiss,
    )
}

/** The quality variants of a merged channel; the choice plays now and is kept (synced). */
@Composable
private fun QualityMenu(model: XtreamViewModel, item: XtreamItem, onPlayed: () -> Unit, onDismiss: () -> Unit) {
    val variants = model.variantsOf(item)
    if (variants.size < 2) { onDismiss(); return }
    val playing = model.playing?.item
    com.enigmacast.ui.theme.OptionListDialog(
        title = stringResource(R.string.iptv_channel_quality),
        options = variants.map { v -> if (v.hasArchive) v.name + "  ·  " + stringResource(R.string.iptv_variant_archive) else v.name },
        selectedIndex = variants.indexOfFirst { playing != null && com.enigmacast.domain.xtream.IptvZapList.same(it, playing) }.coerceAtLeast(0),
        onSelect = { index -> onDismiss(); variants.getOrNull(index)?.let { model.chooseVariant(it); onPlayed() } },
        onDismiss = onDismiss,
    )
}
