package com.enigmacast.data.trailer

import com.enigmacast.data.tmdb.TmdbHttp
import com.enigmacast.domain.trailer.TrailerCache
import com.enigmacast.domain.trailer.TrailerClip
import com.enigmacast.domain.trailer.TrailerJson
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Trailer lists for the four info pages. A hit stays in memory for six hours; the HTTP body
 * also sits in the shared TMDB disk cache. A miss is remembered for ten minutes.
 */
@Singleton
class TrailerCatalog @Inject constructor(
    private val tmdb: TmdbHttp,
) {
    private data class Entry(val clips: List<TrailerClip>, val at: Long)

    private val memory = ConcurrentHashMap<String, Entry>()

    suspend fun load(series: Boolean, id: Int, language: String): List<TrailerClip> {
        val key = TrailerCache.key(series, id, language)
        val now = System.currentTimeMillis()
        memory[key]?.takeIf { TrailerCache.fresh(it.at, now) }?.let { return it.clips }
        val body = tmdb.videos(series, id, language)
        val clips = TrailerJson.parse(body)
        val found = body != null && clips.isNotEmpty()
        memory[key] = Entry(clips, TrailerCache.storedAt(now, found))
        return clips
    }
}
