package com.enigmacast.domain.torrent.smart

import com.enigmacast.domain.torrent.TorrentStream

/** Answers on the "no stream in your language" dialog. */
enum class LanguageFallbackChoice { ORIGINAL, SECONDARY, MANUAL, CANCEL }

/**
 * When automatic playback would start a stream that is not in the preferred audio language,
 * ask first instead of silently falling back.
 */
object LanguageFallback {
    fun isPreferred(match: LanguageMatch): Boolean =
        match == LanguageMatch.PRIMARY || match == LanguageMatch.PRIMARY_PROBABLE

    /** A specific preferred language was chosen (not "any language"). */
    fun wantsSpecificLanguage(s: TorrentSelectionSettings): Boolean =
        s.audioPrimary != StreamLanguage.ANY

    /**
     * Ask when the user wants a specific language and none of the playable candidates
     * is confirmed or probable in that language, while some other stream can still play.
     */
    fun shouldAsk(s: TorrentSelectionSettings, ranking: SelectionResult): Boolean {
        if (!wantsSpecificLanguage(s)) return false
        if (ranking.ranked.any { isPreferred(it.language) }) return false
        return ranking.ranked.isNotEmpty() || ranking.rejected.any { it.reason == RejectReason.LANGUAGE }
    }

    /**
     * Continue-watching replays the stream saved last time. Skip that shortcut when the
     * saved stream is not in the preferred language, so selection can pick a matching one.
     */
    fun rememberedConflicts(
        remembered: TorrentStream,
        s: TorrentSelectionSettings,
        originalLanguage: String?,
    ): Boolean {
        if (!wantsSpecificLanguage(s)) return false
        val meta = StreamMetadataParser.parse(remembered)
        val primary = s.audioPrimary
        val secondary = s.audioSecondary
        val match = SmartStreamSelector.languageMatch(
            meta, primary, primary.resolve(originalLanguage), secondary, secondary.resolve(originalLanguage),
        )
        return !isPreferred(match)
    }

    /** Streams the user may still play after saying yes: ranked plus those dropped only for language. */
    fun playable(ranking: SelectionResult): List<RankedStream> = ranking.ranked

    fun bestForLanguage(
        ranking: SelectionResult,
        language: StreamLanguage,
        originalLanguage: String?,
    ): RankedStream? {
        if (language == StreamLanguage.ANY) return ranking.best
        val code = language.resolve(originalLanguage)
        val pool = ranking.ranked
        // Prefer a stream whose release names this language.
        pool.firstOrNull { r ->
            val confirmed = r.meta.audioLanguages.filter { it.source != LanguageSource.FLAG }.map { it.code }
            code != null && code in confirmed
        }?.let { return it }
        if (language == StreamLanguage.ORIGINAL) {
            pool.firstOrNull { r ->
                val confirmed = r.meta.audioLanguages.filter { it.source != LanguageSource.FLAG }.map { it.code }
                confirmed.isEmpty() && !r.meta.multiAudio
            }?.let { return it }
        }
        return null
    }

    fun secondaryOffered(
        s: TorrentSelectionSettings,
        ranking: SelectionResult,
        originalLanguage: String?,
    ): Boolean {
        if (s.audioSecondary == StreamLanguage.ANY) return false
        val secondary = s.audioSecondary.resolve(originalLanguage)
        val original = originalLanguage?.let(LanguageCodes::normalize)
        if (secondary != null && secondary == original) return false
        return bestForLanguage(ranking, s.audioSecondary, originalLanguage) != null ||
            ranking.ranked.any { it.language == LanguageMatch.SECONDARY }
    }
}
