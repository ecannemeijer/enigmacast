package com.enigmacast.ui.torrent

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.enigmacast.R
import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.data.torrent.DeviceCodecProbe
import com.enigmacast.data.torrent.ScraperRepository
import com.enigmacast.data.torrent.ScraperStatus
import com.enigmacast.domain.torrent.ManifestError
import com.enigmacast.domain.torrent.TorrentAddon
import com.enigmacast.domain.torrent.smart.DeviceCapabilities
import com.enigmacast.domain.torrent.smart.MaxFileSize
import com.enigmacast.domain.torrent.smart.MinSeeders
import com.enigmacast.domain.torrent.smart.PreferredCodec
import com.enigmacast.domain.torrent.smart.PreferredResolution
import com.enigmacast.domain.torrent.smart.SelectionPriority
import com.enigmacast.domain.torrent.smart.StreamLanguage
import com.enigmacast.domain.torrent.smart.TorrentSelectionSettings
import com.enigmacast.ui.theme.ChoiceRow
import com.enigmacast.ui.theme.ToggleRow
import com.enigmacast.ui.theme.TvConfirmDialog
import com.enigmacast.ui.theme.ValueSetting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext
import com.enigmacast.ui.theme.CompactButton
import com.enigmacast.ui.theme.EnigmaColors
import com.enigmacast.ui.theme.SettingsCard
import com.enigmacast.ui.theme.TvTextField
import com.enigmacast.ui.theme.EnigmaType
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class ScraperSettingsViewModel @Inject constructor(
    private val repository: ScraperRepository,
    private val settingsRepository: SettingsRepository,
    private val codecProbe: DeviceCodecProbe,
) : ViewModel() {
    val status = repository.status

    /** Settings › Torrent › automatic stream selection (stored with the other app settings). */
    val selection: StateFlow<TorrentSelectionSettings> = settingsRepository.settings
        .map { it.torrentSelection.sanitized() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, TorrentSelectionSettings())

    /** What this device decodes (MediaCodecList), for the codec setting's description. */
    var device by mutableStateOf<DeviceCapabilities?>(null)
        private set

    init {
        viewModelScope.launch { device = withContext(Dispatchers.IO) { codecProbe.capabilities() } }
    }

    fun updateSelection(transform: (TorrentSelectionSettings) -> TorrentSelectionSettings) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(torrentSelection = transform(it.torrentSelection).sanitized()) }
        }
    }

    /** Back to the recommended values; the addon URL is kept. */
    fun resetSelection() = updateSelection { TorrentSelectionSettings.RECOMMENDED }
    /** What is being typed or pasted; the saved URL is never put back in the field (it can hold a key). */
    var input by mutableStateOf("")
        private set
    var masked by mutableStateOf(repository.masked())
        private set
    /** The choice in use. A Torrentio chip loads that address; own address is the one the user saved. */
    var addon by mutableStateOf(repository.addon())
        private set
    /** Own address was chosen before a URL was saved, so the field stays open. */
    var choosingCustom by mutableStateOf(false)
        private set

    fun onInput(value: String) { input = value }

    fun usePreset(addon: TorrentAddon) {
        choosingCustom = false
        viewModelScope.launch {
            repository.usePreset(addon)
            refresh()
        }
    }

    /** Chooses the saved own address. With none saved yet, only the field opens. */
    fun chooseCustom() {
        viewModelScope.launch {
            if (repository.hasRememberedCustom()) {
                choosingCustom = false
                repository.activateCustom()
            } else {
                choosingCustom = true
            }
            refresh()
        }
    }

    fun save() {
        val value = input
        viewModelScope.launch {
            repository.save(value)
            input = ""
            choosingCustom = false
            refresh()
        }
    }

    fun recheck() { viewModelScope.launch { repository.check() } }

    fun remove() {
        viewModelScope.launch {
            repository.save("")
            input = ""
            choosingCustom = false
            refresh()
        }
    }

    private fun refresh() {
        masked = repository.masked()
        addon = repository.addon()
    }
}

