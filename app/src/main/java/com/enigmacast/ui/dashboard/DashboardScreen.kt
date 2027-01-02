package com.enigmacast.ui.dashboard

import com.enigmacast.ui.theme.skinCanvas
import com.enigmacast.ui.theme.skinPane
import com.enigmacast.ui.theme.EnigmaType
import com.enigmacast.ui.theme.skinShape
import com.enigmacast.ui.theme.focusRequesterIf
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.widthIn
import com.enigmacast.ui.theme.ValueRow
import com.enigmacast.ui.theme.ValueSetting
import com.enigmacast.ui.theme.NavIconStyle
import com.enigmacast.ui.radio.RadioScreen
import com.enigmacast.ui.theme.NavIconMotion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.onFocusEvent
import com.enigmacast.ui.theme.trackedFocusRequester
import com.enigmacast.ui.theme.requestWhenAttached
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Text
import com.enigmacast.BuildConfig
import com.enigmacast.R
import com.enigmacast.domain.model.AppSettings
import com.enigmacast.domain.model.BouquetEntry
import com.enigmacast.domain.service.BouquetChannels
import com.enigmacast.domain.xtream.LibraryReturn
import com.enigmacast.domain.model.OsdInfoFields
import com.enigmacast.domain.model.PowerAction
import com.enigmacast.domain.model.RecordingTarget
import com.enigmacast.domain.network.TranscodePreset
import com.enigmacast.domain.model.StreamMode
import com.enigmacast.domain.power.PowerEvent
import com.enigmacast.locale.AppLanguage
import com.enigmacast.locale.AppLanguageStore
import com.enigmacast.playback.AudioSync
import com.enigmacast.ui.components.EnigmaCastLogo
import com.enigmacast.ui.components.EnigmaNavigationDrawer
import com.enigmacast.ui.components.EnigmaScreenTransition
import com.enigmacast.ui.connection.AutodetectState
import com.enigmacast.ui.connection.ConnectionViewModel
import com.enigmacast.ui.osd.OsdInfoSettings
import com.enigmacast.ui.power.ReceiverPowerPanel
import com.enigmacast.ui.power.ReceiverPowerViewModel
import com.enigmacast.ui.power.powerStateColor
import com.enigmacast.ui.remote.EnigmaVideoTexture
import com.enigmacast.ui.remote.GuideActions
import com.enigmacast.ui.remote.GuideDetails
import com.enigmacast.ui.remote.GuideTimelineGrid
import com.enigmacast.ui.remote.ProgrammeDialog
import com.enigmacast.ui.remote.RemoteDisplayViewModel
import com.enigmacast.ui.remote.rememberGuideClock
import com.enigmacast.ui.settings.SettingsViewModel
import com.enigmacast.ui.theme.ChannelsLoadingDialog
import com.enigmacast.ui.theme.ChoiceRow
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.edgeLeft
import com.enigmacast.ui.theme.focusListRow
import com.enigmacast.ui.theme.wrapListEnds
import com.enigmacast.ui.theme.EnigmaIcons
import com.enigmacast.ui.theme.FeedbackSnackbar
import com.enigmacast.ui.theme.InfoRow
import com.enigmacast.ui.theme.LocalEdgeLeft
import com.enigmacast.ui.theme.NavItem
import com.enigmacast.ui.theme.PanelHeader
import com.enigmacast.ui.theme.SettingsCard
import com.enigmacast.ui.recording.RecordConfirmDialog
import com.enigmacast.ui.remote.RadioNowPlaying
import com.enigmacast.ui.search.SearchPanel
import com.enigmacast.ui.search.SearchViewModel
import com.enigmacast.ui.theme.StatusPill
import com.enigmacast.ui.theme.StepperRow
import com.enigmacast.ui.theme.ToggleRow
import com.enigmacast.ui.theme.TvConfirmDialog
import com.enigmacast.ui.theme.TvFieldKind
import com.enigmacast.ui.theme.TvTextField
import com.enigmacast.ui.theme.requestWhenReady
import com.enigmacast.ui.theme.requestWhenAttached
import com.enigmacast.util.UiText
import com.enigmacast.util.asString
import com.enigmacast.util.isNotEmpty
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal enum class DashSection {
    Home,
    Movies,
    Series,
    Soccer,
    IptvMovies,
    IptvSeries,
    /** IPTV › TV Guide: the live channels of a category as a programme grid. */
    IptvGuide,
    Torrent,
    Stream,
    Guide,
    Radio,
    /** Internet radio (Radio Browser). The left-menu Radio page; not SAT-TV radio bouquets. */
    WebRadio,
    Search,
    MyItems,
    Settings,
}

/** Where Back goes while a column to the right of the main menu has focus. */
private class DashBack {
    var target: FocusRequester? = null
}

/** Settings submenu, in display order (see README "Settings"). */
private enum class SettingPage {
    Account,
    Profiles,
    Companion,
    Receivers,
    Receiver,
    Playback,
    Cinema,
    Viewing,
    Keys,
    Guide,
    SyncServer,
    Iptv,
    Scrapers,
    Lock,
    Hotel,
    Recordings,
    Appearance,
    Remote,
    Soccer,
    About,
}

