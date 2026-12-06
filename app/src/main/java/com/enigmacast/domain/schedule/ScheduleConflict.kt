package com.enigmacast.domain.schedule

import com.enigmacast.domain.recording.Recording
import com.enigmacast.domain.reminder.Reminder
import com.enigmacast.domain.reminder.ReminderKind
import com.enigmacast.domain.reminder.ReminderPlanner
import com.enigmacast.domain.tuner.NowEvents
import com.enigmacast.domain.tuner.ServiceRef

/** A booking that overlaps the item being scheduled. */
data class ScheduleOverlap(
    val kind: Kind,
    val title: String,
    val channelName: String,
) {
    enum class Kind { RECORDING, REMINDER, TUNER }
}

/**
 * Detects overlapping recordings and reminders at schedule time.
 * Informational only: nothing is cancelled or moved.
 */
object ScheduleConflict {
    /** When a reminder has no programme end, assume a short overlap window. */
    const val REMINDER_ASSUMED_DURATION_SEC = 7200L

    fun timesOverlap(beginA: Long, endA: Long, beginB: Long, endB: Long): Boolean =
        beginA < endB && beginB < endA

    fun reminderEnd(reminder: Reminder, endEpochSec: Long = 0): Long =
        if (endEpochSec > reminder.beginEpochSec) endEpochSec else reminder.beginEpochSec + REMINDER_ASSUMED_DURATION_SEC

    private fun activeRecordings(recordings: List<Recording>, nowSec: Long, excludeId: String? = null): List<Recording> =
        recordings.filter { it.isActive() && it.endEpochSec > nowSec && it.id != excludeId }

    private fun futureReminders(reminders: List<Reminder>, nowSec: Long, excludeKey: String? = null): List<Reminder> =
        reminders.filter { ReminderPlanner.canSchedule(it.beginEpochSec, nowSec) && it.key != excludeKey }

    private fun sameProgrammeRecording(rec: Recording, reference: String, begin: Long): Boolean =
        NowEvents.key(rec.reference) == NowEvents.key(reference) && rec.beginEpochSec == begin

    /** Two DVB services at the same time on different transponders may need two tuners. */
    fun needsSecondTuner(referenceA: String, referenceB: String): Boolean {
        if (!ServiceRef.needsTuner(referenceA) || !ServiceRef.needsTuner(referenceB)) return false
        return !ServiceRef.sameTransponder(referenceA, referenceB)
    }

    fun overlapsForRecording(
        beginEpochSec: Long,
        endEpochSec: Long,
        reference: String,
        recordings: List<Recording>,
        reminders: List<Reminder>,
        nowSec: Long,
        excludeRecordingId: String? = null,
    ): List<ScheduleOverlap> {
        val hits = LinkedHashSet<ScheduleOverlap>()
        for (rec in activeRecordings(recordings, nowSec, excludeRecordingId)) {
            if (sameProgrammeRecording(rec, reference, beginEpochSec)) continue
            if (!timesOverlap(beginEpochSec, endEpochSec, rec.beginEpochSec, rec.endEpochSec)) continue
            hits.add(ScheduleOverlap(ScheduleOverlap.Kind.RECORDING, rec.title.ifBlank { rec.channelName }, rec.channelName))
            if (needsSecondTuner(reference, rec.reference)) {
                hits.add(ScheduleOverlap(ScheduleOverlap.Kind.TUNER, rec.title.ifBlank { rec.channelName }, rec.channelName))
            }
        }
        for (rem in futureReminders(reminders, nowSec)) {
            val end = reminderEnd(rem)
            if (!timesOverlap(beginEpochSec, endEpochSec, rem.beginEpochSec, end)) continue
            hits.add(ScheduleOverlap(ScheduleOverlap.Kind.REMINDER, rem.title, rem.channelName))
            if (rem.kind == ReminderKind.AUTO_SWITCH && needsSecondTuner(reference, rem.serviceReference)) {
                hits.add(ScheduleOverlap(ScheduleOverlap.Kind.TUNER, rem.title, rem.channelName))
            }
        }
        return hits.toList()
    }

    fun overlapsForReminder(
        reminder: Reminder,
        endEpochSec: Long,
        recordings: List<Recording>,
        reminders: List<Reminder>,
        nowSec: Long,
    ): List<ScheduleOverlap> {
        val begin = reminder.beginEpochSec
        val end = reminderEnd(reminder, endEpochSec)
        val hits = LinkedHashSet<ScheduleOverlap>()
        for (rec in activeRecordings(recordings, nowSec)) {
            if (!timesOverlap(begin, end, rec.beginEpochSec, rec.endEpochSec)) continue
            hits.add(ScheduleOverlap(ScheduleOverlap.Kind.RECORDING, rec.title.ifBlank { rec.channelName }, rec.channelName))
            if (needsSecondTuner(reminder.serviceReference, rec.reference)) {
                hits.add(ScheduleOverlap(ScheduleOverlap.Kind.TUNER, rec.title.ifBlank { rec.channelName }, rec.channelName))
            }
        }
        for (other in futureReminders(reminders, nowSec, excludeKey = reminder.key)) {
            val otherEnd = reminderEnd(other)
            if (!timesOverlap(begin, end, other.beginEpochSec, otherEnd)) continue
            hits.add(ScheduleOverlap(ScheduleOverlap.Kind.REMINDER, other.title, other.channelName))
            if (reminder.kind == ReminderKind.AUTO_SWITCH && other.kind == ReminderKind.AUTO_SWITCH &&
                needsSecondTuner(reminder.serviceReference, other.serviceReference)
            ) {
                hits.add(ScheduleOverlap(ScheduleOverlap.Kind.TUNER, other.title, other.channelName))
            }
        }
        return hits.toList()
    }
}