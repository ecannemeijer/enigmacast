package com.enigmacast.domain.schedule

import com.enigmacast.domain.recording.Recording
import com.enigmacast.domain.recording.RecordingPlace
import com.enigmacast.domain.recording.RecordingStatus
import com.enigmacast.domain.reminder.Reminder
import com.enigmacast.domain.reminder.ReminderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleConflictTest {
    private val now = 1_800_000_000L
    private val tpA = "1:0:19:283D:3FB:1:C00000:0:0:0:"
    private val tpB = "1:0:19:283D:4FB:1:C00000:0:0:0:"
    private val iptvRef = "http://example.com/live/1"

    private fun recording(
        ref: String = tpA,
        begin: Long = now + 3600,
        end: Long = now + 7200,
        id: String = "r1",
    ) = Recording(
        id = id,
        title = "News",
        channelName = "NPO 1",
        reference = ref,
        eventId = 1,
        beginEpochSec = begin,
        endEpochSec = end,
        place = RecordingPlace.TV,
        status = RecordingStatus.SCHEDULED,
        receiverId = "rx",
    )

    private fun reminder(ref: String = tpB, begin: Long = now + 3600) =
        Reminder(ref, "BBC One", 2, "Match", begin, "rx", kind = ReminderKind.AUTO_SWITCH)

    @Test
    fun overlappingRecordingsAreReported() {
        val hits = ScheduleConflict.overlapsForRecording(
            now + 4000,
            now + 5000,
            tpA,
            listOf(recording(begin = now + 3600, end = now + 8000, id = "other")),
            emptyList(),
            now,
        )
        assertEquals(1, hits.count { it.kind == ScheduleOverlap.Kind.RECORDING })
    }

    @Test
    fun differentTransponderOverlapAddsTunerWarning() {
        val hits = ScheduleConflict.overlapsForRecording(
            now + 4000,
            now + 5000,
            tpA,
            listOf(recording(ref = tpB, begin = now + 3600, end = now + 8000)),
            emptyList(),
            now,
        )
        assertTrue(hits.any { it.kind == ScheduleOverlap.Kind.TUNER })
    }

    @Test
    fun iptvDoesNotNeedSecondTuner() {
        assertFalse(ScheduleConflict.needsSecondTuner(iptvRef, tpA))
    }

    @Test
    fun reminderOverlapWithRecording() {
        val hits = ScheduleConflict.overlapsForReminder(
            reminder(begin = now + 3700),
            endEpochSec = now + 5400,
            listOf(recording(begin = now + 3600, end = now + 7200)),
            emptyList(),
            now,
        )
        assertEquals(1, hits.count { it.kind == ScheduleOverlap.Kind.RECORDING })
    }

    @Test
    fun sameProgrammeRecordingIsSkipped() {
        val hits = ScheduleConflict.overlapsForRecording(
            now + 3600,
            now + 7200,
            tpA,
            listOf(recording(begin = now + 3600, end = now + 7200)),
            emptyList(),
            now,
            excludeRecordingId = "r1",
        )
        assertTrue(hits.isEmpty())
    }
}