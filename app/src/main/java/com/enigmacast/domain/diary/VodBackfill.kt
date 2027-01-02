package com.enigmacast.domain.diary

import com.enigmacast.data.db.EpisodeHistoryRow
import com.enigmacast.data.db.IptvLibraryRow
import com.enigmacast.data.db.IptvResumeRow

/**
 * Films and series watched before this version started measuring playing time, derived from the
 * local watch history (episode_history) and saved places (iptv_resume). The estimate is the saved
 * position, or the full length when the episode or film was marked watched. It is approximate:
 * a resumed film counts its earlier position again, and only the last save date is known.
 */
object VodBackfill {
    private const val DAY = 86_400L

    private data class Seen(
        val source: String,
        val kind: String,
        val id: String,
        val profileId: String,
        val seriesId: String?,
        val positionMs: Long,
        val durationMs: Long,
        val watched: Boolean,
        val updatedMs: Long,
    )

    fun derive(
        resumes: List<IptvResumeRow>,
        history: List<EpisodeHistoryRow>,
        favorites: List<IptvLibraryRow>,
        recorded: List<VodWatchDay>,
        nowSec: Long,
        /** Only history saved before measuring started counts; later plays are measured. */
        beforeMs: Long = Long.MAX_VALUE,
    ): List<VodWatchDay> {
        val today = WatchDiary.dayStart(nowSec)
        val oldest = today - 13 * DAY
        val seen = LinkedHashMap<String, Seen>()
        for (h in history) {
            if (h.kind != "m" && h.kind != "e") continue
            seen["${h.profileId}|${h.source}|${h.kind}|${h.id}"] =
                Seen(h.source, h.kind, h.id, h.profileId, h.seriesId, h.positionMs, h.durationMs, h.watched, h.updatedMs)
        }
        for (r in resumes) {
            if (r.kind != "m" && r.kind != "e") continue
            val k = "${r.profileId}|${r.source}|${r.kind}|${r.id}"
            val cur = seen[k]
            if (cur == null || r.updatedMs > cur.updatedMs) {
                seen[k] = Seen(
                    r.source, r.kind, r.id, r.profileId, r.seriesId ?: cur?.seriesId,
                    r.positionMs, if (r.durationMs > 0) r.durationMs else cur?.durationMs ?: 0L,
                    cur?.watched ?: false, r.updatedMs,
                )
            } else if (cur.seriesId.isNullOrBlank() && !r.seriesId.isNullOrBlank()) {
                seen[k] = cur.copy(seriesId = r.seriesId)
            }
        }
        val resumeByKey = resumes.associateBy { "${it.profileId}|${it.source}|${it.kind}|${it.id}" }
        // Series titles from any saved episode of that series, or from favourites.
        val seriesTitles = HashMap<String, Pair<String, String?>>()
        for (r in resumes) {
            val sid = r.seriesId ?: continue
            val t = r.seriesTitle?.takeIf { it.isNotBlank() } ?: continue
            seriesTitles.putIfAbsent("${r.source}|$sid", t to r.poster)
        }
        for (f in favorites) {
            if (f.kind == "s") seriesTitles.putIfAbsent("${f.source}|${f.id}", f.title to f.poster)
        }
        val filmTitles = HashMap<String, Pair<String, String?>>()
        for (r in resumes) if (r.kind == "m" && r.title.isNotBlank()) filmTitles.putIfAbsent("${r.source}|${r.id}", r.title to r.poster)
        for (f in favorites) if (f.kind == "m") filmTitles.putIfAbsent("${f.source}|${f.id}", f.title to f.poster)

        var out = recorded
        for ((k, s) in seen) {
            if (s.updatedMs >= beforeMs) continue
            val day = WatchDiary.dayStart(s.updatedMs / 1000)
            if (day < oldest || day > today) continue
            val seconds = estimateSeconds(s.positionMs, s.durationMs, s.watched)
            if (seconds <= 0) continue
            val resume = resumeByKey[k]
            val now = if (s.kind == "m") {
                val named = filmTitles["${s.source}|${s.id}"]
                val title = resume?.title?.takeIf { it.isNotBlank() } ?: named?.first ?: continue
                VodNow(VodDiary.filmKey(s.source, s.id), title, VodKind.FILM, VodDiary.originOfSource(s.source), poster = resume?.poster ?: named?.second)
            } else {
                val sid = s.seriesId?.takeIf { it.isNotBlank() }
                    ?: if (s.source == "torrent") s.id.substringBefore(':').takeIf { it.isNotBlank() } else null
                    ?: continue
                val named = seriesTitles["${s.source}|$sid"]
                val title = resume?.seriesTitle?.takeIf { it.isNotBlank() } ?: named?.first ?: continue
                VodNow(
                    VodDiary.seriesKey(s.source, sid!!), title, VodKind.SERIES, VodDiary.originOfSource(s.source),
                    episodeId = s.id, poster = resume?.poster ?: named?.second,
                )
            }
            // Already measured on that day: do not add the estimate on top.
            val measured = out.firstOrNull { it.dayEpochSec == day }?.items?.any { it.key == now.key && !it.approximated } ?: false
            if (measured) continue
            out = VodDiary.addSeconds(out, day, now, seconds, approximated = true)
        }
        return VodDiary.trim(out, nowSec)
    }

    fun estimateSeconds(positionMs: Long, durationMs: Long, watched: Boolean): Long {
        val ms = if (watched && durationMs > 0) durationMs else if (durationMs > 0) positionMs.coerceAtMost(durationMs) else positionMs
        return (ms / 1000).coerceAtLeast(0)
    }
}
