package com.enigmacast.domain.diary

/** Where a watched channel came from, read from the key the diary stored. */
enum class WeekSource { SATELLITE, IPTV }

data class WeekDayBar(
    /** UTC midnight of the diary day, epoch seconds (same buckets as [WatchDiary]). */
    val dayEpochSec: Long,
    val seconds: Long,
    val today: Boolean,
)

data class VodTitleStat(
    val key: String,
    val title: String,
    val seconds: Long,
    /** Distinct episodes watched this week (series only). */
    val episodes: Int,
    val poster: String?,
    val origin: VodOrigin,
    val approximated: Boolean,
)

data class WeekChannelStat(
    val key: String,
    val name: String,
    val seconds: Long,
    val source: WeekSource,
)

/** Parts of the local day, from the diary's hour slots. */
enum class DayPart { NIGHT, MORNING, AFTERNOON, EVENING }

data class WeekStats(
    val thisWeekSeconds: Long,
    val lastWeekSeconds: Long,
    /** Seven days, oldest first, ending today. */
    val days: List<WeekDayBar>,
    val satelliteSeconds: Long,
    val iptvSeconds: Long,
    val topChannels: List<WeekChannelStat>,
    /** Seconds per [DayPart], in enum order. All zero when the diary has no hour slots. */
    val dayParts: List<Long>,
    val streakDays: Int,
    val activeDays: Int,
    val busiestDayEpochSec: Long?,
    val busiestDaySeconds: Long,
    val distinctChannels: Int,
    /** Live TV this week (satellite and IPTV channels). */
    val liveSeconds: Long = 0,
    val filmSeconds: Long = 0,
    val seriesSeconds: Long = 0,
    val topSeries: List<VodTitleStat> = emptyList(),
    val topFilms: List<VodTitleStat> = emptyList(),
    /** Some film or series time this week was estimated from older history. */
    val approximated: Boolean = false,
) {
    val hasThisWeek: Boolean get() = thisWeekSeconds > 0
    val hasAnything: Boolean get() = thisWeekSeconds > 0 || lastWeekSeconds > 0 || topSeries.isNotEmpty() || topFilms.isNotEmpty()
    val hasDayParts: Boolean get() = dayParts.any { it > 0 }
    /** Change against last week in percent, or null when last week has nothing. */
    val changePercent: Int?
        get() = if (lastWeekSeconds <= 0) null else Math.round((thisWeekSeconds - lastWeekSeconds) * 100.0 / lastWeekSeconds).toInt()
}

/**
 * The weekly viewing page: totals, per-day bars, satellite vs IPTV, top channels, time of day.
 * Built only from the local watch diary (kept 14 days), so this week and last week both fit.
 */
object WeekStatsBuilder {
    private const val DAY = 86_400L

    fun sourceOf(key: String): WeekSource =
        if (Regex("^\\d+:[0-9A-Fa-f]+:").containsMatchIn(key.trim())) WeekSource.SATELLITE else WeekSource.IPTV

    fun dayPartOf(hour: Int): DayPart = when (hour) {
        in 0..5 -> DayPart.NIGHT
        in 6..11 -> DayPart.MORNING
        in 12..17 -> DayPart.AFTERNOON
        else -> DayPart.EVENING
    }

