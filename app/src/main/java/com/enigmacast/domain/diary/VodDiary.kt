package com.enigmacast.domain.diary

import kotlinx.serialization.Serializable

/** Film or series episode. */
@Serializable
enum class VodKind { FILM, SERIES }

/** Generic origin of a film or episode. Never an addon or provider name. */
@Serializable
enum class VodOrigin { IPTV, ADDON, TORRENT }

/** One film, or one series (episodes aggregated), watched on one day. Local to this device. */
@Serializable
data class VodWatchEntry(
    val key: String,
    val title: String,
    val kind: VodKind,
    val origin: VodOrigin,
    val seconds: Long = 0,
    /** Episode ids watched that day (series only), for the episode count. */
    val episodes: List<String> = emptyList(),
    val poster: String? = null,
    /** Derived from older watch history instead of measured playing time. */
    val approximated: Boolean = false,
)

@Serializable
data class VodWatchDay(
    val dayEpochSec: Long,
    val items: List<VodWatchEntry> = emptyList(),
)

/** What a player reports while a film or episode is open. */
data class VodNow(
    val key: String,
    val title: String,
    val kind: VodKind,
    val origin: VodOrigin,
    val episodeId: String? = null,
    val poster: String? = null,
)

object VodDiary {
    fun filmKey(source: String, id: String) = "m/$source/$id"
    fun seriesKey(source: String, seriesId: String) = "s/$source/$seriesId"

    fun originOfSource(source: String, addon: Boolean = false): VodOrigin = when {
        source != "torrent" -> VodOrigin.IPTV
        addon -> VodOrigin.ADDON
        else -> VodOrigin.TORRENT
    }

    fun addSeconds(
        days: List<VodWatchDay>,
        dayStartSec: Long,
        now: VodNow,
        seconds: Long,
        approximated: Boolean = false,
    ): List<VodWatchDay> {
        if (now.key.isBlank() || seconds <= 0) return days
        val idx = days.indexOfFirst { it.dayEpochSec == dayStartSec }
        val day = if (idx >= 0) days[idx] else VodWatchDay(dayStartSec)
        val items = day.items.toMutableList()
        val i = items.indexOfFirst { it.key == now.key }
        val episode = now.episodeId?.takeIf { it.isNotBlank() && now.kind == VodKind.SERIES }
        if (i >= 0) {
            val cur = items[i]
            items[i] = cur.copy(
                seconds = cur.seconds + seconds,
                title = now.title.ifBlank { cur.title },
                episodes = if (episode != null && episode !in cur.episodes) cur.episodes + episode else cur.episodes,
                poster = cur.poster ?: now.poster,
                // Measured time makes the entry measured; approximated stays only while all of it is.
                approximated = cur.approximated && approximated,
                origin = if (approximated) cur.origin else now.origin,
            )
        } else {
            items += VodWatchEntry(
                key = now.key,
                title = now.title.ifBlank { now.key },
                kind = now.kind,
                origin = now.origin,
                seconds = seconds,
                episodes = listOfNotNull(episode),
                poster = now.poster,
                approximated = approximated,
            )
        }
        val next = day.copy(items = items.sortedByDescending { it.seconds })
        return if (idx >= 0) days.toMutableList().apply { set(idx, next) } else days + next
    }

    fun trim(days: List<VodWatchDay>, nowSec: Long, keepDays: Int = 14): List<VodWatchDay> {
        val oldest = WatchDiary.dayStart(nowSec - keepDays * 86_400L)
        return days.filter { it.dayEpochSec >= oldest && it.items.isNotEmpty() }.sortedByDescending { it.dayEpochSec }
    }
}