/** Settings › Torrent: Torrentio, Torrentio Lite, or the user's own manifest URL. A URL set means Torrent is on. */
@Composable
fun ScraperSettingsPanel(contentFocus: FocusRequester, model: ScraperSettingsViewModel = hiltViewModel()) {
    val status by model.status.collectAsStateWithLifecycle()
    val showCustom = model.choosingCustom || model.addon == TorrentAddon.CUSTOM || model.addon == TorrentAddon.NONE
    val selected = when {
        model.choosingCustom || model.addon == TorrentAddon.CUSTOM -> 2
        model.addon == TorrentAddon.TORRENTIO -> 0
        model.addon == TorrentAddon.LITE -> 1
        else -> -1
    }
    val choiceDescription = when (selected) {
        0 -> stringResource(R.string.scraper_torrentio_desc)
        1 -> stringResource(R.string.scraper_lite_desc)
        2 -> stringResource(R.string.scraper_custom_desc)
        else -> null
    }
    Column(Modifier.focusRequester(contentFocus).focusGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsCard(stringResource(R.string.settings_scrapers)) {
            Text(stringResource(R.string.scraper_help), color = EnigmaColors.Muted, fontSize = EnigmaType.SettingsDescription, modifier = Modifier.padding(horizontal = 8.dp))
            ChoiceRow(
                title = stringResource(R.string.scraper_source),
                description = choiceDescription,
                options = listOf(
                    stringResource(R.string.scraper_torrentio),
                    stringResource(R.string.scraper_lite),
                    stringResource(R.string.scraper_custom),
                ),
                selectedIndex = selected,
                onSelect = { index ->
                    when (index) {
                        0 -> model.usePreset(TorrentAddon.TORRENTIO)
                        1 -> model.usePreset(TorrentAddon.LITE)
                        else -> model.chooseCustom()
                    }
                },
            )
            Text(
                stringResource(R.string.scraper_current, model.masked ?: stringResource(R.string.scraper_none)),
                color = EnigmaColors.Text, fontSize = EnigmaType.SettingsTitle, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            if (showCustom) {
                TvTextField(
                    label = stringResource(R.string.scraper_url_label),
                    value = model.input,
                    onValueChange = model::onInput,
                    leftFocus = null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                if (showCustom) CompactButton(stringResource(R.string.scraper_save), onClick = model::save)
                if (model.masked != null) {
                    CompactButton(stringResource(R.string.scraper_check), onClick = model::recheck)
                    CompactButton(stringResource(R.string.scraper_remove), onClick = model::remove, modifier = Modifier.focusProperties { right = FocusRequester.Cancel })
                }
            }
            Text(baseStatus(status), color = if (status is ScraperStatus.Invalid) EnigmaColors.Danger else EnigmaColors.Muted, fontSize = EnigmaType.SettingsDescription, modifier = Modifier.padding(8.dp))
        }
        SmartSelectionSettings(model)
    }
}

/** Settings › Torrent: automatic stream selection, video, audio, subtitles, priority, availability. */
@Composable
private fun SmartSelectionSettings(model: ScraperSettingsViewModel) {
    val s by model.selection.collectAsStateWithLifecycle()
    val set = model::updateSelection
    var confirmReset by androidx.compose.runtime.remember { mutableStateOf(false) }

    SettingsCard(stringResource(R.string.smart_section_auto)) {
        ToggleRow(stringResource(R.string.smart_auto_title), s.autoSelect, { v -> set { it.copy(autoSelect = v) } }, description = stringResource(R.string.smart_auto_desc))
        ToggleRow(stringResource(R.string.smart_autoplay_title), s.autoPlay, { v -> set { it.copy(autoPlay = v) } }, description = stringResource(R.string.smart_autoplay_desc))
        ToggleRow(stringResource(R.string.smart_autoretry_title), s.autoRetry, { v -> set { it.copy(autoRetry = v) } }, description = stringResource(R.string.smart_autoretry_desc))
        Text(stringResource(R.string.smart_manual_hint), color = EnigmaColors.Muted, fontSize = EnigmaType.SettingsDescription, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
    }

    SettingsCard(stringResource(R.string.smart_section_video)) {
        val resolutions = PreferredResolution.entries
        ValueSetting(stringResource(R.string.smart_resolution_title), resolutions.map { resolutionLabel(it) }, resolutions.indexOf(s.resolution), { i -> set { it.copy(resolution = resolutions[i]) } })
        ToggleRow(stringResource(R.string.smart_lower_title), s.allowLowerResolution, { v -> set { it.copy(allowLowerResolution = v) } })
        ToggleRow(stringResource(R.string.smart_higher_title), s.allowHigherResolution, { v -> set { it.copy(allowHigherResolution = v) } }, description = stringResource(R.string.smart_higher_desc))
        ToggleRow(stringResource(R.string.smart_hdr_title), s.preferHdr, { v -> set { it.copy(preferHdr = v) } })
        ToggleRow(stringResource(R.string.smart_dv_title), s.preferDolbyVision, { v -> set { it.copy(preferDolbyVision = v) } })
        val sizes = MaxFileSize.entries
        ValueSetting(stringResource(R.string.smart_maxsize_title), sizes.map { sizeLabel(it) }, sizes.indexOf(s.maxFileSize), { i -> set { it.copy(maxFileSize = sizes[i]) } })
        val codecs = PreferredCodec.entries
        val supported = model.device?.supportedCodecs()?.joinToString(", ") { SmartStreamLabels.codec(it) }
        ValueSetting(
            stringResource(R.string.smart_codec_title), codecs.map { codecChoiceLabel(it) }, codecs.indexOf(s.codec), { i -> set { it.copy(codec = codecs[i]) } },
            description = supported?.let { stringResource(R.string.smart_codec_desc, it) },
        )
    }

    SettingsCard(stringResource(R.string.smart_section_audio)) {
        val langs = StreamLanguage.entries
        val labels = langs.map { languageLabel(it) }
        ValueSetting(stringResource(R.string.smart_audio_primary), labels, langs.indexOf(s.audioPrimary), { i -> set { it.copy(audioPrimary = langs[i]) } })
        ValueSetting(stringResource(R.string.smart_audio_secondary), labels, langs.indexOf(s.audioSecondary), { i -> set { it.copy(audioSecondary = langs[i]) } })
        ToggleRow(stringResource(R.string.smart_other_lang_title), s.allowOtherLanguages, { v -> set { it.copy(allowOtherLanguages = v) } })
        ToggleRow(stringResource(R.string.smart_multi_title), s.preferMultiAudio, { v -> set { it.copy(preferMultiAudio = v) } }, description = stringResource(R.string.smart_multi_desc))
        ToggleRow(stringResource(R.string.smart_audio_track_title), s.autoAudioTrack, { v -> set { it.copy(autoAudioTrack = v) } })
        ToggleRow(stringResource(R.string.smart_strict_title), s.strictLanguage, { v -> set { it.copy(strictLanguage = v) } }, description = stringResource(R.string.smart_strict_desc))
        ToggleRow(stringResource(R.string.smart_lang_first_title), s.languageBeforeResolution, { v -> set { it.copy(languageBeforeResolution = v) } }, description = stringResource(R.string.smart_lang_first_desc))
    }

    SettingsCard(stringResource(R.string.smart_section_subs)) {
        val langs = StreamLanguage.SUBTITLE_CHOICES
        val labels = langs.map { languageLabel(it) }
        ToggleRow(stringResource(R.string.smart_autosubs_title), s.autoSubtitles, { v -> set { it.copy(autoSubtitles = v) } }, description = stringResource(R.string.smart_autosubs_desc))
        ValueSetting(stringResource(R.string.smart_subs_primary), labels, langs.indexOf(s.subtitlePrimary).coerceAtLeast(0), { i -> set { it.copy(subtitlePrimary = langs[i]) } })
        ValueSetting(stringResource(R.string.smart_subs_secondary), labels, langs.indexOf(s.subtitleSecondary).coerceAtLeast(0), { i -> set { it.copy(subtitleSecondary = langs[i]) } })
        ToggleRow(stringResource(R.string.smart_subs_on_title), s.subtitlesOnByDefault, { v -> set { it.copy(subtitlesOnByDefault = v) } })
        ToggleRow(stringResource(R.string.smart_subs_forced_title), s.forcedSubtitlesOnly, { v -> set { it.copy(forcedSubtitlesOnly = v) } }, description = stringResource(R.string.smart_subs_forced_desc))
        ToggleRow(stringResource(R.string.smart_subs_remember_title), s.rememberSubtitles, { v -> set { it.copy(rememberSubtitles = v) } }, description = stringResource(R.string.smart_subs_remember_desc))
    }

    SettingsCard(stringResource(R.string.smart_section_priority)) {
        val modes = SelectionPriority.entries
        ValueSetting(
            stringResource(R.string.smart_section_priority), modes.map { priorityLabel(it) }, modes.indexOf(s.priority), { i -> set { it.copy(priority = modes[i]) } },
            description = priorityDescription(s.priority),
        )
    }

    SettingsCard(stringResource(R.string.smart_section_availability)) {
        val seeders = MinSeeders.entries
        ValueSetting(
            stringResource(R.string.smart_seeders_title), seeders.map { seedersLabel(it) }, seeders.indexOf(s.minSeeders), { i -> set { it.copy(minSeeders = seeders[i]) } },
            description = stringResource(R.string.smart_seeders_desc),
        )
        ToggleRow(stringResource(R.string.smart_below_title), s.allowBelowMinSeeders, { v -> set { it.copy(allowBelowMinSeeders = v) } })
        val startups = TorrentSelectionSettings.STARTUP_TIMEOUTS
        ValueSetting(stringResource(R.string.smart_startup_title), startups.map { stringResource(R.string.smart_seconds, it) }, startups.indexOf(s.startupTimeoutSec), { i -> set { it.copy(startupTimeoutSec = startups[i]) } })
        val retries = TorrentSelectionSettings.MAX_RETRIES
        ValueSetting(stringResource(R.string.smart_retries_title), retries.map { it.toString() }, retries.indexOf(s.maxRetries), { i -> set { it.copy(maxRetries = retries[i]) } })
        ToggleRow(stringResource(R.string.smart_buffer_switch_title), s.switchOnBuffering, { v -> set { it.copy(switchOnBuffering = v) } }, description = stringResource(R.string.smart_buffer_switch_desc))
        val buffers = TorrentSelectionSettings.BUFFERING_TIMEOUTS
        ValueSetting(stringResource(R.string.smart_buffer_timeout_title), buffers.map { stringResource(R.string.smart_seconds, it) }, buffers.indexOf(s.bufferingTimeoutSec), { i -> set { it.copy(bufferingTimeoutSec = buffers[i]) } })
        ToggleRow(stringResource(R.string.smart_wifi_title), s.wifiOnly, { v -> set { it.copy(wifiOnly = v) } }, description = stringResource(R.string.smart_wifi_desc))
        ToggleRow(stringResource(R.string.smart_remember_title), s.rememberSuccessful, { v -> set { it.copy(rememberSuccessful = v) } })
        ToggleRow(stringResource(R.string.smart_exclude_title), s.excludeFailed, { v -> set { it.copy(excludeFailed = v) } }, description = stringResource(R.string.smart_exclude_desc))
    }

    SettingsCard(null) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            CompactButton(stringResource(R.string.smart_reset_button), onClick = { confirmReset = true }, modifier = Modifier.focusProperties { right = FocusRequester.Cancel })
        }
    }
    if (confirmReset) {
        TvConfirmDialog(
            title = stringResource(R.string.smart_reset_button) + "?",
            message = stringResource(R.string.smart_reset_message),
            confirmLabel = stringResource(R.string.smart_reset_button),
            dismissLabel = stringResource(R.string.cancel),
            onConfirm = { confirmReset = false; model.resetSelection() },
            onDismiss = { confirmReset = false },
        )
    }
}

@Composable
private fun baseStatus(status: ScraperStatus): String = when (status) {
    ScraperStatus.None -> stringResource(R.string.scraper_status_none)
    ScraperStatus.Checking -> stringResource(R.string.scraper_status_checking)
    is ScraperStatus.Valid -> stringResource(R.string.scraper_status_valid, status.manifest.name, status.manifest.version)
    is ScraperStatus.Invalid -> when (status.error) {
        ManifestError.URL -> stringResource(R.string.scraper_error_url)
        ManifestError.HTTP -> stringResource(R.string.scraper_error_http)
        ManifestError.JSON, ManifestError.MISSING_FIELDS -> stringResource(R.string.scraper_error_manifest)
        ManifestError.NO_STREAM -> stringResource(R.string.scraper_error_stream)
        ManifestError.NO_TYPES -> stringResource(R.string.scraper_error_types)
    }
}
