package com.enigmacast.domain.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeArtworkTest {
    @Test
    fun prefersEpisodeImageThenSeasonThenSeriesThenTmdb() {
        assertEquals("http://ep.jpg", EpisodeArtwork.url("http://ep.jpg", "http://s.jpg", "http://bd.jpg", "http://c.jpg", "http://t.jpg"))
        assertEquals("http://s.jpg", EpisodeArtwork.url("", "http://s.jpg", "http://bd.jpg", "http://c.jpg", "http://t.jpg"))
        assertEquals("http://bd.jpg", EpisodeArtwork.url("  ", null, "http://bd.jpg", "http://c.jpg", "http://t.jpg"))
        assertEquals("http://c.jpg", EpisodeArtwork.url("", "", "", "http://c.jpg", "http://t.jpg"))
        assertEquals("http://t.jpg", EpisodeArtwork.url("", null, null, null, "http://t.jpg"))
        assertNull(EpisodeArtwork.url("", null, "  ", null, null))
        assertEquals(
            listOf("http://ep.jpg", "http://s.jpg", "http://bd.jpg"),
            EpisodeArtwork.candidates("http://ep.jpg", "http://s.jpg", "http://bd.jpg", "http://ep.jpg", ""),
        )
    }

    @Test
    fun headerPlotFallsBackToTheSeries() {
        assertEquals("Episode beat.", EpisodeArtwork.headerPlot("  Episode beat. ", "The show."))
        assertEquals("The show.", EpisodeArtwork.headerPlot("", "The show."))
        assertEquals("The show.", EpisodeArtwork.headerPlot("   ", "The show."))
        assertEquals("", EpisodeArtwork.headerPlot("", ""))
    }

    @Test
    fun imageUrlKeepsHttpAndTmdbPathsOnly() {
        assertEquals("http://x/c.jpg", EpisodeArtwork.imageUrl(" http://x/c.jpg "))
        assertEquals("https://cdn/c.jpg", EpisodeArtwork.imageUrl("https://cdn/c.jpg"))
        assertEquals("https://image.tmdb.org/t/p/w300/abc.jpg", EpisodeArtwork.imageUrl("/abc.jpg"))
        assertNull(EpisodeArtwork.imageUrl("abc.jpg"))
        assertNull(EpisodeArtwork.imageUrl("n/a"))
        assertNull(EpisodeArtwork.imageUrl("null"))
        assertNull(EpisodeArtwork.imageUrl(""))
        assertNull(EpisodeArtwork.imageUrl(null))
    }

    @Test
    fun runtimeReadsSecondsClockAndMinutes() {
        assertEquals(40, EpisodeArtwork.runtimeMin(2400, null, null))
        assertEquals(1, EpisodeArtwork.runtimeMin(30, "45:00", 50))
        assertEquals(45, EpisodeArtwork.runtimeMin(null, "45:00", 50))
        assertEquals(82, EpisodeArtwork.runtimeMin(null, "01:22:00", null))
        assertEquals(50, EpisodeArtwork.runtimeMin(null, null, 50))
        assertNull(EpisodeArtwork.runtimeMin(null, "", null))
        assertNull(EpisodeArtwork.runtimeMin(0, null, 0))
    }

    @Test
    fun airDateDropsPlaceholders() {
        assertEquals("2022-03-15", EpisodeArtwork.formatAirDate(" 2022-03-15 "))
        assertNull(EpisodeArtwork.formatAirDate("0000-00-00"))
        assertNull(EpisodeArtwork.formatAirDate("0"))
        assertNull(EpisodeArtwork.formatAirDate("n/a"))
        assertNull(EpisodeArtwork.formatAirDate("  "))
    }
}

class XtreamEpisodeInfoTest {
    @Test
    fun readsCoverBigDurationAndAirDate() {
        val body = """
            {"seasons":[{"season_number":1,"cover_big":"http://s/1.jpg","cover":"http://s/1-small.jpg"}],
             "episodes":{"1":[
               {"id":"11","episode_num":1,"title":"Show - S01E01 - Pilot","season":1,"container_extension":"mkv",
                "info":{"movie_image":"http://ep/1.jpg","plot":"  The start. ","duration_secs":2400,"air_date":"2022-03-15"}},
               {"id":"12","episode_num":2,"title":"E2","season":1,"container_extension":"mkv",
                "info":{"cover_big":"http://ep/2.jpg","duration":"45:00","releasedate":"2022-03-22"}},
               {"id":"13","episode_num":3,"title":"E3","season":1,"container_extension":"mkv",
                "info":{"still_path":"/still3.jpg","episode_run_time":42}}
             ]}}
        """.trimIndent()
        val episodes = XtreamJson.episodes(body)
        val first = episodes.first { it.id == "11" }
        assertEquals("http://ep/1.jpg", first.cover)
        assertEquals("The start.", first.plot)
        assertEquals(40, first.runtimeMin)
        assertEquals("2022-03-15", first.airDate)
        val second = episodes.first { it.id == "12" }
        assertEquals("http://ep/2.jpg", second.cover)
        assertEquals(45, second.runtimeMin)
        assertEquals("2022-03-22", second.airDate)
        val third = episodes.first { it.id == "13" }
        assertEquals("https://image.tmdb.org/t/p/w300/still3.jpg", third.cover)
        assertEquals(42, third.runtimeMin)
        assertEquals(mapOf(1 to "http://s/1.jpg"), XtreamJson.seasonCovers(body))
    }

    @Test
    fun durationSecsCanBeANumber() {
        val eps = XtreamJson.episodes("""{"episodes":{"1":[{"id":"1","episode_num":1,"title":"A","season":1,"info":{"duration_secs":1500,"season_number":1}}]}}""")
        assertEquals(25, eps.single().runtimeMin)
    }

    @Test
    fun seasonCoverIsIgnoredWhenItIsNotAnImage() {
        assertTrue(XtreamJson.seasonCovers("""{"seasons":[{"season_number":1,"overview":"A quiet town."}]}""").isEmpty())
    }
}
