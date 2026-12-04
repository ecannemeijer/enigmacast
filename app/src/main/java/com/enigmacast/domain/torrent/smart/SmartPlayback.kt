package com.enigmacast.domain.torrent.smart

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeoutOrNull

/** Why a stream was given up during automatic playback. */
enum class FailureReason {
    STARTUP_TIMEOUT, ENGINE_ERROR, FILE_UNAVAILABLE, CODEC_UNSUPPORTED, LANGUAGE_UNAVAILABLE,
    PERSISTENT_BUFFERING, PLAYER_ERROR,
    /** The torrent engine cannot run on this device at all: no other torrent will work either. */
    ENGINE_MISSING,
}

/** What the automatic selection shows while it works (the loading page and the player). */
enum class AutoStatus {
    SEARCHING, ANALYZING, SELECTING, PREPARING, CHECKING_AUDIO, BUFFERING, UNAVAILABLE, TRYING_ALTERNATIVE, NO_SUITABLE,
}

/**
 * One automatic run over a ranked list: the next candidate that has not failed, at most
 * [maxAttempts] in total, nothing after [cancel]. Never loops: every candidate is tried once.
 */
class FailoverPlan(candidates: List<RankedStream>, val maxAttempts: Int) {
    private val queue = candidates.toMutableList()
    private val failed = LinkedHashMap<String, FailureReason>()
    var attempts = 0
        private set
    var current: RankedStream? = null
        private set
    var cancelled = false
        private set
    var lastFailure: FailureReason? = null
        private set
    val failedKeys: Set<String> get() = failed.keys

    fun next(): RankedStream? {
        if (cancelled || attempts >= maxAttempts) return null
        val c = queue.firstOrNull { it.key !in failed } ?: return null
        queue.remove(c)
        attempts++
        current = c
        return c
    }

    /** Marks the current stream failed; true when another attempt may follow. */
    fun fail(reason: FailureReason): Boolean {
        current?.let { failed[it.key] = reason }
        current = null
        lastFailure = reason
        if (reason == FailureReason.ENGINE_MISSING) {
            // Only direct links can still play.
            queue.removeAll { !it.meta.direct }
        }
        return !cancelled && attempts < maxAttempts && queue.any { it.key !in failed }
    }

    fun cancel() { cancelled = true; current = null }

    val remaining: Int get() = queue.count { it.key !in failed }

    /** Candidates not yet tried and not marked failed. */
    fun remainingCandidates(): List<RankedStream> = queue.filter { it.key !in failed }
}

/**
 * Persistent buffering, not a short stall: one stall that lasts [timeoutMs], or stalls that add
 * up to 1.5 × [timeoutMs] within [windowMs] with at least [minStalls] of them.
 */
class BufferingMonitor(private val timeoutMs: Long, private val windowMs: Long = 120_000, private val minStalls: Int = 3) {
    private var stallStart: Long? = null
    private val stalls = ArrayDeque<Pair<Long, Long>>() // (end, length)
    var stallCount = 0
        private set

    /** Feeds the state at [nowMs]; true when playback should move to another stream. */
    fun update(buffering: Boolean, nowMs: Long): Boolean {
        val start = stallStart
        if (buffering) {
            if (start == null) { stallStart = nowMs; stallCount++; return false }
            if (nowMs - start >= timeoutMs) return true
        } else if (start != null) {
            stalls.addLast(nowMs to (nowMs - start))
            stallStart = null
        }
        while (stalls.isNotEmpty() && nowMs - stalls.first().first > windowMs) stalls.removeFirst()
        val current = stallStart?.let { nowMs - it } ?: 0L
        val total = stalls.sumOf { it.second } + current
        val count = stalls.size + (if (stallStart != null) 1 else 0)
        return count >= minStalls && total >= timeoutMs * 3 / 2
    }

    fun reset() { stallStart = null; stalls.clear(); stallCount = 0 }
}

/** The startup timeout: from choosing the stream until the player first has a picture. */
class StartupDeadline(private val timeoutMs: Long, private val startedMs: Long) {
    fun remaining(nowMs: Long): Long = (startedMs + timeoutMs - nowMs).coerceAtLeast(0)
    fun expired(nowMs: Long): Boolean = nowMs - startedMs >= timeoutMs
    fun elapsed(nowMs: Long): Long = nowMs - startedMs
}

/** Starts one candidate (the torrent engine, or a direct link) and releases it again. */
interface CandidateStarter {
    /** The local or direct address to play; throws on failure. */
    suspend fun prepare(candidate: RankedStream): String
    /** Stops the candidate's torrent session and frees what it holds. */
    fun release(candidate: RankedStream)
    /** Maps a failure from [prepare] to a reason. */
    fun classify(error: Throwable): FailureReason
}

sealed interface PrepareOutcome {
    data class Ready(val candidate: RankedStream, val address: String, val startupMs: Long) : PrepareOutcome
    data class Exhausted(val reason: FailureReason?) : PrepareOutcome
}

/**
 * Prepares candidates from [plan] one after the other until one is ready: each gets
 * [timeoutMs]; a failed or timed-out one is released before the next starts. Cancelling the
 * caller releases the candidate in progress at once (no retry after a cancel).
 */
