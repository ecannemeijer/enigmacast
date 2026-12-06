package com.enigmacast.domain.reminder

import java.time.Instant
import java.time.ZoneId

/** AutoSwitch stays on the current channel during quiet hours (default off). */
object QuietHours {
    const val OFF = 0

    fun minutesOfDay(epochSec: Long, zone: ZoneId = ZoneId.systemDefault()): Int {
        val time = Instant.ofEpochSecond(epochSec).atZone(zone).toLocalTime()
        return time.hour * 60 + time.minute
    }

    /**
     * [startMinutes] and [endMinutes] are minutes from midnight (same encoding as wind-down).
     * Both 0 or equal means off.
     */
    fun blocks(nowMinutes: Int, startMinutes: Int, endMinutes: Int): Boolean {
        if (startMinutes == OFF || endMinutes == OFF || startMinutes == endMinutes) return false
        return if (startMinutes < endMinutes) {
            nowMinutes in startMinutes until endMinutes
        } else {
            nowMinutes >= startMinutes || nowMinutes < endMinutes
        }
    }
}