package com.enigmacast.domain.torrent.smart

import com.enigmacast.domain.torrent.StremioStreams
import com.enigmacast.domain.torrent.TorrentStream
import kotlin.math.log10

enum class RejectReason {
    DUPLICATE, FAILED_RECENTLY, LOW_QUALITY_SOURCE, SAMPLE, WRONG_EPISODE, CODEC_UNSUPPORTED,
    RESOLUTION_UNSUPPORTED, DOLBY_VISION_UNSUPPORTED, TOO_LARGE, RESOLUTION_NOT_ALLOWED, LANGUAGE,
    BELOW_MIN_SEEDERS, WIFI_ONLY,
}

enum class PickReason {
    REMEMBERED, PREFERRED_RESOLUTION, LOWER_RESOLUTION, HIGHER_RESOLUTION, UNKNOWN_RESOLUTION,
    PRIMARY_LANGUAGE, PRIMARY_LANGUAGE_PROBABLE, SECONDARY_LANGUAGE, MULTI_AUDIO, OTHER_LANGUAGE, UNKNOWN_LANGUAGE,
    PREFERRED_CODEC, HDR, DOLBY_VISION, DIRECT_LINK, WELL_SEEDED, FEW_SEEDERS, UNKNOWN_SEEDERS, BELOW_MIN_SEEDERS,
    MEASURED_FAST, MEASURED_UNRELIABLE, HIGH_QUALITY_SOURCE,
}

/** How a stream's (indicated) audio fits the language settings; lower [tier] is better. */
enum class LanguageMatch(val tier: Int) {
    PRIMARY(0), PRIMARY_PROBABLE(1), SECONDARY(2), MULTI_UNCONFIRMED(3), UNKNOWN(3), OTHER(4);

    val fallback: Boolean get() = this != PRIMARY && this != PRIMARY_PROBABLE
}

/** Playback seen earlier for one stream (key: [SmartStreamSelector.keyOf]); no addresses. */
data class StreamRecord(
    val successes: Int = 0,
    val failures: Int = 0,
    val lastStartupMs: Long? = null,
    val avgDownloadBps: Long? = null,
    val updatedMs: Long = 0,
) {
    val measured: Boolean get() = successes + failures > 0
    /** Laplace-smoothed share of good starts. */
    val reliability: Double get() = (successes + 1.0) / (successes + failures + 2.0)
}

data class SelectionContext(
    val device: DeviceCapabilities = DeviceCapabilities.UNKNOWN,
    val season: Int? = null,
    val episode: Int? = null,
    val runtimeMs: Long? = null,
    /** TMDB original_language (ISO 639-1), for "Original language". */
    val originalLanguage: String? = null,
    val history: Map<String, StreamRecord> = emptyMap(),
    /** Streams that failed a moment ago (this run, or temporarily excluded). */
    val excluded: Set<String> = emptySet(),
    /** The stream that played this title or episode last time. */
    val remembered: String? = null,
    /** False when Wi-Fi-only is on and the device is on a metered network: torrents are skipped. */
    val torrentsAllowed: Boolean = true,
)

data class RankedStream(
    val stream: TorrentStream,
    val meta: StreamMetadata,
    val key: String,
    val score: Double,
    val speed: Double,
    val quality: Double,
    val language: LanguageMatch,
    /** 0 = the preferred resolution; 1.. = lower steps; 50.. = higher steps; 100 = unknown. */
    val resolutionTier: Int,
    val belowMinSeeders: Boolean,
    val reasons: List<PickReason>,
)

data class RejectedStream(val stream: TorrentStream, val meta: StreamMetadata, val key: String, val reason: RejectReason)

data class SelectionResult(
    val ranked: List<RankedStream>,
    val rejected: List<RejectedStream>,
    val total: Int,
    val preferredHeight: Int,
) {
    val best: RankedStream? get() = ranked.firstOrNull()
    val resolutionFallback: Boolean get() = best?.let { it.resolutionTier != 0 } ?: false
    val languageFallback: Boolean get() = best?.language?.fallback ?: false
    val duplicates: Int get() = rejected.count { it.reason == RejectReason.DUPLICATE }
}

