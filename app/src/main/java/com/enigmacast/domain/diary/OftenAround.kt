package com.enigmacast.domain.diary

data class OftenChannel(
    val key: String,
    val name: String,
    val seconds: Long,
    val days: Int,
)

/**
 * Channels this device often has on around the current hour.
 * Uses only the local watch diary. Nothing here talks to an account or a server.
 */
object OftenAround {
    /** Seen in this hour window on at least this many different days. */
    const val MIN_DAYS = 2

    /** And for at least this long in total, so a stray minute does not count. */
    const val MIN_SECONDS = 120L

    const val LIMIT = 3

    fun suggestions(enabled: Boolean, days: List<WatchDiaryDay>, hour: Int): List<OftenChannel> {
        if (!enabled || hour !in 0..23 || days.isEmpty()) return emptyList()
        val window = setOf((hour + 23) % 24, hour, (hour + 1) % 24)
        data class Acc(var name: String, var seconds: Long, var days: Int)
        val totals = LinkedHashMap<String, Acc>()
        for (day in days) {
            val seen = LinkedHashSet<String>()
            for (slot in day.slots) {
                if (slot.hour !in window || slot.key.isBlank() || slot.seconds <= 0L) continue
                val acc = totals.getOrPut(slot.key) { Acc(slot.name, 0L, 0) }
                if (slot.name.isNotBlank()) acc.name = slot.name
                acc.seconds += slot.seconds
                if (seen.add(slot.key)) acc.days += 1
            }
        }
        return totals
            .map { (key, acc) -> OftenChannel(key, acc.name.ifBlank { key }, acc.seconds, acc.days) }
            .filter { it.days >= MIN_DAYS && it.seconds >= MIN_SECONDS }
            .sortedByDescending { it.seconds }
            .take(LIMIT)
    }
}
