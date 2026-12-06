package com.enigmacast.ui.remote

import com.enigmacast.R
import com.enigmacast.domain.epg.ProgrammePrompt
import com.enigmacast.domain.recording.Recording
import com.enigmacast.domain.reminder.Reminder
import com.enigmacast.domain.schedule.ScheduleConflict
import com.enigmacast.live.ReminderScheduler
import com.enigmacast.live.ScheduleConflictTexts
import com.enigmacast.util.UiText

/** The short message after AutoSwitch in the programme dialog. */
internal object AutoSwitchTexts {
    fun result(
        toggle: ReminderScheduler.Toggle,
        prompt: ProgrammePrompt,
        recordings: List<Recording> = emptyList(),
        reminders: List<Reminder> = emptyList(),
        receiverId: String = "",
        nowSec: Long = System.currentTimeMillis() / 1000,
    ): UiText {
        val base = when (toggle) {
            ReminderScheduler.Toggle.SET -> UiText.res(R.string.autoswitch_set_notice, prompt.event.title, prompt.channelName)
            ReminderScheduler.Toggle.CANCELLED -> UiText.res(R.string.autoswitch_cancelled_notice, prompt.event.title)
            ReminderScheduler.Toggle.ALREADY_BEGUN -> UiText.res(R.string.autoswitch_already_begun)
        }
        if (toggle != ReminderScheduler.Toggle.SET) return base
        val reminder = Reminder.of(prompt.event, prompt.channelName, receiverId, System.currentTimeMillis())
        val hits = ScheduleConflict.overlapsForReminder(
            reminder,
            prompt.event.endEpochSec,
            recordings,
            reminders,
            nowSec,
        )
        return ScheduleConflictTexts.withWarning(base, hits)
    }
}
