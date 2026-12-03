package com.enigmacast.domain.torrent.smart

import com.enigmacast.domain.torrent.StremioStreams
import com.enigmacast.domain.torrent.TorrentStream

enum class VideoCodec { H264, HEVC, AV1, VP9, MPEG4, MPEG2 }
enum class AudioCodec { AAC, AC3, EAC3, DTS, DTS_HD, TRUEHD, ATMOS, OPUS, FLAC, MP3, PCM }
enum class HdrFormat { HDR10, HDR10_PLUS, HLG, DOLBY_VISION }
enum class SourceQuality(val rank: Int) { REMUX(6), BLURAY(5), WEB_DL(4), WEBRIP(3), HDTV(2), DVD(1), CAM(0) }

/** Where a language came from: the addon's own fields, or a tag/flag in a title or file name. */
enum class LanguageSource { STRUCTURED, INDICATOR, FLAG }

data class LanguageHint(val code: String, val source: LanguageSource)

/**
 * What is known about one stream. Every field that the addon and the release name do not
 * state is null (or empty): nothing is guessed. [unknown] lists which ones, for the logs and
 * the picker.
 */
data class StreamMetadata(
    val resolution: Int?,
    val videoCodec: VideoCodec?,
    /** "10bit" / "Hi10" in the name: matters for H.264, which most hardware cannot decode at 10 bit. */
    val tenBit: Boolean,
    val audioCodecs: Set<AudioCodec>,
    val hdr: Set<HdrFormat>,
    val source: SourceQuality?,
    /** Languages the release name or flags point to for the audio (not confirmed until the player reads the tracks). */
    val audioLanguages: List<LanguageHint>,
    /** "MULTI", "Dual audio", 🌐: several audio tracks, which ones is not stated. */
    val multiAudio: Boolean,
    /** Languages named as subtitles ("NLSubs", "Subs: EN"), kept apart from the audio. */
    val subtitleLanguages: List<LanguageHint>,
    val seeders: Int?,
    val peers: Int?,
    val sizeBytes: Long?,
    /** Average bitrate from size and runtime, bits/s; null when either is unknown. */
    val bitrate: Long?,
    val season: Int?,
    val episode: Int?,
    /** "S01-S03", "Complete": several episodes in one torrent (the file index picks one). */
    val seasonPack: Boolean,
    val sample: Boolean,
    val direct: Boolean,
) {
    val dolbyVisionOnly: Boolean get() = HdrFormat.DOLBY_VISION in hdr && hdr.size == 1
    val unknown: List<String> get() = buildList {
        if (resolution == null) add("resolution")
        if (videoCodec == null) add("videoCodec")
        if (audioCodecs.isEmpty()) add("audioCodec")
        if (source == null) add("source")
        if (audioLanguages.isEmpty() && !multiAudio) add("audioLanguage")
        if (seeders == null && !direct) add("seeders")
        if (sizeBytes == null) add("size")
        if (bitrate == null) add("bitrate")
    }
}

/**
 * Reads a stream's metadata from the addon's structured fields first (file size hint,
 * binge-group tags), then from its name, title, description and file name.
 */
object StreamMetadataParser {
    private val splitter = Regex("[^\\p{L}\\p{N}+]+")
    private val seedRe = Regex("👤\\s*(\\d+)")
    private val seedWordRe = Regex("(?i)\\b(?:seeders?|seeds?)\\s*[:=]?\\s*(\\d+)\\b|\\b(\\d+)\\s*seed(?:er)?s?\\b")
    private val peerRe = Regex("👥\\s*(\\d+)|(?i)\\bpeers?\\s*[:=]?\\s*(\\d+)\\b")
    private val episodeRe = Regex("(?i)\\bS(\\d{1,2})[ ._-]?E(\\d{1,3})\\b|\\b(\\d{1,2})x(\\d{2,3})\\b")
    private val seasonOnlyRe = Regex("(?i)\\bS(\\d{1,2})(?:[ ._-]?-[ ._-]?S?\\d{1,2})?\\b(?![ ._-]?E\\d)")
    private val packRe = Regex("(?i)\\b(complete|season[ ._-]?pack|all[ ._-]?seasons|S\\d{1,2}[ ._-]?-[ ._-]?S?\\d{1,2})\\b")
    private val sampleRe = Regex("(?i)\\b(sample|trailer|teaser)\\b")

    private val flags = mapOf(
        "🇬🇧" to "en", "🇺🇸" to "en", "🇳🇱" to "nl", "🇮🇹" to "it", "🇩🇪" to "de", "🇫🇷" to "fr",
        "🇪🇸" to "es", "🇲🇽" to "es", "🇵🇹" to "pt", "🇧🇷" to "pt", "🇵🇱" to "pl", "🇹🇷" to "tr",
        "🇷🇺" to "ru", "🇯🇵" to "ja", "🇰🇷" to "ko", "🇨🇳" to "zh", "🇮🇳" to "hi", "🇺🇦" to "uk",
        "🇸🇪" to "sv", "🇩🇰" to "da", "🇳🇴" to "no", "🇫🇮" to "fi", "🇨🇿" to "cs", "🇭🇺" to "hu",
        "🇬🇷" to "el", "🇮🇱" to "he", "🇷🇴" to "ro", "🇸🇦" to "ar",
    )

