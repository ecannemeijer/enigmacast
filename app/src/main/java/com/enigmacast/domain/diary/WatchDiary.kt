package com.enigmacast.domain.diary

import kotlinx.serialization.Serializable

@Serializable
data class WatchDiaryChannel(
    val key: String,
    val name: String,
    val seconds: Long = 0,
)

/** One local calendar day (UTC midnight of that day in epoch seconds). */
@Serializable
data class WatchDiaryDay(
    val dayEpochSec: Long,
    val channels: List<WatchDiaryChannel> = emptyList(),
)

data class WatchDiarySummary(
    val weekSeconds: Long,
    val topChannels: List<WatchDiaryChannel>,
)

object WatchDiary {
    const val TICK_SEC = 60L
    private const val WEEK_SEC = 7L * 24 * 3600

    fun dayStart(epochSec: Long): Long = epochSec - (epochSec % 86_400)

    fun addSeconds(
        days: List<WatchDiaryDay>,
        dayStartSec: Long,
        channelKey: String,
        channelName: String,
        seconds: Long,
    ): List<WatchDiaryDay> {
        if (channelKey.isBlank() || seconds <= 0) return days
        val name = channelName.ifBlank { channelKey }
        val idx = days.indexOfFirst { it.dayEpochSec == dayStartSec }
        val day = if (idx >= 0) days[idx] else WatchDiaryDay(dayStartSec)
        val chIdx = day.channels.indexOfFirst { it.key == channelKey }
        val channels = day.channels.toMutableList()
        if (chIdx >= 0) {
            val cur = channels[chIdx]
            channels[chIdx] = cur.copy(seconds = cur.seconds + seconds, name = name)
        } else {
            channels += WatchDiaryChannel(channelKey, name, seconds)
        }
        val next = day.copy(channels = channels.sortedByDescending { it.seconds })
        return if (idx >= 0) days.toMutableList().apply { set(idx, next) } else days + next
    }

    fun trim(days: List<WatchDiaryDay>, nowSec: Long, keepDays: Int = 14): List<WatchDiaryDay> {
        val oldest = dayStart(nowSec - keepDays * 86_400L)
        return days.filter { it.dayEpochSec >= oldest }.sortedByDescending { it.dayEpochSec }
    }

    fun summarize(days: List<WatchDiaryDay>, nowSec: Long): WatchDiarySummary {
        val since = nowSec - WEEK_SEC
        val totals = LinkedHashMap<String, WatchDiaryChannel>()
        var week = 0L
        for (day in days) {
            if (day.dayEpochSec + 86_400 <= since) continue
            for (ch in day.channels) {
                week += ch.seconds
                val prev = totals[ch.key]
                totals[ch.key] = WatchDiaryChannel(
                    ch.key,
                    if (prev?.name.isNullOrBlank()) ch.name else prev!!.name,
                    (prev?.seconds ?: 0) + ch.seconds,
                )
            }
        }
        val top = totals.values.sortedByDescending { it.seconds }.take(3)
        return WatchDiarySummary(week, top)
    }
}