@Composable
fun DashboardScreen(
    showMiniPlayer: Boolean,
    onStream: () -> Unit,
    onMiniPlayer: () -> Unit,
    onExit: () -> Unit,
    onBindBack: ((() -> Boolean)?) -> Unit,
    focusPlayingChannel: Boolean = false,
    onPlayingChannelFocused: () -> Unit = {},
    /** Back on live TV: open the TV guide (Sat or IPTV) on the playing channel, focus in the grid. */
    openGuide: GuideOpen? = null,
    onGuideOpened: () -> Unit = {},
    returnToMyItemsId: String? = null,
    onMyItemsFocused: () -> Unit = {},
    updatePromptShown: Boolean = false,
    focusLanguageSetting: Boolean = false,
    onLanguageSettingFocused: () -> Unit = {},
    returnToSettingsHub: Boolean = false,
    onSettingsHubShown: () -> Unit = {},
    onSignalMeter: () -> Unit = {},
    onTestPattern: () -> Unit = {},
    onOscam: () -> Unit = {},
    onSettingsImport: () -> Unit = {},
    onXtream: () -> Unit = {},
    onTorrent: () -> Unit = {},
    onRunSetup: () -> Unit = {},
    onChooseLanguage: (AppLanguage) -> Unit = {},
    pendingSearchQuery: String? = null,
    pendingSearchPlay: Boolean = false,
    pendingSearchToken: Int = 0,
    onAssistantSearchConsumed: () -> Unit = {},
    guideModel: StreamGuideViewModel = hiltViewModel(),
    powerModel: ReceiverPowerViewModel = hiltViewModel(),
    searchModel: SearchViewModel = hiltViewModel(),
) {
    // After a language change the activity is recreated; reopen Settings › Language then.
    // Back from a recording opens My Items on that row.
    var sectionEnter by remember { mutableIntStateOf(0) }
    // Back from an IPTV film/series started on Home or in My items: reopen that page (the panel focuses the card).
    val returnItems: MyItemsViewModel = hiltViewModel()
    val xtreamModel: com.enigmacast.ui.xtream.XtreamViewModel = hiltViewModel()
    val iptvReturn = remember { returnItems.returnKey }
    val menuTarget = remember { LiveMenuOverlay.target }
    var section by remember {
        mutableStateOf(
            when {
                menuTarget != null -> if (menuTarget == DashSection.Stream) DashSection.Home else menuTarget
                focusLanguageSetting || returnToSettingsHub -> DashSection.Settings
                openGuide == GuideOpen.SATELLITE -> DashSection.Guide
                openGuide == GuideOpen.IPTV -> DashSection.IptvGuide
                returnToMyItemsId != null -> DashSection.MyItems
                // Back from a film/series/channel opened from Search: Search again, on that result.
                LibraryReturn.isSearch(iptvReturn) -> DashSection.Search
                LibraryReturn.isMyItems(iptvReturn) -> DashSection.MyItems
                xtreamModel.vodFromDashboard && xtreamModel.section == com.enigmacast.domain.xtream.XtreamSection.SERIES -> DashSection.IptvSeries
                xtreamModel.vodFromDashboard -> DashSection.IptvMovies
                else -> DashSection.Home
            },
        )
    }
    var navFocused by remember { mutableStateOf(false) }
    var contentFocused by remember { mutableStateOf(false) }
    // Arriving on a page that focuses its own content (Back from live TV into the guide, back from
    // a film or series, My items): keep the menu folded until that focus lands, instead of
    // opening it on the first frame and folding it away again.
    val entryToContent = remember {
        menuTarget != null || openGuide != null || iptvReturn != null || returnToMyItemsId != null || focusLanguageSetting ||
            xtreamModel.vodFromDashboard
    }
    var entrySettled by remember { mutableStateOf(!entryToContent) }
    LaunchedEffect(navFocused, contentFocused) {
        if (entrySettled) return@LaunchedEffect
        if (navFocused || contentFocused) { entrySettled = true; return@LaunchedEffect }
        delay(com.enigmacast.ui.components.DrawerExpansion.CONTENT_ENTRY_GRACE_MS)
        entrySettled = true
    }
    val homeFocus = remember { FocusRequester() }
    val homeContentFocus = remember { FocusRequester() }
    val moviesFocus = remember { FocusRequester() }
    val moviesContentFocus = remember { FocusRequester() }
    val seriesFocus = remember { FocusRequester() }
    val seriesContentFocus = remember { FocusRequester() }
    val torrentFocus = remember { FocusRequester() }
    val torrentContentFocus = remember { FocusRequester() }
    val scraperModel: com.enigmacast.ui.torrent.ScraperSettingsViewModel = hiltViewModel()
    val scraperStatus by scraperModel.status.collectAsStateWithLifecycle()
    val torrentAvailable = scraperStatus is com.enigmacast.data.torrent.ScraperStatus.Valid
    val soccerFocus = remember { FocusRequester() }
    val soccerContentFocus = remember { FocusRequester() }
    val webRadioFocus = remember { FocusRequester() }
    val webRadioContentFocus = remember { FocusRequester() }
    val streamFocus = remember { FocusRequester() }
    val guideFocus = remember { FocusRequester() }
    val guideGridFocus = remember { FocusRequester() }
    val iptvGuideGridFocus = remember { FocusRequester() }
    val iptvCategoryFocus = remember { FocusRequester() }
    var iptvGuideOpenToken by remember { mutableIntStateOf(0) }
    // Opened with Back from live TV: OK on a programme on air goes straight back to full screen.
    var guideFromLive by remember { mutableStateOf(openGuide != null || menuTarget == DashSection.Guide) }
    LaunchedEffect(section) { if (section != DashSection.Guide && section != DashSection.IptvGuide) guideFromLive = false }
    val radioFocus = remember { FocusRequester() }
    val radioListFocus = remember { FocusRequester() }
    var streamItemFocused by remember { mutableStateOf(false) }
    var guideItemFocused by remember { mutableStateOf(false) }
    var radioItemFocused by remember { mutableStateOf(false) }
    val channelFocus = remember { FocusRequester() }
    val searchMenuFocus = remember { FocusRequester() }
    // Back from a Search result: the results take the focus at once (the panel puts it on that card).
    var searchActive by remember { mutableStateOf(LibraryReturn.isSearch(iptvReturn)) }
    var searchEnterToken by remember { mutableIntStateOf(0) }
    val myItemsMenuFocus = remember { FocusRequester() }
    val myItemsListFocus = remember { FocusRequester() }
    // Recordings stay unfocusable until Right (or a return from playback/dialog) enters the list,
    // so opening Mijn Items does not pull the highlight onto the first row.
    var myItemsListActive by remember { mutableStateOf(returnToMyItemsId != null) }
    var myItemsEnterToken by remember { mutableIntStateOf(0) }
    val settingsMenuFocus = remember { FocusRequester() }
    val settingsPageFocus = remember { FocusRequester() }
    /** Address form is open; focus landing on the main menu must not leave Settings. */
    var settingsFormOpen by remember { mutableStateOf(false) }
    val bouquetFocus = remember { FocusRequester() }
    val tvMenuFocus = remember { FocusRequester() }
    val iptvMenuFocus = remember { FocusRequester() }
    val tvFlyoutFocus = remember { FocusRequester() }
    val iptvFlyoutFocus = remember { FocusRequester() }
    var homeMenuFocused by remember { mutableStateOf(false) }
    // Settings lock: unlocked until Settings is left or the app goes to the background.
    val settingsLock: com.enigmacast.ui.security.SettingsLockViewModel = hiltViewModel()
    LaunchedEffect(section) { if (section != DashSection.Settings) settingsLock.lock.relock() }
    val lockLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lockLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) settingsLock.lock.relock()
        }
        lockLifecycle.lifecycle.addObserver(observer)
        onDispose { lockLifecycle.lifecycle.removeObserver(observer) }
    }
    /** TV or IPTV expanded inside the drawer. Only one group is open. */
    var flyout by remember { mutableStateOf<DashGroup?>(null) }
    // Right from any menu item enters the open page (see enterPageFromMenu).
    val pageFocus = remember { FocusRequester() }
    var pageVisited by remember { mutableStateOf<DashSection?>(null) }
    var pageEntryCheck by remember { mutableIntStateOf(0) }
    val tabContext = androidx.compose.ui.platform.LocalContext.current
    val tabMemory = remember { DashTabMemory(tabContext) }
    /** The tab of [target] in its group's tab row (the old menu item's requester moved there). */
    fun tabFocus(target: DashSection): FocusRequester = when (target) {
        DashSection.Stream -> streamFocus
        DashSection.Guide -> guideFocus
        DashSection.Movies -> moviesFocus
        DashSection.Series -> seriesFocus
        DashSection.Radio -> radioFocus
        DashSection.MyItems -> myItemsMenuFocus
        DashSection.Search -> searchMenuFocus
        else -> FocusRequester.Default
    }
    val dashBack = remember { DashBack() }
    // D-pad Left at a page's left edge: into the menu on the open section's item (see drawerEdges).
    val menuLeft = remember { com.enigmacast.ui.components.MenuLeftEntry() }
    val retreat: (FocusRequester) -> Unit = { dashBack.target = it }
    val myItemsModel: MyItemsViewModel = hiltViewModel()
    val accountModel: com.enigmacast.ui.account.AccountViewModel = hiltViewModel()
    val account by accountModel.account.collectAsState()
    val premium = accountModel.gate.isUnlocked()
    val xtreamAvailable = xtreamModel.detection.collectAsState().value?.available == true
    val settingsModel: SettingsViewModel = hiltViewModel()
    val appSettings by settingsModel.settings.collectAsStateWithLifecycle()
    val hasReceiver = appSettings.receivers.isNotEmpty()
    var needReceiverHint by remember { mutableStateOf(false) }
    // IPTV live (not catch-up) that plays on behind the dashboard: the mini players show it.
    val iptvLive = xtreamModel.playingLive
    val showStream = showMiniPlayer || iptvLive
    val enigma2State by guideModel.playerState.collectAsState()
    val miniTarget = com.enigmacast.domain.xtream.IptvMini.target(iptvLive, showMiniPlayer && !guideModel.loadingChannels, enigma2State.playbackState)
    /** Free accounts: these menu items show a lock and open the Premium dialog. */
    fun lockedFeature(target: DashSection): com.enigmacast.domain.account.PremiumFeature? = if (premium) null else when (target) {
        DashSection.Guide -> com.enigmacast.domain.account.PremiumFeature.EPG
        DashSection.Movies -> com.enigmacast.domain.account.PremiumFeature.MOVIES
        DashSection.Series -> com.enigmacast.domain.account.PremiumFeature.SERIES
        DashSection.Soccer -> com.enigmacast.domain.account.PremiumFeature.SOCCER
        DashSection.Torrent -> com.enigmacast.domain.account.PremiumFeature.TORRENT
        DashSection.IptvGuide -> com.enigmacast.domain.account.PremiumFeature.XTREAM
        else -> null
    }
    // The plan ran out while a Premium section was open: back to Home.
    LaunchedEffect(premium) {
        if (lockedFeature(section) != null) section = DashSection.Home
    }
    fun sectionMenuOf(): FocusRequester = when (section) {
        DashSection.Home -> homeFocus
        DashSection.Movies -> moviesFocus
        DashSection.Series -> seriesFocus
        DashSection.Soccer -> soccerFocus
        DashSection.Stream -> streamFocus
        DashSection.Guide -> guideFocus
        DashSection.Radio -> radioFocus
        DashSection.WebRadio -> webRadioFocus
        DashSection.Search -> searchMenuFocus
        DashSection.MyItems -> myItemsMenuFocus
        DashSection.Settings -> settingsMenuFocus
        DashSection.IptvMovies, DashSection.IptvSeries, DashSection.IptvGuide -> iptvMenuFocus
        DashSection.Torrent -> torrentFocus
    }
    fun sectionMenu(): FocusRequester = when (DashGroups.groupOf(section)) {
        DashGroup.TV -> tvMenuFocus
        DashGroup.IPTV -> iptvMenuFocus
        null -> sectionMenuOf()
    }
    menuLeft.target = { sectionMenu() }
    DisposableEffect(contentFocused, section, guideModel.askWake, flyout, homeMenuFocused) {
        onBindBack {
            if (flyout != null) {
                val menu = if (flyout == DashGroup.IPTV) iptvMenuFocus else tvMenuFocus
                flyout = null
                runCatching { menu.requestFocus() }
                true
            } else if (guideModel.askWake) {
                guideModel.declineWake()
                true
            } else if (contentFocused) {
                // One column back: page to its submenu item, submenu (or a page without one) to the main item.
                runCatching { (dashBack.target ?: sectionMenu()).requestFocus() }
                true
            } else if (!homeMenuFocused) {
                runCatching { homeFocus.requestFocus() }
                true
            } else {
                false
            }
        }
        onDispose { onBindBack(null) }
    }
    val profileModel: com.enigmacast.ui.profile.ProfileViewModel = hiltViewModel()
    val awaitProfile = profileModel.pickerOpen && !profileModel.managing
    LaunchedEffect(awaitProfile) {
        if (awaitProfile) return@LaunchedEffect
        if (menuTarget != null) return@LaunchedEffect
        when {
            returnToSettingsHub -> {
                settingsMenuFocus.requestWhenReady()
                onSettingsHubShown()
            }
            focusLanguageSetting || returnToMyItemsId != null -> Unit
            // Back on live TV: the guide on the playing channel at the current time, focus in the grid
            // (the grid is focusable while its rows still load; the highlight follows the data).
            openGuide == GuideOpen.SATELLITE -> {
                guideModel.focusPlayingInGrid()
                guideGridFocus.requestWhenReady(attempts = 30)
                onGuideOpened()
            }
            openGuide == GuideOpen.IPTV -> {
                iptvGuideOpenToken += 1
                onGuideOpened()
            }
            iptvReturn != null -> { if (LibraryReturn.isMyItems(iptvReturn)) { myItemsListActive = true; onMyItemsFocused() } }
            // Back from the player: Live TV opens the player, so focus its menu item.
            focusPlayingChannel -> { tvMenuFocus.requestWhenReady(); onPlayingChannelFocused() }
            xtreamModel.vodFromDashboard || section == DashSection.IptvMovies || section == DashSection.IptvSeries -> Unit
            xtreamModel.returnToMenu -> { iptvMenuFocus.requestWhenReady(); xtreamModel.consumeReturnToMenu() }
            else -> homeFocus.requestWhenReady()
        }
    }
    LaunchedEffect(awaitProfile) {
        if (!awaitProfile) guideModel.refresh()
    }
    LaunchedEffect(returnToMyItemsId) {
        val id = returnToMyItemsId ?: return@LaunchedEffect
        myItemsListActive = true
        myItemsModel.focusRow(id)
        myItemsListFocus.requestWhenAttached()
        onMyItemsFocused()
    }
    LaunchedEffect(searchEnterToken) {
        if (searchEnterToken == 0) return@LaunchedEffect
        searchActive = true
    }
    LaunchedEffect(pendingSearchToken) {
        val q = pendingSearchQuery ?: return@LaunchedEffect
        if (pendingSearchToken == 0) return@LaunchedEffect
        section = DashSection.Search
        searchActive = true
        searchEnterToken += 1
        searchModel.applyExternalQuery(
            value = q,
            playFirst = pendingSearchPlay,
            onPlayed = onStream,
            onBouquet = { bouquet ->
                guideModel.openBouquet(bouquet)
                section = if (BouquetChannels.isRadioBouquet(bouquet.reference)) DashSection.Radio else DashSection.Stream
            },
            prepare = guideModel::releaseBouquetPin,
        )
        onAssistantSearchConsumed()
    }
    LaunchedEffect(myItemsEnterToken) {
        if (myItemsEnterToken == 0) return@LaunchedEffect
        myItemsListActive = true
        myItemsListFocus.requestWhenAttached()
    }
    LaunchedEffect(myItemsModel.focusToken, myItemsModel.pendingDelete, myItemsModel.selected) {
        if (!myItemsModel.holdList) return@LaunchedEffect
        if (myItemsModel.selected != null || myItemsModel.pendingDelete != null) return@LaunchedEffect
        myItemsListActive = true
        section = DashSection.MyItems
        myItemsListFocus.requestWhenAttached()
    }
    LaunchedEffect(section) { DashGroups.groupOf(section)?.let { tabMemory.remember(it, section) } }
    fun openSection(target: DashSection) {
        if (lockedFeature(target) != null) return
        val keepList = myItemsModel.holdList && section == DashSection.MyItems && target != DashSection.MyItems
        val keepSettings = settingsFormOpen && target != DashSection.Settings
        if (!keepList && !keepSettings) section = target
    }
    /** OK on a side-menu item opens that section and moves focus to its first entry. */
    fun enterSection(target: DashSection) {
        lockedFeature(target)?.let { accountModel.gate.require(it); return }
        // Came here with Left from the open page: OK on its item goes back to where focus was.
        if (MenuRight.okRestores(target, section, pageVisited, menuLeft.viaLeft) &&
            runCatching { pageFocus.restoreFocusedChild() }.getOrDefault(false)
        ) {
            flyout = null
            return
        }
        val keepList = myItemsModel.holdList && section == DashSection.MyItems && target != DashSection.MyItems
        if (keepList || settingsFormOpen) return
        if (target == DashSection.Guide) guideModel.focusPlayingInGrid()
        openSection(target)
        sectionEnter += 1
    }
    // Opened from the left menu over live TV: enter the chosen page, with focus inside it.
    LaunchedEffect(awaitProfile) {
        if (awaitProfile) return@LaunchedEffect
        val fromMenu = menuTarget ?: return@LaunchedEffect
        if (LiveMenuOverlay.target == null) return@LaunchedEffect
        val satellite = LiveMenuOverlay.openSatelliteLive
        LiveMenuOverlay.openSatelliteLive = false
        LiveMenuOverlay.consumed()
        if (xtreamModel.returnToMenu) xtreamModel.consumeReturnToMenu()
        if (fromMenu == DashSection.Stream && satellite) guideModel.openLive(onStream)
        else enterSection(fromMenu)
    }
    /**
     * D-pad Right anywhere in the menu (any item, the profile chip, Settings, a submenu row):
     * into the page that is open. Back to the element that had focus there when possible,
     * else the page's own entry (the same as OK on its menu item). Pages without either
     * (a PIN pad, a page still loading) get their first focusable after a few frames.
     */
    fun enterPageFromMenu() {
        flyout = null
        val restored = MenuRight.mayRestore(section, pageVisited) &&
            runCatching { pageFocus.restoreFocusedChild() }.getOrDefault(false)
        if (restored) return
        sectionEnter += 1
        pageEntryCheck += 1
    }
    // Another page opened from the menu: what was focused on the old one is not restored.
    LaunchedEffect(section) { pageVisited = if (contentFocused) section else null }
    LaunchedEffect(pageEntryCheck) {
        if (pageEntryCheck == 0) return@LaunchedEffect
        repeat(MenuRight.FALLBACK_FRAMES) {
            androidx.compose.runtime.withFrameNanos { }
            if (contentFocused) return@LaunchedEffect
        }
        if (navFocused) pageFocus.requestWhenAttached()
    }
    LaunchedEffect(Unit) {
        while (true) {
            powerModel.poll()
            delay(powerModel.pollIntervalMs)
        }
    }
    LaunchedEffect(Unit) {
        powerModel.events.collect { event ->
            when (event) {
                PowerEvent.WentToStandby -> guideModel.onReceiverOff(UiText.res(R.string.power_receiver_off_now))
                is PowerEvent.GoingOffline -> guideModel.onReceiverGoingOffline(
                    UiText.res(if (event.action == PowerAction.DEEP_STANDBY) R.string.power_receiver_switched_off else R.string.power_receiver_restarting),
                )
                PowerEvent.WokeUp -> guideModel.onReceiverOn()
            }
        }
    }
    if (profileModel.menuOpen) {
        val standby = powerModel.powerState == com.enigmacast.domain.power.ReceiverPowerState.STANDBY
        com.enigmacast.ui.profile.ProfileMenu(
            profileModel,
            powerLabel = stringResource(R.string.profile_receiver_state, powerModel.stateLabel.asString()),
            powerAction = stringResource(if (standby) R.string.profile_receiver_wake else R.string.profile_receiver_standby),
            onPower = { powerModel.request(if (standby) PowerAction.WAKE_UP else PowerAction.STANDBY) },
        )
    }
    if (awaitProfile) {
        com.enigmacast.ui.profile.ProfilePickerContent(profileModel)
        return
    }
    if (profileModel.pickerOpen) com.enigmacast.ui.profile.ProfilePicker(profileModel)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .skinCanvas()
            // Before the page: whether this Left is a held repeat (a held Left never opens the menu).
            .onPreviewKeyEvent { event ->
                if (event.key == Key.DirectionLeft && event.type == KeyEventType.KeyDown) {
                    menuLeft.held = event.nativeKeyEvent.repeatCount > 0
                }
                false
            },
    ) {
        val drawerExpanded = com.enigmacast.ui.components.DrawerExpansion.expanded(
            navFocused, contentFocused, awaitingContent = !entrySettled,
        )
        Row(modifier = Modifier.fillMaxSize()) {
            EnigmaNavigationDrawer(
                expanded = drawerExpanded,
                leftEntry = menuLeft,
                modifier = Modifier
                    .onFocusChanged {
                        navFocused = it.hasFocus
                        if (!it.hasFocus) menuLeft.viaLeft = false
                    }
                    // Before any item's own handler: Right always means "into the open page".
                    .onPreviewKeyEvent { event ->
                        if (event.key != Key.DirectionRight) return@onPreviewKeyEvent false
                        if (event.type == KeyEventType.KeyDown) enterPageFromMenu()
                        true
                    },
            ) {
                EnigmaCastLogo(expanded = drawerExpanded)
                // Who is watching (avatar + name); OK opens switch / manage / receiver standby.
                com.enigmacast.ui.profile.ProfileChip(
                    profileModel, drawerExpanded,
                    // The first item of the menu: Up stops here.
                    Modifier.focusProperties { right = FocusRequester.Cancel; up = FocusRequester.Cancel },
                )
                NavItem(
                    icon = NavIconStyle.Home,
                    label = stringResource(R.string.nav_home),
                    selected = section == DashSection.Home,
                    showLabel = drawerExpanded,
                    staggerIndex = 0,
                    iconMotion = NavIconMotion.PULSE,
                    modifier = Modifier
                        .focusRequester(homeFocus)
                        .onFocusChanged {
                            homeMenuFocused = it.isFocused
                            if (it.isFocused) flyout = null
                        }
                        .focusProperties { right = if (section == DashSection.Home) homeContentFocus else FocusRequester.Cancel },
                    onClick = { enterSection(DashSection.Home) },
                )
                if (hasReceiver) {
                // TV expands in this column: Live TV, Guide, Movies, Series, Radio.
                NavItem(
                    icon = NavIconStyle.Enigma,
                    label = stringResource(R.string.nav_tv),
                    subtitle = if (flyout == DashGroup.TV) null else DashGroups.current(DashGroup.TV, section, tabMemory.last(DashGroup.TV))?.let { stringResource(DashGroups.label(it)) },
                    selected = DashGroups.groupOf(section) == DashGroup.TV,
                    showLabel = drawerExpanded,
                    staggerIndex = 1,
                    iconMotion = NavIconMotion.WOBBLE,
                    modifier = Modifier
                        .focusRequester(tvMenuFocus)
                        .focusRequester(streamFocus).focusRequester(guideFocus).focusRequester(moviesFocus)
                        .focusRequester(seriesFocus).focusRequester(radioFocus)
                        .onFocusChanged {
                            streamItemFocused = it.isFocused && section == DashSection.Stream
                            guideItemFocused = it.isFocused && section == DashSection.Guide
                            radioItemFocused = it.isFocused && section == DashSection.Radio
                        }
                        .focusProperties {
                            right = FocusRequester.Cancel
                            if (flyout == DashGroup.TV) down = tvFlyoutFocus
                        },
                    onClick = {
                        if (!hasReceiver) {
                            needReceiverHint = true
                            return@NavItem
                        }
                        if (flyout == DashGroup.TV) runCatching { tvFlyoutFocus.requestFocus() }
                        else flyout = DashGroup.TV
                    },
                )
                if (drawerExpanded && flyout == DashGroup.TV) {
                    val menu = tvMenuFocus
                    fun close() { flyout = null; runCatching { menu.requestFocus() } }
                    DashFlyout(
                        entries = DashGroups.tabs(DashGroup.TV).map { target ->
                            DashFlyoutEntry(target, stringResource(DashGroups.label(target)), lockedFeature(target) != null)
                        },
                        active = DashGroups.current(DashGroup.TV, section, tabMemory.last(DashGroup.TV)),
                        entryFocus = tvFlyoutFocus,
                        upTo = tvMenuFocus,
                        downTo = if (xtreamAvailable) iptvMenuFocus else soccerFocus,
                        onClose = ::close,
                        onChoose = { entry ->
                            flyout = null
                            when (entry.id) {
                                DashSection.Stream -> { runCatching { menu.requestFocus() }; guideModel.openLive(onStream) }
                                else -> {
                                    enterSection(entry.id)
                                    if (entry.locked) runCatching { menu.requestFocus() }
                                }
                            }
                        },
                    )
                }
                }
                if (xtreamAvailable) {
                    NavItem(
                        icon = NavIconStyle.Iptv,
                        label = stringResource(R.string.nav_iptv),
                        subtitle = if (flyout == DashGroup.IPTV) null else if (xtreamModel.categories.isNotEmpty()) stringResource(xtreamSectionLabel(xtreamModel.section)) else null,
                        selected = DashGroups.groupOf(section) == DashGroup.IPTV,
                        showLabel = drawerExpanded,
                        locked = !premium,
                        staggerIndex = 2,
                        iconMotion = NavIconMotion.FLOAT,
                        modifier = Modifier
                            .focusRequester(iptvMenuFocus)
                            .focusProperties {
                                right = FocusRequester.Cancel
                                if (flyout == DashGroup.IPTV) down = iptvFlyoutFocus
                            },
                        onClick = {
                            if (accountModel.gate.require(com.enigmacast.domain.account.PremiumFeature.XTREAM)) {
                                if (flyout == DashGroup.IPTV) runCatching { iptvFlyoutFocus.requestFocus() }
                                else flyout = DashGroup.IPTV
                            }
                        },
                    )
                    if (drawerExpanded && flyout == DashGroup.IPTV) {
                        // Live TV, TV Guide, Films, Series: the guide is a dashboard page, the rest playlist sections.
                        val guideLabel = stringResource(R.string.nav_guide)
                        val sectionEntries = com.enigmacast.domain.xtream.XtreamSection.entries.map { part ->
                            DashFlyoutEntry<Any>(part, stringResource(xtreamSectionLabel(part)), !premium)
                        }
                        DashFlyout(
                            entries = sectionEntries.take(1) + DashFlyoutEntry<Any>(DashSection.IptvGuide, guideLabel, !premium) + sectionEntries.drop(1),
                            active = if (section == DashSection.IptvGuide) DashSection.IptvGuide else xtreamModel.section.takeIf { xtreamModel.categories.isNotEmpty() },
                            entryFocus = iptvFlyoutFocus,
                            upTo = iptvMenuFocus,
                            downTo = if (torrentAvailable) torrentFocus else soccerFocus,
                            onClose = { flyout = null; runCatching { iptvMenuFocus.requestFocus() } },
                            onChoose = { entry ->
                                flyout = null
                                if (!accountModel.gate.require(com.enigmacast.domain.account.PremiumFeature.XTREAM)) {
                                    runCatching { iptvMenuFocus.requestFocus() }
                                } else when (val id = entry.id) {
                                    DashSection.IptvGuide -> enterSection(DashSection.IptvGuide)
                                    is com.enigmacast.domain.xtream.XtreamSection -> {
                                        xtreamModel.requestSection(id)
                                        when (id) {
                                            com.enigmacast.domain.xtream.XtreamSection.LIVE -> onXtream()
                                            com.enigmacast.domain.xtream.XtreamSection.MOVIES -> enterSection(DashSection.IptvMovies)
                                            com.enigmacast.domain.xtream.XtreamSection.SERIES -> enterSection(DashSection.IptvSeries)
                                        }
                                    }
                                }
                            },
                        )
                    }
                }
                // Torrent: only with a valid addon URL (Settings › Torrent); a page in the dashboard like IPTV Films.
                if (torrentAvailable) NavItem(
                    icon = NavIconStyle.Torrent,
                    label = stringResource(R.string.nav_torrent),
                    selected = section == DashSection.Torrent,
                    showLabel = drawerExpanded,
                    locked = lockedFeature(DashSection.Torrent) != null,
                    staggerIndex = 3,
                    iconMotion = NavIconMotion.BOUNCE,
                    modifier = Modifier
                        .focusRequester(torrentFocus)
                        .onFocusChanged { if (it.isFocused) flyout = null }
                        .focusProperties { right = if (section == DashSection.Torrent && lockedFeature(DashSection.Torrent) == null) torrentContentFocus else FocusRequester.Cancel },
                    onClick = { enterSection(DashSection.Torrent) },
                )
                NavItem(
                    icon = NavIconStyle.Sport,
                    label = stringResource(R.string.nav_sport),
                    selected = section == DashSection.Soccer,
                    showLabel = drawerExpanded,
                    locked = lockedFeature(DashSection.Soccer) != null,
                    staggerIndex = 3,
                    iconMotion = NavIconMotion.SPIN,
                    modifier = Modifier
                        .focusRequester(soccerFocus)
                        .onFocusChanged { if (it.isFocused) flyout = null }
                        .focusProperties { right = if (section == DashSection.Soccer && lockedFeature(DashSection.Soccer) == null) soccerContentFocus else FocusRequester.Cancel },
                    onClick = { enterSection(DashSection.Soccer) },
                )
                NavItem(
                    icon = NavIconStyle.Radio,
                    label = stringResource(R.string.nav_radio),
                    selected = section == DashSection.WebRadio,
                    showLabel = drawerExpanded,
                    staggerIndex = 4,
                    iconMotion = NavIconMotion.PULSE,
                    modifier = Modifier
                        .focusRequester(webRadioFocus)
                        .onFocusChanged { if (it.isFocused) flyout = null }
                        .focusProperties { right = if (section == DashSection.WebRadio) webRadioContentFocus else FocusRequester.Cancel },
                    onClick = { enterSection(DashSection.WebRadio) },
                )
                // Search and My items: own items again (no flyout for a single page).
                NavItem(
                    icon = NavIconStyle.Search,
                    label = stringResource(R.string.nav_search),
                    selected = section == DashSection.Search,
                    showLabel = drawerExpanded,
                    staggerIndex = 4,
                    iconMotion = NavIconMotion.WOBBLE,
                    modifier = Modifier
                        .focusRequester(searchMenuFocus)
                        .onFocusChanged { if (it.isFocused) { searchActive = false; flyout = null } }
                        .focusProperties { right = FocusRequester.Cancel }
                        .onPreviewKeyEvent { event ->
                            if (section != DashSection.Search) return@onPreviewKeyEvent false
                            if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionRight) return@onPreviewKeyEvent false
                            searchActive = true
                            searchEnterToken += 1
                            true
                        },
                    onClick = { enterSection(DashSection.Search) },
                )
                NavItem(
                    icon = NavIconStyle.MyItems,
                    label = stringResource(R.string.nav_my_items),
                    selected = section == DashSection.MyItems,
                    showLabel = drawerExpanded,
                    staggerIndex = 5,
                    iconMotion = NavIconMotion.BOUNCE,
                    modifier = Modifier
                        .focusRequester(myItemsMenuFocus)
                        .onFocusChanged {
                            if (it.isFocused) flyout = null
                            if (it.isFocused && !myItemsModel.holdList && returnToMyItemsId == null) {
                                myItemsListActive = false
                            }
                        }
                        .focusProperties { right = FocusRequester.Cancel }
                        .onPreviewKeyEvent { event ->
                            if (section != DashSection.MyItems) return@onPreviewKeyEvent false
                            if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionRight) return@onPreviewKeyEvent false
                            myItemsListActive = true
                            myItemsEnterToken += 1
                            true
                        },
                    onClick = { enterSection(DashSection.MyItems) },
                )
                Spacer(Modifier.weight(1f))
                NavItem(
                    icon = NavIconStyle.Settings,
                    label = stringResource(R.string.nav_settings),
                    selected = section == DashSection.Settings,
                    showLabel = drawerExpanded,
                    staggerIndex = 5,
                    iconMotion = NavIconMotion.PULSE,
                    modifier = Modifier
                        .focusRequester(settingsMenuFocus)
                        .onFocusChanged { if (it.isFocused) flyout = null }
                        // The last item of the menu: Down stops here.
                        .focusProperties {
                            right = if (section == DashSection.Settings) settingsPageFocus else FocusRequester.Cancel
                            down = FocusRequester.Cancel
                        },
                    onClick = { enterSection(DashSection.Settings) },
                )
                if (drawerExpanded) {
                    Text(
                        "${BuildConfig.VERSION_NAME}  ·  build ${BuildConfig.VERSION_CODE}",
                        color = EnigmaColors.Subtle,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .skinPane()
                    .padding(start = 12.dp, top = 28.dp, end = 28.dp, bottom = 24.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged {
                            contentFocused = it.hasFocus
                            if (it.hasFocus) pageVisited = section
                        }
                        // One entry point for the whole page: Right from the menu restores the
                        // element focused here last (Compose keeps it per focus group).
                        .trackedFocusRequester(pageFocus)
                        .onFocusEvent { if (it.hasFocus) runCatching { pageFocus.saveFocusedChild() } }
                        .focusGroup(),
                ) {
                    Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    EnigmaScreenTransition(targetState = section, modifier = Modifier.fillMaxSize()) { shown ->
                    when (shown) {
                        DashSection.Home -> {
                        LaunchedEffect(sectionEnter) {
                            if (sectionEnter == 0) return@LaunchedEffect
                            // Back from a page a Home card opened: Home puts the focus on that card.
                            if (LibraryReturn.entryFocusYields(myItemsModel.returnKey, homePage = true)) return@LaunchedEffect
                            homeContentFocus.requestWhenReady()
                        }
                        com.enigmacast.ui.tuners.TunerHomePanel(
                            contentFocus = homeContentFocus,
                            menuFocus = homeFocus,
                            onRetreatTo = retreat,
                            onWatch = { entry -> guideModel.tune(entry, onStream, onStream) },
                            onXtream = onXtream,
                            library = myItemsModel,
                            showStream = showStream,
                            hasReceiver = hasReceiver,
                            onAddReceiver = { enterSection(DashSection.Settings) },
                            onTorrent = { enterSection(DashSection.Torrent) },
                            miniFocusable = miniTarget != com.enigmacast.domain.xtream.IptvMini.Target.NONE,
                            // OK on the mini player: what it shows, full screen, without a restart.
                            // Enigma2 takes the Stream page's route for a running stream (live,
                            // timeshift, a recording): the player screen keeps the open stream.
                            onMiniFullscreen = {
                                when (miniTarget) {
                                    com.enigmacast.domain.xtream.IptvMini.Target.IPTV -> if (xtreamModel.resumeLiveFullscreen()) onXtream()
                                    com.enigmacast.domain.xtream.IptvMini.Target.ENIGMA2 -> onStream()
                                    com.enigmacast.domain.xtream.IptvMini.Target.NONE -> Unit
                                }
                            },
                        )
                        }
                        DashSection.Movies -> {
                        LaunchedEffect(sectionEnter) {
                            if (sectionEnter == 0) return@LaunchedEffect
                            moviesContentFocus.requestWhenReady()
                        }
                        com.enigmacast.ui.home.FilmHomePanel(
                            contentFocus = moviesContentFocus,
                            menuFocus = moviesFocus,
                            onRetreatTo = retreat,
                            onWatch = { entry ->
                                val known = guideModel.channels.firstOrNull {
                                    BouquetChannels.sameService(it.reference, entry.reference)
                                } ?: entry
                                guideModel.tune(known, onStream, onStream)
                            },
                            onContinue = { last ->
                                val entry = guideModel.channels.firstOrNull {
                                    BouquetChannels.sameService(it.reference, last.reference)
                                } ?: BouquetEntry(name = last.name, reference = last.reference)
                                guideModel.tune(entry, onStream, onStream)
                            },
                        )
                        }
                        DashSection.Series -> {
                        LaunchedEffect(sectionEnter) {
                            if (sectionEnter == 0) return@LaunchedEffect
                            seriesContentFocus.requestWhenReady()
                        }
                        com.enigmacast.ui.home.FilmHomePanel(
                            series = true,
                            contentFocus = seriesContentFocus,
                            menuFocus = seriesFocus,
                            onRetreatTo = retreat,
                            onWatch = { entry ->
                                val known = guideModel.channels.firstOrNull {
                                    BouquetChannels.sameService(it.reference, entry.reference)
                                } ?: entry
                                guideModel.tune(known, onStream, onStream)
                            },
                            onContinue = { last ->
                                val entry = guideModel.channels.firstOrNull {
                                    BouquetChannels.sameService(it.reference, last.reference)
                                } ?: BouquetEntry(name = last.name, reference = last.reference)
                                guideModel.tune(entry, onStream, onStream)
                            },
                        )
                        }
                        DashSection.IptvMovies, DashSection.IptvSeries -> {
                        com.enigmacast.ui.xtream.IptvLibraryPage(
                            model = xtreamModel,
                            menuFocus = iptvMenuFocus,
                            sectionEnter = sectionEnter,
                            section = if (shown == DashSection.IptvSeries) com.enigmacast.domain.xtream.XtreamSection.SERIES else com.enigmacast.domain.xtream.XtreamSection.MOVIES,
                            onRetreatTo = retreat,
                            onPlay = onXtream,
                        )
                        }
                        DashSection.Torrent -> {
                        com.enigmacast.ui.torrent.TorrentScreen(
                            onBack = { runCatching { torrentFocus.requestFocus() } },
                            dash = com.enigmacast.ui.torrent.TorrentDash(
                                menuFocus = torrentFocus,
                                contentFocus = torrentContentFocus,
                                enter = sectionEnter,
                                onRetreatTo = retreat,
                                // Info page opened from Library or Home: back there, focus on that card.
                                onLeave = { origin ->
                                    myItemsModel.returnTo(origin)
                                    if (LibraryReturn.isSearch(origin)) {
                                        // A Torrents result chosen in Search: Search again, focus on that card.
                                        section = DashSection.Search
                                        searchActive = true
                                    } else if (origin.startsWith("home/")) {
                                        openSection(DashSection.Home)
                                    } else {
                                        myItemsListActive = true
                                        openSection(DashSection.MyItems)
                                    }
                                },
                            ),
                        )
                        }
                        DashSection.Soccer -> {
                        LaunchedEffect(sectionEnter) {
                            if (sectionEnter == 0) return@LaunchedEffect
                            soccerContentFocus.requestWhenReady()
                        }
                        com.enigmacast.ui.soccer.SoccerPanel(
                            contentFocus = soccerContentFocus,
                            menuFocus = soccerFocus,
                            onRetreatTo = retreat,
                            onWatch = { entry ->
                                val known = guideModel.channels.firstOrNull {
                                    BouquetChannels.sameService(it.reference, entry.reference)
                                } ?: entry
                                guideModel.tune(known, onStream, onStream)
                            },
                        )
                        }
                        DashSection.WebRadio -> {
                        LaunchedEffect(sectionEnter) {
                            if (sectionEnter == 0) return@LaunchedEffect
                            webRadioContentFocus.requestWhenReady()
                        }
                        RadioScreen(
                            onBack = { runCatching { webRadioFocus.requestFocus() } },
                            contentFocus = webRadioContentFocus,
                        )
                        }
                        DashSection.Stream -> LiveBrowser(
                            showMiniPlayer = showStream,
                            listFocus = channelFocus,
                            bouquetFocus = bouquetFocus,
                            menuFocus = streamFocus,
                            menuFocused = { streamItemFocused },
                            focusPlayingChannel = focusPlayingChannel,
                            onPlayingChannelFocused = onPlayingChannelFocused,
                            onMiniPlayer = onMiniPlayer,
                            onFullscreen = onStream,
                            medium = GuideMedium.Television,
                            guideModel = guideModel,
                            enterToken = sectionEnter,
                            onRetreatTo = retreat,
                        )
                        DashSection.IptvGuide -> {
                        IptvGuidePanel(
                            model = xtreamModel,
                            showMiniPlayer = iptvLive,
                            gridFocus = iptvGuideGridFocus,
                            categoryFocus = iptvCategoryFocus,
                            menuFocus = iptvMenuFocus,
                            enterToken = sectionEnter + iptvGuideOpenToken,
                            onPlay = onXtream,
                            onRetreatTo = retreat,
                        )
                        }
                        DashSection.Guide -> {
                        LaunchedEffect(sectionEnter) {
                            if (sectionEnter == 0) return@LaunchedEffect
                            guideModel.focusPlayingInGrid()
                            guideGridFocus.requestWhenReady()
                        }
                        GuidePanel(
                            showStream,
                            guideGridFocus,
                            bouquetFocus,
                            { guideItemFocused },
                            focusPlayingChannel,
                            onPlayingChannelFocused,
                            guideFocus,
                            // From live TV: OK on a programme on air zaps and returns to full screen.
                            if (guideFromLive) onStream else onMiniPlayer,
                            onStream,
                            guideModel,
                            onRetreatTo = retreat,
                        )
                        }
                        DashSection.Radio -> LiveBrowser(
                            showMiniPlayer = showStream,
                            listFocus = radioListFocus,
                            bouquetFocus = bouquetFocus,
                            menuFocus = radioFocus,
                            menuFocused = { radioItemFocused },
                            focusPlayingChannel = false,
                            onPlayingChannelFocused = {},
                            onMiniPlayer = onMiniPlayer,
                            onFullscreen = onStream,
                            medium = GuideMedium.Radio,
                            guideModel = guideModel,
                            enterToken = sectionEnter,
                            onRetreatTo = retreat,
                        )
                        DashSection.Search -> {
                        LaunchedEffect(sectionEnter) {
                            if (sectionEnter == 0) return@LaunchedEffect
                            searchActive = true
                            searchEnterToken += 1
                        }
                        SearchPanel(
                            onXtream = onXtream,
                            onTorrent = { enterSection(DashSection.Torrent) },
                            rowsFocusable = searchActive,
                            focusToken = searchEnterToken,
                            menuFocus = searchMenuFocus,
                            onPrepare = guideModel::releaseBouquetPin,
                            onPlayed = onStream,
                            onBouquet = { bouquet ->
                                guideModel.openBouquet(bouquet)
                                section = if (BouquetChannels.isRadioBouquet(bouquet.reference)) DashSection.Radio else DashSection.Stream
                            },
                            viewModel = searchModel,
                            onRetreatTo = retreat,
                            modifier = Modifier.fillMaxSize(),
                        )
                        }
                        DashSection.MyItems -> {
                        LaunchedEffect(sectionEnter) {
                            if (sectionEnter == 0) return@LaunchedEffect
                            myItemsListActive = true
                            // Back from a page a My Items card opened (the Torrent info page comes
                            // back here with the counter its own entry left): the panel puts the
                            // focus on that card. The page's entry would race it to the first card.
                            if (LibraryReturn.entryFocusYields(myItemsModel.returnKey, homePage = false)) return@LaunchedEffect
                            myItemsEnterToken += 1
                        }
                        MyItemsPanel(
                            listFocus = myItemsListFocus,
                            menuFocus = myItemsMenuFocus,
                            rowsFocusable = myItemsListActive,
                            onPlay = onStream,
                            onRetreatTo = retreat,
                            modifier = Modifier.fillMaxSize(),
                            onXtream = onXtream,
                            onTorrent = { enterSection(DashSection.Torrent) },
                        )
                        }
                        DashSection.Settings -> {
                        val lockEnabled by settingsLock.lock.enabled.collectAsState()
                        val unlocked by settingsLock.lock.unlocked.collectAsState()
                        if (lockEnabled && !unlocked) {
                            // Every way into Settings (menu, deep links, shortcuts) passes the PIN pad first.
                            LaunchedEffect(Unit) { settingsLock.start(com.enigmacast.ui.security.PinStep.UNLOCK) }
                            com.enigmacast.ui.security.PinFlow(settingsLock) {
                                openSection(DashSection.Home)
                                runCatching { homeFocus.requestFocus() }
                            }
                        } else {
                        LaunchedEffect(sectionEnter) {
                            if (sectionEnter == 0) return@LaunchedEffect
                            settingsPageFocus.requestWhenReady()
                        }
                        SettingsHub(
                            settingsPageFocus,
                            settingsMenuFocus,
                            focusLanguageSetting,
                            onLanguageSettingFocused,
                            onChooseLanguage,
                            onSignalMeter = onSignalMeter,
                            onTestPattern = onTestPattern,
                            onOscam = onOscam,
                            onSettingsImport = onSettingsImport,
                            onRunSetup = onRunSetup,
                            powerModel = powerModel,
                            onFormActive = { settingsFormOpen = it },
                            onRetreatTo = retreat,
                            modifier = Modifier.fillMaxSize(),
                        )
                        }
                        }
                    }
                    }
                    }
                    }
                }
            }
        }
        if (guideModel.loadingChannels) {
            ChannelsLoadingDialog(
                guideModel.loadingLabel.asString().ifBlank { stringResource(R.string.load_channels) },
                guideModel.loadingProgress,
            )
        }
        val unreachable by guideModel.unreachable.collectAsState()
        if (needReceiverHint) {
            TvConfirmDialog(
                title = stringResource(R.string.home_add_receiver_title),
                message = stringResource(R.string.nav_tv_needs_receiver),
                confirmLabel = stringResource(R.string.home_add_receiver_action),
                dismissLabel = stringResource(R.string.cancel),
                onConfirm = {
                    needReceiverHint = false
                    enterSection(DashSection.Settings)
                },
                onDismiss = { needReceiverHint = false },
            )
        }
        unreachable?.let { lost ->
            ReceiverUnreachableDialog(
                host = lost.host,
                port = lost.port,
                onRetry = guideModel::retryReceiver,
                onSetup = {
                    guideModel.dismissUnreachable()
                    onRunSetup()
                },
                onIptv = {
                    guideModel.dismissUnreachable()
                    onXtream()
                },
                onClose = guideModel::dismissUnreachable,
            )
        }
        guideModel.recordAsk?.let { ask ->
            RecordConfirmDialog(ask, onConfirm = guideModel::confirmRecord, onDismiss = guideModel::dismissRecord)
        }
        // Wait until the update prompt is closed: a second dialog window would take its focus.
        if (guideModel.askWake && !updatePromptShown) {
            TvConfirmDialog(
                title = stringResource(R.string.wake_title),
                message = if (guideModel.waking) stringResource(R.string.wake_busy) else stringResource(R.string.wake_question),
                confirmLabel = stringResource(R.string.wake_yes),
                dismissLabel = stringResource(R.string.no),
                onConfirm = guideModel::confirmWake,
                onDismiss = guideModel::declineWake,
                busy = guideModel.waking,
            )
        }
        powerModel.feedback?.let { feedback ->
            LaunchedEffect(feedback.id) {
                delay(4_000)
                powerModel.dismissFeedback(feedback.id)
            }
            FeedbackSnackbar(
                message = feedback.message.asString(),
                isError = feedback.isError,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp),
            )
        }
    }
}