    /** Release-name words for audio languages. Two-letter codes only where they are not ordinary words. */
    private val words = mapOf(
        "ENG" to "en", "ENGLISH" to "en", "DUTCH" to "nl", "NLD" to "nl", "NL" to "nl", "FLEMISH" to "nl", "VLAAMS" to "nl",
        "ITA" to "it", "ITALIAN" to "it", "ITALIANO" to "it", "ITALIANA" to "it", "GER" to "de", "GERMAN" to "de", "DEU" to "de",
        "FRE" to "fr", "FRA" to "fr", "FRENCH" to "fr", "TRUEFRENCH" to "fr", "VFF" to "fr", "VFQ" to "fr", "VFI" to "fr",
        "SPA" to "es", "SPANISH" to "es", "ESP" to "es", "CASTELLANO" to "es", "LATINO" to "es",
        "POR" to "pt", "PORTUGUESE" to "pt", "PTBR" to "pt", "POL" to "pl", "POLISH" to "pl", "PL" to "pl",
        "LEKTOR" to "pl", "TUR" to "tr", "TURKISH" to "tr", "RUS" to "ru", "RUSSIAN" to "ru",
        "JAP" to "ja", "JPN" to "ja", "JAPANESE" to "ja", "KOR" to "ko", "KOREAN" to "ko", "HIN" to "hi", "HINDI" to "hi",
    )
    private val multiWords = setOf("MULTI", "MULTILANG", "MULTIAUDIO", "DUAL", "DUALAUDIO")
    private val subWords = setOf("SUB", "SUBS", "SUBBED", "SUBTITLE", "SUBTITLES", "SUBTITULADO")

