package com.enigmacast.playback

/**
 * How many bytes of media a player may hold in memory, from the size of the app's Java heap.
 *
 * Media3's own targets do not look at the device: a film/series player asks for about 144 MB
 * (video + audio) and the Enigma2 player, which prioritised time over size, ignored any size
 * until the heap had less than 4 % free. On a TV box with a 192–256 MB heap that fills the heap
 * (two players at once with the IPTV picture-in-picture), loading stops "due to memory pressure"
 * with almost nothing playable buffered, and the playback thread re-checks that every 10 ms.
 */
object BufferPolicy {
    const val MB = 1024 * 1024

    enum class Kind {
        /** Enigma2 live/recordings, the picture-in-picture inset: seconds of buffer are enough. */
        LIVE,
        /** IPTV films/series: as much read-ahead as the heap safely allows. */
        VOD,
        /**
         * Torrent films/series: a larger share of the heap. A late piece stalls the player, so
         * seconds in memory matter more than for IPTV. Low-RAM devices fall back to [VOD].
         */
        TORRENT,
    }

    /** Below this, a player that stopped loading has nothing it can play (Media3's own floor). */
    const val STARVED_MS = 500L

    /** Buffer times for a live Enigma2 stream (Media3 DefaultLoadControl). */
    data class LiveDurations(val minMs: Int, val maxMs: Int, val playbackMs: Int, val rebufferMs: Int)

    /** Stable buffer: 2 s before the picture starts and after a stall. */
    val STABLE = LiveDurations(minMs = 2_000, maxMs = 15_000, playbackMs = 2_000, rebufferMs = 2_000)

    /**
     * Stable buffer with "Snel starten": the picture starts after 0.35 s of stream. A stall
     * still waits the full 2 s, and the 2–15 s target is unchanged, so a stream that runs
     * keeps the same cushion as before; only the first start (each zap) is quicker.
     */
    val FAST_START = LiveDurations(minMs = 2_000, maxMs = 15_000, playbackMs = 350, rebufferMs = 2_000)

    /**
     * The live buffer for these settings. The low-latency buffer ([custom]) wins when it is on;
     * values are kept in the order Media3 requires (playback, rebuffer <= min <= max).
     */
    fun live(lowLatency: Boolean, fastStart: Boolean, custom: LiveDurations): LiveDurations {
        val chosen = when {
            lowLatency -> custom
            fastStart -> FAST_START
            else -> STABLE
        }
        val min = chosen.minMs.coerceAtLeast(500)
        val max = chosen.maxMs.coerceAtLeast(min)
        return LiveDurations(
            minMs = min,
            maxMs = max,
            playbackMs = chosen.playbackMs.coerceIn(250, min),
            rebufferMs = chosen.rebufferMs.coerceIn(250, min),
        )
    }

    /** Buffer times for torrents (Media3 DefaultLoadControl): keep 30–60 s, start after 5 s, 10 s after a stall. */
    val TORRENT = LiveDurations(minMs = 30_000, maxMs = 60_000, playbackMs = 5_000, rebufferMs = 10_000)

    /** The byte target of the torrent player: [Kind.VOD]'s on a low-RAM device, else [Kind.TORRENT]'s. */
    fun torrentTargetBytes(maxHeapBytes: Long, lowRam: Boolean): Int =
        targetBytes(maxHeapBytes, if (lowRam) Kind.VOD else Kind.TORRENT)

    /** Seconds of a torrent the player tries to keep in memory when memory allows. */
    const val TORRENT_AHEAD_SECONDS = 60
    /** Never more than this share of the Java heap, whatever the bitrate. */
    const val TORRENT_HEAP_SHARE_MAX = 0.40
    /** Never more than this share of the memory the system reports as available. */
    const val TORRENT_AVAIL_SHARE_MAX = 0.25

    /**
     * The torrent byte cap for a stream of [bitrateBps] (0: unknown, then the plain cap).
     * At least the plain torrent cap; for high bitrates enough for [TORRENT_AHEAD_SECONDS], but
     * never above 40 % of the heap (256 MB at most) or a quarter of the available memory.
     * Low-RAM devices keep the VOD cap.
     */
    fun torrentTargetBytes(maxHeapBytes: Long, lowRam: Boolean, bitrateBps: Long, availMemBytes: Long): Int {
        val base = torrentTargetBytes(maxHeapBytes, lowRam)
        if (lowRam || bitrateBps <= 0) return base
        val heap = maxHeapBytes.takeIf { it > 0 && it != Long.MAX_VALUE } ?: (256L * MB)
        val wanted = bitrateBps / 8 * TORRENT_AHEAD_SECONDS
        var ceiling = minOf((heap * TORRENT_HEAP_SHARE_MAX).toLong(), 256L * MB)
        if (availMemBytes > 0) ceiling = minOf(ceiling, (availMemBytes * TORRENT_AVAIL_SHARE_MAX).toLong())
        return maxOf(base.toLong(), minOf(wanted, ceiling)).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    fun targetBytes(maxHeapBytes: Long, kind: Kind): Int {
        val (fraction, min, max) = when (kind) {
            Kind.LIVE -> Triple(0.12, 16L * MB, 64L * MB)
            Kind.VOD -> Triple(0.25, 32L * MB, 160L * MB)
            Kind.TORRENT -> Triple(0.30, 32L * MB, 192L * MB)
        }
        val heap = maxHeapBytes.takeIf { it > 0 && it != Long.MAX_VALUE } ?: (256L * MB)
        return (heap * fraction).toLong().coerceIn(min, max).toInt()
    }
}

/**
 * A player that sits in BUFFERING without loading and with (almost) nothing buffered will not
 * get out of it by itself: the load control keeps refusing to load. True once that has lasted
 * [afterMs]; then it waits the same time again before the next answer.
 */
class StarvedBuffer(private val afterMs: Long) {
    private var since = -1L

    fun update(buffering: Boolean, loading: Boolean, bufferedMs: Long, nowMs: Long): Boolean {
        val starved = buffering && !loading && bufferedMs < BufferPolicy.STARVED_MS
        if (!starved) { since = -1L; return false }
        if (since < 0) { since = nowMs; return false }
        if (nowMs - since < afterMs) return false
        since = -1L
        return true
    }

    fun reset() { since = -1L }
}

/**
 * Playing, but no new picture (or, without video, no position change) for [afterMs], whatever
 * the player state does: a stream that flips between BUFFERING and READY while a trickle of
 * unusable data comes in (e.g. a descrambling gap on the receiver) never stays starved or
 * frozen long enough for [StarvedBuffer] / [FrozenPlayback]. True once; then it starts over.
 */
class StuckPlayback(private val afterMs: Long) {
    private var since = -1L
    private var last = Long.MIN_VALUE

    /** [progress]: rendered frames with video, else the position. [active]: playing after a first start. */
    fun update(active: Boolean, progress: Long, nowMs: Long): Boolean {
        if (!active) { reset(); return false }
        if (progress != last || since < 0) {
            last = progress
            since = nowMs
            return false
        }
        if (nowMs - since < afterMs) return false
        reset()
        return true
    }

    fun reset() { since = -1L; last = Long.MIN_VALUE }
}
