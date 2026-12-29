package com.enigmacast.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.enigmacast.BuildConfig
import com.enigmacast.R
import com.enigmacast.data.network.WireGuardTunnel
import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.domain.model.MotionQuality
import com.enigmacast.domain.model.StartupLive
import com.enigmacast.domain.reminder.Reminder
import com.enigmacast.domain.reminder.ReminderNotice
import com.enigmacast.live.AutoSwitcher
import com.enigmacast.live.OwnTunerSession
import com.enigmacast.live.ReminderScheduler
import com.enigmacast.playback.AppSleepTimer
import com.enigmacast.playback.LivePlaybackController
import com.enigmacast.playback.SleepEvent
import com.enigmacast.update.AppUpdateClient
import com.enigmacast.update.RemoteRelease
import com.enigmacast.util.EnigmaLog
import com.enigmacast.util.UiText
import com.enigmacast.util.uiMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

data class UpdatePrompt(
    val release: RemoteRelease,
    val progress: Int? = null,
    val message: UiText? = null,
    /** The APK is downloaded and handed to the installer; Update stays off. */
    val installing: Boolean = false,
)

@HiltViewModel
class AppViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val profiles: com.enigmacast.data.profile.ProfileStore,
    private val updates: AppUpdateClient,
    private val playback: LivePlaybackController,
    private val ownTuner: OwnTunerSession,
    private val playbackLifecycle: com.enigmacast.live.PlaybackLifecycle,
    private val playbackOwner: com.enigmacast.playback.PlaybackOwner,
    private val sleepTimer: AppSleepTimer,
    private val presence: com.enigmacast.playback.PresenceWatch,
    private val tunnel: WireGuardTunnel,
    private val reminders: ReminderScheduler,
    private val autoSwitcher: AutoSwitcher,
    private val recordings: com.enigmacast.live.RecordingBook,
    private val account: com.enigmacast.data.account.AccountRepository,
    private val channelSwitch: com.enigmacast.data.channel.ChannelSwitchBus,
    private val hotel: com.enigmacast.data.hotel.HotelStore,
    private val hotelCleanup: com.enigmacast.data.hotel.HotelCleanup,
    private val premiumGate: com.enigmacast.live.PremiumGate,
    @Suppress("unused") sleepVolumeFade: com.enigmacast.playback.SleepVolumeFade,
    @Suppress("unused") watchDiaryRecorder: com.enigmacast.live.WatchDiaryRecorder,
) : ViewModel() {
    private var rawScreen by mutableStateOf(AppScreen.Loading)

    /** Hotel mode: every screen change goes through [forHotel], so guests stay on live TV and the hotel menu. */
    var screen: AppScreen
        get() = rawScreen
        private set(value) {
            rawScreen = value.forHotel(com.enigmacast.domain.hotel.HotelRuntime.config)
        }

    /** Hotel mode is on (the shell hides Home, the profile picker and every setting but the hotel PIN). */
    val hotelMode: StateFlow<Boolean> = hotel.config.map { it.enabled }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, hotel.current.enabled)

    /** The welcome screen is up (hotel mode, at start). */
    var hotelWelcome by mutableStateOf(false)
        private set
    /** Set by the activity: opens the IPTV page on live TV (the remembered or start channel). */
    var onHotelIptvLive: (() -> Unit)? = null

    init {
        // Equivalent channel: the target player consumes the request; the shell switches screen.
        viewModelScope.launch {
            channelSwitch.events.collect { request ->
                when (request) {
                    is com.enigmacast.domain.channel.ChannelSwitchRequest.Enigma -> screen = AppScreen.Remote
                    is com.enigmacast.domain.channel.ChannelSwitchRequest.Iptv -> screen = AppScreen.Xtream
                }
            }
        }
        // Settings › Appearance › GUI skins: repaints every screen and the OSD right away.
        viewModelScope.launch {
            settingsRepository.settings.map { it.osdSkin }.distinctUntilChanged()
                .collect { com.enigmacast.ui.theme.ActiveSkin.apply(it) }
        }
        // Hotel mode turned on or off (by the owner, in Settings): the app follows right away.
        viewModelScope.launch {
            hotel.config.map { it.enabled }.distinctUntilChanged().drop(1).collect { on ->
                if (on) startHotel(welcome = false) else leaveHotel()
            }
        }
        // A finished cleanup (by hand or daily): back to the start channel.
        viewModelScope.launch {
            com.enigmacast.domain.hotel.HotelRuntime.cleanups.drop(1).collect {
                if (hotel.current.enabled && !hotelWelcome && screen != AppScreen.Loading) startHotelLive()
            }
        }
    }

    /** Settings › General › Navigation sounds, applied to every app window. */
    val navigationSounds: StateFlow<Boolean> = settingsRepository.settings
        .map { it.navigationSounds }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** Settings › General › Motion. Premium unless the user picks Performance. */
    val motionQuality: StateFlow<MotionQuality> = settingsRepository.settings
        .map { it.motionQuality }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, MotionQuality.PREMIUM)
    /** Settings › General › Fast mode. */
    val fastMode: StateFlow<com.enigmacast.domain.model.FastMode> = settingsRepository.settings
        .map { it.fastMode }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, com.enigmacast.domain.model.FastMode.AUTO)
    var streamRunning by mutableStateOf(false)
        private set
    var updatePrompt by mutableStateOf<UpdatePrompt?>(null)
        private set
    var onDashboardBack: (() -> Boolean)? = null
    var requestFinish: (() -> Unit)? = null

    /** Back would leave the app; the activity asks before closing. */
    var exitPrompt by mutableStateOf(false)
    /** Playback has been quiet long enough to ask. Off, and hotel mode, leave this false. */
    var presencePrompt by mutableStateOf(false)
        private set
    private var downloadJob: Job? = null

    /** The AutoSwitch countdown on screen, if any. */
    val reminderNotice: StateFlow<ReminderNotice?> = reminders.notice

    /** A short AutoSwitch problem message (the receiver would not zap). */
    var reminderMessage by mutableStateOf<UiText?>(null)
        private set
    private var reminderMessageJob: Job? = null

    private var returnScreen = AppScreen.Connection
    private var decided = false

    // Above the init block below: viewModelScope runs on Main.immediate, so the start update check
    // runs inside the constructor and needs these already set (they were declared after it: NPE on start).
    private val updateCheckLock = kotlinx.coroutines.sync.Mutex()
    private var lastUpdateCheckAt: Long? = null
    private var dismissedUpdateVersion: Int? = null
    private var dismissedUpdateAt: Long? = null

    init {
        playback.allowPlayback()
        watchSleepTimer()
        viewModelScope.launch { presence.asking.collect { presencePrompt = it } }
        viewModelScope.launch { recordings.ensureArmed() }
        viewModelScope.launch {
            reminders.switches.collect { if (!hotel.current.enabled) autoSwitch(it) }
        }
        viewModelScope.launch {
            runCatching { settingsRepository.migrateSecrets() }
                .onFailure { EnigmaLog.service("secret migration failed: ${it.javaClass.simpleName}") }
            runCatching { settingsRepository.migrateChannelMemory() }
                .onFailure { EnigmaLog.service("channel memory migration failed: ${it.javaClass.simpleName}") }
            runCatching { settingsRepository.migrateSkinDefault() }
                .onFailure { EnigmaLog.service("skin default migration failed: ${it.javaClass.simpleName}") }
        }
        viewModelScope.launch {
            val settings = settingsRepository.current()
            if (!decided && hotel.current.enabled) {
                startHotel(welcome = true)
                return@launch
            }
            if (!decided) {
                decided = true
                val receiver = settings.activeReceiver()
                screen = when (com.enigmacast.domain.setup.SetupStep.startScreen(settings.receivers.size, settings.setupCompleted)) {
                    com.enigmacast.domain.setup.Start.DASHBOARD -> AppScreen.Dashboard
                    com.enigmacast.domain.setup.Start.SETUP -> AppScreen.Setup
                    com.enigmacast.domain.setup.Start.CONNECTION -> AppScreen.Connection
                }
                val waitForProfile = profiles.holdLiveStart
                if (receiver != null && !waitForProfile) streamRunning = true
                if (screen == AppScreen.Dashboard) {
                    if (waitForProfile) {
                        viewModelScope.launch {
                            profiles.entered.first()
                            val latest = settingsRepository.current()
                            if (latest.activeReceiver() != null) streamRunning = true
                            applyStartupLive(latest)
                        }
                    } else {
                        applyStartupLive(settings)
                    }
                }
            }
        }
        // Plan check: on start, then every few hours while the app runs. Without network the
        // cached plan stays valid for Entitlements.OFFLINE_GRACE_MS.
        viewModelScope.launch {
            runCatching { account.refresh() }
            while (true) {
                delay(com.enigmacast.domain.account.Entitlements.REFRESH_INTERVAL_MS)
                runCatching { account.refresh() }
            }
        }
        // Update check: at start and every few hours here, and when the app comes back to the
        // front (onForeground); on a TV the process lives for days.
        viewModelScope.launch {
            checkForUpdate(com.enigmacast.update.UpdateCheckPolicy.Reason.START)
            while (true) {
                delay(com.enigmacast.update.UpdateCheckPolicy.PERIODIC_MS)
                checkForUpdate(com.enigmacast.update.UpdateCheckPolicy.Reason.PERIODIC)
            }
        }
    }

    /** The app came to the front: look for a new release (at most once per half hour). */
    fun onForeground() {
        viewModelScope.launch { checkForUpdate(com.enigmacast.update.UpdateCheckPolicy.Reason.FOREGROUND) }
    }

    private fun updateBusy(): Boolean =
        downloadJob?.isActive == true || updatePrompt?.installing == true || updatePrompt?.progress != null

    private fun promptAllowed(remote: RemoteRelease): Boolean = com.enigmacast.update.UpdateCheckPolicy.shouldPrompt(
        localVersionCode = BuildConfig.VERSION_CODE,
        remoteVersionCode = remote.versionCode,
        // Hotel mode: never an update dialog in front of a guest (the owner updates with hotel mode off).
        hotelMode = hotel.current.enabled,
        promptShowing = updatePrompt != null,
        busy = updateBusy(),
        dismissedVersion = dismissedUpdateVersion,
        dismissedAt = dismissedUpdateAt,
        nowMs = android.os.SystemClock.elapsedRealtime(),
    )

    /** One check at a time; a check that is still running (or waiting for setup) makes the next one skip. */
    private suspend fun checkForUpdate(reason: com.enigmacast.update.UpdateCheckPolicy.Reason) {
        if (!updateCheckLock.tryLock()) return
        try {
            val now = android.os.SystemClock.elapsedRealtime()
            if (!com.enigmacast.update.UpdateCheckPolicy.shouldCheck(reason, now, lastUpdateCheckAt)) return
            lastUpdateCheckAt = now
            val remote = runCatching { updates.check() }.getOrElse { error ->
                if (error is CancellationException) throw error
                EnigmaLog.connection("update check failed: ${error.javaClass.simpleName}")
                null
            } ?: return
            if (!promptAllowed(remote)) return
            // Never over the first-run wizard: wait until setup is behind the viewer.
            kotlinx.coroutines.flow.combine(
                androidx.compose.runtime.snapshotFlow { screen },
                settingsRepository.settings,
            ) { current, settings ->
                com.enigmacast.domain.setup.SetupStep.allowsUpdatePrompt(
                    receiverCount = settings.receivers.size,
                    completed = settings.setupCompleted,
                    onSetupScreen = current == AppScreen.Setup || current == AppScreen.Loading,
                )
            }.first { it }
            // Things may have changed while waiting (hotel mode on, a prompt from elsewhere).
            if (promptAllowed(remote)) updatePrompt = UpdatePrompt(remote)
        } finally {
            updateCheckLock.unlock()
        }
    }

    /**
     * The sync server update question may appear: no wizard, no other dialog, never in hotel mode
     * (guests are not asked; the owner sees a notice in Settings › Sync server).
     */
    val syncServerPromptAllowed: Boolean
        get() = screen != AppScreen.Setup && screen != AppScreen.Loading &&
            updatePrompt == null && !exitPrompt && !hotelWelcome && !hotel.current.enabled

    /**
     * Cancel or Back in the update dialog. Stops a running download and lets the stream
     * that was stopped for it play again.
     */
    fun dismissUpdate() {
        updatePrompt?.let {
            dismissedUpdateVersion = it.release.versionCode
            dismissedUpdateAt = android.os.SystemClock.elapsedRealtime()
        }
        downloadJob?.cancel()
        downloadJob = null
        updatePrompt = null
        playback.releaseHold(resume = true)
    }

    fun installUpdate() {
        val prompt = updatePrompt ?: return
        // This release cannot be installed over the current one: only OK is offered.
        if (prompt.release.reinstallRequired) {
            dismissUpdate()
            return
        }
        // A second press while downloading or installing does nothing.
        if (prompt.progress != null || prompt.installing || downloadJob?.isActive == true) return
        if (!updates.canRequestInstall()) {
            updatePrompt = prompt.copy(message = UiText.res(R.string.update_allow_install))
            runCatching { updates.openInstallPermission() }
            return
        }
        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            // A live MPEG-TS stream takes most of the bandwidth; the APK would crawl.
            playback.holdForUpdate()
            updatePrompt = prompt.copy(progress = 0, message = null)
            val apk = runCatching {
                // Called only when the whole percent changes (at most 101 times), not per network chunk.
                updates.download(prompt.release) { percent ->
                    if (percent >= 0) {
                        withContext(Dispatchers.Main.immediate) {
                            if (updatePrompt != null) updatePrompt = prompt.copy(progress = percent)
                        }
                    }
                }
            }.getOrElse { error ->
                if (error is CancellationException) throw error
                updatePrompt = prompt.copy(
                    progress = null,
                    message = UiText.res(
                        R.string.update_download_failed_retry,
                        error.uiMessage(UiText.res(R.string.update_download_failed)),
                    ),
                )
                return@launch
            }
            updatePrompt = prompt.copy(progress = null, message = null, installing = true)
            runCatching { updates.install(apk) }.onFailure { error ->
                updatePrompt = prompt.copy(message = error.uiMessage(UiText.res(R.string.update_installer_failed)), installing = false)
            }
        }
    }

    /**
     * Hotel mode start: the hotel profile becomes active (no picker), the start channel and volume
     * are applied, the daily cleanup is armed, then the welcome screen (if on) or live TV.
     */
    private fun startHotel(welcome: Boolean) {
        decided = true
        exitPrompt = false
        updatePrompt = null
        screen = AppScreen.Hotel
        viewModelScope.launch {
            val config = hotel.current
            profiles.enterHotel(hotelCleanup.hotelUuid(config))
            val profile = profiles.state.value.activeUuid
            com.enigmacast.domain.hotel.HotelRuntime.profileUuid = profile
            val whitelist = if (config.iptv) {
                config.allowedCategories.values.sumOf { it.size }
            } else {
                config.allowedBouquets?.size ?: 0
            }
            com.enigmacast.domain.hotel.HotelVisibilityLog.note(
                "start bron=${if (config.iptv) "IPTV" else "SAT"} profiel=${profile.take(8).ifBlank { "-" }} whitelist=$whitelist" +
                    if (config.iptv && !profiles.seesPlaylist()) " playlist=verborgen" else "",
            )
            runCatching { hotelCleanup.applyStart(config) }
                .onFailure { EnigmaLog.service("hotel start failed: ${it.javaClass.simpleName}") }
            hotelCleanup.startDaily()
            // The channel list is read again for the hotel profile and its whitelist, now that
            // both are in (it may have been loaded for the owner's profile before).
            ownTuner.reloadChannels()
            if (!config.iptv) ownTuner.preloadForHotel()
            if (welcome && config.welcome.enabled) hotelWelcome = true else startHotelLive()
        }
    }

    /** Welcome screen over (timer or any key): live TV starts. */
    fun closeHotelWelcome() {
        if (!hotelWelcome) return
        hotelWelcome = false
        startHotelLive()
    }

    /** Live TV the way hotel mode is set: satellite full screen or IPTV live. */
    fun startHotelLive() {
        val config = hotel.current
        if (!config.enabled) return
        if (config.iptv) {
            onHotelIptvLive?.invoke()
            streamRunning = false
            screen = AppScreen.Xtream
        } else {
            // The Remote screen's session may already exist and does not start again by itself.
            ownTuner.ensureStarted()
            openStream()
        }
    }

    /** The guest's menu (Back on the live picture). */
    fun openHotelMenu() {
        screen = AppScreen.Hotel
    }

    /**
     * The TV guide Back on live TV opens (dashboard page, or the hotel menu's guide), on the
     * playing channel; null once the screen took it ([guideOpened]).
     */
    var openGuide by mutableStateOf<com.enigmacast.ui.dashboard.GuideOpen?>(null)
        private set

    /**
     * Back on live TV (satellite own tuner or IPTV live): the full TV guide with the menu on the
     * left, highlight on the playing channel at the current time. Hotel mode opens the guest
     * menu's guide (never the dashboard). False when the guide is locked (Premium): the caller
     * keeps its old Back (the channel list).
     */
    fun showGuide(kind: com.enigmacast.ui.dashboard.GuideOpen): Boolean {
        if (!premiumGate.isUnlocked()) return false
        decided = true
        focusPlayingChannel = false
        returnToMyItemsId = null
        openGuide = kind
        screen = if (hotel.current.enabled) AppScreen.Hotel else AppScreen.Dashboard
        return true
    }

    fun guideOpened() {
        openGuide = null
    }

    /** A page chosen in the left menu over live TV (LiveMenuOverlay.target says which). */
    fun showDashboardFromMenu() {
        decided = true
        focusPlayingChannel = false
        returnToMyItemsId = null
        openGuide = null
        screen = AppScreen.Dashboard
    }

    /** Hotel mode off: the owner's normal app again, on Home. */
    private fun leaveHotel() {
        hotelWelcome = false
        hotel.relock()
        ownTuner.reloadChannels()
        returnToSettingsHub = true
        openDashboard()
    }

    private fun applyStartupLive(settings: com.enigmacast.domain.model.AppSettings) {
        when (settings.startupLive) {
            StartupLive.SATELLITE -> if (settings.activeReceiver() != null) openStream()
            StartupLive.IPTV -> screen = AppScreen.Xtream
            StartupLive.OFF -> Unit
        }
    }

    fun openDashboard() {
        decided = true
        screen = AppScreen.Dashboard
    }

    /** Settings › About › Run setup wizard again. */
    var setupAgain by mutableStateOf(false)
        private set

    fun openSetup() {
        decided = true
        setupAgain = true
        screen = AppScreen.Setup
    }

    /** Wizard finished: open Home. The profile was chosen in the wizard, so live TV may start from here. */
    fun finishSetup() {
        setupAgain = false
        streamRunning = true
        openDashboard()
    }

    /** Back on the wizard's first step: a re-run returns to the dashboard; a first run asks to exit. */
    fun leaveSetup() {
        if (setupAgain) {
            setupAgain = false
            returnToSettingsHub = true
            openDashboard()
        } else {
            askExit()
        }
    }

    /**
     * Google Assistant / SEARCH: open Unified Search with [query].
     * [playFirst] is MEDIA_PLAY_FROM_SEARCH: tune the first strong hit after results arrive.
     * Stays on the player when already full screen so the OSD search overlay opens.
     * On Connection or Loading the query is kept until the dashboard is shown.
     */
    fun openAssistantSearch(query: String, playFirst: Boolean = false) {
        val text = query.trim()
        if (text.isEmpty()) return
        decided = true
        pendingSearchQuery = text
        pendingSearchPlay = playFirst
        pendingSearchToken += 1
        if (screen == AppScreen.Remote) return
        if (screen != AppScreen.Connection && screen != AppScreen.Loading) {
            screen = AppScreen.Dashboard
        }
    }

    fun assistantSearchConsumed() {
        pendingSearchQuery = null
        pendingSearchPlay = false
    }

    /** IPTV quick bar: leave the player and open Search on the dashboard. */
    fun openDashboardSearch() {
        decided = true
        pendingSearchQuery = ""
        pendingSearchPlay = false
        pendingSearchToken += 1
        screen = AppScreen.Dashboard
    }

    fun openStream() {
        decided = true
        focusPlayingChannel = false
        streamRunning = true
        screen = AppScreen.Remote
    }

    fun showMiniPlayer() {
        streamRunning = true
    }

    /**
     * Set when Back leaves the full-screen player: the dashboard then puts focus on the
     * channel that was playing instead of on the "Stream" menu item.
     */
    var focusPlayingChannel by mutableStateOf(false)
        private set

    /** Back from a recording: open My Items on this row instead of the programme grid. */
    var returnToMyItemsId by mutableStateOf<String?>(null)
        private set

    /** Assistant or SEARCH intent waiting to fill Unified Search. */
    var pendingSearchQuery by mutableStateOf<String?>(null)
        private set
    var pendingSearchPlay by mutableStateOf(false)
        private set
    var pendingSearchToken by mutableStateOf(0)
        private set

    fun showDashboard() {
        decided = true
        focusPlayingChannel = true
        returnToMyItemsId = null
        screen = AppScreen.Dashboard
    }

    fun showDashboardFromRecording(recordingId: String) {
        decided = true
        focusPlayingChannel = false
        returnToMyItemsId = recordingId
        screen = AppScreen.Dashboard
    }

    fun myItemsFocused() {
        returnToMyItemsId = null
    }

    fun playingChannelFocused() {
        focusPlayingChannel = false
    }

    /** Set just before the activity is recreated for a new language; Settings › Language then gets focus. */
    var focusLanguageSetting by mutableStateOf(false)
        private set

    /** Signal meter or Oscam was opened from the dashboard settings list; Back returns there. */
    var returnToSettingsHub by mutableStateOf(false)
        private set

    private var toolReturn = AppScreen.Settings

    fun requestLanguageFocus() {
        focusLanguageSetting = true
    }

    fun languageSettingFocused() {
        focusLanguageSetting = false
    }

    fun openConnection() {
        decided = true
        returnScreen = AppScreen.Connection
        screen = AppScreen.Connection
    }

    fun openSettings() {
        returnScreen = screen
        screen = AppScreen.Settings
    }

    fun openDiagnostics() {
        screen = AppScreen.Diagnostics
    }

    fun openSignalMeter() {
        toolReturn = if (screen == AppScreen.Dashboard) AppScreen.Dashboard else AppScreen.Settings
        screen = AppScreen.SignalMeter
    }

    fun openTestPattern() {
        toolReturn = if (screen == AppScreen.Dashboard) AppScreen.Dashboard else AppScreen.Settings
        screen = AppScreen.TestPattern
    }

    fun openSettingsImport() {
        toolReturn = if (screen == AppScreen.Dashboard) AppScreen.Dashboard else AppScreen.Settings
        screen = AppScreen.SettingsImport
    }
    /** IPTV (XStreamity playlists) in full screen; Back returns to the dashboard. */
    fun openXtream() {
        screen = AppScreen.Xtream
    }

    /** Torrent page in full screen; Back returns to the dashboard. */
    fun openTorrent() {
        screen = AppScreen.Torrent
    }

    fun openOscam() {
        toolReturn = if (screen == AppScreen.Dashboard) AppScreen.Dashboard else AppScreen.Settings
        screen = AppScreen.Oscam
    }

    fun settingsHubShown() {
        returnToSettingsHub = false
    }

    fun back() {
        if (hotel.current.enabled) {
            // Hotel mode: Back never leaves the app; from live TV it opens the menu, from the menu live TV.
            if (screen == AppScreen.Hotel) startHotelLive() else openHotelMenu()
            return
        }
        screen = when (screen) {
            AppScreen.Xtream, AppScreen.Torrent -> AppScreen.Dashboard
            AppScreen.SignalMeter, AppScreen.Oscam, AppScreen.SettingsImport, AppScreen.TestPattern -> {
                if (toolReturn == AppScreen.Dashboard) returnToSettingsHub = true
                toolReturn
            }
            AppScreen.Diagnostics -> AppScreen.Settings
            else -> returnScreen
        }
    }

    fun switchToReminderNow() = reminders.switchNow()

    fun cancelReminderNotice() = reminders.dismissNotice()

    /** The activity went to the background or came back; AutoSwitch only runs in the foreground. */
    fun setForeground(foreground: Boolean) = reminders.setForeground(foreground)

    /** The countdown ended: zap the way the viewer watches and go full screen. */
    private suspend fun autoSwitch(reminder: Reminder) {
        if (updatePrompt != null || screen == AppScreen.Loading || screen == AppScreen.Connection || screen == AppScreen.Setup) {
            EnigmaLog.service("autoswitch skipped on ${screen.name}")
            return
        }
        when (autoSwitcher.switchTo(reminder)) {
            AutoSwitcher.Result.SWITCHED -> {
                if (com.enigmacast.ui.xtream.IptvGuideRows.isIptvReference(reminder.serviceReference)) openXtream()
                else openStream()
            }
            AutoSwitcher.Result.ZAP_FAILED -> showReminderMessage(UiText.res(R.string.autoswitch_zap_failed, reminder.channelName))
            AutoSwitcher.Result.NOT_THIS_RECEIVER -> Unit
        }
    }

    private fun showReminderMessage(message: UiText) {
        reminderMessage = message
        reminderMessageJob?.cancel()
        reminderMessageJob = viewModelScope.launch {
            delay(REMINDER_MESSAGE_MS)
            reminderMessage = null
        }
    }

    private fun watchSleepTimer() {
        viewModelScope.launch {
            sleepTimer.events.collect { event ->
                if (event == SleepEvent.EXPIRED) {
                    EnigmaLog.player("sleep timer ran out, closing")
                    exit()
                }
            }
        }
    }

    fun askExit() {
        // Hotel mode: guests cannot close the app.
        if (hotel.current.enabled) return
        exitPrompt = true
    }

    fun dismissExit() {
        exitPrompt = false
    }

    fun confirmExit() {
        exitPrompt = false
        exit()
    }

    /** A key during playback. The open question stays until Still watching or Close. */
    fun notePresence() = presence.noteInput()

    fun stayWatching() = presence.stillWatching()

    /** Same shutdown as the sleep timer: stop playback, release the stream, leave the app. */
    fun closeFromPresence() {
        presence.dismiss()
        if (hotel.current.enabled) return
        EnigmaLog.player("presence close")
        exit()
    }

    private var stoppedInBackground = false

    /**
     * The app left the screen (Home button, another app, Exit). The player is a singleton that
     * outlives the activity, so without this the sound went on behind the launcher. Everything
     * that plays is stopped and the box's stream (and so its tuner) is released.
     */
    fun stopForBackground() {
        if (stoppedInBackground) return
        stoppedInBackground = true
        EnigmaLog.player("app in background: stopping all playback and releasing the stream")
        ownTuner.deactivate()
        recordings.clearNowPlaying()
        playback.stop()
        playbackOwner.stopCurrent()
        // A torrent that is still loading or being prepared (also during the Cinema intro) owns no playback yet.
        playbackOwner.notifyBackground()
    }

    /** Back on screen: playback is allowed again and the player screen restarts its channel. */
    fun resumeFromBackground() {
        if (!stoppedInBackground) return
        stoppedInBackground = false
        EnigmaLog.player("app in foreground: playback allowed again")
        playback.allowPlayback()
        if (hotel.current.enabled) {
            // Hotel mode: back on screen means live TV again (HOME, or the TV switched on).
            hotel.relock()
            playbackLifecycle.resumed()
            if (!hotelWelcome) startHotelLive()
            return
        }
        if (screen == AppScreen.Remote) screen = AppScreen.Dashboard
        playbackLifecycle.resumed()
    }

    fun exit() {
        EnigmaLog.player("exit: stopping all playback")
        stoppedInBackground = true
        recordings.clearNowPlaying()
        ownTuner.deactivate()
        playback.stop()
        playbackOwner.stopCurrent()
        streamRunning = false
        tunnel.shutdown()
        requestFinish?.invoke()
    }

    private companion object {
        const val REMINDER_MESSAGE_MS = 6_000L
    }
}
