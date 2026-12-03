package com.enigmacast.domain.torrent.smart

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Playback results per stream key and temporary exclusions, as stored on the device. Bounded:
 * the oldest records go first. Keys are info hashes (+ file index) or hashes of links, never links.
 */
@Serializable
data class StreamHistoryState(
    val records: Map<String, StoredRecord> = emptyMap(),
    /** key -> time (ms) until which the stream is skipped. */
    val excludedUntil: Map<String, Long> = emptyMap(),
)

@Serializable
data class StoredRecord(
    val s: Int = 0,
    val f: Int = 0,
    val startup: Long? = null,
    val bps: Long? = null,
    val at: Long = 0,
) {
    fun toRecord() = StreamRecord(s, f, startup, bps, at)
}

object StreamHistory {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    const val MAX_RECORDS = 300
    const val EXCLUDE_MS = 6 * 60 * 60_000L

    fun decode(text: String?): StreamHistoryState =
        text?.let { runCatching { json.decodeFromString(StreamHistoryState.serializer(), it) }.getOrNull() } ?: StreamHistoryState()

    fun encode(state: StreamHistoryState): String = json.encodeToString(StreamHistoryState.serializer(), state)

    fun success(state: StreamHistoryState, key: String, startupMs: Long, bps: Long?, now: Long): StreamHistoryState {
        val old = state.records[key] ?: StoredRecord()
        val next = old.copy(s = old.s + 1, startup = startupMs, bps = bps ?: old.bps, at = now)
        return trim(state.copy(records = state.records + (key to next), excludedUntil = state.excludedUntil - key))
    }

    fun failure(state: StreamHistoryState, key: String, now: Long, exclude: Boolean): StreamHistoryState {
        val old = state.records[key] ?: StoredRecord()
        val next = old.copy(f = old.f + 1, at = now)
        val excluded = if (exclude) state.excludedUntil + (key to now + EXCLUDE_MS) else state.excludedUntil
        return trim(state.copy(records = state.records + (key to next), excludedUntil = excluded))
    }

    fun excluded(state: StreamHistoryState, now: Long): Set<String> = state.excludedUntil.filterValues { it > now }.keys

    /** Retry after a failed run: the title's streams get another chance. */
    fun clearExclusions(state: StreamHistoryState, keys: Collection<String>): StreamHistoryState =
        state.copy(excludedUntil = state.excludedUntil - keys.toSet())

    fun records(state: StreamHistoryState): Map<String, StreamRecord> = state.records.mapValues { it.value.toRecord() }

    private fun trim(state: StreamHistoryState): StreamHistoryState {
        if (state.records.size <= MAX_RECORDS) return state
        val keep = state.records.entries.sortedByDescending { it.value.at }.take(MAX_RECORDS).associate { it.key to it.value }
        return state.copy(records = keep)
    }
}

/** One-line descriptions for the debug log: counts, tags and keys only (no links, no addon details). */
object SmartStreamLog {
    fun summary(r: SelectionResult): String {
        val reasons = r.rejected.groupingBy { it.reason }.eachCount().entries.joinToString(",") { "${it.key.name.lowercase()}=${it.value}" }
        return "smart: ${r.total} streams, ${r.ranked.size} usable, ${r.duplicates} duplicates, rejected [${reasons.ifEmpty { "-" }}], " +
            "preferred ${r.preferredHeight}p, resolution fallback ${r.resolutionFallback}, language fallback ${r.languageFallback}"
    }

    fun candidate(rank: Int, c: RankedStream): String {
        val m = c.meta
        return "smart #$rank ${c.key.take(12)} ${m.resolution?.let { "${it}p" } ?: "res?"} ${m.videoCodec ?: "codec?"} " +
            "${m.hdr.joinToString("+").ifEmpty { "SDR?" }} ${m.sizeBytes?.let { "${it shr 20}MB" } ?: "size?"} " +
            "seeds ${m.seeders ?: "?"} audio ${m.audioLanguages.joinToString("/") { it.code }.ifEmpty { if (m.multiAudio) "multi" else "?" }} " +
            "lang ${c.language} tier ${c.resolutionTier} score ${"%.3f".format(java.util.Locale.ROOT, c.score)} " +
            "(speed ${"%.2f".format(java.util.Locale.ROOT, c.speed)} quality ${"%.2f".format(java.util.Locale.ROOT, c.quality)}) " +
            "reasons ${c.reasons.joinToString(",") { it.name.lowercase() }} unknown ${m.unknown.joinToString(",").ifEmpty { "-" }}"
    }

    fun rejected(r: RejectedStream): String =
        "smart rejected ${r.key.take(12)} ${r.meta.resolution?.let { "${it}p" } ?: "res?"} ${r.meta.videoCodec ?: "codec?"}: ${r.reason.name.lowercase()}"
}
