package com.enigmacast.domain.cinema

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CinemaTest {
    @Test fun defaultsStayOffAndGold() {
        val s = CinemaSettings()
        assertFalse(s.enabled)
        assertEquals(CinemaTheme.GOLD, s.theme)
        assertEquals(70, s.introVolume)
        assertTrue(s.iptvMovies)
        assertFalse(s.iptvSeries)
        assertTrue(s.torrentMovies)
        assertFalse(s.torrentSeries)
        assertTrue(s.skipIntroWhenResuming)
        assertTrue(s.introOncePerSeriesSession)
        assertFalse(s.animatedCurtains)
        assertFalse(s.intermissionOnPause)
        assertEquals(100, CinemaSettings(introVolume = 140).sanitized().introVolume)
    }

    @Test fun liveAndDisabledNeverIntro() {
        val on = CinemaSettings(enabled = true)
        assertFalse(CinemaPolicy.wantsIntro(on, CinemaContent.LIVE, false, false))
        assertFalse(CinemaPolicy.wantsIntro(on, CinemaContent.OTHER, false, false))
        assertFalse(CinemaPolicy.wantsIntro(CinemaSettings(), CinemaContent.TORRENT_MOVIE, false, false))
        assertFalse(CinemaPolicy.applies(on, CinemaContent.LIVE))
    }

    @Test fun eachContentTypeFollowsItsSwitch() {
        val on = CinemaSettings(enabled = true)
        assertTrue(CinemaPolicy.wantsIntro(on, CinemaContent.IPTV_MOVIE, false, false))
        assertTrue(CinemaPolicy.wantsIntro(on, CinemaContent.TORRENT_MOVIE, false, false))
        assertFalse(CinemaPolicy.wantsIntro(on, CinemaContent.IPTV_SERIES, false, false))
        assertFalse(CinemaPolicy.wantsIntro(on, CinemaContent.TORRENT_SERIES, false, false))
        val series = on.copy(iptvSeries = true, torrentMovies = false)
        assertTrue(CinemaPolicy.wantsIntro(series, CinemaContent.IPTV_SERIES, false, false))
        assertFalse(CinemaPolicy.wantsIntro(series, CinemaContent.TORRENT_MOVIE, false, false))
    }

    @Test fun resumeAndSeriesSessionSkip() {
        val on = CinemaSettings(enabled = true, iptvSeries = true, torrentSeries = true)
        assertFalse(CinemaPolicy.wantsIntro(on, CinemaContent.TORRENT_MOVIE, resuming = true, seriesIntroAlreadyPlayed = false))
        assertFalse(CinemaPolicy.wantsIntro(on, CinemaContent.TORRENT_MOVIE, false, seriesIntroAlreadyPlayed = true))
        assertTrue(CinemaPolicy.wantsIntro(on.copy(skipIntroWhenResuming = false), CinemaContent.TORRENT_MOVIE, true, false))
        assertTrue(CinemaPolicy.wantsIntro(on, CinemaContent.IPTV_SERIES, false, false))
        assertFalse(CinemaPolicy.wantsIntro(on, CinemaContent.IPTV_SERIES, false, seriesIntroAlreadyPlayed = true))
        assertTrue(CinemaPolicy.wantsIntro(on.copy(introOncePerSeriesSession = false), CinemaContent.TORRENT_SERIES, false, true))
    }

    @Test fun themePlaybackAsset() {
        assertEquals("cinema_theme_classic", CinemaPolicy.playbackAsset(CinemaTheme.CLASSIC))
        assertEquals("cinema_theme_modern", CinemaPolicy.playbackAsset(CinemaTheme.MODERN))
        assertEquals("cinema_theme_gold", CinemaPolicy.playbackAsset(CinemaTheme.GOLD))
        assertEquals("black", CinemaPolicy.playbackAsset(CinemaTheme.OLED))
    }

    @Test fun introThenWaitThenHandoff() {
        var run = CinemaRun.reduce(CinemaRun(), CinemaEvent.Start)
        assertEquals(CinemaStep.Intro, run.step)
        run = CinemaRun.reduce(run, CinemaEvent.IntroEnded)
        assertEquals(CinemaStep.Waiting, run.step)
        run = CinemaRun.reduce(run, CinemaEvent.ContentReady)
        assertEquals(CinemaStep.HandedOff, run.step)
        assertTrue(run.contentReady)
    }

    @Test fun skipAndFailureHandOffOnceContentIsReady() {
        var run = CinemaRun.reduce(CinemaRun(), CinemaEvent.Start)
        run = CinemaRun.reduce(run, CinemaEvent.ContentReady)
        assertEquals(CinemaStep.Intro, run.step)
        run = CinemaRun.reduce(run, CinemaEvent.Skip)
        assertEquals(CinemaStep.HandedOff, run.step)
        val failed = CinemaRun.reduce(CinemaRun.reduce(CinemaRun(), CinemaEvent.Start), CinemaEvent.IntroFailed)
        assertEquals(CinemaStep.Waiting, failed.step)
    }

    @Test fun cancelAndRetryDoNotRestart() {
        val intro = CinemaRun.reduce(CinemaRun(), CinemaEvent.Start)
        assertEquals(CinemaStep.Cancelled, CinemaRun.reduce(intro, CinemaEvent.Cancel).step)
        val again = CinemaRun.reduce(intro, CinemaEvent.Start)
        assertEquals(CinemaStep.Intro, again.step)
        val handed = CinemaRun(CinemaStep.HandedOff, true)
        assertEquals(handed, CinemaRun.reduce(handed, CinemaEvent.Retry))
        assertEquals(handed, CinemaRun.reduce(handed, CinemaEvent.Start))
    }
}