/**
 * TV Guide: the mini player with the highlighted programme next to it, and the programme
 * grid below. The view model moves the highlight. OK on air starts playback; a later
 * programme asks to record. Left on the programme on air opens the bouquets.
 */
@Composable
internal fun GuidePanel(
    showMiniPlayer: Boolean,
    channelFocus: FocusRequester,
    bouquetFocus: FocusRequester,
    menuFocused: () -> Boolean,
    focusPlayingChannel: Boolean,
    onPlayingChannelFocused: () -> Unit,
    settingsFocus: FocusRequester,
    onMiniPlayer: () -> Unit,
    onFullscreen: () -> Unit,
    guideModel: StreamGuideViewModel,
    onRetreatTo: (FocusRequester) -> Unit,
) {
    BindGuide(GuideMedium.Television, guideModel)
    val grid by guideModel.grid.state.collectAsState()
    val channels = guideModel.channels
    val bouquets = guideModel.bouquets
    val tuned = guideModel.tunedReference
    val nowSec = rememberGuideClock()
    var bouquetsOpen by remember { mutableStateOf(false) }
    var bouquetOpenToken by remember { mutableIntStateOf(0) }
    var gridFocusToken by remember { mutableIntStateOf(0) }
    var gridFocused by remember { mutableStateOf(false) }
    LaunchedEffect(bouquetsOpen, gridFocused) {
        if (gridFocused) onRetreatTo(if (bouquetsOpen) bouquetFocus else settingsFocus)
    }
    LaunchedEffect(gridFocusToken) {
        if (gridFocusToken == 0) return@LaunchedEffect
        channelFocus.requestWhenReady()
    }
    // The dashboard always starts with focus on the "Stream" menu item. After Back from the
    // full-screen player, put the highlight on the channel that was playing and the focus in
    // the grid as soon as the channels are there, unless the user already left "Stream".
    LaunchedEffect(focusPlayingChannel, channels.isNotEmpty()) {
        if (!focusPlayingChannel || channels.isEmpty()) return@LaunchedEffect
        withFrameNanos { } // let the initial "Stream" focus request land first
        guideModel.focusTunedInGrid()
        if (menuFocused()) gridFocusToken += 1
        onPlayingChannelFocused()
    }
    // A closed programme dialog gives the focus back to the grid.
    val prompt = guideModel.programmePrompt
    val autoSwitchKeys by guideModel.autoSwitchKeys.collectAsState()
    var hadPrompt by remember { mutableStateOf(false) }
    LaunchedEffect(prompt == null) {
        if (prompt != null) {
            hadPrompt = true
        } else if (hadPrompt) {
            hadPrompt = false
            gridFocusToken += 1
        }
    }
    val focused = grid.focusedChannel
    val focusedCell = remember(grid, nowSec) { guideModel.grid.focused()?.second }
    val noGuideInfo = stringResource(R.string.epg_no_guide_info)
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(MiniPlayerHeight),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(16f / 9f)
                    .background(Color.Black),
            ) {
                if (showMiniPlayer && !guideModel.loadingChannels) MiniStreamPlayer(Modifier.fillMaxSize())
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                GuideDetails(
                    title = guideModel.bouquetName.ifBlank { stringResource(R.string.channels) },
                    channel = focused,
                    number = focused?.let(guideModel::numberOf) ?: 0,
                    cell = focusedCell,
                    nowSec = nowSec,
                    autoSwitch = focusedCell?.event?.let { it.programmeKey in autoSwitchKeys } == true,
                    loading = grid.loading,
                    failed = grid.failed,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                val message = guideModel.notice.takeIf { it.isNotEmpty() } ?: guideModel.status
                if (message.isNotEmpty()) {
                    Text(
                        message.asString(),
                        color = EnigmaColors.Accent,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 16.dp, top = 2.dp),
                    )
                }
            }
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (bouquetsOpen) {
                BouquetColumn(
                    bouquets = bouquets,
                    selectedReference = guideModel.selectedBouquetReference,
                    bouquetFocus = bouquetFocus,
                    settingsFocus = settingsFocus,
                    openToken = bouquetOpenToken,
                    onPreview = guideModel::previewBouquet,
                    onClose = {
                        bouquetsOpen = false
                        gridFocusToken += 1
                    },
                    onColumnFocus = { onRetreatTo(settingsFocus) },
                    modifier = Modifier.width(220.dp).fillMaxHeight(),
                )
            }
            GuideTimelineGrid(
                state = grid,
                playingReference = tuned,
                active = gridFocused,
                nowSec = nowSec,
                numberOf = guideModel::numberOf,
                picon = guideModel::picon,
                cachedPicon = guideModel::cachedPicon,
                autoSwitchKeys = autoSwitchKeys,
                recordingReferences = guideModel.recordingReferences,
                emptyLabel = { entry ->
                    noGuideInfo.takeIf { grid.eventsOf(entry).isEmpty() }
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .focusRequester(channelFocus)
                    .onFocusChanged {
                        gridFocused = it.isFocused
                        if (it.isFocused) onRetreatTo(if (bouquetsOpen) bouquetFocus else settingsFocus)
                    }
                    .onPreviewKeyEvent { event ->
                        gridKey(
                            event = event,
                            model = guideModel,
                            bouquetsOpen = bouquetsOpen,
                            onOpenBouquets = {
                                bouquetsOpen = true
                                bouquetOpenToken += 1
                            },
                            onFocusBouquets = { runCatching { bouquetFocus.requestFocus() } },
                            onMiniPlayer = onMiniPlayer,
                            onFullscreen = onFullscreen,
                        )
                    }
                    .focusable(),
            )
        }
    }
    val programmeActions = remember(guideModel) {
        GuideActions(
            onOpenChannelEpg = {},
            onChooseProgramme = { _, _ -> },
            onAutoSwitch = guideModel::toggleAutoSwitch,
            onRecord = guideModel::chooseRecord,
            onDismissProgramme = guideModel::dismissProgramme,
        )
    }
    prompt?.let { ProgrammeDialog(it, programmeActions) }
}

