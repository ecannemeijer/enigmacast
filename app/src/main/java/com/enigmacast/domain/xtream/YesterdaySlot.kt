package com.enigmacast.domain.xtream

import java.time.Instant
import java.time.ZoneId

/**
 * The programme that was on at this clock time yesterday.
 * Playback still goes through [Catchup]: this only finds the listing.
 */
object YesterdaySlot {
    /**
     * The listing that covered the same local time yesterday.
     * When two overlap, the one that started later is the one that was on.
     */
    fun programme(events: List<XtreamEpg>, nowSec: Long, zone: ZoneId): XtreamEpg? {
        if (nowSec <= 0L || events.isEmpty()) return null
        val then = Instant.ofEpochSecond(nowSec).atZone(zone).minusDays(1).toEpochSecond()
        return events.filter { it.startSec <= then && then < it.endSec }.maxByOrNull { it.startSec }
    }
}
