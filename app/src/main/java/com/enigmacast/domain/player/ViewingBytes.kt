package com.enigmacast.domain.player

import java.util.Locale

/** Bytes read during the viewing that is on now. Counted on the device; nothing is uploaded. */
object ViewingBytes {
    fun add(current: Long, delta: Long): Long {
        if (delta <= 0L) return current.coerceAtLeast(0L)
        val base = current.coerceAtLeast(0L)
        return if (base > Long.MAX_VALUE - delta) Long.MAX_VALUE else base + delta
    }

    /** A new address starts again. The same address (a reconnect) keeps the count. */
    fun rolled(previousUrl: String?, nextUrl: String, bytes: Long): Long =
        if (!previousUrl.isNullOrEmpty() && previousUrl == nextUrl) bytes.coerceAtLeast(0L) else 0L

    fun format(bytes: Long): String {
        val n = bytes.coerceAtLeast(0L)
        return when {
            n < 1024L -> "$n B"
            n < 1024L * 1024L -> unit(n, 1024.0, "KB")
            n < 1024L * 1024L * 1024L -> unit(n, 1024.0 * 1024.0, "MB")
            else -> unit(n, 1024.0 * 1024.0 * 1024.0, "GB")
        }
    }

    private fun unit(bytes: Long, size: Double, suffix: String): String {
        val value = bytes / size
        val text = if (value < 10.0) String.format(Locale.US, "%.1f", value) else String.format(Locale.US, "%.0f", value)
        return "$text $suffix"
    }
}
