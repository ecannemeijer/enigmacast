package com.enigmacast.domain.diary

import com.enigmacast.data.db.EpisodeHistoryRow
import com.enigmacast.data.db.IptvLibraryRow
import com.enigmacast.data.db.IptvResumeRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VodDiaryTest {
    private val day = 86_400L
    private val today = WatchDiary.dayStart(1_800_000_000L)
    private val now = today + 20 * 3600

    private fun series(source: String, sid: String, title: String, ep: String) =
        VodNow(VodDiary.seriesKey(source, sid), title, VodKind.SERIES, VodDiary.originOfSource(source), episodeId = ep)

    private fun film(source: String, id: String, title: String) =
        VodNow(VodDiary.filmKey(source, id), title, VodKind.FILM, VodDiary.originOfSource(source))

    @Test
    fun seriesAggregateBySeriesAndCountDistinctEpisodes() {
        var vod = emptyList<VodWatchDay>()
        vod = VodDiary.addSeconds(vod, today, series("abc", "7", "Dark", "e1"), 1200)
        vod = VodDiary.addSeconds(vod, today - day, series("abc", "7", "Dark", "e2"), 600)
        vod = VodDiary.addSeconds(vod, today, series("abc", "7", "Dark", "e2"), 300)
        vod = VodDiary.addSeconds(vod, today, series("abc", "9", "Loki", "x1"), 900)
        vod = VodDiary.addSeconds(vod, today, film("abc", "55", "Dune"), 5000)
        val stats = WeekStatsBuilder.build(emptyList(), now, vod = vod)
        assertEquals(listOf("Dark", "Loki"), stats.topSeries.map { it.title })
        assertEquals(2100L, stats.topSeries[0].seconds)
        assertEquals(2, stats.topSeries[0].episodes)
        assertEquals(1, stats.topSeries[1].episodes)
        assertEquals(listOf("Dune"), stats.topFilms.map { it.title })
        assertEquals(2100L + 900L, stats.seriesSeconds)
        assertEquals(5000L, stats.filmSeconds)
        assertEquals(8000L, stats.thisWeekSeconds)
        assertEquals(0L, stats.liveSeconds)
    }

    @Test
    fun liveFilmsAndSeriesSplitAndDayBarsIncludeVod() {
        val sat = "1:0:1:1234:3E8:1:C00000:0:0:0"
        val live = WatchDiary.addSeconds(emptyList(), today, sat, "NPO 1", 3600)
        var vod = VodDiary.addSeconds(emptyList(), today, film("abc", "1", "Film"), 1800)
        vod = VodDiary.addSeconds(vod, today - 8 * day, series("abc", "2", "Show", "a"), 1200)
        val stats = WeekStatsBuilder.build(live, now, vod = vod)
        assertEquals(3600L, stats.liveSeconds)
        assertEquals(1800L, stats.filmSeconds)
        assertEquals(0L, stats.seriesSeconds)
        assertEquals(5400L, stats.thisWeekSeconds)
        assertEquals(1200L, stats.lastWeekSeconds)
        assertEquals(5400L, stats.days.last().seconds)
        assertEquals(3600L, stats.satelliteSeconds)
        assertEquals(1, stats.topChannels.size)
    }

    @Test
    fun vodOnlyWeekIsNotEmptyAndCountsForStreak() {
        var vod = VodDiary.addSeconds(emptyList(), today, film("abc", "1", "Film"), 600)
        vod = VodDiary.addSeconds(vod, today - day, film("abc", "1", "Film"), 600)
        val stats = WeekStatsBuilder.build(emptyList(), now, vod = vod)
        assertTrue(stats.hasAnything)
        assertEquals(2, stats.streakDays)
    }

    @Test
    fun originIsGeneric() {
        assertEquals(VodOrigin.IPTV, VodDiary.originOfSource("1a2b"))
        assertEquals(VodOrigin.IPTV, VodDiary.originOfSource("playlist"))
        assertEquals(VodOrigin.TORRENT, VodDiary.originOfSource("torrent"))
        assertEquals(VodOrigin.ADDON, VodDiary.originOfSource("torrent", addon = true))
    }

    @Test
    fun trimKeepsFourteenDays() {
        var vod = VodDiary.addSeconds(emptyList(), today - 15 * day, film("a", "1", "Old"), 60)
        vod = VodDiary.addSeconds(vod, today - 13 * day, film("a", "2", "Kept"), 60)
        val trimmed = VodDiary.trim(vod, now)
        assertEquals(listOf("Kept"), trimmed.flatMap { d -> d.items.map { it.title } })
    }

    private fun resume(
        source: String, kind: String, id: String, positionMs: Long, durationMs: Long, updatedMs: Long,
        title: String, seriesId: String? = null, seriesTitle: String? = null, profile: String = "p",
    ) = IptvResumeRow(
        source = source, kind = kind, id = id, positionMs = positionMs, durationMs = durationMs, updatedMs = updatedMs,
        title = title, poster = null, extension = "", url = "", categoryId = "",
        seriesId = seriesId, seriesTitle = seriesTitle, season = 0, episode = 0, profileId = profile,
    )

    private fun hist(
        source: String, kind: String, id: String, seriesId: String?, positionMs: Long, durationMs: Long,
        watched: Boolean, updatedMs: Long, profile: String = "p",
    ) = EpisodeHistoryRow(source, kind, id, seriesId, positionMs, durationMs, watched, updatedMs, profile)

    @Test
    fun backfillEstimatesFilmsAndSeriesFromHistory() {
        val t0 = now * 1000
        val resumes = listOf(
            resume("abc", "m", "10", 3_000_000, 6_000_000, t0 - 2 * day * 1000, "Dune"),
            resume("abc", "e", "e1", 1_000_000, 2_400_000, t0 - day * 1000, "Ep 1", seriesId = "7", seriesTitle = "Dark"),
        )
        val history = listOf(
            hist("abc", "e", "e2", "7", 2_000_000, 2_400_000, watched = true, updatedMs = t0 - day * 1000),
            hist("torrent", "m", "42", null, 100_000, 5_000_000, watched = false, updatedMs = t0),
        )
        val favs = listOf(IptvLibraryRow("torrent", "m", "42", "Arrival", null, null, null, "", "", "", 0))
        val out = VodBackfill.derive(resumes, history, favs, emptyList(), now)
        val stats = WeekStatsBuilder.build(emptyList(), now, vod = out)
        assertEquals(3000L, stats.topFilms.first { it.title == "Dune" }.seconds)
        assertEquals(100L, stats.topFilms.first { it.title == "Arrival" }.seconds)
        assertEquals(VodOrigin.TORRENT, stats.topFilms.first { it.title == "Arrival" }.origin)
        val dark = stats.topSeries.single()
        assertEquals("Dark", dark.title)
        assertEquals(1000L + 2400L, dark.seconds)
        assertEquals(2, dark.episodes)
        assertTrue(stats.approximated)
        assertTrue(out.flatMap { it.items }.all { it.approximated })
    }

    @Test
    fun backfillSkipsOldFutureAndMeasuredEntries() {
        val t0 = now * 1000
        val resumes = listOf(
            resume("abc", "m", "1", 600_000, 0, t0 - 20 * day * 1000, "Too old"),
            resume("abc", "m", "2", 600_000, 0, t0, "Later play"),
            resume("abc", "m", "3", 600_000, 0, t0, "Measured"),
        )
        val recorded = VodDiary.addSeconds(emptyList(), today, film("abc", "3", "Measured"), 500)
        val out = VodBackfill.derive(resumes, emptyList(), emptyList(), recorded, now, beforeMs = t0 - 1000)
        val titles = out.flatMap { it.items }.map { it.title }
        assertFalse("Too old" in titles)
        assertFalse("Later play" in titles)
        assertEquals(500L, out.flatMap { it.items }.single { it.title == "Measured" }.seconds)
    }

    @Test
    fun estimateUsesFullLengthWhenWatched() {
        assertEquals(2400L, VodBackfill.estimateSeconds(100_000, 2_400_000, watched = true))
        assertEquals(100L, VodBackfill.estimateSeconds(100_000, 2_400_000, watched = false))
        assertEquals(100L, VodBackfill.estimateSeconds(100_000, 0, watched = true))
    }
}