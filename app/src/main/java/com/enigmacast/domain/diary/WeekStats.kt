package com.enigmacast.domain.diary

/** Where a watched channel came from, read from the key the diary stored. */
enum class WeekSource { SATELLITE, IPTV }

data class WeekDayBar(
    /** UTC midnight of the diary day, epoch seconds (same buckets as [WatchDiary]). */
    val dayEpochSec: Long,
    val seconds: Long,
    val today: Boolean,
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
) {
    val hasThisWeek: Boolean get() = thisWeekSeconds > 0
    val hasAnything: Boolean get() = thisWeekSeconds > 0 || lastWeekSeconds > 0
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

    fun build(days: List<WatchDiaryDay>, nowSec: Long, topLimit: Int = 5): WeekStats {
        val today = WatchDiary.dayStart(nowSec)
        val byDay = days.associateBy { it.dayEpochSec }
        fun secondsOf(day: Long): Long = byDay[day]?.channels?.sumOf { it.seconds } ?: 0L

        val bars = (6 downTo 0).map { back ->
            val d = today - back * DAY
            WeekDayBar(d, secondsOf(d), back == 0)
        }
        val thisWeek = bars.sumOf { it.seconds }
        val lastWeek = (13 downTo 7).sumOf { back -> secondsOf(today - back * DAY) }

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
        )
    }
}
