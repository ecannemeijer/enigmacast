package com.enigmacast.ui.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.runtime.collectAsState
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.enigmacast.BuildConfig
import com.enigmacast.R
import com.enigmacast.domain.account.PremiumFeature
import com.enigmacast.domain.player.LiveBack
import com.enigmacast.domain.xtream.XtreamSection
import com.enigmacast.ui.AppViewModel
import com.enigmacast.ui.components.EnigmaCastLogo
import com.enigmacast.ui.components.EnigmaNavigationDrawer
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.NavIconMotion
import com.enigmacast.ui.theme.NavIconStyle
import com.enigmacast.ui.theme.NavItem
import com.enigmacast.ui.theme.requestWhenReady
import com.enigmacast.util.asString

/**
 * The left navigation menu shown over full-screen live TV (Settings › Playback & streaming ›
 * Back opens menu). The player underneath is not touched: closing the menu leaves the channel playing.
 */
internal object LiveMenuOverlay {
    enum class Source { SATELLITE, IPTV }

    var source by mutableStateOf<Source?>(null)
        private set
    val isOpen: Boolean get() = source != null

    /** Changes whenever the menu opens; a Back press that opened it must not later return to satellite TV. */
    var generation = 0
        private set

    /** Dashboard page chosen in the overlay, until the dashboard has opened it. */
    var target by mutableStateOf<DashSection?>(null)
        private set

    /** Satellite live was chosen; the dashboard starts it the way its own menu does. */
    var openSatelliteLive = false

    private var restore: (() -> Unit)? = null
    private var leave: (() -> Unit)? = null

    fun open(source: Source, enabled: Boolean, restoreFocus: () -> Unit = {}, leavePlayer: () -> Unit = {}): Boolean {
        if (!LiveBack.opensMenu(enabled, com.enigmacast.domain.hotel.HotelRuntime.active)) return false
        restore = restoreFocus
        leave = leavePlayer
        generation++
        this.source = source
        return true
    }

    /** Back to the live picture. */
    fun dismiss() {
        if (source == null) return
        val back = restore
        clear()
        back?.invoke()
    }

    fun clear() {
        source = null
        restore = null
        leave = null
    }

    /** Leaves the live player for a menu destination. */
    fun navigate(then: () -> Unit) {
        val going = leave
        clear()
        going?.invoke()
        then()
    }

    fun openDashboard(app: AppViewModel, section: DashSection) {
        navigate {
            target = section
            app.showDashboardFromMenu()
        }
    }

