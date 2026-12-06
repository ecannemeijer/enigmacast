package com.enigmacast.domain.films

import com.enigmacast.domain.resume.ResumePolicy
import java.time.Instant
import java.time.ZoneId

/**
 * Home wind-down: films and episodes that finish before a clock time the household picked,
 * plus one double bill that fits in the same window. Off (0) leaves the existing rows alone.
 *
 * Stored minutes are from local midnight. 1440 is 00:00, 1470 is 00:30 and 1500 is 01:00,
 * so 0 can stay "off".
 */
object EveningFit {
    const val OFF = 0

    /**
     * The row is only for the approach to this sitting. Further out, the next wind-down is
     * another evening (a morning after 00:30 would otherwise list the whole coming day).
     */
    const val HORIZON_SEC = 12 * 3600L

    /** Two programmes further apart than this are not one sitting. */
    const val MAX_GAP_SEC = 75 * 60L

    const val MAX_ROW = 20

    val CHOICES = listOf(
        OFF,
        21 * 60,
        21 * 60 + 30,
        22 * 60,
        22 * 60 + 30,
        23 * 60,
        23 * 60 + 30,
        24 * 60,
        24 * 60 + 30,
        25 * 60,
    )

    fun sanitize(minutes: Int): Int = if (minutes in CHOICES) minutes else OFF

    /** True when the programme is still going at the wind-down clock. Equal to the clock still fits. */
    fun endsAfter(endEpochSec: Long, deadlineSec: Long?): Boolean =
        deadlineSec != null && endEpochSec > deadlineSec

    /**
     * One clock for the wind-down row: the earlier of the household clock and a running sleep timer.
     * A timer that is off, already over, or further than [HORIZON_SEC] away is ignored.
     * [limitedBySleep] is true when the timer is the one that wins, including when it is the only clock.
     */
    data class Sitting(val deadlineSec: Long, val limitedBySleep: Boolean)

    fun sitting(windDownSec: Long?, sleepEndsAtMs: Long, nowMs: Long): Sitting? {
        val nowSec = nowMs / 1000
        val timerSec = if (sleepEndsAtMs > nowMs) sleepEndsAtMs / 1000 else null
        val timer = timerSec?.takeIf { it > nowSec && it - nowSec <= HORIZON_SEC }
        val deadline = when {
            windDownSec == null -> timer
            timer == null -> windDownSec
            else -> minOf(windDownSec, timer)
        } ?: return null
        return Sitting(deadline, limitedBySleep = timer != null && timer == deadline)
    }

    /** "21:30", or "" when off. Digits only, so it does not need a translation. */
    fun clockLabel(stored: Int): String {
        val minutes = sanitize(stored)
        if (minutes <= 0) return ""
        val clock = if (minutes >= 24 * 60) minutes - 24 * 60 else minutes
        return "%02d:%02d".format(clock / 60, clock % 60)
    }

    /**
     * The next occurrence of the wind-down clock that is still ahead and within [HORIZON_SEC].
     * Null when the setting is off, or the next occurrence is more than [HORIZON_SEC] away.
     */
    fun deadlineSec(nowMs: Long, zone: ZoneId, stored: Int): Long? {
        val minutes = sanitize(stored)
        if (minutes <= 0) return null
        val clock = if (minutes >= 24 * 60) minutes - 24 * 60 else minutes
        val now = Instant.ofEpochMilli(nowMs).atZone(zone)
        val todayAt = now.toLocalDate().atTime(clock / 60, clock % 60).atZone(zone)
        val deadline = if (todayAt.toInstant().toEpochMilli() > nowMs) todayAt else todayAt.plusDays(1)
        val sec = deadline.toEpochSecond()
        val nowSec = nowMs / 1000
        if (sec <= nowSec || sec - nowSec > HORIZON_SEC) return null
        return sec
    }

    /**
     * Programmes in [films] that are still on and end at or before [deadlineSec].
     * The row keeps the best [MAX_ROW], and appends a double-bill title that would otherwise
     * fall off the end. Null when there is nothing to show.
     */
    fun plan(films: List<HomeFilm>, nowSec: Long, deadlineSec: Long?): Plan? {
        if (deadlineSec == null) return null
        val fits = films.filter { film ->
            val event = film.event
            event.durationSec > 0 &&
                event.endEpochSec > nowSec &&
                event.endEpochSec <= deadlineSec
        }
        if (fits.isEmpty()) return null
        val bill = doubleBill(fits, deadlineSec)
        val shown = display(fits, bill)
        val spare = shown.associate { film ->
            film.key to ((deadlineSec - film.event.endEpochSec) / 60).toInt().coerceAtLeast(0)
        }
        return Plan(shown, spare, bill, deadlineSec)
    }

    /** Puts the wind-down row after Tonight, else after Now, else at the top. Empty fits leaves [rows]. */
    fun place(rows: List<HomeRow>, fits: List<HomeFilm>): List<HomeRow> {
        if (fits.isEmpty()) return rows
        val row = HomeRow(RowKind.FITS, fits)
        val tonight = rows.indexOfFirst { it.kind == RowKind.TONIGHT }
        val now = rows.indexOfFirst { it.kind == RowKind.NOW }
        val at = when {
            tonight >= 0 -> tonight + 1
            now >= 0 -> now + 1
            else -> 0
        }
        return rows.toMutableList().also { it.add(at.coerceIn(0, it.size), row) }
    }