private val MiniPlayerHeight = 158.dp

/** Keys on the programme grid; Back is left to the dashboard (to the menu). */
private fun gridKey(
    event: KeyEvent,
    model: StreamGuideViewModel,
    bouquetsOpen: Boolean,
    onOpenBouquets: () -> Unit,
    onFocusBouquets: () -> Unit,
    onMiniPlayer: () -> Unit,
    onFullscreen: () -> Unit,
): Boolean {
    val key = event.key
    val confirm = key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter
    if (confirm) {
        // Act on release, like the buttons: a held OK must not tune and then go full screen.
        if (event.type == KeyEventType.KeyUp) model.chooseInGrid(onMiniPlayer, onFullscreen)
        return true
    }
    if (event.type != KeyEventType.KeyDown) return false
    when (key) {
        Key.DirectionUp -> model.moveGridRows(-1)
        Key.DirectionDown -> model.moveGridRows(1)
        Key.ChannelUp, Key.PageUp -> model.moveGridRows(-GRID_PAGE_ROWS)
        Key.ChannelDown, Key.PageDown -> model.moveGridRows(GRID_PAGE_ROWS)
        Key.DirectionRight -> model.moveGridTime(1)
        Key.DirectionLeft -> {
            if (model.moveGridTime(-1)) return true
            // Already on the programme on air: the bouquets (a held key does not open them).
            if (event.nativeKeyEvent.repeatCount > 0) return true
            if (bouquetsOpen) onFocusBouquets() else onOpenBouquets()
        }
        else -> return false
    }
    return true
}