/**
 * Picks the stream to play from an addon's list: reads each stream's metadata, drops duplicates
 * and what this device or the settings rule out, and ranks the rest. Pure: the caller fetches
 * the streams (manifest addon), probes the device and keeps the playback history.
 */
object SmartStreamSelector {
    private val ladder = listOf(4320, 2160, 1440, 1080, 720, 576, 480, 360, 240)

    /** Identity of a stream: info hash + file index, or a hash of a direct link (never the link). */
    fun keyOf(stream: TorrentStream): String = stream.infoHash?.let { "${it.lowercase()}:${stream.fileIdx ?: -1}" }
        ?: "url:${Integer.toHexString((stream.url ?: stream.title).hashCode())}"

    fun select(streams: List<TorrentStream>, settings: TorrentSelectionSettings, context: SelectionContext = SelectionContext()): SelectionResult {
        val s = settings.sanitized()
        val device = context.device
        val preferred = if (s.resolution == PreferredResolution.AUTO) device.bestResolution() else s.resolution.height
        val primary = s.audioPrimary
        val secondary = s.audioSecondary
        val primaryCode = primary.resolve(context.originalLanguage)
        val secondaryCode = secondary.resolve(context.originalLanguage)

        val rejected = ArrayList<RejectedStream>()
        val candidates = ArrayList<Triple<Int, TorrentStream, StreamMetadata>>()
        // Duplicates: the same key, or the same release name and size from another source; the better seeded one stays.
        val byKey = LinkedHashMap<String, Int>()
        val byRelease = HashMap<String, Int>()
        streams.forEachIndexed { index, stream ->
            val meta = StreamMetadataParser.parse(stream, context.runtimeMs)
            val key = keyOf(stream)
            val release = releaseKey(stream, meta)
            val existing = byKey[key] ?: release?.let { byRelease[it] }
            if (existing != null) {
                val kept = candidates[existing]
                val better = (meta.seeders ?: -1) > (kept.third.seeders ?: -1)
                val loser = if (better) kept else Triple(index, stream, meta)
                if (better) candidates[existing] = Triple(kept.first, stream, meta)
                rejected += RejectedStream(loser.second, loser.third, keyOf(loser.second), RejectReason.DUPLICATE)
                return@forEachIndexed
            }
            byKey[key] = candidates.size
            release?.let { byRelease[it] = candidates.size }
            candidates += Triple(index, stream, meta)
        }

        val ranked = ArrayList<Pair<Int, RankedStream>>()
        for ((index, stream, meta) in candidates) {
            val key = keyOf(stream)
            fun reject(r: RejectReason) { rejected += RejectedStream(stream, meta, key, r) }
            if (key in context.excluded) { reject(RejectReason.FAILED_RECENTLY); continue }
            if (!context.torrentsAllowed && !meta.direct) { reject(RejectReason.WIFI_ONLY); continue }
            if (meta.source == SourceQuality.CAM) { reject(RejectReason.LOW_QUALITY_SOURCE); continue }
            if (meta.sample && (meta.sizeBytes == null || meta.sizeBytes < SAMPLE_MAX_BYTES)) { reject(RejectReason.SAMPLE); continue }
            if (context.episode != null && meta.episode != null && !meta.seasonPack &&
                (meta.episode != context.episode || (meta.season != null && context.season != null && meta.season != context.season))
            ) { reject(RejectReason.WRONG_EPISODE); continue }
            if (meta.videoCodec != null && !device.decodes(meta.videoCodec, meta.tenBit)) { reject(RejectReason.CODEC_UNSUPPORTED); continue }
            if (meta.dolbyVisionOnly && !device.dolbyVision) { reject(RejectReason.DOLBY_VISION_UNSUPPORTED); continue }
            if (meta.resolution != null && meta.resolution > device.maxHeightFor(meta.videoCodec)) { reject(RejectReason.RESOLUTION_UNSUPPORTED); continue }
            val maxBytes = s.maxFileSize.bytes
            if (maxBytes != null && meta.sizeBytes != null && meta.sizeBytes > maxBytes) { reject(RejectReason.TOO_LARGE); continue }
            val language = languageMatch(meta, primary, primaryCode, secondary, secondaryCode)
            if (language == LanguageMatch.OTHER && (!s.allowOtherLanguages || s.strictLanguage)) { reject(RejectReason.LANGUAGE); continue }
            val tier = resolutionTier(meta.resolution, preferred, s) ?: run {
                // Language first: a confirmed primary-language stream (e.g. 4K Italian) still
                // beats a preferred-height stream in the wrong language when "allow higher" is off.
                if (s.languageBeforeResolution && language == LanguageMatch.PRIMARY) {
                    resolutionTier(meta.resolution, preferred, s.copy(allowLowerResolution = true, allowHigherResolution = true))
                } else {
                    reject(RejectReason.RESOLUTION_NOT_ALLOWED); null
                }
            } ?: continue
            val min = s.minSeeders.count
            val below = min > 0 && !meta.direct && meta.seeders != null && meta.seeders < min
            if (below && !s.allowBelowMinSeeders) { reject(RejectReason.BELOW_MIN_SEEDERS); continue }

            val record = context.history[key]
            val speed = speedScore(meta, record)
            val quality = qualityScore(meta, tier, s, device)
            var score = when (s.priority) {
                SelectionPriority.FASTEST -> 0.75 * speed + 0.25 * quality
                SelectionPriority.BEST_QUALITY -> 0.25 * speed + 0.75 * quality
                SelectionPriority.BALANCED -> 0.5 * speed + 0.5 * quality
            }
            // Best quality still needs a stream that can be fetched.
            if (s.priority == SelectionPriority.BEST_QUALITY && !meta.direct && meta.seeders != null && meta.seeders < 3) score -= 0.2
            if (s.preferMultiAudio && meta.multiAudio) score += 0.05
            val remembered = s.rememberSuccessful && key == context.remembered
            val reasons = reasons(meta, tier, language, below, record, remembered, s, device)
            ranked += index to RankedStream(stream, meta, key, score, speed, quality, language, tier, below, reasons)
        }

        // Language first: a remembered English stream must not beat a confirmed Italian one
        // after the user has set a preferred audio language.
        val comparator = compareByDescending<Pair<Int, RankedStream>> {
                if (!s.languageBeforeResolution) it.second.reasons.contains(PickReason.REMEMBERED) else false
            }
            .thenBy { it.second.belowMinSeeders }
            .thenBy { if (s.languageBeforeResolution) it.second.language.tier else resolutionKey(it.second, s) }
            .thenByDescending { if (s.languageBeforeResolution) it.second.reasons.contains(PickReason.REMEMBERED) else false }
            .thenBy { if (s.languageBeforeResolution) resolutionKey(it.second, s) else it.second.language.tier }
            .thenByDescending { it.second.score }
            .thenBy { it.first }
        return SelectionResult(ranked.sortedWith(comparator).map { it.second }, rejected, streams.size, preferred)
    }