    fun consumed() {
        target = null
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun LiveMenuOverlayHost(app: AppViewModel, source: LiveMenuOverlay.Source) {
    val accountModel: com.enigmacast.ui.account.AccountViewModel = hiltViewModel()
    accountModel.account.collectAsState().value
    val premium = accountModel.gate.isUnlocked()
    val xtreamModel: com.enigmacast.ui.xtream.XtreamViewModel = hiltViewModel()
    val xtreamAvailable = xtreamModel.detection.collectAsState().value?.available == true
    val settingsModel: com.enigmacast.ui.settings.SettingsViewModel = hiltViewModel()
    val settings by settingsModel.settings.collectAsStateWithLifecycle()
    val hasReceiver = settings.receivers.isNotEmpty()
    val scraperModel: com.enigmacast.ui.torrent.ScraperSettingsViewModel = hiltViewModel()
    val scraperStatus by scraperModel.status.collectAsStateWithLifecycle()
    val torrentAvailable = scraperStatus is com.enigmacast.data.torrent.ScraperStatus.Valid
    val profileModel: com.enigmacast.ui.profile.ProfileViewModel = hiltViewModel()
    val context = LocalContext.current
    val tabMemory = remember { DashTabMemory(context) }

    var flyout by remember { mutableStateOf<DashGroup?>(null) }
    var focused by remember { mutableStateOf<String?>(null) }
    var hasFocus by remember { mutableStateOf(false) }
    var lostFocus by remember { mutableIntStateOf(0) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun req(id: String): FocusRequester = requesters.getOrPut(id) { FocusRequester() }

    val tvEntries = DashGroups.tabs(DashGroup.TV)
    val iptvEntries: List<Any> = listOf(XtreamSection.LIVE, DashSection.IptvGuide, XtreamSection.MOVIES, XtreamSection.SERIES)
    val order = buildList {
        add("profile")
        add("home")
        if (hasReceiver) {
            add("tv")
            if (flyout == DashGroup.TV) tvEntries.indices.forEach { add("tv$it") }
        }
        if (xtreamAvailable) {
            add("iptv")
            if (flyout == DashGroup.IPTV) iptvEntries.indices.forEach { add("iptv$it") }
        }
        if (torrentAvailable) add("torrent")
        add("sport")
        add("radio")
        add("search")
        add("items")
        add("settings")
    }
    val initial = when {
        source == LiveMenuOverlay.Source.SATELLITE && hasReceiver -> "tv"
        source == LiveMenuOverlay.Source.IPTV && xtreamAvailable -> "iptv"
        else -> "home"
    }

    // Predictive Back (Android 13+) goes to the Back dispatcher instead of a key release.
    // Registered after the player's own handlers, so it closes this menu first.
    androidx.activity.compose.BackHandler { LiveMenuOverlay.dismiss() }

    LaunchedEffect(Unit) {
        req(initial).requestWhenReady(attempts = 30)
    }
    LaunchedEffect(lostFocus) {
        if (lostFocus == 0) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }
        androidx.compose.runtime.withFrameNanos { }
        if (!hasFocus && LiveMenuOverlay.isOpen && !profileModel.menuOpen) {
            val id = focused?.takeIf { it in order } ?: initial
            req(id).requestWhenReady()
        }
    }

    fun locked(target: DashSection): PremiumFeature? = if (premium) null else when (target) {
        DashSection.Guide -> PremiumFeature.EPG
        DashSection.Movies -> PremiumFeature.MOVIES
        DashSection.Series -> PremiumFeature.SERIES
        DashSection.Soccer -> PremiumFeature.SOCCER
        DashSection.Torrent -> PremiumFeature.TORRENT
        DashSection.IptvGuide -> PremiumFeature.XTREAM
        else -> null
    }
    fun go(target: DashSection) {
        val lock = locked(target)
        if (lock != null) {
            accountModel.gate.require(lock)
        } else {
            LiveMenuOverlay.openDashboard(app, target)
        }
    }
    fun track(id: String): Modifier = Modifier
        .focusRequester(req(id))
        .onFocusChanged { if (it.isFocused) focused = id }

    Box(
        Modifier
            .fillMaxSize()
            .zIndex(5f)
            .background(Brush.horizontalGradient(0f to Color.Black.copy(alpha = .35f), .45f to Color.Transparent, 1f to Color.Transparent))
            .pointerInput(Unit) { detectTapGestures { LiveMenuOverlay.dismiss() } },
    ) {
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .pointerInput(Unit) { detectTapGestures { } }
                .onFocusChanged {
                    val now = it.hasFocus
                    if (hasFocus && !now) lostFocus++
                    hasFocus = now
                }
                .onPreviewKeyEvent { e ->
                    val code = e.nativeKeyEvent.keyCode
                    val up = code == android.view.KeyEvent.KEYCODE_DPAD_UP
                    val down = code == android.view.KeyEvent.KEYCODE_DPAD_DOWN
                    val left = code == android.view.KeyEvent.KEYCODE_DPAD_LEFT
                    when {
                        up || down -> {
                            if (e.type == KeyEventType.KeyDown) {
                                val at = order.indexOf(focused)
                                val next = when {
                                    at < 0 -> initial
                                    up -> order.getOrElse(at - 1) { order[at] }
                                    else -> order.getOrElse(at + 1) { order[at] }
                                }
                                runCatching { req(next).requestFocus() }
                            }
                            true
                        }
                        left -> {
                            if (e.type == KeyEventType.KeyDown) {
                                val inTv = focused?.matches(Regex("tv\\d+")) == true
                                val inIptv = focused?.matches(Regex("iptv\\d+")) == true
                                if (inTv || inIptv) {
                                    val parent = if (inTv) "tv" else "iptv"
                                    runCatching { req(parent).requestFocus() }
                                    flyout = null
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusProperties {
                    onExit = {
                        if (requestedFocusDirection != FocusDirection.Enter) cancelFocusChange()
                    }
                }
                .focusGroup(),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = .55f), Color.Black.copy(alpha = .55f)))),
            ) {
                EnigmaNavigationDrawer(expanded = true, scrollable = true) {
                    EnigmaCastLogo(expanded = true)
                    com.enigmacast.ui.profile.ProfileChip(profileModel, true, track("profile"))

                    @Composable
                    fun item(
                        id: String,
                        icon: ImageVector,
                        label: Int,
                        selected: Boolean = false,
                        lock: Boolean = false,
                        subtitle: String? = null,
                        motion: NavIconMotion = NavIconMotion.NONE,
                        onClick: () -> Unit,
                    ) {
                        NavItem(
                            icon = icon,
                            label = stringResource(label),
                            subtitle = subtitle,
                            selected = selected,
                            showLabel = true,
                            locked = lock,
                            iconMotion = motion,
                            modifier = track(id),
                            onClick = onClick,
                        )
                    }

                    item("home", NavIconStyle.Home, R.string.nav_home) { go(DashSection.Home) }
                    if (hasReceiver) {
                        item(
                            "tv", NavIconStyle.Enigma, R.string.nav_tv,
                            selected = source == LiveMenuOverlay.Source.SATELLITE,
                        ) {
                            if (flyout == DashGroup.TV) runCatching { req("tv0").requestFocus() }
                            else flyout = DashGroup.TV
                        }
                        if (flyout == DashGroup.TV) {
                            DashFlyout(
                                entries = tvEntries.map { DashFlyoutEntry(it, stringResource(DashGroups.label(it)), locked(it) != null) },
                                active = if (source == LiveMenuOverlay.Source.SATELLITE) DashSection.Stream else null,
                                entryFocus = req("tv0"),
                                upTo = req("tv"),
                                downTo = if (xtreamAvailable) req("iptv") else req("sport"),
                                onClose = { runCatching { req("tv").requestFocus() }; flyout = null },
                                onChoose = { entry ->
                                    when (entry.id) {
                                        DashSection.Stream -> {
                                            if (source == LiveMenuOverlay.Source.SATELLITE) {
                                                LiveMenuOverlay.dismiss()
                                            } else {
                                                flyout = null
                                                LiveMenuOverlay.openSatelliteLive = true
                                                LiveMenuOverlay.openDashboard(app, DashSection.Stream)
                                            }
                                        }
                                        else -> go(entry.id)
                                    }
                                },
                                rowModifier = { track("tv$it") },
                            )
                        }
                    }
                    if (xtreamAvailable) {
                        item(
                            "iptv", NavIconStyle.Iptv, R.string.nav_iptv,
                            selected = source == LiveMenuOverlay.Source.IPTV,
                            lock = !premium,
                        ) {
                            if (accountModel.gate.require(PremiumFeature.XTREAM)) {
                                if (flyout == DashGroup.IPTV) runCatching { req("iptv0").requestFocus() }
                                else flyout = DashGroup.IPTV
                            }
                        }
                        if (flyout == DashGroup.IPTV) {
                            DashFlyout(
                                entries = iptvEntries.map { id ->
                                    val label = if (id is XtreamSection) xtreamSectionLabel(id) else R.string.nav_guide
                                    DashFlyoutEntry(id, stringResource(label), !premium)
                                },
                                active = if (source == LiveMenuOverlay.Source.IPTV) XtreamSection.LIVE else null,
                                entryFocus = req("iptv0"),
                                upTo = req("iptv"),
                                downTo = if (torrentAvailable) req("torrent") else req("sport"),
                                onClose = { runCatching { req("iptv").requestFocus() }; flyout = null },
                                onChoose = { entry ->
                                    if (accountModel.gate.require(PremiumFeature.XTREAM)) {
                                        when (entry.id) {
                                            DashSection.IptvGuide -> go(DashSection.IptvGuide)
                                            XtreamSection.MOVIES -> go(DashSection.IptvMovies)
                                            XtreamSection.SERIES -> go(DashSection.IptvSeries)
                                            XtreamSection.LIVE -> {
                                                if (source == LiveMenuOverlay.Source.IPTV) {
                                                    LiveMenuOverlay.dismiss()
                                                } else {
                                                    LiveMenuOverlay.navigate {
                                                        xtreamModel.requestSection(XtreamSection.LIVE)
                                                        app.openXtream()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                },
                                rowModifier = { track("iptv$it") },
                            )
                        }
                    }
                    if (torrentAvailable) item("torrent", NavIconStyle.Torrent, R.string.nav_torrent, lock = locked(DashSection.Torrent) != null) { go(DashSection.Torrent) }
                    item("sport", NavIconStyle.Sport, R.string.nav_sport, lock = locked(DashSection.Soccer) != null) { go(DashSection.Soccer) }
                    item("radio", NavIconStyle.Radio, R.string.nav_radio) { go(DashSection.WebRadio) }
                    item("search", NavIconStyle.Search, R.string.nav_search) { go(DashSection.Search) }
                    item("items", NavIconStyle.MyItems, R.string.nav_my_items) { go(DashSection.MyItems) }
                    Spacer(Modifier.height(12.dp))
                    item("settings", NavIconStyle.Settings, R.string.nav_settings) { go(DashSection.Settings) }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${BuildConfig.VERSION_NAME}  ·  build ${BuildConfig.VERSION_CODE}",
                        color = EnigmaColors.Subtle,
                        fontSize = 11.sp,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 8.dp, bottom = 4.dp),
                    )
                }
            }
        }
    }
    if (profileModel.menuOpen) {
        val powerModel: com.enigmacast.ui.power.ReceiverPowerViewModel = hiltViewModel()
        val standby = powerModel.powerState == com.enigmacast.domain.power.ReceiverPowerState.STANDBY
        com.enigmacast.ui.profile.ProfileMenu(
            profileModel,
            powerLabel = stringResource(R.string.profile_receiver_state, powerModel.stateLabel.asString()),
            powerAction = stringResource(if (standby) R.string.profile_receiver_wake else R.string.profile_receiver_standby),
            onPower = { powerModel.request(if (standby) com.enigmacast.domain.model.PowerAction.WAKE_UP else com.enigmacast.domain.model.PowerAction.STANDBY) },
        )
    }
}