private const val GRID_PAGE_ROWS = 6

@Composable
internal fun BouquetColumn(
    bouquets: List<BouquetEntry>,
    selectedReference: String,
    bouquetFocus: FocusRequester,
    settingsFocus: FocusRequester,
    openToken: Int,
    onPreview: (BouquetEntry) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    requestFocus: Boolean = true,
    onColumnFocus: () -> Unit = {},
    /** The heading; null: "Bouquets". */
    title: String? = null,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val firstFocus = remember { FocusRequester() }
    val lastFocus = remember { FocusRequester() }
    val lastIndex = bouquets.lastIndex
    val focusIndex = bouquets.indexOfFirst { it.reference == selectedReference }.let { if (it >= 0) it else 0 }
    LaunchedEffect(openToken, bouquets.size) {
        if (openToken == 0 || bouquets.isEmpty()) return@LaunchedEffect
        listState.scrollToItem(focusIndex)
        if (requestFocus) bouquetFocus.requestWhenReady()
    }
    Column(modifier.onFocusChanged { if (it.hasFocus) onColumnFocus() }) {
        Text(
            title ?: stringResource(R.string.bouquets),
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = EnigmaType.Strong,
            modifier = Modifier.padding(bottom = 4.dp, start = 8.dp),
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (bouquets.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(bouquetFocus)
                            .focusProperties { left = settingsFocus }
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionRight) return@onPreviewKeyEvent false
                                onClose()
                                true
                            }
                            .focusable(),
                    )
                }
            } else {
                itemsIndexed(bouquets, key = { index, b -> "$index:${b.reference}" }, contentType = { _, _ -> "bouquet" }) { index, bouquet ->
                    BouquetRow(
                        name = bouquet.name,
                        selected = bouquet.reference == selectedReference,
                        onClick = onClose,
                        onFocus = { onPreview(bouquet) },
                        modifier = Modifier
                            .focusRequesterIf(index == focusIndex, bouquetFocus)
                            .focusRequesterIf(index == 0, firstFocus)
                            .focusRequesterIf(index == lastIndex && lastIndex > 0, lastFocus)
                            .focusProperties { left = settingsFocus }
                            .wrapListEnds(
                                index = index,
                                lastIndex = lastIndex,
                                onWrapToFirst = { scope.launch { firstFocus.focusListRow(listState, 0) } },
                                onWrapToLast = { scope.launch { lastFocus.focusListRow(listState, lastIndex) } },
                            )
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionRight) return@onPreviewKeyEvent false
                                onClose()
                                true
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun BouquetRow(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { if (it.isFocused) onFocus() },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        colors = ButtonDefaults.colors(
            containerColor = if (selected) EnigmaColors.Selected else EnigmaColors.Canvas,
            contentColor = if (selected) EnigmaColors.Cyan else Color.White,
            focusedContainerColor = EnigmaColors.Focus,
            focusedContentColor = EnigmaColors.OnFocus,
        ),
    ) {
        Text(
            name,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun SettingsHub(
    pageFocus: FocusRequester,
    menuFocus: FocusRequester,
    focusLanguage: Boolean,
    onLanguageFocused: () -> Unit,
    onChooseLanguage: (AppLanguage) -> Unit,
    onSignalMeter: () -> Unit,
    onTestPattern: () -> Unit,
    onOscam: () -> Unit,
    onSettingsImport: () -> Unit,
    onRunSetup: () -> Unit,
    powerModel: com.enigmacast.ui.power.ReceiverPowerViewModel,
    onFormActive: (Boolean) -> Unit,
    onRetreatTo: (FocusRequester) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SettingsViewModel = hiltViewModel(),
    connection: ConnectionViewModel = hiltViewModel(),
) {
    var page by remember { mutableStateOf(if (focusLanguage) SettingPage.Appearance else SettingPage.Receivers) }
    var pageEnter by remember { mutableIntStateOf(0) }
    var pendingPage by remember { mutableStateOf<SettingPage?>(null) }
    val pageContentFocus = remember { FocusRequester() }
    val navFocus = remember { SettingPage.entries.associateWith { FocusRequester() } }
    var formActive by remember { mutableStateOf(false) }
    // Scrolling the menu stays on the current page until the row has been focused for half a second.
    LaunchedEffect(pendingPage) {
        val target = pendingPage ?: return@LaunchedEffect
        delay(500)
        page = target
    }
    /** Schedules the page behind the menu. A new row cancels the previous wait. */
    fun showPage(target: SettingPage) {
        pendingPage = if (target == page) null else target
    }
    /** OK or Right on a submenu row moves into that page's first option at once. */
    fun enterPage(target: SettingPage) {
        pendingPage = null
        page = target
        pageEnter += 1
    }
    val formFocus = remember { FocusRequester() }
    val premiumGate = hiltViewModel<com.enigmacast.ui.account.AccountViewModel>().gate
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val focusScope = androidx.compose.runtime.rememberCoroutineScope()
    Column(
        modifier.onFocusChanged { state ->
            val dialogOpen = connection.autodetectState !is AutodetectState.Hidden
            if (formActive && !state.hasFocus && !dialogOpen) {
                // Not from inside the focus change: the old node may be detaching right now.
                focusScope.launch { formFocus.requestWhenReady() }
            }
        },
    ) {
        PanelHeader(stringResource(R.string.settings_title), settings.activeReceiver()?.let { "${it.name}  ·  ${it.host}" }.orEmpty())
        Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            CompositionLocalProvider(LocalEdgeLeft provides menuFocus) {
            Column(
                modifier = Modifier
                    .width(220.dp)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .onFocusChanged { if (it.hasFocus) onRetreatTo(menuFocus) }
                    .verticalBoundary(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                SettingNav(EnigmaIcons.Lock, stringResource(R.string.settings_account), page == SettingPage.Account, navFocus.getValue(SettingPage.Account), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Account) }) { enterPage(SettingPage.Account) }
                SettingNav(Icons.Filled.Person, stringResource(R.string.settings_profiles), page == SettingPage.Profiles, navFocus.getValue(SettingPage.Profiles), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Profiles) }) { enterPage(SettingPage.Profiles) }
                SettingNav(EnigmaIcons.Sync, stringResource(R.string.settings_companion), page == SettingPage.Companion, navFocus.getValue(SettingPage.Companion), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Companion) }) { enterPage(SettingPage.Companion) }
                SettingNav(NavIconStyle.Enigma, stringResource(R.string.settings_receivers), page == SettingPage.Receivers, navFocus.getValue(SettingPage.Receivers), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Receivers) }) { enterPage(SettingPage.Receivers) }
                SettingNav(EnigmaIcons.Power, stringResource(R.string.nav_receiver), page == SettingPage.Receiver, navFocus.getValue(SettingPage.Receiver), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Receiver) }) { enterPage(SettingPage.Receiver) }
                SettingNav(Icons.Filled.PlayArrow, stringResource(R.string.settings_playback), page == SettingPage.Playback, navFocus.getValue(SettingPage.Playback), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Playback) }) { enterPage(SettingPage.Playback) }
                SettingNav(Icons.Filled.PlayArrow, stringResource(R.string.settings_cinema), page == SettingPage.Cinema, navFocus.getValue(SettingPage.Cinema), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Cinema) }) { enterPage(SettingPage.Cinema) }
                SettingNav(EnigmaIcons.Layers, stringResource(R.string.settings_viewing), page == SettingPage.Viewing, navFocus.getValue(SettingPage.Viewing), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Viewing) }) { enterPage(SettingPage.Viewing) }
                SettingNav(Icons.Filled.Settings, stringResource(R.string.settings_keys), page == SettingPage.Keys, navFocus.getValue(SettingPage.Keys), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Keys) }) { enterPage(SettingPage.Keys) }
                SettingNav(EnigmaIcons.Guide, stringResource(R.string.settings_guide_home), page == SettingPage.Guide, navFocus.getValue(SettingPage.Guide), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Guide) }) { enterPage(SettingPage.Guide) }
                SettingNav(EnigmaIcons.Sync, stringResource(R.string.settings_sync_server), page == SettingPage.SyncServer, navFocus.getValue(SettingPage.SyncServer), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.SyncServer) }) { enterPage(SettingPage.SyncServer) }
                SettingNav(NavIconStyle.Iptv, stringResource(R.string.settings_iptv), page == SettingPage.Iptv, navFocus.getValue(SettingPage.Iptv), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Iptv) }) { enterPage(SettingPage.Iptv) }
                SettingNav(Icons.Filled.Search, stringResource(R.string.settings_scrapers), page == SettingPage.Scrapers, navFocus.getValue(SettingPage.Scrapers), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Scrapers) }) { enterPage(SettingPage.Scrapers) }
                SettingNav(EnigmaIcons.Lock, stringResource(R.string.settings_lock), page == SettingPage.Lock, navFocus.getValue(SettingPage.Lock), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Lock) }) { enterPage(SettingPage.Lock) }
                SettingNav(EnigmaIcons.Bedtime, stringResource(R.string.hotel_title), page == SettingPage.Hotel, navFocus.getValue(SettingPage.Hotel), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Hotel) }) { enterPage(SettingPage.Hotel) }
                SettingNav(EnigmaIcons.Record, stringResource(R.string.settings_recordings), page == SettingPage.Recordings, navFocus.getValue(SettingPage.Recordings), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Recordings) }) { enterPage(SettingPage.Recordings) }
                SettingNav(EnigmaIcons.Palette, stringResource(R.string.settings_appearance), page == SettingPage.Appearance, navFocus.getValue(SettingPage.Appearance), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Appearance) }) { enterPage(SettingPage.Appearance) }
                SettingNav(EnigmaIcons.Lock, stringResource(R.string.settings_remote), page == SettingPage.Remote, navFocus.getValue(SettingPage.Remote), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Remote) }) { enterPage(SettingPage.Remote) }
                SettingNav(EnigmaIcons.Soccer, stringResource(R.string.settings_soccer), page == SettingPage.Soccer, navFocus.getValue(SettingPage.Soccer), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.Soccer) }) { enterPage(SettingPage.Soccer) }
                SettingNav(EnigmaIcons.Speed, stringResource(R.string.signal_meter), false, null, null, menuFocus, pageContentFocus, opensPage = false, onSelect = onSignalMeter)
                SettingNav(EnigmaIcons.Sync, stringResource(R.string.oscam), false, null, null, menuFocus, pageContentFocus, opensPage = false, onSelect = onOscam)
                SettingNav(EnigmaIcons.Layers, stringResource(R.string.settings_import), false, null, null, menuFocus, pageContentFocus, opensPage = false) {
                    if (premiumGate.require(com.enigmacast.domain.account.PremiumFeature.SETTINGS_IMPORT)) onSettingsImport()
                }
                SettingNav(Icons.Filled.Info, stringResource(R.string.settings_about), page == SettingPage.About, navFocus.getValue(SettingPage.About), pageFocus, menuFocus, pageContentFocus, opensPage = true, onFocus = { showPage(SettingPage.About) }) { enterPage(SettingPage.About) }
            }
            }
            if (page == SettingPage.Receiver) {
                // Receiver (power, details) scrolls itself, so it sits outside the page's scroll column.
                Box(Modifier.weight(1f).fillMaxHeight().verticalBoundary()) {
                    LaunchedEffect(pageEnter) {
                        if (pageEnter == 0) return@LaunchedEffect
                        pageContentFocus.requestWhenReady()
                    }
                    com.enigmacast.ui.power.ReceiverPowerPanel(
                        pageFocus = pageContentFocus,
                        menuFocus = navFocus.getValue(SettingPage.Receiver),
                        onRetreatTo = onRetreatTo,
                        viewModel = powerModel,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else
            CompositionLocalProvider(
                LocalEdgeLeft provides pageFocus,
                androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides com.enigmacast.ui.theme.MinimalBringIntoView,
            ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .onFocusChanged { if (it.hasFocus) onRetreatTo(pageFocus) }
                    .verticalBoundary(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                LaunchedEffect(pageEnter) {
                    if (pageEnter == 0) return@LaunchedEffect
                    pageContentFocus.requestWhenReady()
                }
                when (page) {
                    SettingPage.Receivers -> ReceiversSettingsPanel(
                        receivers = settings.receivers,
                        activeId = settings.activeReceiver()?.id,
                        onSelect = { id ->
                            // The same switch as the Red key; on Free it opens the Premium dialog.
                            if (id != settings.activeReceiver()?.id) viewModel.selectReceiver(id)
                        },
                        channelRefresh = viewModel.channelRefresh.collectAsState().value,
                        onRefreshChannels = viewModel::refreshChannels,
                        onDelete = viewModel::removeReceiver,
                        menuAnchor = pageFocus,
                        contentFocus = pageContentFocus,
                        onFormActive = { active ->
                            formActive = active
                            onFormActive(active)
                        },
                        formFocus = formFocus,
                    )
                    SettingPage.Receiver -> Unit
                    SettingPage.Profiles -> ProfilesSettingsPanel(pageContentFocus)
                    SettingPage.Companion -> com.enigmacast.companionbridge.ui.CompanionLinkPanel(pageContentFocus)
                    SettingPage.Account -> com.enigmacast.ui.account.AccountSettingsPanel(pageContentFocus)
                    SettingPage.Remote -> RemoteAccessSettingsPanel(contentFocus = pageContentFocus)
                    SettingPage.Cinema -> com.enigmacast.ui.cinema.CinemaSettingsPanel(
                        settings.cinema,
                        viewModel::updateCinema,
                        viewModel.playbackOwner,
                        pageContentFocus,
                    )
                    SettingPage.Playback -> PlaybackSettingsPanel(
                        settings.streamMode,
                        settings.playback.lowLatency,
                        settings.playback.autoReconnect,
                        settings.playback.hdmiPassthrough,
                        settings.playback.subtitlesEnabled,
                        settings.playback.audioDelayPcmMs,
                        settings.playback.audioDelayPassthroughMs,
                        settings.playback.recordingTarget,
                        settings.playback.recordingPreset,
                        viewModel,
                        contentFocus = pageContentFocus,
                        fastStart = settings.playback.fastStart,
                        part = PlaybackPart.STREAMING,
                        onTestPattern = onTestPattern,
                    )
                    SettingPage.Viewing -> PlaybackSettingsPanel(
                        settings.streamMode,
                        settings.playback.lowLatency,
                        settings.playback.autoReconnect,
                        settings.playback.hdmiPassthrough,
                        settings.playback.subtitlesEnabled,
                        settings.playback.audioDelayPcmMs,
                        settings.playback.audioDelayPassthroughMs,
                        settings.playback.recordingTarget,
                        settings.playback.recordingPreset,
                        viewModel,
                        contentFocus = pageContentFocus,
                        fastStart = settings.playback.fastStart,
                        part = PlaybackPart.VIEWING,
                    )
                    SettingPage.Keys -> com.enigmacast.ui.keys.RemoteKeysSettingsPanel(pageContentFocus, settings.streamMode)
                    SettingPage.Guide -> GuideHomeSettingsPanel(pageContentFocus)
                    SettingPage.SyncServer -> SyncServerSettingsPanel(pageContentFocus)
                    SettingPage.Iptv -> IptvSettingsPanel(pageContentFocus)
                    SettingPage.Lock -> LockSettingsPanel(pageContentFocus)
                    SettingPage.Hotel -> com.enigmacast.ui.hotel.HotelSettingsPanel(pageContentFocus)
                    SettingPage.Scrapers -> com.enigmacast.ui.torrent.ScraperSettingsPanel(pageContentFocus)
                    SettingPage.Recordings -> PlaybackSettingsPanel(
                        settings.streamMode,
                        settings.playback.lowLatency,
                        settings.playback.autoReconnect,
                        settings.playback.hdmiPassthrough,
                        settings.playback.subtitlesEnabled,
                        settings.playback.audioDelayPcmMs,
                        settings.playback.audioDelayPassthroughMs,
                        settings.playback.recordingTarget,
                        settings.playback.recordingPreset,
                        viewModel,
                        contentFocus = pageContentFocus,
                        fastStart = settings.playback.fastStart,
                        part = PlaybackPart.RECORDINGS,
                    )
                    SettingPage.Appearance -> {
                        LanguageSettingsPanel(focusLanguage, onLanguageFocused, onChooseLanguage, pageContentFocus)
                        GeneralSettingsPanel(settings.navigationSounds, settings.motionQuality, settings.fastMode, settings.browseLayout, viewModel, remember { FocusRequester() })
                        OsdSettingsPanel(
                            settings.osd.format,
                            settings.osd.fastPolling,
                            settings.osd.transparencyPercent,
                            settings.osdInfo,
                            viewModel,
                            contentFocus = remember { FocusRequester() },
                            skin = settings.osdSkin,
                        )
                    }
                    SettingPage.Soccer -> SoccerSettingsPanel(pageContentFocus)
                    SettingPage.About -> InfoSettingsPanel(settings, viewModel, pageContentFocus, onRunSetup)
                }
            }
            }
        }
    }
}

