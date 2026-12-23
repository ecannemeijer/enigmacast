package com.enigmacast.live

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/** Starts a due TV recording, and arms the saved ones again after a reboot. */
@AndroidEntryPoint
class RecordingAlarmReceiver : BroadcastReceiver() {
    @Inject lateinit var book: RecordingBook
    @Inject lateinit var downloads: com.enigmacast.data.download.VodDownloadStore

    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val id = if (intent.action == Intent.ACTION_BOOT_COMPLETED) null else intent.getStringExtra(RecordingCaptureService.EXTRA_ID)
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) {
            book.enqueue(id) { pending.finish() }
            return
        }
        // Boot: re-arm recordings, and continue downloads only where Android allows it.
        val left = java.util.concurrent.atomic.AtomicInteger(2)
        val done = { if (left.decrementAndGet() == 0) pending.finish() }
        book.enqueue(null) { done() }
        val app = context.applicationContext
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try { VodDownloadService.resumeAfterBoot(app, downloads) } finally { done() }
        }
    }

    companion object {
        const val ACTION_START = "com.enigmacast.record.START"
    }
}