    /** Fastest ranks on speed within a language; the other modes keep the resolution order first. */
    private fun resolutionKey(r: RankedStream, s: TorrentSelectionSettings): Int =
        if (s.priority == SelectionPriority.FASTEST) 0 else r.resolutionTier

    /** Null when the settings rule this resolution out. */
    internal fun resolutionTier(resolution: Int?, preferred: Int, s: TorrentSelectionSettings): Int? {
        val auto = s.resolution == PreferredResolution.AUTO
        if (resolution == null) return if (s.allowLowerResolution || auto) UNKNOWN_TIER else null
        val p = step(preferred)
        val r = step(resolution)
        return when {
            r == p -> 0
            // Lower: "Automatic" always walks down from the best the device does.
            r > p -> if (s.allowLowerResolution || auto) r - p else null
            else -> if (s.allowHigherResolution) HIGHER_TIER + (p - r) else null
        }
    }

    /** Index on the ladder (0 = tallest): 1440 sits between 2160 and 1080, 576 between 720 and 480. */
    private fun step(height: Int): Int = ladder.indexOfFirst { height >= it }.let { if (it < 0) ladder.size else it }

    internal fun languageMatch(meta: StreamMetadata, primary: StreamLanguage, primaryCode: String?, secondary: StreamLanguage, secondaryCode: String?): LanguageMatch {
        if (primary == StreamLanguage.ANY) return LanguageMatch.PRIMARY
        val confirmed = meta.audioLanguages.filter { it.source != LanguageSource.FLAG }.map { it.code }
        val flagged = meta.audioLanguages.filter { it.source == LanguageSource.FLAG }.map { it.code }
        if (primaryCode != null && primaryCode in confirmed) return LanguageMatch.PRIMARY
        if (secondaryCode != null && secondaryCode in confirmed) return LanguageMatch.SECONDARY
        // Flag emoji only: recognised, not confirmed (those lists are often subtitles).
        if (primaryCode != null && primaryCode in flagged) return LanguageMatch.PRIMARY_PROBABLE
        // Several tracks, which ones is not stated: never counted as the preferred language.
        if (meta.multiAudio) return LanguageMatch.MULTI_UNCONFIRMED
        if (confirmed.isEmpty() && flagged.isEmpty()) {
            // Untagged releases are usually in the original language, but that is not confirmed.
            if (primary == StreamLanguage.ORIGINAL) return LanguageMatch.PRIMARY_PROBABLE
            if (secondary == StreamLanguage.ORIGINAL) return LanguageMatch.SECONDARY
            return LanguageMatch.UNKNOWN
        }
        if (secondaryCode != null && secondaryCode in flagged) return LanguageMatch.SECONDARY
        if (secondary == StreamLanguage.ANY) return LanguageMatch.SECONDARY
        // Original language unknown (no TMDB data): the tags cannot be judged.
        if (primary == StreamLanguage.ORIGINAL && primaryCode == null) return LanguageMatch.UNKNOWN
        return LanguageMatch.OTHER
    }

