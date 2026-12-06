package com.enigmacast.domain.player

/**
 * The audio language chosen for a series, so the next episode starts on that language.
 * Kept on this device only. An empty map leaves playback as it was: nothing is applied
 * until the viewer has picked a track for that series.
 */
object SeriesAudio {
    const val MAX_SERIES = 300

    data class Track(val id: String, val language: String = "", val label: String = "")

    /**
     * [map] with [language] for [key], newest last, at most [MAX_SERIES] series.
     * A blank language is not stored, so a track with no language does not become a preference.
     */
    fun remember(map: Map<String, String>, key: String, language: String): Map<String, String> {
        val code = LiveSubtitles.normalizeLanguage(language)
        if (key.isBlank() || code.isBlank()) return map
        val next = LinkedHashMap(map)
        next.remove(key)
        next[key] = code
        while (next.size > MAX_SERIES) next.remove(next.keys.first())
        return next
    }

    /**
     * The track in the remembered language, or null when there is no preference or this
     * episode has no such track. Null means the caller must not change the selection.
     */
    fun pick(language: String?, tracks: List<Track>): Track? {
        val code = LiveSubtitles.normalizeLanguage(language)
        if (code.isBlank() || tracks.isEmpty()) return null
        return tracks.firstOrNull { languageOf(it) == code }
    }

    fun languageOf(track: Track): String =
        LiveSubtitles.normalizeLanguage(track.language).ifBlank { LiveSubtitles.languageFromLabel(track.label) }
}
