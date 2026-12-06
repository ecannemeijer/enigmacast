package com.enigmacast.domain.xtream

/**
 * How old a stored playlist refresh is. [loadedAtMs] is the stamp the app already kept.
 * No clock is read here, so a test can pass both times.
 */
object RefreshAge {
    enum class Unit { NONE, NOW, MINUTES, HOURS, DAYS }

    data class Label(val unit: Unit, val count: Int)

    fun of(loadedAtMs: Long, nowMs: Long): Label {
        if (loadedAtMs <= 0L || nowMs < loadedAtMs) return Label(Unit.NONE, 0)
        val minutes = (nowMs - loadedAtMs) / 60_000L
        return when {
            minutes < 1L -> Label(Unit.NOW, 0)
            minutes < 60L -> Label(Unit.MINUTES, minutes.toInt())
            minutes < 24 * 60L -> Label(Unit.HOURS, (minutes / 60L).toInt())
            else -> Label(Unit.DAYS, (minutes / (24 * 60L)).toInt().coerceAtLeast(1))
        }
    }
}
