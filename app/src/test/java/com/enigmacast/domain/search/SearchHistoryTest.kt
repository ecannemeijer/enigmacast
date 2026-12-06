package com.enigmacast.domain.search

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {
    @Test
    fun keepsEightNewestDistinct() {
        var list = emptyList<String>()
        repeat(10) { list = SearchHistory.push(list, "q$it") }
        assertEquals(8, list.size)
        assertEquals("q9", list.first())
    }

    @Test
    fun movesDuplicateToFront() {
        val list = SearchHistory.push(listOf("b", "a"), "b")
        assertEquals(listOf("b", "a"), list)
    }
}