    internal fun speedScore(meta: StreamMetadata, record: StreamRecord?): Double {
        val base = if (meta.direct) {
            0.9
        } else {
            val seed = meta.seeders?.let { (log10(it + 1.0) / log10(201.0)).coerceIn(0.0, 1.0) } ?: 0.3
            val peer = meta.peers?.let { (log10(it + 1.0) / log10(201.0)).coerceIn(0.0, 1.0) } ?: seed
            // Seeders alone do not make a stream fast: a lighter file needs less of the swarm per second.
            val weight = meta.bitrate?.let { 1.0 - ((it / 1_000_000.0 - 3.0) / 37.0).coerceIn(0.0, 1.0) }
                ?: meta.sizeBytes?.let { 1.0 - (it / GB / 40.0).coerceIn(0.0, 1.0) } ?: 0.5
            0.55 * seed + 0.15 * peer + 0.30 * weight
        }
        if (record == null || !record.measured) return base
        // What actually happened before counts most.
        val startup = record.lastStartupMs?.let { 1.0 - (it / 60_000.0).coerceIn(0.0, 1.0) } ?: 0.5
        val measured = 0.5 * record.reliability + 0.5 * startup
        return 0.4 * base + 0.6 * measured
    }

    internal fun qualityScore(meta: StreamMetadata, tier: Int, s: TorrentSelectionSettings, device: DeviceCapabilities): Double {
        val fit = when {
            tier == 0 -> 1.0
            tier == UNKNOWN_TIER -> 0.4
            tier >= HIGHER_TIER -> 0.85
            else -> (1.0 - 0.2 * tier).coerceAtLeast(0.1)
        }
        val source = meta.source?.let { it.rank / 6.0 } ?: 0.5
        val rate = meta.bitrate?.let { (it / 1_000_000.0 / 25.0).coerceIn(0.0, 1.0) } ?: 0.5
        var q = 0.5 * fit + 0.3 * source + 0.2 * rate
        val hdr = meta.hdr.any { it != HdrFormat.DOLBY_VISION }
        if (s.preferHdr && hdr && device.hdrDisplay) q += 0.1
        if (s.preferDolbyVision && HdrFormat.DOLBY_VISION in meta.hdr && device.dolbyVision) q += 0.1
        if (meta.hdr.isNotEmpty() && device.probed && !device.hdrDisplay) q -= 0.1
        val wanted = when (s.codec) {
            PreferredCodec.AUTO -> null
            PreferredCodec.H264 -> VideoCodec.H264
            PreferredCodec.HEVC -> VideoCodec.HEVC
            PreferredCodec.AV1 -> VideoCodec.AV1
        }
        if (wanted != null && meta.videoCodec == wanted && device.decodes(wanted, false)) q += 0.1
        if (wanted == null && meta.videoCodec != null && meta.videoCodec != VideoCodec.H264 && device.decodes(meta.videoCodec, meta.tenBit)) q += 0.03
        return q
    }

