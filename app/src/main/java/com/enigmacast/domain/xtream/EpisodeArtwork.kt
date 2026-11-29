package com.enigmacast.domain.xtream

/**
 * Artwork and header text for an IPTV episode card / series info page.
 * Only real URLs (the playlist's or TMDB's) are used; nothing is invented.
 */
object EpisodeArtwork {
    /**
     * First available image: the episode's own, then the season cover, the series
     * backdrop, the series cover, then a TMDB episode still.
     */
    fun url(
        episodeCover: String,
        seasonCover: String? = null,
        seriesBackdrop: String? = null,
        seriesCover: String? = null,
        tmdbStill: String? = null,
    ): String? = candidates(episodeCover, seasonCover, seriesBackdrop, seriesCover, tmdbStill).firstOrNull()

    /** The same sources as [url], in preference order, without blanks or duplicates. */
    fun candidates(
        episodeCover: String,
        seasonCover: String? = null,
        seriesBackdrop: String? = null,
        seriesCover: String? = null,
        tmdbStill: String? = null,
    ): List<String> = listOf(episodeCover, seasonCover, seriesBackdrop, seriesCover, tmdbStill)
        .map { it?.trim().orEmpty() }
        .filter { it.isNotBlank() }
        .distinct()

    /** The episode plot when the playlist (or TMDB) has one, otherwise the series plot. */
    fun headerPlot(episodePlot: String, seriesPlot: String): String =
        episodePlot.trim().ifBlank { seriesPlot.trim() }

    /**
     * A playlist image field: a full HTTP(S) address, or a TMDB still path (`/abc.jpg`).
     * Anything else is ignored so we never build a made-up URL.
     */
    fun imageUrl(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.equals("null", true) || value.equals("n/a", true)) return null
        if (value.startsWith("http://", true) || value.startsWith("https://", true)) return value
        if (value.startsWith("/")) return "https://image.tmdb.org/t/p/w300$value"
        return null
    }

    /**
     * Minutes from `duration_secs`, a `HH:MM:SS` / `MM:SS` clock, or a minutes field
     * (`episode_run_time` / `runtime`). Null when none of those is a usable length.
     */
    fun runtimeMin(durationSecs: Int?, clock: String?, minutesField: Int?): Int? {
        if (durationSecs != null && durationSecs > 0) return (durationSecs / 60).coerceAtLeast(1)
        clockToMinutes(clock)?.let { return it }
        return minutesField?.takeIf { it > 0 }
    }

    fun clockToMinutes(raw: String?): Int? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        if (':' in value) {
            val parts = value.split(':').map { it.trim().toIntOrNull() }
            if (parts.any { it == null }) return null
            val nums = parts.map { it!! }
            val secs = when (nums.size) {
                3 -> nums[0] * 3600 + nums[1] * 60 + nums[2]
                2 -> nums[0] * 60 + nums[1]
                else -> return null
            }
            return if (secs > 0) (secs / 60).coerceAtLeast(1) else null
        }
        return value.takeWhile { it.isDigit() }.toIntOrNull()?.takeIf { it > 0 }
    }

    /** A usable air date; empty, zero and placeholder values are dropped. */
    fun formatAirDate(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.startsWith("0000") || value == "0" || value.equals("n/a", true)) return null
        return value.takeIf { it.length >= 4 }
    }
}

/** Seasons and episodes from one `get_series_info` answer. */
data class XtreamSeriesDetail(
    val episodes: List<XtreamEpisode>,
    val seasonCovers: Map<Int, String> = emptyMap(),
)
