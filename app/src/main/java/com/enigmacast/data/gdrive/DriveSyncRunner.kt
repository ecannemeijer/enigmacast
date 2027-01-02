package com.enigmacast.data.gdrive

import com.enigmacast.domain.gdrive.DriveSyncOutcome
import com.enigmacast.domain.sync.SyncPullPage
import com.enigmacast.domain.sync.SyncPullStream
import java.io.IOException
import java.io.Reader
import java.net.URLEncoder
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Interceptor

class DriveSyncAbortedException(message: String) : IOException(message)

/** Follows one sync across threads so blocking HTTP calls and later phases can be stopped. */
@OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
class DriveSyncControl(
    private val logger: (String) -> Unit = {},
    private val onPhase: (String) -> Unit = {},
) : ThreadContextElement<DriveSyncControl?> {
    override val key: CoroutineContext.Key<*> get() = Key

    @Volatile var phase: String = "starting"
        private set
    @Volatile var lastProgress: Long = System.nanoTime() / 1_000_000L
        private set
    @Volatile var aborted: Boolean = false
        private set
    private val lock = Any()
    private val calls = ArrayList<Call>()
    private var finished = false

    override fun updateThreadContext(context: CoroutineContext): DriveSyncControl? {
        val old = local.get()
        local.set(this)
        return old
    }

    override fun restoreThreadContext(context: CoroutineContext, oldState: DriveSyncControl?) {
        if (oldState == null) local.remove() else local.set(oldState)
    }

    fun enter(name: String) {
        check()
        synchronized(lock) {
            check()
            phase = name
            progress()
            onPhase(name)
        }
        logger("phase $name")
    }

    fun progress() {
        lastProgress = System.nanoTime() / 1_000_000L
    }

    fun check() {
        if (aborted) throw DriveSyncAbortedException("Google Drive sync stopped during $phase")
    }

    fun track(call: Call) {
        synchronized(lock) {
            check()
            calls.removeAll { it.isCanceled() }
            if (calls.size >= 32) calls.removeAt(0)
            calls.add(call)
        }
    }

    fun untrack(call: Call) {
        synchronized(lock) { calls.remove(call) }
    }

    fun abort(): Boolean {
        val active: List<Call>
        synchronized(lock) {
            if (finished) return false
            aborted = true
            active = calls.toList()
            calls.clear()
        }
        active.forEach { runCatching { it.cancel() } }
        return true
    }

    fun finish(): Boolean = synchronized(lock) {
        if (aborted) false else {
            finished = true
            calls.clear()
            true
        }
    }

    companion object Key : CoroutineContext.Key<DriveSyncControl> {
        private val local = ThreadLocal<DriveSyncControl?>()
        fun current(): DriveSyncControl? = local.get()
        fun checkpoint() { local.get()?.check() }
        fun trackCurrent(call: Call) { local.get()?.track(call) }

        val interceptor = Interceptor { chain ->
            trackCurrent(chain.call())
            chain.proceed(chain.request())
        }

        suspend fun phaseNow(name: String) {
            currentCoroutineContext()[Key]?.enter(name)
            currentCoroutineContext().ensureActive()
        }

        suspend fun checkpointNow() {
            currentCoroutineContext()[Key]?.check()
            currentCoroutineContext().ensureActive()
        }
    }
}