    private fun reasons(
        meta: StreamMetadata, tier: Int, language: LanguageMatch, below: Boolean, record: StreamRecord?, remembered: Boolean,
        s: TorrentSelectionSettings, device: DeviceCapabilities,
    ): List<PickReason> = buildList {
        if (remembered) add(PickReason.REMEMBERED)
        add(when {
            tier == 0 -> PickReason.PREFERRED_RESOLUTION
            tier == UNKNOWN_TIER -> PickReason.UNKNOWN_RESOLUTION
            tier >= HIGHER_TIER -> PickReason.HIGHER_RESOLUTION
            else -> PickReason.LOWER_RESOLUTION
        })
        add(when (language) {
            LanguageMatch.PRIMARY -> PickReason.PRIMARY_LANGUAGE
            LanguageMatch.PRIMARY_PROBABLE -> PickReason.PRIMARY_LANGUAGE_PROBABLE
            LanguageMatch.SECONDARY -> PickReason.SECONDARY_LANGUAGE
            LanguageMatch.MULTI_UNCONFIRMED -> PickReason.MULTI_AUDIO
            LanguageMatch.UNKNOWN -> PickReason.UNKNOWN_LANGUAGE
            LanguageMatch.OTHER -> PickReason.OTHER_LANGUAGE
        })
        val codecWanted = s.codec != PreferredCodec.AUTO && meta.videoCodec?.name == s.codec.name
        if (codecWanted) add(PickReason.PREFERRED_CODEC)
        if (meta.hdr.any { it != HdrFormat.DOLBY_VISION } && device.hdrDisplay) add(PickReason.HDR)
        if (HdrFormat.DOLBY_VISION in meta.hdr && device.dolbyVision) add(PickReason.DOLBY_VISION)
        if (meta.source == SourceQuality.REMUX || meta.source == SourceQuality.BLURAY) add(PickReason.HIGH_QUALITY_SOURCE)
        when {
            meta.direct -> add(PickReason.DIRECT_LINK)
            meta.seeders == null -> add(PickReason.UNKNOWN_SEEDERS)
            meta.seeders >= 50 -> add(PickReason.WELL_SEEDED)
            meta.seeders < 5 -> add(PickReason.FEW_SEEDERS)
        }
        if (below) add(PickReason.BELOW_MIN_SEEDERS)
        if (record != null && record.measured) {
            if (record.reliability < 0.4) add(PickReason.MEASURED_UNRELIABLE)
            else if ((record.lastStartupMs ?: Long.MAX_VALUE) < 15_000) add(PickReason.MEASURED_FAST)
        }
    }

    /** Release name + size (rounded to 10 MB), for the same release listed twice; null when either is missing. */
    private fun releaseKey(stream: TorrentStream, meta: StreamMetadata): String? {
        val size = meta.sizeBytes ?: return null
        val name = (stream.filename ?: StremioStreams.release(stream)).lowercase().filter { it.isLetterOrDigit() }
        if (name.length < 8) return null
        return "$name#${size / (10L shl 20)}"
    }

    const val UNKNOWN_TIER = 100
    const val HIGHER_TIER = 50
    private const val GB = 1073741824.0
    private const val SAMPLE_MAX_BYTES = 500L shl 20
}
