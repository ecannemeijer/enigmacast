package com.enigmacast.domain.cinema

import kotlinx.serialization.Serializable

/** Backdrop shown behind the intro. Playback of [OLED] is solid black; the webp is only a settings card. */
@Serializable
enum class CinemaTheme { CLASSIC, MODERN, GOLD, OLED }

/**
 * Settings › Cinema Mode. Missing in older settings, so Cinema Mode stays off
 * and existing playback is unchanged.
 */
@Serializable
data class CinemaSettings(
    val enabled: Boolean = false,
    val iptvMovies: Boolean = true,
    val iptvSeries: Boolean = false,
    val torrentMovies: Boolean = true,
    val torrentSeries: Boolean = false,
    val theme: CinemaTheme = CinemaTheme.GOLD,
    val introEnabled: Boolean = true,
    val introSound: Boolean = true,
    val introVolume: Int = 70,
    val allowSkip: Boolean = true,
    val skipIntroWhenResuming: Boolean = true,
    val introOncePerSeriesSession: Boolean = true,
    val showTitle: Boolean = true,
    val showStatus: Boolean = true,
    val animatedCurtains: Boolean = false,
    val fadeTransition: Boolean = true,
    val matchFrameRate: Boolean = true,
    val intermissionOnPause: Boolean = false,
) {
    fun sanitized(): CinemaSettings = copy(introVolume = introVolume.coerceIn(0, 100))
}

/** What the viewer pressed play on. Live TV, radio and trailers are never cinema. */
enum class CinemaContent { IPTV_MOVIE, IPTV_SERIES, TORRENT_MOVIE, TORRENT_SERIES, LIVE, OTHER }

object CinemaPolicy {
    fun applies(settings: CinemaSettings, content: CinemaContent): Boolean {
        val s = settings.sanitized()
        if (!s.enabled) return false
        return when (content) {
            CinemaContent.IPTV_MOVIE -> s.iptvMovies
            CinemaContent.IPTV_SERIES -> s.iptvSeries
            CinemaContent.TORRENT_MOVIE -> s.torrentMovies
            CinemaContent.TORRENT_SERIES -> s.torrentSeries
            CinemaContent.LIVE, CinemaContent.OTHER -> false
        }
    }

    /**
     * True when the local intro should play before the existing player.
     * [seriesIntroAlreadyPlayed] is this viewing session, not a previous one.
     */
    fun wantsIntro(
        settings: CinemaSettings,
        content: CinemaContent,
        resuming: Boolean,
        seriesIntroAlreadyPlayed: Boolean,
    ): Boolean {
        val s = settings.sanitized()
        if (!applies(s, content) || !s.introEnabled) return false
        if (resuming && s.skipIntroWhenResuming) return false
        val series = content == CinemaContent.IPTV_SERIES || content == CinemaContent.TORRENT_SERIES
        // A movie intro is once per play. A series intro repeats only when that option is off.
        if (seriesIntroAlreadyPlayed && (!series || s.introOncePerSeriesSession)) return false
        return true
    }

    /** Drawable resource name, or "black" when playback should be solid black. */
    fun playbackAsset(theme: CinemaTheme): String = when (theme) {
        CinemaTheme.CLASSIC -> "cinema_theme_classic"
        CinemaTheme.MODERN -> "cinema_theme_modern"
        CinemaTheme.GOLD -> "cinema_theme_gold"
        CinemaTheme.OLED -> "black"
    }
}

enum class CinemaStep { Idle, Intro, Waiting, HandedOff, Cancelled }

enum class CinemaEvent { Start, IntroEnded, Skip, IntroFailed, ContentReady, Cancel, Retry }

/**
 * One cinema attempt. [contentReady] means the film URL or torrent is ready to hand to the
 * existing player. A retry never starts the intro again.
 */
data class CinemaRun(val step: CinemaStep = CinemaStep.Idle, val contentReady: Boolean = false) {
    companion object {
        fun reduce(run: CinemaRun, event: CinemaEvent): CinemaRun = when (event) {
            CinemaEvent.Start ->
                if (run.step == CinemaStep.Idle || run.step == CinemaStep.Cancelled) CinemaRun(CinemaStep.Intro, false) else run
            CinemaEvent.ContentReady -> {
                val ready = run.copy(contentReady = true)
                if (ready.step == CinemaStep.Waiting) ready.copy(step = CinemaStep.HandedOff) else ready
            }
            CinemaEvent.IntroEnded, CinemaEvent.Skip, CinemaEvent.IntroFailed -> when (run.step) {
                CinemaStep.Intro -> if (run.contentReady) run.copy(step = CinemaStep.HandedOff) else run.copy(step = CinemaStep.Waiting)
                else -> run
            }
            CinemaEvent.Cancel ->
                if (run.step == CinemaStep.Intro || run.step == CinemaStep.Waiting) CinemaRun(CinemaStep.Cancelled, false) else run
            CinemaEvent.Retry -> run
        }
    }
}
