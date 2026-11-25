package com.enigmacast.domain.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvChannelNumbersTest {
    private fun live(id: String, number: Int = 0, provider: String = "a", category: String = "sport") =
        XtreamItem(id, "ch$id", XtreamSection.LIVE, category, number = number, providerId = provider)

    private fun movie(id: String) =
        XtreamItem(id, "film$id", XtreamSection.MOVIES, "films")

    @Test fun numberedStartsAtOneAndIgnoresProviderNumbers() {
        val raw = listOf(live("a", 105), live("b", 106), live("c", 7))
        val numbered = IptvChannelNumbers.numbered(raw)
        assertEquals(listOf(1, 2, 3), numbered.map { it.number })
        assertEquals(listOf("a", "b", "c"), numbered.map { it.id })
    }

    @Test fun moviesDoNotTakeALiveNumber() {
        val numbered = IptvChannelNumbers.numbered(listOf(live("a", 9), movie("m"), live("b", 20)))
        assertEquals(1, numbered[0].number)
        assertEquals(0, numbered[1].number)
        assertEquals(2, numbered[2].number)
    }

    @Test fun numberOfIsThePositionInTheCategory() {
        val list = IptvChannelNumbers.numbered(listOf(live("a", 80), live("b", 81), live("c", 82)))
        assertEquals(1, IptvChannelNumbers.numberOf(list, live("a")))
        assertEquals(2, IptvChannelNumbers.numberOf(list, live("b")))
        assertEquals(3, IptvChannelNumbers.numberOf(list, live("c")))
        assertEquals(0, IptvChannelNumbers.numberOf(list, live("missing")))
        assertEquals(0, IptvChannelNumbers.numberOf(list, live("b", provider = "other")))
    }

    @Test fun aFilteredSubsetKeepsTheOriginalNumbers() {
        val full = IptvChannelNumbers.numbered(listOf(live("a"), live("b"), live("c"), live("d")))
        val filtered = full.filter { it.id == "b" || it.id == "d" }
        assertEquals(listOf(2, 4), filtered.map { it.number })
        assertEquals(2, IptvChannelNumbers.numberOf(full, filtered[0]))
        assertEquals(4, IptvChannelNumbers.numberOf(full, filtered[1]))
        // Numbering the subset again would be wrong: 2 and 4 must stay 2 and 4.
        assertEquals(listOf(1, 2), IptvChannelNumbers.numbered(filtered).map { it.number })
    }

    @Test fun byNumberResolvesInTheCurrentCategory() {
        val list = IptvChannelNumbers.numbered(listOf(live("a"), live("b"), live("c")))
        assertEquals("a", IptvChannelNumbers.byNumber(list, 1)?.id)
        assertEquals("c", IptvChannelNumbers.byNumber(list, 3)?.id)
        assertNull(IptvChannelNumbers.byNumber(list, 0))
        assertNull(IptvChannelNumbers.byNumber(list, 4))
        assertNull(IptvChannelNumbers.byNumber(emptyList(), 1))
        assertTrue(IptvChannelNumbers.byNumber(list, 2)?.let { IptvZapList.same(it, live("b")) } == true)
    }
}