class AutoPreparer(
    private val scope: CoroutineScope,
    private val starter: CandidateStarter,
    private val timeoutMs: Long,
    private val clock: () -> Long,
    private val onStatus: (AutoStatus, RankedStream?, Int) -> Unit,
    private val onLog: (String) -> Unit = {},
) {
    suspend fun prepareNext(plan: FailoverPlan, retrying: Boolean): PrepareOutcome {
        var alternative = retrying
        while (true) {
            val candidate = plan.next() ?: return PrepareOutcome.Exhausted(plan.lastFailure)
            onStatus(if (alternative) AutoStatus.TRYING_ALTERNATIVE else AutoStatus.PREPARING, candidate, plan.attempts)
            alternative = true
            val started = clock()
            // The engine's own calls can block (metadata): the wait is bounded here, not inside it.
            val job = scope.async { starter.prepare(candidate) }
            val result: Result<String>? = try {
                withTimeoutOrNull(timeoutMs) { Result.success(job.await()) }
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) {
                    job.cancel()
                    starter.release(candidate)
                    plan.cancel()
                    onLog("cancelled while preparing ${candidate.key.take(8)}")
                    throw e
                }
                Result.failure(e)
            } catch (e: Throwable) {
                Result.failure(e)
            }
            when {
                result == null -> {
                    job.cancel()
                    starter.release(candidate)
                    onLog("startup timeout ${timeoutMs}ms on ${candidate.key.take(8)}")
                    onStatus(AutoStatus.UNAVAILABLE, candidate, plan.attempts)
                    if (!plan.fail(FailureReason.STARTUP_TIMEOUT)) return PrepareOutcome.Exhausted(FailureReason.STARTUP_TIMEOUT)
                }
                result.isFailure -> {
                    val error = result.exceptionOrNull()!!
                    starter.release(candidate)
                    val reason = starter.classify(error)
                    onLog("prepare failed on ${candidate.key.take(8)}: $reason (${error.javaClass.simpleName})")
                    onStatus(AutoStatus.UNAVAILABLE, candidate, plan.attempts)
                    if (!plan.fail(reason)) return PrepareOutcome.Exhausted(reason)
                }
                else -> return PrepareOutcome.Ready(candidate, result.getOrThrow(), clock() - started)
            }
        }
    }
}

/** Audio tracks after the player prepared the file: the one to select, and whether strict matching fails. */
data class AudioVerdict(val pick: Int?, val match: LanguageMatch, val strictFailure: Boolean)

object AudioLanguageCheck {
    /**
     * [languages]: each audio track's language as the player reads it (null = not stated).
     * The primary language first, then the secondary, then any other when allowed.
     */
    fun verify(languages: List<String?>, s: TorrentSelectionSettings, originalLanguage: String?): AudioVerdict {
        if (languages.isEmpty()) return AudioVerdict(null, LanguageMatch.UNKNOWN, false)
        val codes = languages.map(LanguageCodes::normalize)
        if (s.audioPrimary == StreamLanguage.ANY) return AudioVerdict(null, LanguageMatch.PRIMARY, false)
        val primary = s.audioPrimary.resolve(originalLanguage)
        val secondary = s.audioSecondary.resolve(originalLanguage)
        primary?.let { p -> codes.indexOf(p).takeIf { it >= 0 }?.let { return AudioVerdict(it, LanguageMatch.PRIMARY, false) } }
        secondary?.let { p -> codes.indexOf(p).takeIf { it >= 0 }?.let { return AudioVerdict(it, LanguageMatch.SECONDARY, false) } }
        // Not stated by any track, or the wanted language itself unknown: nothing to judge.
        if (codes.all { it == null } || primary == null && s.audioPrimary == StreamLanguage.ORIGINAL) {
            return AudioVerdict(null, LanguageMatch.UNKNOWN, false)
        }
        if (s.audioSecondary == StreamLanguage.ANY) return AudioVerdict(null, LanguageMatch.SECONDARY, false)
        val strict = s.strictLanguage || !s.allowOtherLanguages
        return AudioVerdict(null, LanguageMatch.OTHER, strict)
    }

    /**
     * After prepare: fail this candidate and try the next one when strict matching
     * requires it, or when the release was ranked as the preferred language but the
     * file itself only has another language (a catalogue flag list, for example).
     */
    fun shouldFailOver(verdict: AudioVerdict, enforce: Boolean, claimed: LanguageMatch?): Boolean {
        if (!enforce) return false
        if (verdict.strictFailure) return true
        val believedPrimary = claimed == LanguageMatch.PRIMARY || claimed == LanguageMatch.PRIMARY_PROBABLE
        return believedPrimary && verdict.match != LanguageMatch.PRIMARY && verdict.match != LanguageMatch.UNKNOWN
    }
}

/** One embedded text track as the player lists it. */
data class TextTrackInfo(val language: String?, val forced: Boolean)

object SubtitlePicker {
    /** Index of the track to show, or null for none (automatic subtitles off: the caller keeps its own choice). */
    fun choose(tracks: List<TextTrackInfo>, s: TorrentSelectionSettings): Int? {
        if (!s.autoSubtitles || tracks.isEmpty()) return null
        val wanted = listOfNotNull(s.subtitlePrimary.code, s.subtitleSecondary.code).distinct()
        val pool = tracks.withIndex().filter { !s.forcedSubtitlesOnly || it.value.forced }
        for (code in wanted) {
            pool.firstOrNull { LanguageCodes.normalize(it.value.language) == code }?.let { return it.index }
        }
        return null
    }
}
