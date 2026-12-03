package com.enigmacast.domain.torrent.smart

import com.enigmacast.data.openwebif.openWebifJson
import com.enigmacast.data.settings.SettingsBootstrap
import com.enigmacast.domain.model.AppSettings
import com.enigmacast.domain.torrent.smart.Fixtures.stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamHistoryAndSettingsTest {
    @Test
    fun specDefaults() {
        val d = TorrentSelectionSettings()
        assertFalse(d.autoSelect); assertTrue(d.autoPlay); assertTrue(d.autoRetry)
        assertEquals(PreferredResolution.FHD_1080, d.resolution)
        assertTrue(d.allowLowerResolution); assertFalse(d.allowHigherResolution)
        assertEquals(StreamLanguage.ORIGINAL, d.audioPrimary); assertEquals(StreamLanguage.ENGLISH, d.audioSecondary)
        assertFalse(d.strictLanguage)
        assertEquals(StreamLanguage.DUTCH, d.subtitlePrimary); assertFalse(d.autoSubtitles)
        assertEquals(SelectionPriority.BALANCED, d.priority)
        assertEquals(MinSeeders.AUTO, d.minSeeders); assertEquals(PreferredCodec.AUTO, d.codec); assertEquals(MaxFileSize.UNLIMITED, d.maxFileSize)
        assertFalse(d.preferHdr)
        assertEquals(30, d.startupTimeoutSec); assertEquals(3, d.maxRetries); assertEquals(30, d.bufferingTimeoutSec)
        assertTrue(d.rememberSuccessful)
        assertEquals(d, TorrentSelectionSettings.RECOMMENDED)
    }

    @Test
    fun existingSettingsWithoutTheKeyKeepAutoSelectionOff() {
        val old = """{"streamMode":"OWN_TUNER","navigationSounds":true}"""
        assertEquals(TorrentSelectionSettings(), SettingsBootstrap.parse(old).torrentSelection)
        assertFalse(SettingsBootstrap.parse(old).torrentSelection.autoSelect)
    }

    @Test
    fun settingsSurviveSaveAndLoad() {
        val custom = TorrentSelectionSettings(
            autoSelect = true, resolution = PreferredResolution.UHD_2160, audioPrimary = StreamLanguage.ITALIAN,
            priority = SelectionPriority.FASTEST, minSeeders = MinSeeders.S20, maxFileSize = MaxFileSize.GB_10,
            startupTimeoutSec = 15, maxRetries = 5, wifiOnly = true, codec = PreferredCodec.HEVC,
        )
        val text = openWebifJson.encodeToString(AppSettings.serializer(), AppSettings(torrentSelection = custom))
        assertEquals(custom, SettingsBootstrap.parse(text).torrentSelection)
    }

    @Test
    fun unknownValuesFallBackSafely() {
        val text = """{"torrentSelection":{"autoSelect":true,"startupTimeoutSec":7,"maxRetries":42,"bufferingTimeoutSec":1,"future":"x"}}"""
        val s = SettingsBootstrap.parse(text).torrentSelection.sanitized()
        assertTrue(s.autoSelect)
        assertEquals(30, s.startupTimeoutSec); assertEquals(3, s.maxRetries); assertEquals(30, s.bufferingTimeoutSec)
    }

    @Test
    fun historyRemembersAndExcludesTemporarily() {
        val key = SmartStreamSelector.keyOf(stream("Film.2020.1080p.x264"))
        var h = StreamHistoryState()
        h = StreamHistory.failure(h, key, now = 1_000, exclude = true)
        assertEquals(setOf(key), StreamHistory.excluded(h, now = 2_000))
        assertTrue(StreamHistory.excluded(h, now = 1_000 + 7 * 3_600_000L).isEmpty())
        h = StreamHistory.success(h, key, startupMs = 5_000, bps = 2_000_000, now = 3_000)
        val r = StreamHistory.records(h).getValue(key)
        assertEquals(1, r.successes); assertEquals(1, r.failures); assertEquals(5_000L, r.lastStartupMs)
        val back = StreamHistory.decode(StreamHistory.encode(h))
        assertEquals(StreamHistory.records(h), StreamHistory.records(back))
        assertTrue(StreamHistory.excluded(StreamHistory.clearExclusions(h, listOf(key)), 2_000).isEmpty())
        assertEquals(StreamHistoryState(), StreamHistory.decode("not json"))
    }

    @Test
    fun noExclusionWhenTheSettingIsOff() {
        val h = StreamHistory.failure(StreamHistoryState(), "k:0", now = 0, exclude = false)
        assertTrue(StreamHistory.excluded(h, 1).isEmpty())
        assertEquals(1, StreamHistory.records(h).getValue("k:0").failures)
    }

    @Test
    fun logsHoldNoLinks() {
        val d = stream("Film.2020.1080p.x264", url = "https://example.invalid/token123/v.mkv", seeders = null)
        val r = SmartStreamSelector.select(listOf(d), TorrentSelectionSettings())
        val lines = listOf(SmartStreamLog.summary(r)) + r.ranked.mapIndexed { i, c -> SmartStreamLog.candidate(i + 1, c) }
        assertTrue(lines.none { it.contains("example") || it.contains("token123") || it.contains("http") })
    }

    @Test
    fun languageCodes() {
        assertEquals("nl", LanguageCodes.normalize("dut")); assertEquals("nl", LanguageCodes.normalize("nld"))
        assertEquals("de", LanguageCodes.normalize("ger")); assertEquals("en", LanguageCodes.normalize("en-US"))
        assertEquals("it", LanguageCodes.normalize("ita")); assertEquals("it", LanguageCodes.normalize("IT"))
        assertEquals("it", LanguageCodes.normalize("Italian")); assertEquals("it", LanguageCodes.normalize("italiano"))
        assertEquals("it", LanguageCodes.normalize("it-IT"))
        assertEquals(null, LanguageCodes.normalize("und")); assertEquals(null, LanguageCodes.normalize("mul")); assertEquals(null, LanguageCodes.normalize(""))
        assertEquals(listOf("it", "ita", "en", "eng"), LanguageCodes.playerTags("it", "en").toList())
        assertEquals(listOf("it", "ita"), LanguageCodes.playerTags("ita", "Italian").toList())
        assertTrue(LanguageCodes.playerTags(null, "und").isEmpty())
    }
}
