package com.enigmacast.domain.torrent.smart

import com.enigmacast.domain.torrent.StremioStreams
import com.enigmacast.domain.torrent.TorrentStream
import com.enigmacast.domain.torrent.smart.Fixtures.stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamMetadataParserTest {
    @Test
    fun readsVideoAudioHdrAndSource() {
        val m = StreamMetadataParser.parse(stream("Great.Film.2023.2160p.UHD.BluRay.REMUX.HDR10.DV.HEVC.TrueHD.Atmos-GRP"))
        assertEquals(2160, m.resolution)
        assertEquals(VideoCodec.HEVC, m.videoCodec)
        assertEquals(setOf(HdrFormat.HDR10, HdrFormat.DOLBY_VISION), m.hdr)
        assertEquals(SourceQuality.REMUX, m.source)
        assertTrue(AudioCodec.TRUEHD in m.audioCodecs && AudioCodec.ATMOS in m.audioCodecs)
        assertFalse(m.dolbyVisionOnly)
    }

    @Test
    fun normalizesCodecSpellings() {
        assertEquals(VideoCodec.H264, StreamMetadataParser.parse(stream("Film.2020.1080p.WEB-DL.H.264")).videoCodec)
        assertEquals(VideoCodec.HEVC, StreamMetadataParser.parse(stream("Film.2020.1080p.x265.10bit")).videoCodec)
        assertEquals(VideoCodec.AV1, StreamMetadataParser.parse(stream("Film 2020 720p AV1 Opus")).videoCodec)
        assertTrue(StreamMetadataParser.parse(stream("Film.2020.1080p.x265.10bit")).tenBit)
        assertEquals(setOf(HdrFormat.HDR10_PLUS), StreamMetadataParser.parse(stream("Film.2020.2160p.HDR10+.HEVC")).hdr)
    }

    @Test
    fun audioLanguagesFromWordsAndFlagsAreIndicatorsOnly() {
        val m = StreamMetadataParser.parse(stream("Film.2022.1080p.WEB-DL.ITA.ENG.x264\n🇳🇱"))
        assertEquals(listOf("it", "en", "nl"), m.audioLanguages.map { it.code })
        assertEquals(listOf(LanguageSource.INDICATOR, LanguageSource.INDICATOR, LanguageSource.FLAG), m.audioLanguages.map { it.source })
    }

    @Test
    fun subtitleLanguagesAreNotAudio() {
        val m = StreamMetadataParser.parse(stream("Film.2022.720p.WEBRip.x264.NLSubs"))
        assertEquals(listOf("nl"), m.subtitleLanguages.map { it.code })
        assertTrue(m.audioLanguages.isEmpty())
        val n = StreamMetadataParser.parse(stream("Film 2022 1080p ENG SUBS ITA"))
        assertTrue("it" in n.subtitleLanguages.map { it.code })
        assertFalse("it" in n.audioLanguages.map { it.code })
    }

    @Test
    fun multiAudioIsFlaggedWithoutInventingLanguages() {
        val m = StreamMetadataParser.parse(stream("Film.2022.1080p.MULTI.x265"))
        assertTrue(m.multiAudio)
        assertTrue(m.audioLanguages.isEmpty())
    }

    @Test
    fun missingDataStaysUnknown() {
        val bare = TorrentStream("", "", null, null, null, emptyList(), null, null, 0, null)
        val m = StreamMetadataParser.parse(bare)
        assertNull(m.resolution); assertNull(m.videoCodec); assertNull(m.source); assertNull(m.seeders); assertNull(m.sizeBytes); assertNull(m.bitrate)
        assertTrue(m.hdr.isEmpty() && m.audioCodecs.isEmpty() && m.audioLanguages.isEmpty())
        assertTrue(m.unknown.containsAll(listOf("resolution", "videoCodec", "audioCodec", "source", "audioLanguage", "seeders", "size", "bitrate")))
    }

    @Test
    fun malformedTextDoesNotCrash() {
        val weird = stream("%%%\u0000 ??? 99999999999 GB 👤 abc S99E", seeders = null, sizeGb = null)
        val m = StreamMetadataParser.parse(weird)
        assertNull(m.resolution)
        assertNull(m.episode)
    }

    @Test
    fun camSampleSeasonAndEpisode() {
        assertEquals(SourceQuality.CAM, StreamMetadataParser.parse(stream("Film.2024.HDCAM.x264")).source)
        assertTrue(StreamMetadataParser.parse(stream("Film.2024.1080p.x264", filename = "film-sample.mkv")).sample)
        val ep = StreamMetadataParser.parse(stream("Show.S02E05.1080p.WEB.x264"))
        assertEquals(2, ep.season); assertEquals(5, ep.episode); assertFalse(ep.seasonPack)
        assertTrue(StreamMetadataParser.parse(stream("Show.S01-S03.Complete.1080p")).seasonPack)
    }

    @Test
    fun seedersPeersSizeAndBitrate() {
        val s = stream("Film.2021.1080p.x264\n👤 42 👥 60 💾 1.5 GB", seeders = null, sizeGb = null)
        val m = StreamMetadataParser.parse(s, runtimeMs = 100 * 60_000L)
        assertEquals(42, m.seeders); assertEquals(60, m.peers)
        assertEquals((1.5 * (1L shl 30)).toLong(), m.sizeBytes)
        assertEquals(m.sizeBytes!! * 8 * 1000 / (100 * 60_000L), m.bitrate)
    }

    @Test
    fun addonVideoSizeHintWins() {
        val s = stream("Film.2021.1080p", sizeGb = 1.0).copy(videoSize = 5L shl 30)
        assertEquals(5L shl 30, StreamMetadataParser.parse(s).sizeBytes)
    }

    @Test
    fun stremioParseReadsBehaviorHints() {
        val body = """{"streams":[{"name":"Test addon\n1080p","title":"Film.2021.1080p.x265\n👤 12 💾 2 GB","infoHash":"${Fixtures.hash(7)}","fileIdx":1,
            "behaviorHints":{"filename":"film.mkv","videoSize":2147483648,"bingeGroup":"test|1080p|HEVC"}},
            {"name":"x","description":"Only.Description.720p","infoHash":"${Fixtures.hash(8)}"},
            {"name":"broken"}]}"""
        val list = StremioStreams.parse(body)
        assertEquals(2, list.size)
        assertEquals(2147483648L, list[0].videoSize)
        assertEquals("test|1080p|HEVC", list[0].bingeGroup)
        assertNull(list[0].description)
        assertEquals("Only.Description.720p", list[1].title)
        assertNull(list[1].description)
        assertNull(list[1].videoSize)
    }

    @Test
    fun recognisesCommonItalianAudioMarkers() {
        val cases = listOf(
            "Film.2026.1080p.ITA-ENG.MULTI.WEBRip.x265",
            "Film.2026.1080p.ITA.ENG.x264",
            "Film.2026.1080p H264 iTA EnG AC3",
            "Film.Nella.Balena.2026.iTALiAN.WEBRiP.x264",
            "Film.2026.1080p.ITALIANO.WEB-DL.x264",
            "Film.2026.1080p.WEB-DL\n🇬🇧 / 🇮🇹",
        )
        for (title in cases) {
            val m = StreamMetadataParser.parse(stream(title))
            assertTrue("expected Italian audio in $title, got ${m.audioLanguages}", "it" in m.audioLanguages.map { it.code })
        }
        val dual = StreamMetadataParser.parse(stream("Film.2026.1080p.ITA-ENG.MULTI.x264"))
        assertEquals(listOf("it", "en"), dual.audioLanguages.map { it.code })
        assertTrue(dual.multiAudio)
        val flagged = StreamMetadataParser.parse(stream("Film.2026.1080p.WEB-DL\n🇬🇧 / 🇮🇹"))
        assertEquals(setOf("en", "it"), flagged.audioLanguages.map { it.code }.toSet())
        assertTrue(flagged.audioLanguages.all { it.source == LanguageSource.FLAG })
    }

    @Test
    fun catalogFlagListsAreNotTreatedAsAudio() {
        val catalog = StreamMetadataParser.parse(
            stream("Film 2026 1080p AMZN WEB-DL DDP5.1 H264\n🇬🇧 / 🇯🇵 / 🇮🇹 / 🇵🇹 / 🇪🇸 / 🇫🇷 / 🇩🇪 / 🇳🇱 / 🇵🇱 / 🇩🇰 / 🇸🇪 / 🇳🇴"),
        )
        assertFalse("it" in catalog.audioLanguages.map { it.code })
        assertTrue("it" in catalog.subtitleLanguages.map { it.code })
        // Word markers still confirm Italian when a long flag row is also present.
        val named = StreamMetadataParser.parse(
            stream("Film.2026.1080p.ITA-ENG.MULTI.x264\n🇬🇧 / 🇯🇵 / 🇮🇹 / 🇫🇷 / 🇩🇪"),
        )
        assertTrue("it" in named.audioLanguages.filter { it.source != LanguageSource.FLAG }.map { it.code })
        assertEquals(LanguageSource.INDICATOR, named.audioLanguages.first { it.code == "it" }.source)
    }
}
