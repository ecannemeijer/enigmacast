package com.enigmacast.domain.torrent.smart

import com.enigmacast.domain.torrent.smart.Fixtures.stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageFallbackTest {
    private val italian = TorrentSelectionSettings(
        autoSelect = true,
        audioPrimary = StreamLanguage.ITALIAN,
        audioSecondary = StreamLanguage.ENGLISH,
    )

    @Test
    fun asksWhenNoPlayableStreamIsItalian() {
        val eng = stream("Film.2024.1080p.ENG.x264", seeders = 80)
        val r = SmartStreamSelector.select(listOf(eng), italian, SelectionContext(originalLanguage = "en"))
        assertTrue(LanguageFallback.shouldAsk(italian, r))
        assertFalse(LanguageFallback.shouldAsk(italian.copy(audioPrimary = StreamLanguage.ANY), r))
    }

    @Test
    fun doesNotAskWhenItalianIsPlayable() {
        val ita = stream("Film.2024.1080p.ITA.ENG.x264", seeders = 10)
        val eng = stream("Film.2024.1080p.ENG.x264", seeders = 80)
        val r = SmartStreamSelector.select(listOf(eng, ita), italian)
        assertEquals(ita, r.best?.stream)
        assertFalse(LanguageFallback.shouldAsk(italian, r))
    }

    @Test
    fun rememberedEnglishConflictsWithItalianPreference() {
        val remembered = stream("Film.2024.1080p.AMZN.WEB-DL.ENG.x264")
        assertTrue(LanguageFallback.rememberedConflicts(remembered, italian, "en"))
        val rememberedIta = stream("Film.2024.1080p.iTA-ENG.WEBDL.x264")
        assertFalse(LanguageFallback.rememberedConflicts(rememberedIta, italian, "en"))
    }

    @Test
    fun recognisesItalianWordVariantsWithoutMatchingCapitan() {
        val cases = listOf(
            "Dune.Part.Two.2024.1080p.ITA.ENG.x264",
            "Dune (2024) [1080p] [iTA]",
            "Dune.2024.1080p.ita-eng.x264",
            "Dune.2024.MULTi.ITA.1080p.x264",
            "Dune.2024.1080p.Italian.WEB",
            "Dune.2024.1080p.AC3 ITA.x264",
            "Dune.2024.1080p.Ita.Eng",
        )
        for (title in cases) {
            val m = StreamMetadataParser.parse(stream(title))
            assertTrue(title, m.audioLanguages.any { it.code == "it" && it.source != LanguageSource.FLAG })
        }
        val capitan = StreamMetadataParser.parse(stream("The.Capitan.2024.1080p.WEB.x264"))
        assertFalse(capitan.audioLanguages.any { it.code == "it" })
    }
}
