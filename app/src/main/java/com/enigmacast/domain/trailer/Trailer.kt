package com.enigmacast.domain.trailer

/**
 * One video TMDB lists for a movie or a series. [size] is the height TMDB recorded
 * (360, 720, 1080, …). It is a hint for ordering, not a promise of the playback resolution.
 */
data class TrailerClip(
    val videoId: String,
    val name: String,
    val site: String,
    val type: String,
    val language: String,
    val country: String,
    val official: Boolean,
    val publishedAt: String,
    val size: Int,
)

/** How trailers are chosen. Defaults match a fresh install. */
data class TrailerPrefs(
    /** Two-letter language, or blank to follow the app language. */
    val preferred: String = "",
    val englishFallback: Boolean = true,
    val preferOfficial: Boolean = true,
    val allowTeasers: Boolean = true,
    val autoPlay: Boolean = true,
    val fullscreen: Boolean = true,
)

object TrailerCache {
    const val TTL_MS = 6 * 60 * 60 * 1000L
    /** A failed lookup is remembered only briefly, so a later open can try again. */
    const val MISS_MS = 10 * 60 * 1000L

    fun key(series: Boolean, id: Int, language: String) =
        "${if (series) "tv" else "movie"}:${kotlin.math.abs(id)}:${language.lowercase()}"

    fun fresh(storedAt: Long, now: Long, ttlMs: Long = TTL_MS) = storedAt > 0 && now - storedAt < ttlMs

    /** When to stamp a memory entry. A miss expires after [MISS_MS], a hit after [TTL_MS]. */
    fun storedAt(now: Long, found: Boolean): Long = if (found) now else now - TTL_MS + MISS_MS
}

object TrailerTmdb {
    fun path(tv: Boolean, id: Int) = if (tv) "/tv/$id/videos" else "/movie/$id/videos"

    /**
     * TMDB's `language` parameter returns only that language, so a Dutch app would see no trailer
     * when the only upload is English. `include_video_language` asks for the preferred language,
     * English, the other app languages, and clips that have no language. The selector ranks them.
     */
    fun videoParams(language: String): List<Pair<String, String>> {
        val preferred = language.lowercase().substringBefore("-").take(2).ifBlank { "en" }
        val include = (listOf(preferred, "en", "nl", "de", "fr", "it", "es", "pl", "tr") + "null")
            .distinct()
            .joinToString(",")
        return listOf("language" to "en-US", "include_video_language" to include)
    }

    /** Real TMDB id. Series rows may store the tv id as a negative number; the sign is not the type. */
    fun contentId(isSeries: Boolean, rawId: Int): Pair<Boolean, Int>? {
        val id = kotlin.math.abs(rawId)
        if (id == 0) return null
        return isSeries to id
    }
}

object TrailerSelector {
    const val MAX_ATTEMPTS = 3
    private val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")

    fun validYouTubeId(id: String) = YOUTUBE_ID.matches(id)

    /**
     * Playable YouTube clips, best first:
     * official trailer in the preferred language, official English trailer, any official trailer,
     * a non-official trailer, then an official teaser.
     */
    fun order(clips: List<TrailerClip>, prefs: TrailerPrefs): List<TrailerClip> {
        val lang = prefs.preferred.lowercase().take(2)
        return clips
            .filter { it.site.equals("YouTube", ignoreCase = true) && validYouTubeId(it.videoId) }
            .map { it to rank(it, lang, prefs) }
            .filter { it.second < 9 }
            .sortedWith(
                compareBy<Pair<TrailerClip, Int>> { it.second }
                    .thenByDescending { it.first.size }
                    .thenByDescending { it.first.publishedAt },
            )
            .map { it.first }
            .distinctBy { it.videoId }
    }

    /** Next clip after a playback failure, or null when the attempt budget or the list is spent. */
    fun nextIndex(index: Int, size: Int, attempts: Int, maxAttempts: Int = MAX_ATTEMPTS): Int? {
        val next = index + 1
        if (attempts >= maxAttempts || next >= size) return null
        return next
    }

    private fun rank(clip: TrailerClip, lang: String, prefs: TrailerPrefs): Int {
        val trailer = clip.type.equals("Trailer", ignoreCase = true)
        val teaser = clip.type.equals("Teaser", ignoreCase = true)
        val countsAsOfficial = clip.official || !prefs.preferOfficial
        val code = clip.language.lowercase().take(2)
        return when {
            trailer && countsAsOfficial && lang.isNotBlank() && code == lang -> 0
            trailer && countsAsOfficial && prefs.englishFallback && code == "en" && lang != "en" -> 1
            trailer && countsAsOfficial -> 2
            trailer -> 3
            teaser && clip.official && prefs.allowTeasers -> 4
            else -> 9
        }
    }
}
