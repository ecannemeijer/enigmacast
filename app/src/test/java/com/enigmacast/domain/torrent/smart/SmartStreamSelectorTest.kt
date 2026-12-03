package com.enigmacast.domain.torrent.smart

import com.enigmacast.domain.torrent.smart.Fixtures.stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartStreamSelectorTest {
    private val defaults = TorrentSelectionSettings()
    private fun pick(list: List<com.enigmacast.domain.torrent.TorrentStream>, s: TorrentSelectionSettings = defaults, ctx: SelectionContext = SelectionContext()) =
        SmartStreamSelector.select(list, s, ctx)

    private val uhd = stream("Film.2020.2160p.WEB.x265", seeders = 90, sizeGb = 15.0)
    private val fhd = stream("Film.2020.1080p.WEB.x264", seeders = 40, sizeGb = 3.0)
    private val hd = stream("Film.2020.720p.WEB.x264", seeders = 200, sizeGb = 1.0)

    @Test
    fun preferredResolutionWins() {
        assertEquals(fhd, pick(listOf(uhd, hd, fhd)).best?.stream)
        assertFalse(pick(listOf(uhd, hd, fhd)).resolutionFallback)
    }

    @Test
    fun fallsBackLowerButNeverHigherUnlessAllowed() {
        val r = pick(listOf(uhd, hd))
        assertEquals(hd, r.best?.stream)
        assertTrue(r.resolutionFallback)
        assertTrue(r.rejected.any { it.stream == uhd && it.reason == RejectReason.RESOLUTION_NOT_ALLOWED })
        // Only higher available: nothing unless higher is allowed.
        assertNull(pick(listOf(uhd)).best)
        assertEquals(uhd, pick(listOf(uhd), defaults.copy(allowHigherResolution = true)).best?.stream)
        // Lower not allowed: the 720p stream is ruled out.
        assertNull(pick(listOf(hd), defaults.copy(allowLowerResolution = false)).best)
    }

    @Test
    fun lowerFallbackWalksDownStepByStep() {
        val sd = stream("Film.2020.480p.x264", seeders = 300, sizeGb = 0.7)
        assertEquals(hd, pick(listOf(sd, hd)).best?.stream)
    }

    @Test
    fun automaticResolutionFollowsTheDevice() {
        val auto = defaults.copy(resolution = PreferredResolution.AUTO)
        assertEquals(2160, pick(listOf(uhd, fhd), auto, SelectionContext(device = Fixtures.probedDevice)).preferredHeight)
        val fhdTv = Fixtures.probedDevice.copy(displayHeight = 1080)
        assertEquals(fhd, pick(listOf(uhd, fhd), auto, SelectionContext(device = fhdTv)).best?.stream)
    }

    @Test
    fun languageBeatsResolution() {
        val s = defaults.copy(audioPrimary = StreamLanguage.ITALIAN)
        val itaHd = stream("Film.2020.720p.ITA.x264", seeders = 20)
        val engFhd = stream("Film.2020.1080p.ENG.x264", seeders = 90)
        val r = pick(listOf(engFhd, itaHd), s)
        assertEquals(itaHd, r.best?.stream)
        assertEquals(LanguageMatch.PRIMARY, r.best?.language)
        // Unless the user put resolution first.
        assertEquals(engFhd, pick(listOf(engFhd, itaHd), s.copy(languageBeforeResolution = false)).best?.stream)
    }

    @Test
    fun languageFirstKeepsItalianAbovePreferredHeight() {
        val s = defaults.copy(audioPrimary = StreamLanguage.ITALIAN, allowHigherResolution = false)
        // Use HEVC 4K so a probed device that decodes HEVC at 2160 still accepts it.
        val itaUhd = stream("Film.2020.2160p.ITA.x265", seeders = 20)
        val engFhd = stream("Film.2020.1080p.ENG.x264", seeders = 90)
        val r = pick(listOf(engFhd, itaUhd), s, SelectionContext(device = Fixtures.probedDevice))
        assertEquals(itaUhd, r.best?.stream)
        assertEquals(LanguageMatch.PRIMARY, r.best?.language)
        // Resolution first, or "allow higher" off without language-first: the 4K stream is dropped.
        assertEquals(engFhd, pick(listOf(engFhd, itaUhd), s.copy(languageBeforeResolution = false), SelectionContext(device = Fixtures.probedDevice)).best?.stream)
        // An untagged 4K stream is still ruled out (not a confirmed primary language).
        val bareUhd = stream("Film.2020.2160p.WEB.x265", seeders = 90)
        assertEquals(engFhd, pick(listOf(engFhd, bareUhd), s, SelectionContext(device = Fixtures.probedDevice)).best?.stream)
        assertTrue(pick(listOf(engFhd, bareUhd), s, SelectionContext(device = Fixtures.probedDevice)).rejected.any { it.stream == bareUhd && it.reason == RejectReason.RESOLUTION_NOT_ALLOWED })
    }

    @Test
    fun secondaryLanguageAndOriginal() {
        val s = defaults.copy(audioPrimary = StreamLanguage.DUTCH, audioSecondary = StreamLanguage.ENGLISH)
        val eng = stream("Film.2020.1080p.ENG.x264")
        val ger = stream("Film.2020.1080p.GERMAN.x264", seeders = 500)
        val r = pick(listOf(ger, eng), s)
        assertEquals(eng, r.best?.stream)
        assertEquals(LanguageMatch.SECONDARY, r.best?.language)
        assertTrue(r.languageFallback)
        // Original = Italian (TMDB): the ITA release is the primary match.
        val ita = stream("Film.2020.1080p.ITA.x264", seeders = 5)
        val o = pick(listOf(eng, ita), defaults, SelectionContext(originalLanguage = "it"))
        assertEquals(ita, o.best?.stream)
    }

    @Test
    fun multiIsNotAConfirmedLanguage() {
        val s = defaults.copy(audioPrimary = StreamLanguage.DUTCH, audioSecondary = StreamLanguage.ANY)
        val multi = stream("Film.2020.1080p.MULTI.x264", seeders = 300)
        val dutch = stream("Film.2020.1080p.DUTCH.x264", seeders = 10)
        val r = pick(listOf(multi, dutch), s)
        assertEquals(dutch, r.best?.stream)
        assertEquals(LanguageMatch.MULTI_UNCONFIRMED, r.ranked.first { it.stream == multi }.language)
    }

    @Test
    fun strictLanguageRejectsOthers() {
        val s = defaults.copy(audioPrimary = StreamLanguage.DUTCH, audioSecondary = StreamLanguage.ENGLISH, strictLanguage = true)
        val ger = stream("Film.2020.1080p.GERMAN.x264")
        val r = pick(listOf(ger), s)
        assertNull(r.best)
        assertEquals(RejectReason.LANGUAGE, r.rejected.single().reason)
        // Not strict: kept as a last resort.
        assertEquals(ger, pick(listOf(ger), s.copy(strictLanguage = false)).best?.stream)
    }

    @Test
    fun deviceCompatibilityIsChecked() {
        val ctx = SelectionContext(device = Fixtures.probedDevice)
        val av1 = stream("Film.2020.1080p.AV1", seeders = 500)
        val h264TenBit = stream("Film.2020.1080p.x264.10bit", seeders = 500)
        val dvOnly = stream("Film.2020.1080p.DV.x265", seeders = 500)
        val h264Uhd = stream("Film.2020.2160p.x264", seeders = 500)
        val ok = stream("Film.2020.1080p.x265", seeders = 5)
        val r = pick(listOf(av1, h264TenBit, dvOnly, h264Uhd, ok), defaults.copy(allowHigherResolution = true), ctx)
        assertEquals(ok, r.best?.stream)
        assertEquals(1, r.ranked.size)
        val reasons = r.rejected.associate { it.stream to it.reason }
        assertEquals(RejectReason.CODEC_UNSUPPORTED, reasons[av1])
        assertEquals(RejectReason.CODEC_UNSUPPORTED, reasons[h264TenBit])
        assertEquals(RejectReason.DOLBY_VISION_UNSUPPORTED, reasons[dvOnly])
        assertEquals(RejectReason.RESOLUTION_UNSUPPORTED, reasons[h264Uhd])
    }

    @Test
    fun priorityModesChangeTheOrder() {
        // Same resolution and language: a light well-seeded file against a heavy remux.
        val light = stream("Film.2020.1080p.WEBRip.x264", seeders = 200, sizeGb = 1.5)
        val remux = stream("Film.2020.1080p.BluRay.REMUX.x264", seeders = 15, sizeGb = 30.0)
        val ctx = SelectionContext(runtimeMs = 120 * 60_000L)
        assertEquals(light, pick(listOf(remux, light), defaults.copy(priority = SelectionPriority.FASTEST), ctx).best?.stream)
        assertEquals(remux, pick(listOf(light, remux), defaults.copy(priority = SelectionPriority.BEST_QUALITY), ctx).best?.stream)
        // Fastest ignores the resolution step inside a language.
        val fastLow = stream("Film.2020.720p.WEB.x264", seeders = 400, sizeGb = 0.8)
        val slowFhd = stream("Film.2020.1080p.WEB.x264", seeders = 3, sizeGb = 12.0)
        assertEquals(fastLow, pick(listOf(slowFhd, fastLow), defaults.copy(priority = SelectionPriority.FASTEST), ctx).best?.stream)
        assertEquals(slowFhd, pick(listOf(slowFhd, fastLow), defaults.copy(priority = SelectionPriority.BALANCED), ctx).best?.stream)
    }

    @Test
    fun measuredPerformanceCountsMoreThanSeeders() {
        val a = stream("Film.2020.1080p.WEB.x264.A", seeders = 300, sizeGb = 2.0)
        val b = stream("Film.2020.1080p.WEB.x264.B", seeders = 30, sizeGb = 2.0)
        val history = mapOf(
            SmartStreamSelector.keyOf(a) to StreamRecord(successes = 0, failures = 4),
            SmartStreamSelector.keyOf(b) to StreamRecord(successes = 5, failures = 0, lastStartupMs = 4_000),
        )
        assertEquals(b, pick(listOf(a, b), defaults.copy(priority = SelectionPriority.FASTEST), SelectionContext(history = history)).best?.stream)
    }

    @Test
    fun duplicatesAreRemovedKeepingTheBetterSeeded() {
        val h = Fixtures.hash(999)
        val one = stream("Film.2020.1080p.x264", seeders = 10, hash = h)
        val two = stream("Film.2020.1080p.x264 (other source)", seeders = 80, hash = h)
        val r = pick(listOf(one, two))
        assertEquals(1, r.ranked.size)
        assertEquals(two, r.best?.stream)
        assertEquals(1, r.duplicates)
    }

    @Test
    fun excludedRememberedAndCamSample() {
        val a = stream("Film.2020.1080p.WEB.x264", seeders = 500)
        val b = stream("Film.2020.1080p.WEBRip.x264", seeders = 5)
        val cam = stream("Film.2020.1080p.HDCAM.x264", seeders = 900)
        val sample = stream("Film.2020.1080p.x264", seeders = 900, sizeGb = 0.05, filename = "sample.mkv")
        val ka = SmartStreamSelector.keyOf(a)
        val r = pick(listOf(a, b, cam, sample), defaults, SelectionContext(excluded = setOf(ka)))
        assertEquals(b, r.best?.stream)
        val why = r.rejected.associate { it.stream to it.reason }
        assertEquals(RejectReason.FAILED_RECENTLY, why[a])
        assertEquals(RejectReason.LOW_QUALITY_SOURCE, why[cam])
        assertEquals(RejectReason.SAMPLE, why[sample])
        // Remembered stream first (when remembering is on).
        val kb = SmartStreamSelector.keyOf(b)
        assertEquals(b, pick(listOf(a, b), defaults, SelectionContext(remembered = kb)).best?.stream)
        assertEquals(a, pick(listOf(a, b), defaults.copy(rememberSuccessful = false), SelectionContext(remembered = kb)).best?.stream)
    }

    @Test
    fun minimumSeedersAndSize() {
        val few = stream("Film.2020.1080p.WEB.x264", seeders = 3)
        val many = stream("Film.2020.1080p.WEBRip.x264", seeders = 60, sizeGb = 30.0)
        val s = defaults.copy(minSeeders = MinSeeders.S20)
        assertEquals(many, pick(listOf(few, many), s).best?.stream)
        assertTrue(pick(listOf(few), s).best!!.belowMinSeeders)
        assertNull(pick(listOf(few), s.copy(allowBelowMinSeeders = false)).best)
        val capped = pick(listOf(few, many), s.copy(maxFileSize = MaxFileSize.GB_10))
        assertEquals(few, capped.best?.stream)
        assertEquals(RejectReason.TOO_LARGE, capped.rejected.single().reason)
    }

    @Test
    fun wifiOnlyKeepsDirectLinks() {
        val t = stream("Film.2020.1080p.x264")
        val d = stream("Film.2020.1080p.x264 direct", url = "https://example.invalid/v.mkv", seeders = null)
        val r = pick(listOf(t, d), defaults, SelectionContext(torrentsAllowed = false))
        assertEquals(d, r.best?.stream)
        assertEquals(RejectReason.WIFI_ONLY, r.rejected.single().reason)
    }

    @Test
    fun wrongEpisodeIsRejected() {
        val right = stream("Show.S01E02.1080p.x264", seeders = 5)
        val wrong = stream("Show.S01E03.1080p.x264", seeders = 500)
        val pack = stream("Show.S01.Complete.1080p.x264", seeders = 50, sizeGb = 20.0)
        val r = pick(listOf(wrong, pack, right), defaults, SelectionContext(season = 1, episode = 2))
        assertEquals(setOf(right, pack), r.ranked.map { it.stream }.toSet())
        assertEquals(RejectReason.WRONG_EPISODE, r.rejected.single().reason)
    }

    @Test
    fun keysNeverHoldTheLink() {
        val d = stream("x", url = "https://example.invalid/secret-token/v.mkv")
        assertFalse(SmartStreamSelector.keyOf(d).contains("example"))
        assertFalse(SmartStreamSelector.keyOf(d).contains("token"))
    }

    @Test
    fun emptyInputGivesNoPick() {
        val r = pick(emptyList())
        assertNull(r.best)
        assertEquals(0, r.total)
    }

    @Test
    fun catalogFlagsDoNotBeatNamedItalian() {
        val s = defaults.copy(audioPrimary = StreamLanguage.ITALIAN, audioSecondary = StreamLanguage.ENGLISH)
        val amazon = stream(
            "Film 2026 1080p AMZN WEB-DL DDP5.1 H264\n🇬🇧 / 🇯🇵 / 🇮🇹 / 🇵🇹 / 🇪🇸 / 🇫🇷 / 🇩🇪 / 🇳🇱 / 🇵🇱 / 🇩🇰 / 🇸🇪 / 🇳🇴",
            seeders = 957,
        )
        val italian = stream("Film (2026) 1080p H264 iTA EnG AC3 Sub iTA EnG", seeders = 752)
        val r = pick(listOf(amazon, italian), s)
        assertEquals(italian, r.best?.stream)
        assertEquals(LanguageMatch.PRIMARY, r.best?.language)
        assertEquals(LanguageMatch.UNKNOWN, r.ranked.first { it.stream == amazon }.language)
    }

    @Test
    fun shortFlagsAreUnconfirmedAndRememberedEnglishDoesNotBeatItalian() {
        val s = defaults.copy(audioPrimary = StreamLanguage.ITALIAN, audioSecondary = StreamLanguage.ENGLISH)
        val flagged = stream("Film.2026.1080p.WEB-DL\n🇬🇧 / 🇮🇹", seeders = 10)
        assertEquals(LanguageMatch.PRIMARY_PROBABLE, pick(listOf(flagged), s).best?.language)
        val eng = stream("Film.2026.1080p.ENG.x264", seeders = 900)
        val ita = stream("Film.2026.1080p.ITA.x264", seeders = 20)
        val remembered = pick(listOf(eng, ita), s, SelectionContext(remembered = SmartStreamSelector.keyOf(eng)))
        assertEquals(ita, remembered.best?.stream)
        assertEquals(LanguageMatch.PRIMARY, remembered.best?.language)
    }
}