/** Always ends the UI's syncing state, even when a phase blocks a thread or never returns. */
class DriveSyncRunner(
    private val timeoutMs: Long = 5 * 60_000L,
    private val phaseTimeoutMs: Long = 150_000L,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val log: (String) -> Unit = {},
    private val timeoutMessage: (String) -> String = { "Timed out during $it. Try again." },
    private val busyMessage: () -> String = { "The previous Google Drive sync is still stopping. Try again shortly." },
    private val onPhase: (String?) -> Unit = {},
) {
    private val workers = CoroutineScope(SupervisorJob() + dispatcher)
    @Volatile private var previous: Deferred<DriveSyncOutcome>? = null

    fun workerRunning(): Boolean = previous?.isCompleted == false

    private fun now() = System.nanoTime() / 1_000_000L

    suspend fun run(
        setSyncing: (Boolean) -> Unit,
        record: (DriveSyncOutcome) -> Unit,
        keepSyncing: Boolean = false,
        block: suspend () -> DriveSyncOutcome,
    ): DriveSyncOutcome {
        val control = DriveSyncControl(log, onPhase = { onPhase(it) })
        var worker: Deferred<DriveSyncOutcome>? = null
        try {
            setSyncing(true)
            val old = previous
            if (old != null && !old.isCompleted) {
                val busy = DriveSyncOutcome.Failed(busyMessage())
                record(busy)
                return busy
            }
            val started = now()
            val startedWorker = workers.async(control) {
                try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    log("failed during ${control.phase}: ${e.javaClass.simpleName}")
                    DriveSyncOutcome.Failed(
                        if (e is OutOfMemoryError) "Not enough memory during ${control.phase}"
                        else "${control.phase}: ${e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName}",
                    )
                }
            }
            worker = startedWorker
            previous = startedWorker

            var result: DriveSyncOutcome? = null
            while (result == null) {
                if (startedWorker.isCompleted) {
                    val value = startedWorker.await()
                    if (control.finish()) {
                        result = value
                        break
                    }
                }
                val elapsed = now() - started
                val idle = now() - control.lastProgress
                if (elapsed >= timeoutMs || idle >= phaseTimeoutMs) {
                    if (control.abort()) {
                        startedWorker.cancel()
                        log("timeout during ${control.phase} after ${elapsed}ms")
                        result = DriveSyncOutcome.Failed(timeoutMessage(control.phase))
                        break
                    }
                }
                val wait = minOf(250L, timeoutMs - elapsed, phaseTimeoutMs - idle).coerceAtLeast(1L)
                withTimeoutOrNull(wait) { startedWorker.join() }
            }
            val outcome = result ?: DriveSyncOutcome.Failed("Google Drive sync ended without a result")
            log("finished: ${outcome.javaClass.simpleName} during ${control.phase}")
            record(outcome)
            return outcome
        } catch (e: CancellationException) {
            control.abort()
            worker?.cancel()
            log("cancelled during ${control.phase}")
            runCatching { record(DriveSyncOutcome.Failed("Google Drive sync was cancelled during ${control.phase}")) }
            throw e
        } catch (e: Throwable) {
            control.abort()
            worker?.cancel()
            log("failed during ${control.phase}: ${e.javaClass.simpleName}")
            val message = "${control.phase}: ${e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName}"
            runCatching { record(DriveSyncOutcome.Failed(message)) }
            return DriveSyncOutcome.Failed(message)
        } finally {
            onPhase(null)
            setSyncing(keepSyncing)
        }
    }
}

/** Reads the receiver's complete change log without retaining every historical change. */
object ReceiverDumpPaging {
    const val INITIAL_LIMIT = 50
    const val MAX_PAGES = 20_000

    suspend fun read(
        profileId: String,
        open: (String) -> Reader,
        log: (String) -> Unit = {},
        retryDelayMs: Long = 400L,
        onChange: suspend (String) -> Unit,
    ): Int {
        val encoded = URLEncoder.encode(profileId, "UTF-8")
        var cursor = 0
        var limit = INITIAL_LIMIT
        var pages = 0
        var failures = 0
        var total = 0

        while (true) {
            DriveSyncControl.checkpointNow()
            if (++pages > MAX_PAGES) {
                throw DriveSyncAbortedException("Receiver returned too many pages while reading sync data")
            }
            var delivered = 0
            var lastDelivered: Int? = null
            val page: SyncPullPage = try {
                open("/api/v1/sync/pull?profileId=$encoded&cursor=$cursor&limit=$limit").use { reader ->
                    SyncPullStream.read(reader) { raw ->
                        DriveSyncControl.checkpointNow()
                        onChange(raw)
                        delivered++
                        total++
                        SyncPullStream.revision(raw)?.let { lastDelivered = it }
                        if (delivered % 50 == 0) {
                            val ctx = currentCoroutineContext()[DriveSyncControl]
                            ctx?.progress()
                        }
                    }
                }
            } catch (e: DriveSyncAbortedException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                DriveSyncControl.checkpointNow()
                failures++
                val resume = lastDelivered
                if (resume != null && resume > cursor) {
                    cursor = resume
                    log("receiver page interrupted; resuming after $total changes")
                } else if (delivered > 0) {
                    throw e
                }
                if (failures >= 5) throw e
                limit = if (limit > 20) 20 else 10
                if (retryDelayMs > 0) kotlinx.coroutines.delay(retryDelayMs * failures)
                continue
            }

            val next = page.cursor ?: page.lastRev ?: cursor
            currentCoroutineContext()[DriveSyncControl]?.progress()
            if (pages == 1 || pages % 10 == 0 || page.more == false) {
                log("receiver page $pages: ${page.received} changes, $total total, more=${page.more ?: "unknown"}")
            }
            if (next < cursor) {
                throw DriveSyncAbortedException("Receiver sync cursor moved backwards")
            }
            if (next == cursor) {
                if (page.more == true || (page.more == null && page.received >= limit)) {
                    throw DriveSyncAbortedException("Receiver sync cursor did not advance")
                }
                break
            }
            cursor = next
            failures = 0
            val done = when (page.more) {
                false -> true
                true -> false
                null -> page.received < limit
            }
            if (done) break
            if (page.more == true && limit == INITIAL_LIMIT) limit = 200
        }
        return total
    }
}
