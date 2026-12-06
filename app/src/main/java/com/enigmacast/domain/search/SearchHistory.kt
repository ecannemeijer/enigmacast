package com.enigmacast.domain.search

/** Last queries on this device only; no server. */
object SearchHistory {
    const val MAX = 8

    fun push(saved: List<String>, query: String): List<String> {
        val text = query.trim()
        if (text.length < 2) return saved
        val without = saved.filterNot { it.equals(text, ignoreCase = true) }
        return (listOf(text) + without).take(MAX)
    }
}