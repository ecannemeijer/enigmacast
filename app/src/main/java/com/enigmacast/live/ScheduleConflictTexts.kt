package com.enigmacast.live

import com.enigmacast.R
import com.enigmacast.domain.schedule.ScheduleConflict
import com.enigmacast.domain.schedule.ScheduleOverlap
import com.enigmacast.util.UiText

object ScheduleConflictTexts {
    fun warning(hits: List<ScheduleOverlap>): UiText? {
        if (hits.isEmpty()) return null
        val booked = hits.filter { it.kind != ScheduleOverlap.Kind.TUNER }
            .distinctBy { it.title to it.channelName }
        val tuner = hits.filter { it.kind == ScheduleOverlap.Kind.TUNER }
            .distinctBy { it.title to it.channelName }
        val parts = mutableListOf<UiText>()
        if (booked.isNotEmpty()) {
            val summary = booked.joinToString(", ") { label(it) }
            parts.add(UiText.res(R.string.schedule_overlap_times, summary))
        }
        if (tuner.isNotEmpty()) {
            parts.add(UiText.res(R.string.schedule_overlap_tuner, label(tuner.first())))
        }
        return when (parts.size) {
            1 -> parts.single()
            else -> UiText.Joined(parts, "\n")
        }
    }

    fun withWarning(base: UiText, hits: List<ScheduleOverlap>): UiText {
        val extra = warning(hits) ?: return base
        return UiText.Joined(listOf(base, extra), "\n\n")
    }

    private fun label(hit: ScheduleOverlap): String =
        if (hit.channelName.isBlank()) hit.title else "${hit.title} (${hit.channelName})"
}