    fun parse(stream: TorrentStream, runtimeMs: Long? = null): StreamMetadata {
        val text = listOfNotNull(stream.name, stream.title, stream.description, stream.filename, stream.bingeGroup).joinToString("\n")
        val tokens = splitter.split(text.replace("H.264", "H264", ignoreCase = true).replace("H.265", "H265", ignoreCase = true)
            .replace("DD+", "DDP").replace("HDR10+", "HDR10PLUS", ignoreCase = true).replace("WEB-DL", "WEBDL", ignoreCase = true)
            .replace("Dolby Vision", "DOVI", ignoreCase = true).replace("Dual Audio", "DUALAUDIO", ignoreCase = true)
            .replace("Multi Audio", "MULTIAUDIO", ignoreCase = true).replace("PT-BR", "PTBR", ignoreCase = true)
            .replace("DTS-HD", "DTSHD", ignoreCase = true).replace("DTS-X", "DTSX", ignoreCase = true))
            .filter { it.isNotEmpty() }.map { it.uppercase() }
        val set = tokens.toSet()

        val resolution = StremioStreams.resolutionOf(text).takeIf { it > 0 } ?: stream.resolution.takeIf { it > 0 }
        val codec = when {
            set.any { it in setOf("X265", "H265", "HEVC") } -> VideoCodec.HEVC
            set.any { it in setOf("AV1") } -> VideoCodec.AV1
            set.any { it in setOf("X264", "H264", "AVC") } -> VideoCodec.H264
            set.any { it in setOf("VP9") } -> VideoCodec.VP9
            set.any { it in setOf("XVID", "DIVX") } -> VideoCodec.MPEG4
            set.any { it in setOf("MPEG2") } -> VideoCodec.MPEG2
            else -> null
        }
        val tenBit = set.any { it in setOf("10BIT", "HI10", "HI10P", "10BITS") }
        val audio = buildSet {
            if (set.any { it in setOf("AAC", "AAC2", "AAC5") }) add(AudioCodec.AAC)
            if (set.any { it in setOf("AC3", "DD", "DD5", "DD2") }) add(AudioCodec.AC3)
            if (set.any { it in setOf("EAC3", "DDP", "DDP5", "DDP2", "DDP7") }) add(AudioCodec.EAC3)
            if (set.any { it in setOf("DTSHD", "DTSX", "DTSMA") }) add(AudioCodec.DTS_HD) else if ("DTS" in set) add(AudioCodec.DTS)
            if (set.any { it in setOf("TRUEHD") }) add(AudioCodec.TRUEHD)
            if ("ATMOS" in set) add(AudioCodec.ATMOS)
            if ("OPUS" in set) add(AudioCodec.OPUS)
            if ("FLAC" in set) add(AudioCodec.FLAC)
            if ("MP3" in set) add(AudioCodec.MP3)
            if (set.any { it in setOf("LPCM", "PCM") }) add(AudioCodec.PCM)
        }
        val hdr = buildSet {
            if ("HDR10PLUS" in set) add(HdrFormat.HDR10_PLUS)
            if (set.any { it in setOf("HDR", "HDR10") }) add(HdrFormat.HDR10)
            if ("HLG" in set) add(HdrFormat.HLG)
            if (set.any { it in setOf("DV", "DOVI", "DOLBYVISION") }) add(HdrFormat.DOLBY_VISION)
        }
        val source = when {
            set.any { it in setOf("CAM", "HDCAM", "CAMRIP", "TELESYNC", "HDTS", "TELECINE", "HDTC", "SCREENER", "DVDSCR") } -> SourceQuality.CAM
            "REMUX" in set -> SourceQuality.REMUX
            set.any { it in setOf("BLURAY", "BDRIP", "BRRIP", "BLU", "BD") } -> SourceQuality.BLURAY
            set.any { it in setOf("WEBDL", "WEB") } -> SourceQuality.WEB_DL
            "WEBRIP" in set -> SourceQuality.WEBRIP
            set.any { it in setOf("HDTV", "PDTV") } -> SourceQuality.HDTV
            set.any { it in setOf("DVDRIP", "DVD", "DVD5", "DVD9") } -> SourceQuality.DVD
            else -> null
        }

        // Subtitles first: "NLSUBS", "NL SUBS", "SUBS ITA", "ESUB" take the language out of the audio list.
        val subLangs = LinkedHashSet<String>()
        val audioLangs = LinkedHashSet<String>()
        tokens.forEachIndexed { i, tok ->
            val glued = subWords.firstOrNull { tok.length > it.length && tok.endsWith(it) }?.let { tok.removeSuffix(it) }
            when {
                glued != null && words[glued] != null -> subLangs += words.getValue(glued)
                tok in subWords -> {
                    tokens.getOrNull(i - 1)?.let(words::get)?.let { subLangs += it }
                    tokens.getOrNull(i + 1)?.let(words::get)?.let { subLangs += it }
                }
            }
        }
        tokens.forEachIndexed { i, tok ->
            val lang = words[tok] ?: return@forEachIndexed
            val nearSub = tokens.getOrNull(i + 1) in subWords || tokens.getOrNull(i - 1) in subWords
            if (!nearSub) audioLangs += lang
        }
        val flagLangs = LinkedHashSet<String>()
        flags.forEach { (flag, code) -> if (text.contains(flag)) flagLangs += code }
        val multi = set.any { it in multiWords } || text.contains("🌐")
        // Word tokens (ITA, iTALiAN) are audio indicators. Flag emoji rows are not all
        // audio: a long catalogue (🇬🇧 / 🇯🇵 / 🇮🇹 / …) is almost always subtitles.
        // A short row (🇬🇧 / 🇮🇹) may be audio, but stays an unconfirmed FLAG hint.
        val audioHints = ArrayList<LanguageHint>()
        audioLangs.forEach { audioHints += LanguageHint(it, LanguageSource.INDICATOR) }
        if (flagLangs.size >= 5) {
            flagLangs.forEach { if (it !in audioLangs) subLangs += it }
        } else {
            flagLangs.forEach { code ->
                if (code !in audioLangs && audioHints.none { it.code == code }) {
                    audioHints += LanguageHint(code, LanguageSource.FLAG)
                }
            }
        }

        val seeders = seedRe.find(text)?.groupValues?.get(1)?.toIntOrNull()
            ?: stream.seeders
            ?: seedWordRe.find(text)?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull() }
        val peers = peerRe.find(text)?.let { m -> (m.groupValues[1].ifEmpty { m.groupValues[2] }).toIntOrNull() }
        val size = stream.videoSize ?: stream.sizeBytes ?: StremioStreams.sizeOf(text)
        val bitrate = if (size != null && runtimeMs != null && runtimeMs > 60_000) size * 8 * 1000 / runtimeMs else null
        val ep = episodeRe.find(stream.filename ?: "") ?: episodeRe.find(text)
        val season = ep?.let { (it.groupValues[1].ifEmpty { it.groupValues[3] }).toIntOrNull() }
            ?: seasonOnlyRe.find(text)?.groupValues?.get(1)?.toIntOrNull()
        val episode = ep?.let { (it.groupValues[2].ifEmpty { it.groupValues[4] }).toIntOrNull() }
        val pack = packRe.containsMatchIn(text) || (ep == null && season != null)
        val sample = sampleRe.containsMatchIn(stream.filename ?: StremioStreams.release(stream))

        return StreamMetadata(
            resolution = resolution,
            videoCodec = codec,
            tenBit = tenBit,
            audioCodecs = audio,
            hdr = hdr,
            source = source,
            audioLanguages = audioHints,
            multiAudio = multi,
            subtitleLanguages = subLangs.map { LanguageHint(it, LanguageSource.INDICATOR) },
            seeders = seeders,
            peers = peers,
            sizeBytes = size,
            bitrate = bitrate,
            season = season,
            episode = episode,
            seasonPack = pack,
            sample = sample,
            direct = stream.url != null,
        )
    }
}
