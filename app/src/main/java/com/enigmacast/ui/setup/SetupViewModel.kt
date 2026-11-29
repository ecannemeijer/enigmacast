package com.enigmacast.ui.setup

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.enigmacast.data.openwebif.OpenWebifApi
import com.enigmacast.data.profile.ProfileStore
import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.data.tmdb.HomeBouquetStore
import com.enigmacast.domain.model.BouquetEntry
import com.enigmacast.domain.model.ReceiverConfig
import com.enigmacast.domain.model.StreamMode
import com.enigmacast.domain.profile.ProfileState
import com.enigmacast.data.enigmasync.EnigmaSyncClient
import com.enigmacast.data.enigmasync.EnigmaSyncEngine
import com.enigmacast.data.enigmasync.RemoteIptvOffer
import com.enigmacast.data.enigmasync.SyncDiscovery
import com.enigmacast.domain.setup.SetupConditions
import com.enigmacast.domain.setup.SetupFlow
import com.enigmacast.domain.setup.SetupMode
import com.enigmacast.domain.setup.SetupModePolicy
import com.enigmacast.domain.setup.SetupStep
import com.enigmacast.util.EnigmaLog
import com.enigmacast.live.HomeFilmsRepository
import com.enigmacast.live.ReceiverNames
import com.enigmacast.sync.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@HiltViewModel
class SetupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
    private val profiles: ProfileStore,
    private val api: OpenWebifApi,
    private val homeFilms: HomeFilmsRepository,
    private val bouquetStore: HomeBouquetStore,
    private val account: com.enigmacast.data.account.AccountRepository,
    private val access: com.enigmacast.data.access.RemoteAccessRepository,
    private val discovery: SyncDiscovery,
    private val syncClient: EnigmaSyncClient,
    private val syncEngine: EnigmaSyncEngine,
    private val activity: com.enigmacast.activity.BackgroundActivityTracker,
    private val iptvPlaylist: com.enigmacast.data.xtream.IptvPlaylistSync,
    private val playlistStore: com.enigmacast.data.xtream.IptvPlaylistStore,
    names: ReceiverNames,
) : ViewModel() {
    var step by mutableStateOf(SetupStep.WELCOME)
        private set

    /** Bumped on every step change, so the new step's first control takes the focus. */
    var stepToken by mutableIntStateOf(0)
        private set

    val receiver: StateFlow<ReceiverConfig?> = settings.settings.map { it.activeReceiver() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val setupMode: StateFlow<SetupMode?> = settings.settings.map { it.setupMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val streamMode: StateFlow<StreamMode> = settings.settings.map { it.streamMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, StreamMode.OWN_TUNER)
    val receiverName: StateFlow<String> = names.active
    val accountState = account.account

    /** The sync server found on the receiver; null while searching or when there is none. */
    var syncHost by mutableStateOf<String?>(null)
        private set
    var syncSearching by mutableStateOf(false)
        private set
    /** Pairing is running (Pair was pressed). */
    var syncLinking by mutableStateOf(false)
        private set
    /** The last Pair failed; the wizard shows a plain message, the reason goes to the log. */
    var syncFailed by mutableStateOf(false)
        private set
    var syncLinked by mutableStateOf(false)
        private set
    /** Paired before this wizard run: no sync step, the IPTV offer is still asked. */
    private var prePaired = false
    private var syncSearchStarted = false

    var profileName by mutableStateOf("")
    var avatar by mutableIntStateOf(0)
    /** True while the profile step is asking the sync server for existing profiles. */
    var profilesLoading by mutableStateOf(false)
        private set
    /** The name form, after the viewer chose to make a new profile. */
    var creatingProfile by mutableStateOf(false)
        private set
    private var profileLoaded = false

    var bouquets by mutableStateOf<List<BouquetEntry>>(emptyList())
        private set
    var selected by mutableStateOf<Set<String>>(emptySet())
        private set
    var bouquetsLoading by mutableStateOf(false)
        private set
    var bouquetsFailed by mutableStateOf(false)
        private set
    private var bouquetsFor: String? = null

    /** A server IPTV login waiting for a yes or no. Null hides that wizard step. */
    var iptvOffer by mutableStateOf<RemoteIptvOffer?>(null)
        private set
    private var iptvAnswered by mutableStateOf(false)
    var iptvFailed by mutableStateOf(false)
        private set
    var iptvBusy by mutableStateOf(false)
        private set
    private var iptvOfferReady = false
    /** Providers available from the sync server or this device, for the wizard's choice list. */
    var iptvProviders by mutableStateOf<List<com.enigmacast.data.xtream.IptvProvider>>(emptyList())
        private set
    var iptvSelected by mutableStateOf<Set<String>>(emptySet())

    /** Manual IPTV provider step (Xtream / M3U) in the wizard. */
    var providerKind by mutableStateOf(com.enigmacast.domain.model.IptvPlaylistKind.XTREAM)
        private set
    var providerName by mutableStateOf("")
    var providerM3u by mutableStateOf("")
    var providerServer by mutableStateOf("")
    var providerUser by mutableStateOf("")
    var providerPass by mutableStateOf("")
    var providerBusy by mutableStateOf(false)
        private set
    var providerFailed by mutableStateOf(false)
        private set
    var providerOk by mutableStateOf(false)
        private set
    var providerSavedId by mutableStateOf<String?>(null)
        private set
    private val _providerProgress = MutableStateFlow<com.enigmacast.data.xtream.IptvLoadProgress?>(null)
    val providerProgress: StateFlow<com.enigmacast.data.xtream.IptvLoadProgress?> = _providerProgress.asStateFlow()
    var providerFailure by mutableStateOf<com.enigmacast.data.xtream.IptvLoadResult.Failure?>(null)
        private set
    private var providerJob: Job? = null
    /** True when at least one configured IPTV provider is stored (for Done hint). */
    fun hasIptvProvider(): Boolean = playlistStore.providers.value.any { it.enabled && it.configured() }

    fun toggleIptvProvider(id: String) {
        iptvSelected = if (id in iptvSelected) iptvSelected - id else iptvSelected + id
    }

    fun selectAllIptvProviders() {
        iptvSelected = if (iptvSelected.size == iptvProviders.size) emptySet() else iptvProviders.map { it.id }.toSet()
    }

    init {
        // Existing providers on this device are offered in the wizard even when there is no
        // sync server to fetch a list from.
        viewModelScope.launch { ensureIptvOffer() }
    }

    /** Leaving the receiver step: the receiver is being saved and the sync check starts. */
    var leavingReceiver by mutableStateOf(false)
        private set

    /** What decides the conditional steps right now. */
    fun conditions(): SetupConditions = SetupConditions(
        syncOffered = !prePaired && (syncSearching || syncHost != null),
        iptvOffered = (iptvProviders.isNotEmpty() || iptvOffer != null) && !iptvAnswered,
        paired = syncPaired(),
        hasReceiver = receiver.value != null,
        wantReceiver = SetupModePolicy.wantReceiver(setupMode.value, receiver.value != null, false),
        accountRequired = access.current().requiresLogin,
    )

    fun position(): Pair<Int, Int>? = SetupFlow.position(step, conditions())
    fun mainSteps(): List<SetupStep> = SetupFlow.steps(conditions())
    fun extras(): List<SetupStep> = SetupFlow.extras(conditions())
    fun hasPrevious(): Boolean = SetupFlow.previous(step, conditions()) != null

    fun chooseMode(mode: SetupMode) {
        viewModelScope.launch {
            settings.update { it.copy(setupMode = mode) }
            if (step == SetupStep.MODE) go(forward(SetupStep.MODE))
        }
    }

    fun canGoNext(): Boolean = when (step) {
        SetupStep.ACCOUNT -> accountState.value != null
        SetupStep.RECEIVER -> receiver.value != null && !leavingReceiver
        SetupStep.SYNC_LINK -> syncLinked
        SetupStep.PROFILE -> profileName.isNotBlank() && (creatingProfile || namedProfiles(profiles.state.value).isEmpty())
        SetupStep.IPTV_OFFER -> false
        SetupStep.IPTV_PROVIDER -> providerOk && !providerBusy
        SetupStep.MODE -> false
        else -> true
    }

    /** Skip is offered on optional steps until there is nothing left to skip. */
    fun canSkip(): Boolean = step.optional && when (step) {
        SetupStep.ACCOUNT -> !conditions().accountRequired && accountState.value == null
        SetupStep.SYNC_LINK -> !syncLinked && !syncLinking
        SetupStep.IPTV_OFFER -> !iptvBusy
        SetupStep.IPTV_PROVIDER -> !providerBusy
        else -> true
    }

    fun next() {
        when (step) {
            SetupStep.DONE -> return
            SetupStep.RECEIVER -> leaveReceiver()
            SetupStep.IPTV_PROVIDER -> {
                if (providerOk) go(forward(SetupStep.IPTV_PROVIDER))
                else testAndSaveProvider()
            }
            SetupStep.SYNC_LINK -> leaveSyncLink()
            SetupStep.PROFILE -> viewModelScope.launch {
                saveProfile()
                go(forward(SetupStep.PROFILE))
            }
            SetupStep.BOUQUETS -> {
                saveBouquets()
                go(forward(step))
            }
            else -> go(forward(step))
        }
    }

    /** Optional steps: leave what is there and go on. */
    fun skip() {
        when (step) {
            SetupStep.RECEIVER -> {
                // Skip means IPTV-only from here on: no receiver search or SAT-TV.
                leavingReceiver = false
                viewModelScope.launch {
                    settings.update { it.copy(setupMode = SetupMode.IPTV_ONLY) }
                    go(forward(SetupStep.RECEIVER))
                }
            }
            SetupStep.IPTV_PROVIDER -> {
                providerBusy = false
                go(forward(SetupStep.IPTV_PROVIDER))
            }
            SetupStep.SYNC_LINK -> stayStandalone()
            SetupStep.IPTV_OFFER -> leaveIptv()
            SetupStep.PROFILE -> {
                profiles.confirmActive()
                go(forward(step))
            }
            else -> go(forward(step))
        }
    }

    /** False on the first step: there is nothing to go back to. */
    fun back(): Boolean {
        if (step == SetupStep.IPTV_PROVIDER && providerBusy) {
            cancelProviderLoad()
            return true
        }
        if (step == SetupStep.PROFILE && creatingProfile && namedProfiles(profiles.state.value).isNotEmpty()) {
            creatingProfile = false
            return true
        }
        val previous = SetupFlow.previous(step, conditions()) ?: return false
        go(previous)
        return true
    }

    /** Done › one of the optional extras (name, channel lists). */
    fun openExtra(extra: SetupStep) {
        if (extra.extra) go(extra)
    }

    /** Paired: the profile is chosen after the wizard, on "Who's watching?". */
    private fun syncPaired(): Boolean = syncLinked || syncClient.config() != null

    private fun forward(from: SetupStep): SetupStep = SetupFlow.next(from, conditions())

    /**
     * Receiver connected: check the receiver for a sync server (quick, off the main thread),
     * so the sync step only shows when there is one.
     */
    private fun leaveReceiver() {
        if (leavingReceiver) return
        leavingReceiver = true
        viewModelScope.launch {
            try {
                val host = settings.current().activeReceiver()?.host
                searchSync(host)
                if (prePaired) ensureIptvOffer(force = true)
                if (step == SetupStep.RECEIVER) go(forward(SetupStep.RECEIVER))
            } finally {
                leavingReceiver = false
            }
        }
    }

    private fun leaveSyncLink() {
        if (!syncPaired()) {
            go(forward(SetupStep.SYNC_LINK))
            return
        }
        viewModelScope.launch {
            ensureIptvOffer(force = true)
            if (step == SetupStep.SYNC_LINK) go(forward(SetupStep.SYNC_LINK))
        }
    }

    private suspend fun ensureIptvOffer(force: Boolean = false) {
        if (iptvOfferReady && !force) return
        iptvOfferReady = true
        val local = playlistStore.providers.value
        val remote = runCatching { syncEngine.peekProviders() }
            .onFailure { EnigmaLog.service("setup iptv providers failed: ${it.javaClass.simpleName}") }
            .getOrDefault(emptyList())
        val available = (remote + local).distinctBy { it.id }.sortedBy { it.sortOrder }
        iptvProviders = available
        iptvSelected = available.filter { it.enabled }.map { it.id }.toSet()
        if (available.isEmpty()) {
            iptvOffer = runCatching { syncEngine.peekPlaylist() }
                .onFailure { EnigmaLog.service("setup iptv offer failed: ${it.javaClass.simpleName}") }
                .getOrNull()
        }
    }

    fun takeIptv() {
        if (iptvBusy) return
        iptvFailed = false
        if (iptvProviders.isNotEmpty()) {
            if (iptvSelected.isEmpty()) return
            iptvBusy = true
            viewModelScope.launch {
                val result = runCatching {
                    // Keep every provider; only the selection is local. Publishing a subset
                    // would delete the unselected ones from the receiver's sync server.
                    playlistStore.adoptProviders(iptvProviders, iptvSelected)
                    val first = iptvProviders.first { it.id in iptvSelected }
                    settings.update {
                        it.copy(
                            iptvSource = com.enigmacast.domain.model.IptvSourceMode.PLAYLIST,
                            iptvPlaylistKind = first.kind,
                        )
                    }
                }
                iptvBusy = false
                if (result.isFailure) {
                    EnigmaLog.service("setup iptv providers save failed: ${result.exceptionOrNull()?.javaClass?.simpleName}")
                    iptvFailed = true
                    return@launch
                }
                iptvAnswered = true
                go(SetupFlow.next(SetupStep.IPTV_OFFER, conditions()))
            }
            return
        }
        val offer = iptvOffer ?: return
        iptvBusy = true
        viewModelScope.launch {
            val result = runCatching { syncEngine.takePlaylist(offer) }
            iptvBusy = false
            if (result.isFailure) {
                EnigmaLog.service("setup iptv take failed: ${result.exceptionOrNull()?.javaClass?.simpleName}")
                iptvFailed = true
                return@launch
            }
            iptvAnswered = true
            go(SetupFlow.next(SetupStep.IPTV_OFFER, conditions()))
        }
    }


    fun chooseProviderKind(kind: com.enigmacast.domain.model.IptvPlaylistKind) {
        providerKind = kind
        providerFailed = false
        providerFailure = null
        providerOk = false
    }

    /** Clears the last test result when the viewer edits a field. */
    fun touchProviderDraft() {
        providerFailed = false
        providerFailure = null
        providerOk = false
    }

    private fun draftProvider(): com.enigmacast.data.xtream.IptvProvider =
        com.enigmacast.data.xtream.IptvProvider(
            id = providerSavedId.orEmpty(),
            name = providerName.trim().ifBlank {
                if (providerKind == com.enigmacast.domain.model.IptvPlaylistKind.M3U) "M3U" else "Xtream"
            },
            kind = providerKind,
            m3uUrl = providerM3u.trim(),
            server = providerServer.trim(),
            username = providerUser.trim(),
            password = providerPass,
            enabled = true,
        )

    /** Saves the draft provider and loads its playlist (test connection). */
    fun testAndSaveProvider() {
        if (providerBusy) return
        val draft = draftProvider()
        if (!draft.configured()) {
            providerFailed = true
            providerFailure = com.enigmacast.data.xtream.IptvLoadResult.Failure.NOT_CONFIGURED
            providerOk = false
            return
        }
        providerJob?.cancel()
        providerBusy = true
        providerFailed = false
        providerFailure = null
        _providerProgress.value = com.enigmacast.data.xtream.IptvLoadProgress(
            com.enigmacast.data.xtream.IptvLoadProgress.Step.CONNECT,
            0,
        )
        providerJob = viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { playlistStore.saveProvider(draft) }
                providerSavedId = saved.id
                settings.update {
                    it.copy(
                        iptvSource = com.enigmacast.domain.model.IptvSourceMode.PLAYLIST,
                        iptvPlaylistKind = saved.kind,
                    )
                }
                val result = withContext(Dispatchers.IO) {
                    iptvPlaylist.loadOne(saved.id) { progress ->
                        _providerProgress.value = progress
                    }
                }
                if (result is com.enigmacast.data.xtream.IptvLoadResult.Failure) {
                    providerFailed = true
                    providerFailure = result
                    providerOk = false
                    EnigmaLog.service("setup iptv provider test failed: $result")
                } else {
                    providerOk = true
                    providerFailed = false
                    providerFailure = null
                    // Background load already done by loadOne; arm for any follow-up sync.
                    syncEngine.armIptvLoad()
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                providerFailed = true
                providerFailure = null
                providerOk = false
                EnigmaLog.service("setup iptv provider save failed: ${e.javaClass.simpleName}")
            } finally {
                providerBusy = false
                _providerProgress.value = null
                providerJob = null
            }
        }
    }

    fun cancelProviderLoad() {
        if (!providerBusy) return
        providerJob?.cancel()
        providerJob = null
        providerBusy = false
        _providerProgress.value = null
    }

    private fun prefillProviderDraftIfEmpty() {
        if (providerServer.isNotBlank() || providerM3u.isNotBlank()) return
        val existing = playlistStore.enabledProviders().firstOrNull() ?: return
        providerSavedId = existing.id
        providerName = existing.name
        providerKind = existing.kind
        providerServer = existing.server
        providerUser = existing.username
        providerPass = existing.password
        providerM3u = existing.m3uUrl
    }

    fun leaveIptv() {
        iptvOffer?.let { syncEngine.declinePlaylist(it.changeId) }
        iptvAnswered = true
        go(SetupFlow.next(SetupStep.IPTV_OFFER, conditions()))
    }

    private fun go(target: SetupStep) {
        step = target
        stepToken++
        when (target) {
            SetupStep.PROFILE -> loadProfile()
            SetupStep.BOUQUETS -> loadBouquets()
            SetupStep.IPTV_PROVIDER -> prefillProviderDraftIfEmpty()
            else -> Unit
        }
    }

    fun setMode(mode: StreamMode) {
        viewModelScope.launch { settings.update { it.copy(streamMode = mode) } }
    }

    /** Asks the receiver whether it runs the sync server. A search that ends empty while its step is shown moves on. */
    private fun searchSync(receiverHost: String?) {
        if (syncSearchStarted) return
        syncSearchStarted = true
        val config = syncClient.config()
        if (config != null) {
            prePaired = true
            syncLinked = true
            viewModelScope.launch { runCatching { syncEngine.importProfiles() } }
            return
        }
        syncSearching = true
        viewModelScope.launch {
            val host = runCatching { discovery.onReceiver(receiverHost) }.getOrNull()
            syncHost = host
            syncSearching = false
            if (host == null && step == SetupStep.SYNC_LINK) go(forward(SetupStep.SYNC_LINK))
        }
    }

    fun linkSync() {
        val host = syncHost ?: return
        if (syncLinking || syncSearching) return
        syncLinking = true
        syncFailed = false
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val pin = syncClient.capturePin(host)
                    val paired = JSONObject(syncClient.join(host, pin, "EnigmaCast"))
                    syncClient.save(host, pin, paired.getString("token"), paired.getString("deviceId"), paired.getString("role"))
                    syncEngine.importProfiles()
                }
            }
            syncLinking = false
            result.fold(
                onSuccess = {
                    syncLinked = true
                    leaveSyncLink()
                },
                onFailure = {
                    EnigmaLog.service("setup sync pair failed: ${it.javaClass.simpleName} ${it.message.orEmpty()}")
                    syncFailed = true
                },
            )
        }
    }

    fun stayStandalone() {
        leaveSyncLink()
    }

    val profileState = profiles.state

    /** Named profiles already on this device. Empty on a first run that has only the blank default. */
    fun namedProfiles(state: ProfileState): List<com.enigmacast.domain.profile.Profile> =
        state.profiles.filter { it.name.isNotBlank() }

    fun startNewProfile() {
        creatingProfile = true
        profileName = ""
        avatar = 0
    }

    fun chooseProfile(id: String) {
        viewModelScope.launch {
            profiles.switchTo(id)
            val active = profiles.state.value.active
            profileName = active.name
            avatar = active.avatar
            go(forward(step))
        }
    }

    private fun loadProfile() {
        creatingProfile = false
        if (!profileLoaded) {
            profileLoaded = true
            val state = profiles.state.value
            val active = state.profiles.firstOrNull { it.id == state.activeId }
            // A first run has only the unnamed default profile; suggest nothing so the name is the user's own.
            profileName = if (state.chosenOnce) active?.name.orEmpty() else ""
            avatar = active?.avatar ?: 0
        }
        if (syncClient.config() == null) {
            profilesLoading = false
            return
        }
        profilesLoading = true
        viewModelScope.launch {
            runCatching { syncEngine.importProfiles() }
            profilesLoading = false
        }
    }

    private suspend fun saveProfile() {
        val state = profiles.state.value
        val named = namedProfiles(state)
        if (named.isEmpty()) {
            if (state.profiles.any { it.id == state.activeId }) profiles.edit(state.activeId, profileName.trim(), avatar)
            else profiles.add(profileName.trim(), avatar)
            profiles.confirmActive()
            return
        }
        val id = profiles.add(profileName.trim(), avatar)
        profiles.switchTo(id)
    }

    fun loadBouquets(force: Boolean = false) {
        val config = receiver.value ?: return
        val key = homeFilms.receiverKey(config)
        if (!force && bouquetsFor == key && bouquets.isNotEmpty()) return
        bouquetsFor = key
        bouquetsLoading = true
        bouquetsFailed = false
        viewModelScope.launch {
            val list = runCatching { api.televisionBouquets(config) }.getOrNull()
            bouquetsLoading = false
            if (list == null) {
                bouquetsFailed = true
                return@launch
            }
            bouquets = list
            val stored = bouquetStore.selected(key)
            selected = stored?.intersect(list.map { it.reference }.toSet()) ?: list.map { it.reference }.toSet()
        }
    }

    fun toggle(reference: String) {
        selected = if (reference in selected) selected - reference else selected + reference
    }

    fun selectAll() { selected = bouquets.map { it.reference }.toSet() }
    fun selectNone() { selected = emptySet() }

    private fun saveBouquets() {
        val config = receiver.value ?: return
        if (bouquets.isEmpty()) return
        val all = selected.size == bouquets.size
        // Everything selected is stored as "all", so new bouquets on the receiver show up too.
        bouquetStore.set(homeFilms.receiverKey(config), if (all) null else selected)
    }

    /** Done: the first full sync of guide, channels and Home starts now. IPTV waits until that sync has finished. */
    fun finish() {
        profiles.confirmActive()
        viewModelScope.launch {
            settings.update { it.copy(setupCompleted = true) }
            val current = settings.current()
            val playlist = current.iptvSource == com.enigmacast.domain.model.IptvSourceMode.PLAYLIST
            if (playlist) {
                syncEngine.armIptvLoad()
            }
            // The status window shows this first full sync, and only this one. Home films are not
            // listed: they run straight after the guide (when a film key is set) and keep it open.
            val paired = withContext(Dispatchers.IO) { syncClient.config() != null }
            val hasReceiver = current.activeReceiver() != null
            val expected = buildSet {
                // Without a receiver there is no bouquet/guide sync: IPTV-only must not wait on 15%.
                if (hasReceiver) {
                    add(com.enigmacast.activity.ActivityKind.CHANNELS)
                    add(com.enigmacast.activity.ActivityKind.GUIDE)
                }
                if ((playlist || hasIptvProvider()) && iptvPlaylist.hasLogin(current.iptvPlaylistKind)) {
                    add(com.enigmacast.activity.ActivityKind.IPTV)
                }
                if (paired) add(com.enigmacast.activity.ActivityKind.SYNC_SERVER)
            }
            activity.beginInitialSetup(expected)
            SyncScheduler.runNow(context, force = true)
        }
        step = SetupStep.WELCOME
        profileLoaded = false
        bouquetsFor = null
        syncSearchStarted = false
        syncHost = null
        syncFailed = false
        prePaired = false
        iptvOfferReady = false
        iptvOffer = null
        iptvProviders = emptyList()
        iptvSelected = emptySet()
        iptvAnswered = false
        iptvFailed = false
        providerKind = com.enigmacast.domain.model.IptvPlaylistKind.XTREAM
        providerName = ""
        providerM3u = ""
        providerServer = ""
        providerUser = ""
        providerPass = ""
        providerJob?.cancel()
        providerJob = null
        providerBusy = false
        providerFailed = false
        providerFailure = null
        _providerProgress.value = null
        providerOk = false
        providerSavedId = null
    }
}