@Composable
private fun SettingNav(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    itemFocus: FocusRequester?,
    entryFocus: FocusRequester?,
    menuFocus: FocusRequester,
    pageContentFocus: FocusRequester,
    opensPage: Boolean,
    onFocus: () -> Unit = {},
    onSelect: () -> Unit,
) {
    NavItem(
        icon = icon,
        label = label,
        selected = selected,
        onClick = onSelect,
        onFocus = onFocus,
        // Focusing a section opens it, so every focused section was also "selected" and got the dot.
        showSelectedDot = false,
        modifier = Modifier
            .focusRequesterIf(true, itemFocus)
            .focusRequesterIf(selected && entryFocus != null, entryFocus)
            .focusProperties {
                left = menuFocus
                right = if (opensPage) pageContentFocus else FocusRequester.Cancel
            },
    )
}

@Composable
private fun PlaybackSettingsPanel(
    streamMode: StreamMode,
    fast: Boolean,
    autoReconnect: Boolean,
    hdmiPassthrough: Boolean,
    subtitlesEnabled: Boolean,
    audioDelayPcmMs: Int,
    audioDelayPassthroughMs: Int,
    recordingTarget: RecordingTarget,
    recordingPreset: TranscodePreset?,
    viewModel: SettingsViewModel,
    contentFocus: FocusRequester,
    part: PlaybackPart,
    fastStart: Boolean = false,
    remote: RemoteDisplayViewModel = hiltViewModel(),
    onTestPattern: () -> Unit = {},
) {
    val playback by remote.uiState.collectAsStateWithLifecycle()
    val passthroughActive by remote.audioPassthroughActive.collectAsStateWithLifecycle()
    // Where to record is asked per recording (box or this device); only the size of captures on this device is set here.
    if (part == PlaybackPart.RECORDINGS) SettingsCard(stringResource(R.string.record_settings)) {
        val presets = TranscodePreset.entries
        ChoiceRow(
            title = stringResource(R.string.record_size),
            description = stringResource(R.string.record_size_desc),
            options = listOf(stringResource(R.string.record_size_original)) +
                presets.map { stringResource(R.string.quality_transcoded, it.height, it.bitrateKbps / 1000f) },
            selectedIndex = presets.indexOf(recordingPreset).let { if (it < 0) 0 else it + 1 },
            onSelect = { viewModel.setRecordingPreset(presets.getOrNull(it - 1)) },
            firstOptionModifier = Modifier.focusRequester(contentFocus),
        )
    }
    if (part == PlaybackPart.VIEWING) SettingsCard(stringResource(R.string.viewing_mode)) {
        ChoiceRow(
            firstOptionModifier = Modifier.focusRequester(contentFocus),
            title = stringResource(R.string.viewing_mode_title),
            description = if (streamMode == StreamMode.OWN_TUNER) {
                stringResource(R.string.viewing_mode_own_desc)
            } else {
                stringResource(R.string.viewing_mode_follow_desc)
            },
            options = listOf(stringResource(R.string.viewing_mode_own), stringResource(R.string.viewing_mode_follow)),
            selectedIndex = if (streamMode == StreamMode.OWN_TUNER) 0 else 1,
            onSelect = { viewModel.setStreamMode(if (it == 0) StreamMode.OWN_TUNER else StreamMode.FOLLOW_RECEIVER) },
        )
    }
    if (part != PlaybackPart.STREAMING) return
    val startupLive = viewModel.settings.collectAsStateWithLifecycle().value.startupLive
    SettingsCard(stringResource(R.string.startup_live)) {
        ChoiceRow(
            firstOptionModifier = Modifier.focusRequester(contentFocus),
            title = stringResource(R.string.startup_live),
            description = stringResource(R.string.startup_live_desc),
            options = listOf(
                stringResource(R.string.startup_live_off),
                stringResource(R.string.startup_live_satellite),
                stringResource(R.string.startup_live_iptv),
            ),
            selectedIndex = when (startupLive) {
                com.enigmacast.domain.model.StartupLive.SATELLITE -> 1
                com.enigmacast.domain.model.StartupLive.IPTV -> 2
                com.enigmacast.domain.model.StartupLive.OFF -> 0
            },
            onSelect = { index ->
                viewModel.setStartupLive(
                    when (index) {
                        1 -> com.enigmacast.domain.model.StartupLive.SATELLITE
                        2 -> com.enigmacast.domain.model.StartupLive.IPTV
                        else -> com.enigmacast.domain.model.StartupLive.OFF
                    },
                )
            },
        )
    }
    val backSettings = viewModel.settings.collectAsStateWithLifecycle().value
    SettingsCard(stringResource(R.string.back_opens_menu)) {
        ToggleRow(
            title = stringResource(R.string.back_opens_menu),
            checked = backSettings.backOpensMenu,
            onCheckedChange = viewModel::setBackOpensMenu,
            description = stringResource(R.string.back_opens_menu_desc),
        )
    }
    val tvHomeSettings = viewModel.settings.collectAsStateWithLifecycle().value
    val tvHomeChannels = tvHomeSettings.tvHomeChannels
    SettingsCard(stringResource(R.string.tvhome_setting)) {
        ToggleRow(
            title = stringResource(R.string.tvhome_setting),
            checked = tvHomeChannels,
            onCheckedChange = viewModel::setTvHomeChannels,
            description = stringResource(R.string.tvhome_setting_desc),
        )
        if (tvHomeChannels) {
            ToggleRow(stringResource(R.string.tvhome_row_favorites), tvHomeSettings.tvHomeFavorites, viewModel::setTvHomeFavorites)
            ToggleRow(stringResource(R.string.tvhome_row_iptv_favorites), tvHomeSettings.tvHomeIptvFavorites, viewModel::setTvHomeIptvFavorites)
            ToggleRow(stringResource(R.string.tvhome_row_continue), tvHomeSettings.tvHomeContinue, viewModel::setTvHomeContinue)
            ToggleRow(stringResource(R.string.tvhome_row_recordings), tvHomeSettings.tvHomeRecordings, viewModel::setTvHomeRecordings)
            ValueRow(
                title = stringResource(R.string.tvhome_add_rows),
                value = "",
                onClick = viewModel::requestTvHomeRows,
                description = stringResource(R.string.tvhome_add_rows_desc),
            )
            if (viewModel.googleTv) {
                Text(
                    stringResource(R.string.tvhome_google_tv_note),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = EnigmaColors.Muted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
    SettingsCard(stringResource(R.string.picture)) {
        ChoiceRow(
            title = stringResource(R.string.buffer),
            description = if (fast) stringResource(R.string.buffer_fast_desc) else stringResource(R.string.buffer_stable_desc),
            options = listOf(stringResource(R.string.buffer_stable), stringResource(R.string.buffer_fast)),
            selectedIndex = if (fast) 1 else 0,
            onSelect = { viewModel.setLowLatency(it == 1) },
        )
        ChoiceRow(
            title = stringResource(R.string.fast_start),
            description = if (fastStart) stringResource(R.string.fast_start_on_desc) else stringResource(R.string.fast_start_off_desc),
            options = listOf(stringResource(R.string.off), stringResource(R.string.on)),
            selectedIndex = if (fastStart) 1 else 0,
            onSelect = { viewModel.setFastStart(it == 1) },
        )
        ValueRow(
            title = stringResource(R.string.test_pattern),
            description = stringResource(R.string.test_pattern_desc),
            value = stringResource(R.string.test_pattern_open),
            onClick = onTestPattern,
        )
    }
    val presenceMinutes = viewModel.settings.collectAsStateWithLifecycle().value.presenceMinutes
    val presenceChoices = com.enigmacast.domain.player.PresencePolicy.CHOICES
    val presenceOff = stringResource(R.string.off)
    val presence90 = stringResource(R.string.presence_90)
    val presence2h = stringResource(R.string.presence_2h)
    val presence3h = stringResource(R.string.presence_3h)
    val presence4h = stringResource(R.string.presence_4h)
    val watchDiaryOn = viewModel.settings.collectAsStateWithLifecycle().value.watchDiaryEnabled
    SettingsCard(stringResource(R.string.watch_diary_setting)) {
        com.enigmacast.ui.theme.ToggleRow(
            title = stringResource(R.string.watch_diary_setting),
            description = stringResource(R.string.watch_diary_setting_desc),
            checked = watchDiaryOn,
            onCheckedChange = viewModel::setWatchDiaryEnabled,
        )
    }
    SettingsCard(stringResource(R.string.presence_setting)) {
        ValueSetting(
            title = stringResource(R.string.presence_setting),
            description = stringResource(R.string.presence_setting_desc),
            options = presenceChoices.map { minutes ->
                when (minutes) {
                    90 -> presence90
                    120 -> presence2h
                    180 -> presence3h
                    240 -> presence4h
                    else -> presenceOff
                }
            },
            selectedIndex = presenceChoices.indexOf(presenceMinutes).coerceAtLeast(0),
            onSelect = { viewModel.setPresenceMinutes(presenceChoices[it]) },
        )
    }
    VideoDecoderCard(viewModel)
    StreamTypeCard()
    val touchVolume = viewModel.settings.collectAsStateWithLifecycle().value.touchVolumeEnabled
    val audioOutput = viewModel.settings.collectAsStateWithLifecycle().value.playback.audioOutput
    SettingsCard(stringResource(R.string.sound)) {
        ToggleRow(
            title = stringResource(R.string.touch_volume),
            description = stringResource(R.string.touch_volume_desc),
            checked = touchVolume,
            onCheckedChange = viewModel::setTouchVolumeEnabled,
        )
        ChoiceRow(
            title = stringResource(R.string.audio_output),
            description = when (audioOutput) {
                com.enigmacast.domain.player.AudioOutputMode.AUTO -> stringResource(R.string.audio_output_auto_desc)
                com.enigmacast.domain.player.AudioOutputMode.ON -> stringResource(R.string.audio_output_hdmi_desc)
                com.enigmacast.domain.player.AudioOutputMode.OFF -> stringResource(R.string.audio_output_stereo_desc)
            },
            options = listOf(stringResource(R.string.audio_output_auto), stringResource(R.string.hdmi), stringResource(R.string.stereo)),
            selectedIndex = audioOutput.ordinal,
            onSelect = { viewModel.setAudioOutput(com.enigmacast.domain.player.AudioOutputMode.entries[it]) },
        )
    }
    AudioSyncCard(
        pcmMs = audioDelayPcmMs,
        passthroughMs = audioDelayPassthroughMs,
        passthroughActive = passthroughActive,
        streamVisible = playback.playerState.playbackState == "READY" && playback.playerState.videoWidth > 0,
        player = { remote.player() },
        viewModel = viewModel,
    )
    SettingsCard(stringResource(R.string.subtitles)) {
        ChoiceRow(
            title = stringResource(R.string.dvb_subtitles),
            description = if (playback.subtitlesAvailable) {
                stringResource(R.string.subtitles_available_desc)
            } else {
                stringResource(R.string.subtitles_none_desc)
            },
            options = listOf(stringResource(R.string.off), stringResource(R.string.on)),
            selectedIndex = if (subtitlesEnabled) 1 else 0,
            onSelect = { viewModel.setSubtitlesEnabled(it == 1) },
        )
    }
    val fallback = viewModel.settings.collectAsStateWithLifecycle().value.tvFallback
    SettingsCard(stringResource(R.string.tv_fallback)) {
        ChoiceRow(
            title = stringResource(R.string.tv_fallback),
            description = stringResource(R.string.tv_fallback_desc),
            options = listOf(
                stringResource(R.string.off),
                stringResource(R.string.tv_fallback_sat_iptv),
                stringResource(R.string.tv_fallback_iptv_sat),
                stringResource(R.string.tv_fallback_both),
            ),
            selectedIndex = com.enigmacast.domain.model.TvFallback.entries.indexOf(fallback).coerceAtLeast(0),
            onSelect = { viewModel.setTvFallback(com.enigmacast.domain.model.TvFallback.entries[it]) },
        )
    }
    SettingsCard(stringResource(R.string.connection)) {
        ToggleRow(
            title = stringResource(R.string.auto_resume),
            description = stringResource(R.string.auto_resume_desc),
            checked = autoReconnect,
            onCheckedChange = viewModel::setAutoReconnect,
        )
    }
    val trailer = viewModel.settings.collectAsStateWithLifecycle().value.playback
    val trailerLanguages = listOf("", "en", "nl", "it", "de", "fr", "es")
    SettingsCard(stringResource(R.string.trailer_settings)) {
        ChoiceRow(
            title = stringResource(R.string.trailer_language),
            description = stringResource(R.string.trailer_language_desc),
            options = listOf(
                stringResource(R.string.trailer_language_auto),
                stringResource(R.string.trailer_lang_en),
                stringResource(R.string.trailer_lang_nl),
                stringResource(R.string.trailer_lang_it),
                stringResource(R.string.trailer_lang_de),
                stringResource(R.string.trailer_lang_fr),
                stringResource(R.string.trailer_lang_es),
            ),
            selectedIndex = trailerLanguages.indexOf(trailer.trailerLanguage).coerceAtLeast(0),
            onSelect = { viewModel.setTrailerLanguage(trailerLanguages[it]) },
        )
        ToggleRow(stringResource(R.string.trailer_fallback), trailer.trailerEnglishFallback, viewModel::setTrailerEnglishFallback)
        ToggleRow(stringResource(R.string.trailer_official_pref), trailer.trailerPreferOfficial, viewModel::setTrailerPreferOfficial)
        ToggleRow(stringResource(R.string.trailer_teasers), trailer.trailerAllowTeasers, viewModel::setTrailerAllowTeasers)
        ToggleRow(stringResource(R.string.trailer_autoplay), trailer.trailerAutoPlay, viewModel::setTrailerAutoPlay)
        ToggleRow(stringResource(R.string.trailer_fullscreen), trailer.trailerFullscreen, viewModel::setTrailerFullscreen)
    }
}

/**
 * Audio delay per output. While a stream plays, a small preview sits next to the
 * controls so the user can watch lips while stepping; each step applies at once.
 */
@Composable
private fun AudioSyncCard(
    pcmMs: Int,
    passthroughMs: Int,
    passthroughActive: Boolean?,
    streamVisible: Boolean,
    player: () -> androidx.media3.common.Player,
    viewModel: SettingsViewModel,
) {
    SettingsCard(stringResource(R.string.audio_sync)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.audio_sync_desc),
                    color = EnigmaColors.Muted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                AudioDelayRow(stringResource(R.string.stereo), pcmMs, passthroughActive == false, passthrough = false, viewModel)
                AudioDelayRow(stringResource(R.string.hdmi_passthrough), passthroughMs, passthroughActive == true, passthrough = true, viewModel)
            }
            if (streamVisible) {
                Box(
                    modifier = Modifier
                        .padding(top = 6.dp, end = 6.dp)
                        .width(240.dp)
                        .aspectRatio(16f / 9f)
                        .background(Color.Black, skinShape(8.dp)),
                ) {
                    EnigmaVideoTexture(player(), emptyList(), Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun AudioDelayRow(
    title: String,
    valueMs: Int,
    active: Boolean,
    passthrough: Boolean,
    viewModel: SettingsViewModel,
) {
    StepperRow(
        title = title,
        value = AudioSync.label(valueMs),
        description = AudioSync.describe(valueMs).asString(),
        decreaseLabel = "−${AudioSync.STEP_MS}",
        increaseLabel = "+${AudioSync.STEP_MS}",
        onDecrease = { viewModel.stepAudioDelay(passthrough, -1) },
        onIncrease = { viewModel.stepAudioDelay(passthrough, 1) },
        onReset = { viewModel.resetAudioDelay(passthrough) },
        badge = if (active) stringResource(R.string.active_now) else null,
    )
}

/**
 * App language. Choosing one recreates the screen in that language; focus then comes
 * back here, on the chosen language.
 */
@Composable
private fun LanguageSettingsPanel(
    restoreFocus: Boolean,
    onFocusRestored: () -> Unit,
    onChoose: (AppLanguage) -> Unit,
    contentFocus: FocusRequester,
) {
    val context = LocalContext.current
    val current = remember { AppLanguageStore.current(context) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(restoreFocus) {
        if (!restoreFocus) return@LaunchedEffect
        focus.requestWhenReady()
        onFocusRestored()
    }
    SettingsCard(stringResource(R.string.language_card)) {
        ChoiceRow(
            title = stringResource(R.string.language_choice),
            description = stringResource(R.string.language_desc),
            options = AppLanguage.entries.map { it.nativeName },
            selectedIndex = AppLanguage.entries.indexOf(current),
            onSelect = { onChoose(AppLanguage.entries[it]) },
            firstOptionModifier = Modifier.focusRequester(contentFocus),
            selectedOptionModifier = Modifier.focusRequester(focus),
        )
    }
}

@Composable
private fun OsdSettingsPanel(
    format: String,
    fastPolling: Boolean,
    transparencyPercent: Int,
    info: OsdInfoFields,
    viewModel: SettingsViewModel,
    contentFocus: FocusRequester,
    skin: com.enigmacast.domain.model.OsdSkinId = com.enigmacast.domain.model.OsdSkinId.STANDARD,
) {
    val osdStep = com.enigmacast.domain.osd.OsdTextSize.sanitize(
        viewModel.settings.collectAsStateWithLifecycle().value.osdTextStep,
    )
    SettingsCard(stringResource(R.string.osd_text_size)) {
        ValueSetting(
            title = stringResource(R.string.osd_text_size),
            description = stringResource(R.string.osd_text_size_desc),
            options = listOf(stringResource(R.string.osd_text_normal), stringResource(R.string.osd_text_large)),
            selectedIndex = osdStep,
            onSelect = viewModel::setOsdTextStep,
        )
        Text(
            stringResource(R.string.osd_text_preview),
            color = EnigmaColors.Text,
            fontSize = 22.sp * com.enigmacast.domain.osd.OsdTextSize.factor(osdStep),
            fontWeight = EnigmaType.Strong,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
    SettingsCard(stringResource(R.string.osd_transparency)) {
        StepperRow(
            title = stringResource(R.string.osd_transparency),
            description = stringResource(R.string.osd_transparency_desc),
            value = "$transparencyPercent%",
            decreaseLabel = "−10",
            increaseLabel = "+10",
            decreaseModifier = Modifier.focusRequester(contentFocus),
            onDecrease = { viewModel.setOsdTransparency(transparencyPercent - 10) },
            onIncrease = { viewModel.setOsdTransparency(transparencyPercent + 10) },
        )
    }
    OsdInfoSettings(info, viewModel::setOsdInfoFields)
    SettingsCard(stringResource(R.string.nav_osd_skins)) {
        Text(
            stringResource(R.string.skins_detail),
            color = EnigmaColors.Muted,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
        )
        com.enigmacast.ui.settings.SkinChooser(skin, viewModel::setSkin)
    }
    SettingsCard(stringResource(R.string.receiver_osd)) {
        ChoiceRow(
            title = stringResource(R.string.osd_format),
            description = stringResource(R.string.osd_format_desc),
            options = listOf("PNG", "JPG"),
            selectedIndex = if (format == "jpg") 1 else 0,
            onSelect = { viewModel.setOsdFormat(if (it == 1) "jpg" else "png") },
        )
        ToggleRow(
            title = stringResource(R.string.fast_refresh),
            description = stringResource(R.string.fast_refresh_desc),
            checked = fastPolling,
            onCheckedChange = viewModel::setFastPolling,
        )
    }
}

@Composable
private fun GeneralSettingsPanel(
    navigationSounds: Boolean,
    motionQuality: com.enigmacast.domain.model.MotionQuality,
    fastMode: com.enigmacast.domain.model.FastMode,
    browseLayout: com.enigmacast.domain.model.BrowseLayout,
    viewModel: SettingsViewModel,
    contentFocus: FocusRequester,
) {
    SettingsCard(stringResource(R.string.settings_interface)) {
        ToggleRow(
            title = stringResource(R.string.navigation_sounds),
            description = stringResource(R.string.navigation_sounds_desc),
            checked = navigationSounds,
            onCheckedChange = viewModel::setNavigationSounds,
            modifier = Modifier.focusRequester(contentFocus),
        )
        ChoiceRow(
            title = stringResource(R.string.motion_quality),
            description = stringResource(R.string.motion_quality_desc),
            options = listOf(stringResource(R.string.motion_premium), stringResource(R.string.motion_performance)),
            selectedIndex = if (motionQuality == com.enigmacast.domain.model.MotionQuality.PERFORMANCE) 1 else 0,
            onSelect = { index ->
                viewModel.setMotionQuality(
                    if (index == 1) com.enigmacast.domain.model.MotionQuality.PERFORMANCE
                    else com.enigmacast.domain.model.MotionQuality.PREMIUM,
                )
            },
        )
        val modes = com.enigmacast.domain.model.FastMode.entries
        ChoiceRow(
            title = stringResource(R.string.fast_mode),
            description = stringResource(R.string.fast_mode_desc),
            options = listOf(
                stringResource(R.string.fast_mode_auto),
                stringResource(R.string.fast_mode_on),
                stringResource(R.string.fast_mode_off),
            ),
            selectedIndex = modes.indexOf(fastMode),
            onSelect = { index -> viewModel.setFastMode(modes[index]) },
        )
        val layouts = com.enigmacast.domain.model.BrowseLayout.entries
        ChoiceRow(
            title = stringResource(R.string.browse_layout),
            description = stringResource(R.string.browse_layout_desc),
            options = listOf(
                stringResource(R.string.browse_layout_grid),
                stringResource(R.string.browse_layout_carousel),
            ),
            selectedIndex = layouts.indexOf(browseLayout).coerceAtLeast(0),
            onSelect = { index -> viewModel.setBrowseLayout(layouts[index]) },
        )
        val context = androidx.compose.ui.platform.LocalContext.current
        var statsOn by remember { mutableStateOf(com.enigmacast.data.telemetry.Telemetry.isEnabled(context)) }
        ToggleRow(
            title = stringResource(R.string.usage_stats),
            description = stringResource(R.string.usage_stats_desc),
            checked = statsOn,
            onCheckedChange = {
                statsOn = it
                com.enigmacast.data.telemetry.Telemetry.setEnabled(context, it)
            },
        )
    }
}

@Composable
private fun InfoSettingsPanel(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    contentFocus: FocusRequester,
    onRunSetup: () -> Unit,
) {
    SettingsCard(stringResource(R.string.setup_title)) {
        ValueRow(
            title = stringResource(R.string.setup_run_again),
            value = "",
            description = stringResource(R.string.setup_run_again_desc),
            onClick = onRunSetup,
            modifier = Modifier.focusRequester(contentFocus),
        )
    }
    SettingsCard(stringResource(R.string.app)) {
        InfoRow(stringResource(R.string.version), BuildConfig.VERSION_NAME)
        InfoRow(stringResource(R.string.build), BuildConfig.VERSION_CODE.toString())
        // The one TMDB attribution in the app (film data, posters, ratings).
        Text(
            stringResource(R.string.about_tmdb_attribution),
            color = EnigmaColors.Muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
        // Sport page art and data; full licence texts in NOTICE.md.
        Text(
            stringResource(R.string.about_sport_attribution),
            color = EnigmaColors.Muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
        // Glass skins: the bundled font (OFL) and the background photos; full texts in NOTICE.md.
        Text(
            stringResource(R.string.about_glass_attribution),
            color = EnigmaColors.Muted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
    SettingsCard(stringResource(R.string.diagnostics)) {
        ToggleRow(stringResource(R.string.debug_overlay), settings.debug.overlay, viewModel::setDebugOverlay)
        ToggleRow(stringResource(R.string.verbose_logging), settings.debug.verboseLogging, viewModel::setVerboseLogging)
        ToggleRow(stringResource(R.string.osd_border), settings.osd.debugBorders, viewModel::setDebugBorders)
    }
}

@Composable
internal fun CompactField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    kind: TvFieldKind = TvFieldKind.TEXT,
    followEdge: Boolean = false,
) {
    TvTextField(label, value, onValueChange, modifier, kind = kind, followEdge = followEdge)
}

@Composable
internal fun MiniStreamPlayer(
    modifier: Modifier = Modifier,
    viewModel: RemoteDisplayViewModel = hiltViewModel(),
    /** The source line at the bottom (badge, logo, channel, programme). */
    labels: Boolean = true,
) {
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val xtream: com.enigmacast.ui.xtream.XtreamViewModel = hiltViewModel()
    @Suppress("UNUSED_EXPRESSION") xtream.playerVersion
    val iptv = xtream.playing?.takeIf { xtream.playingLive }
    if (iptv != null) {
        // IPTV live that went on behind the dashboard (Back on its picture): the same ExoPlayer,
        // so the picture continues without a new start.
        Box(modifier) {
            com.enigmacast.ui.remote.EnigmaVideoTexture(xtream.player(), emptyList(), Modifier.fillMaxSize())
            if (labels) {
                val item = iptv.item
                // Re-read every half minute so the line follows the programme change.
                val minute by androidx.compose.runtime.produceState(System.currentTimeMillis() / 30_000) { while (true) { kotlinx.coroutines.delay(30_000); value = System.currentTimeMillis() / 30_000 } }
                val title = remember(minute, item?.id, xtream.epgOf(item?.id.orEmpty())) { xtream.playingNowTitle() }
                MiniSourceLabel(
                    badge = com.enigmacast.domain.xtream.IptvMini.IPTV,
                    iptv = true,
                    name = item?.name ?: iptv.title,
                    title = title,
                    logo = {
                        val url = item?.icon.orEmpty()
                        val bitmap by androidx.compose.runtime.produceState(xtream.cachedLogo(url), url) { if (value == null && url.isNotBlank()) value = xtream.logo(url) }
                        bitmap?.let { androidx.compose.foundation.Image(it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                    },
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
        }
        return
    }
    val radio = ui.own.channel?.takeIf {
        !ui.playerState.filePlayback && BouquetChannels.isRadioBouquet(ui.own.bouquetReference)
    }
    Box(modifier) {
        if (radio != null) {
            RadioNowPlaying(
                channel = radio,
                guide = ui.own.guide,
                streamTitle = ui.playerState.streamTitle,
                streamArtist = ui.playerState.streamArtist,
                picon = viewModel::picon,
                cachedPicon = viewModel::cachedPicon,
                compact = true,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            EnigmaVideoTexture(viewModel.player(), ui.cues, Modifier.fillMaxSize())
            val channel = ui.own.channel
            val name = (channel?.name ?: ui.currentService?.name).orEmpty()
            if (labels && name.isNotBlank() && ui.playerState.error.isNullOrBlank()) {
                MiniSourceLabel(
                    badge = com.enigmacast.domain.xtream.IptvMini.receiverBadge(viewModel.receiverName()),
                    iptv = false,
                    name = name,
                    title = ui.own.guide?.currentEvent?.title?.takeIf { it.isNotBlank() },
                    logo = {
                        if (channel != null) com.enigmacast.ui.remote.Picon(channel, viewModel::picon, viewModel::cachedPicon, Modifier.fillMaxSize(), fallbackSize = 7.sp)
                    },
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            }
        }
        val error = com.enigmacast.playback.PreviewErrorText.forError(ui.playerState.error)
        if (error != null) {
            Text(
                stringResource(error),
                color = EnigmaColors.Accent,
                fontSize = 11.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
            )
        }
    }
}

private enum class PlaybackPart { STREAMING, VIEWING, RECORDINGS }

/** Settings › Profiles: who is watching now, switch, and manage (add, edit, delete). */
@Composable
private fun ProfilesSettingsPanel(contentFocus: FocusRequester, model: com.enigmacast.ui.profile.ProfileViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val active = state.profiles.firstOrNull { it.id == state.activeId }
    SettingsCard(stringResource(R.string.settings_profiles)) {
        ValueRow(
            title = stringResource(R.string.profile_switch),
            value = active?.name.orEmpty(),
            description = stringResource(R.string.profile_switch_desc),
            onClick = { model.openPicker(false) },
            modifier = Modifier.focusRequester(contentFocus),
        )
        ValueRow(
            title = stringResource(R.string.profile_manage),
            value = state.profiles.size.toString(),
            description = stringResource(R.string.profile_manage_desc),
            onClick = { model.openPicker(true) },
        )
    }
}

/** Settings › Syncserver: install the Enigma2 sync service or take over the single admin role. */
@Composable
private fun SyncServerSettingsPanel(contentFocus: FocusRequester) {
    Column(Modifier.focusRequester(contentFocus).focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        com.enigmacast.ui.home.SyncServerCard()
        com.enigmacast.ui.home.GoogleDriveSyncCard()
    }
}

/** Settings › Guide & Home: Home country, Home bouquets, TMDB key, and data sync. */
@Composable
private fun GuideHomeSettingsPanel(contentFocus: FocusRequester) {
    Column(Modifier.focusRequester(contentFocus).focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        com.enigmacast.ui.home.HomeFilmSettingsCard()
        com.enigmacast.ui.home.DataSyncSettingsCard()
    }
}

/** Settings › Lock: PIN for Settings (on asks a new PIN twice, off and change ask the current one). */
@Composable
private fun LockSettingsPanel(contentFocus: FocusRequester) {
    val model: com.enigmacast.ui.security.SettingsLockViewModel = hiltViewModel()
    val enabled by model.lock.enabled.collectAsState()
    Column(Modifier.focusRequester(contentFocus).focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        com.enigmacast.ui.theme.SettingsCard(stringResource(R.string.settings_lock)) {
            com.enigmacast.ui.theme.ToggleRow(
                title = stringResource(R.string.pin_lock_toggle),
                description = stringResource(R.string.pin_lock_desc),
                checked = enabled,
                onCheckedChange = { on -> model.start(if (on) com.enigmacast.ui.security.PinStep.NEW else com.enigmacast.ui.security.PinStep.CURRENT_TO_DISABLE) },
            )
            if (enabled) com.enigmacast.ui.theme.ValueRow(
                title = stringResource(R.string.pin_change),
                value = "••••",
                onClick = { model.start(com.enigmacast.ui.security.PinStep.CURRENT_TO_CHANGE) },
            )
        }
    }
    if (model.step != null) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = model::cancel,
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            com.enigmacast.ui.theme.NavigationSoundsForWindow()
            com.enigmacast.ui.security.PinFlow(model) { runCatching { contentFocus.requestFocus() } }
        }
    }
}

/** Settings › IPTV: source (XStreamity / playlist), M3U or Xtream login, Save & load, status. */
@Composable
private fun IptvSettingsPanel(contentFocus: FocusRequester) {
    Column(Modifier.focusRequester(contentFocus).focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        com.enigmacast.ui.xtream.IptvSettingsCard()
    }
}

@Composable
private fun SoccerSettingsPanel(contentFocus: FocusRequester) {
    Column(Modifier.focusRequester(contentFocus).focusGroup()) {
        com.enigmacast.ui.soccer.SoccerSettingsCard()
    }
}

/**
 * Up on the first option (or Down on the last) of a settings column stays there. Without it
 * the focus search left the column for the main menu, where nothing showed it. Left and Right
 * still leave the column as before.
 */
private fun Modifier.verticalBoundary(): Modifier = this
    .focusProperties {
        onExit = {
            if (requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Up ||
                requestedFocusDirection == androidx.compose.ui.focus.FocusDirection.Down
            ) cancelFocusChange()
        }
    }
    .focusGroup()

@Composable
private fun VideoDecoderCard(viewModel: SettingsViewModel) {
    val all by viewModel.settings.collectAsStateWithLifecycle()
    val decoder = all.playback.videoDecoder
    val compat = all.playback.videoCompatibility
    SettingsCard(stringResource(R.string.video_decoder_card)) {
        val decoders = com.enigmacast.domain.model.VideoDecoderMode.entries
        ChoiceRow(
            title = stringResource(R.string.video_decoder),
            description = stringResource(R.string.video_decoder_desc),
            options = listOf(
                stringResource(R.string.video_decoder_auto),
                stringResource(R.string.video_decoder_hardware),
                stringResource(R.string.video_decoder_software),
            ),
            selectedIndex = decoders.indexOf(decoder),
            onSelect = { viewModel.setVideoDecoder(decoders[it]) },
        )
        val modes = com.enigmacast.domain.model.VideoCompatibility.entries
        ChoiceRow(
            title = stringResource(R.string.video_compat),
            description = stringResource(
                if (com.enigmacast.playback.VideoQuirks.thisDevice) R.string.video_compat_desc_detected else R.string.video_compat_desc,
            ),
            options = listOf(
                stringResource(R.string.video_compat_auto),
                stringResource(R.string.video_compat_on),
                stringResource(R.string.video_compat_off),
            ),
            selectedIndex = modes.indexOf(compat),
            onSelect = { viewModel.setVideoCompatibility(modes[it]) },
        )
        val afrModes = com.enigmacast.domain.model.AutoFrameRateMode.entries
        ChoiceRow(
            title = stringResource(R.string.afr),
            description = stringResource(R.string.afr_desc),
            options = listOf(
                stringResource(R.string.afr_off),
                stringResource(R.string.afr_start),
                stringResource(R.string.afr_always),
            ),
            selectedIndex = afrModes.indexOf(all.playback.autoFrameRate),
            onSelect = { viewModel.setAutoFrameRate(afrModes[it]) },
        )
        ToggleRow(
            title = stringResource(R.string.playback_info),
            description = stringResource(R.string.playback_info_desc),
            checked = all.playback.torrentDiagnostics,
            onCheckedChange = viewModel::setTorrentDiagnostics,
        )
        ToggleRow(
            title = stringResource(R.string.tunneled_playback),
            description = stringResource(R.string.tunneled_playback_desc),
            checked = all.playback.tunneledPlayback,
            onCheckedChange = viewModel::setTunneledPlayback,
        )
    }
}

/**
 * The mini player's source line: a badge (IPTV, or the receiver's name for Enigma2), the
 * channel logo, the channel and what is on air. Small, over a dark fade at the bottom.
 */
@Composable
private fun MiniSourceLabel(
    badge: String,
    iptv: Boolean,
    name: String,
    title: String?,
    logo: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
            .padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            badge,
            color = Color.Black,
            fontSize = 9.sp,
            fontWeight = EnigmaType.Strong,
            maxLines = 1,
            modifier = Modifier
                .background(if (iptv) EnigmaColors.Accent else EnigmaColors.Cyan, androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
        Box(Modifier.padding(start = 5.dp).width(24.dp).height(15.dp), contentAlignment = Alignment.Center) { logo() }
        Column(Modifier.padding(start = 5.dp).weight(1f)) {
            Text(name, color = EnigmaColors.Text, fontSize = 10.sp, fontWeight = EnigmaType.Strong, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (title != null) Text(title, color = EnigmaColors.Muted, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The receiver did not answer before the first channel load: say so plainly instead of a stuck
 * loading bar. Retry, open the receiver setup (address), or carry on with IPTV.
 */
@Composable
private fun ReceiverUnreachableDialog(
    host: String,
    port: Int,
    onRetry: () -> Unit,
    onSetup: () -> Unit,
    onIptv: () -> Unit,
    onClose: () -> Unit,
) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        val first = remember { androidx.compose.ui.focus.FocusRequester() }
        Column(
            Modifier
                .widthIn(min = 420.dp, max = 620.dp)
                .background(com.enigmacast.ui.theme.EnigmaColors.Card, com.enigmacast.ui.theme.skinShape(16.dp))
                .padding(24.dp)
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.receiver_unreachable_title), color = com.enigmacast.ui.theme.EnigmaColors.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.receiver_unreachable_message, "$host:$port"),
                color = com.enigmacast.ui.theme.EnigmaColors.Muted,
                fontSize = 15.sp,
                lineHeight = 21.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.enigmacast.ui.theme.TvButton(stringResource(R.string.receiver_unreachable_retry), onRetry, modifier = Modifier.focusRequester(first))
                com.enigmacast.ui.theme.TvButton(stringResource(R.string.receiver_unreachable_setup), onSetup)
                com.enigmacast.ui.theme.TvButton(stringResource(R.string.receiver_unreachable_iptv), onIptv)
                com.enigmacast.ui.theme.TvButton(stringResource(R.string.close), onClose)
            }
        }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(50)
            runCatching { first.requestFocus() }
        }
    }
}
