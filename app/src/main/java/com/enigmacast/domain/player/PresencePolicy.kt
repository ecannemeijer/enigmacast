package com.enigmacast.domain.player

/**
 * When to ask if anyone is still watching. Playback that nobody touches keeps a tuner or an
 * IPTV connection open. The prompt itself does not stop anything; closing the app is a separate,
 * explicit choice and uses the same exit path as the sleep timer.
 *
 * 0 is off. Missing settings stay off, so existing playback is unchanged.
 */
object PresencePolicy {
    const val OFF = 0
    val CHOICES = listOf(OFF, 90, 120, 180, 240)

    fun sanitize(minutes: Int): Int = if (minutes in CHOICES) minutes else OFF

    /**
     * True when something has been playing since [playingSinceMs] and the last key
     * ([lastInputMs], or the start of playback when that is later) is at least [minutes] ago.
     * A key from before playback started does not count as fresh attention.
     */
    fun due(minutes: Int, playingSinceMs: Long, lastInputMs: Long, nowMs: Long): Boolean {
        val window = sanitize(minutes)
        if (window <= 0 || playingSinceMs <= 0L || nowMs < playingSinceMs) return false
        val idleFrom = maxOf(playingSinceMs, lastInputMs)
        return nowMs - idleFrom >= window * 60_000L
    }
}
