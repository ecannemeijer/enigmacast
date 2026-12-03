package com.enigmacast.domain.torrent.smart

import com.enigmacast.domain.torrent.smart.Fixtures.stream
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SmartPlaybackTest {
    private fun candidates(n: Int): List<RankedStream> =
        SmartStreamSelector.select((1..n).map { stream("Film.2020.1080p.WEB.x264.part$it", seeders = 100 - it) }, TorrentSelectionSettings()).ranked

    /** Records prepare/release calls; [behaviour] decides per candidate index. */
    private class FakeStarter(val list: List<RankedStream>, val behaviour: suspend (Int) -> String) : CandidateStarter {
        val prepared = mutableListOf<Int>()
        val released = mutableListOf<Int>()
        override suspend fun prepare(candidate: RankedStream): String {
            val i = list.indexOf(candidate); prepared += i
            return behaviour(i)
        }
        override fun release(candidate: RankedStream) { released += list.indexOf(candidate) }
        override fun classify(error: Throwable): FailureReason =
            if (error is IOException && error.message == "no file") FailureReason.FILE_UNAVAILABLE else FailureReason.ENGINE_ERROR
    }

    private fun TestScope.preparer(starter: CandidateStarter, timeoutMs: Long, statuses: MutableList<AutoStatus> = mutableListOf()): Pair<AutoPreparer, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        return AutoPreparer(scope, starter, timeoutMs, { testScheduler.currentTime }, { s, _, _ -> statuses += s }) to scope
    }

    @Test
    fun failoverPlanRespectsMaxAttemptsAndNeverLoops() {
        val c = candidates(5)
        val plan = FailoverPlan(c, maxAttempts = 3)
        var tried = 0
        while (true) {
            plan.next() ?: break
            tried++
            if (!plan.fail(FailureReason.ENGINE_ERROR)) break
        }
        assertEquals(3, tried)
        assertNull(plan.next())
        assertEquals(3, plan.failedKeys.size)
    }

    @Test
    fun failoverPlanStopsWhenCandidatesRunOut() {
        val plan = FailoverPlan(candidates(2), maxAttempts = 5)
        assertTrue(plan.next() != null); assertTrue(plan.fail(FailureReason.PLAYER_ERROR))
        assertTrue(plan.next() != null); assertFalse(plan.fail(FailureReason.PLAYER_ERROR))
        assertNull(plan.next())
    }

    @Test
    fun cancelledPlanGivesNothing() {
        val plan = FailoverPlan(candidates(3), maxAttempts = 3)
        plan.next(); plan.cancel()
        assertNull(plan.next())
        assertFalse(plan.fail(FailureReason.ENGINE_ERROR))
    }

    @Test
    fun maxAttemptsFollowsTheSettings() {
        assertEquals(4, TorrentSelectionSettings(maxRetries = 3).maxAttempts)
        assertEquals(1, TorrentSelectionSettings(maxRetries = 3, autoRetry = false).maxAttempts)
        assertEquals(TorrentSelectionSettings.DEFAULT_MAX_RETRIES, TorrentSelectionSettings(maxRetries = 99).sanitized().maxRetries)
    }

    @Test
    fun startupTimeoutMovesToTheNextAndReleasesTheSlowOne() = runTest {
        val c = candidates(3)
        val starter = FakeStarter(c) { i -> if (i == 0) { delay(120_000); "never" } else "http://127.0.0.1/$i" }
        val statuses = mutableListOf<AutoStatus>()
        val (p, scope) = preparer(starter, 30_000, statuses)
        val out = p.prepareNext(FailoverPlan(c, 4), retrying = false)
        assertTrue(out is PrepareOutcome.Ready)
        out as PrepareOutcome.Ready
        assertEquals(c[1], out.candidate)
        assertEquals(listOf(0), starter.released)
        assertEquals(30_000L, testScheduler.currentTime)
        assertEquals(listOf(AutoStatus.PREPARING, AutoStatus.UNAVAILABLE, AutoStatus.TRYING_ALTERNATIVE), statuses)
        scope.cancel()
    }

    @Test
    fun engineErrorsFailOverAndAllAreReleased() = runTest {
        val c = candidates(4)
        val starter = FakeStarter(c) { i -> throw IOException(if (i == 0) "no file" else "no metadata") }
        val (p, scope) = preparer(starter, 30_000)
        val plan = FailoverPlan(c, maxAttempts = 3)
        val out = p.prepareNext(plan, retrying = false)
        assertEquals(PrepareOutcome.Exhausted(FailureReason.ENGINE_ERROR), out)
        assertEquals(listOf(0, 1, 2), starter.prepared)
        assertEquals(listOf(0, 1, 2), starter.released)
        assertNull(plan.next())
        scope.cancel()
    }

    @Test
    fun cancelReleasesTheCandidateInProgressAndStops() = runTest {
        val c = candidates(3)
        val starter = FakeStarter(c) { awaitCancellation() }
        val (p, scope) = preparer(starter, 30_000)
        val plan = FailoverPlan(c, 3)
        val job = launch { p.prepareNext(plan, retrying = false) }
        advanceTimeBy(5_000); runCurrent()
        job.cancel(); runCurrent()
        assertEquals(listOf(0), starter.prepared)
        assertEquals(listOf(0), starter.released)
        assertTrue(plan.cancelled)
        advanceTimeBy(120_000); runCurrent()
        assertEquals(listOf(0), starter.prepared)
        scope.cancel()
    }

    @Test
    fun noCandidatesIsExhaustedRightAway() = runTest {
        val starter = FakeStarter(emptyList()) { "x" }
        val (p, scope) = preparer(starter, 30_000)
        assertEquals(PrepareOutcome.Exhausted(null), p.prepareNext(FailoverPlan(emptyList(), 3), false))
        assertTrue(starter.prepared.isEmpty())
        scope.cancel()
    }

    @Test
    fun engineMissingKeepsOnlyDirectLinks() {
        val list = SmartStreamSelector.select(
            listOf(stream("Film.2020.1080p.x264"), stream("Film.2020.1080p.x264.direct", url = "https://example.invalid/a.mkv", seeders = null)),
            TorrentSelectionSettings(),
        ).ranked.sortedBy { it.meta.direct }
        val plan = FailoverPlan(list + list.filter { !it.meta.direct }.map { it.copy(key = it.key + "#2") }, 3)
        val first = plan.next()!!
        assertFalse(first.meta.direct)
        assertTrue(plan.fail(FailureReason.ENGINE_MISSING))
        assertTrue(plan.next()!!.meta.direct)
    }

    @Test
    fun shortBufferingIsIgnoredPersistentSwitches() {
        val m = BufferingMonitor(timeoutMs = 30_000)
        // Two short blips.
        assertFalse(m.update(true, 0)); assertFalse(m.update(false, 2_000))
        assertFalse(m.update(true, 20_000)); assertFalse(m.update(false, 23_000))
        assertFalse(m.update(false, 60_000))
        // One long stall.
        assertFalse(m.update(true, 61_000))
        assertFalse(m.update(true, 80_000))
        assertTrue(m.update(true, 91_000))
    }

    @Test
    fun repeatedStallsAddUp() {
        val m = BufferingMonitor(timeoutMs = 10_000)
        var t = 0L
        var triggered = false
        repeat(4) {
            m.update(true, t); t += 5_000
            triggered = m.update(false, t) || triggered; t += 1_000
        }
        assertTrue(triggered)
        val calm = BufferingMonitor(timeoutMs = 10_000)
        assertFalse(calm.update(true, 0)); assertFalse(calm.update(false, 1_000))
        assertFalse(calm.update(true, 200_000)); assertFalse(calm.update(false, 201_000))
    }

    @Test
    fun startupDeadline() {
        val d = StartupDeadline(30_000, startedMs = 1_000)
        assertFalse(d.expired(30_999)); assertTrue(d.expired(31_000)); assertEquals(0L, d.remaining(99_000))
    }

    @Test
    fun audioVerificationAfterPrepare() {
        val s = TorrentSelectionSettings(audioPrimary = StreamLanguage.DUTCH, audioSecondary = StreamLanguage.ENGLISH)
        assertEquals(AudioVerdict(1, LanguageMatch.PRIMARY, false), AudioLanguageCheck.verify(listOf("eng", "dut"), s, null))
        assertEquals(AudioVerdict(0, LanguageMatch.SECONDARY, false), AudioLanguageCheck.verify(listOf("en", "de"), s, null))
        assertEquals(AudioVerdict(null, LanguageMatch.OTHER, false), AudioLanguageCheck.verify(listOf("de"), s, null))
        assertEquals(AudioVerdict(null, LanguageMatch.OTHER, true), AudioLanguageCheck.verify(listOf("de"), s.copy(strictLanguage = true), null))
        // Unknown track languages: nothing to judge, never a strict failure.
        assertEquals(AudioVerdict(null, LanguageMatch.UNKNOWN, false), AudioLanguageCheck.verify(listOf(null, "und"), s.copy(strictLanguage = true), null))
        // Original language from TMDB.
        assertEquals(0, AudioLanguageCheck.verify(listOf("ita", "eng"), TorrentSelectionSettings(), "it").pick)
        val italian = TorrentSelectionSettings(audioPrimary = StreamLanguage.ITALIAN, audioSecondary = StreamLanguage.ENGLISH)
        assertEquals(AudioVerdict(1, LanguageMatch.PRIMARY, false), AudioLanguageCheck.verify(listOf("eng", "ita"), italian, null))
        assertEquals(AudioVerdict(0, LanguageMatch.PRIMARY, false), AudioLanguageCheck.verify(listOf("it-IT", "en"), italian, null))
        assertEquals(AudioVerdict(1, LanguageMatch.PRIMARY, false), AudioLanguageCheck.verify(listOf("en", "Italian"), italian, null))
        assertEquals(AudioVerdict(0, LanguageMatch.SECONDARY, false), AudioLanguageCheck.verify(listOf("eng"), italian, null))
        val onlyEng = AudioLanguageCheck.verify(listOf("eng"), italian, null)
        assertFalse(AudioLanguageCheck.shouldFailOver(onlyEng, enforce = false, claimed = LanguageMatch.PRIMARY))
        assertTrue(AudioLanguageCheck.shouldFailOver(onlyEng, enforce = true, claimed = LanguageMatch.PRIMARY))
        assertTrue(AudioLanguageCheck.shouldFailOver(onlyEng, enforce = true, claimed = LanguageMatch.PRIMARY_PROBABLE))
        assertFalse(AudioLanguageCheck.shouldFailOver(onlyEng, enforce = true, claimed = LanguageMatch.UNKNOWN))
        val und = AudioLanguageCheck.verify(listOf(null, "und"), italian, null)
        assertFalse(AudioLanguageCheck.shouldFailOver(und, enforce = true, claimed = LanguageMatch.PRIMARY))
        val hasIt = AudioLanguageCheck.verify(listOf("eng", "ita"), italian, null)
        assertFalse(AudioLanguageCheck.shouldFailOver(hasIt, enforce = true, claimed = LanguageMatch.PRIMARY))
    }

    @Test
    fun subtitlePicker() {
        val tracks = listOf(TextTrackInfo("eng", false), TextTrackInfo("nl", true), TextTrackInfo("nld", false))
        val s = TorrentSelectionSettings(autoSubtitles = true)
        assertEquals(1, SubtitlePicker.choose(tracks, s))
        assertEquals(null, SubtitlePicker.choose(tracks, s.copy(autoSubtitles = false)))
        assertEquals(1, SubtitlePicker.choose(tracks, s.copy(forcedSubtitlesOnly = true)))
        assertEquals(0, SubtitlePicker.choose(listOf(TextTrackInfo("en", false)), s))
        assertNull(SubtitlePicker.choose(listOf(TextTrackInfo("fr", false)), s))
    }
}
