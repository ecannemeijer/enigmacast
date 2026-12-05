package com.enigmacast.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.enigmacast.data.tmdb.TmdbHttp
import com.enigmacast.data.torrent.TorrentLibrary
import com.enigmacast.domain.torrent.TmdbTitle
import com.enigmacast.domain.torrent.TorrentKind
import com.enigmacast.domain.torrent.TorrentOpenRequest
import com.enigmacast.domain.torrent.TorrentTmdb
import com.enigmacast.domain.trailer.TrailerTmdb
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Recommendations for the open film or series. TMDB's similar list fills in when there are none. */
@HiltViewModel
class SimilarViewModel @Inject constructor(
    private val tmdb: TmdbHttp,
    private val library: TorrentLibrary,
) : ViewModel() {
    var titles by mutableStateOf<List<TmdbTitle>>(emptyList())
        private set

    private var key = ""
    private var job: Job? = null

    fun prepare(isSeries: Boolean, rawId: Int) {
        val content = TrailerTmdb.contentId(isSeries, rawId) ?: run {
            titles = emptyList()
            key = ""
            return
        }
        val next = "${content.first}:${content.second}"
        if (next == key) return
        key = next
        titles = emptyList()
        job?.cancel()
        job = viewModelScope.launch {
            val kind = if (content.first) TorrentKind.TV else TorrentKind.MOVIE
            val language = Locale.getDefault().toLanguageTag()
            val recommended = TorrentTmdb.parsePage(
                runCatching { tmdb.recommendations(content.first, content.second, language) }.getOrNull(),
                kind,
            ).items
            val found = recommended.ifEmpty {
                TorrentTmdb.parsePage(
                    runCatching { tmdb.similar(content.first, content.second, language) }.getOrNull(),
                    kind,
                ).items
            }
            if (key != next) return@launch
            titles = found.filter { it.id != content.second && it.title.isNotBlank() }.distinctBy { it.id }.take(15)
        }
    }

    /** Opens the title on the Torrent page (IPTV and live TV have no catalog entry for it). */
    fun openOnTorrent(title: TmdbTitle) {
        library.openRequest.value = TorrentOpenRequest(title)
    }
}
