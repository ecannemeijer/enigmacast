package com.enigmacast.domain.torrent.smart

import kotlinx.serialization.Serializable

/** Preferred video resolution; [AUTO] is the best the device can decode and show. */
@Serializable
enum class PreferredResolution(val height: Int) { AUTO(0), UHD_2160(2160), FHD_1080(1080), HD_720(720), SD_480(480) }

/** Settings › Torrent › maximum file size; [bytes] null is unlimited. */
@Serializable
enum class MaxFileSize(val gigabytes: Int) {
    UNLIMITED(0), GB_2(2), GB_5(5), GB_10(10), GB_20(20), GB_40(40), GB_80(80);

    val bytes: Long? get() = if (gigabytes == 0) null else gigabytes.toLong() shl 30
}

@Serializable
enum class PreferredCodec { AUTO, H264, HEVC, AV1 }

/**
 * Audio (and subtitle) languages offered in the settings. [code] is ISO 639-1; [ORIGINAL] is the
 * title's original language from TMDB, [ANY] accepts every language.
 */
@Serializable
enum class StreamLanguage(val code: String?) {
    ORIGINAL(null), ENGLISH("en"), DUTCH("nl"), ITALIAN("it"), GERMAN("de"), FRENCH("fr"),
    SPANISH("es"), PORTUGUESE("pt"), POLISH("pl"), TURKISH("tr"), ANY(null);

    /** The ISO code this choice stands for, for a title whose original language is [original]. */
    fun resolve(original: String?): String? = when (this) {
        ORIGINAL -> original?.takeIf { it.isNotBlank() }?.let(LanguageCodes::normalize)
        ANY -> null
        else -> code
    }

    companion object {
        /** Subtitle choices: a real language (no "original", no "any"). */
        val SUBTITLE_CHOICES = entries.filter { it.code != null }
    }
}

@Serializable
enum class SelectionPriority { FASTEST, BEST_QUALITY, BALANCED }

/** Preferred minimum seeders; [AUTO] lets the selector judge availability itself. */
@Serializable
enum class MinSeeders(val count: Int) { AUTO(0), S5(5), S10(10), S20(20), S50(50), S100(100) }

/**
 * Settings › Torrent: automatic stream selection and its preferences. Stored with the other app
 * settings (DataStore JSON); missing in older settings, so the defaults below apply and
 * automatic selection stays off for existing users.
 */
@Serializable
data class TorrentSelectionSettings(
    val autoSelect: Boolean = false,
    val autoPlay: Boolean = true,
    val autoRetry: Boolean = true,
    val resolution: PreferredResolution = PreferredResolution.FHD_1080,
    val allowLowerResolution: Boolean = true,
    val allowHigherResolution: Boolean = false,
    val preferHdr: Boolean = false,
    val preferDolbyVision: Boolean = false,
    val maxFileSize: MaxFileSize = MaxFileSize.UNLIMITED,
    val codec: PreferredCodec = PreferredCodec.AUTO,
    val audioPrimary: StreamLanguage = StreamLanguage.ORIGINAL,
    val audioSecondary: StreamLanguage = StreamLanguage.ENGLISH,
    val allowOtherLanguages: Boolean = true,
    val preferMultiAudio: Boolean = false,
    val autoAudioTrack: Boolean = true,
    val strictLanguage: Boolean = false,
    /** When language and resolution cannot both be met, language wins (the spec's default). */
    val languageBeforeResolution: Boolean = true,
    val autoSubtitles: Boolean = false,
    val subtitlePrimary: StreamLanguage = StreamLanguage.DUTCH,
    val subtitleSecondary: StreamLanguage = StreamLanguage.ENGLISH,
    val subtitlesOnByDefault: Boolean = true,
    val forcedSubtitlesOnly: Boolean = false,
    val rememberSubtitles: Boolean = true,
    val priority: SelectionPriority = SelectionPriority.BALANCED,
    val minSeeders: MinSeeders = MinSeeders.AUTO,
    val allowBelowMinSeeders: Boolean = true,
    val startupTimeoutSec: Int = 30,
    val maxRetries: Int = 3,
    val switchOnBuffering: Boolean = true,
    val bufferingTimeoutSec: Int = 30,
    val wifiOnly: Boolean = false,
    val rememberSuccessful: Boolean = true,
    val excludeFailed: Boolean = true,
) {
    /** Values outside the offered steps (hand-edited or older JSON) fall back to the nearest default. */
    fun sanitized(): TorrentSelectionSettings = copy(
        startupTimeoutSec = startupTimeoutSec.takeIf { it in STARTUP_TIMEOUTS } ?: DEFAULT_STARTUP_TIMEOUT,
        maxRetries = maxRetries.takeIf { it in MAX_RETRIES } ?: DEFAULT_MAX_RETRIES,
        bufferingTimeoutSec = bufferingTimeoutSec.takeIf { it in BUFFERING_TIMEOUTS } ?: DEFAULT_BUFFERING_TIMEOUT,
    )

    /** Attempts in one automatic run: the first stream plus the retries (only the first without retry). */
    val maxAttempts: Int get() = if (autoRetry) 1 + sanitized().maxRetries else 1

    companion object {
        val STARTUP_TIMEOUTS = listOf(10, 15, 20, 30, 60)
        val MAX_RETRIES = listOf(1, 2, 3, 5)
        val BUFFERING_TIMEOUTS = listOf(10, 20, 30, 60)
        const val DEFAULT_STARTUP_TIMEOUT = 30
        const val DEFAULT_MAX_RETRIES = 3
        const val DEFAULT_BUFFERING_TIMEOUT = 30
        /** The recommended values (Reset in Settings › Torrent). */
        val RECOMMENDED = TorrentSelectionSettings()
    }
}