    fun build(days: List<WatchDiaryDay>, nowSec: Long, topLimit: Int = 5, vod: List<VodWatchDay> = emptyList()): WeekStats {
        val today = WatchDiary.dayStart(nowSec)
        val byDay = days.associateBy { it.dayEpochSec }
        val vodByDay = vod.associateBy { it.dayEpochSec }
        fun liveOf(day: Long): Long = byDay[day]?.channels?.sumOf { it.seconds } ?: 0L
        fun vodOf(day: Long): Long = vodByDay[day]?.items?.sumOf { it.seconds } ?: 0L
        fun secondsOf(day: Long): Long = liveOf(day) + vodOf(day)

        val bars = (6 downTo 0).map { back ->
            val d = today - back * DAY
            WeekDayBar(d, secondsOf(d), back == 0)
        }
        val thisWeek = bars.sumOf { it.seconds }
        val lastWeek = (13 downTo 7).sumOf { back -> secondsOf(today - back * DAY) }
        val liveWeek = (6 downTo 0).sumOf { back -> liveOf(today - back * DAY) }

        val totals = LinkedHashMap<String, WeekChannelStat>()
        val parts = LongArray(DayPart.entries.size)
        var sat = 0L
        var iptv = 0L
        for (bar in bars) {
            val day = byDay[bar.dayEpochSec] ?: continue
            for (ch in day.channels) {
                if (ch.seconds <= 0) continue
                val src = sourceOf(ch.key)
                if (src == WeekSource.SATELLITE) sat += ch.seconds else iptv += ch.seconds
                val prev = totals[ch.key]
                totals[ch.key] = WeekChannelStat(
                    ch.key,
                    if (ch.name.isNotBlank()) ch.name else prev?.name ?: ch.key,
                    (prev?.seconds ?: 0L) + ch.seconds,
                    src,
                )
            }
            for (slot in day.slots) {
                if (slot.hour in 0..23 && slot.seconds > 0) parts[dayPartOf(slot.hour).ordinal] += slot.seconds
            }
        }

        // Films and series this week, series aggregated by series, films by title.
        class Acc(var title: String, var seconds: Long, val episodes: LinkedHashSet<String>, var poster: String?, var origin: VodOrigin, var approx: Boolean, val kind: VodKind)
        val vodTotals = LinkedHashMap<String, Acc>()
        for (bar in bars) {
            val day = vodByDay[bar.dayEpochSec] ?: continue
            for (it in day.items) {
                if (it.seconds <= 0) continue
                val acc = vodTotals.getOrPut(it.key) { Acc(it.title, 0L, LinkedHashSet(), it.poster, it.origin, false, it.kind) }
                acc.seconds += it.seconds
                if (it.title.isNotBlank()) acc.title = it.title
                acc.episodes += it.episodes
                if (acc.poster == null) acc.poster = it.poster
                if (it.approximated) acc.approx = true
                if (!it.approximated) acc.origin = it.origin
            }
        }
        fun top(kind: VodKind) = vodTotals.entries.filter { it.value.kind == kind }.sortedByDescending { it.value.seconds }.take(topLimit).map { (k, a) ->
            VodTitleStat(k, a.title.ifBlank { k }, a.seconds, a.episodes.size, a.poster, a.origin, a.approx)
        }
        val filmSeconds = vodTotals.values.filter { it.kind == VodKind.FILM }.sumOf { it.seconds }
        val seriesSeconds = vodTotals.values.filter { it.kind == VodKind.SERIES }.sumOf { it.seconds }

        // Streak: days in a row with viewing, ending today, or yesterday when today has nothing yet.
        var streak = 0
        var cursor = if (secondsOf(today) > 0) today else today - DAY
        while (secondsOf(cursor) > 0 && streak < 14) {
            streak++
            cursor -= DAY
        }

        val busiest = bars.filter { it.seconds > 0 }.maxByOrNull { it.seconds }
        return WeekStats(
            thisWeekSeconds = thisWeek,
            lastWeekSeconds = lastWeek,
            days = bars,
            satelliteSeconds = sat,
            iptvSeconds = iptv,
            topChannels = totals.values.sortedByDescending { it.seconds }.take(topLimit),
            dayParts = parts.toList(),
            streakDays = streak,
            activeDays = bars.count { it.seconds > 0 },
            busiestDayEpochSec = busiest?.dayEpochSec,
            busiestDaySeconds = busiest?.seconds ?: 0L,
            distinctChannels = totals.size,
            liveSeconds = liveWeek,
            filmSeconds = filmSeconds,
            seriesSeconds = seriesSeconds,
            topSeries = top(VodKind.SERIES),
            topFilms = top(VodKind.FILM),
            approximated = vodTotals.values.any { it.approx },
        )
    }
}