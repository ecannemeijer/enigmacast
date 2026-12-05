package com.enigmacast.ui.trailer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.enigmacast.data.settings.SettingsRepository
import com.enigmacast.data.trailer.TrailerCatalog
import com.enigmacast.domain.model.PlaybackSettings
import com.enigmacast.domain.trailer.TrailerClip
import com.enigmacast.domain.trailer.TrailerPrefs
import com.enigmacast.domain.trailer.TrailerSelector
import com.enigmacast.domain.trailer.TrailerTmdb
import com.enigmacast.live.CountryDetector
import com.enigmacast.playback.PlaybackOwner
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Shared trailer list for the IPTV and torrent info pages. The player is created only on a press. */
@HiltViewModel
class TrailerViewModel @Inject constructor(
    private val catalog: TrailerCatalog,
    private val settingsRepository: SettingsRepository,
    private val country: CountryDetector,
    val owner: PlaybackOwner,
) : ViewModel() {
    var clips by mutableStateOf<List<TrailerClip>>(emptyList())
        private set
    var open by mutableStateOf(false)
        private set
    var startIndex by mutableIntStateOf(0)
        private set
    var choosing by mutableStateOf(false)
        private set
    var autoPlay by mutableStateOf(true)
        private set
    var fullscreen by mutableStateOf(true)
        private set

    private var token = 0
    private var job: Job? = null
    private var series = false
    private var id = 0

    /** Looks up trailers without blocking the info page. An unknown id leaves the button hidden. */
    fun prepare(isSeries: Boolean, rawId: Int) {
        val content = TrailerTmdb.contentId(isSeries, rawId)
        if (content == null) {
            clips = emptyList()
            return
        }
        if (content == (series to id) && clips.isNotEmpty()) return
        series = content.first
        id = content.second
        val mine = ++token
        job?.cancel()
        job = viewModelScope.launch {
            val playback = settingsRepository.current().playback
            val prefs = prefs(playback)
            autoPlay = prefs.autoPlay
            fullscreen = prefs.fullscreen
            val language = playback.trailerLanguage.ifBlank { country.appLanguage() }.take(2).ifBlank { "en" }
            val found = TrailerSelector.order(catalog.load(series, id, language), prefs.copy(preferred = language))
            if (mine != token) return@launch
            clips = found
        }
    }

    fun playBest() {
        if (clips.isEmpty()) return
        startIndex = 0
        choosing = false
        open = true
    }

    fun play(index: Int) {
        if (clips.getOrNull(index) == null) return
        startIndex = index
        choosing = false
        open = true
    }

    fun showChoices() {
        if (clips.size > 1) choosing = true
    }

    fun dismissChoices() {
        choosing = false
    }

    fun close() {
        open = false
    }

    private fun prefs(playback: PlaybackSettings) = TrailerPrefs(
        preferred = playback.trailerLanguage.ifBlank { country.appLanguage() },
        englishFallback = playback.trailerEnglishFallback,
        preferOfficial = playback.trailerPreferOfficial,
        allowTeasers = playback.trailerAllowTeasers,
        autoPlay = playback.trailerAutoPlay,
        fullscreen = playback.trailerFullscreen,
    )
}