/** Language codes as addons, file names and players write them, to ISO 639-1. */
object LanguageCodes {
    private val iso3 = mapOf(
        "eng" to "en", "dut" to "nl", "nld" to "nl", "ita" to "it", "ger" to "de", "deu" to "de",
        "fre" to "fr", "fra" to "fr", "spa" to "es", "por" to "pt", "pol" to "pl", "tur" to "tr",
        "rus" to "ru", "jpn" to "ja", "kor" to "ko", "chi" to "zh", "zho" to "zh", "hin" to "hi",
        "ara" to "ar", "swe" to "sv", "dan" to "da", "nor" to "no", "nob" to "no", "fin" to "fi",
        "ces" to "cs", "cze" to "cs", "hun" to "hu", "gre" to "el", "ell" to "el", "heb" to "he",
        "ukr" to "uk", "ron" to "ro", "rum" to "ro",
    )

    /** English / native names some players put on a track instead of a code. */
    private val names = mapOf(
        "english" to "en", "italian" to "it", "italiano" to "it", "italiana" to "it",
        "dutch" to "nl", "nederlands" to "nl", "flemish" to "nl",
        "german" to "de", "deutsch" to "de", "french" to "fr", "francais" to "fr",
        "spanish" to "es", "espanol" to "es", "portuguese" to "pt", "polish" to "pl",
        "turkish" to "tr", "russian" to "ru",
    )
    /** ISO 639-1 -> 639-2/T, for ExoPlayer preferred-language matching. */
    private val iso3Of = mapOf(
        "en" to "eng", "nl" to "nld", "it" to "ita", "de" to "deu", "fr" to "fra",
        "es" to "spa", "pt" to "por", "pl" to "pol", "tr" to "tur", "ru" to "rus",
        "ja" to "jpn", "ko" to "kor", "zh" to "zho", "hi" to "hin", "ar" to "ara",
        "sv" to "swe", "da" to "dan", "no" to "nor", "fi" to "fin", "cs" to "ces",
        "hu" to "hun", "el" to "ell", "he" to "heb", "uk" to "ukr", "ro" to "ron",
    )

    /** "eng", "en-US", "EN", "Italian" -> "en" / "it"; "und", blank or null -> null (unknown). */
    fun normalize(code: String?): String? {
        val c = code?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_')?.takeIf { it.isNotEmpty() } ?: return null
        if (c == "und" || c == "mul" || c == "zxx" || c == "mis") return null
        return names[c] ?: iso3[c] ?: c.takeIf { it.length == 2 }
    }

    /**
     * Languages to pass to ExoPlayer (setPreferredAudioLanguages): the ISO 639-1 code and
     * the 639-2 form ("it", "ita"), in [codes] priority order (primary then secondary).
     */
    fun playerTags(vararg codes: String?): Array<String> {
        val out = LinkedHashSet<String>()
        for (raw in codes) {
            val n = normalize(raw) ?: continue
            out += n
            iso3Of[n]?.let { out += it }
        }
        return out.toTypedArray()
    }
}
