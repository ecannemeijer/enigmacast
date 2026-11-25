package com.enigmacast.domain.xtream

/**
 * Channel numbers in an IPTV category, like SAT-TV bouquets: the first live
 * channel is 1, the next is 2, and so on. A later filter of the same list
 * keeps those numbers. Number entry zaps by this number in the current category.
 */
object IptvChannelNumbers {
    fun live(list: List<XtreamItem>): List<XtreamItem> =
        list.filter { it.section == XtreamSection.LIVE }

    /** 1-based number of [item] in [list], or 0 when it is not a live row of that list. */
    fun numberOf(list: List<XtreamItem>, item: XtreamItem): Int {
        val index = live(list).indexOfFirst { IptvZapList.same(it, item) }
        return if (index >= 0) index + 1 else 0
    }

    /** The live channel with this 1-based number in [list], or null when it does not exist. */
    fun byNumber(list: List<XtreamItem>, number: Int): XtreamItem? {
        if (number <= 0) return null
        return live(list).getOrNull(number - 1)
    }

    /** Copies the list with each live row numbered from 1 in list order. Other rows stay as they are. */
    fun numbered(list: List<XtreamItem>): List<XtreamItem> {
        var n = 0
        return list.map { item ->
            if (item.section != XtreamSection.LIVE) item
            else {
                n += 1
                if (item.number == n) item else item.copy(number = n)
            }
        }
    }
}