    /**
     * Two programmes one after the other, both inside the window, with at most [MAX_GAP_SEC]
     * between them. The pair with the higher combined rating wins; a shorter gap breaks a tie.
     * The same film on another channel is not a second feature. Two episodes of one series are.
     */
    fun doubleBill(fits: List<HomeFilm>, deadlineSec: Long): DoubleBill? {
        if (fits.size < 2) return null
        val candidates = fits.sortedByDescending { FilmRanking.quality(it.movie) }.take(16)
        var best: DoubleBill? = null
        var bestRank = Double.NEGATIVE_INFINITY
        for (first in candidates) {
            for (second in candidates) {
                if (first.key == second.key) continue
                if (first.movie.id == second.movie.id && !first.movie.isSeries) continue
                val gap = second.event.beginEpochSec - first.event.endEpochSec
                if (gap < 0 || gap > MAX_GAP_SEC) continue
                if (second.event.endEpochSec > deadlineSec) continue
                val score = FilmRanking.quality(first.movie) + FilmRanking.quality(second.movie)
                val rank = score * 1_000_000.0 - gap / 60.0
                if (rank > bestRank) {
                    bestRank = rank
                    best = DoubleBill(
                        first = first,
                        second = second,
                        gapMin = (gap / 60).toInt(),
                        spareMin = ((deadlineSec - second.event.endEpochSec) / 60).toInt().coerceAtLeast(0),
                    )
                }
            }
        }
        return best
    }

    private fun display(fits: List<HomeFilm>, bill: DoubleBill?): List<HomeFilm> {
        val top = fits.sortedByDescending { FilmRanking.quality(it.movie) }.take(MAX_ROW)
        if (bill == null) return top
        val extra = listOf(bill.first, bill.second).filter { film -> top.none { it.key == film.key } }
        return if (extra.isEmpty()) top else top + extra
    }

    data class DoubleBill(
        val first: HomeFilm,
        val second: HomeFilm,
        val gapMin: Int,
        val spareMin: Int,
    )

    data class Plan(
        val fits: List<HomeFilm>,
        val spareMin: Map<String, Int>,
        val doubleBill: DoubleBill?,
        val deadlineSec: Long,
    )

    /**
     * One unfinished film or episode from Continue watching.
     * [remainingSec] is what is left to play, not the full runtime.
     * [seriesKey] is set for episodes so two of one series can share a sitting.
     */
    data class VodRemainder(
        val key: String,
        val title: String,
        val remainingSec: Long,
        val seriesKey: String? = null,
    )

    /** Two Continue watching titles played back to back before the same clock as the guide double bill. */
    data class VodBill(
        val firstTitle: String,
        val secondTitle: String,
        val spareMin: Int,
    )

    /**
     * A resume row that still belongs in Continue watching, as a [VodRemainder].
     * Watched titles and rows without a length are left out. Null when it should not be offered.
     */
    fun remainder(
        key: String,
        kind: String,
        title: String,
        seriesTitle: String?,
        seriesId: String?,
        season: Int,
        episode: Int,
        positionMs: Long,
        durationMs: Long,
    ): VodRemainder? {
        if (kind != "m" && kind != "e") return null
        if (durationMs <= 0 || ResumePolicy.watched(positionMs, durationMs)) return null
        val remaining = (durationMs - positionMs) / 1000
        if (remaining <= 0) return null
        val label = if (kind == "e") {
            val show = seriesTitle?.takeIf { it.isNotBlank() } ?: title
            if (show.isBlank()) return null
            if (season > 0) "$show S$season" + "E$episode" else show
        } else {
            title.takeIf { it.isNotBlank() } ?: return null
        }
        val series = if (kind == "e") seriesId?.takeIf { it.isNotBlank() } else null
        return VodRemainder(key, label, remaining, series)
    }

    /**
     * Two unfinished titles whose remaining time fits before [deadlineSec].
     * The tighter pair wins. The list order is newest first, and that order breaks a tie.
     * Two episodes of one series are allowed. Null when the clock is off or no pair fits.
     */
    fun vodBill(items: List<VodRemainder>, nowSec: Long, deadlineSec: Long?): VodBill? {
        if (deadlineSec == null) return null
        val window = deadlineSec - nowSec
        if (window <= 0) return null
        val open = items.filter { it.remainingSec in 1..window && it.title.isNotBlank() }
            .distinctBy { it.key }
            .take(16)
        if (open.size < 2) return null
        var best: VodBill? = null
        var bestRank = Double.NEGATIVE_INFINITY
        for (i in open.indices) {
            for (j in open.indices) {
                if (i == j) continue
                val first = open[i]
                val second = open[j]
                val sum = first.remainingSec + second.remainingSec
                if (sum > window) continue
                val spare = window - sum
                val rank = -spare.toDouble() * 1_000 - (i + j)
                if (rank > bestRank) {
                    bestRank = rank
                    best = VodBill(first.title, second.title, (spare / 60).toInt())
                }
            }
        }
        return best
    }

    /**
     * Where the Continue watching line sits: on the wind-down row when that row exists,
     * otherwise under Tonight, otherwise under Now. -1 when there is no row to use.
     */
    fun vodCaptionAt(kinds: List<RowKind>): Int {
        val fits = kinds.indexOf(RowKind.FITS)
        if (fits >= 0) return fits
        val tonight = kinds.indexOf(RowKind.TONIGHT)
        if (tonight >= 0) return tonight
        return kinds.indexOf(RowKind.NOW)
    }
}
