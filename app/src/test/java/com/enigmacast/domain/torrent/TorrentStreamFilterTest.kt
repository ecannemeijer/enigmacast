package com.enigmacast.domain.torrent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentStreamFilterTest {
    private fun s(
        name: String,
        title: String = name,
        res: Int = 1080,
        size: Long? = 2_000_000_000L,
        filename: String? = null,
        seeders: Int? = 10,
    ) = TorrentStream(name, title, "hash-$name", 0, null, emptyList(), seeders, size, res, filename)

    @Test fun blankQueryKeepsEveryStreamInOrder() {
        val list = listOf(s("A"), s("B"), s("C"))
        assertEquals(list, TorrentStreamFilter.filter(list, "  "))
        assertEquals(list, TorrentStreamFilter.filter(list, ""))
    }

    @Test fun titleMatchIsCaseInsensitive() {
        val list = listOf(
            s("Movie.2024.1080p.BluRay", title = "Movie.2024.1080p.BluRay\n👤 40"),
            s("Other.720p.WEB"),
        )
        assertEquals(listOf("Movie.2024.1080p.BluRay"), TorrentStreamFilter.filter(list, "bluray").map { it.name })
    }

    @Test fun qualityTextMatches1080And4K() {
        val list = listOf(s("hd", res = 1080), s("uhd", res = 2160, size = 8L shl 30), s("sd", res = 480))
        assertEquals(listOf("hd"), TorrentStreamFilter.filter(list, "1080").map { it.name })
        assertEquals(listOf("uhd"), TorrentStreamFilter.filter(list, "4k").map { it.name })
        assertEquals(listOf("uhd"), TorrentStreamFilter.filter(list, "2160p").map { it.name })
    }

    @Test fun sizeTextMatchesDisplayedGbAndMb() {
        val list = listOf(
            s("big", size = (15L shl 30) / 10), // 1.5 GB
            s("mid", size = 700L shl 20),       // 700 MB
        )
        assertEquals(listOf("big"), TorrentStreamFilter.filter(list, "1.5 GB").map { it.name })
        assertEquals(listOf("mid"), TorrentStreamFilter.filter(list, "700 MB").map { it.name })
    }

    @Test fun severalWordsMustAllMatch() {
        val list = listOf(
            s("Movie.2024.1080p.BluRay", res = 1080, size = 3L shl 30),
            s("Movie.2024.720p.BluRay", res = 720, size = 1L shl 30),
            s("Movie.2024.1080p.WEB", res = 1080, size = 2L shl 30),
        )
        assertEquals(listOf("Movie.2024.1080p.BluRay"), TorrentStreamFilter.filter(list, "bluray 1080").map { it.name })
    }

    @Test fun noMatchReturnsEmptyAndKeepsSourceListUntouched() {
        val list = listOf(s("A"), s("B"))
        assertTrue(TorrentStreamFilter.filter(list, "zzz-missing").isEmpty())
        assertEquals(2, list.size)
    }
}