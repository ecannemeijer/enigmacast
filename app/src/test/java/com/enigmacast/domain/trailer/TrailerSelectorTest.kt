package com.enigmacast.domain.trailer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailerSelectorTest {
    private val prefs = TrailerPrefs(preferred = "nl")

    private fun clip(
        id: String,
        type: String = "Trailer",
        language: String = "en",
        official: Boolean = true,
        site: String = "YouTube",
        size: Int = 720,
        publishedAt: String = "2024-01-01T00:00:00.000Z",
    ) = TrailerClip(id, type, site, type, language, "US", official, publishedAt, size)

    @Test fun officialPreferredLanguageWins() {
        val ordered = TrailerSelector.order(
            listOf(
                clip("abcdefghijk", language = "en"),
                clip("aaaaaaaaaaa", language = "nl", size = 360),
            ),
            prefs,
        )
        assertEquals("aaaaaaaaaaa", ordered.first().videoId)
    }

    @Test fun englishOfficialIsTheFallback() {
        val ordered = TrailerSelector.order(
            listOf(
                clip("bbbbbbbbbbb", language = "de"),
                clip("ccccccccccc", language = "en"),
            ),
            prefs,
        )
        assertEquals(listOf("ccccccccccc", "bbbbbbbbbbb"), ordered.map { it.videoId })
    }

    @Test fun officialTrailerBeatsUnofficialAndTeaser() {
        val ordered = TrailerSelector.order(
            listOf(
                clip("ddddddddddd", type = "Teaser", language = "nl"),
                clip("eeeeeeeeeee", official = false, language = "nl"),
                clip("fffffffffff", language = "fr"),
            ),
            prefs,
        )
        assertEquals(listOf("fffffffffff", "eeeeeeeeeee", "ddddddddddd"), ordered.map { it.videoId })
    }

    @Test fun teasersStayHiddenWhenATrailerExistsAndTeasersAreOff() {
        val ordered = TrailerSelector.order(
            listOf(clip("ggggggggggg", type = "Teaser", language = "nl"), clip("hhhhhhhhhhh")),
            prefs.copy(allowTeasers = false),
        )
        assertEquals(listOf("hhhhhhhhhhh"), ordered.map { it.videoId })
    }

    @Test fun teaserIsUsedWhenNothingElseExists() {
        val ordered = TrailerSelector.order(listOf(clip("iiiiiiiiiii", type = "Teaser")), prefs)
        assertEquals("iiiiiiiiiii", ordered.single().videoId)
    }

    @Test fun unofficialTeaserIsNotAFallback() {
        assertTrue(
            TrailerSelector.order(listOf(clip("jjjjjjjjjjj", type = "Teaser", official = false)), prefs).isEmpty(),
        )
    }

    @Test fun higherSizeAndNewerDateWinInsideARank() {
        val ordered = TrailerSelector.order(
            listOf(
                clip("kkkkkkkkkkk", language = "nl", size = 720, publishedAt = "2020-01-01"),
                clip("lllllllllll", language = "nl", size = 1080, publishedAt = "2019-01-01"),
                clip("mmmmmmmmmmm", language = "nl", size = 1080, publishedAt = "2024-06-01"),
            ),
            prefs,
        )
        assertEquals("mmmmmmmmmmm", ordered.first().videoId)
    }

    @Test fun rejectsOtherSitesAndBadIds() {
        val ordered = TrailerSelector.order(
            listOf(
                clip("short", language = "nl"),
                clip("nnnnnnnnnnn", site = "Vimeo", language = "nl"),
                clip("ooooooooooo", language = "nl"),
            ),
            prefs,
        )
        assertEquals(listOf("ooooooooooo"), ordered.map { it.videoId })
        assertFalse(TrailerSelector.validYouTubeId("not an id"))
        assertTrue(TrailerSelector.validYouTubeId("ooooooooooo"))
    }

    @Test fun withoutOfficialPreferenceLanguageStillLeads() {
        val ordered = TrailerSelector.order(
            listOf(
                clip("ppppppppppp", language = "nl", official = false, size = 360),
                clip("qqqqqqqqqqq", language = "en", size = 1080),
            ),
            prefs.copy(preferOfficial = false),
        )
        assertEquals("ppppppppppp", ordered.first().videoId)
    }

    @Test fun nextAttemptIsBounded() {
        assertEquals(1, TrailerSelector.nextIndex(0, 4, attempts = 1))
        assertEquals(2, TrailerSelector.nextIndex(1, 4, attempts = 2))
        assertNull(TrailerSelector.nextIndex(2, 4, attempts = 3))
        assertNull(TrailerSelector.nextIndex(3, 4, attempts = 1))
    }

    @Test fun movieAndSeriesUseDifferentPathsAndIds() {
        assertEquals("/movie/550/videos", TrailerTmdb.path(tv = false, id = 550))
        assertEquals("/tv/1396/videos", TrailerTmdb.path(tv = true, id = 1396))
        val params = TrailerTmdb.videoParams("nl").toMap()
        assertEquals("en-US", params["language"])
        val include = params.getValue("include_video_language").split(",")
        assertTrue("nl" in include && "en" in include && "null" in include)
        assertEquals(false to 550, TrailerTmdb.contentId(isSeries = false, rawId = 550))
        assertEquals(true to 1396, TrailerTmdb.contentId(isSeries = true, rawId = -1396))
        assertEquals(true to 42, TrailerTmdb.contentId(isSeries = true, rawId = 42))
        assertNull(TrailerTmdb.contentId(isSeries = false, rawId = 0))
    }

    @Test fun parseKeepsMetadataAndDropsJunk() {
        val body = """
            {"id":550,"results":[
              {"iso_639_1":"nl","iso_3166_1":"NL","name":"Officiële trailer","key":"abcdefghijk","site":"YouTube","size":1080,"type":"Trailer","official":true,"published_at":"2024-05-01T00:00:00.000Z"},
              {"name":"no key","site":"YouTube","type":"Trailer"},
              {"key":"zzzzzzzzzzz","site":"YouTube","type":"Teaser","official":false,"iso_639_1":"en"}
            ]}
        """.trimIndent()
        val clips = TrailerJson.parse(body)
        assertEquals(2, clips.size)
        assertEquals("abcdefghijk", clips[0].videoId)
        assertEquals("nl", clips[0].language)
        assertEquals("NL", clips[0].country)
        assertTrue(clips[0].official)
        assertEquals(1080, clips[0].size)
        assertEquals("Teaser", clips[1].type)
        assertTrue(TrailerJson.parse(null).isEmpty())
        assertTrue(TrailerJson.parse("not json").isEmpty())
    }

    @Test fun cacheKeyIncludesTypeIdAndLanguageAndMissExpiresSooner() {
        assertEquals("movie:10:nl", TrailerCache.key(series = false, id = 10, language = "NL"))
        assertEquals("tv:10:en", TrailerCache.key(series = true, id = -10, language = "en"))
        val now = 1_700_000_000_000L
        val hit = TrailerCache.storedAt(now, found = true)
        val miss = TrailerCache.storedAt(now, found = false)
        assertTrue(TrailerCache.fresh(hit, now + TrailerCache.TTL_MS - 1))
        assertFalse(TrailerCache.fresh(hit, now + TrailerCache.TTL_MS))
        assertTrue(TrailerCache.fresh(miss, now + TrailerCache.MISS_MS - 1))
        assertFalse(TrailerCache.fresh(miss, now + TrailerCache.MISS_MS))
    }
}
